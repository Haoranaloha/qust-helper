package com.shu.qusthelper

import com.shu.qusthelper.compose.CalendarSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 校历解析：用教务处真实页面（列表页 + 2026/2027 详情页）做 fixture。
 * 真实页面里校历就是一张 PNG，详情页正文里有 __local 路径。
 */
class CalendarSourceTest {

    private fun load(name: String): String =
        javaClass.classLoader!!.getResourceAsStream(name)!!.bufferedReader().readText()

    @Test
    fun listPageYieldsAcademicYears() {
        val list = CalendarSource.parseList(load("calendar_list.html"))
        assertTrue("应该解析出多个学年校历，实际 ${list.size}", list.size >= 5)
        val first = list.first()
        assertTrue("最新的应该是 2026/2027，实际 ${first.title}", first.title.contains("2026/2027"))
        assertEquals("2026/2027", first.year)
        assertTrue("链接要是完整 URL", first.url.startsWith("https://jw.qust.edu.cn/"))
        assertTrue("链接要指向 info 详情页", first.url.contains("/info/"))
    }

    @Test
    fun detailPageYieldsImageUrl() {
        val detail = load("calendar_detail.html")
        val url = CalendarSource.parseImageUrl(detail, "https://jw.qust.edu.cn/info/1037/9941.htm")
        assertNotNull("详情页里应该能取到校历图片", url)
        assertTrue("应该是教务处站内的 __local 图片，实际 $url", url!!.contains("__local"))
        assertTrue(url.startsWith("https://jw.qust.edu.cn/"))
        assertTrue(url.endsWith(".png") || url.endsWith(".jpg") || url.endsWith(".jpeg"))
    }

    @Test
    fun relativeImagePathIsResolvedAgainstDetailUrl() {
        val html = """<p><img src="../../__local/A/B/pic.png"/></p>"""
        val url = CalendarSource.parseImageUrl(html, "https://jw.qust.edu.cn/info/1037/9941.htm")
        assertNotNull(url)
        assertTrue("相对路径要拼成绝对 URL，实际 $url", url!!.startsWith("https://jw.qust.edu.cn/"))
    }

    @Test
    fun saveFileNameUsesAcademicYear() {
        assertEquals("校历-2026-2027.png", CalendarSource.imageFileName("青岛科技大学2026/2027学年第一、二学期校历", "https://x/__local/a.png"))
        assertEquals("校历-2025-2026.jpg", CalendarSource.imageFileName("青岛科技大学2025/2026学年校历", "https://x/a.jpg"))
        // 取不到学年时用标题兜底，且不能带非法字符
        val fallback = CalendarSource.imageFileName("某个/奇怪的:校历 图", null)
        assertTrue(fallback.endsWith(".png"))
        assertTrue("文件名不能带斜杠冒号空格：$fallback", !fallback.contains("/") && !fallback.contains(":") && !fallback.contains(" "))
    }

    @Test
    fun emptyOrBrokenHtmlIsSafe() {
        assertTrue(CalendarSource.parseList("").isEmpty())
        assertTrue(CalendarSource.parseList("<html>没有校历</html>").isEmpty())
        assertEquals(null, CalendarSource.parseImageUrl("<html></html>", "https://jw.qust.edu.cn/"))
    }
}
