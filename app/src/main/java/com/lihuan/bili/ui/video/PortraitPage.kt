package com.lihuan.bili.ui.video

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.ActivityInfo
import android.net.Uri
import android.graphics.Color as AndroidColor
import android.view.LayoutInflater
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material.icons.rounded.MonetizationOn
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.ZoomOutMap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.zIndex
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.lihuan.bili.data.BiliApi
import com.lihuan.bili.data.DanmakuItem
import com.lihuan.bili.data.DownloadStore
import com.lihuan.bili.data.FollowStore
import com.lihuan.bili.data.Net
import com.lihuan.bili.data.PlaySource
import com.lihuan.bili.data.Reply
import com.lihuan.bili.data.Session
import com.lihuan.bili.data.Settings
import com.lihuan.bili.data.VideoItem
import com.lihuan.bili.player.PlayerHolder
import com.lihuan.bili.ui.components.AppIcon
import com.lihuan.bili.ui.components.FeedImage
import com.lihuan.bili.ui.components.Haptics
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 竖屏 feed 里的一个视频：够播放、够展示，不依赖详情接口 */
private const val COMMENT_SHEET = 0.62f

data class PortraitItem(
    val bvid: String = "",
    val aid: Long = 0L,
    val cid: Long = 0L,
    val title: String = "",
    val cover: String = "",
    val upMid: Long = 0L,
    val upName: String = "",
    val upFace: String = "",
    val views: Long = 0L,
    val danmaku: Long = 0L,
    val durationSec: Int = 0,
    val pubDate: Long = 0L,
)

/**
 * 官方竖屏流的混排口径：同一位 UP 相邻不重复、一批里最多 [maxPerUp] 条，
 * 点进来的那位 UP（[seedUpMid]）全流只留 1 条。true 官方很少连着同一个人刷屏。
 */
private fun diversifyByUp(
    src: List<com.lihuan.bili.data.VideoItem>,
    seedUpMid: Long,
    maxPerUp: Int,
    limit: Int = 8,
    avoidTail: List<Long> = emptyList(),
): List<com.lihuan.bili.data.VideoItem> {
    val counts = HashMap<Long, Int>()
    var lastUp = avoidTail.lastOrNull() ?: 0L
    val out = ArrayList<com.lihuan.bili.data.VideoItem>(limit)
    for (v in src) {
        if (out.size >= limit) break
        val up = v.upMid
        if (up > 0L) {
            val cap = if (seedUpMid > 0L && up == seedUpMid) 1 else maxPerUp
            if ((counts[up] ?: 0) >= cap) continue
            if (up == lastUp) continue
        }
        out.add(v)
        if (up > 0L) {
            counts[up] = (counts[up] ?: 0) + 1
            lastUp = up
        }
    }
    return out
}

/** 竖屏 feed 里每条视频看到哪了：竖屏、全屏、详情页来回切都从这儿接着播 */
object PortraitSeek {
    private val map = HashMap<String, Long>()

    fun get(bvid: String): Long = if (bvid.isBlank()) {
        0L
    } else {
        // 内存里的最新；App 重启后内存空了就落到本地持久化的进度上
        val mem = map[bvid] ?: 0L
        if (mem > 0L) mem else PlayerHolder.savedProgress(bvid)
    }

    fun put(bvid: String, ms: Long) {
        if (bvid.isNotBlank() && ms > 0L) map[bvid] = ms
    }
}

/** 竖屏 feed 的条目信息缓存：首条从详情页/首页进来时缺 UP 主头像和名字，靠它补齐 */
object PortraitMeta {
    private val map = HashMap<String, VideoItem>()

    fun put(item: VideoItem) {
        if (item.bvid.isNotBlank()) map[item.bvid] = item
    }

    fun get(bvid: String): VideoItem? = if (bvid.isBlank()) null else map[bvid]
}

fun VideoItem.toPortrait(): PortraitItem = PortraitItem(
    bvid = bvid,
    aid = aid,
    cid = cid,
    title = title,
    cover = cover,
    upMid = upMid,
    upName = upName,
    upFace = upFace,
    views = views,
    danmaku = danmaku,
    durationSec = durationSec,
    pubDate = pubDate,
)

private val SPEEDS = listOf(1f, 1.25f, 1.5f, 2f, 3f)

private fun speedLabel(v: Float): String = when {
    v == 1f -> "1x"
    v == 1.25f -> "1.25x"
    v == 1.5f -> "1.5x"
    v == 2f -> "2x"
    v == 3f -> "3x"
    else -> "${v}x"
}

private fun fmt(n: Long): String = when {
    n >= 100_000_000L -> String.format("%.1f\u4ebf", n / 100_000_000.0)
    n >= 10_000L -> String.format("%.1f\u4e07", n / 10_000.0)
    else -> n.toString()
}

private fun timeText(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val m = total / 60
    val s = total % 60
    return "%02d:%02d".format(m, s)
}

