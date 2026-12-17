package com.lihuan.bili.ui.video

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 陪看形象（22.77）：一堆「小家伙」的纯手绘简笔造型。
 * 全部用 Canvas 画几何色块，不引外部素材；风格统一成圆头短身的小摆件，
 * 放在进度条上方跟着走，长得能认出来但不去 1:1 复刻官方立绘。
 */

internal data class PetSpec(val id: String, val name: String)

internal val PETS = listOf(
    PetSpec("duck", "小黄鸭"),
    PetSpec("nailong", "小奶龙"),
    PetSpec("dora", "哆啦A梦"),
    PetSpec("pika", "皮卡丘"),
    PetSpec("mickey", "米老鼠"),
    PetSpec("donald", "唐老鸭"),
    PetSpec("sponge", "海绵宝宝"),
    PetSpec("none", "关掉"),
)

/** 设置页的小预览：静态一帧，什么都不动 */
@Composable
internal fun PetPreview(kind: String, sizeDp: Dp = 34.dp) {
    val noneInk = com.lihuan.bili.ui.theme.AppColors.secondary
    Canvas(Modifier.size(sizeDp)) {
        if (kind == "none") {
            drawCircle(noneInk.copy(alpha = 0.18f), radius = this.size.minDimension / 2f)
            drawLine(
                noneInk.copy(alpha = 0.55f),
                start = Offset(this.size.width * 0.28f, this.size.height * 0.28f),
                end = Offset(this.size.width * 0.72f, this.size.height * 0.72f),
                strokeWidth = this.size.width * 0.06f,
            )
            drawLine(
                noneInk.copy(alpha = 0.55f),
                start = Offset(this.size.width * 0.72f, this.size.height * 0.28f),
                end = Offset(this.size.width * 0.28f, this.size.height * 0.72f),
                strokeWidth = this.size.width * 0.06f,
            )
            return@Canvas
        }
        if (kind == "egg") {
            drawEgg(this.size.width, this.size.height, crack = 1)
            return@Canvas
        }
        drawPet(kind, this.size.width, this.size.height, eyesShut = false)
    }
}

/** 单个角色的简笔造型；eyesShut 为 true 时眼睛压成一条线 */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPet(
    kind: String,
    w: Float,
    h: Float,
    eyesShut: Boolean,
) {
    when (kind) {
        "dora" -> drawDora(w, h, eyesShut)
        "nailong" -> drawNailong(w, h, eyesShut)
        "pika" -> drawPika(w, h, eyesShut)
        "mickey" -> drawMickey(w, h, eyesShut)
        "donald" -> drawDonald(w, h, eyesShut)
        "sponge" -> drawSponge(w, h, eyesShut)
        else -> drawDuck(w, h, eyesShut)
    }
}

private val Ink = Color(0xFF3A2E12)

private fun androidx.compose.ui.graphics.drawscope.DrawScope.eyeLine(cx: Float, cy: Float, w: Float, color: Color = Ink) {
    drawRoundRect(
        color = color,
        topLeft = Offset(cx - w * 0.07f, cy - w * 0.008f),
        size = Size(w * 0.14f, w * 0.016f),
        cornerRadius = CornerRadius(w * 0.008f, w * 0.008f),
    )
}

// ---------------------------------------------------------------- 小黄鸭

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawDuck(w: Float, h: Float, eyesShut: Boolean) {
    val yellow = Color(0xFFFFD23F)
    val yellowDark = Color(0xFFF0BE2A)
    drawOval(yellow, topLeft = Offset(w * 0.06f, h * 0.42f), size = Size(w * 0.90f, h * 0.54f))
    drawOval(Color(0xFFFFE071), topLeft = Offset(w * 0.14f, h * 0.52f), size = Size(w * 0.44f, h * 0.34f))
    drawOval(yellowDark, topLeft = Offset(w * 0.46f, h * 0.55f), size = Size(w * 0.34f, h * 0.24f))
    drawCircle(yellow, radius = w * 0.27f, center = Offset(w * 0.44f, h * 0.30f))
    val beak = Path().apply {
        moveTo(w * 0.63f, h * 0.265f)
        lineTo(w * 0.86f, h * 0.325f)
        lineTo(w * 0.63f, h * 0.395f)
        close()
    }
    drawPath(beak, Color(0xFFFF9A2E))
    if (eyesShut) {
        eyeLine(w * 0.545f, h * 0.315f, w)
    } else {
        drawCircle(Ink, radius = w * 0.038f, center = Offset(w * 0.545f, h * 0.315f))
        drawCircle(Color(0xCCFFFFFF), radius = w * 0.013f, center = Offset(w * 0.558f, h * 0.303f))
    }
}

