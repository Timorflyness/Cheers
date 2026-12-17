package com.lihuan.bili.ui.home

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.lihuan.bili.data.HongguoAi
import com.lihuan.bili.data.HongguoLocal
import com.lihuan.bili.data.HongguoStream
import com.lihuan.bili.data.HongguoStreamDataSourceFactory
import com.lihuan.bili.player.PlayerHolder
import com.lihuan.bili.ui.components.BufferingRing
import com.lihuan.bili.ui.components.FeedImage
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 红果 AI 剧的竖屏播放页（22.94）。
 *
 * 和 22.93 的裸 Dialog 不同，这里按 App 自己竖屏模式的样子来：
 * 封面磨砂当底、视频按原比例铺满宽度居中、顶部标题/集数、底部进度和集号横条，
 * 上下滑直接换集（上滑下一集、下滑上一集）。
 * 取流走 [HongguoStream]：moov 到手就开始播，mdat 边下边解密，不用等整集下完。
 */
@Composable
fun HongguoPlayerOverlay(
    dramaTitle: String,
    cover: String,
    episodes: List<HongguoAi.Episode>,
    startIndex: Int,
    seriesId: String = "",
    onClose: () -> Unit,
) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        HongguoPlayerBody(dramaTitle, cover, episodes, startIndex, seriesId, onClose)
    }
}