private fun Context.activityOrNull(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/**
 * 竖屏视频页（官方同款布局）：整屏一个视频，上下滑换下一个；
 * 右侧点赞/评论/收藏/分享，底部 UP 主、标题、发弹幕/弹幕开关/详情页/全屏。
 * 点评论后视频整块上移，下半屏是短视频式评论区（可点赞、可回复）。
 */
@Composable
fun PortraitPage(
    start: PortraitItem,
    startMs: Long = 0L,
    /** 从右下角圆球点开：要从球的位置展开，别一闪全屏 */
    openFromBall: Boolean = false,
    /** 圆球里那只正在播的播放器：直接交给第一页接着播，不再重新取流黑一下 */
    startPlayer: androidx.media3.exoplayer.ExoPlayer? = null,
    onBack: (String, Long) -> Unit,
    onOpenUser: (Long, String, String) -> Unit = { _, _, _ -> },
    onOpenDetail: (String, Long) -> Unit = { _, _ -> },
    /** 点评论：整页跳到独立评论页（不复用视频页的 composition，避免闪退） */
    onOpenComments: (String, Long, String) -> Unit = { _, _, _ -> },
) {
    val context = LocalContext.current
    val activity = remember(context) { context.activityOrNull() }

    // 从详情页切过来时，把详情页播到的位置带到这一页，接着播而不是从头
    if (startMs > 0L) PortraitSeek.put(start.bvid, startMs)

    // 进竖屏 feed 先把详情页那个主播放器停掉，否则两路音频一起响
    LaunchedEffect(Unit) { PlayerHolder.pause() }

    // 竖屏页离场：清掉跨页保留标记，下一次进详情页离场走正常释放
    DisposableEffect(Unit) {
        onDispose {
            PlayerHolder.preserveOnLeave = false
            // App 还在前台（返回首页/详情页）就不存在"后台播放"：竖屏这套播放器是页面自己建的，
            // 没人替它按停，声音会跟着一路响回首页。只有退桌面才交给 MainActivity 的 onStop 处理
            if (!com.lihuan.bili.AppController.appInBackground && !com.lihuan.bili.AppController.pipMode) {
                PlayerHolder.pausePortraitOnLeave()
            }
        }
    }

    // 退到后台就按住所有页，回来只把当前页接着放（省电、别再后台偷偷下载）
    var screenOn by remember { mutableStateOf(true) }
    DisposableEffect(activity) {
        val owner = (activity as? androidx.activity.ComponentActivity)?.lifecycle
        val obs = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_START -> screenOn = true
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> screenOn = false
                else -> Unit
            }
        }
        owner?.addObserver(obs)
        onDispose { owner?.removeObserver(obs) }
    }

    // 只收导航栏：状态栏留着不清零，画面照样顶到最上面，图标颜色跟着画面亮度走
    val appDarkForExit = com.lihuan.bili.ui.theme.LocalAppDark.current
    DisposableEffect(Unit) {
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        controller?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        // 短视频页统一黑底，状态栏固定白图标，不再跟着画面亮度来回切
        controller?.isAppearanceLightStatusBars = false
        controller?.hide(WindowInsetsCompat.Type.navigationBars())
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
            // 退出竖屏时恢复主题对应的图标颜色，不然首页顶上白图标看不清
            controller?.isAppearanceLightStatusBars = !appDarkForExit
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // 当前这一页的画面（保留给封面/调试用），状态栏不再取色：统一白图标压在黑底上
    var topTexture by remember { mutableStateOf<android.view.TextureView?>(null) }
    // 当前页那只播放器：返回首页要把画面交给右下角小球，继续在小窗里播
    var activeExo by remember { mutableStateOf<androidx.media3.exoplayer.ExoPlayer?>(null) }
    // 返回时整页往右下角缩成小球（和详情页收回同一套观感），动画走完才真正退出
    var closing by remember { mutableStateOf(false) }
    // 0 = 满屏，1 = 缩到右下角圆球里；进出共用同一套数值，动画才能对称
    val exit = remember {
        androidx.compose.animation.core.Animatable(if (openFromBall) 1f else 0f)
    }
    LaunchedEffect(Unit) {
        if (openFromBall) {
            exit.animateTo(
                targetValue = 0f,
                animationSpec = androidx.compose.animation.core.tween(
                    durationMillis = com.lihuan.bili.ui.OpenDuration,
                    easing = androidx.compose.animation.core.CubicBezierEasing(0.22f, 0f, 0.18f, 1f),
                ),
            )
        }
    }

    val items = remember(start.bvid) { mutableStateListOf(start) }
    var seed by remember(start.bvid) { mutableStateOf(start.bvid) }
    // seed 没变时也能强制补一页（播到最后一条要接下一屏就靠它）
    var feedTick by remember(start.bvid) { mutableIntStateOf(0) }
    // 网页推荐流翻到第几页：和 App 游标流一起做数据源
    var feedWebPage by remember(start.bvid) { mutableIntStateOf(0) }
    // 兜底热门流翻到第几页：推荐/相关都翻空时靠它保证还能继续往下滑
    var feedPopularPage by remember(start.bvid) { mutableIntStateOf(0) }
    var feedRetry by remember(start.bvid) { mutableIntStateOf(0) }

    // 左滑出来的 UP 面板（官方那套：上半屏还是视频，下半屏是 UP 的资料和投稿网格）
    var upPanelMid by remember { mutableLongStateOf(0L) }
    var upPanelName by remember { mutableStateOf("") }
    var upPanelVideos by remember { mutableStateOf<List<PortraitItem>>(emptyList()) }
    var upPanelInfo by remember { mutableStateOf<com.lihuan.bili.data.UserCardInfo?>(null) }
    var upPanelLoading by remember { mutableStateOf(false) }
    var upPanelFollowed by remember { mutableStateOf<Boolean?>(null) }
    // 「只看这个 UP」模式：点面板里的视频进来，上下滑只放 TA 的投稿，
    // 右滑或返回就退回上一层（推荐流），原来的位置还在
    var upMode by remember { mutableStateOf(false) }
    var upModeMid by remember { mutableLongStateOf(0L) }
    var upModeName by remember { mutableStateOf("") }
    var upModePage by remember { mutableIntStateOf(0) }
    var upModeEnd by remember { mutableStateOf(false) }
    var savedItems by remember { mutableStateOf<List<PortraitItem>>(emptyList()) }
    var savedPage by remember { mutableIntStateOf(0) }

    // 一进来先按「这条视频」拉相关推荐：从哪条视频点进竖屏，上下滑就该是那条的延伸。
    // 以前一律拿首页缓存那批垫底，所以不管从哪条视频进来，前几条永远是同一批推荐
    LaunchedEffect(start.bvid) {
        if (items.size >= 4) return@LaunchedEffect
        runCatching {
            val seen = com.lihuan.bili.data.PortraitSeen.snapshot()
            val onlyVertical = com.lihuan.bili.data.Settings.verticalFeedOnly
            val rel = runCatching { BiliApi.related(start.bvid) }.getOrDefault(emptyList())
                .filter { it.bvid.isNotBlank() && it.bvid != start.bvid }
            // 只竖屏模式下优先给竖的；竖的凑不够 3 条就放宽，别一进来就是空屏
            val relPick = if (onlyVertical) {
                val v = rel.filter {
                    it.portrait || com.lihuan.bili.data.CoverAspect.knownReal(it.bvid) == true
                }
                if (v.size >= 3) v else rel
            } else {
                rel
            }
            // 没看过的排前面，看过的只留作垫底（池子太小时至少还能滑）
            val relOrdered = (relPick.filter { it.bvid !in seen } + relPick).distinctBy { it.bvid }
            // 官方的竖屏流不会让同一位 UP 刷屏：点进来的这位最多留 1 条，其余换成别人的
            val seeded = diversifyByUp(relOrdered, start.upMid, maxPerUp = 1, limit = 5)
            seeded.forEach {
                PortraitMeta.put(it)
                if (items.none { a -> a.bvid == it.bvid }) items.add(it.toPortrait())
            }
            // 垫进来的也算"这次露出过"：下次从别的视频进竖屏，优先换一批新的
            com.lihuan.bili.data.PortraitSeen.markAll(seeded.map { it.bvid })
            // 相关推荐不够才用首页池补，且跳过竖屏流里已经看过的，别再把老面孔塞回来
            if (items.size < 4) {
                val pool = com.lihuan.bili.ui.home.RecommendCache.items.value
                    .filter { it.bvid.isNotBlank() && it.bvid != start.bvid }
                    .sortedBy { if (it.bvid in seen) 1 else 0 }
                for (v in pool) {
                    if (items.size >= 6) break
                    PortraitMeta.put(v)
                    if (items.none { a -> a.bvid == v.bvid }) items.add(v.toPortrait())
                }
            }
            com.lihuan.bili.data.DebugLog.player(
                "竖屏流",
                "相关垫底 相关=${rel.size} 现有=${items.size}",
            )
        }
    }

    // 上下滑接的是首页那个推荐流（和首页同一套算法），再往下滑不会越滑越"同款"；
    // 推荐流拿不到时才退回 related 兜底
    LaunchedEffect(seed, feedRetry, feedTick) {
        com.lihuan.bili.data.DebugLog.player(
            "竖屏流",
            "开始 seed=${seed.take(12)} 现有=${items.size} 只竖屏=" +
                com.lihuan.bili.data.Settings.verticalFeedOnly,
        )
        if (seed.isBlank()) return@LaunchedEffect
        // 只看某个 UP 的时候，别让推荐流往这个列表里塞别人的视频
        if (upMode) return@LaunchedEffect
        val onlyVertical = com.lihuan.bili.data.Settings.verticalFeedOnly
        // 这一屏算「已看过」的：以前只拿来排序，换一条视频再进竖屏，同一批又原样滑一遍
        val seen = com.lihuan.bili.data.PortraitSeen.snapshot()
        var batch = emptyList<com.lihuan.bili.data.VideoItem>()
        // 一路往后翻，直到捞够「列表里还没有、也没看过」的条目为止。
        // 以前只翻一页，翻回来的又全是已经在列表里的那几条，去重后一条不剩、
        // 用户上下滑就始终在那几条里打转（"滑来滑去都是重复视频"就是这么来的）
        var tries = 0
        var emptyStreak = 0
        while (tries < 6) {
            tries += 1
            // 跟首页共用推荐游标：从首页进竖屏接着往后推，不会一进来就是刚看过的那批
            val one = runCatching {
                BiliApi.appFeedNext()
            }.getOrDefault(emptyList())
            // App 流的个性化是官方那套（设备指纹 + 账号画像），网页 rcmd 是 PC 热门拼盘，
            // 混多了就不像官方了。只在首屏两轮补一页网页流保数量，之后一路吃 App 游标
            val webPage = feedWebPage + 1
            val rec = if (tries <= 2) {
                runCatching {
                    BiliApi.recommend(webPage, com.lihuan.bili.data.Settings.feedSource)
                }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
            if (rec.isNotEmpty()) feedWebPage = webPage
            // App 流很多条目只有 aid 没有 bvid，这种进竖屏 feed 播不了，先剔掉
            batch = batch + (one + rec).filter { it.bvid.isNotBlank() }
            val fresh = batch.distinctBy { it.bvid }
                .filter { n -> items.none { a -> a.bvid == n.bvid } && n.bvid !in seen }
            val usable = if (onlyVertical) fresh.filter {
                it.portrait || com.lihuan.bili.data.CoverAspect.knownReal(it.bvid) == true
            } else fresh
            if (usable.size >= 8) break
            if (one.isEmpty()) {
                // 偶发空页（风控/抖动）：以前一页为空就整个放弃，这一屏就断粮了。
                // 现在歇 400ms 接着翻下一页，连续两页都空才停
                emptyStreak += 1
                if (emptyStreak >= 2) break
                kotlinx.coroutines.delay(400)
            } else {
                emptyStreak = 0
            }
        }
        if (onlyVertical) {
            // 接口没带竖向尺寸的，拿封面图头解一次宽高；只探前 8 条，别把首屏拖太久
            batch.filter {
                !it.portrait && com.lihuan.bili.data.CoverAspect.knownReal(it.bvid) == null
            }.take(8).forEach {
                runCatching { com.lihuan.bili.data.CoverAspect.probeOrNull(it.bvid, it.cover) }
            }
        }
        val verticals = batch.filter {
            it.portrait || com.lihuan.bili.data.CoverAspect.knownReal(it.bvid) == true
        }
        var more: List<com.lihuan.bili.data.VideoItem> = if (onlyVertical) verticals else batch
        // 竖屏筛完剩不到 2 条时，补几条混排的进去凑够能滑的页数：
        // 宁可偶尔混进一条横屏，也不能让用户卡在原地滑不动
        if (onlyVertical && more.size < 2) {
            more = (more + batch.filter { it !in more }).distinctBy { it.bvid }
        }
        if (more.isEmpty()) {
            var fallback = runCatching { BiliApi.related(seed) }.getOrDefault(emptyList())
                .filter { it.bvid.isNotBlank() }
            if (onlyVertical) {
                val verticalFallback = fallback.filter {
                    it.portrait || com.lihuan.bili.data.CoverAspect.knownReal(it.bvid) == true
                }
                if (verticalFallback.isNotEmpty()) fallback = verticalFallback
            }
            more = fallback
        }
        com.lihuan.bili.data.DebugLog.player(
            "竖屏流",
            "取到=${batch.size} 竖向=${verticals.size} 加入=${more.size} 只竖屏=$onlyVertical",
        )
        // 推荐流翻了几页仍然全是老面孔（未登录时 App 流很容易这样）：改用 related 换一批
        var freshMore = more.distinctBy { it.bvid }.filter { n -> items.none { a -> a.bvid == n.bvid } }
        // 已经看过的先剔掉；不够再拿相关推荐、热门流补，尽量别把老视频塞回来。
        // 之前只把看过的排后面，换一条视频进竖屏照样从头重复一遍
        var unseen = freshMore.filter { it.bvid !in seen }
        if (unseen.size < 4) {
            val rel = runCatching { BiliApi.related(seed) }.getOrDefault(emptyList())
                .filter { it.bvid.isNotBlank() && items.none { a -> a.bvid == it.bvid } }
            val relFresh = rel.filter { it.bvid !in seen }
            val extra = (relFresh + rel).distinctBy { it.bvid }
                .filter { n -> freshMore.none { it.bvid == n.bvid } }
            freshMore = freshMore + extra
            unseen = freshMore.filter { it.bvid !in seen }
        }
        if (unseen.size < 3) {
            // 推荐/相关都翻空了：拿热门流按页往后补，保证还能一直往下滑
            val pop = runCatching { BiliApi.popular(feedPopularPage + 1) }.getOrDefault(emptyList())
                .filter { it.bvid.isNotBlank() && items.none { a -> a.bvid == it.bvid } }
            if (pop.isNotEmpty()) {
                feedPopularPage += 1
                val popFresh = pop.filter { it.bvid !in seen }
                freshMore = (freshMore + (popFresh + pop).distinctBy { it.bvid })
                    .distinctBy { it.bvid }
                unseen = freshMore.filter { it.bvid !in seen }
            }
        }
        if (unseen.size >= 3) {
            freshMore = unseen
        } else {
            // 实在没有新东西了才把看过的放回来，宁可重复也不能让这一屏滑不动
            freshMore = unseen + freshMore.filter { it !in unseen }
        }
        // 官方竖屏流的观感：同一个 UP 不会连着刷屏。相邻不重复，一批里最多 2 条；
        // 点进来的那位 UP 全流只保留 1 条。滤太狠导致不够滑时就不滤，别把 feed 弄断。
        val mixed = diversifyByUp(
            freshMore,
            seedUpMid = start.upMid,
            maxPerUp = 2,
            limit = freshMore.size,
            avoidTail = items.takeLast(2).map { it.upMid },
        )
        if (mixed.size >= 2) freshMore = mixed
        more.forEach { PortraitMeta.put(it) }
        freshMore.forEach { PortraitMeta.put(it) }
        val appended = freshMore.map { it.toPortrait() }
            .filter { it.bvid.isNotBlank() }
            .distinctBy { it.bvid }
            .filter { n -> items.none { a -> a.bvid == n.bvid } }
        items.addAll(appended)
        // 补进列表的就算看过：下次进竖屏（哪怕换了一条视频进来）不会再撞这些
        com.lihuan.bili.data.PortraitSeen.markAll(appended.map { it.bvid })
        if (freshMore.isEmpty() || items.size <= 1) {
            // 没补上新页就过一会儿再试，最多 4 次；否则这一页会永远停在一条视频上，滑不动
            com.lihuan.bili.data.DebugLog.player(
                "竖屏流",
                "没补上新页 第${feedRetry + 1}次重试 bvid=${seed.take(12)}",
            )
            if (feedRetry < 4) {
                kotlinx.coroutines.delay(1600)
                feedRetry += 1
            }
        }
    }

    val pagerState = rememberPagerState(initialPage = 0) { items.size }
    val page = pagerState.currentPage
    // 记「看过」：下次补页/重进时优先挑没看过的
    LaunchedEffect(page, items.size) {
        items.getOrNull(page)?.bvid?.let { com.lihuan.bili.data.PortraitSeen.mark(it) }
    }
    // 左上角「xx 人正在看」：跟着当前页刷新，60 秒一次
    var onlineNow by remember { mutableLongStateOf(0L) }
    val settled = pagerState.settledPage
    LaunchedEffect(settled, items.size) {
        // 换页时先把上一条的人数清掉，不然新页面会顶着旧数字闪一下
        onlineNow = 0L
        while (true) {
            val cur = items.getOrNull(settled) ?: break
            val n = runCatching { BiliApi.onlineTotal(cur.bvid, cur.cid) }.getOrDefault(0L)
            onlineNow = n
            kotlinx.coroutines.delay(60_000)
        }
    }
    val scopeFeed = androidx.compose.runtime.rememberCoroutineScope()
    // 播完自动接下一屏；已经是最后一条就先补页再滑过去
    val playNext: () -> Unit = {
        scopeFeed.launch {
            val cur = pagerState.currentPage
            if (cur + 1 < items.size) {
                pagerState.animateScrollToPage(cur + 1)
            } else {
                // 已经是最后一条：先补一页（seed 不变时靠 tick 强制重跑），补到就滑过去
                seed = items.lastOrNull()?.bvid.orEmpty()
                feedTick += 1
                var waited = 0
                while (cur + 1 >= items.size && waited < 4000) {
                    kotlinx.coroutines.delay(200)
                    waited += 200
                }
                if (cur + 1 < items.size) pagerState.animateScrollToPage(cur + 1)
            }
            com.lihuan.bili.data.DebugLog.player("竖屏", "播完接下一屏 从$cur 到${pagerState.currentPage}")
        }
    }
    // 左滑打开 UP 面板：拉资料 + 第一页投稿（官方那个下半屏卡片）
    fun openUpPanelByMid(mid: Long, name: String) {
        if (mid <= 0L) return
        upPanelMid = mid
        upPanelName = name
        upPanelVideos = emptyList()
        upPanelInfo = null
        upPanelFollowed = null
        upPanelLoading = true
        scopeFeed.launch {
            val info = runCatching { BiliApi.userCard(mid) }.getOrNull()
            upPanelInfo = info
            upPanelFollowed = info?.following
            val list = runCatching {
                BiliApi.userVideos(mid, name.ifBlank { info?.name.orEmpty() }, 1)
            }.getOrDefault(emptyList())
            upPanelVideos = list.map { v ->
                PortraitMeta.put(v)
                v.toPortrait()
            }
            upPanelLoading = false
            com.lihuan.bili.data.DebugLog.player(
                "竖屏",
                "UP面板 mid=$mid 投稿=${upPanelVideos.size}",
            )
        }
    }

    fun openUpPanel(item: PortraitItem) {
        // 有的数据源（动态混进来的关注投稿）条目上没带 UP 的 mid：
        // 以前这里直接 return，用户看到的就是"已关注的视频左滑没反应"
        if (item.upMid <= 0L) {
            scopeFeed.launch {
                val d = runCatching { BiliApi.videoDetail(item.bvid) }.getOrNull() ?: return@launch
                val mid = d.upMid
                if (mid <= 0L) return@launch
                PortraitMeta.get(item.bvid)?.let { PortraitMeta.put(it.copy(upMid = mid)) }
                openUpPanelByMid(mid, item.upName.ifBlank { d.upName })
            }
            return
        }
        openUpPanelByMid(item.upMid, item.upName)
    }

    // 点面板里的视频：进「只看这个 UP」模式，推荐流先存起来，返回时原样恢复
    fun enterUpMode(from: PortraitItem) {
        if (upPanelVideos.isEmpty()) return
        savedItems = items.toList()
        savedPage = pagerState.currentPage
        val ordered = listOf(from) + upPanelVideos.filter { it.bvid != from.bvid }
        // 换数据源前先把现有所有竖屏播放器按住：列表是整体换掉的，
        // 旧页的播放器要等下一帧才 dispose，这一瞬间新旧两路声音会叠在一起
        runCatching { PlayerHolder.silenceOthers(null) }
        items.clear()
        items.addAll(ordered)
        upMode = true
        upModeMid = upPanelMid
        upModeName = upPanelName
        upModePage = 1
        upModeEnd = false
        upPanelMid = 0L
        scopeFeed.launch { runCatching { pagerState.scrollToPage(0) } }
    }

    fun exitUpMode() {
        if (!upMode) return
        val back = savedPage.coerceIn(0, (savedItems.size - 1).coerceAtLeast(0))
        runCatching { PlayerHolder.silenceOthers(null) }
        items.clear()
        items.addAll(savedItems)
        upMode = false
        upModeMid = 0L
        upModePage = 0
        upModeEnd = false
        scopeFeed.launch {
            androidx.compose.runtime.withFrameNanos { }
            runCatching { pagerState.scrollToPage(back) }
        }
    }

    var fullscreen by remember { mutableStateOf(false) }
    var showComments by remember { mutableStateOf(false) }
    // 一键沉浸：和横屏全屏一样把控件全藏起来，只留画面；上下滑换视频也不会自己冒出来
    var immersive by remember { mutableStateOf(false) }
    var commentAid by remember { mutableLongStateOf(0L) }
    var commentReplyCount by remember { mutableLongStateOf(0L) }
    // ★ 24.68：当前这条视频的作者 mid，带去评论区给 UP 主的评论打红标
    var commentUpMid by remember { mutableLongStateOf(0L) }
    var commentTitle by remember { mutableStateOf("") }
    // 竖屏的分享图：生成好先弹预览，再让用户决定复制文案还是丢给系统面板
    var shareCard by remember { mutableStateOf<Pair<PortraitItem, java.io.File>?>(null) }

    LaunchedEffect(page, items.size) {
        if (upMode) return@LaunchedEffect
        if (items.size - page <= 2 && items.isNotEmpty()) {
            val last = items.lastOrNull()?.bvid.orEmpty()
            if (last.isNotBlank()) seed = last
        }
    }

    // 只看某个 UP 时，滑到尾巴就接着拉 TA 的下一批投稿（不是推荐流）
    LaunchedEffect(upMode, page, items.size) {
        if (!upMode || upModeEnd) return@LaunchedEffect
        if (items.size - page > 3) return@LaunchedEffect
        val next = upModePage + 1
        val list = runCatching {
            BiliApi.userVideos(upModeMid, upModeName, next)
        }.getOrDefault(emptyList())
        if (list.isEmpty()) {
            upModeEnd = true
            return@LaunchedEffect
        }
        val fresh = list.map { v ->
            PortraitMeta.put(v)
            v.toPortrait()
        }.filter { n -> items.none { it.bvid == n.bvid } }
        items.addAll(fresh)
        upModePage = next
        if (fresh.isEmpty()) upModeEnd = true
    }

    LaunchedEffect(fullscreen) {
        activity?.requestedOrientation = if (fullscreen) {
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // 点全屏：状态栏、导航栏一起收掉；退出全屏只恢复状态栏，导航栏继续保持隐藏
    DisposableEffect(fullscreen) {
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        if (controller != null) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (fullscreen) {
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(WindowInsetsCompat.Type.statusBars())
                controller.hide(WindowInsetsCompat.Type.navigationBars())
            }
        }
        onDispose { }
    }
    val curBvid = items.getOrNull(page)?.bvid.orEmpty()

    // 竖屏 feed（含竖屏全屏）不熄屏：之前只有详情页挂了 KEEP_SCREEN_ON，
    // 竖屏这一路没有，转全屏后放一会儿就被系统息屏
    DisposableEffect(activity, screenOn, page) {
        val win = activity?.window
        if (screenOn) {
            win?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activity?.let { com.lihuan.bili.player.ScreenAwake.acquire(it) }
        } else {
            win?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            com.lihuan.bili.player.ScreenAwake.release()
        }
        onDispose {
            win?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            com.lihuan.bili.player.ScreenAwake.release()
        }
    }

    // 评论窗是独立窗口，视频继续播，不重建 pager
    if (showComments) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { showComments = false },
            properties = androidx.compose.ui.window.DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
                dismissOnClickOutside = false,
            ),
        ) {
            val window = (androidx.compose.ui.platform.LocalView.current.parent
                as? androidx.compose.ui.window.DialogWindowProvider)?.window
            androidx.compose.runtime.SideEffect {
                // 不留遮罩、不留系统栏底色，视频照常透出来
                window?.setDimAmount(0f)
                window?.setBackgroundDrawable(
                    android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)
                )
                // 评论窗是独立的 Dialog 窗口，它自带浅色主题会把状态栏图标复位成深色，
                // 压在黑底视频上完全看不清；这里按竖屏页的规矩重新钉成白色图标
                window?.let { w ->
                    w.statusBarColor = android.graphics.Color.TRANSPARENT
                    w.navigationBarColor = android.graphics.Color.TRANSPARENT
                    androidx.core.view.WindowCompat.getInsetsController(w, w.decorView)
                        .isAppearanceLightStatusBars = false
                    androidx.core.view.WindowCompat.getInsetsController(w, w.decorView)
                        .isAppearanceLightNavigationBars = false
                }
            }
            BoxWithConstraints(Modifier.fillMaxSize()) {
                // 评论窗顶边就贴着视频底边：视频 16:9 满宽，下面全是评论，中间没有黑块
                val sheetH = maxHeight * COMMENT_SHEET
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(sheetH)
                        .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                        .background(AppColors.page),
                ) {
                    PortraitComments(
                        aid = commentAid,
                        totalCount = commentReplyCount,
                        upMid = commentUpMid,
                        modifier = Modifier.fillMaxSize(),
                        onClose = { showComments = false },
                    )
                }
                // 评论区是独立窗口，点评论里的图得在这个窗口里画，否则会落到评论区后面一层
                com.lihuan.bili.ui.components.ImageViewerHost()
            }
        }
    }

    // 竖屏按返回：整页缩成右下角小球（小窗继续播这一条），动画结束再落回首页
    val leaveToBall: () -> Unit = {
        // 关掉右下角小球也要有收起动画：以前这里在没开小球时直接 onBack，
        // 系统手势返回就是"竖屏页闪一下跳回首页"，一点过渡都没有
        if (!closing) closing = true
    }

    LaunchedEffect(closing) {
        if (!closing) return@LaunchedEffect
        runCatching {
            exit.animateTo(
                targetValue = 1f,
                animationSpec = androidx.compose.animation.core.tween(
                    // 以前 280ms 一路快进，看上去就是"闪一下就没了"，拉长到 440ms 才看得清
                    durationMillis = com.lihuan.bili.ui.CloseDuration,
                    easing = androidx.compose.animation.core.CubicBezierEasing(0.32f, 0f, 0.24f, 1f),
                ),
            )
        }
        val cur = items.getOrNull(page)
        val here = activeExo
        val pos = runCatching { here?.currentPosition ?: PortraitSeek.get(curBvid) }
            .getOrDefault(PortraitSeek.get(curBvid))
        PortraitSeek.put(curBvid, pos)
        if (here != null && com.lihuan.bili.data.Settings.miniBall) {
            runCatching { here.volume = 1f }
            com.lihuan.bili.ui.components.MiniReturn.show(
                bvid = curBvid,
                title = cur?.title.orEmpty(),
                cover = cur?.cover.orEmpty(),
                player = here,
                fromPortrait = true,
            )
        }
        onBack(curBvid, pos)
    }

    BackHandler {
        if (closing) {
            // 收起动画进行中，别再叠一次
        } else if (showComments) {
            showComments = false
        } else if (fullscreen) {
            fullscreen = false
        } else if (upPanelMid > 0L) {
            // 先收 UP 卡片，再退这一层
            upPanelMid = 0L
        } else if (upMode) {
            // 只看这个 UP 的时候返回：回到推荐流原来那一页，不是直接退出竖屏
            exitUpMode()
        } else {
            leaveToBall()
        }
    }

    val exitP = exit.value
    // 收尾 18% 的路程里把画面和底色彻底淡光：以前全程半透明，落球前那几帧看着就是右下角一层虚影
    val contentFade = ((1f - exitP) / 0.18f).coerceIn(0f, 1f)
    val bgFade = ((1f - exitP) / 0.12f).coerceIn(0f, 1f) * 0.98f
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            // 底色跟着一起淡出：以前整页带一块黑底缩放，看上去就是"动画上盖了一层黑"
            .background(Color.Black.copy(alpha = bgFade))
            .graphicsLayer {
                // 从右下角（小球的位置）开始缩，缩完正好是球那么大
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 1f)
                val s = 1f - 0.74f * exitP
                scaleX = s
                scaleY = s
                alpha = contentFade
                translationX = -(46.dp.toPx()) * exitP
                translationY = -(38.dp.toPx()) * exitP
            },
    ) {
        val fullH = maxHeight
        val fullW = maxWidth
        val sheetOn = showComments && !fullscreen
        val videoH = if (sheetOn) (fullH * (1f - COMMENT_SHEET)) else fullH
        // 评论弹层把视频区压到上半屏时，pager 里上一页/下一页不能再漏出来：
        // 以前没有裁剪，半屏高度重排后上一页会跟当前页叠在一起（"上面两块视频重叠"）。
        // 高度变化会保留旧的滚动偏移，光等一帧有时还没重排完，这里连吸两帧确保贴住当前页
        androidx.compose.runtime.LaunchedEffect(sheetOn, videoH) {
            if (!sheetOn) return@LaunchedEffect
            repeat(2) {
                androidx.compose.runtime.withFrameNanos { }
                runCatching { pagerState.scrollToPage(pagerState.currentPage, 0f) }
            }
            // 写进调试日志：真再出现重叠，把这个值发出来就能定位是偏移还是别的原因
            com.lihuan.bili.data.DebugLog.player(
                "竖屏",
                "评论弹层 开 页=${pagerState.currentPage} 项=${items.size} " +
                    "偏移=${pagerState.currentPageOffsetFraction} 高=${videoH.value.toInt()}",
            )
        }
        // 有定向流量时蜂窝网也照常预热下一条；没有就只在 Wi‑Fi 预热，省自己的通用流量
        val allowPreload = Settings.directedData || Net.unmeteredNow()
        Box(
            Modifier
                .fillMaxWidth()
                .height(videoH)
                .clipToBounds()
                // 左滑出 UP 主面板（官方手势）；右滑收回。竖直滑动留给 pager，互不抢
                .pointerInput(upMode, upPanelMid, items.size, upModeMid) {
                    var dx = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { dx = 0f },
                        onDragCancel = { dx = 0f },
                        onHorizontalDrag = { _, drag -> dx += drag },
                        onDragEnd = {
                            val threshold = 56.dp.toPx()
                            if (dx <= -threshold && upPanelMid == 0L) {
                                items.getOrNull(pagerState.currentPage)?.let { openUpPanel(it) }
                            } else if (dx >= threshold) {
                                if (upPanelMid > 0L) {
                                    upPanelMid = 0L
                                } else if (upMode) {
                                    exitUpMode()
                                }
                            }
                            dx = 0f
                        },
                    )
                }
                .align(Alignment.TopCenter),
        ) {
            VerticalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    userScrollEnabled = true,
                    // 评论弹层打开时只留当前这一页：上下相邻页各挂着一只 TextureView，
                    // 视频区压成半屏后相邻页偶尔会跟着画出来，就是"上面两块视频叠在一起"。
                    // 只留一页，物理上不可能再叠（关掉评论会恢复预载下一页）
                    beyondViewportPageCount = if (sheetOn) 0 else 1,
                ) { index ->
                    val item = items.getOrNull(index) ?: return@VerticalPager
                    // 用 bvid 做 key：补页往列表尾部追加时，正在预热的页不会因为下标变化被重建
                    androidx.compose.runtime.key(item.bvid) {
                    PortraitSlot(
                        item = item,
                        active = index == page,
                        givenPlayer = if (index == 0) startPlayer else null,
                        // 当前页和下一页都提前 prepare：滑过去直接出画面，不再先黑一帧
                        // 蜂窝网下只在下一条不花自己钱时才预热（有定向流量 / 已关掉这个开关）
                        preload = index == page || (index == page + 1 && allowPreload),
                        fullscreen = fullscreen && index == page,
                        clean = sheetOn,
                        immersive = immersive && index == page,
                        onToggleImmersive = { immersive = !immersive },
                        screenOn = screenOn,
                        onActivePlayer = { activeExo = it },
                        onBack = { leaveToBall() },
                        onOpenUser = onOpenUser,
                        onOpenDetail = { onOpenDetail(curBvid, PortraitSeek.get(curBvid)) },
                        onOpenComments = { realAid, replyCount ->
                            if (realAid > 0L) {
                                commentAid = realAid
                                commentReplyCount = replyCount
                                commentUpMid = item.upMid
                                commentTitle = items.getOrNull(page)?.title.orEmpty()
                                showComments = true
                            }
                        },
                        onToggleFullscreen = { fullscreen = !fullscreen },
                        // 分享图生成好之后交给外面弹预览（和视频详情页同一个面板）
                        onShowShareCard = { shareItem, file -> shareCard = shareItem to file },
                        online = if (index == settled) onlineNow else 0L,
                        // 播完是否接下一屏，听设置里的「播完自动连播」；关掉就停在当前这条
                        onEnded = { if (index == page && Settings.loopMode != 2 && Settings.autoPlayNext) playNext() },
                        topShadeLight = false,
                        onTextureReady = { topTexture = it },
                    )
                    }
                }
        }

        // UP 主面板：从底部推上来盖住下方大半屏，上面还露着视频（官方同款）
        AnimatedVisibility(
            visible = upPanelMid > 0L && !fullscreen,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            PortraitUpSheet(
                mid = upPanelMid,
                name = upPanelName,
                info = upPanelInfo,
                videos = upPanelVideos,
                loading = upPanelLoading,
                following = upPanelFollowed,
                onFollow = {
                    val info = upPanelInfo ?: return@PortraitUpSheet
                    if (!Session.isLogin) {
                        android.widget.Toast.makeText(context, "请先登录再关注", android.widget.Toast.LENGTH_SHORT).show()
                        return@PortraitUpSheet
                    }
                    scopeFeed.launch {
                        val want = upPanelFollowed != true
                        val code = runCatching { BiliApi.setFollow(info.mid, want) }.getOrDefault(-1L)
                        if (code == 0L) {
                            upPanelFollowed = want
                        } else {
                            android.widget.Toast.makeText(
                                context,
                                "操作失败（$code）",
                                android.widget.Toast.LENGTH_SHORT,
                            ).show()
                        }
                    }
                },
                onOpenSpace = {
                    val id = upPanelMid
                    if (id > 0L) {
                        upPanelMid = 0L
                        onOpenUser(id, upPanelName, upPanelInfo?.face.orEmpty())
                    }
                },
                onPlay = { picked -> enterUpMode(picked) },
                onClose = { upPanelMid = 0L },
                modifier = Modifier.height(maxHeight * 0.72f),
            )
        }

        // 分享图预览：和视频详情页同一套面板
        shareCard?.let { (item, file) ->
            com.lihuan.bili.ui.video.ShareCardPreview(
                file = file,
                bvid = item.bvid,
                title = item.title,
                upName = item.upName,
                onDismiss = { shareCard = null },
            )
        }

    }
}