// ---------------------------------------------------------------- 哆啦A梦

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawDora(w: Float, h: Float, eyesShut: Boolean) {
    val blue = Color(0xFF2FA3E3)
    val white = Color(0xFFFBFBF7)
    val red = Color(0xFFE2473C)
    val gold = Color(0xFFFFC531)
    // 身体
    drawOval(blue, topLeft = Offset(w * 0.12f, h * 0.50f), size = Size(w * 0.68f, h * 0.46f))
    // 头
    drawCircle(blue, radius = w * 0.31f, center = Offset(w * 0.45f, h * 0.32f))
    // 白脸
    drawCircle(white, radius = w * 0.235f, center = Offset(w * 0.52f, h * 0.38f))
    // 白肚
    drawOval(white, topLeft = Offset(w * 0.26f, h * 0.60f), size = Size(w * 0.40f, h * 0.30f))
    // 红项圈 + 铃铛
    drawRoundRect(red, topLeft = Offset(w * 0.20f, h * 0.535f), size = Size(w * 0.48f, h * 0.065f), cornerRadius = CornerRadius(w * 0.02f, w * 0.02f))
    drawCircle(gold, radius = w * 0.06f, center = Offset(w * 0.44f, h * 0.635f))
    drawLine(Color(0xFF9A6B00), Offset(w * 0.435f, h * 0.615f), Offset(w * 0.46f, h * 0.65f), strokeWidth = w * 0.02f)
    // 眼睛
    if (eyesShut) {
        eyeLine(w * 0.395f, h * 0.315f, w)
        eyeLine(w * 0.565f, h * 0.315f, w)
    } else {
        drawCircle(Ink, radius = w * 0.042f, center = Offset(w * 0.395f, h * 0.30f))
        drawCircle(Ink, radius = w * 0.042f, center = Offset(w * 0.565f, h * 0.30f))
        drawCircle(Color.White, radius = w * 0.014f, center = Offset(w * 0.405f, h * 0.29f))
        drawCircle(Color.White, radius = w * 0.014f, center = Offset(w * 0.575f, h * 0.29f))
    }
    // 红鼻子 + 嘴
    drawCircle(red, radius = w * 0.052f, center = Offset(w * 0.49f, h * 0.40f))
    drawLine(Ink, Offset(w * 0.49f, h * 0.445f), Offset(w * 0.49f, h * 0.53f), strokeWidth = w * 0.014f)
    // 胡须
    val whisker = Color(0x553A2E12)
    drawLine(whisker, Offset(w * 0.45f, h * 0.42f), Offset(w * 0.28f, h * 0.37f), strokeWidth = w * 0.012f)
    drawLine(whisker, Offset(w * 0.45f, h * 0.45f), Offset(w * 0.27f, h * 0.45f), strokeWidth = w * 0.012f)
    drawLine(whisker, Offset(w * 0.45f, h * 0.48f), Offset(w * 0.28f, h * 0.53f), strokeWidth = w * 0.012f)
    drawLine(whisker, Offset(w * 0.60f, h * 0.42f), Offset(w * 0.80f, h * 0.37f), strokeWidth = w * 0.012f)
    drawLine(whisker, Offset(w * 0.60f, h * 0.45f), Offset(w * 0.81f, h * 0.45f), strokeWidth = w * 0.012f)
    drawLine(whisker, Offset(w * 0.60f, h * 0.48f), Offset(w * 0.80f, h * 0.53f), strokeWidth = w * 0.012f)
}

// ---------------------------------------------------------------- 皮卡丘

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPika(w: Float, h: Float, eyesShut: Boolean) {
    val body = Color(0xFFF8D84B)
    val dark = Color(0xFF40320E)
    val cheek = Color(0xFFEA5A54)
    // 两只耳朵（黄 + 黑尖）
    val leftEar = Path().apply {
        moveTo(w * 0.30f, h * 0.32f)
        lineTo(w * 0.17f, h * 0.05f)
        lineTo(w * 0.40f, h * 0.20f)
        close()
    }
    val rightEar = Path().apply {
        moveTo(w * 0.70f, h * 0.32f)
        lineTo(w * 0.83f, h * 0.05f)
        lineTo(w * 0.60f, h * 0.20f)
        close()
    }
    drawPath(leftEar, body)
    drawPath(rightEar, body)
    // 耳尖压黑
    drawPath(
        Path().apply {
            moveTo(w * 0.19f, h * 0.12f)
            lineTo(w * 0.17f, h * 0.05f)
            lineTo(w * 0.25f, h * 0.09f)
            close()
        },
        dark,
    )
    drawPath(
        Path().apply {
            moveTo(w * 0.81f, h * 0.12f)
            lineTo(w * 0.83f, h * 0.05f)
            lineTo(w * 0.75f, h * 0.09f)
            close()
        },
        dark,
    )
    // 身子
    drawOval(body, topLeft = Offset(w * 0.20f, h * 0.28f), size = Size(w * 0.60f, h * 0.66f))
    // 闪电尾巴
    val tail = Path().apply {
        moveTo(w * 0.78f, h * 0.62f)
        lineTo(w * 0.96f, h * 0.50f)
        lineTo(w * 0.88f, h * 0.47f)
        lineTo(w * 0.99f, h * 0.30f)
        lineTo(w * 0.86f, h * 0.35f)
        lineTo(w * 0.80f, h * 0.50f)
        close()
    }
    drawPath(tail, body)
    // 腮红
    drawCircle(cheek, radius = w * 0.065f, center = Offset(w * 0.31f, h * 0.66f))
    drawCircle(cheek, radius = w * 0.065f, center = Offset(w * 0.69f, h * 0.66f))
    // 眼睛
    if (eyesShut) {
        eyeLine(w * 0.40f, h * 0.52f, w)
        eyeLine(w * 0.60f, h * 0.52f, w)
    } else {
        drawCircle(dark, radius = w * 0.045f, center = Offset(w * 0.40f, h * 0.52f))
        drawCircle(dark, radius = w * 0.045f, center = Offset(w * 0.60f, h * 0.52f))
        drawCircle(Color.White, radius = w * 0.015f, center = Offset(w * 0.412f, h * 0.508f))
        drawCircle(Color.White, radius = w * 0.015f, center = Offset(w * 0.612f, h * 0.508f))
    }
    // 鼻子与嘴
    drawCircle(dark, radius = w * 0.018f, center = Offset(w * 0.50f, h * 0.585f))
    val mouth = Path().apply {
        moveTo(w * 0.44f, h * 0.615f)
        quadraticTo(w * 0.50f, h * 0.655f, w * 0.56f, h * 0.615f)
    }
    drawPath(mouth, dark, style = androidx.compose.ui.graphics.drawscope.Stroke(w * 0.014f))
}

