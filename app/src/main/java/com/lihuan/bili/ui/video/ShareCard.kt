package com.lihuan.bili.ui.video

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.content.FileProvider
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.lihuan.bili.data.Net
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

/**
 * 视频分享图：一张 1080×1440 的竖版卡，封面铺底做模糊背景，
 * 中间大封面 + 标题 + UP + 数据，底部二维码。比原来只丢一条链接体面得多。
 */
object ShareCard {

    private const val W = 1080
    private const val H = 1440
    private const val ACCENT = 0xFFFB7299.toInt()

    fun link(bvid: String): String = "https://www.bilibili.com/video/$bvid"

    /** 分享文案：有标题就带上标题，没有就退回链接 */
    fun caption(bvid: String, title: String, upName: String): String =
        captionOf(title, upName, link(bvid))

    /** 动态 / 视频共用：链接由调用方给（视频是 video/<bv>，动态是 t.bilibili.com/<id>） */
    fun captionOf(title: String, upName: String, url: String): String {
        if (title.isBlank()) return url
        val who = if (upName.isBlank()) "" else " · $upName"
        return "这条动态值得一看：\n《$title》$who\n$url"
    }

    private fun mmss(sec: Long): String {
        val s = sec.coerceAtLeast(0L)
        val m = s / 60
        val r = s % 60
        return if (m >= 60) {
            String.format(Locale.CHINA, "%d:%02d:%02d", m / 60, m % 60, r)
        } else {
            String.format(Locale.CHINA, "%d:%02d", m, r)
        }
    }

    private fun count(v: Long): String = when {
        v >= 100_000_000L -> String.format(Locale.CHINA, "%.1f亿", v / 100_000_000.0)
        v >= 10_000L -> String.format(Locale.CHINA, "%.1f万", v / 10_000.0)
        v > 0L -> v.toString()
        else -> "0"
    }

    /** 拉封面：带 Referer，不然 B 站图床直接 403 */
    private suspend fun coverBitmap(url: String): Bitmap? {
        if (url.isBlank()) return null
        val bytes = runCatching { Net.bytes(url, "https://www.bilibili.com/") }.getOrDefault(ByteArray(0))
        if (bytes.isEmpty()) return null
        return runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
    }

    /** 等比铺满再居中裁掉多余部分 */
    private fun centerCrop(src: Bitmap, w: Int, h: Int): Bitmap {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val scale = maxOf(w.toFloat() / src.width, h.toFloat() / src.height)
        val dw = src.width * scale
        val dh = src.height * scale
        val left = (w - dw) / 2f
        val top = (h - dh) / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(src, null, RectF(left, top, left + dw, top + dh), paint)
        return out
    }

    /** 先缩到几十像素再拉大：就是一层便宜的毛玻璃 */
    private fun softBlur(src: Bitmap, w: Int, h: Int): Bitmap {
        val smallW = 36
        val smallH = (smallW * h / w.toFloat()).toInt().coerceAtLeast(8)
        val small = Bitmap.createScaledBitmap(src, smallW, smallH, true)
        return Bitmap.createScaledBitmap(small, w, h, true)
    }

    private fun qrBitmap(text: String, size: Int): Bitmap? = runCatching {
        val hints = mapOf(
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.MARGIN to 1,
        )
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        for (x in 0 until size) {
            for (y in 0 until size) {
                bmp.setPixel(x, y, if (matrix.get(x, y)) Color.BLACK else Color.WHITE)
            }
        }
        bmp
    }.getOrNull()

