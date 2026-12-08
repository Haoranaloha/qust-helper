package com.shu.qusthelper.compose

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * 自己的待办 / 日程：纯本地存储，不涉及学校接口。
 * 日期统一 yyyy-MM-dd（可为空 = 没定日期）。
 */
object TodoStore {

    const val KEY = "todos_json"

    data class Todo(
        val id: String,
        val title: String,
        val due: String,     // yyyy-MM-dd 或空
        val done: Boolean
    )

    fun load(prefs: SharedPreferences): List<Todo> {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                Todo(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    title = o.optString("title"),
                    due = o.optString("due"),
                    done = o.optBoolean("done")
                )
            }.filter { it.title.isNotBlank() }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun save(prefs: SharedPreferences, list: List<Todo>) {
        val arr = JSONArray()
        list.forEach { t ->
            arr.put(
                JSONObject()
                    .put("id", t.id)
                    .put("title", t.title)
                    .put("due", t.due)
                    .put("done", t.done)
            )
        }
        prefs.edit().putString(KEY, arr.toString()).apply()
    }

    fun add(prefs: SharedPreferences, title: String, due: String): List<Todo> {
        if (title.isBlank()) return load(prefs)
        val list = load(prefs).toMutableList()
        list.add(Todo(UUID.randomUUID().toString(), title.trim(), due, false))
        save(prefs, list)
        return sorted(list)
    }

    fun toggle(prefs: SharedPreferences, id: String): List<Todo> {
        val list = load(prefs).map { if (it.id == id) it.copy(done = !it.done) else it }
        save(prefs, list)
        return sorted(list)
    }

    fun remove(prefs: SharedPreferences, id: String): List<Todo> {
        val list = load(prefs).filterNot { it.id == id }
        save(prefs, list)
        return sorted(list)
    }

    /** 未完成在前；同组按日期升序，没日期的排最后 */
    fun sorted(list: List<Todo>): List<Todo> = list.sortedWith(
        compareBy<Todo> { it.done }
            .thenBy { if (it.due.isBlank()) "9999-99-99" else it.due }
            .thenBy { it.title }
    )

    /** 今天/已过期且没完成的条数（给界面提示用） */
    fun dueTodayCount(list: List<Todo>, today: String): Int =
        list.count { !it.done && it.due.isNotEmpty() && it.due <= today }
}
