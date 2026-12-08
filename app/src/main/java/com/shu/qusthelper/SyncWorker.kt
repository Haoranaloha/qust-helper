package com.shu.qusthelper

import android.content.Context
import androidx.work.*
import com.shu.qusthelper.compose.AcademicParser
import com.shu.qusthelper.compose.TermArchive
import com.shu.qusthelper.reminder.ReminderScheduler
import com.shu.qusthelper.widget.ScheduleWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * 每晚自动同步：登录 → 拉课表 + 成绩 + 考试 → 写缓存
 * → 刷新桌面小组件和上课提醒。
 *
 * 注意：写的是界面真正读的键 "kb_json"/"grades_json"/"exams_json"。
 * 之前写成 "kb_json_$term"，导致"夜间同步跑了但界面没变化"。
 */
class SyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val prefs = applicationContext.getSharedPreferences("qust", Context.MODE_PRIVATE)
        val user = prefs.getString("user", null)
        val pass = prefs.getString("pass", null)
        if (user.isNullOrEmpty() || pass.isNullOrEmpty()) {
            // 没绑账号（或演示模式）也要把「明天的课」发出去，用本地缓存算
            if (inputData.getBoolean(KEY_NIGHT, false)) {
                runCatching { TomorrowNotifier.post(applicationContext) }
            }
            return@withContext Result.success()
        }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val client = JwxtClient(scope)
        client.setStoredPass(pass)
        val err = client.login(user, pass)
        if (err != null) {
            prefs.edit().putString("night_sync_err", err).apply()
            return@withContext Result.retry()
        }

        val term = Term.current()
        var ok = false

        // 1) 课表
        client.fetchKb(term.xnm, term.xqm).fold(
            onSuccess = { json ->
                prefs.edit()
                    .putString("kb_json", json)
                    .putString("kb_json_${term.xnm}_${term.xqm}", json)
                    .putLong("kb_time", System.currentTimeMillis())
                    .remove("night_sync_err")
                    .apply()
                ok = true
            },
            onFailure = { e -> prefs.edit().putString("night_sync_err", e.message).apply() }
        )

        // 2) 成绩：当前学期往前 6 个学期，存教务原始 items（不能自己拼，会丢唯一键）
        runCatching {
            val raw = org.json.JSONArray()
            var any = false
            AcademicParser.termKeys(term.xnm, term.xqm, 6).forEach { (xnm, xqm) ->
                client.fetchGrades(xnm, xqm).onSuccess { resp ->
                    runCatching {
                        org.json.JSONObject(resp).optJSONArray("items")?.let { arr ->
                            for (i in 0 until arr.length()) raw.put(arr.getJSONObject(i))
                            any = true
                        }
                    }
                }
            }
            if (any) {
                prefs.edit()
                    .putString("grades_json", org.json.JSONObject().put("items", raw).toString())
                    .apply()
            }
        }

        // 3) 考试：当前学期，没有就上一学期
        runCatching {
            for ((xnm, xqm) in AcademicParser.termKeys(term.xnm, term.xqm, 2)) {
                var saved: String? = null
                client.fetchExams(xnm, xqm).onSuccess { resp ->
                    if (AcademicParser.parseExams(resp).isNotEmpty()) saved = resp
                }
                if (saved != null) {
                    prefs.edit().putString("exams_json", saved).apply()
                    break
                }
            }
        }

        // 4) 换学期归档
        runCatching {
            val label = AcademicParser.termLabelOf(term.xnm, term.xqm)
            TermArchive.archiveIfTermChanged(prefs, label, prefs.getString("kb_json", null))
        }

        // 5) 小组件 + 上课提醒跟着更新
        runCatching { ScheduleWidget.refresh(applicationContext) }
        runCatching { ReminderScheduler.reschedule(applicationContext) }

        // 6) 今晚这次是 22:00 的夜间同步 → 推一条「明天上什么课」
        //    同步失败也照发：用本地缓存算，别让用户因为一次登录失败就收不到提醒
        if (inputData.getBoolean(KEY_NIGHT, false)) {
            runCatching { TomorrowNotifier.post(applicationContext) }
        }

        if (ok) Result.success() else Result.retry()
    }

    companion object {
        const val KEY_NIGHT = "night"

        /** 手动/夜间触发一次；night=true 时干完活推「明天的课」 */
        fun enqueue(context: Context, night: Boolean = false) {
            runCatching {
                val req = OneTimeWorkRequestBuilder<SyncWorker>()
                    .setInputData(workDataOf(KEY_NIGHT to night))
                    // 不用 NetworkType.CONNECTED：它要求网络「已验证」（VALIDATED），
                    // 校园网/需要网页认证的网络会被判成不满足，任务就永远不跑（实测模拟器上一直卡住）
                    .setConstraints(Constraints.NONE)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.MINUTES)
                    .build()
                WorkManager.getInstance(context)
                    .enqueueUniqueWork("night_sync", ExistingWorkPolicy.REPLACE, req)
            }
        }

        /** 周期性兜底：夜间闹钟被厂商清掉时，一天至少还同步一次 */
        fun ensurePeriodic(context: Context) {
            runCatching {
                val req = PeriodicWorkRequestBuilder<SyncWorker>(24, TimeUnit.HOURS)
                    .setConstraints(Constraints.NONE)
                    .build()
                WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                    "night_sync_periodic", ExistingPeriodicWorkPolicy.KEEP, req
                )
            }
        }
    }
}
