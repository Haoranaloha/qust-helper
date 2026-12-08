package com.shu.qusthelper.compose

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.shu.qusthelper.NoticeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 通知公告：教务处「新闻动态」+ 学校官网「通知公告」聚合。
 * 支持只看重点（选课/考试/四六级…），点条目用浏览器打开原文。
 */
@OptIn(ExperimentalMaterial3Api::class)
class NoticeActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        setContent {
            QustTheme {
                var list by remember { mutableStateOf<List<NoticeSource.Notice>>(emptyList()) }
                var loading by remember { mutableStateOf(true) }
                var msg by remember { mutableStateOf<String?>(null) }
                var filter by remember { mutableStateOf(0) }   // 0全部 1教务处 2官网 3重点
                val scope = rememberCoroutineScope()

                // ── AI 摘要（可关闭、可降级、有缓存）──
                val prefs = remember { getSharedPreferences("qust", MODE_PRIVATE) }
                val aiOn = remember { com.shu.qusthelper.AiSummary.isOn(this) }
                var aiText by remember { mutableStateOf<String?>(null) }
                var aiSource by remember { mutableStateOf<String?>(null) }
                var aiNote by remember { mutableStateOf<String?>(null) }
                var aiBusy by remember { mutableStateOf(false) }

                suspend fun load() {
                    loading = true
                    msg = null
                    val data = withContext(Dispatchers.IO) { NoticeSource.fetchAll() }
                    list = data
                    loading = false
                    if (data.isEmpty()) msg = "没取到通知（学校网站可能改版了）"
                    if (data.isNotEmpty()) {
                        aiBusy = true
                        val r = withContext(Dispatchers.IO) {
                            com.shu.qusthelper.AiSummary.summarize(this@NoticeActivity, data, false)
                        }
                        aiText = r.text
                        aiSource = r.source
                        aiNote = r.error
                        aiBusy = false
                    }
                }

                LaunchedEffect(Unit) { load() }

                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = { Text("通知公告", fontWeight = FontWeight.Bold) },
                            navigationIcon = {
                                TextButton(onClick = { finish() }) { Text("返回") }
                            },
                            actions = {
                                TextButton(onClick = { scope.launch { load() } }) { Text("刷新") }
                            }
                        )
                    }
                ) { pad ->
                    Column(Modifier.padding(pad).fillMaxSize()) {
                        // ── AI 摘要卡：大模型 / 本地规则，一眼能看出走的哪条 ──
                        if (aiBusy || aiText != null) {
                            Card(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                                )
                            ) {
                                Column(Modifier.padding(12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            if (aiSource == com.shu.qusthelper.AiSummary.SRC_LLM)
                                                "AI 摘要 · 大模型"
                                            else "摘要 · 本地规则",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (aiBusy) {
                                            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                                        } else {
                                            Text(
                                                com.shu.qusthelper.AiSummary.cachedAt(this@NoticeActivity),
                                                fontSize = 10.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        aiText ?: "正在生成摘要…",
                                        fontSize = 11.5.sp,
                                        lineHeight = 17.sp
                                    )
                                    aiNote?.let {
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            it,
                                            fontSize = 10.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf("全部", "教务处", "学院", "官网", "重点").forEachIndexed { i, label ->
                                FilterChip(
                                    selected = filter == i,
                                    onClick = { filter = i },
                                    label = { Text(label, fontSize = 11.5.sp) }
                                )
                            }
                        }
                        val shown = when (filter) {
                            1 -> list.filter { it.source == "教务处" }
                            2 -> list.filter { it.source == "化工学院" }
                            3 -> list.filter { it.source == "学校官网" }
                            4 -> NoticeSource.hits(list)
                            else -> list
                        }
                        if (loading) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    CircularProgressIndicator()
                                    Spacer(Modifier.height(10.dp))
                                    Text("正在拉取通知…", fontSize = 13.sp)
                                }
                            }
                        } else if (shown.isEmpty()) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(msg ?: "这里没有条目", fontSize = 13.sp)
                            }
                        } else {
                            LazyColumn(
                                Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(shown) { n ->
                                    NoticeRow(n) {
                                        runCatching {
                                            startActivity(
                                                Intent(Intent.ACTION_VIEW, Uri.parse(n.url))
                                            )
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

    @Composable
    private fun NoticeRow(n: NoticeSource.Notice, onClick: () -> Unit) {
        val important = NoticeSource.hits(listOf(n)).isNotEmpty()
        Card(
            Modifier.fillMaxWidth().clickable(onClick = onClick),
            colors = CardDefaults.cardColors(
                containerColor = if (important) Color(0xFFFFF7E6) else MaterialTheme.colorScheme.surface
            )
        ) {
            Column(Modifier.padding(12.dp)) {
                Text(
                    n.title,
                    fontSize = 13.5.sp,
                    fontWeight = if (important) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .background(
                                when (n.source) {
                                    "教务处" -> Color(0xFFE3F2FD)
                                    "化工学院" -> Color(0xFFE8F5E9)
                                    else -> Color(0xFFEDE7F6)
                                },
                                RoundedCornerShape(4.dp)
                            )
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(n.source, fontSize = 10.5.sp, color = Color(0xFF37474F))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(n.date, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (important) {
                        Spacer(Modifier.width(8.dp))
                        Text("重点关注", fontSize = 10.5.sp, color = Color(0xFFB26A00))
                    }
                }
            }
        }
    }
}
