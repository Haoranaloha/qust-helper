package com.shu.qusthelper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 学校 WAF 的 403 页面里带着出口 IP —— 抓出来才能告诉用户"是你手机上的代理被拦了"，
 * 而不是甩一句"登录页异常"。
 */
class BlockedIpTest {

    @Test
    fun real403PageGivesTheExitIp() {
        // 用户手机 2026-11-06 报错里贴的原文
        val page = """
            <h1>出错啦！访问策略禁止您访问该网站，可能的原因为</h1>
            <li>您(IP：185.5.147.228)，没有权限访问相应的资源，请联系管理员以获取相应的访问权限</li>
            <li>(错误代码：403)</li>
        """.trimIndent()
        assertEquals("185.5.147.228", JwxtClient.extractBlockedIp(page))
    }

    @Test
    fun anotherIpFromSameSession() {
        val page = "您(IP：104.155.182.145)，没有权限访问相应的资源 (错误代码：403)"
        assertEquals("104.155.182.145", JwxtClient.extractBlockedIp(page))
    }

    @Test
    fun normalLoginPageIsNotBlocked() {
        assertNull(JwxtClient.extractBlockedIp("<html><title>登录 - 青岛科技大学</title></html>"))
        assertNull(JwxtClient.extractBlockedIp(""))
        assertNull(JwxtClient.extractBlockedIp(null))
    }

    @Test
    fun blockedPageWithoutIpStillReported() {
        // wengine 的图片拦截页没有明文 IP，也要算"被墙"
        assertEquals("未知", JwxtClient.extractBlockedIp("<img src=\"/wengine-auth-failed.png\">"))
    }
}
