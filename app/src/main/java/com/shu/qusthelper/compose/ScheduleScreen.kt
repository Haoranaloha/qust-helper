package com.shu.qusthelper.compose

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.EventSeat
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.Calendar

/** 课表页状态 */
data class ScheduleUiState(
    val week: Int = 1,
    val courses: List<Course> = emptyList(),
    val loading: Boolean = false,
    val message: String? = null,
    val progress: String? = null,
    val hasData: Boolean = false,
    val doneMessage: String? = null
)

private const val MAX_WEEK = 18
private val dayNames = listOf("一", "二", "三", "四", "五", "六", "日")
private val sectionLabels = listOf("1-2", "3-4", "5-6", "7-8", "9-10")

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ScheduleScreen(
    state: ScheduleUiState,
    today: String,
    onWeekChange: (Int) -> Unit,
    onRefresh: () -> Unit,
    onFreeRoom: () -> Unit,
    onOpenAcademic: () -> Unit = {},
    onOpenCalendar: () -> Unit = {},
    archives: List<ArchivedTerm> = emptyList(),
    onExportIcs: () -> Unit = {},
    onLoadArchive: (String) -> List<Course> = { emptyList() },
    reminderEnabled: Boolean = false,
    reminderLead: Int = 10,
    onToggleReminder: (Boolean) -> Unit = {},
    onLeadChange: (Int) -> Unit = {},
    onAddManual: (String, String, String, Int, Int, Int, Int) -> Boolean = { _, _, _, _, _, _, _ -> false },
    onCancelCourse: (Course, Int) -> Unit = { _, _ -> },
    onUndoCancel: (Course, Int) -> Unit = { _, _ -> },
    onRemoveManual: (Course, Int) -> Unit = { _, _ -> },
    isCanceled: (Course, Int) -> Boolean = { _, _ -> false },
    onDoneDismiss: () -> Unit = {},
    onTestReminder: () -> Unit = {},
    onWebLogin: () -> Unit = {},
    onPortalLogin: () -> Unit = {},
    onNotice: () -> Unit = {},
    onTodo: () -> Unit = {},
    onPickup: () -> Unit = {},
    onSeat: () -> Unit = {},
    onSettings: () -> Unit = {},
    onRoomOccupancy: () -> Unit = {},
    onAssistant: () -> Unit = {},
    pendingAction: String? = null,
    onPendingHandled: () -> Unit = {}
) {
    var detail by remember { mutableStateOf<Course?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var archiveSignal by remember { mutableStateOf(0) }

    // 考试安排：从「成绩 / 考试」页缓存的那份 JSON 里换算成第几周周几第几大节，直接画进课表
    val appCtx = androidx.compose.ui.platform.LocalContext.current
    val examBlocks = remember(state.courses) {
        runCatching {
            val p = appCtx.getSharedPreferences("qust", android.content.Context.MODE_PRIVATE)
            val raw = if (com.shu.qusthelper.DemoMode.isOn(appCtx))
                com.shu.qusthelper.DemoMode.examsJson()
            else p.getString("exams_json", null)
            ExamSchedule.blocks(AcademicParser.parseExams(raw))
        }.getOrDefault(emptyList())
    }
    var examDetail by remember { mutableStateOf<ExamBlock?>(null) }

    // 设置页里点的「补课 / 历史课表 / 导出 ics」：回到课表页后在这里执行
    LaunchedEffect(pendingAction) {
        when (pendingAction) {
            "add_manual" -> showAdd = true
            "archives" -> archiveSignal++
            "export_ics" -> onExportIcs()
        }
        if (pendingAction != null) onPendingHandled()
    }

    val pagerState = rememberPagerState(
        initialPage = (state.week - 1).coerceIn(0, MAX_WEEK - 1),
        pageCount = { MAX_WEEK }
    )

    // displayWeek 驱动周次条高亮：手指滑过一半就跟着变，不等松手
    var displayWeek by remember { mutableStateOf(state.week) }
    var programmatic by remember { mutableStateOf(false) }

    LaunchedEffect(state.week) {
        displayWeek = state.week
        val target = (state.week - 1).coerceIn(0, MAX_WEEK - 1)
        if (pagerState.currentPage != target) {
            programmatic = true
            try {
                pagerState.animateScrollToPage(target)
            } finally {
                programmatic = false
            }
        }
    }
    LaunchedEffect(pagerState.currentPage) {
        if (programmatic) return@LaunchedEffect
        val w = pagerState.currentPage + 1
        if (w != displayWeek) displayWeek = w
    }
    LaunchedEffect(pagerState.settledPage) {
        val w = pagerState.settledPage + 1
        if (w != state.week) onWeekChange(w)
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        HeaderBar(
            today = today,
            loading = state.loading,
            reminderEnabled = reminderEnabled,
            reminderLead = reminderLead,
            onRefresh = onRefresh,
            onFreeRoom = onFreeRoom,
            onOpenAcademic = onOpenAcademic,
            onOpenCalendar = onOpenCalendar,
            archives = archives,
            onExportIcs = onExportIcs,
            onLoadArchive = onLoadArchive,
            onTestReminder = onTestReminder,
            onWebLogin = onWebLogin,
            onPortalLogin = onPortalLogin,
            onNotice = onNotice,
            onTodo = onTodo,
            onPickup = onPickup,
            onSeat = onSeat,
            onSettings = onSettings,
            onRoomOccupancy = onRoomOccupancy,
            onAssistant = onAssistant,
            onToggleReminder = onToggleReminder,
            onLeadChange = onLeadChange,
            onAddManual = { showAdd = true },
            archiveSignal = archiveSignal
        )
        if (state.hasData) {
            TodaySummary(state.courses, state.loading, state.progress)
            WeekBar(displayWeek, onWeekChange)
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.weight(1f)
            ) { page ->
                WeekGrid(page + 1, state.courses, examBlocks,
                    onCourseClick = { course -> detail = course },
                    onExamClick = { block -> examDetail = block })
            }
        } else {
            Box(Modifier.weight(1f)) { EmptyHint(state.message) }
        }
        state.message?.let {
            if (state.hasData && !state.loading) {
                Text(
                    it,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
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

    detail?.let { c ->
        CourseDetailDialog(
            course = c,
            week = state.week,
            canceled = isCanceled(c, state.week),
            onDismiss = { detail = null },
            onCancel = { onCancelCourse(c, state.week); detail = null },
            onUndo = { onUndoCancel(c, state.week); detail = null },
            onRemove = { onRemoveManual(c, state.week); detail = null }
        )
    }

    examDetail?.let { b ->
        AlertDialog(
            onDismissRequest = { examDetail = null },
            title = { Text("${b.exam.course} · 考试", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("🕐 ${b.timeText} · 第${b.week}周 周${dayNames[(b.day - 1).coerceIn(0, 6)]}", fontSize = 13.sp)
                    Text(
                        "📍 考场：${b.exam.place.ifBlank { "待定" }}" +
                            if (b.exam.campus.isNotBlank()) "（${b.exam.campus}）" else "",
                        fontSize = 13.sp
                    )
                    if (b.exam.seat.isNotBlank()) Text("💺 座位：${b.exam.seat}", fontSize = 13.sp)
                    if (b.exam.teacher.isNotBlank()) Text("👨‍🏫 老师：${b.exam.teacher}", fontSize = 13.sp)
                    if (b.exam.type.isNotBlank()) Text("📝 形式：${b.exam.type}", fontSize = 13.sp)
                    Text(
                        "考试安排来自教务，换考场以教务处通知为准。",
                        fontSize = 10.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = { TextButton(onClick = { examDetail = null }) { Text("知道了") } }
        )
    }

    if (showAdd) {
        AddCourseDialog(
            defaultWeek = displayWeek,
            onDismiss = { showAdd = false },
            onConfirm = { name, room, teacher, week, day, from, to ->
                val ok = onAddManual(name, room, teacher, week, day, from, to)
                if (ok) showAdd = false
                ok
            }
        )
    }
}

@Composable
private fun HeaderBar(
    today: String,
    loading: Boolean,
    reminderEnabled: Boolean,
    reminderLead: Int,
    onRefresh: () -> Unit,
    onFreeRoom: () -> Unit,
    onOpenAcademic: () -> Unit,
    onOpenCalendar: () -> Unit,
    archives: List<ArchivedTerm>,
    onExportIcs: () -> Unit,
    onLoadArchive: (String) -> List<Course>,
    onTestReminder: () -> Unit,
    onWebLogin: () -> Unit,
    onPortalLogin: () -> Unit,
    onNotice: () -> Unit,
    onTodo: () -> Unit,
    onPickup: () -> Unit = {},
    onSeat: () -> Unit = {},
    onSettings: () -> Unit,
    onRoomOccupancy: () -> Unit,
    onAssistant: () -> Unit = {},
    onToggleReminder: (Boolean) -> Unit,
    onLeadChange: (Int) -> Unit,
    onAddManual: () -> Unit,
    archiveSignal: Int = 0
) {
    var showArchives by remember { mutableStateOf(false) }
    LaunchedEffect(archiveSignal) {
        if (archiveSignal > 0) showArchives = true
    }
    var viewingTerm by remember { mutableStateOf<String?>(null) }
    var viewedCourses by remember { mutableStateOf<List<Course>>(emptyList()) }

    if (showArchives) {
        ArchiveDialog(
            archives = archives,
            onDismiss = { showArchives = false },
            onPick = { label ->
                viewedCourses = onLoadArchive(label)
                viewingTerm = label
                showArchives = false
            }
        )
    }
    if (viewingTerm != null) {
        AlertDialog(
            onDismissRequest = { viewingTerm = null },
            title = { Text("${viewingTerm} 课表", fontWeight = FontWeight.Bold) },
            text = {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(viewedCourses.size) { i ->
                        val c = viewedCourses[i]
                        Text(
                            "${dayNames[(c.day - 1).coerceIn(0, 6)]} 第${c.fromJc}-${c.toJc}节 · ${c.name}",
                            fontSize = 12.5.sp, modifier = Modifier.padding(vertical = 3.dp)
                        )
                        Text(
                            "    ${c.room} · ${c.weeksText}",
                            fontSize = 10.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 3.dp)
                        )
                    }
                    if (viewedCourses.isEmpty()) {
                        item { Text("这个学期没有存到课表", fontSize = 12.5.sp) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { viewingTerm = null }) { Text("关闭") } }
        )
    }

    var menu by remember { mutableStateOf(false) }

    Row(
        Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp, top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(today, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            val demoOn = com.shu.qusthelper.DemoMode.isOn(androidx.compose.ui.platform.LocalContext.current)
            Text(
                (if (reminderEnabled) "作息 8:00-19:40 · 每节45分钟 · 提醒开(${reminderLead}分)"
                 else "作息 8:00-19:40 · 每节 45 分钟") + if (demoOn) "　·　演示数据" else "",
                fontSize = 10.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
        FilledTonalButton(
            onClick = onFreeRoom,
            contentPadding = PaddingValues(horizontal = 10.dp),
            modifier = Modifier.height(34.dp)
        ) {
            Icon(Icons.Outlined.MeetingRoom, null, Modifier.size(16.dp))
            Spacer(Modifier.width(3.dp))
            Text("空教室", fontSize = 12.sp)
        }
        IconButton(onClick = onRefresh, enabled = !loading, modifier = Modifier.size(38.dp)) {
            if (loading) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            else Icon(Icons.Filled.Refresh, "刷新", Modifier.size(20.dp))
        }
        Box {
            val popupGap = with(androidx.compose.ui.platform.LocalDensity.current) { 6.dp.roundToPx() }
            IconButton(onClick = { menu = true }, modifier = Modifier.size(38.dp)) {
                Icon(Icons.Filled.MoreVert, "更多", Modifier.size(20.dp))
            }
            if (menu) androidx.compose.ui.window.Popup(
                alignment = Alignment.TopEnd,
                offset = androidx.compose.ui.unit.IntOffset(0, popupGap),
                onDismissRequest = { menu = false },
                properties = androidx.compose.ui.window.PopupProperties(focusable = true)
            ) {
              Surface(
                modifier = Modifier.width(224.dp),
                shape = RoundedCornerShape(18.dp),
                tonalElevation = 3.dp,
                shadowElevation = 14.dp,
                color = MaterialTheme.colorScheme.surface
              ) {
                Column(Modifier.padding(vertical = 4.dp)) {
                // 小标题
                Text(
                    "小勤爱学习",
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 18.dp, top = 10.dp, bottom = 2.dp)
                )
                MenuRow(Icons.Filled.AutoAwesome, "小勤助手", Color(0xFF00897B)) {
                    menu = false; onAssistant()
                }
                MenuRow(Icons.Filled.Assessment, "成绩 / 考试", MaterialTheme.colorScheme.primary) {
                    menu = false; onOpenAcademic()
                }
                MenuRow(Icons.Filled.DateRange, "校历", Color(0xFF2E7D32)) {
                    menu = false; onOpenCalendar()
                }
                MenuRow(Icons.Filled.CheckCircle, "待办 / 日程", Color(0xFFEF6C00)) {
                    menu = false; onTodo()
                }
                MenuRow(Icons.Filled.LocalShipping, "淘宝身份码", Color(0xFF00838F)) {
                    menu = false; onPickup()
                }
                MenuRow(Icons.Filled.EventSeat, "座位预约", Color(0xFF3949AB)) {
                    menu = false; onSeat()
                }
                MenuRow(Icons.Filled.Public, "官网 / 通知", Color(0xFF6A1B9A)) {
                    menu = false; onNotice()
                }
                HorizontalDivider(Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
                MenuRow(Icons.Filled.Settings, "设置", MaterialTheme.colorScheme.onSurfaceVariant) {
                    menu = false; onSettings()
                }
                Spacer(Modifier.height(4.dp))
                }
              }
            }
        }
    }
}

/** 周次条：一屏正好 5 格，当前周居中，边缘永远是完整格子 */
@Composable
private fun WeekBar(week: Int, onWeekChange: (Int) -> Unit) {
    // 只在进入界面时把当前周居中一次；之后不再强制居中，
    // 除非当前周真滑出可视区才挪一格（否则每翻一页重排一次，就会一闪一闪）。
    val initialFirst = remember { (week - 1 - 2).coerceIn(0, MAX_WEEK - 5) }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialFirst)

    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        val gap = 4.dp
        val chipW = (maxWidth - gap * 4) / 5
        LaunchedEffect(week) {
            if (listState.isScrollInProgress) return@LaunchedEffect   // 用户正在拖周次条，别抢
            val items = listState.layoutInfo.visibleItemsInfo
            if (items.isEmpty()) return@LaunchedEffect
            val idx = week - 1
            val first = items.first().index
            val last = items.last().index
            when {
                idx < first -> listState.scrollToItem(idx.coerceIn(0, MAX_WEEK - 5))
                idx > last -> listState.scrollToItem((idx - 4).coerceIn(0, MAX_WEEK - 5))
            }
        }
        Surface(
            modifier = Modifier.fillMaxWidth().height(36.dp),
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp
        ) {
            LazyRow(state = listState, verticalAlignment = Alignment.CenterVertically) {
                items(MAX_WEEK) { idx ->
                    val w = idx + 1
                    val selected = w == week
                    val isTodayWeek = w == ScheduleRepo.currentWeek()
                    Box(
                        Modifier
                            .width(chipW)
                            .height(28.dp)
                            .padding(horizontal = 2.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                when {
                                    selected -> MaterialTheme.colorScheme.primary
                                    isTodayWeek -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                    else -> Color.Transparent
                                }
                            )
                            .clickable { if (w != week) onWeekChange(w) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "第${w}周",
                            fontSize = 11.sp,
                            maxLines = 1,
                            softWrap = false,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (idx != MAX_WEEK - 1) Spacer(Modifier.width(gap))
                }
            }
        }
    }
}

/**
 * 今日概览（一行版）：今天几节 · 还剩几节 | 正在上 / 下一节 + 倒计时。
 * 注意：永远按"真·本周"算，翻到别的周也照样显示今天的信息（用户要求）。
 * 每 20 秒自己刷新。
 */
@Composable
private fun TodaySummary(courses: List<Course>, loading: Boolean = false, progress: String? = null) {
    var nowMillis by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            nowMillis = System.currentTimeMillis()
            delay(20_000)
        }
    }

    val cal = remember(nowMillis) { Calendar.getInstance().apply { timeInMillis = nowMillis } }
    val week = remember(nowMillis) { ScheduleRepo.currentWeek() }
    val dayIdx = ScheduleRepo.todayIndex()
    val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
    val day = dayIdx + 1
    var showInsight by remember { mutableStateOf(false) }
    val todayCourses = remember(courses, week, day) { ScheduleRepo.coursesOn(courses, week, day) }
    if (showInsight) {
        val insight = remember(todayCourses) { ScheduleInsight.of(todayCourses) }
        val term = remember(courses) { TermScheduleInsight.of(courses) }
        val ctx = androidx.compose.ui.platform.LocalContext.current
        val prefs = remember { ctx.getSharedPreferences("qust", android.content.Context.MODE_PRIVATE) }
        var tuition by remember { mutableStateOf(prefs.getString("insight_tuition", "").orEmpty()) }
        var examWeek by remember { mutableStateOf(prefs.getString("insight_exam_week", "").orEmpty()) }
        val examDate = TodoDueNotice.date(examWeek)
        val days = examDate?.let { java.time.temporal.ChronoUnit.DAYS.between(java.time.LocalDate.now(FriendAvailability.ZONE), it) }
        AlertDialog(
            onDismissRequest = { showInsight = false },
            title = { Text("今日课表洞察") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("排课 ${insight.periods} 小节 · 跨大节连堂 ${insight.longClasses} 门")
                    Text(if (insight.gaps.isEmpty()) "没有课间空档" else "课间空档 ${insight.gaps.size} 段：${insight.gaps.joinToString("、")} 分钟")
                    Text("只统计两门课之间至少 20 分钟的间隔，重叠课程不重复计入。", fontSize = 11.sp)
                    HorizontalDivider()
                    Text("本学期课表 · 第 1–18 周")
                    Text("${term.classDays} 天有课 · ${term.periods} 小节；第 1 节有课 ${term.earlyDays} 天，第 9–10 节有课 ${term.eveningDays} 天。", fontSize = 12.sp)
                    OutlinedTextField(tuition, { tuition = it.take(11) }, label = { Text("手填本学期学费（元）") }, singleLine = true)
                    val estimate = term.estimate(tuition)
                    Text(estimate?.let { "估算 ¥$it / 小节" } ?: "填写有效金额且有课表后可估算", fontSize = 12.sp)
                    Text("公式：手填本学期学费 ÷ 去重后的排课小节；不是学校收费明细。", fontSize = 11.sp)
                    OutlinedTextField(examWeek, { examWeek = it.take(10) }, label = { Text("考试周起始 YYYY-MM-DD") }, singleLine = true,
                        isError = examWeek.isNotBlank() && examDate == null)
                    Text(when {
                        days == null -> "请按教务处校历手填；不自动猜测日期。"
                        days > 0 -> "距考试周开始 $days 天 · 手填日期"
                        days == 0L -> "考试周今天开始 · 手填日期"
                        else -> "考试周已开始 · 手填日期"
                    }, fontSize = 12.sp)
                }
            },
            confirmButton = { TextButton(enabled = (examWeek.isBlank() || examDate != null) &&
                (tuition.isBlank() || Regex("[0-9]{1,8}(\\.[0-9]{1,2})?").matches(tuition.trim())), onClick = {
                prefs.edit().putString("insight_tuition", tuition.trim()).putString("insight_exam_week", examWeek).apply()
                showInsight = false
            }) { Text("保存") } },
            dismissButton = { TextButton(onClick = { showInsight = false }) { Text("关闭") } }
        )
    }

    val total = if (dayIdx >= 0) ScheduleRepo.coursesOn(courses, week, day).size else 0
    val remain = if (dayIdx >= 0) ScheduleRepo.remainingToday(courses, week, day, nowMin) else 0
    val next = if (dayIdx >= 0) ScheduleRepo.nextUpcoming(courses, week, day, nowMin) else null

    val left = when {
        loading -> progress ?: "更新中…"
        total == 0 -> "今天没课"
        else -> "今天 $total 节 · 剩 $remain"
    }
    val right = when {
        next == null -> if (total == 0) "☕" else "今天的课上完了 🎉"
        next.ongoing -> "正在上 ${next.course.name} · 还剩 ${next.minutes} 分"
        else -> "下节 ${ReminderClock(next.startMin)} ${next.course.name}" +
            (if (next.course.room.isNotEmpty()) "@${next.course.room}" else "") +
            " · 还有 ${next.minutes} 分"
    }

    Surface(
        onClick = { showInsight = true },
        enabled = !loading,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp),
        shape = RoundedCornerShape(9.dp),
        color = MaterialTheme.colorScheme.primaryContainer
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (loading) {
                CircularProgressIndicator(
                    Modifier.size(11.dp), strokeWidth = 1.5.dp,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Spacer(Modifier.width(5.dp))
            }
            Text(
                left,
                fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Text(
                "   ·   ",
                fontSize = 11.sp, softWrap = false,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.5f)
            )
            Text(
                if (loading) "" else right,
                fontSize = 11.sp, maxLines = 1, softWrap = false,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.9f)
            )
        }
    }
}

private fun ReminderClock(m: Int) = "%d:%02d".format(m / 60, m % 60)

@Composable
private fun WeekGrid(
    week: Int,
    courses: List<Course>,
    exams: List<ExamBlock> = emptyList(),
    onCourseClick: (Course) -> Unit,
    onExamClick: (ExamBlock) -> Unit = {}
) {
    val weekCourses = remember(week, courses) { courses.filter { it.weeks.contains(week) } }
    val weekExams = remember(week, exams) { exams.filter { it.week == week } }
    val todayIdx = ScheduleRepo.todayIndex()
    val isCurrentWeek = week == ScheduleRepo.currentWeek()

    Column(Modifier.fillMaxSize().padding(start = 4.dp, end = 6.dp, bottom = 4.dp)) {
        // 表头：星期 + 日期（高亮圈只包住星期字，日期永远在圈外，不会被盖住）
        Row(Modifier.fillMaxWidth().height(46.dp)) {
            Spacer(Modifier.width(38.dp))
            dayNames.forEachIndexed { i, ch ->
                val highlight = isCurrentWeek && i == todayIdx
                Column(
                    Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    // 圈和字分成两层、都按整格宽度居中，保证圈正好套在字上不偏
                    Box(
                        Modifier.fillMaxWidth().height(22.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (highlight) {
                            Box(
                                Modifier
                                    .size(21.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                        }
                        Text(
                            ch, fontSize = 12.sp, maxLines = 1, softWrap = false,
                            textAlign = TextAlign.Center,
                            fontWeight = if (highlight) FontWeight.Bold else FontWeight.Normal,
                            color = if (highlight) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        ScheduleRepo.dateOf(week, i), fontSize = 9.5.sp, maxLines = 1, softWrap = false,
                        fontWeight = if (highlight) FontWeight.Bold else FontWeight.Normal,
                        color = if (highlight) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                    )
                }
            }
        }

        // ── 网格：绝对定位。连上四节的课画成「一整块大卡片」（跨两个大节），不再拆成两截 ──
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val labelW = 38.dp
            val rowH = maxHeight / 5
            val cellW = (maxWidth - labelW) / 7

            // ① 7×5 空格子
            for (section in 0..4) {
                for (day in 1..7) {
                    Box(
                        Modifier
                            .offset(x = labelW + cellW * (day - 1), y = rowH * section)
                            .size(cellW, rowH)
                            .padding(1.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.surface)
                    )
                }
            }

            // ② 左侧节次 + 起止时间
            sectionLabels.forEachIndexed { section, label ->
                Column(
                    Modifier.offset(x = 0.dp, y = rowH * section).size(labelW, rowH),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        label, fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, softWrap = false,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        ScheduleRepo.timeTable[section * 2].second, fontSize = 9.5.sp,
                        maxLines = 1, softWrap = false,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                    )
                    Box(
                        Modifier.padding(vertical = 1.5.dp).width(1.5.dp).height(6.dp)
                            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f))
                    )
                    Text(
                        ScheduleRepo.timeTable[section * 2 + 1].third, fontSize = 9.5.sp,
                        maxLines = 1, softWrap = false,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                    )
                }
            }

            // ③ 课程卡片
            for (day in 1..7) {
                val items = weekCourses.filter { it.day == day }
                if (items.isEmpty()) continue
                val spans = items.filter { it.multiSection }
                val singles = items.filter { !it.multiSection }
                val covered = (0..4).map { s -> spans.any { it.coversSection(s) } }
                // 只有「连堂课和别的课撞在同一格」时才分左右，平时一律占满整格宽
                val spanW = if (singles.any { covered[it.section] }) cellW * 0.55f else cellW
                val colX = labelW + cellW * (day - 1)

                spans.forEach { c ->
                    CourseCard(
                        c, false,
                        Modifier
                            .offset(x = colX, y = rowH * c.section)
                            .size(spanW, rowH * c.sectionSpan)
                    ) { onCourseClick(c) }
                }
                for (s in 0..4) {
                    val cell = singles.filter { it.section == s }
                    if (cell.isEmpty()) continue
                    val x0 = if (covered[s]) spanW else 0.dp
                    val each = rowH / cell.size
                    cell.forEachIndexed { i, c ->
                        CourseCard(
                            c, cell.size > 1,
                            Modifier
                                .offset(x = colX + x0, y = rowH * s + each * i)
                                .size(cellW - x0, each)
                        ) { onCourseClick(c) }
                    }
                }
            }

            // ④ 考试：画在课程之上（考试优先），用红色边框和「考试」标签区分，点了看考场和座位号
            weekExams.forEach { e ->
                ExamCard(
                    e,
                    Modifier
                        .offset(x = labelW + cellW * (e.day - 1), y = rowH * e.section)
                        .size(cellW, rowH)
                ) { onExamClick(e) }
            }
        }
    }
}

/** 课表里的考试块：红框浅底，写「考试 + 课名 + 时间」 */
@Composable
private fun ExamCard(block: ExamBlock, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val accent = Color(0xFFC62828)
    Column(
        modifier
            .fillMaxWidth()
            .padding(0.5.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0xFFFFEBEE))
            .border(1.dp, accent, RoundedCornerShape(6.dp))
            .pointerInput(block.exam.course, block.week, block.day, block.section) {
                detectTapGestures(onTap = { onClick() }, onLongPress = { onClick() })
            }
            .padding(horizontal = 1.5.dp, vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterVertically)
    ) {
        Text(
            "考试", fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = accent,
            maxLines = 1, softWrap = false
        )
        Text(
            block.exam.course,
            fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1E293B),
            textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
            lineHeight = 12.sp
        )
        Text(
            block.exam.place.ifBlank { "待定" },
            fontSize = 9.5.sp, color = Color(0xFF37474F), maxLines = 1,
            softWrap = false, overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun CourseCard(
    course: Course,
    dense: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val bg = Color(ScheduleRepo.colorFor(course.name))
    val fg = Color(0xFF1E293B)
    // "3教202" → ("3教", "202")；拆不开就整串塞第一行
    val roomPair = remember(course.room) { splitRoom(course.room) }

    Column(
        modifier
            .fillMaxWidth()
            .padding(0.5.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .then(
                if (course.manual)
                    Modifier.border(1.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(6.dp))
                else Modifier
            )
            .pointerInput(course.name, course.day, course.fromJc) {
                detectTapGestures(onTap = { onClick() }, onLongPress = { onClick() })
            }
            .padding(horizontal = 1.5.dp, vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        // 内容整体居中（原来是 SpaceBetween，课名顶到最上、教室老师贴到最下，中间空一大块）
        verticalArrangement = Arrangement.spacedBy(1.5.dp, Alignment.CenterVertically)
    ) {
        // 上半：课名（最多 3 行）
        Text(
            course.name,
            fontSize = if (dense) 10.5.sp else 11.5.sp,
            fontWeight = FontWeight.Bold,
            color = fg,
            textAlign = TextAlign.Center,
            maxLines = if (dense) 2 else 3,
            overflow = TextOverflow.Ellipsis,
            lineHeight = if (dense) 11.5.sp else 12.5.sp
        )
        // 下半：教室 + 老师，底部对齐（楼号与门牌紧贴，行距收紧）
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (course.room.isNotEmpty()) {
                val split = roomPair?.takeIf { it.second.isNotEmpty() }
                val splittable = split != null
                Text(
                    roomDisplay(course.room),
                    // 拆不开的长教室名（实验中心之类）缩小字号并允许两行，尽量显示全
                    fontSize = when {
                        splittable -> if (dense) 9.sp else 9.5.sp
                        course.room.length > 6 -> if (dense) 7.5.sp else 8.sp
                        else -> if (dense) 8.5.sp else 9.sp
                    },
                    color = fg.copy(alpha = 0.9f),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = if (dense) 9.5.sp else 10.sp
                )
            }
            if (!dense && course.teacher.isNotEmpty()) {
                Text(
                    course.teacher, fontSize = 9.sp, color = fg.copy(alpha = 0.75f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, softWrap = false,
                    textAlign = TextAlign.Center,
                    lineHeight = 10.sp
                )
            }
        }
    }
}

/** 卡片里教室怎么显示："3教202" → "3教\n202"；拆不开就原样一长串 */
internal fun roomDisplay(room: String): String {
    val p = splitRoom(room) ?: return room
    return if (p.second.isEmpty()) p.first else p.first + "\n" + p.second
}

/** "3教202" → ("3教","202")；"化工技术基础实验中心" 这类拆不开的返回 null */
internal fun splitRoom(room: String): Pair<String, String>? {
    if (room.isBlank()) return null
    val m = Regex("^(.{1,4}?(?:教|楼|馆|区|院))([A-Za-z]?\\d{2,4}[A-Za-z]?)$").find(room.trim())
    if (m != null) return m.groupValues[1] to m.groupValues[2]
    return if (room.length <= 5) room to "" else null
}

@Composable
private fun CourseDetailDialog(
    course: Course,
    week: Int,
    canceled: Boolean,
    onDismiss: () -> Unit,
    onCancel: () -> Unit,
    onUndo: () -> Unit,
    onRemove: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(course.name, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("📝 教室：${course.room.ifEmpty { "待定" }}", fontSize = 13.sp)
                if (course.teacher.isNotEmpty()) Text("👨‍🏫 老师：${course.teacher}", fontSize = 13.sp)
                Text("📅 周次：${course.weeksText}", fontSize = 13.sp)
                Text(
                    "🕐 第${course.fromJc}-${course.toJc}节 · 周${dayNames[course.day - 1]}",
                    fontSize = 13.sp
                )
                if (course.manual) {
                    Text("✍️ 这节是你手动添加的", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                }
                if (canceled) {
                    Text("🚫 第${week}周已标记为不上", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }

                // 这节课单独设置提醒（默认 / 提前几分钟 / 自定义 / 不提醒）
                var customOpen by remember { mutableStateOf(false) }
                var customText by remember { mutableStateOf("") }
                val ctx = androidx.compose.ui.platform.LocalContext.current
                val prefs = remember { ctx.getSharedPreferences("qust", android.content.Context.MODE_PRIVATE) }
                var lead by remember { mutableStateOf(com.shu.qusthelper.reminder.ReminderPrefs.leadOf(ctx, course.name)) }

                // 自己的课程笔记：纯本地，课表同步不会覆盖
                var note by remember { mutableStateOf(CourseNotes.get(prefs, course.name)) }
                Text("📒 我的笔记", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                    value = note,
                    onValueChange = { t ->
                        note = t.take(CourseNotes.MAX)
                        CourseNotes.set(prefs, course.name, note)
                    },
                    placeholder = { Text("带什么教材、作业在哪交、老师点名习惯…（只存在本机）", fontSize = 10.5.sp) },
                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.5.sp),
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("🔔 这节课的提醒", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val options = listOf<Pair<Int?, String>>(
                        null to "默认", 5 to "5分", 10 to "10分", 20 to "20分", 0 to "不提醒"
                    )
                    options.forEach { (v, label) ->
                        FilterChip(
                            selected = lead == v,
                            onClick = {
                                lead = v
                                com.shu.qusthelper.reminder.ReminderPrefs.setLead(ctx, course.name, v)
                                runCatching { com.shu.qusthelper.reminder.ReminderScheduler.reschedule(ctx) }
                            },
                            label = { Text(label, fontSize = 10.5.sp) }
                        )
                    }
                    FilterChip(
                        selected = lead != null && lead !in listOf(0, 5, 10, 20),
                        onClick = { customOpen = true },
                        label = { Text("自定义", fontSize = 10.5.sp) }
                    )
                }
                if (customOpen) {
                    AlertDialog(
                        onDismissRequest = { customOpen = false },
                        title = { Text("自定义提前时间", fontSize = 15.sp) },
                        text = {
                            Column {
                                OutlinedTextField(
                                    value = customText,
                                    onValueChange = { customText = it.filter { c -> c.isDigit() }.take(4) },
                                    label = { Text("提前多少分钟", fontSize = 11.sp) },
                                    singleLine = true
                                )
                                Text(
                                    "范围 1~600 分钟",
                                    fontSize = 10.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                val m = customText.toIntOrNull()
                                if (m != null && m in 1..600) {
                                    lead = m
                                    com.shu.qusthelper.reminder.ReminderPrefs.setLead(ctx, course.name, m)
                                    runCatching { com.shu.qusthelper.reminder.ReminderScheduler.reschedule(ctx) }
                                }
                                customOpen = false
                            }) { Text("确定") }
                        },
                        dismissButton = { TextButton(onClick = { customOpen = false }) { Text("取消") } }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
        dismissButton = {
            Row {
                if (course.manual) {
                    TextButton(onClick = onRemove) {
                        Text("删除这节", color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                    }
                } else if (canceled) {
                    TextButton(onClick = onUndo) { Text("恢复这节课", fontSize = 13.sp) }
                } else {
                    TextButton(onClick = onCancel) {
                        Text("第${week}周不上", fontSize = 13.sp)
                    }
                }
            }
        }
    )
}

@Composable
private fun AddCourseDialog(
    defaultWeek: Int,
    onDismiss: () -> Unit,
    onConfirm: (String, String, String, Int, Int, Int, Int) -> Boolean
) {
    var name by remember { mutableStateOf("") }
    var room by remember { mutableStateOf("") }
    var teacher by remember { mutableStateOf("") }
    var weekText by remember { mutableStateOf(defaultWeek.toString()) }
    var day by remember { mutableStateOf(1) }
    var from by remember { mutableStateOf(1) }
    var to by remember { mutableStateOf(2) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加补课 / 调课", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it; error = null },
                    label = { Text("课名（必填）") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = room, onValueChange = { room = it },
                    label = { Text("教室") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = teacher, onValueChange = { teacher = it },
                    label = { Text("老师") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = weekText,
                    onValueChange = { weekText = it.filter { ch -> ch.isDigit() }.take(2) },
                    label = { Text("第几周") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                Text("星期", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    dayNames.forEachIndexed { i, ch ->
                        FilterChip(
                            selected = day == i + 1,
                            onClick = { day = i + 1 },
                            label = { Text(ch, fontSize = 12.sp) }
                        )
                    }
                }
                Text("节次：第 $from 节 → 第 $to 节", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    (1..10).forEach { jc ->
                        val selected = jc in from..to
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.size(26.dp).clickable {
                                when {
                                    jc < from -> from = jc
                                    jc == from && jc < to -> to = jc
                                    jc == from && jc == to -> { /* 保持 */ }
                                    else -> to = jc
                                }
                            }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    "$jc",
                                    fontSize = 11.sp,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
                error?.let { Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val w = weekText.toIntOrNull()
                when {
                    name.isBlank() -> error = "课名不能为空"
                    w == null || w !in 1..18 -> error = "周次要在 1-18 之间"
                    else -> {
                        val ok = onConfirm(name.trim(), room.trim(), teacher.trim(), w, day, from, to)
                        if (!ok) error = "添加失败"
                    }
                }
            }) { Text("添加") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun ArchiveDialog(
    archives: List<ArchivedTerm>,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("历史课表", fontWeight = FontWeight.Bold) },
        text = {
            if (archives.isEmpty()) {
                Text(
                    "还没有存档。换学期后第一次刷新时，旧学期课表会自动存到这里。",
                    fontSize = 12.5.sp
                )
            } else {
                Column {
                    archives.forEach { a ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                                .padding(vertical = 3.dp)
                                .clickable { onPick(a.label) }
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(a.label, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                                    Text(
                                        "${a.courseCount} 门课",
                                        fontSize = 10.5.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text("查看", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}

@Composable
private fun EmptyHint(message: String?) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text("还没有课表数据", fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
            message ?: "点右上角刷新拉取课表；首次使用请先绑定账号",
            fontSize = 13.sp, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}


/** 菜单分组标题 */
@Composable
private fun MenuSection(title: String) {
    Text(
        title,
        fontSize = 10.5.sp,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 14.dp, top = 6.dp, bottom = 2.dp)
    )
}

/** 单行菜单项 */
@Composable
private fun MenuItem(label: String, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label, fontSize = 13.sp) },
        onClick = onClick
    )
}


/** 美化后的菜单行：彩色图标 + 文字 + 箭头 */
@Composable
private fun MenuRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(30.dp)
                .background(tint.copy(alpha = 0.12f), RoundedCornerShape(9.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, Modifier.size(17.dp), tint = tint)
        }
        Spacer(Modifier.width(10.dp))
        Text(label, fontSize = 13.5.sp, modifier = Modifier.weight(1f))
        Icon(
            Icons.Filled.ChevronRight, null, Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
        )
    }
}
