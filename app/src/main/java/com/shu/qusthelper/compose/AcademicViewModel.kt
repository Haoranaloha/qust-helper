package com.shu.qusthelper.compose

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import com.shu.qusthelper.JwxtClient
import com.shu.qusthelper.PortalClient
import org.json.JSONArray
import com.shu.qusthelper.Term
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

data class AcademicUiState(
    val loading: Boolean = false,
    val grades: List<GradeItem> = emptyList(),
    val exams: List<ExamItem> = emptyList(),
    val summary: CreditSummary = CreditSummary(0.0, 0.0, 0, 0, 0.0, 0.0, 0.0),
    val message: String? = null,
    val loaded: Boolean = false,
    val examTermLabel: String = "",
    val doneMessage: String? = null
)

class AcademicViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = app.getSharedPreferences("qust", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    var ui by mutableStateOf(AcademicUiState())
        private set


    init {
        loadFromCache()
    }

    private fun loadFromCache() {
        val demo = com.shu.qusthelper.DemoMode.isOn(getApplication())
        val g = if (demo) com.shu.qusthelper.DemoMode.gradesJson() else prefs.getString("grades_json", null)
        val e = if (demo) com.shu.qusthelper.DemoMode.examsJson() else prefs.getString("exams_json", null)
        if (g != null) {
            val grades = AcademicParser.parseGrades(g)
            ui = ui.copy(grades = grades, summary = AcademicParser.summary(grades),
                exams = AcademicParser.parseExams(e), loaded = grades.isNotEmpty())
        }
    }

    fun clearDone() {
        ui = ui.copy(doneMessage = null)
    }

    private fun appendItems(target: org.json.JSONArray, resp: String) {
        try {
            val arr = org.json.JSONObject(resp).optJSONArray("items") ?: return
            for (i in 0 until arr.length()) target.put(arr.getJSONObject(i))
        } catch (_: Exception) {
        }
    }

    /**
     * 数智青科门户的成绩：学期列表 → 逐学期 getScores。
     * 校外教务进不去时用这个，数据就是同一份教务数据的门户口径。
     */
    private suspend fun loadPortalGrades(): List<GradeItem>? {
        val ctx = getApplication<android.app.Application>()
        val token = PortalClient.savedToken(ctx)
        if (token.isBlank()) return null
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val sems: JSONArray = PortalClient.semesters(token) ?: return@withContext null
            val out = ArrayList<GradeItem>()
            for (i in 0 until minOf(sems.length(), 8)) {
                val s = sems.optJSONObject(i) ?: continue
                val xndm = s.optString("xndm")
                val xql = s.optString("xqlxdm")
                val label = s.optString("xnxqm")
                val data = PortalClient.scores(token, xndm, xql) ?: continue
                val arr = data.optJSONArray("scores") ?: continue
                val xqm = if (xql == "2") "12" else "3"
                for (j in 0 until arr.length()) {
                    val o = arr.optJSONObject(j) ?: continue
                    val score = o.optString("score")
                    val credit = o.optString("credit").toDoubleOrNull() ?: 0.0
                    val gpa = o.optString("gpa").toDoubleOrNull()
                    val num = score.toDoubleOrNull()
                    out.add(
                        GradeItem(
                            course = o.optString("courseName"),
                            score = score,
                            credit = credit,
                            gpa = gpa,
                            termKey = "$xndm-$xqm",
                            termLabel = label,
                            college = "",
                            category = "",
                            teacher = "",
                            passed = (num ?: 0.0) >= 60 || (gpa ?: 0.0) > 0.0,
                            numeric = num
                        )
                    )
                }
            }
            out.ifEmpty { null }
        }
    }

    fun refresh() {
        if (com.shu.qusthelper.DemoMode.isOn(getApplication())) {
            loadFromCache()
            ui = ui.copy(doneMessage = "演示模式：示例成绩，不联网")
            return
        }
        val user = prefs.getString("user", null)
        val pass = prefs.getString("pass", null)
        if (user.isNullOrEmpty() || pass.isNullOrEmpty()) {
            ui = ui.copy(message = "还没绑定账号：请先回旧版界面绑定一次")
            return
        }
        if (ui.loading) return
        ui = ui.copy(loading = true, message = null)

        scope.launch {
            try {
                val client = JwxtClient.shared(scope)
                JwxtClient.webCookie = prefs.getString("web_cookie", "") ?: ""
                client.setStoredPass(pass)
                val err = client.login(user, pass)
                if (err != null) {
                    // 校外教务被关停 → 走数智青科门户的成绩
                    val portalGrades = loadPortalGrades()
                    if (!portalGrades.isNullOrEmpty()) {
                        val merged0 = portalGrades.sortedWith(
                            compareByDescending<GradeItem> { AcademicParser.termSortKey(it.termKey) }
                                .thenBy { it.course }
                        )
                        ui = ui.copy(
                            loading = false,
                            grades = merged0,
                            summary = AcademicParser.summary(merged0),
                            exams = emptyList(),
                            examTermLabel = "",
                            message = null,
                            loaded = true,
                            doneMessage = "成绩来自数智青科（校外通道），共 ${merged0.size} 门"
                        )
                        return@launch
                    }
                    ui = ui.copy(
                        loading = false,
                        message = "登录失败：$err\n\n校外请先 ⋮ →「门户登录」，再回来刷新。"
                    )
                    return@launch
                }

                // 1) 成绩：从当前学期往前抓 6 个学期再合并
                val now = Term.current()
                val terms = AcademicParser.termKeys(now.xnm, now.xqm, 6)
                val all = ArrayList<GradeItem>()
                val rawGradeItems = org.json.JSONArray()
                var lastError: String? = null
                for ((xnm, xqm) in terms) {
                    client.fetchGrades(xnm, xqm).fold(
                        onSuccess = { resp ->
                            all.addAll(AcademicParser.parseGrades(resp))
                            appendItems(rawGradeItems, resp)
                        },
                        onFailure = { lastError = it.message }
                    )
                }
                // 从近到远：学年新的在前，同一学年春季比秋季更近
                val merged = all.sortedWith(
                    compareByDescending<GradeItem> { AcademicParser.termSortKey(it.termKey) }
                        .thenBy { it.course }
                )

                // 2) 考试：当前学期，没有就退回上一学期
                var exams: List<ExamItem> = emptyList()
                var examTerm = ""
                var rawExamItems: String? = null
                for ((xnm, xqm) in terms.take(2)) {
                    val r = client.fetchExams(xnm, xqm)
                    val list = r.fold(
                        onSuccess = { AcademicParser.parseExams(it) },
                        onFailure = { emptyList() }
                    )
                    if (list.isNotEmpty()) {
                        exams = list
                        examTerm = AcademicParser.termLabelOf(xnm, xqm)
                        rawExamItems = r.getOrNull()
                        break
                    }
                }

                if (merged.isEmpty()) {
                    ui = ui.copy(loading = false, message = lastError ?: "没有查到成绩（本学期可能还没出分）")
                    return@launch
                }

                prefs.edit()
                    .putString("grades_json", org.json.JSONObject().put("items", rawGradeItems).toString())
                    .putString("exams_json", rawExamItems ?: "")
                    .apply()

                // 考试提醒：刷新成功就重排（前一天 21:00 + 开考前 1 小时）
                runCatching { com.shu.qusthelper.reminder.ExamReminder.storeAndSchedule(getApplication(), exams) }

                ui = AcademicUiState(
                    loading = false,
                    grades = merged,
                    exams = exams,
                    summary = AcademicParser.summary(merged),
                    loaded = true,
                    examTermLabel = examTerm,
                    doneMessage = "成绩已更新：${merged.size} 门课 · ${exams.size} 场考试"
                )
            } catch (e: Exception) {
                ui = ui.copy(loading = false, message = "查询异常：${e.javaClass.simpleName}")
            }
        }
    }

}
