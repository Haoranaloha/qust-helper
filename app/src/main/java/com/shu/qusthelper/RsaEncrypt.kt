package com.shu.qusthelper

import android.graphics.Color
import android.util.Base64
import java.math.BigInteger
import java.security.SecureRandom

/** 正方教务系统登录密码 RSA(PKCS#1 v1.5) 加密 */
object RsaEncrypt {

    private val rnd = SecureRandom()

    /**
     * 新版统一身份认证（cas.qust.edu.cn）返回的是 PEM 公钥，
     * 用标准 X509 / PKCS#1 v1.5 加密，调用方再拼上 "__RSA__" 前缀。
     */
    fun encryptWithPem(password: String, pem: String): String? = try {
        val cleaned = pem
            .replace("-----BEGIN PUBLIC KEY-----", "")
            .replace("-----END PUBLIC KEY-----", "")
            .replace("-----BEGIN RSA PUBLIC KEY-----", "")
            .replace("-----END RSA PUBLIC KEY-----", "")
            .replace(Regex("\\s"), "")
        val der = Base64.decode(cleaned, Base64.DEFAULT)
        val spec: java.security.spec.X509EncodedKeySpec = java.security.spec.X509EncodedKeySpec(der)
        val key = try {
            java.security.KeyFactory.getInstance("RSA").generatePublic(
                java.security.spec.X509EncodedKeySpec(der)
            )
        } catch (e: Exception) {
            // 兼容 PKCS#1（BEGIN RSA PUBLIC KEY）
            val pkcs1 = toX509(der) ?: throw e
            java.security.KeyFactory.getInstance("RSA").generatePublic(
                java.security.spec.X509EncodedKeySpec(pkcs1)
            )
        }
        val cipher = javax.crypto.Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, key)
        Base64.encodeToString(cipher.doFinal(password.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    } catch (e: Exception) {
        null
    }

    /** PKCS#1 RSAPublicKey → X509 SubjectPublicKeyInfo（补 AlgorithmIdentifier 头） */
    private fun toX509(pkcs1: ByteArray): ByteArray? {
        return try {
            val algId = byteArrayOf(
                0x30, 0x0d, 0x06, 0x09, 0x2a, 0x86.toByte(), 0x48, 0x86.toByte(), 0xf7.toByte(),
                0x0d, 0x01, 0x01, 0x01, 0x05, 0x00
            )
            val bitString = byteArrayOf(0x03) + derLen(pkcs1.size + 1) + byteArrayOf(0x00) + pkcs1
            val body = algId + bitString
            byteArrayOf(0x30) + derLen(body.size) + body
        } catch (e: Exception) {
            null
        }
    }

    private fun derLen(len: Int): ByteArray = when {
        len < 128 -> byteArrayOf(len.toByte())
        len < 256 -> byteArrayOf(0x81.toByte(), len.toByte())
        else -> byteArrayOf(0x82.toByte(), (len shr 8).toByte(), len.toByte())
    }

    fun encryptPassword(password: String, modulusB64: String, exponentB64: String): String {
        val n = BigInteger(1, Base64.decode(modulusB64, Base64.DEFAULT))
        val e = BigInteger(1, Base64.decode(exponentB64, Base64.DEFAULT))
        val data = password.toByteArray(Charsets.UTF_8)
        val k = (n.bitLength() + 7) / 8
        val psLen = k - data.size - 3
        if (psLen < 8) throw IllegalArgumentException("密码过长")
        val ps = ByteArray(psLen)
        for (i in 0 until psLen) {
            var b: Int
            do { b = rnd.nextInt(255) + 1 } while (b == 0)
            ps[i] = b.toByte()
        }
        val block = ByteArray(k)
        block[1] = 2
        System.arraycopy(ps, 0, block, 2, psLen)
        block[2 + psLen] = 0
        System.arraycopy(data, 0, block, 3 + psLen, data.size)
        return Base64.encodeToString(BigInteger(1, block).modPow(e, n).toByteArray(), Base64.NO_WRAP)
    }
}

/**
 * 解析正方周次字段，如 "1-16周", "1-15周(单)", "5-18周(双)", "1-6周,8-16周"
 */
object WeekParser {
    fun parseWeeks(zcd: String): Set<Int> {
        val weeks = mutableSetOf<Int>()
        // 按逗号/，分段
        for (seg in zcd.split(",", "，")) {
            val odd = seg.contains("单")
            val even = seg.contains("双")
            val nums = Regex("\\d+").findAll(seg).map { it.value.toInt() }.toList()
            when {
                nums.size >= 2 -> {
                    for (w in nums[0]..nums[1]) {
                        if (odd && w % 2 == 0) continue
                        if (even && w % 2 == 1) continue
                        weeks.add(w)
                    }
                }
                nums.size == 1 -> {
                    val w = nums[0]
                    if (!odd || w % 2 == 1) if (!even || w % 2 == 0) weeks.add(w)
                }
            }
        }
        return weeks
    }

    /** 根据课程名生成稳定好看的配色 */
    private val palette = intArrayOf(
        -0xA47211, -0xFF5D76, -0xD86B5,
        -0x64920E, -0x10A489, -0xC0586A,
        -0x175CC3, -0xAA1932, -0xBA61F0,
        -0x38A269, -0x945C98, -0x2693B9
    )

    fun colorFor(name: String): Int {
        var h = 0
        for (c in name) h = h * 31 + c.code
        return palette[Math.abs(h) % palette.size]
    }
}