/* ------------------------------ 单页 ------------------------------ */

@Composable
private fun PortraitSlot(
    item: PortraitItem,
    active: Boolean,
    preload: Boolean,
    fullscreen: Boolean,
    /** 评论打开时的干净模式：只留画面，标题/按钮/弹幕全部藏起来 */
    clean: Boolean = false,
    /** 一键沉浸：控件全藏，只剩画面 */
    immersive: Boolean = false,
    onToggleImmersive: () -> Unit = {},
    /** 应用是否在前台：退到后台一律暂停，回来再接着放 */
    screenOn: Boolean = true,
    /** 圆球点开时带过来的那只播放器（只有第一页会拿到），直接沿用它的画面 */
    givenPlayer: androidx.media3.exoplayer.ExoPlayer? = null,
    /** 这一页成为当前页时把它自己的播放器报上去，返回首页时交给右下角圆球 */
    onActivePlayer: (androidx.media3.exoplayer.ExoPlayer?) -> Unit = {},
    onBack: () -> Unit,
    onOpenUser: (Long, String, String) -> Unit,
    onOpenDetail: (String) -> Unit,
    onOpenComments: (Long, Long) -> Unit,
    onToggleFullscreen: () -> Unit,
    /** 分享图生成好：交给外面弹预览（复制文案 / 分享图片） */
    onShowShareCard: (PortraitItem, java.io.File) -> Unit = { _, _ -> },
    /** 这条视频当前有多少人正在看（官方「xx 人正在看」） */
    online: Long = 0L,
    /** 播完自动接下一屏 */
    onEnded: () -> Unit = {},
    /** 顶部画面是浅色：蒙层压亮，状态栏换深色图标 */
    topShadeLight: Boolean = false,
    onTextureReady: (android.view.TextureView?) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 缓存到本地：点的时候先选目录，再下进去
    val startLocalDownload = com.lihuan.bili.ui.components.rememberLocalDownloader()
    // 监听器是随页面一次性创建的，闭包里的 active / onEnded 都是"那一刻"的值。
    // 预热的下一页在创建时 active=false，滑到它之后这个闭包里还是 false，
    // 播完自动接下一屏就永远不触发——所以这里一律读最新值
    val activeNow by androidx.compose.runtime.rememberUpdatedState(active)
    val endedNow by androidx.compose.runtime.rememberUpdatedState(onEnded)
    // 下一条（preload 且未激活）：暂停态预热解码器和首帧，滑过去直接出画面；
    // 既非当前也非下一条：释放已缓冲的媒体，不留在后台继续下载
    val warm = preload && !active

    // 从详情页切进来的第一条：直接复用主播放器（同一解码器管线、保留当前画面），
    // 不再新建 slot 播放器重新走解码，消除横竖屏切换那一帧黑屏；
    // 复用前必须确认主播放器确实还载着这条流（有媒体项、时长有效、没播完），
    // 否则详情页退掉后 detail/source 残留会把空播放器绑过来，首条直接黑屏卡住
    val reusedMain = remember(item.bvid) {
        PlayerHolder.detail?.bvid == item.bvid && PlayerHolder.source != null &&
            runCatching {
                val p = PlayerHolder.player()
                p.mediaItemCount > 0 && p.duration > 0L &&
                    p.playbackState != Player.STATE_ENDED
            }.getOrDefault(false)
    }
    // 从圆球点回来：球里那只正在播的播放器直接接管，画面已经是热的，不需要重新取流/起播
    val reuseGiven = remember(item.bvid) { givenPlayer != null }
    val exo = remember(item.bvid) {
        // 创建时就是预热页（下一屏、暂停态）：用小缓冲管线，出完首帧就停，不在后台持续下载
        when {
            givenPlayer != null -> givenPlayer
            reusedMain -> PlayerHolder.player()
            else -> PlayerHolder.slotPlayer(lean = !active)
        }
    }
    var prepared by remember(item.bvid) { mutableStateOf(false) }
    var firstFrame by remember(item.bvid) { mutableStateOf(false) }
    // 播放器真实画面比例：评论弹层把视频区压成半屏时，按这个比例铺满宽度、贴住评论面板上沿
    var vAspect by remember(item.bvid) { mutableStateOf(0f) }
    // 双指捏放：1 倍是原样，最大 4 倍；放大后可以双指拖着看四周
    var zoom by remember(item.bvid) { mutableStateOf(1f) }
    var panX by remember(item.bvid) { mutableStateOf(0f) }
    var panY by remember(item.bvid) { mutableStateOf(0f) }
    // 只报一次「播完」，避免 ENDED 与位置兜底重复触发连播
    var endFired by remember(item.bvid) { mutableStateOf(false) }
    var failed by remember(item.bvid) { mutableStateOf(false) }
    var retryTick by remember(item.bvid) { mutableIntStateOf(0) }
    // 首页卡片带的 UP 头像是空的时候，用详情接口补一次（否则左下角会是个空圆）
    var upFaceFix by remember(item.bvid) { mutableStateOf("") }
    var upNameFix by remember(item.bvid) { mutableStateOf("") }
    var playing by remember(item.bvid) { mutableStateOf(false) }
    var durationMs by remember(item.bvid) { mutableLongStateOf(0L) }
    var posMs by remember(item.bvid) { mutableLongStateOf(0L) }
    // 24.69：竖屏左右滑快进/快退的浮层（-1 = 没在滑）
    var seekHudMs by remember(item.bvid) { mutableLongStateOf(-1L) }
    var seekHudTotal by remember(item.bvid) { mutableLongStateOf(0L) }
    var seekHudDir by remember(item.bvid) { mutableIntStateOf(0) }
    var boosting by remember(item.bvid) { mutableStateOf(false) }
    // 竖屏跟详情页共用一份全局倍速，换到哪一条都保持
    var speed by remember { mutableFloatStateOf(com.lihuan.bili.data.Settings.playSpeed) }
    // 长按倍速：单独一条 effect 盯着 boosting 和设置里的档位，松手才回 1×。
    // 以前只在 onLongPress 里 set 一次，叠上换源/预热/起播这些重建管线的地方就被刷回 1×，
    // 表现就是「横屏生效、竖屏不生效」
    LaunchedEffect(boosting, com.lihuan.bili.data.Settings.longPressSpeed, speed) {
        runCatching {
            exo.setPlaybackSpeed(
                if (boosting) com.lihuan.bili.data.Settings.longPressSpeed.toFloat() else speed,
            )
        }
    }
    // 用户主动按了暂停：切后台、回前台都不能替他 resume
    var userPaused by remember(item.bvid) { mutableStateOf(false) }
    var showSpeed by remember(item.bvid) { mutableStateOf(false) }
    var reportTick by remember(item.bvid) { mutableIntStateOf(0) }
    var showSend by remember(item.bvid) { mutableStateOf(false) }

    // 发布时间：列表接口有时不带 pubdate，等详情回来补上（以前就一直空着）
    var pubDateNow by remember(item.bvid) { mutableLongStateOf(item.pubDate) }
    var liked by remember(item.bvid) { mutableStateOf(false) }
    var likeCount by remember(item.bvid) { mutableLongStateOf(0L) }
    var replied by remember(item.bvid) { mutableLongStateOf(0L) }
    // 收藏/投币/分享的总数：以前这三个按钮下面只有两个字，没有数据量
    var favCount by remember(item.bvid) { mutableLongStateOf(0L) }
    var coinTotal by remember(item.bvid) { mutableLongStateOf(0L) }
    var shareCount by remember(item.bvid) { mutableLongStateOf(0L) }
    // 我自己给这条投过几枚（0 = 没投过）
    var myCoins by remember(item.bvid) { mutableIntStateOf(0) }
    var coinBusy by remember(item.bvid) { mutableStateOf(false) }
    // 三连金币飞入（22.72）：点一次计数 +1，右侧按钮靠它喷一轮
    var likeFly by remember(item.bvid) { mutableIntStateOf(0) }
    var coinFly by remember(item.bvid) { mutableIntStateOf(0) }
    var favFly by remember(item.bvid) { mutableIntStateOf(0) }
    var followed by remember(item.bvid) { mutableStateOf(FollowStore.isFollowing(item.upMid)) }
    // UP 主粉丝数：列表接口不带，当前页单独查一次 relation/stat
    var upFans by remember(item.bvid) { mutableLongStateOf(0L) }
    // 条目上的 mid 可能缺（动态混进来的关注投稿），详情回来后用详情里的 owner.mid 兜底
    var upMidNow by remember(item.bvid) { mutableLongStateOf(item.upMid) }
    var favoured by remember(item.bvid) { mutableStateOf(false) }
    var aid by remember(item.bvid) { mutableLongStateOf(item.aid) }
    var cid by remember(item.bvid) { mutableLongStateOf(item.cid) }
    var danmakuItems by remember(item.bvid) { mutableStateOf<List<DanmakuItem>>(emptyList()) }

    // 弹幕顶部安全区的额外留白（比状态栏再低一点，别贴着图标）
    val dmTopGapPx = with(androidx.compose.ui.platform.LocalDensity.current) { 6.dp.toPx() }

    // 全屏控制层：点按画面显隐，几秒无操作自动收起
    var controlsVisible by remember(item.bvid) { mutableStateOf(true) }
    // 起播瞬间 playing 还是 false，左上角会闪一下「已暂停」；真停住 300ms 才认
    var pauseSettled by remember(item.bvid) { mutableStateOf(false) }
    var everPlayed by remember(item.bvid) { mutableStateOf(false) }
    LaunchedEffect(playing) { if (playing) everPlayed = true }
    LaunchedEffect(playing) {
        if (playing) {
            pauseSettled = false
        } else {
            kotlinx.coroutines.delay(300)
            if (!playing) pauseSettled = true
        }
    }
    var showMore by remember { mutableStateOf(false) }
    var showQuality by remember { mutableStateOf(false) }
    var srcState by remember { mutableStateOf<PlaySource?>(null) }
    var qualityQn by remember { mutableIntStateOf(0) }
    // 三点菜单二级面板：投屏 / 弹幕设置 / 定时关闭
    var showCast by remember { mutableStateOf(false) }
    var castActive by remember { mutableStateOf(com.lihuan.bili.data.Caster.active?.name) }
    var castBusy by remember { mutableStateOf(false) }
    var castScanning by remember { mutableStateOf(false) }
    var castDevices by remember { mutableStateOf<List<com.lihuan.bili.data.Caster.Device>>(emptyList()) }
    var castPermDenied by remember { mutableStateOf(false) }
    // Android 17 起 SSDP 搜索电视要先拿到「本地网络」运行时权限，没有就 EPERM
    val castPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (!granted) {
            castPermDenied = true
            castScanning = false
        } else {
            scope.launch {
                castScanning = true
                castDevices = com.lihuan.bili.data.Caster.discover(context)
                castScanning = false
            }
        }
    }
    var showDanmakuSettings by remember { mutableStateOf(false) }
    var showSleepPick by remember { mutableStateOf(false) }
    var hud by remember { mutableStateOf<String?>(null) }

    // 详情：补 aid/cid、点赞数、评论数；顺带刷关注状态
    // 只在「当前这一页」拉：预热的下一屏不再各打一次详情，滑一屏就白拉十来次接口
    LaunchedEffect(active, item.bvid) {
        if (!active) return@LaunchedEffect
        val d = runCatching { BiliApi.videoDetail(item.bvid) }.getOrNull() ?: return@LaunchedEffect
        if (aid <= 0L) aid = d.aid
        if (cid <= 0L) cid = d.cid
        if (upMidNow <= 0L && d.upMid > 0L) upMidNow = d.upMid
        if (likeCount <= 0L) likeCount = d.like
        if (replied <= 0L) replied = d.reply
        if (favCount <= 0L) favCount = d.favorite
        if (coinTotal <= 0L) coinTotal = d.coin
        if (shareCount <= 0L) shareCount = d.share
        if (pubDateNow <= 0L && d.pubDate > 0L) pubDateNow = d.pubDate
        if (durationMs <= 0L && d.duration > 0) durationMs = d.duration * 1000L
        // 云端进度：登录时以服务端记的位置为准（历史、收藏、稍后再看、搜索进来的都一样）
        if (Session.isLogin && d.progress > 0L) {
            val cloud = d.progress * 1000L
            val total = (d.duration * 1000L).takeIf { it > 0L }
            if (cloud > PortraitSeek.get(item.bvid) &&
                (total == null || cloud < total - 3000L)
            ) {
                PortraitSeek.put(item.bvid, cloud)
            }
        }
        // 收藏先按本地账本显示（不发网络请求），跟服务端校正放到「当前页」那一步
        favoured = com.lihuan.bili.data.FavStore.get(d.aid) ?: false
    }

    // UP 资料：粉丝数 + 关注状态。单独挂在这一条上，mid 从详情补回来后会立刻重跑，
    // 不再依赖 aid（动态条目的 aid 可能也是 0）
    LaunchedEffect(active, upMidNow) {
        if (!active || upMidNow <= 0L || !Session.isLogin) return@LaunchedEffect
        followed = FollowStore.isFollowing(upMidNow)
        upFans = runCatching { BiliApi.userStat(upMidNow) }.getOrNull()?.first ?: 0L
        runCatching { BiliApi.followingOf(upMidNow) }.getOrNull()?.let {
            followed = it
            FollowStore.put(upMidNow, it)
        }
    }

    // 只在当前这一页查点赞 / 收藏 / 关注：以前预载页也跟着查，
    // 每翻一页平白多三个请求，滑起来就容易顿一下、黑一帧
    LaunchedEffect(active, aid) {
        val realAid = aid.takeIf { it > 0L } ?: item.aid
        if (!active || realAid <= 0L || !Session.isLogin) return@LaunchedEffect
        favoured = com.lihuan.bili.data.FavStore.get(realAid) ?: false
        com.lihuan.bili.data.FavStore.refresh(realAid)?.let { favoured = it }
        runCatching { BiliApi.isLiked(realAid) }.getOrNull()?.let { liked = it }
        runCatching { BiliApi.coinCount(realAid) }.getOrNull()?.let { myCoins = it }

        // 评论首屏提前拉：点开评论区秒出。只拉一页热度榜（以前两个排序各两页 = 4 个请求，
        // 滑一屏就多下十几份评论），够铺首屏就行
        if (PortraitCommentCache.get(realAid) == null) {
            runCatching { BiliApi.replies(realAid, 1) }.getOrNull()?.let {
                if (it.items.isNotEmpty()) PortraitCommentCache.put(realAid, it)
            }
        }
    }

    // 弹幕：只给当前这一页拉，且弹幕开关关着就不拉。
    // 一条视频的弹幕是分段的 protobuf，全片能有好几 MB —— 以前预热页也拉，
    // 滑十几条就是十几兆的下载，状态栏网速一直下不去。
    LaunchedEffect(active, cid) {
        if (!active || cid <= 0L || danmakuItems.isNotEmpty()) return@LaunchedEffect
        if (!com.lihuan.bili.data.Settings.danmakuEnabled) return@LaunchedEffect
        danmakuItems = runCatching {
            BiliApi.danmaku(cid, aid, durationMs, item.danmaku)
        }.getOrDefault(emptyList())
    }

    // 取流：只有当前页才 prepare 拉片；邻近页只预取流地址，不后台下载，省流量
    LaunchedEffect(active, preload, item.bvid, cid, retryTick) {
        if (!preload) return@LaunchedEffect
        // 播放出错自动重试一次：先把旧状态清掉，重新走一遍取流/prepare
        if (retryTick > 0) {
            prepared = false
            firstFrame = false
            failed = false
        }
        if (prepared) return@LaunchedEffect
        // 圆球交过来的播放器：媒体项、解码器、当前画面都在，标记就绪后直接播
        if (reuseGiven) {
            srcState = PlayerHolder.source
            qualityQn = PlayerHolder.currentQn
            prepared = true
            firstFrame = true
            posMs = exo.currentPosition
            durationMs = exo.duration.takeIf { it > 0L } ?: durationMs
            playing = runCatching { exo.isPlaying }.getOrDefault(false)
            runCatching { exo.volume = 1f }
            runCatching { exo.setPlaybackSpeed(speed) }
            // 球里那只可能被 stop 过（IDLE）：必须 prepare 一次才会重新出画
            runCatching {
                if (exo.playbackState == androidx.media3.common.Player.STATE_IDLE) exo.prepare()
            }
            runCatching { if (active) exo.play() }
            return@LaunchedEffect
        }
        // 预热页先等一小会儿：快速连滑时很多页只是路过的，立刻 prepare 就是白下一段缓冲
        if (warm) delay(180)
        // 复用主播放器：片源、解码器、当前画面都在，不重建管线
        if (reusedMain) {
            srcState = PlayerHolder.source
            qualityQn = PlayerHolder.currentQn
            prepared = true
            firstFrame = true
            posMs = exo.currentPosition
            durationMs = exo.duration.takeIf { it > 0L } ?: durationMs
            runCatching { exo.setPlaybackSpeed(speed) }
            return@LaunchedEffect
        }
        // 详情接口补上的 cid 优先；没有就先用列表自带的 cid，别等详情接口才取流
        var effectiveCid = cid.takeIf { it > 0L } ?: item.cid
        if (effectiveCid <= 0L) {
            // 首条进来没带 cid：自己补一次详情，拿到 cid 再取流，别一直空等
            val d = runCatching { BiliApi.videoDetail(item.bvid) }.getOrNull()
            if (d != null) {
                if (aid <= 0L) aid = d.aid
                if (cid <= 0L) cid = d.cid
                effectiveCid = d.cid
                if (item.upFace.isBlank()) upFaceFix = d.upFace
                if (item.upName.isBlank()) upNameFix = d.upName
            }
        }
        if (effectiveCid <= 0L) return@LaunchedEffect
        // 竖屏 feed 默认 720P：即便 Wi‑Fi 也不拉 1080P，初始缓冲码率和解码压力小一截，首帧更快、
        // 状态栏带宽尖峰更低；用户在清晰度菜单手动选过的档位由 Settings.defaultQn 保留
        val qn = if (Settings.defaultQn > 0) Settings.defaultQn else 64
        // 从详情页切进来时，主播放器刚取过同一条流：直接复用缓存的 PlaySource，少走一次取流请求，先出画面
        var src = srcState?.takeIf { it.qualities.isNotEmpty() }
            ?: runCatching {
                val cached = PlayerHolder.source
                if (cached != null && PlayerHolder.detail?.bvid == item.bvid) cached
                else BiliApi.playSource(item.bvid, effectiveCid, qn)
            }.getOrNull()
        // 偶发取流空返回：停一会儿重试一次，最低档再兜底一次，避免首条直接卡在黑屏
        if (src == null || src.qualities.isEmpty()) {
            delay(600)
            src = runCatching { BiliApi.playSource(item.bvid, effectiveCid, qn) }.getOrNull()
        }
        if (src == null || src.qualities.isEmpty()) {
            delay(500)
            src = runCatching { BiliApi.playSource(item.bvid, effectiveCid, 16) }.getOrNull()
        }
        if (src == null || src.qualities.isEmpty()) return@LaunchedEffect
        val chosen = src.qualities.firstOrNull { it.qn == qn }
            ?: src.qualities.maxByOrNull { it.qn } ?: return@LaunchedEffect
        srcState = src
        qualityQn = chosen.qn
        com.lihuan.bili.data.DebugLog.player(
            "竖屏",
            "取流 bvid=${item.bvid} cid=$effectiveCid qn=${chosen.qn} active=$active 预热=$warm 复用主=$reusedMain 标题=${item.title.take(16)}",
        )
        // 当前页正常起播；下一条在暂停态预热（静音、playWhenReady=false），解码器和首帧提前就绪，
        // 滑到当前页只需恢复播放，不再黑屏等解码器重新初始化；滑走的页在另一个 effect 里释放缓冲
        if (active || warm) {
            runCatching {
                // 起播前清掉旧进度/时长，避免残留位置把进度条顶满后又跳回 0
                posMs = 0L
                durationMs = 0L
                // 出错重试时先卸掉旧管线，避免旧错误源一直挂着
                runCatching { exo.stop() }
                runCatching { exo.clearMediaItems() }
                exo.setMediaSource(PlayerHolder.slotSource(src, chosen.qn, item.title, item.upName, item.cover, item.bvid))
                // 全局倍速在 prepare 时就套上，不用等用户再点一次
                runCatching { exo.setPlaybackSpeed(speed) }
                exo.prepare()
                // 预热页静音、不自动起播；当前页带上播放意图，不等下一个 effect 轮次再 play，避免停在暂停态黑屏
                exo.playWhenReady = active && !userPaused
                exo.volume = if (active) 1f else 0f
                if (active) {
                    val resume = PortraitSeek.get(item.bvid)
                    val total = item.durationSec * 1000L
                    // 时长未知时不按记忆位置 seek，防止位置比成片还长导致拉满又复位
                    if (resume > 1500L && total > 0L && resume < total - 3000L) {
                        exo.seekTo(resume)
                    } else if (resume > 0L) {
                        // 上次已经看到片尾了，这次从头放，不要一进来就顶满再跳回 0
                        PortraitSeek.put(item.bvid, 0L)
                    }
                }
                prepared = true
                if (src.durationMs > 0) durationMs = src.durationMs
            }
        }
    }

    // 首帧迟迟不出（取流成功但源不对/解码卡住）时自己重来一次，再不行给失败态，
    // 别让用户对着一整页黑屏以为"这条视频加载不出来"
    LaunchedEffect(active, prepared, firstFrame, retryTick) {
        if (!active || !prepared || firstFrame) return@LaunchedEffect
        kotlinx.coroutines.delay(5200)
        if (!firstFrame && active) {
            com.lihuan.bili.data.DebugLog.player("竖屏", "首帧超时 bvid=${item.bvid} retry=$retryTick")
            if (retryTick < 2) retryTick++ else failed = true
        }
    }

    DisposableEffect(item.bvid) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                firstFrame = true
                com.lihuan.bili.data.DebugLog.player("竖屏", "首帧 bvid=${item.bvid}")
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }

            override fun onPlaybackStateChanged(state: Int) {
                com.lihuan.bili.data.DebugLog.player("竖屏", "state=$state bvid=${item.bvid}")
                // 转圈就是 buffering：把「卡在哪条线路、缓冲到第几秒」一起记下来，
                // 设置里导出日志就能看出来是 CDN 慢还是本地网络慢
                if (state == Player.STATE_BUFFERING) {
                    val uri = runCatching {
                        exo.currentMediaItem?.localConfiguration?.uri?.toString().orEmpty()
                    }.getOrDefault("")
                    val host = runCatching { java.net.URI(uri).host.orEmpty() }.getOrDefault("")
                    val buf = runCatching { exo.bufferedPosition }.getOrDefault(0L)
                    val posn = runCatching { exo.currentPosition }.getOrDefault(0L)
                    com.lihuan.bili.data.DebugLog.player(
                        "竖屏",
                        "缓冲中 bvid=${item.bvid} 线路=${host.ifBlank { "?" }} " +
                            "进度=${posn}ms 已缓冲=${buf}ms",
                    )
                }
                // 播完自动滑到下一条：以前这里只是停在 ENDED，用户以为"自动暂停了"
                if (state == Player.STATE_ENDED && activeNow && !endFired) {
                    // 单集循环：原地从头再放，不往下滑
                    if (Settings.loopMode == 0) {
                        runCatching {
                            exo.seekTo(0L)
                            exo.play()
                        }
                        return
                    }
                    endFired = true
                    com.lihuan.bili.data.DebugLog.player("竖屏", "本页播完 bvid=${item.bvid}")
                    com.lihuan.bili.data.WatchStats.complete()
                    endedNow()
                }
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                // 解码/取流出错：自动重试一次重建管线，仍失败就标失败态，不再一直黑屏卡住
                val cause = error.cause?.message.orEmpty()
                com.lihuan.bili.data.DebugLog.player(
                    "竖屏",
                    "错误 bvid=${item.bvid} code=${error.errorCode} ${error.message} 原因=$cause",
                )
                if (retryTick < 1) retryTick++ else failed = true
            }
        }
        exo.addListener(listener)
        onDispose {
            exo.removeListener(listener)
            runCatching {
                val pos = exo.currentPosition
                PortraitSeek.put(item.bvid, pos)
                PlayerHolder.saveProgressAt(item.bvid, pos)
                com.lihuan.bili.data.LastWatch.save(
                    bvid = item.bvid,
                    title = item.title,
                    cover = item.cover,
                    upName = item.upName,
                    positionMs = pos,
                    durationMs = durationMs.takeIf { it > 0L } ?: (item.durationSec * 1000L),
                    cid = item.cid,
                )
            }
            // 复用主播放器：实例归主播放器持有，这里只解绑监听，不能 release；
            // 交给右下角圆球的那只也不能释放，小球还要接着播
            if (!reusedMain && com.lihuan.bili.ui.components.MiniReturn.handoff !== exo) {
                // 会话靠的正是这只播放器：销毁前解绑，别让 MediaSession 挂在已经释放的实例上
                if (PlayerHolder.bgPlayer === exo) PlayerHolder.setBackgroundPlayer(null)
                runCatching { exo.release() }
            }
        }
    }

    // 画面比例跟着片源走：横屏 16:9、竖屏 9:16 都要能把画面贴到评论面板上沿
    DisposableEffect(exo) {
        val vsListener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    vAspect = videoSize.width.toFloat() / videoSize.height.toFloat()
                }
            }
        }
        exo.addListener(vsListener)
        val cur = exo.videoSize
        if (cur.width > 0 && cur.height > 0) {
            vAspect = cur.width.toFloat() / cur.height.toFloat()
        }
        onDispose { exo.removeListener(vsListener) }
    }

    LaunchedEffect(active, prepared, screenOn) {
        // 成为当前页：把主播放器、圆球里留着的那只、其它页全部按住，只留这一只出声。
        // 以前这里只暂停了上一次进竖屏时的主播放器，退出去再开另一个视频就会两路声音一起响
        if (active) PlayerHolder.silenceOthers(exo)
        // 这里不能写 putReal(bvid, true)：横屏视频点「竖屏」按钮进来同样会走这条路径，
        // 记下去之后首页那条就被钉上「竖屏」标签、再点直接进竖屏播放。
        // 真竖屏由详情接口的 dimension（VideoPage 里 putReal(data.portrait)）和封面探测负责标
        if (!reusedMain) PlayerHolder.markSlot(exo, active)
        if (active) onActivePlayer(exo)
        if (active && screenOn) {
            // 预热页切到当前页：把音量恢复回来
            runCatching { exo.volume = 1f }
            if (!prepared) return@LaunchedEffect
            // 后台被 stop 过（缓冲已释放），回来重新 prepare 同一 MediaSource 并接着播
            if (exo.playbackState == Player.STATE_IDLE) {
                runCatching { exo.prepare() }
                runCatching { exo.setPlaybackSpeed(speed) }
                if (posMs > 1000L) runCatching { exo.seekTo(posMs) }
            }
            // 回前台：媒体会话交回主播放器
            PlayerHolder.setBackgroundPlayer(null)
            PlayerHolder.syncMediaSession()
            runCatching { if (userPaused) exo.pause() else exo.play() }
        } else if (active && !screenOn) {
            // 复用主播放器的这条，会话本就挂在主播放器上，不再转后台播放器
            if (!reusedMain) {
                // 不管开没开后台播放：这一页都要交给前台服务，暂停状态也得留媒体卡/灵动岛
                PlayerHolder.setBackgroundPlayer(exo, item.bvid, item.title)
                PlayerHolder.syncMediaSession()
            }
            if (Settings.backgroundPlay) {
                // 用户已经按了暂停，就不能切后台又偷偷播起来
                runCatching { if (userPaused) exo.pause() else exo.play() }
            } else {
                runCatching { exo.pause() }
            }
        } else {
            runCatching { exo.pause() }
            runCatching { exo.playWhenReady = false }
            // 既非当前也非下一条：暂停并释放已缓冲媒体，避免滑走后还留在后台继续下载；
            // 预热的下一条保留管线。释放后清状态，返回到当前页时重新走取流/prepare
            if (!warm) {
                runCatching { exo.stop() }
                runCatching { exo.clearMediaItems() }
                prepared = false
                firstFrame = false
                srcState = null
            }
            if (active) firstFrame = true
        }
    }

    // 起播兜底：READY 了播放意图没被带起来，1.5 秒后补一次 play，避免黑屏卡住要滑走再回来
    // 观看数据：这一条第一次真正播起来时记一次「起播」，用来算完播率
    var startReported by remember(item.bvid) { mutableStateOf(false) }
    LaunchedEffect(active, playing) {
        if (active && playing && !startReported) {
            startReported = true
            com.lihuan.bili.data.WatchStats.start()
        }
    }

    LaunchedEffect(active, prepared, failed) {
        if (!active || !prepared || failed || userPaused) return@LaunchedEffect
        delay(1500)
        runCatching {
            if (exo.playbackState == Player.STATE_READY && !exo.playWhenReady) exo.play()
        }
    }

    // 起播卡在 IDLE：媒体项没建起来 / 上一次管线被清掉，播放意图永远等不到 READY。
    // 3 秒还是 IDLE 就重走一遍取流 + prepare，别把人一直停在"已暂停"的纯黑屏上
    LaunchedEffect(active, item.bvid, prepared) {
        if (!active || !prepared || userPaused) return@LaunchedEffect
        repeat(6) {
            delay(1000)
            val st = runCatching { exo.playbackState }.getOrDefault(androidx.media3.common.Player.STATE_IDLE)
            if (st != androidx.media3.common.Player.STATE_IDLE) return@LaunchedEffect
            if (!userPaused && it >= 2) {
                com.lihuan.bili.data.DebugLog.player("竖屏", "起播卡在 IDLE，重试一次 bvid=${item.bvid}")
                firstFrame = false
                prepared = false
                retryTick += 1
                return@LaunchedEffect
            }
        }
    }

    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        while (true) {
            if (!firstFrame) {
                delay(1000)
                continue
            }
            // 兜底：真播到片尾了但没收到 ENDED，也接下一屏，别停在最后一帧
            runCatching {
                val d = exo.duration
                val p = exo.currentPosition
                if (!endFired && d > 3000L && p >= d - 900L && !exo.isPlaying) {
                    if (Settings.loopMode == 0) {
                        // 单集循环：兜底也走原地重播
                        runCatching {
                            exo.seekTo(0L)
                            exo.play()
                        }
                    } else {
                        endFired = true
                        com.lihuan.bili.data.DebugLog.player("竖屏", "片尾兜底 接下一屏 bvid=${item.bvid}")
                        com.lihuan.bili.data.WatchStats.complete()
                        endedNow()
                    }
                }
            }
            // 观看数据面板：只有真的在播才算这 1 秒
            if (runCatching { exo.isPlaying }.getOrDefault(false)) {
                com.lihuan.bili.data.WatchStats.add(
                    1, item.upName, "portrait", qualityQn, item.bvid, item.title,
                )
            }
            runCatching {
                posMs = exo.currentPosition
                val d = exo.duration
                if (d > 0) durationMs = d
                // 每秒写一次 Prefs 纯属浪费电，3 秒一次足够；离场时还会再补一次
                if (reportTick % 3 == 0) {
                    PortraitSeek.put(item.bvid, posMs)
                    // 落盘：下次从历史 / 稍后再看 / 收藏进来都接着这里播
                    PlayerHolder.saveProgressAt(item.bvid, posMs)
                }
                // 「继续观看」卡片也跟着刷，别等退出播放页才更新
                if (reportTick % 6 == 0) {
                    com.lihuan.bili.data.LastWatch.save(
                        bvid = item.bvid,
                        title = item.title,
                        cover = item.cover,
                        upName = item.upName,
                        positionMs = posMs,
                        durationMs = durationMs.takeIf { it > 0L }
                            ?: (item.durationSec * 1000L),
                        cid = item.cid,
                    )
                }
            }
            // 云端观看历史：每 20 秒补一次，竖屏看的也会出现在「历史记录」里
            reportTick += 1
            if (reportTick % 20 == 0 && Session.isLogin) {
                val realAid = aid.takeIf { it > 0L } ?: item.aid
                val realCid = cid
                val sec = posMs / 1000L
                if (realAid > 0L && realCid > 0L && sec > 3L) {
                    runCatching { BiliApi.reportProgress(realAid, realCid, sec) }
                }
            }
            delay(1000)
        }
    }

    // 睡眠定时到点暂停（菜单里开，这里只盯着当前这一页）
    LaunchedEffect(com.lihuan.bili.data.SleepTimer.at) {
        if (com.lihuan.bili.data.SleepTimer.at <= 0L) return@LaunchedEffect
        while (com.lihuan.bili.data.SleepTimer.at > 0L) {
            delay(1000)
            if (com.lihuan.bili.data.SleepTimer.check()) {
                runCatching { exo.pause() }
                userPaused = true
                hud = "睡眠定时到时，已暂停"
                break
            }
        }
    }

    val togglePlay: () -> Unit = {
        if (prepared) {
            runCatching {
                if (exo.isPlaying) {
                    exo.pause()
                    userPaused = true
                } else {
                    exo.play()
                    userPaused = false
                }
            }
        }
    }

    // 全屏清晰度切换：在当前片源里换档位，保留进度继续播
    fun switchQn(qn: Int) {
        val src = srcState ?: return
        val chosen = src.qualities.firstOrNull { it.qn == qn }
            ?: src.qualities.firstOrNull() ?: return
        val position = exo.currentPosition
        val wasPlaying = exo.playWhenReady
        runCatching {
            exo.setMediaSource(
                PlayerHolder.slotSource(src, chosen.qn, item.title, item.upName, item.cover, item.bvid)
            )
            exo.prepare()
            exo.seekTo(position)
            exo.playWhenReady = wasPlaying
            qualityQn = chosen.qn
        }
    }

    // 进出全屏都先把控制层亮出来
    LaunchedEffect(fullscreen) {
        controlsVisible = true
    }

    // 控制层自动隐藏：几秒无操作就收起（暂停着也收，官方一样），菜单打开时不计时
    LaunchedEffect(controlsVisible, fullscreen, showSpeed, showQuality, showMore, showCast) {
        if (fullscreen && controlsVisible &&
            !showSpeed && !showQuality && !showMore && !showCast
        ) {
            delay(4000)
            controlsVisible = false
            applySystemBars(context, false)
        }
    }

    LaunchedEffect(hud) {
        if (hud != null) {
            delay(1800)
            hud = null
        }
    }

    // 点按手势只按 bvid 建一次，闭包里读到的会是"那一刻"的值；
    // 沉浸/全屏都是后开的，必须读最新值，否则轻点退不出沉浸（以前只能靠换下一条视频）
    val immersiveNow by androidx.compose.runtime.rememberUpdatedState(immersive)
    val fullscreenNow by androidx.compose.runtime.rememberUpdatedState(fullscreen)
    val toggleImmersiveNow by androidx.compose.runtime.rememberUpdatedState(onToggleImmersive)

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(item.bvid) {
                detectTapGestures(
                    onTap = {
                        // 竖屏：轻点画面就进沉浸，再点一下退出（沉浸按钮已去掉）
                        // 全屏（横屏）还是老逻辑：点一下显示/隐藏控制条
                        if (immersiveNow) toggleImmersiveNow()
                        else if (fullscreenNow) {
                            controlsVisible = !controlsVisible
                            // 控制条亮出来时，把系统状态栏也一起放出来，能看时间；收的时候一起收
                            applySystemBars(context, controlsVisible)
                        } else toggleImmersiveNow()
                    },
                    onDoubleTap = { togglePlay() },
                    onLongPress = {
                        if (com.lihuan.bili.data.Settings.gestureLongPress) {
                            Haptics.tap()
                            boosting = true
                            runCatching {
                                exo.setPlaybackSpeed(
                                    com.lihuan.bili.data.Settings.longPressSpeed.toFloat(),
                                )
                            }
                        }
                    },
                )
            }
            // 双指捏放缩放画面：只吃两指以上的手势，单指照旧交给翻页/点按，不会互相抢
            .pointerInput(item.bvid) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var multi = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        if (pressedCount >= 2) {
                            multi = true
                            val z = event.calculateZoom()
                            val pan = event.calculatePan()
                            if (z != 1f) {
                                zoom = (zoom * z).coerceIn(1f, 4f)
                            }
                            if (zoom > 1.001f) {
                                val maxX = size.width * (zoom - 1f) / 2f
                                val maxY = size.height * (zoom - 1f) / 2f
                                panX = (panX + pan.x).coerceIn(-maxX, maxX)
                                panY = (panY + pan.y).coerceIn(-maxY, maxY)
                            }
                            event.changes.forEach { if (it.pressed) it.consume() }
                        }
                        if (event.changes.none { it.pressed }) break
                    }
                    if (multi) {
                        // 缩回 1 倍：位置一并归零，画面回到正中，不留偏移
                        if (zoom <= 1.02f) {
                            zoom = 1f
                            panX = 0f
                            panY = 0f
                        } else {
                            val maxX = size.width * (zoom - 1f) / 2f
                            val maxY = size.height * (zoom - 1f) / 2f
                            panX = panX.coerceIn(-maxX, maxX)
                            panY = panY.coerceIn(-maxY, maxY)
                        }
                    }
                }
            }
            // 松手/取消就还原 1 倍速（长按不会触发 onTap，这里只负责恢复）
            .pointerInput(item.bvid) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent(
                            androidx.compose.ui.input.pointer.PointerEventPass.Final
                        )
                        val type = e.type
                        if (type == androidx.compose.ui.input.pointer.PointerEventType.Release && boosting) {
                            boosting = false
                            runCatching { exo.setPlaybackSpeed(speed) }
                        }
                    }
                }
            },
    ) {
        // 非当前页：只留一块黑底。上下预热页以前也画封面/挂 TextureView，
        // 评论弹层把视频区压成半屏后就会露在边缘，看起来像"两块视频叠在一起"
        if (!active) {
            Box(Modifier.fillMaxSize().background(Color(0xFF0B0B0D)))
        }
        // 首帧出来之前先铺封面，避免冷启动解码器/取流这段时间整块纯黑；首帧渲染后被播放器画面盖住
        if (active && !firstFrame) {
            FeedImage(
                item.cover,
                Modifier.fillMaxSize(),
                shape = RoundedCornerShape(0.dp),
                contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                showShimmer = false,
                placeholder = Color.Black,
            )
            // 封面之上加一个转圈：网络慢的时候至少能看出"在加载"，不是卡死
            if (active && !failed) {
                Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                    com.lihuan.bili.ui.components.BufferingRing(32.dp)
                }
            }
        }
        // 不再叠封面：进竖屏直接出播放器画面，首帧前保持纯黑，避免封面闪一下再被画面顶掉
        if (preload && (active || !clean)) {
            // 评论弹层打开时视频区只剩上半屏：画面按真实比例铺满宽度、底边紧贴评论面板上沿，
            // 空白全留在上方（官方就长这样），别再上下居中在中间留一条"视频和评论之间的黑缝"
            Box(
                Modifier.fillMaxSize(),
                contentAlignment = androidx.compose.ui.Alignment.BottomCenter,
            ) {
            AndroidView(
                factory = { ctx ->
                    (LayoutInflater.from(ctx)
                        .inflate(com.lihuan.bili.R.layout.player_view, null) as PlayerView).apply {
                        useController = false
                        setShutterBackgroundColor(AndroidColor.TRANSPARENT)
                        // 播放器这层不吃触摸：点按要能传给上面的显隐控制层
                        isClickable = false
                        isFocusable = false
                        player = exo
                    }
                },
                update = { view ->
                    view.player = exo
                    // 评论弹层打开后视频区只剩上半屏。以前这里切成 ZOOM（铺满这块又矮又宽的框），
                    // 横屏视频会被裁掉左右两边、整幅画面被放大拉宽——字幕都切在屏幕外。
                    // 统一用 FIT：画面尺寸和比例都不变，只是整体落在上方，等于把视频窗口往上移。
                    view.resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                    if (active) {
                        onTextureReady(view.videoSurfaceView as? android.view.TextureView)
                    }
                },
                onRelease = {
                    it.player = null
                    if (active) onTextureReady(null)
                },
                modifier = (if (clean) {
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(if (vAspect > 0.05f) vAspect else 16f / 9f)
                } else {
                    Modifier.fillMaxSize()
                }).graphicsLayer {
                    scaleX = zoom
                    scaleY = zoom
                    translationX = panX
                    translationY = panY
                },
            )
            }
        }

        // 不再铺封面：点进来/滑到这条就直接看画面，慢的话给黑底 + 转圈。
        // 以前首帧没好之前整屏盖着封面图（视频流的封面多是 16:9，还得等比塞进 9:20），
        // 看起来就是「点进去只看到一张图，没在播」
        if (!clean && !firstFrame) {
            Box(Modifier.fillMaxSize().background(Color(0xFF0B0B0D))) {
                if (active && !failed) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        com.lihuan.bili.ui.components.BufferingRing(30.dp)
                    }
                }
            }
        }

        if (!clean) DanmakuLayer(
            items = danmakuItems,
            playing = playing,
            position = { runCatching { exo.currentPosition }.getOrDefault(0L) },
            modifier = Modifier.fillMaxSize(),
            // 竖屏不隐藏状态栏：弹幕从状态栏下沿开始，别糊在时间/网速和挖孔摄像头上
            topInsetPx = if (fullscreen) 0f else systemTopInsetPx() + dmTopGapPx,
        )

        // 暂停时中间不再画播放三角（用户要求删掉），暂停只靠控制条上的按钮体现

        // 全屏下专铺一层点按区：轻点画面切换控制层显隐（视频/弹幕/播放器都不参与手势，
        // 之前挂在根 Box 上的 detectTapGestures 被下面的 AndroidView 吃掉，点了没反应）
        if (fullscreen) {
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(item.bvid, fullscreen) {
                        detectTapGestures(
                            onTap = {
                                // 控制条亮出来时连系统状态栏一起放出来（能看时间），收起时一起收
                                controlsVisible = !controlsVisible
                                applySystemBars(context, controlsVisible)
                            },
                            onDoubleTap = { togglePlay() },
                        )
                    }
            )
        }

        // ★ 24.69：竖屏也能左右滑快进/快退（之前只有底下那根进度条能拖，
        // 手指在画面上怎么划都没反应）。放在点按层之上、控制条之下：
        // 只用「横向」手势检测，竖滑仍然交给外面那个 VerticalPager 翻下一条
        if (Settings.gestureSeek) {
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(item.bvid, durationMs, item.durationSec) {
                        fun total(): Long {
                            val d = if (durationMs > 0) durationMs else item.durationSec * 1000L
                            return d.coerceAtLeast(1L)
                        }
                        var base = 0L
                        var acc = 0f
                        detectHorizontalDragGestures(
                            onDragStart = {
                                base = runCatching { exo.currentPosition }.getOrDefault(posMs)
                                acc = 0f
                                seekHudTotal = total()
                                seekHudMs = base
                                seekHudDir = 0
                            },
                            onHorizontalDrag = { change, dx ->
                                acc += dx
                                val t = total()
                                // 滑满一个屏宽 = 前后 100 秒：长视频不至于滑半天挪不动，
                                // 短视频也能靠小幅度微调
                                val next = (base + (acc / size.width) * 100_000f).toLong()
                                    .coerceIn(0L, t)
                                seekHudMs = next
                                seekHudTotal = t
                                seekHudDir = if (next >= base) 1 else -1
                                change.consume()
                            },
                            onDragEnd = {
                                val t = seekHudMs
                                if (t >= 0) {
                                    runCatching { exo.seekTo(t) }
                                    posMs = t
                                }
                                seekHudMs = -1L
                                seekHudDir = 0
                            },
                            onDragCancel = {
                                seekHudMs = -1L
                                seekHudDir = 0
                            },
                        )
                    }
            )
        }

        if (seekHudMs >= 0 && seekHudTotal > 0) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xB3000000))
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppIcon(
                        if (seekHudDir < 0) Icons.Rounded.FastRewind else Icons.Rounded.FastForward,
                        Color.White,
                        18.dp,
                    )
                    Spacer(Modifier.width(7.dp))
                    BasicText(
                        "${timeText(seekHudMs)} / ${timeText(seekHudTotal)}",
                        style = AppText.normal(14f).copy(color = Color.White),
                    )
                }
            }
        }

        // 两次重试仍失败：给一个点按重试入口，不再一直纯黑卡住
        if (!clean && failed) {
            Box(
                Modifier.fillMaxSize().clickable { retryTick++ },
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    "视频加载失败，点按重试",
                    style = AppText.normal(13f).copy(color = Color.White),
                )
            }
        }

        // 三点菜单在竖屏和全屏都要能开，清晰度选项提到两个分支外面共用
        val choices = srcState?.qualities.orEmpty()
        val curQ = choices.firstOrNull { it.qn == qualityQn } ?: choices.firstOrNull()

        if (!fullscreen && !clean && !immersive) {
            // 底部只要一层"渐隐"：以前是一整块 230dp 的纯色 60% 黑矩形，边界一条直线，
            // 在亮画面里就是明显的一块灰黑方块（用户说的"下方一层阴影"）。
            // 现在从透明渐变到深黑，只负责把 UP 名/标题压住背景，看不出边缘。
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(260.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.55f to Color(0x59000000),
                            1f to Color(0xC4000000),
                        )
                    ),
            )

            // 顶部：返回 + 播放状态
            Row(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 6.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(36.dp).clip(CircleShape).clickable { onBack() },
                    contentAlignment = Alignment.Center,
                ) {
                    AppIcon(Icons.Rounded.KeyboardArrowLeft, Color.White, 26.dp)
                }
                Spacer(Modifier.width(2.dp))
                BasicText(
                    if (playing || !everPlayed || !pauseSettled) "观看中" else "已暂停",
                    style = AppText.normal(12f).copy(color = Color(0xCCFFFFFF)),
                )
                // 「多少人正在看」紧跟播放状态，官方也是在左上角这一行；以前放在三点右边被挤出了屏幕
                if (online > 0L) {
                    Spacer(Modifier.width(6.dp))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color(0x2EFF3355))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        BasicText(
                            "${fmt(online)}人正在看",
                            style = AppText.normal(11f).copy(color = Color(0xFFFF4D6A)),
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                // 竖屏也要能开三点菜单，功能跟全屏那套完全一样
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color(0x33000000))
                        .clickable { showMore = !showMore },
                    contentAlignment = Alignment.Center,
                ) {
                    AppIcon(Icons.Rounded.MoreVert, Color.White, 20.dp)
                }
            }

            // 右侧功能列
            Column(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 4.dp, bottom = 172.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PortraitAction(
                    icon = if (liked) Icons.Rounded.ThumbUp else Icons.Rounded.ThumbUp,
                    label = if (likeCount > 0) fmt(likeCount) else "点赞",
                    tint = if (liked) Color(0xFFFF6699) else Color.White,
                    pulse = likeFly,
                    flyTint = Color(0xFFFF6699),
                ) {
                    Haptics.tap()
                    likeFly += 1
                    if (Session.isLogin) {
                        scope.launch {
                            val target = !liked
                            val realAid = aid.takeIf { it > 0L } ?: item.aid
                            val ok = runCatching { BiliApi.setLike(realAid, target) }
                                .getOrDefault(false)
                            if (ok) {
                                liked = target
                                likeCount = (likeCount + if (target) 1 else -1).coerceAtLeast(0L)
                            }
                        }
                    }
                }
                PortraitAction(
                    icon = Icons.Rounded.ChatBubble,
                    label = if (replied > 0) fmt(replied) else "评论",
                ) {
                    Haptics.tap()
                    onOpenComments(aid.takeIf { it > 0L } ?: item.aid, replied)
                }
                PortraitAction(
                    icon = Icons.Rounded.MonetizationOn,
                    label = if (coinTotal > 0) fmt(coinTotal) else "投币",
                    tint = if (myCoins > 0) Color(0xFFFFC24B) else Color.White,
                    pulse = coinFly,
                    flyTint = Color(0xFFFFC24B),
                ) {
                    Haptics.tap()
                    coinFly += 1
                    if (!Session.isLogin) {
                        android.widget.Toast.makeText(context, "请先登录再投币", android.widget.Toast.LENGTH_SHORT).show()
                    } else if (coinBusy) {
                        // 正在投，忽略重复点击
                    } else if (myCoins >= 2) {
                        android.widget.Toast.makeText(context, "已经投过两枚了", android.widget.Toast.LENGTH_SHORT).show()
                    } else {
                        coinBusy = true
                        scope.launch {
                            val realAid = aid.takeIf { it > 0L } ?: item.aid
                            val ok = runCatching { BiliApi.giveCoin(realAid, 1, false) }.getOrDefault(false)
                            if (ok) {
                                myCoins += 1
                                coinTotal += 1
                                android.widget.Toast.makeText(
                                    context,
                                    if (myCoins == 1) "已投 1 枚硬币" else "已投 2 枚硬币",
                                    android.widget.Toast.LENGTH_SHORT,
                                ).show()
                            } else {
                                android.widget.Toast.makeText(context, "投币失败，稍后再试", android.widget.Toast.LENGTH_SHORT).show()
                            }
                            coinBusy = false
                        }
                    }
                }
                PortraitAction(
                    icon = if (favoured) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                    label = if (favCount > 0) fmt(favCount) else "收藏",
                    tint = if (favoured) AppColors.accent else Color.White,
                    pulse = favFly,
                    flyTint = AppColors.accent,
                ) {
                    Haptics.tap()
                    favFly += 1
                    if (Session.isLogin) {
                        scope.launch {
                            val realAid = aid.takeIf { it > 0L } ?: item.aid
                            val mine = runCatching { BiliApi.favFolderIds(realAid) }
                                .getOrNull().orEmpty()
                            val ok = if (mine.isEmpty()) {
                                val folder = runCatching { BiliApi.favFolders() }
                                    .getOrDefault(emptyList()).firstOrNull()
                                if (folder == null) false else runCatching {
                                    BiliApi.favDeal(realAid, listOf(folder.id), emptyList())
                                }.getOrDefault(false)
                            } else {
                                runCatching { BiliApi.favDeal(realAid, emptyList(), mine) }
                                    .getOrDefault(false)
                            }
                            if (ok) {
                                val nowFav = mine.isEmpty()
                                favoured = nowFav
                                favCount = (favCount + if (nowFav) 1 else -1).coerceAtLeast(0L)
                                com.lihuan.bili.data.FavStore.put(realAid, nowFav)
                            }
                        }
                    }
                }
                PortraitAction(
                    icon = Icons.Rounded.Share,
                    label = if (shareCount > 0) fmt(shareCount) else "分享",
                ) {
                    Haptics.tap()
                    // 分享数官方是点开分享面板就 +1，这里跟着记一次
                    scope.launch {
                        val realAid = aid.takeIf { it > 0L } ?: item.aid
                        if (Session.isLogin && realAid > 0L) {
                            val ok = runCatching { BiliApi.shareAdd(realAid) }.getOrDefault(false)
                            if (ok) shareCount += 1
                        }
                    }
                    scope.launch {
                        // 和视频详情页一样：先出带封面的分享图，弹预览，再决定复制文案还是分享
                        val card = runCatching {
                            com.lihuan.bili.ui.video.ShareCard.build(
                                context = context,
                                bvid = item.bvid,
                                title = item.title,
                                cover = item.cover,
                                upName = item.upName,
                                views = item.views,
                                danmaku = 0L,
                                durationSec = item.durationSec.toLong(),
                                pubDate = item.pubDate,
                            )
                        }.getOrNull()
                        if (card != null) {
                            onShowShareCard(item, card)
                        } else {
                            runCatching {
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, item.title)
                                    putExtra(
                                        Intent.EXTRA_TEXT,
                                        com.lihuan.bili.ui.video.ShareCard
                                            .caption(item.bvid, item.title, item.upName),
                                    )
                                }
                                context.startActivity(Intent.createChooser(send, "分享到"))
                            }
                        }
                    }
                }
            }

            // 底部：UP 主 + 标题 + 进度 + 操作条
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(end = 12.dp, bottom = 10.dp, start = 14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val face = item.upFace.ifBlank { upFaceFix }
                    val uname = item.upName.ifBlank { upNameFix }
                    FeedImage(face, Modifier.size(32.dp), CircleShape, showShimmer = false)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f, fill = false)) {
                        BasicText(
                            uname.ifBlank { "UP主" },
                            modifier = Modifier.clickable {
                                if (upMidNow > 0L) {
                                    com.lihuan.bili.ui.user.UserLocate.pin(upMidNow, item.bvid, item.title)
                                    onOpenUser(upMidNow, uname, face)
                                }
                            },
                            style = AppText.title(13f)
                                .copy(color = Color.White, fontWeight = AppText.weight(FontWeight.SemiBold)),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        BasicText(
                            if (upFans > 0L) "${fmt(upFans)}粉丝" else " ",
                            style = AppText.normal(10.5f).copy(color = Color(0x99FFFFFF)),
                            maxLines = 1,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (followed) Color(0x33FFFFFF) else AppColors.accent)
                            .clickable {
                                Haptics.tap()
                                if (Session.isLogin && upMidNow > 0L) {
                                    scope.launch {
                                        val target = !followed
                                        val code = runCatching {
                                            BiliApi.setFollow(upMidNow, target, item.bvid)
                                        }.getOrDefault(-1L)
                                        if (code == 0L) {
                                            followed = target
                                            FollowStore.put(upMidNow, target)
                                            Session.bumpProfile()
                                        }
                                    }
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        BasicText(
                            if (followed) "已关注" else "关注",
                            style = AppText.normal(11.5f).copy(color = Color.White),
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                BasicText(
                    item.title,
                    style = AppText.normal(12.5f).copy(color = Color.White),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val totalMs = if (durationMs > 0) durationMs else item.durationSec * 1000L
                    BasicText(
                        timeText(posMs) + " / " + timeText(totalMs),
                        style = AppText.numbers(11f).copy(color = Color(0xCCFFFFFF)),
                    )
                    if (item.views > 0) {
                        Spacer(Modifier.width(8.dp))
                        BasicText(
                            fmt(item.views) + "播放",
                            style = AppText.numbers(11f).copy(color = Color(0x99FFFFFF)),
                        )
                    }
                    // 发布日期：首条从详情页/圆球进来时条目上可能没带，退到 meta 缓存里拿
                    val pub = if (pubDateNow > 0L) {
                        pubDateNow
                    } else if (item.pubDate > 0L) {
                        item.pubDate
                    } else {
                        PortraitMeta.get(item.bvid)?.pubDate ?: 0L
                    }
                    if (pub > 0L) {
                        Spacer(Modifier.width(8.dp))
                        BasicText(
                            com.lihuan.bili.ui.components.formatDate(pub),
                            style = AppText.numbers(11f).copy(color = Color(0x99FFFFFF)),
                        )
                    }
                }
                Spacer(Modifier.height(5.dp))
                // 进度条 + 条上跟着走的陪看形象（22.83）：竖屏详情页这块以前没有鸭子。
                // 整块留 42dp 高，给鸭子留出可点的位置，不然点在条外按不到它
                BoxWithConstraints(
                    Modifier
                        .fillMaxWidth()
                        .height(42.dp),
                ) {
                    val dNow = if (durationMs > 0) durationMs else (item.durationSec * 1000L)
                    val fNow = if (firstFrame && dNow > 0) (posMs.toFloat() / dNow).coerceIn(0f, 1f) else 0f
                    val dens = LocalDensity.current
                    val wPxNow = with(dens) { maxWidth.toPx() }
                    // 进度条：可按住左右拖，松手就跳过去（细条只是视觉，手指按的是整条 14dp 高）
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(14.dp)
                            .pointerInput(item.bvid, durationMs, item.durationSec) {
                                fun total(): Long {
                                    val d = if (durationMs > 0) durationMs else item.durationSec * 1000L
                                    return d.coerceAtLeast(1L)
                                }
                                detectHorizontalDragGestures(
                                    onDragStart = { off ->
                                        val t = (off.x / size.width).coerceIn(0f, 1f)
                                        runCatching { exo.seekTo((total() * t).toLong()) }
                                    },
                                ) { change, _ ->
                                    val t = (change.position.x / size.width).coerceIn(0f, 1f)
                                    runCatching { exo.seekTo((total() * t).toLong()) }
                                    posMs = (total() * t).toLong()
                                    change.consume()
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(2.5.dp)
                                .clip(RoundedCornerShape(50))
                                .background(Color(0x33FFFFFF)),
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth(fNow)
                                    .height(2.5.dp)
                                    .background(Color(0xFF3EA6FF)),
                            )
                        }
                    }
                    if (Settings.duckBar) {
                        val duckWNow = 26.dp
                        val duckWpx = with(dens) { duckWNow.toPx() }
                        val duckCx = (wPxNow - duckWpx) * fNow + duckWpx / 2f
                        var pTip by remember(item.bvid) { mutableStateOf<String?>(null) }
                        var pTipHold by remember(item.bvid) { mutableStateOf("今天观看了 0 分钟") }
                        var pTipW by remember { mutableIntStateOf(0) }
                        LaunchedEffect(pTip) {
                            if (pTip != null) {
                                delay(2600)
                                pTip = null
                            }
                        }
                        VideoDuck(
                            positionMs = posMs,
                            duckWidth = duckWNow,
                            onTap = {
                                val dd = readDuckData()
                                pTipHold = duckTipText(dd)
                                pTip = pTipHold
                            },
                            onLongPress = {
                                val dd = readDuckData()
                                pTipHold = duckTipText(dd)
                                pTip = pTipHold
                            },
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .offset(x = (maxWidth - duckWNow) * fNow, y = (-9).dp),
                        )
                        if (pTip != null) {
                            val edgePx = with(dens) { 6.dp.toPx() }
                            val bubbleW = pTipW.toFloat().takeIf { it > 0f } ?: (wPxNow * 0.5f)
                            val leftPx = (duckCx - bubbleW / 2f)
                                .coerceIn(edgePx, (wPxNow - bubbleW - edgePx).coerceAtLeast(edgePx))
                            DuckTipBubble(
                                text = pTipHold,
                                tailCenterPx = duckCx - leftPx,
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .onSizeChanged { pTipW = it.width }
                                    .offset(
                                        x = with(dens) { leftPx.toDp() },
                                        y = 0.dp,
                                    ),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                // 官方同款底部操作条：发弹幕 / 弹幕开关 / 详情页 / 全屏
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .weight(1f)
                            .height(34.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color(0x33FFFFFF))
                            .clickable {
                                if (!Session.isLogin) {
                                    android.widget.Toast.makeText(
                                        context, "请先登录", android.widget.Toast.LENGTH_SHORT
                                    ).show()
                                } else {
                                    showSend = true
                                }
                            }
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        BasicText(
                            "发个友善的弹幕",
                            style = AppText.normal(12f).copy(color = Color(0x99FFFFFF)),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Box(
                        Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (Settings.danmakuEnabled) Color(0x33FFFFFF) else Color(0x14FFFFFF)
                            )
                            .clickable {
                                Settings.danmakuEnabled = !Settings.danmakuEnabled
                                runCatching { Settings.persistAll() }
                                Haptics.tick()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            "弹",
                            style = AppText.normal(12f).copy(
                                color = if (Settings.danmakuEnabled) AppColors.accent
                                else Color(0x88FFFFFF)
                            ),
                        )
                    }
                    Box(
                        Modifier
                            .padding(start = 4.dp)
                            .height(34.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (speed != 1f) Color(0x33FFFFFF) else Color(0x14FFFFFF)
                            )
                            .clickable {
                                Haptics.tick()
                                showSpeed = !showSpeed
                            }
                            .padding(horizontal = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            speedLabel(speed),
                            style = AppText.numbers(12f).copy(
                                color = if (speed != 1f) AppColors.accent else Color(0xCCFFFFFF)
                            ),
                        )
                    }
                    PortraitBottomIcon(Icons.Rounded.OpenInNew) { onOpenDetail(item.bvid) }
                    PortraitBottomIcon(
                        if (fullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen
                    ) { onToggleFullscreen() }
                }
            }
        } else if (fullscreen && controlsVisible) {
            // 全屏控制层：退出 + 标题 + 三点；底部进度/速率/清晰度
            Row(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable { onToggleFullscreen() },
                    contentAlignment = Alignment.Center,
                ) {
                    AppIcon(Icons.Rounded.FullscreenExit, Color.White, 18.dp)
                }
                Spacer(Modifier.width(6.dp))
                BasicText(
                    item.title,
                    modifier = Modifier.weight(1f),
                    style = AppText.title(13f).copy(color = Color.White, fontWeight = AppText.weight(FontWeight.SemiBold)),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .clickable { showMore = !showMore },
                    contentAlignment = Alignment.Center,
                ) {
                    AppIcon(Icons.Rounded.MoreVert, Color.White, 20.dp)
                }
            }
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText(timeText(posMs), style = AppText.numbers(11f).copy(color = Color.White))
                    Spacer(Modifier.width(8.dp))
                    PortraitProgressBar(
                        if (firstFrame) posMs else 0L, durationMs, Modifier.weight(1f),
                    ) { ms -> runCatching { exo.seekTo(ms) }; posMs = ms }
                    Spacer(Modifier.width(8.dp))
                    BasicText(
                        timeText(durationMs),
                        style = AppText.numbers(11f).copy(color = Color(0xB3FFFFFF)),
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PortraitChip(speedLabel(speed)) { showSpeed = !showSpeed }
                    if (curQ != null) PortraitChip(qualityShort(curQ.label)) { showQuality = true }
                }
            }

            // 清晰度选择
            if (showQuality && choices.isNotEmpty()) {
                Dialog(onDismissRequest = { showQuality = false }) {
                    Column(
                        Modifier
                            .width(240.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color(0xF2171719))
                            .padding(16.dp),
                    ) {
                        BasicText(
                            "清晰度",
                            style = AppText.title(15f).copy(color = Color.White, fontWeight = AppText.weight(FontWeight.SemiBold)),
                        )
                        Spacer(Modifier.height(10.dp))
                        LazyColumn(Modifier.heightIn(max = 360.dp)) {
                            items(choices) { q ->
                                val active = q.qn == qualityQn
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable {
                                            switchQn(q.qn)
                                            showQuality = false
                                        }
                                        .padding(vertical = 12.dp, horizontal = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    BasicText(
                                        q.label,
                                        style = AppText.numbers(14f).copy(
                                            color = if (active) AppColors.primary else Color.White,
                                        ),
                                    )
                                    if (active) {
                                        AppIcon(Icons.Rounded.Check, AppColors.primary, 18.dp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            // 投屏面板
            if (showCast) {
                Dialog(onDismissRequest = { showCast = false }) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color(0xF2171719))
                            .padding(16.dp),
                    ) {
                        BasicText(
                            "投屏到电视",
                            style = AppText.title(15f).copy(color = Color.White, fontWeight = AppText.weight(FontWeight.SemiBold)),
                        )
                        Spacer(Modifier.height(8.dp))
                        LaunchedEffect(showCast) {
                            if (!showCast) return@LaunchedEffect
                            castPermDenied = false
                            if (com.lihuan.bili.data.Caster.needsLocalNetworkPermission(context)) {
                                castScanning = true
                                castPermLauncher.launch(com.lihuan.bili.data.Caster.LOCAL_NETWORK_PERMISSION)
                            } else {
                                castScanning = true
                                castDevices = com.lihuan.bili.data.Caster.discover(context)
                                castScanning = false
                            }
                        }
                        castActive?.let { name ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        scope.launch {
                                            com.lihuan.bili.data.Caster.stop()
                                            castActive = null
                                            android.widget.Toast.makeText(context, "已停止投屏", android.widget.Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                    .padding(vertical = 13.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    BasicText("正在投：$name", style = AppText.normal(13.5f).copy(color = AppColors.accent))
                                    BasicText("点这里断开，回到手机播放", style = AppText.normal(11.5f).copy(color = AppColors.secondary))
                                }
                                BasicText("停止", style = AppText.normal(12.5f).copy(color = AppColors.secondary))
                            }
                        }
                        if (castPermDenied) {
                            Row(Modifier.fillMaxWidth().padding(vertical = 14.dp)) {
                                BasicText(
                                    "需要允许「附近设备 / 本地网络」权限才能搜电视：设置 › 应用 › Cheers › 权限里打开后，再点一次投屏。",
                                    style = AppText.normal(12.5f).copy(color = AppColors.secondary),
                                )
                            }
                        } else if (castScanning) {
                            Row(Modifier.fillMaxWidth().padding(vertical = 14.dp)) {
                                BasicText("正在搜索同一 Wi-Fi 下的电视…", style = AppText.normal(13f).copy(color = AppColors.secondary))
                            }
                        } else if (castDevices.isEmpty()) {
                            Row(Modifier.fillMaxWidth().padding(vertical = 14.dp)) {
                                BasicText(
                                    "没找到电视。确认电视已开机、和手机在同一 Wi-Fi，再试一次。",
                                    style = AppText.normal(12.5f).copy(color = AppColors.secondary),
                                )
                            }
                        } else {
                            castDevices.forEach { device ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = !castBusy) {
                                            scope.launch {
                                                castBusy = true
                                                val r = com.lihuan.bili.data.Caster.push(
                                                    context = context,
                                                    bvid = item.bvid,
                                                    cid = cid,
                                                    qn = qualityQn,
                                                    title = item.title,
                                                    device = device,
                                                )
                                                castBusy = false
                                                android.widget.Toast.makeText(context, r.second, android.widget.Toast.LENGTH_SHORT).show()
                                                if (r.first) {
                                                    castActive = device.name
                                                    showCast = false
                                                    PlayerHolder.pause()
                                                }
                                            }
                                        }
                                        .padding(vertical = 13.dp),
                                ) {
                                    BasicText(device.name, style = AppText.normal(13.5f).copy(color = AppColors.primary))
                                }
                            }
                        }
                    }
                }
            }
        }

        // 三点菜单（与详情页同一套功能）
        if (showMore) {
            val shareUrl = if (item.bvid.isBlank()) "" else "https://www.bilibili.com/video/${item.bvid}"
            Popup(
                alignment = Alignment.TopEnd,
                onDismissRequest = { showMore = false },
                properties = PopupProperties(focusable = true, excludeFromSystemGesture = true),
            ) {
                Column(
                    Modifier
                        .width(212.dp)
                        .heightIn(max = 560.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xF2171719))
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 6.dp),
                ) {
                    PortraitMoreRow("弹幕", if (Settings.danmakuEnabled) "开" else "关") {
                        Settings.danmakuEnabled = !Settings.danmakuEnabled
                        runCatching { Settings.persistAll() }
                    }
                    PortraitMoreRow("倍速", speedLabel(speed)) {
                        showMore = false
                        showSpeed = true
                    }
                    if (curQ != null) PortraitMoreRow("清晰度", qualityShort(curQ.label)) {
                        showMore = false
                        showQuality = true
                    }
                    PortraitMoreRow("投屏", castActive ?: "搜索电视") {
                        showMore = false
                        showCast = true
                    }
                    PortraitMoreRow("弹幕设置", "透明度 / 字号 / 屏蔽") {
                        showDanmakuSettings = !showDanmakuSettings
                    }
                    if (showDanmakuSettings) {
                        PortraitDanmakuPanel(
                            onAlpha = { Settings.danmakuAlpha = it; runCatching { Settings.persistAll() } },
                            onScale = { Settings.danmakuScale = it; runCatching { Settings.persistAll() } },
                            onArea = { Settings.danmakuArea = it; runCatching { Settings.persistAll() } },
                            onShieldScroll = { Settings.danmakuShieldScroll = it; runCatching { Settings.persistAll() } },
                            onShieldTop = { Settings.danmakuShieldTop = it; runCatching { Settings.persistAll() } },
                            onShieldBottom = { Settings.danmakuShieldBottom = it; runCatching { Settings.persistAll() } },
                        )
                    }
                    PortraitMoreRow("后台听", if (Settings.backgroundPlay) "开" else "关") {
                        Settings.backgroundPlay = !Settings.backgroundPlay
                        runCatching { Settings.persistAll() }
                        android.widget.Toast.makeText(
                            context,
                            if (Settings.backgroundPlay) "离开应用后继续播" else "离开应用就暂停",
                            android.widget.Toast.LENGTH_SHORT,
                        ).show()
                    }
                    PortraitMoreRow("定时关闭", com.lihuan.bili.data.SleepTimer.summary()) {
                        showSleepPick = !showSleepPick
                    }
                    if (showSleepPick) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(15, 30, 60).forEach { m ->
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(Color(0x1FFFFFFF))
                                        .clickable {
                                            com.lihuan.bili.data.SleepTimer.set(m)
                                            showSleepPick = false
                                            hud = "${m} 分钟后暂停"
                                        }
                                        .padding(vertical = 7.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    BasicText("$m 分钟", style = AppText.normal(12f).copy(color = Color.White))
                                }
                            }
                            Box(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(Color(0x1FFFFFFF))
                                    .clickable {
                                        com.lihuan.bili.data.SleepTimer.cancel()
                                        showSleepPick = false
                                        hud = "已取消定时"
                                    }
                                    .padding(vertical = 7.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                BasicText("取消", style = AppText.normal(12f).copy(color = Color.White))
                            }
                        }
                    }
                    PortraitMoreRow("双击快进十秒", if (Settings.gestureDoubleSeek) "开" else "关") {
                        Settings.gestureDoubleSeek = !Settings.gestureDoubleSeek
                        runCatching { Settings.persistAll() }
                    }
                    PortraitMoreRow("播完自动连播", if (Settings.autoPlayNext) "开" else "关") {
                        Settings.autoPlayNext = !Settings.autoPlayNext
                        runCatching { Settings.persistAll() }
                    }
                    // 循环播放：标题一行，下面三个选项平分整宽，和详情页共用同一份设置
                    Column(
                        Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
                    ) {
                        BasicText("循环播放", style = AppText.normal(13.5f).copy(color = Color.White))
                        Spacer(Modifier.height(8.dp))
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(0 to "单集循环", 1 to "列表循环", 2 to "不循环").forEach { pair ->
                                val on = Settings.loopMode == pair.first
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .height(32.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (on) AppColors.accent.copy(alpha = 0.22f) else Color(0x14FFFFFF))
                                        .clickable {
                                            Settings.loopMode = pair.first
                                            runCatching { Settings.persistAll() }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    BasicText(
                                        pair.second,
                                        style = AppText.normal(12.5f).copy(
                                            color = if (on) AppColors.accent else Color(0x99FFFFFF),
                                        ),
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 2.dp)
                            .height(0.5.dp)
                            .background(Color(0x1FFFFFFF)),
                    )
                    PortraitMoreRow("复制链接", "") {
                        if (shareUrl.isNotBlank()) {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("Cheers", shareUrl))
                            android.widget.Toast.makeText(context, "链接已复制", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    }
                    PortraitMoreRow("浏览器打开", "") {
                        if (shareUrl.isNotBlank()) runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(shareUrl)))
                        }
                    }
                    PortraitMoreRow("分享", "") {
                        if (shareUrl.isNotBlank()) runCatching {
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, item.title)
                                putExtra(
                                    Intent.EXTRA_TEXT,
                                    com.lihuan.bili.ui.video.ShareCard
                                        .caption(item.bvid, item.title, item.upName),
                                )
                            }
                            context.startActivity(Intent.createChooser(send, "分享到"))
                        }
                    }
                    PortraitMoreRow(
                        "下载",
                        if (DownloadStore.isCached(item.bvid, cid)) "已缓存" else "",
                    ) {
                        if (cid > 0L && qualityQn > 0) {
                            val detail = com.lihuan.bili.data.VideoDetail(
                                aid = aid,
                                bvid = item.bvid,
                                cid = cid,
                                title = item.title,
                                cover = item.cover,
                                upMid = item.upMid,
                                upName = item.upName,
                            )
                            startLocalDownload(detail, cid, qualityQn)
                        }
                    }
                }
            }
        }
        // 发弹幕
        if (showSend) {
            var text by remember(item.bvid) { mutableStateOf("") }
            var sending by remember(item.bvid) { mutableStateOf(false) }
            Dialog(onDismissRequest = { if (!sending) showSend = false }) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color(0xF21C1C1E))
                        .padding(16.dp),
                ) {
                    BasicText(
                        "发弹幕",
                        style = AppText.title(14f)
                            .copy(color = Color.White, fontWeight = AppText.weight(FontWeight.SemiBold)),
                    )
                    Spacer(Modifier.height(8.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0x33FFFFFF))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        BasicTextField(
                            value = text,
                            onValueChange = { if (it.length <= 100) text = it },
                            modifier = Modifier.fillMaxWidth(),
                            textStyle = AppText.normal(13f).copy(color = Color.White),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(Color.White),
                            singleLine = true,
                        )
                        if (text.isEmpty()) {
                            BasicText(
                                "发个友善的弹幕见证当下",
                                style = AppText.normal(13f).copy(color = Color(0x66FFFFFF)),
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BasicText(
                            "将出现在 " + timeText(posMs),
                            style = AppText.numbers(11f).copy(color = Color(0x66FFFFFF)),
                        )
                        Spacer(Modifier.weight(1f))
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (sending) Color(0x33FFFFFF) else AppColors.accent)
                                .clickable(enabled = !sending && text.isNotBlank()) {
                                    sending = true
                                    val msg = text.trim()
                                    scope.launch {
                                        val result = runCatching {
                                            BiliApi.sendDanmaku(
                                                aid = aid.takeIf { it > 0L } ?: item.aid,
                                                bvid = item.bvid,
                                                progressMs = posMs,
                                                msg = msg,
                                            )
                                        }.getOrDefault(false to "网络异常")
                                        sending = false
                                        android.widget.Toast.makeText(
                                            context, result.second, android.widget.Toast.LENGTH_SHORT
                                        ).show()
                                        if (result.first) {
                                            danmakuItems = danmakuItems +
                                                DanmakuItem(posMs, 1, 0xFFFFFF, msg)
                                            showSend = false
                                        }
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 7.dp),
                        ) {
                            BasicText("发送", style = AppText.normal(12f).copy(color = Color.White))
                        }
                    }
                }
            }
        }

        // 倍速选择：1 / 1.5 / 2 / 2.5 / 3
        if (showSpeed && !clean) {
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (fullscreen) 56.dp else 138.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SPEEDS.forEach { v ->
                    val selected = kotlin.math.abs(speed - v) < 0.01f
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(
                                if (selected) AppColors.accent else Color(0x40000000)
                            )
                            .clickable {
                                Haptics.tap()
                                speed = v
                                runCatching { exo.setPlaybackSpeed(v) }
                                // 全局生效：详情页和别的竖屏视频都跟着改
                                com.lihuan.bili.data.Settings.playSpeed = v
                                com.lihuan.bili.data.Prefs.put("play_speed", v.toString())
                                showSpeed = false
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        BasicText(
                            speedLabel(v),
                            style = AppText.numbers(12f).copy(
                                color = if (selected) Color.White else Color(0xE6FFFFFF)
                            ),
                        )
                    }
                }
            }
        }

        // 长按倍速中的小胶囊：放到画面上方贴着顶栏那条，不压在画面中间挡人脸
        if (boosting) {
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 58.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color(0x66000000))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                BasicText(
                    "3× 倍速播放中",
                    style = AppText.normal(12f).copy(color = Color.White),
                )
            }
        }

        // 双击只负责播放/暂停，画面正中不再闪播放/暂停大图标，也不弹「播放/暂停」文字

        hud?.let { text ->
            Box(
                Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xCC000000))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            ) {
                BasicText(text, style = AppText.numbers(12f).copy(color = Color.White))
            }
        }
    }
}

