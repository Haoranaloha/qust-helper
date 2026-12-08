package com.shu.qusthelper

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.shu.qusthelper.compose.AcademicParser
import org.json.JSONArray
import org.json.JSONObject

/**
 * 校外取数（两步走，全在同一个 WebView 里）：
 *
 * 第一步：打开数智青科，登录。
 * 第二步：直接从门户跳进教务系统（jwglxt）。
 *   - 进得去：用页面里的同步 XHR 直接打教务的数据接口，课表 / 成绩 / 考试全拿，
 *     和校园网 App 用的是同一套接口、同一套解析，功能完全一样。
 *   - 进不去（403）：退回门户自己的接口，至少把课表和成绩拿回来。
 *
 * 这样就不用猜"门户的 token 存在哪"，浏览器能到哪 App 就能到哪。
 */
class PortalLoginActivity : Activity() {

    companion object {
        const val PORTAL = "https://portal.qust.edu.cn/main.html"
        const val JWXT_SSO = "https://jwglxt.qust.edu.cn/sso/driotlogin"
        const val JWXT_ORIGIN = "https://jwglxt.qust.edu.cn"
        const val KEY_KB = "portal_kb_json"
        const val KEY_AT = "portal_kb_at"
        const val MAX_WEEK = 20

        fun launch(activity: Activity) {
            activity.startActivity(Intent(activity, PortalLoginActivity::class.java))
        }
    }

    private lateinit var web: WebView
    private lateinit var hint: TextView
    private val handler = Handler(Looper.getMainLooper())

