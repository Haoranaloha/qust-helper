package com.shu.qusthelper

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * 通知公告的「AI 摘要」。
 *
 * 这是一个**可关闭、可降级、有缓存**的大模型能力，设计上的三条硬规则：
 *  1. 没配置接口/没网/超时/返回异常 → 自动退回本地规则摘要，界面永不空白；
 *  2. 结果按「通知内容指纹」缓存，内容没变就不再调模型（省 token、也更快）；
 *  3. 摘要上永远标来源（大模型 / 本地规则），用户可以随时在设置里关掉。
 *
 * 接口用 OpenAI 兼容格式（POST {base}/chat/completions），
 * 这样 DeepSeek / 通义 / 智谱 / 本地 ollama 都能填同一个框。
 */
object AiSummary {

    const val PREF_ENABLED = "ai_summary_enabled"
    const val PREF_BASE = "ai_api_base"
    const val PREF_KEY = "ai_api_key"
    const val PREF_MODEL = "ai_model"
    const val PREF_TEXT = "ai_summary_text"
    const val PREF_AT = "ai_summary_at"
    const val PREF_SRC = "ai_summary_src"
    const val PREF_STAMP = "ai_summary_stamp"

    const val SRC_LLM = "llm"
    const val SRC_LOCAL = "local"

    data class Result(
        val text: String,
        val source: String,          // SRC_LLM / SRC_LOCAL
        val fromCache: Boolean = false,
        val error: String? = null    // 降级原因（给界面显示，不当报错弹窗）
    )

    // ───────────── 配置 ─────────────

    fun isOn(ctx: Context): Boolean =
        prefs(ctx).getBoolean(PREF_ENABLED, false)

    fun base(ctx: Context): String = prefs(ctx).getString(PREF_BASE, "").orEmpty().trim()
    fun key(ctx: Context): String = prefs(ctx).getString(PREF_KEY, "").orEmpty().trim()
    fun model(ctx: Context): String =
        prefs(ctx).getString(PREF_MODEL, "deepseek-chat").orEmpty().ifBlank { "deepseek-chat" }

    fun isConfigured(ctx: Context): Boolean =
        isOn(ctx) && base(ctx).isNotBlank() && key(ctx).isNotBlank()

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("qust", Context.MODE_PRIVATE)

    // ───────────── 本地规则摘要（兜底，永远可用） ─────────────

    /**
     * 纯函数：同样的通知一定得到同样的摘要（可写单测、可复现）。
     */
    fun localRule(notices: List<NoticeSource.Notice>): String {
        if (notices.isEmpty()) return "这一轮没取到通知（学校网站可能改版或网络不通）"
        val sb = StringBuilder()
        val bySource = notices.groupBy { it.source }
        sb.append("共聚合 ${notices.size} 条通知：")
        sb.append(
            bySource.entries.sortedByDescending { it.value.size }
                .joinToString(" · ") { "${it.key} ${it.value.size}" }
        )

        val hits = NoticeSource.hits(notices)
        sb.append("\n\n【重点关注】")
        if (hits.isEmpty()) {
            sb.append("本轮没有命中「选课/考试/四六级」等关键词的通知")
        } else {
            sb.append("${hits.size} 条值得看：")
            hits.take(5).forEach { n ->
                sb.append("\n· [${n.source}] ${n.title}（${n.date}）")
            }
            if (hits.size > 5) sb.append("\n· 另有 ${hits.size - 5} 条…")
        }

        notices.firstOrNull()?.let {
            sb.append("\n\n最近一条：${it.date} ${it.title}")
        }
        return sb.toString()
    }

    /** 内容指纹：条数 + 最新一条标题，变了才重新调模型 */
    fun stampOf(notices: List<NoticeSource.Notice>): String =
        "${notices.size}|${notices.firstOrNull()?.title.orEmpty()}"

    fun cached(ctx: Context): Result? {
        val p = prefs(ctx)
        val text = p.getString(PREF_TEXT, null) ?: return null
        if (text.isBlank()) return null
        return Result(
            text = text,
            source = p.getString(PREF_SRC, SRC_LOCAL) ?: SRC_LOCAL,
            fromCache = true
        )
    }

    fun cachedAt(ctx: Context): String {
        val t = prefs(ctx).getLong(PREF_AT, 0L)
        if (t <= 0L) return ""
        return SimpleDateFormat("M月d日 HH:mm", Locale.CHINA).format(Date(t))
    }