@Composable
private fun HongguoPlayerBody(
    dramaTitle: String,
    cover: String,
    episodes: List<HongguoAi.Episode>,
    startIndex: Int,
    seriesId: String,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var index by remember { mutableIntStateOf(startIndex.coerceIn(0, (episodes.size - 1).coerceAtLeast(0))) }
    var stream by remember { mutableStateOf<HongguoStream?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var vAspect by remember { mutableFloatStateOf(16f / 9f) }
    var bufferPct by remember { mutableIntStateOf(0) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var buffering by remember { mutableStateOf(true) }
    var playing by remember { mutableStateOf(false) }
    var chrome by remember { mutableStateOf(true) }
    var hintVisible by remember { mutableStateOf(true) }
    var retryTick by remember { mutableIntStateOf(0) }
    // 解码降档：1080P 的 bytevc1 偶尔有硬解不出来的情况，记一下当前用的档位
    var curHeight by remember { mutableIntStateOf(0) }
    var curHeights by remember { mutableStateOf<List<Int>>(emptyList()) }
    var preferHeight by remember { mutableStateOf<Int?>(null) }
    var fullscreen by remember { mutableStateOf(false) }
    // 倍速：跟着播放器走，记在本机，下次进来还是上次选的档
    val speedPrefs = remember { context.getSharedPreferences("ai_play_prefs", android.content.Context.MODE_PRIVATE) }
    var speed by remember {
        mutableFloatStateOf(speedPrefs.getFloat("speed", 1f).takeIf { it in SPEEDS } ?: 1f)
    }
    var speedPanel by remember { mutableStateOf(false) }
    // ★ 25.63.86：清晰度也记在本机。0 = 自动（默认挑可用档里最接近 1080P 的），
    //   其余是具体高度（720/1080/…）。和倍速一样，下次进任何一部剧都用同一档。
    var userQuality by remember { mutableIntStateOf(speedPrefs.getInt("quality", 0)) }
    var qualityPanel by remember { mutableStateOf(false) }
    // 长按视频临时 2 倍速：按住就加，松手回到原来的档
    var boost by remember { mutableStateOf(false) }
    var boostTouchAt by remember { mutableLongStateOf(0L) }
    // 当前这一集的 id：换集前用它把播放进度写回本地，下次进来接着播
    var curEpId by remember { mutableStateOf("") }
    var lastPosSave by remember { mutableLongStateOf(0L) }
    val activity = remember { context.activityOrNull() }
    // 跟随手机旋转：全屏/竖屏由设备方向决定，而不是按钮硬锁
    val landscape = androidx.compose.ui.platform.LocalConfiguration.current.orientation ==
        android.content.res.Configuration.ORIENTATION_LANDSCAPE
    // 播放页是 Dialog 自己的一块窗口：状态栏的显隐/图标颜色必须操作这扇窗，
    // 去改 Activity 的 window 一点用都没有（这也是前几版怎么设都不显示的原因）
    val rootView = androidx.compose.ui.platform.LocalView.current
    val dialogWindow = remember(rootView) {
        var p: android.view.ViewParent? = rootView.parent
        var found: androidx.compose.ui.window.DialogWindowProvider? = null
        while (p != null) {
            if (p is androidx.compose.ui.window.DialogWindowProvider) {
                found = p
                break
            }
            p = p.parent
        }
        found?.window
    }
    val epListState = androidx.compose.foundation.lazy.rememberLazyListState()

    // 播放期间不熄屏：Dialog 自己的窗口挂常亮标记，再叠一层屏幕常亮锁，
    // 免得 Activity 被这扇不透明的窗盖住以后常亮标记失效、看一会儿就自动锁屏
    DisposableEffect(dialogWindow) {
        dialogWindow?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        com.lihuan.bili.player.ScreenAwake.acquire(context)
        onDispose {
            dialogWindow?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            com.lihuan.bili.player.ScreenAwake.release()
        }
    }

    // 选集分区：几百集按 1-50、51-100 切开，竖屏底部和全屏选集面板共用
    val epRanges = remember(episodes) { episodeRanges(episodes) }
    var rangeIdx by remember(episodes) { mutableIntStateOf(0) }
    var epPanelOpen by remember { mutableStateOf(false) }
    LaunchedEffect(episodes, index) {
        if (epRanges.isNotEmpty()) {
            rangeIdx = epRanges.indexOfLast { index >= it.fromIndex }.coerceAtLeast(0)
        }
    }
    val shownFrom = epRanges.getOrNull(rangeIdx)?.fromIndex ?: 0
    val shownTo = epRanges.getOrNull(rangeIdx)?.toIndex ?: (episodes.size - 1)
    val shownEps = if (episodes.isEmpty()) emptyList() else episodes.subList(
        shownFrom.coerceIn(0, episodes.size),
        (shownTo + 1).coerceIn(0, episodes.size),
    )

    // 自动连播换集时，底下的集号横条跟着滚，当前集不会被甩到屏幕外
    LaunchedEffect(index, episodes.size, rangeIdx) {
        if (episodes.isNotEmpty() && index in episodes.indices) {
            val rel = (index - shownFrom).coerceAtLeast(0)
            runCatching { epListState.animateScrollToItem(rel) }
        }
        // 记住看到第几集，下次点进来直接续播
        val ep = episodes.getOrNull(index)
        if (seriesId.isNotBlank() && ep != null) {
            HongguoLocal.saveProgress(context, seriesId, index, ep.number)
        }
    }

    // 状态栏照常显示：把它压成黑底白图标。注意必须作用在 Dialog 自己的窗口上
    fun showStatusBarNormal() {
        val win = dialogWindow ?: return
        win.clearFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN)
        @Suppress("DEPRECATION")
        runCatching {
            win.statusBarColor = 0xFF000000.toInt()
            win.navigationBarColor = 0xFF000000.toInt()
        }
        val ctl = androidx.core.view.WindowCompat.getInsetsController(win, win.decorView)
        ctl.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        ctl.isAppearanceLightStatusBars = false
        ctl.isAppearanceLightNavigationBars = false
    }

    /**
     * 系统栏跟着控制条一起走：
     * 竖屏——状态栏常显；
     * 全屏——控制条出来时状态栏才出来，点一下画面收起控制条，状态栏也一起收掉，画面干净。
     */
    fun syncBars() {
        val win = dialogWindow ?: return
        win.clearFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN)
        val ctl = androidx.core.view.WindowCompat.getInsetsController(win, win.decorView)
        ctl.isAppearanceLightStatusBars = false
        ctl.isAppearanceLightNavigationBars = false
        if (!fullscreen) {
            showStatusBarNormal()
            return
        }
        if (chrome) {
            ctl.show(androidx.core.view.WindowInsetsCompat.Type.statusBars())
            ctl.hide(androidx.core.view.WindowInsetsCompat.Type.navigationBars())
        } else {
            ctl.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
    }

    // 系统有没有开自动旋转（下拉快捷开关那个）。没开就绝不跟着传感器转，
    // 只有用户自己点全屏按钮才转这一次。
    fun autoRotateOn(): Boolean = runCatching {
        android.provider.Settings.System.getInt(
            context.contentResolver,
            android.provider.Settings.System.ACCELEROMETER_ROTATION,
            0,
        ) == 1
    }.getOrDefault(false)
    var autoRot by remember { mutableStateOf(autoRotateOn()) }

    fun setFull(on: Boolean) {
        fullscreen = on
        activity?.requestedOrientation = if (on) {
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        }
        chrome = !on
        epPanelOpen = false
    }

    // 开了自动旋转：横着就是全屏、竖着就是竖屏，来回都跟手；
    // 没开：一直竖屏，只有点全屏按钮才允许横过来，转完也不许传感器把它转回去
    LaunchedEffect(landscape) {
        val auto = autoRotateOn()
        autoRot = auto
        if (auto && fullscreen != landscape) {
            fullscreen = landscape
            chrome = !landscape
            epPanelOpen = false
        }
        if (auto) {
            activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        } else if (!fullscreen) {
            activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    DisposableEffect(Unit) {
        showStatusBarNormal()
        onDispose {
            activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            activity?.let { act ->
                act.window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN)
                androidx.core.view.WindowCompat.setDecorFitsSystemWindows(act.window, true)
                androidx.core.view.WindowCompat.getInsetsController(act.window, act.window.decorView)
                    .show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // 点一下画面/切全屏时立刻跟一次，不用等下一秒的兜底
    LaunchedEffect(fullscreen, chrome) { syncBars() }

    // 别的页面/系统会把状态栏状态刷掉，页面开着期间每秒钉一次；
    // 顺便盯着「自动旋转」开关，播着播着改了也跟着变
    LaunchedEffect(Unit) {
        while (true) {
            syncBars()
            val auto = autoRotateOn()
            if (auto != autoRot) {
                autoRot = auto
                activity?.requestedOrientation = when {
                    auto -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
                    fullscreen -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    else -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                }
            }
            delay(1000)
        }
    }

    val player = remember {
        val renderers = DefaultRenderersFactory(context).setEnableDecoderFallback(true)
        ExoPlayer.Builder(context, renderers).build().apply {
            playWhenReady = true
            setPlaybackSpeed(speed)
            addListener(object : Player.Listener {
                override fun onVideoSizeChanged(size: VideoSize) {
                    if (size.height > 0) {
                        val a = size.width * size.pixelWidthHeightRatio / size.height
                        if (a > 0.3f && a < 2.6f) vAspect = a
                    }
                }

                override fun onPlaybackStateChanged(state: Int) {
                    buffering = state == Player.STATE_BUFFERING
                }

                override fun onIsPlayingChanged(isPlayingNow: Boolean) {
                    playing = isPlayingNow
                }
            })
        }
    }
    DisposableEffect(player) {
        // 标记「AI 剧场播放页开着」：退桌面时主界面据此决定留不留岛、要不要按住播放
        com.lihuan.bili.AppController.aiOpen = true
        onDispose {
            com.lihuan.bili.AppController.aiOpen = false
            // 先让会话从这只播放器上摘下来，再 release：否则前台服务会挂在尸体上
            runCatching { PlayerHolder.releaseBackgroundPlayer(player) }
            player.release()
        }
    }
    // 选了倍速立刻生效（换集时播放器不会重置速度，新集沿用同一档）；长按 2 倍优先
    LaunchedEffect(player, speed, boost) {
        runCatching { player.setPlaybackSpeed(if (boost) 2f else speed) }
    }
    BackHandler { onClose() }

    // 同一部剧来回翻集时地址不用重复取：红果对匿名设备比较抠，取一次就记一次
    val infoCache = remember { mutableMapOf<String, HongguoAi.PlayInfo>() }

    // 画面解不出来（只剩声音）时自动降一档重试，别让用户干等
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                val lower = curHeights.filter { it < curHeight }.maxOrNull()
                if (curHeight >= 1080 && lower != null) {
                    preferHeight = lower
                    retryTick++
                    Toast.makeText(context, "1080P 这集画面解不出来，已自动切到 ${lower}P", Toast.LENGTH_SHORT).show()
                } else {
                    loading = false
                    err = "这一集画面解不出来（${error.errorCodeName}），换一集或稍后再试"
                }
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    // 换集：取播放地址 -> 起流（moov 到就开播，后面边下边解）
    // ★ 25.63.86：清晰度也进 key —— 选了新档当场重取地址重起流
    LaunchedEffect(index, episodes, retryTick, userQuality) {
        val ep = episodes.getOrNull(index) ?: return@LaunchedEffect
        val sid = seriesId.ifBlank { "ai" }
        // 换集/降档重试之前，先把上一集播到哪存下来
        if (curEpId.isNotBlank() && position > 1000L && duration > 0 && position < duration - 3000) {
            HongguoLocal.savePosition(context, sid, curEpId, position)
        }
        curEpId = ep.id
        err = null
        loading = true
        vAspect = 16f / 9f
        position = 0L
        duration = 0L
        runCatching { player.stop() }
        stream?.cancel()
        stream = null
        try {
            val prefer = preferHeight ?: userQuality.takeIf { it > 0 }
            // 取地址 + 等 moov 都是网络活，别在主线程上等
            val (s, info) = withContext(Dispatchers.IO) {
                val cacheKey = ep.id + "@" + (prefer ?: 0)
                val info = infoCache[cacheKey] ?: HongguoAi.playInfo(context, ep.id, prefer)
                    .also { infoCache[cacheKey] = it }
                if (info.url.isBlank()) throw IllegalStateException("红果没给这一集的播放地址")
                if (info.protected && info.keyHex.isNullOrBlank()) {
                    throw IllegalStateException("这一集红果没给内容密钥")
                }
                val s = HongguoStream.open(context, ep.id, info.url, info.keyHex).also {
                    it.start(scope)
                    it.awaitReady()
                }
                s to info
            }
            curHeight = info.height
            curHeights = info.heights
            stream = s
            // 媒体项带上剧名/集号：退后台后媒体卡（灵动岛/实况窗）要显示这一集，
            // 只挂一个 file:// 地址的话系统那边是空白标题
            val label = "$dramaTitle · 第${ep.number}集"
            val item = MediaItem.Builder()
                .setUri(Uri.fromFile(s.file))
                .setMediaId(seriesId.ifBlank { "ai" } + ":" + ep.id)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(label)
                        .setArtist(dramaTitle.ifBlank { "AI 剧" })
                        .apply {
                            if (cover.isNotBlank()) setArtworkUri(Uri.parse(cover))
                        }
                        .build()
                )
                .build()
            val source = ProgressiveMediaSource.Factory(HongguoStreamDataSourceFactory(s))
                .createMediaSource(item)
            // 起播前先把别处的视频/直播/圆球/竖屏全部按住：同一时刻只留 AI 这一路出声
            runCatching { PlayerHolder.silenceOthers(player) }
            player.setMediaSource(source)
            player.prepare()
            player.play()
            // 续播：上次看到第几秒就接着播；换了一集则这份记录是空的，照旧从头开始
            val savedMs = HongguoLocal.progressMs(context, sid, ep.id)
            if (savedMs >= 1000L) {
                runCatching { player.seekTo(savedMs) }
                position = savedMs
            }
            loading = false
            // 交给前台服务：开了「后台播放」就能退桌面继续播，媒体卡/灵动岛也才有内容可显示
            runCatching {
                PlayerHolder.setBackgroundPlayer(player, "", dramaTitle.ifBlank { "AI 剧" })
                PlayerHolder.ensureServiceAlive()
                PlayerHolder.syncMediaSession()
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            loading = false
            err = e.message ?: "这一集没播起来"
        }
    }

    // 预取下一集：起播后立刻动手（1080p 一路也就 90KB/s 左右，不会把当前集拖慢），
    // 这样上滑换集时下一集已经在下甚至 moov 已就绪，基本就是秒开
    LaunchedEffect(index, stream, retryTick) {
        if (stream == null) return@LaunchedEffect
        val next = episodes.getOrNull(index + 1) ?: return@LaunchedEffect
        delay(350)
        withContext(Dispatchers.IO) {
            runCatching {
                val prefer = preferHeight ?: userQuality.takeIf { it > 0 }
                val cacheKey = next.id + "@" + (prefer ?: 0)
                val info = infoCache[cacheKey] ?: HongguoAi.playInfo(context, next.id, prefer)
                    .also { infoCache[cacheKey] = it }
                if (info.url.isNotBlank()) {
                    HongguoStream.open(context, next.id, info.url, info.keyHex).start(scope)
                }
            }
        }
    }

    LaunchedEffect(player) {
        var handledEnd = false
        while (true) {
            position = runCatching { player.currentPosition }.getOrDefault(0L).coerceAtLeast(0L)
            val d = runCatching { player.duration }.getOrDefault(0L)
            duration = if (d > 0) d else 0L
            bufferPct = stream?.progress ?: 0
            // 每 1.5 秒把进度记一次：正常退页、被杀进程，下次进这部剧都能从这一秒接上
            val now = System.currentTimeMillis()
            if (curEpId.isNotBlank() && position > 1000L && duration > 0 &&
                position < duration - 3000 && now - lastPosSave > 1500
            ) {
                lastPosSave = now
                HongguoLocal.savePosition(
                    context,
                    seriesId.ifBlank { "ai" },
                    curEpId,
                    position,
                )
            }
            val ended = player.playbackState == Player.STATE_ENDED
            if (ended && !handledEnd) {
                handledEnd = true
                // 这一集看完了：把进度清掉，下次点这集从头看
                if (curEpId.isNotBlank()) {
                    HongguoLocal.clearPosition(context, seriesId.ifBlank { "ai" }, curEpId)
                }
                // 播完自动下一集，最后一集就停在结尾；不管横竖屏都保持净屏，不弹控制条
                if (index + 1 < episodes.size) {
                    index += 1
                }
            }
            if (!ended) handledEnd = false
            delay(300)
        }
    }

    LaunchedEffect(Unit) {
        delay(2600)
        hintVisible = false
    }

    val screenHeightPx = with(LocalDensity.current) {
        LocalConfiguration.current.screenHeightDp.dp.toPx()
    }
    val threshold = screenHeightPx * 0.10f
    var dragY by remember { mutableFloatStateOf(0f) }
    // 左右滑快进快退：累计横向位移 + 起手时的那一秒（松手按它加上位移算落点）
    var dragX by remember { mutableFloatStateOf(0f) }
    var dragSeekFrom by remember { mutableFloatStateOf(0f) }
    var dragSeekTo by remember { mutableFloatStateOf(0f) }
    // 亮度/音量滑动是相对增量：记一下起手时的值，别叠加到抖动里去
    var brightFrom by remember { mutableFloatStateOf(0f) }
    var volumeFrom by remember { mutableFloatStateOf(0f) }
    var dragHint by remember { mutableStateOf<String?>(null) }
    // 松手后的收尾动画（滑走换集 / 不够阈值回弹），新的一次拖动会把它掐掉
    var settleJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    // 全屏手势：左边上下滑调亮度、右边上下滑调音量、中间切上下集（跟视频页同一套做法）
    val audioMgr = remember {
        context.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
    }
    var volumeFrac by remember {
        mutableFloatStateOf(
            runCatching {
                val max = audioMgr.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
                if (max > 0) audioMgr.getStreamVolume(android.media.AudioManager.STREAM_MUSIC).toFloat() / max
                else 0.5f
            }.getOrDefault(0.5f)
        )
    }
    var brightFrac by remember {
        mutableFloatStateOf(
            runCatching {
                android.provider.Settings.System.getInt(
                    context.contentResolver,
                    android.provider.Settings.System.SCREEN_BRIGHTNESS,
                    128,
                ) / 255f
            }.getOrDefault(0.5f).coerceIn(0.02f, 1f)
        )
    }
    // 全屏手势锁：锁上以后滑动/点击视频都不响应；点一下屏幕只把「锁」本身叫出来，
    // 控制条不跟着弹，仍然是锁着的，得再点一下锁才解开
    var gestureLocked by remember { mutableStateOf(false) }
    var lockPeek by remember { mutableStateOf(false) }

    fun applyBrightness(f: Float) {
        val w = dialogWindow ?: activity?.window ?: return
        val a = w.attributes
        a.screenBrightness = f
        w.attributes = a
    }

    // 退回竖屏自动解锁，免得下次全屏进来滑不动
    LaunchedEffect(fullscreen) {
        if (!fullscreen) {
            gestureLocked = false
            lockPeek = false
            dragHint = null
        }
    }
    // 音量/亮度提示条松手后自己收
    LaunchedEffect(dragHint) {
        val h = dragHint
        if (h != null && (h.startsWith("音量") || h.startsWith("亮度"))) {
            delay(900)
            if (dragHint == h) dragHint = null
        }
    }

    fun go(delta: Int) {
        val next = index + delta
        if (next in episodes.indices) {
            index = next
            // 全屏换集保持净屏，不弹控制条
            if (!fullscreen) chrome = true
        }
    }

    fun canGo(delta: Int): Boolean = index + delta in episodes.indices

    /**
     * 松手动画：够阈值就整块滑出屏幕 -> 换集 -> 新的一屏从反方向滑进来；
     * 不够阈值就弹簧回位。对齐竖屏 feed 那种「内容跟着手指走」的手感。
     */
    fun settleSwipe(delta: Int) {
        settleJob?.cancel()
        settleJob = scope.launch {
            if (delta == 0 || !canGo(delta)) {
                animate(
                    initialValue = dragY,
                    targetValue = 0f,
                    animationSpec = spring(
                        dampingRatio = 0.85f,
                        stiffness = androidx.compose.animation.core.Spring.StiffnessLow,
                    ),
                ) { v, _ -> dragY = v }
                return@launch
            }
            val out = if (delta > 0) -screenHeightPx else screenHeightPx
            animate(
                initialValue = dragY,
                targetValue = out,
                animationSpec = tween(150, easing = androidx.compose.animation.core.FastOutLinearInEasing),
            ) { v, _ -> dragY = v }
            go(delta)
            dragY = -out
            animate(
                initialValue = dragY,
                targetValue = 0f,
                animationSpec = tween(230, easing = androidx.compose.animation.core.LinearOutSlowInEasing),
            ) { v, _ -> dragY = v }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        // 竖屏时画面上下留黑边：长按 2 倍的提示放到画面上方那片黑边里，不压画面
        val videoTop = if (fullscreen) 0.dp else
            ((maxHeight - maxWidth / vAspect.coerceIn(0.35f, 2.4f)) / 2f).coerceAtLeast(0.dp)

        // 视频按真实比例铺满宽度，上下滑的时候整块跟着手指走，滑动时略微淡出
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationY = dragY
                    alpha = 1f - (kotlin.math.abs(dragY) / screenHeightPx * 0.3f).coerceIn(0f, 0.3f)
                },
            contentAlignment = Alignment.Center,
        ) {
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
                update = { view ->
                    view.player = player
                    view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                },
                modifier = Modifier
                    .then(
                        if (fullscreen) Modifier.fillMaxSize()
                        else Modifier.fillMaxWidth().aspectRatio(vAspect.coerceIn(0.35f, 2.4f)),
                    ),
            )
        }

        // 状态栏正常露出来：顶部按状态栏高度垫一条纯黑，时间/网速/电量白图标就压在这条上，
        // 不会糊在磨砂封面上看着像没有状态栏
        if (!fullscreen) {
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

        // 顶部不再铺黑色渐变：全屏时那条就是用户说的"阴影"，画面边缘要干净

        // 手势层：竖屏上下滑换集；全屏照视频页的做法，左边上下滑亮度、右边上下滑音量、
        // 中间上下滑切上下集；手势锁上以后整层不响应
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(fullscreen, gestureLocked, index, episodes.size) {
                    if (gestureLocked) return@pointerInput
                    if (fullscreen) {
                        var mode = 0
                        var startX = 0f
                        var accY = 0f
                        var accX = 0f
                        detectDragGestures(
                            onDragStart = { o ->
                                mode = 0
                                startX = o.x
                                accY = 0f
                                accX = 0f
                                settleJob?.cancel()
                                dragY = 0f
                            },
                            onDrag = { change, amount ->
                                if (mode == 0) {
                                    val w = size.width.toFloat()
                                    val vertical = kotlin.math.abs(amount.y) > kotlin.math.abs(amount.x)
                                    mode = when {
                                        // 左右滑：快进 / 快退（横竖屏都要）
                                        !vertical -> 4
                                        startX < w * 0.4f -> 2
                                        startX > w * 0.6f -> 1
                                        else -> 3
                                    }
                                    when (mode) {
                                        4 -> {
                                            dragX = 0f
                                            dragSeekFrom = position.toFloat()
                                        }
                                        2 -> brightFrom = brightFrac
                                        1 -> volumeFrom = volumeFrac
                                    }
                                }
                                change.consume()
                                accY += amount.y
                                accX += amount.x
                                when (mode) {
                                    1 -> {
                                        volumeFrac = (volumeFrom - amount.y / size.height).coerceIn(0f, 1f)
                                        runCatching {
                                            audioMgr.setStreamVolume(
                                                android.media.AudioManager.STREAM_MUSIC,
                                                (volumeFrac * audioMgr.getStreamMaxVolume(
                                                    android.media.AudioManager.STREAM_MUSIC
                                                )).toInt(),
                                                0,
                                            )
                                        }
                                        dragHint = "音量 ${(volumeFrac * 100).toInt()}%"
                                    }
                                    2 -> {
                                        brightFrac = (brightFrom - amount.y / size.height).coerceIn(0.02f, 1f)
                                        applyBrightness(brightFrac)
                                        dragHint = "亮度 ${(brightFrac * 100).toInt()}%"
                                    }
                                    4 -> {
                                        dragX += amount.x
                                        val w = size.width.toFloat().coerceAtLeast(1f)
                                        // 满屏宽度 ≈ 60 秒：想跳多远就拖多远，手不用抬
                                        val delta = (dragX / w * 60_000f).toLong()
                                        var t = (dragSeekFrom.toLong() + delta).coerceAtLeast(0L)
                                        if (duration > 0) t = t.coerceAtMost(duration)
                                        dragSeekTo = t.toFloat()
                                        dragHint = (if (delta >= 0) "快进 " else "快退 ") +
                                            "${kotlin.math.abs(delta / 1000)} 秒   ${mmss(t)} / ${mmss(duration)}"
                                    }
                                    else -> dragHint = when {
                                        accY < -threshold -> "松开看下一集"
                                        accY > threshold -> "松开看上一集"
                                        else -> "上下滑切换上下集"
                                    }
                                }
                            },
                            onDragEnd = {
                                if (mode == 3) {
                                    when {
                                        accY < -threshold -> go(1)
                                        accY > threshold -> go(-1)
                                    }
                                }
                                if (mode == 4) {
                                    // 松手才真跳：拖动过程中一直跳会反复起播、卡成 PPT
                                    val t = dragSeekTo.toLong()
                                    runCatching { player.seekTo(t) }
                                    position = t
                                    scope.launch {
                                        kotlinx.coroutines.delay(650)
                                        dragHint = null
                                    }
                                } else {
                                    dragHint = null
                                }
                                mode = 0
                                accY = 0f
                                accX = 0f
                                dragX = 0f
                            },
                            onDragCancel = {
                                if (mode == 3 && kotlin.math.abs(accY) < threshold) dragHint = null
                                else if (mode != 4) dragHint = null
                                mode = 0
                                accY = 0f
                                accX = 0f
                                dragX = 0f
                            },
                        )
                    } else {
                        // 竖屏：上下滑换集，左右滑快进快退（用户要的「手指拉动屏幕快进快退」）
                        var mode = 0
                        detectDragGestures(
                            onDragStart = {
                                settleJob?.cancel()
                                dragY = 0f
                                mode = 0
                            },
                            onDrag = { change, amount ->
                                if (mode == 0) {
                                    val vertical = kotlin.math.abs(amount.y) >= kotlin.math.abs(amount.x)
                                    mode = if (vertical) 3 else 4
                                    if (mode == 4) {
                                        dragX = 0f
                                        dragSeekFrom = position.toFloat()
                                    }
                                }
                                change.consume()
                                if (mode == 4) {
                                    dragX += amount.x
                                    val w = size.width.toFloat().coerceAtLeast(1f)
                                    val delta = (dragX / w * 60_000f).toLong()
                                    var t = (dragSeekFrom.toLong() + delta).coerceAtLeast(0L)
                                    if (duration > 0) t = t.coerceAtMost(duration)
                                    dragSeekTo = t.toFloat()
                                    dragHint = (if (delta >= 0) "快进 " else "快退 ") +
                                        "${kotlin.math.abs(delta / 1000)} 秒   ${mmss(t)} / ${mmss(duration)}"
                                } else {
                                    dragY += amount.y
                                }
                            },
                            onDragCancel = {
                                dragHint = null
                                dragX = 0f
                                mode = 0
                                settleSwipe(0)
                            },
                            onDragEnd = {
                                if (mode == 4) {
                                    val t = dragSeekTo.toLong()
                                    runCatching { player.seekTo(t) }
                                    position = t
                                    scope.launch {
                                        kotlinx.coroutines.delay(650)
                                        dragHint = null
                                    }
                                } else {
                                    val dy = dragY
                                    dragHint = null
                                    when {
                                        dy < -threshold -> settleSwipe(1)
                                        dy > threshold -> settleSwipe(-1)
                                        else -> settleSwipe(0)
                                    }
                                }
                                dragX = 0f
                                mode = 0
                            },
                        )
                    }
                }
                .pointerInput(gestureLocked) {
                    detectTapGestures(
                        // 按住 0.4 秒进 2 倍速，松手回到原档；锁屏状态不加速
                        onPress = {
                            if (!gestureLocked) {
                                val releasedEarly = kotlinx.coroutines.withTimeoutOrNull(400L) {
                                    tryAwaitRelease()
                                }
                                if (releasedEarly == null) {
                                    boost = true
                                    boostTouchAt = System.currentTimeMillis()
                                    tryAwaitRelease()
                                    boost = false
                                }
                            }
                        },
                        // 锁着的时候点屏幕只唤出小锁，不惊动控制条；解锁状态才正常显隐
                        onTap = {
                            if (gestureLocked) {
                                lockPeek = !lockPeek
                            } else if (System.currentTimeMillis() - boostTouchAt > 350L) {
                                chrome = !chrome
                            }
                        },
                        onDoubleTap = {
                            if (!gestureLocked) {
                                if (player.playbackState == Player.STATE_ENDED) {
                                    player.seekTo(0)
                                    player.play()
                                } else if (player.isPlaying) {
                                    player.pause()
                                } else {
                                    player.play()
                                }
                            }
                        },
                    )
                },
        )

        // 拖动时给个明确反馈，不然容易以为滑不动
        dragHint?.let { t ->
            BasicText(
                t,
                style = AppText.normal(12.5f).copy(color = Color.White),
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(50))
                    .background(Color(0x99000000))
                    .padding(horizontal = 14.dp, vertical = 7.dp),
            )
        }

        // 长按 2 倍速：提示放在画面上方的黑边里，不遮视频
        if (boost) {
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(
                        top = if (fullscreen) 74.dp
                        else (videoTop - 32.dp).coerceAtLeast(52.dp),
                    )
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xB3000000))
                    .padding(horizontal = 14.dp, vertical = 7.dp),
            ) {
                BasicText(
                    "2 倍速播放中 · 松手恢复",
                    style = AppText.normal(12f).copy(
                        color = Color.White,
                        fontWeight = FontWeight.Medium,
                    ),
                )
            }
        }

        // 全屏右边的小锁：锁上后自己藏起来，只留纯视频；点一下屏幕只把锁叫出来（仍是锁着），
        // 再点一下锁才真正解开并恢复控制条
        if (fullscreen && (chrome || (gestureLocked && lockPeek))) {
            Box(
                Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 12.dp)
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(if (gestureLocked) Color(0xCC000000) else Color(0x55000000))
                    .clickable {
                        com.lihuan.bili.ui.components.Haptics.tick()
                        gestureLocked = !gestureLocked
                        lockPeek = false
                        if (gestureLocked) {
                            chrome = false
                            epPanelOpen = false
                            speedPanel = false
                        } else {
                            chrome = true
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.size(18.dp)) {
                    val w = size.width
                    val h = size.height
                    val bodyTop = h * 0.46f
                    drawRoundRect(
                        color = Color.White,
                        topLeft = Offset(w * 0.18f, bodyTop),
                        size = Size(w * 0.64f, h * 0.44f),
                        cornerRadius = CornerRadius(w * 0.12f),
                    )
                    drawArc(
                        color = Color.White,
                        startAngle = if (gestureLocked) 180f else 200f,
                        sweepAngle = if (gestureLocked) 180f else 130f,
                        useCenter = false,
                        topLeft = Offset(w * 0.24f, h * 0.10f),
                        size = Size(w * 0.52f, h * 0.62f),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = w * 0.10f),
                    )
                }
            }
        }

        // 不要整条顶栏了：标题/集数压到状态栏上会撞图标，只留 ✕ 和两个小胶囊，整体让到状态栏下面
        if (chrome) Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .padding(top = if (fullscreen) 30.dp else 44.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color(0x66000000))
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                BasicText("✕", style = AppText.normal(16f).copy(color = Color.White))
            }
            Spacer(Modifier.weight(1f))
            // ★ 25.63.86：倍速/全屏/清晰度全部搬到下方工具栏（选集左边），顶栏只留一个 ✕
        }

        // 底部：进度 + 播放/暂停 + 集号横条（全屏也保留进度，只是不显示集号）
        if (chrome) Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .background(
                    Brush.verticalGradient(
                        0f to Color(0x00000000),
                        0.25f to Color(0xCC000000),
                        1f to Color(0xF2000000),
                    )
                )
                .padding(horizontal = 14.dp)
                .padding(top = 30.dp, bottom = 14.dp),
        ) {
            if (!fullscreen && speedPanel) {
                SpeedChooser(speed) { v ->
                    speed = v
                    speedPrefs.edit().putFloat("speed", v).apply()
                }
                Spacer(Modifier.height(10.dp))
            }
            // ★ 25.63.86：清晰度档位条（竖屏在这块，全屏浮在下方，见后）
            if (!fullscreen && qualityPanel) {
                QualityChooser(
                    heights = curHeights,
                    cur = if (userQuality > 0) userQuality else curHeight,
                ) { v ->
                    userQuality = v
                    speedPrefs.edit().putInt("quality", v).apply()
                }
                Spacer(Modifier.height(10.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 播放/暂停：直接接管这只播放器，和进度条同一行
                Box(
                    Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .clickable {
                            if (player.isPlaying) player.pause() else player.play()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    PlayPauseGlyph(playing, Modifier.size(14.dp))
                }
                BasicText(
                    mmss(position),
                    style = AppText.normal(11f).copy(color = Color(0xE6FFFFFF)),
                )
                val frac = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
                var barWidth by remember { mutableFloatStateOf(1f) }
                Box(
                    Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp)
                        .height(26.dp)
                        .onSizeChanged { barWidth = it.width.toFloat().coerceAtLeast(1f) }
                        .pointerInput(duration) {
                            detectTapGestures { off ->
                                if (duration > 0) {
                                    player.seekTo((off.x / barWidth * duration).toLong())
                                }
                            }
                        }
                        .pointerInput(duration) {
                            detectHorizontalDragGestures { change, _ ->
                                change.consume()
                                if (duration > 0) {
                                    player.seekTo((change.position.x / barWidth * duration).toLong())
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color(0x33FFFFFF)),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(frac)
                                .height(4.dp)
                                .clip(RoundedCornerShape(50))
                                .background(Color.White),
                        )
                    }
                }
                BasicText(
                    mmss(duration),
                    style = AppText.normal(11f).copy(color = Color(0xE6FFFFFF)),
                )
                // 全屏没有集号横条：给一个「选集」入口，点开是分区网格
                // ★ 25.63.86：倍速、清晰度也摆到「选集」左边，退出全屏跟在最后
                if (fullscreen) {
                    Spacer(Modifier.width(8.dp))
                    PlayerChip(
                        text = "倍速 " + speedLabel(speed),
                        on = speedPanel,
                        highlight = speed != 1f,
                    ) {
                        qualityPanel = false
                        speedPanel = !speedPanel
                    }
                    Spacer(Modifier.width(5.dp))
                    PlayerChip(
                        text = "清晰度",
                        on = qualityPanel,
                    ) {
                        speedPanel = false
                        qualityPanel = !qualityPanel
                    }
                    Spacer(Modifier.width(6.dp))
                    PlayerChip(text = "选集", on = epPanelOpen) { epPanelOpen = !epPanelOpen }
                    Spacer(Modifier.width(6.dp))
                    PlayerChip(text = "退出全屏", on = false) { setFull(false) }
                }
            }

            Spacer(Modifier.height(10.dp))
            if (!fullscreen) {
                // ★ 25.63.86：竖屏底部一行 = 集数 +（倍速 / 清晰度 / 全屏 / 选集）。
                //   以前倍速和全屏挂在右上角，点开画面时够不着，现在全收到底部一起。
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        "第 ${episodes.getOrNull(index)?.number ?: 1} 集 · 共 ${episodes.size} 集",
                        style = AppText.normal(11.5f).copy(color = Color(0xCCFFFFFF)),
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(6.dp))
                    PlayerChip(
                        text = "倍速 " + speedLabel(speed),
                        on = speedPanel,
                        highlight = speed != 1f,
                    ) {
                        qualityPanel = false
                        speedPanel = !speedPanel
                    }
                    Spacer(Modifier.width(5.dp))
                    PlayerChip(
                        // ★ 25.63.87：只写「清晰度」三个字。写「清晰度 自动 1080P」太占地方，
                        //   把最右边的「选集」挤出屏幕点不到；具体档位在弹出来的档位条里看。
                        text = "清晰度",
                        on = qualityPanel,
                    ) {
                        speedPanel = false
                        qualityPanel = !qualityPanel
                    }
                    Spacer(Modifier.width(6.dp))
                    PlayerChip(text = "全屏", on = false) { setFull(true) }
                    Spacer(Modifier.width(6.dp))
                    PlayerChip(text = "选集", on = epPanelOpen) { epPanelOpen = !epPanelOpen }
                }
            }

            if (hintVisible) {
                Spacer(Modifier.height(10.dp))
                BasicText(
                    "上滑看下一集 · 下滑看上一集",
                    style = AppText.normal(11.5f).copy(color = Color(0x99FFFFFF)),
                )
            }
        }

        // 选集面板：全屏是宽网格，竖屏改 6 列，点「选集」就弹出来
        if (epPanelOpen) {
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color(0xF20C0C0E))
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp)
                    .padding(top = 12.dp, bottom = 14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText(
                        "选集",
                        style = AppText.normal(13.5f).copy(
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                    Spacer(Modifier.width(8.dp))
                    BasicText(
                        "第 ${episodes.getOrNull(index)?.number ?: 1} 集",
                        style = AppText.normal(11.5f).copy(color = Color(0x99FFFFFF)),
                    )
                    Spacer(Modifier.weight(1f))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color(0x26FFFFFF))
                            .clickable { epPanelOpen = false }
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                    ) {
                        BasicText("收起", style = AppText.normal(11.5f).copy(color = Color.White))
                    }
                }
                Spacer(Modifier.height(10.dp))
                if (epRanges.size > 1) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(epRanges) { i, r ->
                            val on = i == rangeIdx
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (on) Color.White else Color(0x1FFFFFFF))
                                    .clickable { rangeIdx = i }
                                    .padding(horizontal = 12.dp, vertical = 5.dp),
                            ) {
                                BasicText(
                                    r.label,
                                    style = AppText.normal(11.5f).copy(
                                        color = if (on) Color(0xFF111111) else Color.White,
                                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                                    ),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = if (fullscreen) 230.dp else 300.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    val cols = if (fullscreen) 9 else 6
                    shownEps.chunked(cols).forEach { rowEps ->
                        Row(
                            Modifier.fillMaxWidth().padding(bottom = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            rowEps.forEach { item ->
                                val i = episodes.indexOf(item)
                                val current = i == index
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .height(34.dp)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(if (current) Color.White else Color(0x1FFFFFFF))
                                        .clickable {
                                            if (i != index) index = i
                                            epPanelOpen = false
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    BasicText(
                                        item.number.toString(),
                                        style = AppText.normal(12.5f).copy(
                                            color = if (current) Color(0xFF111111) else Color.White,
                                            fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                                        ),
                                    )
                                }
                            }
                            // 补空位，最后一行不会把格子撑得很宽
                            repeat(cols - rowEps.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        // 全屏时没有底部条，倍速档位单独浮在底下
        if (chrome && speedPanel && fullscreen) {
            SpeedChooser(
                speed,
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 18.dp),
            ) { v ->
                speed = v
                speedPrefs.edit().putFloat("speed", v).apply()
            }
        }
        // ★ 25.63.86：全屏下的清晰度档位条
        if (chrome && qualityPanel && fullscreen) {
            QualityChooser(
                heights = curHeights,
                cur = if (userQuality > 0) userQuality else curHeight,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 18.dp),
            ) { v ->
                userQuality = v
                speedPrefs.edit().putInt("quality", v).apply()
            }
        }

        // 不转圈：换集时停在上一帧/封面，等 moov 到手直接起播，慢也不打断观看
        if (bufferPct in 1..99 && stream == null) {
            BasicText(
                "缓冲 $bufferPct%",
                style = AppText.normal(11f).copy(color = Color(0xAAFFFFFF)),
                modifier = Modifier.align(Alignment.Center),
            )
        }

        val fail = err
        if (fail != null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0x99000000))
                    .clickable { },
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    Modifier
                        .fillMaxWidth(0.82f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF1C1C1E))
                        .padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    BasicText(
                        "这一集没播起来",
                        style = AppText.title(14f).copy(color = Color.White),
                    )
                    Spacer(Modifier.height(8.dp))
                    BasicText(
                        fail,
                        style = AppText.normal(12f).copy(color = Color(0xCCFFFFFF)),
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(50))
                                .background(Color(0x22FFFFFF))
                                .clickable(onClick = onClose)
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText("关闭", style = AppText.normal(13f).copy(color = Color.White))
                        }
                        Box(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(50))
                                .background(AppColors.accent)
                                .clickable {
                                    // 重试：让换集逻辑带着同一个 index 再跑一遍
                                    retryTick++
                                }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText("重试", style = AppText.normal(13f).copy(color = Color.White))
                        }
                    }
                }
            }
        }
    }
}

