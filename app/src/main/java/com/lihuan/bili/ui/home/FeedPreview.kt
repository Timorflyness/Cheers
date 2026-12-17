package com.lihuan.bili.ui.home

import android.view.LayoutInflater
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.lihuan.bili.data.BiliApi
import com.lihuan.bili.data.VideoItem
import com.lihuan.bili.player.PlayerHolder

/** 首页首条封面上那只静音自动播放的小播放器：全局只留一只，换条目就换流，不新建解码器。 */
object FeedPreview {
    private var exo: ExoPlayer? = null

    fun player(ctx: android.content.Context): ExoPlayer {
        val old = exo
        if (old != null) return old
        val p = ExoPlayer.Builder(ctx.applicationContext).build()
        // 首页预览一律静音：不抢焦点、不在首页突然出声
        p.volume = 0f
        exo = p
        return p
    }

    fun pause() {
        exo?.let { runCatching { it.pause() } }
    }

    /** 做梦模式弹窗：记住本来在播没播，点「继续观看」时接着放 */
    private var nightWasPlaying = false

    fun pauseForNight() {
        val p = exo ?: return
        nightWasPlaying = runCatching { p.isPlaying }.getOrDefault(false)
        runCatching { p.pause() }
    }

    fun resumeAfterNight() {
        val p = exo
        if (p != null && nightWasPlaying) runCatching { p.play() }
        nightWasPlaying = false
    }

    fun stop() {
        exo?.let {
            runCatching { it.stop() }
            runCatching { it.clearMediaItems() }
        }
    }

    /** 首页封面预览是不是正在播：连续观看计时用得上 */
    val isPlaying: Boolean get() = runCatching { exo?.isPlaying == true }.getOrDefault(false)
}

/**
 * 首条封面上盖一层播放器：详情补 cid → 取流 → 直接播，声音关掉。
 * 取流没回来之前什么都不画，底下还是那张封面，不会先露一块黑。
 */
@Composable
fun AutoPreview(
    item: VideoItem,
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!active || item.bvid.isBlank()) {
        LaunchedEffect(item.bvid, active) { FeedPreview.pause() }
        return
    }
    val ctx = LocalContext.current
    val exo = remember { FeedPreview.player(ctx) }
    var ready by remember(item.bvid) { mutableStateOf(false) }
    // 滑走时暂停、滑回来接着放：流已经在播放器里了，不重新取
    LaunchedEffect(active, ready) {
        if (ready) runCatching { if (exo.playbackState == ExoPlayer.STATE_ENDED) exo.seekTo(0L); exo.play() }
    }

    LaunchedEffect(item.bvid) {
        ready = false
        // 首页预览用最低档就够：封面那么小，清晰度看不出差别，省流量也起得快
        val detail = runCatching { BiliApi.videoDetail(item.bvid) }.getOrNull()
        val cid = detail?.cid ?: 0L
        if (cid <= 0L) return@LaunchedEffect
        val qn = 32
        val src = runCatching { BiliApi.playSource(item.bvid, cid, qn) }.getOrNull()
            ?: return@LaunchedEffect
        if (src.qualities.isEmpty()) return@LaunchedEffect
        val media = runCatching {
            PlayerHolder.slotSource(src, qn, item.title, item.upName, item.cover, item.bvid)
        }.getOrNull() ?: return@LaunchedEffect
        runCatching {
            exo.stop()
            exo.setMediaSource(media)
            exo.prepare()
            exo.playWhenReady = true
        }
        ready = true
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { exo.stop() }
        }
    }

    if (!ready) return

    AndroidView(
        factory = { c ->
            (LayoutInflater.from(c)
                .inflate(com.lihuan.bili.R.layout.player_view, null) as PlayerView).apply {
                useController = false
                setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                isClickable = false
                isFocusable = false
                player = exo
            }
        },
        update = { view ->
            view.player = exo
            view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        },
        onRelease = { it.player = null },
        modifier = modifier.fillMaxSize(),
    )
}
