package com.shu.qusthelper.compose

import okhttp3.OkHttpClient
import com.shu.qusthelper.Ipv4OnlyDns
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** 一条校历（每个学年一张图） */
data class CalendarEntry(val title: String, val url: String, val year: String)

/**
 * 教务处「科大校历查询」是纯静态页面：
 *   列表页 https://jw.qust.edu.cn/kdxlcx.htm
 *   详情页 https://jw.qust.edu.cn/info/1037/9941.htm → 一张 PNG
 * 所以这里只做解析 + 抓取，不涉及登录。
 */
object CalendarSource {

    const val BASE = "https://jw.qust.edu.cn/"
    const val LIST_URL = "https://jw.qust.edu.cn/kdxlcx.htm"

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder().dns(Ipv4OnlyDns)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    private const val UA =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/122 Mobile Safari/537.36"

    /** 解析列表页：标题 + 详情链接 */
    fun parseList(html: String): List<CalendarEntry> {
        val out = ArrayList<CalendarEntry>()
        // 形如： href="/info/1037/9941.htm" ... <p class="bt">青岛科技大学2026/2027学年第一、二学期校历</p>
        val re = Regex(
            "href=\"([^\"]*info/[^\"]+\\.htm)\"[\\s\\S]{0,400}?<p[^>]*class=\"bt\"[^>]*>([^<]+)</p>",
            RegexOption.IGNORE_CASE
        )
        re.findAll(html).forEach { m ->
            val href = m.groupValues[1]
            val title = m.groupValues[2].trim()
            if (title.isBlank()) return@forEach
            val url = if (href.startsWith("http")) href else BASE + href.trimStart('/', '.')
            val year = Regex("(\\d{4}/\\d{4})").find(title)?.groupValues?.get(1) ?: title
            if (out.none { it.url == url }) out.add(CalendarEntry(title, url, year))
        }
        return out
    }

    /** 详情页里取正文大图（校历就一张 PNG） */
    fun parseImageUrl(html: String, detailUrl: String): String? {
        val imgs = Regex("src=\"([^\"]+\\.(?:png|jpg|jpeg|gif))\"", RegexOption.IGNORE_CASE)
            .findAll(html)
            .map { it.groupValues[1] }
            .filter { it.contains("__local") || it.contains("/info/") || it.startsWith("http") }
            .toList()
        val pick = imgs.firstOrNull() ?: return null
        return when {
            pick.startsWith("http") -> pick
            pick.startsWith("//") -> "https:$pick"
            pick.startsWith("/") -> "https://jw.qust.edu.cn$pick"
            else -> detailUrl.substringBeforeLast("/") + "/" + pick
        }
    }

    /** 保存用的文件名：校历-2026-2027.png */
    fun imageFileName(title: String, imageUrl: String?): String {
        val year = Regex("(\\d{4})/(\\d{4})").find(title)
        val base = if (year != null) "校历-" + year.groupValues[1] + "-" + year.groupValues[2]
        else "校历-" + title.take(20).replace(Regex("[\\\\/:*?\"<>|\\s]"), "_")
        val ext = when {
            imageUrl == null -> "png"
            imageUrl.endsWith(".jpg", true) || imageUrl.endsWith(".jpeg", true) -> "jpg"
            else -> "png"
        }
        return "$base.$ext"
    }

    fun fetchText(url: String): String? = try {
        val req = Request.Builder().url(url).header("User-Agent", UA).build()
        http.newCall(req).execute().use { resp ->
            if (resp.isSuccessful) resp.body?.string() else null
        }
    } catch (_: Exception) {
        null
    }

    fun fetchBytes(url: String): ByteArray? = try {
        val req = Request.Builder().url(url).header("User-Agent", UA).build()
        http.newCall(req).execute().use { resp ->
            if (resp.isSuccessful) resp.body?.bytes() else null
        }
    } catch (_: Exception) {
        null
    }

    /** 列表 → 最新一学年的图片 */
    fun loadLatest(): Pair<List<CalendarEntry>, String?> {
        val listHtml = fetchText(LIST_URL) ?: return emptyList<CalendarEntry>() to null
        val list = parseList(listHtml)
        val newest = list.firstOrNull() ?: return list to null
        val detail = fetchText(newest.url) ?: return list to null
        return list to parseImageUrl(detail, newest.url)
    }
}