private val SPEEDS = listOf(0.5f, 1f, 1.25f, 1.5f, 2f, 2.5f, 3f)

private fun speedLabel(v: Float): String {
    val t = if (v == v.toInt().toFloat()) v.toInt().toString()
    else String.format(java.util.Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')
    return "${t}x"
}

/** 倍速档位条：当前档白底反色，点任意一档直接生效 */
@Composable
private fun SpeedChooser(
    current: Float,
    modifier: Modifier = Modifier,
    onPick: (Float) -> Unit,
) {
    Row(
        // 7 个档位在窄屏上放不下（3x 会被裁到屏幕外），所以整条可以横向滑动，
        // 初始停在当前档附近，保证 3x 一定点得到
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(50))
            .background(Color(0xE6101014))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        BasicText(
            "倍速",
            style = AppText.normal(11f).copy(color = Color(0x99FFFFFF)),
            modifier = Modifier.padding(horizontal = 2.dp),
        )
        SPEEDS.forEach { v ->
            val on = kotlin.math.abs(v - current) < 0.01f
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (on) Color.White else Color(0x1FFFFFFF))
                    .clickable { onPick(v) }
                    .padding(horizontal = 9.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    speedLabel(v),
                    style = AppText.normal(11f).copy(
                        color = if (on) Color(0xFF111111) else Color.White,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                )
            }
        }
    }
}

