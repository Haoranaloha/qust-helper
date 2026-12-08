package com.shu.qusthelper

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 空教室「全天排行」：同一教室在几大节里空闲就排多前 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FreeRoomRankingTest {

    private fun section(vararg rooms: String): Pair<String, JSONArray> {
        val arr = JSONArray()
        rooms.forEach { name ->
            arr.put(JSONObject().apply {
                put("cdmc", name)
                put("zws", "60")
            })
        }
        return "节" to arr
    }

    @Test
    fun roomsFreeInMoreSectionsRankHigher() {
        val results = listOf(
            section("3教201", "3教202"),          // 202 出现 1 次
            section("3教201", "3教203", "3教202"), // 202 再来 1 次 → 2 节
            section("3教201"),
            section("3教201"),
            section("3教201")                     // 201 出现 5 次
        )
        val ranked = FreeRoomRanking.rank(results)
        assertEquals("应该统计出 3 间教室", 3, ranked.size)
        assertEquals("3教201 全天空闲 5 节", 5, ranked[0].freeSections)
        assertEquals("3教201", ranked[0].room)
        assertEquals(2, ranked[1].freeSections)
        assertEquals(1, ranked[2].freeSections)
        assertTrue("应按空闲节数降序", ranked[0].freeSections >= ranked[1].freeSections)
    }

    @Test
    fun duplicateRoomInSameSectionCountsOncePerSection() {
        // 同一节次里重复出现（接口偶发），也只算 1 节
        val results = listOf(section("新校区101", "新校区101"), section("新校区101"))
        val ranked = FreeRoomRanking.rank(results)
        assertEquals(1, ranked.size)
        assertEquals(2, ranked[0].freeSections)
    }

    @Test
    fun emptyInputIsEmptyOutput() {
        assertTrue(FreeRoomRanking.rank(emptyList()).isEmpty())
        assertTrue(FreeRoomRanking.rank(listOf(section())).isEmpty())
    }

    @Test
    fun seatsAreKeptForDisplay() {
        val ranked = FreeRoomRanking.rank(listOf(section("1教401")))
        assertEquals("60", ranked[0].seats)
    }
}
