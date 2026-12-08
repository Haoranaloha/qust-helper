package com.shu.qusthelper.compose

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
class ElectricityLedgerActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ledger = ElectricityLedger(this)
        val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault())
        setContent {
            var unit by rememberSaveable { mutableStateOf(ElectricityUnit.YUAN) }
            var amount by rememberSaveable(unit) { mutableStateOf("") }
            var limit by rememberSaveable(unit) { mutableStateOf(ledger.threshold(unit)?.toPlainString().orEmpty()) }
            var feedback by remember(unit) { mutableStateOf("") }
            var revision by remember { mutableIntStateOf(0) }
            var confirmDelete by remember { mutableStateOf(false) }
            val history = remember(unit, revision) { ledger.history(unit) }
            val threshold = remember(unit, revision) { ledger.threshold(unit) }
            val change = remember(unit, revision) { ledger.change(unit) }
            val low = remember(unit, revision) { ledger.isLow(unit) }
            val focus = LocalFocusManager.current
            QustTheme {
                Scaffold(topBar = { TopAppBar(title = { Text("宿舍电费 · 手动记录") }, navigationIcon = {
                    TextButton(onClick = { finish() }) { Text("返回") }
                }) }) { padding ->
                    LazyColumn(Modifier.fillMaxSize().padding(padding).imePadding(), contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        item { Text("仅手动录入本宿舍电费的剩余金额或剩余电量。本机保存，不读取账号、不充值。元与度分别记录，不换算；不要填一卡通或空调余额。") }
                        item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ElectricityUnit.entries.forEach { choice ->
                                FilterChip(unit == choice, { unit = choice }, { Text(if (choice == ElectricityUnit.YUAN) "金额（元）" else "电量（度）") })
                            }
                        } }
                        item { Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(history.firstOrNull()?.let { "最近记录：${it.value.toPlainString()} ${unit.label}" } ?: "尚无${unit.label}记录")
                            Text(change?.let {
                                val sign = if (it.signum() > 0) "+" else ""
                                "较上次：$sign${it.toPlainString()} ${unit.label}（余额变化，不是用量）"
                            } ?: "同单位至少两条记录才可比较趋势")
                            if (low) Text("低余额提示：最近记录不高于 ${threshold?.toPlainString()} ${unit.label}", color = MaterialTheme.colorScheme.error)
                            else Text(threshold?.let { "当前提示线：${it.toPlainString()} ${unit.label}" } ?: "未设置低余额提示线")
                        } } }
                        item { OutlinedTextField(amount, { amount = it.take(16) }, Modifier.fillMaxWidth(), singleLine = true,
                            label = { Text("剩余值（${unit.label}）") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)) }
                        item { Button(onClick = {
                            focus.clearFocus()
                            if (ledger.record(unit, amount)) { feedback = "已保存本机记录"; amount = ""; revision++ }
                            else feedback = "未保存：请输入有效数字（最多三位小数），不要带单位"
                        }) { Text("记一笔") } }
                        item { OutlinedTextField(limit, { limit = it.take(16) }, Modifier.fillMaxWidth(), singleLine = true,
                            label = { Text("低余额提示线（${unit.label}，留空关闭）") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)) }
                        item { TextButton(onClick = {
                            focus.clearFocus()
                            if (ledger.setThreshold(unit, limit)) { feedback = "已更新提示线"; revision++ }
                            else feedback = "未更新：提示线须为非负数字（最多三位小数）"
                        }) { Text("保存提示线") } }
                        if (feedback.isNotBlank()) item { Text(feedback) }
                        item { Text("余额历史 · ${unit.label}（最近 365 笔）", style = MaterialTheme.typography.titleMedium) }
                        itemsIndexed(history) { index, entry ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${formatter.format(Instant.ofEpochMilli(entry.at))}  ·  ${entry.value.toPlainString()} ${unit.label}")
                                if (index == 0) TextButton(onClick = { confirmDelete = true }) { Text("撤销最近一笔") }
                            }
                        }
                    }
                }
                if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false },
                    title = { Text("撤销最近一笔${unit.label}记录？") }, confirmButton = {
                        TextButton(onClick = {
                            feedback = if (ledger.deleteLatest(unit)) { revision++; "已撤销" } else "撤销失败"
                            confirmDelete = false
                        }) { Text("撤销") }
                    }, dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("保留") } })
            }
        }
    }
}
