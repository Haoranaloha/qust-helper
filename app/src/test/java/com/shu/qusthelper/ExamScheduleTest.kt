package com.shu.qusthelper

import com.shu.qusthelper.compose.ExamItem
import com.shu.qusthelper.compose.ExamSchedule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/** 考试进课表：日期→周次/周几、时间→大节，越界与坏数据不猜 */
class ExamScheduleTest {

    /** 2026-08-31 是第 1 周周一（和 ScheduleRepo.firstDayOfTerm 同口径） */
    private val termStart: Long = Calendar.getInstance().apply {
        clear()
        set(2026, Calendar.AUGUST, 31)
    }.timeInMillis

    private fun exam(time: String, course: String = "化工原理A2", place: String = "1教203") =
        com.shu.qusthelper.compose.ExamItem(
            course = course, time = time, place = place,
            campus = "四方校区", seat = "12", teacher = "王晓红", type = "笔试"
        )

    @Test
    fun decimalTimeMapsToWeekDayAndSection() {
        val blocks = ExamSchedule.blocks(
            listOf(exam("2026-12-20(09:00-11:00)"), exam("2026-12-25(14:30-16:30)")),
            termStart
        )
        assertEquals(2, blocks.size)
        // 12/20 是周日 → 第 16 周、周 7、第 1 大节
        assertEquals(16, blocks[0].week)
        assertEquals(7, blocks[0].day)
        assertEquals(0, blocks[0].section)
        // 12/25 是周五 → 第 17 周、周 5、14:30 落在 15:30 之前 → 第 3 大节（下标 2）
        assertEquals(17, blocks[1].week)
        assertEquals(5, blocks[1].day)
        assertEquals(2, blocks[1].section)
        assertEquals("14:30-16:30", blocks[1].timeText)
    }

    @Test
    fun examsOutsideTermAreDropped() {
        val blocks = ExamSchedule.blocks(
            listOf(exam("2026-07-16(14:30-16:30)"), exam("2027-03-01(09:00-11:00)")),
            termStart
        )
        assertTrue("学期外的考试不该进课表", blocks.isEmpty())
    }

    @Test
    fun badTimeIsIgnored() {
        assertNull(ExamSchedule.parseMoment("待定"))
        assertNull(ExamSchedule.parseMoment("2026-13-45(09:00-11:00)"))
        assertNull(ExamSchedule.parseMoment("2026-12-20(11:00-09:00)"))
        val blocks = ExamSchedule.blocks(listOf(exam("时间另行通知")), termStart)
        assertTrue(blocks.isEmpty())
    }

    @Test
    fun earlyMorningFallsInFirstSection() {
        assertEquals(0, ExamSchedule.sectionOf(7 * 60 + 30))
        assertEquals(0, ExamSchedule.sectionOf(8 * 60))
        assertEquals(1, ExamSchedule.sectionOf(10 * 60))
        assertEquals(2, ExamSchedule.sectionOf(13 * 60 + 30))
        assertEquals(4, ExamSchedule.sectionOf(19 * 60))
    }

    @Test
    fun blocksAreSortedByWeekThenDay() {
        val blocks = ExamSchedule.blocks(
            listOf(
                exam("2026-12-25(14:30-16:30)", course = "晚的"),
                exam("2026-12-20(09:00-11:00)", course = "早的")
            ),
            termStart
        )
        assertEquals(listOf("早的", "晚的"), blocks.map { it.exam.course })
    }
}
