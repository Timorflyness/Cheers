package com.lihuan.bili.ui.components

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import com.lihuan.bili.ui.theme.AppText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 全局看图器状态：任何地方点开图片都往这里塞，AppRoot 负责把浮层画出来。 */
object ImageViewer {
    var urls by mutableStateOf<List<String>>(emptyList())
        private set
    var startIndex by mutableIntStateOf(0)
        private set
    var visible by mutableStateOf(false)
        private set

    fun open(list: List<String>, start: Int = 0) {
        val clean = list.filter { it.isNotBlank() }
        if (clean.isEmpty()) return
        urls = clean
        startIndex = start.coerceIn(0, clean.size - 1)
        visible = true
    }

    fun close() {
        visible = false
        urls = emptyList()
    }
}

@Composable
fun ImageViewerHost() {
    if (!ImageViewer.visible) return
    val urls = ImageViewer.urls
    if (urls.isEmpty()) return
    val context = LocalContext.current
    val pager = rememberPagerState(initialPage = ImageViewer.startIndex) { urls.size }

    BackHandler(enabled = true) { ImageViewer.close() }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxSize(),
            beyondViewportPageCount = 1,
        ) { page ->
            ViewerImage(
                url = urls[page],
                onTap = { ImageViewer.close() },
                onLongPress = { saveImageToGallery(context, urls[page]) },
            )
        }
        if (urls.size > 1) {
            BasicText(
                "${pager.currentPage + 1} / ${urls.size}",
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 14.dp),
                style = AppText.numbers(12f).copy(color = Color.White.copy(alpha = 0.9f)),
            )
        }
        BasicText(
            "长按保存图片",
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 34.dp),
            style = AppText.normal(11.5f, FontWeight.Medium).copy(color = Color.White.copy(alpha = 0.65f)),
        )
    }
}

@Composable
private fun ViewerImage(url: String, onTap: () -> Unit, onLongPress: () -> Unit) {
    var scale by remember(url) { mutableFloatStateOf(1f) }
    var offset by remember(url) { mutableStateOf(Offset.Zero) }
    AsyncImage(
        model = ImageRequest.Builder(LocalContext.current).data(url).build(),
        contentDescription = null,
        contentScale = ContentScale.Fit,
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(url) {
                detectTapGestures(
                    onTap = { onTap() },
                    onLongPress = { onLongPress() },
                )
            }
            .pointerInput(url) {
                // 只处理双指缩放；单指在 1x 时完全不消费事件，左右滑才能交给 Pager 翻页
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.count { it.pressed }
                        if (pressed >= 2) {
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            val next = (scale * zoomChange).coerceIn(1f, 4f)
                            if (scale > 1.05f || next > 1.05f) {
                                offset += panChange
                                event.changes.forEach { it.consume() }
                            }
                            scale = next
                            if (scale <= 1.01f) offset = Offset.Zero
                        } else if (pressed == 1 && scale > 1.05f) {
                            offset += event.changes.first().positionChange()
                            event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
    )
}

/** 把网络图下载下来写进系统相册（Android 10+ 走 MediaStore，不需要任何权限）。 */
private fun saveImageToGallery(context: Context, url: String) {
    kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
        val bitmap: Bitmap = runCatching {
            val request = ImageRequest.Builder(context).data(url).size(1600).build()
            context.imageLoader.execute(request).drawable?.toBitmap()
                ?: error("empty drawable")
        }.getOrNull() ?: return@launch
        val saved = runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "cheers_${System.currentTimeMillis()}.jpg")
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Cheers")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@runCatching false
            resolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 94, out)
            }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            true
        }.getOrDefault(false)
        withContext(Dispatchers.Main) {
            Toast.makeText(
                context,
                if (saved) "已保存到相册" else "保存失败，请截图留存",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }
}
