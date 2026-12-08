package com.shu.qusthelper.compose

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * 课表异动：每次从教务 / 数智青科同步到新课表时，跟上一份比一比，
 * 把「新增 / 取消 / 调整」留档，用户回头能看清学校到底改了什么。
 *
 * 纯本机数据，不额外联网；只留最近 [MAX] 次同步。
 */
data class CourseChange(
    val at: Long,
    val term: String,
    val added: List<String>,
    val removed: List<String>,
    val changed: List<String>
) {
    val total: Int get() = added.size + removed.size + changed.size
}

object ScheduleChangeLog {

    const val KEY = "kb_changelog"
    const val MAX = 20

    private val dayLabels = listOf("一", "二", "三", "四", "五", "六", "日")

    private fun dayLabel(day: Int): String = dayLabels[(day - 1).coerceIn(0, 6)]

    /** 同一门课在同一个时间的唯一键（课名 + 星期 + 起始节） */
    fun keyOf(c: Course): String = "${c.name}|${c.day}|${c.fromJc}"

    fun label(c: Course): String {
        val room = if (c.room.isBlank()) "待定" else c.room
        return "周${dayLabel(c.day)} 第${c.fromJc}-${c.toJc}节 ${c.name} · $room"
    }

    /**
     * 比较两份课表。没有任何差异返回 null（这样界面不会因为「同步了但没变」弹提示）。
     */
    fun diff(
        old: List<Course>,
        new: List<Course>,
        at: Long = System.currentTimeMillis(),
        term: String = ""
    ): CourseChange? {
        val oldMap = LinkedHashMap<String, Course>()
        old.forEach { oldMap.putIfAbsent(keyOf(it), it) }
        val newMap = LinkedHashMap<String, Course>()
        new.forEach { newMap.putIfAbsent(keyOf(it), it) }

        val added = newMap.filterKeys { it !in oldMap }.values.map { label(it) }
        val removed = oldMap.filterKeys { it !in newMap }.values.map { label(it) }

        val changed = ArrayList<String>()
        for ((k, n) in newMap) {
            val o = oldMap[k] ?: continue
            val fields = ArrayList<String>()
            if (o.room != n.room) {
                fields.add("教室 ${o.room.ifBlank { "待定" }} → ${n.room.ifBlank { "待定" }}")
            }
            if (o.teacher != n.teacher && n.teacher.isNotBlank()) {
                fields.add("老师 ${o.teacher.ifBlank { "—" }} → ${n.teacher}")
            }
            if (o.weeksText != n.weeksText) {
                fields.add("周次 ${o.weeksText} → ${n.weeksText}")
            }
            if (o.toJc != n.toJc) {
                fields.add("节次 第${o.fromJc}-${o.toJc}节 → 第${n.fromJc}-${n.toJc}节")
            }
            if (fields.isNotEmpty()) {
                changed.add("周${dayLabel(n.day)} ${n.name}：" + fields.joinToString("，"))
            }
        }

        if (added.isEmpty() && removed.isEmpty() && changed.isEmpty()) return null
        return CourseChange(at, term, added, removed, changed)
    }

    /** 同步落地前调用：跟 prefs 里旧的 kb_json 比一比，有差异就留档并返回 */
    fun record(
        prefs: SharedPreferences,
        term: String,
        oldJson: String?,
        newJson: String?,
        at: Long = System.currentTimeMillis()
    ): CourseChange? {
        if (oldJson.isNullOrBlank() || newJson.isNullOrBlank()) return null
        if (oldJson == newJson) return null
        val change = diff(ScheduleRepo.parseCourses(oldJson), ScheduleRepo.parseCourses(newJson), at, term)
            ?: return null
        val list = (listOf(change) + load(prefs)).take(MAX)
        save(prefs, list)
        return change
    }

    fun load(prefs: SharedPreferences): List<CourseChange> {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                CourseChange(
                    at = o.optLong("at"),
                    term = o.optString("term"),
                    added = strings(o.optJSONArray("added")),
                    removed = strings(o.optJSONArray("removed")),
                    changed = strings(o.optJSONArray("changed"))
                )
            }.filter { it.total > 0 }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun save(prefs: SharedPreferences, list: List<CourseChange>) {
        val arr = JSONArray()
        list.take(MAX).forEach { c ->
            arr.put(
                JSONObject()
                    .put("at", c.at)
                    .put("term", c.term)
                    .put("added", JSONArray(c.added))
                    .put("removed", JSONArray(c.removed))
                    .put("changed", JSONArray(c.changed))
            )
        }
        prefs.edit().putString(KEY, arr.toString()).apply()
    }

    fun clear(prefs: SharedPreferences) {
        prefs.edit().remove(KEY).apply()
    }

    fun count(prefs: SharedPreferences): Int = load(prefs).size

    private fun strings(a: JSONArray?): List<String> {
        if (a == null) return emptyList()
        return (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() }
    }
}