@Composable
private fun PortraitBottomIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    Box(
        Modifier.size(34.dp).clip(CircleShape).clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        AppIcon(icon, Color.White, 20.dp)
    }
}

@Composable
private fun PortraitAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color = Color.White,
    /** 三连金币飞入：点一次这个数 +1，就有几颗小图标从下抛进按钮（22.72） */
    pulse: Int = 0,
    flyTint: Color = Color(0xFFFF6699),
    onClick: () -> Unit,
) {
    // 官方竖屏那种「饱和」的写法：白色实心图标直接压在画面上，下面跟一行数字，
    // 没有半透明圆底、没有描边，图标本身够大够白，画面再亮也看得清。
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(46.dp),
    ) {
        // 外层不裁剪：飞进来的小图标要从按钮下方抛上来，裁成圆就看不见了
        Box(Modifier.width(46.dp).height(42.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .clickable { onClick() },
                contentAlignment = Alignment.Center,
            ) {
                AppIcon(icon, tint, 30.dp)
            }
            CoinFly(
                pulse = pulse,
                icon = icon,
                tint = flyTint,
                anchor = 46.dp,
                size = 15.dp,
                drop = 26.dp,
                spread = 20.dp,
            )
        }
        BasicText(
            label,
            style = AppText.numbers(12f).copy(
                color = Color(0xFFF7F7F7),
                shadow = androidx.compose.ui.graphics.Shadow(
                    color = Color(0x99000000),
                    offset = androidx.compose.ui.geometry.Offset(0f, 1f),
                    blurRadius = 4f,
                ),
            ),
            maxLines = 1,
        )
    }
}

