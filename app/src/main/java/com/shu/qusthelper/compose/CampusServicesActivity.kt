package com.shu.qusthelper.compose

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

@OptIn(ExperimentalMaterial3Api::class)
class CampusServicesActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContent {
            QustTheme {
                Scaffold(topBar = {
                    TopAppBar(title = { Text("校园生活") }, navigationIcon = {
                        TextButton(onClick = { finish() }) { Text("返回") }
                    })
                }) { padding ->
                    LazyColumn(
                        Modifier.fillMaxSize().padding(padding),
                        contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item { Text("服务由学校或设备运营方提供，本页不读取账单，也不会代下单或预约。", style = MaterialTheme.typography.bodySmall) }
                        item { SeatFavoritePanel() }
                        item {
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp)) {
                                    Text("宿舍电费与空调", style = MaterialTheme.typography.titleMedium)
                                    Text("学校说明校园一卡通可交电费；一卡通余额不等于宿舍电费余额。本页不读取余额，也不会充值。", style = MaterialTheme.typography.bodySmall)
                                    TextButton(onClick = { startActivity(Intent(this@CampusServicesActivity, ElectricityLedgerActivity::class.java)) }) { Text("手动记录宿舍电费") }
                                    TextButton(onClick = { openWeb(CampusServices.ELECTRICITY_GUIDE) }) { Text("学校一卡通与缴费说明") }
                                    Text("四方 21、26 号公寓中央空调的制冷余额另计，查余额和充值方式见后勤公告。", style = MaterialTheme.typography.bodySmall)
                                    TextButton(onClick = { openWeb(CampusServices.SIFANG_AC_GUIDE) }) { Text("四方中央空调余额说明") }
                                }
                            }
                        }
                        item {
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp)) {
                                    Text("学习通 · 官方入口", style = MaterialTheme.typography.titleMedium)
                                    Text("在官方页面或学习通 App 自行登录和操作。小勤不存学习通账号凭据，不读取课程或未读，不代作答或签到。", style = MaterialTheme.typography.bodySmall)
                                    TextButton(onClick = { openWeb(CampusServices.LEARNING_SCHOOL) }) { Text("青科大网络教学平台") }
                                    TextButton(onClick = { openWeb(CampusServices.LEARNING_WEB) }) { Text("学习通网页版") }
                                    TextButton(onClick = { openWeb(CampusServices.LEARNING_GUIDE) }) { Text("学校使用说明") }
                                }
                            }
                        }
                        items(CampusServices.entries, key = { it.provider }) { service ->
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(service.name, style = MaterialTheme.typography.titleMedium)
                                    Text(service.provider, color = MaterialTheme.colorScheme.primary)
                                    Text(service.detail, style = MaterialTheme.typography.bodyMedium)
                                    if (service.androidPackage == "com.xiaolian.prometheus") {
                                        TextButton(onClick = { startActivity(Intent(this@CampusServicesActivity, LaundryReminderActivity::class.java)) }) {
                                            Text("手动洗完提醒")
                                        }
                                    }
                                    if (service.provider == "青科大座位预约") {
                                        val firstRoom = CampusServices.sifangLibraryRooms.first()
                                        Text("四方图书馆 · 阅览室预约", style = MaterialTheme.typography.titleSmall)
                                        CampusServices.sifangLibraryRooms.forEach { room ->
                                            TextButton(onClick = {
                                                // 在 App 内打开学校官方页面（WebVPN 版）；白名单外的地址一律拦下
                                                startActivity(
                                                    Intent(this@CampusServicesActivity, OfficialSeatActivity::class.java)
                                                        .setData(android.net.Uri.parse(CampusServices.SIFANG_PERIODICALS))
                                                )
                                                if (room != firstRoom) Toast.makeText(this@CampusServicesActivity,
                                                    "请在学校预约页左侧选「$room」", Toast.LENGTH_LONG).show()
                                            }, modifier = Modifier.fillMaxWidth()) {
                                                Text(if (room == firstRoom) "$room · 在 App 内打开" else "$room · 到校方页面选择")
                                            }
                                        }
                                        TextButton(onClick = { openWeb(CampusServices.SIFANG_PERIODICALS) }) {
                                            Text("改用浏览器打开")
                                        }
                                        Text("打开的是学校官方页面（WebVPN 版），登录、选座、签到签退都在里面自己完成；App 只负责把页面装进来并守住域名，不代点预约、不做抢座。后三间没有独立直达链接，进去后在左侧「四方图书馆」下切换。", style = MaterialTheme.typography.bodySmall)
                                    }
                                    Row {
                                        if (service.openUrl != null) TextButton(onClick = { openService(service) }) {
                                            Text(if (service.androidPackage == null) "打开数智青科" else "打开官方应用")
                                        } else TextButton(onClick = {
                                            getSystemService(ClipboardManager::class.java)
                                                .setPrimaryClip(ClipData.newPlainText("小程序名称", service.provider))
                                            Toast.makeText(this@CampusServicesActivity, "已复制，在微信搜索中粘贴", Toast.LENGTH_SHORT).show()
                                        }) { Text("复制小程序名称") }
                                        service.guideUrl?.let { url -> TextButton(onClick = { openWeb(url) }) { Text("预约规则") } }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun SeatFavoritePanel() {
        val prefs = remember { getSharedPreferences("qust", MODE_PRIVATE) }
        var selected by remember { mutableStateOf(SeatFavorites.restore(prefs.getString("seat_favorites", null))) }
        var expanded by remember { mutableStateOf(false) }
        val step = with(LocalDensity.current) { 48.dp.toPx() }
        fun save(values: List<String>) {
            selected = values
            prefs.edit().putString("seat_favorites", values.joinToString("|")).apply()
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text("座位场馆收藏", style = MaterialTheme.typography.titleMedium)
                Text("仅本机收藏，不显示实时空位；预约须在学校系统完成。", style = MaterialTheme.typography.bodySmall)
                selected.forEachIndexed { i, venue ->
                    key(venue) { Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(venue, Modifier.weight(1f))
                        Text("拖动", Modifier.pointerInput(venue, step) {
                            var offset = 0f
                            detectDragGesturesAfterLongPress(onDragStart = { offset = 0f }) { change, delta ->
                                change.consume()
                                offset += delta.y
                                while (kotlin.math.abs(offset) >= step) {
                                    val from = selected.indexOf(venue)
                                    val direction = if (offset > 0) 1 else -1
                                    val to = from + direction
                                    if (from < 0 || to !in selected.indices) { offset = 0f; break }
                                    save(SeatFavorites.move(selected, from, to))
                                    offset -= step * direction
                                }
                            }
                        }.padding(horizontal = 8.dp, vertical = 12.dp))
                        TextButton(onClick = { save(SeatFavorites.move(selected, i, i - 1)) }, enabled = i > 0) { Text("上移") }
                        TextButton(onClick = { save(selected - venue) }) { Text("移除") }
                    } }
                }
                TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "收起场馆" else "添加场馆收藏") }
                if (expanded) SeatFavorites.venues.filterNot { it in selected }.forEach { venue ->
                    TextButton(onClick = { save(selected + venue) }) { Text(venue) }
                }
            }
        }
    }

    private fun openService(service: CampusService) {
        val launch = service.androidPackage?.let(packageManager::getLaunchIntentForPackage)
        if (launch != null && runCatching { startActivity(launch) }.isSuccess) return
        service.openUrl?.let(::openWeb)
    }

    private fun openWeb(url: String) {
        if (runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.isFailure) {
            Toast.makeText(this, "无法打开链接，请检查是否安装了浏览器", Toast.LENGTH_SHORT).show()
        }
    }
}
