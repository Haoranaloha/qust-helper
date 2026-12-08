package com.shu.qusthelper

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 空教室结果要剔掉机房 / 虚拟仿真实验室（真实字段：cdmc + cdlbmc） */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RoomFilterTest {

    @Test
    fun dropsComputerRoomAndSimulationLabs() {
        // 实测：「机房」这一类就这两间
        assertFalse(RoomFilter.keep("化工过程虚拟仿真实验室1教2015", "机房"))
        assertFalse(RoomFilter.keep("化工过程虚拟仿真实验室2", "机房"))
        // 类别是别的，但名字是仿真实验室 → 也剔
        assertFalse(RoomFilter.keep("化工过程虚拟仿真实验室2", "多媒体教室"))
    }

    @Test
    fun dropsOnlineClassrooms() {
        // 教务场地表里有「线上教室 / 线上教室13」这种虚拟场地，找不到座位，不能混进列表
        assertFalse(RoomFilter.keep("线上教室", "多媒体教室"))
        assertFalse(RoomFilter.keep("线上教室13", "多媒体教室"))
    }

    @Test
    fun keepsRealClassroomsOfOtherCategories() {
        assertTrue(RoomFilter.keep("1教105", "多媒体教室"))
        assertTrue(RoomFilter.keep("1教407", "语音室"))
        assertTrue(RoomFilter.keep("1教309", "制图教室"))
        assertTrue(RoomFilter.keep("2教101", "其他"))
        assertTrue(RoomFilter.keep("1教202", ""))   // 老缓存没有 cdlbmc 字段，不能误杀
    }

    @Test
    fun filtersJsonItemsKeepingOrderAndFields() {
        val raw = """
            [{"cdmc":"1教105","cdlbmc":"多媒体教室","kszws":"60"},
             {"cdmc":"化工过程虚拟仿真实验室2","cdlbmc":"机房","kszws":"40"},
             {"cdmc":"1教407","cdlbmc":"语音室","kszws":"30"}]
        """.trimIndent()
        val out = RoomFilter.filter(JSONArray(raw))
        assertEquals("两间机房被剔掉，剩 2 间", 2, out.length())
        assertEquals("1教105", out.getJSONObject(0).optString("cdmc"))
        assertEquals("1教407", out.getJSONObject(1).optString("cdmc"))
        assertEquals("座位数等字段要原样保留", "60", out.getJSONObject(0).optString("kszws"))
    }
}
