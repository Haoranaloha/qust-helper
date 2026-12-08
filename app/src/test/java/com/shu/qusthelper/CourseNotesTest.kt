package com.shu.qusthelper

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import com.shu.qusthelper.compose.CourseNotes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 课程笔记：按课名存取、空内容等于删除、超长截断 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CourseNotesTest {

    private lateinit var prefs: SharedPreferences

    @Before
    fun setUp() {
        val ctx: Context = ApplicationProvider.getApplicationContext()
        prefs = ctx.getSharedPreferences("qust", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
    }

    @Test
    fun setAndGetPerCourse() {
        CourseNotes.set(prefs, "化工原理", "带《化工原理》上册，周三交作业")
        CourseNotes.set(prefs, "高等数学", "习题册第 3 章")
        assertEquals("带《化工原理》上册，周三交作业", CourseNotes.get(prefs, "化工原理"))
        assertEquals("习题册第 3 章", CourseNotes.get(prefs, "高等数学"))
        assertEquals(2, CourseNotes.count(prefs))
    }

    @Test
    fun blankRemovesNote() {
        CourseNotes.set(prefs, "化工原理", "有内容")
        CourseNotes.set(prefs, "化工原理", "   ")
        assertEquals("", CourseNotes.get(prefs, "化工原理"))
        assertEquals(0, CourseNotes.count(prefs))
    }

    @Test
    fun longNoteIsTruncated() {
        val long = "字".repeat(CourseNotes.MAX + 120)
        val saved = CourseNotes.set(prefs, "化工原理", long)
        assertEquals(CourseNotes.MAX, saved.length)
        assertEquals(CourseNotes.MAX, CourseNotes.get(prefs, "化工原理").length)
    }

    @Test
    fun removeWorks() {
        CourseNotes.set(prefs, "化工原理", "x")
        CourseNotes.remove(prefs, "化工原理")
        assertNull(CourseNotes.load(prefs)["化工原理"])
        assertTrue(CourseNotes.load(prefs).isEmpty())
    }

    @Test
    fun blankCourseNameIgnored() {
        assertEquals("", CourseNotes.set(prefs, "  ", "内容"))
        assertTrue(CourseNotes.load(prefs).isEmpty())
    }
}
