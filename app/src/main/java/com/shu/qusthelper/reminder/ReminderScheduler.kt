package com.shu.qusthelper.reminder

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.shu.qusthelper.R
import com.shu.qusthelper.compose.ScheduleRepo

/** 排闹钟：每次课「提前 N 分钟」提醒，一次排未来 7 天 */
object ReminderScheduler {

    const val PREF_ENABLED = "reminder_enabled"
    const val PREF_LEAD = "reminder_lead"
    private const val MAX_ALARMS = 48

    fun isEnabled(ctx: Context): Boolean =
        prefs(ctx).getBoolean(PREF_ENABLED, false)

    fun leadMinutes(ctx: Context): Int = prefs(ctx).getInt(PREF_LEAD, 10)

    /** 设置页用：开关提醒（开的时候自动重排一次） */
    fun setEnabled(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean(PREF_ENABLED, on).apply()
        if (on) reschedule(ctx)
    }

    /** 设置页用：改默认提前分钟 */
    fun setLead(ctx: Context, minutes: Int) {
        prefs(ctx).edit().putInt(PREF_LEAD, minutes).apply()
        reschedule(ctx)
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("qust", Context.MODE_PRIVATE)

    @SuppressLint("MissingPermission")
    fun reschedule(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        // 1) 先把旧的全部撤掉（requestCode 0..MAX-1 复用）
        for (i in 0 until MAX_ALARMS) {
            am.cancel(pendingIntent(ctx, i, null))
        }
        if (!isEnabled(ctx)) return

        val p = prefs(ctx)
        val courses = ScheduleRepo.parseCourses(p.getString("kb_json", null))
        if (courses.isEmpty()) return
        val globalLead = leadMinutes(ctx)
        // 每节课可以单独设提前分钟，或被静音 → 按 lead 分组分别排
        val now = System.currentTimeMillis()
        val triggers = courses
            .mapNotNull { c ->
                val lead = ReminderPrefs.effectiveLead(ctx, c.name, globalLead) ?: return@mapNotNull null
                lead to c
            }
            .groupBy({ it.first }, { it.second })
            .flatMap { (lead, list) -> ReminderPlan.upcoming(list, now, lead) }
            .sortedBy { it.atMillis }

        triggers.take(MAX_ALARMS).forEachIndexed { i, t ->
            val pi = pendingIntent(ctx, i, t)
            try {
                val exactAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
                if (exactAllowed) {
                    // setAlarmClock = 系统"闹钟"级，不受 Doze/厂商省电限制，最稳
                    am.setAlarmClock(AlarmManager.AlarmClockInfo(t.atMillis, openAppIntent(ctx)), pi)
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t.atMillis, pi)
                }
            } catch (_: SecurityException) {
                am.set(AlarmManager.RTC_WAKEUP, t.atMillis, pi)
            }
        }
        ensurePeriodicWork(ctx)
    }

    private fun openAppIntent(ctx: Context): PendingIntent {
        val open = Intent(ctx, com.shu.qusthelper.compose.ComposeMainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            ctx, 9999, open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** 立即发一条测试提醒，返回给用户看的结论 */
    fun testNow(ctx: Context): String {
        val notificationsOn = NotificationManagerCompat.from(ctx).areNotificationsEnabled()
        val channelBlocked = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = ctx.getSystemService(NotificationManager::class.java)
            val ch = mgr?.getNotificationChannel(ClassReminderReceiver.CHANNEL_ID)
            ch?.importance == NotificationManager.IMPORTANCE_NONE
        } else false
        val posted = ClassReminderReceiver.post(ctx, "测试课程", "3教202", 8 * 60, 9 * 60 + 40, leadMinutes(ctx))
        return when {
            !notificationsOn -> "系统里 App 的通知是关的，测试通知发不出去。去设置里打开通知再试。"
            channelBlocked -> "「上课提醒」这个通知渠道被关掉了，去 App 通知设置里打开它。"
            posted -> "测试通知已发出。如果没看到，可能是勿扰模式或通知被系统收纳了。"
            else -> "发送失败，可能是通知权限被系统拒绝。"
        }
    }

    /** 每 12 小时补排一次（防止厂商清理掉闹钟） */
    fun ensurePeriodicWork(ctx: Context) {
        try {
            val req = androidx.work.PeriodicWorkRequestBuilder<ReminderRefreshWorker>(
                12, java.util.concurrent.TimeUnit.HOURS
            ).build()
            androidx.work.WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
                "reminder_refresh",
                androidx.work.ExistingPeriodicWorkPolicy.KEEP,
                req
            )
        } catch (_: Exception) {
        }
    }