/** 独立的评论页：整页只有评论列表，不叠在视频上，也不和 pager 共用 composition */
@Composable
fun PortraitCommentsPage(
    aid: Long,
    title: String,
    onBack: () -> Unit,
) {
    BackHandler { onBack() }
    // 夜间 + 平铺评论：整块铺成跟卡片一样的灰（和横屏评论区一致）
    val flatNight = !com.lihuan.bili.data.Settings.commentCard && AppColors.isDark
    Column(Modifier.fillMaxSize().background(if (flatNight) AppColors.card else AppColors.page)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(36.dp).clip(CircleShape).clickable { onBack() },
                contentAlignment = Alignment.Center,
            ) {
                AppIcon(Icons.Rounded.KeyboardArrowLeft, AppColors.primary, 24.dp)
            }
            Spacer(Modifier.width(4.dp))
            BasicText(
                title.ifBlank { "评论" },
                style = AppText.title(13f).copy(color = AppColors.primary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        PortraitComments(aid = aid, modifier = Modifier.fillMaxWidth().weight(1f), onClose = onBack)
    }
}

/* ------------------------------ 评论区 ------------------------------ */

/** 评论首屏的内存缓存：进视频就先取好，点开评论区直接出内容，不用等接口 */
object PortraitCommentCache {
    private val map = LinkedHashMap<Long, BiliApi.ReplyPage>()

    fun get(aid: Long): BiliApi.ReplyPage? = map[aid]

    fun put(aid: Long, page: BiliApi.ReplyPage) {
        if (aid <= 0L || page.items.isEmpty()) return
        map[aid] = page
        while (map.size > 8) {
            val first = map.keys.firstOrNull() ?: break
            map.remove(first)
        }
    }
}


@Composable
private fun PortraitComments(
    aid: Long,
    totalCount: Long = 0L,
    /** ★ 24.68：视频作者 mid，给 UP 主自己的评论打红标 */
    upMid: Long = 0L,
    modifier: Modifier = Modifier,
    onClose: () -> Unit,
) {
    val cachedFirst = remember(aid) { PortraitCommentCache.get(aid) }
    var list by remember(aid) { mutableStateOf<List<Reply>>(cachedFirst?.items ?: emptyList()) }
    var loading by remember(aid) { mutableStateOf(cachedFirst == null) }
    var loadingMore by remember(aid) { mutableStateOf(false) }
    var end by remember(aid) { mutableStateOf(cachedFirst?.end ?: false) }
    var nextPage by remember(aid) { mutableIntStateOf(cachedFirst?.next ?: 0) }
    // 评论区默认排序跟设置走（0 按时间 / 1 按热度）：每次进竖屏评论都从设置那一档开始
    var sort by remember(aid) {
        mutableIntStateOf(if (com.lihuan.bili.data.Settings.cmtSortDefault == 1) 1 else 0)
    }
    var error by remember(aid) { mutableStateOf<String?>(null) }
    var composer by remember { mutableStateOf<Pair<Long, String>?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()

    fun loadFirst(bySort: Int) {
        if (aid <= 0L) {
            error = "拿不到这条视频的评论区"
            return
        }
        scope.launch {
            loading = true
            var page = runCatching {
                if (bySort == 1) BiliApi.hotReplies(aid, 2) else BiliApi.replies(aid, 0)
            }.getOrNull()
            // 偶发网络抖动/接口空返回：停一会儿再试一次，避免首屏直接落「还没有评论」
            if (page == null || (page.items.isEmpty() && bySort == 1)) {
                delay(600)
                page = runCatching {
                    if (bySort == 1) BiliApi.hotReplies(aid, 2) else BiliApi.replies(aid, 0)
                }.getOrNull()
            }
            loading = false
            if (page == null) {
                error = "评论加载失败，点这里重试"
            } else {
                error = null
                list = page.items
                nextPage = page.next
                end = page.end || page.items.isEmpty()
                if (bySort == 1) PortraitCommentCache.put(aid, page)
            }
        }
    }

    fun loadMore() {
        if (loadingMore || end || nextPage <= 0 || sort != 0) return
        scope.launch {
            loadingMore = true
            val page = runCatching { BiliApi.replies(aid, 0, nextPage) }.getOrNull()
            loadingMore = false
            if (page != null) {
                list = list + page.items.filter { r -> list.none { it.rpid == r.rpid } }
                nextPage = page.next
                end = page.end || page.items.isEmpty()
            }
        }
    }

    LaunchedEffect(aid, sort) {
        val cached = PortraitCommentCache.get(aid)
        if (sort == 1 && cached != null && cached.items.isNotEmpty()) {
            // 缓存里已经有首屏：先立刻铺出来，后台再静默刷一遍最新的
            list = cached.items
            nextPage = cached.next
            end = cached.end
            loading = false
            error = null
            val fresh = runCatching { BiliApi.hotReplies(aid, 2) }.getOrNull()
            if (fresh != null && fresh.items.isNotEmpty()) {
                list = fresh.items
                nextPage = fresh.next
                end = fresh.end
                PortraitCommentCache.put(aid, fresh)
            }
        } else {
            loadFirst(sort)
        }
    }

    // 滑到底自动续一页（只有「按时间」能翻页）
    LaunchedEffect(listState, list.size, end) {
        if (end) return@LaunchedEffect
        val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
        if (last >= list.size - 3) loadMore()
    }

    // 夜间 + 平铺评论：整块铺成跟卡片一样的灰
    val sheetFlatNight = !com.lihuan.bili.data.Settings.commentCard && AppColors.isDark
    Column(modifier.background(if (sheetFlatNight) AppColors.card else AppColors.page)) {
        // 顶部拖动条（和官方一样一根小横线）
        Box(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .width(34.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xFFD9D9D9)),
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                "评论 " + (if (totalCount > 0L) fmt(totalCount) else list.size),
                style = AppText.title(16f).copy(color = AppColors.primary, fontWeight = AppText.weight(FontWeight.SemiBold)),
            )
            Spacer(Modifier.weight(1f))
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable { sort = if (sort == 1) 0 else 1 }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                BasicText(
                    if (sort == 1) "按热度" else "按时间",
                    style = AppText.normal(11.5f).copy(color = AppColors.secondary),
                )
            }
            Box(Modifier.size(30.dp).clickable { onClose() }, contentAlignment = Alignment.Center) {
                AppIcon(Icons.Rounded.KeyboardArrowLeft, AppColors.secondary, 20.dp)
            }
        }
        Box(Modifier.fillMaxWidth().height(0.6.dp).background(AppColors.card))

        Box(Modifier.weight(1f)) {
            when {
                loading && list.isEmpty() -> Box(Modifier.fillMaxWidth().padding(24.dp)) {
                    BasicText("评论加载中…", style = AppText.normal(12f).copy(color = AppColors.secondary))
                }
                error != null && list.isEmpty() -> Box(
                    Modifier.fillMaxWidth().clickable { loadFirst(sort) }.padding(24.dp),
                ) {
                    BasicText(error.orEmpty(), style = AppText.normal(12f).copy(color = AppColors.secondary))
                }
                list.isEmpty() -> Box(Modifier.fillMaxWidth().padding(24.dp)) {
                    BasicText("还没有评论，来抢沙发", style = AppText.normal(12f).copy(color = AppColors.secondary))
                }
                else -> androidx.compose.foundation.lazy.LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(bottom = 8.dp),
                ) {
                    items(list.size) { i ->
                        PortraitCommentRow(
                            aid = aid,
                            reply = list[i],
                            upMid = upMid,
                            onReply = { name -> composer = list[i].rpid to ("回复 @" + name) },
                        )
                    }
                    if (loadingMore) {
                        item {
                            Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                                BasicText(
                                    "加载中…",
                                    style = AppText.normal(11f).copy(color = AppColors.secondary),
                                )
                            }
                        }
                    }
                }
            }
        }

        // 底部输入条
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .weight(1f)
                    .height(38.dp)
                    .clip(RoundedCornerShape(50))
                    .background(if (sheetFlatNight) AppColors.page else AppColors.card)
                    .clickable {
                        if (!Session.isLogin) {
                            android.widget.Toast.makeText(
                                context, "请先登录", android.widget.Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            composer = 0L to "发一条友善的评论"
                        }
                    }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                BasicText(
                    "发一条友善的评论",
                    style = AppText.normal(12f).copy(color = AppColors.secondary),
                )
            }
            Spacer(Modifier.width(10.dp))
            Box(
                Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(if (sheetFlatNight) AppColors.page else AppColors.card)
                    .clickable {
                        if (!Session.isLogin) {
                            android.widget.Toast.makeText(
                                context, "请先登录", android.widget.Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            composer = 0L to "发一条友善的评论"
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                AppIcon(Icons.Rounded.Mood, AppColors.secondary, 20.dp)
            }
        }
    }

    val c = composer
    if (c != null) {
        ReplyComposer(
            aid = aid,
            root = c.first,
            parent = c.first,
            hint = c.second,
            onDismiss = { composer = null },
            onSent = { text, pics ->
                scope.launch {
                    val result = runCatching { BiliApi.postReply(aid, text, c.first, c.first, pics) }
                        .getOrDefault(false to "发送失败")
                    android.widget.Toast.makeText(
                        context, result.second, android.widget.Toast.LENGTH_SHORT
                    ).show()
                    if (result.first) {
                        composer = null
                        loadFirst(sort)
                    }
                }
            },
        )
    }
}

