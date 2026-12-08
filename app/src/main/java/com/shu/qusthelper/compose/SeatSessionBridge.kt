package com.shu.qusthelper.compose

import android.content.SharedPreferences
import android.webkit.CookieManager
import com.shu.qusthelper.JwxtClient
import org.json.JSONArray
import org.json.JSONObject

/**
 * 把 App 已经登录好的学校会话（`jwxt_session`）搬进 WebView 的 CookieManager。
 *
 * 为什么需要它：教务/门户走的是 OkHttp，cookie 存在 OkHttp 的 jar 里；
 * 座位预约页是 WebView 打开的，用的是系统 CookieManager——两边不互通，
 * 所以明明已经登录过，座位页还会弹统一身份认证。
 *
 * 注意：这里只搬 cookie，不动账号密码；登录本身复用已有的 CAS/wvpn 流程。
 */
object SeatSessionBridge {

    /** 座位页只在这两个域上需要会话 */
    val HOSTS = listOf("wvpn.qust.edu.cn", "cas.qust.edu.cn")

    /** 从 `jwxt_session` 里取某个 host 的 `name=value` 列表 */
    fun cookiesFor(prefs: SharedPreferences, host: String): List<String> {
        val raw = prefs.getString("jwxt_session", null)?.takeIf { it.isNotBlank() } ?: return emptyList()
        return try {
            val arr = JSONObject(raw).optJSONArray(host) ?: return emptyList()
            (0 until arr.length()).mapNotNull { i ->
                arr.optString(i).takeIf { it.contains('=') }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** 推给 WebView；返回真的写进去多少条 */
    fun pushToWebView(
        prefs: SharedPreferences,
        cm: CookieManager = CookieManager.getInstance()
    ): Int {
        var count = 0
        runCatching { cm.setAcceptCookie(true) }
        for (host in HOSTS) {
            val cookies = cookiesFor(prefs, host)
            if (cookies.isEmpty()) continue
            for (kv in cookies) {
                runCatching {
                    cm.setCookie("https://$host", "$kv; path=/")
                    count++
                }
            }
        }
        runCatching { cm.flush() }
        return count
    }

    /** 会话新鲜度：`last_login_via` 有值且会话 JSON 里有 cookie 才算能试 */
    fun hasSession(prefs: SharedPreferences): Boolean =
        HOSTS.any { cookiesFor(prefs, it).isNotEmpty() }

    /** WebView 里现在有没有 wvpn 通道票 */
    fun webViewHasTicket(cm: CookieManager = CookieManager.getInstance()): Boolean = runCatching {
        cm.getCookie("https://wvpn.qust.edu.cn").orEmpty().contains("wengine_vpn_ticket")
    }.getOrDefault(false)

    /** 只在 WebView 还没有票时把 prefs 会话推进去。
     * 不能无条件 push：课表登录存的票可能和座位当前活票冲突，覆盖会把座位会话干掉。 */
    fun pushIfNoTicket(prefs: SharedPreferences, cm: CookieManager = CookieManager.getInstance()): Boolean {
        if (webViewHasTicket(cm)) return false
        return pushToWebView(prefs, cm) > 0
    }

    /** 纯函数：把 host → ["name=value"] 合并进已有的 jwxt_session JSON（其它 host 不动，同 host 整体覆盖） */
    fun mergeSessionJson(existing: String?, update: Map<String, List<String>>): String {
        val o = try {
            JSONObject(existing.orEmpty())
        } catch (_: Exception) {
            JSONObject()
        }
        for ((host, kvs) in update) {
            if (kvs.isEmpty()) continue
            o.put(host, JSONArray(kvs))
        }
        return o.toString()
    }

    /**
     * 反向搬运：WebView（座位/官方页）登录出来的 wvpn/cas cookie 写回 `jwxt_session`，
     * 教务侧的 reuseSession 下次刷新就能直接复用 —— 两边共享同一条 wvpn 通道票据。
     * owner = 学号（座位侧 userInfo 的 logonName），非空时才覆盖 jwxt_session_owner。
     */
    fun pullFromWebView(
        prefs: SharedPreferences,
        owner: String? = null,
        cm: CookieManager = CookieManager.getInstance()
    ): Int {
        var count = 0
        val update = HashMap<String, List<String>>()
        for (host in HOSTS) {
            val raw = runCatching { cm.getCookie("https://$host") }.getOrNull().orEmpty()
            if (raw.isBlank()) continue
            val kvs = raw.split(";").mapNotNull { kv ->
                val i = kv.indexOf('=')
                if (i > 0) {
                    val name = kv.substring(0, i).trim()
                    val value = kv.substring(i + 1).trim()
                    if (name.isNotEmpty()) "$name=$value" else null
                } else null
            }
            if (kvs.isEmpty()) continue
            update[host] = kvs
            count += kvs.size
        }
        if (update.isEmpty()) return 0
        val merged = mergeSessionJson(prefs.getString("jwxt_session", null), update)
        val edit = prefs.edit().putString("jwxt_session", merged)
        if (!owner.isNullOrBlank()) edit.putString("jwxt_session_owner", owner)
        // 教务 BASE 没有时写 wvpn 教务隧道（座位登录时可能还没登过课表）
        if (prefs.getString("jwxt_base", null).isNullOrBlank()) {
            edit.putString("jwxt_base", JwxtClient.WVPN_JW_BASE)
        }
        edit.apply()
        return count
    }
}
