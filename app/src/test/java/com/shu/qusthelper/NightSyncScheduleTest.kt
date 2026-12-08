package com.shu.qusthelper

import android.app.AlarmManager
import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * 每晚自动更新（22:00 闹钟）必须真的被排上 ——
 * 之前换 Compose 启动界面后忘了调用 schedule()，功能等于没了。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class NightSyncScheduleTest {

    @Test
    fun scheduleRegistersAnAlarm() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        NightSyncReceiver.schedule(ctx)
        shadowOf(Looper.getMainLooper()).idle()

        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val alarms = shadowOf(am).scheduledAlarms
        assertTrue("夜间同步闹钟没排上", alarms.isNotEmpty())
        assertTrue("闹钟时间应该在未来", alarms.all { it.triggerAtTime > System.currentTimeMillis() - 1000 })
    }
}
