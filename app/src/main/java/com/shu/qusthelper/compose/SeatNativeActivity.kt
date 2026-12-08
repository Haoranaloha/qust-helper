package com.shu.qusthelper.compose

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import kotlinx.coroutines.launch

/**
 * 原生座位预约（第一版：场馆 → 座位图，数据走学校 ic-web 接口）。
 *
 * 实现方式：Activity 里挂一个不可见的 WebView，用它的学校会话（[SeatSessionBridge] 搬进来的 cookie）
 * 在页面上下文里 `fetch('ic-web/seatMenu')` / `fetch('ic-web/reserve?...')`，
 * 拿回来的 JSON 由 [SeatApi] 解析，再用 Compose 画成原生列表和座位图 —— 不再显示学校网页。
 *
 * 还没做的：提交预约（需要一次真实预约的抓包确认 POST 字段），所以点座位只给「去学校页面预约」。
 */
@OptIn(ExperimentalMaterial3Api::class)
class SeatNativeActivity : ComponentActivity() {

    private val handler = Handler(Looper.getMainLooper())

    private var roomsState by mutableStateOf<List<SeatRoomRef>>(emptyList())
    private var seatsState by mutableStateOf<List<SeatDot>>(emptyList())
    private var loading by mutableStateOf(true)
    private var message by mutableStateOf<String?>(null)
    private var currentRoom by mutableStateOf<SeatRoomRef?>(null)
    private var picked by mutableStateOf<SeatDot?>(null)
    private var selectedSegs by mutableStateOf<List<SeatSeg>>(emptyList())
    private var favIds by mutableStateOf<Set<Int>>(emptySet())
    private var customRanges by mutableStateOf<List<Pair<String, String>>>(emptyList())
    private var needLogin by mutableStateOf(false)
    private var accNo by mutableStateOf<String?>(null)
    private var autoLoginTried = false
    private var startTime by mutableStateOf("")
    private var endTime by mutableStateOf("")
    private var resvMsg by mutableStateOf<String?>(null)
    private var resving by mutableStateOf(false)
    private var successMsg by mutableStateOf<String?>(null)
    private var selDate by mutableStateOf(SeatApi.today())
    private var menuRetried = false
    private var autoLoginBusy = false
    private var ownList by mutableStateOf<List<OwnResv>>(emptyList())
    private var showMine by mutableStateOf(false)
    private var preset by mutableStateOf("")
    private var presetDialog by mutableStateOf(false)
    private var presetBegin by mutableStateOf("19:00")
    private var presetEnd by mutableStateOf("20:00")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val ctx = this
        val prefs = getSharedPreferences("qust", MODE_PRIVATE)
        // 数据全走 OkHttp + wvpn 隧道（跟课表同一条链路），不挂隐藏 WebView：
        // WebView 渲染进程卡死会堵住主线程，是之前「一直转圈」的根源
        if (prefs.getBoolean("seat_demo", false)) loadRooms()
        else handler.postDelayed({ loadRooms() }, 300)

