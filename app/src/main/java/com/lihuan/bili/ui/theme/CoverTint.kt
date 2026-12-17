package com.lihuan.bili.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AColor
import android.graphics.drawable.BitmapDrawable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 封面主色当主题色（22.67）：
 * 进一条视频时把界面强调色临时换成封面里最能代表它的那一色，退出播放页还原用户自己选的主题色。
 * 取色完全在本地：解码一张 72px 的缩略图，找「够彩又不脏」的像素，再把饱和度和亮度夹到可用区间，
 * 避免出现发灰的色让按钮、进度条看不清。
 */
object CoverTint {
    /** null = 用用户自己设置的主题色 */
    var color by mutableStateOf<Color?>(null)
        private set

    private var job: Job? = null

    fun apply(context: Context, url: String, scope: CoroutineScope) {
        if (url.isBlank()) return
        job?.cancel()
        job = scope.launch(Dispatchers.IO) {
            val picked = runCatching {
                val result = context.imageLoader.execute(
                    ImageRequest.Builder(context)
                        .data(url)
                        .size(72, 72)
                        .allowHardware(false)
                        .build(),
                )
                val bmp = (result.drawable as? BitmapDrawable)?.bitmap ?: return@launch
                pick(bmp)
            }.getOrNull()
            if (picked != null) color = picked
        }
    }

    fun clear() {
        job?.cancel()
        color = null
    }

    private fun pick(src: Bitmap): Color {
        val small = Bitmap.createScaledBitmap(src, 18, 18, false)
        val hsv = FloatArray(3)
        var best = small.getPixel(small.width / 2, small.height / 2)
        var bestScore = -1f
        for (y in 0 until small.height) {
            for (x in 0 until small.width) {
                val p = small.getPixel(x, y)
                if (AColor.alpha(p) < 200) continue
                AColor.colorToHSV(p, hsv)
                // 灰、白、黑跳过：这类像素当主题色只会让界面发脏
                if (hsv[1] < 0.12f) continue
                val score = hsv[1] * (0.35f + hsv[2])
                if (score > bestScore) {
                    bestScore = score
                    best = p
                }
            }
        }
        AColor.colorToHSV(best, hsv)
        hsv[1] = hsv[1].coerceIn(0.34f, 0.78f)
        hsv[2] = hsv[2].coerceIn(0.62f, 0.82f)
        return Color(AColor.HSVToColor(hsv))
    }
}
