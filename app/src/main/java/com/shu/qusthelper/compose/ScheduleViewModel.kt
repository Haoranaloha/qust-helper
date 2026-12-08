package com.shu.qusthelper.compose

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import com.shu.qusthelper.JwxtClient
import com.shu.qusthelper.PortalClient
import com.shu.qusthelper.Term
import com.shu.qusthelper.reminder.ReminderScheduler
import com.shu.qusthelper.widget.ScheduleWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 课表页 ViewModel：复用旧版已经跑通的 JwxtClient（wvpn 隧道登录 + 课表接口），
 * 只负责把数据喂给 Compose。旧的 SharedPreferences（qust: user/pass/kb_json）继续共用。
 *
 * 显示的课表 = 教务原始课表 + 手动改动（CourseOverrides），刷新不会冲掉手动改动。
 */
class ScheduleViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = app.getSharedPreferences("qust", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    var ui by mutableStateOf(ScheduleUiState())
        private set

    var overrides: CourseOverride by mutableStateOf(CourseOverrides.load(prefs))
        private set

    var reminderEnabled by mutableStateOf(prefs.getBoolean(ReminderScheduler.PREF_ENABLED, false))
        private set

    var reminderLead by mutableStateOf(prefs.getInt(ReminderScheduler.PREF_LEAD, 10))
        private set

    /** 教务原始课表（未套用手动改动） */
    private var rawCourses: List<Course> = emptyList()

    /** 历史学期存档 */
    var archives by mutableStateOf(TermArchive.archives(prefs))
        private set

    /** 当前学期标签，如 2026-2027-1 */
    fun currentTermLabel(): String = runCatching {
        val t = Term.current()
        AcademicParser.termLabelOf(t.xnm, t.xqm)
    }.getOrDefault("当前学期")

    init {
        loadFromCache()
        // 每次打开 App 顺手重排未来 7 天的上课提醒
        ReminderScheduler.reschedule(getApplication())
    }

    private fun loadFromCache() {
        val demo = com.shu.qusthelper.DemoMode.isOn(getApplication())
        val kb = if (demo) com.shu.qusthelper.DemoMode.kbJson() else prefs.getString("kb_json", null)
        rawCourses = ScheduleRepo.parseCourses(kb)
        val courses = CourseOverrides.apply(rawCourses, overrides)
        ui = ScheduleUiState(
            week = ScheduleRepo.currentWeek(),
            courses = courses,
            hasData = !kb.isNullOrBlank() && courses.isNotEmpty()
        )
        ScheduleWidget.refresh(getApplication())
    }

    /** 手动改动变了：重新合并、存盘、刷新小组件和闹钟 */
    private fun afterOverrideChanged() {
        CourseOverrides.save(prefs, overrides)
        ui = ui.copy(courses = CourseOverrides.apply(rawCourses, overrides))
        ScheduleWidget.refresh(getApplication())
        ReminderScheduler.reschedule(getApplication())
    }

    fun clearDone() {
        ui = ui.copy(doneMessage = null)
    }

    fun setWeek(w: Int) {
        ui = ui.copy(week = w.coerceIn(1, 18))
    }

    /**
     * 跨天/跨周回到前台时把周次对到「真·本周」。
     * 用户报过：周六早上打开 App，标题还停在周五（页面在后台没重建）——
     * 光改标题不够，周次分页也得跟着跳，否则看到的还是上周的课表。
     */
    fun snapToCurrentWeek() {
        val real = ScheduleRepo.currentWeek()
        if (real != ui.week) setWeek(real)
    }

    // ───────── 手动调课 / 补课 ─────────

    fun addManualCourse(
        name: String,
        room: String,
        teacher: String,
        week: Int,
        day: Int,
        fromJc: Int,
        toJc: Int
    ): Boolean {
        if (name.isBlank()) return false
        val lo = minOf(fromJc, toJc).coerceIn(1, 10)
        val hi = maxOf(fromJc, toJc).coerceIn(1, 10)
        overrides = overrides.copy(
            manual = overrides.manual + ManualCourse(
                id = CourseOverrides.newId(),
                name = name.trim(),
                room = room.trim(),
                teacher = teacher.trim(),
                week = week.coerceIn(1, 18),
                day = day.coerceIn(1, 7),
                fromJc = lo,
                toJc = hi
            )
        )
        afterOverrideChanged()
        return true
    }

    /** 删除一节自己加的课 */
    fun removeManualCourse(name: String, week: Int, day: Int, fromJc: Int) {
        overrides = overrides.copy(
            manual = overrides.manual.filterNot {
                it.name == name && it.week == week && it.day == day && it.fromJc == fromJc
            }
        )
        afterOverrideChanged()
    }

    /** 某一周的某节课取消（调走 / 停课） */
    fun cancelCourseThisWeek(course: Course, week: Int) {
        val key = CancelKey(course.name, week, course.day, course.fromJc)
        if (overrides.canceled.any { it == key }) return
        overrides = overrides.copy(canceled = overrides.canceled + key)
        afterOverrideChanged()
    }

    /** 撤销某一周的取消 */
    fun undoCancel(course: Course, week: Int) {
        val key = CancelKey(course.name, week, course.day, course.fromJc)
        overrides = overrides.copy(canceled = overrides.canceled.filterNot { it == key })
        afterOverrideChanged()
    }

    fun isCanceled(course: Course, week: Int): Boolean =
        overrides.canceled.any {
            it.name == course.name && it.week == week && it.day == course.day && it.fromJc == course.fromJc
        }

    // ───────── 导出 / 存档 ─────────

    /** 导出当前课表为 .ics（含手动添加的课） */
    fun exportIcs(termLabel: String) {
        IcsExporter.share(getApplication(), ui.courses, termLabel)
    }

    /** 读某个历史学期的课表 */
    fun archivedCourses(label: String): List<Course> =
        ScheduleRepo.parseCourses(TermArchive.load(prefs, label))

    // ───────── 上课提醒 ─────────

    fun toggleReminder(on: Boolean) {
        prefs.edit().putBoolean(ReminderScheduler.PREF_ENABLED, on).apply()
        reminderEnabled = on
        ReminderScheduler.reschedule(getApplication())
    }

    fun updateReminderLead(minutes: Int) {
        val m = minutes.coerceIn(0, 60)
        prefs.edit().putInt(ReminderScheduler.PREF_LEAD, m).apply()
        reminderLead = m
        ReminderScheduler.reschedule(getApplication())
    }

    /** 权限刚授予 / 开机后手动排一次 */
    fun rescheduleReminders() = ReminderScheduler.reschedule(getApplication())

    // ───────── 刷新 ─────────

    /** 把「被学校防火墙拒绝」这类原因翻译成人话，并给可操作建议 */
    private fun loginFailHint(err: String, client: JwxtClient): String {
        val ip = JwxtClient.blockedIp
        val isV6 = ip != null && ip.contains(':')
        return when {
            ip == null -> "登录失败：$err"
            isV6 -> "登录失败：学校防火墙拒绝了你的 IPv6 地址（$ip）。\n" +
                "学校只放行 IPv4，手机流量优先走 IPv6 就会被判 403。\n" +
                "这版已让 App 强制走 IPv4；如果还这样：\n" +
                "① 关掉 WiFi 用流量试；② 连校园网；③ 系统设置里优先 IPv4。"
            else -> "登录失败：学校防火墙拒绝了你的网络出口 IP（$ip）。\n" +
                "这个 IP 是国外机房/代理地址，学校只放行国内普通宽带和校园网。\n" +
                "① 把手机上的 VPN / 代理（Clash、Shadowrocket 等）关掉，或把 *.qust.edu.cn 设成直连；\n" +
                "② 或者换一个国内节点；\n" +
                "③ 连校园网最稳。\n" +
                "④ 认证页要做二次验证时，用右上角 ⋮ →「网页登录」手动登一次，之后就不用了。"
        }
    }

    /** 同步落地前先跟旧课表比一比，有差异就留档；返回给成功弹窗用的后缀 */
    private fun recordChangeLog(termLabel: String, newJson: String): String {
        if (com.shu.qusthelper.DemoMode.isOn(getApplication())) return ""
        return runCatching {
            val change = ScheduleChangeLog.record(prefs, termLabel, prefs.getString("kb_json", null), newJson)
            if (change == null) "" else "｜留档 ${change.total} 处异动"
        }.getOrDefault("")
    }

    /** 把一份课表 JSON 落到界面（教务和门户共用） */
    private fun applyKb(json: String, source: String) {
        appliedAt = prefs.getLong("portal_kb_at", 0L)
        val term = Term.current()
        var changeNote = ""
        runCatching {
            val label = AcademicParser.termLabelOf(term.xnm, term.xqm)
            TermArchive.archiveIfTermChanged(prefs, label, prefs.getString("kb_json", null))
            archives = TermArchive.archives(prefs)
            changeNote = recordChangeLog(label, json)
        }
        prefs.edit().putString("kb_json", json).putString("kb_source", source).apply()
        rawCourses = ScheduleRepo.parseCourses(json)
        val courses = CourseOverrides.apply(rawCourses, overrides)
        ScheduleWidget.refresh(getApplication())
        ReminderScheduler.reschedule(getApplication())
        ui = ui.copy(
            loading = false,
            progress = null,
            courses = courses,
            hasData = courses.isNotEmpty(),
            week = ScheduleRepo.currentWeek(),
            message = if (courses.isEmpty()) "课表是空的（可能是假期或学期未开始）" else null,
            doneMessage = (if (source == "portal") "已从数智青科更新：共 ${courses.size} 门课"
            else "课表已更新：共 ${courses.size} 门课") + changeNote
        )
    }

    /**
     * 走数智青科门户取课表（校外唯一可用通道）。
     * 没登录过就提示用户点「门户登录」；有 token 就直接拉 20 周合并。
     */
    private suspend fun tryPortal(portalNote: String): Boolean {
        val ctx = getApplication<android.app.Application>()
        val token = PortalClient.savedToken(ctx)
        if (token.isBlank()) {
            ui = ui.copy(
                loading = false,
                message = portalNote + "\n\n👉 学校已关闭教务校外直连，请点右上角 ⋮ →「门户登录」登录一次，" +
                    "之后校外也能自动更新课表。"
            )
            return true
        }
        ui = ui.copy(progress = "正在从数智青科取课表…")
        val kb = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            PortalClient.buildKbJson(token)
        }
        if (kb != null) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { applyKb(kb, "portal") }
            return true
        }
        // token 失效：用「门户登录」时网页里直接抓下来的那份
        val cached = prefs.getString("portal_kb_json", null)
        if (!cached.isNullOrBlank()) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { applyKb(cached, "portal") }
            return true
        }
        ui = ui.copy(
            loading = false,
            message = "门户登录已过期，请再点一次 ⋮ →「门户登录」。\n（$portalNote）"
        )
        return true
    }

    private var appliedAt = 0L

    /** 从网页取数页回来后，如果那边写了新数据就重新载入（不重新登录） */
    fun reloadIfChanged() {
        val at = prefs.getLong("portal_kb_at", 0L)
        if (at > appliedAt) reloadFromPrefs()
    }

    /** 校外取数回来后：直接用刚存下的课表，不再去登录教务 */
    fun reloadFromPrefs() {
        val kb = prefs.getString("kb_json", null)
        if (!kb.isNullOrBlank()) {
            applyKb(kb, if (prefs.getLong("portal_kb_at", 0L) > 0L) "portal" else "jwxt")
        } else {
            refresh()
        }
    }

    fun refresh() {
        if (com.shu.qusthelper.DemoMode.isOn(getApplication())) {
            loadFromCache()
            ui = ui.copy(message = "演示模式：显示的是示例数据，不联网；要取真实课表请在设置里关闭演示模式并登录")
            return
        }
        val user = prefs.getString("user", null)
        val pass = prefs.getString("pass", null)
        if (user.isNullOrEmpty() || pass.isNullOrEmpty()) {
            // 校外没绑过教务账号也行：门户抓下来的课表能直接用
            val cached = prefs.getString("portal_kb_json", null)
            if (!cached.isNullOrBlank()) {
                applyKb(cached, "portal")
                return
            }
            ui = ui.copy(message = "还没绑定账号：请先回旧版界面绑定一次，或用 ⋮ →「门户登录」")
            return
        }
        if (ui.loading) return
        ui = ui.copy(loading = true, message = null)

        scope.launch {
            try {
                val client = JwxtClient.shared(scope)
                client.setStoredPass(pass)
                JwxtClient.webCookie = prefs.getString("web_cookie", "") ?: ""
                ui = ui.copy(progress = "正在登录…", loading = true)
                val err = client.login(user, pass)
                if (err != null) {
                    // 教务校外被学校关停了 → 自动改走数智青科门户
                    if (tryPortal(portalNote = loginFailHint(err, client))) return@launch
                    ui = ui.copy(loading = false, progress = null, message = loginFailHint(err, client))
                    return@launch
                }
                val term = Term.current()
                ui = ui.copy(progress = "正在取课表…")
                // fetchKb 内部已处理"会话失效→自动重登→重试一次"
                val kbJson = client.fetchKb(term.xnm, term.xqm).getOrNull()
                val kbOk = kbJson
                if (kbOk == null || !kbOk.contains("kbList")) {
                    if (tryPortal(portalNote = "教务返回空课表")) return@launch
                    ui = ui.copy(loading = false, progress = null, message = "教务返回空课表")
                    return@launch
                }
                // 写盘 + 刷新界面
                var changeNote = ""
                runCatching {
                    val label = AcademicParser.termLabelOf(term.xnm, term.xqm)
                    TermArchive.archiveIfTermChanged(prefs, label, prefs.getString("kb_json", null))
                    archives = TermArchive.archives(prefs)
                    changeNote = recordChangeLog(label, kbOk)
                }
                prefs.edit().putString("kb_json", kbOk).apply()
                rawCourses = ScheduleRepo.parseCourses(kbOk)
                val courses = CourseOverrides.apply(rawCourses, overrides)
                ScheduleWidget.refresh(getApplication())
                ReminderScheduler.reschedule(getApplication())
                ui = ui.copy(
                    loading = false,
                    courses = courses,
                    hasData = courses.isNotEmpty(),
                    week = ScheduleRepo.currentWeek(),
                    message = if (courses.isEmpty()) "课表是空的（可能是假期或学期未开始）" else null,
                    doneMessage = "课表已更新：共 ${courses.size} 门课" + changeNote
                )
            } catch (e: Exception) {
                ui = ui.copy(loading = false, progress = null, message = "刷新异常：${e.javaClass.simpleName}")
            }
        }
    }
}
