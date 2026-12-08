package com.shu.qusthelper.compose

import android.content.SharedPreferences
import java.util.Calendar

/**
 * 倒计时：考试 / 四六级 / 考研。
 * 只存日期字符串（yyyy-MM-dd），算天数用 Calendar，避免 java.time 的 minSdk 限制。
 */
object Countdown {

    const val KEY_EVENTS = "countdown_events"

    data class Event(val name: String, val date: String)   // date: yyyy-MM-dd

    fun defaultEvents(): List<Event> = listOf(
        // 2026 下半年 CET 笔试：https://cet.neea.edu.cn/html1/report/2609/1-1.htm
        Event("英语六级", "2026-12-12"),
        Event("考研初试", "") // 未核验日期时不作预测
    )

    /** "2026-12-19" → 距今天数；今天=0，已过=负数；解析不了=null */
    fun daysUntil(date: String, now: Calendar = Calendar.getInstance()): Int? {
        val parts = date.split("-")
        if (parts.size != 3) return null
        val y = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        val d = parts[2].toIntOrNull() ?: return null
        // 日期必须真实存在（Calendar 会"自动进位"，把 2026-13-45 算成合法日期）
        if (m !in 1..12 || d !in 1..31) return null
        val today = Calendar.getInstance().apply {
            set(now.get(Calendar.YEAR), now.get(Calendar.MONTH), now.get(Calendar.DAY_OF_MONTH), 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val target = Calendar.getInstance().apply {
            set(y, m - 1, d, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (target.get(Calendar.YEAR) != y || target.get(Calendar.MONTH) != m - 1 ||
            target.get(Calendar.DAY_OF_MONTH) != d
        ) return null
        return ((target.timeInMillis - today.timeInMillis) / 86_400_000L).toInt()
    }

    /** 考试时间 "2026-07-16(14:30-16:30)" → "2026-07-16" */
    fun examDate(timeText: String): String? {
        val m = Regex("(\\d{4}-\\d{1,2}-\\d{1,2})").find(timeText) ?: return null
        val p = m.groupValues[1].split("-")
        if (p.size != 3) return null
        return "%s-%02d-%02d".format(p[0], p[1].toIntOrNull() ?: 1, p[2].toIntOrNull() ?: 1)
    }

    fun load(prefs: SharedPreferences): List<Event> {
        val raw = prefs.getString(KEY_EVENTS, null) ?: return defaultEvents()
        val out = raw.split(";").mapNotNull {
            val i = it.indexOf('|')
            if (i <= 0) null else Event(it.substring(0, i), it.substring(i + 1))
        }.filter { it.name.isNotBlank() && (it.date.isBlank() || daysUntil(it.date) != null) }
        return out.ifEmpty { defaultEvents() }
    }

    fun save(prefs: SharedPreferences, events: List<Event>) {
        prefs.edit().putString(KEY_EVENTS, events.joinToString(";") { "${it.name}|${it.date}" }).apply()
    }

    /** 取最近的一个还没过的考试（按日期） */
    fun nearestExam(exams: List<ExamItem>): Pair<ExamItem, Int>? =
        exams.mapNotNull { e ->
            val d = examDate(e.time) ?: return@mapNotNull null
            val days = daysUntil(d) ?: return@mapNotNull null
            Triple(e, days, d)
        }
            .filter { it.second >= 0 }
            .minByOrNull { it.second }
            ?.let { it.first to it.second }
}
