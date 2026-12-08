package com.shu.qusthelper

import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * 空教室结果分组：所选多个节次都空闲的教室要单独列一栏，之后再按节次分别列。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w360dp-h640dp-xhdpi")
class FreeRoomGroupingTest {

    @Test
    fun alwaysFreeRoomsListedSeparatelyThenPerSection() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.getSharedPreferences("qust", Context.MODE_PRIVATE).edit()
            .putString("user", "2401010632").putString("pass", "x").apply()

        val a = Robolectric.buildActivity(FreeRoomActivity::class.java).setup().get()
        shadowOf(Looper.getMainLooper()).idle()

        // 1-2节：202 / 205 / 206 ；3-4节：205 / 207  →  205 两个节次都空
        val sec1 = arr("3教202", "3教205", "3教206")
        val sec2 = arr("3教205", "3教207")
        a.render(listOf("1-2节" to sec1, "3-4节" to sec2), null)
        shadowOf(Looper.getMainLooper()).idle()

        val texts = collectTexts(a.window.decorView)
        println("---- 结果顺序 ----")
        texts.forEach { println("  [$it]") }

        val iAlways = texts.indexOfFirst { it.contains("一直空闲") }
        // 注意：节次选择器里也有 "1-2节" 文本，这里只认结果区的小标题（带 " · " 和间数）
        val iSec1 = texts.indexOfFirst { it.startsWith("1-2节 ·") }
        val iSec2 = texts.indexOfFirst { it.startsWith("3-4节 ·") }

        assertTrue("应该有『一直空闲』一栏", iAlways >= 0)
        assertTrue("『一直空闲』要在按节次列表之前", iAlways < iSec1 && iSec1 < iSec2)
        assertTrue("全空教室数应为 1 间", texts[iAlways].contains("1 间"))
        assertTrue("1-2节 应显示 3 间", texts[iSec1].contains("3 间"))
        assertTrue("3-4节 应显示 2 间", texts[iSec2].contains("2 间"))

        // 全空那栏里应该只有一个 3教205 卡片（出现在 always 段与 1-2节 段）
        val alwaysBlockEnd = iSec1
        val alwaysRooms = texts.subList(iAlways, alwaysBlockEnd).filter { it.startsWith("3教") }
        assertEquals("『一直空闲』栏里应只有 3教205", listOf("3教205"), alwaysRooms)
    }

    @Test
    fun singleSectionHasNoAlwaysFreeSection() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.getSharedPreferences("qust", Context.MODE_PRIVATE).edit()
            .putString("user", "2401010632").putString("pass", "x").apply()

        val a = Robolectric.buildActivity(FreeRoomActivity::class.java).setup().get()
        shadowOf(Looper.getMainLooper()).idle()
        a.render(listOf("1-2节" to arr("3教202", "3教205")), null)
        shadowOf(Looper.getMainLooper()).idle()

        val texts = collectTexts(a.window.decorView)
        assertTrue("只选一个节次时不该出现『一直空闲』栏", texts.none { it.contains("一直空闲") })
        assertTrue("仍然要按节次列出", texts.any { it.startsWith("1-2节 ·") && it.contains("2 间") })
    }

    private fun arr(vararg rooms: String): JSONArray = JSONArray().apply {
        rooms.forEach { r ->
            put(JSONObject().apply {
                put("cdmc", r)
                put("kszws1", "60")
            })
        }
    }

    /** 按视觉顺序深度优先收集所有 TextView 文字 */
    private fun collectTexts(v: View, out: MutableList<String> = ArrayList()): List<String> {
        if (v is TextView && v.visibility == View.VISIBLE) {
            val t = v.text?.toString()?.trim() ?: ""
            if (t.isNotEmpty()) out.add(t)
        }
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) collectTexts(v.getChildAt(i), out)
        }
        return out
    }
}
