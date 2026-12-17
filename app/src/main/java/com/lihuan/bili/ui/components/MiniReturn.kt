package com.lihuan.bili.ui.components

import android.graphics.Outline
import android.view.LayoutInflater
import android.view.View
import android.view.ViewOutlineProvider
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import com.lihuan.bili.player.PlayerHolder
import com.lihuan.bili.ui.theme.AppColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 视频页返回后落到右下角的圆球：继续播当前视频，点一下再展开回播放页。 */
object MiniReturn {
    var bvid by mutableStateOf("")
        private set
    var title by mutableStateOf("")
        private set
    var cover by mutableStateOf("")
        private set
    var visible by mutableStateOf(false)
        private set

    /** 直播收出来的球：点开回原来的房间 */
    var roomId by mutableStateOf(0L)
        private set

    /** 圆球是从哪儿收出来的：点开要回同一个地方，从哪来回哪去 */
    enum class Origin { DETAIL, PORTRAIT, LIVE }

    var origin by mutableStateOf(Origin.DETAIL)
        private set

    /** 竖屏 feed 返回时接着播的那只播放器（竖屏每页是一只独立 slot 播放器）；
     *  普通详情页返回为 null，圆球用主播放器。 */
    var handoff by mutableStateOf<androidx.media3.exoplayer.ExoPlayer?>(null)
        private set

    /** 圆球关掉 / 展开回播放页时，把竖屏交过来的播放器收掉，免得两路声音一起响 */
    /** 把球里的播放器交出去（给竖屏第一页接管），这里只松手、不释放 */
    fun dropHandoff() {
        handoff = null
    }

    fun releaseHandoff() {
        val p = handoff ?: return
        handoff = null
        runCatching { p.pause() }
        runCatching { p.stop() }
        runCatching { p.clearMediaItems() }
        runCatching { p.release() }
        runCatching { PlayerHolder.setBackgroundPlayer(null) }
    }

    /** 圆球直径；收回动画的宽高和圆角都按这一组值算，落点才不会偏。 */
    val widthDp = 56
    val heightDp = 56
    val marginEndDp = 14
    // ★ 25.63.76：球要跟底栏同一行（垂直居中）：底栏下边距 24 + (栏高 58 - 球高 56) / 2 = 25dp。
    //   横向上底栏会自己收短（MainShell endInset 58dp）让出球的位置，所以不会压到「抖新」。
    val marginBottomDp = 25
    val cornerDp = 28

    fun show(
        bvid: String,
        title: String,
        cover: String,
        player: androidx.media3.exoplayer.ExoPlayer? = null,
        fromPortrait: Boolean = false,
    ) {
        if (bvid.isBlank()) return
        this.bvid = bvid
        this.title = title
        this.cover = cover
        handoff = player
        origin = if (fromPortrait || player != null) Origin.PORTRAIT else Origin.DETAIL
        visible = true
    }

    /** 直播间退出：主播放器还在播这一路直播，球直接接着用，不重建。 */
    fun showLive(roomId: Long, title: String, cover: String) {
        if (roomId <= 0L) return
        this.roomId = roomId
        this.bvid = "live:$roomId"
        this.title = title
        this.cover = cover
        handoff = null
        origin = Origin.LIVE
        visible = true
    }

    /** 只是收起界面，播放器不动：点圆球回播放页时要用。 */
    fun hide() {
        visible = false
    }

    /** 用户主动关掉圆球：连播放一起停。 */
    fun dismiss() {
        visible = false
        if (handoff != null) releaseHandoff() else PlayerHolder.pauseAndStop()
    }
}

