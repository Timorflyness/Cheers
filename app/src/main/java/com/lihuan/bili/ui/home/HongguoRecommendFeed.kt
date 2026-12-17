package com.lihuan.bili.ui.home

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.lihuan.bili.data.HongguoAi
import com.lihuan.bili.data.HongguoLocal
import com.lihuan.bili.data.HongguoStream
import com.lihuan.bili.data.HongguoStreamDataSourceFactory
import com.lihuan.bili.ui.components.FeedImage
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 「推荐」做成短视频流（22.99）：整屏竖着刷，一屏一部剧，自动播第一集。
 * 上滑换下一部、下滑回上一部；一部剧播完自动下一集，整季播完自动滑到下一部。
 * 右侧收藏/详情，底部「观看完整剧情」进详情选集。
 */
@UnstableApi
@Composable
fun HongguoRecommendOverlay(
    dramas: List<HongguoAi.Drama>,
    startIndex: Int,
    onClose: () -> Unit,
    onDetail: (HongguoAi.Drama) -> Unit,
) {
    if (dramas.isEmpty()) {
        Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().background(Color(0xFF0A0A0C)), contentAlignment = Alignment.Center) {
                BasicText("推荐还没拉到内容，退出去重进一下", style = AppText.normal(13f).copy(color = Color.White))
            }
        }
        return
    }
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        FeedBody(dramas, startIndex, onClose, onDetail)
    }
}