    /** 按字符折行，最多 maxLines 行，超了换省略号 */
    private fun wrap(text: String, paint: Paint, maxWidth: Float, maxLines: Int): List<String> {
        val out = ArrayList<String>()
        var line = StringBuilder()
        for (ch in text) {
            if (ch == '\n') {
                out.add(line.toString())
                line = StringBuilder()
                if (out.size >= maxLines) break
                continue
            }
            val test = line.toString() + ch
            if (paint.measureText(test) > maxWidth && line.isNotEmpty()) {
                out.add(line.toString())
                line = StringBuilder().append(ch)
                if (out.size >= maxLines) break
            } else {
                line.append(ch)
            }
        }
        if (out.size < maxLines && line.isNotEmpty()) out.add(line.toString())
        if (out.isNotEmpty()) {
            // 还有没塞下的，最后一行末尾补省略号
            val joined = out.joinToString("")
            if (joined.length < text.replace("\n", "").length) {
                val last = out[out.size - 1]
                out[out.size - 1] = if (last.length > 1) last.dropLast(1) + "…" else last + "…"
            }
        }
        return out
    }

    /**
     * 画卡并落盘。失败返回 null（没网、没封面也能画，只是背景是纯色），
     * 调用方拿到文件后弹预览或直接分享。
     *
     * 动态（图文）也能用同一张卡：传 linkUrl + footerTip + statsText，
     * 二维码和底部那行文字就指向动态地址，不再硬编码成视频链接。
     */
    suspend fun build(
        context: Context,
        bvid: String,
        title: String,
        cover: String,
        upName: String,
        views: Long,
        danmaku: Long,
        durationSec: Long,
        pubDate: Long,
        linkUrl: String = "",
        footerTip: String = "",
        statsText: String = "",
        fileKey: String = "",
    ): File? = runCatching {
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val pad = 56f

        // 背景：封面模糊 + 压暗 + 底部渐黑
        val coverBmp = coverBitmap(cover)
        if (coverBmp != null) {
            canvas.drawBitmap(softBlur(centerCrop(coverBmp, W, H), W, H), 0f, 0f, null)
        } else {
            canvas.drawColor(0xFF17171A.toInt())
        }
        val scrim = Paint()
        scrim.color = 0x99000000.toInt()
        canvas.drawRect(0f, 0f, W.toFloat(), H.toFloat(), scrim)
        val grad = Paint().apply {
            shader = LinearGradient(
                0f, H * 0.42f, 0f, H.toFloat(),
                intArrayOf(0x00000000, 0xE6101012.toInt(), 0xFF101012.toInt()),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, H * 0.42f, W.toFloat(), H.toFloat(), grad)

        // 顶部标识
        val markBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ACCENT }
        canvas.drawRoundRect(RectF(pad, pad, pad + 46f, pad + 46f), 14f, 14f, markBg)
        val markText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 28f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText("B", pad + 15f, pad + 34f, markText)
        val brand = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 30f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText("哔哩哔哩", pad + 62f, pad + 34f, brand)
        val brandSub = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xB3FFFFFF.toInt()
            textSize = 24f
        }
        canvas.drawText("Cheers", pad + 62f + brand.measureText("哔哩哔哩") + 14f, pad + 34f, brandSub)

