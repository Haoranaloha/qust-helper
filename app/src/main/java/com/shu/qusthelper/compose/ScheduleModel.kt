package com.shu.qusthelper.compose

import com.shu.qusthelper.WeekParser
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** 一门课（已经落到位次：某周的第几天、第几大节） */
data class Course(
    val name: String,
    val room: String,
    val teacher: String,
    val weeksText: String,
    val weeks: Set<Int>,
    val day: Int,        // 1..7
    val fromJc: Int,     // 1..10
    val toJc: Int,
    val manual: Boolean = false   // true = 自己加的课（补课/调课）
) {
    val section: Int get() = (fromJc - 1) / 2      // 0..4（5 大节）
    /** 这节课到第几大节结束：「1-4节」这种连上四节的课要占 2 个大节 */
    val endSection: Int get() = ((maxOf(fromJc, toJc) - 1) / 2).coerceIn(section, 4)
    /** 占几个大节：1 = 普通两节连上；2 = 四节连上（1-4 / 5-8） */
    val sectionSpan: Int get() = endSection - section + 1
    /** 第 sec 个大节要不要画这节课（含连上的后半段） */
    fun coversSection(sec: Int): Boolean = sec in section..endSection
    /** 是否跨大节（一格画不下的那种） */
    val multiSection: Boolean get() = sectionSpan > 1
}

object ScheduleRepo {

    /** 节次作息（2026-10 起全校统一，每节 45 分钟） */
    val timeTable: List<Triple<String, String, String>> = listOf(
        Triple("第1节", "8:00", "8:45"),
        Triple("第2节", "8:55", "9:40"),
        Triple("第3节", "10:00", "10:45"),
        Triple("第4节", "10:55", "11:40"),
        Triple("第5节", "13:30", "14:15"),
        Triple("第6节", "14:25", "15:10"),
        Triple("第7节", "15:30", "16:15"),
        Triple("第8节", "16:25", "17:10"),
        Triple("第9节", "18:00", "18:45"),
        Triple("第10节", "18:55", "19:40")
    )

