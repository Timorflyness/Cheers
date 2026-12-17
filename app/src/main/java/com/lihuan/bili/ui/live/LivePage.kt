package com.lihuan.bili.ui.live

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import com.lihuan.bili.data.BiliApi
import com.lihuan.bili.data.DanmakuItem
import com.lihuan.bili.data.Emotes
import com.lihuan.bili.data.LiveAnchor
import com.lihuan.bili.data.LiveChat
import com.lihuan.bili.data.LiveSource
import com.lihuan.bili.data.Prefs
import com.lihuan.bili.data.Session
import com.lihuan.bili.data.Settings
import com.lihuan.bili.player.PlayerHolder
import com.lihuan.bili.ui.CloseDuration
import com.lihuan.bili.ui.CloseEasing
import com.lihuan.bili.ui.NavGeo
import com.lihuan.bili.ui.OpenDuration
import com.lihuan.bili.ui.OpenEasing
import com.lihuan.bili.ui.components.AppIcon
import com.lihuan.bili.ui.components.CoverCache
import com.lihuan.bili.ui.components.FeedImage
import com.lihuan.bili.ui.components.HintBox
import com.lihuan.bili.ui.components.LoadingRow
import com.lihuan.bili.ui.components.formatCount
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import com.lihuan.bili.ui.video.DanmakuLayer
import kotlin.math.min
import kotlinx.coroutines.delay

