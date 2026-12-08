package com.shu.qusthelper.compose

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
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
import androidx.lifecycle.lifecycleScope
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import com.shu.qusthelper.RoomSort
import com.shu.qusthelper.RoomFilter
import com.shu.qusthelper.JwxtClient
import com.shu.qusthelper.Term
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

/**
 * 教室占用视图：选一个楼栋，看每间教室 1~5 大节哪几节有空。
 *
 * 数据来源就是教务的「空闲教室」接口：对同一个星期逐节查一次，
 * 某间教室出现在第 N 节的空闲名单里 → N 节空闲；没出现 → 那节被占用。
 */
@OptIn(ExperimentalMaterial3Api::class)
class RoomOccupancyActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        JwxtClient.appCtx = applicationContext

        setContent {
            QustTheme {
                val prefs = remember { getSharedPreferences("qust", android.content.Context.MODE_PRIVATE) }
                val user = remember { prefs.getString("user", "") ?: "" }
                val pass = remember { prefs.getString("pass", "") ?: "" }

                var loading by remember { mutableStateOf(false) }
                var status by remember { mutableStateOf<String?>(null) }
                var day by remember { mutableStateOf(1) }               // 1=周一
                var buildings by remember { mutableStateOf<List<String>>(emptyList()) }
                var selected by remember { mutableStateOf("") }
                // 教室 → 每周节的空闲布尔
                var table by remember { mutableStateOf<Map<String, List<Boolean>>>(emptyMap()) }
                val scope = rememberCoroutineScope()

                fun load(weekday: Int) {
                    if (user.isBlank() || pass.isBlank()) {
                        status = "还没绑定账号，请先到设置里登录"
                        return
                    }
                    loading = true
                    status = null
                    scope.launch {
                        val client = JwxtClient.shared(this@RoomOccupancyActivity.lifecycleScope)
                        client.setStoredPass(pass)
                        val err = withContext(Dispatchers.IO) { client.login(user, pass) }
                        if (err != null) {
                            loading = false
                            status = "登录失败：$err"
                            return@launch
                        }
                        val week = Term.current()
                        val result = withContext(Dispatchers.IO) {
                            val freePerSection = HashMap<Int, Set<String>>()
                            for (sec in 1..5) {
                                // jcd 是节次位图（1-2节=3、3-4节=12、5-6节=48、7-8节=192、9-10节=768），
                                // 直接把 1..5 传进去会查到第 1/2/3 节之类的错节次
                                val r = client.fetchFreeRooms(
                                    ScheduleRepo.currentWeek(), weekday.toString(), 3 shl ((sec - 1) * 2)
                                ).getOrNull() ?: continue
                                val arr: JSONArray = runCatching {
                                    org.json.JSONObject(r).optJSONArray("kbList")
                                        ?: org.json.JSONObject(r).optJSONArray("items")
                                }.getOrNull() ?: continue
                                val names = HashSet<String>()
                                for (i in 0 until arr.length()) {
                                    val o = arr.optJSONObject(i) ?: continue
                                    val n = o.optString("cdmc")
                                    if (n.isNotBlank() && RoomFilter.keep(n, o.optString("cdlbmc")))
                                        names.add(n)
                                }
                                freePerSection[sec] = names
                            }
                            freePerSection
                        }
                        loading = false
                        if (result.isEmpty()) {
                            status = "没取到空闲教室数据（可能放假或学期未开始）"
                            return@launch
                        }
                        val allRooms = result.values.flatten().distinct().sortedWith(RoomSort)
                        buildings = allRooms.mapNotNull { room ->
                            Regex("^(\\d+教|[^\\d]+)").find(room)?.groupValues?.get(1)
                        }.distinct().sorted()
                        if (selected.isBlank()) selected = buildings.firstOrNull() ?: ""
                        table = allRooms.associateWith { room ->
                            (1..5).map { sec -> result[sec]?.contains(room) == true }
                        }
                        status = "共 ${allRooms.size} 间教室有数据（第 ${week.xnm} 学期 · 第 ${ScheduleRepo.currentWeek()} 周）"
                    }
                }

                LaunchedEffect(Unit) { load(day) }

                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = { Text("教室占用", fontWeight = FontWeight.Bold) },
                            navigationIcon = { TextButton(onClick = { finish() }) { Text("返回") } },
                            actions = { TextButton(onClick = { load(day) }) { Text("刷新") } }
                        )
                    }
                ) { pad ->
                    Column(Modifier.padding(pad).fillMaxSize().padding(horizontal = 12.dp)) {
                        // 星期选择
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            (1..7).forEach { d ->
                                FilterChip(
                                    selected = day == d,
                                    onClick = { day = d; load(d) },
                                    label = {
                                        Text(
                                            listOf("一", "二", "三", "四", "五", "六", "日")[d - 1],
                                            fontSize = 11.sp
                                        )
                                    }
                                )
                            }
                        }
                        // 楼栋选择
                        if (buildings.isNotEmpty()) {
                            Text(
                                "楼栋",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                            )
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                buildings.forEach { b ->
                                    FilterChip(
                                        selected = selected == b,
                                        onClick = { selected = b },
                                        label = { Text(b, fontSize = 11.sp) }
                                    )
                                }
                            }
                        }

                        status?.let {
                            Text(
                                it, fontSize = 11.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 6.dp)
                            )
                        }

                        if (loading) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                            return@Column
                        }

                        // 表头
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Text("教室", fontSize = 11.sp, modifier = Modifier.width(96.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            (1..5).forEach { s ->
                                Text(
                                    "$s",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                            }
                        }

                        val rows = table.entries
                            .filter { selected.isEmpty() || it.key.startsWith(selected) }
                            .sortedBy { it.key }

                        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            items(rows) { (room, cells) ->
                                Row(
                                    Modifier.fillMaxWidth()
                                        .background(Color(0xFFF8FAFC), RoundedCornerShape(8.dp))
                                        .padding(vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        room,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.width(96.dp).padding(start = 6.dp)
                                    )
                                    cells.forEach { free ->
                                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                            Box(
                                                Modifier
                                                    .size(20.dp)
                                                    .background(
                                                        if (free) Color(0xFFDCFCE7) else Color(0xFFFEE2E2),
                                                        RoundedCornerShape(6.dp)
                                                    )
                                            )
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
