package com.shu.qusthelper

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.shu.qusthelper.compose.LaundryReminder
import com.shu.qusthelper.compose.LaundryReminderReceiver
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager


@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LaundryReminderTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val alarms get() = shadowOf(context.getSystemService(AlarmManager::class.java))
    private val notifications get() = shadowOf(context.getSystemService(NotificationManager::class.java))

    @Before fun enablePermissions() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>())
            .grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    @Test fun onlyScheduledDeliveryPostsOnceAndClearsReminder() {
        assertTrue(LaundryReminder.start(context, 1))
        val scheduled = requireNotNull(alarms.peekNextScheduledAlarm())
        val receiver = LaundryReminderReceiver()
        val intent = shadowOf(scheduled.operation).savedIntent
        receiver.onReceive(context, intent)
        assertTrue(notifications.allNotifications.isEmpty())
        assertEquals(LaundryReminder.DUE, intent.action)
        val due = scheduled.triggerAtMs
        LaundryReminder.deliver(context, due)
        LaundryReminder.deliver(context, due)
        assertEquals(1, notifications.allNotifications.size)
        assertEquals("洗衣时间到", notifications.allNotifications.single().extras.getCharSequence("android.title"))
        assertEquals(0L, LaundryReminder.deadline(context))
    }

    @Test fun replacesAndCancelsAlarmAndRestoresOnBoot() {
        assertFalse(LaundryReminder.start(context, 0))
        assertTrue(LaundryReminder.start(context, 1))
        val old = LaundryReminder.deadline(context)
        assertTrue(LaundryReminder.start(context, 2))
        assertTrue(LaundryReminder.deadline(context) > old)
        assertEquals(1, alarms.scheduledAlarms.size)
        alarms.nextScheduledAlarm
        LaundryReminderReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertEquals(LaundryReminder.deadline(context), requireNotNull(alarms.peekNextScheduledAlarm()).triggerAtMs)
        LaundryReminder.cancel(context)
        assertTrue(alarms.scheduledAlarms.isEmpty())
        assertEquals(0L, LaundryReminder.deadline(context))
    }
}
