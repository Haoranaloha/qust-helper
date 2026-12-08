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

internal object LaundryReminder {
    const val CHANNEL = "manual_laundry"
    const val DUE = "com.shu.qusthelper.MANUAL_LAUNDRY_DUE"
    private const val ID = 2285
    private const val AT = "deadline"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("manual_laundry", Context.MODE_PRIVATE)
    private fun alarm(ctx: Context) = ctx.getSystemService(AlarmManager::class.java)
    private fun notificationManager(ctx: Context) = ctx.getSystemService(NotificationManager::class.java)
    private fun delivery(ctx: Context) = PendingIntent.getBroadcast(ctx, ID,
        Intent(ctx, LaundryReminderReceiver::class.java).setAction(DUE), PendingIntent.FLAG_IMMUTABLE)
    private fun open(ctx: Context) = PendingIntent.getActivity(ctx, ID,
        Intent(ctx, LaundryReminderActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    fun deadline(ctx: Context) = prefs(ctx).getLong(AT, 0)
    fun hasExactPermission(ctx: Context) = Build.VERSION.SDK_INT < 31 || alarm(ctx).canScheduleExactAlarms()

    fun canNotify(ctx: Context): Boolean {
        val nm = notificationManager(ctx)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "洗衣时间提醒", NotificationManager.IMPORTANCE_DEFAULT))
        return NotificationManagerCompat.from(ctx).areNotificationsEnabled() &&
            nm.getNotificationChannel(CHANNEL).importance != NotificationManager.IMPORTANCE_NONE
    }

    fun start(ctx: Context, minutes: Int): Boolean {
        if (minutes !in 1..360 || !canNotify(ctx) || !hasExactPermission(ctx)) return false
        val before = deadline(ctx)
        val at = System.currentTimeMillis() + minutes * 60_000L
        if (!prefs(ctx).edit().putLong(AT, at).commit()) return false
        if (schedule(ctx, at)) {
            notificationManager(ctx).cancel(ID)
            return true
        }
        prefs(ctx).edit().putLong(AT, before).commit()
        return false
    }

    fun cancel(ctx: Context) {
        prefs(ctx).edit().remove(AT).apply()
        alarm(ctx).cancel(delivery(ctx))
        notificationManager(ctx).cancel(ID)
    }

    private fun schedule(ctx: Context, at: Long): Boolean {
        if (!hasExactPermission(ctx)) return false
        return try {
            alarm(ctx).setAlarmClock(AlarmManager.AlarmClockInfo(at, open(ctx)), delivery(ctx))
            true
        } catch (_: SecurityException) { false }
    }

    fun restore(ctx: Context) {
        val at = deadline(ctx)
        if (at == 0L) return
        if (at > System.currentTimeMillis()) schedule(ctx, at) else deliver(ctx)
    }

    fun deliver(ctx: Context, now: Long = System.currentTimeMillis()) {
        val at = deadline(ctx)
        if (at == 0L || at > now) return
        prefs(ctx).edit().remove(AT).apply()
        if (!canNotify(ctx)) return
        val notification = NotificationCompat.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.ic_stat_class)
            .setContentTitle("洗衣时间到").setContentText("你手动设置的时间已到，请自行检查洗衣机；不是实时订单状态。")
            .setContentIntent(open(ctx)).setAutoCancel(true).build()
        try { notificationManager(ctx).notify(ID, notification) } catch (_: SecurityException) { /* Revoked while delivering. */ }
    }
}

class LaundryReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            LaundryReminder.DUE -> LaundryReminder.deliver(context)
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> LaundryReminder.restore(context)
        }
    }
}
