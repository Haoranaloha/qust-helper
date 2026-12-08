package com.shu.qusthelper.compose

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File

/** 学期存档：换学期时把旧课表留在本地，随时能回看 */
data class ArchivedTerm(
    val label: String,        // "2025-2026-2"
    val courseCount: Int,
    val savedAt: Long
)

object TermArchive {

    const val KEY_ARCHIVE = "kb_archive"
    const val KEY_CURRENT_TERM = "kb_term"

    fun archives(prefs: SharedPreferences): List<ArchivedTerm> {
        val raw = prefs.getString(KEY_ARCHIVE, null) ?: return emptyList()
        val out = ArrayList<ArchivedTerm>()
        try {
            val o = JSONObject(raw)
            o.keys().forEach { label ->
                val e = o.optJSONObject(label) ?: return@forEach
                out.add(
                    ArchivedTerm(
                        label = label,
                        courseCount = e.optInt("count", 0),
                        savedAt = e.optLong("savedAt", 0L)
                    )
                )
            }
        } catch (_: Exception) {
        }
        return out.sortedByDescending { it.label }
    }

    fun save(prefs: SharedPreferences, label: String, kbJson: String) {
        if (label.isBlank() || kbJson.isBlank()) return
        try {
            val raw = prefs.getString(KEY_ARCHIVE, null)
            val root = if (raw.isNullOrBlank()) JSONObject() else JSONObject(raw)
            val count = ScheduleRepo.parseCourses(kbJson).size
            root.put(
                label,
                JSONObject().apply {
                    put("kb", kbJson)
                    put("count", count)
                    put("savedAt", System.currentTimeMillis())
                }
            )
            prefs.edit().putString(KEY_ARCHIVE, root.toString()).apply()
        } catch (_: Exception) {
        }
    }

    fun load(prefs: SharedPreferences, label: String): String? = try {
        val raw = prefs.getString(KEY_ARCHIVE, null) ?: null
        if (raw == null) null else JSONObject(raw).optJSONObject(label)?.optString("kb")
    } catch (_: Exception) {
        null
    }

    /**
     * 学期变了就把旧课表归档。
     * @return 是否真的归档了
     */
    fun archiveIfTermChanged(prefs: SharedPreferences, newTermLabel: String, oldKbJson: String?): Boolean {
        val oldLabel = prefs.getString(KEY_CURRENT_TERM, null)
        if (oldLabel.isNullOrBlank()) {
            prefs.edit().putString(KEY_CURRENT_TERM, newTermLabel).apply()
            return false
        }
        if (oldLabel == newTermLabel) return false
        if (!oldKbJson.isNullOrBlank()) save(prefs, oldLabel, oldKbJson)
        prefs.edit().putString(KEY_CURRENT_TERM, newTermLabel).apply()
        return true
    }
}

/** 导出 .ics 并调起系统分享/日历 */
object IcsExporter {

    fun share(context: Context, courses: List<Course>, termLabel: String, alarmMinutes: Int = 10) {
        val text = IcsExport.build(courses, "$termLabel 课表", alarmMinutes)
        val dir = File(context.cacheDir, "export").apply { mkdirs() }
        val file = File(dir, IcsExport.fileName(termLabel))
        file.writeText(text, Charsets.UTF_8)

        val uri = FileProvider.getUriForFile(
            context, context.packageName + ".fileprovider", file
        )
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/calendar"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "$termLabel 课表")
            putExtra(Intent.EXTRA_TEXT, "$termLabel 课表（小勤爱学习导出）")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, "导出课表")
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(chooser)
    }
}
