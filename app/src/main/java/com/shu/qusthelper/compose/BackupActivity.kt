package com.shu.qusthelper.compose

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 备份与恢复：导出一个 JSON 文件（自己存网盘 / 发给自己），换手机时导回来。
 * 同时可开「每天自动备份到本机」，只留最近 7 份。
 */
@OptIn(ExperimentalMaterial3Api::class)
class BackupActivity : ComponentActivity() {

    private var onExported: ((Uri?) -> Unit)? = null
    private val createDoc =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            onExported?.invoke(uri)
            onExported = null
        }

    private var onPicked: ((Uri?) -> Unit)? = null
    private val openDoc =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            onPicked?.invoke(uri)
            onPicked = null
        }

    private fun versionName(): String = runCatching {
        packageManager.getPackageInfo(packageName, 0).versionName
    }.getOrNull() ?: "?"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val version = versionName()

        setContent {
            QustTheme {
                val ctx = this
                val prefs = remember { ctx.getSharedPreferences("qust", Context.MODE_PRIVATE) }
                var status by remember { mutableStateOf("") }
                var files by remember { mutableStateOf(AppBackup.files(ctx)) }
                var auto by remember { mutableStateOf(prefs.getBoolean(AppBackup.PREF_AUTO, false)) }
                var pendingImport by remember { mutableStateOf<String?>(null) }
                var confirmRestore by remember { mutableStateOf(false) }

                fun doExport() {
                    onExported = { uri ->
                        if (uri == null) {
                            status = "已取消导出"
                        } else {
                            val text = AppBackup.export(prefs, version)
                            val ok = runCatching {
                                ctx.contentResolver.openOutputStream(uri)!!.use {
                                    it.write(text.toByteArray(Charsets.UTF_8))
                                }
                            }.isSuccess
                            status = if (ok) "已导出备份（${text.length} 字符）。存到网盘或发给自己即可。" else "导出失败：写文件出错"
                        }
                    }
                    val name = "xiaoqin-backup-" +
                        SimpleDateFormat("yyyyMMdd", Locale.CHINA).format(Date()) + ".json"
                    createDoc.launch(name)
                }

                fun doPick() {
                    onPicked = { uri ->
                        if (uri == null) {
                            status = "已取消"
                        } else {
                            val text = runCatching {
                                ctx.contentResolver.openInputStream(uri)!!.bufferedReader(Charsets.UTF_8).use { it.readText() }
                            }.getOrNull()
                            if (text == null) {
                                status = "读取文件失败（可能不是本 App 导出的备份）"
                            } else if (AppBackup.describe(text) == null) {
                                status = "这个文件不是有效的备份"
                            } else {
                                pendingImport = text
                                confirmRestore = true
                            }
                        }
                    }
                    openDoc.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                }

                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = { Text("备份与恢复", fontWeight = FontWeight.Bold) },
                            navigationIcon = { TextButton(onClick = { finish() }) { Text("返回") } }
                        )
                    }
                ) { pad ->
                    Column(
                        Modifier.padding(pad).fillMaxSize().padding(horizontal = 12.dp)
                    ) {
                        Text(
                            "备份内容：课表、课表异动、成绩缓存、待办、提醒与收藏等设置、课程笔记。\n" +
                                "不备份：学号密码、登录会话 / cookie、门户令牌、AI Key、姓名班级。" +
                                "这些换了设备重新登录一次就有。",
                            fontSize = 11.sp, lineHeight = 16.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 6.dp)
                        )

                        Button(onClick = { doExport() }, modifier = Modifier.fillMaxWidth()) {
                            Text("导出备份文件")
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = { doPick() }, modifier = Modifier.fillMaxWidth()) {
                            Text("从文件恢复")
                        }

                        if (status.isNotBlank()) {
                            Text(
                                status, fontSize = 11.5.sp, lineHeight = 16.sp,
                                modifier = Modifier.padding(top = 8.dp)
                            )
                        }

                        Spacer(Modifier.height(12.dp))
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("每天自动备份到本机", fontSize = 13.sp)
                                        Text(
                                            "打开 App 且距上次超过一天才跑一次，只留最近 7 份，不占多少空间。",
                                            fontSize = 10.5.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(checked = auto, onCheckedChange = { on ->
                                        prefs.edit().putBoolean(AppBackup.PREF_AUTO, on).apply()
                                        auto = on
                                        if (on) {
                                            val f = AppBackup.autoBackup(ctx, prefs, version)
                                            files = AppBackup.files(ctx)
                                            status = if (f != null) "已开启，并立即备份了一份" else "已开启（备份失败，请检查存储空间）"
                                        } else {
                                            status = "已关闭自动备份"
                                        }
                                    })
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(onClick = {
                                        val f = AppBackup.autoBackup(ctx, prefs, version)
                                        files = AppBackup.files(ctx)
                                        status = if (f != null) "已备份到本机：${f.name}" else "备份失败"
                                    }) { Text("立即备份一份", fontSize = 12.sp) }
                                }
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        Text(
                            "本机备份（${files.size} 份）",
                            fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                        if (files.isEmpty()) {
                            Text(
                                "还没有本机备份", fontSize = 11.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            val fmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA) }
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                items(files) { f: File ->
                                    Card(Modifier.fillMaxWidth()) {
                                        Row(
                                            Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                Text(f.name, fontSize = 12.sp)
                                                Text(
                                                    fmt.format(Date(f.lastModified())) +
                                                        " · ${(f.length() / 1024).coerceAtLeast(1)} KB",
                                                    fontSize = 10.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            TextButton(onClick = {
                                                val text = runCatching { f.readText(Charsets.UTF_8) }.getOrNull()
                                                if (text == null) {
                                                    status = "读取失败"
                                                } else {
                                                    pendingImport = text
                                                    confirmRestore = true
                                                }
                                            }) { Text("恢复", fontSize = 12.sp) }
                                        }
                                    }
                                }
                                item { Spacer(Modifier.height(20.dp)) }
                            }
                        }
                    }
                }

                val pendingText = pendingImport
                if (confirmRestore && pendingText != null) {
                    AlertDialog(
                        onDismissRequest = { confirmRestore = false; pendingImport = null },
                        title = { Text("恢复这份备份？", fontSize = 15.sp) },
                        text = {
                            Column {
                                Text(AppBackup.describe(pendingText) ?: "—", fontSize = 12.5.sp)
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "会覆盖本机现有的课表、成绩缓存、待办和设置（账号密码不动）。",
                                    fontSize = 11.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                val r = AppBackup.import(prefs, pendingText)
                                confirmRestore = false
                                pendingImport = null
                                files = AppBackup.files(ctx)
                                status = if (r.ok) {
                                    "已恢复 ${r.restored} 项" +
                                        (if (r.skipped > 0) "，跳过 ${r.skipped} 项账号类数据" else "") +
                                        "。回课表页下拉刷新或重进 App 即可看到。"
                                } else {
                                    "恢复失败：${r.error}"
                                }
                            }) { Text("确认恢复") }
                        },
                        dismissButton = {
                            TextButton(onClick = { confirmRestore = false; pendingImport = null }) { Text("取消") }
                        }
                    )
                }
            }
        }
    }
}
