package com.shu.qusthelper

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import java.util.Calendar

/**
 * 每晚 22:00：后台同步一次课表/成绩/考试，并推一条「明天上什么课」。
 *
 * 用 AlarmManager 的 setAlarmClock 排（普通 exact alarm 会被国产 ROM 的省电策略清掉）；
 * 同步交给 SyncWorker（带网络约束），通知由 worker 干完活再发。
 */
class NightSyncReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // 先把「明天上什么课」按本地缓存推出去（不依赖同步是否成功、也不等 WorkManager 排期），
        // 再后台同步；同步完 worker 会再发一次同 id 的通知，内容换成最新课表
        runCatching { TomorrowNotifier.post(context) }
        runCatching { com.shu.qusthelper.reminder.ExamReminder.reschedule(context) } // 考试提醒每晚兜底重排
        SyncWorker.enqueue(context, night = true)
        scheduleNext(context) // 排下一次
    }

    companion object {
        const val ACTION = "com.shu.qusthelper.NIGHT_SYNC"
        const val HOUR = 22

        fun schedule(context: Context) {
            scheduleNext(context)
            SyncWorker.ensurePeriodic(context)
        }

        private fun pending(context: Context): PendingIntent {
            val i = Intent(context, NightSyncReceiver::class.java).setAction(ACTION)
            return PendingIntent.getBroadcast(
                context, 1001, i,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        /** 下一个 22:00（今天还没到就今天，否则明天）；秒和毫秒必须清零 */
        fun nextTriggerAt(now: Calendar = Calendar.getInstance()): Long {
            val cal = Calendar.getInstance().apply {
                timeInMillis = now.timeInMillis
                set(Calendar.HOUR_OF_DAY, HOUR)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            if (cal.timeInMillis <= now.timeInMillis) cal.add(Calendar.DAY_OF_YEAR, 1)
            return cal.timeInMillis
        }

        private fun scheduleNext(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val at = nextTriggerAt()
            try {
                // 闹钟级：不受 Doze / 厂商省电限制
                val show = PendingIntent.getActivity(
                    context, 1002,
                    Intent(context, com.shu.qusthelper.compose.ComposeMainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), pending(context))
            } catch (_: Exception) {
                am.set(AlarmManager.RTC_WAKEUP, at, pending(context))
            }
        }
    }
}