@Composable
private fun PortraitCommentRow(
    aid: Long,
    reply: Reply,
    upMid: Long = 0L,
    onReply: (String) -> Unit,
) {
    // 竖屏评论区直接复用横屏那套卡片（CouiGroup 白卡 + 回复楼层块 + 点赞/回复），
    // 两边样式完全一致，不再是裸铺的平铺行
    CommentRow(
        aid = aid,
        reply = reply,
        upMid = upMid,
        onReply = { _, _, name -> onReply(name) },
        onChanged = {},
    )
}

/** 全屏里点一下屏幕：控制条亮的时候把系统状态栏也放出来（能看时间/电量），收起时一起收。
 *  露出状态栏时底色一律压黑，不然浅色主题下会在顶上冒出一条白。 */
private fun applySystemBars(context: android.content.Context, visible: Boolean) {
    var ctx: android.content.Context? = context
    while (ctx is android.content.ContextWrapper && ctx !is android.app.Activity) {
        ctx = ctx.baseContext
    }
    val act = ctx as? android.app.Activity ?: return
    val window = act.window
    val bars = WindowCompat.getInsetsController(window, window.decorView)
    runCatching {
        bars.isAppearanceLightStatusBars = false
        bars.isAppearanceLightNavigationBars = false
        @Suppress("DEPRECATION")
        if (visible) {
            window.statusBarColor = 0xFF000000.toInt()
            window.navigationBarColor = 0xFF000000.toInt()
            bars.show(WindowInsetsCompat.Type.statusBars())
        } else {
            bars.hide(WindowInsetsCompat.Type.systemBars())
        }
    }
}

