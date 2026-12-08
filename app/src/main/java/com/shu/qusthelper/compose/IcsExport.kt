package com.shu.qusthelper.compose

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 把课表导出成 .ics 日历文件（纯字符串生成，方便单测）。
 *
 * 周次有可能不连续（1-3周,5-11周,13-16周），所以按"连续段"拆成多个 VEVENT，
 * 每个 VEVENT 用 RRULE FREQ=WEEKLY;COUNT=段长度 表达，日历里显示才不会断档。
 */
object IcsExport {

    const val TZID = "Asia/Shanghai"

    /** 把周次集合压成连续段，如 [1,2,3,5,6] → [(1,3),(5,6)] */
    fun weekRuns(weeks: Set<Int>): List<IntRange> {
        if (weeks.isEmpty()) return emptyList()
        val sorted = weeks.sorted()
        val runs = ArrayList<IntRange>()
        var start = sorted[0]
        var prev = sorted[0]
        for (w in sorted.drop(1)) {
            if (w == prev + 1) {
                prev = w
            } else {
                runs.add(start..prev)
                start = w
                prev = w
            }
        }
        runs.add(start..prev)
        return runs
    }

    private fun esc(s: String): String = s
        .replace("\\", "\\\\")
        .replace(";", "\\;")
        .replace(",", "\\,")
        .replace("\n", "\\n")

    private fun stamp(millis: Long): String {
        val f = SimpleDateFormat("yyyyMMdd'T'HHmmss", Locale.US)
        f.timeZone = TimeZone.getTimeZone(TZID)
        return f.format(Date(millis))
    }

    private fun utcStamp(millis: Long): String {
        val f = SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.US)
        f.timeZone = TimeZone.getTimeZone("UTC")
        return f.format(Date(millis))
    }

    /**
     * @param courses 该学期的课（手动添加的课也算）
     * @param calendarName 日历名，一般是"2026-2027-1 课表"
     * @param alarmMinutes 提前多少分钟提醒；<=0 表示不加提醒
     */
    fun build(courses: List<Course>, calendarName: String, alarmMinutes: Int = 10): String {
        val sb = StringBuilder()
        val now = utcStamp(System.currentTimeMillis())
        sb.append("BEGIN:VCALENDAR\r\n")
        sb.append("VERSION:2.0\r\n")
        sb.append("PRODID:-//xiaoqin//QUST schedule//CN\r\n")
        sb.append("CALSCALE:GREGORIAN\r\n")
        sb.append("METHOD:PUBLISH\r\n")
        sb.append("X-WR-CALNAME:").append(esc(calendarName)).append("\r\n")
        sb.append("BEGIN:VTIMEZONE\r\n")
        sb.append("TZID:").append(TZID).append("\r\n")
        sb.append("BEGIN:STANDARD\r\n")
        sb.append("DTSTART:19700101T000000\r\n")
        sb.append("TZOFFSETFROM:+0800\r\n")
        sb.append("TZOFFSETTO:+0800\r\n")
        sb.append("TZNAME:CST\r\n")
        sb.append("END:STANDARD\r\n")
        sb.append("END:VTIMEZONE\r\n")

        var seq = 0
        courses.sortedWith(compareBy({ it.day }, { it.fromJc }, { it.name })).forEach { c ->
            val runs = weekRuns(c.weeks)
            if (runs.isEmpty()) return@forEach
            val startMin = ScheduleRepo.sectionStartMin(c.section)
            val endMin = ScheduleRepo.courseEndMin(c)
            runs.forEach { run ->
                seq++
                val firstDayStart = ScheduleRepo.dayStartMillis(run.first, c.day - 1)
                val startAt = firstDayStart + startMin * 60_000L
                val endAt = firstDayStart + endMin * 60_000L
                val desc = buildString {
                    append("第${c.fromJc}-${c.toJc}节")
                    if (c.teacher.isNotEmpty()) append(" · ").append(c.teacher)
                    if (c.weeksText.isNotEmpty()) append(" · ").append(c.weeksText)
                    if (c.manual) append(" · 手动添加")
                }
                sb.append("BEGIN:VEVENT\r\n")
                sb.append("UID:xiaoqin-").append(seq).append('-')
                    .append(Integer.toHexString((c.name + run.first + c.day).hashCode()))
                    .append("@qusthelper\r\n")
                sb.append("DTSTAMP:").append(now).append("\r\n")
                sb.append("DTSTART;TZID=").append(TZID).append(':').append(stamp(startAt)).append("\r\n")
                sb.append("DTEND;TZID=").append(TZID).append(':').append(stamp(endAt)).append("\r\n")
                sb.append("RRULE:FREQ=WEEKLY;INTERVAL=1;COUNT=").append(run.count()).append("\r\n")
                sb.append("SUMMARY:").append(esc(c.name)).append("\r\n")
                if (c.room.isNotEmpty()) sb.append("LOCATION:").append(esc(c.room)).append("\r\n")
                sb.append("DESCRIPTION:").append(esc(desc)).append("\r\n")
                if (alarmMinutes > 0) {
                    sb.append("BEGIN:VALARM\r\n")
                    sb.append("TRIGGER:-PT").append(alarmMinutes).append("M\r\n")
                    sb.append("ACTION:DISPLAY\r\n")
                    sb.append("DESCRIPTION:").append(esc(c.name)).append(" 上课提醒\r\n")
                    sb.append("END:VALARM\r\n")
                }
                sb.append("END:VEVENT\r\n")
            }
        }
        sb.append("END:VCALENDAR\r\n")
        return sb.toString()
    }

    /** 导出文件名，如 qust-kebiao-2026-2027-1.ics */
    fun fileName(termLabel: String): String =
        "qust-kebiao-" + termLabel.replace("/", "-") + ".ics"
}
