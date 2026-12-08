package com.shu.qusthelper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPublicKey
import java.util.Base64
import javax.crypto.Cipher

/**
 * 新版统一身份认证（cas.qust.edu.cn）的两块关键逻辑：
 *  1. 从登录页里抠 execution
 *  2. 用 PEM 公钥做 RSA 加密（PKCS#1 v1.5），密文前面要能拼 __RSA__
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class NewCasLoginTest {

    private fun loadText(name: String): String =
        javaClass.classLoader!!.getResourceAsStream(name)!!.bufferedReader().readText()

    @Test
    fun executionIsExtractedFromRealLoginPage() {
        val html = loadText("cas_login.html")
        val execution = Regex("name=\"execution\"\\s+value=\"([^\"]+)\"").find(html)?.groupValues?.get(1)
        assertNotNull("真实 CAS 登录页里应该能抠出 execution", execution)
        assertTrue("execution 应该比较长（UUID_JWT）", execution!!.length > 50)
        assertTrue("execution 应该带下划线分隔", execution.contains('_'))
    }

    @Test
    fun realPublicKeyIsParseable() {
        val pem = loadText("cas_public_key.txt")
        assertTrue("公钥应该是 PEM 格式", pem.contains("BEGIN PUBLIC KEY"))
        // 用真实公钥加密一段密码，密文长度应该是 344 字符的 base64（2048 位）
        val enc = RsaEncrypt.encryptWithPem("QDkjdx@163710", pem)
        assertNotNull("真实公钥应该能加密", enc)
        assertTrue("2048 位 RSA 的密文 base64 长度应为 344，实际 ${enc!!.length}", enc.length in 340..348)
    }

    /** 自己生成一对密钥：加密后用私钥解密，能还原才说明 PKCS#1 填充和 PEM 解析都对 */
    @Test
    fun pemEncryptDecryptRoundTrip() {
        val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val pub = kp.public as RSAPublicKey
        val spki = kp.public.encoded          // X509 SubjectPublicKeyInfo
        val pem = "-----BEGIN PUBLIC KEY-----\n" +
            Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(spki) +
            "\n-----END PUBLIC KEY-----\n"

        val plain = "QDkjdx@163710"
        val enc = RsaEncrypt.encryptWithPem(plain, pem)
        assertNotNull(enc)

        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.DECRYPT_MODE, kp.private)
        val dec = String(cipher.doFinal(Base64.getDecoder().decode(enc!!)), Charsets.UTF_8)
        assertEquals("解密后必须还原原文", plain, dec)
    }

    @Test
    fun brokenPemReturnsNullInsteadOfCrashing() {
        assertEquals(null, RsaEncrypt.encryptWithPem("x", "not a pem"))
        assertEquals(null, RsaEncrypt.encryptWithPem("x", ""))
    }
}