        // 封面：16:9 大图，圆角 + 一圈半透明白边
        val coverTop = pad + 96f
        val coverW = W - pad * 2
        val coverH = coverW * 9f / 16f
        val coverRect = RectF(pad, coverTop, pad + coverW, coverTop + coverH)
        canvas.save()
        val clip = Path().apply { addRoundRect(coverRect, 26f, 26f, Path.Direction.CW) }
        canvas.clipPath(clip)
        if (coverBmp != null) {
            canvas.drawBitmap(centerCrop(coverBmp, coverW.toInt(), coverH.toInt()), pad, coverTop, null)
        } else {
            canvas.drawRect(coverRect, Paint().apply { color = 0xFF232327.toInt() })
        }
        canvas.restore()
        canvas.drawRoundRect(
            RectF(pad + 1f, coverTop + 1f, pad + coverW - 1f, coverTop + coverH - 1f),
            26f, 26f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2f
                color = 0x33FFFFFF
            },
        )

        // 标题
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 50f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        var y = coverTop + coverH + 74f
        val titleLines = wrap(title.ifBlank { "这条视频正在等我一起看" }, titlePaint, W - pad * 2, 3)
        titleLines.forEach { line ->
            canvas.drawText(line, pad, y, titlePaint)
            y += 66f
        }

        // UP 名 + 日期
        y += 8f
        val upPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFE6FFFFFF.toInt()
            textSize = 28f
        }
        val datePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x8AFFFFFF.toInt()
            textSize = 24f
        }
        val upLabel = upName.ifBlank { "未知 UP 主" }
        canvas.drawText(upLabel, pad, y, upPaint)
        val upW = upPaint.measureText(upLabel)
        canvas.drawText(" · ", pad + upW, y, datePaint)
        canvas.drawText(pubDateLabel(pubDate), pad + upW + datePaint.measureText(" · "), y, datePaint)

        // 数据
        val statPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x99FFFFFF.toInt()
            textSize = 25f
        }
        y += 46f
        val stats = if (statsText.isNotBlank()) {
            statsText
        } else buildString {
            append("▶ ${count(views)}")
            append("   ·   ")
            append("弹幕 ${count(danmaku)}")
            if (durationSec > 0L) {
                append("   ·   ")
                append(mmss(durationSec))
            }
        }
        canvas.drawText(stats, pad, y, statPaint)

        val shareUrl = linkUrl.ifBlank { link(bvid) }

        // 底部：二维码 + 提示
        val dividerY = H - 258f
        canvas.drawLine(
            pad, dividerY, W - pad, dividerY,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                strokeWidth = 1.5f
                color = 0x26FFFFFF
            },
        )
        val qrSize = 176
        val qrTop = dividerY + 40f
        val qr = qrBitmap(shareUrl, qrSize)
        canvas.drawRoundRect(
            RectF(pad, qrTop, pad + qrSize + 20f, qrTop + qrSize + 20f),
            20f, 20f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE },
        )
        qr?.let { canvas.drawBitmap(it, pad + 10f, qrTop + 10f, null) }

        val tipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 30f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText(footerTip.ifBlank { "扫码看这条视频" }, pad + qrSize + 52f, qrTop + 56f, tipPaint)
        val tipSub = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x99FFFFFF.toInt()
            textSize = 23f
        }
        canvas.drawText(shareUrl.removePrefix("https://").removePrefix("http://"), pad + qrSize + 52f, qrTop + 104f, tipSub)
        canvas.drawText("长按识别二维码 · 分享自 Cheers", pad + qrSize + 52f, qrTop + 146f, tipSub)

        // 落盘
        val dir = File(context.filesDir, "share").apply { mkdirs() }
        // 只留最近 6 张，免得缓存目录越滚越大
        runCatching {
            dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(6)?.forEach { it.delete() }
        }
        val file = File(dir, "cheers-${fileKey.ifBlank { bvid }}-${System.currentTimeMillis()}.png")
        FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        file
    }.getOrNull()

    /** 调起系统分享：图片 + 文案一起给，能收图的就收图 */
    fun share(
        context: Context,
        file: File,
        bvid: String,
        title: String,
        upName: String,
        linkUrl: String = "",
    ) {
        val shareUrl = linkUrl.ifBlank { link(bvid) }
        val text = captionOf(title, upName, shareUrl)
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, text)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData = ClipData.newRawUri("share", uri)
            }
            context.startActivity(Intent.createChooser(intent, "分享"))
        }.onFailure {
            // 个别系统不认图片分享时退回纯文本，至少链接能发出去
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
            }
            runCatching { context.startActivity(Intent.createChooser(intent, "分享")) }
        }
    }

    /** 卡片底部那个日期：2026.12.6 */
    fun pubDateLabel(ts: Long): String {
        if (ts <= 0L) return ""
        val cal = java.util.Calendar.getInstance().apply {
            timeInMillis = if (ts < 10_000_000_000L) ts * 1000L else ts
        }
        val year = cal.get(java.util.Calendar.YEAR)
        if (year < 2000 || year > 2100) return ""
        return "${year}.${cal.get(java.util.Calendar.MONTH) + 1}.${cal.get(java.util.Calendar.DAY_OF_MONTH)}"
    }
}
