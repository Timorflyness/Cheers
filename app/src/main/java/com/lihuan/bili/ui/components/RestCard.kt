package com.lihuan.bili.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lihuan.bili.ui.theme.AppText
import kotlin.math.cos
import kotlin.math.sin

/**
 * 连续观看提醒卡：暖色小卡片 + 一个来回走动的小人。
 * 三个出口：起身活动（重新计时）、再给 10 分钟、以后不再提醒。
 */
@Composable
fun RestCard(
    minutes: Int,
    onWalk: () -> Unit,
    onSnooze: () -> Unit,
    onDisable: () -> Unit,
) {
    val cardTop = Color(0xFFFFF9F0)
    val cardBottom = Color(0xFFFFE4CB)
    val ink = Color(0xFF3B2A1E)
    val inkSoft = Color(0xB33B2A1E)

    Dialog(
        onDismissRequest = { },
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        Box(
            Modifier.fillMaxSize().padding(horizontal = 38.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(28.dp))
                    .background(Brush.verticalGradient(listOf(cardTop, cardBottom)))
                    .border(1.dp, Color(0x26FFFFFF), RoundedCornerShape(28.dp))
                    .padding(horizontal = 22.dp)
                    .padding(top = 22.dp, bottom = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // 走动的小人：外面一圈暖光，脚下一道影子，腿交替摆
                Box(
                    Modifier.size(130.dp).clip(CircleShape)
                        .background(Color(0x14FF7A45)),
                    contentAlignment = Alignment.Center,
                ) {
                    WalkingPerson(Modifier.size(120.dp), ink = Color(0xFF6B4632), scarf = Color(0xFFFF7A45))
                }

                Spacer(Modifier.height(14.dp))
                BasicText(
                    "连看了 $minutes 分钟啦",
                    style = AppText.title(20f).copy(
                        color = ink,
                        fontWeight = AppText.weight(FontWeight.SemiBold),
                        letterSpacing = 0.5.sp,
                    ),
                )
                Spacer(Modifier.height(8.dp))
                BasicText(
                    "站起来走两步，转转肩颈、看看远处，喝口水再回来",
                    style = AppText.normal(12.5f).copy(
                        color = inkSoft,
                        lineHeight = 19.sp,
                        textAlign = TextAlign.Center,
                    ),
                )

                Spacer(Modifier.height(20.dp))
                // 主按钮：起身活动
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .clip(RoundedCornerShape(23.dp))
                        .background(
                            Brush.horizontalGradient(listOf(Color(0xFFFFA45C), Color(0xFFFF6E8C)))
                        )
                        .clickable { onWalk() },
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        "好，走两步去",
                        style = AppText.normal(14f).copy(
                            color = Color.White,
                            fontWeight = AppText.weight(FontWeight.SemiBold),
                        ),
                    )
                }
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .border(1.dp, Color(0x333B2A1E), RoundedCornerShape(22.dp))
                        .clickable { onSnooze() },
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        "再给我 10 分钟",
                        style = AppText.normal(13f).copy(color = Color(0xCC3B2A1E)),
                    )
                }
                Spacer(Modifier.height(12.dp))
                BasicText(
                    "以后不再提醒我",
                    style = AppText.normal(11f).copy(color = Color(0x803B2A1E)),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onDisable() }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
}

/**
 * 简笔小人来回走：两条腿交替摆、手臂反着摆、脑袋跟着上下轻轻点。
 * 全部用 Canvas 画线，不依赖图片资源。
 */
@Composable
fun WalkingPerson(modifier: Modifier = Modifier, ink: Color, scarf: Color) {
    val transition = rememberInfiniteTransition(label = "walk")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (Math.PI * 2).toFloat(),
        animationSpec = infiniteRepeatable(tween(1200, easing = LinearEasing)),
        label = "phase",
    )

    Canvas(modifier) {
        // kotlin.math 的 sin/cos 只吃 Double，这里包一层 Float 版本，画线时不用到处 toFloat
        val sinf: (Float) -> Float = { kotlin.math.sin(it.toDouble()).toFloat() }
        val cosf: (Float) -> Float = { kotlin.math.cos(it.toDouble()).toFloat() }
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val groundY = h * 0.84f
        val bounce = kotlin.math.abs(sinf(phase)) * h * 0.035f
        val hipY = groundY - h * 0.30f - bounce
        val shoulderY = hipY - h * 0.17f
        val legLen = h * 0.28f
        val armLen = h * 0.16f
        val stroke = w * 0.045f

        // 脚下影子：走起来的时候会跟着左右晃一点，显得有位移
        val shadowShift = sinf(phase) * w * 0.05f
        drawOval(
            color = Color(0x1A000000),
            topLeft = Offset(cx - w * 0.18f + shadowShift, groundY + h * 0.01f),
            size = Size(w * 0.36f, h * 0.055f),
        )

        val swing = sinf(phase) * 0.55f
        // 后腿（颜色淡一点，拉开前后层次）
        val backSwing = sinf(phase + Math.PI.toFloat()) * 0.55f
        val backFoot = Offset(
            cx + sinf(backSwing) * legLen,
            hipY + cosf(backSwing) * legLen,
        )
        drawLine(
            color = ink.copy(alpha = 0.55f),
            start = Offset(cx, hipY),
            end = backFoot,
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        // 身体
        drawLine(
            color = ink,
            start = Offset(cx, hipY),
            end = Offset(cx + sinf(swing) * w * 0.02f, shoulderY),
            strokeWidth = stroke * 1.15f,
            cap = StrokeCap.Round,
        )
        // 前腿
        val frontFoot = Offset(
            cx + sinf(swing) * legLen,
            hipY + cosf(swing) * legLen,
        )
        drawLine(
            color = ink,
            start = Offset(cx, hipY),
            end = frontFoot,
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        // 手臂：和腿反着摆
        val armBack = Offset(cx - sinf(swing) * armLen * 0.9f, shoulderY + cosf(swing) * armLen)
        val armFront = Offset(cx + sinf(swing) * armLen * 0.9f, shoulderY + cosf(swing) * armLen * 0.8f)
        drawLine(Color(0xCC6B4632), Offset(cx, shoulderY), armBack, stroke * 0.85f, StrokeCap.Round)
        drawLine(ink, Offset(cx, shoulderY), armFront, stroke * 0.85f, StrokeCap.Round)
        // 围巾：一小段斜线，走路时跟着飘
        drawLine(
            color = scarf,
            start = Offset(cx - w * 0.05f, shoulderY - h * 0.008f),
            end = Offset(cx + w * 0.06f, shoulderY + h * 0.015f + sinf(phase * 1.5f) * h * 0.01f),
            strokeWidth = stroke * 1.1f,
            cap = StrokeCap.Round,
        )
        // 脑袋：跟着步子轻轻点
        val headR = w * 0.075f
        val headC = Offset(
            cx + sinf(swing) * w * 0.03f,
            shoulderY - headR * 1.35f + sinf(phase * 2f) * h * 0.008f,
        )
        drawCircle(color = ink, radius = headR, center = headC)

        // 身后几个小圆点，像走出来的脚印/尾迹
        repeat(3) { i ->
            val p = ((phase / 6.2831855f + i / 3f) % 1f)
            val r = w * 0.018f * (1f - p)
            drawCircle(
                color = Color(0x33FF7A45),
                radius = r.coerceAtLeast(0.5f),
                center = Offset(cx - w * 0.22f - p * w * 0.1f, groundY - h * 0.02f),
            )
        }
    }
}
