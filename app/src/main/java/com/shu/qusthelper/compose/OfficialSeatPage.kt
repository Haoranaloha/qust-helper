package com.shu.qusthelper.compose

/**
 * 学校官方页面的地址白名单：只允许校内 HTTPS 域在 App 内打开。
 *
 * 规则（都有测试覆盖）：
 * - 必须 https；
 * - 不允许带用户信息（user:pass@host）；
 * - host 必须在校内域 qust.edu.cn 下，且不能带结尾的点（cas.qust.edu.cn. 这种）；
 * - 端口只能不写或写 443，写 ：  或 :444 都不行。
 *
 * 目的：把「图书馆 / 自习座位预约」这类官方页面放进 App 内手动登录，
 * 同时不让页面把用户带走（weixin://、intent:// 等一律拦下）。
 */
object OfficialSeatPage {

    /** 校内域：*.qust.edu.cn（统一身份认证、WebVPN、图书馆/座位等都在这个域下） */
    private const val SCHOOL_ROOT = "qust.edu.cn"

    fun isTrusted(url: String?): Boolean {
        val raw = url?.trim().orEmpty()
        if (raw.isEmpty()) return false
        val schemeEnd = raw.indexOf("://")
        if (schemeEnd <= 0) return false
        if (!raw.substring(0, schemeEnd).equals("https", ignoreCase = true)) return false

        val rest = raw.substring(schemeEnd + 3)
        // 去掉 path / query / fragment，只留 authority
        val authority = rest.takeWhile { it != '/' && it != '?' && it != '#' }
        if (authority.isEmpty()) return false
        if (authority.contains('@')) return false

        val host: String
        val port: String?
        val colon = authority.lastIndexOf(':')
        if (colon >= 0) {
            host = authority.substring(0, colon)
            port = authority.substring(colon + 1)
        } else {
            host = authority
            port = null
        }
        if (port != null && port != "443") return false
        if (host.isEmpty() || host.endsWith(".")) return false
        val h = host.lowercase()
        return h == SCHOOL_ROOT || h.endsWith(".$SCHOOL_ROOT")
    }

    /** host 是统一身份认证（CAS）——界面只提示，不回显带参数的完整地址 */
    fun isCas(url: String?): Boolean {
        val raw = url?.trim().orEmpty()
        val schemeEnd = raw.indexOf("://")
        if (schemeEnd <= 0) return false
        val authority = raw.substring(schemeEnd + 3).takeWhile { it != '/' && it != '?' && it != '#' }
        return authority.substringBefore(':').lowercase() == "cas.qust.edu.cn"
    }

    /** 取 host（只用于界面提示，不做安全判断） */
    fun hostOf(url: String?): String {
        val raw = url?.trim().orEmpty()
        val schemeEnd = raw.indexOf("://")
        if (schemeEnd <= 0) return ""
        return raw.substring(schemeEnd + 3).takeWhile { it != '/' && it != '?' && it != '#' }.substringBefore(':')
    }

    /** 状态栏文案：只写人话，不带路径和参数（里面可能有 service / ticket） */
    fun describe(url: String?): String = when {
        !isTrusted(url) -> "这个地址不在学校官方域名内，App 不会打开外部应用。"
        isCas(url) -> "正在通过学校统一身份认证（CAS）登录，账号密码只填在官方页面里。"
        url!!.contains("wvpn.qust.edu.cn") -> "正在加载学校 WebVPN 页面…登录后即可选座。"
        else -> "正在加载学校官方页面…"
    }
}