    private fun firstDayOfTerm(): Calendar {
        val xnm = com.shu.qusthelper.Term.current().xnm.toInt()
        val base = Calendar.getInstance().apply {
            set(xnm, Calendar.AUGUST, 25, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        while (base.get(Calendar.DAY_OF_WEEK) != Calendar.MONDAY) {
            base.add(Calendar.DAY_OF_YEAR, 1)
        }
        return base
    }

    /** 当前教学周（第 1 周 = 8/25 所在周的周一） */
    fun currentWeek(maxWeek: Int = 18): Int = try {
        val now = Calendar.getInstance()
        val base = firstDayOfTerm()
        if (now.before(base)) 1
        else (((now.timeInMillis - base.timeInMillis) / 86_400_000L).toInt() / 7 + 1).coerceIn(1, maxWeek)
    } catch (_: Exception) { 1 }

    /** 今天是不是这一学期里（用于高亮"今天"那一列） */
    fun todayInTerm(): Boolean = try {
        !Calendar.getInstance().before(firstDayOfTerm())
    } catch (_: Exception) { false }

    /** 第 week 周第 dayIndex(0=周一) 天的日期，如 "9/30" */
    fun dateOf(week: Int, dayIndex: Int): String = try {
        val c = Calendar.getInstance().apply { set(Term0.year, Calendar.SEPTEMBER, 1, 0, 0, 0) }
        while (c.get(Calendar.DAY_OF_WEEK) != Calendar.MONDAY) c.add(Calendar.DAY_OF_YEAR, -1)
        c.add(Calendar.DAY_OF_YEAR, (week - 1) * 7 + dayIndex)
        SimpleDateFormat("M/d", Locale.CHINA).format(c.time)
    } catch (_: Exception) { "" }

    /** 表头用：今天的星期下标（0=周一），不在学期内返回 -1 */
    fun todayIndex(): Int =
        if (todayInTerm()) (Calendar.getInstance().get(Calendar.DAY_OF_WEEK) + 5) % 7 else -1

    private object Term0 {
        val year: Int get() = com.shu.qusthelper.Term.current().xnm.toInt()
    }

    /** 第 1 周周一的 0 点（毫秒） */
    fun termStartMillis(): Long = firstDayOfTerm().timeInMillis

    /** 第 week 周第 dayIndex(0=周一) 天 0 点（毫秒） */
    fun dayStartMillis(week: Int, dayIndex: Int): Long =
        termStartMillis() + ((week - 1) * 7L + dayIndex) * 86_400_000L

    /**
     * 某个时刻属于第几周。注意不要往下夹到 1：
     * 开学之前（甚至更早的月份）算出来是 0 或负数，这样"按周匹配课程"才不会误命中第 1 周。
     */
    fun weekOfMillis(t: Long): Int {
        val days = ((t - termStartMillis()) / 86_400_000L).toInt()
        val week = Math.floorDiv(days, 7) + 1
        return if (week > 25) 25 else week
    }

    /** 某个时刻是周几（0=周一） */
    fun dayIndexOfMillis(t: Long): Int {
        val c = java.util.Calendar.getInstance().apply { timeInMillis = t }
        return (c.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7
    }

    /** 解析教务课表 JSON */
    fun parseCourses(kbJson: String?): List<Course> {
        if (kbJson.isNullOrBlank()) return emptyList()
        val out = ArrayList<Course>()
        try {
            val arr = JSONObject(kbJson).optJSONArray("kbList") ?: return emptyList()
            for (i in 0 until arr.length()) {
                try {
                    val o = arr.getJSONObject(i)
                    val weeks = WeekParser.parseWeeks(o.optString("zcd"))
                    if (weeks.isEmpty()) continue
                    val jcText = o.optString("jcor", o.optString("jcs", "1"))
                    val nums = Regex("\\d+").findAll(jcText).map { it.value.toInt() }.toList()
                    val from = nums.firstOrNull() ?: continue
                    val to = nums.getOrNull(1) ?: from
                    val day = o.optInt("xqj", 1)
                    if (day !in 1..7) continue
                    out.add(
                        Course(
                            name = o.optString("kcmc", "?"),
                            room = o.optString("cdmc", "").replace("未排地点", "待定"),
                            teacher = o.optString("xm", ""),
                            weeksText = o.optString("zcd", ""),
                            weeks = weeks,
                            day = day,
                            fromJc = from,
                            toJc = to
                        )
                    )
                } catch (_: Exception) {}
            }
        } catch (_: Exception) {}
        return out
    }

    // ───────── 今日 / 下一节 ─────────

    /** "8:00" → 480 */
    fun parseClock(t: String): Int {
        val parts = t.split(":")
        val h = parts.getOrNull(0)?.toIntOrNull() ?: return -1
        val m = parts.getOrNull(1)?.toIntOrNull() ?: 0
        return h * 60 + m
    }

    /** 该大节的开始分钟 / 结束分钟 */
    fun sectionStartMin(section: Int): Int = parseClock(timeTable[(section * 2).coerceIn(0, 9)].second)
    fun sectionEndMin(section: Int): Int = parseClock(timeTable[(section * 2 + 1).coerceIn(0, 9)].third)

    /** 这节课真正下课的时间：四节连上的课要算到最后一大节（1-4 节 → 11:40） */
    fun courseEndMin(course: Course): Int = sectionEndMin(course.endSection)

    /** 第 week 周第 day(1..7) 天的课，按节次升序 */
    fun coursesOn(courses: List<Course>, week: Int, day: Int): List<Course> =
        courses.filter { it.weeks.contains(week) && it.day == day }
            .sortedBy { it.fromJc }

    /** 当前正在上 / 马上要上的课 */
    data class NextUp(
        val course: Course,
        val startMin: Int,
        val endMin: Int,
        val ongoing: Boolean,
        val minutes: Int          // 正在进行=还剩多少分钟；未开始=还有多少分钟
    )

    /**
     * 找下一节。正在上课优先返回（ongoing=true），
     * 都上完了 / 今天没课返回 null。
     */
    fun nextUpcoming(courses: List<Course>, week: Int, day: Int, nowMin: Int): NextUp? {
        val today = coursesOn(courses, week, day)
        if (today.isEmpty()) return null
        today.firstOrNull { c -> nowMin in sectionStartMin(c.section)..courseEndMin(c) }
            ?.let { c ->
                val e = courseEndMin(c)
                return NextUp(c, sectionStartMin(c.section), e, true, (e - nowMin).coerceAtLeast(0))
            }
        val next = today.firstOrNull { sectionStartMin(it.section) > nowMin } ?: return null
        val s = sectionStartMin(next.section)
        return NextUp(next, s, courseEndMin(next), false, (s - nowMin).coerceAtLeast(0))
    }

    /** 今天还剩几节课（未开始的） */
    fun remainingToday(courses: List<Course>, week: Int, day: Int, nowMin: Int): Int =
        coursesOn(courses, week, day).count { courseEndMin(it) >= nowMin }

    /** 马卡龙配色（按课名稳定取色） */
    private val palette = intArrayOf(
        // 16 种马卡龙浅色，色相尽量拉开，避免两门不同的课撞成一样
        0xFFFFD9C9.toInt(), 0xFFC9E4FF.toInt(), 0xFFD9F2D0.toInt(), 0xFFF5D0FE.toInt(),
        0xFFFFE7A3.toInt(), 0xFFCDE9E4.toInt(), 0xFFFFD1DC.toInt(), 0xFFE0DAFF.toInt(),
        0xFFD7F0FF.toInt(), 0xFFE8E2C8.toInt(), 0xFFF2D8C2.toInt(), 0xFFCCE8D5.toInt(),
        0xFFE3D5F5.toInt(), 0xFFFFD6B0.toInt(), 0xFFC7E0F0.toInt(), 0xFFF0E0A8.toInt()
    )

    fun colorFor(name: String): Int {
        var h = 7
        for (ch in name) h = h * 31 + ch.code
        return palette[Math.abs(h) % palette.size]
    }
}
