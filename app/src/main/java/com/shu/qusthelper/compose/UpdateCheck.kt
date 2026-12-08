package com.shu.qusthelper.compose

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * 更新检测：读 App 自己的 GitHub Releases，只显示「有没有新版本 + 一条下载链接」，
 * 不自动下载、不静默安装。
 */
object UpdateCheck {

    const val REPO = "Haoranaloha/qust-helper"
    const val API = "https://api.github.com/repos/$REPO/releases/latest"
    const val PAGE = "https://github.com/$REPO/releases/latest"

    data class Latest(val tag: String, val url: String, val publishedAt: String)

    fun parse(json: String): Latest? = try {
        val o = JSONObject(json)
        val tag = o.optString("tag_name", "").ifBlank { o.optString("name", "") }
        if (tag.isBlank()) null
        else Latest(
            tag = tag,
            url = o.optString("html_url", "").ifBlank { PAGE },
            publishedAt = o.optString("published_at", "")
        )
    } catch (_: Exception) {
        null
    }

    /** "v9.10" / "9.9-beta" → [9, 10] / [9, 9] */
    fun normalize(v: String): List<Int> {
        val s = v.trim().removePrefix("v").removePrefix("V")
        return s.split('.', '-', '+')
            .map { part -> part.takeWhile { it.isDigit() } }
            .filter { it.isNotEmpty() }
            .mapNotNull { it.toIntOrNull() }
    }

    /** >0 表示 latest 比 current 新 */
    fun compareVersions(latest: String, current: String): Int {
        val a = normalize(latest)
        val b = normalize(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return if (x > y) 1 else -1
        }
        return 0
    }

    fun isNewer(latest: String, current: String): Boolean = compareVersions(latest, current) > 0

    /** 网络失败返回 null，界面按「暂时查不到」处理，不弹错误吓人 */
    suspend fun fetchLatest(): Latest? = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(API).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                requestMethod = "GET"
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "xiaoqin-android/" + Locale.CHINA.language)
            }
            try {
                if (conn.responseCode != HttpURLConnection.HTTP_OK) return@runCatching null
                parse(conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
            } finally {
                runCatching { conn.disconnect() }
            }
        }.getOrNull()
    }
}
