package com.shu.qusthelper.compose

import android.content.SharedPreferences
import org.json.JSONObject

/**
 * 课程笔记 / 备注：按课名存一段自己的话（带什么书、老师点名习惯、作业在哪个群……）。
 * 纯本地，不上传；课表同步不会覆盖。
 */
object CourseNotes {

    const val KEY = "course_notes"
    const val MAX = 500

    fun load(prefs: SharedPreferences): Map<String, String> {
        val raw = prefs.getString(KEY, null) ?: return emptyMap()
        return try {
            val o = JSONObject(raw)
            val out = LinkedHashMap<String, String>()
            o.keys().forEach { k ->
                val v = o.optString(k)
                if (v.isNotBlank()) out[k] = v
            }
            out
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun get(prefs: SharedPreferences, courseName: String): String = load(prefs)[courseName] ?: ""

    /** 保存（超过 500 字截断）；返回真正存下的内容 */
    fun set(prefs: SharedPreferences, courseName: String, text: String): String {
        if (courseName.isBlank()) return ""
        val value = text.take(MAX)
        val map = load(prefs).toMutableMap()
        if (value.isBlank()) map.remove(courseName) else map[courseName] = value
        save(prefs, map)
        return value
    }

    fun remove(prefs: SharedPreferences, courseName: String) {
        val map = load(prefs).toMutableMap()
        map.remove(courseName)
        save(prefs, map)
    }

    fun save(prefs: SharedPreferences, map: Map<String, String>) {
        val o = JSONObject()
        map.forEach { (k, v) -> if (v.isNotBlank()) o.put(k, v) }
        prefs.edit().putString(KEY, o.toString()).apply()
    }

    fun count(prefs: SharedPreferences): Int = load(prefs).size
}