// ---------------------------------------------------------------- 米老鼠

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawMickey(w: Float, h: Float, eyesShut: Boolean) {
    val black = Color(0xFF17161A)
    val skin = Color(0xFFF3D2B0)
    val red = Color(0xFFD62828)
    // 两只大圆耳
    drawCircle(black, radius = w * 0.17f, center = Offset(w * 0.22f, h * 0.20f))
    drawCircle(black, radius = w * 0.17f, center = Offset(w * 0.78f, h * 0.20f))
    // 头
    drawCircle(black, radius = w * 0.30f, center = Offset(w * 0.50f, h * 0.42f))
    // 脸
    drawOval(skin, topLeft = Offset(w * 0.30f, h * 0.35f), size = Size(w * 0.40f, h * 0.42f))
    // 红短裤
    drawRoundRect(red, topLeft = Offset(w * 0.28f, h * 0.80f), size = Size(w * 0.44f, h * 0.18f), cornerRadius = CornerRadius(w * 0.05f, w * 0.05f))
    // 眼睛
    if (eyesShut) {
        eyeLine(w * 0.42f, h * 0.50f, w)
        eyeLine(w * 0.58f, h * 0.50f, w)
    } else {
        drawOval(black, topLeft = Offset(w * 0.40f, h * 0.43f), size = Size(w * 0.075f, h * 0.15f))
        drawOval(black, topLeft = Offset(w * 0.525f, h * 0.43f), size = Size(w * 0.075f, h * 0.15f))
    }
    // 鼻子
    drawCircle(black, radius = w * 0.055f, center = Offset(w * 0.50f, h * 0.63f))
    // 嘴
    drawArc(
        color = black,
        startAngle = 15f,
        sweepAngle = 150f,
        useCenter = false,
        topLeft = Offset(w * 0.42f, h * 0.62f),
        size = Size(w * 0.16f, h * 0.12f),
        style = androidx.compose.ui.graphics.drawscope.Stroke(w * 0.012f),
    )
}

// ---------------------------------------------------------------- 唐老鸭

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawDonald(w: Float, h: Float, eyesShut: Boolean) {
    val white = Color(0xFFF8F8F3)
    val orange = Color(0xFFF5A623)
    val blue = Color(0xFF3B6FD4)
    // 身体
    drawOval(white, topLeft = Offset(w * 0.14f, h * 0.56f), size = Size(w * 0.66f, h * 0.38f))
    // 两只脚
    drawOval(orange, topLeft = Offset(w * 0.22f, h * 0.88f), size = Size(w * 0.20f, h * 0.10f))
    drawOval(orange, topLeft = Offset(w * 0.52f, h * 0.88f), size = Size(w * 0.20f, h * 0.10f))
    // 头
    drawCircle(white, radius = w * 0.28f, center = Offset(w * 0.44f, h * 0.36f))
    // 蓝色水手帽
    drawArc(
        color = blue,
        startAngle = 180f,
        sweepAngle = 180f,
        useCenter = true,
        topLeft = Offset(w * 0.26f, h * 0.06f),
        size = Size(w * 0.40f, h * 0.28f),
    )
    drawRoundRect(blue, topLeft = Offset(w * 0.24f, h * 0.19f), size = Size(w * 0.44f, h * 0.045f), cornerRadius = CornerRadius(w * 0.02f, w * 0.02f))
    // 大扁嘴
    drawRoundRect(orange, topLeft = Offset(w * 0.54f, h * 0.38f), size = Size(w * 0.40f, h * 0.15f), cornerRadius = CornerRadius(w * 0.07f, w * 0.07f))
    drawLine(Color(0x553A2E12), Offset(w * 0.56f, h * 0.455f), Offset(w * 0.92f, h * 0.455f), strokeWidth = w * 0.01f)
    // 眼睛
    if (eyesShut) {
        eyeLine(w * 0.40f, h * 0.30f, w)
        eyeLine(w * 0.56f, h * 0.30f, w)
    } else {
        drawCircle(Ink, radius = w * 0.040f, center = Offset(w * 0.40f, h * 0.30f))
        drawCircle(Ink, radius = w * 0.040f, center = Offset(w * 0.56f, h * 0.30f))
        drawCircle(Color.White, radius = w * 0.014f, center = Offset(w * 0.412f, h * 0.29f))
        drawCircle(Color.White, radius = w * 0.014f, center = Offset(w * 0.572f, h * 0.29f))
    }
    // 领结
    drawCircle(Color(0xFFD62828), radius = w * 0.045f, center = Offset(w * 0.46f, h * 0.63f))
}

