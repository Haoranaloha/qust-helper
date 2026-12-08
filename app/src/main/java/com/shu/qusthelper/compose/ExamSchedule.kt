package com.shu.qusthelper.compose

import java.util.Calendar
import java.util.Locale

/**
 * 把教务的考试安排（`AcademicParser.parseExams`）换算成「第几周 / 周几 / 第几大节」，
 * 好塞进课表网格里一起看。
 *
 * 考试时间是教务给的字符串，如 `2026-12-25(14:30-16:30)`：
 * - 日期按学期第一周周一算周次（和课表同一口径），落在 1~18 周之外的不进课表；
 * - 节次取「开始时间落在哪个大节」：14:30 → 5-6 节（第 3 大节），9:00 → 1-2 节。
 */
data class ExamBlock(
    val exam: ExamItem,
    val week: Int,
    val day: Int,       // 1..7（周一=1）
    val section: Int,   // 0..4（大节下标）
    val startMin: Int,
    val endMin: Int
) {
    /** 界面用：09:00-11:00 */
    val timeText: String
        get() = "%02d:%02d-%02d:%02d".format(
            Locale.CHINA,
            startMin / 60, startMin % 60, endMin / 60, endMin % 60
        )
}

object ExamSchedule {

    private val WHEN = Regex(
        """(\d{4})-(\d{1,2})-(\d{1,2})\D{0,4}(\d{1,2}):(\d{2})\D{0,4}(\d{1,2}):(\d{2})"""
    )

    data class Moment(
        val year: Int,
        val month: Int,   // 1..12
        val day: Int,
        val startMin: Int,
        val endMin: Int
    )

    /** 解析考试时间字符串；不合规一律返回 null（不猜） */
    fun parseMoment(text: String): Moment? {
        val m = WHEN.find(text) ?: return null
        val (y, mo, d, h1, m1, h2, m2) = m.destructured
        val year = y.toIntOrNull() ?: return null
        val month = mo.toIntOrNull() ?: return null
        val day = d.toIntOrNull() ?: return null
        val sh = h1.toIntOrNull() ?: return null
        val sm = m1.toIntOrNull() ?: return null
        val eh = h2.toIntOrNull() ?: return null
        val em = m2.toIntOrNull() ?: return null
        if (year !in 2000..2100) return null
        if (month !in 1..12) return null
        if (day !in 1..31) return null
        if (sh !in 0..23 || eh !in 0..23) return null
        if (sm !in 0..59 || em !in 0..59) return null
        // 防止 2026-13-45 这种被 Calendar 自动进位成合法日期
        val c = Calendar.getInstance().apply {
            clear()
            set(year, month - 1, day)
        }
        if (c.get(Calendar.YEAR) != year ||
            c.get(Calendar.MONTH) != month - 1 ||
            c.get(Calendar.DAY_OF_MONTH) != day
        ) return null
        val startMin = sh * 60 + sm
        val endMin = eh * 60 + em
        if (endMin <= startMin) return null
        return Moment(year, month, day, startMin, endMin)
    }

    /** 开始时间落在哪个大节（8:00 / 10:00 / 13:30 / 15:30 / 18:00 起） */
    fun sectionOf(startMin: Int): Int {
        var hit = 0
        for (s in 0..4) {
            if (startMin >= ScheduleRepo.sectionStartMin(s)) hit = s
        }
        return hit
    }

    /** 第 week 周第 dayIndex(0=周一) 天 0 点 */
    private fun dayStart(year: Int, month: Int, day: Int): Long =
        Calendar.getInstance().apply {
            clear()
            set(year, month - 1, day)
        }.timeInMillis

    /**
     * @param termStartMillis 第 1 周周一的 0 点；生产传 `ScheduleRepo.termStartMillis()`，
     *                        测试传固定值，避免依赖今天几号。
     */
    fun blocks(
        exams: List<ExamItem>,
        termStartMillis: Long = ScheduleRepo.termStartMillis(),
        maxWeek: Int = 18
    ): List<ExamBlock> {
        val out = ArrayList<ExamBlock>()
        for (e in exams) {
            val mo = parseMoment(e.time) ?: continue
            val start = dayStart(mo.year, mo.month, mo.day)
            val days = ((start - termStartMillis) / 86_400_000L).toInt()
            val week = Math.floorDiv(days, 7) + 1
            if (week !in 1..maxWeek) continue
            val cal = Calendar.getInstance().apply { timeInMillis = start }
            val dayIdx = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7   // 0=周一
            out.add(
                ExamBlock(
                    exam = e,
                    week = week,
                    day = dayIdx + 1,
                    section = sectionOf(mo.startMin),
                    startMin = mo.startMin,
                    endMin = mo.endMin
                )
            )
        }
        return out.sortedWith(compareBy({ it.week }, { it.day }, { it.startMin }))
    }
}
