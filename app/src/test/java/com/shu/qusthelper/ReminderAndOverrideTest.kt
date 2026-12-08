package com.shu.qusthelper

import android.app.AlarmManager
import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.shu.qusthelper.compose.Course
import com.shu.qusthelper.compose.CourseOverride
import com.shu.qusthelper.compose.CourseOverrides
import com.shu.qusthelper.compose.ManualCourse
import com.shu.qusthelper.compose.ScheduleRepo
import com.shu.qusthelper.reminder.ReminderPlan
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
import java.util.Calendar

/** 手动调课/补课：合并逻辑 + 存盘读回 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CourseOverridesTest {

    private val base = listOf(
        Course("化工原理A2", "3教202", "王晓红", "1-16周", (1..16).toSet(), 2, 1, 2),
        Course("传递过程原理", "3教201", "高飞", "1-3周,5-11周", setOf(1, 2, 3, 5, 6, 7, 8, 9, 10, 11), 3, 3, 4)
    )

    @Test
    fun addManualCourseShowsOnlyInThatWeek() {
        val o = CourseOverride(
            manual = listOf(ManualCourse("m1", "补课-实验", "1教401", "李老师", week = 9, day = 5, fromJc = 5, toJc = 6))
        )
        val merged = CourseOverrides.apply(base, o)
        assertEquals(3, merged.size)
        val manual = merged.first { it.name == "补课-实验" }
        assertTrue(manual.manual)
        assertEquals(setOf(9), manual.weeks)
        assertEquals(5, manual.day)
        assertEquals(2, manual.section)          // 5-6 节 → 第 2 大节
    }

    @Test
    fun cancelRemovesOnlyThatWeek() {
        val o = CourseOverride(canceled = listOf(
            com.shu.qusthelper.compose.CancelKey("化工原理A2", week = 9, day = 2, fromJc = 1)
        ))
        val merged = CourseOverrides.apply(base, o)
        val c = merged.first { it.name == "化工原理A2" }
        assertEquals(15, c.weeks.size)           // 16 周少了一周
        assertTrue(!c.weeks.contains(9))
        assertTrue(c.weeks.contains(8))
        // 别的课不受影响
        assertTrue(merged.first { it.name == "传递过程原理" }.weeks.contains(9))
    }

    @Test
    fun cancelAllWeeksDropsCourse() {
        val single = listOf(Course("只上一周", "1教101", "", "9周", setOf(9), 1, 1, 2))
        val o = CourseOverride(canceled = listOf(
            com.shu.qusthelper.compose.CancelKey("只上一周", 9, 1, 1)
        ))
        assertTrue(CourseOverrides.apply(single, o).isEmpty())
    }

    @Test
    fun cancelOnlyMatchesSameSection() {
        val o = CourseOverride(canceled = listOf(
            com.shu.qusthelper.compose.CancelKey("化工原理A2", 9, 2, fromJc = 4)   // 节次对不上
        ))
        val merged = CourseOverrides.apply(base, o)
        assertTrue(merged.first { it.name == "化工原理A2" }.weeks.contains(9))
    }

    @Test
    fun saveAndLoadRoundTrip() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences("qust", Context.MODE_PRIVATE)
        val o = CourseOverride(
            manual = listOf(ManualCourse("m1", "补课", "1教401", "李老师", 9, 5, 5, 6)),
            canceled = listOf(com.shu.qusthelper.compose.CancelKey("化工原理A2", 9, 2, 1))
        )
        CourseOverrides.save(prefs, o)
        val back = CourseOverrides.load(prefs)
        assertEquals(1, back.manual.size)
        assertEquals("补课", back.manual[0].name)
        assertEquals(1, back.canceled.size)
        assertEquals(9, back.canceled[0].week)
    }

    @Test
    fun invalidDataIsDropped() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences("qust", Context.MODE_PRIVATE)
        prefs.edit().putString(
            CourseOverrides.KEY,
            """{"manual":[{"name":"","week":1,"day":1,"fromJc":1,"toJc":2},
                {"name":"坏周次","week":99,"day":1,"fromJc":1,"toJc":2},
                {"name":"好课","week":9,"day":3,"fromJc":3,"toJc":4}],"canceled":[]}"""
        ).apply()
        val o = CourseOverrides.load(prefs)
        assertEquals(1, o.manual.size)
        assertEquals("好课", o.manual[0].name)
    }

    @Test
    fun brokenJsonFallsBackToEmpty() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences("qust", Context.MODE_PRIVATE)
        prefs.edit().putString(CourseOverrides.KEY, "{not json").apply()
        val o = CourseOverrides.load(prefs)
        assertTrue(o.manual.isEmpty() && o.canceled.isEmpty())
        assertNull(prefs.getString("nope", null))
    }
}

/** 上课提醒：时间点计算 + 真的排进 AlarmManager */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ReminderTest {

    /** 周1第1-2节（8:00）的课，学期第 1 周 */
    private val mondayEarly = listOf(
        Course("早起课", "1教101", "张老师", "1-18周", (1..18).toSet(), 1, 1, 2)
    )

    private fun millisOf(y: Int, m: Int, d: Int, h: Int, min: Int): Long =
        Calendar.getInstance().apply {
            set(y, m - 1, d, h, min, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    @Test
    fun triggerIsLeadMinutesBeforeClass() {
        val termStart = ScheduleRepo.termStartMillis()
        val monday8 = termStart + 8 * 60 * 60 * 1000L        // 第1周周一 08:00
        val now = monday8 - 60 * 60 * 1000L                  // 07:00
        val list = ReminderPlan.upcoming(mondayEarly, now, leadMinutes = 10, lookaheadDays = 0)
        assertEquals(1, list.size)
        assertEquals(monday8 - 10 * 60 * 1000L, list[0].atMillis)
        assertEquals("早起课", list[0].courseName)
        // 7 天窗口里同一门课下周还会再出现一次
        assertEquals(2, ReminderPlan.upcoming(mondayEarly, now, 10, lookaheadDays = 7).size)
    }

    @Test
    fun pastTriggersAreSkipped() {
        val termStart = ScheduleRepo.termStartMillis()
        val monday815 = termStart + 8 * 60 * 60 * 1000L + 15 * 60 * 1000L   // 08:15 已经上课
        // 只看今天（lookahead=0）：今天这节课的提醒点已过，不该再排
        assertTrue(ReminderPlan.upcoming(mondayEarly, monday815, 10, lookaheadDays = 0).isEmpty())
    }

    @Test
    fun lookaheadWindowLimitsResults() {
        val termStart = ScheduleRepo.termStartMillis()
        val now = termStart - 86_400_000L * 2        // 开学前的周六
        // 3 天窗口 = 周六/周日/周一，只有周一有课
        assertEquals(1, ReminderPlan.upcoming(mondayEarly, now, 10, lookaheadDays = 3).size)
        // 1 天窗口只看周六，没课
        assertTrue(ReminderPlan.upcoming(mondayEarly, now, 10, lookaheadDays = 1).isEmpty())
    }

    @Test
    fun beforeTermStartNoWeekOneReminderLeak() {
        val termStart = ScheduleRepo.termStartMillis()
        val beforeTerm = termStart - 86_400_000L * 9     // 开学前三周的周一 00:00
        assertTrue(
            "开学前不该算成第 1 周，实际 ${ScheduleRepo.weekOfMillis(beforeTerm)}",
            ScheduleRepo.weekOfMillis(beforeTerm) <= 0
        )
        assertTrue(ReminderPlan.upcoming(mondayEarly, beforeTerm, 10, lookaheadDays = 3).isEmpty())
    }

    @Test
    fun notificationTextMentionsCourseAndRoom() {
        val t = ReminderPlan.Trigger(0, "化工安全与环保", "3教206", 15 * 60 + 30, 17 * 60 + 10, 2)
        val (title, body) = ReminderPlan.notificationText(t, 10)
        assertEquals("还有 10 分钟上课", title)
        assertTrue(body.contains("化工安全与环保"))
        assertTrue(body.contains("3教206"))
        assertTrue(body.contains("15:30-17:10"))
    }

    @Test
    fun schedulerActuallyRegistersAlarms() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences("qust", Context.MODE_PRIVATE)
        val termStart = ScheduleRepo.termStartMillis()
        val courses = (1..3).map { w ->
            Course("课$w", "1教40$w", "", "1-18周", (1..18).toSet(), ((w - 1) % 7) + 1, 1, 2)
        }
        val json = """{"kbList":[""" + courses.joinToString(",") { c ->
            """{"kcmc":"${c.name}","cdmc":"${c.room}","xm":"","zcd":"1-18周","xqj":"${c.day}","jcor":"1-2"}"""
        } + "]}"
        prefs.edit()
            .putString("kb_json", json)
            .putBoolean(ReminderScheduler.PREF_ENABLED, true)
            .putInt(ReminderScheduler.PREF_LEAD, 10)
            .apply()

        ReminderScheduler.reschedule(ctx)
        shadowOf(Looper.getMainLooper()).idle()

        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val scheduled = shadowOf(am).scheduledAlarms
        assertTrue("应该至少排了一个闹钟，实际 ${scheduled.size}", scheduled.isNotEmpty())
        assertTrue("闹钟时间应该在未来", scheduled.all { it.triggerAtTime > System.currentTimeMillis() - 1000 })
    }

    @Test
    fun disabledReminderClearsAlarms() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences("qust", Context.MODE_PRIVATE)
        prefs.edit().putBoolean(ReminderScheduler.PREF_ENABLED, false).apply()
        ReminderScheduler.reschedule(ctx)
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        assertTrue(shadowOf(am).scheduledAlarms.none { it.triggerAtTime > System.currentTimeMillis() })
    }

    @Test
    fun receiverBuildsNotification() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val intent = android.content.Intent(ctx, com.shu.qusthelper.reminder.ClassReminderReceiver::class.java).apply {
            action = com.shu.qusthelper.reminder.ClassReminderReceiver.ACTION_FIRE
            putExtra("name", "化工原理A2")
            putExtra("room", "3教202")
            putExtra("start", 480)
            putExtra("end", 580)
            putExtra("lead", 10)
        }
        com.shu.qusthelper.reminder.ClassReminderReceiver().onReceive(ctx, intent)
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        val posted = shadowOf(nm).allNotifications
        assertEquals(1, posted.size)
        assertNotNull(posted[0])
    }
}