private fun Context.activityOf(): Activity? {
    var ctx = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

@Composable
fun LivePage(roomId: Long, onBack: () -> Unit) {
    val context = LocalContext.current
    val activity = remember(context) { context.activityOf() }
    val configuration = LocalConfiguration.current
    val landscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    var source by remember { mutableStateOf<LiveSource?>(null) }
    var loading by remember { mutableStateOf(true) }
    var playing by remember { mutableStateOf(false) }
    var videoReady by remember { mutableStateOf(false) }
    // 真正出画（首帧渲染）的标记：videoReady 1.2 秒后会无条件放行，不能拿它判断流是否活着
    var realFrame by remember { mutableStateOf(false) }
    val playerViewRef = remember { mutableStateOf<androidx.media3.ui.PlayerView?>(null) }
    var visible by remember { mutableStateOf(true) }
    var chats by remember(roomId) {
        mutableStateOf<List<LiveChat>>(LiveChatMemo.get(roomId))
    }
    var tick by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    var bullets by remember { mutableStateOf<List<DanmakuItem>>(emptyList()) }
    var clock by remember { mutableLongStateOf(0L) }
    // wantQn = 用户自己选的清晰度（0 表示让服务端按默认给）；actualQn = 服务端实际给的那档。
    // 以前合成一个 qn，首次把 currentQn 写回 qn 会让拉流 effect 重跑一遍，
    // 等于进直播间先多等一个来回、播放器还重建一次，看着就是「进去有点慢」
    var wantQn by remember { mutableIntStateOf(0) }
    var actualQn by remember { mutableIntStateOf(0) }
    var danmakuOn by remember { mutableStateOf(Settings.danmakuEnabled) }
    var showQuality by remember { mutableStateOf(false) }
    // 弹幕点人：点一下留言里的昵称，弹一张这个小卡片（不离开直播间，直播不断）
    var peekChat by remember { mutableStateOf<LiveChat?>(null) }
    // 竖屏直播（画面比例 < 0.95 的竖视频）：全屏走「竖屏沉浸」而不是硬转横屏
    var vAspect by remember { mutableFloatStateOf(16f / 9f) }
    var immersive by remember { mutableStateOf(false) }
    // 主播信息：昵称、头像、关注。getRoomPlayInfo 对不少房间不给 anchor_info，
    // 之前顶部只有「直播」两个字，用户也关注不了，这里单独拉一份
    var anchor by remember { mutableStateOf<LiveAnchor?>(null) }
    var followed by remember { mutableStateOf<Boolean?>(null) }
    var followBusy by remember { mutableStateOf(false) }
    // 直播间人数：live 是弹幕服务器推的真实在线数（官方「正在观看」那个），
    // seen 是接口给的累计「看过」数，推送还没到之前先用它顶上
    var online by remember { mutableLongStateOf(0L) }
    var watchedCount by remember { mutableLongStateOf(0L) }
    // 弹幕通道收到的总包数：0 说明还没连上，空态就别急着说「没人说话」
    var dmPackets by remember { mutableIntStateOf(0) }

    val scope = rememberCoroutineScope()
    val geo = remember { if (NavGeo.valid && NavGeo.rect.width > 0f) NavGeo.rect else null }
    // 进场和视频页走完全同一套：整页从列表卡片的 rect 长到全屏（220ms、OpenEasing），
    // 期间只挂封面、不挂播放器画面，长完了再把 TextureView 挂上去
    val progressAnim = remember { Animatable(if (geo != null) 0f else 1f) }
    var closing by remember { mutableStateOf(false) }
    // 开了右下角小球：退出时把这一路直播交给球继续播，不走 pauseAndStop
    var handToBall by remember { mutableStateOf(false) }
    // FLV 起不来（或两秒多还没出画面）就切回 HLS，宁可慢一点也不黑屏
    var triedHls by remember { mutableStateOf(false) }
    var entered by remember { mutableStateOf(geo == null) }
    // 退场时缩进小球的"那一帧画面"：从 TextureView 直接拷一张静态图出来。
    // 视频页退场缩的本来就是一张静态封面，直播没有列表封面可借，就只能自己抓一帧；
    // 抓不到再退回封面图，还不行就保持画面不动（宁可不缩，也不能黑）
    var lastFrame by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    val coverFade = remember { Animatable(if (geo == null) 0f else 1f) }

    val leave: () -> Unit = {
        if (Settings.miniBall) {
            // 圆球里要保持当前状态：暂停着退出就继续保持暂停
            handToBall = true
            if (PlayerHolder.wantsPlay) PlayerHolder.resume()
        } else {
            PlayerHolder.pause()
        }
        // 抓帧必须在关掉画面之前：TextureView 一旦被移除，再取就是空的
        val tv = playerViewRef.value?.videoSurfaceView as? android.view.TextureView
        if (lastFrame == null) {
            lastFrame = runCatching { tv?.bitmap?.asImageBitmap() }.getOrNull()
        }
        // 没有列表卡片（从小球点回来、从通知进来）也必须走收缩动画，不能直接切页面
        closing = true
    }

    // 横屏全屏下按返回：先退出全屏回到竖屏直播间，而不是直接退回直播分区
    val exitFullscreen: () -> Boolean = {
        if (immersive) {
            immersive = false
            true
        } else if (landscape) {
            runCatching {
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
            true
        } else false
    }
    BackHandler {
        if (!exitFullscreen()) leave()
    }

    // 系统栏：竖屏留着状态栏（白图标压在黑色留边上），横屏全屏才一起收掉。
    // 以前直播页完全不管系统栏，上一页留下的隐藏状态会带过来，竖屏就看不到状态栏
    DisposableEffect(activity, landscape, immersive) {
        val window = activity?.window
        val controller = window?.let {
            androidx.core.view.WindowCompat.getInsetsController(it, it.decorView)
        }
        if (controller != null) {
            controller.systemBarsBehavior =
                androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            // 系统栏底色一律压黑：竖屏露出状态栏、横屏全屏的时候都不要冒出一条白
            runCatching {
                @Suppress("DEPRECATION")
                window?.statusBarColor = 0xFF000000.toInt()
                @Suppress("DEPRECATION")
                window?.navigationBarColor = 0xFF000000.toInt()
            }
            controller.isAppearanceLightStatusBars = false
            controller.isAppearanceLightNavigationBars = false
            if (landscape || immersive) {
                controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(androidx.core.view.WindowInsetsCompat.Type.statusBars())
                controller.hide(androidx.core.view.WindowInsetsCompat.Type.navigationBars())
            }
        }
        onDispose {
            controller?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
    }

    // 点一下画面只是切控制条显隐，但外层主题每次重组都会把状态栏图标刷回深色，
    // 看上去就是"点一下颜色变了"。这里跟着 visible 重新钉一遍：黑底 + 白图标，全程一个色。
    LaunchedEffect(visible, landscape, immersive) {
        val win = activity?.window ?: return@LaunchedEffect
        runCatching {
            @Suppress("DEPRECATION")
            win.statusBarColor = 0xFF000000.toInt()
        }
        val ctl = androidx.core.view.WindowCompat.getInsetsController(win, win.decorView)
        ctl.isAppearanceLightStatusBars = false
        ctl.isAppearanceLightNavigationBars = false
    }

    // 窗口底色铺黑：竖屏状态栏那一条以前露出的是首页的白底（就是截图里那条灰白带），
    // 而且系统重排时会闪白。和视频页同一套做法：decorView 底黑，离开时还原
    val restoreWindowBg = remember(activity) {
        activity?.window?.decorView?.background
            ?: android.graphics.drawable.ColorDrawable(0xFF000000.toInt())
    }
    DisposableEffect(activity) {
        val win = activity?.window
        win?.decorView?.setBackgroundColor(0xFF000000.toInt())
        onDispose { win?.decorView?.background = restoreWindowBg }
    }

    // 主题/外层页面会在重组时把状态栏图标刷回深色，这里每帧重设一次，保证压黑底时是白图标
    val iconController = activity?.window?.let {
        androidx.core.view.WindowCompat.getInsetsController(it, it.decorView)
    }
    androidx.compose.runtime.SideEffect {
        if (iconController != null) {
            iconController.isAppearanceLightStatusBars = false
            iconController.isAppearanceLightNavigationBars = false
        }
    }

    // 退出直播页：状态栏图标交还给主题（浅色主题要深色图标），不然回到白底首页会看不见
    val darkTheme = com.lihuan.bili.ui.theme.LocalAppDark.current
    DisposableEffect(activity, darkTheme) {
        onDispose {
            val win = activity?.window ?: return@onDispose
            androidx.core.view.WindowCompat.getInsetsController(win, win.decorView)
                .isAppearanceLightStatusBars = !darkTheme
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            // 球已经在 closing 动画结束时交接过了，这里只管没开小球的情况
            if (!handToBall) PlayerHolder.pauseAndStop()
        }
    }

    LaunchedEffect(entered, videoReady, closing) {
        if (entered && videoReady && !closing) coverFade.animateTo(0f, animationSpec = tween(260))
    }

    // 进场：和视频页同一个时长与曲线，整页从卡片长到全屏；动画结束才挂播放器画面
    LaunchedEffect(Unit) {
        if (geo != null) {
            progressAnim.snapTo(0f)
            progressAnim.animateTo(1f, animationSpec = tween(220, easing = OpenEasing))
        }
        entered = true
    }

    LaunchedEffect(closing) {
        if (closing) {
            entered = false
            coverFade.snapTo(1f)
            progressAnim.animateTo(0f, animationSpec = tween(CloseDuration, easing = CloseEasing))
            // 和视频页同序：先收到球的位置，再把球显示出来，然后才切页面
            if (handToBall) {
                com.lihuan.bili.ui.components.MiniReturn.showLive(
                    roomId = roomId,
                    title = source?.title.orEmpty(),
                    // 直播封面有时是空的，空着球就只能露出黑底；拿进来时那张卡片封面兜一下
                    cover = source?.cover.orEmpty().ifBlank { NavGeo.cover },
                )
            }
            NavGeo.clear()
            onBack()
        }
    }

    // 兜底：首帧迟迟未渲染时放行封面。以前只等 1.2 秒，FLV 起播慢的时候封面先撤、
    // 画面还没到，中间就露出一段黑；现在等到真有画面（realFrame）或者 5 秒极限才撤
    LaunchedEffect(source) {
        if (source != null) {
            delay(5000)
            if (!realFrame) videoReady = true
        }
    }

    // FLV 卡住不出画：2.6 秒还没首帧就换 HLS 再播一次
    LaunchedEffect(source, triedHls) {
        val s = source ?: return@LaunchedEffect
        if (triedHls || s.flvUrl.isBlank()) return@LaunchedEffect
        delay(2600)
        if (!realFrame && !closing) {
            triedHls = true
            tick++
        }
    }

    LaunchedEffect(roomId, tick, wantQn) {
        // 从小球点回来：直播流还在播，直接复用，别重新请求+重建播放器
        val alive = PlayerHolder.live
        if (tick == 0 && wantQn == 0 && alive != null && alive.roomId == roomId &&
            PlayerHolder.player().mediaItemCount > 0
        ) {
            source = alive
            loading = false
            if (alive.currentQn > 0) actualQn = alive.currentQn
            return@LaunchedEffect
        }
        loading = true
        failed = false
        val data = runCatching {
            if (wantQn > 0) BiliApi.liveSource(roomId, wantQn) else BiliApi.liveSource(roomId)
        }.getOrNull()
        source = data
        if (data != null && (data.flvUrl.isNotBlank() || data.hlsUrl.isNotBlank())) {
            PlayerHolder.playLive(data, forceHls = triedHls)
            loading = false
            if (data.currentQn > 0) actualQn = data.currentQn
        } else {
            loading = false
            failed = true
        }
    }

    DisposableEffect(Unit) {
        val player = PlayerHolder.player()
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(size: androidx.media3.common.VideoSize) {
                if (size.height > 0) {
                    val a = size.width * size.pixelWidthHeightRatio / size.height
                    if (a > 0.1f && a < 3f) vAspect = a
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }

            override fun onRenderedFirstFrame() {
                videoReady = true
                realFrame = true
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                val s = source
                if (!triedHls && s != null && s.flvUrl.isNotBlank() && !closing) {
                    triedHls = true
                    tick++
                }
            }
        }
        player.addListener(listener)
        // 回来时画面可能已经在播了，直接把比例拿过来，别等下一次 onVideoSizeChanged
        run {
            val vs = player.videoSize
            if (vs.height > 0) {
                val a = vs.width * vs.pixelWidthHeightRatio / vs.height
                if (a > 0.1f && a < 3f) vAspect = a
            }
        }
        // 从小球/别处回来，流已经在播了，画面本来就是亮的，别再让封面盖一层
        if (player.currentPosition > 0) {
            videoReady = true
            realFrame = true
        }
        onDispose { player.removeListener(listener) }
    }

    LaunchedEffect(roomId) {
        anchor = runCatching { BiliApi.liveAnchor(roomId) }.getOrNull()
        val uid = anchor?.uid ?: 0L
        if (uid > 0L) followed = runCatching { BiliApi.followingOf(uid) }.getOrNull()
        // 留言里的 [表情] 要换成图，先把表情包名字→地址拉下来
        runCatching { Emotes.ensure(roomId) }
    }

    // 留言顺手存一份到内存：退出再进来、或者切走切回，留言区立刻就有内容，
    // 不用干等着弹幕服务器重新握手
    LaunchedEffect(roomId, chats) {
        if (chats.isNotEmpty()) LiveChatMemo.put(roomId, chats)
    }

    // 人数分两种口径：live = 弹幕服务器推的实时在线人数（官方「正在观看」用的这个）；
    // fallback = room/get_info 的「看过」累计值，推送还没到之前先拿它垫着
    LaunchedEffect(roomId) {
        // 只认「看过」累计值；room/get_info 的 online 是人气值，界面不再用它冒充在线人数
        watchedCount = runCatching { BiliApi.liveOnline(roomId) }.getOrDefault(0L)
    }

    // 弹幕/留言走官方弹幕服务器推送（gethistory 现在基本回空）；
    // 说话密集时太快，这里按 250ms 一次合并进列表/弹幕层，别一个字一条重组
    // 弹幕流的序号：只增不减，弹幕层靠它认「哪条是新的」，列表被裁头也不会重排
    val dmSeq = remember { java.util.concurrent.atomic.AtomicLong(0L) }
    DisposableEffect(roomId) {
        val pending = ArrayList<LiveChat>()
        var flushJob: kotlinx.coroutines.Job? = null
        // 进房提示刷得很快，一秒最多留一条，别把真留言顶掉
        var lastInteract = 0L
        // 弹幕线程只写这两个原子量，界面 250ms 收一次；不跨线程碰 Compose 状态
        val liveCount = java.util.concurrent.atomic.AtomicLong(0L)
        val seenCount = java.util.concurrent.atomic.AtomicLong(0L)
        com.lihuan.bili.data.LiveDanmaku.start(
            scope,
            roomId,
            onMsg = { chat -> synchronized(pending) { pending.add(chat) } },
            onOnline = { n -> liveCount.set(n) },
            onWatched = { n -> if (n > 0L) seenCount.set(n) },
            onInteract = { nick, type ->
                val now = System.currentTimeMillis()
                if (now - lastInteract > 1000L && nick.isNotBlank()) {
                    lastInteract = now
                    val what = when (type) {
                        2 -> "关注了主播"
                        3 -> "分享了直播间"
                        4 -> "特别关注了主播"
                        5 -> "和主播互粉了"
                        else -> "进入直播间"
                    }
                    synchronized(pending) { pending.add(LiveChat("", "$nick $what")) }
                }
            },
        )
        flushJob = scope.launch {
            while (true) {
                kotlinx.coroutines.delay(250)
                // 人数、收包数一起在这里落到界面状态
                val live = liveCount.get()
                if (live > 0L && live != online) online = live
                val seenNow = seenCount.get()
                if (seenNow > 0L && seenNow != watchedCount) watchedCount = seenNow
                val pk = com.lihuan.bili.data.LiveDanmaku.messages
                if (pk != dmPackets) dmPackets = pk
                // 推送线程也在往 pending 里塞，取走和清空要一起做，别边加边遍历
                if (pending.isEmpty()) continue
                val batch = ArrayList<LiveChat>()
                synchronized(pending) {
                    if (pending.isNotEmpty()) {
                        batch.addAll(pending)
                        pending.clear()
                    }
                }
                if (batch.isEmpty()) continue
                chats = (chats + batch).takeLast(200)
                val added = batch.takeLast(10).map { item ->
                    DanmakuItem(dmSeq.incrementAndGet(), 1, 0xFFFFFF, item.text)
                }
                bullets = (bullets + added).takeLast(200)
            }
        }
        onDispose {
            flushJob.cancel()
            com.lihuan.bili.data.LiveDanmaku.stop()
        }
    }

    // 兜底：推送没连上时（旧房间/网络限制）仍按原来那套轮询 gethistory
    LaunchedEffect(roomId) {
        var seen = mutableSetOf<String>()
        var idle = 0
        while (true) {
            if (com.lihuan.bili.AppController.appInBackground ||
                com.lihuan.bili.AppController.pipMode || !playing
            ) {
                delay(4000)
                continue
            }
            val list = runCatching { BiliApi.liveChat(roomId) }.getOrDefault(emptyList())
            val fresh = list.filter { it.text.isNotBlank() && seen.add("${it.nick}|${it.text}") }
            if (fresh.isNotEmpty()) {
                chats = (chats + fresh).takeLast(200)
                val added = fresh.takeLast(12).map { item ->
                    DanmakuItem(dmSeq.incrementAndGet(), 1, 0xFFFFFF, item.text)
                }
                bullets = (bullets + added).takeLast(200)
                if (seen.size > 600) seen = seen.toList().takeLast(300).toMutableSet()
                idle = 0
            } else {
                idle++
            }
            delay(
                when {
                    fresh.isNotEmpty() -> 3500L
                    idle < 6 -> 6000L
                    else -> 12_000L
                }
            )
        }
    }

    // 直播看着看着不能息屏
    DisposableEffect(activity, playing) {
        val win = activity?.window
        if (win != null) {
            if (playing) {
                win.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                win.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
        onDispose { win?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    LaunchedEffect(playing) {
        while (playing) {
            delay(200)
            clock += 200L
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val dm = LocalDensity.current
        val fullW = with(dm) { maxWidth.toPx() }
        val fullH = with(dm) { maxHeight.toPx() }
        val start = geo
        val portrait = fullH > fullW
        // 竖视频（9:16 这类）按真实比例取高度：横着的 16:9 框里塞竖画面只剩一条中间，特别小。
        // 竖屏直播最高占屏 62%，给下面的弹幕留位置；横画面直播间沿用 16:9
        val vertical = vAspect < 0.95f
        val videoHeightDp = if (vertical) {
            (maxWidth / vAspect).coerceAtMost(maxHeight * 0.62f)
        } else {
            maxWidth * 9f / 16f
        }
        val videoHeight = with(dm) { videoHeightDp.toPx() }
        val fullHDp = maxHeight
        // 落点全部取 MiniReturnBubble 自己的尺寸与边距，和视频页用的是同一组值、同一个公式，
        // 落地那一帧不会偏一两像素，也不会出现球先亮、页面后收的错位
        val miniW = with(dm) { com.lihuan.bili.ui.components.MiniReturn.widthDp.dp.toPx() }
        val miniH = with(dm) { com.lihuan.bili.ui.components.MiniReturn.heightDp.dp.toPx() }
        val miniX = fullW - with(dm) { com.lihuan.bili.ui.components.MiniReturn.marginEndDp.dp.toPx() } - miniW
        val miniY = fullH - WindowInsets.navigationBars.getBottom(dm) -
            with(dm) { com.lihuan.bili.ui.components.MiniReturn.marginBottomDp.dp.toPx() } - miniH -
            if (Settings.glass) 0f else with(dm) { 64.dp.toPx() }
        val miniRadius = with(dm) { com.lihuan.bili.ui.components.MiniReturn.cornerDp.dp.toPx() }
        val toBall = closing && Settings.miniBall
        // 和视频页逐行一致的共享元素：整页只按"视频区高度"纵向缩，落进球里的是一整块画面
        val videoAreaH = if (portrait && !immersive) videoHeight else fullH
        val cardW = if (toBall) miniW else (start?.width ?: fullW)
        val cardH = if (toBall) miniH else (start?.height ?: videoAreaH)
        val cardScale = (cardW / fullW).coerceIn(0.05f, 1f)
        val cardScaleY = if (toBall) (miniH / videoAreaH).coerceIn(0.05f, 1f) else cardScale
        val cardX = if (toBall) miniX else (start?.left ?: 0f)
        val cardY = if (toBall) miniY else (start?.top ?: 0f)
        val pageLayer = Modifier.graphicsLayer {
            val pv = progressAnim.value
            val sc = androidx.compose.ui.util.lerp(cardScale, 1f, pv)
            val sy = if (toBall) androidx.compose.ui.util.lerp(cardScaleY, 1f, pv) else sc
            scaleX = sc
            scaleY = sy
            transformOrigin = TransformOrigin(0f, 0f)
            translationX = androidx.compose.ui.util.lerp(cardX, 0f, pv)
            translationY = androidx.compose.ui.util.lerp(cardY, 0f, pv)
            clip = pv < 0.999f
            shape = BallClipShape(
                height = androidx.compose.ui.util.lerp(cardH, fullH, pv) / sy,
                radiusX = if (closing) miniRadius * (1f - pv) / sc else 16f * (1f - pv) / sc,
                radiusY = if (closing) miniRadius * (1f - pv) / sy else 16f * (1f - pv) / sy,
            )
        }
        // 顶上那颗清晰度胶囊和弹出的清晰度菜单共用：用户选了就以用户为准，否则显示服务端实际给的
        val shownQn = if (wantQn > 0) wantQn else actualQn

        val videoModifier = if (immersive) {
            Modifier.fillMaxSize()
        } else if (portrait) {
            Modifier.fillMaxWidth().height(videoHeightDp)
        } else {
            Modifier.fillMaxSize()
        }

        // 根层不垫整屏黑底：转场收缩/展开时这层黑会铺满整屏盖住底下的列表，
        // 看着就是一圈黑屏动画。黑色只留给视频区本身（下面 Box(videoModifier)）。
        Box(Modifier.fillMaxSize().then(pageLayer)) {
            // 竖屏：状态栏这一条自己垫黑。根层是透明的，不垫的话底下页面（浅色首页）会透上来，
            // 表现就是"点一下画面状态栏变白、再点又变黑"
            if (portrait && !immersive) {
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(
                            with(LocalDensity.current) {
                                WindowInsets.statusBars.getTop(this).toDp()
                            }
                        )
                        .background(Color.Black),
                )
            }
            // 竖屏直播：整页让开状态栏，视频/弹幕都从状态栏下沿开始，别被时间和网速压住；
            // 横屏全屏才真正顶到边上
            // 整页不透明地缩，和视频页一样：一淡出就会露出底下的黑，看着就是"先黑一下"
            Column(
                Modifier
                    .fillMaxSize()
                    .then(if (portrait && !immersive) Modifier.statusBarsPadding() else Modifier)
            ) {
                Box(videoModifier.background(Color.Black)) {
                    // 退场时照视频页的做法：画面一摘，换成已解码好的封面图再缩。
                    // 之前是把 TextureView 留在缩放图层里一起缩，画面每帧重采样、球里外一片黑，
                    // 录屏里"黑屏太多"就是这个。视频页退场缩的从来不是正在播放的画面，是一张静态封面。
                    val still = lastFrame
                    val coverUrl = source?.cover.orEmpty().ifBlank { NavGeo.cover }
                    val cachedCover = remember(coverUrl, closing) {
                        if (!closing || coverUrl.isBlank()) null else CoverCache.get(coverUrl)
                    }
                    if (closing && (still != null || cachedCover != null || coverUrl.isNotBlank())) {
                        val pic = still ?: cachedCover
                        if (pic != null) {
                            androidx.compose.foundation.Image(
                                bitmap = pic,
                                contentDescription = null,
                                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            FeedImage(
                                url = coverUrl,
                                modifier = Modifier.fillMaxSize(),
                                shape = androidx.compose.foundation.shape.RoundedCornerShape(0.dp),
                                showShimmer = false,
                                placeholder = androidx.compose.ui.graphics.Color.Black,
                            )
                        }
                    } else if (!entered) {
                        // 进场动画还在跑：先不挂 TextureView（缩放图层里的播放器会闪黑/闪白），
                        // 这时画面上盖的是下面那层封面，和视频页一样
                    } else {
                        AndroidView(
                            factory = { ctx ->
                                val view = android.view.LayoutInflater.from(ctx)
                                    .inflate(com.lihuan.bili.R.layout.player_view, null) as PlayerView
                                view.setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                                view.player = PlayerHolder.player()
                                playerViewRef.value = view
                                view
                            },
                            update = { it.player = PlayerHolder.player() },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    DanmakuLayer(
                        items = if (danmakuOn) bullets else emptyList(),
                        playing = playing,
                        position = { clock },
                        modifier = Modifier.fillMaxSize(),
                        stream = true,
                    )

                    Box(Modifier.fillMaxSize().clickable { visible = !visible })

                    if (loading) Box(Modifier.fillMaxSize()) { LoadingRow() }
                    if (failed) {
                        Box(Modifier.fillMaxSize()) {
                            HintBox("直播暂时无法播放", "重试") { tick++ }
                        }
                    }

                    // 控制条留在播放区域内部：播放/暂停、弹幕开关、清晰度、全屏
                    if (visible) {
                        Row(
                            Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .background(
                                    Brush.verticalGradient(listOf(Color(0x00000000), Color(0x99000000))),
                                )
                                .then(if (landscape) Modifier.navigationBarsPadding() else Modifier)
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(Color(0x33FFFFFF))
                                    .clickable { PlayerHolder.togglePlay() },
                                contentAlignment = Alignment.Center,
                            ) {
                                AppIcon(
                                    if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    Color.White,
                                    20.dp,
                                )
                            }
                            LiveChip(if (danmakuOn) "弹幕开" else "弹幕关") {
                                danmakuOn = !danmakuOn
                                Settings.danmakuEnabled = danmakuOn
                                runCatching { Prefs.put("dm_on", danmakuOn) }
                            }
                            val qualities = source?.qualities.orEmpty()
                            if (qualities.isNotEmpty()) {
                                LiveChip(qualities.firstOrNull { it.qn == shownQn }?.name ?: "清晰度") {
                                    showQuality = !showQuality
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            if (source == null && !loading) {
                                AppIcon(Icons.Rounded.CloudOff, Color(0x99FFFFFF), 18.dp)
                            }
                            Box(
                                Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        // 竖视频：全屏就是不解锁旋转、直接铺满竖屏（沉浸），
                                        // 硬转横屏会把 9:16 的画面缩成中间一条，看着特别怪；
                                        // 横画面直播间还按老规矩转横屏
                                        if (!landscape && vertical) {
                                            immersive = !immersive
                                        } else {
                                            if (immersive) immersive = false
                                            activity?.requestedOrientation = if (landscape) {
                                                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                            } else {
                                                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                AppIcon(
                                    if (landscape || immersive) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                    Color.White,
                                    20.dp,
                                )
                            }
                        }
                    }

                    if (visible && showQuality) {
                        val qualities = source?.qualities.orEmpty()
                        Column(
                            Modifier
                                .align(Alignment.BottomStart)
                                .padding(start = 14.dp, bottom = if (landscape) 64.dp else 54.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0xE6101012))
                                .padding(vertical = 6.dp),
                        ) {
                            qualities.forEach { item ->
                                Box(
                                    Modifier
                                        .clickable {
                                            showQuality = false
                                            if (item.qn != shownQn) wantQn = item.qn
                                        }
                                        .padding(horizontal = 18.dp, vertical = 8.dp),
                                ) {
                                    BasicText(
                                        item.name,
                                        style = AppText.normal(12.5f).copy(
                                            color = if (item.qn == shownQn) AppColors.accent else Color.White,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }

                // 竖屏下方就是直播间聊天区，不再是整片黑；竖屏沉浸时让画面独占
                if (portrait && !immersive) {
                    LiveChatPanel(
                        chats = chats,
                        roomId = roomId,
                        danmakuOn = danmakuOn,
                        liveMessages = dmPackets,
                        onOpenProfile = { peekChat = it },
                        onSend = { text ->
                            scope.launch {
                                val (ok, message) = BiliApi.sendLiveDanmaku(roomId, text)
                                if (ok) {
                                    chats = (chats + LiveChat(Session.name.ifBlank { "我" }, text)).takeLast(200)
                                    bullets = (bullets + DanmakuItem(dmSeq.incrementAndGet(), 1, 0xFFFFFF, text))
                                        .takeLast(200)
                                    android.widget.Toast.makeText(
                                        context,
                                        "弹幕已发送",
                                        android.widget.Toast.LENGTH_SHORT,
                                    ).show()
                                } else {
                                    android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                }
            }

            AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut()) {
                Box(Modifier.fillMaxSize()) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color(0xB3000000), Color(0x00000000)),
                                )
                            )
                            .statusBarsPadding()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(40.dp).clip(CircleShape).clickable {
                                    // 横屏全屏下点返回只退出全屏回竖屏，不直接关掉直播间
                                    if (!exitFullscreen()) leave()
                                },
                                contentAlignment = Alignment.Center,
                            ) { AppIcon(Icons.Rounded.ArrowBack, Color.White, 22.dp) }
                            Spacer(Modifier.width(2.dp))
                            val face = anchor?.face.orEmpty()
                            if (face.isNotBlank()) {
                                FeedImage(
                                    face,
                                    Modifier.size(30.dp),
                                    CircleShape,
                                    showShimmer = false,
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Column(Modifier.weight(1f)) {
                                BasicText(
                                    source?.title ?: anchor?.title.orEmpty().ifBlank { "直播" },
                                    style = AppText.title(13.5f).copy(
                                        color = Color.White,
                                        fontWeight = AppText.weight(FontWeight.Medium),
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                BasicText(
                                    anchor?.uname.orEmpty().ifBlank { source?.uname.orEmpty() }
                                        .ifBlank { "点击查看直播间" },
                                    style = AppText.normal(11f).copy(color = Color(0xCCFFFFFF)),
                                    maxLines = 1,
                                )
                                // 这一行永远显示，但只允许「正在观看」（弹幕服务器 online_count）
                                // 和「看过」（WATCHED_CHANGE）两个口径：人气值是另一个字段，绝不拿来冒充在线人数
                                Spacer(Modifier.height(2.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    AppIcon(
                                        Icons.Rounded.Visibility,
                                        Color(0xB3FFFFFF),
                                        10.dp,
                                    )
                                    Spacer(Modifier.width(3.dp))
                                    BasicText(
                                        when {
                                            online > 0L -> "${formatCount(online)}人正在观看"
                                            watchedCount > 0L -> "${formatCount(watchedCount)}人看过"
                                            else -> "直播中"
                                        },
                                        style = AppText.numbers(10f).copy(color = Color(0xB3FFFFFF)),
                                        maxLines = 1,
                                    )
                                }
                            }
                            val uid = anchor?.uid ?: 0L
                            if (uid > 0L) {
                                val following = followed == true
                                Box(
                                    Modifier
                                        .padding(end = 6.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(
                                            if (following) Color(0x33FFFFFF)
                                            else AppColors.accent.copy(alpha = 0.95f)
                                        )
                                        .clickable(enabled = !followBusy) {
                                            if (!Session.isLogin) {
                                                android.widget.Toast.makeText(
                                                    context,
                                                    "请先登录再关注",
                                                    android.widget.Toast.LENGTH_SHORT,
                                                ).show()
                                            } else if (!followBusy) {
                                                followBusy = true
                                                scope.launch {
                                                    val want = followed != true
                                                    val code = runCatching {
                                                        BiliApi.setFollow(uid, want)
                                                    }.getOrDefault(-1L)
                                                    if (code == 0L) {
                                                        followed = want
                                                        android.widget.Toast.makeText(
                                                            context,
                                                            if (want) "已关注" else "已取消关注",
                                                            android.widget.Toast.LENGTH_SHORT,
                                                        ).show()
                                                    } else {
                                                        android.widget.Toast.makeText(
                                                            context,
                                                            "操作失败（$code）",
                                                            android.widget.Toast.LENGTH_SHORT,
                                                        ).show()
                                                    }
                                                    followBusy = false
                                                }
                                            }
                                        }
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    BasicText(
                                        when {
                                            followBusy -> "…"
                                            following -> "已关注"
                                            else -> "＋ 关注"
                                        },
                                        style = AppText.normal(11f, FontWeight.Medium)
                                            .copy(color = Color.White),
                                    )
                                }
                            }
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(AppColors.accent.copy(alpha = 0.9f))
                                    .padding(horizontal = 9.dp, vertical = 3.dp),
                            ) {
                                BasicText("直播中", style = AppText.numbers(10.5f).copy(color = Color.White))
                            }
                        }
                    }

                }
            }

            val coverUrl = source?.cover.orEmpty().ifBlank { NavGeo.cover }
            val targetHDp = if (portrait && !immersive) videoHeightDp else fullHDp
            // 竖屏视频区从状态栏下沿开始，封面层跟着下移同样的高，不然会盖到状态栏上
            val statusTop = if (portrait && !immersive) WindowInsets.statusBars.getTop(dm) else 0
            if (coverUrl.isNotBlank()) {
                // 封面垫在视频区上，跟着整页一起被 pageLayer 缩放（和视频页同一套），
                // 首帧出来后再淡出
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(targetHDp)
                        .offset(y = with(dm) { statusTop.toDp() })
                        .align(Alignment.TopCenter)
                        .graphicsLayer { alpha = coverFade.value },
                ) {
                    FeedImage(
                        coverUrl,
                        Modifier.fillMaxSize(),
                        RoundedCornerShape(if (portrait) 0.dp else 14.dp),
                        showShimmer = false,
                    )
                }
            }

        }
    }

    peekChat?.let { c ->
        LiveUserCard(chat = c, onDismiss = { peekChat = null })
    }
}

@Composable
private fun LiveChatPanel(
    chats: List<LiveChat>,
    roomId: Long,
    danmakuOn: Boolean,
    /** 弹幕通道已解析的消息数：0 说明还没连上，空态显示「正在连接」而不是「没人说话」 */
    liveMessages: Int = 0,
    onSend: (String) -> Unit,
    onOpenProfile: (LiveChat) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    var input by remember { mutableStateOf("") }
    // 表情面板：进房拉一次本房间 + 评论区的表情包，点一下往输入框里插 [xxx]
    var showEmotes by remember { mutableStateOf(false) }
    var emotes by remember { mutableStateOf(Emotes.panel()) }
    LaunchedEffect(roomId) {
        runCatching { Emotes.ensure(roomId) }
        emotes = Emotes.panel()
    }
    // 只在「本来就停在底部」时跟着新留言滚；用户往上翻看旧留言时不抢位置
    LaunchedEffect(chats.size) {
        if (chats.isEmpty()) return@LaunchedEffect
        val info = listState.layoutInfo
        val last = info.visibleItemsInfo.lastOrNull()
        val atBottom = last == null || last.index >= info.totalItemsCount - 2
        if (atBottom) runCatching { listState.animateScrollToItem(chats.lastIndex) }
    }
    // 输入法弹起来时整块面板要让开：窗口是 edge-to-edge（decorFitsSystemWindows=false），
    // 不自己吃 ime inset，输入框就被键盘整个压住
    Column(
        modifier
            .background(AppColors.page)
            .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)),
    ) {
        // 标题栏：左边标题 + 状态胶囊，右边条数
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                "弹幕与留言",
                style = AppText.title(14f).copy(color = AppColors.primary, fontWeight = AppText.weight(FontWeight.SemiBold)),
            )
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(AppColors.accent.copy(alpha = 0.10f))
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            ) {
                BasicText(
                    if (danmakuOn) "弹幕开" else "弹幕关",
                    style = AppText.numbers(10f).copy(color = AppColors.accent),
                )
            }
            Spacer(Modifier.weight(1f))
            BasicText(
                "${chats.size} 条",
                style = AppText.numbers(10.5f).copy(color = AppColors.secondary),
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .height(0.5.dp)
                .background(AppColors.divider),
        )
        if (chats.isEmpty()) {
            // 只有真的连上、真的收过包，才说「没人说话」；否则就是在连，别误判
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                BasicText(
                    if (liveMessages > 0) "还没有人说话，等一会儿再来看看" else "正在连接弹幕…",
                    style = AppText.normal(12f).copy(color = AppColors.secondary),
                )
            }
        } else {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                state = listState,
                contentPadding = PaddingValues(top = 8.dp, bottom = 12.dp),
            ) {
                itemsIndexed(chats) { _, chat ->
                    // 进房/关注这类系统提示：官方是一行小字，不带头像不占卡片
                    if (chat.nick.isBlank()) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier
                                    .size(3.dp)
                                    .clip(CircleShape)
                                    .background(AppColors.secondary.copy(alpha = 0.5f)),
                            )
                            Spacer(Modifier.width(6.dp))
                            BasicText(
                                chat.text,
                                style = AppText.normal(12f).copy(color = AppColors.secondary),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else {
                        val tint = chatTint(chat.nick)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable(enabled = chat.uid > 0L) { onOpenProfile(chat) }
                                .padding(horizontal = 12.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Box(
                                Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(tint.copy(alpha = 0.18f))
                                    .border(0.5.dp, tint.copy(alpha = 0.35f), CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                BasicText(
                                    chat.nick.take(1).ifBlank { "?" },
                                    style = AppText.normal(11.5f, FontWeight.Medium).copy(color = tint),
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Column(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(AppColors.card)
                                    .padding(horizontal = 11.dp, vertical = 8.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (chat.isAdmin) AdminTag()
                                    LevelTag(chat.level)
                                    MedalTag(chat.medalName, chat.medalLevel, chat.medalColor)
                                    BasicText(
                                        chat.nick,
                                        style = AppText.normal(10.5f).copy(
                                            color = if (chat.nick == Session.name) AppColors.accent else AppColors.secondary,
                                            fontWeight = AppText.weight(FontWeight.Medium),
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                }
                                Spacer(Modifier.height(3.dp))
                                EmoteRichText(
                                    text = chat.text,
                                    style = AppText.normal(13.5f).copy(lineHeight = 19.sp),
                                    color = AppColors.primary,
                                    maxHeight = 96.dp,
                                    emoteSize = 21.dp,
                                )
                            }
                        }
                    }
                }
            }
        }
        if (showEmotes) {
            EmotePanel(emotes = emotes) { token ->
                if (input.length + token.length <= 40) input += token
            }
        }
        // 发弹幕：整条输入框，发送按钮贴在右侧
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(50))
                    .background(AppColors.card)
                    .border(0.5.dp, AppColors.divider, RoundedCornerShape(50))
                    .padding(horizontal = 14.dp, vertical = 9.dp),
            ) {
                if (input.isBlank()) {
                    BasicText(
                        "发个弹幕见证当下",
                        style = AppText.normal(12f).copy(color = AppColors.secondary.copy(alpha = 0.7f)),
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicTextField(
                        value = input,
                        onValueChange = { input = it.take(40) },
                        singleLine = true,
                        textStyle = AppText.normal(12f).copy(color = AppColors.primary),
                        cursorBrush = SolidColor(AppColors.accent),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(6.dp))
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .clickable { showEmotes = !showEmotes }
                            .padding(2.dp),
                    ) {
                        BasicText("😀", style = AppText.normal(15f))
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (input.isBlank()) AppColors.accent.copy(alpha = 0.4f) else AppColors.accent)
                    .clickable(enabled = input.isNotBlank()) {
                        val text = input.trim()
                        if (text.isNotEmpty()) {
                            onSend(text)
                            input = ""
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 9.dp),
            ) {
                BasicText(
                    "发送",
                    style = AppText.normal(12.5f, FontWeight.Medium).copy(color = Color.White),
                )
            }
        }
    }
}

/** 每个房间最近一屏留言（只在内存里，退出 App 就没了），二次进房立刻有内容 */
private object LiveChatMemo {
    private val map = object : LinkedHashMap<Long, List<LiveChat>>(8, 0.75f, true) {}

    fun get(roomId: Long): List<LiveChat> = synchronized(this) { map[roomId] ?: emptyList() }

    fun put(roomId: Long, list: List<LiveChat>) {
        if (roomId <= 0L || list.isEmpty()) return
        synchronized(this) {
            map[roomId] = list.takeLast(40)
            val it = map.entries.iterator()
            while (map.size > 12 && it.hasNext()) {
                it.next()
                it.remove()
            }
        }
    }
}

/** 昵称取一个固定的柔和色，头像块和昵称一起变，列表不再一片粉 */
private val chatTints = listOf(
    Color(0xFFE57373),
    Color(0xFF64B5F6),
    Color(0xFF81C784),
    Color(0xFFFFB74D),
    Color(0xFFBA68C8),
    Color(0xFF4DD0E1),
)

private fun chatTint(nick: String): Color {
    if (nick.isBlank()) return chatTints[0]
    return chatTints[(nick.hashCode() and 0x7fffffff) % chatTints.size]
}

@Composable
private fun LiveChip(text: String, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(Color(0x33FFFFFF))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        BasicText(text, style = AppText.normal(11.5f).copy(color = Color.White))
    }
}

/**
 * 表情面板：官方那套表情包按格铺开，点一个往输入框里插「[笑]」这种标记。
 * 发出去还是纯文本，B 站会自己渲染成图，和我们留言区里显示的规则一致。
 */
@Composable
private fun EmotePanel(emotes: List<Pair<String, String>>, onPick: (String) -> Unit) {
    val list = remember(emotes) { emotes.take(64) }
    if (list.isEmpty()) {
        // 表情包接口没回来时先给一排常用文字表情：发出去 B 站照样渲染成图，面板不会空着
        val fallback = remember {
            listOf(
                "[笑]", "[偷笑]", "[大笑]", "[滑稽]", "[吃瓜]", "[妙啊]",
                "[doge]", "[星星眼]", "[笑哭]", "[无语]", "[喜极而泣]", "[委屈]",
            )
        }
        androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
            columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(6),
            modifier = Modifier.fillMaxWidth().height(132.dp).background(AppColors.page),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        ) {
            items(fallback.size) { index ->
                val token = fallback[index]
                Box(
                    Modifier
                        .padding(3.dp)
                        .height(28.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(AppColors.card)
                        .clickable { onPick(token) },
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(token, style = AppText.normal(11f).copy(color = AppColors.primary))
                }
            }
        }
        return
    }
    androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
        columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(8),
        modifier = Modifier.fillMaxWidth().height(132.dp).background(AppColors.page),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
    ) {
        items(list.size) { index ->
            val token = list[index].first
            val url = list[index].second
            Box(
                Modifier
                    .padding(3.dp)
                    .size(30.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onPick(token) },
                contentAlignment = Alignment.Center,
            ) {
                FeedImage(url, Modifier.size(26.dp), RoundedCornerShape(4.dp), showShimmer = false)
            }
        }
    }
}

/** 整页收进圆球时的裁剪形状：圆角按两个方向的缩放分别补偿，落地正好是那颗圆球 */
private data class BallClipShape(
    val height: Float,
    val radiusX: Float,
    val radiusY: Float,
) : androidx.compose.ui.graphics.Shape {
    override fun createOutline(
        size: androidx.compose.ui.geometry.Size,
        layoutDirection: androidx.compose.ui.unit.LayoutDirection,
        density: androidx.compose.ui.unit.Density,
    ): androidx.compose.ui.graphics.Outline {
        val h = height.coerceIn(0f, size.height)
        val rx = radiusX.coerceIn(0f, size.width / 2f)
        val ry = radiusY.coerceIn(0f, min(size.height, h) / 2f)
        val path = androidx.compose.ui.graphics.Path()
        path.addRoundRect(
            androidx.compose.ui.geometry.RoundRect(
                left = 0f,
                top = 0f,
                right = size.width,
                bottom = h,
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(rx, ry),
            )
        )
        return androidx.compose.ui.graphics.Outline.Generic(path)
    }
}

/** 直播间留言上的 UL 等级小标：照官方那颗蓝底小图标，只放数字，紧贴昵称左侧 */
@Composable
private fun LevelTag(level: Int) {
    if (level <= 0) return
    Box(
        Modifier
            .padding(end = 4.dp)
            .height(17.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(Brush.horizontalGradient(listOf(Color(0xFF7DB8FF), Color(0xFF3B78FF))))
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            "$level",
            style = AppText.normal(9f).copy(color = Color.White, fontWeight = AppText.weight(FontWeight.SemiBold)),
            maxLines = 1,
        )
    }
}

/** 粉丝牌：左边牌子名、右边等级，整体用牌子颜色，和官方那颗长条灯牌一致 */
@Composable
private fun MedalTag(name: String, level: Int, rgb: Int) {
    if (name.isBlank() || level <= 0) return
    val c = if (rgb != 0) Color(0xFF000000.toInt() or (rgb and 0xFFFFFF)) else Color(0xFFE6A23C)
    Row(
        Modifier
            .padding(end = 4.dp)
            .height(17.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(c.copy(alpha = 0.95f)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            name,
            style = AppText.normal(9f).copy(color = Color.White, fontWeight = AppText.weight(FontWeight.Medium)),
            maxLines = 1,
            modifier = Modifier.padding(start = 4.dp, end = 3.dp),
        )
        Box(
            Modifier
                .fillMaxHeight()
                .background(Color(0x33FFFFFF))
                .padding(horizontal = 3.dp),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(
                "$level",
                style = AppText.normal(9f).copy(color = Color.White, fontWeight = AppText.weight(FontWeight.SemiBold)),
                maxLines = 1,
            )
        }
    }
}

/** 房管小标（官方是橙色「房」），没有这个身份就不占位 */
@Composable
private fun AdminTag() {
    Box(
        Modifier
            .padding(end = 4.dp)
            .size(17.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(Color(0xFFF5A623)),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            "房",
            style = AppText.normal(8.5f).copy(color = Color.White, fontWeight = AppText.weight(FontWeight.SemiBold)),
        )
    }
}

/**
 * 点留言里的昵称弹这张小卡片：头像/昵称/等级/牌子/粉丝数/签名 + 关注、复制 UID。
 * 刻意不跳用户主页——直播间是独立页面，跳走会把播放器停掉，回来还得重连房间。
 */
@Composable
private fun LiveUserCard(chat: LiveChat, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var card by remember { mutableStateOf<com.lihuan.bili.data.UserCardInfo?>(null) }
    var followed by remember { mutableStateOf<Boolean?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(chat.uid) {
        if (chat.uid <= 0L) return@LaunchedEffect
        val info = runCatching { BiliApi.userCard(chat.uid) }.getOrNull()
        card = info
        followed = when {
            info != null && info.followingKnown -> info.following
            else -> runCatching { BiliApi.followingOf(chat.uid) }.getOrNull()
        }
    }
    val notify: (String) -> Unit = {
        android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show()
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(AppColors.card)
                .padding(horizontal = 16.dp, vertical = 16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val face = card?.face.orEmpty()
                Box(
                    Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(chatTint(chat.nick).copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (face.isNotBlank()) {
                        FeedImage(face, Modifier.fillMaxSize(), CircleShape, showShimmer = false)
                    } else {
                        BasicText(
                            chat.nick.take(1).ifBlank { "?" },
                            style = AppText.normal(17f).copy(color = chatTint(chat.nick)),
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LevelTag(chat.level)
                        MedalTag(chat.medalName, chat.medalLevel, chat.medalColor)
                        BasicText(
                            card?.name?.takeIf { it.isNotBlank() } ?: chat.nick,
                            style = AppText.normal(14f).copy(
                                color = AppColors.primary,
                                fontWeight = AppText.weight(FontWeight.SemiBold),
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(3.dp))
                    val fans = card?.fans ?: 0L
                    BasicText(
                        "UID ${chat.uid}" + if (fans > 0) "  ·  ${formatCount(fans)} 粉丝" else "",
                        style = AppText.normal(11f).copy(color = AppColors.secondary),
                        maxLines = 1,
                    )
                }
            }
            val sign = card?.sign.orEmpty()
            if (sign.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                BasicText(
                    sign,
                    style = AppText.normal(12f).copy(color = AppColors.secondary, lineHeight = 17.sp),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(16.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val isFollowed = followed == true
                Box(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isFollowed) AppColors.secondary.copy(alpha = 0.12f) else AppColors.accent)
                        .clickable(enabled = !busy && followed != null) {
                            if (!Session.isLogin) {
                                notify("请先登录再关注")
                                return@clickable
                            }
                            val target = !isFollowed
                            busy = true
                            scope.launch {
                                val code = runCatching { BiliApi.setFollow(chat.uid, target) }.getOrDefault(-1L)
                                busy = false
                                if (code == 0L) {
                                    followed = target
                                    notify(if (target) "已关注" else "已取消关注")
                                } else {
                                    notify(
                                        when (code) {
                                            -101L -> "登录状态已失效，请重新登录"
                                            -111L -> "csrftoken 失效，请重新登录"
                                            else -> "关注失败（$code）"
                                        }
                                    )
                                }
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                ) {
                    BasicText(
                        when {
                            busy -> "处理中…"
                            followed == null -> "关注"
                            isFollowed -> "已关注"
                            else -> "关注"
                        },
                        style = AppText.normal(12.5f).copy(
                            color = if (isFollowed) AppColors.secondary else Color.White,
                            fontWeight = AppText.weight(FontWeight.Medium),
                        ),
                    )
                }
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            val clip = context.getSystemService(android.content.ClipboardManager::class.java)
                            clip?.setPrimaryClip(
                                android.content.ClipData.newPlainText("uid", chat.uid.toString())
                            )
                            notify("UID 已复制")
                        }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                ) {
                    BasicText(
                        "复制 UID",
                        style = AppText.normal(12.5f).copy(color = AppColors.secondary),
                    )
                }
                Box(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(AppColors.secondary.copy(alpha = 0.1f))
                        .clickable { onDismiss() }
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                ) {
                    BasicText(
                        "关闭",
                        style = AppText.normal(12.5f).copy(color = AppColors.secondary),
                    )
                }
            }
        }
    }
}


