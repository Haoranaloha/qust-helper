package com.shu.qusthelper

import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject

/**
 * 青岛科技大学教务系统（jwglxt）客户端。
 *
 * 2026-10 起登入口径变了：直连 jwglxt1~6 + 账号密码(RSA) 在手机流量下进不去，
 * 必须走「智慧青科门户 → 教务管理系统」的 CAS 单点登录：
 *
 *  1. GET  https://jwglxt.qust.edu.cn/sso/driotlogin
 *         → 302 到 https://ipass.qust.edu.cn/tpass/login?service=http%3A%2F%2Fjwglxt.qust.edu.cn%2Fsso%2Fdriotlogin
 *  2. 从 CAS 登录页取 lt / execution
 *  3. POST 同一地址：un / pd(空) / rsa(=strEnc(学号+密码+lt,'1','2','3')) / ul / pl / lt / execution / _eventId=submit
 *     这里的密码是 **DES(strEnc)**，不是 RSA
 *  4. 跟随 302 → jwglxt 拿 JSESSIONID → 落地 xtgl/index_initMenu.html
 *  5. 之后课表/空教室接口都在 BASE 下正常调用
 *
 * v3.3：入口 https/http 都试；请求头带浏览器特征（部分 WAF 会拦安卓 UA）；
 *       万一被回落到教务系统自己的登录页则就地用 RSA 登录；失败时把每一步的
 *       状态码/最终地址/页面标题记进 lastDiag，界面弹出来方便定位。
 */
class JwxtClient(private val scope: CoroutineScope) {

    companion object {
        /** SSO 登录成功后统一使用的主机（门户里"教务管理系统"图标指向的就是它） */
        const val SSO_BASE = "https://jwglxt.qust.edu.cn/jwglxt"

        /** CAS 单点登录入口（教务系统在门户里的应用地址） */
        const val SSO_ENTRY = "https://jwglxt.qust.edu.cn/sso/driotlogin"

        /** 同一个入口的 http 版本 */
        const val SSO_ENTRY_HTTP = "http://jwglxt.qust.edu.cn/sso/driotlogin"

        /**
         * wvpn 隧道里的教务系统站点编码（点门户图标时学校自己生成的，实测稳定）。
         * 手机流量等校外网络下教务系统所有主机都被 wvpn 访问策略拦住（403 wengine-auth-failed），
         * 只有走 https://wvpn.qust.edu.cn/http/<这个>/... 才通。
         */
        const val WVPN = "https://wvpn.qust.edu.cn"
        const val WVPN_JWGLXT = "77726476706e69737468656265737421fae046903f2426416b1b9de29d51367bb4e3"
        const val WVPN_JW_BASE = "$WVPN/http/$WVPN_JWGLXT/jwglxt"
        const val WVPN_SSO_ENTRY = "$WVPN/http/$WVPN_JWGLXT/sso/driotlogin"
        /** 座位系统直连地址（zyyy 对公网开放，直连比 wvpn 稳；被拦时兜底走隧道） */
        const val ZY_BASE = "https://zyyy.qust.edu.cn"

        /** CAS 直连公钥端点（wvpn 版的直连等价物） */
        const val CAS_KEY_DIRECT = "https://cas.qust.edu.cn/cas/jwt/publicKey"

        /** 座位系统（zyyy.qust.edu.cn）在 wvpn 里的隧道哈希（/https/ 形式） */
        const val WVPN_ZY = "77726476706e69737468656265737421eaee588569217d436a468ca88d1b203b"
        const val WVPN_ZY_BASE = "$WVPN/https/$WVPN_ZY"

        /** wvpn 里 CAS 主机的隧道哈希 */
        const val WVPN_CAS = "77726476706e69737468656265737421f3f652d236257b44300d8db9d6562d"
        const val WVPN_CAS_LOGIN = "$WVPN/https/$WVPN_CAS/cas/login"
        const val WVPN_CAS_KEY = "$WVPN/https/$WVPN_CAS/cas/jwt/publicKey"

        /** 新版统一身份认证（2026-11 起） */
        const val CAS_BASE = "https://cas.qust.edu.cn/cas"
        const val CAS_SERVICE = "https%3A%2F%2Fportal.qust.edu.cn%2Fmain.html"

        /** 老直连主机：只在 SSO 失败时兜底使用 */
        val SERVERS = listOf(
            "http://jwglxt6.qust.edu.cn/jwglxt",
            "http://jwglxt5.qust.edu.cn/jwglxt",
            "http://jwglxt4.qust.edu.cn/jwglxt",
            "http://jwglxt3.qust.edu.cn/jwglxt",
            "http://jwglxt2.qust.edu.cn/jwglxt",
            "http://jwglxt1.qust.edu.cn/jwglxt"
        )

        @Volatile var BASE = SSO_BASE
        @Volatile var serverLocked = false

        /** 上次登录走的哪条路："sso" / "direct" */
        @Volatile var lastLoginVia = ""

        /** 上一次登录尝试的逐步诊断（失败时给界面弹框用） */
        @Volatile var lastDiag = ""

        /** 学校 WAF 拒绝时页面上写的出口 IP（null = 没被拒） */
        @Volatile var blockedIp: String? = null

        /** 用户在网页里手动登录后拿到的 cookie（"k=v; k=v"），由界面从 prefs 灌进来 */
        @Volatile var webCookie: String = ""

        /** 上次成功的会话（BASE + cookie），用于复用，避免每次刷新都重新登录 */
        const val KEY_SESSION = "jwxt_session"
        const val KEY_SESSION_BASE = "jwxt_base"

        @Volatile
        var appCtx: android.content.Context? = null

        /**
         * 学校 WAF 的 403 页面长这样：
         *   「您(IP：185.5.147.228)，没有权限访问相应的资源…(错误代码：403)」
         * 返回里面的 IP；不是被墙的页面则返回 null。
         */
        fun extractBlockedIp(html: String?): String? {
            if (html == null || html.isEmpty()) return null
            val blocked = html.contains("访问策略禁止") || html.contains("wengine-auth-failed") ||
                html.contains("没有权限访问相应的资源") || html.contains("错误代码：403")
            if (!blocked) return null
            return Regex("IP[：:]\\s*([0-9a-fA-F:.]{7,45})").find(html)
                ?.groupValues?.get(1)?.trim() ?: "未知"
        }

        /** 用桌面版 UA：门户/WAF 对安卓 UA 的拦截概率更高 */
        const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

        /** 全局共享实例：课表刷新与空教室查询共用同一登录会话 */
        @Volatile
        private var shared: JwxtClient? = null
        fun shared(scope: CoroutineScope): JwxtClient =
            shared ?: synchronized(this) {
                shared ?: JwxtClient(scope).also { shared = it }
            }
    }

