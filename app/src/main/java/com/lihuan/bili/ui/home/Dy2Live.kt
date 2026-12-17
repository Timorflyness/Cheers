package com.lihuan.bili.ui.home

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.lihuan.bili.data.Dy2Api
import com.lihuan.bili.data.Dy2Media
import com.lihuan.bili.data.DyLive
import com.lihuan.bili.ui.components.AppIcon
import com.lihuan.bili.ui.components.RotatingLoader
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import com.lihuan.bili.ui.theme.DyColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private fun liveFindActivity(ctx: Context): Activity? {
    var c: Context? = ctx
    while (c != null) {
        if (c is Activity) return c
        c = (c as? ContextWrapper)?.baseContext
    }
    return null
}

/**
 * ★ 25.63.89：抖新里的「直播」分区页。
 *
 * 对着网页端 live.douyin.com 做的：上面一排分类（聊天/音乐/游戏/二次元/舞蹈/文化/生活/运动），
 * 游戏下面再挂二级分类（王者荣耀、和平精英…）；下面是两列直播间卡片（封面 + 在线人数 + 标题 + 主播）。
 * 数据全靠隐藏取数页在 live.douyin.com 源上走站点自己的签名 XHR。
 */
@Composable
internal fun Dy2LivePage(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val cats = remember { DyLive.DEFAULT_CATEGORIES }

    var catIdx by remember { mutableIntStateOf(0) }
    var subIdx by remember { mutableIntStateOf(-1) }
    var rooms by remember { mutableStateOf<List<DyLive.Room>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var refreshing by remember { mutableIntStateOf(0) }
    var room by remember { mutableStateOf<DyLive.Room?>(null) }

    // ★ 25.63.99：直播列表是白底，状态栏图标必须切成深色（以前沿用抖新的白色图标，
    //   白压白连时间/信号都看不见）；进了直播间（黑底）再切回白色。离开直播页也恢复白色。
    val liveView = LocalView.current
    val liveAct = remember(ctx) { liveFindActivity(ctx) }
    DisposableEffect(liveAct, liveView, room) {
        val c = liveAct?.window?.let { WindowCompat.getInsetsController(it, liveView) }
        val light = room == null
        c?.isAppearanceLightStatusBars = light
        c?.isAppearanceLightNavigationBars = light
        onDispose {
            c?.isAppearanceLightStatusBars = false
            c?.isAppearanceLightNavigationBars = false
        }
    }
    // ★ 25.63.95：往下滑翻页（每个分类不止首屏 15 间）
    var hasMore by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var moreFail by remember { mutableStateOf(false) }
    var moreNote by remember { mutableStateOf("") }
    var pageNo by remember { mutableIntStateOf(0) }
    val grid = rememberLazyGridState()
    val pageScope = rememberCoroutineScope()
    // ★ 25.63.94：以前这里在拉数据【之前】就 await grid.scrollToItem(0) ——
    //   列表为空时网格根本没进组合，scrollToItem 会一直挂起等布局，于是永远走不到取数那一步，
    //   这就是 89~93 版一直卡「正在加载直播…」转圈的真正原因。现在只把滚动当收尾动作、放后台。
    // ★ 25.63.93：加载中把进度实时显示出来（直连/隐藏页各自的结果、等到第几秒）
    var prog by remember { mutableStateOf("") }
    var waitedSec by remember { mutableIntStateOf(0) }
    LaunchedEffect(loading) {
        prog = ""
        waitedSec = 0
        if (!loading) return@LaunchedEffect
        var ticks = 0
        while (loading) {
            prog = DyLive.progress
            delay(250)
            ticks++
            if (ticks % 4 == 0) waitedSec = ticks / 4
        }
    }

    BackHandler(enabled = true) { onClose() }

    fun currentCat(): DyLive.Category {
        val c = cats.getOrNull(catIdx) ?: cats[0]
        return c.subs.getOrNull(subIdx) ?: c
    }

    // ★ 25.63.91：列表直接拉分类页 SSR（live.douyin.com/categorynew/<type>_<id>），不再走隐藏取数页
    LaunchedEffect(catIdx, subIdx, refreshing) {
        val gen0 = catIdx to subIdx
        rooms = emptyList()
        note = ""
        loading = true
        hasMore = true
        loadingMore = false
        moreFail = false
        moreNote = ""
        pageNo = 0
        DyLive.beginLoad("分类 ${currentCat().title}")
        val r = runCatching { DyLive.rooms(ctx, currentCat()) }.getOrNull()
        if (gen0 != (catIdx to subIdx)) return@LaunchedEffect
        if (r == null) {
            note = DyLive.lastNote.ifBlank { "没取到直播列表" }
            hasMore = false
        } else {
            rooms = r.rooms
            hasMore = r.hasMore && r.rooms.isNotEmpty()
            if (r.rooms.isNotEmpty()) {
                // 换分类后回到顶部（不阻塞主流程：这时候网格才刚进组合）
                pageScope.launch { runCatching { grid.scrollToItem(0) } }
            }
            if (r.rooms.isEmpty()) {
                note = DyLive.lastNote.ifBlank { "这个分类暂时没有主播在播" }
                hasMore = false
            }
        }
        loading = false
    }

    // ★ 25.63.95：滑到接近底部就翻下一页（隐藏页滚到底 + 钩它自己的翻页接口）
    LaunchedEffect(catIdx, subIdx, refreshing, rooms.size, hasMore, loading, moreFail) {
        if (loading || !hasMore || moreFail || loadingMore || rooms.isEmpty()) return@LaunchedEffect
        snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .collect { last ->
                if (last >= rooms.size - 6 && hasMore && !loadingMore && !loading) {
                    loadingMore = true
                    val gen = catIdx to subIdx
                    val round = pageNo
                    val pg = runCatching { DyLive.loadMore(ctx, currentCat(), round) }.getOrNull()
                    if (gen == (catIdx to subIdx)) {
                        if (pg != null && (pg.rooms.isNotEmpty() || !pg.hasMore)) {
                            if (pg.rooms.isEmpty()) {
                                hasMore = false
                            } else {
                                val seen = rooms.map { it.webRid }.toHashSet()
                                val add = pg.rooms.filter { seen.add(it.webRid) }
                                rooms = rooms + add
                                pageNo = round + 1
                                if (pg.rooms.size < 10 || add.isEmpty()) hasMore = false
                            }
                        } else {
                            moreFail = true
                            moreNote = DyLive.lastNote.ifBlank { "没取到更多" }
                        }
                    }
                    loadingMore = false
                }
            }
    }

    // ★ 25.63.98：直播分区支持左右滑动切换（当前在一级分区就切一级；选中了二级分区就切二级）
    val density = LocalDensity.current
    val swipePx = with(density) { 64.dp.toPx() }
    Box(
        Modifier
            .fillMaxSize()
            .background(DyColors.page)
            .pointerInput(catIdx, subIdx) {
                var total = 0f
                detectHorizontalDragGestures(
                    onDragStart = { total = 0f },
                    onHorizontalDrag = { _, drag -> total += drag },
                    onDragEnd = {
                        if (total <= -swipePx) {
                            val subs = cats.getOrNull(catIdx)?.subs.orEmpty()
                            if (subIdx >= 0 && subs.isNotEmpty()) {
                                subIdx = (subIdx + 1) % subs.size
                            } else {
                                val n = (catIdx + 1) % cats.size
                                catIdx = n
                                subIdx = -1
                            }
                        } else if (total >= swipePx) {
                            val subs = cats.getOrNull(catIdx)?.subs.orEmpty()
                            if (subIdx >= 0 && subs.isNotEmpty()) {
                                subIdx = (subIdx - 1 + subs.size) % subs.size
                            } else {
                                val n = (catIdx - 1 + cats.size) % cats.size
                                catIdx = n
                                subIdx = -1
                            }
                        }
                    },
                )
            },
    ) {
        Column(Modifier.fillMaxSize().padding(top = topInset)) {
            // 顶栏
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(38.dp).clip(CircleShape).background(DyColors.field).clickable { onClose() },
                    contentAlignment = Alignment.Center,
                ) { AppIcon(Icons.AutoMirrored.Rounded.ArrowBack, DyColors.t1, 20.dp) }
                Spacer(Modifier.width(10.dp))
                BasicText(
                    "直播",
                    style = AppText.normal(17f, FontWeight.Bold).copy(color = DyColors.t1),
                )
                Spacer(Modifier.weight(1f))
                if (loading) {
                    RotatingLoader(size = 16.dp, color = DyColors.t2)
                    Spacer(Modifier.width(10.dp))
                }
                Box(
                    Modifier.size(38.dp).clip(CircleShape).background(DyColors.field).clickable { refreshing++ },
                    contentAlignment = Alignment.Center,
                ) { AppIcon(Icons.Rounded.Refresh, DyColors.t1, 18.dp) }
            }
            // 一级分类
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(cats) { i, c ->
                    LiveChip(c.title, i == catIdx) {
                        if (catIdx != i || subIdx != -1) {
                            catIdx = i
                            subIdx = -1
                        }
                    }
                }
            }
            // 二级分类（游戏下面）
            val subs = cats.getOrNull(catIdx)?.subs.orEmpty()
            if (subs.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(subs) { i, s ->
                        LiveChip(s.title, subIdx == i) { subIdx = if (subIdx == i) -1 else i }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))

            if (rooms.isEmpty()) {
                Box(Modifier.fillMaxWidth().padding(top = 72.dp), contentAlignment = Alignment.TopCenter) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (loading) {
                            RotatingLoader(size = 22.dp, color = Color(0xFFBDBDBD))
                            Spacer(Modifier.height(10.dp))
                            BasicText(
                                "正在加载直播…" + if (waitedSec > 0) " ${waitedSec}s" else "",
                                style = AppText.normal(12f, FontWeight.Normal).copy(color = DyColors.t2),
                            )
                            if (prog.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                BasicText(
                                    prog,
                                    style = AppText.normal(11.5f, FontWeight.Normal).copy(color = DyColors.t2),
                                    modifier = Modifier.padding(horizontal = 26.dp),
                                )
                            }
                        }
                        if (note.isNotBlank()) {
                            Spacer(Modifier.height(10.dp))
                            BasicText(
                                note + "\n（点右上角刷新重试）",
                                style = AppText.normal(12.5f, FontWeight.Normal).copy(color = DyColors.t2),
                                modifier = Modifier.padding(horizontal = 30.dp),
                            )
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    state = grid,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 2.dp, bottom = navBottom + 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(count = rooms.size, key = { i -> rooms[i].webRid + "#" + i }) { i ->
                        val r = rooms.getOrNull(i) ?: return@items
                        LiveCard(r) { room = r }
                    }
                    item(key = "live-footer", span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                            when {
                                loadingMore -> Row(verticalAlignment = Alignment.CenterVertically) {
                                    RotatingLoader(size = 14.dp, color = DyColors.t2)
                                    Spacer(Modifier.width(8.dp))
                                    BasicText(
                                        "正在加载更多直播…",
                                        style = AppText.normal(12f, FontWeight.Normal).copy(color = DyColors.t2),
                                    )
                                }
                                moreFail -> BasicText(
                                    "加载更多失败，点这里重试" + if (moreNote.isNotBlank()) "\n$moreNote" else "",
                                    style = AppText.normal(12f, FontWeight.Normal).copy(color = DyColors.t2),
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.clip(RoundedCornerShape(50)).background(DyColors.field)
                                        .clickable { moreFail = false }.padding(horizontal = 14.dp, vertical = 7.dp),
                                )
                                !hasMore -> BasicText(
                                    "没有更多直播了",
                                    style = AppText.normal(12f, FontWeight.Normal).copy(color = DyColors.t2),
                                )
                            }
                        }
                    }
                }
            }
        }

        // 隐藏页：平时闲置不加载；只有 OkHttp 直连拿不到分类/房间数据时，才用它照常打开 SSR 页把 DOM 读回来
        Box(Modifier.size(1.dp).clipToBounds()) {
            AndroidView(
                factory = { c -> DyLive.shared(c) },
                modifier = Modifier.requiredSize(1280.dp, 760.dp).alpha(0f),
                onRelease = { DyLive.detach(it) },
            )
        }

        room?.let { r ->
            Dy2LiveRoom(room = r, onClose = { room = null })
        }
    }
}

