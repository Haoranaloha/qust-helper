package com.shu.qusthelper.compose

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 备份与恢复：把本机 prefs 里的课表、成绩缓存、待办、提醒、收藏、设置打成一个 JSON。
 *
 * 安全边界：学号密码、会话 / cookie / token、门户令牌、AI Key、姓名班级一律不导出，
 * 导入时也会再挡一次（防止手工改文件塞回来）。
 */
object AppBackup {

    const val SCHEMA = 1
    const val PREF_AUTO = "backup_auto"
    const val LAST_AT = "backup_last_at"
    private const val DIR = "backup"
    private const val KEEP = 7
    private const val DAY_MS = 20 * 3600_000L   // 一天一次（留点余量，避免每天晚几分钟才备份）

    data class ImportResult(
        val restored: Int,
        val skipped: Int,
        val error: String? = null
    ) {
        val ok: Boolean get() = error == null
    }

    /** 这些键不备份：账号、身份、会话、令牌、AI Key */
    fun sensitive(key: String): Boolean {
        val k = key.lowercase(Locale.ROOT)
        return k == "user" || k.startsWith("profile_") ||
            k.contains("pass") || k.contains("token") || k.contains("cookie") ||
            k.contains("session") || k.endsWith("_key") || k.contains("apikey")
    }

    // ───────── 编解码 ─────────

    private fun encode(v: Any?): JSONObject? = when (v) {
        is String -> JSONObject().put("t", "s").put("v", v)
        is Int -> JSONObject().put("t", "i").put("v", v)
        is Long -> JSONObject().put("t", "l").put("v", v)
        is Float -> JSONObject().put("t", "f").put("v", v.toDouble())
        is Boolean -> JSONObject().put("t", "b").put("v", v)
        is Set<*> -> JSONObject().put("t", "ss").put("v", JSONArray(v.map { it.toString() }))
        else -> null
    }

    fun export(
        prefs: SharedPreferences,
        version: String = "",
        now: Long = System.currentTimeMillis()
    ): String {
        val values = JSONObject()
        prefs.all.forEach { (k, v) ->
            if (sensitive(k)) return@forEach
            val o = encode(v) ?: return@forEach
            values.put(k, o)
        }
        return JSONObject()
            .put("schema", SCHEMA)
            .put("app", "小勤爱学习")
            .put("version", version)
            .put("exportedAt", now)
            .put("values", values)
            .toString()
    }

    /** 读出备份文件里的基本信息（给「从文件恢复」的确认框用） */
    fun describe(json: String): String? = try {
        val root = JSONObject(json)
        val at = root.optLong("exportedAt", 0L)
        val version = root.optString("version", "?")
        val values = root.optJSONObject("values") ?: JSONObject()
        val time = if (at > 0) SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(at)) else "时间未知"
        "$time · 版本 $version · ${values.length()} 项"
    } catch (_: Exception) {
        null
    }

    fun import(prefs: SharedPreferences, json: String): ImportResult {
        val root = try {
            JSONObject(json)
        } catch (_: Exception) {
            return ImportResult(0, 0, "不是有效的备份文件")
        }
        val schema = root.optInt("schema", 0)
        if (schema != SCHEMA) return ImportResult(0, 0, "备份格式不支持（schema=$schema，当前 $SCHEMA）")
        val values = root.optJSONObject("values") ?: return ImportResult(0, 0, "备份里没有可恢复的内容")

        val ed = prefs.edit()
        var restored = 0
        var skipped = 0
        values.keys().forEach { k ->
            if (sensitive(k)) {
                skipped++
                return@forEach
            }
            val o = values.optJSONObject(k)
            if (o == null) {
                skipped++
                return@forEach
            }
            when (o.optString("t")) {
                "s" -> ed.putString(k, o.optString("v"))
                "i" -> ed.putInt(k, o.optInt("v"))
                "l" -> ed.putLong(k, o.optLong("v"))
                "f" -> ed.putFloat(k, o.optDouble("v", 0.0).toFloat())
                "b" -> ed.putBoolean(k, o.optBoolean("v"))
                "ss" -> {
                    val arr = o.optJSONArray("v")
                    val set = HashSet<String>()
                    if (arr != null) for (i in 0 until arr.length()) set.add(arr.optString(i))
                    ed.putStringSet(k, set)
                }
                else -> {
                    skipped++
                    return@forEach
                }
            }
            restored++
        }
        ed.apply()
        if (restored == 0) return ImportResult(0, skipped, "没有可恢复的项（可能全是账号类数据）")
        return ImportResult(restored, skipped, null)
    }

    // ───────── 自动备份 ─────────

    fun dir(ctx: Context): File = File(ctx.filesDir, DIR).apply { mkdirs() }

    fun files(ctx: Context): List<File> =
        dir(ctx).listFiles { f -> f.isFile && f.name.endsWith(".json") }
            ?.sortedByDescending { it.name }
            ?: emptyList()

    fun autoBackup(
        ctx: Context,
        prefs: SharedPreferences,
        version: String,
        now: Long = System.currentTimeMillis()
    ): File? = try {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.CHINA).format(Date(now))
        val file = File(dir(ctx), "backup-$stamp.json")
        file.writeText(export(prefs, version, now), Charsets.UTF_8)
        prune(ctx)
        prefs.edit().putLong(LAST_AT, now).apply()
        file
    } catch (_: Exception) {
        null
    }

    /** 开关开着、且距上次超过约一天才备份 */
    fun autoBackupIfDue(
        ctx: Context,
        prefs: SharedPreferences,
        version: String,
        now: Long = System.currentTimeMillis()
    ): File? {
        if (!prefs.getBoolean(PREF_AUTO, false)) return null
        val last = prefs.getLong(LAST_AT, 0L)
        if (last > 0 && now - last < DAY_MS) return null
        return autoBackup(ctx, prefs, version, now)
    }

    fun prune(ctx: Context, keep: Int = KEEP) {
        files(ctx).drop(keep).forEach { runCatching { it.delete() } }
    }

    fun lastAt(ctx: Context): Long =
        files(ctx).firstOrNull()?.let { f ->
            runCatching { JSONObject(f.readText()).optLong("exportedAt", 0L) }.getOrDefault(f.lastModified())
        } ?: 0L
}