/** 右下角悬浮圆球：位置、尺寸与视频页收回动画的终点保持一致，落地时不跳。 */
@Composable
fun MiniReturnBubble(modifier: Modifier = Modifier, onOpen: (Rect) -> Unit) {
    if (!MiniReturn.visible) return
    var bounds by remember { mutableStateOf(Rect.Zero) }
    // 圆球里要显示的那只播放器：竖屏 feed 交过来的是 slot 播放器，详情页返回则是主播放器
    val bubblePlayer = MiniReturn.handoff ?: PlayerHolder.player()
    // 视频页的 PlayerView 还没完全销毁时先别抢 surface，等一下再挂，避免两个 View 互相解绑
    var attachVideo by remember { mutableStateOf(false) }
    // surface 交接完、真正画出第一帧之前盖住封面，圆球落地不会闪黑
    var firstFrame by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(180)
        attachVideo = true
    }
    LaunchedEffect(attachVideo) {
        if (attachVideo) {
            // 某些机型换 surface 不再回调 onRenderedFirstFrame，兜底把画面放出来
            delay(420)
            firstFrame = true
        }
    }
    DisposableEffect(attachVideo) {
        if (!attachVideo) return@DisposableEffect onDispose { }
        val p = bubblePlayer
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                firstFrame = true
            }
        }
        p.addListener(listener)
        onDispose { p.removeListener(listener) }
    }

    val density = LocalDensity.current
    val screenWidthDp = with(density) {
        LocalWindowInfo.current.containerSize.width.toDp().value
    }
    val leftTarget = -(screenWidthDp - MiniReturn.widthDp - MiniReturn.marginEndDp * 2)
        .coerceAtMost(0f)
    var offsetXDp by remember { mutableFloatStateOf(0f) }
    var dragYDp by remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()

    val handed = MiniReturn.handoff
    var handPos by remember(handed) { mutableLongStateOf(0L) }
    var handDur by remember(handed) { mutableLongStateOf(0L) }
    var handPlaying by remember(handed) { mutableStateOf(false) }
    var handBuffering by remember(handed) { mutableStateOf(false) }
    var handEnded by remember(handed) { mutableStateOf(false) }
    LaunchedEffect(handed) {
        if (handed == null) return@LaunchedEffect
        while (true) {
            runCatching {
                handPos = handed.currentPosition
                handDur = handed.duration.coerceAtLeast(0L)
                handPlaying = handed.isPlaying
                handBuffering = handed.playbackState == Player.STATE_BUFFERING
                handEnded = handed.playbackState == Player.STATE_ENDED
            }
            delay(400)
        }
    }
    val playing = if (handed != null) handPlaying else PlayerHolder.playingNow
    val buffering = if (handed != null) handBuffering else PlayerHolder.bufferingNow
    val ended = if (handed != null) handEnded else PlayerHolder.endedNow
    val position = if (handed != null) handPos else PlayerHolder.tickPosition
    val duration = if (handed != null) handDur else PlayerHolder.tickDuration
    val accent = AppColors.accent

    val classicLift = if (com.lihuan.bili.data.Settings.glass) 0.dp else 64.dp
    Box(
        modifier
            .navigationBarsPadding()
            .padding(end = MiniReturn.marginEndDp.dp, bottom = MiniReturn.marginBottomDp.dp + classicLift)
            .offset(x = offsetXDp.dp, y = dragYDp.dp)
            .size(MiniReturn.widthDp.dp)
            .shadow(12.dp, CircleShape)
            .clip(CircleShape)
            // 深底：录屏里这层如果留白，surface 交接的那两百毫秒会先亮一个白圆再出画面
            .background(Color(0xFF111111))
            .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape)
            .onGloballyPositioned { bounds = it.boundsInWindow() },
    ) {
        // 先垫封面，TextureView 第一帧出来前不会露黑；封面还在下载时也保持深底，不要亮白。
        // 优先用已经解码在内存里的那张（一秒内重新拉图会有一下空帧，看着就是球里黑了一下）
        val cachedCover = remember(MiniReturn.cover) {
            runCatching { CoverCache.get(MiniReturn.cover) }.getOrNull()
        }
        if (cachedCover != null) {
            androidx.compose.foundation.Image(
                bitmap = cachedCover,
                contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            FeedImage(
                MiniReturn.cover,
                Modifier.fillMaxSize(),
                CircleShape,
                showShimmer = false,
                placeholder = Color(0xFF111111),
            )
        }
        if (attachVideo) {
            AndroidView(
                factory = { ctx ->
                    (LayoutInflater.from(ctx)
                        .inflate(com.lihuan.bili.R.layout.mini_player_view, null) as PlayerView).apply {
                        useController = false
                        isClickable = false
                        isFocusable = false
                        // 关键：播放器自带一块不透明的黑色遮罩（shutter），首帧没出来前会盖住底下的封面，
                        // 看起来就是「先黑一帧」。设成透明，没画面时直接露封面
                        setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                        // PlayerView 是真正的 Android View，Compose 的圆角裁剪不一定管得住它，
                        // 直接在 View 层把轮廓裁成圆的，视频不会露出方形四角
                        clipToOutline = true
                        outlineProvider = object : ViewOutlineProvider() {
                            override fun getOutline(view: View, outline: Outline) {
                                outline.setOval(0, 0, view.width, view.height)
                            }
                        }
                        player = bubblePlayer
                    }
                },
                update = { it.player = bubblePlayer },
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(if (firstFrame) 1f else 0f),
            )
        }

        if (firstFrame) {
            // 细进度环：贴着圆球边缘，能看出播到哪
            BubbleProgress(
                fraction = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f,
                accent = accent,
                modifier = Modifier.fillMaxSize(),
            )
            when {
                buffering -> BubbleBuffering(Modifier.align(Alignment.Center))
                !playing && ended -> BubblePlayIcon(Modifier.align(Alignment.Center))
                !playing -> BubblePauseIcon(Modifier.align(Alignment.Center))
                else -> PlayingBars(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 6.dp),
                )
            }
        }

        // 最上层：点开、长按关闭、上下滑关闭、左右拖吸边
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = {
                            Haptics.tap()
                            onOpen(bounds)
                        },
                        onLongPress = {
                            Haptics.longPress()
                            MiniReturn.dismiss()
                        },
                        onDoubleTap = {
                            // 双击圆球 = 播放/暂停（不用展开回整页也能控制）
                            Haptics.tick()
                            if (handed != null) {
                                runCatching { if (handed.isPlaying) handed.pause() else handed.play() }
                            } else {
                                runCatching { com.lihuan.bili.player.PlayerHolder.togglePlay() }
                            }
                        },
                    )
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onHorizontalDrag = { change, dx ->
                            change.consume()
                            offsetXDp = (offsetXDp + dx / density.density).coerceIn(leftTarget, 0f)
                        },
                        onDragEnd = {
                            val target = if (offsetXDp < leftTarget / 2f) leftTarget else 0f
                            Haptics.tick()
                            scope.launch {
                                animate(
                                    initialValue = offsetXDp,
                                    targetValue = target,
                                    animationSpec = spring(stiffness = 420f, dampingRatio = 0.82f),
                                ) { value, _ -> offsetXDp = value }
                            }
                        },
                    )
                }
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onVerticalDrag = { change, dy ->
                            change.consume()
                            dragYDp = (dragYDp + dy / density.density).coerceAtMost(0f)
                        },
                        onDragEnd = {
                            if (dragYDp < -34f) {
                                Haptics.longPress()
                                MiniReturn.dismiss()
                            } else {
                                scope.launch {
                                    animate(
                                        initialValue = dragYDp,
                                        targetValue = 0f,
                                        animationSpec = tween(180),
                                    ) { value, _ -> dragYDp = value }
                                }
                            }
                        },
                        onDragCancel = {
                            scope.launch {
                                animate(
                                    initialValue = dragYDp,
                                    targetValue = 0f,
                                    animationSpec = tween(180),
                                ) { value, _ -> dragYDp = value }
                            }
                        },
                    )
                },
        )
    }
}

