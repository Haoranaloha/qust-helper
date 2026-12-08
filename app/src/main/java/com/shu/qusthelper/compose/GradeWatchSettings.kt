package com.shu.qusthelper.compose

import android.content.Context
import android.content.SharedPreferences
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.shu.qusthelper.GradeWatchWorker
import java.text.DateFormat
import java.util.Date

@Composable
internal fun GradeWatchSettings() {
    val ctx = LocalContext.current
    val prefs = remember(ctx) { ctx.getSharedPreferences("qust", Context.MODE_PRIVATE) }
    var enabled by remember(prefs) { mutableStateOf(prefs.getBoolean(GradeWatchWorker.ENABLED, false)) }
    var status by remember(prefs) { mutableStateOf(prefs.getString(GradeWatchWorker.STATUS, null)) }
    var at by remember(prefs) { mutableStateOf(prefs.getLong(GradeWatchWorker.LAST, 0)) }
    var feedback by remember { mutableStateOf<String?>(null) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == GradeWatchWorker.STATUS) status = prefs.getString(key, null)
            if (key == GradeWatchWorker.LAST) at = prefs.getLong(key, 0)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("后台检查本学期成绩", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Switch(enabled, onCheckedChange = { on ->
                    prefs.edit().putBoolean(GradeWatchWorker.ENABLED, on).apply()
                    GradeWatchWorker.schedule(ctx, on)
                    enabled = on
                })
            }
            Text("每 30 分钟尝试检查一次，系统省电时可能延迟。不在后台反复登录；演示模式不联网。", style = MaterialTheme.typography.bodySmall)
            val message = when {
                !enabled -> "已关闭"
                com.shu.qusthelper.DemoMode.isOn(ctx) -> "演示模式：不查询教务"
                status != null -> status.orEmpty()
                else -> "等待首次检查；请先在成绩页成功刷新一次"
            }
            Text(message, style = MaterialTheme.typography.bodySmall)
            if (enabled && at > 0) Text("上次成功检查：${DateFormat.getDateTimeInstance().format(Date(at))}", style = MaterialTheme.typography.bodySmall)
            Row {
                TextButton(onClick = {
                    feedback = if (GradeWatchWorker.testNotification(ctx)) "已发送测试通知" else "通知未发出，请检查系统通知权限"
                }) { Text("发送测试通知") }
                TextButton(onClick = {
                    ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
                }) { Text("通知设置") }
            }
            feedback?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}
