package com.shu.qusthelper

import android.app.NotificationManager
import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.shu.qusthelper.compose.roomDisplay
import com.shu.qusthelper.compose.splitRoom
import com.shu.qusthelper.reminder.ReminderScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** 教室名拆两行：第一行"几教"，第二行门牌号 */
class RoomSplitTest {

    @Test
    fun typicalRoomsSplit() {
        assertEquals("3教" to "202", splitRoom("3教202"))
        assertEquals("1教" to "401", splitRoom("1教401"))
        assertEquals("2教" to "218", splitRoom("2教218"))
        assertEquals("3教" to "A305", splitRoom("3教A305"))
    }

    @Test
    fun shortRoomStaysOneLine() {
        assertEquals("3教" to "", splitRoom("3教"))
        assertNull(splitRoom(""))
        assertNull(splitRoom("   "))
    }

    @Test
    fun roomDisplayPutsNumberOnSecondLine() {
        assertEquals("3教\n202", roomDisplay("3教202"))
        assertEquals("1教\n401", roomDisplay("1教401"))
        // 拆不开的保持原样（界面上会自动缩小字号、允许两行，尽量显示全）
        assertEquals("化工技术基础实验中心", roomDisplay("化工技术基础实验中心"))
        assertEquals("3教", roomDisplay("3教"))
    }

    @Test
    fun longPlaceNameIsNotForced() {
        // 实验中心这种拆不开，返回 null 让卡片整串显示/省略
        assertNull(splitRoom("化工技术基础实验中心"))
    }
}

/** 提醒：测试通知能真发出来 + 结论文案 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ReminderTestNotificationTest {

    @Test
    fun testNowPostsNotification() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.getSharedPreferences("qust", Context.MODE_PRIVATE)
            .edit().putInt(ReminderScheduler.PREF_LEAD, 10).apply()

        val result = ReminderScheduler.testNow(ctx)
        shadowOf(Looper.getMainLooper()).idle()

        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val posted = shadowOf(nm).allNotifications
        assertTrue("测试通知没发出去，结论：$result", posted.isNotEmpty())
        assertNotNull(posted[0])
        assertTrue("结论应该说明已发出，实际：$result", result.contains("测试通知已发出"))
    }

    @Test
    fun channelCreationIsIdempotent() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ReminderScheduler.testNow(ctx)
        ReminderScheduler.testNow(ctx)
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        assertNotNull(nm.getNotificationChannel("class_reminder"))
    }
}
