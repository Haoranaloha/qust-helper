package com.shu.qusthelper

import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** 空教室页冒烟测试：周次条每屏 5 格、当前周（第9周）居中、不会出现半截格子 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w360dp-h640dp-xhdpi")
class FreeRoomScreenSmokeTest {

    @Test
    fun weekChipsCenteredOnCurrentWeek() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.getSharedPreferences("qust", Context.MODE_PRIVATE).edit()
            .putString("user", "2401010632")
            .putString("pass", "x")
            .apply()

        val activity = Robolectric.buildActivity(FreeRoomActivity::class.java).setup().get()
        shadowOf(Looper.getMainLooper()).idle()

        val weekRow = findWeekRow(activity.window.decorView, 18)
        assertNotNull("没找到 18 格的周次条", weekRow)
        val scroll = weekRow!!.parent as HorizontalScrollView
        val chipW = weekRow.getChildAt(0).layoutParams.width
        assertTrue("格子宽度应该 > 0", chipW > 0)
        assertEquals("5 格应该正好铺满一屏", scroll.width, chipW * 5)

        // 按"当前教学周"居中（写死周次会随日期过期）
        val week = com.shu.qusthelper.compose.ScheduleRepo.currentWeek()
        val expectedFirst = (week - 1 - 2).coerceIn(0, 13)
        assertEquals("第${week}周应该滚到中间（整格倍数）", expectedFirst * chipW, scroll.scrollX)
    }

    /** 找到那一行有 count 个等宽子 View 的 LinearLayout */
    private fun findWeekRow(v: View, count: Int): LinearLayout? {
        if (v is LinearLayout && v.childCount == count) {
            val first = v.getChildAt(0)
            if (first.layoutParams?.width ?: 0 > 0) return v
        }
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                findWeekRow(v.getChildAt(i), count)?.let { return it }
            }
        }
        return null
    }
}
