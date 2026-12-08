package com.shu.qusthelper

import com.shu.qusthelper.compose.Course
import com.shu.qusthelper.compose.IcsExport
import com.shu.qusthelper.compose.ScheduleRepo
import com.shu.qusthelper.reminder.ReminderPlan
import com.shu.qusthelper.widget.ScheduleWidget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 四节连上的课（教务 jcor = "1-4" / "5-8"）。
 *
 * 以前只按 jcor 的第一个数字取大节，1-4 节的课只出现在「1-2」那一格、
 * 3-4 那一格是空的；下课时间/导出/提醒也都按 9:40 算。这里把这些口径全钉住。
 *
 * 真实数据来自 2026-2027-1 教务课表（第 12/16 周周日）：
 *   化工安全与环保   xqj=7 jcor="1-4" zcd=第12周
 *   化工原理实验A2  xqj=7 jcor="5-8" zcd=第16周
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MultiPeriodCourseTest {

    private val kb = """
        {"kbList":[
          {"kcmc":"化工安全与环保","cdmc":"3教201","xm":"王凌云","zcd":"第12周","xqj":"7","jcor":"1-4","jcs":"1-4","jc":"1-4节"},
          {"kcmc":"化工原理实验A2","cdmc":"化工楼B203","xm":"王溪溪","zcd":"第16周","xqj":"7","jcor":"5-8","jcs":"5-8","jc":"5-8节"}
        ]}
    """.trimIndent()

    private fun c(name: String, day: Int, from: Int, to: Int) = Course(
        name = name, room = "3教201", teacher = "王凌云", weeksText = "第12周",
        weeks = setOf(12), day = day, fromJc = from, toJc = to
    )

    @Test
    fun fourPeriodCourseSpansTwoBigSections() {
        val courses = ScheduleRepo.parseCourses(kb)
        assertEquals(2, courses.size)

        val safety = courses.first { it.name == "化工安全与环保" }
        assertEquals(1, safety.fromJc)
        assertEquals(4, safety.toJc)
        assertEquals("1-4 节从第 0 大节开始", 0, safety.section)
        assertEquals("1-4 节到第 1 大节结束（不是只占第 0 个）", 1, safety.endSection)
        assertEquals(2, safety.sectionSpan)
        assertTrue(safety.coversSection(0))
        assertTrue("3-4 那一格也要画出来", safety.coversSection(1))
        assertFalse(safety.coversSection(2))

        val lab = courses.first { it.name == "化工原理实验A2" }
        assertEquals(2, lab.section)     // 5-6 节 → 第 2 大节
        assertEquals(3, lab.endSection)  // 到 7-8 节 → 第 3 大节
        assertEquals(2, lab.sectionSpan)

        // 普通两节连上的课不受影响
        val plain = Course("物理化学", "2教315", "李", "1-18周", (1..18).toSet(), 1, 3, 4)
        assertEquals(1, plain.endSection)
        assertEquals(1, plain.sectionSpan)
    }

    @Test
    fun ongoingFourPeriodCourseDoesNotEndAtNineForty() {
        val courses = listOf(c("化工安全与环保", 7, 1, 4))
        // 10:30 —— 按老的 sectionEndMin(section) 口径这里已经「上完了」
        val n = ScheduleRepo.nextUpcoming(courses, 12, 7, 10 * 60 + 30)!!
        assertEquals("化工安全与环保", n.course.name)
        assertTrue("四节连上的课 10:30 还在上", n.ongoing)
        assertEquals(480, n.startMin)              // 1-4 节 8:00 开始
        assertEquals(700, n.endMin)                // 11:40 才下课（11*60+40）
        assertEquals(70, n.minutes)                // 11:40 - 10:30
        assertEquals(1, ScheduleRepo.remainingToday(courses, 12, 7, 10 * 60 + 30))
    }

    @Test
    fun icsExportUsesLastPeriodOfSpan() {
        val ics = IcsExport.build(listOf(c("化工安全与环保", 7, 1, 4)), "课表", alarmMinutes = 0)
        val start = Regex("DTSTART;TZID=Asia/Shanghai:(\\d{8}T\\d{6})").find(ics)!!.groupValues[1]
        assertEquals("08:00 上课", "080000", start.takeLast(6))
        val end = Regex("DTEND;TZID=Asia/Shanghai:(\\d{8}T\\d{6})").find(ics)!!.groupValues[1]
        assertEquals("11:40 下课（11-12 点不能只到 9:40）", "114000", end.takeLast(6))
        assertTrue(ics.contains("第1-4节"))
    }

    @Test
    fun reminderSaysWhenItReallyEnds() {
        // 周次覆盖整学期，保证未来 21 天里一定排得到这一节
        val allWeeks = c("化工安全与环保", 7, 1, 4)
            .copy(weeks = (1..25).toSet(), weeksText = "1-25周")
        val now = System.currentTimeMillis()
        val triggers = ReminderPlan.upcoming(listOf(allWeeks), now, 0, lookaheadDays = 21)
            .filter { it.courseName == "化工安全与环保" }
        assertTrue(triggers.isNotEmpty())
        val t = triggers.first()
        assertEquals(8 * 60, t.startMin)
        assertEquals("提醒文案里的下课时间也要是 11:40", 700, t.endMin)
    }

    @Test
    fun widgetTomorrowClockUsesBigSectionNotPeriodNumber() {
        // 明天（周一）第一节是 1-4 节的课：以前 sectionStartMin(fromJc=1) 会算成 10:00
        val courses = listOf(
            Course("化工安全与环保", "3教201", "王凌云", "1-18周", (1..18).toSet(), 1, 1, 4)
        )
        val t = ScheduleWidget.textsFor(courses, 9, 7, 20 * 60)   // 周日 20:00，明天周一
        assertTrue("小组件底部写着上课时间：${t.footer}", t.footer.contains("8:00"))
        assertFalse("不能写成 10:00：${t.footer}", t.footer.contains("10:00"))
    }
}
