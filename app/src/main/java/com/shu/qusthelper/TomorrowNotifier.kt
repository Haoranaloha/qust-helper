package com.shu.qusthelper

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.shu.qusthelper.compose.Course
import com.shu.qusthelper.compose.ScheduleRepo

/**
 * 每晚 22:00 的「明天上什么课」通知。
 *
 * 数据直接读本地缓存 kb_json（不依赖当晚同步是否成功）；演示模式下读示例课表。
 * 文案与选课逻辑抽成纯函数，方便单测（不碰 Context）。
 */
object TomorrowNotifier {

    const val CHANNEL_ID = "tomorrow_brief"
    const val PREF_LAST_AT = "tomorrow_notified_at"

    /** 明天那一天的课，按节次升序 */
    fun tomorrowCourses(courses: List<Course>, nowMillis: Long = System.currentTimeMillis()): List<Course> {
        val tomorrow = nowMillis + 86_400_000L
        val week = ScheduleRepo.weekOfMillis(tomorrow)
        val dayIdx = ScheduleRepo.dayIndexOfMillis(tomorrow)
        return ScheduleRepo.coursesOn(courses, week, dayIdx + 1)
    }

    /**
     * 标题 + 明细两段文案。
     * 标题：明天（周六）3 节课 · 第一节 8:00 化工安全与环保
     * 明细：每节一行「8:00-11:40  课名 @教室」
     */
    fun summary(courses: List<Course>, nowMillis: Long = System.currentTimeMillis()): Pair<String, String> {
        val tomorrow = nowMillis + 86_400_000L
        val weekday = arrayOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")[
            ScheduleRepo.dayIndexOfMillis(tomorrow).coerceIn(0, 6)
        ]
        val list = tomorrowCourses(courses, nowMillis)
        if (list.isEmpty()) {
            return "明天（$weekday）没课" to "课表里明天是空的，好好休息 ☕"
        }
        val lines = list.joinToString("\n") { c ->
            val start = clock(ScheduleRepo.sectionStartMin(c.section))
            val end = clock(ScheduleRepo.courseEndMin(c))
            val where = if (c.room.isBlank()) "" else " @${c.room}"
            "$start-$end  ${c.name}$where"
        }
        val first = list.first()
        val title = "明天（$weekday）${list.size} 节课 · 第一节 " +
            clock(ScheduleRepo.sectionStartMin(first.section)) + " " + first.name
        return title to lines
    }

    private fun clock(m: Int) = "%d:%02d".format(m / 60, m % 60)

    /** 发通知，返回是否真的发出去了 */
    fun post(ctx: Context): Boolean {
        val prefs = ctx.getSharedPreferences("qust", Context.MODE_PRIVATE)
        val raw = if (DemoMode.isOn(ctx)) DemoMode.kbJson() else prefs.getString("kb_json", null)
        val courses = ScheduleRepo.parseCourses(raw)
        if (courses.isEmpty()) return false

        val (title, body) = summary(courses)
        val mgr = ctx.getSystemService(NotificationManager::class.java) ?: return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID, "明天的课", NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "每晚 22:00 提醒第二天要上什么课"
                setShowBadge(true)
            }
            mgr.createNotificationChannel(ch)
        }

        val open = Intent(ctx, com.shu.qusthelper.compose.ComposeMainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val contentPi = PendingIntent.getActivity(
            ctx, 2001, open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_class)
            .setContentTitle(title)
            .setContentText(body.lineSequence().joinToString(" · ") { it.trim() })
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(contentPi)
            .build()
        return try {
            if (!NotificationManagerCompat.from(ctx).areNotificationsEnabled()) return false
            NotificationManagerCompat.from(ctx).notify(2200, n)
            prefs.edit().putLong(PREF_LAST_AT, System.currentTimeMillis()).apply()
            true
        } catch (_: SecurityException) {
            false
        }
    }
}