/** 评论时间：今年的显示「月日」，跨年的带上年份 */
private fun commentTime(seconds: Long): String {
    if (seconds <= 0L) return ""
    val cal = java.util.Calendar.getInstance().apply { timeInMillis = seconds * 1000L }
    val now = java.util.Calendar.getInstance()
    val md = (cal.get(java.util.Calendar.MONTH) + 1).toString() + "月" +
        cal.get(java.util.Calendar.DAY_OF_MONTH) + "日"
    return if (cal.get(java.util.Calendar.YEAR) == now.get(java.util.Calendar.YEAR)) md
    else cal.get(java.util.Calendar.YEAR).toString() + "年" + md
}

private fun qualityShort(label: String): String {
    val up = label.uppercase()
    return when {
        "8K" in up -> "8K"
        "杜比" in label -> "杜比"
        "HDR" in up -> "HDR"
        "4K" in up -> "4K"
        "1080P+" in up -> "1080P+"
        "60" in up && "1080" in up -> "1080P60"
        "1080" in up -> "1080P"
        "720" in up -> "720P"
        "480" in up -> "480P"
        "360" in up -> "360P"
        else -> label.take(7)
    }
}

@Composable
private fun PortraitChip(text: String, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(Color(0x33FFFFFF))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 4.dp),
    ) {
        BasicText(text, style = AppText.numbers(11f).copy(color = Color.White))
    }
}

