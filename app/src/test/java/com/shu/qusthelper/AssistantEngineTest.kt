package com.shu.qusthelper

import com.shu.qusthelper.compose.Course
import com.shu.qusthelper.compose.ExamItem
import com.shu.qusthelper.compose.GradeItem
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 助手回答生成：拿固定的假数据把每条回答的「结论」钉住。
 * 断言只看结论里的关键事实（门数、分数、有没有降级提示），不锁死排版。
 */
class AssistantEngineTest {

    private val today = 3          // 周三
    private val week = 10
    private val term = "2026-2027-1"

    private val courses = listOf(
        Course("传递过程原理", "3教201", "高飞", "1-18周", (1..18).toSet(), day = 3, fromJc = 1, toJc = 2),
        Course("化工原理A2", "3教202", "王晓红", "1-18周", (1..18).toSet(), day = 3, fromJc = 3, toJc = 4),
        Course("高分子化工材料", "3教201", "许军", "1-16周", (1..16).toSet(), day = 4, fromJc = 1, toJc = 2)
    )

    private val grades = listOf(
        GradeItem("化工原理A2", "86", 4.0, 3.5, "2026-3", "2025-2026-1", "化工学院", "必修", "王晓红", true, 86.0),
        GradeItem("分析化学", "92", 3.0, 4.0, "2026-3", "2025-2026-1", "化工学院", "必修", "张老师", true, 92.0),
        GradeItem("大学物理", "58", 3.0, 0.0, "2025-12", "2025-2026-2", "理学院", "必修", "李老师", false, 58.0)
    )

    private val exams = listOf(
        ExamItem("化工原理A2", "2026-12-20(09:00-11:00)", "1教203", "四方校区", "12", "王晓红", "笔试"),
        ExamItem("大学物理", "2026-12-25(14:30-16:30)", "2教101", "四方校区", "", "李老师", "笔试")
    )

    private fun ask(text: String): AssistantEngine.Answer {
        val q = AssistantParser.parse(text, today, week)
        return AssistantEngine.answer(q, courses, grades, exams, today, week, term)
    }

    @Test
    fun `问明天的课 - 列出周四那门课`() {
        val a = ask("明天有课吗")
        assertTrue(a.title, a.title.contains("周四"))
        assertTrue(a.lines.toString(), a.lines.any { it.contains("高分子化工材料") })
    }

    @Test
    fun `问今天没课的日子 - 明确说没课而不是空白`() {
        val a = ask("周六有课吗")
        assertTrue(a.title, a.title.contains("没课"))
    }

    @Test
    fun `问单科成绩 - 命中课程和分数`() {
        val a = ask("化工原理多少分")
        assertTrue(a.title, a.title.contains("86") || a.lines.any { it.contains("86") })
        assertTrue(a.lines.toString(), a.lines.any { it.contains("化工原理A2") })
    }

    @Test
    fun `问不存在的课 - 不瞎编，说没找到`() {
        val a = ask("机械制图多少分")
        assertTrue(a.title, a.title.contains("没找到"))
    }

    @Test
    fun `问绩点 - 给出加权绩点且标注本地计算`() {
        val a = ask("我绩点多少")
        assertTrue(a.title, a.title.contains("平均绩点"))
        assertTrue(a.note.orEmpty(), a.note.orEmpty().contains("本地计算"))
        assertTrue(a.lines.toString(), a.lines.any { it.contains("不及格 1 门") })
    }

    @Test
    fun `问考试 - 列出考场`() {
        val a = ask("什么时候考试")
        assertTrue(a.lines.toString(), a.lines.any { it.contains("1教203") })
    }

    @Test
    fun `问空教室 - 回显理解结果并给跳转动作`() {
        val a = ask("今晚六七节哪有空教室")
        assertTrue(a.echo.orEmpty(), a.echo.orEmpty().contains("7-8"))
        assertTrue(a.action == "FREE_ROOM")
    }

    @Test
    fun `听不懂的话 - 给能问什么，不编答案`() {
        val a = ask("今天食堂吃什么")
        assertTrue(a.title, a.title.contains("答不了"))
        assertTrue(a.lines.isNotEmpty())
    }

    @Test
    fun `没有课表数据 - 提示去刷新而不是报错`() {
        val q = AssistantParser.parse("明天有课吗", today, week)
        val a = AssistantEngine.answer(q, emptyList(), emptyList(), emptyList(), today, week, term)
        assertTrue(a.title, a.title.contains("没有课表数据"))
    }
}
