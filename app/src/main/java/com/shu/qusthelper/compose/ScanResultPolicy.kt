package com.shu.qusthelper.compose

import java.net.URI

internal object ScanResultPolicy {
    fun webUrl(text: String): String? {
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        return text.takeIf {
            (uri.scheme.equals("https", true) || uri.scheme.equals("http", true)) &&
                uri.host != null && uri.rawUserInfo == null
        }
    }
}
