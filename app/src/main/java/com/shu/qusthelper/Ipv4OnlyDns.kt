package com.shu.qusthelper

import okhttp3.Dns
import java.net.Inet4Address
import java.net.InetAddress

/**
 * 学校 WAF 只放行 IPv4：手机流量优先走 IPv6（240a:… 电信段），
 * 直接请求教务就被判 403「访问策略禁止」。所以这里强制只解析 A 记录，
 * 没有 A 记录时才退回系统结果（纯 IPv6 站点不至于完全废掉）。
 */
object Ipv4OnlyDns : Dns {

    fun pick(all: List<InetAddress>): List<InetAddress> {
        val v4 = all.filterIsInstance<Inet4Address>()
        return if (v4.isNotEmpty()) v4 else all
    }

    override fun lookup(hostname: String): List<InetAddress> = pick(Dns.SYSTEM.lookup(hostname))
}
