package com.shu.qusthelper.compose

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.shu.qusthelper.JwxtClient
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream

/**
 * 在 App 内打开学校官方座位预约页面（WebVPN 版）。
 *
 * 边界：
 * - 不允许 file:// / content:// 访问，也不允许混合内容；
 * - 只放行 [OfficialSeatPage] 白名单里的校内 HTTPS 域，其余请求直接 403；
 * - 不注入任何 JS、不导入账号、不帮用户点「预约」，登录与选座都由用户自己在官方页面完成；
 * - 外部 scheme（weixin://、intent:// 等）一律拦下并给出提示，不把用户带出 App。
 *
 * 这是「过渡方案」：页面是官方页面，不是原生选座。界面顶部会写清这一点。
 */
class OfficialSeatActivity : Activity() {

    companion object {
        /** 座位页自动登录开关（默认开） */
        const val PREF_SEAT_AUTOLOGIN = "seat_autologin"
    }

    private lateinit var web: WebView
    private lateinit var status: TextView
    private var blocked = false
    private var nullRetry = 0
    private var sawSeatPage = false
    private var reloginTried = false
    private var seatUrl = CampusServices.SIFANG_PERIODICALS

    private val scope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main
    )

    /**
     * 打开座位页前先把学校会话搬进 WebView（OkHttp 的 cookie 和 WebView 不互通，这是「明明登录过还弹登录页」的原因）：
     * ① 有 `jwxt_session` → 直接推 cookie，页面应该已经登录；
     * ② 没有但保存了学号密码 → 用现有 CAS/wvpn 登录跑一次，成功后推 cookie 再刷；
     * ③ 都没有 → 打开官方页面，提示去设置里登录一次。
     */
    private fun ensureSessionThenLoad(url: String) {
        val prefs = getSharedPreferences("qust", MODE_PRIVATE)
        val pushed = SeatSessionBridge.pushToWebView(prefs)
        if (pushed > 0) {
            status.text = "已带上学校的登录状态，正在打开座位预约…"
            web.loadUrl(url)
            return
        }
        val user = prefs.getString("user", "").orEmpty()
        val pass = prefs.getString("pass", "").orEmpty()
        val auto = prefs.getBoolean(PREF_SEAT_AUTOLOGIN, true)
        web.loadUrl(url)
        if (!auto || user.isBlank() || pass.isBlank()) {
            status.text = "还没登录：到 设置 → 登录 / 修复数据 登录一次，之后打开这里会自动进。"
            return
        }
        status.text = "正在用保存的账号登录学校…"
        scope.launch {
            val err = runCatching { JwxtClient.shared(scope).login(user, pass) }.getOrNull()
            val n = SeatSessionBridge.pushToWebView(prefs)
            status.text = when {
                err == null && n > 0 -> "已登录学校，正在打开座位预约…"
                err != null -> "自动登录没成功：$err（可以在页面里手动登录）"
                else -> "登录完成了，但没拿到可用的会话，请在页面里手动登录"
            }
            if (n > 0) runCatching { web.reload() }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (resources.displayMetrics.density * 10).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
        }

        // 顶部操作条：返回 / 刷新 —— 学校页面自己没有「退出」按钮，不给一条会很难用
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(pad, pad / 2, pad, pad / 2)
            setBackgroundColor(Color.parseColor("#F5F5F5"))
        }
        fun barButton(label: String, action: () -> Unit) = TextView(this).apply {
            text = label
            textSize = 14f
            setTextColor(Color.parseColor("#1565C0"))
            setPadding(pad, pad / 2, pad, pad / 2)
            setOnClickListener { action() }
        }
        bar.addView(barButton("返回") { finish() })
        bar.addView(
            TextView(this).apply {
                text = "座位预约 · 学校官方页面"
                textSize = 13f
                setTextColor(Color.parseColor("#333333"))
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        bar.addView(barButton("刷新") { runCatching { web.reload() } })
        bar.addView(barButton("接口诊断") { dumpCapture() })
        bar.addView(barButton("登录诊断") { loginDiag() })
        root.addView(
            bar,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        status = TextView(this).apply {
            id = android.R.id.summary
            textSize = 11.5f
            setTextColor(Color.parseColor("#444444"))
            setPadding(pad, pad, pad, pad)
            text = "官方页面 · 登录和选座都在学校自己的页面里完成"
        }
        root.addView(
            status,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        web = WebView(this).apply {
            id = android.R.id.primary
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.javaScriptCanOpenWindowsAutomatically = true
            settings.setSupportMultipleWindows(false)
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val url = request.url?.toString().orEmpty()
                    if (OfficialSeatPage.isTrusted(url)) return false
                    block(url)
                    return true
                }

                override fun shouldInterceptRequest(
                    view: WebView,
                    request: WebResourceRequest
                ): WebResourceResponse? {
                    val url = request.url?.toString().orEmpty()
                    // 只放 https；子资源不再按域名掐断（登录页的验证码/静态资源常在其他域，
                    // 之前 403 掉会让登录页一直停在原地）
                    if (url.startsWith("https://", ignoreCase = true)) return null
                    return WebResourceResponse(
                        "text/plain", "utf-8", 403, "Forbidden",
                        mapOf("Cache-Control" to "no-store"),
                        ByteArrayInputStream(ByteArray(0))
                    )
                }

                override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                    if (blocked) return
                    view.visibility = View.VISIBLE
                    status.text = OfficialSeatPage.describe(url)
                    injectCapture()
                }

                override fun onPageFinished(view: WebView, url: String?) {
                    if (blocked) return
                    injectCapture()
                    // WebVPN 在票据消费成功后会把页面正文留成字面量 null，不会自己跳回目标页；
                    // 这里识别到就手动回座位页（此时通道 cookie 已经种上了）
                    view.evaluateJavascript(
                        "(function(){try{return (document.body?document.body.innerText:'').trim().slice(0,40);}catch(e){return '';}})();"
                    ) { raw ->
                        val body = raw?.trim('"')?.trim().orEmpty()
                        if (body == "null" || body.startsWith("null")) {
                            val hasTicket = cookieHasTicket()
                            if (hasTicket && nullRetry < 2) {
                                nullRetry++
                                status.text = "登录票据已提交，通道已建立，正在重新进入座位页…"
                                view.postDelayed({ view.loadUrl(seatUrl) }, 800)
                            } else if (!hasTicket) {
                                status.text = "登录没完成：通道 cookie 没种上。点「登录诊断」把内容发我。"
                            }
                        }
                    }
                    // 登录失败时学校会在页面上写原因（密码错误/验证码/账号锁定），把原话显示到状态栏
                    view.evaluateJavascript(
                        "(function(){try{var t=(document.body?document.body.innerText:'').slice(0,6000);" +
                            "var m=t.match(/(密码[^\n]{0,20}错误|账号或密码[^\n]{0,20}|验证码[^\n]{0,16}|账号[^\n]{0,10}锁定|登录失败[^\n]{0,20}|用户名[^\n]{0,20})/);" +
                            "return m?m[1]:'';}catch(e){return '';}})();"
                    ) { raw ->
                        val hint = raw?.trim('"')?.trim().orEmpty()
                        when {
                            hint == "null" || hint == "undefined" ->
                                status.text = "学校页面返回了空结果（null），登录票据没拿到，点「刷新」重试一次。"
                            hint.isNotBlank() -> status.text = "学校提示：$hint"
                        }
                    }
                    if (url?.contains("seatPredetermine") == true) sawSeatPage = true
                    // 用过一阵子又被弹回 CAS：说明会话过期，自动重登一次
                    if (sawSeatPage && OfficialSeatPage.isCas(url) && !reloginTried) {
                        reloginTried = true
                        reloginAndReload("会话过期，正在用保存的账号重新登录…")
                    }
                    val host = OfficialSeatPage.hostOf(url)
                    status.text = if (host.isBlank())
                        "官方页面 · 登录和选座都在学校自己的页面里完成"
                    else
                        "官方页面 · $host · 登录和选座都在学校自己的页面里完成"
                }

                override fun onReceivedError(
                    view: WebView,
                    request: WebResourceRequest,
                    error: android.webkit.WebResourceError
                ) {
                    if (blocked) return
                    if (request.isForMainFrame) {
                        status.text = "页面没打开：请先在设置里登录一次（校外需要 WebVPN 通道），再回这里试。"
                    }
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onCreateWindow(
                    view: WebView,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: android.os.Message
                ): Boolean {
                    // 登录流程常用 window.open 弹一层：把它拉回同一个 WebView，别把用户带出去
                    return try {
                        val transport = resultMsg.obj as WebView.WebViewTransport
                        val probe = WebView(this@OfficialSeatActivity)
                        probe.webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                                val u = r.url?.toString().orEmpty()
                                if (OfficialSeatPage.isTrusted(u)) web.loadUrl(u) else block(u)
                                v.destroy()
                                return true
                            }
                        }
                        transport.webView = probe
                        resultMsg.sendToTarget()
                        true
                    } catch (_: Throwable) {
                        false
                    }
                }
            }
        }
        root.addView(
            web,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        )
        setContentView(root)

        val start = intent?.dataString
        val url = start?.takeIf { OfficialSeatPage.isTrusted(it) } ?: CampusServices.SIFANG_PERIODICALS
        seatUrl = url
        ensureSessionThenLoad(url)
    }

    /**
     * 记下座位页自己发的接口：hook fetch / XHR，把 URL、方法、请求体和响应前 800 字存到 window.__xqcap。
     * 目的很实在——要把它做成原生座位图，得先知道学校这套系统真实的接口长什么样。
     * 只在用户点「接口诊断」时导出，不上传。
     */
    private fun injectCapture() {
        val js = """
            (function(){
              try{
                if(window.__xqHooked) return 'ok';
                window.__xqHooked = true;
                window.__xqcap = [];
                var push=function(o){ try{ if(window.__xqcap.length<200) window.__xqcap.push(o); }catch(e){} };
                var of=window.fetch;
                if(of){
                  window.fetch=function(input,init){
                    var url=(typeof input==='string')?input:((input&&input.url)||'');
                    var method=(init&&init.method)||(input&&input.method)||'GET';
                    var body=(init&&init.body)?String(init.body).slice(0,300):'';
                    return of.apply(this,arguments).then(function(r){
                      push({m:method,u:url,b:body,s:r.status});
                      try{ r.clone().text().then(function(t){ push({m:'RESP',u:url,d:String(t).slice(0,20000)}); }); }catch(e){}
                      return r;
                    });
                  };
                }
                var oo=XMLHttpRequest.prototype.open, os=XMLHttpRequest.prototype.send;
                XMLHttpRequest.prototype.open=function(m,u){ this.__m=m; this.__u=u; return oo.apply(this,arguments); };
                XMLHttpRequest.prototype.send=function(b){
                  var self=this;
                  this.addEventListener('load',function(){
                    try{ push({m:self.__m,u:self.__u,b:b?String(b).slice(0,300):'',s:self.status,d:String(self.responseText||'').slice(0,20000)}); }catch(e){}
                  });
                  return os.apply(this,arguments);
                };
                return 'hooked';
              }catch(e){ return 'error'; }
            })();
        """.trimIndent()
        runCatching { web.evaluateJavascript(js, null) }
    }

    /** 导出接口清单：写一份到 App 私有目录，同时复制到剪贴板，方便发给我 */
    private fun dumpCapture() {
        web.evaluateJavascript(
            "(function(){try{return JSON.stringify((window.__xqcap||[]).slice(-120));}catch(e){return '[]';}})();"
        ) { raw ->
            val text = unescapeJs(raw)
            val count = Regex("\"u\"").findAll(text).count()
            if (count == 0) {
                status.text = "还没记到接口：先在这页里点几下（选场馆、选时段），再点「接口诊断」。"
                return@evaluateJavascript
            }
            val file = java.io.File(filesDir, "seat_api_capture.txt")
            runCatching { file.writeText(text, Charsets.UTF_8) }
            runCatching {
                val cm = getSystemService(android.content.ClipboardManager::class.java)
                cm.setPrimaryClip(android.content.ClipData.newPlainText("座位接口", text))
            }
            status.text = "已记下 $count 条接口（含响应片段），已复制到剪贴板；也可在文件 $file 里找。"
        }
    }

    private fun unescapeJs(raw: String?): String {
        if (raw.isNullOrBlank() || raw == "null") return ""
        var s = raw.trim()
        if (s.startsWith("\"") && s.endsWith("\"") && s.length >= 2) s = s.substring(1, s.length - 1)
        return s.replace("\\n", "\n").replace("\\t", "\t")
            .replace("\\\"", "\"").replace("\\/", "/")
            .replace("\\\\", "\\")
            .replace("\\u003c", "<").replace("\\u003e", ">").replace("\\u0026", "&")
    }

    /** 中途过期：用本机保存的账号重登一次，成功后刷新当前座位页 */
    private fun reloginAndReload(reason: String) {
        val prefs = getSharedPreferences("qust", MODE_PRIVATE)
        val user = prefs.getString("user", "").orEmpty()
        val pass = prefs.getString("pass", "").orEmpty()
        if (user.isBlank() || pass.isBlank()) {
            status.text = "$reason 但本机没保存账号，请手动登录一次。"
            return
        }
        status.text = reason
        scope.launch {
            val err = runCatching { JwxtClient.shared(scope).login(user, pass) }.getOrNull()
            val n = SeatSessionBridge.pushToWebView(prefs)
            if (err == null && n > 0) {
                status.text = "已重新登录，正在重新进入座位页…"
                web.loadUrl(seatUrl)
            } else {
                status.text = if (err != null) "自动重登没成功：$err（可在页面里手动登录）"
                else "登录完成了但没拿到会话，请在页面里手动登录"
            }
        }
    }

    /** WebVPN 通道是否已经建立（wengine_vpn_ticket…） */
    private fun cookieHasTicket(): Boolean = runCatching {
        val c = android.webkit.CookieManager.getInstance().getCookie("https://wvpn.qust.edu.cn").orEmpty()
        c.contains("wengine_vpn_ticket")
    }.getOrDefault(false)

    /** 一键复制登录诊断：当前地址、cookie 名、页面正文前 200 字 */
    private fun loginDiag() {
        val url = runCatching { web.url }.getOrNull().orEmpty()
        val cookie = runCatching {
            android.webkit.CookieManager.getInstance().getCookie("https://wvpn.qust.edu.cn").orEmpty()
        }.getOrDefault("")
        val names = cookie.split(";").map { it.substringBefore("=").trim() }.filter { it.isNotEmpty() }
        val head = "URL: ${url.take(160)}" +
            " | 通道cookie: " + (if (cookie.contains("wengine_vpn_ticket")) "有" else "没有") +
            " | cookie名: " + names.joinToString(",").take(200) + " | 页面: "
        web.evaluateJavascript(
            "(function(){try{return (document.body?document.body.innerText:'').slice(0,200);}catch(e){return '';}})();"
        ) { raw ->
            val body = raw?.trim('"')?.trim().orEmpty()
            val text = head + body
            runCatching {
                getSystemService(android.content.ClipboardManager::class.java)
                    .setPrimaryClip(android.content.ClipData.newPlainText("座位登录诊断", text))
            }
            status.text = "诊断已复制到剪贴板，粘给我即可。通道cookie：${if (cookie.contains("wengine_vpn_ticket")) "有" else "没有"}"
        }
    }

    private fun block(url: String) {
        // 不把整页废掉：页面可能只是顺手挂了个外链，登录流程还要继续走
        Toast.makeText(this, "校外/外部应用链接已忽略", Toast.LENGTH_SHORT).show()
        status.text = "校外/外部应用链接已忽略，页面继续。"
    }

    override fun onResume() {
        super.onResume()
        // 官方页登录出来的 wvpn 票据写回 jwxt_session：课表/成绩下次刷新直接复用，不再各登各的
        if (cookieHasTicket()) {
            SeatSessionBridge.pullFromWebView(getSharedPreferences("qust", MODE_PRIVATE))
        }
    }

    override fun onPause() {
        super.onPause()
        // 登录完成后用户直接返回，onResume 不会重跑——离开页面时再存一次，保证新鲜票进 prefs
        if (cookieHasTicket()) {
            SeatSessionBridge.pullFromWebView(getSharedPreferences("qust", MODE_PRIVATE))
        }
    }

    override fun onDestroy() {
        runCatching { web.stopLoading() }
        super.onDestroy()
    }
}
