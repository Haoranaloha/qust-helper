package com.shu.qusthelper.compose

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
class LaundryReminderActivity : ComponentActivity() {
    private var canNotify by mutableStateOf(false)
    private var exact by mutableStateOf(false)
    private var at by mutableLongStateOf(0)
    private val requestNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }

    override fun onResume() {
        super.onResume()
        LaundryReminder.restore(this)
        refresh()
    }

    private fun refresh() {
        canNotify = LaundryReminder.canNotify(this)
        exact = LaundryReminder.hasExactPermission(this)
        at = LaundryReminder.deadline(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val format = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss").withZone(ZoneId.systemDefault())
        setContent {
            var minutes by rememberSaveable { mutableStateOf("40") }
            var message by remember { mutableStateOf("") }
            val focus = LocalFocusManager.current
            LaunchedEffect(at) {
                if (at != 0L) {
                    delay((at - System.currentTimeMillis()).coerceAtLeast(0L) + 1000L)
                    while (at != 0L) { refresh(); delay(2_000L) }
                }
            }
            QustTheme {
                Scaffold(topBar = { TopAppBar(title = { Text("智慧笑联 · 手动洗完提醒") }, navigationIcon = {
                    TextButton(onClick = { finish() }) { Text("返回") }
                }) }) { padding ->
                    Column(Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("启动洗衣机后，按设备显示的剩余时间手动设置。到点由本机通知，不查询智慧笑联账号或实时订单，不代表机器已洗完。")
                        Text(if (at == 0L) "当前没有待发提醒" else "提醒时间：${format.format(Instant.ofEpochMilli(at))}（本机时间）")
                        if (!canNotify) {
                            Text("请开启应用通知及「洗衣时间提醒」频道，否则不会发通知。")
                            TextButton(onClick = {
                                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                                    requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else openSettings(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                                    .putExtra(Settings.EXTRA_CHANNEL_ID, LaundryReminder.CHANNEL))
                            }) { Text("开启通知") }
                            TextButton(onClick = { openSettings(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)) }) { Text("应用通知设置") }
                        }
                        if (!exact && Build.VERSION.SDK_INT >= 31) {
                            Text("请允许精确闹钟后再设置；未授权时不会建立提醒。")
                            TextButton(onClick = { openSettings(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName"))) }) {
                                Text("精确闹钟设置")
                            }
                        }
                        OutlinedTextField(minutes, { minutes = it.take(3) }, Modifier.fillMaxWidth(),
                            label = { Text("剩余分钟（1–360）") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = canNotify && exact, onClick = {
                                focus.clearFocus()
                                val value = minutes.toIntOrNull()?.takeIf { it in 1..360 }
                                message = when {
                                    value == null -> "请输入 1–360 的整数分钟"
                                    !LaundryReminder.start(this@LaundryReminderActivity, value) -> "未设置成功，请检查通知与精确闹钟权限"
                                    else -> ""
                                }
                                refresh()
                            }) { Text(if (at == 0L) "设置洗完提醒" else "替换洗完提醒") }
                            if (at != 0L) TextButton(onClick = { LaundryReminder.cancel(this@LaundryReminderActivity); refresh(); message = "已取消" }) {
                                Text("取消提醒")
                            }
                        }
                        if (message.isNotBlank()) Text(message)
                        Text("同一时间只保留一条提醒。退出页面仍可通知；强行停止应用或关闭权限可能导致收不到。", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }

    private fun openSettings(intent: Intent) {
        if (runCatching { startActivity(intent) }.isFailure)
            android.widget.Toast.makeText(this, "请到系统设置检查权限", android.widget.Toast.LENGTH_SHORT).show()
    }
}
