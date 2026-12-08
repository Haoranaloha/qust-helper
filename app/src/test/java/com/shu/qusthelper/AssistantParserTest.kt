package com.shu.qusthelper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 小勤助手的意图解析：把「用户说的那句话」钉死成可断言的意图 + 条件。
 * 这是整个「AI 助手」里唯一会听错的地方，所以用例写得最密。
 */
class AssistantParserTest {

    private val wed = 3      // 假设今天是周三
    private val week = 10

    private fun p(s: String) = AssistantParser.parse(s, wed, week)

    @Test
    fun `明天有课吗 - 识别成课表且算对星期`() {
        val q = p("明天有课吗")
        assertEquals(AssistantParser.Kind.SCHEDULE, q.kind)
        assertEquals(4, q.weekday)          // 周三的明天 = 周四
        assertTrue(q.matched)
    }

    @Test
    fun `今晚六七节哪有空教室 - 空教室+晚上两大节`() {
        val q = p("今晚六七节哪有空教室")
        assertEquals(AssistantParser.Kind.FREE_ROOM, q.kind)
        // 六七节 = 第6节 + 第7节 → 落在大节 5-6(下标2) 和 7-8(下标3)
        assertEquals(listOf(2, 3), q.sections)
        assertTrue(q.understood.isNotEmpty())
    }

    @Test
    fun `化工原理多少分 - 抽出课程名`() {
        val q = p("化工原理多少分")
        assertEquals(AssistantParser.Kind.GRADE, q.kind)
        assertEquals("化工原理", q.courseKey)
    }

    @Test
    fun `分析化学多少分 - 课程名里的分不能被切掉`() {
        val q = p("分析化学多少分")
        assertEquals(AssistantParser.Kind.GRADE, q.kind)
        assertEquals("分析化学", q.courseKey)
    }

    @Test
    fun `我绩点多少 - 绩点意图`() {
        val q = p("我绩点多少")
        assertEquals(AssistantParser.Kind.GPA, q.kind)
    }

    @Test
    fun `什么时候考试 - 考试意图`() {
        val q = p("什么时候考试")
        assertEquals(AssistantParser.Kind.EXAM, q.kind)
    }

    @Test
    fun `成绩怎么样 - 泛问成绩时没有课程名`() {
        val q = p("成绩怎么样")
        assertEquals(AssistantParser.Kind.GRADE, q.kind)
        assertNull(q.courseKey)
    }

    @Test
    fun `完全不相关的话 - 落到 UNKNOWN 而不是乱猜`() {
        val q = p("今天天气不错")
        assertEquals(AssistantParser.Kind.UNKNOWN, q.kind)
        assertTrue(!q.matched)
    }

    @Test
    fun `空字符串 - UNKNOWN`() {
        assertEquals(AssistantParser.Kind.UNKNOWN, p("   ").kind)
    }

    @Test
    fun `周三第10周5-6节二教 - 条件全抽出来`() {
        val q = p("第10周 周三 5-6 节 二教 有课吗")
        assertEquals(AssistantParser.Kind.SCHEDULE, q.kind)
        assertEquals(10, q.week)
        assertEquals(3, q.weekday)
        assertEquals(listOf(2), q.sections)       // 5-6 节
        assertEquals("1002", q.building)          // 二教
    }

    @Test
    fun `空教室示例话术全都能命中空教室意图`() {
        listOf(
            "今晚六七节哪有空教室",
            "明天下午三教有空的吗",
            "现在有空教室吗",
            "找个自习的地方"
        ).forEach {
            assertEquals(it, AssistantParser.Kind.FREE_ROOM, p(it).kind)
        }
    }
}
