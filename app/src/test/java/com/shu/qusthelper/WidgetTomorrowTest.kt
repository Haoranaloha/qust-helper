package com.shu.qusthelper

import com.shu.qusthelper.compose.Course
import com.shu.qusthelper.widget.ScheduleWidget
import org.junit.Assert.assertTrue
import org.junit.Test

/** 小组件底部要带上"明天几节 · 第一门"，方便一眼看明天 */
class WidgetTomorrowTest {

    private fun course(name: String, day: Int, from: Int, room: String = "3教201") = Course(
        name = name, room = room, teacher = "李涛", weeksText = "1-16",
        weeks = (1..16).toSet(), day = day, fromJc = from, toJc = from + 1
    )

    @Test
    fun footerMentionsTomorrow() {
        val courses = listOf(
            course("传递过程原理", 3, 1),
            course("化工原理A2", 4, 3)   // 明天
        )
        val t = ScheduleWidget.textsFor(courses, week = 10, dayIdx = 2, nowMin = 7 * 60) // 周三早上
        assertTrue("底部应该写上明天：「${t.footer}」", t.footer.contains("明天"))
        assertTrue("应该说明明天几节：「${t.footer}」", t.footer.contains("1 节"))
        assertTrue("应该带第一门课名：「${t.footer}」", t.footer.contains("化工原理A2"))
    }

    @Test
    fun noClassTomorrowSaysSo() {
        val courses = listOf(course("传递过程原理", 3, 1))
        val t = ScheduleWidget.textsFor(courses, week = 10, dayIdx = 2, nowMin = 7 * 60)
        assertTrue("明天没课时也要写清楚：「${t.footer}」", t.footer.contains("明天没课"))
    }

    @Test
    fun sundayWrapsToMonday() {
        // dayIdx=6 是周日，明天应该是周一
        val courses = listOf(course("周一早课", 1, 1))
        val t = ScheduleWidget.textsFor(courses, week = 10, dayIdx = 6, nowMin = 8 * 60)
        assertTrue("周日要看周一：「${t.footer}」", t.footer.contains("周一早课"))
    }
}
