package com.shu.qusthelper.compose

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.shu.qusthelper.FreeRoomActivity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 新版（Compose）主界面 —— 现在就是启动入口。
 */
class ComposeMainActivity : ComponentActivity() {

    /** 授权后要执行的动作（比如打开提醒开关） */
    private var afterGrant: (() -> Unit)? = null

    private val notifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) afterGrant?.invoke()
            afterGrant = null
        }

    /** 网页登录（兜底）：用户在学校登录页里手动登一次，回来直接用 cookie */
    private val webLoginLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            if (res.resultCode == RESULT_OK) {
                val cookie = res.data?.getStringExtra(com.shu.qusthelper.WebLoginActivity.KEY_COOKIE).orEmpty()
                if (cookie.isNotBlank()) {
                    com.shu.qusthelper.WebLoginActivity.saveCookie(this, cookie)
                    webLoginVm?.refresh()
                }
            }
        }

    private var webLoginVm: ScheduleViewModel? = null

    /** 从设置页带回来的待执行动作 */
    /** 标题用："11月28日 周六" */
    private fun todayLabel(): String {
        val weekday = arrayOf("周日", "周一", "周二", "周三", "周四", "周五", "周六")[
            (Calendar.getInstance().get(Calendar.DAY_OF_WEEK) - 1).coerceIn(0, 6)
        ]
        return SimpleDateFormat("M月d日", Locale.CHINA).format(Date()) + " " + weekday
    }

    /** 判断「隔天了」用的键：年月日拼成整数 */
    private fun dayKeyNow(): Int {
        val c = Calendar.getInstance()
        return c.get(Calendar.YEAR) * 10000 +
            (c.get(Calendar.MONTH) + 1) * 100 + c.get(Calendar.DAY_OF_MONTH)
    }

    private var pendingAction by mutableStateOf<String?>(null)

    /** 数智青科门户登录：校外取数必须走这条 */
    private val portalLoginLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            if (res.resultCode == RESULT_OK) webLoginVm?.reloadFromPrefs()
        }

    private fun needsNotifPermission(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED

    override fun onResume() {
        super.onResume()
        // 从门户/教务取数页回来，或者用户自己点进去取完了 —— 都在这刷新
        runCatching { webLoginVm?.reloadIfChanged() }
        // 设置页里点了「补课 / 历史课表 / 导出 ics」→ 回到这里执行
        val act = getSharedPreferences("qust", MODE_PRIVATE)
            .getString(SettingsActivity.KEY_PENDING, null)
        if (act != null) {
            getSharedPreferences("qust", MODE_PRIVATE).edit()
                .remove(SettingsActivity.KEY_PENDING).apply()
            pendingAction = act
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Compose 自己处理状态栏/导航栏内边距（配合 statusBarsPadding），避免顶部内容被系统栏盖住
        WindowCompat.setDecorFitsSystemWindows(window, false)
        // 每晚自动同步（老版 MainActivity 里做过，换成 Compose 启动后漏了，这里补上）
        com.shu.qusthelper.JwxtClient.appCtx = applicationContext
        runCatching { com.shu.qusthelper.NightSyncReceiver.schedule(this) }
        runCatching { com.shu.qusthelper.reminder.ExamReminder.reschedule(this) }
        runCatching { com.shu.qusthelper.SyncWorker.ensurePeriodic(this) }
        // 每天自动备份（开关在「设置 → 备份与恢复」里，默认关闭）
        runCatching {
            val prefs = getSharedPreferences("qust", android.content.Context.MODE_PRIVATE)
            val ver = packageManager.getPackageInfo(packageName, 0).versionName ?: ""
            AppBackup.autoBackupIfDue(applicationContext, prefs, ver)
        }
        setContent {
            QustTheme {
                val vm: ScheduleViewModel = viewModel()
                webLoginVm = vm
                var tip by remember { mutableStateOf<String?>(null) }

                // 标题上的「M月d日 周X」不能只在 onCreate 算一次：
                // 页面在后台放一夜再打开时不会重建，用户就会看到昨天的日期（报过「今天周六却显示周五」）。
                var today by remember { mutableStateOf(todayLabel()) }
                var dayKey by remember { mutableStateOf(dayKeyNow()) }
                // ① 前台常驻时每 30 秒对一次时间
                LaunchedEffect(Unit) {
                    while (true) {
                        kotlinx.coroutines.delay(30_000)
                        today = todayLabel()
                        val k = dayKeyNow()
                        if (k != dayKey) {
                            dayKey = k
                            vm.snapToCurrentWeek()
                        }
                    }
                }
                // ② 从后台回来立刻对一次（跨天连标题带周次一起刷新）
                val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
                DisposableEffect(lifecycleOwner) {
                    val obs = androidx.lifecycle.LifecycleEventObserver { _, event ->
                        if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                            today = todayLabel()
                            val k = dayKeyNow()
                            if (k != dayKey) {
                                dayKey = k
                                vm.snapToCurrentWeek()
                            }
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(obs)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
                }

                ScheduleScreen(
                    state = vm.ui,
                    today = today,
                    onWeekChange = vm::setWeek,
                    onRefresh = vm::refresh,
                    onFreeRoom = {
                        startActivity(Intent(this, FreeRoomActivity::class.java))
                    },
                    onTodo = { startActivity(Intent(this, TodoActivity::class.java)) },
                    onPickup = { startActivity(Intent(this, PickupActivity::class.java)) },
                    onSeat = {
                        startActivity(Intent(this, SeatNativeActivity::class.java))
                    },
                    onSettings = { startActivity(Intent(this, SettingsActivity::class.java)) },
                    onRoomOccupancy = { startActivity(Intent(this, RoomOccupancyActivity::class.java)) },
                    onAssistant = { startActivity(Intent(this, AssistantActivity::class.java)) },
                    pendingAction = pendingAction,
                    onPendingHandled = { pendingAction = null },
                    onNotice = {
                        startActivity(Intent(this, NoticeActivity::class.java))
                    },
                    onPortalLogin = {
                        portalLoginLauncher.launch(
                            Intent(this, com.shu.qusthelper.PortalLoginActivity::class.java)
                        )
                    },
                    onWebLogin = {
                        webLoginLauncher.launch(
                            Intent(this, com.shu.qusthelper.WebLoginActivity::class.java)
                        )
                    },
                    onOpenAcademic = {
                        startActivity(Intent(this, AcademicActivity::class.java))
                    },
                    onOpenCalendar = {
                        startActivity(Intent(this, CalendarActivity::class.java))
                    },
                    archives = vm.archives,
                    onExportIcs = { vm.exportIcs(vm.currentTermLabel()) },
                    onLoadArchive = { label -> vm.archivedCourses(label) },
                    onDoneDismiss = { vm.clearDone() },
                    reminderEnabled = vm.reminderEnabled,
                    reminderLead = vm.reminderLead,
                    onTestReminder = {
                        tip = com.shu.qusthelper.reminder.ReminderScheduler.testNow(this)
                    },
                    onToggleReminder = { on ->
                        if (on && needsNotifPermission()) {
                            afterGrant = { vm.toggleReminder(true) }
                            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            vm.toggleReminder(on)
                        }
                    },
                    onLeadChange = vm::updateReminderLead,
                    onAddManual = { name, room, teacher, week, day, from, to ->
                        vm.addManualCourse(name, room, teacher, week, day, from, to)
                    },
                    onCancelCourse = vm::cancelCourseThisWeek,
                    onUndoCancel = vm::undoCancel,
                    onRemoveManual = { c, week -> vm.removeManualCourse(c.name, week, c.day, c.fromJc) },
                    isCanceled = vm::isCanceled
                )

                tip?.let { msg ->
                    AlertDialog(
                        onDismissRequest = { tip = null },
                        title = { Text("提醒测试", fontWeight = FontWeight.Bold) },
                        text = { Text(msg, fontSize = 13.sp) },
                        confirmButton = { TextButton(onClick = { tip = null }) { Text("知道了") } },
                        dismissButton = {
                            TextButton(onClick = {
                                tip = null
                                runCatching {
                                    startActivity(
                                        Intent(
                                            android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS
                                        ).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName)
                                    )
                                }
                            }) { Text("去通知设置") }
                        }
                    )
                }
            }
        }
    }
}
