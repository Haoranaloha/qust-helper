package com.shu.qusthelper.compose

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 我的待办 / 日程：本地保存，不进学校系统 */
@OptIn(ExperimentalMaterial3Api::class)
class TodoActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        setContent {
            QustTheme {
                val ctx = this
                val prefs = remember { ctx.getSharedPreferences("qust", android.content.Context.MODE_PRIVATE) }
                var list by remember { mutableStateOf(TodoStore.sorted(TodoStore.load(prefs))) }
                var input by remember { mutableStateOf("") }
                var due by remember {
                    mutableStateOf(SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date()))
                }
                val today = remember { SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date()) }
                var remind by remember { mutableStateOf(prefs.getBoolean(TodoDueNotice.ENABLED, false)) }
                var feedback by remember { mutableStateOf("") }

                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = { Text("待办 / 日程", fontWeight = FontWeight.Bold) },
                            navigationIcon = { TextButton(onClick = { finish() }) { Text("返回") } }
                        )
                    }
                ) { pad ->
                    Column(Modifier.padding(pad).fillMaxSize().padding(horizontal = 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = input,
                                onValueChange = { input = it },
                                label = { Text("要做什么", fontSize = 11.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            OutlinedTextField(
                                value = due,
                                onValueChange = { due = it },
                                label = { Text("日期", fontSize = 11.sp) },
                                singleLine = true,
                                modifier = Modifier.width(128.dp)
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Button(
                            onClick = {
                                val day = due.trim()
                                if (day.isNotEmpty() && TodoDueNotice.date(day) == null) {
                                    feedback = "日期请输入有效的 YYYY-MM-DD，或留空"
                                } else if (input.isNotBlank()) {
                                    list = TodoStore.add(prefs, input, day)
                                    input = ""
                                    feedback = ""
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("添加") }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("待办到期提醒", fontSize = 13.sp)
                                Text("约每天 9:00 检查，系统可能延迟", fontSize = 10.5.sp)
                            }
                            TextButton(onClick = {
                                feedback = if (TodoDueNotice.test(ctx)) "已发送测试通知" else "通知未发出，请检查系统通知权限"
                            }) { Text("测试提醒") }
                            Switch(checked = remind, onCheckedChange = { enabled ->
                                prefs.edit().putBoolean(TodoDueNotice.ENABLED, enabled).apply()
                                TodoDueNotice.schedule(ctx, enabled)
                                remind = enabled
                            })
                        }
                        if (feedback.isNotEmpty()) Text(feedback, fontSize = 11.sp)
                        if (remind) TextButton(onClick = {
                            TodoDueNotice.checkNow(ctx)
                            feedback = "已安排检查，有到期的待办才会通知"
                        }) { Text("现在检查到期") }

                        val pending = list.count { !it.done }
                        Text(
                            "还有 $pending 项未完成" +
                                if (TodoStore.dueTodayCount(list, today) > 0)
                                    "　·　今天到期 ${TodoStore.dueTodayCount(list, today)} 项" else "",
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 6.dp)
                        )

                        LazyColumn(
                            Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(list, key = { it.id }) { t ->
                                Card(Modifier.fillMaxWidth()) {
                                    Row(
                                        Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Checkbox(
                                            checked = t.done,
                                            onCheckedChange = { list = TodoStore.toggle(prefs, t.id) }
                                        )
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                t.title,
                                                fontSize = 13.5.sp,
                                                textDecoration = if (t.done) TextDecoration.LineThrough else null
                                            )
                                            if (t.due.isNotEmpty()) {
                                                Text(
                                                    t.due + if (t.due < today && !t.done) "（已过）" else "",
                                                    fontSize = 10.5.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        TextButton(onClick = { list = TodoStore.remove(prefs, t.id) }) {
                                            Text("删", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            }
                            item { Spacer(Modifier.height(20.dp)) }
                        }
                    }
                }
            }
        }
    }
}
