package com.shu.qusthelper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/**
 * 学校 WAF 只放行 IPv4：手机优先走 IPv6 就会被 403，
 * 所以 DNS 解析必须把 IPv4 排在最前 / 只留 IPv4。
 */
class Ipv4OnlyDnsTest {

    private fun addr(s: String): InetAddress = InetAddress.getByName(s)

    @Test
    fun mixedAnswersKeepOnlyIpv4() {
        val all = listOf(addr("240a:42b9:a020:71ba:14ff:40ff:fe99:f110"), addr("211.87.155.92"))
        val picked = Ipv4OnlyDns.pick(all)
        assertEquals(1, picked.size)
        assertTrue("必须挑到 IPv4", picked[0] is Inet4Address)
        assertEquals("211.87.155.92", picked[0].hostAddress)
    }

    @Test
    fun onlyIpv6FallsBackToSystemAnswer() {
        val all = listOf(addr("240a:42b9:a020:71ba:14ff:40ff:fe99:f110"))
        val picked = Ipv4OnlyDns.pick(all)
        assertEquals("只有 IPv6 时不能返回空，否则整站不可用", 1, picked.size)
        assertTrue(picked[0] is Inet6Address)
    }

    @Test
    fun allIpv4IsUntouched() {
        val all = listOf(addr("211.87.155.92"), addr("10.24.59.127"))
        val picked = Ipv4OnlyDns.pick(all)
        assertEquals(2, picked.size)
        assertFalse(picked.any { it is Inet6Address })
    }

    @Test
    fun ipv6AddressIsDetectedFromBlockedPage() {
        // 用户手机 2026-11-06 10:28 网页登录时的原文
        val page = "您(IP：240a:42b9:a020:71ba:14ff:40ff:fe99:f110)，没有权限访问相应的资源 (错误代码：403)"
        assertEquals("240a:42b9:a020:71ba:14ff:40ff:fe99:f110", JwxtClient.extractBlockedIp(page))
    }
}
