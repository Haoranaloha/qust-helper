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

/**
 * 图书馆座位预约提醒：预约成功后，在开始前 30 分钟发一条「记得去图书馆签到」。
 * setAlarmClock 闹钟级，重启也不丢。
 */
object SeatReminder {

    const val CHANNEL_ID = "seat_reminder"

    /** 预约成功后调用。beginMillis/endMillis 是北京时间的预约起止 */
    fun schedule(ctx: Context, roomName: String, seatSn: String, beginMillis: Long, endMillis: Long) {
        val now = System.currentTimeMillis()
        val at = beginMillis - 30 * 60_000L
        if (at <= now) return
        val hm = java.text.SimpleDateFormat("HH:mm", java.util.Locale.CHINA).apply {
            timeZone = java.util.TimeZone.getTimeZone("GMT+08:00")
        }
        val text = "座位预约 ${hm.format(beginMillis)}-${hm.format(endMillis)}" +
            "（${roomName.trim()} $seatSn）快开始了，记得去图书馆签到。"
        val i = Intent(ctx, SeatReminderReceiver::class.java).putExtra("text", text)
        val pi = PendingIntent.getBroadcast(
            ctx, (beginMillis % 100000).toInt(), i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        try {
            val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
            if (exact) {
                am.setAlarmClock(
                    AlarmManager.AlarmClockInfo(at, openApp(ctx)), pi
                )
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            }
        } catch (_: SecurityException) {
            am.set(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    private fun openApp(ctx: Context): PendingIntent {
        val open = Intent(ctx, ComposeMainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            ctx, 9902, open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}

class SeatReminderReceiver : BroadcastReceiver() {
    @SuppressLint("MissingPermission")
    override fun onReceive(context: Context, intent: Intent) {
        val text = intent.getStringExtra("text") ?: "座位预约快开始了，记得去图书馆。"
        post(context, text)
    }

    companion object {
        fun post(context: Context, text: String) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        SeatReminder.CHANNEL_ID, "座位预约提醒",
                        NotificationManager.IMPORTANCE_HIGH
                    ).apply { description = "预约开始前 30 分钟提醒去图书馆签到" }
                )
            }
            val n = NotificationCompat.Builder(context, SeatReminder.CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_class)
                .setContentTitle("图书馆座位预约")
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentText(text)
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