@UnstableApi
@Composable
private fun FeedBody(
    dramas: List<HongguoAi.Drama>,
    startIndex: Int,
    onClose: () -> Unit,
    onDetail: (HongguoAi.Drama) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val seed = dramas.getOrNull(startIndex)
    var items by remember {
        mutableStateOf(dramas.distinctBy { HongguoAi.titleKey(it.title) })
    }
    val firstPage = remember {
        val i = items.indexOfFirst { it.seriesId == seed?.seriesId }
        if (i >= 0) i else startIndex.coerceIn(0, items.lastIndex.coerceAtLeast(0))
    }
    val pager = rememberPagerState(initialPage = firstPage) { items.size }
    val page = pager.currentPage
    val drama = items.getOrNull(page) ?: items.first()

    var loadMore by remember { mutableStateOf(false) }
    // 纯随机推荐：榜单只当素材池，顺序每次打散；已出现过的剧（按剧名）不再来第二条
    LaunchedEffect(page, items.size) {
        if (!loadMore && page >= items.size - 3) {
            loadMore = true
            runCatching {
                val seenIds = items.map { it.seriesId }.toSet()
                val seenKeys by lazy { items.map { HongguoAi.titleKey(it.title) }.toSet() }
                repeat(3) {
                    val more = HongguoAi.randomPicks(
                        context,
                        exclude = seenIds,
                        excludeKeys = seenKeys,
                        want = 12,
                    )
                    val known = items.map { HongguoAi.titleKey(it.title) }.toSet()
                    val fresh = more.filter { HongguoAi.titleKey(it.title) !in known }
                    if (fresh.isNotEmpty()) {
                        items = items + fresh
                        return@runCatching
                    }
                }
            }
            loadMore = false
        }
    }

    var episodes by remember { mutableStateOf<List<HongguoAi.Episode>>(emptyList()) }
    var epIndex by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var stream by remember { mutableStateOf<HongguoStream?>(null) }
    var vAspect by remember { androidx.compose.runtime.mutableFloatStateOf(16f / 9f) }
    var retryTick by remember { mutableIntStateOf(0) }
    var favorited by remember { mutableStateOf(HongguoLocal.isFavorite(context, drama.seriesId)) }
    var paused by remember { mutableStateOf(false) }

    val player = remember {
        val renderers = DefaultRenderersFactory(context).setEnableDecoderFallback(true)
        ExoPlayer.Builder(context, renderers).build().apply {
            playWhenReady = true
            addListener(object : Player.Listener {
                override fun onVideoSizeChanged(size: androidx.media3.common.VideoSize) {
                    if (size.height > 0) {
                        val a = size.width * size.pixelWidthHeightRatio / size.height
                        if (a > 0.3f && a < 2.6f) vAspect = a
                    }
                }
            })
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }

    // 翻到新剧：拉分集、记历史、收藏状态刷新
    LaunchedEffect(page) {
        loading = true
        err = null
        epIndex = 0
        episodes = emptyList()
        favorited = HongguoLocal.isFavorite(context, drama.seriesId)
        HongguoLocal.recordHistory(context, drama)
        episodes = runCatching { HongguoAi.episodes(context, drama.seriesId) }.getOrElse { emptyList() }
        if (episodes.isEmpty()) {
            loading = false
            err = "这一季没拿到分集列表"
        }
    }

    // 预取好的流：滑到下一部/下一集时直接用，不用再等 moov
    val warm = remember { mutableMapOf<String, HongguoStream>() }

    // 起播：优先用预取好的流，没有再取地址边下边解
    LaunchedEffect(page, episodes, epIndex, retryTick) {
        val ep = episodes.getOrNull(epIndex) ?: return@LaunchedEffect
        err = null
        loading = true
        vAspect = 16f / 9f
        runCatching { player.stop() }
        val cached = warm.remove(ep.id)
        val old = stream
        if (old != null && old !== cached) {
            runCatching { old.cancel() }
            stream = null
        }
        try {
            val s = cached ?: withContext(Dispatchers.IO) {
                val info = HongguoAi.playInfo(context, ep.id, null)
                if (info.url.isBlank()) throw IllegalStateException("红果没给这一集的播放地址")
                HongguoStream.open(context, ep.id, info.url, info.keyHex).also {
                    it.start(scope)
                    it.awaitReady()
                }
            }
            stream = s
            player.setMediaSource(
                ProgressiveMediaSource.Factory(HongguoStreamDataSourceFactory(s))
                    .createMediaSource(androidx.media3.common.MediaItem.fromUri(android.net.Uri.fromFile(s.file))),
            )
            player.prepare()
            player.play()
            loading = false
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            loading = false
            err = e.message ?: "这一集没播起来"
        }
    }

    // 在短视频流里看也算进度，回到详情页能接着看
    LaunchedEffect(page, epIndex, episodes) {
        val ep = episodes.getOrNull(epIndex) ?: return@LaunchedEffect
        HongguoLocal.saveProgress(context, drama.seriesId, epIndex, ep.number)
    }

    // 预取：同一部剧的下一集 + 下一页的第一集，滑过去直接有画面，不转圈
    LaunchedEffect(page, epIndex, stream) {
        if (stream == null) return@LaunchedEffect
        delay(500)
        suspend fun preload(ep: HongguoAi.Episode) {
            if (warm.containsKey(ep.id)) return
            if (warm.size >= 5) warm.remove(warm.keys.first())
            runCatching {
                val info = HongguoAi.playInfo(context, ep.id, null)
                if (info.url.isBlank()) return@runCatching
                val s = HongguoStream.open(context, ep.id, info.url, info.keyHex)
                s.start(scope)
                s.awaitReady()
                warm[ep.id] = s
            }
        }
        withContext(Dispatchers.IO) {
            episodes.getOrNull(epIndex + 1)?.let { preload(it) }
            val nd = items.getOrNull(page + 1)
            if (nd != null) {
                val eps = runCatching { HongguoAi.episodes(context, nd.seriesId) }
                    .getOrDefault(emptyList())
                eps.firstOrNull()?.let { preload(it) }
            }
        }
    }

    // 自动连播：播完下一集，整季播完自动滑下一部

    LaunchedEffect(player, page, epIndex, episodes) {
        var handled = false
        while (true) {
            val ended = player.playbackState == Player.STATE_ENDED
            if (ended && !handled) {
                handled = true
                if (epIndex + 1 < episodes.size) {
                    epIndex += 1
                } else if (page + 1 < items.size) {
                    runCatching { pager.animateScrollToPage(page + 1) }
                }
            }
            if (!ended) handled = false
            delay(400)
        }
    }

    // 进度 / 拖动预览
    var progress by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    LaunchedEffect(player) {
        while (true) {
            progress = runCatching { player.currentPosition }.getOrDefault(0L)
            duration = runCatching { player.duration }.getOrDefault(0L).coerceAtLeast(0L)
            delay(300)
        }
    }

    VerticalPager(
        state = pager,
        modifier = Modifier.fillMaxSize().background(Color(0xFF000000)),
    ) { i ->
        val d = items.getOrNull(i) ?: return@VerticalPager
        Box(Modifier.fillMaxSize()) {
            // 未轮到的页只放封面，别同时开一堆播放器
            if (i != page) {
                FeedImage(
                    d.cover,
                    Modifier.fillMaxSize(),
                    shape = RoundedCornerShape(0.dp),
                    contentScale = ContentScale.Crop,
                    showShimmer = false,
                    placeholder = Color(0xFF101014),
                )
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(listOf(Color(0x33000000), Color(0x99000000))),
                    ),
                )
                return@Box
            }

            // 纯黑打底，上下留白就是黑的，不再糊一层封面颜色
            Box(Modifier.fillMaxSize().background(Color(0xFF000000)))
            AndroidView(
                factory = { ctx ->
                    val exo = player
                    PlayerView(ctx).apply {
                        useController = false
                        setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                        setBackgroundColor(android.graphics.Color.TRANSPARENT)
                        isClickable = false
                        isFocusable = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        this.player = exo
                    }
                },
                update = { it.player = player },
                modifier = Modifier.fillMaxWidth().aspectRatio(vAspect.coerceIn(0.35f, 2.4f)).align(Alignment.Center),
            )

            // 顶部压一层黑（状态栏要看得清），底部渐变只压到能看清字，别把画面压暗
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(120.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xE6000000), Color(0x99000000), Color(0x00000000)),
                        ),
                    ),
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color(0x00000000),
                            0.62f to Color(0x33000000),
                            1f to Color(0xB3000000),
                        ),
                    ),
            )

            // 单击暂停/继续
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = {
                                if (player.isPlaying) {
                                    player.pause()
                                    paused = true
                                } else {
                                    player.play()
                                    paused = false
                                }
                            },
                        )
                    },
            )

            // 顶部：推荐 + 关闭
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    "推荐",
                    style = AppText.title(15f).copy(color = Color.White),
                    modifier = Modifier.weight(1f),
                )
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Color(0x66000000))
                        .clickable(onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText("✕", style = AppText.normal(15f).copy(color = Color.White))
                }
            }

            // 右侧操作栏
            Column(
                Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 12.dp, bottom = 150.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color(0x66000000))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            val added = HongguoLocal.toggleFavorite(context, d)
                            favorited = added
                            Toast.makeText(context, if (added) "已收藏" else "已取消收藏", Toast.LENGTH_SHORT).show()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        if (favorited) "♥" else "♡",
                        style = AppText.normal(19f).copy(color = if (favorited) Color(0xFFFF5C8A) else Color.White),
                    )
                }
                BasicText(
                    "${d.episodeCount}集",
                    style = AppText.normal(10.5f).copy(color = Color(0xCCFFFFFF)),
                    modifier = Modifier.padding(top = 3.dp),
                )
                Spacer(Modifier.height(16.dp))
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color(0x66000000))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onDetail(d) },
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText("≡", style = AppText.normal(17f).copy(color = Color.White))
                }
                BasicText(
                    "详情",
                    style = AppText.normal(10.5f).copy(color = Color(0xCCFFFFFF)),
                    modifier = Modifier.padding(top = 3.dp),
                )
            }

            // 底部信息 + 观看完整剧情
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                BasicText(
                    d.title,
                    style = AppText.title(15f).copy(color = Color.White),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                BasicText(
                    buildString {
                        append("第 ").append(episodes.getOrNull(epIndex)?.number ?: (epIndex + 1)).append(" 集")
                        if (episodes.isNotEmpty()) append(" · 共 ").append(episodes.size).append(" 集")
                        if (d.score.isNotBlank()) append(" · ").append(d.score)
                    },
                    style = AppText.normal(11.5f).copy(color = Color(0xCCFFFFFF)),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(8.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(50))
                        .background(Color(0x33FFFFFF))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onDetail(d) }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        "观看完整剧情 · 共${d.episodeCount}集",
                        style = AppText.normal(12.5f, FontWeight.Medium).copy(color = Color.White),
                    )
                }
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color(0x22FFFFFF)),
                ) {
                    val frac = if (duration > 0) (progress.toFloat() / duration).coerceIn(0f, 1f) else 0f
                    Box(
                        Modifier.fillMaxWidth(frac).height(2.dp).background(Color.White),
                    )
                }
            }

            if (paused) {
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(Color(0x88000000)),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText("▶", style = AppText.normal(22f).copy(color = Color.White))
                }
            }

            // 不转圈：换视频时停在上一条，等流准备好直接出画面
            if (err != null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        BasicText(
                            err.orEmpty(),
                            style = AppText.normal(12f).copy(color = Color(0xCCFFFFFF)),
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(Color(0x33FFFFFF))
                                    .clickable { retryTick++ }
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                            ) {
                                BasicText("重试", style = AppText.normal(12f).copy(color = Color.White))
                            }
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(Color(0x33FFFFFF))
                                    .clickable { scope.launch { if (page + 1 < items.size) pager.animateScrollToPage(page + 1) } }
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                            ) {
                                BasicText("下一部", style = AppText.normal(12f).copy(color = Color.White))
                            }
                        }
                    }
                }
            }
        }
    }
}