// ---------------------------------------------------------------- 海绵宝宝

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSponge(w: Float, h: Float, eyesShut: Boolean) {
    val yellow = Color(0xFFFFD93D)
    val brown = Color(0xFF8A5A2B)
    val red = Color(0xFFC8433F)
    // 身体（黄油色的海绵块）
    drawRoundRect(yellow, topLeft = Offset(w * 0.13f, h * 0.14f), size = Size(w * 0.74f, h * 0.72f), cornerRadius = CornerRadius(w * 0.10f, w * 0.10f))
    // 海绵孔
    drawCircle(Color(0x33986E12), radius = w * 0.032f, center = Offset(w * 0.22f, h * 0.26f))
    drawCircle(Color(0x33986E12), radius = w * 0.026f, center = Offset(w * 0.78f, h * 0.34f))
    drawCircle(Color(0x33986E12), radius = w * 0.030f, center = Offset(w * 0.24f, h * 0.76f))
    drawCircle(Color(0x33986E12), radius = w * 0.024f, center = Offset(w * 0.74f, h * 0.72f))
    // 白衬衫 + 棕色裤子
    drawRoundRect(Color(0xFFF6F6F1), topLeft = Offset(w * 0.13f, h * 0.72f), size = Size(w * 0.74f, h * 0.08f), cornerRadius = CornerRadius(w * 0.02f, w * 0.02f))
    drawRoundRect(brown, topLeft = Offset(w * 0.13f, h * 0.80f), size = Size(w * 0.74f, h * 0.065f), cornerRadius = CornerRadius(w * 0.02f, w * 0.02f))
    // 大眼睛
    if (eyesShut) {
        eyeLine(w * 0.37f, h * 0.42f, w)
        eyeLine(w * 0.63f, h * 0.42f, w)
    } else {
        drawCircle(Color.White, radius = w * 0.12f, center = Offset(w * 0.37f, h * 0.40f))
        drawCircle(Color.White, radius = w * 0.12f, center = Offset(w * 0.63f, h * 0.40f))
        drawCircle(Color(0xFF4C9BE8), radius = w * 0.055f, center = Offset(w * 0.37f, h * 0.40f))
        drawCircle(Color(0xFF4C9BE8), radius = w * 0.055f, center = Offset(w * 0.63f, h * 0.40f))
        drawCircle(Ink, radius = w * 0.026f, center = Offset(w * 0.37f, h * 0.40f))
        drawCircle(Ink, radius = w * 0.026f, center = Offset(w * 0.63f, h * 0.40f))
    }
    // 长鼻子
    drawRoundRect(Color(0xFFE8BE22), topLeft = Offset(w * 0.475f, h * 0.46f), size = Size(w * 0.06f, h * 0.12f), cornerRadius = CornerRadius(w * 0.03f, w * 0.03f))
    // 笑口
    drawArc(
        color = red,
        startAngle = 10f,
        sweepAngle = 160f,
        useCenter = false,
        topLeft = Offset(w * 0.38f, h * 0.58f),
        size = Size(w * 0.24f, h * 0.12f),
        style = androidx.compose.ui.graphics.drawscope.Stroke(w * 0.018f),
    )
    // 两颗门牙
    drawRoundRect(Color.White, topLeft = Offset(w * 0.465f, h * 0.665f), size = Size(w * 0.035f, h * 0.05f), cornerRadius = CornerRadius(w * 0.008f, w * 0.008f))
    drawRoundRect(Color.White, topLeft = Offset(w * 0.505f, h * 0.665f), size = Size(w * 0.035f, h * 0.05f), cornerRadius = CornerRadius(w * 0.008f, w * 0.008f))
}

// ---------------------------------------------------------------- 小奶龙

