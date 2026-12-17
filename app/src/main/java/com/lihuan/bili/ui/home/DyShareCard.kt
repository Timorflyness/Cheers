package com.lihuan.bili.ui.home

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
import com.lihuan.bili.data.DouyinApi
import com.lihuan.bili.data.Net
import com.lihuan.bili.ui.video.ShareCard
import java.io.File
import java.io.FileOutputStream

/**
 * ★ 24.85：抖音分享卡片。
 *
 * 之前点「分享」只能发一段文字（标题 + 链接），微信里就是一坨灰字，很丑。
 * 这里合成一张 1080×1620 的竖版卡：封面铺底做模糊背景、中间大封面、标题、@作者、
 * 点赞/评论/收藏、底部二维码。分享时把这张图当图片发出去，链接同时塞进 EXTRA_TEXT ——
 * 能收图的 App（微信/QQ/朋友圈）直接显示封面，只认文字的就退回文案里的链接。
 */
object DyShareCard {

    private const val W = 1080
    private const val H = 1620
    private const val PAD = 56f
    private const val PINK = 0xFFFE2C55.toInt()
    private const val CYAN = 0xFF25F4EE.toInt()

    fun link(id: String): String = "https://www.douyin.com/video/$id"

    /** 分享文案：标题 + @作者 + 链接 */
    fun caption(post: DouyinApi.Post): String {
        val t = post.title.trim().ifBlank { "分享一条抖音视频" }
        val who = if (post.author.isBlank()) "" else "\n@${post.author}"
        return "$t$who\n${link(post.id)}"
    }

    private suspend fun coverBitmap(url: String): Bitmap? {
        if (url.isBlank()) return null
        val bytes = runCatching { Net.bytes(url, "https://www.douyin.com/") }.getOrDefault(ByteArray(0))
        if (bytes.isEmpty()) return null
        return runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
    }

    /** 等比铺满再居中裁 */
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

