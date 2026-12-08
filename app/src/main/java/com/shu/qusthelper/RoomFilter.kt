package com.shu.qusthelper

import org.json.JSONArray
import org.json.JSONObject

/**
 * 空教室结果过滤。
 *
 * 机房 / 虚拟仿真实验室不是学生能进去自习的教室，一律剔掉。
 * 实测（2026-11 教务接口）：场地类别「机房」下只有两间 ——
 *   化工过程虚拟仿真实验室1教2015、化工过程虚拟仿真实验室2
 * 名字里带「仿真实验室」的无论哪个类别也一并剔掉（双保险）。
 * 语音室、制图教室、运动场这些不动，仍然显示。
 */
object RoomFilter {

    fun keep(name: String, category: String = ""): Boolean {
        if (category.contains("机房")) return false
        if (name.contains("仿真实验室")) return false
        // 「线上教室 / 线上教室13」是虚拟场地，找不到座位，别混进真实教室列表
        if (name.startsWith("线上教室")) return false
        return true
    }

    /** 过滤教务返回的 items 数组（保持原顺序；非对象元素直接丢弃） */
    fun filter(items: JSONArray): JSONArray {
        val out = JSONArray()
        for (i in 0 until items.length()) {
            val o = items.optJSONObject(i) ?: continue
            if (keep(o.optString("cdmc"), o.optString("cdlbmc"))) out.put(o)
        }
        return out
    }
}
