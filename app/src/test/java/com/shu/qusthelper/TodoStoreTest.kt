package com.shu.qusthelper

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.shu.qusthelper.compose.TodoStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 待办：增删改 + 排序 + 今天到期统计 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TodoStoreTest {

    private lateinit var prefs: android.content.SharedPreferences

    @Before
    fun setUp() {
        val ctx: Context = ApplicationProvider.getApplicationContext()
        prefs = ctx.getSharedPreferences("qust", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
    }

    @Test
    fun addAndLoad() {
        TodoStore.add(prefs, "交化工原理作业", "2026-11-20")
        TodoStore.add(prefs, "背单词", "")
        val list = TodoStore.load(prefs)
        assertEquals(2, list.size)
        assertTrue(list.any { it.title == "交化工原理作业" })
    }

    @Test
    fun blankTitleIgnored() {
        TodoStore.add(prefs, "   ", "2026-11-20")
        assertTrue(TodoStore.load(prefs).isEmpty())
    }

    @Test
    fun undoneFirstThenByDate() {
        TodoStore.add(prefs, "晚的", "2026-12-01")
        TodoStore.add(prefs, "早的", "2026-11-15")
        TodoStore.add(prefs, "没日期", "")
        val sorted = TodoStore.sorted(TodoStore.load(prefs))
        assertEquals(listOf("早的", "晚的", "没日期"), sorted.map { it.title })

        val target = sorted.first { it.title == "晚的" }
        val afterToggle = TodoStore.toggle(prefs, target.id)
        assertEquals("已完成的应该排到最后", "晚的", afterToggle.last().title)
        assertTrue(afterToggle.last().done)
    }

    @Test
    fun removeWorks() {
        val list = TodoStore.add(prefs, "一条", "2026-11-18")
        val id = list.first().id
        assertTrue(TodoStore.remove(prefs, id).isEmpty())
    }

    @Test
    fun dueTodayCountsOverdueAndToday() {
        TodoStore.add(prefs, "过期", "2026-11-01")
        TodoStore.add(prefs, "今天", "2026-11-12")
        TodoStore.add(prefs, "以后", "2026-12-01")
        val list = TodoStore.load(prefs)
        assertEquals("过期 + 今天 = 2", 2, TodoStore.dueTodayCount(list, "2026-11-12"))
        assertFalse(list.all { it.done })
    }
}
