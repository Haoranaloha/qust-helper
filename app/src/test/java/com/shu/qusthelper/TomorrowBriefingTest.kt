package com.shu.qusthelper

import com.shu.qusthelper.compose.Course
import com.shu.qusthelper.compose.ScheduleRepo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar

/**
 * 每晚 22:00 的「明天上什么课」+ 22:00 闹钟的下一次触发时间。
 * 时间全部用 ScheduleRepo.dayStartMillis 现算，不写死周次（否则日期一滚就红）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TomorrowBriefingTest {

    private fun c(name: String, day: Int, from: Int, to: Int, room: String) = Course(
        name = name, room = room, teacher = "某老师", weeksText = "1-18周",
        weeks = (1..18).toSet(), day = day, fromJc = from, toJc = to
    )

    @Test
    fun summaryListsTomorrowsCoursesInOrder() {
        val courses = listOf(
            c("化工原理", 4, 1, 2, "3教201"),
            c("物理化学", 4, 5, 8, "2教315"),      // 5-8 节连上：结束要算 17:10
            c("今天的课", 3, 1, 2, "1教101")        // 今天的不该出现
        )
        val now = ScheduleRepo.dayStartMillis(5, 2)   // 第5周 周三 00:00
        val (title, body) = TomorrowNotifier.summary(courses, now)

        assertTrue("标题要写明天几节+第一节：$title", title.contains("明天（周四）2 节课"))
        assertTrue(title.contains("8:00 化工原理"))
        assertTrue("明细第一行带起止时间和教室：$body", body.startsWith("8:00-9:40  化工原理 @3教201"))
        assertTrue("四节连上的课结束是 17:10：$body", body.contains("13:30-17:10  物理化学 @2教315"))
        assertFalse("今天的不该出现在明天的通知里", body.contains("今天的课"))
    }

    @Test
    fun daysWithoutClassSaysRest() {
        val now = ScheduleRepo.dayStartMillis(5, 3)   // 周四 → 明天周五，课表里没有课
        val (title, body) = TomorrowNotifier.summary(emptyList(), now)
        assertTrue(title.contains("明天（周五）没课"))
        assertTrue(body.contains("休息"))
    }

    @Test
    fun weekendRollsOverCorrectly() {
        // 周六 → 明天是周日
        val now = ScheduleRepo.dayStartMillis(5, 5)
        val (title, _) = TomorrowNotifier.summary(
            listOf(c("周日实验", 7, 1, 4, "3教201")), now
        )
        assertTrue("周六晚上要提醒周日：$title", title.contains("明天（周日）"))
        assertTrue(title.contains("周日实验"))
    }

    @Test
    fun nextAlarmIsToday22BeforeTenPm() {
        val now = Calendar.getInstance().apply {
            set(2026, Calendar.NOVEMBER, 28, 9, 30, 15)
            set(Calendar.MILLISECOND, 123)
        }
        val at = Calendar.getInstance().apply { timeInMillis = NightSyncReceiver.nextTriggerAt(now) }
        assertEquals(2026, at.get(Calendar.YEAR))
        assertEquals(Calendar.NOVEMBER, at.get(Calendar.MONTH))
        assertEquals(28, at.get(Calendar.DAY_OF_MONTH))
        assertEquals(22, at.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, at.get(Calendar.MINUTE))
        assertEquals(0, at.get(Calendar.SECOND))
        assertEquals("毫秒必须清零，否则测试和闹钟都会差几百毫秒", 0, at.get(Calendar.MILLISECOND))
    }

    @Test
    fun nextAlarmRollsToTomorrowAfterTenPm() {
        val now = Calendar.getInstance().apply {
            set(2026, Calendar.NOVEMBER, 28, 22, 0, 1)   // 刚过 22:00:01
            set(Calendar.MILLISECOND, 0)
        }
        val at = Calendar.getInstance().apply { timeInMillis = NightSyncReceiver.nextTriggerAt(now) }
        assertEquals("过了 22 点就排到明天", 29, at.get(Calendar.DAY_OF_MONTH))
        assertEquals(22, at.get(Calendar.HOUR_OF_DAY))
    }
}
