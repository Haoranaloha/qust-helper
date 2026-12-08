package com.shu.qusthelper.compose

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Message
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class OfficialSeatPageTest {
    @Test fun trustsOnlyExactSchoolHttpsOrigins() {
        listOf(CampusServices.SIFANG_PERIODICALS, "https://wvpn.qust.edu.cn/login", "https://cas.qust.edu.cn:443/cas/login", "https://portal.qust.edu.cn/", "https://nic.qust.edu.cn/", "https://zyyy.qust.edu.cn/").forEach {
            assertTrue(it, OfficialSeatPage.isTrusted(it))
        }
        listOf("https://wvpn.qust.edu.cn.example.org/", "https://example.org@cas.qust.edu.cn/", "https://cas.qust.edu.cn@evil.test/", "https://cas.qust.edu.cn:444/", "https://cas.qust.edu.cn:/", "https://cas.qust.edu.cn\\@evil.test/", "https://evilqust.edu.cn/", "https://qust.edu.cn.evil.test/", "http://cas.qust.edu.cn/", "file:///data/local/tmp/", "content://local/file", "intent://seat", "weixin://seat", "https://cas.qust.edu.cn./").forEach {
            assertFalse(it, OfficialSeatPage.isTrusted(it))
        }
    }

    @Test fun hostOfIsOnlyForDisplay() {
        assertEquals("wvpn.qust.edu.cn", OfficialSeatPage.hostOf(CampusServices.SIFANG_PERIODICALS))
        assertEquals("cas.qust.edu.cn", OfficialSeatPage.hostOf("https://cas.qust.edu.cn:/cas/login?service=x"))
        assertEquals("", OfficialSeatPage.hostOf(null))
        assertEquals("", OfficialSeatPage.hostOf("about:blank"))
    }

    @Test fun keepsNavigationInAppAndShowsSafeFailureFeedback() {
        val controller = Robolectric.buildActivity(OfficialSeatActivity::class.java, Intent().setData(Uri.parse("https://example.org/"))).setup()
        try {
            val activity = controller.get()
            val web = activity.findViewById<WebView>(android.R.id.primary)
            val status = activity.findViewById<TextView>(android.R.id.summary)
            assertEquals(CampusServices.SIFANG_PERIODICALS, web.url)
            assertFalse(web.settings.allowFileAccess)
            assertFalse(web.settings.allowContentAccess)
            assertEquals(WebSettings.MIXED_CONTENT_NEVER_ALLOW, web.settings.mixedContentMode)
            assertTrue(web.settings.javaScriptCanOpenWindowsAutomatically)
            assertFalse(web.webViewClient.shouldOverrideUrlLoading(web, request("https://cas.qust.edu.cn/cas/login")))
            web.webViewClient.onPageStarted(web, "https://cas.qust.edu.cn/cas/login?service=private", null as Bitmap?)
            assertTrue(status.text.contains("学校统一身份认证"))
            assertFalse(status.text.contains("private"))
            assertNull(web.webViewClient.shouldInterceptRequest(web, request("https://cas.qust.edu.cn/style.css")))
            assertNull(web.webViewClient.shouldInterceptRequest(web, request("https://example.org/script.js")))
            assertEquals(403, web.webViewClient.shouldInterceptRequest(web, request("http://example.org/script.js"))?.statusCode)
            assertTrue(web.webViewClient.shouldOverrideUrlLoading(web, request("weixin://seat")))
            // 外链只忽略、不废页面：登录流程还得继续
            assertEquals(View.VISIBLE, web.visibility)
            assertTrue(status.text.contains("已忽略"))
            // 页面继续加载完成：状态栏回到正常的「正在加载学校页面」提示
            web.webViewClient.onPageFinished(web, "https://cas.qust.edu.cn/cas/login")
            assertTrue(status.text.contains("cas.qust.edu.cn"))
            // 没有带 transport 的 Message 时安全降级
            assertFalse(web.webChromeClient!!.onCreateWindow(web, false, true, Message.obtain()))
        } finally {
            controller.pause().stop().destroy()
        }
    }

    private fun request(url: String) = object : WebResourceRequest {
        override fun getUrl() = Uri.parse(url)
        override fun isForMainFrame() = true
        override fun isRedirect() = false
        override fun hasGesture() = false
        override fun getMethod() = "GET"
        override fun getRequestHeaders() = emptyMap<String, String>()
    }
}