    /** 缩到几十像素再拉大：便宜的毛玻璃 */
    private fun softBlur(src: Bitmap, w: Int, h: Int): Bitmap {
        val sw = 36
        val sh = (sw * h / w.toFloat()).toInt().coerceAtLeast(8)
        val small = Bitmap.createScaledBitmap(src, sw, sh, true)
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

    /** 按字符折行，最多 maxLines 行，超了补省略号 */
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
            val joined = out.joinToString("")
            if (joined.length < text.replace("\n", "").length) {
                val last = out[out.size - 1]
                out[out.size - 1] = if (last.length > 1) last.dropLast(1) + "…" else last + "…"
            }
        }
        return out
    }

    /** 画卡并落盘；没封面也能画（背景纯色），失败返回 null */
    suspend fun build(ctx: Context, post: DouyinApi.Post): File? = runCatching {
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val coverBmp = coverBitmap(post.cover)

        // 背景：封面模糊 + 压暗 + 底部渐黑
        if (coverBmp != null) {
            canvas.drawBitmap(softBlur(centerCrop(coverBmp, W, H), W, H), 0f, 0f, null)
        } else {
            canvas.drawColor(0xFF16161A.toInt())
        }
        canvas.drawRect(
            0f, 0f, W.toFloat(), H.toFloat(),
            Paint().apply { color = 0x99000000.toInt() },
        )
        canvas.drawRect(
            0f, H * 0.44f, W.toFloat(), H.toFloat(),
            Paint().apply {
                shader = LinearGradient(
                    0f, H * 0.44f, 0f, H.toFloat(),
                    intArrayOf(0x00000000, 0xE6101012.toInt(), 0xFF101012.toInt()),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP,
                )
            },
        )

        // 顶部标识：黑底圆角块 + 白音符（青/粉错位，像抖音那个标）
        val mark = RectF(PAD, PAD, PAD + 52f, PAD + 52f)
        canvas.drawRoundRect(mark, 15f, 15f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF141418.toInt() })
        val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 36f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        notePaint.color = CYAN
        canvas.drawText("♪", PAD + 10f, PAD + 38f, notePaint)
        notePaint.color = PINK
        canvas.drawText("♪", PAD + 14f, PAD + 40f, notePaint)
        notePaint.color = Color.WHITE
        canvas.drawText("♪", PAD + 12f, PAD + 39f, notePaint)

        val brand = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 31f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText("抖音", PAD + 68f, PAD + 38f, brand)
        val brandSub = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xB3FFFFFF.toInt()
            textSize = 24f
        }
        canvas.drawText(
            "· Cheers",
            PAD + 68f + brand.measureText("抖音") + 12f,
            PAD + 38f,
            brandSub,
        )

        // 封面：宽度铺满，高度按片子比例，卡在 [520, 868] 之间
        val coverTop = PAD + 96f
        val coverW = W - PAD * 2
        val ratio = if (post.width > 0 && post.height > 0) post.width.toFloat() / post.height else 0.75f
        val coverH = (coverW / ratio).coerceIn(520f, 868f)
        val coverRect = RectF(PAD, coverTop, PAD + coverW, coverTop + coverH)
        canvas.save()
        canvas.clipPath(Path().apply { addRoundRect(coverRect, 26f, 26f, Path.Direction.CW) })
        if (coverBmp != null) {
            canvas.drawBitmap(centerCrop(coverBmp, coverW.toInt(), coverH.toInt()), PAD, coverTop, null)
        } else {
            canvas.drawRect(coverRect, Paint().apply { color = 0xFF232327.toInt() })
        }
        canvas.restore()
        canvas.drawRoundRect(
            RectF(PAD + 1f, coverTop + 1f, PAD + coverW - 1f, coverTop + coverH - 1f),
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
        val maxTitleLines = if (coverH > 700f) 2 else 3
        val titleLines = wrap(
            post.title.ifBlank { "这条视频正在等我一起看" },
            titlePaint,
            W - PAD * 2,
            maxTitleLines,
        )
        titleLines.forEach { line ->
            canvas.drawText(line, PAD, y, titlePaint)
            y += 64f
        }

        // @作者 · 日期
        y += 6f
        val upPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFE6FFFFFF.toInt()
            textSize = 28f
        }
        val datePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x8AFFFFFF.toInt()
            textSize = 24f
        }
        val upLabel = if (post.author.isBlank()) "@抖音用户" else "@${post.author}"
        canvas.drawText(upLabel, PAD, y, upPaint)
        val upW = upPaint.measureText(upLabel)
        val date = ShareCard.pubDateLabel(post.createTime)
        if (date.isNotBlank()) {
            canvas.drawText(" · ", PAD + upW, y, datePaint)
            canvas.drawText(date, PAD + upW + datePaint.measureText(" · "), y, datePaint)
        }

        // 数据
        y += 46f
        val statPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x99FFFFFF.toInt()
            textSize = 25f
        }
        val stats = buildString {
            append("点赞 ${post.likes.ifBlank { "0" }}")
            append("   ·   ")
            append("评论 ${post.comments.ifBlank { "0" }}")
            if (post.collects.isNotBlank()) {
                append("   ·   ")
                append("收藏 ${post.collects}")
            }
        }
        canvas.drawText(stats, PAD, y, statPaint)

        // 底部：分隔线 + 二维码 + 提示
        val url = link(post.id)
        val dividerY = H - 268f
        canvas.drawLine(
            PAD, dividerY, W - PAD, dividerY,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                strokeWidth = 1.5f
                color = 0x26FFFFFF
            },
        )
        val qrSize = 180
        val qrTop = dividerY + 44f
        canvas.drawRoundRect(
            RectF(PAD, qrTop, PAD + qrSize + 20f, qrTop + qrSize + 20f),
            20f, 20f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE },
        )
        qrBitmap(url, qrSize)?.let { canvas.drawBitmap(it, PAD + 10f, qrTop + 10f, null) }

        val tipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 31f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText("扫码看这条视频", PAD + qrSize + 54f, qrTop + 58f, tipPaint)
        val tipSub = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x99FFFFFF.toInt()
            textSize = 23f
        }
        canvas.drawText(
            url.removePrefix("https://"),
            PAD + qrSize + 54f, qrTop + 106f, tipSub,
        )
        canvas.drawText("长按识别二维码 · 分享自 Cheers", PAD + qrSize + 54f, qrTop + 148f, tipSub)

        // 落盘：只留最近 6 张
        val dir = File(ctx.filesDir, "share").apply { mkdirs() }
        runCatching {
            dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(6)?.forEach { it.delete() }
        }
        val file = File(dir, "dy-${post.id}-${System.currentTimeMillis()}.png")
        FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        file
    }.getOrNull()

    /** 系统分享：图片 + 文案一起给，收图的应用直接显示封面 */
    fun share(ctx: Context, file: File, text: String) {
        runCatching {
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, text)
                putExtra(Intent.EXTRA_SUBJECT, text.lineSequence().firstOrNull() ?: "抖音")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                clipData = ClipData.newRawUri("share", uri)
            }
            ctx.startActivity(Intent.createChooser(intent, "分享").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching {
                ctx.startActivity(Intent.createChooser(intent, "分享").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }
}