    private val cookieStore = HashMap<String, List<Cookie>>()
    private val diag = StringBuilder()

    /** 学校防火墙的 403 页面里带着出口 IP，抓到就给用户看 */
    private fun noteBlocked(html: String?) {
        val ip = extractBlockedIp(html) ?: return
        blockedIp = ip
        d("⛔ 被学校 WAF 拒绝，出口 IP = $ip")
    }

    private fun d(line: String) {
        diag.append(line).append('\n')
    }

    private fun newClient(followRedirects: Boolean): OkHttpClient = TrustAll.apply(
        OkHttpClient.Builder().dns(Ipv4OnlyDns)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .cookieJar(object : CookieJar {
                override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                    // 必须按名字合并，不能整表替换：
                    // CAS 多跳重定向时每个响应只带部分 Set-Cookie，替换会把前几跳的会话 cookie 丢掉，
                    // 表现就是"认证成功后又被弹回统一身份认证页"
                    val list = cookieStore[url.host]?.toMutableList() ?: mutableListOf()
                    for (c in cookies) {
                        list.removeAll { it.name == c.name }
                        list.add(c)
                    }
                    cookieStore[url.host] = list
                }
                override fun loadForRequest(url: HttpUrl): List<Cookie> =
                    cookieStore[url.host] ?: emptyList()
            })
            .followRedirects(followRedirects)
            .followSslRedirects(followRedirects)
    ).build()

    private val client: OkHttpClient = newClient(true)

    var loggedInUser: String? = null
        private set

    val isLoggedIn: Boolean get() = loggedInUser != null

    private fun Request.Builder.browserHeaders(referer: String? = null): Request.Builder = apply {
        header("User-Agent", UA)
        header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8")
        header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
        if (referer != null) header("Referer", referer)
    }

    private fun get(url: String): Response {
        val req = Request.Builder().url(url).get().browserHeaders().build()
        return client.newCall(req).execute()
    }

    /** 把 prefs 里存下的会话装进 cookie 罐（座位链路专用：App 重启后罐子是空的，必须先装） */
    fun hydrateFromPrefs(ctx: android.content.Context): Boolean {
        val prefs = ctx.getSharedPreferences("qust", android.content.Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_SESSION, null)?.takeIf { it.isNotBlank() } ?: return false
        return try {
            val o = JSONObject(raw)
            for (host in o.keys()) {
                val arr = o.optJSONArray(host) ?: continue
                val list = ArrayList<Cookie>()
                for (i in 0 until arr.length()) {
                    val kv = arr.optString(i)
                    val idx = kv.indexOf('=')
                    if (idx <= 0) continue
                    list.add(
                        Cookie.Builder().domain(host).path("/")
                            .name(kv.substring(0, idx)).value(kv.substring(idx + 1)).build()
                    )
                }
                if (list.isNotEmpty()) cookieStore[host] = list
            }
            true
        } catch (e: Exception) {
            false
        }
    }

    /** 座位系统 GET：直连 zyyy 优先；被拦/失败时兜底走 wvpn 隧道。 */
    fun seatGet(path: String): String {
        val direct = runCatching {
            get("$ZY_BASE/" + path.trimStart('/')).use { it.body?.string() ?: "" }
        }.getOrDefault("")
        if (direct.trimStart().startsWith("{")) return direct
        // 兜底：wvpn 隧道（先引导 zyyy 目标站会话再取）
        runCatching { seatBootstrap() }
        val url = WVPN_ZY_BASE + "/" + path.trimStart('/')
        val req = Request.Builder().url(url).get()
            .header("User-Agent", UA)
            .header("Accept", "application/json, text/plain, */*")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", "$WVPN_ZY_BASE/mobile.html")
            .build()
        client.newCall(req).execute().use { r -> return r.body?.string() ?: "" }
    }

    /** wengine 引导：用 wvpn 会话换 zyyy 目标站点的会话 cookie（官方 SPA 启动时就这么干）。
     * 分两步：
     *  1) 先经隧道 GET 一次目标站首页：若 jar 里已有 CAS TGC（课表登录后就有），CAS 会静默跳回并建立 zyyy 会话；
     *  2) 再调 method=get 把目标站会话 cookie 导出（响应体形如 "JSESSIONID=…; ic-cookie=…"，
     *     官方 JS 会把这串直接设到 wvpn 域上——这里手动等价）。 */
    fun seatBootstrap() {
        runCatching {
            // 用「受保护路径」触发：zyyy 后台发现没会话 → 302 CAS（jar 里的 TGC 有效就静默跳回）
            // → zyyy 建会话 → wengine 服务端存好 → 之后 method=get 才能导出来
            val req = Request.Builder().url(WVPN_ZY_BASE + "/ic-web/seatMenu").get()
                .header("User-Agent", UA).build()
            client.newCall(req).execute().use { it.body?.string() }
        }
        val url = "$WVPN/wengine-vpn/cookie?method=get&host=zyyy.qust.edu.cn&scheme=https" +
            "&path=/mobile.html&vpn_timestamp=${System.currentTimeMillis()}"
        // 浏览器里这个请求是页面 JS 发的，自带 Referer；不带的话 wengine 不吐 cookie
        val req = Request.Builder().url(url).get().header("User-Agent", UA)
            .header("Referer", "$WVPN_ZY_BASE/mobile.html").build()
        runCatching {
            client.newCall(req).execute().use { r ->
                val body = r.body?.string().orEmpty()
                for (part in body.split(";")) {
                    val i = part.indexOf('=')
                    if (i <= 0) continue
                    val name = part.substring(0, i).trim()
                    val value = part.substring(i + 1).trim()
                    if (name.isEmpty() || value.isEmpty()) continue
                    val cookie = Cookie.Builder()
                        .domain("wvpn.qust.edu.cn").path("/")
                        .name(name).value(value).build()
                    cookieStore["wvpn.qust.edu.cn"] =
                        (cookieStore["wvpn.qust.edu.cn"] ?: emptyList()).filter { it.name != name } + cookie
                }
            }
        }
    }

    /** 座位系统 POST（JSON body，官方 axios 同款）：直连优先，wvpn 兜底。 */
    fun seatPost(path: String, jsonBody: String): String {
        val direct = runCatching {
            val rr = Request.Builder().url("$ZY_BASE/" + path.trimStart('/'))
                .post(jsonBody.toRequestBody("application/json;charset=utf-8".toMediaType()))
                .header("User-Agent", UA)
                .header("Accept", "application/json, text/plain, */*")
                .header("X-Requested-With", "XMLHttpRequest")
                .header("Referer", "$ZY_BASE/mobile.html")
                .build()
            client.newCall(rr).execute().use { it.body?.string() ?: "" }
        }.getOrDefault("")
        if (direct.trimStart().startsWith("{")) return direct
        runCatching { seatBootstrap() }
        val url = WVPN_ZY_BASE + "/" + path.trimStart('/')
        val req = Request.Builder().url(url)
            .post(jsonBody.toRequestBody("application/json;charset=utf-8".toMediaType()))
            .header("User-Agent", UA)
            .header("Accept", "application/json, text/plain, */*")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", "$WVPN_ZY_BASE/mobile.html")
            .build()
        client.newCall(req).execute().use { r -> return r.body?.string() ?: "" }
    }

    private fun postForm(url: String, form: Map<String, String>, referer: String? = null): Response {
        val body = FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build()
        val req = Request.Builder().url(url).post(body)
            .browserHeaders(referer ?: "$BASE/xtgl/login_slogin.html")
            .build()
        return client.newCall(req).execute()
    }

    // ================= 登录 =================

    /**
     * 登录。优先 CAS 单点，失败退回老直连。诊断信息写进 [lastDiag]。
     * @return null=成功；其它=错误信息
     */
    suspend fun login(user: String, pass: String, force: Boolean = false): String? = withContext(Dispatchers.IO) {
        val err = loginInner(user, pass, force)
        if (err == null) persistSession() else clearSession()
        err
    }

    private suspend fun loginInner(user: String, pass: String, force: Boolean = false): String? {
        blockedIp = null
        cookieStore.clear()
        diag.setLength(0)
        lastLoginVia = ""

        var result: String? = null

        // 0) 上次的会话还能用就别再登录（避免频繁登录被风控）；座位链路传 force=true 跳过这一步，
        //    因为座位要的是「门户 CAS 全套新鲜会话」，reuseSession 只看 prefs 有没有，不校验时效
        if (!force && reuseSession(user)) {
            lastDiag = diag.toString().trim()
            return null
        }

        // 0) 网页登录留下的 cookie 先试一次（用户手动登录过、学校换了认证也照样能用）
        if (tryWebCookie(user)) {
            lastDiag = diag.toString().trim()
            return null
        }

        // 0) 校外（上次走 wvpn）就别浪费时间去给 6 台主机测速了，直连反正 403
        val lastVia = appCtx?.getSharedPreferences("qust", android.content.Context.MODE_PRIVATE)
            ?.getString("last_login_via", "") ?: ""
        if (lastVia.startsWith("wvpn")) {
            d("⏭ 上次走的是 wvpn，跳过主机测速直接走隧道")
            val wvpnErr0 = try {
                wvpnLogin(user, pass)
            } catch (e: Exception) {
                "wvpn 异常(${e.javaClass.simpleName})"
            }
            if (wvpnErr0 == null) {
                lastDiag = diag.toString().trim()
                return null
            }
            d("🌐 直连隧道失败：$wvpnErr0")
        }

        // 0) 先测速：6 个教务主机并行探一下，挑最快的直连（校园网里这条最快）
        val ranked = try {
            rankServersByLatency()
        } catch (e: Exception) {
            d("测速异常：${e.javaClass.simpleName}")
            SERVERS
        }
        val fastest = ranked.firstOrNull()
        if (fastest != null) {
            val fastErr = try {
                tryDirectOn(fastest, user, pass)
            } catch (e: Exception) {
                "${e.javaClass.simpleName}: ${e.message}"
            }
            if (fastErr == null) {
                d("⚡ 最快主机 $fastest 登录成功")
                lastLoginVia = "fast-direct"
                lastDiag = diag.toString().trim()
                return null
            }
            d("⚡ 最快主机 $fastest 直连失败：$fastErr")
        }

        // 0.2) 校外直连被学校关停 → 走学校自己的 wvpn 隧道（校园网里这步很快失败，不影响）
        val wvpnEarly = try {
            wvpnLogin(user, pass)
        } catch (e: Exception) {
            d("wvpn 异常：${e.javaClass.simpleName}: ${e.message}")
            "wvpn 异常(${e.javaClass.simpleName})"
        }
        if (wvpnEarly == null) {
            lastDiag = diag.toString().trim()
            return null
        }
        d("🌐 wvpn 通道未成功：$wvpnEarly")

        // 0.5) 新版统一身份认证（cas.qust.edu.cn：RSA 加密 + execution 表单）
        val casNewErr = try {
            casLogin(user, pass)
        } catch (e: Exception) {
            d("新CAS 异常：${e.javaClass.simpleName}: ${e.message}")
            "新CAS 异常(${e.javaClass.simpleName})"
        }
        if (casNewErr == null) {
            lastDiag = diag.toString().trim()
            return null
        }
        d("🆕 新CAS 登录失败：$casNewErr")

        val ssoErr = try {
            ssoLogin(user, pass)
        } catch (e: Exception) {
            d("SSO 异常：${e.javaClass.simpleName}: ${e.message}")
            "CAS 登录异常(${e.javaClass.simpleName})"
        }
        if (ssoErr == null) {
            result = null
        } else if (ssoErr.contains("学号或密码不正确")) {
            result = ssoErr          // 密码错了不必再试别的
        } else {
            // 2) wvpn 隧道（校外/手机流量的唯一通路）
            val wvpnErr = try {
                wvpnLogin(user, pass)
            } catch (e: Exception) {
                d("wvpn 异常：${e.javaClass.simpleName}: ${e.message}")
                "wvpn 登录异常(${e.javaClass.simpleName})"
            }
            if (wvpnErr == null) {
                result = null
            } else if (wvpnErr.contains("学号或密码不正确")) {
                result = wvpnErr
            } else {
                // 3) 老直连（校园网内可能还能用）
                val directErr = try {
                    directLogin(user, pass)
                } catch (e: Exception) {
                    d("直连异常：${e.javaClass.simpleName}: ${e.message}")
                    "直连异常(${e.javaClass.simpleName})"
                }
                result = if (directErr == null) null
                else "登录失败：$ssoErr｜wvpn：$wvpnErr｜直连：$directErr"
            }
        }

        if (result != null) probeExtra()

        lastDiag = diag.toString().trim()
        return result
    }

    /** 失败时补几项网络探测，方便定位是"主机被拦"还是"页面变了" */
    private fun probeExtra() {
        for (u in listOf("https://wvpn.qust.edu.cn/", "http://wvpn.qust.edu.cn/")) {
            try {
                get(u).use { r ->
                    val h = r.body?.string() ?: ""
                    d("⑤探测 $u → ${r.code} ${r.request.url} title=${titleOf(h)}")
                }
            } catch (e: Exception) {
                d("⑤探测 $u → 失败 ${e.javaClass.simpleName}")
            }
        }
    }

    /**
     * 新版统一身份认证（cas.qust.edu.cn，2026-11 起学校换的门户"数智青科"）：
     *  1. GET CAS 登录页 → 取 execution
     *  2. GET /cas/jwt/publicKey → PEM 公钥 → RSA 加密密码，前面拼 "__RSA__"
     *  3. POST 表单（_eventId=submit，无验证码）→ 拿到 CAS 会话
     *  4. 再 GET 教务的 sso 入口，CAS 自动发票据，落到 index_initMenu
     */
    private fun casLogin(user: String, pass: String): String? {
        val loginUrl = "$CAS_BASE/login?service=$CAS_SERVICE"
        var html = ""
        get(loginUrl).use { r -> html = r.body?.string() ?: "" }
        val execution = Regex("name=\"execution\"\\s+value=\"([^\"]+)\"").find(html)?.groupValues?.get(1)
        if (execution == null) {
            d("🆕 CAS 页没找到 execution（len=${html.length}）")
            return "CAS 登录页异常（没有 execution）"
        }
        val pkText = try {
            get("$CAS_BASE/jwt/publicKey").use { it.body?.string() ?: "" }
        } catch (e: Exception) {
            return "取 CAS 公钥失败(${e.javaClass.simpleName})"
        }
        val pem = if (pkText.contains("BEGIN")) pkText
        else "-----BEGIN PUBLIC KEY-----\n" +
            pkText.trim().chunked(64).joinToString("\n") + "\n-----END PUBLIC KEY-----\n"
        val enc = RsaEncrypt.encryptWithPem(pass, pem) ?: return "密码加密失败"
        d("🆕 CAS execution=${execution.take(16)}… 公钥=${pkText.length}B 密文=${enc.length}B")

        var postText = ""
        var postUrl = ""
        postForm(loginUrl, mapOf(
            "username" to user,
            "password" to "__RSA__$enc",
            "captcha" to "",
            "rememberMe" to "false",
            "currentMenu" to "1",
            "failN" to "-1",
            "mfaState" to "",
            "execution" to execution,
            "_eventId" to "submit"
        ), referer = loginUrl).use { r ->
            postText = r.body?.string() ?: ""
            postUrl = r.request.url.toString()
        }
        if (postText.contains("密码错误") || postText.contains("不正确") || postText.contains("无效")) {
            return "学号或密码不正确"
        }
        d("🆕 CAS POST → ${postUrl.take(60)}")

        // CAS 会话建立后，走教务 SSO 入口拿登录态
        try {
            get(SSO_ENTRY).use { r ->
                val body = r.body?.string() ?: ""
                val url = r.request.url.toString()
                if (url.contains("index_initMenu") || body.contains("教学管理信息服务平台")) {
                    BASE = baseOf(url)
                    serverLocked = true
                    lastLoginVia = "cas-new"
                    loggedInUser = user
                    return null
                }
                d("🆕 教务 SSO 后落点：${url.take(80)}")
            }
        } catch (e: Exception) {
            d("🆕 教务 SSO 异常：${e.javaClass.simpleName}")
        }
        return "CAS 登录成功但没进教务（落点 ${postUrl.take(40)}）"
    }

    /** 智慧青科门户 → 教务系统 CAS 单点登录 */
    private fun ssoLogin(user: String, pass: String): String? {
        // 1. 依次尝试入口（https / http），找到带 lt 的 CAS 登录页
        var casHtml = ""
        var casUrl = ""
        var lastErr: String? = null
        var nativeBase: String? = null

        for (entry in listOf(SSO_ENTRY, SSO_ENTRY_HTTP)) {
            try {
                var code = -1
                var finalUrl = ""
                var body = ""
                get(entry).use { resp ->
                    code = resp.code
                    finalUrl = resp.request.url.toString()
                    body = resp.body?.string() ?: ""
                }
                val lt = Regex("name=\"lt\" value=\"([^\"]*)\"").find(body)?.groupValues?.get(1)
                d("①GET $entry\n   → $code $finalUrl\n   title=${titleOf(body)} lt=${if (lt != null) "有" else "无"} len=${body.length}")

                if (lt != null) {
                    casHtml = body
                    casUrl = finalUrl
                    break
                }
                // 已经是教务系统主页（CAS 会话还在）
                if (finalUrl.contains("/jwglxt/xtgl/")) {
                    BASE = baseOf(finalUrl)
                    serverLocked = true
                    lastLoginVia = "sso"
                    loggedInUser = user
                    d("   → 已有有效会话，直接可用")
                    return null
                }
                // 被回落到了教务系统自己的登录页 → 就地用 RSA 登录
                if (body.contains("csrftoken")) {
                    nativeBase = baseOf(finalUrl)
                    d("   → 拿到的是教务系统原生登录页，改用 RSA 直连登录")
                    break
                }
                lastErr = "未找到 CAS 登录参数(lt)，页面是「${titleOf(body)}」"
            } catch (e: Exception) {
                d("①GET $entry 失败：${e.javaClass.simpleName}: ${e.message}")
                lastErr = "入口打不开(${e.javaClass.simpleName})"
            }
        }

        if (nativeBase != null) {
            return tryDirectOn(nativeBase, user, pass)
        }
        if (casHtml.isEmpty()) return lastErr ?: "CAS 登录页没打开"

        // 2. 取 execution
        val lt = Regex("name=\"lt\" value=\"([^\"]*)\"").find(casHtml)?.groupValues?.get(1)
            ?: return lastErr ?: "未找到 CAS 登录参数(lt)"
        val execution = Regex("name=\"execution\" value=\"([^\"]*)\"").find(casHtml)?.groupValues?.get(1) ?: "e1s1"

        // 3. DES 加密 学号+密码+lt 后提交
        val enc = DesEncrypt.casEncrypt(user + pass + lt)
        if (enc.isEmpty()) return "密码加密失败"

        var bodyText = ""
        var finalUrl = ""
        postForm(casUrl, mapOf(
            "un" to user,
            "pd" to "",
            "rsa" to enc,
            "ul" to user.length.toString(),
            "pl" to pass.length.toString(),
            "lt" to lt,
            "execution" to execution,
            "_eventId" to "submit"
        ), referer = casUrl).use { resp ->
            bodyText = resp.body?.string() ?: ""
            finalUrl = resp.request.url.toString()
        }
        d("②POST $casUrl\n   → $finalUrl\n   title=${titleOf(bodyText)}len=${bodyText.length}")

        val landedInJwglxt = finalUrl.contains("/xtgl/") || bodyText.contains("教学管理信息服务平台")
        if (!landedInJwglxt) {
            return when {
                bodyText.contains("密码") && (bodyText.contains("错误") || bodyText.contains("不正确")) ->
                    "学号或密码不正确"
                bodyText.contains("验证码") -> "需要验证码：请先用手机浏览器登录一次智慧青科再回来"
                finalUrl.contains("tpass/login") -> "CAS 拒绝了登录"
                else -> "CAS 登录未完成（页面「${titleOf(bodyText)}」）"
            }
        }

        // 4. 用教务系统首页确认会话可用（driotlogin 不带 ticket 时永远 302 回 CAS，不能当探针）
        val landedBase = baseOf(finalUrl)
        val confirmed = try {
            get("$landedBase/xtgl/index_initMenu.html").use { r ->
                val h = r.body?.string() ?: ""
                r.code == 200 && (h.contains("教学管理信息服务平台") || h.contains("index_initMenu"))
            }
        } catch (_: Exception) { false }
        d("③确认 $landedBase/xtgl/index_initMenu.html → ${if (confirmed) "OK" else "失败"}")
        if (!confirmed) return "教务系统会话建立失败"

        BASE = landedBase
        serverLocked = true
        lastLoginVia = "sso"
        loggedInUser = user
        return null
    }

    /**
     * wvpn 隧道登录 —— 校外 / 手机流量下唯一通路。
     *
     * 1. GET https://wvpn.qust.edu.cn/ → 被带回 CAS 登录页（wvpn 包装路径）
     * 2. DES 加密 学号+密码+lt 后 POST（账号密码和门户同一套）
     * 3. GET /http/&lt;jwglxt编码&gt;/sso/driotlogin → 用 CAS 会话换教务系统会话，落地 xtgl/index_initMenu.html
     * 4. 之后课表/空教室接口都走 /http/&lt;编码&gt;/jwglxt/...
     */
    /**
     * 新版 CAS 登录（数智青科那套：execution + __RSA__ 密码）。
     * 返回 null = 已登录/登录成功；否则返回错误描述。
     */
    private fun casLoginAt(loginUrl: String, user: String, pass: String, keyUrl: String = WVPN_CAS_KEY): String? {
        var html = ""
        var url = loginUrl
        try {
            get(loginUrl).use { r ->
                html = r.body?.string() ?: ""
                url = r.request.url.toString()
            }
        } catch (e: Exception) {
            return "打开 CAS 失败(${e.javaClass.simpleName})"
        }
        val execution = Regex("name=\"execution\"[^>]*value=\"([^\"]+)\"").find(html)?.groupValues?.get(1)
        if (execution == null) return null          // 没有表单 = 已经是登录态

        val pk = try {
            get(keyUrl).use { it.body?.string() ?: "" }
        } catch (e: Exception) {
            return "取 CAS 公钥失败(${e.javaClass.simpleName})"
        }
        val pem = if (pk.contains("BEGIN")) pk
        else "-----BEGIN PUBLIC KEY-----\n" + pk.trim().chunked(64).joinToString("\n") +
            "\n-----END PUBLIC KEY-----\n"
        val enc = RsaEncrypt.encryptWithPem(pass, pem) ?: return "密码加密失败"

        var body = ""
        var finalUrl = ""
        try {
            postForm(url, mapOf(
                "username" to user,
                "password" to "__RSA__$enc",
                "captcha" to "",
                "rememberMe" to "false",
                "currentMenu" to "1",
                "failN" to "-1",
                "mfaState" to "",
                "execution" to execution,
                "_eventId" to "submit"
            ), referer = url).use { r ->
                body = r.body?.string() ?: ""
                finalUrl = r.request.url.toString()
            }
        } catch (e: Exception) {
            return "CAS 提交失败(${e.javaClass.simpleName})"
        }
        d("   CAS POST → ${finalUrl.take(90)}")
        if (body.contains("密码错误") || body.contains("用户名或密码不正确") || body.contains("用户不存在")) {
            return "学号或密码不正确"
        }
        if (body.contains("安全验证") && body.contains("当前登录环境异常")) {
            return "CAS 要求二次验证（登录环境异常），请用浏览器登录一次"
        }
        return null
    }

    /**
     * wvpn 通道：学校自己的校外 VPN。
     * 教务系统校外直连已被关闭，但走 wvpn 隧道是学校认可的远程访问方式。
     *   ① wvpn 自身 CAS 登录（新版 RSA 表单）
     *   ② 隧道内再登录一次教务的 SSO
     *   ③ 之后所有接口都走 $WVPN/http/<jwglxt>/jwglxt
     */
    private fun wvpnLogin(user: String, pass: String): String? {
        // 先带现有 cookie 试一次：CAS 有 TGC 时直接过，省掉两次完整登录（冷启动 4.2s → ~2s）
        val cached = wvpnAttempt(user, pass)
        if (cached == null) return null
        // 不行就清干净重来一次（防止旧会话/换账号残留）
        cookieStore.clear()
        return wvpnAttempt(user, pass)
    }

    private fun wvpnAttempt(user: String, pass: String): String? {

        val wvpnService = java.net.URLEncoder.encode("$WVPN/login?cas_login=true", "UTF-8")
        val step1 = casLoginAt("$WVPN_CAS_LOGIN?service=$wvpnService", user, pass)
        if (step1 != null) {
            d("⑥ wvpn 自身登录失败：$step1")
        } else {
            d("⑥ wvpn 自身登录完成")
        }

        var body = ""
        var finalUrl = ""
        try {
            get(WVPN_SSO_ENTRY).use { r ->
                finalUrl = r.request.url.toString()
                body = r.body?.string() ?: ""
            }
        } catch (e: Exception) {
            return "wvpn 隧道打不开(${e.javaClass.simpleName})"
        }
        d("⑦GET $WVPN_SSO_ENTRY\n   → ${finalUrl.take(90)}\n   title=${titleOf(body)}")

        // 隧道里被带去 CAS → 再登一次
        if (finalUrl.contains("/cas/login") && body.contains("execution")) {
            val step2 = casLoginAt(finalUrl, user, pass)
            if (step2 != null) return step2
            try {
                get(WVPN_SSO_ENTRY).use { r ->
                    finalUrl = r.request.url.toString()
                    body = r.body?.string() ?: ""
                }
            } catch (_: Exception) { }
            d("⑦2GET $WVPN_SSO_ENTRY → ${finalUrl.take(90)} title=${titleOf(body)}")
        }

        val ok = finalUrl.contains("/jwglxt/xtgl/") || body.contains("教学管理信息服务平台")
        if (!ok) {
            return if (step1 != null) step1 else "wvpn 内 SSO 未进入教务系统（${titleOf(body)}）"
        }

        BASE = WVPN_JW_BASE
        serverLocked = true
        lastLoginVia = "wvpn"
        loggedInUser = user
        return null
    }

    /** 仅供电脑端 JVM 验证：直接跑 wvpn 链路 */
    internal fun wvpnLoginForTest(user: String, pass: String): String? {
        cookieStore.clear()
        diag.setLength(0)
        lastLoginVia = ""
        val r = wvpnLogin(user, pass)
        lastDiag = diag.toString().trim()
        return r
    }

    /** 座位系统直连 CAS 登录：zyyy 对公网开放，这条链路和 wvpn 无关。
     * 1) auth/userInfo 看是否已登录 → 2) auth/address 拿登录页 →
     * 3) 跟随 302 到 cas.qust.edu.cn 填表（RSA __RSA__，直连公钥端点）→ 4) 落回 zyyy 建会话。 */
    fun loginSeat(user: String, pass: String): String? {
        return try {
            val ui = get("$ZY_BASE/ic-web/auth/userInfo").use { it.body?.string() ?: "" }
            if (ui.contains("\"code\":0")) {
                loggedInUser = user
                persistSession()
                return null
            }
            val fa = java.net.URLEncoder.encode("$ZY_BASE/mobile.html", "UTF-8")
            val addr = get("$ZY_BASE/ic-web/auth/address?finalAddress=$fa").use { it.body?.string() ?: "" }
            val data = Regex("\"data\":\"([^\"]+)\"")
                .find(addr)?.groupValues?.get(1)?.replace("\\/", "/")
                ?: return "拿不到座位登录地址"
            val err = casLoginAt(data, user, pass, CAS_KEY_DIRECT)
            if (err != null) return err
            val ui2 = get("$ZY_BASE/ic-web/auth/userInfo").use { it.body?.string() ?: "" }
            if (!ui2.contains("\"code\":0")) return "CAS 完成但座位会话没建立"
            loggedInUser = user
            persistSession()
            null
        } catch (e: Exception) {
            "座位登录异常(${e.javaClass.simpleName})"
        }
    }

    /** 座位链路专用登录：只做 wvpn 门户 CAS（拿新鲜门户会话 + TGC），
     * 跳过教务目标站的 SSO（那一步会拉 jwglxt 首页，被 WAF 限流时挂很久，座位根本用不到）。
     * 返回 null=成功。之后 seatBootstrap 会用 TGC 静默换 zyyy 目标站会话。 */
    fun loginPortalOnly(user: String, pass: String): String? {
        cookieStore.clear()
        diag.setLength(0)
        val wvpnService = java.net.URLEncoder.encode("$WVPN/login?cas_login=true", "UTF-8")
        val step1 = casLoginAt("$WVPN_CAS_LOGIN?service=$wvpnService", user, pass)
        if (step1 != null) return "门户登录失败：$step1"
        d("⑥ wvpn 门户登录完成（座位链路，跳过教务目标站）")
        lastLoginVia = "wvpn-portal"
        loggedInUser = user
        persistSession()
        return null
    }

    /** 老方式：直连 jwglxtN，用 RSA 加密密码登录 */
    private fun directLogin(user: String, pass: String): String? {
        val errors = ArrayList<String>()
        val ordered = runCatching { kotlinx.coroutines.runBlocking { rankServersByLatency() } }
            .getOrDefault(SERVERS)
        for (base in ordered) {
            val e = try {
                tryDirectOn(base, user, pass)
            } catch (ex: Exception) {
                "${hostOf(base)}: ${ex.javaClass.simpleName}"
            }
            if (e == null) return null
            errors.add(e)
            d("④直连 $base → $e")
        }
        return if (errors.isEmpty()) "教务服务器都连不上" else errors.joinToString("；")
    }

    /** 在指定主机上用 RSA 方式登录，成功返回 null */
    /** 把当前会话（BASE + cookie）存到 prefs */
    private fun persistSession() {
        val ctx = appCtx ?: return
        runCatching {
            ctx.getSharedPreferences("qust", android.content.Context.MODE_PRIVATE).edit()
                .putString("last_login_via", lastLoginVia).apply()
            val o = JSONObject()
            for ((host, list) in cookieStore) {
                val arr = JSONArray()
                for (c in list) arr.put(c.name + "=" + c.value)
                o.put(host, arr)
            }
            ctx.getSharedPreferences("qust", android.content.Context.MODE_PRIVATE).edit()
                .putString(KEY_SESSION, o.toString())
                .putString(KEY_SESSION_BASE, BASE)
                .putString("jwxt_session_owner", loggedInUser)
                .apply()
        }
        // 座位侧已有活票就别动（wvpn 票按目标站点分开：教务票盖过去会把座位会话打掉）；
        // 只有 WebView 空罐时（新装/清过数据）才用课表会话兜底
        runCatching { com.shu.qusthelper.compose.SeatSessionBridge.pushIfNoTicket(
            ctx.getSharedPreferences("qust", android.content.Context.MODE_PRIVATE)
        ) }
    }

    /** 会话被服务器判失效时调用：清掉缓存，下一次 login 会真正重新登录 */
    fun forceRelogin() {
        clearSession()
        cookieStore.clear()
        lastLoginVia = ""
    }

    private fun clearSession() {
        val ctx = appCtx ?: return
        runCatching {
            ctx.getSharedPreferences("qust", android.content.Context.MODE_PRIVATE).edit()
                .remove(KEY_SESSION).remove(KEY_SESSION_BASE).apply()
        }
    }

    /** 用上次存下的会话试一下，能用就直接返回 true（不重新登录） */
    private fun reuseSession(user: String): Boolean {
        val ctx = appCtx ?: return false
        val prefs = ctx.getSharedPreferences("qust", android.content.Context.MODE_PRIVATE)
        if (prefs.getString("jwxt_session_owner", null) != user) return false
        val base = prefs.getString(KEY_SESSION_BASE, null)?.takeIf { it.isNotBlank() } ?: return false
        val raw = prefs.getString(KEY_SESSION, null)?.takeIf { it.isNotBlank() } ?: return false
        return try {
            val o = JSONObject(raw)
            for (host in o.keys()) {
                val arr = o.optJSONArray(host) ?: continue
                val list = ArrayList<Cookie>()
                for (i in 0 until arr.length()) {
                    val kv = arr.optString(i)
                    val idx = kv.indexOf('=')
                    if (idx <= 0) continue
                    list.add(
                        Cookie.Builder().domain(host).path("/")
                            .name(kv.substring(0, idx)).value(kv.substring(idx + 1)).build()
                    )
                }
                cookieStore[host] = list
            }
            BASE = base
            serverLocked = true
            loggedInUser = user
            lastLoginVia = if (base.contains("wvpn")) "wvpn-cached" else "cached"
            d("♻️ 复用上次会话（$base），不再重复登录")
            // 不在这里发请求校验：直接让接下来的取课表当校验，省掉一次 80KB 的首页请求
            true
        } catch (e: Exception) {
            false
        }
    }

    /** 把网页登录拿到的 cookie 灌进 OkHttp 的 cookie 罐子（jwglxt 那几个域名都认） */
    fun importCookieHeader(header: String): Int {
        val pairs = header.split(';').mapNotNull { part ->
            val i = part.indexOf('=')
            if (i <= 0) null else part.substring(0, i).trim() to part.substring(i + 1).trim()
        }.filter { it.first.isNotEmpty() }
        if (pairs.isEmpty()) return 0
        for (host in listOf("jwglxt.qust.edu.cn", "jwglxt1.qust.edu.cn", "jwglxt2.qust.edu.cn",
            "jwglxt3.qust.edu.cn", "jwglxt4.qust.edu.cn", "jwglxt5.qust.edu.cn", "jwglxt6.qust.edu.cn")) {
            cookieStore[host] = pairs.map { (k, v) ->
                Cookie.Builder().domain(host).path("/").name(k).value(v).build()
            }
        }
        BASE = SSO_BASE
        return pairs.size
    }

    /** 用网页登录的 cookie 试一下教务，能进菜单就算成功 */
    fun tryWebCookie(user: String): Boolean {
        if (webCookie.isBlank()) return false
        val n = importCookieHeader(webCookie)
        d("🌐 用网页登录 cookie 试教务（${n} 项）")
        return try {
            get("$SSO_BASE/xtgl/index_initMenu.html").use { r ->
                val html = r.body?.string() ?: ""
                val ok = html.contains("教学管理信息服务平台") || html.contains("xtgl/index_cxYhxx")
                if (ok) {
                    BASE = SSO_BASE
                    serverLocked = true
                    lastLoginVia = "web"
                    loggedInUser = user
                    d("🌐 网页 cookie 有效，直接进教务")
                } else {
                    noteBlocked(html)
                    d("🌐 网页 cookie 失效（${titleOf(html)}）")
                }
                ok
            }
        } catch (e: Exception) {
            d("🌐 网页 cookie 试探异常：${e.javaClass.simpleName}")
            false
        }
    }

    private fun tryDirectOn(base: String, user: String, pass: String): String? {
        val loginPage = get("$base/xtgl/login_slogin.html")
        val html: String
        val finalUrl: String
        loginPage.use {
            html = it.body?.string() ?: ""
            finalUrl = it.request.url.toString()
        }
        val token = Regex("name=\"csrftoken\" value=\"([^\"]+)\"").find(html)?.groupValues?.get(1)
        if (token == null) {
            if (!finalUrl.contains("login_slogin")) {
                // 已经是登录态
                get("$base/xtgl/index_initMenu.html").use { it.close() }
                BASE = base
                serverLocked = true
                lastLoginVia = "direct"
                loggedInUser = user
                return null
            }
            noteBlocked(html)
            if (blockedIp != null) return "${hostOf(base)}: 被学校防火墙拒绝（出口 IP ${blockedIp}）"
            return "${hostOf(base)}: 登录页异常(${titleOf(html)})"
        }

        var enPass = pass
        runCatching {
            get("$base/xtgl/login_getPublicKey.html?time=${System.currentTimeMillis()}").use { pk ->
                val obj = JSONObject(pk.body?.string() ?: "{}")
                val modulus = obj.optString("modulus", "")
                val exponent = obj.optString("exponent", "")
                if (modulus.isNotEmpty()) enPass = RsaEncrypt.encryptPassword(pass, modulus, exponent)
            }
        }

        var bodyText = ""
        postForm("$base/xtgl/login_slogin.html", mapOf(
            "yhm" to user, "mm" to enPass,
            "csrftoken" to token, "language" to "zh_CN"
        ), referer = "$base/xtgl/login_slogin.html").use { bodyText = it.body?.string() ?: "" }

        when {
            bodyText.contains("用户名或密码不正确") -> return "学号或密码不正确"
            bodyText.contains("用户不存在") -> return "学号不存在"
            bodyText.contains("验证码") -> return "${hostOf(base)}: 需要验证码"
        }

        get("$base/xtgl/index_initMenu.html").use { it.close() }
        get("$base/xtgl/index.html").use { it.close() }
        BASE = base
        serverLocked = true
        lastLoginVia = "direct"
        loggedInUser = user
        return null
    }

    /**
     * 6 个教务主机并行测延迟，返回按快慢排序的 base 列表（连不上的排最后）。
     * 每次进 App 重新测，因为哪个主机快是会变的。
     */
    suspend fun rankServersByLatency(timeoutMs: Long = 1200): List<String> =
        kotlinx.coroutines.coroutineScope {
            val probeClient = TrustAll.apply(
                OkHttpClient.Builder().dns(Ipv4OnlyDns)
                    .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                    .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                    .followRedirects(false)
            ).build()

            val jobs = SERVERS.map { base ->
                async(kotlinx.coroutines.Dispatchers.IO) {
                    val t0 = System.currentTimeMillis()
                    val ms = try {
                        val req = Request.Builder()
                            .url("$base/xtgl/login_slogin.html")
                            .browserHeaders()
                            .build()
                        probeClient.newCall(req).execute().use { }
                        System.currentTimeMillis() - t0
                    } catch (e: Exception) {
                        Long.MAX_VALUE
                    }
                    d("⏱ 测速 ${hostOf(base)} = ${if (ms == Long.MAX_VALUE) "失败" else "${ms}ms"}")
                    base to ms
                }
            }
            jobs.awaitAll()
                .sortedBy { it.second }
                .map { it.first }
        }

    private fun baseOf(url: String): String {
        val scheme = url.substringBefore("://", "http")
        val host = url.substringAfter("://").substringBefore("/")
        return if (host.contains("qust.edu.cn")) "$scheme://$host/jwglxt" else SSO_BASE
    }

    private fun hostOf(url: String): String = url.substringAfter("://").substringBefore("/")

    private fun titleOf(html: String): String {
        val t = Regex("<title>(.*?)</title>", RegexOption.IGNORE_CASE).find(html)
            ?.groupValues?.get(1)?.trim() ?: ""
        return if (t.isEmpty()) "-" else t.take(40)
    }

    // ================= 数据接口 =================

    /** 带自动重登的 POST：返回体非 JSON 时重登一次再试 */
    private suspend fun postWithRelogin(user: String, path: String, form: Map<String, String>): Result<String> =
        withContext(Dispatchers.IO) {
            suspend fun once(): Pair<Boolean, String> {
                // 重登后 BASE 可能从直连换成 wvpn 隧道，所以每次都用当前 BASE 拼
                postForm(BASE + path, form).use { resp ->
                    val t = resp.body?.string() ?: ""
                    return Pair(t.trimStart().startsWith("{"), t)
                }
            }
            // 会话明显不在（cookie 罐子空 / 没登录过）就别先白等一次超时，直接登录
            val hasSession = lastLoginVia.isNotBlank() && cookieStore.keys.any { BASE.contains(it) }
            if (!hasSession) {
                forceRelogin()
                val pw0 = prefsPass ?: return@withContext Result.failure(
                    Exception("会话已失效，且没有保存密码（请重新绑定账号）")
                )
                val e0 = login(user, pw0)
                if (e0 != null) return@withContext Result.failure(Exception(e0))
            }

            val (ok1, body1) = once()
            if (ok1) return@withContext Result.success(body1)
            // 关键：先丢掉缓存的会话，否则 login() 会"复用"这条已失效的会话，重试还是失败
            forceRelogin()
            val pw = prefsPass ?: return@withContext Result.failure(
                Exception("会话已失效，且没有保存密码（请重新绑定账号）")
            )
            val err = login(user, pw)
            if (err != null) return@withContext Result.failure(Exception(err))
            val (ok2, body2) = once()
            if (ok2) Result.success(body2)
            else Result.failure(Exception("教务系统响应异常，请稍后再试"))
        }

    private var prefsPass: String? = null
    fun setStoredPass(p: String?) { prefsPass = p }

    suspend fun fetchKb(xnm: String, xqm: String): Result<String> {
        val user = loggedInUser ?: return Result.failure(IllegalStateException("未登录"))
        val path = "/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=N2151&su=$user"
        return postWithRelogin(user, path, mapOf("xnm" to xnm, "xqm" to xqm, "gnmkdm" to "N2151"))
    }

    /**
     * 成绩查询。用「个人成绩」接口（cjcx_cxXsgrcj）：
     * 比 cjcx_cxXsKccjList 多出 jd=绩点、xfjd=学分绩点、kcxzmc=课程性质、jsxm=教师
     */
    suspend fun fetchGrades(xnm: String, xqm: String): Result<String> {
        val user = loggedInUser ?: return Result.failure(IllegalStateException("未登录"))
        val path = "/cjcx/cjcx_cxXsgrcj.html?doType=query&gnmkdm=N305005&su=$user"
        return postWithRelogin(
            user, path,
            mapOf(
                "xnm" to xnm, "xqm" to xqm,
                "queryModel.showCount" to "100",
                "queryModel.currentPage" to "1",
                "queryModel.totalResult" to "-1"
            )
        )
    }

    /** 后台只用已确认属于当前账号的会话，失效时不提交密码或重登。 */
    internal suspend fun fetchGradesForWatch(user: String, xnm: String, xqm: String): String? =
        withContext(Dispatchers.IO) {
            val prefs = appCtx?.getSharedPreferences("qust", android.content.Context.MODE_PRIVATE)
                ?: return@withContext null
            if (prefs.getString("jwxt_session_owner", null) != user || !reuseSession(user)) return@withContext null
            val path = "/cjcx/cjcx_cxXsgrcj.html?doType=query&gnmkdm=N305005&su=$user"
            postForm(BASE + path, mapOf("xnm" to xnm, "xqm" to xqm, "queryModel.showCount" to "100",
                "queryModel.currentPage" to "1", "queryModel.totalResult" to "-1")).use { response ->
                if (response.isSuccessful) response.body?.string() else null
            }
        }

    /** 考试安排（学生考试信息） */
    suspend fun fetchExams(xnm: String, xqm: String): Result<String> {
        val user = loggedInUser ?: return Result.failure(IllegalStateException("未登录"))
        val path = "/kwgl/kscx_cxXsksxxIndex.html?doType=query&gnmkdm=N358105&su=$user"
        return postWithRelogin(
            user, path,
            mapOf(
                "xnm" to xnm, "xqm" to xqm,
                "queryModel.showCount" to "100",
                "queryModel.currentPage" to "1",
                "queryModel.totalResult" to "-1"
            )
        )
    }

    /**
     * 查询空闲教室（场地借用-空闲教室）
     * 固定：四方校区(xqh_id=1)；场地类别默认 **全部**（cdlb_id=""）——
     * 之前写死 001（多媒体教室），一教只返回 11 间、漏掉语音室/机房/制图教室，
     * 实测全类型一教 20 间、二教 20 间（见 2026-11 抓取）。
     */
    suspend fun fetchFreeRooms(
        zcd: Int,
        xqj: String,
        jcd: Int,
        lh: String = "",
        // 默认只查「多媒体教室」：用户要的是 一教/二教/三教 的多媒体教室（含
        // 1教304/305/306/403 这类 sfkjy=否、但仍在 N2155 表里的正常教室；
        // 实验室/机房/语音室/制图教室都不要）
        cdlb: String = "001"
    ): Result<String> {
        val user = loggedInUser ?: return Result.failure(IllegalStateException("未登录"))
        // gnmkdm=N2155 才是「全部教室」那张表：N2154 只返回「可借用」的 39 间，
        // 1教304/305/306/403 这类 sfkjy=否 的教室在 N2154 里永远查不到，
        // 而学校自己的空闲教室页面用的就是 N2155（一教 85 间，含全部实验室）
        val path = "/cdjy/cdjy_cxKxcdlb.html?doType=query&gnmkdm=N2155"
        val form = mapOf(
            "xnm" to Term.current().xnm,
            "xqm" to Term.current().xqm,
            "xqh_id" to "1",
            "cdlb_id" to cdlb,
            "cdejlb_id" to "",
            "qszws" to "", "jszws" to "", "cdmc" to "", "cd_id" to "",
            "lh" to lh,
            "jyfs" to "0",
            "zcd" to zcd.toString(),
            "xqj" to xqj,
            "jcd" to jcd.toString(),
            "cdjylx" to "", "zysx" to "", "sflb" to "", "hbsl" to "", "bbsl" to "",
            "sfyzz" to "", "sfjtjs" to "", "tjsl" to "", "tymbsl" to "", "yczb" to "", "zws" to "",
            "sfbhkc" to "", "kszws1" to "",
            // 一页取 500 条：写成 100 会被截断（实测第16周周二5-6节全部楼号=106 间，
            // 被切掉的正好是排在最后的语音室/制图教室：1教407/408/309/310、2教101…，
            // 用户看到的就是「固定几间教室每次都不显示」）
            "queryModel.showCount" to "500",
            "queryModel.currentPage" to "1",
            "queryModel.totalResult" to "-1",
            "queryModel.pageIndex" to "1"
        )
        return postWithRelogin(user, path, form)
    }
}
