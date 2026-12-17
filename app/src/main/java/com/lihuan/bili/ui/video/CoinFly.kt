package com.lihuan.bili.ui.video

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.lihuan.bili.ui.components.AppIcon
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** 一次喷几颗 */
private const val FLY_COUNT = 6

/** 单颗从出手到收进图标的时长（毫秒） */
private const val FLY_MS = 560

/** 相邻两颗的出场间隔 */
private const val FLY_STEP_MS = 55L

/**
 * 三连金币飞入（22.72）：
 * 点一下赞 / 币 / 藏，就有几颗小图标从按钮下方斜着抛上来，
 * 沿着一条二次贝塞尔弧线收进图标中心，边飞边转、靠拢时缩小淡出。
 *
 * 只画动画，不碰业务：调用方把[icon]（就是按钮自己的图标）和[pulse]传进来，
 * pulse 每 +1 就喷一轮，所以横屏操作栏和竖屏右侧功能列能用同一套。
 *
 * 这里刻意用 offset 走布局位移、不用 graphicsLayer 的 translation，
 * 免得被某个带 layer 的父节点把飞出按钮的部分裁掉。
 */
@Composable
internal fun CoinFly(
    pulse: Int,
    icon: ImageVector,
    tint: Color,
    /** 锚点方块边长：以图标中心为中心、往四周留够余量 */
    anchor: Dp = 44.dp,
    size: Dp = 15.dp,
    drop: Dp = 26.dp,
    spread: Dp = 24.dp,
) {
    // 每轮用 pulse 的值当 id：连着点不会互相打断，上一轮飞完自己退场
    val rounds = remember { mutableStateListOf<Int>() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(pulse) {
        if (pulse <= 0) return@LaunchedEffect
        rounds.add(pulse)
        scope.launch {
            delay(FLY_MS.toLong() + (FLY_COUNT - 1) * FLY_STEP_MS + 80L)
            rounds.remove(pulse)
        }
    }
    Box(Modifier.size(anchor), contentAlignment = Alignment.Center) {
        rounds.forEach { round ->
            key(round) {
                for (slot in 0 until FLY_COUNT) {
                    FlyParticle(round, slot, icon, tint, size, drop, spread)
                }
            }
        }
    }
}

@Composable
private fun BoxScope.FlyParticle(
    round: Int,
    slot: Int,
    icon: ImageVector,
    tint: Color,
    size: Dp,
    drop: Dp,
    spread: Dp,
) {
    val t = remember(round, slot) { Animatable(0f) }
    LaunchedEffect(round, slot) {
        delay(slot * FLY_STEP_MS)
        t.animateTo(1f, tween(FLY_MS, easing = FastOutSlowInEasing))
    }
    val density = LocalDensity.current
    val dropPx = with(density) { drop.toPx() }
    val spreadPx = with(density) { spread.toPx() }
    val lane = slot - (FLY_COUNT - 1) / 2f
    val sx = (lane / ((FLY_COUNT - 1) / 2f)) * spreadPx
    // 三档起手高度，别飞成整齐的一排
    val sy = dropPx * (0.80f + 0.12f * ((slot + round) % 3))
    val p = t.value
    // 二次贝塞尔：起点在按钮下方，控制点偏内一点，末点就是图标中心
    val bx = sx * 0.70f
    val by = sy * 0.28f
    val one = 1f - p
    val x = one * one * sx + 2f * one * p * bx
    val y = one * one * sy + 2f * one * p * by
    val alpha = when {
        p < 0.12f -> p / 0.12f
        p > 0.78f -> ((1f - p) / 0.22f).coerceIn(0f, 1f)
        else -> 1f
    }
    val scale = if (p < 0.5f) {
        0.62f + (p / 0.5f) * 0.50f
    } else {
        1.12f - ((p - 0.5f) / 0.5f) * 0.56f
    }
    val spin = lane * 24f + p * (if ((slot + round) % 2 == 0) 230f else -230f)
    Box(
        Modifier
            .align(Alignment.Center)
            .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
            .size(size)
            .graphicsLayer {
                this.alpha = alpha
                scaleX = scale
                scaleY = scale
                rotationZ = spin
            },
    ) {
        AppIcon(vector = icon, tint = tint.copy(alpha = 0.95f), size = size)
    }
}
