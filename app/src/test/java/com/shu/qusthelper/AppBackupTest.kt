package com.shu.qusthelper

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import com.shu.qusthelper.compose.AppBackup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 备份：不导出账号类数据、能原样恢复、自动备份一天一次并只留 7 份 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AppBackupTest {

    private lateinit var ctx: Context
    private lateinit var prefs: SharedPreferences

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        prefs = ctx.getSharedPreferences("qust", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        AppBackup.files(ctx).forEach { it.delete() }
    }

    @Test
    fun exportSkipsCredentialsAndIdentity() {
        prefs.edit()
            .putString("user", "2401010632")
            .putString("pass", "secret-pass")
            .putString("portal_token", "token-value")
            .putString("web_cookie", "JSESSIONID=abc")
            .putString("profile_name", "张皓然")
            .putString("profile_xh", "2401010632")
            .putString(com.shu.qusthelper.AiSummary.PREF_KEY, "sk-should-not-export")
            .putString("kb_json", "{\"kbList\":[]}")
            .apply()

        val json = AppBackup.export(prefs, "9.9")
        assertTrue(json.contains("kb_json"))
        assertFalse("学号密码不能进备份", json.contains("secret-pass"))
        assertFalse(json.contains("token-value"))
        assertFalse(json.contains("JSESSIONID"))
        assertFalse(json.contains("张皓然"))
        assertFalse(json.contains("sk-should-not-export"))
        assertFalse(json.contains("\"user\""))
        assertFalse(json.contains("profile_xh"))
    }

    @Test
    fun roundTripRestoresValues() {
        prefs.edit()
            .putString("kb_json", "{\"kbList\":[{\"kcmc\":\"化工原理\"}]}")
            .putString("todos_json", "[]")
            .putInt("rem_lead_x", 15)
            .putLong("portal_kb_at", 1765000000000L)
            .putBoolean("demo_mode", false)
            .putStringSet("fav_room_1教202", setOf("a", "b"))
            .apply()

        val json = AppBackup.export(prefs, "9.9")
        prefs.edit().clear().commit()
        val r = AppBackup.import(prefs, json)

        assertTrue(r.ok)
        assertEquals(6, r.restored)
        assertEquals("{\"kbList\":[{\"kcmc\":\"化工原理\"}]}", prefs.getString("kb_json", null))
        assertEquals(15, prefs.getInt("rem_lead_x", 0))
        assertEquals(1765000000000L, prefs.getLong("portal_kb_at", 0L))
        assertEquals(setOf("a", "b"), prefs.getStringSet("fav_room_1教202", emptySet()))
    }

    @Test
    fun garbageFileIsRejected() {
        val r = AppBackup.import(prefs, "这不是 JSON")
        assertFalse(r.ok)
        assertNotNull(r.error)
        assertEquals(0, r.restored)
    }

    @Test
    fun wrongSchemaIsRejected() {
        val r = AppBackup.import(prefs, "{\"schema\":99,\"values\":{}}")
        assertFalse(r.ok)
        assertTrue(r.error!!.contains("schema=99"))
    }

    @Test
    fun importRefusesCredentialsEvenIfHandEdited() {
        val hand = "{\"schema\":1,\"exportedAt\":1765000000000,\"version\":\"9.9\"," +
            "\"values\":{\"user\":{\"t\":\"s\",\"v\":\"2401010632\"}," +
            "\"kb_json\":{\"t\":\"s\",\"v\":\"{\\\"kbList\\\":[]}\"}}}"
        val r = AppBackup.import(prefs, hand)
        assertTrue(r.ok)
        assertEquals(1, r.restored)
        assertEquals(1, r.skipped)
        assertEquals("", prefs.getString("user", ""))
        assertEquals("{\"kbList\":[]}", prefs.getString("kb_json", null))
    }

    @Test
    fun describeShowsTimeAndCount() {
        val json = AppBackup.export(prefs, "9.9", 1765000000000L)
        val d = AppBackup.describe(json)
        assertNotNull(d)
        assertTrue(d!!.contains("9.9"))
        assertNull(AppBackup.describe("nope"))
    }

    @Test
    fun autoBackupRunsAtMostOnceADay() {
        prefs.edit().putBoolean(AppBackup.PREF_AUTO, true).apply()
        val base = 1_765_000_000_000L
        val first = AppBackup.autoBackupIfDue(ctx, prefs, "9.9", base)
        assertNotNull(first)
        assertNull("一小时内不该再备份", AppBackup.autoBackupIfDue(ctx, prefs, "9.9", base + 3_600_000L))
        val second = AppBackup.autoBackupIfDue(ctx, prefs, "9.9", base + 25 * 3_600_000L)
        assertNotNull(second)
        assertEquals(2, AppBackup.files(ctx).size)
    }

    @Test
    fun autoBackupOffDoesNothing() {
        assertNull(AppBackup.autoBackupIfDue(ctx, prefs, "9.9", 1_765_000_000_000L))
        assertTrue(AppBackup.files(ctx).isEmpty())
    }

    @Test
    fun pruneKeepsOnlySeven() {
        repeat(10) { i ->
            AppBackup.autoBackup(ctx, prefs, "9.9", 1_765_000_000_000L + i * 3_600_000L)
        }
        assertEquals(7, AppBackup.files(ctx).size)
        // 最新的那份应该还在
        val newest = AppBackup.files(ctx).first()
        assertTrue(newest.name.endsWith(".json"))
        assertTrue("最新备份要保留", newest.readText().contains("schema"))
    }
}
