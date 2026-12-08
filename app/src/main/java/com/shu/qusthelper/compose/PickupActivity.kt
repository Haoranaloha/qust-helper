package com.shu.qusthelper.compose

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat

/**
 * 淘宝身份码：一页到底，没有页签、没有取件码列表。
 *
 * 页面是淘宝官方的身份码 H5（`pages-fast.m.taobao.com/.../identity-code`），
 * 登录在淘宝自己的页面里完成；登录态留在同一个 WebView，下次进来不用再登。
 */
@OptIn(ExperimentalMaterial3Api::class)
class PickupActivity : ComponentActivity() {

    companion object {
        /** 淘宝官方身份码 H5 */
        const val TAOBAO_IDENTITY =
            "https://pages-fast.m.taobao.com/wow/z/uniapp/1011717/last-mile-fe/end-collect-platform/identity-code?x-ssr=true"
    }

    private var web: WebView? = null

    @SuppressLint("SetJavaScriptEnabled")
    private fun ensureWeb(): WebView = web ?: WebView(this).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        // 淘宝页面会夹 http 资源，全禁会白屏
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        settings.javaScriptCanOpenWindowsAutomatically = true
        settings.setSupportMultipleWindows(false)
        settings.loadWithOverviewMode = true
        settings.useWideViewPort = true
        // 去掉 WebView 标记，避免淘宝直接「应用拦截」
        settings.userAgentString = settings.userAgentString.replace("; wv", "")
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val u = request.url?.toString().orEmpty()
                if (u.startsWith("https://", ignoreCase = true)) return false
                // 页面想唤起淘宝 App：不自动跳，留在本页
                Toast.makeText(this@PickupActivity, "页面想打开淘宝 App，已拦下；请用页面里的手机号登录", Toast.LENGTH_SHORT).show()
                return true
            }
        }
        webChromeClient = WebChromeClient()
        runCatching { CookieManager.getInstance().setAcceptThirdPartyCookies(this, true) }
        loadUrl(TAOBAO_IDENTITY)
        web = this
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val ctx = this

        setContent {
            QustTheme {
                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = { Text("淘宝身份码", fontWeight = FontWeight.Bold, fontSize = 17.sp) },
                            navigationIcon = { TextButton(onClick = { finish() }) { Text("返回") } },
                            actions = {
                                TextButton(onClick = { web?.reload() }) { Text("刷新", fontSize = 12.sp) }
                                TextButton(onClick = {
                                    val url = web?.url ?: TAOBAO_IDENTITY
                                    runCatching {
                                        startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)))
                                    }
                                }) { Text("浏览器", fontSize = 12.sp) }
                            }
                        )
                    }
                ) { pad ->
                    val w = remember { ensureWeb() }
                    AndroidView(factory = { w }, modifier = Modifier.padding(pad).fillMaxSize())
                }
            }
        }
    }

    override fun onDestroy() {
        web?.let {
            runCatching { it.stopLoading() }
            runCatching { it.destroy() }
        }
        web = null
        super.onDestroy()
    }
}
