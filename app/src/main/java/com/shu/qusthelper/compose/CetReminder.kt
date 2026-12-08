package com.shu.qusthelper.compose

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
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

internal object CetReminder {
    const val AT = "cet_reminder_at"
    const val LEVEL = "cet_reminder_level"
    private const val CHANNEL = "cet_reminder"
    private const val ID = 2275
    private val zone = ZoneId.of("Asia/Shanghai")

    fun next(date: String, time: String, now: Instant = Instant.now()): Instant? {
        if (!Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}").matches(date) || !Regex("[0-9]{2}:[0-9]{2}").matches(time)) return null
        return runCatching { LocalDate.parse(date).atTime(LocalTime.parse(time)).atZone(zone).toInstant() }
            .getOrNull()?.takeIf { it > now }
    }

    fun schedule(ctx: Context, at: Long): Boolean {
        val alarm = ctx.getSystemService(AlarmManager::class.java)
        val pending = PendingIntent.getBroadcast(ctx, ID, Intent(ctx, CetReminderReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        alarm.cancel(pending)
        if (at <= System.currentTimeMillis()) return false
        if (Build.VERSION.SDK_INT < 31 || alarm.canScheduleExactAlarms()) {
            try { alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending); return true }
            catch (_: SecurityException) { /* Permission can be revoked concurrently. */ }
        }
        alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        return false
    }

    fun notify(ctx: Context, level: String, test: Boolean = false): Boolean = runCatching {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "四六级提醒", NotificationManager.IMPORTANCE_DEFAULT))
        val notifications = NotificationManagerCompat.from(ctx)
        if (!notifications.areNotificationsEnabled() || nm.getNotificationChannel(CHANNEL).importance == NotificationManager.IMPORTANCE_NONE) return false
        val open = PendingIntent.getActivity(ctx, ID, Intent(ctx, CetReminderActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        notifications.notify(if (test) ID + 1 else ID, NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_class).setContentTitle(if (test) "四六级提醒 · 测试" else "$level · 到点提醒")
            .setContentText("报名与考试时间以学校通知和准考证为准。")
            .setContentIntent(open).setAutoCancel(true).build())
        true
    }.getOrDefault(false)
}

class CetReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val prefs = context.getSharedPreferences("qust", Context.MODE_PRIVATE)
        val at = prefs.getLong(CetReminder.AT, 0)
        if (at <= 0) return
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            intent.action == AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED) {
            if (at > System.currentTimeMillis()) CetReminder.schedule(context, at)
            return
        }
        if (at <= System.currentTimeMillis()) {
            val level = prefs.getString(CetReminder.LEVEL, "四六级").orEmpty()
            prefs.edit().remove(CetReminder.AT).apply()
            CetReminder.notify(context, level)
        }
    }
}
