package com.lihuan.bili.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lihuan.bili.data.VideoItem
import com.lihuan.bili.ui.components.AppIcon
import com.lihuan.bili.ui.components.FeedImage
import com.lihuan.bili.ui.components.Haptics
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

/** 一次盲盒甩出来的三张：一条视频、一个 UP 主，再加一个能当场开掉的盲盒 */
data class BlindTrio(
    val video: VideoItem? = null,
    val up: VideoItem? = null,
)

/** 设置里「挖多久以内的视频」那档时长上限，盲盒抽卡也照同一口径过滤；没给时长的条目不误伤 */
private fun blindCapOk(item: VideoItem): Boolean {
    val cap = com.lihuan.bili.data.Settings.excavateMaxMin
    if (cap <= 0) return true
    val d = item.durationSec
    return d <= 0 || d <= cap * 60
}

/** 从这一屏的内容里凑一副牌：视频卡和 UP 卡分开抽，抽不到就留空 */
fun rollTrio(pool: List<VideoItem>, exclude: String = ""): BlindTrio {
    val vids = pool.filter { it.bvid.isNotBlank() && it.bvid != exclude && blindCapOk(it) }.distinctBy { it.bvid }
    if (vids.isEmpty()) return BlindTrio()
    val ups = pool.filter { it.upMid > 0L && it.bvid != exclude }.distinctBy { it.upMid }
    return BlindTrio(video = vids.random(), up = ups.randomOrNull())
}

/** 盲盒卡里那一下「随机播放」要的条目 */
fun pickRandomVideo(pool: List<VideoItem>, exclude: String = ""): VideoItem? =
    pool.filter { it.bvid.isNotBlank() && it.bvid != exclude && blindCapOk(it) }
        .distinctBy { it.bvid }
        .randomOrNull()

/**
 * 盲盒三连：骰子点一下不再直接开一条，先甩三张卡在面前 ——
 * 视频卡点开视频、UP 卡进他的空间、盲盒卡摇两下炸开，随机播一条。
 */
