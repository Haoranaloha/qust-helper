package com.shu.qusthelper

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.shu.qusthelper.compose.AcademicParser
import com.shu.qusthelper.compose.ScheduleRepo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 演示模式：开关本身 + 内置数据必须能被真实的解析器吃下去。
 * 关键点：演示数据的 JSON 结构和教务接口一致，否则界面会空着 —— 这里就是在守这条线。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DemoModeTest {

    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun toggleRoundTrip() {
        com.shu.qusthelper.DemoMode.set(ctx, false)
        assertFalse(com.shu.qusthelper.DemoMode.isOn(ctx))
        com.shu.qusthelper.DemoMode.set(ctx, true)
        assertTrue(com.shu.qusthelper.DemoMode.isOn(ctx))
        com.shu.qusthelper.DemoMode.set(ctx, false)
        assertFalse(com.shu.qusthelper.DemoMode.isOn(ctx))
    }

    @Test
    fun demoKbParsesToFullWeek() {
        val courses = ScheduleRepo.parseCourses(com.shu.qusthelper.DemoMode.kbJson())
        // 13 门课，全部周次 1-18，不应被解析丢弃
        assertEquals(13, courses.size)
        // 周一到周五都有课，且每天不止一节
        for (day in 1..5) {
            assertTrue("周 $day 没有课", courses.count { it.day == day } >= 1)
        }
        // 教室与教师不能是空字符串（界面上要显示）
        assertTrue(courses.all { it.room.isNotBlank() && it.teacher.isNotBlank() })
        // 每一门在第 1 周和第 18 周都必须排上（评审随便翻都有内容）
        assertTrue(courses.all { 1 in it.weeks && 18 in it.weeks })
    }

    @Test
    fun demoGradesParseWithGpa() {
        val grades = AcademicParser.parseGrades(com.shu.qusthelper.DemoMode.gradesJson())
        assertEquals(16, grades.size)
        val sum = AcademicParser.summary(grades)
        assertTrue("总学分应大于 0", sum.totalCredit > 0.0)
        assertTrue("平均绩点应在 0-5 之间", sum.avgGpa > 0.0 && sum.avgGpa <= 5.0)
        // 至少三个学期，界面的学期分组才有意义
        assertTrue(grades.map { it.termKey }.toSet().size >= 3)
    }

    @Test
    fun demoGradesProduceSaneInsight() {
        // 演示数据在成绩页必须能算出「学情分析」结论，否则演示视频里那块是空的
        val grades = com.shu.qusthelper.compose.AcademicParser.parseGrades(com.shu.qusthelper.DemoMode.gradesJson())
        val r = com.shu.qusthelper.compose.AcademicInsights.analyze(grades)
        assertTrue("演示数据应能算出最近学期绩点", r.currentTermGpa != null)
        assertTrue("演示数据应有 3 个以上学期", r.termGpas.size >= 3)
        assertTrue("应有结论文案", r.headline.isNotBlank())
        assertTrue(r.totalCredit > 0)
    }

    @Test
    fun demoExamsParse() {
        val exams = AcademicParser.parseExams(com.shu.qusthelper.DemoMode.examsJson())
        assertEquals(4, exams.size)
        assertTrue(exams.all { it.course.isNotBlank() && it.place.isNotBlank() && it.time.isNotBlank() })
    }

    @Test
    fun viewModelLoadsDemoCourseWhenDemoOn() {
        // 演示模式开启 + 库里没有任何真实课表 → ViewModel 必须直接把示例课表端上来
        ctx.getSharedPreferences("qust", Context.MODE_PRIVATE).edit()
            .remove("kb_json").putBoolean(com.shu.qusthelper.DemoMode.PREF, true).apply()
        val vm = com.shu.qusthelper.compose.ScheduleViewModel(
            ApplicationProvider.getApplicationContext<android.app.Application>()
        )
        assertEquals(13, vm.ui.courses.size)
        assertTrue("界面应认为已有数据", vm.ui.hasData)
        com.shu.qusthelper.DemoMode.set(ctx, false)
    }

    @Test
    fun demoFreeRoomsAreSortedAndPlausible() {
        for (day in 1..7) {
            for (sec in 0..4) {
                val rooms = com.shu.qusthelper.DemoMode.freeRooms(day, sec)
                assertTrue("周$day 第$sec 大节没有空教室", rooms.isNotEmpty())
                // 楼栋→教室号自然序：一教全部在前，其次二教，最后三教
                val buildings = rooms.map { it.third }
                assertEquals(buildings.sortedBy { listOf("一教", "二教", "三教").indexOf(it) }, buildings)
                // 同为同一栋楼时，教室号必须递增
                rooms.groupBy { it.third }.forEach { (_, list) ->
                    val nums = list.map { r -> Regex("\\d+").find(r.first)!!.value.toInt() }
                    assertEquals(nums.sorted(), nums)
                }
            }
        }
        // 同一节次固定输入 → 固定输出（没有随机，截图/演示可复现）
        assertEquals(
            com.shu.qusthelper.DemoMode.freeRooms(2, 1),
            com.shu.qusthelper.DemoMode.freeRooms(2, 1)
        )
    }
}
