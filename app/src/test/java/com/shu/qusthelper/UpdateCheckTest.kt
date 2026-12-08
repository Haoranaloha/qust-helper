package com.shu.qusthelper

import com.shu.qusthelper.compose.UpdateCheck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 更新检测：版本号比较不能按字符串比（9.10 比 9.9 新） */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class UpdateCheckTest {

    @Test
    fun normalizeStripsPrefixAndSuffix() {
        assertEquals(listOf(9, 10), UpdateCheck.normalize("v9.10"))
        assertEquals(listOf(9, 9), UpdateCheck.normalize("9.9-beta"))
        assertEquals(listOf(10, 0, 1), UpdateCheck.normalize("V10.0.1"))
    }

    @Test
    fun decimalIsComparedNumerically() {
        assertTrue("9.10 应该比 9.9 新", UpdateCheck.isNewer("v9.10", "9.9"))
        assertFalse(UpdateCheck.isNewer("v9.9", "9.10"))
        assertTrue(UpdateCheck.isNewer("v10.0", "9.99"))
        assertEquals(0, UpdateCheck.compareVersions("v9.9", "9.9"))
    }

    @Test
    fun sameVersionIsNotNewer() {
        assertFalse(UpdateCheck.isNewer("9.9", "9.9"))
        assertFalse(UpdateCheck.isNewer("v9.9.0", "9.9"))
    }

    @Test
    fun parseLatestReleaseJson() {
        val json = """
            {"tag_name":"v9.10","html_url":"https://github.com/Haoranaloha/qust-helper/releases/tag/v9.10",
             "published_at":"2026-12-07T03:00:00Z","body":"- 课表异动"}
        """.trimIndent()
        val latest = UpdateCheck.parse(json)
        assertTrue(latest != null)
        assertEquals("v9.10", latest!!.tag)
        assertTrue(latest.url.contains("v9.10"))
    }

    @Test
    fun badJsonReturnsNull() {
        assertNull(UpdateCheck.parse("<html>403</html>"))
        assertNull(UpdateCheck.parse("{}"))
    }
}