@Composable
fun BlindBoxSheet(
    trio: BlindTrio,
    onOpenVideo: (VideoItem) -> Unit,
    onOpenUp: (VideoItem) -> Unit,
    /** 盲盒卡开箱：随机播一条，由调用方自己挑 */
    onOpenBlind: () -> Unit,
    onReroll: () -> Unit,
    onDismiss: () -> Unit,
) {
    val slide = remember { Animatable(1f) }
    val shake = remember { Animatable(0f) }
    val burst = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var closing by remember { mutableStateOf(false) }
    var opening by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        slide.animateTo(0f, spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow))
    }

    fun close(after: () -> Unit = {}) {
        if (closing) return
        closing = true
        scope.launch {
            slide.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow))
            after()
            onDismiss()
        }
    }

    // 开箱：先左右抖三下，再炸开一圈光点，然后才切视频
    fun openBlind() {
        if (opening || closing) return
        opening = true
        Haptics.longPress()
        // 盒子抖起来的那一下配一声稍快的「叮」，和甩卡那声区分开
        BlindSound.play(ctx, rate = 1.22f)
        scope.launch {
            repeat(3) {
                shake.animateTo(1f, tween(56))
                shake.animateTo(-1f, tween(56))
            }
            shake.animateTo(0f, tween(40))
            burst.animateTo(1f, tween(420, easing = FastOutSlowInEasing))
            closing = true
            slide.animateTo(1f, tween(180))
            onDismiss()
            onOpenBlind()
        }
    }

    BackHandler { close() }

    Dialog(onDismissRequest = { close() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = (1f - slide.value) * 0.4f }
                    .background(Color.Black)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { close() },
            )
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 10.dp)
                    .graphicsLayer {
                        translationY = slide.value * size.height
                        rotationZ = slide.value * 4f
                    }
                    .clip(RoundedCornerShape(24.dp))
                    .background(AppColors.card)
                    .padding(bottom = 14.dp),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 10.dp, top = 14.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        BasicText(
                            "盲盒三连",
                            style = AppText.title(16f).copy(
                                color = AppColors.primary,
                                fontWeight = AppText.weight(FontWeight.SemiBold),
                            ),
                        )
                        Spacer(Modifier.height(2.dp))
                        BasicText(
                            "一条视频、一个 UP 主、一个盲盒，挑一张进去",
                            style = AppText.normal(11.5f).copy(color = AppColors.secondary.copy(alpha = 0.75f)),
                        )
                    }
                    Box(
                        Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .clickable { close() },
                        contentAlignment = Alignment.Center,
                    ) {
                        AppIcon(Icons.Rounded.Close, AppColors.secondary, 16.dp)
                    }
                }

                // 三张卡同一高度、底部的「视频 / UP 主 / 盲盒」对齐在同一条线上
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // 三张卡用同一套「图 / 字 / 角标」格子：图占 72 高居中、字占 34 高居中，
                    // 底下的「视频 / UP 主 / 盲盒」压在同一个位置，长短不一样也看着齐
                    val cardH = 158.dp
                    val mediaH = 72.dp
                    val textH = 34.dp
                    // 视频卡
                    Box(
                        Modifier
                            .weight(1f)
                            .height(cardH)
                            .clip(RoundedCornerShape(16.dp))
                            .background(AppColors.page)
                            .clickable(enabled = trio.video != null) { trio.video?.let { close { onOpenVideo(it) } } },
                    ) {
                        Column(
                            Modifier.fillMaxSize().padding(start = 3.dp, end = 3.dp, top = 3.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(Modifier.fillMaxWidth().height(mediaH), contentAlignment = Alignment.Center) {
                                FeedImage(
                                    trio.video?.cover.orEmpty(),
                                    Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                                    RoundedCornerShape(13.dp),
                                )
                            }
                            Box(
                                Modifier.fillMaxWidth().height(textH).padding(horizontal = 4.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                BasicText(
                                    trio.video?.title.orEmpty().ifBlank { "再抽一次" },
                                    style = AppText.normal(11.5f).copy(
                                        color = AppColors.primary,
                                        textAlign = TextAlign.Center,
                                        lineHeight = 15.sp,
                                        fontWeight = AppText.weight(FontWeight.Medium),
                                    ),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            BasicText(
                                "视频",
                                style = AppText.normal(10f).copy(color = AppColors.secondary.copy(alpha = 0.7f)),
                                maxLines = 1,
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                    // UP 主卡
                    Box(
                        Modifier
                            .weight(1f)
                            .height(cardH)
                            .clip(RoundedCornerShape(16.dp))
                            .background(AppColors.page)
                            .clickable(enabled = trio.up != null) { trio.up?.let { close { onOpenUp(it) } } },
                    ) {
                        Column(
                            Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(Modifier.fillMaxWidth().height(mediaH), contentAlignment = Alignment.Center) {
                                Box(Modifier.size(46.dp).clip(CircleShape)) {
                                    FeedImage(trio.up?.upFace.orEmpty(), Modifier.fillMaxSize(), CircleShape)
                                }
                            }
                            Box(
                                Modifier.fillMaxWidth().height(textH).padding(horizontal = 4.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                BasicText(
                                    trio.up?.upName.orEmpty().ifBlank { "…" },
                                    style = AppText.normal(11.5f).copy(
                                        color = AppColors.primary,
                                        textAlign = TextAlign.Center,
                                        lineHeight = 15.sp,
                                        fontWeight = AppText.weight(FontWeight.Medium),
                                    ),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            BasicText(
                                "UP 主",
                                style = AppText.normal(10f).copy(color = AppColors.secondary.copy(alpha = 0.7f)),
                                maxLines = 1,
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                    // 盲盒卡：点一下先抖再炸，然后随机播一条
                    Box(
                        Modifier
                            .weight(1f)
                            .height(cardH)
                            .clip(RoundedCornerShape(16.dp))
                            .background(AppColors.page)
                            .clickable(enabled = !opening) { openBlind() },
                    ) {
                        Column(
                            Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                Modifier.fillMaxWidth().height(mediaH),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                                // 炸开的光点：从盒子四周往外飞，越飞越淡
                                if (burst.value > 0.001f) {
                                    Canvas(Modifier.fillMaxSize()) {
                                        val c = Offset(size.width / 2f, size.height / 2f)
                                        val palette = listOf(
                                            Color(0xFFFF8AC4),
                                            Color(0xFFB07BFF),
                                            Color(0xFF6FC8FF),
                                            Color(0xFFFFD34D),
                                            Color.White,
                                        )
                                        val p = burst.value
                                        repeat(10) { i ->
                                            val ang = Math.toRadians((i * 36 + 9).toDouble())
                                            val r = size.width * (0.20f + 0.32f * p)
                                            drawCircle(
                                                color = palette[i % palette.size].copy(alpha = (1f - p).coerceIn(0f, 1f)),
                                                radius = size.width * 0.042f * (1.15f - p * 0.5f),
                                                center = Offset(
                                                    c.x + cos(ang).toFloat() * r,
                                                    c.y + sin(ang).toFloat() * r * 0.86f,
                                                ),
                                            )
                                        }
                                    }
                                }
                                Canvas(
                                    Modifier
                                        .size(46.dp)
                                        .graphicsLayer {
                                            rotationZ = shake.value * 9f
                                            val s = 1f + burst.value * 0.18f
                                            scaleX = s
                                            scaleY = s
                                        }
                                ) {
                                    val w = size.width
                                    val h = size.height
                                    // 盒盖
                                    drawRoundRect(
                                        brush = Brush.verticalGradient(
                                            0f to Color(0xFFFFC0E1),
                                            1f to Color(0xFF9B7BFF),
                                        ),
                                        topLeft = Offset(w * 0.06f, h * 0.23f),
                                        size = Size(w * 0.88f, h * 0.20f),
                                        cornerRadius = CornerRadius(w * 0.07f),
                                    )
                                    // 盒身：粉 → 紫 → 蓝，和右上角那两只玻璃图标同一套色
                                    drawRoundRect(
                                        brush = Brush.verticalGradient(
                                            0f to Color(0xFFFF9ED0),
                                            0.55f to Color(0xFFB07BFF),
                                            1f to Color(0xFF6FC8FF),
                                        ),
                                        topLeft = Offset(w * 0.13f, h * 0.37f),
                                        size = Size(w * 0.74f, h * 0.52f),
                                        cornerRadius = CornerRadius(w * 0.09f),
                                    )
                                    // 竖向丝带
                                    drawRect(
                                        color = Color.White.copy(alpha = 0.92f),
                                        topLeft = Offset(w * 0.435f, h * 0.23f),
                                        size = Size(w * 0.13f, h * 0.66f),
                                    )
                                    // 蝴蝶结
                                    drawCircle(Color.White, radius = w * 0.115f, center = Offset(w * 0.35f, h * 0.15f))
                                    drawCircle(Color.White, radius = w * 0.115f, center = Offset(w * 0.65f, h * 0.15f))
                                    drawCircle(Color(0xFFFFD34D), radius = w * 0.05f, center = Offset(w * 0.5f, h * 0.17f))
                                    // 盒盖高光
                                    drawRoundRect(
                                        color = Color.White.copy(alpha = 0.38f),
                                        topLeft = Offset(w * 0.12f, h * 0.265f),
                                        size = Size(w * 0.30f, h * 0.065f),
                                        cornerRadius = CornerRadius(w * 0.03f),
                                    )
                                }
                            }
                            }
                            Box(
                                Modifier.fillMaxWidth().height(textH).padding(horizontal = 4.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                BasicText(
                                    if (opening) "开箱中…" else "开一条随机的",
                                    style = AppText.normal(11.5f).copy(
                                        color = AppColors.primary,
                                        textAlign = TextAlign.Center,
                                        lineHeight = 15.sp,
                                        fontWeight = AppText.weight(FontWeight.Medium),
                                    ),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            BasicText(
                                "盲盒",
                                style = AppText.normal(10f).copy(color = AppColors.secondary.copy(alpha = 0.7f)),
                                maxLines = 1,
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp)
                        .height(42.dp)
                        .clip(RoundedCornerShape(21.dp))
                        .background(AppColors.page)
                        .clickable(enabled = !opening) { onReroll() },
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        "🎲 再来一局",
                        style = AppText.normal(13.5f).copy(color = AppColors.primary),
                    )
                }
            }
        }
    }
}
