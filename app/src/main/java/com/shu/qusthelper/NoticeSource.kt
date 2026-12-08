package com.shu.qusthelper

import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 学校通知公告聚合：教务处「新闻动态」+ 学校官网「通知公告」。
 * 两个页面都是公开的，不需要登录，纯 HTML 解析。
 *
 * 解析策略：先按 <li>/<a> 切片，再在每一片里分别取 href / 标题 / 日期。
 * 这样比写一个超长正则稳，页面改一点也只影响单个字段。
 */
object NoticeSource {

    const val JW_BASE = "http://jw.qust.edu.cn/"
    const val WWW_BASE = "https://www.qust.edu.cn/"
    const val HG_BASE = "https://hg.qust.edu.cn/"

    data class Notice(
        val title: String,
        val url: String,
        val date: String,      // yyyy-MM-dd
        val source: String     // 教务处 / 学校官网
    )

    private val client: OkHttpClient = TrustAll.apply(
        OkHttpClient.Builder()
            .dns(Ipv4OnlyDns)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
    ).build()

    private fun get(url: String): String? = try {
        val req = Request.Builder().url(url).header("User-Agent", JwxtClient.UA).build()
        client.newCall(req).execute().use { r -> r.body?.string() }
    } catch (e: Exception) {
        null
    }

    private val HREF = Regex("href=\"([^\"]+)\"")
    private val BT = Regex("<p class=\"bt\">([\\s\\S]*?)</p>")
    private val DATE_CN = Regex("(\\d{4}-\\d{2}-\\d{2})")
    private val TITLE_ATTR = Regex("title=\"([^\"]+)\"")
    private val DATE_YM = Regex("<p>(\\d{4})/(\\d{1,2})</p>")
    private val DATE_D = Regex("<small>(\\d{1,2})</small>")

    /** 教务处列表：<li id="line_u13_0"><a href="info/1068/10176.htm">…<p class="bt">标题</p>…<p class="p1">2026-10-30</p> */
    fun parseJw(html: String?): List<Notice> {
        if (html.isNullOrBlank()) return emptyList()
        val out = ArrayList<Notice>()
        for (chunk in html.split("<li id=\"line_u").drop(1)) {
            val href = HREF.find(chunk)?.groupValues?.get(1) ?: continue
            val title = clean(BT.find(chunk)?.groupValues?.get(1) ?: continue)
            if (title.isEmpty()) continue
            val date = DATE_CN.find(chunk)?.groupValues?.get(1) ?: continue
            out.add(
                Notice(
                    title = title,
                    url = if (href.startsWith("http")) href else JW_BASE + href.trimStart('/'),
                    date = date,
                    source = "教务处"
                )
            )
        }
        return out.distinctBy { it.url }
    }

    /** 官网列表：<a href="../info/1553/33086.htm" title="标题"><div class="date-box"><p>2026/10</p><small>22</small> */
    fun parseWww(html: String?): List<Notice> {
        if (html.isNullOrBlank()) return emptyList()
        val out = ArrayList<Notice>()
        for (chunk in html.split("<a href=\"../info/").drop(1)) {
            val href = "../info/" + chunk.substringBefore("\"")
            if (!href.contains(".htm")) continue
            val title = clean(TITLE_ATTR.find(chunk)?.groupValues?.get(1) ?: continue)
            if (title.isEmpty()) continue
            val ym = DATE_YM.find(chunk)?.groupValues ?: continue
            val d = DATE_D.find(chunk)?.groupValues?.get(1)?.toIntOrNull() ?: 1
            val date = "%s-%02d-%02d".format(ym[1], ym[2].toIntOrNull() ?: 1, d)
            out.add(
                Notice(
                    title = title,
                    url = WWW_BASE + href.removePrefix("../"),
                    date = date,
                    source = "学校官网"
                )
            )
        }
        return out.distinctBy { it.url }
    }

    /** 化工学院：<li id="line_u8_0"><span class="date">[2026-11-03]</span> …<a href="../info/1067/18763.htm" title="标题" */
    fun parseHg(html: String?): List<Notice> {
        if (html.isNullOrBlank()) return emptyList()
        val out = ArrayList<Notice>()
        val dateRe = Regex("<span class=\"date\">\\[(\\d{4}-\\d{2}-\\d{2})\\]</span>")
        for (chunk in html.split("<li id=\"line_u").drop(1)) {
            val href = Regex("href=\"(\\.\\./info/\\d+/\\d+\\.htm)\"").find(chunk)?.groupValues?.get(1)
                ?: continue
            val title = clean(TITLE_ATTR.find(chunk)?.groupValues?.get(1) ?: continue)
            if (title.isEmpty()) continue
            val date = dateRe.find(chunk)?.groupValues?.get(1) ?: continue
            out.add(
                Notice(
                    title = title,
                    url = HG_BASE + href.removePrefix("../"),
                    date = date,
                    source = "化工学院"
                )
            )
        }
        return out.distinctBy { it.url }
    }

    private fun clean(s: String): String = s.replace(Regex("<[^>]+>"), "")
        .replace("&nbsp;", " ").replace("&amp;", "&")
        .replace("&quot;", "\"").replace("&#34;", "\"")
        .replace(Regex("\\s+"), " ").trim()

    /** 拉两边并合并，按日期倒序 */
    fun fetchAll(): List<Notice> {
        val jw = parseJw(get(JW_BASE + "xwdt.htm"))
        val www = parseWww(get(WWW_BASE + "index/tzgg.htm"))
        val hg = parseHg(get(HG_BASE + "index/tzgg.htm"))
        return (jw + www + hg).sortedByDescending { it.date }
    }

    /** 命中的关键词（用于提醒） */
    val KEYWORDS = listOf("选课", "考试", "四六级", "成绩", "放假", "调课", "报名", "重修", "答辩", "评教")

    fun hits(notices: List<Notice>, keywords: List<String> = KEYWORDS): List<Notice> =
        notices.filter { n -> keywords.any { n.title.contains(it) } }
}
