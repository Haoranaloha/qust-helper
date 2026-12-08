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
import com.shu.qusthelper.compose.ComposeMainActivity
import com.shu.qusthelper.compose.ExamItem
import org.json.JSONArray
import org.json.JSONObject

/**
 * 考试提醒：每场考试两条闹钟级通知——① 前一天 21:00「明天开考」；② 开考前 60 分钟。
 * 考试数据跟着成绩/考试刷新走，刷新成功就重排；每晚同步时再兜底重排一次。
 */
object ExamReminder {

    const val CHANNEL_ID = "exam_reminder"
    const val PREF_ENABLED = "exam_reminder_enabled"
    private const val MAX_ALARMS = 32
    private const val PREF_DATA = "exam_reminder_json"

    /** 默认开；用户可在设置里关 */
    fun isEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(PREF_ENABLED, true)

    fun setEnabled(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean(PREF_ENABLED, on).apply()
        if (on) reschedule(ctx) else cancelAll(ctx)
    }

    /** "2026-07-16(14:30-16:30)" → 开考毫秒（固定北京时间）；解析不了返回 null */
    fun startMillis(time: String): Long? {
        val m = Regex("""(\d{4})-(\d{2})-(\d{2})\((\d{2}):(\d{2})""").find(time) ?: return null
        val (y, mo, d, hh, mm) = m.destructured
        return try {
            val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("GMT+08:00"))
            cal.clear()
            cal.set(y.toInt(), mo.toInt() - 1, d.toInt(), hh.toInt(), mm.toInt(), 0)
            cal.timeInMillis
        } catch (_: Exception) {
            null
        }
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("qust", Context.MODE_PRIVATE)

    /** 刷新成功后调用：存考试数据 + 重排闹钟 */
    fun storeAndSchedule(ctx: Context, exams: List<ExamItem>) {
        val arr = JSONArray()
        for (e in exams) {
            arr.put(
                JSONObject()
                    .put("course", e.course).put("time", e.time)
                    .put("place", e.place).put("seat", e.seat)
            )
        }
        prefs(ctx).edit().putString(PREF_DATA, arr.toString()).apply()
        reschedule(ctx)
    }

    /** 从 prefs 里存的数据重排（App 启动 / 每晚同步兜底） */
    fun reschedule(ctx: Context) {
        val raw = prefs(ctx).getString(PREF_DATA, null) ?: return
        val exams = ArrayList<ExamItem>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                exams.add(
                    ExamItem(
                        course = o.optString("course"),
                        time = o.optString("time"),
                        place = o.optString("place"),
                        campus = "", seat = o.optString("seat"),
                        teacher = "", type = ""
                    )
                )
            }
        } catch (_: Exception) {
            return
        }
        scheduleAlarms(ctx, exams)
    }

    private fun scheduleAlarms(ctx: Context, exams: List<ExamItem>) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        for (i in 0 until MAX_ALARMS) am.cancel(pi(ctx, i, null))
        if (!isEnabled(ctx)) return
        val now = System.currentTimeMillis()
        val triggers = ArrayList<Pair<Long, String>>()
        for (e in exams) {
            val start = startMillis(e.time) ?: continue
            val place = e.place.ifBlank { "考场待定" }
            val seat = if (e.seat.isNotBlank()) " · 座位 ${e.seat}" else ""
            val head = "考试提醒 · ${e.course}"
            val body = "${e.time} $place$seat"
            // ① 前一天 21:00
            val prev21 = startOfDay(start) - 3 * 3600_000L
            if (prev21 > now) triggers.add(prev21 to "$head\n明天开考：$body")
            // ② 开考前 60 分钟
            val before1h = start - 3600_000L
            if (before1h > now) triggers.add(before1h to "$head\n1 小时后开考：$body")
        }
        triggers.sortedBy { it.first }.take(MAX_ALARMS).forEachIndexed { i, (at, text) ->
            try {
                val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
                if (exact) {
                    am.setAlarmClock(AlarmManager.AlarmClockInfo(at, openApp(ctx)), pi(ctx, i, text))
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi(ctx, i, text))
                }
            } catch (_: SecurityException) {
                am.set(AlarmManager.RTC_WAKEUP, at, pi(ctx, i, text))
            }
        }
    }

    private fun cancelAll(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        for (i in 0 until MAX_ALARMS) am.cancel(pi(ctx, i, null))
    }

    private fun startOfDay(millis: Long): Long {
        val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("GMT+08:00"))
        cal.timeInMillis = millis
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
        cal.set(java.util.Calendar.MINUTE, 0)
        cal.set(java.util.Calendar.SECOND, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private fun pi(ctx: Context, code: Int, text: String?): PendingIntent {
        val i = Intent(ctx, ExamReminderReceiver::class.java)
        if (text != null) i.putExtra("text", text)
        return PendingIntent.getBroadcast(
            ctx, code, i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun openApp(ctx: Context): PendingIntent {
        val open = Intent(ctx, ComposeMainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            ctx, 9901, open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}

class ExamReminderReceiver : BroadcastReceiver() {
    @SuppressLint("MissingPermission")
    override fun onReceive(context: Context, intent: Intent) {
        val text = intent.getStringExtra("text") ?: "有一场考试临近，记得查看考试安排。"
        post(context, text)
    }

    companion object {
        fun post(context: Context, text: String) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        ExamReminder.CHANNEL_ID, "考试提醒",
                        NotificationManager.IMPORTANCE_HIGH
                    ).apply { description = "考前一天的晚上和开考前 1 小时提醒" }
                )
            }
            val title = text.substringBefore('\n')
            val body = text.substringAfter('\n', text)
            val n = NotificationCompat.Builder(context, ExamReminder.CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_class)
                .setContentTitle(title)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setContentText(body)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()
            runCatching {
                NotificationManagerCompat.from(context).notify(
                    (text.hashCode() and 0x7fffffff), n
                )
            }
        }
    }
}