@Composable
private fun PortraitMoreRow(label: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(label, style = AppText.title(14f).copy(color = Color.White))
        BasicText(value, style = AppText.numbers(12f).copy(color = Color(0x99FFFFFF)))
    }
}

@Composable
private fun PortraitProgressBar(
    position: Long,
    duration: Long,
    modifier: Modifier = Modifier,
    onSeek: (Long) -> Unit,
) {
    val fraction = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    var barWidth by remember { mutableIntStateOf(1) }
    Box(
        modifier
            .height(24.dp)
            .onSizeChanged { barWidth = it.width.coerceAtLeast(1) }
            .pointerInput(duration) {
                detectTapGestures { offset ->
                    if (barWidth > 0 && duration > 0) onSeek((offset.x / barWidth * duration).toLong())
                }
            }
            .pointerInput(duration) {
                detectDragGestures(
                    onDragStart = { offset ->
                        if (duration > 0) onSeek((offset.x / barWidth * duration).toLong())
                    },
                    onDrag = { change, amount ->
                        change.consume()
                        if (duration > 0) {
                            onSeek((position + (amount.x / barWidth) * duration).toLong())
                        }
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(50))
                .background(Color(0x4DFFFFFF)),
        )
        Box(
            Modifier
                .fillMaxWidth(fraction)
                .height(3.dp)
                .align(Alignment.CenterStart)
                .clip(RoundedCornerShape(50))
                .background(Color(0xFF3EA6FF)),
        )
    }
}

@Composable
private fun PortraitDanmakuPanel(
    onAlpha: (Int) -> Unit,
    onScale: (Int) -> Unit,
    onArea: (Int) -> Unit,
    onShieldScroll: (Boolean) -> Unit,
    onShieldTop: (Boolean) -> Unit,
    onShieldBottom: (Boolean) -> Unit,
) {
    val alphas = listOf(40, 60, 85, 100)
    val scales = listOf(80, 100, 130)
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp)) {
        BasicText("透明度", style = AppText.normal(11f).copy(color = Color(0x8AFFFFFF)))
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            alphas.forEach { a ->
                PortraitMiniChip(if (a == 40) "淡" else "$a%", Settings.danmakuAlpha == a) { onAlpha(a) }
            }
        }
        Spacer(Modifier.height(7.dp))
        BasicText("字号", style = AppText.normal(11f).copy(color = Color(0x8AFFFFFF)))
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            scales.forEachIndexed { i, s ->
                PortraitMiniChip(listOf("小", "中", "大")[i], Settings.danmakuScale == s) { onScale(s) }
            }
        }
        Spacer(Modifier.height(7.dp))
        BasicText("显示区域", style = AppText.normal(11f).copy(color = Color(0x8AFFFFFF)))
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("全屏", "1/2", "1/3", "1/4").forEachIndexed { i, label ->
                PortraitMiniChip(label, Settings.danmakuArea == i) { onArea(i) }
            }
        }
        Spacer(Modifier.height(7.dp))
        BasicText("屏蔽区域", style = AppText.normal(11f).copy(color = Color(0x8AFFFFFF)))
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PortraitMiniChip("滚动", Settings.danmakuShieldScroll) { onShieldScroll(!Settings.danmakuShieldScroll) }
            PortraitMiniChip("顶部", Settings.danmakuShieldTop) { onShieldTop(!Settings.danmakuShieldTop) }
            PortraitMiniChip("底部", Settings.danmakuShieldBottom) { onShieldBottom(!Settings.danmakuShieldBottom) }
        }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun PortraitMiniChip(label: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (on) Color(0x4DFB7299) else Color(0x1FFFFFFF))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            label,
            style = AppText.normal(12f).copy(color = if (on) Color(0xFFFB7299) else Color(0xDEFFFFFF)),
        )
    }
}

/* --------------------------- UP 主面板 --------------------------- */

/**
 * 竖屏左滑出来的 UP 面板（照官方做的）：上半屏继续放视频，下半屏是 UP 资料 + 投稿网格。
 * 点网格里的视频就进「只看 TA」模式，右滑或返回退回推荐流。
 */
@Composable
private fun PortraitUpSheet(
    mid: Long,
    name: String,
    info: com.lihuan.bili.data.UserCardInfo?,
    videos: List<PortraitItem>,
    loading: Boolean,
    following: Boolean?,
    onFollow: () -> Unit,
    onOpenSpace: () -> Unit,
    onPlay: (PortraitItem) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shownName = info?.name.orEmpty().ifBlank { name }
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
            .background(AppColors.page),
    ) {
        // 拖拽把手，点一下也能收起来
        Box(
            Modifier
                .fillMaxWidth()
                .height(24.dp)
                .clickable { onClose() },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(38.dp, 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(AppColors.divider),
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 14.dp, top = 2.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FeedImage(info?.face.orEmpty(), Modifier.size(44.dp), CircleShape, showShimmer = false)
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText(
                        shownName.ifBlank { "UP 主" },
                        style = AppText.title(15f).copy(color = AppColors.primary, fontWeight = AppText.weight(FontWeight.SemiBold)),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(8.dp))
                    val isFollowing = following == true
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (isFollowing) AppColors.card else AppColors.accent)
                            .border(
                                if (isFollowing) 0.5.dp else 0.dp,
                                if (isFollowing) AppColors.divider else Color.Transparent,
                                RoundedCornerShape(50),
                            )
                            .clickable { onFollow() }
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                    ) {
                        BasicText(
                            if (isFollowing) "已关注" else "关注",
                            style = AppText.normal(11.5f, FontWeight.Medium)
                                .copy(color = if (isFollowing) AppColors.secondary else Color.White),
                        )
                    }
                }
                Spacer(Modifier.height(3.dp))
                BasicText(
                    buildString {
                        if (info != null && info.fans > 0) append(fmt(info.fans)).append("粉丝")
                        if (info != null && info.archives > 0) {
                            if (isNotEmpty()) append("  ")
                            append(info.archives).append("投稿")
                        }
                        if (isEmpty()) append("TA 的主页")
                    },
                    style = AppText.numbers(11f).copy(color = AppColors.secondary),
                    maxLines = 1,
                )
            }
            Spacer(Modifier.width(6.dp))
            Row(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable { onOpenSpace() }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    "进入空间",
                    style = AppText.normal(11.5f).copy(color = AppColors.secondary),
                )
                AppIcon(
                    androidx.compose.material.icons.Icons.Rounded.KeyboardArrowLeft,
                    AppColors.secondary,
                    14.dp,
                    modifier = Modifier.rotate(180f),
                )
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .height(0.5.dp)
                .background(AppColors.divider),
        )
        when {
            loading && videos.isEmpty() -> Box(
                Modifier.fillMaxWidth().padding(top = 40.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicText("正在加载 TA 的投稿…", style = AppText.normal(12f).copy(color = AppColors.secondary))
            }

            videos.isEmpty() -> Box(
                Modifier.fillMaxWidth().padding(top = 40.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicText("TA 还没有投稿", style = AppText.normal(12f).copy(color = AppColors.secondary))
            }

            else -> LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(videos.size, key = { videos[it].bvid }) { index ->
                    val video = videos[index]
                    Column(Modifier.clickable { onPlay(video) }) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(8.dp)),
                        ) {
                            FeedImage(
                                video.cover,
                                Modifier.fillMaxSize(),
                                RoundedCornerShape(8.dp),
                                showShimmer = false,
                            )
                            BasicText(
                                fmt(video.views),
                                style = AppText.numbers(10f).copy(color = Color.White),
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(start = 5.dp, bottom = 4.dp),
                            )
                            if (video.durationSec > 0) {
                                BasicText(
                                    "%02d:%02d".format(video.durationSec / 60, video.durationSec % 60),
                                    style = AppText.numbers(10f).copy(color = Color.White),
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(end = 5.dp, bottom = 4.dp),
                                )
                            }
                        }
                        Spacer(Modifier.height(5.dp))
                        BasicText(
                            video.title,
                            style = AppText.normal(12f).copy(color = AppColors.primary, lineHeight = 16.sp),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}





