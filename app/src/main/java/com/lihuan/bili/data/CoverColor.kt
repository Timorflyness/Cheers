package com.lihuan.bili.data

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color

/**
 * 从封面里取一个能当主题色用的颜色。
 *
 * 做法很简单但够用：缩成小图、按 5 位量化统计色块、丢掉太黑太白太灰的，
 * 剩下的按"出现次数 × 饱和度"挑一个；再统一压一下明度，保证白字压在上面能看清。
 */
object CoverColor {
    fun from(bitmap: Bitmap): Color? {
        val small = if (bitmap.width > 48 || bitmap.height > 48) {
            Bitmap.createScaledBitmap(bitmap, 48, 48, false)
        } else bitmap
        val pixels = IntArray(small.width * small.height)
        small.getPixels(pixels, 0, small.width, 0, 0, small.width, small.height)

        val buckets = HashMap<Int, Int>()
        for (pixel in pixels) {
            val a = (pixel ushr 24) and 0xFF
            if (a < 200) continue
            val r = (pixel ushr 16) and 0xFF
            val g = (pixel ushr 8) and 0xFF
            val b = pixel and 0xFF
            val max = maxOf(r, g, b)
            val min = minOf(r, g, b)
            val light = (max + min) / 2
            val sat = if (max == min) 0 else (max - min) * 255 / (255 - kotlin.math.abs(max + min - 255))
            // 太黑、太白、太灰的颜色当主题色会很难看
            if (light < 30 || light > 232) continue
            if (sat < 55) continue
            val key = (r / 16 shl 8) or (g / 16 shl 4) or (b / 16)
            buckets[key] = (buckets[key] ?: 0) + 1
        }
        val best = buckets.maxByOrNull { (_, count) -> count } ?: return null
        val key = best.key
        val r = ((key shr 8) and 0xF) * 17
        val g = ((key shr 4) and 0xF) * 17
        val b = (key and 0xF) * 17
        return tune(r, g, b)
    }

    /** 把颜色压到"够深但不发黑"，白字/图标放上去对比度才够。 */
    private fun tune(r: Int, g: Int, b: Int): Color {
        val max = maxOf(r, g, b).coerceAtLeast(1)
        val scale = 190f / max
        val rr = (r * scale).toInt().coerceIn(0, 255)
        val gg = (g * scale).toInt().coerceIn(0, 255)
        val bb = (b * scale).toInt().coerceIn(0, 255)
        return Color(0xFF000000.toInt() or (rr shl 16) or (gg shl 8) or bb)
    }

    /** 设置页那一排预设色，顺手给用户几个不翻车的选择。 */
    val presets: List<Pair<String, Int>> = listOf(
        "B站粉" to 0xFFFB7299.toInt(),
        "天青" to 0xFF3C9DFF.toInt(),
        "紫罗兰" to 0xFF8A6BFF.toInt(),
        "薄荷" to 0xFF19B58C.toInt(),
        "落日橙" to 0xFFFF8A3D.toInt(),
        "胭脂" to 0xFFE0455E.toInt(),
        "石墨" to 0xFF5A6472.toInt(),
        "青柠" to 0xFF7CB342.toInt(),
    )
}
