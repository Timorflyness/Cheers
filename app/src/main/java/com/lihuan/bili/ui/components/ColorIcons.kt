package com.lihuan.bili.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 顶栏用的两只彩色图标：粉—紫—蓝渐变 + 白色高光，玻璃质感，
 * 跟旁边的 🎲 / ⏳ 放一起才不显秃。纯 canvas 画的，任意尺寸都不糊。
 */
private fun glassBrush(w: Float, h: Float, soft: Boolean = false): Brush = Brush.linearGradient(
    colors = if (soft) {
        listOf(Color(0x44FF86C8), Color(0x446FA8FF))
    } else {
        listOf(Color(0xFFFF8AC4), Color(0xFFB07BFF), Color(0xFF6FC8FF))
    },
    start = Offset(0f, 0f),
    end = Offset(w, h),
)

private fun glassRimBrush(w: Float, h: Float): Brush = Brush.linearGradient(
    colors = listOf(Color(0xE6FF8AC4), Color(0xE6B07BFF), Color(0xE66FC8FF)),
    start = Offset(0f, 0f),
    end = Offset(w, h),
)

/** 搜索：渐变镜片 + 白高光 + 渐变手柄 */
@Composable
fun GlassSearchIcon(size: Dp = 20.dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension
        val stroke = s * 0.145f
        val c = Offset(s * 0.43f, s * 0.43f)
        val r = s * 0.30f
        // 镜片里的浅色玻璃底
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x66FFFFFF), Color(0x338FA8FF)),
                center = c,
                radius = r,
            ),
            radius = r,
            center = c,
        )
        // 渐变外圈
        drawCircle(
            brush = glassBrush(this.size.width, this.size.height),
            radius = r,
            center = c,
            style = Stroke(width = stroke),
        )
        // 左上白色高光
        drawArc(
            color = Color(0xCCFFFFFF),
            startAngle = 198f,
            sweepAngle = 62f,
            useCenter = false,
            topLeft = Offset(c.x - r * 0.60f, c.y - r * 0.60f),
            size = Size(r * 1.20f, r * 1.20f),
            style = Stroke(width = s * 0.055f, cap = StrokeCap.Round),
        )
        // 手柄（圆头，往右下走）
        drawLine(
            brush = glassBrush(this.size.width, this.size.height),
            start = Offset(c.x + r * 0.70f, c.y + r * 0.70f),
            end = Offset(s * 0.94f, s * 0.94f),
            strokeWidth = stroke * 0.92f,
            cap = StrokeCap.Round,
        )
    }
}

/** 我的：渐变圆头 + 渐变肩 + 白高光 */
@Composable
fun GlassPersonIcon(size: Dp = 20.dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension
        val head = Offset(s * 0.5f, s * 0.31f)
        val headR = s * 0.205f
        // 头
        drawCircle(
            brush = glassBrush(this.size.width, this.size.height),
            radius = headR,
            center = head,
        )
        // 左上高光
        drawArc(
            color = Color(0xCCFFFFFF),
            startAngle = 200f,
            sweepAngle = 55f,
            useCenter = false,
            topLeft = Offset(head.x - headR * 0.72f, head.y - headR * 0.72f),
            size = Size(headR * 1.44f, headR * 1.44f),
            style = Stroke(width = s * 0.045f, cap = StrokeCap.Round),
        )
        // 肩：一整个圆拱，底边平
        val body = Path().apply {
            moveTo(s * 0.11f, s * 0.98f)
            quadraticTo(s * 0.50f, s * 0.52f, s * 0.89f, s * 0.98f)
            lineTo(s * 0.11f, s * 0.98f)
            close()
        }
        drawPath(body, brush = glassBrush(this.size.width, this.size.height))
        // 细白描边，和透明度拉开层次
        drawPath(
            body,
            brush = glassRimBrush(this.size.width, this.size.height),
            style = Stroke(width = s * 0.03f),
        )
    }
}
