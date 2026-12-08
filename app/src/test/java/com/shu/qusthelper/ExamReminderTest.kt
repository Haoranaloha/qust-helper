package com.shu.qusthelper

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.shu.qusthelper.compose.ExamItem
import com.shu.qusthelper.reminder.ExamReminder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 考试提醒：时间解析 + 数据落盘 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ExamReminderTest {

    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        ctx.getSharedPreferences("qust", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun parsesExamStartMillisInBeijingTime() {
        val ms = ExamReminder.startMillis("2026-12-25(14:30-16:30)")
        val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("GMT+08:00"))
        cal.timeInMillis = ms!!
        assertEquals(2026, cal.get(java.util.Calendar.YEAR))
        assertEquals(java.util.Calendar.DECEMBER, cal.get(java.util.Calendar.MONTH))
        assertEquals(25, cal.get(java.util.Calendar.DAY_OF_MONTH))
        assertEquals(14, cal.get(java.util.Calendar.HOUR_OF_DAY))
        assertEquals(30, cal.get(java.util.Calendar.MINUTE))
        assertEquals(null, ExamReminder.startMillis("时间待定"))
    }

    @Test
    fun storesAndReschedulesFromPrefs() {
        ExamReminder.storeAndSchedule(
            ctx,
            listOf(
                ExamItem("化工原理", "2026-12-25(14:30-16:30)", "1教203", "四方校区", "12", "张老师", "笔试")
            )
        )
        val raw = ctx.getSharedPreferences("qust", Context.MODE_PRIVATE)
            .getString("exam_reminder_json", null)
        assertTrue(raw.orEmpty().contains("化工原理"))
        // 重排不崩（旧考试全部过期也不崩）
        ExamReminder.reschedule(ctx)
        assertTrue(ExamReminder.isEnabled(ctx))
    }
}