/** 奶黄圆滚滚的小胖龙：短手短脚、白肚皮、背上一排小刺、头顶一根呆毛 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawNailong(w: Float, h: Float, eyesShut: Boolean) {
    val cream = Color(0xFFFCE9B4)
    val creamDeep = Color(0xFFF3D68C)
    val belly = Color(0xFFFFFAEC)
    val blush = Color(0xFFFFB6A6)
    // 尾巴先画，压在身子后面
    val tail = Path().apply {
        moveTo(w * 0.82f, h * 0.72f)
        lineTo(w * 0.97f, h * 0.62f)
        lineTo(w * 0.86f, h * 0.84f)
        close()
    }
    drawPath(tail, creamDeep)
    // 背刺（左侧一排小三角）
    listOf(0.20f to 0.44f, 0.16f to 0.58f, 0.20f to 0.72f).forEach { (x, y) ->
        val spike = Path().apply {
            moveTo(w * x, h * y)
            lineTo(w * (x - 0.10f), h * (y - 0.03f))
            lineTo(w * (x + 0.02f), h * (y + 0.09f))
            close()
        }
        drawPath(spike, creamDeep)
    }
    // 身子
    drawOval(cream, topLeft = Offset(w * 0.12f, h * 0.36f), size = Size(w * 0.74f, h * 0.58f))
    // 白肚皮
    drawOval(belly, topLeft = Offset(w * 0.30f, h * 0.56f), size = Size(w * 0.38f, h * 0.33f))
    // 两只小短手
    drawOval(cream, topLeft = Offset(w * 0.10f, h * 0.58f), size = Size(w * 0.16f, h * 0.16f))
    drawOval(cream, topLeft = Offset(w * 0.74f, h * 0.58f), size = Size(w * 0.16f, h * 0.16f))
    // 大头
    drawCircle(cream, radius = w * 0.33f, center = Offset(w * 0.46f, h * 0.32f))
    // 头顶呆毛
    val ahoge = Path().apply {
        moveTo(w * 0.46f, h * 0.02f)
        lineTo(w * 0.52f, h * 0.14f)
        lineTo(w * 0.40f, h * 0.13f)
        close()
    }
    drawPath(ahoge, creamDeep)
    // 小角
    val horn = Path().apply {
        moveTo(w * 0.22f, h * 0.20f)
        lineTo(w * 0.11f, h * 0.09f)
        lineTo(w * 0.28f, h * 0.10f)
        close()
    }
    drawPath(horn, creamDeep)
    // 脸：大眼睛 + 腮红 + 小嘴
    if (eyesShut) {
        eyeLine(w * 0.34f, h * 0.33f, w * 1.1f)
        eyeLine(w * 0.58f, h * 0.33f, w * 1.1f)
    } else {
        drawCircle(Color.White, radius = w * 0.088f, center = Offset(w * 0.34f, h * 0.33f))
        drawCircle(Color.White, radius = w * 0.088f, center = Offset(w * 0.58f, h * 0.33f))
        drawCircle(Ink, radius = w * 0.045f, center = Offset(w * 0.345f, h * 0.335f))
        drawCircle(Ink, radius = w * 0.045f, center = Offset(w * 0.575f, h * 0.335f))
        drawCircle(Color.White, radius = w * 0.016f, center = Offset(w * 0.358f, h * 0.322f))
        drawCircle(Color.White, radius = w * 0.016f, center = Offset(w * 0.588f, h * 0.322f))
    }
    drawCircle(blush.copy(alpha = 0.85f), radius = w * 0.055f, center = Offset(w * 0.22f, h * 0.46f))
    drawCircle(blush.copy(alpha = 0.85f), radius = w * 0.055f, center = Offset(w * 0.70f, h * 0.46f))
    drawArc(
        color = Ink.copy(alpha = 0.8f),
        startAngle = 20f,
        sweepAngle = 140f,
        useCenter = false,
        topLeft = Offset(w * 0.41f, h * 0.42f),
        size = Size(w * 0.10f, h * 0.06f),
        style = androidx.compose.ui.graphics.drawscope.Stroke(w * 0.012f),
    )
}

// ---------------------------------------------------------------- 蛋

/** 每天的蛋：奶白壳 + 裂纹，crack 0~3 道，越接近破壳裂得越开 */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawEgg(
    w: Float,
    h: Float,
    crack: Int,
) {
    val shell = Color(0xFFFFEDB8)
    val shellDeep = Color(0xFFE8C583)
    val outline = Color(0xFF8C6A3A)
    val speck = Color(0xFFCBA45F)
    // 底下一点影子，贴在白底页面上才不飘
    drawOval(Color(0x33000000), topLeft = Offset(w * 0.13f, h * 0.91f), size = Size(w * 0.74f, h * 0.09f))
    // 蛋身
    drawOval(shell, topLeft = Offset(w * 0.12f, h * 0.05f), size = Size(w * 0.76f, h * 0.88f))
    // 左上高光
    drawOval(Color(0xFFFFFFFF).copy(alpha = 0.7f), topLeft = Offset(w * 0.25f, h * 0.15f), size = Size(w * 0.26f, h * 0.24f))
    // 右下压深，做出体积
    drawOval(shellDeep.copy(alpha = 0.5f), topLeft = Offset(w * 0.42f, h * 0.55f), size = Size(w * 0.42f, h * 0.36f))
    // 斑点
    drawCircle(speck, radius = w * 0.034f, center = Offset(w * 0.33f, h * 0.63f))
    drawCircle(speck, radius = w * 0.025f, center = Offset(w * 0.63f, h * 0.54f))
    drawCircle(speck, radius = w * 0.029f, center = Offset(w * 0.51f, h * 0.79f))
    drawCircle(speck, radius = w * 0.020f, center = Offset(w * 0.71f, h * 0.72f))
    // 蛋壳描边：白底页面靠这条深棕线才看得清
    drawOval(
        outline.copy(alpha = 0.85f),
        topLeft = Offset(w * 0.12f, h * 0.05f),
        size = Size(w * 0.76f, h * 0.88f),
        style = androidx.compose.ui.graphics.drawscope.Stroke(w * 0.032f),
    )
    if (crack <= 0) return
    val crackInk = Color(0xFF6B4A1C)
    fun zig(xa: Float, ya: Float, xb: Float, yb: Float, amp: Float) {
        val p = Path().apply {
            moveTo(w * xa, h * ya)
            lineTo(w * (xa + (xb - xa) * 0.28f), h * (ya + (yb - ya) * 0.30f + amp))
            lineTo(w * (xa + (xb - xa) * 0.55f), h * (ya + (yb - ya) * 0.55f - amp))
            lineTo(w * (xa + (xb - xa) * 0.80f), h * (ya + (yb - ya) * 0.82f + amp * 0.6f))
            lineTo(w * xb, h * yb)
        }
        drawPath(p, crackInk, style = androidx.compose.ui.graphics.drawscope.Stroke(w * 0.030f))
    }
    // 第一道：头顶裂开
    zig(0.42f, 0.10f, 0.56f, 0.34f, 0.018f)
    if (crack >= 2) {
        // 第二道：往右下裂
        zig(0.50f, 0.30f, 0.74f, 0.52f, 0.020f)
        // 分叉
        zig(0.55f, 0.36f, 0.44f, 0.50f, 0.016f)
    }
    if (crack >= 3) {
        // 第三道：裂纹连成一片，壳快撑开了
        zig(0.30f, 0.44f, 0.50f, 0.30f, 0.020f)
        zig(0.66f, 0.62f, 0.80f, 0.76f, 0.014f)
        drawOval(
            Color(0x33FFD27A),
            topLeft = Offset(w * 0.38f, h * 0.32f),
            size = Size(w * 0.26f, h * 0.22f),
        )
    }
}