/** ★ 25.63.86：底部工具栏统一的小胶囊（倍速 / 清晰度 / 全屏 / 选集共用一套样式） */
@Composable
private fun PlayerChip(
    text: String,
    on: Boolean,
    highlight: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(
                when {
                    on -> Color.White
                    highlight -> AppColors.accent
                    else -> Color(0x26FFFFFF)
                }
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text,
            style = AppText.normal(11.5f).copy(
                color = if (on) Color(0xFF111111) else Color.White,
                fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
            ),
            maxLines = 1,
        )
    }
}

/** ★ 25.63.86：清晰度档位显示文案。0 = 自动，跟当前实际拿到的高度走 */
private fun qualityLabel(userQuality: Int, curHeight: Int): String = when {
    userQuality > 0 -> "${userQuality}P"
    curHeight > 0 -> "自动 ${curHeight}P"
    else -> "自动"
}

/**
 * ★ 25.63.86：清晰度档位条。可用档位来自红果这一集返回的 heights（一般 720/1080 两档），
 * 第一条永远是「自动」（让服务端挑最接近 1080P 的），后面才是具体高度。
 */
@Composable
private fun QualityChooser(
    heights: List<Int>,
    cur: Int,
    modifier: Modifier = Modifier,
    onPick: (Int) -> Unit,
) {
    val opts = buildList {
        add(0)
        heights.filter { it >= 480 }.distinct().sortedDescending().forEach { add(it) }
    }
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(50))
            .background(Color(0xE6101014))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        BasicText(
            "清晰度",
            style = AppText.normal(11f).copy(color = Color(0x99FFFFFF)),
            modifier = Modifier.padding(horizontal = 2.dp),
        )
        opts.forEach { h ->
            val on = if (h == 0) cur <= 0 else cur == h
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (on) Color.White else Color(0x1FFFFFFF))
                    .clickable { onPick(h) }
                    .padding(horizontal = 9.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    if (h == 0) "自动" else "${h}P",
                    style = AppText.normal(11f).copy(
                        color = if (on) Color(0xFF111111) else Color.White,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                )
            }
        }
    }
}