    private var stage = 0          // 0 等门户登录, 1 等教务加载, 2 取数中
    private var pageTries = 0
    private var user = ""
    private var jwxtTries = 0
    private var kbSaved = false
    private var kbCount = 0
    private var gradeCount = 0
    private var examCount = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        user = getSharedPreferences("qust", MODE_PRIVATE).getString("user", "") ?: ""

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
        }
        hint = TextView(this).apply {
            text = "正在打开数智青科…"
            textSize = 13f
            setTextColor(Color.parseColor("#444444"))
            setPadding(28, 26, 28, 16)
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(16, 6, 16, 0)
        }
        bar.addView(Button(this).apply {
            text = "取消"
            setOnClickListener { finish() }
        })
        bar.addView(Button(this).apply {
            text = "我已登录，开始取数据"
            setOnClickListener { gotoJwxt() }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        web = WebView(this)
        root.addView(hint, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(web, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        setupWeb()
        web.loadUrl(PORTAL)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWeb() {
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(false)
            cacheMode = WebSettings.LOAD_DEFAULT
            userAgentString = JwxtClient.UA
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        }
        web.webChromeClient = WebChromeClient()
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                val u = url ?: ""
                // 只要真的进到教务系统了（不管是自动点还是用户自己点），立刻开始取数
                if (u.contains("index_initMenu") && stage < 2) {
                    stage = 2
                    fetchFromJwxt(u)
                    return
                }
                when (stage) {
                    0 -> {
                        pageTries++
                        hint.text = "① 数智青科：${u.take(52)}\n登录后会自动进入教务系统…"
                        if (u.contains("IndexStudent")) gotoJwxt()
                        else if (pageTries in 1..40) handler.postDelayed({ checkPortal() }, 800)
                        else hint.text = "① 还没登录进数智青科首页。请在页面里登录，再点上面按钮。"
                    }
                    1 -> {
                        hint.text = "② 正在进教务系统：${u.take(48)}"
                        handler.postDelayed({ judgeJwxt(u) }, 1200)
                    }
                }
            }
        }
    }

    /** 门户首页可能不触发 onPageFinished（SPA 内部跳转），轮询确认 */
    private fun checkPortal() {
        if (stage != 0) return
        web.evaluateJavascript("(function(){try{return location.href+'|'+(document.cookie.indexOf('isLogin=true')>=0?'1':'0')}catch(e){return ''}})()") { v ->
            val s = v?.trim('"').orEmpty()
            if (s.contains("IndexStudent") || s.endsWith("|1")) gotoJwxt()
        }
    }

    /**
     * 第二步：在门户页面里"点"教务系统。
     *
     * 关键：不能自己 loadUrl —— 那是一次没有来源页的跳转，学校 WAF 直接 403；
     * 而用户从门户里点进去时带着 Referer: portal.qust.edu.cn，就被放行。
     * 所以这里用 JS 找到门户上的「教务系统」并 click()，实在找不到才用 location.href 跳。
     */
    private fun gotoJwxt() {
        if (stage >= 1) return
        stage = 1
        hint.text = "② 在门户里点「教务系统」…"
        val js = """
            (function(){
              try {
                var all = [].slice.call(document.querySelectorAll('li,div,span,a,button'));
                var hit = all.filter(function(e){
                  return (e.innerText||'').trim() === '教务系统' && e.offsetParent !== null;
                })[0];
                if (hit) { hit.click(); return 'clicked'; }
                var hit2 = all.filter(function(e){
                  return (e.innerText||'').trim().indexOf('教务系统') === 0 && e.offsetParent !== null;
                })[0];
                if (hit2) { hit2.click(); return 'clicked2'; }
                location.href = 'https://jwglxt.qust.edu.cn/sso/driotlogin';
                return 'navigated';
              } catch(e) { return 'ERR:' + e; }
            })()
        """.trimIndent()
        web.evaluateJavascript(js) { v ->
            val how = v?.trim('"').orEmpty()
            handler.postDelayed({ judgeJwxt(web.url ?: "") }, 5000)
        }
    }

    private fun judgeJwxt(url: String) {
        if (stage != 1) return
        web.evaluateJavascript(
            "(function(){try{var t=document.body?document.body.innerText:'';" +
                "return location.href+'##'+t.slice(0,120)}catch(e){return ''}})()"
        ) { v ->
            val s = v?.trim('"').orEmpty()
            val href = s.substringBefore("##")
            val body = s.substringAfter("##", "")
            val inJwxt = href.contains("index_initMenu") || body.contains("教学管理信息服务平台") ||
                body.contains("我的课表") || body.contains("学生课表")
            val blocked = body.contains("访问策略禁止") || body.contains("403") || href.contains("cas/login")
            if (inJwxt) {
                stage = 2
                fetchFromJwxt(href)
            } else if (blocked) {
                stage = 2
                hint.text = "② 教务进不去（学校挡了校外），改用门户接口…"
                handler.postDelayed({ fetchFromPortal() }, 500)
            } else {
                jwxtTries++
                if (jwxtTries > 8) {
                    stage = 2
                    hint.text = "② 教务没响应，改用门户接口…"
                    handler.postDelayed({ fetchFromPortal() }, 300)
                } else {
                    handler.postDelayed({ judgeJwxt(href) }, 1500)
                }
            }
        }
    }

    // ───────── 路线 A：教务系统能进 —— 用页面内的同步 XHR 打教务接口 ─────────

    private fun fetchFromJwxt(currentUrl: String) {
        hint.text = "③ 已进教务系统，正在取课表 / 成绩 / 考试…"
        val term = Term.current()

        // 课表
        postAsync("/jwglxt/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=N2151&su=$user",
            mapOf("xnm" to term.xnm, "xqm" to term.xqm, "gnmkdm" to "N2151")) { kb ->
            kbCount = runCatching {
                org.json.JSONObject(kb ?: "{}").optJSONArray("kbList")?.length() ?: 0
            }.getOrDefault(0)
            hint.text = "③ 教务取到课表 $kbCount 条，继续取成绩…"
            if (kbCount > 0 && kb != null) {
                kbSaved = true
                getSharedPreferences("qust", MODE_PRIVATE).edit()
                    .putString("kb_json", kb)
                    .putLong(KEY_AT, System.currentTimeMillis())
                    .apply()
            }
            // 成绩：当前学期往前 6 个学期
            fetchGrades(AcademicParser.termKeys(term.xnm, term.xqm, 6), JSONArray(), 0, currentUrl)
        }
    }

    private fun fetchGrades(terms: List<Pair<String, String>>, acc: JSONArray, idx: Int, currentUrl: String) {
        if (idx >= terms.size) {
            fetchExams(terms, acc, currentUrl)
            return
        }
        val (xnm, xqm) = terms[idx]
        hint.text = "③ 取成绩 ${xnm}-${xqm}（${idx + 1}/${terms.size}）"
        postAsync(
            "/jwglxt/cjcx/cjcx_cxXsgrcj.html?doType=query&gnmkdm=N305005&su=$user",
            mapOf(
                "xnm" to xnm, "xqm" to xqm,
                "queryModel.showCount" to "100", "queryModel.currentPage" to "1"
            )
        ) { text ->
            runCatching {
                if (text != null) {
                    val items = JSONObject(text).optJSONArray("items")
                    if (items != null) for (i in 0 until items.length()) acc.put(items.getJSONObject(i))
                }
            }
            fetchGrades(terms, acc, idx + 1, currentUrl)
        }
    }

    private fun fetchExams(terms: List<Pair<String, String>>, grades: JSONArray, currentUrl: String) {
        gradeCount = grades.length()
        if (gradeCount > 0) {
            getSharedPreferences("qust", MODE_PRIVATE).edit()
                .putString("grades_json", JSONObject().put("items", grades).toString())
                .apply()
        }
        // 考试：当前学期没发布就退回上一学期
        val tryTerms = terms.take(2)
        fetchExamAt(tryTerms, 0, currentUrl)
    }

    private fun fetchExamAt(terms: List<Pair<String, String>>, idx: Int, currentUrl: String) {
        if (idx >= terms.size) {
            if (!kbSaved) {
                hint.text = "② 教务没给课表（$kbCount 条），改用门户接口…"
                stage = 2
                fetchFromPortal()
            } else {
                finishOk("教务系统")
            }
            return
        }
        val (xnm, xqm) = terms[idx]
        hint.text = "③ 取考试安排 ${xnm}-${xqm}"
        postAsync(
            "/jwglxt/kwgl/kscx_cxXsksxxIndex.html?doType=query&gnmkdm=N358105&su=$user",
            mapOf(
                "xnm" to xnm, "xqm" to xqm,
                "queryModel.showCount" to "100", "queryModel.currentPage" to "1"
            )
        ) { text ->
            val has = text != null && text.contains("items") && !text.contains("\"items\":[]")
            if (has) {
                examCount = runCatching {
                    org.json.JSONObject(text ?: "{}").optJSONArray("items")?.length() ?: 0
                }.getOrDefault(0)
                getSharedPreferences("qust", MODE_PRIVATE).edit().putString("exams_json", text).apply()
                finishOk("教务系统")
            } else {
                fetchExamAt(terms, idx + 1, currentUrl)
            }
        }
    }

    // ───────── 路线 B：教务进不去 —— 退回门户接口 ─────────

    private fun fetchFromPortal() {
        stage = 3
        hint.text = "② 教务进不去，改用门户接口…"
        web.loadUrl(PORTAL)
        // 等 SPA 起来 + token 落地，再开始拉
        handler.postDelayed({ waitTokenThenFetch(0) }, 2500)
    }

    /** 门户的 token 是页面自己换出来的，等它出现（最多 ~15 秒）；没有也照试，好把真实报错显示出来 */
    private fun waitTokenThenFetch(tryCount: Int) {
        web.evaluateJavascript("(function(){try{var t=localStorage.getItem('token')||'';return t.length+''}catch(e){return '-1'}})()") { raw ->
            val len = raw?.trim('"')?.toIntOrNull() ?: -1
            if (len > 100 || tryCount >= 10) {
                hint.text = "③ 门户取课表（token ${if (len > 100) "已就绪" else "没拿到，试 cookie"}）…"
                handler.post { portalWeek(1, LinkedHashMap(), "") }
            } else {
                handler.postDelayed({ waitTokenThenFetch(tryCount + 1) }, 1500)
            }
        }
    }

    private fun portalWeek(w: Int, acc: LinkedHashMap<Int, String>, lastSnippet: String) {
        if (w > MAX_WEEK) {
            if (acc.isEmpty()) {
                hint.text = "两条路都没取到数据。\n门户返回：${lastSnippet.take(90)}"
                stage = 0
                return
            }
            val kb = PortalClient.mergeRawWeeks(acc)
            getSharedPreferences("qust", MODE_PRIVATE).edit()
                .putString(KEY_KB, kb)
                .putString("kb_json", kb)
                .putLong(KEY_AT, System.currentTimeMillis())
                .apply()
            finishOk("数智青科门户")
            return
        }
        hint.text = "③ 门户取课表：第 $w/$MAX_WEEK 周"
        val js = """
            window.__r = null;
            (function(){
              var tk = '';
              try { tk = localStorage.getItem('token') || ''; } catch(e) {}
              var h = tk ? {'X-Id-Token': tk} : {};
              fetch('/portalApi/v1/course/timetable?week=$w', {headers: h, credentials: 'include'})
                .then(function(r){ return r.text(); })
                .then(function(t){ window.__r = t; })
                .catch(function(e){ window.__r = 'ERR:' + e; });
            })();
        """.trimIndent()
        web.evaluateJavascript(js) { }
        pollVar(deadline = System.currentTimeMillis() + 8000) { text ->
            var snippet = lastSnippet
            if (text != null && (text.contains("\"code\":0") || text.contains("\"code\": 0"))) {
                acc[w] = text
            } else if (text != null) {
                snippet = text
            }
            handler.post { portalWeek(w + 1, acc, snippet) }
        }
    }

    /** 轮询 window.__r，异步请求的结果放这里 */
    private fun pollVar(deadline: Long, then: (String?) -> Unit) {
        if (System.currentTimeMillis() > deadline) {
            then(null)
            return
        }
        web.evaluateJavascript("(function(){return (window.__r===null||window.__r===undefined)?'__P__':String(window.__r)})()") { raw ->
            val s2 = unescapeJs(raw)
            if (s2 == "__P__") handler.postDelayed({ pollVar(deadline, then) }, 300)
            else handler.post { then(if (s2.startsWith("ERR")) null else s2) }
        }
    }

    // ───────── 工具 ─────────

    /** 在页面里异步 POST 表单，结果放 window.__r，由 pollVar 取回 */
    private fun postAsync(url: String, form: Map<String, String>, then: (String?) -> Unit) {
        val entries = form.entries.joinToString(",") { "'${it.key}':'${it.value}'" }
        val js = """
            window.__r = null;
            (function(){
              try {
                var data = {$entries};
                var body = Object.keys(data).map(function(k){
                  return encodeURIComponent(k) + '=' + encodeURIComponent(data[k]);
                }).join('&');
                fetch(location.origin + '$url', {
                  method: 'POST',
                  headers: {'Content-Type': 'application/x-www-form-urlencoded; charset=UTF-8'},
                  body: body,
                  credentials: 'include'
                }).then(function(r){ return r.text(); })
                  .then(function(t){ window.__r = t; })
                  .catch(function(e){ window.__r = 'ERR:' + e; });
              } catch(e) { window.__r = 'ERR:' + e; }
            })();
        """.trimIndent()
        web.evaluateJavascript(js) { }
        pollVar(deadline = System.currentTimeMillis() + 10000) { text -> handler.post { then(text) } }
    }

    private fun unescapeJs(raw: String?): String {
        var s = raw?.trim().orEmpty()
        if (s == "null" || s.isEmpty()) return "ERR:empty"
        if (s.startsWith("\"") && s.endsWith("\"") && s.length > 2) {
            s = s.substring(1, s.length - 1)
                .replace("\\\"", "\"")
                .replace("\\\\", "\\")
        }
        return s
    }

    private fun finishOk(source: String) {
        hint.text = if (source == "教务系统")
            "已从教务取到：课表 $kbCount 条 / 成绩 $gradeCount 门 / 考试 $examCount 场\n返回中…"
        else
            "已从 $source 取到数据，返回中…"
        setResult(RESULT_OK, Intent().putExtra("source", source))
        handler.postDelayed({ finish() }, 600)
    }

    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack() else super.onBackPressed()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        runCatching { web.destroy() }
        super.onDestroy()
    }
}
