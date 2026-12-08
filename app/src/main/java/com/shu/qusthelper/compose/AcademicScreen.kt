package com.shu.qusthelper.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.clickable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun AcademicScreen(
    state: AcademicUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onDoneDismiss: () -> Unit = {}
) {
    var tab by remember { mutableStateOf(0) }
    var examDetail by remember { mutableStateOf<ExamItem?>(null) }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 6.dp, end = 10.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
            }
            Column(Modifier.weight(1f)) {
                Text("成绩与考试", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(
                    "数据来自教务系统",
                    fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onRefresh, enabled = !state.loading) {
                if (state.loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Icon(Icons.Filled.Refresh, "刷新")
            }
        }

        TabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("成绩 (${state.grades.size})") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("考试 (${state.exams.size})") })
        }

        state.message?.let {
            Text(
                it, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.error,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)
            )
        }

        when {
            !state.loaded && state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            !state.loaded -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("还没有成绩数据", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "点右上角刷新拉取",
                        fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            tab == 0 -> GradeList(state)
            else -> ExamList(state) { examDetail = it }
        }
    }

    state.doneMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = onDoneDismiss,
            title = { Text("更新完成", fontWeight = FontWeight.Bold) },
            text = { Text(msg, fontSize = 13.sp) },
            confirmButton = { TextButton(onClick = onDoneDismiss) { Text("好的") } }
        )
    }

    examDetail?.let { e ->
        ExamDetailDialog(e) { examDetail = null }
    }
}

@Composable
private fun GradeList(state: AcademicUiState) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember(ctx) { ctx.getSharedPreferences("qust", android.content.Context.MODE_PRIVATE) }
    val tagKey = PersonalCourseTags.PREF + if (com.shu.qusthelper.DemoMode.isOn(ctx)) "_demo" else ":${prefs.getString("user", "") }"
    var tags by remember(tagKey) { mutableStateOf(prefs.getStringSet(tagKey, emptySet()).orEmpty().toSet()) }
    var selected by remember { mutableStateOf<GradeItem?>(null) }
    selected?.let { grade ->
        val key = PersonalCourseTags.key(grade)
        AlertDialog(onDismissRequest = { selected = null }, title = { Text(grade.course) },
            text = { Text("个人标签只保存在本机，不改变教务成绩或课程性质。") },
            confirmButton = { TextButton(onClick = {
                tags = PersonalCourseTags.toggle(tags, key)
                prefs.edit().putStringSet(tagKey, tags).apply()
                selected = null
            }) { Text(if (key in tags) "取消水课标记" else "标为水课") } },
            dismissButton = { TextButton(onClick = { selected = null }) { Text("返回") } })
    }
    val s = state.summary
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 10.dp)) {
        item {
            Surface(
                Modifier.fillMaxWidth().padding(vertical = 8.dp),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Column(Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.width(96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                "%.2f".format(s.avgGpa), fontSize = 30.sp, fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                "平均绩点", fontSize = 10.5.sp,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Column(Modifier.weight(1f)) {
                            Row {
                                Metric("已修学分", "%.1f".format(s.passedCredit), Modifier.weight(1f))
                                Metric("加权均分", "%.1f".format(s.weightedAvg), Modifier.weight(1f))
                                Metric("课程数", s.courseCount.toString(), Modifier.weight(1f))
                                Metric(
                                    "不及格", s.failedCount.toString(), Modifier.weight(1f),
                                    warn = s.failedCount > 0
                                )
                            }
                            Spacer(Modifier.height(5.dp))
                            Text(
                                "绩点按 ${"%.1f".format(s.gradedCredit)} 学分加权 · 成绩单合计 ${"%.1f".format(s.totalCredit)} 学分",
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
                            )
                        }
                    }
                }
            }
        }
        item { AcademicInsightCard(state.grades) }
        item { GradeDistributionCard(state.grades) }
        item { GradeCategoryCard(state.grades, tags) }
        item { GpaTargetCard(state.summary) }
        val grouped = state.grades.groupBy { it.termLabel }
        grouped.forEach { (term, list) ->
            item(key = "h-$term") {
                Text(
                    "$term   ·   ${list.size} 门  ·  ${"%.1f".format(list.filter { it.passed }.sumOf { it.credit })} 学分" +
                        "  ·  学期绩点 ${"%.2f".format(AcademicParser.termGpa(list))}",
                    fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 4.dp)
                )
            }
            items(list, key = { it.termKey + it.course + it.score + it.credit }) { g ->
                GradeRow(g, PersonalCourseTags.key(g) in tags) { selected = g }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun GradeDistributionCard(grades: List<GradeItem>) {
    if (grades.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    val counts = remember(grades) { GradeDistribution.count(grades.map { it.numeric }) }
    Card(colors = CardDefaults.cardColors(containerColor = colors.surface)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("分数分布", fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text("按已加载成绩统计 · 等级制等非数值成绩单列", fontSize = 11.sp, color = colors.onSurfaceVariant)
            GradeDistribution.labels.zip(counts).forEach { (label, count) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.width(100.dp), fontSize = 12.sp)
                    LinearProgressIndicator(
                        progress = { count.toFloat() / grades.size },
                        modifier = Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(3.dp))
                    )
                    Text("$count 门", Modifier.width(44.dp), fontSize = 12.sp, textAlign = TextAlign.End)
                }
            }
        }
    }
}

