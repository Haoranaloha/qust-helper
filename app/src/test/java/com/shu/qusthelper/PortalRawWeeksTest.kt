package com.shu.qusthelper

import com.shu.qusthelper.compose.ScheduleRepo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 门户页面里抓回来的原始接口响应（真实结构）→ 能直接变成 App 的课表。
 * 这条链路是校外唯一可用通道，必须钉死。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PortalRawWeeksTest {

    // 真实抓包：/portalApi/v1/course/timetable?week=10
    private val week10 = """
        {"code":0,"success":true,"data":{"week":10,"courses":[
          {"courseId":"D205062700","name":"过程设备机械基础","teacher":"李涛","room":"2教117","section":3,"day":1,"span":2},
          {"courseId":"D201010112","name":"化工原理A2","teacher":"王晓红","room":"3教202","section":3,"day":2,"span":2},
          {"courseId":"D201010112","name":"化工原理A2","teacher":"王晓红","room":"3教202","section":3,"day":4,"span":2},
          {"courseId":"D200000001","name":"传递过程原理","teacher":"高飞","room":"3教201","section":1,"day":3,"span":2},
          {"courseId":"D200000002","name":"高分子化工材料","teacher":"许军","room":"3教201","section":1,"day":4,"span":2},
          {"courseId":"D200000003","name":"专业英语（化工）","teacher":"段继海","room":"3教205","section":3,"day":3,"span":2},
          {"courseId":"D200000004","name":"化工热力学（双语）","teacher":"钟立梅","room":"1教401","section":5,"day":3,"span":2},
          {"courseId":"D200000004","name":"化工热力学（双语）","teacher":"钟立梅","room":"1教204","section":5,"day":4,"span":2}
        ]}}
    """.trimIndent()

    private val week11 = """
        {"code":0,"success":true,"data":{"week":11,"courses":[
          {"courseId":"D205062700","name":"过程设备机械基础","teacher":"李涛","room":"2教117","section":3,"day":1,"span":2}
        ]}}
    """.trimIndent()

    @Test
    fun realWeekJsonParses() {
        val list = PortalClient.parseTimetable(week10)
        assertNotNull(list)
        assertEquals(8, list!!.size)
        assertEquals("过程设备机械基础", list[0].name)
        assertEquals("2教117", list[0].room)
        assertEquals("李涛", list[0].teacher)
        assertEquals(3, list[0].section)
        assertEquals(1, list[0].day)
        assertEquals(2, list[0].span)
    }

    @Test
    fun unauthorizedJsonIsRejected() {
        assertEquals(null, PortalClient.parseTimetable("""{"code":401,"success":false,"msg":"请求未授权"}"""))
        assertEquals(null, PortalClient.parseTimetable("ERR:failed"))
        assertEquals(null, PortalClient.parseTimetable(""))
    }

    @Test
    fun twoWeeksBecomeOneSchedule() {
        val kb = PortalClient.mergeRawWeeks(linkedMapOf(10 to week10, 11 to week11))
        val courses = ScheduleRepo.parseCourses(kb)
        // 第 10 周 8 条 + 第 11 周 1 条（同一门课合并周次）
        assertEquals(8, courses.size)
        val shebei = courses.first { it.name == "过程设备机械基础" }
        assertEquals("10-11", shebei.weeksText)
        assertEquals(8, courses.count { it.weeks.contains(10) })
        assertEquals(1, courses.count { it.weeks.contains(11) })
    }

    @Test
    fun sameCourseDifferentRoomsStaysSeparate() {
        val courses = ScheduleRepo.parseCourses(PortalClient.mergeRawWeeks(mapOf(10 to week10)))
        val relixue = courses.filter { it.name == "化工热力学（双语）" }
        assertEquals("同一天两节不同教室要保留两条", 2, relixue.size)
        assertTrue(relixue.map { it.room }.containsAll(listOf("1教401", "1教204")))
    }
}