@Composable
private fun LiveChip(text: String, on: Boolean, onClick: () -> Unit) {
    BasicText(
        text,
        style = AppText.normal(13f, if (on) FontWeight.SemiBold else FontWeight.Normal)
            .copy(color = if (on) Color.White else DyColors.t2),
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (on) AppColors.accent else DyColors.field)
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 7.dp),
    )
}

@Composable
private fun LiveCard(r: DyLive.Room, onClick: () -> Unit) {
    Column(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(DyColors.field)
            .clickable { onClick() },
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.35f)) {
            if (r.cover.isNotBlank()) {
                AsyncImage(
                    model = r.cover,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(Modifier.fillMaxSize().background(Color(0xFF2A2C33)))
            }
            if (r.viewers.isNotBlank()) {
                BasicText(
                    r.viewers + " 在看",
                    style = AppText.normal(10f, FontWeight.Normal).copy(color = Color.White),
                    maxLines = 1,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color(0x99000000))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xFFFF2D55))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                BasicText(
                    "直播中",
                    style = AppText.normal(9.5f, FontWeight.SemiBold).copy(color = Color.White),
                )
            }
        }
        Column(Modifier.padding(horizontal = 8.dp, vertical = 7.dp)) {
            BasicText(
                r.title.ifBlank { "直播间" },
                style = AppText.normal(12.5f, FontWeight.Medium).copy(color = DyColors.t1),
                maxLines = 2,
                minLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            BasicText(
                r.nick,
                style = AppText.normal(11f, FontWeight.Normal).copy(color = DyColors.t2),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * ★ 25.63.89：直播间播放页（原生 ExoPlayer 放 HLS）。
 *
 * · 清晰度：从进房接口拿到的各档 HLS（原画/蓝光/超清/高清/标清/流畅）横排切换
 * · 全屏：一键横屏铺满（进全屏自动收起控制条，点一下唤出，3.5 秒自己收）
 * · 弹幕：另一只隐藏页开着 live.douyin.com/<web_rid>，用 JS 钩住聊天区文字回传，左下角滚动展示
 */
@Composable
internal fun Dy2LiveRoom(room: DyLive.Room, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val act = remember(ctx) { liveFindActivity(ctx) }

    var info by remember { mutableStateOf<DyLive.Room?>(room) }
    var loading by remember { mutableStateOf(true) }
    var note by remember { mutableStateOf("") }
    var qIdx by remember { mutableIntStateOf(0) }
    var fullscreen by remember { mutableStateOf(false) }
    var controls by remember { mutableStateOf(true) }
    var muted by remember { mutableStateOf(false) }
    var dmOn by remember { mutableStateOf(true) }
    // ★ 25.63.97：按流本身的比例摆画面（竖屏直播流是 9:16，以前硬套 16:9 框会缩成中间一小条）
    var videoAspect by remember { mutableFloatStateOf(16f / 9f) }
    val dm = remember { mutableStateListOf<String>() }
    val chatState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // ★ 25.63.98：关注 / 取消关注（用抖新主取数页已有的登录态）
    var following by remember(room.webRid) { mutableStateOf(false) }
    var followBusy by remember(room.webRid) { mutableStateOf(false) }
    fun toggleFollow() {
        if (followBusy) return
        val s = (info?.secUid ?: room.secUid).trim()
        if (s.isEmpty()) {
            Toast.makeText(ctx, "这个主播暂时拿不到关注信息", Toast.LENGTH_SHORT).show()
            return
        }
        val want = !following
        followBusy = true
        scope.launch {
            val ok = runCatching { Dy2Api.follow(s, want) }.getOrDefault(false)
            followBusy = false
            if (ok) {
                following = want
                Toast.makeText(ctx, if (want) "已关注主播" else "已取消关注", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(ctx, "关注失败，请确认已登录抖音", Toast.LENGTH_SHORT).show()
            }
        }
    }
    LaunchedEffect(room.webRid, info?.secUid) {
        val s = (info?.secUid ?: room.secUid).trim()
        if (s.isNotEmpty()) {
            val st = runCatching { Dy2Api.followState(s) }.getOrNull()
            if (st != null) following = st
        }
    }
    // ★ 25.63.95：直播间下方评论区 —— 跟弹幕同一路实时消息，自动滚到最新
    LaunchedEffect(dm.size) {
        if (dm.isNotEmpty()) runCatching { chatState.scrollToItem(dm.lastIndex) }
    }

    BackHandler(enabled = true) {
        if (fullscreen) fullscreen = false else onClose()
    }

    // 播放器：直播流不进短视频缓存，走「其他视频」记账口径
    val exo = remember {
        runCatching {
            ExoPlayer.Builder(ctx.applicationContext)
                .setMediaSourceFactory(DefaultMediaSourceFactory(Dy2Media.liveSource()))
                .build()
        }.getOrNull()
    }
    DisposableEffect(Unit) {
        onDispose { runCatching { exo?.release() } }
    }
    DisposableEffect(exo) {
        val l = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                val w0 = videoSize.width
                val h0 = videoSize.height
                if (w0 > 0 && h0 > 0) {
                    val rot = videoSize.unappliedRotationDegrees
                    val a = if (rot == 90 || rot == 270) h0.toFloat() / w0 else w0.toFloat() / h0
                    if (a.isFinite() && a > 0.2f && a < 5f) videoAspect = a
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                note = "播放出错：${error.errorCodeName}"
            }
        }
        runCatching { exo?.addListener(l) }
        onDispose { runCatching { exo?.removeListener(l) } }
    }

    // ★ 25.63.91：流地址直接来自列表 SSR（hls_pull_url_map）；为空时抓房间页补齐
    LaunchedEffect(room.webRid) {
        loading = true
        note = ""
        val r = runCatching { DyLive.resolve(ctx, room) }.getOrNull() ?: room
        info = r
        loading = false
        if (r.qualities.isEmpty()) {
            note = DyLive.lastNote.ifBlank { "没拿到可播的 HLS 流（房间可能未开播）" }
        } else {
            // 默认档跟网页一致（default_resolution），找不到就取最高档
            val di = r.qualities.indexOfFirst { it.key == r.defaultKey.lowercase() }
            qIdx = if (di >= 0) di else 0
        }
    }

    // 弹幕页（隐藏）：进房就开，离房就毁
    DisposableEffect(room.webRid) {
        runCatching {
            DyLive.startDanmaku(ctx, room.webRid) { lines ->
                for (l in lines) {
                    if (dm.lastOrNull() == l) continue
                    dm.add(l)
                    while (dm.size > 200) dm.removeAt(0)
                }
            }
        }
        onDispose { runCatching { DyLive.stopDanmaku() } }
    }

    // 选流：档位变了就换源重 prepare
    val qualities = info?.qualities.orEmpty()
    val safeIdx = qIdx.coerceIn(0, (qualities.size - 1).coerceAtLeast(0))
    val curUrl = qualities.getOrNull(safeIdx)?.hls.orEmpty()
    LaunchedEffect(curUrl) {
        if (exo == null || curUrl.isBlank()) return@LaunchedEffect
        runCatching {
            exo.setMediaItem(MediaItem.fromUri(curUrl))
            exo.prepare()
            exo.playWhenReady = true
            exo.volume = if (muted) 0f else 1f
        }
    }
    LaunchedEffect(muted) { runCatching { exo?.volume = if (muted) 0f else 1f } }

    // 全屏：横屏 + 收系统栏；退出全屏回到竖屏
    DisposableEffect(fullscreen, controls) {
        val window = act?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        act?.requestedOrientation = if (fullscreen) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        if (controller != null) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (fullscreen && !controls) {
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            if (!fullscreen) {
                controller?.show(WindowInsetsCompat.Type.systemBars())
                act?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
        }
    }
    // 全屏时控制条 3.5 秒自动收起
    LaunchedEffect(fullscreen, controls) {
        if (fullscreen && controls) {
            delay(3_500)
            controls = false
        }
    }

    // ★ 25.63.105：直播间浮层要接住指针命中，否则点在空白处会穿到底下的直播列表卡片，
    //   直接切到下一间直播间。这里只挂一个不消费的 pointerInput 节点：命中测试会停在浮层，
    //   内部按钮/滚动照常收到事件；空白处的点击/拖动全部被浮层吞掉。
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) awaitPointerEvent()
                }
            },
    ) {

        if (fullscreen) {
            // ── 横屏全屏 ────────────────────────────────────────────────
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize()) {
                    LiveVideoSurface(exo)
                    if (info == null && room.cover.isNotBlank()) {
                        AsyncImage(
                            model = room.cover,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Box(
                        Modifier
                            .fillMaxSize()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { controls = !controls },
                    )
                    if (dmOn) {
                        DanmakuOverlay(dm, Modifier.fillMaxSize().padding(top = 4.dp))
                    }
                    if (loading) RotatingLoader(size = 24.dp, color = Color.White, modifier = Modifier.align(Alignment.Center))
                }
                if (controls) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 14.dp, top = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(36.dp).clip(CircleShape).background(Color(0x66000000))
                                .clickable { fullscreen = false },
                            contentAlignment = Alignment.Center,
                        ) { AppIcon(Icons.AutoMirrored.Rounded.ArrowBack, Color.White, 19.dp) }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            BasicText(
                                (info?.title ?: room.title).ifBlank { "直播间" },
                                style = AppText.normal(13f, FontWeight.SemiBold).copy(color = Color.White),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val sub = listOf(info?.nick ?: room.nick, (info?.viewers ?: room.viewers).let { if (it.isBlank()) "" else "$it 在看" })
                                .filter { it.isNotBlank() }.joinToString(" · ")
                            if (sub.isNotBlank()) {
                                BasicText(
                                    sub,
                                    style = AppText.normal(11f, FontWeight.Normal).copy(color = Color(0xB3FFFFFF)),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    Row(
                        Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 14.dp, bottom = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            qualities.forEachIndexed { i, q ->
                                RoomChip(q.label, i == safeIdx, dark = true) { qIdx = i }
                            }
                        }
                        RoomChip(if (dmOn) "弹幕 开" else "弹幕 关", dmOn, dark = true) { dmOn = !dmOn }
                        Box(
                            Modifier.size(34.dp).clip(CircleShape).background(Color(0x66000000))
                                .clickable { muted = !muted },
                            contentAlignment = Alignment.Center,
                        ) {
                            AppIcon(if (muted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp, Color.White, 17.dp)
                        }
                        Box(
                            Modifier.size(34.dp).clip(CircleShape).background(Color(0x66000000))
                                .clickable { fullscreen = false },
                            contentAlignment = Alignment.Center,
                        ) { AppIcon(Icons.Rounded.FullscreenExit, Color.White, 17.dp) }
                    }
                }
                if (note.isNotBlank()) {
                    BasicText(
                        note,
                        style = AppText.normal(11.5f, FontWeight.Normal).copy(color = Color(0xFFFFC46B)),
                        modifier = Modifier.align(Alignment.TopCenter).padding(top = 56.dp, start = 24.dp, end = 24.dp),
                    )
                }
            }
} else {
            // ── 竖屏 ──────────────────────────────────────────────────
            val cfg = LocalConfiguration.current
            val swDp = cfg.screenWidthDp.dp
            val shDp = cfg.screenHeightDp.dp
            val verticalStream = videoAspect < 0.95f
            val subTxt = listOf(info?.nick ?: room.nick, (info?.viewers ?: room.viewers).let { if (it.isBlank()) "" else "$it 在看" })
                .filter { it.isNotBlank() }.joinToString(" · ")
            if (verticalStream) {
                // ★ 25.63.98：竖屏直播流全屏铺满当背景（像官方竖屏直播间），信息/控件/评论区压在下方深色渐变上
                Box(Modifier.fillMaxSize()) {
                    LiveVideoSurface(exo, zoom = true)
                    if (info == null && room.cover.isNotBlank()) {
                        AsyncImage(
                            model = room.cover,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    if (dmOn) DanmakuOverlay(dm, Modifier.fillMaxSize().padding(top = topInset + 6.dp))
                    if (loading) RotatingLoader(size = 24.dp, color = Color.White, modifier = Modifier.align(Alignment.Center))
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.36f to Color(0x22000000),
                                0.52f to Color(0xB8000000),
                                0.68f to Color(0xF0000000),
                                1f to Color.Black,
                            ),
                        ),
                    )
                    // ★ 25.63.99：顶部压一层黑色渐变给状态栏和返回键托底，亮画面下顶栏也看得清
                    Box(
                        Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .height(topInset + 64.dp)
                            .background(
                                Brush.verticalGradient(
                                    0f to Color(0xAA000000),
                                    0.55f to Color(0x55000000),
                                    1f to Color.Transparent,
                                ),
                            ),
                    )
                    Column(Modifier.fillMaxSize().padding(top = topInset)) {
                        Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                            Box(
                                Modifier.size(34.dp).clip(CircleShape).background(Color(0x66000000)).clickable { onClose() },
                                contentAlignment = Alignment.Center,
                            ) { AppIcon(Icons.AutoMirrored.Rounded.ArrowBack, Color.White, 18.dp) }
                        }
                        Spacer(Modifier.weight(1f))
                        Column(Modifier.fillMaxWidth().height(shDp * 0.56f).padding(horizontal = 14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                BasicText(
                                    (info?.title ?: room.title).ifBlank { "直播间" },
                                    style = AppText.normal(15.5f, FontWeight.SemiBold).copy(color = Color.White),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(8.dp))
                                FollowButton(following, followBusy) { toggleFollow() }
                            }
                            Spacer(Modifier.height(4.dp))
                            BasicText(
                                subTxt,
                                style = AppText.normal(12f, FontWeight.Normal).copy(color = Color(0xB3FFFFFF)),
                                maxLines = 1,
                            )
                            if (note.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                BasicText(
                                    note,
                                    style = AppText.normal(11.5f, FontWeight.Normal).copy(color = Color(0xFFFFC46B)),
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(
                                Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (qualities.isEmpty()) {
                                    BasicText(
                                        if (loading) "正在获取线路…" else "没有可用线路",
                                        style = AppText.normal(12.5f, FontWeight.Normal).copy(color = Color(0x80FFFFFF)),
                                    )
                                } else {
                                    qualities.forEachIndexed { i, q ->
                                        RoomChip(q.label, i == safeIdx, dark = true) { qIdx = i }
                                    }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                RoomChip(if (dmOn) "弹幕 开" else "弹幕 关", dmOn, dark = true) { dmOn = !dmOn }
                                RoomChip(if (muted) "已静音" else "声音 开", !muted, dark = true) { muted = !muted }
                                RoomChip("全屏", false, dark = true) { fullscreen = true }
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                BasicText(
                                    "评论区",
                                    style = AppText.normal(14.5f, FontWeight.SemiBold).copy(color = Color.White),
                                )
                                if (dm.isNotEmpty()) {
                                    Spacer(Modifier.width(6.dp))
                                    BasicText(
                                        "${dm.size} 条 · 实时",
                                        style = AppText.normal(11f, FontWeight.Normal).copy(color = Color(0x80FFFFFF)),
                                    )
                                }
                            }
                            Spacer(Modifier.height(2.dp))
                            if (dm.isEmpty()) {
                                BasicText(
                                    "实时评论会显示在这里…",
                                    style = AppText.normal(12f, FontWeight.Normal).copy(color = Color(0x66FFFFFF)),
                                    modifier = Modifier.padding(vertical = 10.dp),
                                )
                            } else {
                                LazyColumn(
                                    state = chatState,
                                    modifier = Modifier.fillMaxWidth().weight(1f),
                                    contentPadding = PaddingValues(bottom = navBottom + 8.dp),
                                ) {
                                    items(dm) { line -> LiveCommentRow(line) }
                                }
                            }
                        }
                    }
                }
            } else {
                // 横屏直播流：保持 16:9 在上、信息与评论区在下
                val vH = swDp / (if (videoAspect in 1f..2.4f) videoAspect else 16f / 9f)
                Column(Modifier.fillMaxSize().padding(top = topInset)) {
                    Box(Modifier.fillMaxWidth().height(vH).background(Color.Black)) {
                        LiveVideoSurface(exo, zoom = false)
                        if (info == null && room.cover.isNotBlank()) {
                            AsyncImage(
                                model = room.cover,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        if (dmOn) {
                            DanmakuOverlay(dm, Modifier.fillMaxSize().padding(top = 4.dp))
                        }
                        if (loading) RotatingLoader(size = 24.dp, color = Color.White, modifier = Modifier.align(Alignment.Center))
                        Row(
                            Modifier.align(Alignment.TopStart).padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier.size(34.dp).clip(CircleShape).background(Color(0x66000000)).clickable { onClose() },
                                contentAlignment = Alignment.Center,
                            ) { AppIcon(Icons.AutoMirrored.Rounded.ArrowBack, Color.White, 18.dp) }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Column(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BasicText(
                                (info?.title ?: room.title).ifBlank { "直播间" },
                                style = AppText.normal(15.5f, FontWeight.SemiBold).copy(color = Color.White),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            FollowButton(following, followBusy) { toggleFollow() }
                        }
                        Spacer(Modifier.height(6.dp))
                        BasicText(
                            subTxt,
                            style = AppText.normal(12f, FontWeight.Normal).copy(color = Color(0xB3FFFFFF)),
                            maxLines = 1,
                        )
                        if (note.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            BasicText(
                                note,
                                style = AppText.normal(11.5f, FontWeight.Normal).copy(color = Color(0xFFFFC46B)),
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        BasicText("清晰度", style = AppText.normal(12f, FontWeight.Normal).copy(color = Color(0x99FFFFFF)))
                        Spacer(Modifier.height(8.dp))
                        if (qualities.isEmpty()) {
                            BasicText(
                                if (loading) "正在获取线路…" else "没有可用线路",
                                style = AppText.normal(12.5f, FontWeight.Normal).copy(color = Color(0x80FFFFFF)),
                            )
                        } else {
                            Row(
                                Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                qualities.forEachIndexed { i, q ->
                                    RoomChip(q.label, i == safeIdx, dark = true) { qIdx = i }
                                }
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            RoomChip(if (dmOn) "弹幕 开" else "弹幕 关", dmOn, dark = true) { dmOn = !dmOn }
                            RoomChip(if (muted) "已静音" else "声音 开", !muted, dark = true) { muted = !muted }
                            RoomChip("全屏", false, dark = true) { fullscreen = true }
                        }
                        // ── 评论区（实时）──
                        Spacer(Modifier.height(18.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BasicText(
                                "评论区",
                                style = AppText.normal(14.5f, FontWeight.SemiBold).copy(color = Color.White),
                            )
                            if (dm.isNotEmpty()) {
                                Spacer(Modifier.width(6.dp))
                                BasicText(
                                    "${dm.size} 条 · 实时",
                                    style = AppText.normal(11f, FontWeight.Normal).copy(color = Color(0x80FFFFFF)),
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        if (dm.isEmpty()) {
                            BasicText(
                                "实时评论会显示在这里…",
                                style = AppText.normal(12f, FontWeight.Normal).copy(color = Color(0x66FFFFFF)),
                                modifier = Modifier.padding(vertical = 14.dp),
                            )
                        } else {
                            LazyColumn(
                                state = chatState,
                                modifier = Modifier.fillMaxWidth().weight(1f),
                                contentPadding = PaddingValues(bottom = navBottom + 14.dp),
                            ) {
                                items(dm) { line -> LiveCommentRow(line) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RoomChip(text: String, on: Boolean, dark: Boolean, onClick: () -> Unit) {
    val bg = if (on) Color(0xE6FFFFFF) else if (dark) Color(0x40FFFFFF) else Color(0x1A000000)
    val fg = if (on) Color(0xFF111111) else Color.White
    BasicText(
        text,
        style = AppText.normal(12.5f, if (on) FontWeight.SemiBold else FontWeight.Normal).copy(color = fg),
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .clickable { onClick() }
            .padding(horizontal = 13.dp, vertical = 7.dp),
    )
}

@Composable
private fun LiveVideoSurface(exo: ExoPlayer?, zoom: Boolean = false) {
    AndroidView(
        factory = { c ->
            PlayerView(c).apply {
                useController = false
                setShutterBackgroundColor(android.graphics.Color.BLACK)
                setKeepContentOnPlayerReset(false)
                runCatching { setEnableComposeSurfaceSyncWorkaround(true) }
                setUseArtwork(false)
                resizeMode = if (zoom) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
                player = exo
            }
        },
        update = { v ->
            if (v.player !== exo) v.player = exo
            val mode = if (zoom) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
            if (v.resizeMode != mode) v.resizeMode = mode
        },
        onRelease = { v -> v.player = null },
        modifier = Modifier.fillMaxSize(),
    )
}

/** 拆一条消息：新格式是「昵称\u0002内容」，老格式是「昵称：内容」 */
private fun parseComment(raw: String): Pair<String, String> {
    val sep = raw.indexOf('\u0002')
    if (sep >= 0) return raw.substring(0, sep).trim() to raw.substring(sep + 1).trim()
    val ci = raw.indexOfFirst { it == '：' || it == ':' }
    if (ci > 0 && ci < raw.length - 1) return raw.substring(0, ci).trim() to raw.substring(ci + 1).trim()
    return "" to raw.trim()
}

/** 直播间评论区单条：不走卡片；昵称浅蓝加粗 + 冒号，内容白色，像官方聊天流一样一眼看清谁说了什么 */
@Composable
private fun LiveCommentRow(line: String) {
    val text = remember(line) {
        val (nick, body) = parseComment(line)
        val action = body == "来了" || body.endsWith(" 来了") || body.contains("为主播点赞了")
        buildAnnotatedString {
            if (nick.isNotBlank()) {
                withStyle(SpanStyle(color = Color(0xFF63D5F5), fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)) {
                    append(nick)
                }
                withStyle(SpanStyle(color = Color(0x73FFFFFF), fontSize = 13.5.sp)) { append("：") }
            }
            if (body.isNotBlank()) {
                withStyle(
                    SpanStyle(
                        color = if (action) Color(0xB3FFFFFF) else Color(0xF5FFFFFF),
                        fontWeight = FontWeight.Normal,
                        fontSize = 13.5.sp,
                    ),
                ) { append(body) }
            }
        }
    }
    BasicText(
        text = text,
        style = AppText.normal(13.5f, FontWeight.Normal),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 4.dp),
    )
}

@Composable
private fun FollowButton(following: Boolean, busy: Boolean, onClick: () -> Unit) {
    val bg = if (following) Color(0x33FFFFFF) else Color(0xFFFF2D55)
    BasicText(
        text = if (following) "已关注" else "+ 关注",
        style = AppText.normal(12.5f, FontWeight.SemiBold).copy(color = if (following) Color(0xE6FFFFFF) else Color.White),
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .clickable(enabled = !busy) { onClick() }
            .padding(horizontal = 13.dp, vertical = 6.dp),
    )
}

private data class DmBullet(val id: Long, val text: String, val lane: Int)

/** 粗略估算一行弹幕宽度（dp），给轨道排期用：CJK/表情按 15dp，其他 8dp */
private fun dmWidthDp(s: String): Float {
    var w = 10f
    for (ch in s) w += if (ch.code > 0x2E80) 15f else 8f
    return w
}

/** 视频上飘过的真·弹幕：5 条轨道，按时间排期（同轨道前一条尾巴完全进屏后才放下一条），不再重叠 */
@Composable
private fun DanmakuOverlay(lines: List<String>, modifier: Modifier = Modifier) {
    val bullets = remember { mutableStateListOf<DmBullet>() }
    var seen by remember { mutableIntStateOf(0) }
    val laneFree = remember { LongArray(5) }
    val density = LocalDensity.current
    val speedPxPerMs = with(density) { 86.dp.toPx() } / 1000f
    LaunchedEffect(lines.size) {
        if (lines.size < seen) seen = 0
        while (seen < lines.size) {
            val raw = lines[seen]
            val (nick, body) = parseComment(raw)
            val shown = if (body.isNotBlank()) (if (nick.isNotBlank()) "$nick：$body" else body) else nick
            val txt = shown.replace('\u0002', ' ').trim().take(42)
            if (txt.isEmpty()) { seen++; continue }
            var pick = 0
            for (j in 1 until laneFree.size) if (laneFree[j] < laneFree[pick]) pick = j
            val now = SystemClock.uptimeMillis()
            val wait = laneFree[pick] - now
            if (wait > 0L) delay(wait.coerceAtMost(2200L))
            val spawnAt = SystemClock.uptimeMillis()
            val estPx = with(density) { dmWidthDp(txt).dp.toPx() }
            val gapPx = with(density) { 26.dp.toPx() }
            laneFree[pick] = spawnAt + ((estPx + gapPx) / speedPxPerMs).toLong()
            val b = DmBullet(System.nanoTime(), txt, pick)
            bullets.add(b)
            if (bullets.size > 20) bullets.removeAt(0)
            seen++
        }
    }
    BoxWithConstraints(modifier.clipToBounds()) {
        val cw = constraints.maxWidth.toFloat()
        bullets.forEach { b ->
            key(b.id) {
                DmBulletView(b, cw, speedPxPerMs, onEnd = { bullets.removeAll { it.id == b.id } })
            }
        }
    }
}

@Composable
private fun DmBulletView(b: DmBullet, containerW: Float, speedPxPerMs: Float, onEnd: () -> Unit) {
    val x = remember { Animatable(containerW) }
    var tw by remember { mutableIntStateOf(0) }
    LaunchedEffect(tw, containerW) {
        if (tw <= 0 || containerW <= 0f) return@LaunchedEffect
        val dur = ((containerW + tw) / speedPxPerMs).toInt().coerceIn(2200, 12000)
        x.snapTo(containerW)
        x.animateTo(-tw.toFloat(), tween(dur, easing = LinearEasing))
        onEnd()
    }
    Box(
        Modifier
            .fillMaxWidth()
            .padding(top = 6.dp + 27.dp * b.lane)
            .graphicsLayer { translationX = x.value },
    ) {
        BasicText(
            b.text,
            style = AppText.normal(13f, FontWeight.Medium).copy(
                color = Color(0xF2FFFFFF),
                shadow = Shadow(Color(0xCC000000), Offset(1.5f, 1.5f), 2.5f),
            ),
            maxLines = 1,
            modifier = Modifier.onSizeChanged { tw = it.width },
        )
    }
}
