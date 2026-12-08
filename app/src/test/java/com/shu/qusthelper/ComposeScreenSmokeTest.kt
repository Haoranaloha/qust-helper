package com.shu.qusthelper

import android.content.Context
import android.os.Looper
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.shu.qusthelper.compose.ComposeMainActivity
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * 新版 Compose 界面冒烟：能起来、不崩、ContentView 里有内容。
 * （Compose 的语义树断言需要 ui-test 依赖，这里先保证"打开不炸"这一层。）
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w360dp-h640dp-xhdpi")
class ComposeScreenSmokeTest {

    @Test
    fun composeActivityLaunches() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.getSharedPreferences("qust", Context.MODE_PRIVATE).edit()
            .putString("user", "2401010632")
            .putString("pass", "x")
            .putString(
                "kb_json",
                """{"kbList":[{"kcmc":"化工原理A2","cdmc":"3教202","xm":"王晓红",
                   "zcd":"1-16周","xqj":"2","jcor":"1-2"}]}"""
            )
            .apply()

        val activity = Robolectric.buildActivity(ComposeMainActivity::class.java).setup().get()
        shadowOf(Looper.getMainLooper()).idle()

        assertNotNull(activity)
        val content = activity.findViewById<android.view.ViewGroup>(android.R.id.content)
        assertNotNull(content)
        assertTrue("Compose 内容没挂上", content.childCount > 0)
    }
}
