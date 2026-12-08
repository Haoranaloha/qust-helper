package com.shu.qusthelper

import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.*
import okhttp3.*

object TrustAll {
    fun apply(clientBuilder: OkHttpClient.Builder): OkHttpClient.Builder {
        val trustAllCerts = arrayOf<TrustManager>(object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
        })
        val sslContext = SSLContext.getInstance("SSL")
        sslContext.init(null, trustAllCerts, SecureRandom())
        clientBuilder.sslSocketFactory(sslContext.socketFactory, trustAllCerts[0] as X509TrustManager)
        clientBuilder.hostnameVerifier { _, _ -> true }
        return clientBuilder
    }
}
