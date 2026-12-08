package com.shu.qusthelper

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import com.shu.qusthelper.compose.ScheduleChangeLog
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 课表异动：新增 / 取消 / 调整的识别，以及留档条数与顺序 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ScheduleChangeLogTest {

    private lateinit var prefs: SharedPreferences

    @Before
    fun setUp() {
        val ctx: Context = ApplicationProvider.getApplicationContext()
        prefs = ctx.getSharedPreferences("qust", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
    }

    private data class Row(
        val name: String,
        val room: String,
        val teacher: String = "张老师",
        val zcd: String = "1-16周",
        val day: Int = 1,
        val jcor: String = "1-2"
    )

    private fun kb(vararg rows: Row): String {
        val arr = JSONArray()
        rows.forEach { r ->
            arr.put(
                JSONObject()
                    .put("kcmc", r.name)
                    .put("cdmc", r.room)
                    .put("xm", r.teacher)
                    .put("zcd", r.zcd)
                    .put("xqj", r.day)
                    .put("jcor", r.jcor)
            )
        }
        return JSONObject().put("kbList", arr).toString()
    }

    private fun courses(vararg rows: Row) = com.shu.qusthelper.compose.ScheduleRepo.parseCourses(kb(*rows))

    @Test
    fun addedAndRemovedAreDetected() {
        val old = courses(Row("高等数学", "1教202"), Row("大学物理", "2教101"))
        val new = courses(Row("高等数学", "1教202"), Row("化工原理", "1教305"))
        val change = ScheduleChangeLog.diff(old, new)
        assertNotNull(change)
        assertEquals(1, change!!.added.size)
        assertTrue(change.added[0].contains("化工原理"))
        assertEquals(1, change.removed.size)
        assertTrue(change.removed[0].contains("大学物理"))
        assertTrue(change.changed.isEmpty())
    }

    @Test
    fun roomChangeIsReportedAsAdjustment() {
        val old = courses(Row("化工原理", "1教202"))
        val new = courses(Row("化工原理", "1教305"))
        val change = ScheduleChangeLog.diff(old, new)!!
        assertEquals(0, change.added.size)
        assertEquals(0, change.removed.size)
        assertEquals(1, change.changed.size)
        assertTrue(change.changed[0], change.changed[0].contains("教室 1教202 → 1教305"))
    }

    @Test
    fun weekRangeChangeIsReported() {
        val old = courses(Row("化工原理", "1教202", zcd = "1-8周"))
        val new = courses(Row("化工原理", "1教202", zcd = "1-16周"))
        val change = ScheduleChangeLog.diff(old, new)!!
        assertTrue(change.changed[0].contains("周次 1-8周 → 1-16周"))
    }

    @Test
    fun identicalScheduleProducesNothing() {
        val rows = arrayOf(Row("高等数学", "1教202"), Row("大学物理", "2教101"))
        assertNull(ScheduleChangeLog.diff(courses(*rows), courses(*rows)))
    }

    @Test
    fun firstSyncHasNoBaseline() {
        val new = kb(Row("高等数学", "1教202"))
        assertNull(ScheduleChangeLog.record(prefs, "2026-2027-1", null, new))
        assertTrue(ScheduleChangeLog.load(prefs).isEmpty())
    }

    @Test
    fun recordPersistsNewestFirst() {
        val a = kb(Row("高等数学", "1教202"))
        val b = kb(Row("高等数学", "1教202"), Row("化工原理", "1教305"))
        prefs.edit().putString("kb_json", a).apply()
        val change = ScheduleChangeLog.record(prefs, "2026-2027-1", a, b)
        assertNotNull(change)
        assertEquals(1, change!!.total)

        val list = ScheduleChangeLog.load(prefs)
        assertEquals(1, list.size)
        assertEquals("2026-2027-1", list[0].term)
        assertTrue(list[0].added[0].contains("化工原理"))
    }

    @Test
    fun logIsCappedAtMax() {
        var prev = kb(Row("课0", "1教101"))
        repeat(ScheduleChangeLog.MAX + 5) { i ->
            val next = kb(Row("课${i + 1}", "1教101"))
            ScheduleChangeLog.record(prefs, "2026-2027-1", prev, next)
            prefs.edit().putString("kb_json", next).apply()
            prev = next
        }
        val list = ScheduleChangeLog.load(prefs)
        assertEquals(ScheduleChangeLog.MAX, list.size)
        assertTrue("最新的应排在最前", list[0].added[0].contains("课${ScheduleChangeLog.MAX + 5}"))
    }

    @Test
    fun clearEmptiesLog() {
        val a = kb(Row("高等数学", "1教202"))
        val b = kb(Row("化工原理", "1教305"))
        ScheduleChangeLog.record(prefs, "2026-2027-1", a, b)
        assertEquals(1, ScheduleChangeLog.count(prefs))
        ScheduleChangeLog.clear(prefs)
        assertEquals(0, ScheduleChangeLog.count(prefs))
    }
}
