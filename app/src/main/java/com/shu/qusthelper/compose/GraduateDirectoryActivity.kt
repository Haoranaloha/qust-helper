package com.shu.qusthelper.compose

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
class GraduateDirectoryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var year by rememberSaveable { mutableIntStateOf(GraduateDirectory.years.first()) }
            var query by rememberSaveable { mutableStateOf("") }
            var track by rememberSaveable { mutableStateOf("") }
            val matches = remember(year, query, track) {
                if (track.isEmpty()) GraduateDirectory.search(year, query) else GraduateDirectory.shortlisted(year, query, track)
            }
            QustTheme {
                Scaffold(topBar = { TopAppBar(title = { Text("研招目录") }, navigationIcon = {
                    TextButton(onClick = { finish() }) { Text("返回") }
                }) }) { padding ->
                    LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        item {
                            Text("本地精选索引，不是全国招生库。计划可调整，最终以招生单位为准。")
                            TextButton(onClick = { open(GraduateDirectory.CHSI) }) { Text("研招网 · 全国硕士专业目录") }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                GraduateDirectory.years.forEach { y -> FilterChip(year == y, { year = y }, { Text("$y 招生") }) }
                            }
                            OutlinedTextField(query, { query = it.take(80) }, label = { Text("院校 / 专业名称 / 代码") },
                                modifier = Modifier.fillMaxWidth(), singleLine = true)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("" to "全部", "0817" to "化工学硕", "085602" to "化工专硕").forEach { (value, label) ->
                                    FilterChip(track == value, { track = value }, { Text(label) })
                                }
                            }
                            Text("命中 ${matches.size} 条 · 按招生年份、关键词和专业方向筛选，不预测录取概率。")
                            if (matches.isEmpty()) Text("没有本地结果，可到研招网进一步按招生单位查询。")
                        }
                        items(matches) { entry ->
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text("${entry.school} · ${entry.year}", style = MaterialTheme.typography.titleMedium)
                                    Text(listOf(entry.code, entry.title).filter(String::isNotEmpty).joinToString("  "))
                                    Text(entry.plan, style = MaterialTheme.typography.bodySmall)
                                    TextButton(onClick = { open(entry.url) }) { Text("核对院校官方原件") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun open(url: String) {
        if (runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.isFailure)
            Toast.makeText(this, "当前设备无法打开网页", Toast.LENGTH_SHORT).show()
    }
}