        setContent {
            QustTheme {
                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = {
                                Text(
                                    if (showMine) "我的预约" else currentRoom?.name ?: "四方图书馆",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 17.sp
                                )
                            },
                            navigationIcon = {
                                TextButton(onClick = {
                                    if (showMine) {
                                        showMine = false
                                    } else if (currentRoom != null) {
                                        currentRoom = null
                                        seatsState = emptyList()
                                        picked = null
                                    } else finish()
                                }) { Text("返回") }
                            },
                            actions = {
                                if (currentRoom == null && !showMine) {
                                    TextButton(onClick = { loadMine() }) { Text("我的预约", fontSize = 13.sp) }
                                }
                                TextButton(onClick = {
                                    when {
                                        currentRoom != null -> loadSeats(currentRoom!!)
                                        showMine -> loadMine()
                                        else -> loadRooms()
                                    }
                                }) { Text("刷新") }
                            }
                        )
                    }
                ) { pad ->
                    Column(Modifier.padding(pad).fillMaxSize().padding(horizontal = 12.dp)) {
                        message?.let {
                            Text(
                                it, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 6.dp)
                            )
                        }
                        successMsg?.let { m ->
                            AlertDialog(
                                onDismissRequest = { successMsg = null },
                                title = { Text("预约成功", fontSize = 17.sp, fontWeight = FontWeight.Bold) },
                                text = { Text(m, fontSize = 14.sp, lineHeight = 20.sp) },
                                confirmButton = {
                                    TextButton(onClick = { successMsg = null }) { Text("好的", fontSize = 14.sp) }
                                }
                            )
                        }
                        if (showMine) {
                            Column(Modifier.verticalScroll(rememberScrollState())) {
                                Text(
                                    "学校返回的预约记录（状态位：未生效可取消 / 已生效 / 已完成 / 暂离…）；未来日期的预约要等当天才会出现在接口里。",
                                    fontSize = 10.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 6.dp)
                                )
                                ownList.forEach { r ->
                                    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                        Column(Modifier.padding(12.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Column(Modifier.weight(1f)) {
                                                    Text(r.targetName, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                                    Text(
                                                        SeatApi.ownTimeText(r.begin, r.end),
                                                        fontSize = 13.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = MaterialTheme.colorScheme.primary
                                                    )
                                                }
                                                Surface(
                                                    shape = RoundedCornerShape(7.dp),
                                                    color = Color(0xFFE3F2FD)
                                                ) {
                                                    Text(
                                                        " ${SeatApi.ownStatusText(r.status)} ",
                                                        fontSize = 11.sp,
                                                        color = Color(0xFF1565C0),
                                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                                    )
                                                }
                                            }
                                            if (SeatApi.canCancel(r.status)) {
                                                TextButton(onClick = { cancelResv(r) }) {
                                                    Text("取消预约", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        } else if (needLogin) {
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp)) {
                                    Text("先登录学校账号（只需一次）", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "登录页是学校官方的（WebVPN 统一身份认证）；登录成功后回到这里点刷新，座位数据会自动带过来。",
                                        fontSize = 10.5.sp, lineHeight = 15.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row {
                                        TextButton(onClick = {
                                            startActivity(
                                                Intent(ctx, OfficialSeatActivity::class.java)
                                                    .setData(android.net.Uri.parse(CampusServices.SIFANG_PERIODICALS))
                                            )
                                        }) { Text("登录学校账号", fontSize = 12.sp) }
                                        TextButton(onClick = { loadRooms() }) { Text("我已登录，刷新", fontSize = 12.sp) }
                                    }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                        }
                        if (loading) {
                            Row(
                                Modifier.fillMaxWidth().padding(top = 40.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(10.dp))
                                Text("正在取学校座位数据…", fontSize = 13.sp)
                            }
                        } else if (!showMine && currentRoom == null && roomsState.isNotEmpty()) {
                            Text(
                                "共 ${roomsState.size} 间可预约阅览室 · 点一间看座位图",
                                fontSize = 11.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 6.dp)
                            )
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(roomsState) { room ->
                                    Card(Modifier.fillMaxWidth()) {
                                        Row(
                                            Modifier.padding(14.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                Text(room.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                                Text(
                                                    room.path, fontSize = 10.5.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Text(
                                                "余 ${room.remain}/${room.total}",
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = if (room.remain > 0) Color(0xFF2E7D32)
                                                else MaterialTheme.colorScheme.error
                                            )
                                        }
                                        TextButton(
                                            onClick = { loadSeats(room) },
                                            modifier = Modifier.fillMaxWidth()
                                        ) { Text("看座位图") }
                                    }
                                }
                                item { Spacer(Modifier.height(20.dp)) }
                            }
                        } else if (!showMine && currentRoom != null) {
    val room = currentRoom!!
                            Column(Modifier.verticalScroll(rememberScrollState())) {
    Text(
        "余 ${room.remain}/${room.total} · 绿=空闲 黄=已约 橙=约满 黄绿=部分 灰=不可约",
        fontSize = 11.5.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 6.dp)
    )
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("日期", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SeatApi.allowedDates().forEach { (ymd, label) ->
            FilterChip(
                selected = selDate == ymd,
                onClick = {
                    if (selDate != ymd) {
                        selDate = ymd
                        picked = null
                        selectedSegs = emptyList()
                        resvMsg = null
                        loadSeats(room)
                    }
                },
                label = { Text(label, fontSize = 11.5.sp) }
            )
        }
        Spacer(Modifier.width(8.dp))
        TextButton(onClick = {
            if (preset.isNotBlank()) {
                val parts = preset.split("-")
                presetBegin = parts.getOrNull(0).orEmpty().ifBlank { "19:00" }
                presetEnd = parts.getOrNull(1).orEmpty().ifBlank { "20:00" }
            }
            presetDialog = true
        }) { Text(if (preset.isBlank()) "设预设" else "预设 ${preset.replace('-', '~')}", fontSize = 11.5.sp) }
        if (preset.isNotBlank()) {
            val tomorrow = SeatApi.allowedDates().getOrNull(1)?.first.orEmpty()
            val target = if (selDate != SeatApi.today()) selDate else tomorrow
            if (target.isNotEmpty()) {
                Button(
                    onClick = { quickReserve(room, target) },
                    enabled = !resving,
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Text(
                        "⚡ 一键约" + when (target) {
                            SeatApi.today() -> "今天"
                            tomorrow -> "明天"
                            else -> target
                        } + " ${preset.replace('-', '~')}",
                        fontSize = 11.5.sp
                    )
                }
            }
        }
    }
    if (presetDialog) {
        AlertDialog(
            onDismissRequest = { presetDialog = false },
            title = { Text("一键预约预设时段", fontSize = 16.sp) },
            text = {
                Column {
                    Text(
                        "保存后房间页会出现「⚡一键预约」按钮：自动挑第一个该时段整段空闲的座位直接提交。",
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TimeRow("开始", presetBegin, 8, 22) { presetBegin = it }
                    TimeRow("结束", presetEnd, 8, 22) { presetEnd = it }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (presetBegin < presetEnd) {
                        preset = "$presetBegin-$presetEnd"
                        getSharedPreferences("qust", MODE_PRIVATE).edit()
                            .putString("seat_preset_${room.roomId}", preset).apply()
                        presetDialog = false
                    } else message = "结束时间要晚于开始时间。"
                }) { Text("保存", fontSize = 13.sp) }
            },
            dismissButton = {
                TextButton(onClick = { presetDialog = false }) { Text("取消", fontSize = 13.sp) }
            }
        )
    }
    if (picked == null) {
        resvMsg?.let {
            Text(
                it, fontSize = 11.5.sp,
                color = if (it.startsWith("预约成功")) Color(0xFF1B5E20) else MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(vertical = 4.dp)
            )
        }
    }
    if (seatsState.isEmpty()) {
        Text("这间房暂时没有返回座位数据，可以点右上角刷新，或改用学校页面。", fontSize = 12.5.sp)
        TextButton(onClick = {
            startActivity(
                Intent(ctx, OfficialSeatActivity::class.java)
                    .setData(android.net.Uri.parse(CampusServices.seatRoom(room.roomId)))
            )
        }) { Text("改用学校页面") }
    } else {                                val dots = seatsState.filter { it.x.isFinite() && it.y.isFinite() }
                                var showMap by remember(room.roomId) { mutableStateOf(false) }
                                var filter by remember(room.roomId) { mutableStateOf("全部") }
                                if (!showMap) {
                                    val now0 = if (selDate == SeatApi.today()) System.currentTimeMillis() else 0L
                                    val nowHm = SeatApi.wallClockHm(now0)
                                    val now30 = SeatApi.wallClockHm(now0 + 30 * 60_000)
                                    val opts = listOf(
                                        "全部" to null,
                                        "现在" to (nowHm to now30),
                                        "上午" to ("08:00" to "12:00"),
                                        "下午" to ("12:00" to "18:00"),
                                        "晚上" to ("18:00" to "22:00")
                                    )
                                    Text(
                                        "时段筛选 · 只看该时段有空位的座位",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(
                                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        opts.forEach { (name, range) ->
                                            FilterChip(
                                                selected = filter == name,
                                                onClick = { filter = name },
                                                label = { Text(name, fontSize = 12.sp) }
                                            )
                                        }
                                    }
                                }
                                Row(Modifier.fillMaxWidth()) {
                                    TextButton(onClick = { showMap = false }) {
                                        Text("座位列表", fontWeight = if (!showMap) FontWeight.Bold else FontWeight.Normal)
                                    }
                                    TextButton(onClick = { showMap = true }) {
                                        Text("座位图", fontWeight = if (showMap) FontWeight.Bold else FontWeight.Normal)
                                    }
                                    Spacer(Modifier.weight(1f))
                                    TextButton(onClick = {
                                        startActivity(
                                            Intent(ctx, OfficialSeatActivity::class.java)
                                                .setData(android.net.Uri.parse(CampusServices.seatRoom(room.roomId)))
                                        )
                                    }) { Text("官网图", fontSize = 11.5.sp) }
                                }
        val select: (SeatDot) -> Unit = { seat ->
            picked = seat
            resvMsg = null
            selectedSegs = emptyList()
            val sl = SeatApi.slots(seat)
            if (sl.size >= 2) {
                val dr = if (selDate == SeatApi.today()) SeatApi.defaultRange(seat) else {
                    val st = sl.firstOrNull().orEmpty()
                    val en = if (st.isNotEmpty()) (SeatApi.hhmmOf(SeatApi.toMin(st) + 60).takeIf { it > st } ?: "") else ""
                    st to en
                }
                val (a, b) = if (dr.first.isNotEmpty() && dr.second.isNotEmpty()) dr else sl.first() to sl.last()
                startTime = a
                endTime = b
                customRanges = listOf(a to b)
            }
        }
                                if (showMap && dots.isNotEmpty()) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = Color(0xFFF7F9FA),
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)
                                    ) {
                                        SeatMapCanvas(dots, picked, select, favIds)
                                    }
                                    Row(
                                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        mapLegend(Color(0xFF66BB6A), "空闲")
                                        mapLegend(Color(0xFFF9A825), "已约")
                                        mapLegend(Color(0xFF9CCC65), "部分")
                                        mapLegend(Color(0xFFEF6C00), "已约满")
                                        mapLegend(Color(0xFFBDBDBD), "不可约")
                                        Spacer(Modifier.weight(1f))
                                        Text(
                                            "★=收藏",
                                            fontSize = 10.5.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                } else {
                                    LazyColumn(Modifier.heightIn(max = 250.dp)) {
                                        val now0f = if (selDate == SeatApi.today()) System.currentTimeMillis() else 0L
                                        val nowHmf = SeatApi.wallClockHm(now0f)
                                        val now30f = SeatApi.wallClockHm(now0f + 30 * 60_000)
                                        val visible = seatsState.filter { seat ->
                                            when (filter) {
                                                "全部" -> true
                                                "现在" -> SeatApi.bucketFree(seat, nowHmf, now30f, now0f)
                                                "上午" -> SeatApi.bucketFree(seat, "08:00", "12:00", now0f)
                                                "下午" -> SeatApi.bucketFree(seat, "12:00", "18:00", now0f)
                                                "晚上" -> SeatApi.bucketFree(seat, "18:00", "22:00", now0f)
                                                else -> true
                                            }
                                        }.sortedWith(compareBy({ favIds.contains(it.devId).not() }, { it.sn }))
                                        if (filter != "全部") {
                                            item {
                                                Text(
                                                    "筛选：$filter · ${visible.size} 个座位有空位",
                                                    fontSize = 11.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        items(visible) { seat ->
                                            TextButton(modifier = Modifier.fillMaxWidth(), onClick = { select(seat) }) {
                                                Text(
                                                    (if (favIds.contains(seat.devId)) "★ " else "") +
                                                        "${seat.sn} · ${seat.state.label}",
                                                    color = stateColor(seat.state)
                                                )
                                            }
                                        }
                                        if (visible.isEmpty()) {
                                            item { Text("这个时段没有空闲座位", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                        }
                                    }
                                }
        picked?.let { dot ->
                                    Card(
                                        Modifier.fillMaxWidth().padding(top = 8.dp),
                                        shape = RoundedCornerShape(14.dp),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                                    ) {
                                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Text("座位 ${dot.sn}", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                                Surface(
                                                    shape = RoundedCornerShape(7.dp),
                                                    color = stateColor(dot.state)
                                                ) {
                                                    Text(
                                                        " ${dot.state.label} ",
                                                        fontSize = 11.sp, color = Color.White,
                                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                                    )
                                                }
                                                Spacer(Modifier.weight(1f))
                                                Text(
                                                    dot.roomName, fontSize = 10.5.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Row(Modifier.fillMaxWidth()) {
                                                TextButton(onClick = {
                                                    favIds = SeatFavorites.toggleSeat(favIds, dot.devId)
                                                    getSharedPreferences("qust", MODE_PRIVATE).edit()
                                                        .putString(
                                                            "seat_fav_${room.roomId}",
                                                            SeatFavorites.encodeSeats(favIds)
                                                        ).apply()
                                                }) {
                                                    Text(
                                                        if (dot.devId in favIds) "★ 已收藏" else "☆ 收藏",
                                                        fontSize = 12.sp
                                                    )
                                                }
                                            }
                                            val views = SeatApi.segmentsFor(
                                                dot,
                                                if (selDate == SeatApi.today()) System.currentTimeMillis() else 0L
                                            )
                                            if (views.isNotEmpty()) {
                                                HorizontalDivider()
                                                Text(
                                                    "各时段 · 点空闲段可多选",
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                                views.forEach { v ->
                                                    val free = v.kind == SegKind.FREE
                                                    val checked = selectedSegs.contains(v.seg)
                                                    Row(
                                                        Modifier
                                                            .fillMaxWidth()
                                                            .background(
                                                                if (checked) Color(0xFFE8F1FD) else Color(0xFFF6F7F8),
                                                                RoundedCornerShape(10.dp)
                                                            )
                                                            .clickable(enabled = free) {
                                                                selectedSegs = if (checked) selectedSegs - v.seg else selectedSegs + v.seg
                                                            }
                                                            .padding(horizontal = 12.dp, vertical = 9.dp),
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Checkbox(
                                                            checked = checked,
                                                            enabled = free,
                                                            onCheckedChange = { c ->
                                                                selectedSegs = if (c) selectedSegs + v.seg else selectedSegs - v.seg
                                                            }
                                                        )
                                                        Box(
                                                            Modifier.size(9.dp)
                                                                .background(segColor(v.kind), CircleShape)
                                                        )
                                                        Spacer(Modifier.width(8.dp))
                                                        Text(
                                                            "${v.seg.start}–${v.seg.end}",
                                                            fontSize = 15.sp,
                                                            fontWeight = FontWeight.SemiBold
                                                        )
                                                        Spacer(Modifier.weight(1f))
                                                        Text(
                                                            v.kind.label, fontSize = 12.sp,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    }
                                                }
                                                Button(
                                                    onClick = { submitSegments(dot, selectedSegs) },
                                                    enabled = selectedSegs.isNotEmpty() && !resving,
                                                    modifier = Modifier.fillMaxWidth()
                                                ) {
                                                    Text(if (resving) "提交中…" else "预约所选 ${selectedSegs.size} 段", fontSize = 14.sp)
                                                }
                                            }
                                            val slots = remember(dot.devId) { SeatApi.slots(dot) }
                                            if (slots.size >= 2) {
                                                val hourMin = slots.first().take(2).toIntOrNull() ?: 8
                                                val hourMax = slots.last().take(2).toIntOrNull() ?: 22
                                                HorizontalDivider()
                                                Text(
                                                    "自定义起止（时分分开拨）",
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                                customRanges.forEachIndexed { idx, (st, en) ->
                                                    Surface(
                                                        shape = RoundedCornerShape(10.dp),
                                                        color = Color(0xFFF6F7F8),
                                                        modifier = Modifier.fillMaxWidth()
                                                    ) {
                                                        Column(
                                                            Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                                        ) {
                                                            TimeRow("开始", st, hourMin, hourMax) { v ->
                                                                customRanges = customRanges.toMutableList().also { row ->
                                                                    var e = row[idx].second
                                                                    if (e <= v) e = SeatApi.hhmmOf(SeatApi.toMin(v) + 5)
                                                                    row[idx] = v to e
                                                                }
                                                            }
                                                            TimeRow("结束", en, hourMin, hourMax) { v ->
                                                                customRanges = customRanges.toMutableList().also { row ->
                                                                    var s2 = row[idx].first
                                                                    if (s2 >= v) s2 = SeatApi.hhmmOf(SeatApi.toMin(v) - 5)
                                                                    row[idx] = s2 to v
                                                                }
                                                            }
                                                            Row(
                                                                Modifier.fillMaxWidth(),
                                                                verticalAlignment = Alignment.CenterVertically
                                                            ) {
                                                                Text(
                                                                    SeatApi.durationLabel(st, en),
                                                                    fontSize = 13.sp,
                                                                    fontWeight = FontWeight.SemiBold,
                                                                    color = MaterialTheme.colorScheme.primary
                                                                )
                                                                Spacer(Modifier.weight(1f))
                                                                if (customRanges.size > 1) {
                                                                    TextButton(onClick = {
                                                                        customRanges = customRanges.toMutableList().also { it.removeAt(idx) }
                                                                    }) { Text("删除", fontSize = 12.5.sp) }
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                                Row(
                                                    Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                                ) {
                                                    OutlinedButton(
                                                        onClick = {
                                                            val lastEnd = customRanges.lastOrNull()?.second ?: slots.first()
                                                            val later = slots.filter { it > lastEnd }.firstOrNull()
                                                                ?: slots.last()
                                                                ?: lastEnd
                                                            customRanges = customRanges + (lastEnd to later)
                                                        },
                                                        modifier = Modifier.weight(1f)
                                                    ) { Text("＋ 新增时段", fontSize = 14.sp) }
                                                    Button(
                                                        onClick = {
                                                            submitSegments(
                                                                dot,
                                                                customRanges.mapNotNull { (a, b) ->
                                                                    if (a < b) SeatSeg(a, b) else null
                                                                }
                                                            )
                                                        },
                                                        enabled = !resving && customRanges.any { it.first < it.second },
                                                        modifier = Modifier.weight(1f)
                                                    ) {
                                                        Text(
                                                            "预约以上 ${customRanges.count { it.first < it.second }} 个时段",
                                                            fontSize = 14.sp
                                                        )
                                                    }
                                                }
                                            }
                                            resvMsg?.let {
                                                Text(
                                                    it, fontSize = 11.5.sp,
                                                    color = if (it.startsWith("预约成功")) Color(0xFF1B5E20)
                                                    else MaterialTheme.colorScheme.error
                                                )
                                            }
                                            TextButton(
                                                onClick = {
                                                    startActivity(
                                                        Intent(ctx, OfficialSeatActivity::class.java)
                                                            .setData(android.net.Uri.parse(CampusServices.seatRoom(room.roomId)))
                                                    )
                                                },
                                                modifier = Modifier.align(Alignment.End)
                                            ) { Text("去学校页面预约/签到", fontSize = 11.5.sp) }
                                        }
                                    }
                                }
    }

                            }}
                    }
                }
            }
        }
    }

    /** 提交一段或多段预约：逐段 POST，合并结果（支持一次约多个时间段） */
    private fun submitSegments(dot: SeatDot, segs: List<SeatSeg>) {
        if (segs.isEmpty()) { resvMsg = "先选至少一个时段"; return }
        if (dot.state == SeatState.CLOSED) { resvMsg = "这个座位今天不可约"; return }
        val room = currentRoom
        if (room == null) { resvMsg = "还没选阅览室"; return }
        // 今天：已开始的时段抬到 now+5 分钟再提交（学校要求预约时间必须大于当前时间）；未来日期不用抬
        val clamped = if (selDate == SeatApi.today()) SeatApi.clampToFuture(segs) else segs
        if (clamped.isEmpty()) {
            resvMsg = "所选时段已经开始了，请选后面的时间再试。"
            return
        }
        resving = true
        resvMsg = null
        val day = if (selDate == SeatApi.today())
            java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA).format(java.util.Date())
        else SeatApi.dashDate(selDate)
        fun run(acc: String) {
            var ok = 0
            var fail = 0
            val fails = ArrayList<String>()
            var left = clamped.size
            fun next() {
                if (left == 0) {
                    resving = false
                    when {
                        fail == 0 -> {
                            resvMsg = null
                            successMsg = "座位 ${dot.sn}：${clamped.joinToString("、") { "${it.start}-${it.end}" }}"
                            refreshSeatsSilent(room)
                            // 预约成功 → 开始前 30 分钟提醒去图书馆签到
                            clamped.firstOrNull()?.let { seg ->
                                val bMs = SeatApi.stampMillis(day, seg.start)
                                if (bMs > 0L) {
                                    com.shu.qusthelper.reminder.SeatReminder.schedule(
                                        this, room.name, dot.sn, bMs,
                                        SeatApi.stampMillis(day, clamped.last().end)
                                    )
                                }
                            }
                        }
                        ok == 0 -> resvMsg = "预约失败：${fails.take(3).joinToString("；")}"
                        else -> resvMsg = "成功 $ok 段，失败 $fail 段：${fails.take(3).joinToString("；")}"
                    }
                    return
                }
                val seg = clamped[clamped.size - left]
                left--
                val begin = SeatApi.stamp(day, seg.start)
                val end = SeatApi.stamp(day, seg.end)
                val body = SeatApi.reserveBody(acc, dot.devId, begin, end)
                seatCall(SeatApi.reservePostPath(), body) { text ->
                    val (code, msg) = SeatApi.parseResult(text)
                    if (code == 0) ok++ else {
                        fail++
                        val detail = when {
                            text.startsWith("EMPTY_HTTP_") -> "服务端无响应(HTTP ${text.removePrefix("EMPTY_HTTP_")})"
                            else -> msg.ifBlank { text.take(80) }
                        }
                        fails.add("${seg.start}-${seg.end}：$detail")
                    }
                    next()
                }
            }
            next()
        }
        val cached = accNo
        if (cached != null) { run(cached); return }
        seatCall(SeatApi.userInfoPath()) { text ->
            val acc = SeatApi.parseAccNo(text)
            if (acc == null) {
                resving = false
                resvMsg = "拿不到登录用户编号，先登录/刷新一次。原始返回：${text.take(100)}"
            } else {
                accNo = acc
                SeatSessionBridge.pullFromWebView(
                    getSharedPreferences("qust", MODE_PRIVATE), SeatApi.parseLogonName(text)
                )
                run(acc)
            }
        }
    }

    /** 座位数据统一走 OkHttp + wvpn 隧道（跟课表同一条链路）：不用 WebView，会话过期时 JwxtClient.login 能真正修复 */
    private fun seatCall(path: String, body: String? = null, onDone: (String) -> Unit) {
        val sc = kotlinx.coroutines.CoroutineScope(
            kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO
        )
        sc.launch {
            val text = runCatching {
                val client = com.shu.qusthelper.JwxtClient.shared(sc)
                // App 重启后 OkHttp 罐子是空的：先把 prefs 里的会话装回来
                client.hydrateFromPrefs(applicationContext)
                if (body == null) client.seatGet(path) else client.seatPost(path, body)
            }.getOrElse { "ERR:${it.javaClass.simpleName}:${it.message}" }
            handler.post { onDone(text) }
        }
    }

    private val FIXTURE_MENU = """
        {"code":0,"message":"查询成功","data":[
          {"id":1,"name":"崂山校区","children":[
            {"id":1,"name":"崂山图书馆","children":[
              {"id":43,"name":"二楼报纸阅览室","totalCount":360,"remainCount":340,"property":0},
              {"id":50,"name":"二楼明德大厅","totalCount":180,"remainCount":173,"property":0}
            ]}
          ]},
          {"id":2,"name":"四方校区","children":[
            {"id":14,"name":"四方图书馆","children":[
              {"id":76,"name":"工科图书阅览室","totalCount":76,"remainCount":60,"property":0}
            ]}
          ]}
        ]}
    """.trimIndent()

    private val FIXTURE_RESERVE = """
        {"code":0,"message":"查询成功","data":[
          {"devId":2984,"devSn":2727,"devStatus":0,"coordinate":"23.722628,77.561837","roomName":"工科图书阅览室",
           "openTimes":[{"openStartTime":"08:00","openEndTime":"12:00"},{"openStartTime":"13:30","openEndTime":"17:30"},{"openStartTime":"18:30","openEndTime":"22:00"}],"resvInfo":[]},
          {"devId":2985,"devSn":2728,"devStatus":0,"coordinate":"23.722628,80.561837","roomName":"工科图书阅览室",
           "openTimes":[{"openStartTime":"08:00","openEndTime":"12:00"},{"openStartTime":"13:30","openEndTime":"17:30"},{"openStartTime":"18:30","openEndTime":"22:00"}],
           "resvInfo":[{"startTime":"08:00","endTime":"12:00","resvStatus":64}]},
          {"devId":2986,"devSn":2729,"devStatus":0,"coordinate":"26.722628,77.561837","roomName":"工科图书阅览室",
           "openTimes":[{"openStartTime":"08:00","openEndTime":"12:00"},{"openStartTime":"13:30","openEndTime":"17:30"},{"openStartTime":"18:30","openEndTime":"22:00"}],
           "resvInfo":[{"startTime":"08:00","endTime":"10:00","resvStatus":2048}]},
          {"devId":2987,"devSn":2730,"devStatus":0,"coordinate":"26.722628,80.561837","roomName":"工科图书阅览室",
           "openTimes":[{"openStartTime":"08:00","openEndTime":"12:00"},{"openStartTime":"13:30","openEndTime":"17:30"},{"openStartTime":"18:30","openEndTime":"22:00"}],"resvInfo":[]},
          {"devId":2988,"devSn":2731,"devStatus":0,"coordinate":"29.722628,77.561837","roomName":"工科图书阅览室",
           "openTimes":[{"openStartTime":"08:00","openEndTime":"12:00"},{"openStartTime":"13:30","openEndTime":"17:30"},{"openStartTime":"18:30","openEndTime":"22:00"}],"resvInfo":[]}
        ]}
    """.trimIndent()

    /**
     * 会话过期时自动用本机保存的账号重登一次（只试一次，避免风控），成功后把 cookie 推回 WebView 并重取数据。
     * 失败才退回「让用户手动登录」的卡片。
     */
    private fun autoRelogin(reason: String) {
        val prefs = getSharedPreferences("qust", MODE_PRIVATE)
        val user = prefs.getString("user", "").orEmpty()
        val pass = prefs.getString("pass", "").orEmpty()
        if (user.isBlank() || pass.isBlank()) {
            needLogin = true
            message = "$reason；本机没保存账号，去设置里登录一次。"
            return
        }
        if (autoLoginTried) {
            needLogin = true
            message = "$reason；自动重登也没成功，点「登录学校账号」手动登一次。"
            return
        }
        if (autoLoginBusy) return
        autoLoginTried = true
        autoLoginBusy = true
        needLogin = false
        loading = true
        message = "$reason，正在用保存的账号自动重登…"
        // 登录超过 100 秒才亮「太慢」提示（CAS 的 doAuth 慢网络下要 50+ 秒，别误报）
        handler.postDelayed({
            if (autoLoginBusy) {
                autoLoginBusy = false
                loading = false
                needLogin = true
                message = "自动重登太慢，点「登录学校账号」手动登一次。"
            }
        }, 100_000)
        val sc = kotlinx.coroutines.CoroutineScope(
            kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main
        )
        sc.launch {
            val err = runCatching {
                kotlinx.coroutines.withTimeoutOrNull(120_000) {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        val c = com.shu.qusthelper.JwxtClient.shared(sc)
                        // 直连 zyyy 的 CAS 登录（主路径，跟课表一样成熟）
                        c.loginSeat(user, pass) ?: return@withContext null
                        // 直连被网络拦时的兜底：wvpn 门户登录（wvpn 会话+TGC）
                        c.loginPortalOnly(user, pass)
                    }
                } ?: "登录超时"
            }.getOrNull()
            android.util.Log.e("SeatNative", "autoRelogin login err=" + (err ?: "null(成功)"))
            autoLoginBusy = false
            // 无论登录成功、失败还是超时，都重试一次取数让结果说话：
            // CAS 的 doAuth 一跳在慢网络上可能 50+ 秒，超时时会话往往其实已经建好
            message = if (err == null) "已重新登录，正在重新取座位…" else "正在确认登录状态…"
            menuRetried = false
            loading = true
            handler.postDelayed({
                seatCall(SeatApi.MENU_PATH) { handleMenu(it, prefs) }
            }, 600)
        }
    }

    private fun loadRooms() {
        showMine = false
        loading = true
        message = null
        val prefs = getSharedPreferences("qust", MODE_PRIVATE)
        val cached = prefs.getString("seat_rooms_cache", null)
        if (cached != null && System.currentTimeMillis() - prefs.getLong("seat_rooms_ts", 0) < 5 * 60_000) {
            // 5 分钟内的缓存直接上屏，后台继续刷新，打开不用干等
            val cachedRooms = SeatApi.parseSifangLibrary(cached)
            if (cachedRooms.isNotEmpty()) { roomsState = cachedRooms; loading = false }
        }
        if (getSharedPreferences("qust", MODE_PRIVATE).getBoolean("seat_demo", false)) {
            roomsState = SeatApi.parseSifangLibrary(FIXTURE_MENU)
            loading = false
            message = "演示数据：真实座位数据要登录后才有。"
            return
        }
        menuRetried = false
        seatCall(SeatApi.MENU_PATH) { handleMenu(it, prefs) }
        handler.postDelayed({
            if (loading && !autoLoginBusy) {
                loading = false
                needLogin = true
                message = "取座位数据超时了，点右上角「刷新」重试，或点「登录学校账号」重登。"
            }
        }, 50_000)
    }

    /** 等 900ms 重拉一次菜单（wvpn 票据由 OkHttp 重定向自动换） */
    private fun bootstrapAndRetryMenu(prefs: android.content.SharedPreferences) {
        if (menuRetried) return
        menuRetried = true
        handler.postDelayed({ seatCall(SeatApi.MENU_PATH) { handleMenu(it, prefs) } }, 900)
    }

    /** 阅览室菜单响应的统一处理；解析出空列表时先引导一次 wvpn 通道票据再重试（票可能被换过/过期但服务器没弹登录页） */
    private fun handleMenu(text: String, prefs: android.content.SharedPreferences) {
        android.util.Log.i("SeatNative", "menu len=" + text.length + " head=" + text.take(200).replace("\n", " "))
        if (text.startsWith("ERR:") || text.isBlank()) {
            loading = false
            autoRelogin("取不到座位列表（${text.removePrefix("ERR:").take(60)}）")
            return
        }
            if (text.trim().equals("null", true) || text.trim().isEmpty()) {
                loading = false
                autoRelogin("座位会话过期（接口返回 null）")
                return
            }
            if (!text.trimStart().startsWith("{")) {
                // 没登录时学校会返回登录页 HTML，不是 JSON
                loading = false
                autoRelogin("座位系统要求重新登录")
                return
            }
            // 新版会话过期响应没有 code 字段：{"message":"您的会话已经过期，请重新登录","success":false,"url":"/login"}
            val sessionExpired = runCatching {
                val o = org.json.JSONObject(text)
                o.optBoolean("success", true) == false &&
                    (o.optString("url").isNotBlank() || o.optString("message").contains("过期") || o.optString("message").contains("登录"))
            }.getOrDefault(false)
            if (sessionExpired && !menuRetried) {
                bootstrapAndRetryMenu(prefs)
                return
            }
            if (sessionExpired) {
                loading = false
                autoRelogin("座位会话已过期")
                return
            }
            val code = runCatching { org.json.JSONObject(text).optInt("code", 0) }.getOrDefault(0)
            if (code != 0) {
                // 300/401 = 未登录/会话过期：先引导一次通道票再试，CAS 还有效就不用重新登录
                if ((code == 300 || code == 401) && !menuRetried) {
                    bootstrapAndRetryMenu(prefs)
                    return
                }
                loading = false
                val msg = runCatching { org.json.JSONObject(text).optString("message") }.getOrDefault("")
                autoRelogin("学校返回 code=$code${if (msg.isNotBlank()) "（$msg）" else ""}")
                return
            }
            needLogin = false
            val rooms = SeatApi.parseSifangLibrary(text)
            if (rooms.isEmpty() && !menuRetried) {
                bootstrapAndRetryMenu(prefs)
                return
            }
            roomsState = rooms
            loading = false
            if (rooms.isNotEmpty()) {
                prefs.edit().putString("seat_rooms_cache", text).putLong("seat_rooms_ts", System.currentTimeMillis()).apply()
            }
            SeatSessionBridge.pullFromWebView(prefs)
            // 顺手取一次学号写进 jwxt_session_owner：课表侧 reuseSession 按 owner 配对
            if (prefs.getString("jwxt_session_owner", null).isNullOrBlank()) {
                seatCall(SeatApi.userInfoPath()) { text ->
                    SeatSessionBridge.pullFromWebView(prefs, SeatApi.parseLogonName(text))
                }
            }
            if (rooms.isEmpty()) {
                // 引导重试后还是没有：八成是会话票坏了但服务器没弹登录页——给「重登」入口而不是死路
                loading = false
                needLogin = true
                message = "学校没有返回四方图书馆的阅览室（返回前 80 字：${text.take(80)}）。点「登录学校账号」重登一次，回来点刷新。"
            } else {
                message = null
            }
    }

    /** 预约成功后静默刷新座位数据：不动 picked、不闪加载页，同步一下选中座位的状态 */
    private fun refreshSeatsSilent(room: SeatRoomRef) {
        val path = SeatApi.reservePath(room.roomId, selDate)
        seatCall(path) { text ->
            if (currentRoom?.roomId != room.roomId) return@seatCall
            val result = runCatching { org.json.JSONObject(text) }.getOrNull()
            if (result != null && result.optInt("code", -1) == 0) {
                seatsState = SeatApi.layout(
                    SeatApi.parseSeats(text, if (selDate == SeatApi.today()) System.currentTimeMillis() else 0L)
                )
                picked?.let { old -> picked = seatsState.firstOrNull { it.devId == old.devId } ?: old }
            }
        }
    }

    private fun loadSeats(room: SeatRoomRef) {
        currentRoom = room
        seatsState = emptyList()
        loading = true
        message = null
        picked = null
        if (getSharedPreferences("qust", MODE_PRIVATE).getBoolean("seat_demo", false)) {
            seatsState = SeatApi.layout(SeatApi.parseSeats(FIXTURE_RESERVE))
            loading = false
            return
        }
        val path = SeatApi.reservePath(room.roomId, selDate)
        seatCall(path) { text ->
            if (currentRoom?.roomId != room.roomId) return@seatCall
            loading = false
            if (text.startsWith("ERR:") || text.isBlank()) {
                message = "取不到座位图（${text.removePrefix("ERR:").take(60)}）"
                return@seatCall
            }
            val result = runCatching { org.json.JSONObject(text) }.getOrNull()
            if (result == null || result.optInt("code", -1) != 0) {
                message = "没有收到学校的座位清单。若学校页面要求重新登录，请登录后返回再刷新。"
                return@seatCall
            }
            if (getSharedPreferences("qust", MODE_PRIVATE).getBoolean("seat_dump", false)) {
                runCatching { java.io.File(getExternalFilesDir(null), "seat_dump.json").writeText(text) }
            }
            seatsState = SeatApi.layout(
                SeatApi.parseSeats(text, if (selDate == SeatApi.today()) System.currentTimeMillis() else 0L)
            )
            preset = getSharedPreferences("qust", MODE_PRIVATE).getString("seat_preset_${room.roomId}", "") ?: ""
            favIds = SeatFavorites.decodeSeats(
                getSharedPreferences("qust", MODE_PRIVATE).getString("seat_fav_${room.roomId}", null)
            )
            SeatSessionBridge.pullFromWebView(getSharedPreferences("qust", MODE_PRIVATE))
            if (seatsState.isEmpty()) message = "学校没有返回所选日期的座位清单。"
        }
    }

    /** 我的预约记录 */
    private fun loadMine() {
        showMine = true
        loading = true
        message = null
        seatCall(SeatApi.ownReservationsPath()) { text ->
            loading = false
            if (getSharedPreferences("qust", MODE_PRIVATE).getBoolean("seat_dump", false)) {
                runCatching { java.io.File(getExternalFilesDir(null), "seat_mine.json").writeText(text) }
            }
            if (text.startsWith("ERR:") || text.isBlank() || !text.trimStart().startsWith("{")) {
                message = "取不到我的预约（${text.removePrefix("ERR:").take(60)}）。"
                return@seatCall
            }
            ownList = SeatApi.parseOwnReservations(text)
            message = if (ownList.isEmpty()) "还没有未生效/已生效/审核中的预约记录。" else null
        }
    }

    private fun cancelResv(r: OwnResv) {
        val body = org.json.JSONObject().put("uuid", r.uuid).toString()
        seatCall(SeatApi.deleteReservePath(r.uuid), body) { text ->
            val (code, msg) = SeatApi.parseResult(text)
            message = if (code == 0) "已取消：${r.targetName}" else "取消失败：${msg.ifBlank { text.take(80) }}"
            loadMine()
        }
    }

    /** 一键预约：挑第一个预设时段整段空闲的座位直接提交 */
    private fun quickReserve(room: SeatRoomRef, targetDate: String) {
        val parts = preset.split("-")
        val pb = parts.getOrNull(0).orEmpty()
        val pe = parts.getOrNull(1).orEmpty()
        if (pb.isBlank() || pe.isBlank() || pb >= pe) { presetDialog = true; return }
        if (targetDate == SeatApi.today() &&
            SeatApi.toMin(pb) <= SeatApi.toMin(SeatApi.wallClockHm(System.currentTimeMillis()))
        ) {
            resvMsg = "预设开始时间 $pb 已经过了：要么改约明天，要么把预设改晚一点。"
            return
        }
        val now = if (targetDate == SeatApi.today()) System.currentTimeMillis() else 0L
        val seat = seatsState.firstOrNull { SeatApi.freeDuring(it, pb, pe, now) }
        if (seat == null) {
            val dayLabel = when (targetDate) {
                SeatApi.today() -> "今天"
                SeatApi.allowedDates().getOrNull(1)?.first -> "明天"
                else -> targetDate
            }
            resvMsg = "$dayLabel $pb~${pe} 没有整段空闲的座位了。"
            return
        }
        val day = SeatApi.dashDate(targetDate)
        resving = true
        resvMsg = null
        fun post(acc: String) {
            val body = SeatApi.reserveBody(acc, seat.devId, SeatApi.stamp(day, pb), SeatApi.stamp(day, pe))
            seatCall(SeatApi.reservePostPath(), body) { text ->
                resving = false
                val (code, msg) = SeatApi.parseResult(text)
                if (code == 0) {
                    resvMsg = null
                    successMsg = "座位 ${seat.sn}：$pb-$pe"
                    refreshSeatsSilent(room)
                    val bMs = SeatApi.stampMillis(day, pb)
                    if (bMs > 0L) {
                        com.shu.qusthelper.reminder.SeatReminder.schedule(
                            this, room.name, seat.sn, bMs, SeatApi.stampMillis(day, pe)
                        )
                    }
                } else {
                    resvMsg = when {
                        text.startsWith("EMPTY_HTTP_") -> "预约失败：服务端无响应(HTTP ${text.removePrefix("EMPTY_HTTP_")})"
                        else -> "预约失败：${msg.ifBlank { text.take(80) }}"
                    }
                }
            }
        }
        val cached = accNo
        if (cached != null) post(cached)
        else seatCall(SeatApi.userInfoPath()) { text ->
            val acc = SeatApi.parseAccNo(text)
            if (acc == null) {
                resving = false
                resvMsg = "拿不到登录用户编号，先登录/刷新一次。"
            } else {
                accNo = acc
                SeatSessionBridge.pullFromWebView(
                    getSharedPreferences("qust", MODE_PRIVATE), SeatApi.parseLogonName(text)
                )
                post(acc)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val prefs = getSharedPreferences("qust", MODE_PRIVATE)
        SeatSessionBridge.pushIfNoTicket(prefs)
        if (needLogin || roomsState.isEmpty()) loadRooms()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)

        super.onDestroy()
    }
}

/** 座位状态的颜色（列表文字用） */
private fun stateColor(state: SeatState): Color = when (state) {
    SeatState.FREE -> Color(0xFF2E7D32)
    SeatState.TAKEN -> Color(0xFFF9A825)
    SeatState.PARTIAL -> Color(0xFF7CB342)
    SeatState.SOLD_OUT -> Color(0xFFEF6C00)
    SeatState.CLOSED -> Color(0xFF9E9E9E)
}

/** 一行时间：标签 + 小时拨轮 : 分钟拨轮（小时一小时一档，分钟一分钟一档） */
@Composable
private fun TimeRow(label: String, value: String, hourMin: Int, hourMax: Int, onValue: (String) -> Unit) {
    val hh = value.take(2).toIntOrNull()?.coerceIn(hourMin, hourMax) ?: hourMin
    val mm = value.takeLast(2).toIntOrNull()?.coerceIn(0, 59) ?: 0
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(48.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            MiniPicker(hh, hourMin, hourMax, pad = true) { onValue(String.format(java.util.Locale.CHINA, "%02d:%02d", it, mm)) }
            Text(":", fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
            MiniPicker(mm, 0, 59, pad = true) { onValue(String.format(java.util.Locale.CHINA, "%02d:%02d", hh, it)) }
        }
        Spacer(Modifier.weight(1f))
    }
}

/** 单个数字拨轮：数字 22sp、分钟两位补零。
 * 注意：NumberPicker 的监听器在 factory 里只注册一次，闭包会捕获第一次组合时的回调 ——
 * 直接调 onPick 会在「先改小时再改分钟」时把小时重置回旧值（新建时段第二行必现）。
 * 必须用 rememberUpdatedState 让监听器永远调最新回调。 */
@Composable
private fun MiniPicker(value: Int, min: Int, max: Int, pad: Boolean = false, onPick: (Int) -> Unit) {
    val currentOnPick by rememberUpdatedState(onPick)
    AndroidView(
        modifier = Modifier.width(84.dp).height(148.dp),
        factory = { ctx ->
            android.widget.NumberPicker(ctx).apply {
                this.minValue = min
                this.maxValue = max
                wrapSelectorWheel = true
                this.value = value.coerceIn(min, max)
                descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                if (pad) setFormatter { String.format(java.util.Locale.CHINA, "%02d", it) }
                // NumberPicker.setTextSize 单位是像素：换算成 18sp，跟上面时段数字同一量级
                runCatching { setTextSize(18f * ctx.resources.displayMetrics.scaledDensity) }
                runCatching {
                    (getChildAt(0) as? android.widget.EditText)?.setTypeface(android.graphics.Typeface.DEFAULT_BOLD)
                }
                runCatching { selectionDividerHeight = (2.5f * ctx.resources.displayMetrics.density).toInt() }
                setOnValueChangedListener { _, _, nv -> currentOnPick(nv) }
            }
        },
        update = { it.value = value.coerceIn(min, max) }
    )
}

/** 图例小项 */
@Composable
private fun mapLegend(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).background(color, RoundedCornerShape(3.dp)))
        Spacer(Modifier.width(4.dp))
        Text(label, fontSize = 10.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 相邻坐标间距的中位数（近似官方图里的行列格子大小） */
private fun medianGap(values: List<Float>): Float {
    val sorted = values.distinct().sorted()
    if (sorted.size < 2) return 0f
    val gaps = (1 until sorted.size).map { sorted[it] - sorted[it - 1] }.filter { it > 0f }.sorted()
    if (gaps.isEmpty()) return 0f
    return gaps[gaps.size / 2]
}

/** 官方样式的座位图：圆角格子 + 座位号，绿/黄/黄绿/灰四色，点选座位。
 * 格子大小按行列数自适应：先按中位间距数出行列，再用可用宽高分配格子，
 * 保证格子互不重叠（大房间行数多时画布自动变高，外层可滚动）。 */
@Composable
private fun SeatMapCanvas(seats: List<SeatDot>, picked: SeatDot?, onPick: (SeatDot) -> Unit, favIds: Set<Int>) {
    val minX = seats.minOf { it.x }
    val maxX = seats.maxOf { it.x }
    val minY = seats.minOf { it.y }
    val maxY = seats.maxOf { it.y }
    val cellW = medianGap(seats.map { it.x }).takeIf { it > 0f } ?: ((maxX - minX) / 4f).coerceAtLeast(1f)
    val cellH = medianGap(seats.map { it.y }).takeIf { it > 0f } ?: ((maxY - minY) / 4f).coerceAtLeast(1f)
    val cols = ((maxX - minX) / cellW + 1f).coerceAtLeast(1f)
    val rows = ((maxY - minY) / cellH + 1f).coerceAtLeast(1f)
    // 画布高度按行数给（每行 38dp 起步），大房间地图更高但格子不挤
    val canvasH = (rows * 38f + 24f).coerceIn(320f, 1300f)
    var canvasSize by remember { mutableStateOf(Offset.Zero) }

    fun cellBox(w: Float, h: Float): Pair<Float, Float> {
        val slotW = (w - 24f) / cols
        val slotH = (h - 24f) / rows
        return (slotW.coerceIn(20f, 64f)) to (slotH.coerceIn(20f, 64f))
    }

    fun center(dot: SeatDot, bw: Float, bh: Float, w: Float, h: Float): Pair<Float, Float> {
        val slotW = (w - 24f) / cols
        val slotH = (h - 24f) / rows
        val cx = 12f + ((dot.x - minX) / cellW) * slotW + bw / 2
        val cy = 12f + ((dot.y - minY) / cellH) * slotH + bh / 2
        return cx to cy
    }

    Canvas(
        Modifier
            .fillMaxWidth()
            .height(canvasH.dp)
            .pointerInput(seats) {
                detectTapGestures { tap ->
                    if (canvasSize.x <= 0f) return@detectTapGestures
                    val (bw, bh) = cellBox(canvasSize.x, canvasSize.y)
                    val nearest = seats.minByOrNull { dot ->
                        val (cx, cy) = center(dot, bw, bh, canvasSize.x, canvasSize.y)
                        val dx = cx - tap.x
                        val dy = cy - tap.y
                        dx * dx + dy * dy
                    }
                    nearest?.let(onPick)
                }
            }
    ) {
        canvasSize = Offset(size.width, size.height)
        val w = size.width
        val h = size.height
        val (bw, bh) = cellBox(w, h)
        val paint = android.graphics.Paint().apply {
            isAntiAlias = true
            textAlign = android.graphics.Paint.Align.CENTER
            color = android.graphics.Color.WHITE
            isFakeBoldText = true
        }
        seats.forEach { dot ->
            val (cx, cy) = center(dot, bw, bh, w, h)
            val selected = picked?.devId == dot.devId
            val color = when {
                selected -> Color(0xFF1565C0)
                dot.state == SeatState.FREE -> Color(0xFF66BB6A)
                dot.state == SeatState.PARTIAL -> Color(0xFF9CCC65)
                dot.state == SeatState.TAKEN -> Color(0xFFF9A825)
                dot.state == SeatState.SOLD_OUT -> Color(0xFFEF6C00)
                else -> Color(0xFFBDBDBD)
            }
            drawRoundRect(
                color = color,
                topLeft = Offset(cx - bw / 2, cy - bh / 2),
                size = Size(bw, bh),
                cornerRadius = CornerRadius(bw * 0.18f, bw * 0.18f)
            )
            if (favIds.contains(dot.devId)) {
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(cx - bw / 2, cy - bh / 2),
                    size = Size(bw, bh),
                    cornerRadius = CornerRadius(bw * 0.18f, bw * 0.18f),
                    style = Stroke(width = 2.5.dp.toPx())
                )
            }
            val label = dot.sn.substringAfterLast('-', dot.sn)
            // 三位数座位号按格子缩小字号，避免数字溢出到相邻格子上（文理阅览室 236 座必现）
            paint.textSize = (minOf(bw, bh) * (if (label.length >= 3) 0.55f else 0.72f)).coerceIn(9f, 26f)
            drawContext.canvas.nativeCanvas.drawText(
                label, cx, cy - (paint.descent() + paint.ascent()) / 2, paint
            )
            if (favIds.contains(dot.devId)) {
                paint.textSize = (minOf(bw, bh) * 0.42f).coerceIn(9f, 16f)
                paint.color = android.graphics.Color.rgb(255, 214, 0)
                drawContext.canvas.nativeCanvas.drawText(
                    "★", cx + bw * 0.30f, cy - bh * 0.20f, paint
                )
                paint.color = android.graphics.Color.WHITE
            }
        }
    }
}

/** 时段明细的颜色：空闲绿 / 已约黄 / 部分黄绿 / 已过灰 */
private fun segColor(kind: SegKind): Color = when (kind) {
    SegKind.FREE -> Color(0xFF66BB6A)
    SegKind.RESERVED -> Color(0xFFF9A825)
    SegKind.PARTIAL -> Color(0xFF9CCC65)
    SegKind.PAST -> Color(0xFFBDBDBD)
}