    // ───────────── 主入口 ─────────────

    /**
     * 取摘要。force=false 且内容没变时直接用缓存（不花 token）。
     */
    suspend fun summarize(
        ctx: Context,
        notices: List<NoticeSource.Notice>,
        force: Boolean = false
    ): Result = withContext(Dispatchers.IO) {
        val p = prefs(ctx)
        // 指纹里带上「走的是哪条路」：用户在设置里开了/关了大模型，缓存立刻失效重算，
        // 否则会出现「打开 AI 摘要后看到的还是旧的本地规则摘要」。
        val stamp = stampOf(notices) + "|" + if (isConfigured(ctx)) "llm:${model(ctx)}" else "local"

        if (!force) {
            val cached = cached(ctx)
            val oldStamp = p.getString(PREF_STAMP, null)
            if (cached != null && oldStamp == stamp) return@withContext cached
        }

        // 没配置 / 关掉了 → 纯本地
        if (!isConfigured(ctx)) {
            val text = localRule(notices)
            save(p, text, SRC_LOCAL, stamp)
            return@withContext Result(text, SRC_LOCAL, error = "未配置大模型，用本地规则生成")
        }

        // 配置了 → 试大模型，任何异常都退回本地
        try {
            val text = callModel(ctx, notices).trim()
            if (text.length < 8) throw IllegalStateException("模型返回内容过短")
            save(p, text, SRC_LLM, stamp)
            Result(text, SRC_LLM)
        } catch (e: Throwable) {
            val text = localRule(notices)
            save(p, text, SRC_LOCAL, stamp)
            Result(text, SRC_LOCAL, error = "大模型不可用（${e.javaClass.simpleName}），已退回本地规则")
        }
    }

    private fun save(p: android.content.SharedPreferences, text: String, src: String, stamp: String) {
        p.edit()
            .putString(PREF_TEXT, text)
            .putString(PREF_SRC, src)
            .putString(PREF_STAMP, stamp)
            .putLong(PREF_AT, System.currentTimeMillis())
            .apply()
    }

    // ───────────── 大模型调用 ─────────────

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    internal fun endpoint(base: String): String {
        val b = base.trim().trimEnd('/')
        return if (b.endsWith("/chat/completions")) b else "$b/chat/completions"
    }

    private fun prompt(notices: List<NoticeSource.Notice>): String {
        val sb = StringBuilder()
        sb.append("下面是青岛科技大学教务处/化工学院/学校官网最近的通知列表（标题 | 日期 | 来源）：\n")
        notices.take(40).forEach { n ->
            sb.append("- ${n.title} | ${n.date} | ${n.source}\n")
        }
        sb.append(
            "\n请用中文写一段给在校本科生看的要点摘要，要求：\n" +
                "1. 只讲对学生有直接影响的（选课、考试、四六级报名、调课、评教、放假、竞赛报名）；\n" +
                "2. 3~5 条，每条一行，以「· 」开头，不超过 40 个字；\n" +
                "3. 最后单独一行以「建议：」开头，给一句行动建议；\n" +
                "4. 不要复述通知原文，不要编造列表里没有的信息。"
        )
        return sb.toString()
    }

    private fun callModel(ctx: Context, notices: List<NoticeSource.Notice>): String {
        val body = JSONObject().apply {
            put("model", model(ctx))
            put("temperature", 0.2)
            put("max_tokens", 500)
            put(
                "messages", JSONArray().apply {
                    put(JSONObject().apply {
                        put("role", "system")
                        put("content", "你是青岛科技大学的学生助手，只说通知里的事实，不编造。")
                    })
                    put(JSONObject().apply {
                        put("role", "user")
                        put("content", prompt(notices))
                    })
                }
            )
        }

        val req = Request.Builder()
            .url(endpoint(base(ctx)))
            .header("Authorization", "Bearer ${key(ctx)}")
            .header("Content-Type", "application/json")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()

        http.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code}")
            }
            val content = JSONObject(raw)
                .optJSONArray("choices")?.optJSONObject(0)
                ?.optJSONObject("message")?.optString("content").orEmpty()
            if (content.isBlank()) throw IllegalStateException("返回里没有 content")
            return content
        }
    }
}
