package com.shu.qusthelper.compose

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.shu.qusthelper.JwxtClient
import com.shu.qusthelper.Term
import com.shu.qusthelper.reminder.ReminderScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 设置页：账号（直接填学号密码，App 自己登录）、个人信息、功能入口、提醒、关于。
 * 作者：史迪仔怀仁
 */
@OptIn(ExperimentalMaterial3Api::class)
class SettingsActivity : ComponentActivity() {

    private var afterGrant: (() -> Unit)? = null
    private val notifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) afterGrant?.invoke()
            afterGrant = null
        }

    private fun needsNotifPermission(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED

    companion object {
        const val KEY_PENDING = "pending_action"
        const val ACTION_ADD_MANUAL = "add_manual"
        const val ACTION_ARCHIVES = "archives"
        const val ACTION_ICS = "export_ics"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        JwxtClient.appCtx = applicationContext
        val versionName = runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrNull() ?: "?"

        setContent {
            QustTheme {
                val prefs = remember { getSharedPreferences("qust", Context.MODE_PRIVATE) }
                var user by remember { mutableStateOf(prefs.getString("user", "") ?: "") }
                var pass by remember { mutableStateOf(prefs.getString("pass", "") ?: "") }
                var name by remember { mutableStateOf(prefs.getString("profile_name", "") ?: "") }
                var klass by remember { mutableStateOf(prefs.getString("profile_class", "") ?: "") }
                var via by remember { mutableStateOf(JwxtClient.lastLoginVia) }

                var busy by remember { mutableStateOf(false) }
                var status by remember { mutableStateOf<String?>(null) }
                var enabled by remember { mutableStateOf(ReminderScheduler.isEnabled(this)) }
                var lead by remember { mutableStateOf(ReminderScheduler.leadMinutes(this)) }
                var customOpen by remember { mutableStateOf(false) }
                var customText by remember { mutableStateOf("") }
                var demo by remember { mutableStateOf(com.shu.qusthelper.DemoMode.isOn(this)) }
                var aiOn by remember { mutableStateOf(com.shu.qusthelper.AiSummary.isOn(this)) }
                var aiBase by remember { mutableStateOf(com.shu.qusthelper.AiSummary.base(this)) }
                var aiKey by remember { mutableStateOf(com.shu.qusthelper.AiSummary.key(this)) }
                var aiModel by remember { mutableStateOf(com.shu.qusthelper.AiSummary.model(this)) }
                var checking by remember { mutableStateOf(false) }
                var updateMsg by remember { mutableStateOf<String?>(null) }
                var updateUrl by remember { mutableStateOf(UpdateCheck.PAGE) }
                var hasNew by remember { mutableStateOf(false) }

                fun checkUpdate() {
                    if (checking) return
                    checking = true
                    updateMsg = "正在检查…"
                    lifecycleScope.launch {
                        val latest = UpdateCheck.fetchLatest()
                        checking = false
                        hasNew = latest != null && UpdateCheck.isNewer(latest.tag, versionName)
                        updateUrl = latest?.url?.ifBlank { UpdateCheck.PAGE } ?: UpdateCheck.PAGE
                        updateMsg = when {
                            latest == null -> "暂时查不到新版本（网络或 GitHub 访问不了），稍后再试。"
                            hasNew -> "发现新版本 ${latest.tag}，当前是 $versionName。"
                            else -> "已是最新版本（$versionName）。"
                        }
                    }
                }

                fun login() {
                    if (user.isBlank() || pass.isBlank()) {
                        status = "学号和密码都要填"
                        return
                    }
                    busy = true
                    status = "正在登录…"
                    prefs.edit().putString("user", user.trim()).putString("pass", pass).apply()
                    lifecycleScope.launch {
                        val client = JwxtClient.shared(lifecycleScope)
                        client.setStoredPass(pass)
                        val err = withContext(Dispatchers.IO) { client.login(user.trim(), pass) }
                        if (err != null) {
                            busy = false
                            status = "登录失败：$err"
                            return@launch
                        }
                        via = JwxtClient.lastLoginVia
                        // 顺手捞一下个人信息（成绩接口的每条都带 xm/xh/bj）
                        val profile = withContext(Dispatchers.IO) {
                            runCatching {
                                // 当前学期可能还没出分 → 往前找，直到拿到带姓名/班级的记录
                                val t = Term.current()
                                var found: Triple<String, String, String>? = null
                                for ((xnm, xqm) in AcademicParser.termKeys(t.xnm, t.xqm, 6)) {
                                    val r = client.fetchGrades(xnm, xqm).getOrNull() ?: continue
                                    val o = JSONObject(r).optJSONArray("items")?.optJSONObject(0)
                                    val n = o?.optString("xm") ?: ""
                                    if (n.isNotBlank()) {
                                        found = Triple(n, o?.optString("xh") ?: "", o?.optString("bj") ?: "")
                                        break
                                    }
                                }
                                found
                            }.getOrNull()
                        }
                        profile?.let { (n, xh, bj) ->
                            name = n
                            klass = bj
                            prefs.edit()
                                .putString("profile_name", n)
                                .putString("profile_class", bj)
                                .putString("profile_xh", xh)
                                .apply()
                        }
                        busy = false
                        status = "登录成功"
                    }
                }

                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = { Text("设置", fontWeight = FontWeight.Bold) },
                            navigationIcon = { TextButton(onClick = { finish() }) { Text("返回") } }
                        )
                    }
                ) { pad ->
                    Column(
                        Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp)
                    ) {
                        // ── 个人信息 ──
                        SectionTitle("个人信息")
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                if (name.isNotBlank() || user.isNotBlank()) {
                                    InfoRow("姓名", name.ifBlank { "—" })
                                    InfoRow("学号", prefs.getString("profile_xh", null)?.ifBlank { user } ?: user)
                                    InfoRow("班级", klass.ifBlank { "—" })
                                    InfoRow(
                                        "登录方式",
                                        when {
                                            via.startsWith("wvpn") -> "wvpn 隧道（校外可用）"
                                            via == "direct" -> "教务直连"
                                            via.startsWith("cached") -> "复用上次会话"
                                            via.startsWith("portal") -> "数智青科门户"
                                            else -> "未登录"
                                        }
                                    )
                                } else {
                                    Text("还没登录，填下面的学号密码就行", fontSize = 12.5.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }

                        // ── 账号 ──
                        SectionTitle("账号")
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                OutlinedTextField(
                                    value = user,
                                    onValueChange = { user = it.filter { c -> c.isDigit() } },
                                    label = { Text("学号", fontSize = 11.sp) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(Modifier.height(6.dp))
                                OutlinedTextField(
                                    value = pass,
                                    onValueChange = { pass = it },
                                    label = { Text("密码", fontSize = 11.sp) },
                                    singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(Modifier.height(8.dp))
                                Button(
                                    onClick = { login() },
                                    enabled = !busy,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (busy) {
                                        CircularProgressIndicator(
                                            Modifier.size(16.dp), strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                        Spacer(Modifier.width(8.dp))
                                    }
                                    Text(if (busy) "登录中…" else "保存并登录")
                                }
                                status?.let {
                                    Text(
                                        it,
                                        fontSize = 11.5.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 6.dp)
                                    )
                                }
                                Text(
                                    "密码只存在本机；校外会自动走 wvpn 隧道。",
                                    fontSize = 10.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                        }

                        // ── 功能入口 ──
                        SectionTitle("功能")
                        Card(Modifier.fillMaxWidth()) {
                            Column {
                                NavRow("通用扫一扫") {
                                    startActivity(Intent(this@SettingsActivity, ScanActivity::class.java))
                                }
                                NavRow("取件码（本机短信 / 通知）") {
                                    startActivity(Intent(this@SettingsActivity, PickupActivity::class.java))
                                }
                                NavRow("座位预约（原生座位图）") {
                                    startActivity(Intent(this@SettingsActivity, SeatNativeActivity::class.java))
                                }
                                NavRow("座位预约（学校网页版）") {
                                    startActivity(
                                        Intent(this@SettingsActivity, OfficialSeatActivity::class.java)
                                            .setData(android.net.Uri.parse(CampusServices.SIFANG_PERIODICALS))
                                    )
                                }
                                NavRow("好友空忙") {
                                    startActivity(Intent(this@SettingsActivity, FriendAvailabilityActivity::class.java))
                                }
                                NavRow("四六级提醒") {
                                    startActivity(Intent(this@SettingsActivity, CetReminderActivity::class.java))
                                }
                                NavRow("研招目录") {
                                    startActivity(Intent(this@SettingsActivity, GraduateDirectoryActivity::class.java))
                                }
                                NavRow("校园生活 · 洗衣 / 饮水 / 洗浴 / 座位") {
                                    startActivity(Intent(this@SettingsActivity, CampusServicesActivity::class.java))
                                }
                                NavRow("小勤助手（一句话问课表 / 成绩 / 空教室）") {
                                    startActivity(Intent(this@SettingsActivity, AssistantActivity::class.java))
                                }
                                NavRow("成绩 / 考试安排") {
                                    startActivity(Intent(this@SettingsActivity, AcademicActivity::class.java))
                                }
                                NavRow("通知公告") {
                                    startActivity(Intent(this@SettingsActivity, NoticeActivity::class.java))
                                }
                                NavRow("待办 / 日程") {
                                    startActivity(Intent(this@SettingsActivity, TodoActivity::class.java))
                                }
                                NavRow("校历") {
                                    startActivity(Intent(this@SettingsActivity, CalendarActivity::class.java))
                                }
                                NavRow("添加补课 / 调课") { pending(ACTION_ADD_MANUAL) }
                                NavRow("历史课表") { pending(ACTION_ARCHIVES) }
                                NavRow("课表异动（同步差异留档）") {
                                    startActivity(Intent(this@SettingsActivity, ChangeLogActivity::class.java))
                                }
                                NavRow("备份与恢复（换手机用）") {
                                    startActivity(Intent(this@SettingsActivity, BackupActivity::class.java))
                                }
                                var seatAuto by remember {
                                    mutableStateOf(
                                        prefs.getBoolean(OfficialSeatActivity.PREF_SEAT_AUTOLOGIN, true)
                                    )
                                }
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text("座位页自动登录", fontSize = 13.sp)
                                        Text(
                                            "用这里保存的学号密码，在学校 CAS 登录页自动填好并提交（最多试两次，失败就手动输）。",
                                            fontSize = 10.5.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = seatAuto,
                                        onCheckedChange = { on ->
                                            prefs.edit()
                                                .putBoolean(OfficialSeatActivity.PREF_SEAT_AUTOLOGIN, on)
                                                .apply()
                                            seatAuto = on
                                        }
                                    )
                                }
                                if (seatAuto) {
                                    Text(
                                        "打开座位页时会先把 App 里的学校会话搬进网页；没有会话就用这里保存的学号密码跑一次学校登录（CAS + WebVPN），登录本身走已有链路。",
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                                    )
                                }
                                NavRow("导出到系统日历 (.ics)") { pending(ACTION_ICS) }
                                NavRow("教室占用（按楼栋）") {
                                    startActivity(Intent(this@SettingsActivity, RoomOccupancyActivity::class.java))
                                }
                            }
                        }

                        SectionTitle("新成绩提醒")
                        GradeWatchSettings()

                        // ── 演示模式 ──
                        SectionTitle("演示模式")
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("用示例数据浏览全部界面", fontSize = 13.sp)
                                        Text(
                                            "不登录、不联网。适合给老师/评委演示，或第一次看效果。关闭后恢复你自己的真实数据。",
                                            fontSize = 10.5.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = demo,
                                        onCheckedChange = { on ->
                                            com.shu.qusthelper.DemoMode.set(this@SettingsActivity, on)
                                            demo = on
                                            status = if (on) "已开启演示模式：返回课表即可看到示例数据（成绩、空教室同步）"
                                            else "已关闭演示模式：刷新课表即可取回真实数据"
                                        }
                                    )
                                }
                            }
                        }

                        // ── AI 能力 ──
                        SectionTitle("AI 能力")
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("通知公告 AI 摘要", fontSize = 13.sp)
                                        Text(
                                            "开启后，「官网 / 通知」页会用大模型把通知压成 3~5 条要点。" +
                                                "失败、超时或没配接口时自动退回本地关键词规则，界面不会空白；结果按内容缓存，不重复花钱。",
                                            fontSize = 10.5.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = aiOn,
                                        onCheckedChange = { on ->
                                            prefs.edit()
                                                .putBoolean(com.shu.qusthelper.AiSummary.PREF_ENABLED, on)
                                                .apply()
                                            aiOn = on
                                        }
                                    )
                                }
                                if (aiOn) {
                                    Spacer(Modifier.height(6.dp))
                                    OutlinedTextField(
                                        value = aiBase,
                                        onValueChange = {
                                            aiBase = it
                                            prefs.edit().putString(com.shu.qusthelper.AiSummary.PREF_BASE, it).apply()
                                        },
                                        label = { Text("接口地址（OpenAI 兼容）", fontSize = 11.sp) },
                                        placeholder = { Text("https://api.deepseek.com/v1", fontSize = 11.sp) },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    OutlinedTextField(
                                        value = aiKey,
                                        onValueChange = {
                                            aiKey = it
                                            prefs.edit().putString(com.shu.qusthelper.AiSummary.PREF_KEY, it).apply()
                                        },
                                        label = { Text("API Key（只存本机）", fontSize = 11.sp) },
                                        singleLine = true,
                                        visualTransformation = PasswordVisualTransformation(),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    OutlinedTextField(
                                        value = aiModel,
                                        onValueChange = {
                                            aiModel = it
                                            prefs.edit().putString(com.shu.qusthelper.AiSummary.PREF_MODEL, it).apply()
                                        },
                                        label = { Text("模型名", fontSize = 11.sp) },
                                        placeholder = { Text("deepseek-chat", fontSize = 11.sp) },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Text(
                                        "留空或关掉开关 → 只用本地规则摘要，一分钱不花、断网也能用。",
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                }
                            }
                        }

                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Text("智能能力放在哪一层", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "· 本地规则（默认，始终可用）：小勤助手的意图解析、空教室一句话查询、学情分析。" +
                                        "快、断网可用、结果能回显核对。\n" +
                                        "· 大模型（可选，可随时关）：只用于通知摘要这种「文本长、频率低、错了不影响办事」的场景。\n" +
                                        "· 降级链：没配 Key → 本地规则；超时/报错 → 自动退回本地规则；结果缓存，内容不变不重复调用。",
                                    fontSize = 10.5.sp,
                                    lineHeight = 16.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        SectionTitle("上课提醒")
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("开启上课提醒", fontSize = 13.sp, modifier = Modifier.weight(1f))
                                    Switch(
                                        checked = enabled,
                                        onCheckedChange = { on ->
                                            if (on && needsNotifPermission()) {
                                                afterGrant = {
                                                    ReminderScheduler.setEnabled(this@SettingsActivity, true)
                                                    enabled = true
                                                }
                                                notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                            } else {
                                                ReminderScheduler.setEnabled(this@SettingsActivity, on)
                                                enabled = on
                                            }
                                        }
                                    )
                                }
                                Text("默认提前", fontSize = 12.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf(5, 10, 20, 30).forEach { m ->
                                        FilterChip(
                                            selected = lead == m,
                                            onClick = {
                                                ReminderScheduler.setLead(this@SettingsActivity, m)
                                                lead = m
                                            },
                                            label = { Text("$m 分", fontSize = 11.sp) }
                                        )
                                    }
                                    FilterChip(
                                        selected = lead !in listOf(5, 10, 20, 30),
                                        onClick = {
                                            customText = lead.toString()
                                            customOpen = true
                                        },
                                        label = { Text("自定义", fontSize = 11.sp) }
                                    )
                                }
                                TextButton(onClick = { status = ReminderScheduler.testNow(this@SettingsActivity) }) {
                                    Text("发一条测试提醒", fontSize = 12.sp)
                                }
                                Text(
                                    "单节课可以点开课程单独设置（含「不提醒」）。",
                                    fontSize = 10.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        // ── 其它 ──
                        SectionTitle("其它")
                        Card(Modifier.fillMaxWidth()) {
                            Column {
                                NavRow("清除登录状态") {
                                    JwxtClient.shared(lifecycleScope).forceRelogin()
                                    prefs.edit()
                                        .remove("jwxt_session").remove("jwxt_base")
                                        .remove("web_cookie").remove("portal_token")
                                        .remove("profile_name").remove("profile_class").remove("profile_xh")
                                        .apply()
                                    name = ""; klass = ""; via = ""
                                    status = "已清除登录状态"
                                }
                                NavRow(if (checking) "正在检查更新…" else "检查更新") { checkUpdate() }
                            }
                        }

                        // ── 关于 ──
                        SectionTitle("关于")
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Text("小勤爱学习", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                Text("版本 $versionName", fontSize = 11.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.height(6.dp))
                                Text("作者：史迪仔怀仁", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "数据来源：青岛科技大学教务系统（经 wvpn 隧道）、数智青科门户、" +
                                        "教务处 / 化工学院 / 学校官网公开通知页。\n" +
                                        "只读数据，不选课、不充值、不上传个人信息；账号密码仅存本机。",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                }

                if (customOpen) {
                    AlertDialog(
                        onDismissRequest = { customOpen = false },
                        title = { Text("自定义提前时间", fontSize = 15.sp) },
                        text = {
                            Column {
                                OutlinedTextField(
                                    value = customText,
                                    onValueChange = { customText = it.filter { c -> c.isDigit() }.take(4) },
                                    label = { Text("提前多少分钟", fontSize = 11.sp) },
                                    singleLine = true
                                )
                                Text("范围 1~600 分钟", fontSize = 10.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                val m = customText.toIntOrNull()
                                if (m != null && m in 1..600) {
                                    ReminderScheduler.setLead(this@SettingsActivity, m)
                                    lead = m
                                }
                                customOpen = false
                            }) { Text("确定") }
                        },
                        dismissButton = { TextButton(onClick = { customOpen = false }) { Text("取消") } }
                    )
                }

                updateMsg?.let { msg ->
                    AlertDialog(
                        onDismissRequest = { updateMsg = null },
                        title = { Text("检查更新", fontSize = 15.sp) },
                        text = { Text(msg, fontSize = 13.sp, lineHeight = 19.sp) },
                        confirmButton = {
                            if (hasNew) {
                                TextButton(onClick = {
                                    runCatching {
                                        startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(updateUrl)))
                                    }
                                    updateMsg = null
                                }) { Text("打开下载页") }
                            } else {
                                TextButton(onClick = { updateMsg = null }) { Text("知道了") }
                            }
                        },
                        dismissButton = if (hasNew) {
                            { TextButton(onClick = { updateMsg = null }) { Text("稍后") } }
                        } else null
                    )
                }

                status?.let { msg ->
                    // 只在需要用户确认时弹窗（登录状态文字留在卡片里，不打断）
                    if (msg.startsWith("已发送") || msg.startsWith("没") || msg.startsWith("失败")) {
                        AlertDialog(
                            onDismissRequest = { status = null },
                            title = { Text("提示", fontSize = 15.sp) },
                            text = { Text(msg, fontSize = 13.sp) },
                            confirmButton = { TextButton(onClick = { status = null }) { Text("知道了") } }
                        )
                    }
                }
            }
        }
    }

    /** 设一个"待办动作"，回主界面后由它执行（补课、历史课表、导出 ics 需要在课表页里做） */
    private fun pending(action: String) {
        getSharedPreferences("qust", Context.MODE_PRIVATE).edit()
            .putString(KEY_PENDING, action).apply()
        finish()
    }

    @Composable
    private fun SectionTitle(t: String) {
        Text(
            t, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, top = 14.dp, bottom = 4.dp)
        )
    }

    @Composable
    private fun InfoRow(label: String, value: String) {
        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
            Text(label, fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(72.dp))
            Text(value, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
    }

    @Composable
    private fun NavRow(label: String, onClick: () -> Unit) {
        TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
            Text(label, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Text("›", fontSize = 16.sp)
        }
    }
}
