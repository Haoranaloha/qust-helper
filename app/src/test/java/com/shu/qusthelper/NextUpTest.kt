package com.shu.qusthelper

import com.shu.qusthelper.compose.Course
import com.shu.qusthelper.compose.ScheduleRepo
import com.shu.qusthelper.widget.ScheduleWidget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「下一节 / 正在上」的判定逻辑。时间全部用手工构造的分钟数，不依赖跑测试的时刻。
 * 作息：1-2节 8:00-9:40，3-4节 10:00-11:40，5-6节 13:30-15:10，7-8节 15:30-17:10，9-10节 18:00-19:40
 */
class NextUpTest {

    private fun course(name: String, day: Int, from: Int, to: Int, room: String = "3教202") = Course(
        name = name, room = room, teacher = "某老师", weeksText = "1-18周",
        weeks = (1..18).toSet(), day = day, fromJc = from, toJc = to
    )

    private val mon = 1
    private val courses = listOf(
        course("传递过程原理", mon, 1, 2, "3教201"),
        course("专业英语", mon, 3, 4, "3教205"),
        course("化工安全与环保", mon, 7, 8, "3教206")
    )

    @Test
    fun beforeFirstClassReturnsFirstOneWithCountdown() {
        val n = ScheduleRepo.nextUpcoming(courses, 9, mon, 7 * 60)!!
        assertEquals("传递过程原理", n.course.name)
        assertEquals(false, n.ongoing)
        assertEquals(60, n.minutes)          // 7:00 → 8:00
        assertEquals(3, ScheduleRepo.remainingToday(courses, 9, mon, 7 * 60))
    }

    @Test
    fun duringClassReturnsOngoingWithRemainingMinutes() {
        val n = ScheduleRepo.nextUpcoming(courses, 9, mon, 8 * 60 + 20)!!   // 8:20
        assertEquals("传递过程原理", n.course.name)
        assertEquals(true, n.ongoing)
        assertEquals(80, n.minutes)          // 9:40 - 8:20
        assertEquals(3, ScheduleRepo.remainingToday(courses, 9, mon, 8 * 60 + 20))
    }

    @Test
    fun breakTimeReturnsNextClass() {
        val n = ScheduleRepo.nextUpcoming(courses, 9, mon, 9 * 60 + 50)!!   // 9:50 课间
        assertEquals("专业英语", n.course.name)
        assertEquals(false, n.ongoing)
        assertEquals(10, n.minutes)          // 10:00 - 9:50
    }

    @Test
    fun afterLastClassIsNull() {
        assertNull(ScheduleRepo.nextUpcoming(courses, 9, mon, 20 * 60 + 30))
        assertEquals(0, ScheduleRepo.remainingToday(courses, 9, mon, 20 * 60 + 30))
    }

    @Test
    fun dayWithoutClassesIsNull() {
        assertNull(ScheduleRepo.nextUpcoming(courses, 9, 6, 9 * 60))        // 周六
        assertEquals(0, ScheduleRepo.remainingToday(courses, 9, 6, 9 * 60))
    }

    @Test
    fun otherWeekDoesNotLeakCourses() {
        val onlyWeek3 = listOf(course("只在第3周", mon, 1, 2).copy(weeks = setOf(3)))
        assertNull(ScheduleRepo.nextUpcoming(onlyWeek3, 9, mon, 7 * 60))
        assertEquals("只在第3周", ScheduleRepo.nextUpcoming(onlyWeek3, 3, mon, 7 * 60)!!.course.name)
    }

    @Test
    fun clockParsingAndSectionBounds() {
        assertEquals(480, ScheduleRepo.parseClock("8:00"))
        assertEquals(1140, ScheduleRepo.parseClock("19:00"))
        assertEquals(-1, ScheduleRepo.parseClock("oops"))
        assertEquals(480, ScheduleRepo.sectionStartMin(0))
        assertEquals(580, ScheduleRepo.sectionEndMin(0))
        assertEquals(1080, ScheduleRepo.sectionStartMin(4))   // 9-10节 18:00
        assertEquals(1180, ScheduleRepo.sectionEndMin(4))     // 19:40
    }
}

/** 小组件四行文案的分支覆盖 */
class WidgetTextsTest {

    private fun course(name: String, day: Int, from: Int, to: Int) = Course(
        name = name, room = "3教202", teacher = "王晓红", weeksText = "1-18周",
        weeks = (1..18).toSet(), day = day, fromJc = from, toJc = to
    )

    private val courses = listOf(course("化工原理A2", 2, 1, 2))

    @Test
    fun emptySchedulePromptsToOpenApp() {
        val t = ScheduleWidget.textsFor(emptyList(), 9, 1, 8 * 60)
        assertEquals("还没有课表", t.title)
        assertTrue(t.name.contains("刷新"))
    }

    @Test
    fun classDayShowsNextWithCountdown() {
        val t = ScheduleWidget.textsFor(courses, 9, 1, 7 * 60)   // 周二 7:00
        assertTrue(t.title.startsWith("下一节"))
        assertEquals("8:00-9:40", t.time)
        assertEquals("化工原理A2", t.name)
        assertEquals("3教202 · 王晓红", t.room)
    }

    @Test
    fun ongoingClassShowsRemaining() {
        val t = ScheduleWidget.textsFor(courses, 9, 1, 8 * 60)   // 8:00 正在上
        assertEquals("正在上课", t.title)
        assertTrue(t.footer.contains("还剩"))
    }

    @Test
    fun finishedDayShowsDone() {
        val t = ScheduleWidget.textsFor(courses, 9, 1, 21 * 60)
        assertEquals("今天的课上完了", t.title)
        assertTrue(t.name.contains("收工"))
    }

    @Test
    fun dayWithoutClassShowsRest() {
        val t = ScheduleWidget.textsFor(courses, 9, 5, 9 * 60)    // 周六
        assertEquals("今天没课", t.title)
    }

    @Test
    fun vacationDayIsHandled() {
        val t = ScheduleWidget.textsFor(courses, 9, -1, 9 * 60)
        assertEquals("假期", t.title)
    }
}