@Composable
private fun GradeCategoryCard(grades: List<GradeItem>, tags: Set<String>) {
    if (grades.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    val counts = remember(grades) { GradeCategoryMix.count(grades.map { it.category }) }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
            TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "课程性质占比 ▴" else "课程性质占比 ▾") }
            if (expanded) {
                Column(Modifier.padding(start = 6.dp, end = 6.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("按教务标注，以成绩记录数为分母。", fontSize = 11.sp)
                    val tagged = grades.count { PersonalCourseTags.key(it) in tags }
                    Text("个人标记「水课」：$tagged 门 · ${"%.1f".format(tagged * 100.0 / grades.size)}%（点课程可标记）", fontSize = 12.sp)
                    for ((category, count) in counts) {
                        Row(Modifier.fillMaxWidth()) {
                            Text(category, Modifier.weight(1f), fontSize = 12.sp)
                            Text("$count 门 · ${"%.1f".format(count * 100.0 / grades.size)}%", fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Metric(label: String, value: String, modifier: Modifier = Modifier, warn: Boolean = false) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value, fontSize = 19.sp, fontWeight = FontWeight.Bold,
            color = if (warn) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.onPrimaryContainer
        )
        Text(
            label, fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f)
        )
    }
}

@Composable
private fun GradeRow(g: GradeItem, tagged: Boolean, onClick: () -> Unit) {
    val pass = g.passed
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                if (tagged) g.course + " · 水课" else g.course, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Text(
                "${"%.1f".format(g.credit)} 学分" +
                    if (g.category.isNotEmpty()) " · ${g.category}" else "",
                fontSize = 10.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                g.score.ifEmpty { "—" },
                fontSize = 18.sp, fontWeight = FontWeight.Bold,
                color = if (pass) Color(0xFF1B7F3B) else MaterialTheme.colorScheme.error
            )
            Text(
                if (g.gpa != null) "总评 · 绩点 ${"%.2f".format(g.gpa)}" else "总评",
                fontSize = 9.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ExamList(state: AcademicUiState, onClick: (ExamItem) -> Unit) {
    if (state.exams.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("没有查到考试安排", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text(
                    "一般是期末前一两周才发布；\n发布后点刷新就能看到时间和考场。",
                    fontSize = 12.5.sp, textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 10.dp)) {
        item { CountdownHeader(state.exams) }
        if (state.examTermLabel.isNotEmpty()) {
            item {
                Text(
                    "第 ${state.examTermLabel} 学期",
                    fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, top = 10.dp, bottom = 4.dp)
                )
            }
        }
        items(state.exams, key = { it.course + it.time + it.place }) { e ->
            Surface(
                Modifier.fillMaxWidth().padding(vertical = 3.dp)
                    .clickable { onClick(e) },
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text(e.course, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 2,
                        overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(3.dp))
                    val dd = Countdown.examDate(e.time)?.let { Countdown.daysUntil(it) }
                    Text(
                        "🕐 ${e.time}" + when {
                            dd == null -> ""
                            dd == 0 -> "　·　今天！"
                            dd > 0 -> "　·　还有 $dd 天"
                            else -> "　·　已结束"
                        },
                        fontSize = 12.sp
                    )
                    Text(
                        "📍 ${e.place}" + if (e.campus.isNotEmpty()) "（${e.campus}）" else "",
                        fontSize = 12.sp
                    )
                    if (e.seat.isNotEmpty()) Text("💺 座位 ${e.seat}", fontSize = 12.sp)
                    if (e.teacher.isNotEmpty() || e.type.isNotEmpty()) {
                        Text(
                            listOf(e.type, e.teacher).filter { it.isNotEmpty() }.joinToString(" · "),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

/** 考试详情：整段可复制（发同学/存备忘录） */
@Composable
private fun ExamDetailDialog(exam: ExamItem, onDismiss: () -> Unit) {
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    val text = remember(exam) { AcademicParser.examShareText(exam) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(exam.course, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("🕐 ${exam.time}", fontSize = 13.sp)
                Text(
                    "📍 ${exam.place}" + if (exam.campus.isNotEmpty()) "（${exam.campus}）" else "",
                    fontSize = 13.sp
                )
                if (exam.seat.isNotEmpty()) Text("💺 座位 ${exam.seat}", fontSize = 13.sp)
                if (exam.type.isNotEmpty()) Text("📝 形式 ${exam.type}", fontSize = 13.sp)
                if (exam.teacher.isNotEmpty()) Text("👨‍🏫 教师 ${exam.teacher}", fontSize = 13.sp)
                if (copied) {
                    Text("✅ 已复制到剪贴板", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                clipboard.setText(androidx.compose.ui.text.AnnotatedString(text))
                copied = true
            }) { Text(if (copied) "再复制一次" else "复制全部") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}


/** 成绩页：目标绩点 → 还需要多少 */
@Composable
private fun GpaTargetCard(s: CreditSummary) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("qust", android.content.Context.MODE_PRIVATE) }
    var target by remember { mutableStateOf(prefs.getFloat("gpa_target", 3.6f)) }
    var remainText by remember {
        mutableStateOf(
            (prefs.getFloat("gpa_remain_credit", 0f)).let { if (it > 0f) "%.0f".format(it) else "" }
        )
    }
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(Modifier.padding(12.dp)) {
            Text("🎯 绩点目标", fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = "%.2f".format(target),
                    onValueChange = {
                        it.toFloatOrNull()?.let { v -> if (v in 0f..5f) { target = v; prefs.edit().putFloat("gpa_target", v).apply() } }
                    },
                    label = { Text("目标", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                OutlinedTextField(
                    value = remainText,
                    onValueChange = {
                        remainText = it.filter { c -> c.isDigit() || c == '.' }
                        remainText.toFloatOrNull()?.let { v -> prefs.edit().putFloat("gpa_remain_credit", v).apply() }
                    },
                    label = { Text("剩余学分", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(8.dp))
            val graded = s.gradedCredit
            val remain = remainText.toFloatOrNull() ?: 0f
            val totalPoints = s.avgGpa * graded
            val text = when {
                graded <= 0.0 -> "还没有绩点数据"
                remain <= 0f -> {
                    val diff = target - s.avgGpa
                    if (diff <= 0) "当前平均绩点 %.2f，已经达到目标 %.2f".format(s.avgGpa, target)
                    else "当前 %.2f，离目标 %.2f 还差 %.2f（填上剩余学分可算需要考多少）".format(s.avgGpa, target, diff)
                }
                else -> {
                    val need = (target * (graded + remain) - totalPoints) / remain
                    when {
                        need <= 0 -> "目标已锁定：剩余 %1$.0f 学分只要不挂科就够".format(remain)
                        need > 5.0 -> "要达到 %.2f，剩余 %.0f 学分需要平均绩点 %.2f —— 超过 5.0，不可能了".format(target, remain, need)
                        else -> "剩余 %.0f 学分需要平均绩点 %.2f 才能到 %.2f".format(remain, need, target)
                    }
                }
            }
            Text(text, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** 考试页顶部：最近一场考试 + 自定义倒计时（四六级/考研） */
@Composable
private fun CountdownHeader(exams: List<ExamItem>) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("qust", android.content.Context.MODE_PRIVATE) }
    var events by remember { mutableStateOf(Countdown.load(prefs)) }
    var editing by remember { mutableStateOf(false) }
    val nearest = Countdown.nearestExam(exams)

    Card(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
        Column(Modifier.padding(12.dp)) {
            if (nearest != null) {
                Text(
                    "⏳ 最近一场：${nearest.first.course}　${if (nearest.second == 0) "今天" else "还有 ${nearest.second} 天"}",
                    fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Spacer(Modifier.height(6.dp))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                events.forEach { e ->
                    val d = Countdown.daysUntil(e.date)
                    Column(Modifier.weight(1f)) {
                        Text(e.name, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        Text(
                            when {
                                d == null -> "—"
                                d > 0 -> "$d 天"
                                d == 0 -> "今天"
                                else -> "已过"
                            },
                            fontSize = 18.sp, fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
                TextButton(onClick = { editing = true }) { Text("改日期", fontSize = 11.5.sp) }
            }
        }
    }

    if (editing) {
        var draft by remember { mutableStateOf(events) }
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text("倒计时日期", fontSize = 15.sp) },
            text = {
                Column {
                    draft.forEachIndexed { i, e ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(e.name, fontSize = 12.sp, modifier = Modifier.width(64.dp))
                            OutlinedTextField(
                                value = draft[i].date,
                                onValueChange = { v ->
                                    val list = draft.toMutableList()
                                    list[i] = e.copy(date = v)
                                    draft = list
                                },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                placeholder = { Text("2026-12-19", fontSize = 11.sp) }
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    Countdown.save(prefs, draft)
                    events = Countdown.load(prefs)
                    editing = false
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("取消") } }
        )
    }
}
