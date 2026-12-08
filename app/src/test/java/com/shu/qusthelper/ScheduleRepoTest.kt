package com.shu.qusthelper

import com.shu.qusthelper.compose.ScheduleRepo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 课表解析 / 周次计算 / 日期换算。
 * 走 Robolectric 是为了拿到真实的 org.json 实现（纯 JVM 下 android.jar 里的是抛异常的桩）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ScheduleRepoTest {

    private val sample = """
        {"kbList":[
          {"kcmc":"化工原理A2","cdmc":"3教202","xm":"王晓红","zcd":"1-16周","xqj":"2","jcor":"1-2"},
          {"kcmc":"传递过程原理","cdmc":"3教201","xm":"高飞","zcd":"1-3周,5-11周,13-16周","xqj":"3","jcor":"3-4"},
          {"kcmc":"化工安全与环保","cdmc":"未排地点","xm":"王凌云","zcd":"9-16周","xqj":"3","jcor":"9-10"}
        ]}
    """.trimIndent()

    @Test
    fun parseCoursesReadsNameRoomTeacherDayAndSection() {
        val courses = ScheduleRepo.parseCourses(sample)
        assertEquals(3, courses.size)

        val first = courses.first { it.name == "化工原理A2" }
        assertEquals("3教202", first.room)
        assertEquals("王晓红", first.teacher)
        assertEquals(2, first.day)
        assertEquals(1, first.fromJc)
        assertEquals(2, first.toJc)
        assertEquals(0, first.section)          // 1-2 节 → 第 0 大节

        val third = courses.first { it.name == "化工安全与环保" }
        assertEquals("待定", third.room)          // "未排地点" 要被替换
        assertEquals(4, third.section)           // 9-10 节 → 第 4 大节
    }

    @Test
    fun weekFilteringWorks() {
        val courses = ScheduleRepo.parseCourses(sample)
        val week1 = courses.filter { it.weeks.contains(1) }
        val week4 = courses.filter { it.weeks.contains(4) }
        val week9 = courses.filter { it.weeks.contains(9) }

        assertTrue("第1周应该有 2 门课（化工原理A2 / 传递过程原理）", week1.size == 2)
        assertTrue("第4周应该只剩 1 门（传递过程原理 4 周不排）", week4.size == 1)
        assertTrue("第9周应该 3 门都有", week9.size == 3)
    }

    @Test
    fun currentWeekAndDatesMatchRealTerm() {
        // 学期以 2026-08-31（8/25 所在周的周一）为第 1 周周一
        val w = ScheduleRepo.currentWeek()
        assertTrue("当前周应在 1..18 之间，实际 $w", w in 1..18)
        assertEquals("10/26", ScheduleRepo.dateOf(9, 0))   // 第9周周一
        assertEquals("11/1", ScheduleRepo.dateOf(9, 6))    // 第9周周日
        assertEquals("9/28", ScheduleRepo.dateOf(5, 0))    // 第5周周一
    }

    @Test
    fun emptyOrBrokenJsonDoesNotCrash() {
        assertTrue(ScheduleRepo.parseCourses(null).isEmpty())
        assertTrue(ScheduleRepo.parseCourses("").isEmpty())
        assertTrue(ScheduleRepo.parseCourses("{not json").isEmpty())
        assertTrue(ScheduleRepo.parseCourses("""{"kbList":[]}""").isEmpty())
    }

    @Test
    fun colorsAreStablePerCourseName() {
        val a1 = ScheduleRepo.colorFor("化工原理A2")
        val a2 = ScheduleRepo.colorFor("化工原理A2")
        assertEquals(a1, a2)
    }
}
