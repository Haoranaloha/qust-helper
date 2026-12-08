package com.shu.qusthelper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 自然语言查询的意图解析：这是“AI 感”最关键的一层，
 * 解析错一个条件就会给出一个错误答案，所以每条规则都要有对应用例。
 */
class RoomQueryParserTest {

    // 假设今天是周五(5)，当前第 10 周
    private fun p(text: String) = RoomQueryParser.parse(text, todayWeekday = 5, currentWeek = 10)

    @Test
    fun tonightSixtySevenJie() {
        val q = p("今晚六七节哪有空教室")
        assertEquals("今天=周五", 5, q.weekday)
        assertEquals("六七节 → 5-6、7-8 两个大节", listOf(2, 3), q.sections)
        assertNull(q.building)
        assertTrue(q.matched)
    }

    @Test
    fun tomorrowAfternoonAtThirdBuilding() {
        val q = p("明天下午三教有空的吗")
        assertEquals("明天=周六", 6, q.weekday)
        assertEquals("下午 → 5-8 节", listOf(2, 3), q.sections)
        assertEquals("1003", q.building)
    }

    @Test
    fun wednesdayMorningRange() {
        val q = p("周三上午一二节没课")
        assertEquals(3, q.weekday)
        assertEquals(listOf(0), q.sections)
        assertTrue(q.understood.contains("周三"))
    }

    @Test
    fun explicitWeekAndRangeWithDigits() {
        val q = p("第10周 周四 5-6 节 二教")
        assertEquals(10, q.week)
        assertEquals(4, q.weekday)
        assertEquals(listOf(2), q.sections)
        assertEquals("1002", q.building)
    }

    @Test
    fun weekAfterNextAndBuilding() {
        val q = p("第12周周三9-10节一教")
        assertEquals(12, q.week)
        assertEquals(3, q.weekday)
        assertEquals(listOf(4), q.sections)
        assertEquals("1001", q.building)
    }

    @Test
    fun nowFallsBackToTodayOnly() {
        val q = p("现在有空教室吗")
        assertEquals(5, q.weekday)
        assertTrue("没说节次就不该瞎猜", q.sections.isEmpty())
        assertTrue(q.matched)
    }

    @Test
    fun nothingRecognizableIsNotMatched() {
        val q = p("随便看看")
        assertFalse(q.matched)
        assertTrue(q.sections.isEmpty())
    }

    @Test
    fun sectionBitsMatchServerBitmask() {
        val q = p("周三 1-2 节")
        assertEquals(setOf(3), q.sectionBits())
        val q2 = p("周三 9-10 节")
        assertEquals(setOf(768), q2.sectionBits())
        val q3 = p("周三 3-4 节")
        assertEquals(setOf(12), q3.sectionBits())
    }

    @Test
    fun chineseNumeralsAboveTen() {
        val q = p("第十一周周二")
        assertEquals(11, q.week)
        assertEquals(2, q.weekday)
    }

    @Test
    fun fullWidthDigitsAreNormalized() {
        val q = p("第１０周周三３-４节")
        assertEquals(10, q.week)
        assertEquals(listOf(1), q.sections)
    }

    private fun assertNull(v: Any?) = assertTrue("应为 null，实际 $v", v == null)
}
