package com.shu.qusthelper

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.shu.qusthelper.reminder.ReminderPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 每节课的提醒设置：默认跟随全局，可单独指定，也可以整节静音 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ReminderPrefsTest {

    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        ctx.getSharedPreferences("qust", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun defaultFollowsGlobal() {
        assertNull("没设置时应该是 null（跟随全局）", ReminderPrefs.leadOf(ctx, "化工原理A2"))
        assertEquals(10, ReminderPrefs.effectiveLead(ctx, "化工原理A2", 10))
    }

    @Test
    fun customLeadOverridesGlobal() {
        ReminderPrefs.setLead(ctx, "化工原理A2", 20)
        assertEquals(20, ReminderPrefs.effectiveLead(ctx, "化工原理A2", 10))
        assertEquals(10, ReminderPrefs.effectiveLead(ctx, "别的课", 10))
    }

    @Test
    fun zeroMeansMuted() {
        ReminderPrefs.setLead(ctx, "体育", 0)
        assertTrue(ReminderPrefs.isMuted(ctx, "体育"))
        assertNull("静音的课不该排闹钟", ReminderPrefs.effectiveLead(ctx, "体育", 10))
    }

    @Test
    fun clearingRestoresDefault() {
        ReminderPrefs.setLead(ctx, "体育", 0)
        ReminderPrefs.setLead(ctx, "体育", null)
        assertFalse(ReminderPrefs.isMuted(ctx, "体育"))
        assertEquals(10, ReminderPrefs.effectiveLead(ctx, "体育", 10))
    }

    @Test
    fun courseNamesAreIndependent() {
        ReminderPrefs.setLead(ctx, "化工原理A2", 5)
        assertEquals(5, ReminderPrefs.effectiveLead(ctx, "化工原理A2", 10))
        assertEquals(10, ReminderPrefs.effectiveLead(ctx, "化工安全与环保", 10))
    }
}
