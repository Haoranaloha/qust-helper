package com.shu.qusthelper.compose

import android.Manifest
import android.content.Context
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
class CetReminderActivity : ComponentActivity() {
    private var canNotify by mutableStateOf(false)
    private val requestNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { refreshPermission() }

    override fun onResume() { super.onResume(); refreshPermission() }
    private fun refreshPermission() { canNotify = NotificationManagerCompat.from(this).areNotificationsEnabled() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("qust", Context.MODE_PRIVATE)
        val zone = ZoneId.of("Asia/Shanghai")
        val timeFormat = DateTimeFormatter.ofPattern("HH:mm")
        val existing = prefs.getLong(CetReminder.AT, 0).takeIf { it > System.currentTimeMillis() }?.let {
            Instant.ofEpochMilli(it).atZone(zone)
        }
        setContent {
            var level by remember { mutableStateOf(prefs.getString(CetReminder.LEVEL, "英语六级").orEmpty()) }
            var date by remember { mutableStateOf(existing?.toLocalDate()?.toString().orEmpty()) }
            var time by remember { mutableStateOf(existing?.format(timeFormat) ?: "09:00") }
            var status by remember { mutableStateOf(existing?.let { "已设置：${it.toLocalDate()} ${it.format(timeFormat)}（北京时间）" } ?: "未设置提醒") }
            QustTheme {
                Scaffold(topBar = { TopAppBar(title = { Text("四六级提醒") }, navigationIcon = {
                    TextButton(onClick = { finish() }) { Text("返回") }
                }) }) { padding ->
                    Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("设置一条本地提醒，可用于报名、打印准考证或考前准备；不会代报名。")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("英语四级", "英语六级").forEach { label -> FilterChip(level == label, { level = label }, { Text(label) }) }
                        }
                        OutlinedTextField(date, { date = it.take(10) }, label = { Text("提醒日期 YYYY-MM-DD") }, singleLine = true)
                        OutlinedTextField(time, { time = it.take(5) }, label = { Text("北京时间 HH:mm") }, singleLine = true)
                        Row {
                            Button(onClick = {
                                val at = CetReminder.next(date, time)?.toEpochMilli()
                                if (at == null) status = "请填写有效且未过去的提醒时间"
                                else {
                                    prefs.edit().putLong(CetReminder.AT, at).putString(CetReminder.LEVEL, level).apply()
                                    val exact = CetReminder.schedule(this@CetReminderActivity, at)
                                    status = "已设置：$date $time（北京时间）" + if (exact) "" else " · 无精确闹钟权限，可能延迟"
                                }
                            }) { Text("保存提醒") }
                            TextButton(onClick = {
                                prefs.edit().remove(CetReminder.AT).apply()
                                CetReminder.schedule(this@CetReminderActivity, 0)
                                status = "已取消提醒"
                            }) { Text("取消提醒") }
                        }
                        Text(status)
                        if (!canNotify) Text("通知权限未开启，到点不会显示通知。")
                        Row {
                            TextButton(onClick = {
                                if (!canNotify && Build.VERSION.SDK_INT >= 33) requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                                else external(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
                            }) { Text("通知权限") }
                            TextButton(onClick = {
                                status = if (CetReminder.notify(this@CetReminderActivity, level, true)) "已发送测试通知" else "未发送，请检查系统通知设置"
                            }) { Text("测试通知") }
                        }
                        if (Build.VERSION.SDK_INT >= 31) TextButton(onClick = {
                            external(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
                        }) { Text("精确闹钟设置") }
                        TextButton(onClick = { external(Intent(Intent.ACTION_VIEW, Uri.parse("https://cet.neea.edu.cn/"))) }) { Text("中国教育考试网 · CET 公告") }
                    }
                }
            }
        }
    }

    private fun external(intent: Intent) {
        if (runCatching { startActivity(intent) }.isFailure)
            android.widget.Toast.makeText(this, "当前设备无法打开此入口", android.widget.Toast.LENGTH_SHORT).show()
    }
}
