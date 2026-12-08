package com.shu.qusthelper.compose

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.shu.qusthelper.DemoMode
import java.time.Instant
import java.time.ZoneId

@OptIn(ExperimentalMaterial3Api::class)
class FriendAvailabilityActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("qust", Context.MODE_PRIVATE)
        val demo = DemoMode.isOn(this)
        val raw = ScheduleRepo.parseCourses(if (demo) DemoMode.kbJson() else prefs.getString("kb_json", null))
        val courses = CourseOverrides.apply(raw, CourseOverrides.load(prefs))
        val clipboard = getSystemService(ClipboardManager::class.java)
        val first = Instant.ofEpochMilli(ScheduleRepo.termStartMillis()).atZone(ZoneId.systemDefault()).toLocalDate()
        setContent {
            var week by rememberSaveable { mutableIntStateOf(ScheduleRepo.currentWeek()) }
            var pasted by rememberSaveable { mutableStateOf("") }
            var feedback by remember { mutableStateOf("") }
            var shared by remember { mutableStateOf<List<List<Int>>?>(null) }
            val date = first.plusWeeks(week - 1L)
            val mine = remember(week) { FriendAvailability.snapshot(courses, week, date) }
            QustTheme {
                Scaffold(topBar = { TopAppBar(title = { Text("好友空忙") }, navigationIcon = {
                    TextButton(onClick = { finish() }) { Text("返回") }
                }) }) { padding ->
                    Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("只分享所选一周的占用节次；不含姓名、课名、教师、地点或账号。仅在本地比对。")
                        if (demo) Text("演示数据 · 请勿当作实际空忙")
                        if (raw.isEmpty()) Text("没有可用课表，不能把无数据当成全天空闲。")
                        Row {
                            TextButton(enabled = week > 1, onClick = { week--; shared = null; feedback = "" }) { Text("上一周") }
                            TextButton(enabled = week < 18, onClick = { week++; shared = null; feedback = "" }) { Text("下一周") }
                        }
                        Text("第 $week 周 · $date 至 ${date.plusDays(6)} · 北京时间")
                        Text("请核对日期和双方作息。结果仅代表青科大课表上双方均未排课的小节。")
                        Row {
                            TextButton(enabled = raw.isNotEmpty(), onClick = {
                                clipboard.setPrimaryClip(ClipData.newPlainText("空忙码", mine.encode()))
                                feedback = "已复制本周空忙码"
                            }) { Text("复制空忙码") }
                            TextButton(enabled = raw.isNotEmpty(), onClick = {
                                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, mine.encode())
                                startActivity(Intent.createChooser(send, "主动分享空忙码"))
                            }) { Text("分享给好友") }
                        }
                        OutlinedTextField(pasted, { pasted = it.take(128); shared = null; feedback = "" },
                            label = { Text("粘贴好友空忙码") }, modifier = Modifier.fillMaxWidth(), maxLines = 3)
                        Row {
                            TextButton(onClick = {
                                pasted = clipboard.primaryClip?.getItemAt(0)?.text?.toString()?.take(128).orEmpty()
                                shared = null; feedback = ""
                            }) { Text("从剪贴板粘贴") }
                            Button(enabled = raw.isNotEmpty() && pasted.isNotBlank(), onClick = {
                                val theirs = FriendAvailability.decode(pasted)
                                shared = theirs?.let(mine::commonFree)
                                feedback = when {
                                    theirs == null -> "无法识别空忙码，请让好友重新复制"
                                    shared == null -> "好友分享的是 ${theirs.monday} 开始的一周，请切换到相同日期"
                                    else -> "共同空闲节次"
                                }
                            }) { Text("查看共同空档") }
                        }
                        if (feedback.isNotEmpty()) Text(feedback)
                        shared?.forEachIndexed { day, free ->
                            val slots = if (free.isEmpty()) "无" else free.joinToString("、")
                            Text("${date.plusDays(day.toLong())} · 空闲节次：$slots")
                        }
                    }
                }
            }
        }
    }
}
