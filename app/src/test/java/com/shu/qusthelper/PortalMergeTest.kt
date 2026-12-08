package com.shu.qusthelper

import com.shu.qusthelper.compose.ScheduleRepo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 门户数据要转成教务格式的 kbList 才能复用界面/小组件/提醒，
 * 这里用真实门户接口的返回结构验证转换。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PortalMergeTest {

    private fun c(id: String, name: String, room: String, teacher: String, sec: Int, day: Int, span: Int) =
        PortalClient.PortalCourse(id, name, teacher, room, sec, day, span)

    @Test
    fun weeksCollapseIntoRanges() {
        assertEquals("1-3,5-6", PortalClient.weeksText(listOf(1, 2, 3, 5, 6)))
        assertEquals("10", PortalClient.weeksText(listOf(10)))
        assertEquals("1-16", PortalClient.weeksText((1..16).toList()))
        assertEquals("1-2,4,6-7", PortalClient.weeksText(listOf(1, 2, 4, 6, 7)))
    }

    @Test
    fun twoWeeksMergeIntoWeekRange() {
        // 真实第 10 周数据（门户 /portalApi/v1/course/timetable?week=10）
        val week10 = listOf(
            c("D205062700", "过程设备机械基础", "2教117", "李涛", 3, 1, 2),
            c("D201010112", "化工原理A2", "3教202", "王晓红", 3, 2, 2)
        )
        // 第 11 周同一门课 + 多一门只出现一周的
        val week11 = week10 + c("D201021800", "化工安全与环保", "3教206", "王凌云", 7, 3, 2)

        val json = PortalClient.mergeToKbJson(mapOf(10 to week10, 11 to week11))
        val courses = ScheduleRepo.parseCourses(json)

        assertEquals("三门课（两门跨两周 + 一门单周）", 3, courses.size)
        val shebei = courses.first { it.name == "过程设备机械基础" }
        assertEquals("10-11", shebei.weeksText)
        assertEquals(listOf(10, 11), shebei.weeks.sorted())
        assertEquals(1, shebei.day)
        assertEquals(3, shebei.fromJc)
        assertEquals(4, shebei.toJc)
        assertEquals("2教117", shebei.room)
        assertEquals("李涛", shebei.teacher)

        val anquan = courses.first { it.name == "化工安全与环保" }
        assertEquals("11", anquan.weeksText)
        assertEquals(7, anquan.fromJc)
        assertEquals(8, anquan.toJc)
    }

    @Test
    fun fourPeriodPortalCourseKeepsFullPeriodRange() {
        // 门户 timetable 的 section 是「第几节」、span 是节数：第1节起连上4节 = 1-4 节，占两个大节
        val json = PortalClient.mergeToKbJson(
            mapOf(12 to listOf(c("D201021800", "化工安全与环保", "3教201", "王凌云", 1, 7, 4)))
        )
        val course = ScheduleRepo.parseCourses(json).single()
        assertEquals(1, course.fromJc)
        assertEquals(4, course.toJc)
        assertEquals("1-4 节要占第 0、1 两个大节", 2, course.sectionSpan)
        assertTrue(course.coversSection(1))
    }

    @Test
    fun producedJsonUsesJiaowuFieldNames() {
        val json = PortalClient.mergeToKbJson(
            mapOf(1 to listOf(c("X", "化工热力学（双语）", "1教401", "钟立梅", 5, 3, 2)))
        )
        assertTrue("必须包一层 kbList", json.contains("\"kbList\""))
        for (field in listOf("kcmc", "cdmc", "xm", "xqj", "jcor", "zcd")) {
            assertTrue("缺少教务字段 $field", json.contains("\"$field\""))
        }
    }

    @Test
    fun emptyInputGivesEmptyKbList() {
        val courses = ScheduleRepo.parseCourses(PortalClient.mergeToKbJson(emptyMap()))
        assertTrue(courses.isEmpty())
    }
}
