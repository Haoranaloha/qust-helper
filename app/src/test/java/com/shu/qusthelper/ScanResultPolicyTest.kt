package com.shu.qusthelper.compose

import org.junit.Assert.*
import org.junit.Test

class ScanResultPolicyTest {
    @Test fun onlyExplicitWebUrlsAreOfferedForOpening() {
        assertEquals("https://example.org/path", ScanResultPolicy.webUrl("https://example.org/path"))
        listOf("javascript:alert(1)", "intent://example.org", "https://trusted.org@other.org",
            "https:///missing-host", "example.org", "https://example.org/a\nb").forEach {
            assertNull(it, ScanResultPolicy.webUrl(it))
        }
    }
}
