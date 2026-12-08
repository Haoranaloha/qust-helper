package com.shu.qusthelper

import android.content.ComponentName
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.shu.qusthelper.compose.ComposeMainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 启动入口只能是新版 Compose 界面；旧版（View/XML 那套）已经整包删掉 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LauncherEntryTest {

    @Test
    fun launcherIsComposeActivity() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val launch = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
        assertNotNull("找不到启动入口", launch)
        assertEquals(ComposeMainActivity::class.java.name, launch!!.component?.className)
    }

    @Test
    fun legacyMainActivityIsRemoved() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val legacy = ComponentName(ctx.packageName, ctx.packageName + ".MainActivity")
        val stillThere = runCatching { ctx.packageManager.getActivityInfo(legacy, 0) }.isSuccess
        assertFalse("旧版 MainActivity 又被打进包里了（删掉能省体积）", stillThere)
    }

    @Test
    fun legacyLibraryActivitiesAreRemoved() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        for (name in listOf("LibraryActivity", "LibLoginActivity", "SeatPickerActivity", "SeatWebViewActivity")) {
            val c = ComponentName(ctx.packageName, ctx.packageName + ".$name")
            val stillThere = runCatching { ctx.packageManager.getActivityInfo(c, 0) }.isSuccess
            assertFalse("$name 应该已经被删掉", stillThere)
        }
    }
}