// ---------------------------------------------------------------- 待机行为（22.85）

/** 待在整屏上那颗蛋/小家伙这段时间里会做的事，一次只做一件 */
internal enum class PetAct { IDLE, WIGGLE, SLEEP, READ, DRINK, STRETCH, CHASE, WATCH, TILT }

/** 0→1→0 的钟形，用来做「伸出去再收回来」这类动作 */
private fun bump(t: Float): Float = kotlin.math.sin(t.coerceIn(0f, 1f) * Math.PI.toFloat())

/** 蛋阶段：没人理的时候左右晃一晃，壳里面的东西在动 —— 破壳前唯一能做的行为 */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawEggAct(
    w: Float,
    h: Float,
    crack: Int,
    t: Float,
    wiggle: Boolean,
) {
    val deg = if (wiggle) kotlin.math.sin(t * 6.28318f * 2.2f) * 7f else 0f
    rotate(deg, pivot = Offset(w * 0.5f, h * 0.96f)) {
        drawEgg(w, h, crack)
    }
}

/** 破壳后的行为：同一个 Canvas 里加元素，不额外起 Composable */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPetAct(
    kind: String,
    w: Float,
    h: Float,
    eyesShut: Boolean,
    act: PetAct,
    t: Float,
) {
    when (act) {
        PetAct.IDLE, PetAct.WIGGLE -> drawPet(kind, w, h, eyesShut)

        PetAct.SLEEP -> {
            val b = bump(t)
            scale(1f, 1f - 0.06f * b, pivot = Offset(w * 0.5f, h * 0.98f)) {
                rotate(-4f - 2f * b, pivot = Offset(w * 0.5f, h * 0.98f)) {
                    drawPet(kind, w, h, eyesShut = true)
                }
            }
            drawZzz(w, h, t)
        }

        PetAct.READ -> {
            scale(1f, 1f - 0.05f * bump(t), pivot = Offset(w * 0.5f, h * 0.98f)) {
                drawPet(kind, w, h, eyesShut = false)
            }
            drawBook(w, h, t)
        }

        PetAct.DRINK -> {
            drawPet(kind, w, h, eyesShut = false)
            drawCup(w, h, t)
        }

        PetAct.STRETCH -> {
            val b = bump(t)
            scale(1f, 1f + 0.17f * b, pivot = Offset(w * 0.5f, h)) {
                drawPet(kind, w, h, eyesShut = b > 0.5f)
            }
            drawStretchLines(w, h, b)
        }

        PetAct.CHASE -> {
            // 原地扑一只绕着头顶飞的蝴蝶：跳起来那一下离开地面
            val hop = kotlin.math.abs(kotlin.math.sin(t * 6.28318f * 2.4f)) * h * 0.11f
            translate(top = -hop) {
                drawPet(kind, w, h, eyesShut = false)
            }
            val ang = t * 6.28318f * 1.5f - 1.2f
            val cx = w * 0.50f + kotlin.math.cos(ang) * w * 0.40f
            val cy = h * 0.28f + kotlin.math.sin(ang) * h * 0.14f
            drawButterfly(cx, cy, w * 0.13f, t)
        }

        PetAct.WATCH -> {
            // 看片模式：抱着爆米花桶，偶尔一颗蹦起来
            scale(1f, 1f + 0.02f * bump(t), pivot = Offset(w * 0.5f, h * 0.98f)) {
                drawPet(kind, w, h, eyesShut = false)
            }
            drawPopcorn(w, h, t)
        }

        PetAct.TILT -> {
            // 你按了暂停：整只歪过来盯着你，头顶浮一个问号
            rotate(-9f, pivot = Offset(w * 0.5f, h * 0.96f)) {
                drawPet(kind, w, h, eyesShut = false)
            }
            drawQuestion(w, h, t)
        }
    }
}

