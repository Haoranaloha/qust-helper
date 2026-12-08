package com.shu.qusthelper

import com.shu.qusthelper.compose.Countdown
import com.shu.qusthelper.compose.ExamItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar

class CountdownTest {

    private fun cal(y: Int, m: Int, d: Int) = Calendar.getInstance().apply {
        set(y, m - 1, d, 12, 0, 0)
    }

    @Test
    fun daysUntilCountsCorrectly() {
        val now = cal(2026, 11, 12)
        assertEquals("同一天应该是 0 天", 0, Countdown.daysUntil("2026-11-12", now))
        assertEquals("第二天是 1 天", 1, Countdown.daysUntil("2026-11-13", now))
        assertEquals("跨月 19 天", 19, Countdown.daysUntil("2026-12-01", now))
        assertEquals("已过是负数", -12, Countdown.daysUntil("2026-10-31", now))
    }

    @Test
    fun examTimeParsesDate() {
        assertEquals("2026-07-16", Countdown.examDate("2026-07-16(14:30-16:30)"))
        assertEquals("2026-07-06", Countdown.examDate("2026-7-6(8:00-10:00)"))
        assertNull(Countdown.examDate("时间待定"))
    }

    @Test
    fun nearestExamPicksSoonestUpcoming() {
        val now = cal(2026, 11, 12)
        val exams = listOf(
            ExamItem("过去那门", "2026-11-01(09:00-11:00)", "1教", "", "", "", ""),
            ExamItem("后天那门", "2026-11-14(09:00-11:00)", "2教", "", "", "", ""),
            ExamItem("下周那门", "2026-11-20(14:00-16:00)", "3教", "", "", "", "")
        )
        val nearest = exams.mapNotNull { e ->
            val d = Countdown.examDate(e.time) ?: return@mapNotNull null
            val days = Countdown.daysUntil(d, now) ?: return@mapNotNull null
            if (days >= 0) Triple(e, days, d) else null
        }.minByOrNull { it.second }
        assertNotNull(nearest)
        assertEquals("后天那门", nearest!!.first.course)
        assertEquals(2, nearest.second)
    }

    @Test
    fun badDateReturnsNull() {
        assertNull(Countdown.daysUntil(""))
        assertNull(Countdown.daysUntil("2026/11/12"))
        assertNull(Countdown.daysUntil("2026-13-45"))
    }
}
