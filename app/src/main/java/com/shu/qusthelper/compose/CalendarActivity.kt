package com.shu.qusthelper.compose

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.compose.runtime.*
import kotlinx.coroutines.launch

/** 校历页（读教务处静态页，不需要登录） */
class CalendarActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val loader = CalendarLoader()

        setContent {
            QustTheme {
                var state by remember { mutableStateOf(CalendarUiState(loading = true)) }
                val scope = rememberCoroutineScope()

                suspend fun loadEntry(entry: CalendarEntry) {
                    state = state.copy(loading = true, message = null, selectedTitle = entry.title, image = null)
                    val (url, bmp) = loader.loadImage(entry)
                    state = state.copy(
                        loading = false,
                        imageUrl = url,
                        image = bmp,
                        message = if (bmp == null) "图片没加载出来，检查下网络" else null
                    )
                }

                suspend fun loadAll() {
                    state = state.copy(loading = true, message = null)
                    val list = loader.loadList()
                    if (list.isEmpty()) {
                        state = state.copy(loading = false, message = "没取到校历列表（教务处网站可能改版）")
                        return
                    }
                    state = state.copy(entries = list)
                    loadEntry(list.first())
                }

                LaunchedEffect(Unit) { loadAll() }

                CalendarScreen(
                    state = state,
                    onBack = { finish() },
                    onRefresh = { scope.launch { loadAll() } },
                    onPick = { e -> scope.launch { loadEntry(e) } },
                    onSave = {
                        val bmp = state.image
                        if (bmp == null) {
                            android.widget.Toast.makeText(this, "图还没加载出来", android.widget.Toast.LENGTH_SHORT).show()
                        } else {
                            val name = CalendarSource.imageFileName(state.selectedTitle, state.imageUrl)
                            val saved = CalendarSaver.save(this, bmp, name)
                            android.widget.Toast.makeText(
                                this,
                                if (saved != null) "已保存：$name（相册/小勤爱学习）" else "保存失败",
                                android.widget.Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                )
            }
        }
    }
}
