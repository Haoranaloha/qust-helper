package com.shu.qusthelper.reminder

import com.shu.qusthelper.compose.Course
import com.shu.qusthelper.compose.ScheduleRepo
import java.util.Calendar

/**
 * 上课提醒的时间计算（纯逻辑，不碰系统闹钟，方便单测）。
 */
object ReminderPlan {

    data class Trigger(
        val atMillis: Long,
        val courseName: String,
        val room: String,
        val startMin: Int,
        val endMin: Int,
        val dayIndex: Int
    )

    fun startOfDay(t: Long): Long = Calendar.getInstance().apply {
        timeInMillis = t
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    /**
     * 未来 [lookaheadDays] 天内每节课的提醒时间点（上课时间 - leadMinutes）。
     * 已经过点的不返回。
     */
    fun upcoming(
        courses: List<Course>,
        nowMillis: Long,
        leadMinutes: Int,
        lookaheadDays: Int = 7
    ): List<Trigger> {
        if (courses.isEmpty()) return emptyList()
        val lead = leadMinutes.coerceIn(0, 120)
        val out = ArrayList<Trigger>()
        val today0 = startOfDay(nowMillis)
        for (offset in 0..lookaheadDays) {
            val dayStart = today0 + offset * 86_400_000L
            val week = ScheduleRepo.weekOfMillis(dayStart)
            val dayIdx = ScheduleRepo.dayIndexOfMillis(dayStart)
            courses.asSequence()
                .filter { it.weeks.contains(week) && it.day == dayIdx + 1 }
                .forEach { c ->
                    val startMin = ScheduleRepo.sectionStartMin(c.section)
                    val at = dayStart + (startMin - lead) * 60_000L
                    if (at > nowMillis) {
                        out.add(
                            Trigger(
                                atMillis = at,
                                courseName = c.name,
                                room = c.room,
                                startMin = startMin,
                                endMin = ScheduleRepo.courseEndMin(c),
                                dayIndex = dayIdx
                            )
                        )
                    }
                }
        }
        return out.sortedBy { it.atMillis }
    }

    fun clock(minutes: Int): String = "%d:%02d".format(minutes / 60, minutes % 60)

    /** 通知标题/正文 */
    fun notificationText(trigger: Trigger, leadMinutes: Int): Pair<String, String> {
        val title = if (leadMinutes <= 0) "该上课了" else "还有 $leadMinutes 分钟上课"
        val body = "${trigger.courseName} · ${trigger.room.ifEmpty { "地点待定" }} · " +
            "${clock(trigger.startMin)}-${clock(trigger.endMin)}"
        return title to body
    }
}
