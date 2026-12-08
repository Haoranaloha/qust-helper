package com.shu.qusthelper

import org.json.JSONArray
import org.json.JSONObject

internal object GradeWatch {
    data class Delta(val seen: Set<String>, val added: List<String>)

    fun parse(raw: String): Map<String, String>? = runCatching {
        val root = JSONObject(raw)
        val items = root.getJSONArray("items")
        val total = root.optInt("totalResult", root.optJSONObject("queryModel")?.optInt("totalResult", -1) ?: -1)
        require(total <= items.length())
        buildMap {
            for (i in 0 until items.length()) {
                val row = items.getJSONObject(i)
                val name = row.optString("kcmc", "").trim()
                val score = row.optString("cj", "").ifBlank { row.optString("xmcj", "") }.trim()
                if (name.isEmpty() || score in setOf("", "null", "--", "未公布", "未发布", "未录入", "未出分")) continue
                val code = row.optString("kch", "").ifBlank { row.optString("kch_id", "") }.ifBlank { name }
                val key = JSONArray().put(code).put(row.optString("jxb_id", "")).toString()
                put(key, name)
            }
        }
    }.getOrNull()

    fun compare(previous: Set<String>?, current: Map<String, String>): Delta = Delta(
        previous.orEmpty() + current.keys,
        if (previous == null) emptyList() else current.filterKeys { it !in previous }.values.distinct()
    )
}
