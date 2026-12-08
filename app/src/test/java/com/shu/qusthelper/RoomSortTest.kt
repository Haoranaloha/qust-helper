package com.shu.qusthelper

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 空教室按教室号从小到大排（自然序，不是字符串序） */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RoomSortTest {

    @Test
    fun numbersAreComparedAsNumbers() {
        val list = listOf("3教1005", "3教201", "3教100", "1教401", "2教218")
        val sorted = list.sortedWith(RoomSort)
        assertEquals(listOf("1教401", "2教218", "3教100", "3教201", "3教1005"), sorted)
    }

    @Test
    fun stringSortWouldBeWrong() {
        // 证明为什么不能用普通 sorted()
        val plain = listOf("3教1005", "3教201").sorted()
        assertEquals("字符串排序会把 1005 排在 201 前面", listOf("3教1005", "3教201"), plain)
        val natural = listOf("3教1005", "3教201").sortedWith(RoomSort)
        assertEquals(listOf("3教201", "3教1005"), natural)
    }

    @Test
    fun handlesSameBuildingDifferentLength() {
        val list = listOf("3教205", "3教203", "3教202", "3教201")
        assertEquals(listOf("3教201", "3教202", "3教203", "3教205"), list.sortedWith(RoomSort))
    }

    @Test
    fun rankingTieBreaksByRoomNumber() {
        // 两间教室空闲节数相同，按教室号从小到大
        fun section(vararg rooms: String): Pair<String, JSONArray> {
            val arr = JSONArray()
            rooms.forEach { arr.put(JSONObject().put("cdmc", it).put("zws", "60")) }
            return "节" to arr
        }
        val results = listOf(
            section("3教1005", "3教201"),
            section("3教1005", "3教201"),
            section("3教205")
        )
        val ranked = FreeRoomRanking.rank(results)
        assertEquals(2, ranked[0].freeSections)
        assertEquals("3教201", ranked[0].room)
        assertEquals("3教1005", ranked[1].room)
        assertEquals("3教205", ranked[2].room)
    }

    @Test
    fun emptyAndOddNamesDoNotCrash() {
        assertTrue(listOf("", "3教201").sortedWith(RoomSort).isNotEmpty())
        assertEquals(listOf("A", "B"), listOf("B", "A").sortedWith(RoomSort))
    }
}
