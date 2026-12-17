package com.lihuan.bili.ui.video

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lihuan.bili.data.Settings
import com.lihuan.bili.ui.components.Haptics
import com.lihuan.bili.ui.theme.AppText

/**
 * 陪看形象（22.75 小黄鸭 / 22.77 多形象 / 22.78 数据管家）：
 * 蹲在进度条上方跟着播放移动，这条看得越久越困——5 分钟后眯眼，15 分钟后睡着冒 Z。
 * 形象由设置里的「陪看形象」决定：小黄鸭 / 哆啦A梦 / 皮卡丘 / 米老鼠 / 唐老鸭 / 海绵宝宝。
 * 点一下抖一抖（22.78：顺手吐一句今天的有效观看时长），长按弹完整数据面板。
 */
@Composable
internal fun VideoDuck(
    positionMs: Long,
    modifier: Modifier = Modifier,
    duckWidth: Dp = 30.dp,
    skin: String = Settings.duckSkin,
    onTap: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
) {
    // 0 清醒 / 1 犯困 / 2 睡着
    val stage = when {
        positionMs >= 900_000L -> 2
        positionMs >= 300_000L -> 1
        else -> 0
    }
    var pokes by remember { mutableIntStateOf(0) }
    val shake = remember { Animatable(0f) }
    LaunchedEffect(pokes) {
        if (pokes > 0) {
            shake.snapTo(0f)
            shake.animateTo(1f, tween(120))
            shake.animateTo(0f, tween(180))
        }
    }
    val loop = rememberInfiniteTransition(label = "duck")
    val blinkPhase by loop.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(4200, easing = LinearEasing)),
        label = "duckBlink",
    )
    val bobPhase by loop.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2600, easing = LinearEasing)),
        label = "duckBob",
    )
    val eyesShut = stage == 2 || (stage == 1 && blinkPhase > 0.55f) || blinkPhase > 0.93f
    val zAlpha = if (stage == 2) {
        val p = bobPhase
        if (p < 0.60f) p / 0.60f else (1f - (p - 0.60f) / 0.40f)
    } else {
        0f
    }

    Box(
        modifier
            .size(duckWidth, duckWidth * 1.09f)
            .clip(RoundedCornerShape(12.dp))
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = {
                        Haptics.tick()
                        pokes += 1
                        onTap?.invoke()
                    },
                    onLongPress = {
                        Haptics.longPress()
                        pokes += 1
                        onLongPress?.invoke()
                    },
                )
            },
        contentAlignment = Alignment.BottomStart,
    ) {
        Canvas(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    rotationZ = shake.value * 14f
                    translationY = if (stage == 2) 1.5f else 0f
                },
        ) {
            drawPet(skin, size.width, size.height, eyesShut)
        }
        if (stage == 2) {
            BasicText(
                "Z z",
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = (-2).dp, y = (2).dp)
                    .graphicsLayer { alpha = zAlpha * 0.85f },
                style = AppText.numbers(10f).copy(color = Color(0xCCFFFFFF)),
            )
        }
    }
}