/** 睡觉：三个 Z 从头顶往右上飘，一个接一个，边飘边淡 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawZzz(w: Float, h: Float, t: Float) {
    val color = Color(0xFF6B4A1C)
    repeat(3) { i ->
        val p = ((t * 1.8f + i / 3f) % 1f + 1f) % 1f
        val alpha = when {
            p < 0.15f -> p / 0.15f
            p > 0.78f -> (1f - p) / 0.22f
            else -> 1f
        }
        val x = w * (0.66f + 0.16f * p)
        val y = h * (0.22f - 0.15f * p)
        val s = w * (0.085f + 0.02f * p)
        val ink = color.copy(alpha = alpha.coerceIn(0f, 0.95f))
        val zig = Path().apply {
            moveTo(x, y - s * 0.5f)
            lineTo(x + s, y - s * 0.5f)
            lineTo(x, y + s * 0.5f)
            lineTo(x + s, y + s * 0.5f)
        }
        drawPath(zig, ink, style = Stroke(w * 0.022f))
    }
}

/** 看书：一本摊开的小册子捧在身前，每两秒翻一页 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawBook(w: Float, h: Float, t: Float) {
    val cover = Color(0xFF8A5A2B)
    val page = Color(0xFFFFF8E3)
    val line = Color(0x553A2E12)
    val x0 = w * 0.17f
    val x1 = w * 0.83f
    val top = h * 0.64f
    val bh = h * 0.27f
    val spine = w * 0.50f
    // 书脊压深一点，先铺底层
    drawRoundRect(
        cover.copy(alpha = 0.9f),
        topLeft = Offset(x0 - w * 0.01f, top - h * 0.01f),
        size = Size((x1 - x0) + w * 0.02f, bh + h * 0.02f),
        cornerRadius = CornerRadius(w * 0.03f, w * 0.03f),
    )
    // 左右两页
    drawRoundRect(page, topLeft = Offset(x0, top), size = Size(spine - x0, bh), cornerRadius = CornerRadius(w * 0.02f, w * 0.02f))
    drawRoundRect(page, topLeft = Offset(spine, top), size = Size(x1 - spine, bh), cornerRadius = CornerRadius(w * 0.02f, w * 0.02f))
    // 两页上的字行
    repeat(3) { i ->
        val y = top + bh * (0.22f + 0.22f * i)
        drawLine(line, Offset(x0 + w * 0.03f, y), Offset(spine - w * 0.03f, y), strokeWidth = w * 0.012f)
        drawLine(line, Offset(spine + w * 0.03f, y), Offset(x1 - w * 0.03f, y), strokeWidth = w * 0.012f)
    }
    // 正在翻的那页：从右往左收，收完重来
    val f = ((t * 2.4f) % 1f)
    val half = x1 - spine
    val flipW = half * (1f - f)
    if (flipW > w * 0.02f) {
        drawRoundRect(
            Color(0xFFFFF2CF),
            topLeft = Offset(spine, top - h * 0.01f * f),
            size = Size(flipW, bh * (1f - 0.06f * f)),
            cornerRadius = CornerRadius(w * 0.02f, w * 0.02f),
        )
        drawLine(line.copy(alpha = 0.35f), Offset(spine + flipW, top), Offset(spine + flipW, top + bh), strokeWidth = w * 0.012f)
    }
    // 两只小爪子搭在书边
    val paw = Color(0xFFF6EEDC)
    drawCircle(paw, radius = w * 0.06f, center = Offset(x0 + w * 0.02f, top + bh * 0.55f))
    drawCircle(paw, radius = w * 0.06f, center = Offset(x1 - w * 0.02f, top + bh * 0.55f))
}

/** 喝水：斜举一只小杯子，水面一点点见底，喝完挂两滴水 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCup(w: Float, h: Float, t: Float) {
    val cupX = w * 0.66f
    val cupY = h * 0.46f
    val cw = w * 0.30f
    val ch = h * 0.32f
    rotate(-16f, pivot = Offset(cupX, cupY)) {
        // 杯身
        drawRoundRect(
            Color(0xFFF3F6FA),
            topLeft = Offset(cupX - cw * 0.5f, cupY - ch * 0.5f),
            size = Size(cw, ch),
            cornerRadius = CornerRadius(w * 0.05f, w * 0.05f),
        )
        // 里面的水，越喝越少
        val level = (0.62f - 0.42f * t.coerceIn(0f, 1f)).coerceAtLeast(0.12f)
        val waterH = ch * level
        drawRoundRect(
            Color(0xFF9AD3F0),
            topLeft = Offset(cupX - cw * 0.44f, cupY + ch * 0.5f - waterH),
            size = Size(cw * 0.88f, waterH),
            cornerRadius = CornerRadius(w * 0.04f, w * 0.04f),
        )
        // 杯口 + 吸管
        drawRoundRect(
            Color(0xFFDCE6F0),
            topLeft = Offset(cupX - cw * 0.5f, cupY - ch * 0.5f),
            size = Size(cw, ch * 0.10f),
            cornerRadius = CornerRadius(w * 0.05f, w * 0.05f),
        )
        drawLine(
            Color(0xFFE2473C),
            Offset(cupX + cw * 0.12f, cupY - ch * 0.5f),
            Offset(cupX + cw * 0.30f, cupY - ch * 0.92f),
            strokeWidth = w * 0.03f,
        )
        // 杯身描边，白底上才立得住
        drawRoundRect(
            Color(0x553A2E12),
            topLeft = Offset(cupX - cw * 0.5f, cupY - ch * 0.5f),
            size = Size(cw, ch),
            cornerRadius = CornerRadius(w * 0.05f, w * 0.05f),
            style = Stroke(w * 0.018f),
        )
    }
    // 喝到最后嘴角挂两滴水
    val spill = ((t - 0.55f) / 0.45f).coerceIn(0f, 1f)
    if (spill > 0f) {
        val a = (1f - spill * 0.5f).coerceIn(0f, 1f)
        drawCircle(Color(0xFF7FC6E8).copy(alpha = a), radius = w * 0.026f, center = Offset(w * 0.60f, h * 0.57f + h * 0.10f * spill))
        drawCircle(Color(0xFF7FC6E8).copy(alpha = a * 0.8f), radius = w * 0.018f, center = Offset(w * 0.55f, h * 0.60f + h * 0.12f * spill))
    }
}

/** 追的那只小蝴蝶：两片翅膀一张一合，中间一条细身子 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawButterfly(
    cx: Float,
    cy: Float,
    s: Float,
    t: Float,
) {
    val flap = 0.35f + 0.65f * kotlin.math.abs(kotlin.math.sin(t * 6.28318f * 4f))
    val left = Color(0xFFFF9CC0)
    val right = Color(0xFFC7A0FF)
    // 翅膀
    drawOval(left, topLeft = Offset(cx - s * 1.05f, cy - s * 0.9f * flap), size = Size(s * 1.0f, s * 1.7f * flap + s * 0.15f))
    drawOval(right, topLeft = Offset(cx + s * 0.05f, cy - s * 0.9f * flap), size = Size(s * 1.0f, s * 1.7f * flap + s * 0.15f))
    // 身子
    drawLine(Color(0xFF5A3A1C), Offset(cx, cy - s * 0.75f), Offset(cx, cy + s * 0.75f), strokeWidth = s * 0.20f)
    drawCircle(Color(0xFF5A3A1C), radius = s * 0.20f, center = Offset(cx, cy - s * 0.85f))
}

/** 看片时抱着的爆米花桶：红白条纹桶 + 冒出几颗，每 0.8 秒蹦一颗上去 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPopcorn(w: Float, h: Float, t: Float) {
    val bx = w * 0.5f
    val by = h * 0.80f
    val bw = w * 0.46f
    val bh = h * 0.30f
    // 桶身（上宽下窄）
    val bucket = Path().apply {
        moveTo(bx - bw * 0.5f, by - bh * 0.5f)
        lineTo(bx + bw * 0.5f, by - bh * 0.5f)
        lineTo(bx + bw * 0.38f, by + bh * 0.5f)
        lineTo(bx - bw * 0.38f, by + bh * 0.5f)
        close()
    }
    drawPath(bucket, Color(0xFFF7F4EC))
    // 两条红条纹
    listOf(-0.22f to -0.06f, 0.10f to 0.24f).forEach { (a, b) ->
        val stripe = Path().apply {
            moveTo(bx + bw * a, by - bh * 0.5f)
            lineTo(bx + bw * b, by - bh * 0.5f)
            lineTo(bx + bw * (b - 0.04f), by + bh * 0.5f)
            lineTo(bx + bw * (a - 0.04f), by + bh * 0.5f)
            close()
        }
        drawPath(stripe, Color(0xFFE2473C))
    }
    // 桶口一圈
    drawRoundRect(
        Color(0xFFFFE9A8),
        topLeft = Offset(bx - bw * 0.52f, by - bh * 0.58f),
        size = Size(bw * 1.04f, bh * 0.14f),
        cornerRadius = CornerRadius(w * 0.02f, w * 0.02f),
    )
    // 桶里堆着的几颗
    val kernel = Color(0xFFFFF6D6)
    val kernelEdge = Color(0xFFD9BE7A)
    listOf(-0.26f to -0.62f, -0.02f to -0.66f, 0.22f to -0.60f).forEach { (dx, dy) ->
        drawCircle(kernelEdge, radius = w * 0.062f, center = Offset(bx + bw * dx, by + bh * dy))
        drawCircle(kernel, radius = w * 0.052f, center = Offset(bx + bw * dx, by + bh * dy - h * 0.004f))
    }
    // 一颗正在往上蹦的
    val p = (t * 3.2f) % 1f
    val px = bx + bw * (0.20f - 0.10f * p)
    val py = (by - bh * 0.70f) - h * 0.34f * p
    val a = (1f - p * 0.9f).coerceIn(0f, 1f)
    drawCircle(kernelEdge.copy(alpha = a), radius = w * 0.058f, center = Offset(px, py))
    drawCircle(kernel.copy(alpha = a), radius = w * 0.048f, center = Offset(px, py))
}

/** 歪着头等你时的那个问号：先画弧再点个点，跟着 t 一点点浮上来 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawQuestion(w: Float, h: Float, t: Float) {
    val a = (t * 3f).coerceIn(0f, 1f)
    val ink = Color(0xFFE2473C).copy(alpha = 0.85f * a)
    val cx = w * 0.80f
    val cy = h * (0.20f - 0.04f * a)
    val s = w * 0.16f
    drawArc(
        color = ink,
        startAngle = 170f,
        sweepAngle = 200f,
        useCenter = false,
        topLeft = Offset(cx - s * 0.5f, cy - s * 0.55f),
        size = Size(s, s * 0.7f),
        style = Stroke(w * 0.028f),
    )
    drawLine(ink, Offset(cx + s * 0.18f, cy + s * 0.02f), Offset(cx, cy + s * 0.42f), strokeWidth = w * 0.028f)
    drawCircle(ink, radius = w * 0.028f, center = Offset(cx, cy + s * 0.66f))
}

/** 伸懒腰：脑袋两侧刷三道弧线，配合整体的纵向拉伸 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawStretchLines(w: Float, h: Float, b: Float) {
    if (b <= 0.05f) return
    val ink = Color(0x663A2E12)
    val sw = w * 0.028f
    repeat(3) { i ->
        val d = (b * (0.06f + 0.03f * i))
        val y = h * (0.26f + 0.09f * i)
        drawLine(ink, Offset(w * (0.24f - d), y), Offset(w * (0.10f - d), y - h * 0.03f), strokeWidth = sw)
        drawLine(ink, Offset(w * (0.76f + d), y), Offset(w * (0.90f + d), y - h * 0.03f), strokeWidth = sw)
    }
}

