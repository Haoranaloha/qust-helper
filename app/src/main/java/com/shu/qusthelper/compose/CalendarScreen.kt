package com.shu.qusthelper.compose

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class CalendarUiState(
    val loading: Boolean = false,
    val entries: List<CalendarEntry> = emptyList(),
    val imageUrl: String? = null,
    val image: android.graphics.Bitmap? = null,
    val message: String? = null,
    val selectedTitle: String = ""
)

/**
 * 校历页：直接显示教务处那张校历图，支持双指缩放。
 * 数据是静态网页，不需要登录。
 */
@Composable
fun CalendarScreen(
    state: CalendarUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onPick: (CalendarEntry) -> Unit,
    onSave: () -> Unit = {}
) {
    var fullscreen by remember { mutableStateOf(false) }
    var scale by remember { mutableStateOf(1f) }
    var offsetX by remember { mutableStateOf(0f) }
    var offsetY by remember { mutableStateOf(0f) }
    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        scale = (scale * zoomChange).coerceIn(1f, 5f)
        if (scale > 1f) {
            offsetX += panChange.x
            offsetY += panChange.y
        } else {
            offsetX = 0f
            offsetY = 0f
        }
    }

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
                Text(
                    "校历", fontSize = 20.sp, fontWeight = FontWeight.Bold
                )
                Text(
                    state.selectedTitle.ifEmpty { "来自教务处 · 双指可缩放" },
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            IconButton(onClick = onRefresh, enabled = !state.loading) {
                if (state.loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Icon(Icons.Filled.Refresh, "刷新")
            }
        }

        state.message?.let {
            Text(
                it, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.error,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)
            )
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            val bmp = state.image
            when {
                state.loading && bmp == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                bmp == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        "还没取到校历图片\n点右上角刷新重试",
                        fontSize = 13.sp, textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                else -> {
                    val imageBitmap = remember(bmp) { bmp.asImageBitmap() }
                    Box(
                        Modifier.fillMaxSize()
                            .clip(RoundedCornerShape(0.dp))
                            .transformable(transformState),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            bitmap = imageBitmap,
                            contentDescription = "校历",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .pointerInput(state.imageUrl) {
                                    detectTapGestures(
                                        onTap = { fullscreen = true },
                                        onLongPress = { onSave() }
                                    )
                                }
                                .graphicsLayer(
                                    scaleX = scale, scaleY = scale,
                                    translationX = offsetX, translationY = offsetY
                                )
                        )
                    }
                }
            }
        }

        Text(
            "点图片全屏查看 · 长按保存到相册",
            fontSize = 10.5.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            textAlign = TextAlign.Center
        )

        val bmpForFull = state.image
        if (fullscreen && bmpForFull != null) {
            FullscreenCalendar(bmpForFull, onClose = { fullscreen = false }, onSave = onSave)
        }

        if (state.entries.size > 1) {
            Text(
                "往期校历",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, top = 4.dp)
            )
            LazyColumn(Modifier.heightIn(max = 140.dp).fillMaxWidth().padding(horizontal = 10.dp)) {
                items(state.entries) { e ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                            .clickable { onPick(e) }
                    ) {
                        Text(
                            e.title.replace("青岛科技大学", "").replace("校历", ""),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }
    }
}

/** 校历数据加载（不涉及登录） */
class CalendarLoader {

    suspend fun loadList(): List<CalendarEntry> = withContext(Dispatchers.IO) {
        val html = CalendarSource.fetchText(CalendarSource.LIST_URL) ?: return@withContext emptyList()
        CalendarSource.parseList(html)
    }

    suspend fun loadImage(entry: CalendarEntry): Pair<String?, android.graphics.Bitmap?> =
        withContext(Dispatchers.IO) {
            val detail = CalendarSource.fetchText(entry.url) ?: return@withContext null to null
            val imgUrl = CalendarSource.parseImageUrl(detail, entry.url) ?: return@withContext null to null
            val bytes = CalendarSource.fetchBytes(imgUrl) ?: return@withContext imgUrl to null
            imgUrl to BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }
}

/** 全屏看校历（可继续双指放大） */
@Composable
private fun FullscreenCalendar(bitmap: android.graphics.Bitmap, onClose: () -> Unit, onSave: () -> Unit) {
    var scale by remember { mutableStateOf(1f) }
    var dx by remember { mutableStateOf(0f) }
    var dy by remember { mutableStateOf(0f) }
    val state = rememberTransformableState { zoom, pan, _ ->
        scale = (scale * zoom).coerceIn(1f, 6f)
        if (scale > 1f) { dx += pan.x; dy += pan.y } else { dx = 0f; dy = 0f }
    }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black)) {
            val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
            Image(
                bitmap = imageBitmap,
                contentDescription = "校历全屏",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
                    .transformable(state)
                    .graphicsLayer(scaleX = scale, scaleY = scale, translationX = dx, translationY = dy)
            )
            Row(
                Modifier.align(Alignment.TopEnd).padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilledTonalButton(onClick = onSave, contentPadding = PaddingValues(horizontal = 12.dp)) {
                    Text("保存", fontSize = 12.sp)
                }
                FilledTonalButton(onClick = onClose, contentPadding = PaddingValues(horizontal = 12.dp)) {
                    Text("关闭", fontSize = 12.sp)
                }
            }
        }
    }
}

/** 把校历图存进相册（Android 10+ 走 MediaStore，不需要权限） */
object CalendarSaver {

    fun save(context: android.content.Context, bitmap: android.graphics.Bitmap, fileName: String): String? {
        return try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(
                        android.provider.MediaStore.Images.Media.RELATIVE_PATH,
                        android.os.Environment.DIRECTORY_PICTURES + "/小勤爱学习"
                    )
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return null
                resolver.openOutputStream(uri)?.use { out ->
                    bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
                } ?: return null
                uri.toString()
            } else {
                val dir = java.io.File(
                    context.getExternalFilesDir(android.os.Environment.DIRECTORY_PICTURES), "xiaoqin"
                )
                dir.mkdirs()
                val f = java.io.File(dir, fileName)
                java.io.FileOutputStream(f).use { out ->
                    bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
                }
                f.absolutePath
            }
        } catch (_: Exception) {
            null
        }
    }
}
