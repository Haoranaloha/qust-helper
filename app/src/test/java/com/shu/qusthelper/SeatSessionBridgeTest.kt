package com.shu.qusthelper

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import com.shu.qusthelper.compose.SeatSessionBridge
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 会话搬运：从 jwxt_session 取出 wvpn/cas 的 cookie，坏数据不崩 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SeatSessionBridgeTest {

    private lateinit var prefs: SharedPreferences

    @Before
    fun setUp() {
        val ctx: Context = ApplicationProvider.getApplicationContext()
        prefs = ctx.getSharedPreferences("qust", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
    }

    private fun putSession(map: Map<String, List<String>>) {
        val o = JSONObject()
        map.forEach { (host, list) ->
            o.put(host, JSONArray(list))
        }
        prefs.edit().putString("jwxt_session", o.toString()).apply()
    }

    @Test
    fun readsCookiesPerHost() {
        putSession(
            mapOf(
                "wvpn.qust.edu.cn" to listOf("CASTGC=TGT-1", "route=abc"),
                "jwglxt3.qust.edu.cn" to listOf("JSESSIONID=x")
            )
        )
        assertEquals(listOf("CASTGC=TGT-1", "route=abc"), SeatSessionBridge.cookiesFor(prefs, "wvpn.qust.edu.cn"))
        assertTrue(SeatSessionBridge.cookiesFor(prefs, "cas.qust.edu.cn").isEmpty())
        assertTrue(SeatSessionBridge.hasSession(prefs))
    }

    @Test
    fun noSessionMeansEmpty() {
        assertFalse(SeatSessionBridge.hasSession(prefs))
        assertTrue(SeatSessionBridge.cookiesFor(prefs, "wvpn.qust.edu.cn").isEmpty())
    }

    @Test
    fun garbageIsIgnoredNotCrash() {
        prefs.edit().putString("jwxt_session", "{not json").apply()
        assertTrue(SeatSessionBridge.cookiesFor(prefs, "wvpn.qust.edu.cn").isEmpty())
    }

    @Test
    fun pushesIntoWebViewCookieManager() {
        putSession(mapOf("wvpn.qust.edu.cn" to listOf("CASTGC=TGT-1")))
        val n = SeatSessionBridge.pushToWebView(prefs)
        assertEquals(1, n)
        val got = android.webkit.CookieManager.getInstance().getCookie("https://wvpn.qust.edu.cn/")
        assertTrue("WebView 里要能读到这条会话", got?.contains("CASTGC=TGT-1") == true)
    }

    @Test
    fun mergeSessionJsonKeepsOtherHostsAndOverridesSame() {
        val existing = """{"wvpn.qust.edu.cn":["old=1"],"jwglxt3.qust.edu.cn":["JSESSIONID=x"]}"""
        val merged = SeatSessionBridge.mergeSessionJson(
            existing,
            mapOf("wvpn.qust.edu.cn" to listOf("wengine_vpn_ticket=T", "ic-cookie=C"))
        )
        val o = JSONObject(merged)
        // 同 host 整体覆盖：old=1 被两条新 cookie 替换
        assertEquals(2, o.getJSONArray("wvpn.qust.edu.cn").length())
        assertEquals("wengine_vpn_ticket=T", o.getJSONArray("wvpn.qust.edu.cn").getString(0))
        assertTrue(merged.contains("jwglxt3.qust.edu.cn"))
    }

    @Test
    fun pushIfNoTicketDoesNotClobberLiveWebViewTicket() {
        val cm = android.webkit.CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.removeAllCookies(null)
        cm.flush()
        // WebView 里已有活票 T1，prefs 里是课表侧的另一张票 T2
        cm.setCookie("https://wvpn.qust.edu.cn/", "wengine_vpn_ticket=T1; path=/")
        cm.flush()
        putSession(mapOf("wvpn.qust.edu.cn" to listOf("wengine_vpn_ticket=T2")))
        assertTrue(!SeatSessionBridge.pushIfNoTicket(prefs, cm))
        assertTrue("WebView 的活票不能被 prefs 盖掉",
            cm.getCookie("https://wvpn.qust.edu.cn/").orEmpty().contains("T1"))
    }

    @Test
    fun pushIfNoTicketPushesWhenWebViewEmpty() {
        val cm = android.webkit.CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.removeAllCookies(null)
        cm.flush()
        putSession(mapOf("wvpn.qust.edu.cn" to listOf("wengine_vpn_ticket=T2")))
        assertTrue(SeatSessionBridge.pushIfNoTicket(prefs, cm))
        assertTrue(cm.getCookie("https://wvpn.qust.edu.cn/").orEmpty().contains("T2"))
        cm.removeAllCookies(null)
        cm.flush()
    }

    @Test
    fun pullFromWebViewWritesSessionOwnerAndDefaultBase() {
        val cm = android.webkit.CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setCookie("https://wvpn.qust.edu.cn/", "wengine_vpn_ticket=T1; path=/")
        cm.setCookie("https://wvpn.qust.edu.cn/", "ic-cookie=C1; path=/")
        val n = SeatSessionBridge.pullFromWebView(prefs, "2401010632", cm)
        assertEquals(2, n)
        assertEquals("2401010632", prefs.getString("jwxt_session_owner", null))
        assertEquals("https://wvpn.qust.edu.cn/http/77726476706e69737468656265737421fae046903f2426416b1b9de29d51367bb4e3/jwglxt",
            prefs.getString("jwxt_base", null))
        assertTrue(SeatSessionBridge.cookiesFor(prefs, "wvpn.qust.edu.cn").any { it.startsWith("wengine_vpn_ticket=") })
    }
}
