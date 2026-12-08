package com.shu.qusthelper

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 网页登录兜底：学校换了认证（数智青科 / CAS 二次验证 / 滑块）时，
 * 让用户直接在 App 里用网页登录一次，成功后把 cookie 交给 OkHttp，
 * 之后刷新课表就不用再登录了。
 */
class WebLoginActivity : Activity() {

    companion object {
        const val PREFS = "qust"
        const val KEY_COOKIE = "web_cookie"
        const val ENTRY = "http://jwglxt.qust.edu.cn/sso/driotlogin"
        const val ENTRY_HTTPS = "https://jwglxt.qust.edu.cn/sso/driotlogin"

        fun launch(activity: Activity, requestCode: Int) {
            activity.startActivityForResult(Intent(activity, WebLoginActivity::class.java), requestCode)
        }

        fun savedCookie(ctx: Context): String =
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_COOKIE, "") ?: ""

        fun saveCookie(ctx: Context, cookie: String) {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_COOKIE, cookie).apply()
        }
    }

    private lateinit var web: WebView
    private lateinit var hint: TextView
    private var done = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
        }

        hint = TextView(this).apply {
            text = "正在打开学校登录页…（登录成功后会自动返回）"
            textSize = 13f
            setTextColor(Color.parseColor("#444444"))
            setPadding(28, 26, 28, 20)
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(16, 8, 16, 0)
        }
        bar.addView(Button(this).apply {
            text = "返回"
            setOnClickListener { finish() }
        })
        bar.addView(Button(this).apply {
            text = "我已登录，继续"
            setOnClickListener { grabCookieAndFinish() }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        web = WebView(this)
        root.addView(hint, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(web, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            cacheMode = WebSettings.LOAD_NO_CACHE
            userAgentString = com.shu.qusthelper.JwxtClient.UA
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        }
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                val u = url ?: return
                hint.text = "正在打开学校登录页…（登录成功后会自动返回）"
                if (u.contains("index_initMenu")) {
                    grabCookieAndFinish()
                    return
                }
                // 页面里可能已经是教务首页但 URL 没变，用 JS 探一下
                view?.evaluateJavascript(
                    "(function(){var t=document.body?document.body.innerText:'';" +
                        "return (t.indexOf('教学管理信息服务平台')>=0||t.indexOf('我的课表')>=0)?'1':'0';})()"
                ) { v ->
                    if (!done && v != null && v.contains("1")) {
                        hint.text = "已经进到教务系统了，正在保存登录状态…"
                        grabCookieAndFinish()
                    }
                }
            }

            override fun shouldOverrideUrlLoading(view: WebView?, req: WebResourceRequest?): Boolean = false
        }
        web.loadUrl(ENTRY_HTTPS)
    }

    private fun grabCookieAndFinish() {
        if (done) return
        val cm = CookieManager.getInstance()
        val parts = mutableListOf<String>()
        for (u in listOf("http://jwglxt.qust.edu.cn", "https://jwglxt.qust.edu.cn",
            "http://jwglxt.qust.edu.cn/jwglxt", "https://jwglxt.qust.edu.cn/jwglxt")) {
            cm.getCookie(u)?.takeIf { it.isNotBlank() }?.let { parts.add(it) }
        }
        val cookie = parts.joinToString("; ").split("; ")
            .map { it.trim() }.filter { it.contains('=') }
            .distinctBy { it.substringBefore('=') }
            .joinToString("; ")

        if (cookie.isBlank()) {
            hint.text = "还没拿到登录状态：请先在上面把学校的登录页走完（看到课表/首页），再点「我已登录，继续」。"
            return
        }
        saveCookie(this, cookie)
        done = true
        setResult(RESULT_OK, Intent().putExtra(KEY_COOKIE, cookie))
        finish()
    }

    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack() else super.onBackPressed()
    }

    override fun onDestroy() {
        runCatching { web.destroy() }
        super.onDestroy()
    }
}
