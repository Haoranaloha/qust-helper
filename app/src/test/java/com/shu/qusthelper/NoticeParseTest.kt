package com.shu.qusthelper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 通知公告解析：用两个真实页面存下来的 HTML 做夹具。
 * 页面改版时这里会先炸，不会等用户发现列表空了。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class NoticeParseTest {

    private fun load(name: String): String =
        javaClass.classLoader!!.getResourceAsStream(name)!!.bufferedReader().readText()

    @Test
    fun jwcListParses() {
        val list = NoticeSource.parseJw(load("notice_jw.html"))
        assertTrue("教务处应该解析出多条通知，实际 ${list.size}", list.size >= 10)
        val first = list.first()
        assertTrue("标题不能为空", first.title.isNotBlank())
        assertTrue("链接必须是完整 URL：${first.url}", first.url.startsWith("http"))
        assertTrue("日期格式必须是 yyyy-MM-dd：${first.date}", Regex("""\d{4}-\d{2}-\d{2}""").matches(first.date))
        assertEquals("教务处", first.source)
        assertTrue("标题不该再带 HTML 标签", !first.title.contains("<"))
    }

    @Test
    fun schoolListParses() {
        val list = NoticeSource.parseWww(load("notice_www.html"))
        assertTrue("官网应该解析出多条通知，实际 ${list.size}", list.size >= 5)
        val n = list.first()
        assertTrue(n.title.isNotBlank())
        assertTrue(n.url.startsWith("https://www.qust.edu.cn/"), )
        assertTrue("日期要补零：${n.date}", Regex("""\d{4}-\d{2}-\d{2}""").matches(n.date))
        assertEquals("学校官网", n.source)
    }

    @Test
    fun collegeListParses() {
        val list = NoticeSource.parseHg(load("notice_hg.html"))
        assertTrue("化工学院应该解析出通知，实际 ${list.size}", list.size >= 5)
        val n = list.first()
        assertTrue(n.title.isNotBlank())
        assertTrue("链接要拼成完整地址：${n.url}", n.url.startsWith("https://hg.qust.edu.cn/info/"))
        assertEquals("化工学院", n.source)
        assertTrue("日期格式：${n.date}", Regex("""\d{4}-\d{2}-\d{2}""").matches(n.date))
    }

    @Test
    fun emptyOrBrokenHtmlIsSafe() {
        assertEquals(0, NoticeSource.parseJw(null).size)
        assertEquals(0, NoticeSource.parseJw("").size)
        assertEquals(0, NoticeSource.parseJw("<html><body>页面改版了</body></html>").size)
        assertEquals(0, NoticeSource.parseWww("garbage").size)
        assertEquals(0, NoticeSource.parseHg("<html>改版了</html>").size)
    }

    @Test
    fun keywordsPickImportantNotices() {
        val list = listOf(
            NoticeSource.Notice("关于2026-2027学年第二学期选课的通知", "http://x", "2026-11-01", "教务处"),
            NoticeSource.Notice("学校举办运动会", "http://y", "2026-10-30", "学校官网"),
            NoticeSource.Notice("全国大学英语四六级考试报名", "http://z", "2026-10-29", "教务处")
        )
        val hits = NoticeSource.hits(list)
        assertEquals(2, hits.size)
        assertTrue(hits.any { it.title.contains("选课") })
        assertTrue(hits.any { it.title.contains("四六级") })
    }
}