    private fun pendingIntent(ctx: Context, code: Int, t: ReminderPlan.Trigger?): PendingIntent {
        val intent = Intent(ctx, ClassReminderReceiver::class.java).apply {
            action = ClassReminderReceiver.ACTION_FIRE
            if (t != null) {
                putExtra("name", t.courseName)
                putExtra("room", t.room)
                putExtra("start", t.startMin)
                putExtra("end", t.endMin)
                putExtra("lead", leadMinutes(ctx))
            }
        }
        return PendingIntent.getBroadcast(
            ctx, code, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}

/** 闹钟到点：弹通知 */
class ClassReminderReceiver : BroadcastReceiver() {

    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != ACTION_FIRE) return
        val name = intent.getStringExtra("name") ?: return
        post(
            ctx, name,
            intent.getStringExtra("room") ?: "",
            intent.getIntExtra("start", 480),
            intent.getIntExtra("end", 580),
            intent.getIntExtra("lead", 10)
        )
    }

    companion object {
        const val ACTION_FIRE = "com.shu.qusthelper.CLASS_REMINDER"
        const val CHANNEL_ID = "class_reminder"

        /** 发通知，返回是否真的发出去了 */
        fun post(ctx: Context, name: String, room: String, start: Int, end: Int, lead: Int): Boolean {
            val mgr = ctx.getSystemService(NotificationManager::class.java) ?: return false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val ch = NotificationChannel(
                    CHANNEL_ID, "上课提醒", NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "上课前提醒"
                    enableVibration(true)
                    setShowBadge(true)
                }
                mgr.createNotificationChannel(ch)
            }
            val trigger = ReminderPlan.Trigger(
                atMillis = System.currentTimeMillis(), courseName = name, room = room,
                startMin = start, endMin = end, dayIndex = 0
            )
            val (title, body) = ReminderPlan.notificationText(trigger, lead)

            val open = Intent(ctx, com.shu.qusthelper.compose.ComposeMainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            val contentPi = PendingIntent.getActivity(
                ctx, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val n = NotificationCompat.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_class)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setAutoCancel(true)
                .setContentIntent(contentPi)
                .build()
            return try {
                if (!NotificationManagerCompat.from(ctx).areNotificationsEnabled()) return false
                NotificationManagerCompat.from(ctx).notify((System.currentTimeMillis() / 1000).toInt(), n)
                true
            } catch (_: SecurityException) {
                false
            }
        }
    }
}

/** 定期补排闹钟（WorkManager），厂商清后台后也能恢复 */
class ReminderRefreshWorker(
    ctx: Context,
    params: androidx.work.WorkerParameters
) : androidx.work.Worker(ctx, params) {
    override fun doWork(): androidx.work.ListenableWorker.Result {
        try {
            ReminderScheduler.reschedule(applicationContext)
        } catch (_: Exception) {
        }
        return androidx.work.ListenableWorker.Result.success()
    }
}

/** 开机 / 升级后重新排一遍（否则重启后闹钟全丢） */
class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.intent.action.QUICKBOOT_POWERON" -> {
                ReminderScheduler.reschedule(ctx)
                runCatching { com.shu.qusthelper.NightSyncReceiver.schedule(ctx) }
            }
        }
    }
}