@Composable
private fun BubbleProgress(fraction: Float, accent: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val stroke = 2.5.dp.toPx()
        val inset = stroke / 2f
        val arcSize = Size(size.width - stroke, size.height - stroke)
        drawArc(
            color = Color(0x33FFFFFF),
            startAngle = -90f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
        if (fraction > 0f) {
            drawArc(
                color = accent,
                startAngle = -90f,
                sweepAngle = 360f * fraction,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
        }
    }
}

@Composable
private fun BubbleBuffering(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "mini_buffer")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing)),
        label = "buffer_angle",
    )
    Box(
        modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(Color(0x8C000000)),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(18.dp)) {
            val stroke = 2.dp.toPx()
            rotate(angle) {
                drawArc(
                    color = Color.White.copy(alpha = 0.9f),
                    startAngle = 0f,
                    sweepAngle = 270f,
                    useCenter = false,
                    topLeft = Offset(stroke / 2f, stroke / 2f),
                    size = Size(size.width - stroke, size.height - stroke),
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
            }
        }
    }
}

@Composable
private fun BubblePauseIcon(modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(Color(0x8C000000)),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(16.dp)) {
            val barW = size.width * 0.22f
            val gap = size.width * 0.16f
            val h = size.height * 0.9f
            val top = (size.height - h) / 2f
            drawRoundRect(
                color = Color.White,
                topLeft = Offset((size.width - barW * 2 - gap) / 2f, top),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 3f),
            )
            drawRoundRect(
                color = Color.White,
                topLeft = Offset((size.width - barW * 2 - gap) / 2f + barW + gap, top),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 3f),
            )
        }
    }
}

@Composable
private fun BubblePlayIcon(modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(Color(0x8C000000)),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(16.dp)) {
            val w = size.width
            val h = size.height
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(w * 0.22f, h * 0.10f)
                lineTo(w * 0.92f, h * 0.50f)
                lineTo(w * 0.22f, h * 0.90f)
                close()
            }
            drawPath(path, Color.White)
        }
    }
}

@Composable
private fun PlayingBars(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "mini_bars")
    val h1 by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(380, delayMillis = 0), RepeatMode.Reverse),
        label = "bar1",
    )
    val h2 by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(380, delayMillis = 120), RepeatMode.Reverse),
        label = "bar2",
    )
    val h3 by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(380, delayMillis = 60), RepeatMode.Reverse),
        label = "bar3",
    )
    Box(
        modifier
            .clip(RoundedCornerShape(50))
            .background(Color(0x66000000))
            .padding(horizontal = 5.dp, vertical = 2.dp),
    ) {
        Canvas(Modifier.size(width = 15.dp, height = 8.dp)) {
            val barW = size.width / 5f
            val maxH = size.height
            val bars = floatArrayOf(h1, h2, h3)
            bars.forEachIndexed { index, frac ->
                val h = (maxH * frac).coerceAtLeast(1.5f)
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.92f),
                    topLeft = Offset(barW * (index * 2 + 0.5f), maxH - h),
                    size = Size(barW, h),
                    cornerRadius = CornerRadius(barW / 2f),
                )
            }
        }
    }
}

