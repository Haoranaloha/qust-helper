package com.shu.qusthelper.compose

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.shu.qusthelper.AssistantEngine
import com.shu.qusthelper.AssistantParser
import com.shu.qusthelper.DemoMode
import java.util.Calendar

/**
 * 「小勤助手」：一句话问课表 / 成绩 / 考试 / 空教室。
 *
 * 全部本地规则解析（见 AssistantParser），不联网、断网可用；
 * 解析结果先回显（「我理解成：…」）再给结论，用户能一眼判断对不对。
 */
@OptIn(ExperimentalMaterial3Api::class)
class AssistantActivity : ComponentActivity() {

    /** 一轮问答 */
    private data class Turn(val question: String, val answer: AssistantEngine.Answer)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        com.shu.qusthelper.JwxtClient.appCtx = applicationContext

        setContent {
            QustTheme {
                val prefs = remember { getSharedPreferences("qust", MODE_PRIVATE) }
                val demo = remember { DemoMode.isOn(this) }

                // 课表/成绩/考试：和主界面读同一份缓存（演示模式下读示例数据）
                val data = remember {
                    val kb = if (demo) DemoMode.kbJson() else prefs.getString("kb_json", null)
                    val g = if (demo) DemoMode.gradesJson() else prefs.getString("grades_json", null)
                    val e = if (demo) DemoMode.examsJson() else prefs.getString("exams_json", null)
                    Triple(
                        ScheduleRepo.parseCourses(kb),
                        AcademicParser.parseGrades(g),
                        AcademicParser.parseExams(e)
                    )
                }
                val (courses, grades, exams) = data

                val todayWeekday = remember {
                    ((Calendar.getInstance().get(Calendar.DAY_OF_WEEK) + 5) % 7) + 1
                }
                val currentWeek = remember { ScheduleRepo.currentWeek() }
                val termLabel = remember {
                    runCatching {
                        val t = com.shu.qusthelper.Term.current()
                        AcademicParser.termLabelOf(t.xnm, t.xqm)
                    }.getOrDefault("当前学期")
                }

                var input by remember { mutableStateOf("") }
                var turns by remember { mutableStateOf(listOf<Turn>()) }

                fun ask(text: String) {
                    val q = text.trim()
                    if (q.isEmpty()) return
                    val query = AssistantParser.parse(q, todayWeekday, currentWeek)
                    val ans = AssistantEngine.answer(
                        query, courses, grades, exams, todayWeekday, currentWeek, termLabel
                    )
                    turns = turns + Turn(q, ans)
                    input = ""
                }

                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = {
                                Column {
                                    Text("小勤助手", fontWeight = FontWeight.Bold)
                                    Text(
                                        if (demo) "演示数据 · 本地规则解析"
                                        else "本地规则解析 · 断网可用",
                                        fontSize = 10.5.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            },
                            navigationIcon = {
                                IconButton(onClick = { finish() }) {
                                    Icon(Icons.Filled.ArrowBack, "返回")
                                }
                            }
                        )
                    }
                ) { pad ->
                    Column(
                        Modifier
                            .padding(pad)
                            .fillMaxSize()
                    ) {
                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentPadding = PaddingValues(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            item {
                                Card(
                                    Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                                    )
                                ) {
                                    Column(Modifier.padding(12.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                Icons.Filled.AutoAwesome, null,
                                                Modifier.size(16.dp),
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                "全部在本机算，不连云、不上传",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            "问课表、单科成绩、绩点、考试安排；空教室会带着解析好的条件打开查询页。",
                                            fontSize = 10.5.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            if (turns.isEmpty()) {
                                item {
                                    Text(
                                        "可以这样问（点一下试试）：",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                }
                                items(AssistantParser.EXAMPLES) { ex ->
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { ask(ex) }
                                    ) {
                                        Text(
                                            "· $ex",
                                            fontSize = 12.5.sp,
                                            modifier = Modifier
                                                .padding(horizontal = 12.dp, vertical = 9.dp)
                                                .fillMaxWidth()
                                        )
                                    }
                                }
                            }

                            items(turns) { turn ->
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    // 用户问句
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(14.dp),
                                            color = MaterialTheme.colorScheme.primary
                                        ) {
                                            Text(
                                                turn.question,
                                                fontSize = 13.sp,
                                                color = MaterialTheme.colorScheme.onPrimary,
                                                modifier = Modifier.padding(
                                                    horizontal = 12.dp, vertical = 8.dp
                                                )
                                            )
                                        }
                                    }
                                    // 助手回答
                                    Card(Modifier.fillMaxWidth()) {
                                        Column(Modifier.padding(12.dp)) {
                                            turn.answer.echo?.let { echo ->
                                                Text(
                                                    echo,
                                                    fontSize = 10.5.sp,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    fontWeight = FontWeight.Medium
                                                )
                                                Spacer(Modifier.height(4.dp))
                                            }
                                            Text(
                                                turn.answer.title,
                                                fontSize = 13.5.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            if (turn.answer.lines.isNotEmpty()) {
                                                Spacer(Modifier.height(4.dp))
                                                turn.answer.lines.forEach { line ->
                                                    Text(line, fontSize = 12.sp, lineHeight = 17.sp)
                                                }
                                            }
                                            turn.answer.note?.let { note ->
                                                Spacer(Modifier.height(6.dp))
                                                Text(
                                                    note,
                                                    fontSize = 10.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            turn.answer.action?.let { act ->
                                                Spacer(Modifier.height(8.dp))
                                                OutlinedButton(
                                                    onClick = {
                                                        when (act) {
                                                            "FREE_ROOM" -> startActivity(
                                                                Intent(
                                                                    this@AssistantActivity,
                                                                    com.shu.qusthelper.FreeRoomActivity::class.java
                                                                )
                                                            )
                                                            "ACADEMIC" -> startActivity(
                                                                Intent(
                                                                    this@AssistantActivity,
                                                                    AcademicActivity::class.java
                                                                )
                                                            )
                                                            "SCHEDULE" -> finish()
                                                        }
                                                    },
                                                    modifier = Modifier.fillMaxWidth()
                                                ) {
                                                    Text(turn.answer.actionLabel ?: "前往", fontSize = 12.sp)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 问过一次之后仍然能一键换个问题（不用敲字）
                        if (turns.isNotEmpty()) {
                            LazyRow(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                items(AssistantParser.EXAMPLES) { ex ->
                                    Surface(
                                        shape = RoundedCornerShape(20.dp),
                                        color = MaterialTheme.colorScheme.secondaryContainer
                                    ) {
                                        Text(
                                            ex,
                                            fontSize = 11.sp,
                                            modifier = Modifier
                                                .clickable { ask(ex) }
                                                .padding(horizontal = 12.dp, vertical = 7.dp)
                                        )
                                    }
                                }
                            }
                        }

                        HorizontalDivider()
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surface)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = input,
                                onValueChange = { input = it },
                                placeholder = { Text("问点什么…", fontSize = 12.5.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(6.dp))
                            IconButton(
                                onClick = { ask(input) },
                                enabled = input.isNotBlank()
                            ) {
                                Icon(
                                    Icons.Filled.Send, "发送",
                                    tint = if (input.isNotBlank()) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
