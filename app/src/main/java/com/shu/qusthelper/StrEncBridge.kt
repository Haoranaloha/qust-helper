package com.shu.qusthelper

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * 学校原版 des.js 的 JS 桥：用隐藏 WebView 执行 strEnc，保证与学校算法 100% 一致。
 */
@SuppressLint("SetJavaScriptEnabled")
object StrEncBridge {
    private var webView: WebView? = null

    fun warmup(context: Context) {
        if (webView != null) return
        val wv = WebView(context.applicationContext)
        wv.settings.javaScriptEnabled = true
        wv.loadData("<html><body></body></html>", "text/html", "utf-8")
        val desJs = context.assets.open("des.js").bufferedReader().use { it.readText() }
        val bootstrap = """
            function vpn_eval(s){ return (0,eval)(s); }
            $desJs
        """.trimIndent()
        wv.evaluateJavascript(bootstrap, null)
        webView = wv
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    /** 同步执行 strEnc(data, '1','2','3')。任意线程可调用，内部切主线程执行JS。 */
    fun blockingEncrypt(data: String): String {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            throw IllegalStateException("不要在主线程调用 blockingEncrypt（会死锁）——请先在IO线程调用")
        }
        val result = AtomicReference<String>("")
        val latch = CountDownLatch(1)
        mainHandler.post {
            webView?.evaluateJavascript(
                "strEnc(${jsonStr(data)}, '1', '2', '3')"
            ) { v ->
                result.set(v?.removeSurrounding("\"") ?: "")
                latch.countDown()
            } ?: latch.countDown()
        }
        latch.await(8, TimeUnit.SECONDS)
        return result.get()
    }

    private fun jsonStr(s: String): String =
        "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""
}
