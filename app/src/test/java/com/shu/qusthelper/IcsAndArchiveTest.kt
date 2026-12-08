package com.shu.qusthelper

import android.content.Context
import com.shu.qusthelper.compose.Course
import com.shu.qusthelper.compose.IcsExport
import com.shu.qusthelper.compose.ScheduleRepo
import com.shu.qusthelper.compose.TermArchive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import androidx.test.core.app.ApplicationProvider

/** 导出 .ics：周次压缩、VEVENT 数量、时间、转义、提醒 */
class IcsExportTest {

    private fun course(
        name: String, weeks: Set<Int>, day: Int, from: Int, to: Int,
        room: String = "3教202", teacher: String = "王晓红", manual: Boolean = false
    ) = Course(
        name = name, room = room, teacher = teacher, weeksText = weeks.joinToString(","),
        weeks = weeks, day = day, fromJc = from, toJc = to, manual = manual
    )

    @Test
    fun contiguousWeeksCollapseIntoRuns() {
        assertEquals(
            listOf(1..3, 5..11, 13..16),
            IcsExport.weekRuns(setOf(1, 2, 3, 5, 6, 7, 8, 9, 10, 11, 13, 14, 15, 16))
        )
        assertEquals(listOf(9..9), IcsExport.weekRuns(setOf(9)))
        assertTrue(IcsExport.weekRuns(emptySet()).isEmpty())
    }

    @Test
    fun oneEventPerRunWithRruleCount() {
        val c = course("传递过程原理", setOf(1, 2, 3, 5, 6, 7, 8, 9, 10, 11, 13, 14, 15, 16), day = 3, from = 3, to = 4)
        val ics = IcsExport.build(listOf(c), "2026-2027-1 课表", alarmMinutes = 10)

        assertEquals("三段连续周 → 3 个 VEVENT", 3, Regex("BEGIN:VEVENT").findAll(ics).count())
        assertTrue(ics.contains("RRULE:FREQ=WEEKLY;INTERVAL=1;COUNT=3"))
        assertTrue(ics.contains("RRULE:FREQ=WEEKLY;INTERVAL=1;COUNT=7"))
        assertTrue(ics.contains("RRULE:FREQ=WEEKLY;INTERVAL=1;COUNT=4"))
        assertTrue(ics.contains("BEGIN:VCALENDAR"))
        assertTrue(ics.contains("END:VCALENDAR"))
        assertTrue(ics.contains("TZID:Asia/Shanghai"))
        assertEquals("每个事件都要有提醒", 3, Regex("BEGIN:VALARM").findAll(ics).count())
    }

    @Test
    fun timesMatchSectionSchedule() {
        // 第1周周1第1-2节 = 8:00-9:40
        val c = course("化工原理A2", setOf(1), day = 1, from = 1, to = 2)
        val ics = IcsExport.build(listOf(c), "课表", alarmMinutes = 0)
        val termStart = ScheduleRepo.termStartMillis()
        val expectStart = java.text.SimpleDateFormat("yyyyMMdd'T'HHmmss", java.util.Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("Asia/Shanghai")
        }.format(java.util.Date(termStart + 8 * 60 * 60 * 1000L))
        assertTrue("DTSTART 不对：$ics", ics.contains("DTSTART;TZID=Asia/Shanghai:$expectStart"))
        assertTrue(ics.contains("DTEND;TZID=Asia/Shanghai:${expectStart.take(9)}094000"))
        assertEquals("不要提醒", 0, Regex("BEGIN:VALARM").findAll(ics).count())
    }

    @Test
    fun specialCharactersAreEscaped() {
        val c = course("课程,含逗号;分号", setOf(9), day = 2, from = 1, to = 2, room = "3教202,东")
        val ics = IcsExport.build(listOf(c), "课表")
        assertTrue(ics.contains("SUMMARY:课程\\,含逗号\\;分号"))
        assertTrue(ics.contains("LOCATION:3教202\\,东"))
    }

    @Test
    fun fileNameIsSafe() {
        assertEquals("qust-kebiao-2026-2027-1.ics", IcsExport.fileName("2026-2027-1"))
    }
}

/** 多学期存档 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TermArchiveTest {

    private fun prefs() =
        ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("qust", Context.MODE_PRIVATE)

    private val kbOld = """{"kbList":[{"kcmc":"旧课","cdmc":"1教101","xm":"李","zcd":"1-16周","xqj":"1","jcor":"1-2"}]}"""

    @Test
    fun archiveOnlyWhenTermChanges() {
        val p = prefs()
        p.edit().remove(TermArchive.KEY_ARCHIVE).remove(TermArchive.KEY_CURRENT_TERM).apply()

        // 第一次：只是记录当前学期，不归档
        assertTrue(!TermArchive.archiveIfTermChanged(p, "2026-2027-1", kbOld))
        // 同一学期再刷：不归档
        assertTrue(!TermArchive.archiveIfTermChanged(p, "2026-2027-1", kbOld))
        // 换学期：把旧的存下来
        assertTrue(TermArchive.archiveIfTermChanged(p, "2026-2027-2", kbOld))

        val list = TermArchive.archives(p)
        assertEquals(1, list.size)
        assertEquals("2026-2027-1", list[0].label)
        assertEquals(1, list[0].courseCount)
        assertEquals(kbOld, TermArchive.load(p, "2026-2027-1"))
    }

    @Test
    fun archivedCoursesCanBeParsed() {
        val p = prefs()
        TermArchive.save(p, "2025-2026-2", kbOld)
        val courses = ScheduleRepo.parseCourses(TermArchive.load(p, "2025-2026-2"))
        assertEquals(1, courses.size)
        assertEquals("旧课", courses[0].name)
        assertNotNull(TermArchive.load(p, "2025-2026-2"))
        assertNull(TermArchive.load(p, "1999-2000-1"))
    }

    @Test
    fun fileProviderIsDeclaredForSharing() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val authority = ctx.packageName + ".fileprovider"
        val info = ctx.packageManager.resolveContentProvider(authority, 0)
        assertNotNull("manifest 里没有声明 $authority，导出时 FileProvider 会崩", info)
    }

    @Test
    fun brokenArchiveDoesNotCrash() {
        val p = prefs()
        p.edit().putString(TermArchive.KEY_ARCHIVE, "{oops").apply()
        assertTrue(TermArchive.archives(p).isEmpty())
        assertNull(TermArchive.load(p, "x"))
        p.edit().remove(TermArchive.KEY_ARCHIVE).apply()
    }
}
