package com.shu.qusthelper.compose

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 课表异动：每次同步自动和上一份比对，这里按时间倒序列出「新增 / 取消 / 调整」 */
@OptIn(ExperimentalMaterial3Api::class)
class ChangeLogActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        setContent {
            QustTheme {
                val prefs = remember { getSharedPreferences("qust", Context.MODE_PRIVATE) }
                var list by remember { mutableStateOf(ScheduleChangeLog.load(prefs)) }

                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = { Text("课表异动", fontWeight = FontWeight.Bold) },
                            navigationIcon = {
                                TextButton(onClick = { finish() }) { Text("返回") }
                            },
                            actions = {
                                if (list.isNotEmpty()) {
                                    TextButton(onClick = {
                                        ScheduleChangeLog.clear(prefs)
                                        list = emptyList()
                                    }) { Text("清空") }
                                }
                            }
                        )
                    }
                ) { pad ->
                    Column(
                        Modifier.padding(pad).fillMaxSize().padding(horizontal = 12.dp)
                    ) {
                        Text(
                            "每次从教务 / 数智青科同步课表，都会自动和上一份比对，只记录真实的差异。" +
                                "最多留最近 ${ScheduleChangeLog.MAX} 次。",
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 6.dp)
                        )
                        if (list.isEmpty()) {
                            Text(
                                "还没有异动记录。等下一次同步有变化时就会出现。",
                                fontSize = 12.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 24.dp)
                            )
                        } else {
                            val fmt = remember { SimpleDateFormat("M月d日 HH:mm", Locale.CHINA) }
                            LazyColumn(
                                Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(list) { change ->
                                    Card(Modifier.fillMaxWidth()) {
                                        Column(Modifier.padding(12.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Column(Modifier.weight(1f)) {
                                                    Text(
                                                        fmt.format(Date(change.at)),
                                                        fontSize = 14.sp,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                    if (change.term.isNotBlank()) {
                                                        Text(
                                                            change.term,
                                                            fontSize = 10.5.sp,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    }
                                                }
                                                Text(
                                                    "共 ${change.total} 处",
                                                    fontSize = 11.5.sp,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                            if (change.added.isNotEmpty()) {
                                                ChangeSection("新增", change.added, Color(0xFF2E7D32))
                                            }
                                            if (change.removed.isNotEmpty()) {
                                                ChangeSection("取消", change.removed, Color(0xFFC62828))
                                            }
                                            if (change.changed.isNotEmpty()) {
                                                ChangeSection("调整", change.changed, Color(0xFF1565C0))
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
}

@Composable
private fun ChangeSection(title: String, lines: List<String>, color: Color) {
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(color = color.copy(alpha = 0.12f), shape = RoundedCornerShape(6.dp)) {
            Text(
                title,
                fontSize = 10.5.sp,
                color = color,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
    }
    lines.forEach { line ->
        Text(
            "· $line",
            fontSize = 12.sp,
            lineHeight = 17.sp,
            modifier = Modifier.padding(start = 2.dp, top = 3.dp)
        )
    }
}
