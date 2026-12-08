package com.shu.qusthelper

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 数智青科门户（portal.qust.edu.cn）数据源。
 *
 * 学校 2026-11 起关闭了教务系统的校外直接访问，校外只能走门户。
 * 门户的接口只要一个 X-Id-Token（JWT，存在网页 localStorage 里），
 * 这个 token 由门户页面自己完成 CAS 兑换，所以 App 用 WebView 登录一次拿 token，
 * 之后所有取数都走 OkHttp，不用再开网页。
 */
object PortalClient {

    const val BASE = "https://portal.qust.edu.cn"
    const val PREFS = "qust"
    const val KEY_TOKEN = "portal_token"

    /** 门户课表一周一门课 */
    data class PortalCourse(
        val courseId: String,
        val name: String,
        val teacher: String,
        val room: String,
        val section: Int,
        val day: Int,
        val span: Int
    )

    private val client: OkHttpClient = TrustAll.apply(
        OkHttpClient.Builder()
            .dns(Ipv4OnlyDns)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
    ).build()

    fun savedToken(ctx: Context): String =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_TOKEN, "") ?: ""

    fun saveToken(ctx: Context, token: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_TOKEN, token).apply()
    }

    private fun getJson(url: String, token: String): JSONObject? = try {
        val req = Request.Builder()
            .url(url)
            .header("X-Id-Token", token)
            .header("X-Terminal-Info", "PC")
            .header("X-Device-Info", "PC")
            .header("Accept", "application/json")
            .header("User-Agent", JwxtClient.UA)
            .build()
        client.newCall(req).execute().use { r ->
            val body = r.body?.string() ?: return null
            JSONObject(body)
        }
    } catch (e: Exception) {
        null
    }

    /** 某一周的课；失败返回 null（和"这周没课"区分开） */
    fun timetable(token: String, week: Int): List<PortalCourse>? {
        val o = getJson("$BASE/portalApi/v1/course/timetable?week=$week", token) ?: return null
        if (o.optInt("code", -1) != 0) return null
        val data = o.optJSONObject("data") ?: return emptyList()
        val arr = data.optJSONArray("courses") ?: return emptyList()
        val out = ArrayList<PortalCourse>()
        for (i in 0 until arr.length()) {
            val c = arr.optJSONObject(i) ?: continue
            out.add(
                PortalCourse(
                    courseId = c.optString("courseId"),
                    name = c.optString("name"),
                    teacher = c.optString("teacher"),
                    room = c.optString("room"),
                    section = c.optInt("section", 1),
                    day = c.optInt("day", 1),
                    span = c.optInt("span", 2).coerceAtLeast(1)
                )
            )
        }
        return out
    }

    /**
     * 把若干周的课合并成教务格式的 kbList，这样界面/小组件/提醒全都不用改。
     * key = 课程id + 星期 + 起始节，value = 出现在哪些周。
     */
    fun mergeToKbJson(byWeek: Map<Int, List<PortalCourse>>): String {
        data class Key(val id: String, val day: Int, val section: Int)
        val weeksOf = LinkedHashMap<Key, MutableList<Int>>()
        val meta = HashMap<Key, PortalCourse>()
        for ((week, list) in byWeek.toSortedMap()) {
            for (c in list) {
                val k = Key(c.courseId.ifEmpty { "${c.name}|${c.room}|${c.teacher}" }, c.day, c.section)
                meta[k] = c
                weeksOf.getOrPut(k) { mutableListOf() }.add(week)
            }
        }
        val arr = JSONArray()
        for ((k, weeks) in weeksOf) {
            val c = meta[k] ?: continue
            val o = JSONObject()
            o.put("kcmc", c.name)
            o.put("cdmc", c.room)
            o.put("xm", c.teacher)
            o.put("xqj", c.day)
            val to = c.section + c.span - 1
            o.put("jcor", if (to > c.section) "${c.section}-$to" else "${c.section}")
            o.put("jcs", o.optString("jcor"))
            o.put("zcd", weeksText(weeks))
            arr.put(o)
        }
        return JSONObject().put("kbList", arr).toString()
    }

    /** [1,2,3,5,6] → "1-3,5-6" */
    fun weeksText(weeks: List<Int>): String {
        if (weeks.isEmpty()) return ""
        val s = weeks.distinct().sorted()
        val sb = StringBuilder()
        var start = s[0]
        var prev = s[0]
        for (i in 1 until s.size) {
            val w = s[i]
            if (w == prev + 1) {
                prev = w
                continue
            }
            if (sb.isNotEmpty()) sb.append(',')
            sb.append(if (start == prev) "$start" else "$start-$prev")
            start = w
            prev = w
        }
        if (sb.isNotEmpty()) sb.append(',')
        sb.append(if (start == prev) "$start" else "$start-$prev")
        return sb.toString()
    }

    /** 从 WebView 抓回来的每周原始 JSON 合并成 kbList */
    fun mergeRawWeeks(rawByWeek: Map<Int, String>): String {
        val byWeek = LinkedHashMap<Int, List<PortalCourse>>()
        for ((w, raw) in rawByWeek) {
            val list = parseTimetable(raw) ?: continue
            byWeek[w] = list
        }
        return mergeToKbJson(byWeek)
    }

    /** 解析 /course/timetable 的响应文本 */
    fun parseTimetable(body: String): List<PortalCourse>? = try {
        val o = JSONObject(body)
        if (o.optInt("code", -1) != 0) null
        else {
            val arr = o.optJSONObject("data")?.optJSONArray("courses")
            val out = ArrayList<PortalCourse>()
            if (arr != null) for (i in 0 until arr.length()) {
                val c = arr.optJSONObject(i) ?: continue
                out.add(
                    PortalCourse(
                        courseId = c.optString("courseId"),
                        name = c.optString("name"),
                        teacher = c.optString("teacher"),
                        room = c.optString("room"),
                        section = c.optInt("section", 1),
                        day = c.optInt("day", 1),
                        span = c.optInt("span", 2).coerceAtLeast(1)
                    )
                )
            }
            out
        }
    } catch (e: Exception) {
        null
    }

    /** 拉 1..maxWeek 周的课并合并；中途连续失败就停 */
    fun buildKbJson(token: String, maxWeek: Int = 20): String? {
        val byWeek = LinkedHashMap<Int, List<PortalCourse>>()
        var ok = 0
        var fail = 0
        for (w in 1..maxWeek) {
            val list = timetable(token, w)
            if (list == null) {
                fail++
                if (fail >= 2) break
                continue
            }
            fail = 0
            ok++
            byWeek[w] = list
        }
        if (ok == 0) return null
        return mergeToKbJson(byWeek)
    }

    /** 成绩（门户口径：含平均绩点/总学分） */
    fun scores(token: String, xnm: String, xqlxdm: String): JSONObject? {
        val o = getJson("$BASE/portalApi/api/rest/center/myStudy/getScores?xndm=$xnm&xqlxdm=$xqlxdm", token)
            ?: return null
        if (o.optInt("code", -1) != 0) return null
        return o.optJSONObject("data")
    }

    fun semesters(token: String): JSONArray? {
        val o = getJson("$BASE/portalApi/api/rest/center/myStudy/getSemesters", token) ?: return null
        if (o.optInt("code", -1) != 0) return null
        return o.optJSONArray("data")
    }
}
