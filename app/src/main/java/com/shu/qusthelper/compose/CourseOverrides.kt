package com.shu.qusthelper.compose

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** 自己加的一节课（补课 / 调课后的实际安排） */
data class ManualCourse(
    val id: String,
    val name: String,
    val room: String,
    val teacher: String,
    val week: Int,
    val day: Int,        // 1..7
    val fromJc: Int,
    val toJc: Int
)

/** 某一周的某节课不上了（停课 / 调走） */
data class CancelKey(
    val name: String,
    val week: Int,
    val day: Int,
    val fromJc: Int
)

data class CourseOverride(
    val manual: List<ManualCourse> = emptyList(),
    val canceled: List<CancelKey> = emptyList()
)

/**
 * 手动改动覆盖层：教务课表是"基础"，这里记录用户自己加/取消的差异。
 * 刷新课表不会把手动改动冲掉。
 */
object CourseOverrides {

    const val KEY = "course_overrides"

    fun load(prefs: SharedPreferences): CourseOverride {
        val raw = prefs.getString(KEY, null) ?: return CourseOverride()
        return try {
            val o = JSONObject(raw)
            val manual = ArrayList<ManualCourse>()
            o.optJSONArray("manual")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val m = arr.getJSONObject(i)
                    manual.add(
                        ManualCourse(
                            id = m.optString("id", "m$i"),
                            name = m.optString("name"),
                            room = m.optString("room"),
                            teacher = m.optString("teacher"),
                            week = m.optInt("week", 1),
                            day = m.optInt("day", 1),
                            fromJc = m.optInt("fromJc", 1),
                            toJc = m.optInt("toJc", 2)
                        )
                    )
                }
            }
            val canceled = ArrayList<CancelKey>()
            o.optJSONArray("canceled")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val c = arr.getJSONObject(i)
                    canceled.add(
                        CancelKey(
                            name = c.optString("name"),
                            week = c.optInt("week", 1),
                            day = c.optInt("day", 1),
                            fromJc = c.optInt("fromJc", 1)
                        )
                    )
                }
            }
            CourseOverride(manual, canceled).validated()
        } catch (_: Exception) {
            CourseOverride()
        }
    }

    fun save(prefs: SharedPreferences, o: CourseOverride) {
        try {
            val root = JSONObject()
            val ma = JSONArray()
            o.manual.forEach { m ->
                ma.put(
                    JSONObject().apply {
                        put("id", m.id); put("name", m.name); put("room", m.room)
                        put("teacher", m.teacher); put("week", m.week); put("day", m.day)
                        put("fromJc", m.fromJc); put("toJc", m.toJc)
                    }
                )
            }
            val ca = JSONArray()
            o.canceled.forEach { c ->
                ca.put(
                    JSONObject().apply {
                        put("name", c.name); put("week", c.week)
                        put("day", c.day); put("fromJc", c.fromJc)
                    }
                )
            }
            root.put("manual", ma)
            root.put("canceled", ca)
            prefs.edit().putString(KEY, root.toString()).apply()
        } catch (_: Exception) {
        }
    }

    /** 去掉明显非法的记录（周次/节次越界），防止老数据把界面搞崩 */
    private fun CourseOverride.validated(): CourseOverride = CourseOverride(
        manual = manual.filter {
            it.name.isNotBlank() && it.week in 1..25 && it.day in 1..7 &&
                it.fromJc in 1..10 && it.toJc >= it.fromJc && it.toJc <= 10
        },
        canceled = canceled.filter {
            it.name.isNotBlank() && it.week in 1..25 && it.day in 1..7 && it.fromJc in 1..10
        }
    )

    /** 把手动改动套到教务课表上 */
    fun apply(base: List<Course>, o: CourseOverride): List<Course> {
        // 1) 取消：把对应那一周从 weeks 里摘掉，摘空了就整门课不要
        val canceledByName = o.canceled.groupBy { it.name }
        val adjusted = base.mapNotNull { c ->
            val cancels = canceledByName[c.name]?.filter { it.day == c.day && it.fromJc == c.fromJc }
            if (cancels.isNullOrEmpty()) return@mapNotNull c
            val removedWeeks = cancels.map { it.week }.toSet()
            val left = c.weeks - removedWeeks
            if (left.isEmpty()) null else c.copy(weeks = left)
        }
        // 2) 新增：手动课
        val manualCourses = o.manual.map { m ->
            Course(
                name = m.name, room = m.room.ifBlank { "待定" }, teacher = m.teacher,
                weeksText = "手动添加 · 第${m.week}周",
                weeks = setOf(m.week), day = m.day, fromJc = m.fromJc, toJc = m.toJc,
                manual = true
            )
        }
        return adjusted + manualCourses
    }

    /** 生成一个稳定的 id（用于删除） */
    fun newId(): String = "m" + System.currentTimeMillis().toString(36)
}