/** 进度条左边的播放/暂停图标：白色实心，不依赖字体里的符号 */
@Composable
private fun PlayPauseGlyph(playing: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        if (playing) {
            val barW = size.width * 0.22f
            val barH = size.height * 0.82f
            val top = (size.height - barH) / 2f
            drawRoundRect(
                color = Color.White,
                topLeft = Offset(size.width * 0.14f, top),
                size = Size(barW, barH),
                cornerRadius = CornerRadius(2f, 2f),
            )
            drawRoundRect(
                color = Color.White,
                topLeft = Offset(size.width * 0.60f, top),
                size = Size(barW, barH),
                cornerRadius = CornerRadius(2f, 2f),
            )
        } else {
            val p = Path().apply {
                moveTo(size.width * 0.18f, size.height * 0.06f)
                lineTo(size.width * 0.94f, size.height * 0.5f)
                lineTo(size.width * 0.18f, size.height * 0.94f)
                close()
            }
            drawPath(p, Color.White)
        }
    }
}

private fun mmss(ms: Long): String {
    if (ms <= 0) return "00:00"
    val total = ms / 1000
    val m = total / 60
    val s = total % 60
    return "%02d:%02d".format(m, s)
}

/** Compose 里拿宿主 Activity（转屏、藏系统栏用） */
internal fun android.content.Context.activityOrNull(): android.app.Activity? {
    var c: android.content.Context = this
    while (c is android.content.ContextWrapper) {
        if (c is android.app.Activity) return c
        c = c.baseContext
    }
    return null
}
