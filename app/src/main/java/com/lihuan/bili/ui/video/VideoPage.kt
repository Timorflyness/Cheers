package com.lihuan.bili.ui.video

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.widget.Toast
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.media.AudioManager
import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.clearText
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusable
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MonetizationOn
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.WatchLater
import com.lihuan.bili.ui.components.BiliIcons
import com.itos.coui.backdrop.couiBackdrop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.lihuan.bili.MainActivity
import com.lihuan.bili.AppController
import com.lihuan.bili.data.BiliApi
import com.lihuan.bili.data.Cdn
import com.lihuan.bili.data.DanmakuItem
import com.lihuan.bili.data.DownloadStore
import com.lihuan.bili.data.FollowStore
import com.lihuan.bili.data.Highlight
import com.lihuan.bili.data.PlaySource
import com.lihuan.bili.data.Reply
import com.lihuan.bili.data.Session
import com.lihuan.bili.data.Settings
import com.lihuan.bili.data.VideoDetail
import com.lihuan.bili.data.VideoItem
import com.lihuan.bili.player.PlaybackService
import com.lihuan.bili.player.PlayerHolder
import com.lihuan.bili.ui.CloseDuration
import com.lihuan.bili.ui.CloseEasing
import com.lihuan.bili.ui.DetailFontScale
import com.lihuan.bili.ui.NavGeo
import com.lihuan.bili.ui.OpenDuration
import com.lihuan.bili.ui.OpenEasing
import com.lihuan.bili.ui.components.AppIcon
import com.lihuan.bili.ui.components.CouiFeedCard
import com.lihuan.bili.ui.components.CoverCache
import com.lihuan.bili.ui.components.FeedImage
import com.lihuan.bili.ui.components.HintBox
import com.lihuan.bili.ui.components.LoadingRow
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import com.lihuan.bili.ui.components.formatDuration
import com.lihuan.bili.ui.components.formatCount
import com.lihuan.bili.ui.components.formatDate
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

private fun Context.findActivity(): Activity? {
    var ctx = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

private fun timeText(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

@Composable
fun VideoPage(
    bvid: String,
    onBack: () -> Unit,
    initialComment: Boolean = false,
    onOpenVideo: (String) -> Unit = {},
    /** 合集/分P 里换集：仍然算"同一条内容"，返回时不该被当成"又点开了一个新视频" */
    onSwitchEpisode: (String) -> Unit = onOpenVideo,
    onOpenUser: (Long, String, String) -> Unit = { _, _, _ -> },
    onOpenTag: (String) -> Unit = {},
    onOpenPortrait: (String, String) -> Unit = { _, _ -> },
    minimizeOnBack: Boolean = true,
    /** 从首页/推荐点进来的：如果这条是竖屏视频，自动进竖屏播放 */
    autoPortrait: Boolean = false,
    /** 平板/折叠屏右侧分栏：不做卡片展开动画、也不收圆球 */
    paneMode: Boolean = false,
    /** 分栏里点了全屏：由 AppRoot 把这一栏铺满整窗 */
    paneFull: Boolean = false,
    onPaneFull: (Boolean) -> Unit = {},
    /** 收回动画进行中：外面那层"挡住所有点击"的壳要跟着松开，否则动画卡住时整屏点不动 */
    onClosingChange: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    // ★ 25.47：评论区点头像/名字要走这一页的「进空间」通道
    if (ReplyNav.open !== onOpenUser) ReplyNav.open = onOpenUser
    val activity = remember(context) { context.findActivity() as? MainActivity }
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    // 点全屏只发转屏请求，布局等窗口真的转过去再切（见下面 fullscreen）
    // 分栏里的是「详情」，不是全屏；只有用户点了全屏（分栏铺满整窗）或单页横屏才算全屏
    // 单页：舞台只跟着「窗口真的转过去」切换。以前点按钮就先切全屏舞台，窗口还在竖屏，
    // 这一帧横屏布局塞在竖屏窗口里（视频挤成一个小角、其余全黑），就是转全屏那下"闪"；
    // 退出时同理，横屏舞台一直留到真的转回竖屏，转屏过程中不会闪出竖屏详情页的白面板。
    val fullscreen = if (paneMode) paneFull else isLandscape
    // 竖屏：状态栏那一条直接用画面顶部的颜色，不再是一条和视频无关的页面底色
    var videoTexture by remember { mutableStateOf<android.view.TextureView?>(null) }
    // 全屏/竖屏共用同一个 PlayerView：切方向时旧视图拆掉、新视图重建会让 Surface 断一下，
    // 转屏瞬间出两帧纯黑；复用同一视图，只换父容器、窗口附着不变，画面不中断
    val sharedPlayerView = remember { mutableStateOf<PlayerView?>(null) }
    // 状态栏坐在页面底色上：浅色主题给深色图标，深色主题和横屏给白图标
    val appDark = com.lihuan.bili.ui.theme.LocalAppDark.current
    DisposableEffect(activity, isLandscape, appDark) {
        val win = activity?.window
        val view = win?.decorView
        val controller = if (win != null && view != null) {
            androidx.core.view.WindowCompat.getInsetsController(win, view)
        } else null
        // 状态栏统一按黑色处理：白图标，不再跟着画面取样换色
        controller?.isAppearanceLightStatusBars = false
        onDispose { }
    }

    // 视频页窗口底色铺黑：转屏、进出全屏时系统重排的那几帧不会先闪一块白
    val restoreBg = remember(activity) {
        activity?.window?.decorView?.background
            ?: android.graphics.drawable.ColorDrawable(0xFF000000.toInt())
    }
    DisposableEffect(activity) {
        val win = activity?.window
        win?.decorView?.setBackgroundColor(0xFF000000.toInt())
        onDispose {
            win?.decorView?.background = restoreBg
            // 离开视频页要把状态栏图标交还给主题：留着白图标压在白底首页上，
            // 就是返回后那半秒「顶部看不清」的来源
            if (win != null) {
                androidx.core.view.WindowCompat.getInsetsController(win, win.decorView)
                    .isAppearanceLightStatusBars = !appDark
            }
        }
    }

    var detail by remember { mutableStateOf<VideoDetail?>(null) }
    var source by remember { mutableStateOf<PlaySource?>(null) }
    // 这条是不是在读本地缓存（离线文件 / 用户目录里的文档）：本地播放没有 qualities，
    // 不能让「暂无法获取播放地址」的提示盖在正常播放的画面上
    var offline by remember { mutableStateOf(false) }
    var danmaku by remember { mutableStateOf<List<DanmakuItem>>(emptyList()) }
    var replies by remember { mutableStateOf<List<Reply>>(emptyList()) }
    var pendingRoots by remember { mutableStateOf<List<Reply>>(emptyList()) }
    var pendingChildren by remember { mutableStateOf<Map<Long, List<Reply>>>(emptyMap()) }
    var related by remember { mutableStateOf<List<VideoItem>>(emptyList()) }
    // 官方「分段」：player/wbi/v2 的 view_points，按 cid 走，换集要重新拉
    var chapters by remember { mutableStateOf<List<com.lihuan.bili.data.BiliApi.Chapter>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    // 真正播响过一次之后就不许再"自动补 play"：用户手动暂停 / 拖进度 / 切后台时
    // 播放器会给出一串 READY，被兜底逻辑当成"没带起播放意图"又拉起来，暂停键就白按了
    var everPlayed by remember { mutableStateOf(false) }
    // 正在缓冲：网络慢时中间要给转圈，而不是一个大暂停键 + 黑屏
    var buffering by remember(bvid) { mutableStateOf(false) }
    // 从圆球点回来时播放器里已经载着同一条视频，第一帧早就画过了；
    // 直接按这个状态初始化，避免先渲染一帧封面再被 effect 收掉。
    val loadedAtStart = remember(bvid) {
        PlayerHolder.detail?.bvid == bvid && PlayerHolder.player().currentPosition > 0L
    }
    var videoReady by remember(bvid) { mutableStateOf(loadedAtStart) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    // CC 字幕：这条视频的字幕轨与正文，开关在三点菜单里
    var subTracks by remember(bvid) { mutableStateOf<List<BiliApi.SubtitleTrack>>(emptyList()) }
    var subCues by remember(bvid) { mutableStateOf<List<BiliApi.SubtitleCue>>(emptyList()) }
    var subLabel by remember(bvid) { mutableStateOf("") }
    // 选中的是第几条轨；-1 = 还没选（只有一条轨会自动选，多语言要用户自己挑）
    var subTrackIndex by remember(bvid) { mutableIntStateOf(-1) }
    // 轨列表是否已经拉过一轮：没拉完之前不能说「无字幕」
    var subChecked by remember(bvid) { mutableStateOf(false) }
    // 字幕要跟着播放器走，1s 的播放器回调太粗，开字幕时单独按 70ms 取进度
    var subPos by remember { mutableLongStateOf(0L) }
    // 全屏只由「屏幕真的转成横屏」决定，不再先切布局再转屏：以前点全屏按钮会先把竖屏
    // 页面拉成整屏黑底，紧接着系统才转屏，中间那一帧就是用户看到的"闪一下"。
    // 0 = 跟随系统旋转，1 = 请求横屏（点了全屏按钮），2 = 请求竖屏（退出全屏）
    // 设置里开了「点开视频直接全屏播放」：进页面就请求横屏。这里只发转屏请求、不提前切成
    // 全屏舞台，否则竖屏那几帧里会塞进一套横屏布局；等系统真转过来 fullscreen 自然成立
    var fsRequest by remember(bvid) {
        mutableIntStateOf(if (Settings.autoFullscreen && !paneMode) 1 else 0)
    }
    // 分栏（平板/折叠屏）里点全屏：把播放页铺满整窗；单页仍走旋转
    val enterFullscreen: () -> Unit = {
        if (paneMode) {
            onPaneFull(true)
            if (!isLandscape) fsRequest = 1
        } else {
            com.lihuan.bili.AppController.coverFromPx = 0
            fsRequest = 1
        }
    }
    val exitFullscreen: () -> Unit = {
        com.lihuan.bili.AppController.coverFromPx = 0
        if (paneMode) {
            onPaneFull(false)
            fsRequest = 0
        } else {
            fsRequest = 2
        }
    }
    /** 右侧那把锁：锁上之后整块画面不响应点击，方向也钉死 */
    var locked by remember { mutableStateOf(false) }
    // 从「收到回复」点进来时带着 rpid / 一楼 id：先把评论页切出来，再滚到那条评论
    val jumpComment = remember(bvid) {
        com.lihuan.bili.AppController.pendingComment
            .also { com.lihuan.bili.AppController.pendingComment = null }
            ?: (0L to 0L)
    }
    var tab by remember {
        mutableIntStateOf(if (initialComment || jumpComment.first > 0L) 1 else 0)
    }
    var swipeX by remember { mutableFloatStateOf(0f) }
    var commentSort by remember {
        // ★ 25.13：默认排序交给设置。设置里选「按热度」就是 1，否则按时间（2）。
        // 不记住上一次在页面里的临时切换 —— 每次进来都按设置来
        mutableIntStateOf(if (com.lihuan.bili.data.Settings.cmtSortDefault == 1) 1 else 2)
    }
    // 真正用于翻页的排序：1=热度（合并重排），2=时间
    var replySort by remember { mutableIntStateOf(1) }
    // 热度序每次往前挖的页数，滚到底再加两页重新排
    var hotDepth by remember { mutableIntStateOf(3) }
    var commentTick by remember { mutableIntStateOf(0) }
    var replyNext by remember { mutableIntStateOf(0) }
    var replyEnd by remember { mutableStateOf(true) }
    var replyLoading by remember { mutableStateOf(false) }
    var repliesLoading by remember { mutableStateOf(false) }
    var liked by remember { mutableStateOf(false) }
    var disliked by remember { mutableStateOf(false) }
    var favoured by remember { mutableStateOf(false) }
    var coins by remember { mutableIntStateOf(0) }
    var coined by remember { mutableStateOf(false) }
    var likeCount by remember { mutableLongStateOf(0L) }
    var coinCount by remember { mutableLongStateOf(0L) }
    var favCount by remember { mutableLongStateOf(0L) }
    var shareCount by remember { mutableLongStateOf(0L) }
    // 分享图：生成好先弹预览，用户点「分享」再走系统面板
    var shareCardFile by remember { mutableStateOf<java.io.File?>(null) }
    var shareCardBusy by remember { mutableStateOf(false) }
    // 点赞/投币/收藏的小弹跳：各自记一个 tick，谁变谁弹
    var likePulse by remember { mutableIntStateOf(0) }
    var coinPulse by remember { mutableIntStateOf(0) }
    var favPulse by remember { mutableIntStateOf(0) }
    var tripleTip by remember { mutableStateOf(false) }
    // 播放结束自动接下一条：endTick 变化才开始倒计时，取消就把它清零
    var endedTick by remember { mutableIntStateOf(0) }
    var autoNextLeft by remember { mutableIntStateOf(0) }
    // 完结卡（22.66）：这一条真的播完了就盖一张夜色小卡，有下一条就在里面倒计时
    var videoEnded by remember { mutableStateOf(false) }
    var endCardDismissed by remember { mutableStateOf(false) }
    // 卡上点「现在就播下一个」：把剩下的等待直接跳过
    var nextNow by remember { mutableStateOf(false) }
    // 播完那一刻先把锁解掉：完结卡要能被点，锁屏遮罩不能压在它上面吞点击
    LaunchedEffect(videoEnded) {
        if (videoEnded) locked = false
    }
    // 黑胶模式（22.67）：三点菜单「黑胶听」开关，画面收成唱片只听声音
    var vinyl by remember { mutableStateOf(false) }
    // 点播放/暂停的统一入口：已经播完的话，先撤掉「6 秒自动接下一集」的倒计时，
    // 再由 PlayerHolder 从头重播（ExoPlayer 停在 ENDED 时单独 play() 不会回开头）
    val pressPlay: () -> Unit = {
        if (endedTick > 0 || autoNextLeft > 0) {
            endedTick = 0
            autoNextLeft = 0
        }
        // 从完结卡上点播放 / 双击：把卡收掉再从头放开
        videoEnded = false
        endCardDismissed = false
        PlayerHolder.togglePlay()
    }
    var reload by remember { mutableIntStateOf(0) }
    // 大会员片的试看提示只弹一次：重载/回到播放页不再重复糊屏幕
    var previewTipShown by remember { mutableStateOf(false) }
    // 番剧/影视：这一集所属整季的剧集列表，播放页里直接选集/自动下一集，不用退回详情页
    val pgcEpId = remember(bvid) { com.lihuan.bili.data.PgcCtx.epOf(bvid) }
    var pgcEpisodes by remember(bvid) {
        mutableStateOf<List<com.lihuan.bili.data.PgcEpisode>>(emptyList())
    }
    var pgcSeasonTitle by remember(bvid) { mutableStateOf("") }
    var showEpisodes by remember { mutableStateOf(false) }
    // 播放错误自动重试计数：首次错误自动重取一次流，仍失败才落失败态给手动重试
    var errRetry by remember { mutableIntStateOf(0) }
    // 起播看门狗的重试次数：取流成功、播放器却一直不出画面时自动换线重来
    var frameRetry by remember(bvid) { mutableIntStateOf(0) }
    // 「xx 人正在看」：官方是独立接口，进页面拉一次，之后每分钟刷一次
    var online by remember { mutableLongStateOf(0L) }
    var descExpanded by remember { mutableStateOf(false) }
    var tags by remember(bvid) { mutableStateOf<List<String>>(emptyList()) }
    var inWatchLater by remember { mutableStateOf(false) }
    // 分P/合集：partCid 非 0 表示在播的不是第一 P；进页面时优先续上次看到的那一 P
    // 只在进入这个视频时按历史定位一次；之后用户自己点分P 就听用户的
    var histApplied by remember(bvid) { androidx.compose.runtime.mutableStateOf(false) }
    var partCid by remember(bvid) {
        mutableLongStateOf(
            com.lihuan.bili.data.Prefs.long("last_cid_$bvid", 0L)
        )
    }
    var showParts by remember { mutableStateOf(false) }
    var showFav by remember { mutableStateOf(false) }
    // 缓存到本地：点的时候先选目录，再下进去
    val startLocalDownload = com.lihuan.bili.ui.components.rememberLocalDownloader()
    var showDanmakuInput by remember { mutableStateOf(false) }
    var localDanmaku by remember { mutableStateOf<List<DanmakuItem>>(emptyList()) }
    val scope = rememberCoroutineScope()

    // 封面主色当主题色（22.67）：详情回来或换封面就重新取一次，离开播放页把主题色还回去
    androidx.compose.runtime.LaunchedEffect(detail?.cover) {
        val cover = detail?.cover.orEmpty()
        if (cover.isNotBlank()) com.lihuan.bili.ui.theme.CoverTint.apply(context, cover, scope)
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { com.lihuan.bili.ui.theme.CoverTint.clear() }
    }

    // 评论行右边那两个小入口：考古（沙漏）和盲盒（骰子），和首页顶上那两个一个功能
    var digOpen by remember { mutableStateOf(false) }
    var digLoading by remember { mutableStateOf(false) }
    var digItem by remember { mutableStateOf<VideoItem?>(null) }
    fun digNext() {
        digLoading = true
        scope.launch {
            digItem = com.lihuan.bili.ui.home.Excavation.dig()
            digLoading = false
        }
    }
    fun startDig() {
        if (!Session.isLogin) {
            android.widget.Toast.makeText(context, "登录后才能考古", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        com.lihuan.bili.ui.components.Haptics.tick()
        digOpen = true
        digNext()
    }
    var blindOpen by remember { mutableStateOf(false) }
    var trio by remember { mutableStateOf(com.lihuan.bili.ui.home.BlindTrio()) }
    // 盲盒池：优先用这一页的「相关推荐」，关掉相关推荐时退回首页那一屏
    fun blindPool(): List<VideoItem> {
        val rel = related.filter { it.bvid.isNotBlank() }
        return rel.ifEmpty { com.lihuan.bili.ui.home.HomeRandom.pool() }
    }
    fun startBlind() {
        val next = com.lihuan.bili.ui.home.rollTrio(blindPool(), exclude = bvid)
        if (next.video == null) {
            android.widget.Toast.makeText(context, "推荐还没加载出来，等一下再抽", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        com.lihuan.bili.ui.components.Haptics.tick()
        trio = next
        blindOpen = true
    }

    val realPartCid = if (partCid > 0L && partCid != (detail?.cid ?: -1L)) partCid else 0L
    val progressKey = if (realPartCid > 0L) "${bvid}_$realPartCid" else bvid
    val progressKeyState = androidx.compose.runtime.rememberUpdatedState(progressKey)
    val currentCidState = androidx.compose.runtime.rememberUpdatedState(
        if (realPartCid > 0L) realPartCid else (detail?.cid ?: 0L)
    )
    val currentCid = if (realPartCid > 0L) realPartCid else (detail?.cid ?: 0L)
    // 播放队列：自动连播默认按相关推荐第一条，用户可以把任意一条提到"下一条"
    var showQueue by remember { mutableStateOf(false) }
    var queuePick by remember(bvid) { mutableIntStateOf(0) }
    if (showQueue) {
        QueueSheet(
            items = related,
            current = queuePick,
            onDismiss = { showQueue = false },
            onPick = { queuePick = it; showQueue = false },
            onPlayNow = { pick ->
                showQueue = false
                if (pick.isNotBlank() && pick != bvid) onOpenVideo(pick)
            },
        )
    }
    // 播完先接同一条合集/分P 队列里的下一段，队列尽头才落到相关推荐
    // ★ 25.63.101：同一条视频自己有多 P 时，优先按 P1→P2→P3 顺序接；
    //   以前合集 seasonEpisodes 排在前面，会把「下一个 P」抢成合集里的其他视频（如第 5 季）。
    val hasMultiPages = (detail?.pages?.size ?: 0) > 1
    val autoQueue = detail?.let { d ->
        if (hasMultiPages) {
            d.pages.map {
                PlayPart(
                    bvid = d.bvid,
                    cid = it.cid,
                    title = "P" + it.page + " " + it.part,
                    duration = it.duration,
                    cover = d.cover,
                    pubDate = d.pubDate,
                    views = d.views,
                )
            }
        } else playParts(d)
    } ?: emptyList()
    val autoIndex = autoQueue.indexOfFirst {
        if (hasMultiPages) it.cid == currentCid else it.bvid == bvid
    }
    val nextPart = if (autoIndex >= 0) autoQueue.getOrNull(autoIndex + 1) else null
    // PGC 番剧/影视：同一季的下一集优先于合集/相关推荐
    val pgcIndex = pgcEpisodes.indexOfFirst { it.bvid == bvid }
    val pgcNext = if (pgcIndex >= 0) pgcEpisodes.getOrNull(pgcIndex + 1) else null
    val queuedNext = related.getOrNull(queuePick) ?: related.firstOrNull()
    val autoNextTitle = pgcNext?.let { it.title.ifBlank { it.longTitle } }
        ?: nextPart?.title
        ?: queuedNext?.title.orEmpty()
    val autoNextHint = when {
        pgcNext != null -> "即将播放下一集"
        nextPart == null -> "即将播放下一条"
        hasMultiPages -> "即将播放下一个 P"
        detail?.seasonEpisodes?.isNotEmpty() == true -> "即将播放下一集"
        else -> "即将播放下一个 P"
    }
    // ★ 25.63.100：多 P / 合集还有下一段时，播完直接接下一段，不再弹完结卡
    val multiPartNext = nextPart != null &&
        (hasMultiPages || detail?.seasonEpisodes?.isNotEmpty() == true)
    val multiPartNextState = androidx.compose.runtime.rememberUpdatedState(multiPartNext)
    val nextPartState = androidx.compose.runtime.rememberUpdatedState(nextPart)
    val pgcNextState = androidx.compose.runtime.rememberUpdatedState(pgcNext)
    // 弹幕也吃「精细屏蔽」的规则：只过滤真正上屏的那份，本地新发的那条先留着（自己刚发的别凭空消失）
    val shownDanmaku = remember(danmaku, localDanmaku, com.lihuan.bili.data.BlockRules.version) {
        val raw = if (localDanmaku.isEmpty()) danmaku else (danmaku + localDanmaku).sortedBy { it.timeMs }
        raw.filterNot {
            it.text.isNotBlank() && com.lihuan.bili.data.BlockRules.matches(
                it.text,
                com.lihuan.bili.data.BlockRules.SCOPE_DANMAKU,
            )
        }
    }

    val upMid = detail?.upMid ?: 0L
    // 关注状态以服务端 x/relation 为准；本地缓存只在服务端还没答上来时先顶
    var serverFollowing by remember(upMid) { mutableStateOf<Boolean?>(null) }
    // UP 主粉丝数：详情接口不带，单独用 relation/stat 补一个（这个接口最轻）
    var upFans by remember(upMid) { mutableLongStateOf(0L) }
    // UP 的投稿数（archive_count）：粉丝数后面一起显示，卡片接口里现成带着
    var upArchives by remember(upMid) { mutableLongStateOf(0L) }
    // UP 主 IP 属地：详情接口的 pub_location 没给时，用空间接口的 ip_location 顶上
    var upIpLoc by remember(upMid) { mutableStateOf("") }
    // 本条视频的发布属地：普通 view 接口不带，单独问一次 view/detail
    var videoIpLoc by remember(detail?.bvid) { mutableStateOf("") }
    LaunchedEffect(detail?.bvid) {
        val bvid = detail?.bvid.orEmpty()
        if (bvid.isNotBlank() && detail?.pubLocation.isNullOrBlank()) {
            videoIpLoc = runCatching { BiliApi.videoPubLocation(bvid) }.getOrDefault("")
        }
    }
    LaunchedEffect(upMid) {
        if (upMid > 0L) {
            serverFollowing = runCatching { BiliApi.followingOf(upMid) }.getOrNull()
            upFans = runCatching { BiliApi.userStat(upMid) }.getOrNull()?.first ?: 0L
            upArchives = runCatching { BiliApi.userCard(upMid)?.archives ?: 0L }.getOrDefault(0L)
            upIpLoc = runCatching { BiliApi.userIpLocation(upMid) }.getOrDefault("")
            FollowStore.ensure(listOf(upMid))
        }
    }
    val following = serverFollowing ?: FollowStore.isFollowing(upMid)

    LaunchedEffect(detail?.aid) {
        val aid = detail?.aid ?: 0L
        inWatchLater = if (aid > 0L && Session.isLogin) {
            runCatching { BiliApi.watchLater().any { it.aid == aid } }.getOrDefault(false)
        } else {
            false
        }
    }

    val geo = remember(paneMode) {
        if (!paneMode && NavGeo.valid && NavGeo.rect.width > 0f) NavGeo.rect else null
    }
    // 播放器里已经载着同一条视频（从圆球点回来）：没有"展开"这回事，直接铺满播画面，
    // 不然会先按卡片封面做一次 0.3s 缩放，看着就是又闪一帧封面。
    val progressAnim = remember { Animatable(if (geo != null) 0f else 1f) }
    // 展开动画期间才给整页挂图层；动画结束立刻摘掉。
    // 一直挂着一个带 clip/shape 的 graphicsLayer，等于让播放器那个 TextureView 长期活在
    // 一个被裁剪的离屏图层里——这正是"进了页面还一闪一闪、画面跑到内容区"的来源
    var heroDone by remember { mutableStateOf(geo == null) }
    var closing by remember { mutableStateOf(false) }
    // 这一次"离开"只能提交一次：收回动画的 LaunchedEffect 万一重启/被别处再触发一次，
    // 以前会连着退两层（视频 B 直接掉回首页，看着像"返回又跳进视频详情页"）
    var backSent by remember(bvid) { mutableStateOf(false) }
    // 把"正在收回"告诉外层：外层那层铺满全屏的壳只在这时候松开点击拦截，
    // 动画万一没收完（换视频/被打断），首页也不会被一层看不见的壳卡住滑不动
    androidx.compose.runtime.SideEffect { onClosingChange(closing) }
    // 收回右下角圆球时播放器要继续播，Dispose 时不能把它停掉
    var keepPlayingOnDispose by remember { mutableStateOf(false) }
    // 收到右下角小球：播放器同样保留播放，不能在 dispose 里被停掉
    var minimizedToBall by remember { mutableStateOf(false) }
    // 展开动画期间先不挂载 TextureView（播放器在缩放容器里会闪黑/闪白），动画结束再挂上
    var entered by remember { mutableStateOf(geo == null || loadedAtStart) }
    val coverFade = remember(bvid) { Animatable(if (geo == null || loadedAtStart) 0f else 1f) }
    // 真正画出第一帧才允许撤封面，否则 TextureView 挂上去那一瞬是黑的，就是一帧黑屏
    var firstFrame by remember(bvid) { mutableStateOf(false) }
    // 进页面到真正出画面的耗时，排查"点进去黑一下"时看这段日志
    val openAt = remember(bvid) { System.currentTimeMillis() }
    LaunchedEffect(firstFrame) {
        if (firstFrame) {
            com.lihuan.bili.data.DebugLog.player(
                "详情", "首帧 ${System.currentTimeMillis() - openAt}ms bvid=$bvid",
            )
        }
    }
    // 换 surface 后个别机型不回调 onRenderedFirstFrame，兜底把封面撤掉；换线重来后重新盯
    LaunchedEffect(entered, bvid, reload) {
        if (!entered) return@LaunchedEffect
        // 兜底：个别机型不回调 onRenderedFirstFrame。以前是死等 2.5s 就把封面撤掉，
        // 网络慢的时候画面还没来，一撤封面就是纯黑 —— 现在是"真进 READY 了"才撤
        repeat(20) {
            kotlinx.coroutines.delay(300)
            val p = com.lihuan.bili.player.PlayerHolder.player()
            if (p.playbackState == androidx.media3.common.Player.STATE_READY) {
                firstFrame = true
                return@LaunchedEffect
            }
        }
    }
    val couiGlass = com.itos.coui.backdrop.rememberCouiBackdrop()

    val leave: () -> Unit = {
        PlayerHolder.saveProgress(progressKeyState.value)
        val aid = detail?.aid ?: 0L
        val cid = currentCid
        val seconds = PlayerHolder.position() / 1000
        if (Session.isLogin && aid > 0L && cid > 0L && seconds > 3L) {
            // 退出时补一次云端进度，换设备能接着看
            scope.launch { runCatching { BiliApi.reportProgress(aid, cid, seconds) } }
        }
        // 不回到原来的卡片，统一收到右下角圆球；从上一个视频退回时不收，直接切过去；
        // 用户在设置里关掉圆球后，退出也走和进入一致的收回动画，动画结束再离开
        if (!fullscreen && minimizeOnBack) {
            if (Settings.miniBall) {
                // 圆球里要保持当前状态：暂停着退出就继续保持暂停，别自己重新播起来
                keepPlayingOnDispose = true
                minimizedToBall = true
                if (PlayerHolder.wantsPlay) PlayerHolder.resume()
            } else {
                PlayerHolder.pauseAndStop()
            }
            closing = true
        } else {
            PlayerHolder.pauseAndStop()
            NavGeo.clear()
            if (!backSent) { backSent = true; onBack() }
        }
    }

    // 评论里的链接：带 BV 号的（或 b23 短链）直接进站内视频页，其它交给浏览器
    val openCommentLink: (String) -> Unit = { raw ->
        // ★ 25.49：评论里点 @某人 走的是 bilibili://user/<mid>，以前这里只认 BV 号，
        // 别的 Scheme 一律丢给系统浏览器 —— 系统根本处理不了 bilibili://，于是点了完全没反应。
        // 站内 Scheme 统一交给全站链接出口（AppRoot 会把 mid 解析成进空间）。
        if (raw.startsWith("bilibili://")) {
            com.lihuan.bili.ui.components.LinkOpener.open(raw)
        } else scope.launch {
            val bv = Regex("BV[0-9A-Za-z]{10}").find(raw)?.value
                ?: if (raw.contains("b23.tv")) {
                    BiliApi.resolveShortLink(raw)
                        ?.let { Regex("BV[0-9A-Za-z]{10}").find(it)?.value }
                } else {
                    null
                }
            if (bv != null) {
                NavGeo.clear()
                onOpenVideo(bv)
            } else {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(raw)))
                }
            }
        }
    }

    DisposableEffect(bvid) {
        val listener = object : androidx.media3.common.Player.Listener {
            override fun onRenderedFirstFrame() {
                if (PlayerHolder.detail?.bvid == bvid) firstFrame = true
            }
        }
        PlayerHolder.player().addListener(listener)
        onDispose { PlayerHolder.player().removeListener(listener) }
    }

    BackHandler {
        when {
            fullscreen -> exitFullscreen()
            else -> leave()
        }
    }

    // 设置里开了「点进视频默认竖屏」：详情拿到后自动进一次竖屏，
    // 同一个视频只自动跳一次，免得从竖屏返回又被弹回去
    LaunchedEffect(detail?.bvid) {
        val d = detail ?: return@LaunchedEffect
        if (d.bvid.isBlank()) return@LaunchedEffect
        // 竖屏视频点开就直接竖屏播；或者在设置里勾了「点进视频默认竖屏」
        val wantVertical = d.portrait || com.lihuan.bili.data.Settings.playVertical
        if (!wantVertical) return@LaunchedEffect
        // 从竖屏页点「详情页」进来的不跳，否则会在两个页面之间来回弹
        if (!autoPortrait) return@LaunchedEffect
        // 以前这里还有一道「同一个视频只自动跳一次」的全局开关：在首页跳过一次之后，
        // 再从搜索/收藏点同一个视频就永远留在横屏详情页了（用户说的"点的明明是竖屏视频"）。
        // 现在由 autoPortrait 区分入口，返回详情页的那条路本来就不会跳，不需要这个开关
        com.lihuan.bili.AppController.autoVerticalUsed = d.bvid
        com.lihuan.bili.ui.video.PortraitMeta.put(
            com.lihuan.bili.data.VideoItem(
                aid = d.aid, bvid = d.bvid, cid = d.cid, title = d.title, cover = d.cover,
                upMid = d.upMid, upName = d.upName, upFace = d.upFace,
                views = d.views, durationSec = d.duration, pubDate = d.pubDate,
            )
        )
        com.lihuan.bili.ui.video.PortraitSeek.put(d.bvid, PlayerHolder.position())
        onOpenPortrait(d.title, d.cover)
    }

    LaunchedEffect(Unit) {
        // 从圆球回来时进度也必须从 0 走到 1：之前这条被 loadedAtStart 挡掉了，
        // progressAnim 永远停在 0，整页就钉在圆球那个小矩形里、还压着一层黑。
        if (geo != null) {
            progressAnim.snapTo(0f)
            // 官方录屏实测：整张卡片（封面 + 白色信息面板）在约 0.3s 内按布局尺寸长到全屏，
            // 起速快、尾巴长缓收。这里改成同一条曲线，不再用会"抖一下"的弹簧。
            progressAnim.animateTo(
                1f,
                animationSpec = tween(if (loadedAtStart) 180 else 220, easing = OpenEasing),
            )
            heroDone = true
        }
        entered = true
    }

    LaunchedEffect(entered, closing) {
        // 封面一直盖到"真的画出第一帧"为止：之前是进场动画一结束（60ms）就撤，
        // 播放器 surface 还没出画面，用户看到的就是点进去黑一帧。最多等 2.5 秒兜底
        if (!entered || closing) return@LaunchedEffect
        if (loadedAtStart) return@LaunchedEffect
        var waited = 0
        while (!firstFrame && waited < 2500 && !closing) {
            delay(50)
            waited += 50
        }
        if (!closing && coverFade.value > 0.01f) {
            coverFade.animateTo(0f, animationSpec = tween(140, easing = FastOutLinearInEasing))
        }
    }

    LaunchedEffect(closing) {
        if (closing) {
            heroDone = false
            entered = false
            coverFade.snapTo(1f)
            progressAnim.animateTo(0f, animationSpec = tween(CloseDuration, easing = CloseEasing))
            val fallbackCover = NavGeo.cover
            NavGeo.clear()
            if (Settings.miniBall) {
                com.lihuan.bili.ui.components.MiniReturn.show(
                    bvid = bvid,
                    title = detail?.title.orEmpty(),
                    cover = detail?.cover.orEmpty().ifBlank { fallbackCover },
                )
            }
            // 只提交一次返回：动画被打断重启也不会连退两层
            if (!backSent) { backSent = true; onBack() }
        }
    }

    // 同一个播放页里换视频（点相关推荐、合集换集、从相关推荐退回上一条）：
    // closing 是「收回动画进行中」的标记，不随 bvid 重置。从相关推荐退回上一条视频时，
    // 页面还是同一个 composable、closing 一直是 true，新视频进来就停在圆球那么大，
    // 整个视频层还挂着 blockClicks —— 现象就是「返回后落到首页小球、整个 App 划不动」。
    LaunchedEffect(bvid) {
        if (closing) {
            closing = false
            heroDone = true
            entered = true
            coverFade.snapTo(0f)
            progressAnim.snapTo(1f)
            keepPlayingOnDispose = false
            minimizedToBall = false
        }
    }

    LaunchedEffect(bvid, partCid, reload, entered, closing, firstFrame) {
        // 起播看门狗：19.89 日志里两次"打不开"都是「播放 准备」之后一条 state 回调都没有，
        // 既不报错也不出首帧——线路半死或者播放器实例已经被换掉了，页面就这么黑着，
        // 用户只能退出去再进来。这里到点没画面就自己换一只播放器、重排线路重来，
        // 顺手把刚踩到的那条线路标记成慢节点，第二次基本就能起播。
        if (!entered || closing || firstFrame) return@LaunchedEffect
        // 先每 400ms 看一眼：播放器被换成新实例/媒体项被清空时，再怎么等也不会有画面，
        // 立刻重来，不用干等到 5 秒
        var waited = 0L
        while (waited < 4500L && !firstFrame && !closing) {
            delay(300L)
            waited += 300L
            // 只认已有实例：这里绝不能凭空建播放器（建出来就是 IDLE 空壳，还会把代次搅乱）
            val p = PlayerHolder.existing()
            // 「空了」只在取流成功过之后才算数：开页到 play() 之间播放器本来就是空的
            if (!loading && source != null && p != null &&
                p.mediaItemCount == 0 && p.playbackState == androidx.media3.common.Player.STATE_IDLE
            ) {
                com.lihuan.bili.data.DebugLog.player("详情", "播放器空了 立即重来 bvid=$bvid")
                break
            }
            // 起播 1.8 秒还一个字节都没读到：这条路根本没吐数据，换线，别干等
            if (!loading && waited >= 1800L && PlayerHolder.lineBytes == 0L &&
                p?.playbackState == androidx.media3.common.Player.STATE_BUFFERING
            ) {
                com.lihuan.bili.data.DebugLog.player("详情", "线路零字节 立即换线 bvid=$bvid")
                break
            }
        }
        if (firstFrame || closing) return@LaunchedEffect
        if (frameRetry >= 2) {
            if (!failed) {
                com.lihuan.bili.data.DebugLog.player("详情", "首帧始终没来 落失败态 bvid=$bvid")
                failed = true
            }
            return@LaunchedEffect
        }
        frameRetry += 1
        com.lihuan.bili.data.DebugLog.player(
            "详情",
            "首帧超时 ${frameRetry} 换线重来 bvid=$bvid 线路=" +
                PlayerHolder.currentLineUrl.substringAfter("//").substringBefore('/') +
                " state=${PlayerHolder.existing()?.playbackState}",
        )
        PlayerHolder.currentLineUrl.takeIf { it.isNotBlank() }?.let { Cdn.markSlow(it) }
        // 重来之前把进度存一下：否则换线重播会从头开始（19.90 日志里那次直接从 0ms 起播）
        runCatching { PlayerHolder.saveProgress(progressKeyState.value) }
        // 连播放器一起重建：卡在缓冲里的那只光 prepare 一次是救不回来的
        PlayerHolder.pauseAndStop()
        reload += 1
    }

    LaunchedEffect(bvid, reload, partCid) {
        // 换视频时先清掉上一条的详情/封面/播放器画面，否则新视频接口还没回来前，
        // 页面会先露出上一个视频的标题、封面和最后一帧。
        if (detail?.bvid != bvid) {
            firstFrame = false
            detail = null
            source = null
            offline = false
            related = emptyList()
            replies = emptyList()
            videoReady = false
            coverFade.snapTo(1f)
            if (PlayerHolder.detail?.bvid != bvid) PlayerHolder.clearForNextVideo()
        }
        loading = true
        failed = false
        errRetry = 0
        pendingRoots = emptyList()
        pendingChildren = emptyMap()
        if (bvid.isBlank()) {
            loading = false
            failed = true
            return@LaunchedEffect
        }
        // 详情和取流并行：列表已带 cid 时先按它预取流，不等详情接口回来再发起取流请求
        val meta = PortraitMeta.get(bvid)
        val metaCid = meta?.cid ?: 0L
        val detailDef = scope.async { BiliApi.videoDetail(bvid) }
        // 本地不知道看到第几 P 时，跟详情一起并发问一次观看历史（不额外拖慢起播）
        // 进页面就顺手问一次服务端历史（和详情并发，不额外等）：从「历史记录」列表点进来时
        // 列表里那条的 cid 可能还停在第一 P，只有服务端的 page 才准
        val histDef = if (!histApplied && Session.isLogin) {
            scope.async { runCatching { BiliApi.historyHit(bvid, 0L) }.getOrNull() }
        } else null
        val preSourceDef = if (metaCid > 0L) {
            scope.async {
                runCatching {
                    BiliApi.playSource(bvid, metaCid, PlayerHolder.autoQn(Settings.defaultQn))
                }.getOrNull()
            }
        } else null
        val data = detailDef.await()
        if (data == null) {
            // 没网也要能看已缓存的：详情拉不到就用缓存里的信息拼一条，直接本地播放
            val cache = DownloadStore.items.firstOrNull { it.bvid == bvid }
            if (cache != null) {
                val file = DownloadStore.fileFor(cache.bvid, cache.cid)
                val localOnly = if (file == null) DownloadStore.uriFor(cache.bvid, cache.cid) else null
                if (file != null || localOnly != null) {
                    val mini = VideoDetail(
                        aid = cache.aid,
                        bvid = cache.bvid,
                        cid = cache.cid,
                        title = cache.title,
                        cover = cache.cover,
                        upName = cache.upName,
                        duration = (cache.durationMs / 1000L).toInt(),
                    )
                    detail = mini
                    offline = true
                    source = PlaySource()
                    if (file != null) PlayerHolder.playLocal(mini, file, 0L)
                    else localOnly?.let { PlayerHolder.playLocalUri(mini, it, 0L) }
                    loading = false
                    failed = false
                    return@LaunchedEffect
                }
            }
            loading = false
            failed = true
            return@LaunchedEffect
        }
        detail = data
        // 动态页顶部「最常访问」靠这个记录：谁被真点开看，谁就往前排
        com.lihuan.bili.data.FrequentUps.record(data.upMid, data.upName, data.upFace)
        // 看过一次的宽高结论记下来：首页卡片据此就能标「竖屏」，不用再查
        com.lihuan.bili.data.CoverAspect.putReal(data.bvid, data.portrait)
        // 上次的记忆可能对不上（P 被删/换了），对不上就退回第一 P
        if (partCid > 0L && data.pages.none { it.cid == partCid }) partCid = 0L
        // 从观看历史 / 首页继续观看点进来时，会带着「服务端记录的哪一 P」。
        // 以前只在本地完全没记录时才用，本地留着上次的旧 P（P1）就把官方 App 刚看的 P5 顶掉了
        val rc = com.lihuan.bili.AppController.resumeCid
        if (rc > 0L && data.pages.any { it.cid == rc }) partCid = rc
        com.lihuan.bili.AppController.resumeCid = 0L
        // 多P合集以「服务端观看历史」为准：官方 App / 网页端看到 P5，历史里那条的 cid 就是 P5，
        // 以前只认本地 last_cid（我们自己上次看的 P），所以在官方端看完进来永远回到 P1
        var historySeedMs = 0L
        if (!histApplied && data.pages.size > 1 && histDef != null) {
            histApplied = true
            val hit = histDef.await()
            // 官方的 page 字段才是「看到第几 P」的准绳；有些历史记录里 cid 仍停在第一 P，
            // 所以先按 page 定位，page 缺失/越界才退回 cid
            var hitCid = 0L
            var hitSec = 0L
            if (hit != null) {
                hitSec = hit.sec
                if (hit.page in 1..data.pages.size) {
                    hitCid = data.pages[hit.page - 1].cid
                } else if (hit.cid > 0L && data.pages.any { it.cid == hit.cid }) {
                    hitCid = hit.cid
                }
            }
            if (hitCid > 0L) {
                val fromLocal = partCid
                partCid = hitCid
                if (hitSec > 3L) historySeedMs = hitSec * 1000L
                com.lihuan.bili.data.DebugLog.player(
                    "详情",
                    "历史定位 第${data.pages.indexOfFirst { it.cid == hitCid } + 1}P cid=$hitCid ${hitSec}s" +
                        if (fromLocal > 0L && fromLocal != hitCid) "（覆盖本地 $fromLocal）" else "",
                )
            } else if (partCid <= 0L) {
                com.lihuan.bili.data.DebugLog.player("详情", "历史定位 未命中 保持第1P")
            }
        }
        likeCount = data.like
        coinCount = data.coin
        favCount = data.favorite
        shareCount = data.share
        val cid = if (partCid > 0L && data.pages.any { it.cid == partCid }) partCid else data.cid
        val playData = if (cid != data.cid) data.copy(cid = cid) else data
        localDanmaku = emptyList()
        val key = if (partCid > 0L && partCid != data.cid) "${bvid}_$partCid" else bvid
        // 从短视频/竖屏点进来的：接着那边播到的位置继续，而不是重头放
        // 「继续观看」长按选「从头播放」的：这个 bvid 一律不吃历史进度
        val fromStart = com.lihuan.bili.AppController.resumeFromStart &&
            com.lihuan.bili.AppController.resumeBvid == data.bvid
        if (fromStart) com.lihuan.bili.AppController.resumeFromStart = false
        val resumeMs = if (com.lihuan.bili.AppController.resumeBvid == data.bvid) {
            val rm = com.lihuan.bili.AppController.resumeMs
            com.lihuan.bili.AppController.resumeBvid = null
            com.lihuan.bili.AppController.resumeMs = 0L
            // 服务端历史把 P 纠正到别的分P时，列表里那条的进度是旧 P 的，不能拿来当起点
            if (rc <= 0L || partCid == rc) rm else 0L
        } else 0L
        val totalMs = (data.duration * 1000L).takeIf { it > 0L }
        val localMs = PlayerHolder.savedProgress(key)
        // 本地/上次进度优先；云端进度放到后台补，不卡住首帧
        // 自动连播/换集：下一段固定从 0:00 开始，不带上一段的历史进度
        val zeroStart = PlayerHolder.takeStartZeroOnce()
        val rawSeed = if (fromStart || zeroStart) 0L else maxOf(resumeMs, localMs, historySeedMs)
        val seedMs = if (totalMs != null && rawSeed >= totalMs - 3000L) 0L else rawSeed
        val localFile = DownloadStore.fileFor(data.bvid, cid)
        // 存在用户自己选的目录里的缓存：文档 uri 直接播，同样不走网络
        val localUri = if (localFile == null) DownloadStore.uriFor(data.bvid, cid) else null
        val loaded = PlayerHolder.isLoadedFor(data.bvid, cid)
        if (localFile != null) {
            // 有本地缓存就直接读文件，不走网络，也不吃 CDN
            offline = true
            source = PlaySource()
            PlayerHolder.playLocal(playData, localFile, seedMs)
        } else if (localUri != null) {
            offline = true
            source = PlaySource()
            PlayerHolder.playLocalUri(playData, localUri, seedMs)
        } else {
            offline = false
            // 单视频手动选过的档位优先；没选过才走默认（默认 0 = 按网络自动）
            // 这个视频单独选过的档位优先；没选过就按网络自动：
            // Wi-Fi 1080P，移动网络 720P（官方默认也是移动网络降一档，流量差别就是在这里出来的）
            val picked = com.lihuan.bili.data.Prefs.int("qn_$bvid", 0).takeIf { it > 0 }
                ?: Settings.defaultQn.takeIf { it > 0 }
            // 没手动选过档位就按网络自适应：Wi‑Fi 1080P，移动网络 720P
            val wantQn = PlayerHolder.autoQn(picked ?: 0)
            // 播放器里已经载着同一条：直接复用缓存片源，不再请求一次取流，回来就出声
            val pre = preSourceDef?.await()
            var play = if (loaded) PlayerHolder.source ?: PlaySource()
            else if (pre != null && pre.qualities.isNotEmpty() && metaCid == cid) pre
            else runCatching {
                BiliApi.playSource(data.bvid, cid, wantQn)
            }.getOrDefault(PlaySource())
            // 偶发取流空返回：停一会儿用最低档再试一次，仍空就落失败态给重试入口
            if (play.qualities.isEmpty()) {
                delay(500)
                play = runCatching {
                    BiliApi.playSource(data.bvid, cid, 16)
                }.getOrDefault(PlaySource())
            }
            if (play.qualities.isEmpty()) {
                // 取流彻底失败但本机存着这条视频：直接读缓存，别把错误提示糊在能播的画面上
                val anyFile = DownloadStore.fileFor(data.bvid, 0L)
                val anyUri = if (anyFile == null) {
                    DownloadStore.uriFor(data.bvid, 0L) ?: DownloadStore.rawUriFor(data.bvid, 0L)
                } else null
                if (anyFile != null) {
                    offline = true
                    play = PlaySource()
                    PlayerHolder.playLocal(playData, anyFile, seedMs)
                } else if (anyUri != null) {
                    offline = true
                    play = PlaySource()
                    PlayerHolder.playLocalUri(playData, anyUri, seedMs)
                }
            }
            source = play
            // 未开通大会员的番剧/影视：接口只给 6 分钟试看片段，先说明一句，
            // 播到片段结束再提示开通，别让人以为片源坏了
            if (play.preview && !previewTipShown) {
                previewTipShown = true
                Toast.makeText(context, "试看 6 分钟，完整版需开通大会员", Toast.LENGTH_LONG).show()
            }
            com.lihuan.bili.data.DebugLog.player(
                "详情", "取流 bvid=$bvid cid=$cid qn=$wantQn 档位=${play.qualities.size} loaded=$loaded 复用主=${loaded}",
            )
            if (play.qualities.isNotEmpty()) {
                // 优先用这个视频上次选过的清晰度，平台不支持了再退回默认档
                val qn = play.qualities.firstOrNull { it.qn == wantQn }?.qn
                    ?: PlayerHolder.defaultQuality(play.qualities)
                // 从右下角圆球点回来：播放器里已经载着同一条（含已缓冲好的位置），
                // 只要 seek 回去 resume 就行。以前这里 resumeMs>0 就直接 play() 重新建 MediaSource，
                // 等于把刚缓好的流全扔掉重新拉，网络一慢就卡在黑屏不出声。
                if (loaded) {
                    runCatching {
                        // 播放器里还载着同一条时 resume() 会原地接着放，所以「从头播放」必须显式拉回 0
                        when {
                            fromStart || zeroStart -> PlayerHolder.seekTo(0L)
                            resumeMs > 0L -> PlayerHolder.seekTo(resumeMs)
                            else -> Unit
                        }
                    }
                    // resume() 自带自救：播放器要是被 stop 成 IDLE 了，会按当前片源重建
                    PlayerHolder.resume()
                    duration = PlayerHolder.player().duration.takeIf { it > 0L } ?: duration
                } else {
                    // 不再在起播前同步探测线路：那一步要等一圈网络回来，点进去就是"封面 → 转圈"。
                    // 直接用接口给的第一条开播，真遇到零字节的线路由看门狗立刻换（见下面的 1.8s 判定）
                    PlayerHolder.play(
                        playData,
                        play,
                        qn,
                        seedMs,
                    )
                    com.lihuan.bili.data.WatchStats.start()
                }
            } else {
                failed = true
            }
        }
        // 弹幕、云端进度、标签、相关推荐都不阻塞首帧：后台并行补
        scope.launch {
            danmaku = runCatching {
                BiliApi.danmaku(cid, data.aid, data.duration.toLong() * 1000L, data.danmaku)
            }.getOrDefault(emptyList())
            // 云端进度只在「就是这条视频当前这一 P、而且本地没有起点」时才补。
            // 以前不分 P 也补：多 P 合集换到没看过的 P7，会拿整条 bvid 的记录把你丢到 1:30，
            // 看着像「自动播下一集从 1:30 开始」。分 P 的进度本来就由本地 key（bvid_cid）管。
            if (Session.isLogin && !loaded && seedMs <= 0L && !fromStart && !zeroStart &&
                (partCid <= 0L || data.pages.size <= 1)
            ) {
                runCatching { BiliApi.watchProgress(data.bvid, data.aid) }.getOrNull()?.let { sec ->
                    if (sec > 3L && (totalMs == null || sec * 1000L < totalMs - 3000L)) {
                        runCatching { PlayerHolder.seekTo(sec * 1000L) }
                    }
                }
            }
        }
        scope.launch {
            tags = runCatching { BiliApi.videoTags(data.bvid) }.getOrDefault(emptyList())
            // 分段：和推荐互不影响，先拉，换集时按当前 cid 重来
            chapters = runCatching {
                BiliApi.videoChapters(data.aid, data.cid, data.bvid)
            }.getOrDefault(emptyList())
            // 设置里选了「不显示相关推荐」就别再打这个接口
            if (Settings.relatedOff) {
                related = emptyList()
                return@launch
            }
            val rel = runCatching { BiliApi.related(data.bvid) }.getOrDefault(emptyList())
            val base = if (rel.isNotEmpty()) rel else {
                val kw = data.seasonTitle.ifBlank { data.title }
                runCatching { BiliApi.searchVideos(kw) }.getOrDefault(emptyList()).take(10)
            }
            related = if (Settings.relatedOnlyUp) {
                // 只看这个 UP 自己的：推荐里够就用推荐的，不够就去他投稿里补一页
                val own = base.filter { it.upMid == data.upMid && it.bvid != data.bvid }
                if (own.size >= 6) own else runCatching {
                    BiliApi.userVideos(data.upMid, data.upName, 1, "pubdate")
                }.getOrDefault(emptyList())
                    .filter { it.bvid.isNotBlank() && it.bvid != data.bvid }
            } else {
                base
            }
        }
        loading = false
    }

    // 换集（cid 变了）单独再拉一次分段：首集的分段和后面每一集都不一样
    LaunchedEffect(currentCid) {
        val d = detail ?: return@LaunchedEffect
        if (currentCid <= 0L || currentCid == d.cid) return@LaunchedEffect
        chapters = runCatching { BiliApi.videoChapters(d.aid, currentCid, d.bvid) }
            .getOrDefault(emptyList())
    }

    // 兜底：片源和详情都拿到了，播放器却一直停在 IDLE（媒体项被清过/被停过），
    // 3 秒没起来就强制重建一次；再不行才当失败，别让用户盯着 0:00 黑屏干等
    LaunchedEffect(bvid, reload, loading, failed) {
        if (loading || failed) return@LaunchedEffect
        kotlinx.coroutines.delay(3000)
        // 用户手动暂停着就别硬拉起
        if (!PlayerHolder.wantsPlay) return@LaunchedEffect
        val p = PlayerHolder.player()
        val stuck = p.playbackState == androidx.media3.common.Player.STATE_IDLE
            || (p.currentPosition <= 0L && !p.isPlaying
                && p.playbackState != androidx.media3.common.Player.STATE_BUFFERING)
        if (!stuck) return@LaunchedEffect
        com.lihuan.bili.data.DebugLog.player(
            "详情", "卡住 bvid=$bvid state=${p.playbackState} 位置=${p.currentPosition} 强制重建",
        )
        PlayerHolder.nudge()
        kotlinx.coroutines.delay(2500)
        val p2 = PlayerHolder.player()
        if (p2.playbackState == androidx.media3.common.Player.STATE_IDLE && !failed) {
            com.lihuan.bili.data.DebugLog.player("详情", "仍卡住 bvid=$bvid 重走流程")
            reload += 1
        }
    }

    LaunchedEffect(detail?.aid) {
        val aid = detail?.aid ?: return@LaunchedEffect
        // 先读本地账本（刚收藏过立刻是红的）
        favoured = com.lihuan.bili.data.FavStore.get(aid) ?: false
        // 点赞 / 收藏 / 投币三条一起发，别串着等三个网络来回
        kotlinx.coroutines.coroutineScope {
            val likeJob = async {
                runCatching { BiliApi.isLiked(aid) }.getOrDefault(false)
            }
            val coinJob = async {
                runCatching { BiliApi.coinCount(aid) }.getOrDefault(0)
            }
            val favJob = async {
                com.lihuan.bili.data.FavStore.refresh(aid)
            }
            liked = likeJob.await()
            coins = coinJob.await()
            favJob.await()?.let { favoured = it }
        }
        coined = coins > 0
        if (liked && likeCount == 0L) likeCount = 1L
    }

    LaunchedEffect(detail?.aid, commentSort, commentTick) {
        val aid = detail?.aid ?: return@LaunchedEffect
        repliesLoading = true
        if (commentSort == 1) {
            // 热度序：热度榜 + 时间序各翻几页，合并后按点赞降序，不补时间序在后面
            hotDepth = 3
            val pool = runCatching { BiliApi.hotReplies(aid, hotDepth) }
                .getOrDefault(BiliApi.ReplyPage())
            if (pool.items.isNotEmpty()) {
                replies = pool.items
                replySort = 1
                replyNext = 0
                replyEnd = pool.items.isEmpty()
            } else {
                // 热度榜空返回（接口抖动/风控）：退回时间序，别让评论区整片空白
                val fallback = runCatching { BiliApi.replies(aid, 2, 0) }
                    .getOrDefault(BiliApi.ReplyPage())
                replies = fallback.items
                replySort = 2
                replyNext = fallback.next
                replyEnd = fallback.end
            }
        } else {
            val page = runCatching { BiliApi.replies(aid, commentSort, 0) }
                .getOrDefault(BiliApi.ReplyPage())
            replies = page.items
            replyNext = page.next
            replyEnd = page.end
            replySort = commentSort
        }
        repliesLoading = false
    }

    val loadMoreReplies: () -> Unit = {
        val aid = detail?.aid
        if (aid != null && !replyLoading && !replyEnd) {
            if (replySort == 1) {
                // 热度序再要更多：把池子挖深两页，重新排一遍；没长进就到底了
                replyLoading = true
                scope.launch {
                    val before = replies.size
                    hotDepth += 2
                    val pool = runCatching { BiliApi.hotReplies(aid, hotDepth) }
                        .getOrDefault(BiliApi.ReplyPage())
                    replies = pool.items
                    replyEnd = pool.items.size <= before
                    replyLoading = false
                }
            } else {
                replyLoading = true
                scope.launch {
                    val page = runCatching { BiliApi.replies(aid, replySort, replyNext) }
                        .getOrDefault(BiliApi.ReplyPage())
                    if (page.items.isNotEmpty()) replies = replies + page.items
                    replyNext = page.next
                    replyEnd = page.end
                    replyLoading = false
                }
            }
        }
    }

    // 边看边存进度：只靠退出时保存的话，直接上划杀进程、锁屏久了被杀，都记不住看到哪
    LaunchedEffect(bvid, partCid) {
        var tick = 0
        while (true) {
            delay(5000)
            if (PlayerHolder.detail?.bvid == bvid && PlayerHolder.playingNow) {
                PlayerHolder.saveProgress(progressKeyState.value)
                // 观看数据面板：真的在播才算这 5 秒
                com.lihuan.bili.data.WatchStats.add(
                    5, detail?.upName, "landscape",
                    com.lihuan.bili.player.PlayerHolder.currentQn,
                    bvid, detail?.title,
                )
                tick += 1
                // 每 15 秒同步一次首页「继续观看」的进度条
                if (tick % 3 == 0) {
                    detail?.let { d ->
                        com.lihuan.bili.data.LastWatch.save(
                            bvid = d.bvid,
                            title = d.title,
                            cover = d.cover,
                            upName = d.upName,
                            positionMs = PlayerHolder.position(),
                            durationMs = PlayerHolder.duration()
                                .takeIf { it > 0L } ?: (d.duration * 1000L),
                            cid = currentCidState.value,
                            page = d.pages.firstOrNull { it.cid == currentCidState.value }?.page ?: 0,
                        )
                    }
                }
            }
        }
    }

    // 播放器实例换代（起播自救/换线重来会重建）时把监听重新挂到新那只上：
    // 以前 key 是 Unit，页面上抓的永远是 compose 时那一只，播放器重建后就收不到任何回调，
    // 画面一直黑着、"首帧"永远不置位，用户只能退出去再进来
    DisposableEffect(PlayerHolder.generation) {
        // 组合期只认已有实例：没有就等 play() 建好、代次变了再挂，别在组合里凭空造一只播放器
        val player = PlayerHolder.existing() ?: return@DisposableEffect onDispose { }
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
                if (isPlaying) everPlayed = true
            }

            override fun onRenderedFirstFrame() {
                videoReady = true
                // 真出画面了才把 firstFrame 置位：以前这里只置 videoReady，firstFrame 靠另一段
                // 轮询 state==READY 去补，换线重来后那段轮询已经不在了，firstFrame 永远是 false，
                // 起播看门狗就会在视频明明在播的时候再"超时"一次，把好好的播放打断
                firstFrame = true
                com.lihuan.bili.data.DebugLog.player("详情", "首帧 bvid=$bvid")
            }

            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                com.lihuan.bili.data.DebugLog.player("详情", "state=$state bvid=$bvid")
                if (state == Player.STATE_READY) {
                    duration = player.duration.coerceAtLeast(0L)
                    videoReady = true
                    // 画面回来了：完结卡自动收掉（点「再看一遍」或拖回开头都走这里）
                    if (videoEnded && player.playWhenReady) {
                        videoEnded = false
                        endCardDismissed = false
                    }
                    // 个别机型起播后 playWhenReady 没被带起来：READY 了仍停在暂停态，
                    // 这里兜底把播放意图交回，避免一直黑屏挂着、要退出去再进来才播
                    if (!player.playWhenReady && !everPlayed && Settings.autoPlayEnter) runCatching { player.play() }
                }
                if (state == Player.STATE_ENDED) {
                    if (source?.preview == true) {
                        // 试看片段播完就停：不接推荐、不算看完，只提示开通大会员
                        Toast.makeText(context, "试看结束，完整版需开通大会员", Toast.LENGTH_LONG).show()
                    } else {
                        com.lihuan.bili.data.WatchStats.complete()
                        when (Settings.loopMode) {
                            // 单集循环：原地从头再放，不弹完结卡 / 倒计时
                            0 -> {
                                runCatching {
                                    player.seekTo(0L)
                                    player.play()
                                }
                            }
                            // 不循环：停在最后一帧，但要盖一张「看完啦 · 晚安」
                            2 -> {
                                videoEnded = true
                                endCardDismissed = false
                            }
                            // 列表循环 / 单元顺序：完结卡 + 5 秒倒计时接下一段
                            else -> {
                                // ★ 25.63.100：多 P / 合集直接接下一段（P2 / 下一集），不盖完结卡
                                val hasPartNext = (multiPartNextState.value && nextPartState.value != null) ||
                                    pgcNextState.value != null
                                if (hasPartNext && Settings.autoPlayNext) {
                                    videoEnded = false
                                    endCardDismissed = false
                                    nextNow = true
                                    endedTick += 1
                                } else {
                                    videoEnded = true
                                    endCardDismissed = false
                                    if (Settings.autoPlayNext) endedTick += 1
                                }
                            }
                        }
                    }
                }
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                val cause = error.cause?.message.orEmpty()
                com.lihuan.bili.data.DebugLog.player(
                    "详情", "错误 bvid=$bvid code=${error.errorCode} ${error.message} 原因=$cause",
                )
                // 间歇性线路/解码错误：先自动重取一次流，不直接落失败态，省得退出去再进来；
                // 第二次仍出错才标失败，走「重试」按钮
                if (errRetry < 1) {
                    errRetry++
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ reload++ }, 600)
                } else {
                    failed = true
                }
            }
        }
        player.addListener(listener)

        if (player.isPlaying) playing = true
        if (player.currentPosition > 0) videoReady = true

        // 这个 effect 的 key 是「播放器实例代次」：播放器一旦被重建就会进来重挂监听。
        // 这里只许摘监听器，绝不能带任何"退出页面"的清理动作——以前这里挂着 pauseAndStop()，
        // 开页瞬间播放器实例代次一变就把刚 prepare 好的主播放器 release 掉，首帧永远不来、
        // 看门狗再判"换线重来"，用户看到的就是一帧黑 + 转圈。
        onDispose {
            player.removeListener(listener)
        }
    }

    // 真正离开这一条视频时的一次性清理（保存进度、记最近观看、停播、还原亮度）。
    // 只按 bvid 作 key：换 P / 播放器重建都不会触发，只有离开页面或切到下一条视频才会。
    DisposableEffect(bvid) {
        onDispose {
            PlayerHolder.saveProgress(progressKeyState.value)
            // 记下这次看到第几 P，下次进来直接续上
            val cidNow = currentCidState.value
            if (cidNow > 0L && (detail?.pages?.size ?: 0) > 1) {
                com.lihuan.bili.data.Prefs.put("last_cid_$bvid", cidNow)
            }
            // 记一条「最近没看完」，首页继续观看卡片直接读它
            detail?.let { d ->
                // 用本页自己的进度，避免切到下一个视频时读到别人的数据。
                // 这里不能再碰 player 实例：清理时播放器可能已被释放，player() 会顺手新建一只
                val pos = position.takeIf { it > 0L } ?: PlayerHolder.position()
                val dur = duration.takeIf { it > 0L }
                    ?: PlayerHolder.duration().takeIf { it > 0L }
                    ?: (d.duration.toLong() * 1000L)
                val cidSave = cidNow.takeIf { it > 0L } ?: d.cid
                com.lihuan.bili.data.LastWatch.save(
                    bvid = d.bvid,
                    title = d.title,
                    cover = d.cover,
                    upName = d.upName,
                    positionMs = pos,
                    durationMs = dur,
                    cid = cidSave,
                    // 多P合集：首页那张卡要写「P3 · 还剩…」
                    page = d.pages.firstOrNull { it.cid == cidSave }?.page ?: 0,
                )
            }
            // 后台听只在退到桌面（或 PiP）时保留出声；返回 App 内首页/列表一律停播
            val keepForBg = keepPlayingOnDispose &&
                (AppController.appInBackground || AppController.pipMode || minimizedToBall)
            // 切到竖屏 feed 时保留主播放器，竖屏第一条直接复用这条流，避免释放后重新取流黑屏
            if (!keepForBg && !PlayerHolder.preserveOnLeave && PlayerHolder.detail?.bvid == bvid) {
                PlayerHolder.pauseAndStop()
            }
            // 播放页的亮度只管播放页，退出后交还给系统，下次进来再按记忆恢复
            runCatching {
                activity?.window?.let { w ->
                    w.attributes = w.attributes.apply { screenBrightness = -1f }
                }
            }
        }
    }

    LaunchedEffect(tripleTip) {
        if (tripleTip) {
            delay(1600)
            tripleTip = false
        }
    }

    // 番剧/影视的选集：按 ep_id 反查整季，把剧集并进 detail.seasonEpisodes，
    // 这样播放页下方「选集」入口和 PartsSheet 都直接复用，不用退回详情页换集
    LaunchedEffect(bvid, pgcEpId, detail?.bvid) {
        if (pgcEpId <= 0L) return@LaunchedEffect
        val current = detail ?: return@LaunchedEffect
        if (current.seasonEpisodes.isNotEmpty()) return@LaunchedEffect
        val d = runCatching { com.lihuan.bili.data.PgcApi.detailByEp(pgcEpId) }.getOrNull()
            ?: return@LaunchedEffect
        pgcEpisodes = d.episodes
        pgcSeasonTitle = d.season.title
        d.episodes.forEach { ep ->
            com.lihuan.bili.data.PgcCtx.put(ep.bvid, ep.epId, d.season.seasonId)
        }
        detail = current.copy(
            seasonTitle = d.season.title,
            seasonDesc = d.season.desc,
            seasonScore = d.season.score,
            seasonEpisodes = d.episodes.map { ep ->
                com.lihuan.bili.data.VideoItem(
                    aid = ep.aid,
                    bvid = ep.bvid,
                    cid = ep.cid,
                    title = ep.longTitle.ifBlank { ep.title },
                    cover = ep.cover,
                    durationSec = ep.durationSec,
                    pubDate = ep.pubDate,
                    badgeText = ep.badge,
                    epLabel = ep.title,
                )
            },
        )
    }

    // 播放结束 → 完结卡里倒数 5 秒接下一条；点「不看了」把 endedTick 清零，这个协程随之结束
    // 优先接同一条合集/分P 的下一段，队列尽头才接相关推荐
    LaunchedEffect(endedTick) {
        if (endedTick <= 0) return@LaunchedEffect
        val part = nextPart
        val nextRel = related.getOrNull(queuePick) ?: related.firstOrNull()
        if (part == null && nextRel == null && pgcNext == null) return@LaunchedEffect
        // ★ 25.63.100：nextNow 已置真表示「不弹卡、立刻接」，不再等 5 秒
        val immediate = nextNow
        nextNow = false
        autoNextLeft = if (immediate) 0 else 5
        // 卡上「现在就播」会把 nextNow 置真，这个循环立刻退出，不用等完 5 秒
        while (autoNextLeft > 0 && !nextNow) {
            delay(1000)
            autoNextLeft -= 1
        }
        autoNextLeft = 0
        if (endedTick <= 0) return@LaunchedEffect
        if (pgcNext != null) {
            // 番剧影视先接下一集：把新集的 ep_id 记好，播放页换 bvid 后取流才不会退回普通接口
            com.lihuan.bili.data.PgcCtx.put(
                pgcNext.bvid,
                pgcNext.epId,
                com.lihuan.bili.data.PgcCtx.seasonOf(bvid),
            )
            showEpisodes = false
            NavGeo.clear()
            PlayerHolder.requestStartZeroOnce()
            PlayerHolder.requestAutoplayOnce()
            onSwitchEpisode(pgcNext.bvid)
        } else if (part != null) {
            PlayerHolder.requestStartZeroOnce()
            PlayerHolder.requestAutoplayOnce()
            if (part.bvid.isNotBlank() && part.bvid != bvid) {
                NavGeo.clear()
                onSwitchEpisode(part.bvid)
            } else if (part.cid > 0L && part.cid != currentCid) {
                // 同一个视频换 P：留在本页，等详情重新拉完就接着播
                partCid = if (part.cid == (detail?.cid ?: 0L)) 0L else part.cid
            }
        } else if (nextRel != null && bvid != nextRel.bvid) {
            PlayerHolder.requestStartZeroOnce()
            PlayerHolder.requestAutoplayOnce()
            onOpenVideo(nextRel.bvid)
        }
    }

    // 进度不再由页面自己每 250ms 拉一次：读 PlayerHolder 的 1s 播放器回调状态，页面只做展示
    LaunchedEffect(Unit) {
        snapshotFlow { PlayerHolder.tickPosition }.collect { pos ->
            position = pos
        }
    }
    LaunchedEffect(Unit) {
        snapshotFlow { PlayerHolder.tickDuration }.collect { d ->
            if (d > 0L) duration = d
        }
    }

    // CC 字幕：不管开关开没开都先把轨列表拉回来（官方也是进页面就拿），
    // 否则菜单里永远显示「无字幕」、点开开关还会先弹一句「这条视频没有字幕」。
    LaunchedEffect(detail?.aid, detail?.bvid, currentCid) {
        val aid = detail?.aid ?: 0L
        val vid = detail?.bvid.orEmpty()
        subTracks = emptyList()
        subCues = emptyList()
        subLabel = ""
        subTrackIndex = -1
        subChecked = false
        if (aid <= 0L || currentCid <= 0L) {
            subChecked = true
            return@LaunchedEffect
        }
        val tracks = runCatching {
            BiliApi.subtitleTracks(
                aid = aid,
                cid = currentCid,
                bvid = vid,
                epId = pgcEpId,
                seasonId = com.lihuan.bili.data.PgcCtx.seasonOf(vid),
            )
        }.getOrDefault(emptyList())
        subTracks = tracks
        // 官方默认中文：人工简体/繁体 > AI 中文 > 其它 zh；再退到上次用过的语言。
        // 以前这里兜底取了第一条，日语/英语视频就会把外语轨当成「中文字幕」直接糊上去。
        val zhIds = setOf("zh-CN", "zh-Hans", "zh-Hant", "ai-zh")
        val last = com.lihuan.bili.data.Prefs.str("subtitle_lan")
        val zh = tracks.indexOfFirst { it.lan in zhIds }
            .takeIf { it >= 0 }
            ?: tracks.indexOfFirst { it.lan.startsWith("zh") || it.lan.startsWith("ai-zh") }
                .takeIf { it >= 0 }
        subTrackIndex = when {
            zh != null && zh >= 0 -> zh
            last.isNotBlank() -> tracks.indexOfFirst { it.lan == last }
            else -> -1
        }
        subChecked = true
    }

    // 开关打开、或者换了字幕语言，才去拉正文
    LaunchedEffect(Settings.subtitleOn, subTrackIndex, currentCid, subTracks.size) {
        if (!Settings.subtitleOn) {
            subCues = emptyList()
            return@LaunchedEffect
        }
        val track = subTracks.getOrNull(subTrackIndex) ?: return@LaunchedEffect
        subLabel = track.label
        com.lihuan.bili.data.Prefs.put("subtitle_lan", track.lan)
        val vid = detail?.bvid.orEmpty()
        val referer = if (vid.isNotBlank()) "https://www.bilibili.com/video/$vid" else "https://www.bilibili.com/"
        subCues = runCatching { BiliApi.subtitleCues(track.url, referer) }.getOrDefault(emptyList())
    }

    // 字幕跟着播放器走：1s 的播放器回调太粗，开字幕时单独按 70ms 取一次进度
    LaunchedEffect(Settings.subtitleOn) {
        while (Settings.subtitleOn) {
            subPos = PlayerHolder.position()
            delay(70)
        }
    }

    // 在线人数：详情出来后拉一次，之后每分钟刷新
    LaunchedEffect(detail?.bvid, currentCid) {
        val b = detail?.bvid ?: return@LaunchedEffect
        while (true) {
            online = runCatching { BiliApi.onlineTotal(b, currentCid) }.getOrDefault(0L)
            delay(60_000L)
        }
    }

    // 云端进度：每 15 秒上报一次，B 站网页端/其它设备能看到同一个位置
    LaunchedEffect(playing, detail?.aid, currentCid) {
        val aid = detail?.aid ?: return@LaunchedEffect
        val cid = currentCid
        if (!playing || aid <= 0L || cid <= 0L || !Session.isLogin) return@LaunchedEffect
        while (true) {
            delay(15_000L)
            val seconds = PlayerHolder.position() / 1000
            if (seconds > 3L) runCatching { BiliApi.reportProgress(aid, cid, seconds) }
        }
    }

    // 兜底：播放器迟迟不出首帧时，展开完成后再等 2.5 秒放行封面，避免一直盖着
    LaunchedEffect(source, entered) {
        if (source != null && entered) {
            delay(2500)
            videoReady = true
        }
    }

    // 起播兜底：READY 了却没被带起播放意图，等 1.5 秒再补一次 play，避免黑屏卡住要退出去重进
    LaunchedEffect(source, entered, failed) {
        if (source == null || !entered || failed) return@LaunchedEffect
        delay(1500)
        val p = PlayerHolder.player()
        if (p.playbackState == Player.STATE_READY && !p.playWhenReady && !everPlayed && Settings.autoPlayEnter) {
            runCatching { p.play() }
        }
    }

    // 竖屏播放也允许跟着手机传感器转（系统开了自动旋转就跟着转），全屏才强制横屏；
    // 锁上时用 LOCKED 把当前方向钉死，物理上怎么转都不动。
    // 系统关掉自动旋转时必须交给系统自己定（UNSPECIFIED），否则 SENSOR 会绕过用户的旋转锁。
    LaunchedEffect(fsRequest, locked, isLandscape, paneFull) {
        val act = activity ?: return@LaunchedEffect
        val autoRotate = runCatching {
            android.provider.Settings.System.getInt(
                context.contentResolver,
                android.provider.Settings.System.ACCELEROMETER_ROTATION,
                0,
            ) == 1
        }.getOrDefault(false)
        act.requestedOrientation = when {
            locked -> ActivityInfo.SCREEN_ORIENTATION_LOCKED
            // 分栏铺满全屏期间钉住横屏，别跟着传感器又转回去
            paneFull ->
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            fsRequest == 1 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            fsRequest == 2 -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            autoRotate -> ActivityInfo.SCREEN_ORIENTATION_SENSOR
            else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        // 退出全屏已经转回竖屏了，交还给系统
        if (fsRequest == 2 && !isLandscape) fsRequest = 0
    }

    // 黑盖已经不用了（现在靠 fsFade 整屏黑幕），这里只保证别残留旧值
    LaunchedEffect(Unit) { com.lihuan.bili.AppController.coverFromPx = 0 }

    // 离开播放页时把共享视图上的播放器摘掉，别让它一直占着旧 Surface
    DisposableEffect(Unit) {
        onDispose { sharedPlayerView.value?.player = null }
    }

    // 播放中保持屏幕常亮，暂停/退出就恢复系统息屏；全屏、竖屏都生效
    DisposableEffect(playing, activity) {
        val window = activity?.window
        if (window != null) {
            // wantsPlay 在缓冲、切清晰度、转屏重建 surface 时依然是 true，
            // 只有用户真的按了暂停才松掉常亮
            if (playing || PlayerHolder.wantsPlay) {
                window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                com.lihuan.bili.player.ScreenAwake.acquire(activity)
            } else {
                window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                com.lihuan.bili.player.ScreenAwake.release()
            }
        }
        onDispose {
            window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            com.lihuan.bili.player.ScreenAwake.release()
        }
    }

    // 横屏全屏时状态栏、导航栏一起收掉（下滑可临时唤出）；回到竖屏或退出播放页再恢复
    val barsHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    DisposableEffect(activity, fullscreen, isLandscape, paneFull) {
        val window = activity?.window
        val controller = window?.let {
            androidx.core.view.WindowCompat.getInsetsController(it, it.decorView)
        }
        val hideBars = Runnable {
            runCatching {
                controller?.systemBarsBehavior =
                    androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller?.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            }
        }
        val showBars = Runnable {
            runCatching {
                controller?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            }
        }
        if (controller != null) {
            if (fullscreen) {
                // 进全屏先收一次，转屏过程中再补两枪：ColorOS 转完屏会把状态栏重新摆回来，
                // 只收一次的话「点开就自动全屏」这条路径上状态栏会一直挂着
                hideBars.run()
                barsHandler.postDelayed(hideBars, 120L)
                barsHandler.postDelayed(hideBars, 420L)
            } else {
                // 转回竖屏：等页面重新排好、画面色垫上之后再放状态栏，
                // 否则状态栏会先压在白底上闪一下，再变黑
                barsHandler.postDelayed(showBars, 220L)
            }
        }
        onDispose {
            // 关键：把上一条 effect 挂着的延迟任务撤掉，否则「显示状态栏」会在进全屏之后才执行
            barsHandler.removeCallbacks(hideBars)
            barsHandler.removeCallbacks(showBars)
            runCatching {
                controller?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            // 平板/折叠屏上退出播放不能把整个 App 钉死在竖屏，交还给系统（仍尊重用户的旋转锁）
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val dm = LocalDensity.current
        val fullW = with(dm) { maxWidth.toPx() }
        val fullH = with(dm) { maxHeight.toPx() }
        val start = geo
        val static = isLandscape
        // 返回不再缩回列表卡片，而是落到右下角小窗：尺寸/边距与 MiniReturnBubble 完全一致
        val miniW = with(dm) { com.lihuan.bili.ui.components.MiniReturn.widthDp.dp.toPx() }
        val miniH = with(dm) { com.lihuan.bili.ui.components.MiniReturn.heightDp.dp.toPx() }
        val miniX = fullW - with(dm) { com.lihuan.bili.ui.components.MiniReturn.marginEndDp.dp.toPx() } - miniW
        val miniY = fullH - WindowInsets.navigationBars.getBottom(dm) -
            with(dm) { com.lihuan.bili.ui.components.MiniReturn.marginBottomDp.dp.toPx() } - miniH -
            if (Settings.glass) 0f else with(dm) { 64.dp.toPx() }
        val miniRadius = with(dm) { com.lihuan.bili.ui.components.MiniReturn.cornerDp.dp.toPx() }
        val pageColor = AppColors.page
        val glassOn by remember { derivedStateOf { static || entered } }
        // 整页当作一个共享元素：内容只按整屏尺寸排版一次，转场只改这一层图层的缩放/位移/裁剪。
        // 不再有"卡片"和"页面"两份内容，所以不会出现两层标题、白块，也不会每帧重排文字。
        // 关掉圆球后退出：收回来源卡片，不再缩到右下角圆球
        val ballTarget = closing && Settings.miniBall
        val cardH = if (ballTarget) miniH else (start?.height ?: 0f).takeIf { it > 0f } ?: (fullW * 9f / 16f)
        val cardW = if (ballTarget) miniW else (start?.width ?: fullW)
        val cardScale = (cardW / fullW).coerceIn(0.05f, 1f)
        // 收回圆球时按 16:9 播放区的高度收，最后一帧正好是一整块视频填满圆球，而不是只剩一条封面
        val videoH = fullW * 9f / 16f
        val cardScaleY = if (ballTarget) (miniH / videoH).coerceIn(0.05f, 1f) else cardScale
        val cardX = if (ballTarget) miniX else start?.left ?: 0f
        val cardY = if (ballTarget) miniY else start?.top ?: 0f

        // 官方转场首页不压暗：逐帧量官方录屏，点开瞬间整体亮度是往上走的（白面板长出来），
        // 之前这里垫 0.32 黑会让首页先猛暗一帧再亮回来，就是用户看到的"闪一下"。直接不压暗。

        // 展开动画恢复原样；黑帧在封面层解决（见下面的封面覆盖）
        val animate = !static && (!heroDone || closing || !firstFrame)
        val pageLayer = if (animate) {
            Modifier.graphicsLayer {
                val pv = progressAnim.value
                val s = lerp(cardScale, 1f, pv)
                // 回首页卡片时等比缩放，封面原样不变形；只有收进右下角小窗时才需要
                // 纵向单独插值把画面填满那颗圆球
                val sy = if (ballTarget) lerp(cardScaleY, 1f, pv) else s
                scaleX = s
                scaleY = sy
                transformOrigin = TransformOrigin(0f, 0f)
                translationX = lerp(cardX, 0f, pv)
                translationY = lerp(cardY, 0f, pv)
                clip = pv < 0.999f
                shape = HeroClipShape(
                    height = lerp(cardH, fullH, pv) / sy,
                    radiusX = if (closing) (miniRadius * (1f - pv) / s) else 16f * (1f - pv) / s,
                    radiusY = if (closing) (miniRadius * (1f - pv) / sy) else 16f * (1f - pv) / s,
                )
            }
        } else {
            Modifier
        }
        // 官方做法：黑视频区 + 白内容面板从第一帧就一起可见、跟着整页一起缩放。
        // 之前给面板加了"后段才淡入/先淡出"，但裁剪窗口比 16:9 视频区长得快，
        // 窗口早就露出了封面下方的区域，面板却还透明——透出来的就是黑底，
        // 这正是"封面下方黑块"的真正来源。现在面板全程不透明，露出来的直接是白面板。
        val contentLayer = Modifier

        Box(
            Modifier
                .fillMaxSize()
                .then(pageLayer)
                .then(
                    if (static) {
                        Modifier.background(Color.Black)
                    } else {
                        Modifier.drawBehind {
                            // 整页垫不透明页面色：转场里裁剪窗口露出的每一块都有实底，
                            // 首页不会从页面底下透上来；视频区自己的黑底盖在这层上面
                            drawRect(pageColor)
                        }
                    }
                ),
        ) {
        // 毛玻璃只拿一层"纯色底"的记录层当采样源：录一块纯色几乎不花钱，
        // 之前是把整页（含播放器这个 AndroidView）都录进离屏图层，每帧整屏重合成一次，
        // 又重又容易和 TextureView 打架——转场尾段"闪一下"、内容区透出画面都出在这儿
        if (glassOn) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(if (static) Color.Black else pageColor)
                    .couiBackdrop(couiGlass),
            )
        }
        if (fullscreen) {
            // 平板/二合一接键盘：空格暂停、左右键 ±5 秒、Esc 退全屏
            val keyFocus = remember { FocusRequester() }
            LaunchedEffect(Unit) {
                delay(160)
                runCatching { keyFocus.requestFocus() }
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .focusRequester(keyFocus)
                    .focusable()
                    .onPreviewKeyEvent { event ->
                        if (locked || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (event.key) {
                            Key.Spacebar -> {
                                pressPlay()
                                true
                            }
                            Key.DirectionLeft -> {
                                val target = (position - 5_000L).coerceAtLeast(0L)
                                PlayerHolder.seekTo(target)
                                position = target
                                true
                            }
                            Key.DirectionRight -> {
                                val cap = if (duration > 0L) duration else Long.MAX_VALUE
                                val target = (position + 5_000L).coerceAtMost(cap)
                                PlayerHolder.seekTo(target)
                                position = target
                                true
                            }
                            Key.Escape -> {
                                exitFullscreen()
                                true
                            }
                            else -> false
                        }
                    },
            ) {
                VideoSurface(
                    detail = detail,
                    cidNow = currentCid,
                    source = source,
                    danmakuItems = shownDanmaku,
                    playing = playing,
                    buffering = buffering,
                    firstFrame = firstFrame,
                    position = position,
                    duration = duration,
                    videoReady = videoReady,
                    subtitle = subtitleAt(subCues, subPos),
                    subtitleLabel = subLabel,
                    subtitleCount = subTracks.size,
                    subtitleChecked = subChecked,
                    subtitleCanPick = subTracks.isNotEmpty(),
                    onCycleSubtitle = {
                        if (subTracks.isNotEmpty()) {
                            subTrackIndex = (subTrackIndex + 1).mod(subTracks.size)
                        }
                    },
                    onToggleSubtitle = { on ->
                        // 轨列表还没回来之前不要下结论；回来且真的没有轨，才提示无字幕
                        if (on && subChecked && subTracks.isEmpty()) {
                            Toast.makeText(context, "这条视频没有字幕", Toast.LENGTH_SHORT).show()
                        } else if (on && subChecked && subTrackIndex < 0) {
                            Toast.makeText(context, "点「字幕语言」选一条字幕", Toast.LENGTH_SHORT).show()
                        }
                    },
                    fullscreen = true,
                    onTogglePlay = pressPlay,
                    onSeek = { PlayerHolder.seekTo(it); position = it },
                    onToggleFullscreen = {
                        exitFullscreen()
                    },
                    onBack = { exitFullscreen() },
                    onTouch = { if (coverFade.value > 0.01f) scope.launch { coverFade.snapTo(0f) } },
                    vinyl = vinyl,
                    onToggleVinyl = { vinyl = !vinyl },
                    onExitVinyl = { vinyl = false },
                    showTripleTip = tripleTip,
                    episodeCount = detail?.seasonEpisodes?.size ?: 0,
                    chapters = chapters,
                    onEpisodes = { showParts = true },
                    locked = locked,
                    sharedPlayerView = sharedPlayerView,
                    offline = offline,
                    modifier = Modifier.fillMaxSize(),
                )
                // 锁上之后这块画面不再接收任何点击（右边留一条给解锁按钮）
                if (locked) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .padding(end = 56.dp)
                            .pointerInput(Unit) {
                                awaitPointerEventScope {
                                    while (true) {
                                        val event = awaitPointerEvent(PointerEventPass.Initial)
                                        event.changes.forEach { it.consume() }
                                    }
                                }
                            },
                    )
                }
                Box(
                    Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 8.dp)
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.35f))
                        .clickable { locked = !locked },
                    contentAlignment = Alignment.Center,
                ) {
                    AppIcon(
                        if (locked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                        Color.White.copy(alpha = if (locked) 0.95f else 0.7f),
                        18.dp,
                    )
                }
            }
        } else {
            Column(
                Modifier
                    .fillMaxSize()
                    .drawBehind { drawRect(pageColor) },
            ) {
                // 转场这一段把布局本身对齐到卡片：状态栏条高度从 0 长回来、视频区从"正好
                // 等于卡片高"长到 16:9。以前这两块是固定的，整页缩到卡片大小时卡片里就会
                // 上下各露一条黑（点开黑框、返回黑块都是这么来的）
                // 转场里播放区始终是 16:9（和首页卡片同一比例），封面照原样裁进来，
                // 不做任何纵向拉伸；只有顶上那条状态栏从 0 长回原高，
                // 这样卡片里看到的就是一张原比例的封面，不会变长也不会上下露黑
                val statusBarPx = with(dm) { WindowInsets.statusBars.getTop(dm).toFloat() }
                // 关键：进度只在 graphicsLayer 的 draw 阶段读，绝不在组合里读。
                // 之前在组合里读 progressAnim 算状态栏高度，等于每帧把整张详情页（简介/标签/
                // 相关视频列表…）全部重组+重排一遍，主线程扛不住就掉帧，看着一卡一卡。
                // 现在状态栏固定原高，视频区+内容面板转场期整体上移 statusBarPx*(1-p)：
                // p=0 视频顶到页面最上沿正好填满卡片，p=1 落回状态栏下方，几何和之前完全一致。
                val shiftLayer = if (animate) {
                    Modifier.graphicsLayer { translationY = -statusBarPx * (1f - progressAnim.value) }
                } else {
                    Modifier
                }
                // 状态栏单独占一条（页面底色），视频从它下面开始，不再压在时间和电量上
                Box(
                    Modifier
                        .fillMaxWidth()
                        .windowInsetsTopHeight(WindowInsets.statusBars)
                        .then(contentLayer)
                        .background(Color.Black),
                )
                Box(
                    Modifier
                        .fillMaxWidth()
                        .then(shiftLayer)
                        // 固定 16:9 播放区，和官方一致：宽银幕片子不再把整块区域压短，
                        // 画面按 Fit 居中，多出来的上下黑边留在播放器内部。
                        // 首帧没出来之前不铺黑：铺黑就是用户看到的「点进去先黑一帧」，
                        // 这段留给页面底色，出帧即播
                        .aspectRatio(16f / 9f)
                        .clipToBounds()
                        .background(if (static || firstFrame) Color.Black else Color.Transparent)
                        // 记下视频画面下沿：楼中楼弹层的顶边要贴着它升上来，各机型都正好压在这条线上
                        .onGloballyPositioned {
                            com.lihuan.bili.data.SheetAnchor.videoBottom =
                                it.boundsInWindow().bottom
                        },
                ) {
                    // 播放器是真正的 View（TextureView），不跟着 Compose 图层的缩放/裁剪走，
                    // 所以展开这 0.3s 只挂封面图（就是列表里那张缩略图，已经解码在内存里），
                    // 铺满后才换成播放器——和官方转场里"视频区先黑、铺满再出画面"完全一致
                    if ((entered && !closing) || static) {
                        VideoSurface(
                            detail = detail,
                            cidNow = currentCid,
                            source = source,
                            danmakuItems = shownDanmaku,
                            playing = playing,
                            buffering = buffering,
                            firstFrame = firstFrame,
                            position = position,
                            duration = duration,
                            videoReady = videoReady,
                    subtitle = subtitleAt(subCues, subPos),
                    subtitleLabel = subLabel,
                    subtitleCount = subTracks.size,
                    subtitleChecked = subChecked,
                    subtitleCanPick = subTracks.isNotEmpty(),
                    onCycleSubtitle = {
                        if (subTracks.isNotEmpty()) {
                            subTrackIndex = (subTrackIndex + 1).mod(subTracks.size)
                        }
                    },
                    onToggleSubtitle = { on ->
                        // 轨列表还没回来之前不要下结论；回来且真的没有轨，才提示无字幕
                        if (on && subChecked && subTracks.isEmpty()) {
                            Toast.makeText(context, "这条视频没有字幕", Toast.LENGTH_SHORT).show()
                        } else if (on && subChecked && subTrackIndex < 0) {
                            Toast.makeText(context, "点「字幕语言」选一条字幕", Toast.LENGTH_SHORT).show()
                        }
                    },
                            fullscreen = false,
                            onTogglePlay = pressPlay,
                            onSeek = { PlayerHolder.seekTo(it); position = it },
                            onToggleFullscreen = {
                                enterFullscreen()
                            },
                            onBack = leave,
                            onTextureReady = { videoTexture = it },
                            sharedPlayerView = sharedPlayerView,
                            onToggleVertical = {
                                val d = detail
                                if (d != null) {
                                    com.lihuan.bili.ui.video.PortraitMeta.put(
                                        com.lihuan.bili.data.VideoItem(
                                            aid = d.aid,
                                            bvid = d.bvid,
                                            cid = d.cid,
                                            title = d.title,
                                            cover = d.cover,
                                            upMid = d.upMid,
                                            upName = d.upName,
                                            upFace = d.upFace,
                                            views = d.views,
                                            durationSec = d.duration,
                                            pubDate = d.pubDate,
                                        )
                                    )
                                }
                                onOpenPortrait(detail?.title.orEmpty(), detail?.cover.orEmpty())
                            },
                            onTouch = { if (coverFade.value > 0.01f) scope.launch { coverFade.snapTo(0f) } },
                            vinyl = vinyl,
                            onToggleVinyl = { vinyl = !vinyl },
                            onExitVinyl = { vinyl = false },
                            showTripleTip = tripleTip,
                            episodeCount = detail?.seasonEpisodes?.size ?: 0,
                            chapters = chapters,
                            onEpisodes = { showParts = true },
                            offline = offline,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    // 封面不放在 else 里，改成盖在播放器上面：转场那 0.3s 结束、播放器已经挂上，
                    // 但首帧可能还没解出来，以前这时露的是播放器黑底（用户看到的"黑一帧"）。
                    // 现在封面一直盖到 firstFrame 真的置位，撤的时候直接消失、不做淡出
                    if (!static && (!entered || closing || !firstFrame)) {
                        val coverUrl = NavGeo.cover.ifBlank { detail?.cover.orEmpty() }
                        if (coverUrl.isNotBlank()) {
                            val cached = remember(coverUrl) { CoverCache.get(coverUrl) }
                            if (cached != null) {
                                androidx.compose.foundation.Image(
                                    bitmap = cached,
                                    contentDescription = null,
                                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                FeedImage(
                                    coverUrl,
                                    Modifier.fillMaxSize(),
                                    RoundedCornerShape(0.dp),
                                    showShimmer = false,
                                )
                            }
                        }
                    }
                }

                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .then(shiftLayer)
                        .then(contentLayer)
                        // 底色必须排在 graphicsLayer 之后：layer 里的 alpha 管不到它，
                        // 收回时内容已经透明、这层白底却还亮着，缩到卡片位置就在封面下沿露出一条白
                        .background(pageColor),
                ) {
                if (loading && detail == null) {
                    Box(Modifier.fillMaxWidth().height(140.dp)) { LoadingRow() }
                } else if (failed) {
                    HintBox("视频加载失败", "重试", onAction = { reload++ })
                } else {
                    val data = detail
                    if (data != null) {
                        HeaderBlock(
                            data = data,
                            fans = upFans,
                            archives = upArchives,
                            following = following,
                            onToggleFollow = {
                                com.lihuan.bili.ui.components.Haptics.tap()
                                if (Session.isLogin && upMid > 0L) {
                                    val target = !following
                                    scope.launch {
                                        val code = BiliApi.setFollow(upMid, target, data.bvid)
                                        if (code == 0L) {
                                            serverFollowing = target
                                            FollowStore.put(upMid, target)
                                            // 让「我的」页的关注数重新拉一次，关注完立刻能对上
                                            Session.bumpProfile()
                                        } else {
                                            // 失败就退回服务端原状态，不做乐观翻转
                                            serverFollowing = !target
                                            FollowStore.put(upMid, !target)
                                            android.widget.Toast.makeText(
                                                context,
                                                "${if (target) "关注" else "取消关注"}失败（$code）",
                                                android.widget.Toast.LENGTH_SHORT,
                                            ).show()
                                        }
                                    }
                                }
                            },
                            onOpenUser = {
                                if (upMid > 0L) {
                                    com.lihuan.bili.ui.user.UserLocate.pin(upMid, data.bvid, data.title)
                                    onOpenUser(upMid, data.upName, data.upFace)
                                }
                            },
                        )
                        // 分P / 合集：入口挪到「简介」里操作条下面，这里只算好标题和进度
                        val parts = playParts(data)
                        val partsEntry = if (parts.size > 1) {
                            val currentIndex = parts.indexOfFirst {
                                if (data.seasonEpisodes.isNotEmpty()) it.bvid == data.bvid else it.cid == currentCid
                            }.coerceAtLeast(0)
                            val title = if (data.seasonTitle.isNotBlank()) {
                                "合集 · ${data.seasonTitle}"
                            } else {
                                "选集"
                            }
                            val subtitle = if (data.seasonEpisodes.isNotEmpty()) {
                                "第${currentIndex + 1}集 / 共${parts.size}集"
                            } else {
                                "P${currentIndex + 1} / 共${parts.size}P"
                            }
                            title to subtitle
                        } else {
                            null
                        }
                        DetailTabs(
                            tab = tab,
                            replyCount = data.reply,
                            sort = commentSort,
                            onSort = { commentSort = it },
                            onTab = { tab = it },
                            excavateOn = com.lihuan.bili.data.Settings.excavateOn,
                            blindOn = com.lihuan.bili.data.Settings.blindOn,
                            onExcavate = { startDig() },
                            onBlind = { startBlind() },
                        )
                        if (digOpen) {
                            com.lihuan.bili.ui.home.ExcavateSheet(
                                item = digItem,
                                loading = digLoading,
                                onOpen = { v ->
                                    digOpen = false
                                    if (v.bvid.isNotBlank() && v.bvid != bvid) onOpenVideo(v.bvid)
                                },
                                onNext = { digNext() },
                                onDismiss = { digOpen = false },
                            )
                        }
                        if (blindOpen) {
                            com.lihuan.bili.ui.home.BlindBoxSheet(
                                trio = trio,
                                onOpenVideo = { v ->
                                    blindOpen = false
                                    if (v.bvid.isNotBlank() && v.bvid != bvid) onOpenVideo(v.bvid)
                                },
                                onOpenUp = { v ->
                                    blindOpen = false
                                    onOpenUser(v.upMid, v.upName, v.upFace)
                                },
                                onOpenBlind = {
                                    val pick = com.lihuan.bili.ui.home.pickRandomVideo(blindPool(), exclude = bvid)
                                    if (pick != null) onOpenVideo(pick.bvid)
                                },
                                onReroll = { startBlind() },
                                onDismiss = { blindOpen = false },
                            )
                        }
                        AnimatedContent(
                            targetState = tab,
                            transitionSpec = {
                                val dir = if (targetState > initialState) 1 else -1
                                (
                                    slideInHorizontally(tween(260)) { full -> full / 5 * dir } +
                                        fadeIn(tween(200))
                                    ) togetherWith (
                                    slideOutHorizontally(tween(240)) { full -> -full / 5 * dir } +
                                        fadeOut(tween(150))
                                    )
                            },
                            label = "detailTab",
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(Unit) {
                                    detectHorizontalDragGestures(
                                        onDragStart = { swipeX = 0f },
                                        onDragEnd = {
                                            if (swipeX < -90f && tab == 0) tab = 1
                                            if (swipeX > 90f && tab == 1) tab = 0
                                            swipeX = 0f
                                        },
                                        onHorizontalDrag = { change, dragAmount ->
                                            swipeX += dragAmount
                                            change.consume()
                                        },
                                    )
                                },
                        ) { current ->
                            if (current == 0) {
                                InfoTab(
                                    data = data,
                                    online = online,
                                    ipLocation = data.pubLocation.ifBlank { videoIpLoc }.ifBlank { upIpLoc },
                                    partsTitle = partsEntry?.first.orEmpty(),
                                    partsSubtitle = partsEntry?.second.orEmpty(),
                                    onOpenParts = { showParts = true },
                                    pages = data.pages,
                                    currentCid = currentCid,
                                    onSelectPage = { page ->
                                        partCid = if (page.cid == data.cid) 0L else page.cid
                                    },
                                    descExpanded = descExpanded,
                                    onToggleDesc = { descExpanded = !descExpanded },
                                    tags = tags,
                                    onOpenTag = onOpenTag,
                                    liked = liked,
                                    coins = coins,
                                    favored = favoured,
                                    likeCount = likeCount,
                                    coinCount = coinCount,
                                    favCount = favCount,
                                    shareCount = shareCount,
                                    related = related,
                                    onOpenQueue = { showQueue = true },
                                    likePulse = likePulse,
                                    coinPulse = coinPulse,
                                    favPulse = favPulse,
                                    onLike = {
                                        com.lihuan.bili.ui.components.Haptics.tap()
                                        // 赞和踩永远只有一个能亮：点亮赞就把踩收掉
                                        if (Session.isLogin) {
                                            val target = !liked
                                            val prevLiked = liked
                                            liked = target
                                            if (target) disliked = false
                                            likeCount = (likeCount + if (target) 1 else -1).coerceAtLeast(0)
                                            likePulse += 1
                                            scope.launch {
                                                if (!BiliApi.setLike(data.aid, target)) {
                                                    // 只回滚赞自己，绝不把踩顺带点亮
                                                    liked = prevLiked
                                                    likeCount = data.like
                                                }
                                            }
                                        }
                                    },
                                    onDislike = {
                                        com.lihuan.bili.ui.components.Haptics.tap()
                                        // 踩没有撤销接口，纯本地状态；踩下去的瞬间就把赞灭掉，失败也不回头
                                        val target = !disliked
                                        disliked = target
                                        if (target && liked) {
                                            liked = false
                                            likeCount = (likeCount - 1).coerceAtLeast(0)
                                            if (Session.isLogin) {
                                                val aid = data.aid
                                                scope.launch {
                                                    if (!BiliApi.setLike(aid, false)) {
                                                        likeCount = data.like
                                                    }
                                                }
                                            }
                                        }
                                    },
                                    onCoin = {
                                        com.lihuan.bili.ui.components.Haptics.tap()
                                        // 金币立刻飞进来，不等网络回来
                                        coinPulse += 1
                                        if (Session.isLogin) {
                                            scope.launch {
                                                if (BiliApi.giveCoin(data.aid, 1, false)) {
                                                    coins += 1
                                                    coinCount += 1
                                                    coined = true
                                                    Session.bumpProfile()
                                                }
                                            }
                                        }
                                    },
                                    onFav = {
                                        com.lihuan.bili.ui.components.Haptics.tap()
                                        // 收藏/取消收藏都先弹面板：让用户自己挑夹子，不再偷偷塞进第一个
                                        if (Session.isLogin) showFav = true
                                    },
                                    // 长按点赞：一次性把赞、币、藏都点上，每个动作各弹一下
                                    onTriple = {
                                        com.lihuan.bili.ui.components.Haptics.longPress()
                                        if (Session.isLogin) {
                                            scope.launch {
                                                val aid = data.aid
                                                if (!liked) {
                                                    liked = true
                                                    disliked = false
                                                    likeCount += 1
                                                    if (BiliApi.setLike(aid, true)) {
                                                        likePulse += 1
                                                    } else {
                                                        liked = false
                                                        likeCount = data.like
                                                    }
                                                } else {
                                                    likePulse += 1
                                                }
                                                delay(140)
                                                if (!coined) {
                                                    if (BiliApi.giveCoin(aid, 2, false)) {
                                                        coins += 2
                                                        coinCount += 2
                                                        coined = true
                                                        Session.bumpProfile()
                                                    }
                                                    coinPulse += 1
                                                } else {
                                                    coinPulse += 1
                                                }
                                                delay(140)
                                                if (!favoured) {
                                                    val remembered = com.lihuan.bili.data.Prefs
                                                        .str("fav_last_ids", "")
                                                        .split(',')
                                                        .mapNotNull { it.trim().toLongOrNull() }
                                                    val add = remembered.takeIf { it.isNotEmpty() }
                                                        ?: BiliApi.favFolders().map { it.id }.take(1)
                                                    if (add.isNotEmpty() && BiliApi.favDeal(
                                                            aid,
                                                            add,
                                                            emptyList(),
                                                        )
                                                    ) {
                                                        favoured = true
                                                        com.lihuan.bili.data.FavStore.put(aid, true)
                                                        favCount += 1
                                                    }
                                                }
                                                favPulse += 1
                                                tripleTip = true
                                                com.lihuan.bili.ui.components.Haptics.confirm()
                                            }
                                        }
                                    },
                                    onShare = {
                                        com.lihuan.bili.ui.components.Haptics.tap()
                                        scope.launch {
                                            if (BiliApi.shareAdd(data.aid)) shareCount += 1
                                        }
                                        // 先出一张带封面/二维码的分享图，弹预览给人看，确认后再发
                                        shareCardBusy = true
                                        Toast.makeText(context, "正在生成分享图…", Toast.LENGTH_SHORT).show()
                                        scope.launch {
                                            val f = ShareCard.build(
                                                context = context,
                                                bvid = data.bvid,
                                                title = data.title,
                                                cover = data.cover,
                                                upName = data.upName,
                                                views = data.views,
                                                danmaku = data.danmaku,
                                                durationSec = data.duration.toLong(),
                                                pubDate = data.pubDate,
                                            )
                                            shareCardBusy = false
                                            if (f != null) {
                                                shareCardFile = f
                                            } else {
                                                // 图没画出来就退回纯链接，不让分享按钮点了个寂寞
                                                val intent = Intent(Intent.ACTION_SEND).apply {
                                                    type = "text/plain"
                                                    putExtra(
                                                        Intent.EXTRA_TEXT,
                                                        ShareCard.caption(
                                                            data.bvid,
                                                            data.title,
                                                            data.upName,
                                                        ),
                                                    )
                                                }
                                                runCatching {
                                                    context.startActivity(
                                                        Intent.createChooser(intent, "分享视频")
                                                    )
                                                }
                                            }
                                        }
                                    },
                                    onWatchLater = {
                                        com.lihuan.bili.ui.components.Haptics.tap()
                                        if (Session.isLogin && data.aid > 0L) {
                                            scope.launch {
                                                if (BiliApi.addWatchLater(data.aid)) inWatchLater = true
                                            }
                                        }
                                    },
                                    watchedLater = inWatchLater,
                                    disliked = disliked,
                                    onOpenVideo = { next ->
                                        if (next.isNotBlank()) {
                                            NavGeo.clear()
                                            onOpenVideo(next)
                                        }
                                    },
                                    onSeekTo = { ms -> PlayerHolder.seekTo(ms); position = ms },
                                )
                            } else {
                                CommentTab(
                                    aid = data.aid,
                                    upMid = data.upMid,
                                    sort = commentSort,
                                    onSort = { commentSort = it },
                                    replies = replies,
                                    pending = pendingRoots,
                                    pendingChildren = pendingChildren,
                                    backdrop = couiGlass,
                                    focusRpid = jumpComment.first,
                                    focusRoot = jumpComment.second,
                                    onCommentChanged = { commentTick++ },
                                    onSent = { text, pics, root, parent ->
                                        val self = Reply(
                                            rpid = -(System.currentTimeMillis()),
                                            uname = Session.name.ifBlank { "我" },
                                            avatar = Session.face,
                                            message = text,
                                            time = System.currentTimeMillis() / 1000,
                                            pictures = pics,
                                            parent = if (root == 0L) 0L else parent,
                                        )
                                        if (root == 0L) {
                                            pendingRoots = listOf(self) + pendingRoots
                                        } else {
                                            pendingChildren = pendingChildren +
                                                (root to (pendingChildren[root].orEmpty() + self))
                                        }
                                        commentTick++
                                    },
                                    loadingMore = replyLoading,
                                    initialLoading = repliesLoading,
                                    end = replyEnd,
                                    onLoadMore = loadMoreReplies,
                                    onOpenLink = openCommentLink,
                                    vid = data.bvid,
                                )
                            }
                        }
                    }
                }
                }
            }
            }
        }

        // 完结卡：整页最上层、盖满整屏（横竖屏共用这一处）。
        // 以前画在 16:9 播放区里，竖屏时卡比播放区高，按钮直接被裁掉；现在挂在页面这一层，
        // 不管横屏竖屏都是完整一屏，按钮一定在屏内、也不受播放器手势层影响。
        if (videoEnded && !endCardDismissed) {
            VideoEndCard(
                nextTitle = autoNextTitle,
                nextHint = autoNextHint,
                autoNextLeft = autoNextLeft,
                onNextNow = { autoNextLeft = 0; nextNow = true },
                onCancel = {
                    endedTick = 0
                    autoNextLeft = 0
                    endCardDismissed = true
                },
                onReplay = {
                    endedTick = 0
                    autoNextLeft = 0
                    videoEnded = false
                    endCardDismissed = false
                    PlayerHolder.togglePlay()
                },
                onBack = { if (fullscreen) exitFullscreen() else leave() },
                modifier = Modifier.fillMaxSize().zIndex(24f),
            )
        }

        // 系统小窗（PiP）：只铺一块播放器画面，其它内容留在原地，退出小窗立刻恢复整页
        if (AppController.pipMode) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .zIndex(30f),
            ) {
                VideoSurface(
                    detail = detail,
                    cidNow = currentCid,
                    source = source,
                    danmakuItems = shownDanmaku,
                    playing = playing,
                    buffering = buffering,
                    firstFrame = firstFrame,
                    position = position,
                    duration = duration,
                    videoReady = videoReady,
                    subtitle = subtitleAt(subCues, subPos),
                    subtitleLabel = subLabel,
                    subtitleCount = subTracks.size,
                    subtitleChecked = subChecked,
                    subtitleCanPick = subTracks.isNotEmpty(),
                    onCycleSubtitle = {
                        if (subTracks.isNotEmpty()) {
                            subTrackIndex = (subTrackIndex + 1).mod(subTracks.size)
                        }
                    },
                    onToggleSubtitle = { on ->
                        // 轨列表还没回来之前不要下结论；回来且真的没有轨，才提示无字幕
                        if (on && subChecked && subTracks.isEmpty()) {
                            Toast.makeText(context, "这条视频没有字幕", Toast.LENGTH_SHORT).show()
                        } else if (on && subChecked && subTrackIndex < 0) {
                            Toast.makeText(context, "点「字幕语言」选一条字幕", Toast.LENGTH_SHORT).show()
                        }
                    },
                    fullscreen = true,
                    controlsEnabled = false,
                    sharedPlayerView = sharedPlayerView,
                    onTogglePlay = {},
                    onSeek = {},
                    onToggleFullscreen = {},
                    onBack = {},
                    offline = offline,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        val overlayDetail = detail
        if (showParts && overlayDetail != null) {
            PartsSheet(
                data = overlayDetail,
                currentCid = currentCid,
                onDismiss = { showParts = false },
                onSelect = { part ->
                    showParts = false
                    if (part.bvid.isNotBlank() && part.bvid != overlayDetail.bvid) {
                        NavGeo.clear()
                        onSwitchEpisode(part.bvid)
                    } else {
                        partCid = if (part.cid == overlayDetail.cid) 0L else part.cid
                    }
                },
            )
        }
        val shareFile = shareCardFile
        if (shareFile != null) {
            val shot = remember(shareFile) {
                runCatching {
                    android.graphics.BitmapFactory.decodeFile(shareFile.absolutePath)
                }.getOrNull()
            }
            androidx.compose.ui.window.Dialog(onDismissRequest = { shareCardFile = null }) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(AppColors.card)
                        .padding(14.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BasicText(
                            "分享图",
                            style = AppText.title(14f).copy(
                                color = AppColors.primary,
                                fontWeight = AppText.weight(FontWeight.SemiBold),
                            ),
                        )
                        Spacer(Modifier.width(8.dp))
                        BasicText(
                            "带封面和二维码",
                            style = AppText.normal(11f).copy(color = AppColors.secondary),
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    if (shot != null) {
                        androidx.compose.foundation.Image(
                            bitmap = shot.asImageBitmap(),
                            contentDescription = null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp)),
                            contentScale = androidx.compose.ui.layout.ContentScale.FillWidth,
                        )
                    } else {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(180.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(AppColors.secondary.copy(alpha = 0.10f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText(
                                "图片生成失败",
                                style = AppText.normal(12f).copy(color = AppColors.secondary),
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(50))
                                .background(AppColors.secondary.copy(alpha = 0.12f))
                                .clickable {
                                    com.lihuan.bili.ui.components.Haptics.tap()
                                    val d = overlayDetail
                                    val text = if (d != null) {
                                        ShareCard.caption(d.bvid, d.title, d.upName)
                                    } else {
                                        ""
                                    }
                                    val cm = context.getSystemService(
                                        android.content.Context.CLIPBOARD_SERVICE
                                    ) as android.content.ClipboardManager
                                    cm.setPrimaryClip(android.content.ClipData.newPlainText("视频链接", text))
                                    Toast.makeText(context, "文案和链接已复制", Toast.LENGTH_SHORT).show()
                                    shareCardFile = null
                                }
                                .padding(vertical = 11.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText(
                                "复制文案",
                                style = AppText.title(12.5f).copy(color = AppColors.primary),
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Box(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(50))
                                .background(AppColors.accent)
                                .clickable {
                                    com.lihuan.bili.ui.components.Haptics.tap()
                                    val d = overlayDetail
                                    ShareCard.share(
                                        context = context,
                                        file = shareFile,
                                        bvid = d?.bvid.orEmpty(),
                                        title = d?.title.orEmpty(),
                                        upName = d?.upName.orEmpty(),
                                    )
                                    shareCardFile = null
                                }
                                .padding(vertical = 11.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText(
                                "分享图片",
                                style = AppText.title(12.5f).copy(color = Color.White),
                            )
                        }
                    }
                }
            }
        }

        if (showFav && overlayDetail != null) {            FavSheet(
                aid = overlayDetail.aid,
                onDismiss = { showFav = false },
                onSaved = { now, delta ->
                    val was = favoured
                    favoured = now
                    com.lihuan.bili.data.FavStore.put(overlayDetail?.aid ?: 0L, now)
                    if (delta != 0) {
                        favCount = (favCount + delta).coerceAtLeast(0)
                        favPulse += 1
                        if (now && !was) com.lihuan.bili.ui.components.Haptics.confirm()
                    } else if (now) {
                        favPulse += 1
                    }
                },
            )
        }
        if (showDanmakuInput) {
            DanmakuComposer(
                bvid = bvid,
                cid = currentCid,
                onDismiss = { showDanmakuInput = false },
                onSent = { text ->
                    localDanmaku = localDanmaku + DanmakuItem(
                        timeMs = PlayerHolder.position(),
                        mode = 1,
                        color = 0xFFFFFF,
                        text = text,
                    )
                },
            )
        }
    }
}
private data class HeroClipShape(val height: Float, val radiusX: Float, val radiusY: Float) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val h = height.coerceIn(0f, size.height)
        val rx = radiusX.coerceIn(0f, size.width / 2f)
        val ry = radiusY.coerceIn(0f, min(h, size.height) / 2f)
        val path = Path()
        path.addRoundRect(
            RoundRect(
                left = 0f,
                top = 0f,
                right = size.width,
                bottom = h,
                cornerRadius = CornerRadius(rx, ry),
            )
        )
        return Outline.Generic(path)
    }
}

/* ---------------- 播放器 ---------------- */

@Composable
private fun SharedPlayerView(
    sharedPlayerView: androidx.compose.runtime.MutableState<PlayerView?>,
    fullscreen: Boolean,
    modifier: Modifier = Modifier,
    onTextureReady: (android.view.TextureView?) -> Unit = {},
) {
    // 读一下播放器代数：起播自救会重建播放器，代数一变这里就重组，update 里把视图改绑到新实例，
    // 否则画面永远停在那只已经被 release 的播放器上（黑屏且没有任何状态回调）
    val gen = PlayerHolder.generation
    AndroidView(
        factory = { ctx ->
            sharedPlayerView.value?.let { existing ->
                (existing.parent as? android.view.ViewGroup)?.removeView(existing)
                return@AndroidView existing
            }
            val view = android.view.LayoutInflater.from(ctx)
                .inflate(com.lihuan.bili.R.layout.player_view, null) as PlayerView
            // 遮罩板必须透明：默认是整块黑，首帧出来之前铺在 TextureView 上，
            // 那就是「点开黑一帧」的第二个来源
            view.setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
            view.player = PlayerHolder.player()
            sharedPlayerView.value = view
            onTextureReady(view.videoSurfaceView as? android.view.TextureView)
            view
        },
        update = { view ->
            // 代数变了（播放器被重建）就把视图改绑到新那只上
            @Suppress("UNUSED_EXPRESSION") gen
            val p = PlayerHolder.player()
            if (view.player !== p) view.player = p
            // 一律按原生比例 Fit 居中：ZOOM 铺满会上下裁切，底部字幕直接被切掉
            view.resizeMode =
                androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
        },
        // 共享视图留给另一套布局复用：这里不摘播放器，避免 Surface 断流出黑帧
        onRelease = { },
        modifier = modifier,
    )
}

/**
 * 完结卡：整页级覆盖层，画在播放器外面、手势层和锁屏层上面。
 * 以前它画在播放器内部，横屏全屏时会被锁屏遮罩/手势层盖住，按钮看得见点不动；
 * 现在由播放页自己在最上层挂这一层，横竖屏都是满屏完整显示、点了就响应。
 */
@Composable
private fun VideoEndCard(
    nextTitle: String,
    nextHint: String,
    autoNextLeft: Int,
    onNextNow: () -> Unit,
    onCancel: () -> Unit,
    onReplay: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hasNext = nextTitle.isNotBlank()
    androidx.compose.runtime.LaunchedEffect(Unit) {
        com.lihuan.bili.ui.components.Haptics.tick()
    }
    Box(
        modifier
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xF2232B4D), Color(0xFF0B1020)),
                ),
            )
            // 点卡片空白处也吃掉事件，别把点击漏到下面播放器上
            .pointerInput(Unit) {
                detectTapGestures { }
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 30.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // 月牙：勾一段圆弧，和做梦卡是同一套夜色语言
            androidx.compose.foundation.Canvas(Modifier.size(52.dp)) {
                val rr = size.minDimension / 2f - 3.dp.toPx()
                drawArc(
                    color = Color(0xFFE3E9FF),
                    startAngle = 100f,
                    sweepAngle = 220f,
                    useCenter = false,
                    topLeft = androidx.compose.ui.geometry.Offset(center.x - rr, center.y - rr),
                    size = androidx.compose.ui.geometry.Size(rr * 2f, rr * 2f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                        width = 5.dp.toPx(),
                        cap = androidx.compose.ui.graphics.StrokeCap.Round,
                    ),
                )
            }
            Spacer(Modifier.height(16.dp))
            BasicText(
                "看完啦",
                style = AppText.title(25f).copy(
                    color = Color(0xFFF3F5FF),
                    fontWeight = AppText.weight(FontWeight.SemiBold),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                ),
            )
            Spacer(Modifier.height(7.dp))
            BasicText(
                if (hasNext) "还有下一段，要不要接着看" else "今天到这儿也行，晚安",
                style = AppText.normal(12.5f).copy(
                    color = Color(0xB3C9D2FF),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                ),
            )
            if (hasNext) {
                Spacer(Modifier.height(18.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0x14FFFFFF))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(Color(0x293AA0FF)),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            if (autoNextLeft > 0) autoNextLeft.toString() else "▶",
                            style = AppText.numbers(11.5f).copy(color = Color(0xFF8FC6FF)),
                        )
                    }
                    Spacer(Modifier.width(9.dp))
                    Column(Modifier.weight(1f)) {
                        BasicText(
                            nextHint,
                            style = AppText.normal(10f).copy(color = Color(0x99C9D2FF)),
                        )
                        Spacer(Modifier.height(2.dp))
                        BasicText(
                            nextTitle,
                            style = AppText.normal(12f).copy(color = Color(0xFFF3F5FF)),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xFF6C7BFF))
                        .clickable {
                            com.lihuan.bili.ui.components.Haptics.tick()
                            if (hasNext) onNextNow() else onReplay()
                        }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        if (hasNext) "现在就播" else "再看一遍",
                        style = AppText.normal(12.5f).copy(
                            color = Color.White,
                            fontWeight = AppText.weight(FontWeight.Medium),
                        ),
                    )
                }
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(50))
                        .background(Color(0x1FFFFFFF))
                        .clickable {
                            com.lihuan.bili.ui.components.Haptics.tick()
                            if (hasNext) onCancel() else onBack()
                        }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        if (hasNext) "不看了" else "退出播放页",
                        style = AppText.normal(12.5f).copy(color = Color(0xD9FFFFFF)),
                    )
                }
            }
            if (hasNext && autoNextLeft > 0) {
                Spacer(Modifier.height(10.dp))
                BasicText(
                    "${autoNextLeft} 秒后自动播下一个 · 随时可以叫停",
                    style = AppText.normal(10f).copy(
                        color = Color(0x80C9D2FF),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    ),
                )
            }
        }
    }
}

@Composable
private fun VideoSurface(
    detail: VideoDetail?,
    cidNow: Long = 0L,
    source: PlaySource?,
    danmakuItems: List<DanmakuItem>,
    playing: Boolean,
    position: Long,
    duration: Long,
    videoReady: Boolean,
    fullscreen: Boolean,
    /** 正在缓冲：中间显示转圈，不显示大暂停键 */
    buffering: Boolean = false,
    /** 已经真正渲染出第一帧：没出帧之前不要弹暂停键 */
    firstFrame: Boolean = true,
    controlsEnabled: Boolean = true,
    locked: Boolean = false,
    sharedPlayerView: androidx.compose.runtime.MutableState<PlayerView?>,
    onTogglePlay: () -> Unit,
    onSeek: (Long) -> Unit,
    onToggleFullscreen: () -> Unit,
    onToggleVertical: (() -> Unit)? = null,
    onTextureReady: (android.view.TextureView?) -> Unit = {},
    onBack: () -> Unit,
    onTouch: () -> Unit = {},
    /** 黑胶模式：画面换成一张旋转的唱片，只听声音（22.67） */
    vinyl: Boolean = false,
    onToggleVinyl: () -> Unit = {},
    onExitVinyl: () -> Unit = {},
    showTripleTip: Boolean = false,
    /** 番剧/影视/合集一共几集：>1 时底栏显示「选集」，点开就是 PartsSheet */
    episodeCount: Int = 0,
    onEpisodes: () -> Unit = {},
    /** 官方「分段」：>1 时进度条上打刻度，底栏露出当前章节名 */
    chapters: List<com.lihuan.bili.data.BiliApi.Chapter> = emptyList(),
    /** 正在读本地缓存：本地没有 qualities，不能弹「暂无法获取播放地址」 */
    offline: Boolean = false,
    /** CC 字幕：当前进度该显示的那一句，空串就什么都不画 */
    subtitle: String = "",
    /** 选中的字幕轨名字（「中文（自动生成）」这种），菜单里显示用 */
    subtitleLabel: String = "",
    /** 这条视频有几条字幕轨，0 就是没字幕 */
    subtitleCount: Int = 0,
    /** 轨列表是否已经拉过，没拉完之前别显示「无字幕」 */
    subtitleChecked: Boolean = false,
    /** 有多条字幕轨时，菜单里给一行「字幕语言」 */
    subtitleCanPick: Boolean = false,
    onToggleSubtitle: (Boolean) -> Unit = {},
    onCycleSubtitle: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    // 缓存到本地：点的时候先选目录，再下进去
    val startLocalDownload = com.lihuan.bili.ui.components.rememberLocalDownloader()
    // 一进来就保持干净画面：进度条、按钮全部收起来，轻点一下屏幕才亮出来
    var controlsVisible by remember { mutableStateOf(false) }
    // 进度条上那只陪看形象的气泡（保持 22.79/22.80 的老做法）
    var duckTip by remember { mutableStateOf<String?>(null) }
    var duckTipHold by remember { mutableStateOf("今天观看了 0 分钟") }
    LaunchedEffect(duckTip) {
        if (duckTip != null) {
            delay(2600)
            duckTip = null
        }
    }
    var duckReport by remember { mutableStateOf(false) }
    var duckData by remember { mutableStateOf<DuckData?>(null) }
    // 连着真播满一小时，进度条上那只自己冒一次泡报今天的时间；暂停就重新计时
    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        var sec = 0
        while (true) {
            delay(1_000)
            sec += 1
            if (sec >= 3_600) {
                sec = 0
                val d = readDuckData()
                duckData = d
                duckTipHold = duckTipText(d)
                duckTip = duckTipHold
            }
        }
    }
    // 全屏时点一下亮出控制条，顺手把系统状态栏也放出来（能看到时间和电量）；
    // 再点一下收控制条，状态栏一起收回全屏
    var statusBarsOn by remember { mutableStateOf(false) }
    val barHost = LocalContext.current
    LaunchedEffect(statusBarsOn, fullscreen) {
        if (!fullscreen) {
            if (statusBarsOn) statusBarsOn = false
            return@LaunchedEffect
        }
        var ctx: android.content.Context? = barHost
        while (ctx is android.content.ContextWrapper && ctx !is android.app.Activity) {
            ctx = ctx.baseContext
        }
        val act = ctx as? android.app.Activity ?: return@LaunchedEffect
        val win = act.window
        val bars = androidx.core.view.WindowCompat.getInsetsController(win, win.decorView)
        runCatching {
            if (statusBarsOn) {
                bars.show(androidx.core.view.WindowInsetsCompat.Type.statusBars())
            } else {
                bars.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            }
        }
    }
    // 缓冲超过 450ms 才转圈：秒开的时候一个圈都不闪
    var slowBuffer by remember { mutableStateOf(false) }
    LaunchedEffect(buffering) {
        if (buffering) {
            kotlinx.coroutines.delay(450)
            slowBuffer = buffering
        } else {
            slowBuffer = false
        }
    }

    // 起播瞬间 playing 还是 false，暂停覆盖层会闪一帧「已暂停」；真正停住 300ms 才认
    var pauseSettled by remember { mutableStateOf(false) }
    // 这条视频有没有真响过：没响过之前一律不认「暂停」，起播那一下才不会闪覆盖层
    var everPlayed by remember(detail?.bvid, cidNow) { mutableStateOf(false) }
    LaunchedEffect(playing) { if (playing) everPlayed = true }
    LaunchedEffect(playing, buffering) {
        if (playing || buffering) {
            pauseSettled = false
        } else {
            kotlinx.coroutines.delay(300)
            if (!playing) pauseSettled = true
        }
    }


    // 三点菜单用独立 Popup 弹出：要避开状态栏和标题栏，这里记下播放区顶、按钮底
    var surfaceTop by remember { mutableIntStateOf(0) }
    // 数据卡片要贴着画面底边弹，得知道画面到底占多高
    var surfaceH by remember { mutableIntStateOf(0) }
    var moreBtnBottom by remember { mutableIntStateOf(0) }
    var speedBoost by remember { mutableStateOf(false) }
    var hud by remember { mutableStateOf<String?>(null) }
    var seekPreview by remember { mutableStateOf<Long?>(null) }
    // 倍速是全局的：这集设成 1.5×，换别的视频、竖屏 feed 都是 1.5×
    var speed by remember { mutableFloatStateOf(com.lihuan.bili.data.Settings.playSpeed) }
    var showSpeed by remember { mutableStateOf(false) }
    // 播放区清晰度：当前选中档位单独存一份，切档后按钮文案立即跟着变
    var showQuality by remember { mutableStateOf(false) }
    // 投屏：同一 Wi-Fi 下搜 DLNA 电视，把当前这集的整段 mp4 推过去
    var showCast by remember { mutableStateOf(false) }
    var castScan by remember { mutableIntStateOf(0) }
    var castDevices by remember {
        mutableStateOf<List<com.lihuan.bili.data.Caster.Device>>(emptyList())
    }
    var castScanning by remember { mutableStateOf(false) }
    var castBusy by remember { mutableStateOf(false) }
    var castActive by remember { mutableStateOf(com.lihuan.bili.data.Caster.active?.name) }
    // Android 17 起「本地网络」是运行时权限：不给的话 SSDP 组播直接被系统拦掉，
    // 表现为永远"没找到电视"。所以搜之前先要权限，给完自动开搜。
    var castNeedPerm by remember { mutableStateOf(false) }
    val castPerm = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted ->
        castNeedPerm = !granted
        if (granted) castScan++
    }
    val qualityChoices = source?.qualities.orEmpty()
    var qualityQn by remember(source) {
        val cur = PlayerHolder.currentQn
        mutableIntStateOf(
            if (qualityChoices.any { it.qn == cur }) cur
            else qualityChoices.firstOrNull()?.qn ?: 0
        )
    }
    // 进来就按全局倍速放
    LaunchedEffect(speed) { PlayerHolder.setSpeed(speed) }

    // 精华雷达：整片弹幕的密度曲线只在换片/换 P 时算一次，算完塞进内存缓存
    val highlight = remember(danmakuItems, duration, cidNow, detail?.bvid) {
        val bvid = detail?.bvid.orEmpty()
        val cached = if (bvid.isNotBlank() && cidNow > 0L) {
            Highlight.cached("$bvid/$cidNow", duration)
        } else null
        if (cached != null) cached else {
            val fresh = Highlight.analyze(danmakuItems, duration)
            if (bvid.isNotBlank() && cidNow > 0L) Highlight.remember("$bvid/$cidNow", duration, fresh)
            fresh
        }
    }
    // 精华提示只在刚进来露一次，不挡画面；想再找回来走三点菜单
    var showPeakTip by remember(highlight?.peak) { mutableStateOf(highlight?.peak != null) }
    LaunchedEffect(highlight?.peak) {
        if (highlight?.peak == null) return@LaunchedEffect
        delay(9000)
        showPeakTip = false
    }

    // 睡眠定时在设置页里开，这里只负责到点暂停（退出播放页后由前台服务继续盯着）
    LaunchedEffect(com.lihuan.bili.data.SleepTimer.at) {
        if (com.lihuan.bili.data.SleepTimer.at <= 0L) return@LaunchedEffect
        while (com.lihuan.bili.data.SleepTimer.at > 0L) {
            delay(1000)
            if (com.lihuan.bili.data.SleepTimer.check()) {
                PlayerHolder.pause()
                hud = "睡眠定时到时，已暂停"
                break
            }
        }
    }

    // 右上角三点菜单（弹幕/弹幕设置/倍速/清晰度/投屏/后台听/定时关闭/双击快进/连播/下载/复制链接）
    var showMore by remember { mutableStateOf(false) }
    // 菜单里的二级面板：弹幕设置、定时关闭
    var showDanmakuSettings by remember { mutableStateOf(false) }
    var showSleepPick by remember { mutableStateOf(false) }
    // 三点菜单里的「手势」分组：下滑进全屏 / 上滑退全屏
    var showGestureMenu by remember { mutableStateOf(false) }
    // 发弹幕
    var showDanmakuSend by remember { mutableStateOf(false) }
    // 分段列表
    var showChapters by remember { mutableStateOf(false) }
    var danmakuText by remember { mutableStateOf("") }
    var danmakuSending by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val audio = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val activity = remember(context) { context.findActivity() }

    var volumeFrac by remember {
        mutableFloatStateOf(
            if (audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) > 0) {
                audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() /
                    audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            } else 0.5f
        )
    }
    // 亮度完全跟随系统：进播放页不再恢复上次的手动亮度，
    // 只有本页手势调过才临时改窗口亮度，退出播放页立刻交还系统
    var brightnessFrac by remember {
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
    // 1 = 右侧上下滑调音量（指示条贴左边），2 = 左侧上下滑调亮度（指示条贴右边）
    var gesturePanel by remember { mutableIntStateOf(0) }
    var gestureTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(gesturePanel, gestureTick) {
        if (gesturePanel != 0) {
            delay(700)
            gesturePanel = 0
        }
    }

    // 这里不再盖一层封面：转场用的封面已经由外层容器画到展开结束，
    // 此处再补一层只会重新异步取图，形成"闪一帧封面再进画面"。
    // 换视频时旧媒体已 stop + clear，播放器自己的黑场到第一帧即可。

    LaunchedEffect(locked) {
        if (locked) {
            controlsVisible = false
            showSpeed = false
            showQuality = false
        }
    }

    LaunchedEffect(controlsVisible, playing, showSpeed, showQuality, showMore) {
        if (controlsVisible && playing && !showSpeed && !showQuality && !showMore) {
            delay(4000)
            controlsVisible = false
            showSpeed = false
        }
    }
    // 控制条被单击收掉时，顺手把展开的小面板也收掉，下次亮起来不会自己弹回来
    LaunchedEffect(controlsVisible) {
        if (!controlsVisible) {
            showSpeed = false
        }
    }

    LaunchedEffect(hud) {
        if (hud != null) {
            delay(900)
            hud = null
        }
    }

    Box(
        modifier
            .onGloballyPositioned { surfaceTop = it.boundsInWindow().top.roundToInt() }
            .onSizeChanged { surfaceH = it.height }
            .background(Color.Black)
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = {
                        if (Settings.gestureTap) {
                            onTouch()
                            if (controlsVisible) {
                                // 控制条亮着：单击先把它收起来，状态栏也跟着收回全屏
                                controlsVisible = false
                                statusBarsOn = false
                            } else {
                                // 控制条隐藏：单击只负责把它带出来。
                                // 播放/暂停交给双击，避免「设了双击却总被单击暂停」
                                controlsVisible = true
                                statusBarsOn = true
                                if (!Settings.gestureDoubleTap) {
                                    com.lihuan.bili.ui.components.Haptics.tap()
                                    onTogglePlay()
                                }
                            }
                        }
                    },
                    onDoubleTap = { offset ->
                        // 双击：左右两侧快退/快进 10 秒，中间仍是播放/暂停（官方同款）
                        if (Settings.gestureDoubleTap) {
                            val w = size.width.toFloat()
                            val side = Settings.gestureDoubleSeek && w > 0f &&
                                (offset.x < w * 0.35f || offset.x > w * 0.65f)
                            if (side) {
                                com.lihuan.bili.ui.components.Haptics.tick()
                                val back = offset.x < w * 0.35f
                                val max = PlayerHolder.duration().takeIf { it > 0L } ?: duration
                                val target = (PlayerHolder.position() + if (back) -10_000L else 10_000L)
                                    .coerceIn(0L, if (max > 0L) max else Long.MAX_VALUE)
                                PlayerHolder.seekTo(target)
                                hud = if (back) "⏪ 10 秒" else "⏩ 10 秒"
                            } else {
                                com.lihuan.bili.ui.components.Haptics.tap()
                                onTogglePlay()
                            }
                        }
                    },
                    onLongPress = {
                        if (Settings.gestureLongPress) {
                            com.lihuan.bili.ui.components.Haptics.longPress()
                            PlayerHolder.setSpeed(Settings.longPressSpeed.toFloat())
                            speedBoost = true
                            hud = "${Settings.longPressSpeed}× 倍速播放中"
                        }
                    },
                    onPress = {
                        tryAwaitRelease()
                        speedBoost = false
                        if (Settings.gestureLongPress) PlayerHolder.setSpeed(speed)
                    },
                )
            }
    ) {
        SharedPlayerView(
            sharedPlayerView = sharedPlayerView,
            fullscreen = fullscreen,
            modifier = Modifier.fillMaxSize(),
            onTextureReady = onTextureReady,
        )
        // 离开小窗后把视图重新绑一次播放器（小窗那一份把视图摘走了）
        LaunchedEffect(AppController.pipMode) {
            if (!AppController.pipMode) {
                sharedPlayerView.value?.let {
                    it.player = null
                    it.player = PlayerHolder.player()
                }
            }
        }
        DanmakuLayer(
            items = danmakuItems,
            playing = playing,
            position = { PlayerHolder.position() },
            modifier = Modifier.fillMaxSize().zIndex(3f),
            // 非全屏详情页：状态栏是视频区上方单独一条（见上面的 windowInsetsTopHeight），
// 16:9 播放区本身已经落在状态栏下方，不能再加一次 systemTopInsetPx，否则顶部会空出约两行弹幕高度。
            // 全屏 / 小窗时状态栏隐藏，同样从 0 起即可。
            topInsetPx = 0f,
        )

        // 陪看形象（22.75 小黄鸭 / 22.77 多形象 / 22.78 数据管家 / 22.79 聊天气泡）：
        // 蹲在底部进度条上方跟着播放进度挪。非全屏：点一下头顶冒泡、长按开数据卡片；
        // 全屏：单击直接开卡片，不做长按（长按在那儿是倍速手势，冲突）
        if (!vinyl && Settings.duckBar) {
            val duckFrac = if (duration > 0L) {
                ((seekPreview ?: position).toFloat() / duration.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
            val duckSlide by animateFloatAsState(
                targetValue = duckFrac,
                animationSpec = tween(520, easing = LinearEasing),
                label = "duckSlide",
            )
            BoxWithConstraints(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(bottom = 7.dp)
                    .zIndex(2.6f),
            ) {
                val duckW = 30.dp
                val duckDensity = LocalDensity.current
                val maxWPx = with(duckDensity) { maxWidth.toPx() }
                val duckWPx = with(duckDensity) { duckW.toPx() }
                val duckCenterPx = (maxWPx - duckWPx) * duckSlide + duckWPx / 2f
                val edgePx = with(duckDensity) { 6.dp.toPx() }
                // 气泡宽度要量出来才能正对着鸭头居中，贴边时往里让，尾巴跟着指回鸭子
                var tipWPx by remember { mutableIntStateOf(0) }
                val tipLeftPx = if (tipWPx > 0) {
                    (duckCenterPx - tipWPx / 2f)
                        .coerceIn(edgePx, (maxWPx - tipWPx - edgePx).coerceAtLeast(edgePx))
                } else {
                    duckCenterPx
                }
                VideoDuck(
                    positionMs = position,
                    duckWidth = duckW,
                    onTap = {
                        val d = readDuckData()
                        duckData = d
                        if (fullscreen) {
                            duckTip = null
                            duckReport = true
                        } else {
                            duckTipHold = duckTipText(d)
                            duckTip = duckTipHold
                        }
                    },
                    onLongPress = {
                        if (!fullscreen) {
                            duckData = readDuckData()
                            duckTip = null
                            duckReport = true
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .offset(x = (maxWidth - duckW) * duckSlide),
                )
                AnimatedVisibility(
                    visible = duckTip != null,
                    enter = fadeIn(tween(160)),
                    exit = fadeOut(tween(220)),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .onSizeChanged { tipWPx = it.width }
                        .offset(
                            x = with(duckDensity) { tipLeftPx.toDp() },
                            y = (-38).dp,
                        ),
                ) {
                    DuckTipBubble(
                        text = duckTipHold,
                        tailCenterPx = duckCenterPx - tipLeftPx,
                    )
                }
            }
        }

        // 数据管家卡片（22.79）：卡片顶边钉在视频画面下沿，上面视频照常亮着；全屏退回底部卡片
        if (duckReport) {
            DuckReportDialog(
                skin = Settings.duckSkin,
                data = duckData ?: readDuckData(),
                onDismiss = { duckReport = false },
            )
        }

        // 底部细进度条（22.65）：横屏 / 全屏 / 半屏都在画面最下沿常驻一条淡蓝细线，
        // 控制条收起来、画面全黑的时候也能一眼看出播到哪儿了；可在设置「播放」里关掉
        if (Settings.bottomProgress && duration > 0L) {
            val barFrac = ((seekPreview ?: position).toFloat() / duration.toFloat()).coerceIn(0f, 1f)
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .zIndex(3.5f)
                    .background(Color(0x33FFFFFF)),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(barFrac.coerceAtLeast(0.002f))
                        .fillMaxHeight()
                        // 小黄鸭踩着的就是这条：统一成 B 站蓝，别再是黄的
                        .background(Color(0xFF3EA6FF)),
                )
            }
        }


        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(
                    duration,
                    fullscreen,
                    Settings.gestureSeek,
                    Settings.gestureBrightness,
                    Settings.gestureVolume,
                    Settings.gestureSwipeFull,
                    Settings.gestureSwipeExit,
                ) {
                    var mode = 0
                    var accumX = 0f
                    var accumY = 0f
                    var startX = 0f
                    var seekBase = 0L
                    // ★ 24.69：方向不再看「第一下那点位移」，改成先攒够 10dp 再判。
                    // 以前手指一落下，第一个 onDrag 的 amount 常常是斜的、竖向分量略大，
                    // 于是被判成调亮度/音量，整段滑动再横也调不回进度 ——
                    // 用户说的「滑屏幕不能快进快退」有一半是这里锁错了方向
                    var decided = false
                    // 中间竖滑超过 48dp 才认：太灵敏会在调亮度/音量时误触发全屏
                    val swipePx = 48f * density
                    val decidePx = 10f * density
                    // ★ 25.13：最上面这一条留给系统。全屏时手指从屏幕顶边往下拉是下拉状态栏 /
                    // 控制中心，这一下以前也被这里判成竖滑，面板拉下来的同时亮度或音量已经被
                    // 改了一截 —— 用户说的「下拉状态栏会调节屏幕亮度或音量」就是这里。
                    // 落在顶边这一条里的手势不认方向、也不 consume，完整交给系统
                    val sysTopPx = 42f * density
                    var fromSysEdge = false
                    detectDragGestures(
                        onDragStart = { offset ->
                            mode = 0
                            startX = offset.x
                            accumX = 0f
                            accumY = 0f
                            decided = false
                            fromSysEdge = offset.y < sysTopPx
                            seekBase = PlayerHolder.position()
                        },
                        onDrag = { change, amount ->
                            accumX += amount.x
                            accumY += amount.y
                            if (!decided && !fromSysEdge) {
                                if (abs(accumX) + abs(accumY) >= decidePx) {
                                    decided = true
                                    // 横向稍微占优就按「调进度」算（0.9 而不是 1.0）：
                                    // 人斜着划的时候横向分量往往只比竖向多一点
                                    mode = if (abs(accumX) >= abs(accumY) * 0.9f) {
                                        if (Settings.gestureSeek) 3 else -1
                                    } else {
                                        // 画面正中竖滑交给全屏：竖屏往下滑进全屏、横屏往上滑退全屏；
                                        // 不满足条件时仍然落回左边亮度 / 右边音量，老习惯不变
                                        val mid = size.width > 0 &&
                                            startX > size.width * 0.32f && startX < size.width * 0.68f
                                        when {
                                            mid && accumY > 0f && !fullscreen && Settings.gestureSwipeFull -> 4
                                            mid && accumY < 0f && fullscreen && Settings.gestureSwipeExit -> 5
                                            startX < size.width / 2f ->
                                                if (Settings.gestureBrightness) 2 else -1
                                            else -> if (Settings.gestureVolume) 1 else -1
                                        }
                                    }
                                }
                            }
                            when (mode) {
                                1 -> {
                                    gesturePanel = 1
                                    gestureTick++
                                    volumeFrac = (volumeFrac - amount.y / size.height).coerceIn(0f, 1f)
                                    audio.setStreamVolume(
                                        AudioManager.STREAM_MUSIC,
                                        (volumeFrac * audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).toInt(),
                                        0,
                                    )
                                    hud = "音量 ${(volumeFrac * 100).toInt()}%"
                                }
                                2 -> {
                                    gesturePanel = 2
                                    gestureTick++
                                    brightnessFrac = (brightnessFrac - amount.y / size.height).coerceIn(0.02f, 1f)
                                    activity?.window?.let { w ->
                                        val attrs = w.attributes
                                        attrs.screenBrightness = brightnessFrac
                                        w.attributes = attrs
                                    }
                                    hud = "亮度 ${(brightnessFrac * 100).toInt()}%"
                                }
                                3 -> {
                                    if (duration > 0) {
                                        val target = (seekBase + (accumX / size.width) * duration)
                                            .toLong()
                                            .coerceIn(0L, duration)
                                        seekPreview = target
                                        hud = "${timeText(target)} / ${timeText(duration)}"
                                    }
                                }
                                4 -> {
                                    // accumY 上面已经累加过了，这里只管提示文案，别再 +
                                    hud = if (accumY > swipePx) "松手进入全屏" else "下滑进入全屏"
                                }
                                5 -> {
                                    hud = if (-accumY > swipePx) "松手退出全屏" else "上滑退出全屏"
                                }
                                else -> Unit
                            }
                            // 还没定方向（decided=false）时不抢事件，免得把一次轻点也吃掉
                            if (decided && mode != -1) change.consume()
                        },
                        onDragEnd = {
                            seekPreview?.let { onSeek(it) }
                            seekPreview = null
                            hud = null
                            if ((mode == 4 && accumY > swipePx) || (mode == 5 && -accumY > swipePx)) {
                                com.lihuan.bili.ui.components.Haptics.tick()
                                onToggleFullscreen()
                            }
                            if (gesturePanel == 2) {
                                // 亮度是全局记忆项，松手时落盘，拖动过程中不反复写文件
                                // 不再把亮度写进 Prefs：写了一次就会在下次进播放页时被强行套上
                            }
                        },
                        onDragCancel = {
                            seekPreview = null
                            hud = null
                        },
                    )
                }
        )

        if (gesturePanel == 1) {
            GestureLevelBar(
                frac = volumeFrac,
                icon = Icons.Rounded.VolumeUp,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 18.dp),
            )
        }
        if (gesturePanel == 2) {
            GestureLevelBar(
                frac = brightnessFrac,
                icon = Icons.Rounded.Brightness6,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 18.dp),
            )
        }

        // CC 字幕：常驻字幕层，不受控制条显隐影响；控制条亮着时往上让 54dp 避开进度条
        if (Settings.subtitleOn && subtitle.isNotBlank() && controlsEnabled) {
            Box(
                Modifier
                    .fillMaxSize()
                    .zIndex(3.2f)
                    .padding(
                        start = 18.dp,
                        end = 18.dp,
                        bottom = if (controlsVisible) 54.dp else 20.dp,
                    ),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(Color(0xB3000000))
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                ) {
                    BasicText(
                        subtitle,
                        style = AppText.normal(15f).copy(
                            color = Color(0xF5FFFFFF),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                        ),
                        maxLines = 3,
                    )
                }
            }
        }
        AnimatedVisibility(
            visible = controlsVisible && controlsEnabled,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            val scrim = Brush.verticalGradient(
                listOf(Color(0x99000000), Color(0x00000000), Color(0x00000000), Color(0xCC000000)),
            )
            Box(Modifier.fillMaxSize().background(scrim)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .then(if (fullscreen) Modifier.statusBarsPadding() else Modifier)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onBack),
                        contentAlignment = Alignment.Center,
                    ) { AppIcon(Icons.Rounded.ArrowBack, Color.White, 22.dp) }

                    Spacer(Modifier.width(6.dp))
                    BasicText(
                        detail?.title.orEmpty(),
                        modifier = Modifier.weight(1f),
                        style = AppText.title(13f).copy(color = Color.White),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Box(
                        Modifier
                            .size(34.dp)
                            .onGloballyPositioned { moreBtnBottom = it.boundsInWindow().bottom.roundToInt() }
                            .clip(CircleShape)
                            .clickable {
                                com.lihuan.bili.ui.components.Haptics.tick()
                                showMore = !showMore
                            },
                        contentAlignment = Alignment.Center,
                    ) { AppIcon(Icons.Rounded.MoreVert, Color.White, 20.dp) }
                }

                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (source != null && source.qualities.isEmpty() && !offline) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0x99000000))
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            BasicText(
                                source?.message.orEmpty().let { raw ->
                                    when {
                                        raw.contains("大会员") || raw.contains("试看") || raw.contains("付费") ->
                                            "该片需开通大会员，登录后可试看 6 分钟"
                                        raw.contains("登录") || raw.contains("账号") ->
                                            "该片需要登录后观看"
                                        raw.isNotBlank() -> "取流失败：$raw"
                                        else -> "暂无法获取播放地址，请稍后重试"
                                    }
                                },
                                style = AppText.normal(12f).copy(color = Color(0xE6FFFFFF)),
                            )
                        }
                    }
                }

                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .then(if (fullscreen) Modifier.navigationBarsPadding() else Modifier)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    val peak = highlight?.peak
                    if (peak != null && showPeakTip) {
                        Row(
                            Modifier.fillMaxWidth().padding(bottom = 6.dp),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            Row(
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(Color(0xCC000000))
                                    .clickable {
                                        com.lihuan.bili.ui.components.Haptics.tap()
                                        onSeek(peak.startMs)
                                        showPeakTip = false
                                        hud = "已跳到精华 ${timeText(peak.startMs)}"
                                    }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(5.dp).clip(CircleShape).background(AppColors.accent))
                                Spacer(Modifier.width(6.dp))
                                BasicText(
                                    "精华 ${timeText(peak.startMs)}",
                                    style = AppText.numbers(10.5f).copy(color = Color.White),
                                )
                                Spacer(Modifier.width(8.dp))
                                BasicText(
                                    "直达",
                                    style = AppText.normal(10.5f).copy(color = AppColors.accent),
                                )
                            }
                        }
                    }
                    if (highlight != null) {
                        HeatBar(
                            heat = highlight.heat,
                            peak = peak,
                            duration = duration,
                            onSeek = { onSeek(it) },
                            modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                        )
                    }
                    if (chapters.size >= 2 && duration > 0L) {
                        val nowMs = seekPreview ?: position
                        val idx = chapters.indexOfLast { it.startMs <= nowMs }.coerceAtLeast(0)
                        val cur = chapters.getOrNull(idx)
                        Row(
                            Modifier
                                .padding(bottom = 2.dp)
                                .clip(RoundedCornerShape(50))
                                .clickable {
                                    com.lihuan.bili.ui.components.Haptics.tick()
                                    showChapters = true
                                }
                                .padding(horizontal = 6.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(4.dp).clip(CircleShape).background(AppColors.accent))
                            Spacer(Modifier.width(6.dp))
                            BasicText(
                                cur?.title ?: "分段",
                                modifier = Modifier.weight(1f, fill = false),
                                style = AppText.normal(10.5f).copy(color = Color.White),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.width(8.dp))
                            BasicText(
                                "${idx + 1}/${chapters.size}",
                                style = AppText.numbers(10f).copy(color = Color(0x99FFFFFF)),
                            )
                            Spacer(Modifier.width(4.dp))
                            BasicText(
                                "分段",
                                style = AppText.normal(10f).copy(color = Color(0x99FFFFFF)),
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // 播放/暂停图标整块去掉：任何状态下都不再出现，播放暂停交给双击 / 单击
                        BasicText(
                            timeText(seekPreview ?: position),
                            style = AppText.numbers(11f).copy(color = Color.White),
                        )
                        Spacer(Modifier.width(8.dp))
                        ProgressBar(
                            position = seekPreview ?: position,
                            duration = duration,
                            modifier = Modifier.weight(1f),
                            marks = if (chapters.size >= 2) chapters.drop(1).map { it.startMs } else emptyList(),
                            onSeek = { onSeek(it) },
                        )
                        Spacer(Modifier.width(8.dp))
                        BasicText(
                            timeText(duration),
                            style = AppText.numbers(11f).copy(color = Color(0xB3FFFFFF)),
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ChipText(speedLabel(speed)) {
                            com.lihuan.bili.ui.components.Haptics.tick()
                            showSpeed = !showSpeed
                        }
                        if (episodeCount > 1) {
                            Spacer(Modifier.width(8.dp))
                            ChipText("选集") {
                                com.lihuan.bili.ui.components.Haptics.tick()
                                onEpisodes()
                            }
                        }
                        if (qualityChoices.isNotEmpty()) {
                            Spacer(Modifier.width(8.dp))
                            val currentLabel = qualityChoices.firstOrNull { it.qn == qualityQn }?.label
                                ?: qualityChoices.first().label
                            ChipText(qualityShort(currentLabel)) {
                                com.lihuan.bili.ui.components.Haptics.tick()
                                showQuality = true
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        ChipText(if (Settings.danmakuEnabled) "弹幕开" else "弹幕关") {
                            com.lihuan.bili.ui.components.Haptics.tick()
                            Settings.danmakuEnabled = !Settings.danmakuEnabled
                            Settings.persistAll()
                        }
                        Spacer(Modifier.width(8.dp))
                        ChipText("发弹幕") {
                            com.lihuan.bili.ui.components.Haptics.tap()
                            showDanmakuSend = true
                        }
                        Spacer(Modifier.weight(1f))
                        val vToggle = onToggleVertical
                        if (!fullscreen && vToggle != null) {
                            Box(
                                Modifier.size(34.dp).clip(CircleShape).clickable {
                                    com.lihuan.bili.ui.components.Haptics.tick()
                                    vToggle()
                                },
                                contentAlignment = Alignment.Center,
                            ) {
                                AppIcon(Icons.Rounded.SwapVert, Color.White, 20.dp)
                            }
                        }
                        Box(
                            Modifier.size(34.dp).clip(CircleShape).clickable {
                                com.lihuan.bili.ui.components.Haptics.tick()
                                onToggleFullscreen()
                            },
                            contentAlignment = Alignment.Center,
                        ) {
                            AppIcon(
                                if (fullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                Color.White,
                                20.dp,
                            )
                        }
                    }
                }

                if (showMore) {
                    val vid = detail?.bvid.orEmpty()
                    val shareUrl = if (vid.isBlank()) "" else "https://www.bilibili.com/video/$vid"
                    // 菜单改成独立 Popup 窗口：不再被 16:9 播放区裁掉，从三点按钮下方一直开到屏幕底，里面滚动
                    val dm = LocalDensity.current
                    // 按钮底相对播放区顶的偏移（Popup 相对父布局定位），再留 6dp 空隙
                    val menuTopPx = (moreBtnBottom - surfaceTop).coerceAtLeast(0) + with(dm) { 6.dp.roundToPx() }
                    val screenH = LocalConfiguration.current.screenHeightDp
                    val panelMax = with(dm) {
                        (screenH.dp - (surfaceTop + menuTopPx).toDp() - 24.dp).coerceAtLeast(180.dp)
                    }
                    Popup(
                        alignment = Alignment.TopEnd,
                        offset = IntOffset(0, menuTopPx),
                        onDismissRequest = { showMore = false },
                        properties = PopupProperties(focusable = true, excludeFromSystemGesture = true),
                    ) {
                    Column(
                        Modifier
                            .padding(end = 10.dp)
                            .width(212.dp)
                            .heightIn(max = panelMax)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xF2171719))
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 6.dp),
                    ) {
                        MoreRow("弹幕", if (Settings.danmakuEnabled) "开" else "关") {
                            Settings.danmakuEnabled = !Settings.danmakuEnabled
                            Settings.persistAll()
                        }
                        MoreRow("手势", "下滑全屏 · 上滑退出") {
                            showGestureMenu = !showGestureMenu
                        }
                        if (showGestureMenu) {
                            MoreRow("中间下滑进入全屏", if (Settings.gestureSwipeFull) "开" else "关") {
                                Settings.gestureSwipeFull = !Settings.gestureSwipeFull
                                Settings.persistAll()
                            }
                            MoreRow("中间上滑退出全屏", if (Settings.gestureSwipeExit) "开" else "关") {
                                Settings.gestureSwipeExit = !Settings.gestureSwipeExit
                                Settings.persistAll()
                            }
                        }
                        MoreRow(
                            "CC 字幕",
                            when {
                                !Settings.subtitleOn -> "关"
                                // 轨列表还没回来：官方也是先显示「检测中」，不能先判无字幕
                                !subtitleChecked -> "检测中…"
                                subtitleCount <= 0 -> "无字幕"
                                subtitleLabel.isNotBlank() -> subtitleLabel
                                else -> "选择语言"
                            },
                        ) {
                            val on = !Settings.subtitleOn
                            Settings.subtitleOn = on
                            Settings.persistAll()
                            onToggleSubtitle(on)
                        }
                        // 多条轨（人工中文、AI 中文、日语、英语…）时按官方一样能切语言，
                        // 不再由客户端「第一条兜底」替用户瞎选
                        if (Settings.subtitleOn && subtitleCanPick) {
                            MoreRow("字幕语言", subtitleLabel.ifBlank { "选择" }) {
                                onCycleSubtitle()
                            }
                        }
                        MoreRow("倍速", speedLabel(speed)) {
                            showMore = false
                            showSpeed = true
                        }
                        MoreRow(
                            "清晰度",
                            qualityChoices.firstOrNull { it.qn == qualityQn }?.label?.let { qualityShort(it) } ?: "自动",
                        ) {
                            showMore = false
                            showQuality = true
                        }
                        MoreRow(
                            "精华雷达",
                            highlight?.peak?.let { "跳 ${timeText(it.startMs)}" }
                                ?: if (highlight == null) "弹幕太少" else "暂无",
                        ) {
                            val peak = highlight?.peak
                            if (peak != null) {
                                onSeek(peak.startMs)
                                hud = "已跳到精华 ${timeText(peak.startMs)}"
                            }
                            showMore = false
                        }
                        MoreRow("投屏", castActive ?: "搜索电视") {
                            showMore = false
                            showCast = true
                        }
                        MoreRow("弹幕设置", "透明度 / 字号 / 屏蔽") {
                            showDanmakuSettings = !showDanmakuSettings
                        }
                        if (showDanmakuSettings) {
                            DanmakuSettingsPanel(
                                onAlpha = {
                                    Settings.danmakuAlpha = it
                                    Settings.persistAll()
                                },
                                onScale = {
                                    Settings.danmakuScale = it
                                    Settings.persistAll()
                                },
                                onArea = {
                                    Settings.danmakuArea = it
                                    Settings.persistAll()
                                },
                                onShieldScroll = {
                                    Settings.danmakuShieldScroll = it
                                    Settings.persistAll()
                                },
                                onShieldTop = {
                                    Settings.danmakuShieldTop = it
                                    Settings.persistAll()
                                },
                                onShieldBottom = {
                                    Settings.danmakuShieldBottom = it
                                    Settings.persistAll()
                                },
                            )
                        }
                        MoreRow("黑胶听", if (vinyl) "开" else "关") {
                            onToggleVinyl()
                        }
                        MoreRow("后台听", if (Settings.backgroundPlay) "开" else "关") {
                            Settings.backgroundPlay = !Settings.backgroundPlay
                            Settings.persistAll()
                            Toast.makeText(
                                context,
                                if (Settings.backgroundPlay) "离开应用后继续播" else "离开应用就暂停",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                        MoreRow("定时关闭", com.lihuan.bili.data.SleepTimer.summary()) {
                            showSleepPick = !showSleepPick
                        }
                        if (showSleepPick) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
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
                                        BasicText(
                                            "$m 分钟",
                                            style = AppText.normal(12f).copy(color = Color.White),
                                        )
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
                        MoreRow("双击快进十秒", if (Settings.gestureDoubleSeek) "开" else "关") {
                            Settings.gestureDoubleSeek = !Settings.gestureDoubleSeek
                            Settings.persistAll()
                        }
                        MoreRow("播完自动连播", if (Settings.autoPlayNext) "开" else "关") {
                            Settings.autoPlayNext = !Settings.autoPlayNext
                            Settings.persistAll()
                        }
                        // 循环播放：标题一行，下面三个选项平分整宽（单集 / 列表 / 不循环），
                        // 以前挤在一行右边，菜单一窄「不循环」就被裁掉了
                        Column(
                            Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
                        ) {
                            BasicText(
                                "循环播放",
                                style = AppText.normal(13.5f).copy(color = Color.White),
                            )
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
                                                Settings.persistAll()
                                                hud = "循环播放：${pair.second}"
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
                        MoreRow("复制链接", "") {
                            if (shareUrl.isNotBlank()) {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("Cheers", shareUrl))
                                Toast.makeText(context, "链接已复制", Toast.LENGTH_SHORT).show()
                            }
                        }
                        MoreRow("下载", if (com.lihuan.bili.data.DownloadStore.isCached(vid, cidNow)) "已缓存" else "") {
                            val d = detail
                            if (d != null) startLocalDownload(d, cidNow, qualityQn)
                        }
                    }
                    }
                }



                // 正在缓冲且真的等了一会儿才转圈：刚起播那一下直接出画面，不要一闪而过的圆环
                if (buffering && !playing && controlsEnabled && detail != null && slowBuffer) {
                    Box(Modifier.fillMaxSize().zIndex(4f), contentAlignment = Alignment.Center) {
                        com.lihuan.bili.ui.components.BufferingRing(34.dp)
                    }
                }
                // 暂停时中间不再放播放三角/「已暂停」，按用户要求整块删掉；
                // 控制条收起来也靠画面停住自己判断，点一下继续照旧

                if (showSpeed) {
                    SpeedPanel(
                        speed = speed,
                        modifier = Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 64.dp),
                        onPick = { s ->
                            speed = s
                            PlayerHolder.setSpeed(s)
                            // 记成全局倍速：其它视频 / 竖屏都沿用
                            com.lihuan.bili.data.Settings.playSpeed = s
                            com.lihuan.bili.data.Prefs.put("play_speed", s.toString())
                            showSpeed = false
                        },
                    )
                }

                if (showChapters && chapters.size >= 2) {
                    val nowMs = seekPreview ?: position
                    val curIdx = chapters.indexOfLast { it.startMs <= nowMs }
                    androidx.compose.ui.window.Dialog(onDismissRequest = { showChapters = false }) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(22.dp))
                                .background(Color(0xF21C1C1E))
                                .padding(vertical = 14.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                BasicText(
                                    "分段",
                                    style = AppText.title(14f).copy(
                                        color = Color.White,
                                        fontWeight = AppText.weight(FontWeight.SemiBold),
                                    ),
                                )
                                Spacer(Modifier.width(8.dp))
                                BasicText(
                                    "${chapters.size} 段",
                                    style = AppText.numbers(11f).copy(color = Color(0x99FFFFFF)),
                                )
                                Spacer(Modifier.weight(1f))
                                BasicText(
                                    "关闭",
                                    Modifier
                                        .clip(RoundedCornerShape(50))
                                        .clickable { showChapters = false }
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    style = AppText.normal(11.5f).copy(color = Color(0xB3FFFFFF)),
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                                items(chapters.size) { i ->
                                    val c = chapters[i]
                                    val active = i == curIdx
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                com.lihuan.bili.ui.components.Haptics.tick()
                                                onSeek(c.startMs)
                                                showChapters = false
                                            }
                                            .padding(horizontal = 18.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        BasicText(
                                            timeText(c.startMs),
                                            modifier = Modifier.width(52.dp),
                                            style = AppText.numbers(11.5f).copy(
                                                color = if (active) AppColors.accent else Color(0x99FFFFFF),
                                            ),
                                        )
                                        BasicText(
                                            c.title,
                                            modifier = Modifier.weight(1f),
                                            style = AppText.normal(12.5f).copy(
                                                color = if (active) AppColors.accent else Color.White,
                                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                            ),
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (active) {
                                            Spacer(Modifier.width(8.dp))
                                            BasicText(
                                                "正在播",
                                                style = AppText.normal(10f).copy(color = Color(0x99FFFFFF)),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (showDanmakuSend) {
                    val context = LocalContext.current
                    androidx.compose.ui.window.Dialog(onDismissRequest = { if (!danmakuSending) showDanmakuSend = false }) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(22.dp))
                                .background(Color(0xF21C1C1E))
                                .padding(18.dp),
                        ) {
                            BasicText(
                                "发弹幕",
                                style = AppText.title(14f).copy(color = Color.White, fontWeight = AppText.weight(FontWeight.SemiBold)),
                            )
                            Spacer(Modifier.height(8.dp))
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0x33FFFFFF))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                            ) {
                                if (danmakuText.isEmpty()) {
                                    BasicText(
                                        "发个友善的弹幕见证当下",
                                        style = AppText.normal(13f).copy(color = Color(0x66FFFFFF)),
                                    )
                                }
                                androidx.compose.foundation.text.BasicTextField(
                                    value = danmakuText,
                                    onValueChange = { if (it.length <= 100) danmakuText = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    textStyle = AppText.normal(13f).copy(color = Color.White),
                                    cursorBrush = androidx.compose.ui.graphics.SolidColor(Color.White),
                                    singleLine = true,
                                )
                            }
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BasicText(
                                "${danmakuText.length}/100",
                                style = AppText.numbers(11f).copy(color = Color(0x66FFFFFF)),
                            )
                            Spacer(Modifier.weight(1f))
                            BasicText(
                                "将出现在 ${timeText(position)}",
                                style = AppText.numbers(11f).copy(color = Color(0x66FFFFFF)),
                            )
                            Spacer(Modifier.width(10.dp))
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (danmakuSending) Color(0x33FFFFFF) else AppColors.accent)
                                    .clickable(enabled = !danmakuSending) {
                                        val d = detail ?: return@clickable
                                        danmakuSending = true
                                        scope.launch {
                                            val result = runCatching {
                                                BiliApi.sendDanmaku(
                                                    aid = d.aid,
                                                    bvid = d.bvid,
                                                    progressMs = PlayerHolder.position(),
                                                    msg = danmakuText,
                                                )
                                            }.getOrDefault(false to "网络异常")
                                            danmakuSending = false
                                            hud = result.second
                                            if (result.first) {
                                                danmakuText = ""
                                                showDanmakuSend = false
                                            }
                                        }
                                    }
                                    .padding(horizontal = 16.dp, vertical = 7.dp),
                            ) {
                                BasicText(
                                    if (danmakuSending) "发送中" else "发送",
                                    style = AppText.normal(12.5f).copy(color = Color.White),
                                )
                            }
                        }
                    }
                }
                }
            }
        }

        // 播放区清晰度选择：8K / HDR / 杜比 / 4K 等档位由接口实际返回决定

        if (showQuality && qualityChoices.isNotEmpty()) {
            androidx.compose.ui.window.Dialog(onDismissRequest = { showQuality = false }) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color(0xF21C1C1E))
                        .padding(horizontal = 14.dp, vertical = 16.dp),
                ) {
                    BasicText(
                        "清晰度",
                        style = AppText.title(15f).copy(color = Color.White, fontWeight = AppText.weight(FontWeight.SemiBold)),
                    )
                    Spacer(Modifier.height(3.dp))
                    val qHint = when {
                        !com.lihuan.bili.data.Session.isLogin ->
                            "未登录最高 1080P，登录大会员账号后这里会多出 4K / HDR / 8K"
                        !com.lihuan.bili.data.Session.vip ->
                            "当前账号不是大会员，最高 1080P；大会员这里会出现 4K / HDR / 杜比视界 / 8K"
                        qualityChoices.any { it.qn >= 120 } ->
                            "大会员已生效：4K / HDR / 杜比视界 / 8K 需要片源与设备同时支持，不可用时自动落到可用档位"
                        else ->
                            "大会员已生效，但这条片源本身没有 4K 以上档位"
                    }
                    BasicText(
                        qHint,
                        style = AppText.normal(10.5f).copy(color = Color(0x99FFFFFF)),
                    )
                    Spacer(Modifier.height(6.dp))
                    LazyColumn(Modifier.heightIn(max = 420.dp)) {
                        items(qualityChoices) { q ->
                            val selected = q.qn == qualityQn
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (selected) AppColors.accent.copy(alpha = 0.16f)
                                        else Color.Transparent
                                    )
                                    .clickable {
                                        com.lihuan.bili.ui.components.Haptics.tick()
                                        val actual = PlayerHolder.switchQuality(q.qn)
                                        qualityQn = actual
                                        if (detail?.bvid?.isNotBlank() == true) {
                                            com.lihuan.bili.data.Prefs.put("qn_${detail.bvid}", actual)
                                        }
                                        showQuality = false
                                        hud = "清晰度 ${q.label}"
                                    }
                                    .padding(horizontal = 10.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    BasicText(
                                        q.label,
                                        style = AppText.normal(13.5f).copy(
                                            color = if (selected) AppColors.accent else Color.White,
                                            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                        ),
                                    )
                                    val note = when {
                                        q.qn == 127 -> "8K 超高清 · 需要 8K 片源与设备解码"
                                        q.qn == 126 -> "杜比视界 · HDR 动态元数据"
                                        q.qn == 125 -> "HDR 真彩 · 需要 HDR 屏幕"
                                        q.qn == 120 -> "4K 超清 · 大会员档位"
                                        q.qn == 116 -> "1080P 60 帧高帧率"
                                        else -> ""
                                    }
                                    if (note.isNotBlank()) {
                                        Spacer(Modifier.height(1.dp))
                                        BasicText(
                                            note,
                                            style = AppText.normal(10f).copy(color = Color(0x80FFFFFF)),
                                        )
                                    }
                                }
                                if (selected) {
                                    BasicText("✓", style = AppText.normal(15f).copy(color = AppColors.accent))
                                }
                            }
                        }
                    }
                }
            }
        }

        // 黑胶模式（22.67）：画面收成一张旋转的唱片，声音照常走；
        // 想回画面点卡上的「回到画面」，或者三点菜单里把「黑胶听」关掉
        if (vinyl) {
            VinylPanel(
                title = detail?.title.orEmpty(),
                upName = detail?.upName.orEmpty(),
                cover = detail?.cover.orEmpty(),
                playing = playing,
                position = seekPreview ?: position,
                duration = duration,
                onTogglePlay = onTogglePlay,
                onExit = onExitVinyl,
                modifier = Modifier.fillMaxSize().zIndex(5f),
            )
        }


        if (showTripleTip) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                Box(
                    Modifier
                        .padding(bottom = 72.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xE61C1C1E))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    BasicText(
                        "已一键三连 · 赞 / 币 / 藏",
                        style = AppText.normal(12f).copy(color = Color.White),
                    )
                }
            }
        }

        // 长按倍速期间右上角常驻一个小角标，松手才消失（比一闪而过的 HUD 更好确认状态）
        if (speedBoost) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopEnd) {
                Row(
                    Modifier
                        .padding(top = 54.dp, end = 14.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xE61C1C1E))
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(AppColors.accent),
                    )
                    Spacer(Modifier.width(6.dp))
                    BasicText(
                        "${Settings.longPressSpeed}× 播放中",
                        style = AppText.numbers(11.5f).copy(color = Color.White),
                    )
                }
            }
        }

        // 大会员片的试看：右上角常驻一枚小角标，一眼知道为什么播到一半就停
        if (source?.preview == true) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopEnd) {
                Row(
                    Modifier
                        .padding(top = if (speedBoost) 92.dp else 54.dp, end = 14.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xE61C1C1E))
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(AppColors.accent),
                    )
                    Spacer(Modifier.width(6.dp))
                    BasicText(
                        "试看 · 完整版需大会员",
                        style = AppText.normal(11.5f).copy(color = Color.White),
                    )
                }
            }
        }

        // 双击只负责播放/暂停，画面正中不再闪播放/暂停大图标
        val text = hud
        // 长按倍速不再在画面正中弹字：右上角那枚常驻角标已经够说明，中间那块留给画面
        if (text != null && !controlsVisible && !text.contains("倍速播放中")) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xCC000000))
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                ) {
                    BasicText(text, style = AppText.numbers(12f).copy(color = Color.White))
                }
            }
        }

        if (showCast) {
            com.itos.coui.dialog.Dialog(
                onDismissRequest = { showCast = false },
                confirmAction = com.itos.coui.dialog.CouiDialogAction(
                    text = "关闭",
                    onClick = { showCast = false },
                ),
                title = "投屏到电视",
                message = if (castBusy) "正在把视频推到电视…"
                else "手机和电视要连同一个 Wi-Fi，电视需支持 DLNA / 无线投屏",
                content = {
                    Column(Modifier.fillMaxWidth()) {
                        LaunchedEffect(castScan) {
                            if (com.lihuan.bili.data.Caster.needsLocalNetworkPermission(context)) {
                                castNeedPerm = true
                                castScanning = false
                                castPerm.launch(com.lihuan.bili.data.Caster.LOCAL_NETWORK_PERMISSION)
                                return@LaunchedEffect
                            }
                            castNeedPerm = false
                            castScanning = true
                            castDevices = com.lihuan.bili.data.Caster.discover(context)
                            castScanning = false
                        }
                        castActive?.let { name ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        scope.launch {
                                            com.lihuan.bili.data.Caster.stop()
                                            castActive = null
                                            android.widget.Toast.makeText(
                                                context,
                                                "已停止投屏",
                                                android.widget.Toast.LENGTH_SHORT,
                                            ).show()
                                        }
                                    }
                                    .padding(horizontal = 18.dp, vertical = 13.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    BasicText(
                                        "正在投：$name",
                                        style = AppText.normal(13.5f).copy(color = AppColors.accent),
                                    )
                                    BasicText(
                                        "点这里断开，回到手机播放",
                                        style = AppText.normal(11.5f).copy(color = AppColors.secondary),
                                    )
                                }
                                BasicText(
                                    "停止",
                                    style = AppText.normal(12.5f).copy(color = AppColors.secondary),
                                )
                            }
                        }
                        if (castScanning) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp)) {
                                BasicText(
                                    "正在搜索同一 Wi-Fi 下的电视…",
                                    style = AppText.normal(13f).copy(color = AppColors.secondary),
                                )
                            }
                        } else if (castNeedPerm) {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 18.dp, vertical = 14.dp),
                            ) {
                                BasicText(
                                    "系统还没允许「本地网络」权限，搜不到电视。允许之后才能发现同一 Wi-Fi 下的电视。",
                                    style = AppText.normal(12.5f).copy(color = AppColors.secondary),
                                )
                                BasicText(
                                    "去授权",
                                    style = AppText.normal(13f).copy(color = AppColors.accent),
                                    modifier = Modifier.padding(top = 10.dp).clickable {
                                        castPerm.launch(
                                            com.lihuan.bili.data.Caster.LOCAL_NETWORK_PERMISSION
                                        )
                                    },
                                )
                            }
                        } else if (castDevices.isEmpty()) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp)) {
                                BasicText(
                                    "没找到电视。" +
                                        (com.lihuan.bili.data.Caster.lastProblem?.let { "$it\n" } ?: "") +
                                        "确认电视已开机、和手机在同一 Wi-Fi，再试一次。",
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
                                                    bvid = detail?.bvid.orEmpty(),
                                                    cid = cidNow,
                                                    qn = qualityQn,
                                                    title = detail?.title.orEmpty(),
                                                    device = device,
                                                )
                                                castBusy = false
                                                android.widget.Toast.makeText(
                                                    context,
                                                    r.second,
                                                    android.widget.Toast.LENGTH_SHORT,
                                                ).show()
                                                if (r.first) {
                                                    castActive = device.name
                                                    showCast = false
                                                    PlayerHolder.pause()
                                                }
                                            }
                                        }
                                        .padding(horizontal = 18.dp, vertical = 13.dp),
                                ) {
                                    BasicText(
                                        device.name,
                                        style = AppText.normal(13.5f).copy(color = AppColors.primary),
                                    )
                                }
                            }
                        }
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 2.dp)
                                .height(0.5.dp)
                                .background(AppColors.divider),
                        )
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !castScanning && !castBusy) { castScan++ }
                                .padding(horizontal = 18.dp, vertical = 12.dp),
                        ) {
                            BasicText(
                                "重新搜索",
                                style = AppText.normal(13f).copy(color = AppColors.accent),
                            )
                        }
                    }
                },
            )
        }
    }
}

/**
 * 黑胶模式（22.67）：封面裁成圆片压在唱片上，播的时候慢慢转；
 * 下面留标题 / UP / 进度和两个按钮，声音正常走，画面不占带宽注意力。
 */
@Composable
private fun VinylPanel(
    title: String,
    upName: String,
    cover: String,
    playing: Boolean,
    position: Long,
    duration: Long,
    onTogglePlay: () -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "vinyl")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(16000, easing = LinearEasing),
        ),
        label = "vinylAngle",
    )
    val frac = if (duration > 0L) (position.toFloat() / duration.toFloat()).coerceIn(0f, 1f) else 0f
    // 声波相位：播着的时候一圈一圈往外荡，暂停就停在原地
    val wavePhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2600, easing = LinearEasing),
        ),
        label = "vinylWave",
    )
    // 尺寸跟着画面高度走：横屏全屏、半屏、竖屏都能完整露出底部按钮，不再把「回到画面」挤出屏幕
    BoxWithConstraints(
        modifier.background(
            Brush.verticalGradient(listOf(Color(0xFF17161C), Color(0xFF0B0B0E))),
        ),
    ) {
        val disc = (maxHeight * 0.42f).coerceIn(116.dp, 214.dp)
        val art = disc * 0.52f
        val gap = (maxHeight * 0.022f).coerceIn(6.dp, 16.dp)
        val waveTint = AppColors.accent
        Column(
            Modifier.fillMaxSize().padding(horizontal = 26.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier
                    .size(disc)
                    .clickable {
                        com.lihuan.bili.ui.components.Haptics.tick()
                        onTogglePlay()
                    },
                contentAlignment = Alignment.Center,
            ) {
                // 声波环（22.75）：播着的时候从唱片边缘往外一圈圈荡开，越远越淡；暂停就收成一圈静止的淡环
                Canvas(Modifier.fillMaxSize()) {
                    val r = size.minDimension / 2f
                    val count = 3
                    for (i in 0 until count) {
                        val p = if (playing) {
                            (wavePhase + i.toFloat() / count) % 1f
                        } else {
                            i.toFloat() / count
                        }
                        val radius = r * (1.0f + p * 0.36f)
                        val alpha = (if (playing) (1f - p) else 0.30f) * 0.26f
                        drawCircle(
                            color = waveTint.copy(alpha = alpha),
                            radius = radius,
                            style = androidx.compose.ui.graphics.drawscope.Stroke(
                                width = (2.2f * (1f - p * 0.45f)).dp.toPx(),
                            ),
                        )
                    }
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { rotationZ = if (playing) angle else 0f },
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        val r = size.minDimension / 2f
                        drawCircle(Color(0xFF0A0A0C), radius = r)
                        // 一圈细沟槽：不转的时候也像张唱片
                        for (i in 1..6) {
                            drawCircle(
                                color = Color(0x1FFFFFFF),
                                radius = r * (0.95f - i * 0.052f),
                                style = androidx.compose.ui.graphics.drawscope.Stroke(0.7.dp.toPx()),
                            )
                        }
                        drawCircle(Color(0xFF232327), radius = r * 0.92f, style = androidx.compose.ui.graphics.drawscope.Stroke(1.2.dp.toPx()))
                    }
                    Box(
                        Modifier
                            .align(Alignment.Center)
                            .size(art)
                            .clip(CircleShape),
                    ) {
                        com.lihuan.bili.ui.components.FeedImage(
                            cover,
                            Modifier.fillMaxSize(),
                            CircleShape,
                            placeholder = Color(0xFF1C1C1E),
                        )
                        // 中间那圈唱片孔
                        Box(
                            Modifier
                                .align(Alignment.Center)
                                .size(art * 0.115f)
                                .clip(CircleShape)
                                .background(Color(0xE60B0B0E)),
                        )
                    }
                }
            }
            Spacer(Modifier.height(gap))
            BasicText(
                title.ifBlank { "正在播放" },
                style = AppText.title(14.5f).copy(
                    color = Color(0xFFF3F3F6),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                ),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            BasicText(
                buildString {
                    if (upName.isNotBlank()) append(upName).append(" · ")
                    append("黑胶听 · 只听声音")
                },
                style = AppText.normal(11f).copy(color = Color(0x8FFFFFFF)),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(gap))
            // 自己的细进度条：黑胶模式下没有控制层，这行就是唯一的进度提示
            Box(Modifier.width(206.dp).height(3.dp).clip(RoundedCornerShape(50)).background(Color(0x1FFFFFFF))) {
                Box(
                    Modifier
                        .fillMaxWidth(frac.coerceAtLeast(0.002f))
                        .fillMaxHeight()
                        .background(Color(0xFF3EA6FF)),
                )
            }
            Spacer(Modifier.height(5.dp))
            BasicText(
                "${timeText(position)} / ${timeText(duration)}",
                style = AppText.numbers(10.5f).copy(color = Color(0x8FFFFFFF)),
            )
            Spacer(Modifier.height(gap))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0x1FFFFFFF))
                        .clickable {
                            com.lihuan.bili.ui.components.Haptics.tick()
                            onTogglePlay()
                        }
                        .padding(horizontal = 18.dp, vertical = 9.dp),
                ) {
                    BasicText(
                        if (playing) "暂停" else "播放",
                        style = AppText.normal(12f).copy(color = Color(0xF2FFFFFF)),
                    )
                }
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(AppColors.accent)
                        .clickable {
                            com.lihuan.bili.ui.components.Haptics.tick()
                            onExit()
                        }
                        .padding(horizontal = 18.dp, vertical = 9.dp),
                ) {
                    BasicText(
                        "回到画面",
                        style = AppText.normal(12f).copy(
                            color = Color.White,
                            fontWeight = AppText.weight(FontWeight.Medium),
                        ),
                    )
                }
            }
        }
        // 右上角常驻退出：不管画面多矮、内容多挤，这一颗一定看得见
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding(top = 10.dp, end = 14.dp)
                .clip(RoundedCornerShape(50))
                .background(Color(0x1FFFFFFF))
                .clickable {
                    com.lihuan.bili.ui.components.Haptics.tick()
                    onExit()
                }
                .padding(horizontal = 14.dp, vertical = 7.dp),
        ) {
            BasicText(
                "回到画面",
                style = AppText.normal(11.5f).copy(color = Color(0xE6FFFFFF)),
            )
        }
    }
}


/** 倍速面板的档位：两行四列刚好铺满，不再挤成一长条 */
private val SPEED_PRESETS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 2.5f, 3f)

/**
 * 播放器左上角弹出的倍速面板（22.65）：
 * 上面一行标题带当前倍速，中间 2×4 的档位格子，最下面一条「自定义」——
 * 点开换成 [-] 1.6× [+] 的步进器，0.5 ~ 3.0 每按一下走 0.1，用完再收起。
 */
@Composable
private fun SpeedPanel(
    speed: Float,
    onPick: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    var custom by remember { mutableStateOf(false) }
    var value by remember { mutableFloatStateOf(speed.coerceIn(0.5f, 3f)) }
    Column(
        modifier
            .width(232.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xD91C1C1E))
            .padding(horizontal = 10.dp, vertical = 9.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BasicText(
                "播放速度",
                style = AppText.normal(11f).copy(color = Color(0xB3FFFFFF)),
            )
            Spacer(Modifier.weight(1f))
            BasicText(
                speedLabel(speed),
                style = AppText.numbers(11.5f).copy(color = Color(0xFF3AA0FF)),
            )
        }
        Spacer(Modifier.height(8.dp))
        if (!custom) {
            SPEED_PRESETS.chunked(4).forEachIndexed { i, row ->
                if (i > 0) Spacer(Modifier.height(5.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    row.forEach { s ->
                        SpeedChip(
                            label = speedLabel(s),
                            active = abs(s - speed) < 0.01f,
                            modifier = Modifier.weight(1f),
                        ) { onPick(s) }
                    }
                }
            }
            Spacer(Modifier.height(5.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0x1AFFFFFF))
                    .clickable {
                        com.lihuan.bili.ui.components.Haptics.tick()
                        value = speed.coerceIn(0.5f, 3f)
                        custom = true
                    }
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    if (speed in SPEED_PRESETS) "自定义倍速" else "自定义 ${speedLabel(speed)}",
                    style = AppText.normal(11.5f).copy(color = Color(0xD9FFFFFF)),
                )
            }
        } else {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Box(
                    Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Color(0x1AFFFFFF))
                        .clickable {
                            com.lihuan.bili.ui.components.Haptics.tick()
                            value = ((value - 0.1f) * 10f).roundToInt().coerceIn(5, 30) / 10f
                        },
                    contentAlignment = Alignment.Center,
                ) { BasicText("－", style = AppText.normal(15f).copy(color = Color.White)) }
                BasicText(
                    speedLabel(value),
                    modifier = Modifier.width(74.dp),
                    style = AppText.numbers(17f).copy(
                        color = Color.White,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    ),
                )
                Box(
                    Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Color(0x1AFFFFFF))
                        .clickable {
                            com.lihuan.bili.ui.components.Haptics.tick()
                            value = ((value + 0.1f) * 10f).roundToInt().coerceIn(5, 30) / 10f
                        },
                    contentAlignment = Alignment.Center,
                ) { BasicText("＋", style = AppText.normal(15f).copy(color = Color.White)) }
            }
            Spacer(Modifier.height(3.dp))
            BasicText(
                "0.5× ~ 3.0×，每按一下走 0.1×",
                modifier = Modifier.fillMaxWidth(),
                style = AppText.normal(9.5f).copy(
                    color = Color(0x80FFFFFF),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                ),
            )
            Spacer(Modifier.height(7.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0x1AFFFFFF))
                        .clickable {
                            com.lihuan.bili.ui.components.Haptics.tick()
                            custom = false
                        }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText("返回档位", style = AppText.normal(11f).copy(color = Color(0xB3FFFFFF)))
                }
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF3AA0FF))
                        .clickable {
                            com.lihuan.bili.ui.components.Haptics.tick()
                            onPick(value)
                        }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText("用这个速度", style = AppText.normal(11f).copy(color = Color.White))
                }
            }
        }
    }
}

@Composable
private fun SpeedChip(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) Color(0x4DFFFFFF) else Color(0x14FFFFFF))
            .clickable {
                com.lihuan.bili.ui.components.Haptics.tick()
                onClick()
            }
            .padding(vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            label,
            style = AppText.numbers(11.5f).copy(color = if (active) Color.White else Color(0xD9FFFFFF)),
        )
    }
}

private fun speedLabel(speed: Float): String =
    if (speed == speed.toInt().toFloat()) "${speed.toInt()}.0×" else "${speed}×"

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
private fun ChipText(text: String, onClick: () -> Unit) {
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
/** 弹幕热度条：96 根柱子就是整片观众的心跳，点哪根跳哪段。 */
@Composable
private fun HeatBar(
    heat: List<Float>,
    peak: Highlight.Peak?,
    duration: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    var barWidth by remember { mutableIntStateOf(1) }
    val accent = AppColors.accent
    Box(
        modifier
            .height(14.dp)
            .onSizeChanged { barWidth = it.width.coerceAtLeast(1) }
            .pointerInput(duration, heat) {
                detectTapGestures { offset ->
                    if (duration > 0L && barWidth > 0) {
                        onSeek((offset.x / barWidth * duration).toLong())
                    }
                }
            }
            .drawBehind {
                val n = heat.size
                if (n == 0) return@drawBehind
                // 精华区间先压一层薄底，一眼看出哪段被标成精华
                if (peak != null && duration > 0L) {
                    val startX = size.width * peak.startMs / duration.toFloat()
                    val endX = size.width * peak.endMs / duration.toFloat()
                    drawRoundRect(
                        color = accent.copy(alpha = 0.14f),
                        topLeft = Offset(startX, 0f),
                        size = Size((endX - startX).coerceAtLeast(1f), size.height),
                        cornerRadius = CornerRadius(3.dp.toPx()),
                    )
                }
                val gap = 1.dp.toPx()
                val bw = ((size.width - gap * (n - 1)) / n).coerceAtLeast(1f)
                for (i in 0 until n) {
                    val v = heat[i].coerceIn(0f, 1f)
                    val h = (v * size.height).coerceAtLeast(1f)
                    drawRoundRect(
                        color = if (v > 0.7f) {
                            accent.copy(alpha = 0.9f)
                        } else {
                            Color.White.copy(alpha = 0.20f)
                        },
                        topLeft = Offset(i * (bw + gap), size.height - h),
                        size = Size(bw, h),
                        cornerRadius = CornerRadius(bw / 2f),
                    )
                }
            },
    )
}

@Composable
private fun ProgressBar(
    position: Long,
    duration: Long,
    modifier: Modifier = Modifier,
    /** 分段边界（毫秒）：在这几个位置画一道小竖线，看得出片子被切成几段 */
    marks: List<Long> = emptyList(),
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
                    if (barWidth > 0 && duration > 0) {
                        onSeek((offset.x / barWidth * duration).toLong())
                    }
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
                            onSeek((PlayerHolder.position() + (amount.x / barWidth) * duration).toLong())
                        }
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        // 灰色轨道
        Box(
            Modifier.fillMaxWidth().height(3.dp)
                .clip(RoundedCornerShape(50))
                .background(Color(0x4DFFFFFF)),
        )
        // 已播填充：固定蓝色（以前跟着主题色走，主题色偏黄时整条变黄）
        Box(
            Modifier.fillMaxWidth(fraction).height(3.dp)
                .align(Alignment.CenterStart)
                .clip(RoundedCornerShape(50))
                .background(Color(0xFF3EA6FF)),
        )
        // 分段刻度：压在最上面，谁都能看见片子在哪儿断
        if (marks.isNotEmpty() && duration > 0L) {
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                val h = 7.dp.toPx()
                marks.forEach { m ->
                    val x = (m.toFloat() / duration).coerceIn(0f, 1f) * size.width
                    drawLine(
                        color = Color(0xCCFFFFFF),
                        start = androidx.compose.ui.geometry.Offset(x, (size.height - h) / 2f),
                        end = androidx.compose.ui.geometry.Offset(x, (size.height + h) / 2f),
                        strokeWidth = 1.5.dp.toPx(),
                    )
                }
            }
        }
    }
}

/* ---------------- 简介 / 评论 ---------------- */

@Composable
private fun HeaderBlock(
    data: VideoDetail,
    fans: Long,
    archives: Long = 0L,
    following: Boolean,
    onToggleFollow: () -> Unit,
    onOpenUser: () -> Unit,
) {
    VideoHeader(
        upName = data.upName,
        upFace = data.upFace,
        // 粉丝数后面补一个投稿数：一眼看出这个 UP 是常更还是偶尔发
        meta = buildString {
            if (fans > 0L) append("${formatCount(fans)} 粉丝")
            if (archives > 0L) {
                if (isNotEmpty()) append(" · ")
                append("${formatCount(archives)} 投稿")
            }
        },
        following = following,
        onToggleFollow = onToggleFollow,
        onOpenUser = onOpenUser,
        interactive = true,
    )
}

/** 页面里的 UP 信息头：标题挪进「简介」里，这里只留 UP 主和关注按钮。 */
@Composable
private fun VideoHeader(
    upName: String,
    upFace: String,
    meta: String,
    following: Boolean,
    onToggleFollow: () -> Unit,
    onOpenUser: () -> Unit,
    interactive: Boolean,
) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FeedImage(
            upFace,
            if (interactive) {
                Modifier.size(38.dp).clip(CircleShape).clickable(onClick = onOpenUser)
            } else {
                Modifier.size(38.dp).clip(CircleShape)
            },
            CircleShape,
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            BasicText(
                upName,
                modifier = if (interactive) Modifier.clickable(onClick = onOpenUser) else Modifier,
                style = AppText.title(13.5f).copy(color = AppColors.primary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (meta.isNotBlank()) {
                BasicText(
                    meta,
                    style = AppText.normal(10.5f).copy(color = AppColors.secondary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        FollowButton(
            following = following,
            onClick = onToggleFollow,
            enabled = interactive,
        )
    }
}

/** 粉色实心「关注」/ 浅灰「已关注」，官方就是这两副样子。 */
@Composable
private fun FollowButton(following: Boolean, onClick: () -> Unit, enabled: Boolean = true) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .background(if (following) AppColors.card else AppColors.accent)
            .padding(horizontal = 14.dp, vertical = 6.dp),
    ) {
        BasicText(
            if (following) "已关注" else "关注",
            style = AppText.title(12f).copy(
                color = if (following) AppColors.secondary else Color.White,
                fontWeight = AppText.weight(FontWeight.Medium),
            ),
        )
    }
}

@Composable
private fun DetailTabs(
    tab: Int,
    replyCount: Long,
    sort: Int,
    onSort: (Int) -> Unit,
    onTab: (Int) -> Unit,
    /** 评论后面那两个小入口：设置里关掉就整颗不画 */
    excavateOn: Boolean = false,
    blindOn: Boolean = false,
    onExcavate: () -> Unit = {},
    onBlind: () -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TabLabel("简介", tab == 0) {
            com.lihuan.bili.ui.components.Haptics.tick()
            onTab(0)
        }
        Spacer(Modifier.width(18.dp))
        TabLabel("评论 ${formatCount(replyCount)}", tab == 1) {
            com.lihuan.bili.ui.components.Haptics.tick()
            onTab(1)
        }
        if (excavateOn) {
            Spacer(Modifier.width(8.dp))
            MiniEntry("⏳") { onExcavate() }
        }
        if (blindOn) {
            Spacer(Modifier.width(6.dp))
            MiniEntry("🎲") { onBlind() }
        }
        Spacer(Modifier.weight(1f))
        if (tab == 1) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(AppColors.primary.copy(alpha = 0.06f))
                    .clickable {
                        com.lihuan.bili.ui.components.Haptics.tick()
                        onSort(if (sort == 1) 0 else 1)
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    if (sort == 1) "按热度" else "按时间",
                    style = AppText.normal(11f).copy(color = AppColors.primary),
                )
                Spacer(Modifier.width(3.dp))
                AppIcon(Icons.Rounded.SwapVert, AppColors.secondary, 13.dp)
            }
        }
    }
}

@Composable
private fun TabLabel(text: String, selected: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BasicText(
            text,
            style = AppText.title(14f).copy(
                color = if (selected) AppColors.primary else AppColors.secondary,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            ),
        )
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier
                .width(if (selected) 16.dp else 0.dp)
                .height(3.dp)
                .clip(RoundedCornerShape(50))
                .background(AppColors.accent),
        )
    }
}

/** 评论行里的 26dp 小圆按钮：只放一个 emoji，和首页顶上那两颗一个路子，不抢「评论」的位置 */
@Composable
private fun MiniEntry(emoji: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(26.dp)
            .clip(CircleShape)
            .background(AppColors.primary.copy(alpha = 0.06f))
            .clickable {
                com.lihuan.bili.ui.components.Haptics.tick()
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            emoji,
            style = AppText.normal(13f).copy(lineHeight = 13.sp),
        )
    }
}

@Composable
private fun InfoTab(
    data: VideoDetail,
    online: Long,
    ipLocation: String = "",
    partsTitle: String = "",
    partsSubtitle: String = "",
    onOpenParts: () -> Unit = {},
    pages: List<com.lihuan.bili.data.VideoPage> = emptyList(),
    currentCid: Long = 0L,
    onSelectPage: (com.lihuan.bili.data.VideoPage) -> Unit = {},
    descExpanded: Boolean,
    onToggleDesc: () -> Unit,
    tags: List<String> = emptyList(),
    onOpenTag: (String) -> Unit = {},
    liked: Boolean,
    coins: Int,
    favored: Boolean,
    likeCount: Long,
    coinCount: Long,
    favCount: Long,
    shareCount: Long,
    related: List<VideoItem>,
    onOpenQueue: () -> Unit = {},
    likePulse: Int = 0,
    coinPulse: Int = 0,
    favPulse: Int = 0,
    onLike: () -> Unit,
    onCoin: () -> Unit,
    onFav: () -> Unit,
    onTriple: () -> Unit = {},
    onShare: () -> Unit,
    onWatchLater: () -> Unit,
    watchedLater: Boolean,
    disliked: Boolean,
    onDislike: () -> Unit,
    onOpenVideo: (String) -> Unit,
    onSeekTo: (Long) -> Unit = {},
) {
    val context = LocalContext.current
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 28.dp),
    ) {
        item {
            // 标题、播放数据、BV 号都归到「简介」里，跟官方一致
            Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
                BasicText(
                    data.title,
                    modifier = Modifier.combinedClickable(
                        interactionSource = remember {
                            androidx.compose.foundation.interaction.MutableInteractionSource()
                        },
                        indication = null,
                        onClick = {},
                        // 标题长按直接复制全文，比截图找字方便
                        onLongClick = {
                            com.lihuan.bili.ui.components.Haptics.tick()
                            com.lihuan.bili.ui.components.copyToClipboard(
                                context, data.title, "标题已复制",
                            )
                        },
                    ),
                    style = AppText.title(16f).copy(
                        color = AppColors.primary,
                        fontWeight = AppText.weight(FontWeight.SemiBold),
                    ),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText(
                        listOf(
                            "${formatCount(data.views)} 播放",
                            "${formatCount(data.danmaku)} 弹幕",
                            formatDate(data.pubDate),
                        ).filter { it.isNotBlank() }.joinToString("  ·  "),
                        style = AppText.numbers(10.5f).copy(color = AppColors.secondary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (online > 0) {
                        Spacer(Modifier.width(8.dp))
                        BasicText(
                            "${formatCount(online)}人正在看",
                            style = AppText.numbers(10.5f).copy(color = AppColors.accent),
                        )
                    }
                }
                // IP 属地单独一行：塞在日期后面会被省略号截掉，等于没显示
                if (ipLocation.isNotBlank()) {
                    Spacer(Modifier.height(3.dp))
                    BasicText(
                        "IP属地：$ipLocation",
                        style = AppText.numbers(10.5f).copy(color = AppColors.secondary),
                    )
                }
                Spacer(Modifier.height(4.dp))
                BasicText(
                    data.bvid,
                    modifier = Modifier.pointerInput(data.bvid) {
                        // 长按 BV 号直接复制，粘到搜索框里能直达这个视频
                        detectTapGestures(
                            onLongPress = {
                                val clipboard = context.getSystemService(
                                    android.content.Context.CLIPBOARD_SERVICE,
                                ) as android.content.ClipboardManager
                                clipboard.setPrimaryClip(
                                    android.content.ClipData.newPlainText("bvid", data.bvid),
                                )
                                android.widget.Toast.makeText(
                                    context,
                                    "已复制 ${data.bvid}",
                                    android.widget.Toast.LENGTH_SHORT,
                                ).show()
                            },
                        )
                    },
                    style = AppText.numbers(10.5f).copy(color = AppColors.secondary.copy(alpha = 0.7f)),
                )
            }
        }
        if (tags.isNotEmpty()) {
            item {
                androidx.compose.foundation.lazy.LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 6.dp),
                ) {
                    items(tags.size) { i ->
                        val tag = tags[i]
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(AppColors.card)
                                .clickable {
                                    com.lihuan.bili.ui.components.Haptics.tap()
                                    onOpenTag(tag)
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            BasicText(
                                tag,
                                style = AppText.normal(12f).copy(color = AppColors.primary),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
        if (data.desc.isNotBlank()) {
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                    // 简介里的链接同全站一致：上色、点得动（BV 号进播放页，外链开网页）
                    CommentText(
                        text = data.desc,
                        style = AppText.normal(12.5f).copy(color = AppColors.secondary),
                        maxLines = if (descExpanded) 30 else 3,
                    )
                    Spacer(Modifier.height(4.dp))
                    BasicText(
                        if (descExpanded) "收起" else "展开更多",
                        modifier = Modifier.clickable(onClick = onToggleDesc),
                        style = AppText.numbers(11.5f).copy(color = AppColors.secondary),
                    )
                }
            }
        }
        item {
            ConclusionCard(
                bvid = data.bvid,
                cid = currentCid,
                upMid = data.upMid,
                onSeekTo = onSeekTo,
            )
        }
        item {
            ActionRow(
                likeCount = likeCount,
                coinCount = coinCount,
                favCount = favCount,
                shareCount = shareCount,
                liked = liked,
                coined = coins > 0,
                favoured = favored,
                watchedLater = watchedLater,
                disliked = disliked,
                onLike = onLike,
                onCoin = onCoin,
                onFav = onFav,
                onTriple = onTriple,
                likePulse = likePulse,
                coinPulse = coinPulse,
                favPulse = favPulse,
                onShare = onShare,
                onWatchLater = onWatchLater,
                onDislike = onDislike,
            )
        }
        if (pages.size > 1) {
            item {
                // 多 P 视频的分P 格子，跟官方一样放在操作栏下面，直接点就能换 P
                Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp)) {
                    pages.chunked(3).forEachIndexed { rowIndex, rowPages ->
                        if (rowIndex > 0) Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            rowPages.forEach { page ->
                                val selected = page.cid == currentCid
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .height(56.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (selected) AppColors.accent.copy(alpha = 0.13f) else AppColors.card,
                                        )
                                        .clickable { onSelectPage(page) }
                                        .padding(horizontal = 6.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    // 每一 P 都带上自己的标题和时长，跟官方的分集列表一致；
                                    // 标题太长就省略，不会把格子撑变形
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center,
                                    ) {
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            BasicText(
                                                "P${page.page}",
                                                style = AppText.numbers(10f).copy(
                                                    color = if (selected) AppColors.accent else AppColors.secondary,
                                                    fontWeight = AppText.weight(FontWeight.SemiBold),
                                                ),
                                            )
                                            Spacer(Modifier.weight(1f))
                                            if (page.duration > 0) {
                                                BasicText(
                                                    formatDuration(page.duration),
                                                    style = AppText.numbers(9f).copy(color = AppColors.secondary),
                                                    maxLines = 1,
                                                )
                                            }
                                        }
                                        Spacer(Modifier.height(2.dp))
                                        BasicText(
                                            page.part.ifBlank { "第${page.page}P" },
                                            modifier = Modifier.fillMaxWidth(),
                                            style = AppText.normal(11f).copy(
                                                color = if (selected) AppColors.accent else AppColors.primary,
                                                textAlign = TextAlign.Center,
                                            ),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                            repeat(3 - rowPages.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
        if (partsTitle.isNotBlank()) {
            item {
                // 合集的入口放在点赞/投币这条操作栏下面，不再顶在 UP 主信息下面
                Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    PartsBar(partsTitle, partsSubtitle, onOpenParts)
                }
            }
        }
        if (related.isNotEmpty()) {
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        "相关推荐",
                        modifier = Modifier.weight(1f),
                        style = AppText.title(13f).copy(color = AppColors.primary),
                    )
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { onOpenQueue() }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicText(
                            "播放队列",
                            style = AppText.title(11.5f).copy(color = AppColors.accent),
                        )
                    }
                }
            }
            val shortRelated = related.take(12)
            items(shortRelated.size, key = { i -> "rel_" + shortRelated[i].bvid + "_" + i }) { i ->
                val item = shortRelated[i]
                CouiFeedCard(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 3.dp),
                    contentPadding = 8.dp,
                ) {
                    RelatedRow(item) { if (item.bvid.isNotBlank()) onOpenVideo(item.bvid) }
                }
            }
        }
    }
}

@Composable
private fun RelatedRow(item: VideoItem, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            FeedImage(item.cover, Modifier.size(width = 108.dp, height = 64.dp), RoundedCornerShape(8.dp))
            // 和首页三列卡一致：时长挪到右上角，底部留给播放 / 弹幕两个数
            if (item.durationSec > 0) {
                Box(Modifier.align(Alignment.TopEnd).padding(top = 3.dp, end = 3.dp)) {
                    com.lihuan.bili.ui.components.DurationBadge(item.durationSec, fontSize = 8.5f)
                }
            }
            Box(Modifier.align(Alignment.BottomStart).padding(3.dp)) {
                com.lihuan.bili.ui.components.CoverStats(item.views, item.danmaku, dense = true)
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            BasicText(
                item.title,
                style = AppText.title(12.5f).copy(color = AppColors.primary),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 关注的 UP 主在相关推荐里也标红「已关注」，和首页卡片一致
                com.lihuan.bili.ui.components.FollowTag(item.upMid, item.followed)
                BasicText(
                    item.upName,
                    style = AppText.numbers(10.5f).copy(color = AppColors.secondary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                // UP 名后面跟发布时间：2026.12.6
                val date = com.lihuan.bili.ui.components.pubDateLabel(item.pubDate)
                if (date.isNotBlank()) {
                    Spacer(Modifier.width(6.dp))
                    BasicText(
                        date,
                        style = AppText.numbers(10.5f).copy(color = AppColors.secondary),
                    )
                }
            }
        }
    }
}

/** 播放队列：看得见接下来播什么，也能把任意一条提前。 */
@Composable
private fun QueueSheet(
    items: List<VideoItem>,
    current: Int,
    onDismiss: () -> Unit,
    onPick: (Int) -> Unit,
    onPlayNow: (String) -> Unit,
) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .clickable { onDismiss() },
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.66f)
                    .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                    .background(AppColors.card)
                    .padding(top = 14.dp),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        BasicText(
                            "播放队列",
                            style = AppText.title(15f).copy(color = AppColors.primary),
                        )
                        BasicText(
                            "自动连播按这个顺序走，点「设为下一条」可插队",
                            style = AppText.numbers(10.5f).copy(color = AppColors.secondary),
                        )
                    }
                    BasicText(
                        "关闭",
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { onDismiss() }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        style = AppText.title(12.5f).copy(color = AppColors.accent),
                    )
                }
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(items.size) { i ->
                        val item = items[i]
                        val isNext = i == current
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { onPlayNow(item.bvid) }
                                .padding(horizontal = 14.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BasicText(
                                "${i + 1}",
                                modifier = Modifier.width(20.dp),
                                style = AppText.numbers(11f).copy(color = AppColors.secondary),
                            )
                            FeedImage(
                                item.cover,
                                Modifier.size(width = 96.dp, height = 56.dp),
                                RoundedCornerShape(8.dp),
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                BasicText(
                                    item.title,
                                    style = AppText.title(12.5f).copy(color = AppColors.primary),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(3.dp))
                                BasicText(
                                    item.upName,
                                    style = AppText.numbers(10.5f).copy(color = AppColors.secondary),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.width(6.dp))
                            if (isNext) {
                                BasicText(
                                    "即将播放",
                                    modifier = Modifier.padding(horizontal = 4.dp),
                                    style = AppText.numbers(10f).copy(color = AppColors.accent),
                                )
                            } else {
                                BasicText(
                                    "设为下一条",
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .clickable { onPick(i) }
                                        .padding(horizontal = 7.dp, vertical = 4.dp),
                                    style = AppText.numbers(10f).copy(color = AppColors.secondary),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CommentTab(
    aid: Long,
    /** ★ 24.68：视频作者的 mid。评论区里 UP 主本人发的评论，名字后面要跟一个红色 UP 标 */
    upMid: Long = 0L,
    sort: Int,
    onSort: (Int) -> Unit,
    replies: List<Reply>,
    pending: List<Reply>,
    pendingChildren: Map<Long, List<Reply>>,
    backdrop: com.itos.coui.backdrop.CouiBackdrop,
    onCommentChanged: () -> Unit,
    onSent: (String, List<String>, Long, Long) -> Unit,
    loadingMore: Boolean,
    initialLoading: Boolean = false,
    end: Boolean,
    onLoadMore: () -> Unit,
    onOpenLink: (String) -> Unit = { com.lihuan.bili.ui.components.LinkOpener.open(it) },
    /** 从消息页进来要定位的评论：rpid 是那条回复，root 是它所在的一楼 */
    focusRpid: Long = 0L,
    focusRoot: Long = 0L,
    /** 这条视频的 bvid：用来记住「上次看到第几条」 */
    vid: String = "",
) {
    var showComposer by remember { mutableStateOf(false) }
    var rootId by remember { mutableLongStateOf(0L) }
    var parentId by remember { mutableLongStateOf(0L) }
    var targetName by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var sendError by remember { mutableStateOf("") }
    val inputState = androidx.compose.foundation.text.input.rememberTextFieldState("")
    // ★ 25.63.45：表情直接在底部输入条上方展开，不再另开一个 ReplyComposer
    //   （旧逻辑点表情=弹一个全新的空评论框，用户已输入的字还留在底下，像两个框）。
    var showEmotePanel by remember { mutableStateOf(false) }
    // 点图片走完整编辑器时，把输入条里已写的字临时搬过去；取消再搬回来。
    var composerDraft by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val moodPainter = androidx.compose.ui.graphics.vector.rememberVectorPainter(Icons.Rounded.Mood)
    val imagePainter = androidx.compose.ui.graphics.vector.rememberVectorPainter(Icons.Rounded.Image)
    val sendPainter = androidx.compose.ui.graphics.vector.rememberVectorPainter(Icons.Rounded.Send)

    val shown = remember(replies, pending, com.lihuan.bili.data.BlockRules.version) {
        val stillPending = pending.filter { p -> replies.none { it.message == p.message && p.message.isNotBlank() } }
        // 精细屏蔽里勾了「评论正文」的词：这些评论直接不铺出来（自己刚发的那条不算，别发完就没了）
        val kept = replies.filterNot {
            com.lihuan.bili.data.BlockRules.matches(it.message, com.lihuan.bili.data.BlockRules.SCOPE_COMMENT)
        }
        // 评论翻页偶尔会重页，rpid 重复会直接让 LazyColumn 的 key 撞车闪退，这里先按 rpid 去重
        val seen = HashSet<Long>()
        (stillPending + kept)
            .filter { it.message.isNotBlank() || it.pictures.isNotEmpty() }
            .filter { if (it.rpid <= 0L) true else seen.add(it.rpid) }
    }

    fun openComposer(keepTarget: Boolean) {
        if (!keepTarget) {
            rootId = 0L
            parentId = 0L
            targetName = ""
        }
        showComposer = true
    }

    /** 点「回复」只记录目标，不抢焦点、不弹键盘；键盘只在用户主动点输入框时出现。 */
    fun pickReplyTarget(root: Long, parent: Long, name: String) {
        rootId = root
        parentId = parent
        targetName = name
        focusManager.clearFocus(force = true)
        keyboard?.hide()
    }

    fun clearTarget() {
        rootId = 0L
        parentId = 0L
        targetName = ""
    }

    // 表情面板首次展开时拉一次总表（EmoteCache 全局缓存，和完整编辑器共用）
    LaunchedEffect(showEmotePanel) {
        if (showEmotePanel && !EmoteCache.loaded) {
            EmoteCache.list = runCatching { BiliApi.emotePanel() }.getOrDefault(emptyList())
            EmoteCache.loaded = true
        }
    }

    val send: () -> Unit = {
        val text = inputState.text.toString().trim()
        if (!sending) {
            when {
                text.isEmpty() -> openComposer(false)
                !Session.isLogin -> sendError = "请先登录后再评论"
                else -> {
                    sending = true
                    sendError = ""
                    val root = rootId
                    val parent = parentId
                    scope.launch {
                        val result = BiliApi.postReply(aid, text, root, parent, emptyList())
                        sending = false
                        if (result.first) {
                            com.lihuan.bili.ui.components.Haptics.confirm()
                            inputState.clearText()
                            clearTarget()
                            // 发送成功后自动收起键盘，别让它挡着刚发出去的评论
                            focusManager.clearFocus(force = true)
                            keyboard?.hide()
                            onSent(text, emptyList(), root, parent)
                        } else {
                            sendError = result.second.ifBlank { "发送失败，请稍后再试" }
                        }
                    }
                }
            }
        }
    }

    // 夜间 + 平铺评论：整块铺成跟卡片一样的灰，白字不再直接压在纯黑上（白天还是原来的底）
    val flatNight = !com.lihuan.bili.data.Settings.commentCard && AppColors.isDark
    Box(Modifier.fillMaxSize().imePadding().background(if (flatNight) AppColors.card else AppColors.page)) {
        val listState = rememberLazyListState()
        // 评论区位置记忆（22.67）：同一视频同一排序，退出再进来落回上次那一屏，不从头开始
        val memoKey = remember(vid, sort) { "$vid/$sort" }
        val memo = remember(memoKey) { com.lihuan.bili.data.CommentScroll.get(memoKey) }
        var restored by remember(memoKey) { mutableStateOf(false) }
        LaunchedEffect(memoKey) {
            // 从消息进来是要定位某条评论，就别再抢着恢复旧位置
            if (focusRpid > 0L || focusRoot > 0L) restored = true
        }
        LaunchedEffect(memoKey, shown.size, loadingMore, end) {
            if (restored) return@LaunchedEffect
            val m = memo ?: run { restored = true; return@LaunchedEffect }
            if (shown.isEmpty()) return@LaunchedEffect
            if (m.first <= 0 && m.second <= 0) {
                restored = true
                return@LaunchedEffect
            }
            // 上次停得比这一页还靠后：先自动续页，等条目够了再落位
            if (m.first >= shown.size && !end && !loadingMore) {
                onLoadMore()
                return@LaunchedEffect
            }
            listState.scrollToItem(m.first.coerceIn(0, shown.size - 1), m.second)
            restored = true
        }
        LaunchedEffect(memoKey, listState) {
            snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
                .collect { (i, o) ->
                    if (restored) com.lihuan.bili.data.CommentScroll.put(memoKey, i, o)
                }
        }
        // 手指滑评论的时候把底部输入条收起来，别一直挡着内容；手停下来 0.7 秒再自己弹回来
        var hideBar by remember { mutableStateOf(false) }
        LaunchedEffect(listState.isScrollInProgress) {
            if (listState.isScrollInProgress) {
                hideBar = true
            } else {
                kotlinx.coroutines.delay(700)
                hideBar = false
            }
        }
        // 滑到底部附近自动续页，不再需要点「加载更多」
        val nearBottom by remember {
            derivedStateOf {
                val info = listState.layoutInfo
                val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
                info.totalItemsCount > 0 && last >= info.totalItemsCount - 3
            }
        }
        LaunchedEffect(nearBottom, loadingMore, end, shown.size) {
            if (nearBottom && !loadingMore && !end && shown.isNotEmpty()) onLoadMore()
        }
        // 从「收到回复」进来：滚到那条评论；一楼还没加载进来就往下多翻几页，最多翻 4 次
        var focusTries by remember { mutableIntStateOf(0) }
        var focusDone by remember { mutableStateOf(false) }
        LaunchedEffect(focusRpid, focusRoot, shown.size, end) {
            if (focusRpid <= 0L && focusRoot <= 0L) return@LaunchedEffect
            if (focusDone) return@LaunchedEffect
            val target = shown.indexOfFirst {
                it.rpid == focusRpid || (focusRoot > 0L && it.rpid == focusRoot)
            }
            if (target >= 0) {
                focusDone = true
                listState.animateScrollToItem(target)
            } else if (!end && !loadingMore && focusTries < 12) {
                focusTries++
                onLoadMore()
            }
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(top = 2.dp, bottom = 160.dp),
        ) {
            if (shown.isEmpty()) {
                if (initialLoading) {
                    item { com.lihuan.bili.ui.components.FeedSkeleton(count = 4) }
                } else {
                    item { HintBox("还没有人评论") }
                }
            } else {
                items(
                    count = shown.size,
                    key = { index -> "r" + shown[index].rpid + "_" + index },
                ) { index ->
                    val reply = shown[index]
                    CommentRow(
                        aid = aid,
                        reply = reply,
                        pending = pendingChildren[reply.rpid].orEmpty(),
                        upMid = upMid,
                        highlighted = reply.rpid == focusRpid ||
                            (focusRoot > 0L && reply.rpid == focusRoot),
                        onReply = { root, parent, name -> pickReplyTarget(root, parent, name) },
                        onChanged = onCommentChanged,
                        onOpenLink = onOpenLink,
                    )
                }
            }
            item {
                when {
                    loadingMore -> LoadingRow()
                    end && shown.isNotEmpty() -> Box(
                        Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            "没有更多评论了",
                            style = AppText.normal(11f).copy(color = AppColors.secondary),
                        )
                    }

                    else -> Box(Modifier.height(6.dp))
                }
            }
        }

        // 输入条悬浮在内容之上：只有输入条自己的白色胶囊，离底边留出空隙，看起来是浮着而不是贴着
        androidx.compose.animation.AnimatedVisibility(
            visible = !hideBar,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = androidx.compose.animation.slideInVertically { it } +
                androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.slideOutVertically { it } +
                androidx.compose.animation.fadeOut(),
        ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 10.dp),
        ) {
            if (rootId > 0L) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(
                                if (flatNight) AppColors.page.copy(alpha = 0.92f)
                                else AppColors.card.copy(alpha = 0.92f),
                            )
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicText(
                            "正在回复 @$targetName",
                            style = AppText.normal(11.5f).copy(color = AppColors.accent),
                            modifier = Modifier.weight(1f, fill = false),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.width(10.dp))
                        BasicText(
                            "取消回复",
                            style = AppText.normal(11.5f).copy(color = AppColors.secondary),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { clearTarget() }
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
            if (sendError.isNotEmpty()) {
                BasicText(
                    sendError,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 2.dp),
                    style = AppText.normal(11.5f).copy(color = AppColors.accent),
                )
            }
            // ★ 25.63.45：就地展开的表情面板（不再弹第二个评论框）
            if (showEmotePanel) {
                Spacer(Modifier.height(8.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .height(180.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (flatNight) AppColors.page else AppColors.card)
                        .padding(10.dp),
                ) {
                    val emotes = EmoteCache.list
                    if (emotes.isEmpty()) {
                        BasicText(
                            if (Session.isLogin) "表情加载中…" else "登录后可加载表情",
                            style = AppText.normal(12f).copy(color = AppColors.secondary),
                            modifier = Modifier.align(Alignment.Center),
                        )
                    } else {
                        LazyColumn(Modifier.fillMaxSize()) {
                            val rows = (emotes.size + 7) / 8
                            items(rows) { rowIndex ->
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 3.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    emotes.drop(rowIndex * 8).take(8).forEach { emote ->
                                        coil.compose.AsyncImage(
                                            model = emote.url,
                                            contentDescription = emote.name,
                                            modifier = Modifier
                                                .size(36.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .clickable {
                                                    val token = "[${emote.name}]"
                                                    inputState.edit {
                                                        val at = selection.end.coerceIn(0, length)
                                                        replace(at, at, token)
                                                        selection =
                                                            TextRange(at + token.length)
                                                    }
                                                },
                                            contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            // 悬浮输入条：一颗白色胶囊浮在内容上，不再有一层灰底/阴影
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(50))
                    .background(if (flatNight) AppColors.page else AppColors.card)
                    .padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(26.dp).clickable {
                        // ★ 25.63.45：表情就地展开/收起，绝不另开评论框
                        if (showEmotePanel) {
                            showEmotePanel = false
                        } else {
                            showEmotePanel = true
                            focusManager.clearFocus(force = true)
                            keyboard?.hide()
                            if (!EmoteCache.loaded) {
                                scope.launch {
                                    EmoteCache.list = runCatching { BiliApi.emotePanel() }
                                        .getOrDefault(emptyList())
                                    EmoteCache.loaded = true
                                }
                            }
                        }
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    AppIcon(
                        Icons.Rounded.Mood,
                        if (showEmotePanel) AppColors.accent else AppColors.primary,
                        20.dp,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f)) {
                    if (inputState.text.isEmpty()) {
                        BasicText(
                            if (rootId > 0L) "回复 @$targetName" else "发一条友善的评论",
                            style = AppText.normal(13f).copy(color = AppColors.secondary.copy(alpha = 0.5f)),
                        )
                    }
                    androidx.compose.foundation.text.BasicTextField(
                        state = inputState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { st ->
                                if (st.isFocused) showEmotePanel = false
                            },
                        textStyle = AppText.normal(13f).copy(color = AppColors.primary),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(AppColors.accent),
                    )
                }
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier.size(26.dp).clickable {
                        // 图片要走完整编辑器（上传/预览）：先把输入条里的草稿搬过去，
                        // 避免底下留一份、弹层里又是空的一份。
                        composerDraft = inputState.text.toString()
                        if (composerDraft.isNotBlank()) inputState.clearText()
                        showEmotePanel = false
                        openComposer(true)
                    },
                    contentAlignment = Alignment.Center,
                ) { AppIcon(Icons.Rounded.Image, AppColors.primary, 20.dp) }
                Spacer(Modifier.width(2.dp))
                Box(
                    Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .clickable(enabled = !sending) { send() },
                    contentAlignment = Alignment.Center,
                ) {
                    AppIcon(
                        Icons.Rounded.Send,
                        if (inputState.text.isNotEmpty()) AppColors.accent else AppColors.secondary,
                        19.dp,
                    )
                }
            }
        }
        }

        if (showComposer) {
            ReplyComposer(
                aid = aid,
                root = rootId,
                parent = parentId,
                hint = if (rootId > 0L) "回复 @$targetName：" else "发一条友善的评论",
                initialText = composerDraft,
                onDismiss = {
                    // 不是发送成功关闭的（点遮罩/返回）：把搬进来的草稿还给底部输入条
                    val draft = composerDraft
                    if (draft.isNotBlank()) {
                        inputState.edit { replace(0, length, draft) }
                    }
                    composerDraft = ""
                    showComposer = false
                },
                onSent = { text, pics ->
                    val root = rootId
                    val parent = parentId
                    composerDraft = ""
                    inputState.clearText()
                    onSent(text, pics, root, parent)
                    clearTarget()
                    showComposer = false
                    focusManager.clearFocus(force = true)
                    keyboard?.hide()
                },
            )
        }
    }
}

@Composable
private fun GestureLevelBar(
    frac: Float,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        AppIcon(icon, Color.White, 20.dp)
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier
                .width(5.dp)
                .height(148.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Color.White.copy(alpha = 0.2f)),
        ) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .fillMaxHeight(frac.coerceIn(0f, 1f))
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.White),
            )
        }
        Spacer(Modifier.height(8.dp))
        BasicText(
            "${(frac * 100).toInt()}%",
            style = AppText.numbers(11f).copy(color = Color.White),
        )
    }
}

@Composable
private fun ActionRow(
    likeCount: Long,
    coinCount: Long,
    favCount: Long,
    shareCount: Long,
    liked: Boolean,
    coined: Boolean,
    favoured: Boolean,
    watchedLater: Boolean,
    disliked: Boolean,
    likePulse: Int = 0,
    coinPulse: Int = 0,
    favPulse: Int = 0,
    onLike: () -> Unit,
    onCoin: () -> Unit,
    onFav: () -> Unit,
    onTriple: () -> Unit = {},
    onShare: () -> Unit,
    onWatchLater: () -> Unit,
    onDislike: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatAction(
            if (liked) Icons.Rounded.ThumbUp else Icons.Outlined.ThumbUp,
            formatCount(likeCount), liked, onLike, Modifier.weight(1f), pulse = likePulse, onLongClick = onTriple,
        )
        StatAction(
            if (disliked) Icons.Rounded.ThumbDown else Icons.Outlined.ThumbDown,
            "踩", disliked, onDislike, Modifier.weight(1f),
        )
        StatAction(BiliIcons.Coin, formatCount(coinCount), coined, onCoin, Modifier.weight(1f), pulse = coinPulse)
        StatAction(
            if (favoured) Icons.Rounded.Star else Icons.Rounded.StarBorder,
            formatCount(favCount),
            favoured,
            onFav,
            Modifier.weight(1f),
            pulse = favPulse,
        )
        StatAction(Icons.Outlined.Share, formatCount(shareCount), false, onShare, Modifier.weight(1f))
        StatAction(
            Icons.Outlined.WatchLater,
            if (watchedLater) "已添加" else "稍后再看",
            watchedLater,
            onWatchLater,
            Modifier.weight(1f),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StatAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    pulse: Int = 0,
    onLongClick: (() -> Unit)? = null,
) {
    val iconScale = remember { Animatable(1f) }
    LaunchedEffect(pulse) {
        if (pulse > 0) {
            iconScale.snapTo(1f)
            iconScale.animateTo(1.32f, tween(110))
            iconScale.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium))
        }
    }
    Column(
        modifier
            // 不裁剪：飞进来的小图标要从按钮下面抛上来，裁成圆角就看不见了
            .then(
                if (onLongClick != null) {
                    Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
                } else {
                    Modifier.clickable(onClick = onClick)
                }
            )
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.height(20.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
            AppIcon(
                icon,
                if (active) AppColors.accent else AppColors.secondary,
                20.dp,
                modifier = Modifier.graphicsLayer {
                    scaleX = iconScale.value
                    scaleY = iconScale.value
                },
            )
            // 三连金币飞入（22.72）：点一下就小图标从下方抛回按钮里
            CoinFly(
                pulse = pulse,
                icon = icon,
                tint = AppColors.accent,
                anchor = 40.dp,
                size = 14.dp,
                drop = 24.dp,
                spread = 22.dp,
            )
        }
        Spacer(Modifier.height(3.dp))
        BasicText(
            label,
            style = AppText.numbers(10.5f).copy(color = if (active) AppColors.accent else AppColors.secondary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun CommentRow(
    aid: Long,
    reply: Reply,
    pending: List<Reply> = emptyList(),
    /** 视频作者的 mid：评论者跟它一致就打红标 UP */
    upMid: Long = 0L,
    /** 从消息页跳过来定位的那条：淡淡染一层主题色，一眼看得见 */
    highlighted: Boolean = false,
    onReply: (Long, Long, String) -> Unit,
    onChanged: () -> Unit,
    onOpenLink: (String) -> Unit = { com.lihuan.bili.ui.components.LinkOpener.open(it) },
) {
    // ★ 25.63.107.0：本地规则命中「AI 大肥鱼」时，隐藏模式下整条不铺出来
    if (com.lihuan.bili.data.AiCommentFilter.shouldHide(reply, upMid)) return
    var sheetOpen by remember { mutableStateOf(false) }
    var children by remember { mutableStateOf<List<Reply>>(emptyList()) }
    var loadingChildren by remember { mutableStateOf(false) }

    LaunchedEffect(pending.size) {
        if (pending.isNotEmpty()) sheetOpen = true
    }

    LaunchedEffect(sheetOpen) {
        if (sheetOpen && children.isEmpty() && reply.count > 0) {
            loadingChildren = true
            // 先只等第一页：条数多的楼动辄十几页，等全部拉完转圈能转好几秒
            val first = runCatching { BiliApi.subReplies(aid, reply.rpid, 1) }.getOrDefault(emptyList())
            children = first
            loadingChildren = false
            // 剩下的页在后台一页页补上来，列表边补边能滚；不阻塞、也不改变顺序
            var page = 2
            var got = first.size
            while (first.isNotEmpty() && page <= 20) {
                if (reply.count > 0 && got >= reply.count) break
                val part = runCatching { BiliApi.subReplies(aid, reply.rpid, page) }.getOrDefault(emptyList())
                if (part.isEmpty()) break
                children = children + part
                got += part.size
                if (part.size < 10) break
                page++
            }
        }
    }

    // 卡片式评论开关：关掉后不再是一张张白卡，改成贴边平铺 + 一条细分隔线；
    // 楼中楼（ReplySheet）也跟着走平铺：整页铺满、左右不留悬浮卡的边（横屏详情页和竖屏视频共用这一处）
    val commentCard = com.lihuan.bili.data.Settings.commentCard

    // 卡片自己画：不用 COUI Group 的话，外间距和内边距都能压小一档
    Column(
        Modifier
            .fillMaxWidth()
            .padding(
                horizontal = if (commentCard) 12.dp else 16.dp,
                vertical = if (commentCard) 5.dp else 0.dp,
            )
            .then(
                if (commentCard) {
                    Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(AppColors.card)
                } else {
                    Modifier
                }
            )
            .background(if (highlighted) AppColors.accent.copy(alpha = 0.08f) else Color.Transparent)
            .padding(
                horizontal = if (commentCard) 14.dp else 0.dp,
                vertical = if (commentCard) 6.dp else 6.dp,
            ),
    ) {
            Row(verticalAlignment = Alignment.Top) {
                // ★ 25.47：头像可点，进评论者空间
                FeedImage(
                    reply.avatar,
                    if (reply.mid > 0L) {
                        Modifier.size(34.dp).clip(CircleShape).clickable {
                            ReplyNav.open(reply.mid, reply.uname, reply.avatar)
                        }
                    } else {
                        Modifier.size(34.dp)
                    },
                    CircleShape,
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    // 点赞和回复挪到昵称这一行的右边：以前它们自己占一整行，
                    // 底下那条横线下面全是空的，两条评论之间就空出一大片
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                if (reply.mid > 0L) {
                                    Modifier.clickable {
                                        ReplyNav.open(reply.mid, reply.uname, reply.avatar)
                                    }
                                } else {
                                    Modifier
                                },
                            ) {
                                com.itos.coui.text.Text(
                                    text = reply.uname,
                                    kind = com.itos.coui.text.CouiTextKind.ItemTitle,
                                    color = AppColors.secondary,
                                )
                            }
                            // ★ 25.46：名字后面先跟等级牌（LV3 青 / LV4 蓝 / LV5 橙 / LV6 橙红），再跟 UP 标
                            if (reply.level > 0) {
                                Spacer(Modifier.width(4.dp))
                                LevelBadge(reply.level)
                            }
                            // ★ 24.68：UP 主本人的评论，名字后面跟一个红色 UP 标
                            if (upMid > 0L && reply.mid == upMid) {
                                Spacer(Modifier.width(4.dp))
                                UpBadge()
                            }
                            if (com.lihuan.bili.data.AiCommentFilter.shouldBadge(reply, upMid)) {
                                Spacer(Modifier.width(4.dp))
                                AiBadge()
                            }
                        }
                        CommentLikeButton(aid, reply.rpid, reply.like)
                        Spacer(Modifier.width(2.dp))
                        BasicText(
                            "回复",
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { onReply(reply.rpid, reply.rpid, reply.uname) }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            style = AppText.normal(11.5f).copy(color = AppColors.secondary),
                        )
                    }
                    Spacer(Modifier.height(1.dp))
                    BasicText(
                        buildString {
                            append(formatDate(reply.time))
                            if (reply.location.isNotBlank()) append(" · ${reply.location}")
                        },
                        style = AppText.numbers(10.5f).copy(color = AppColors.secondary.copy(alpha = 0.8f)),
                    )
                    Spacer(Modifier.height(5.dp))
                    CommentText(
                        text = reply.message,
                        emotes = reply.emotes,
                        atMids = reply.atMids,
                        style = AppText.normal(13.5f).copy(color = AppColors.primary),
                        onLink = onOpenLink,
                    )
                    if (reply.pictures.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        CommentPictures(reply.pictures)
                    }
                    if (reply.count > 0 || pending.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        val totalReplies = reply.count + pending.size
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(AppColors.primary.copy(alpha = 0.05f))
                                .clickable {
                                    com.lihuan.bili.ui.components.Haptics.tick()
                                    sheetOpen = true
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BasicText(
                                "共 $totalReplies 条回复",
                                style = AppText.normal(12f).copy(color = Color(0xFF00AEEC)),
                            )
                            Spacer(Modifier.weight(1f))
                            AppIcon(Icons.Rounded.KeyboardArrowRight, Color(0xFF00AEEC), 14.dp)
                        }
                    }

                    if (sheetOpen) {
                        ReplySheet(
                            aid = aid,
                            root = reply,
                            children = (children + pending)
                                .filter { it.message.isNotBlank() || it.pictures.isNotEmpty() },
                            loading = loadingChildren,
                            upMid = upMid,
                            onDismiss = { sheetOpen = false },
                            onReply = onReply,
                            onOpenLink = onOpenLink,
                        )
                    }
                }
            }
            // 平铺模式用一条细线把上下两条评论分开，替代原来的卡片留白
            if (!commentCard) {
                Spacer(Modifier.height(7.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(0.6.dp)
                        .background(AppColors.primary.copy(alpha = 0.08f)),
                )
            }
        }
}

/**
 * 「共 N 条回复」弹层：根评论钉在顶部，下面是一整页可滚的回复，
 * 比在评论区里一条条往下滑快得多。始终从底部升起来，上半屏照常看视频。
 *
 * 卡片式评论开着时是一张悬浮卡（四周留边 + 圆角投影）；
 * 关掉后（flat）还是同一个弹层，但不留边距、不切圆角、不压暗，整幅铺满屏幕宽度。
 */
/**
 * ★ 24.68：UP 主本人的评论/回复，名字后面那个红色小标（跟官方一致：粉红底白字 UP）
 */
/** ★ 25.63.107.0：疑似 AI 大肥鱼评论的小标，和 UP 标并排 */
@Composable
internal fun AiBadge() {
    Box(
        Modifier
            .clip(RoundedCornerShape(3.dp))
            .background(Color(0xFF4D6BFE).copy(alpha = 0.18f))
            .padding(horizontal = 3.5.dp, vertical = 0.5.dp),
    ) {
        BasicText("AI", style = AppText.normal(9f).copy(color = Color(0xFF4D6BFE), fontWeight = FontWeight.Bold))
    }
}

@Composable
internal fun UpBadge() {
    Box(
        Modifier
            .clip(RoundedCornerShape(3.dp))
            .background(Color(0xFFFB7299))
            .padding(horizontal = 3.dp, vertical = 0.5.dp),
    ) {
        BasicText("UP", style = AppText.normal(9f).copy(color = Color.White))
    }
}

/**
 * ★ 25.47：评论区「点头像 / 点名字进他的空间」。
 * 视频页的 onOpenUser 要一路传到每条评论、每层楼中楼太啰嗦，
 * 这里用进程级回调接住：视频页挂载时把 onOpenUser 塞进来，评论行直接调。
 */
internal object ReplyNav {
    var open: (Long, String, String) -> Unit = { _, _, _ -> }
}

/**
 * ★ 25.46：评论者等级徽章（官方评论区名字后面那个小 LV 牌）。
 * 官方配色：1~2 级灰、3 级青、4 级蓝、5 级橙、6 级橙红且带一道闪电。
 * 底色用同色 22% 透明，字用全色，跟官方的浅底彩字一致。
 */
@Composable
internal fun LevelBadge(level: Int) {
    if (level <= 0) return
    val c = when {
        level >= 6 -> Color(0xFFFF5C3F)
        level == 5 -> Color(0xFFFF8A3D)
        level == 4 -> Color(0xFF5B8FF9)
        level == 3 -> Color(0xFF56C1D6)
        else -> Color(0xFF9E9E9E)
    }
    Box(
        Modifier
            .clip(RoundedCornerShape(2.dp))
            .background(c.copy(alpha = 0.22f))
            .padding(horizontal = 3.dp, vertical = 0.5.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText(
                "LV$level",
                style = AppText.normal(8.5f).copy(color = c, fontWeight = FontWeight.Bold),
            )
            if (level >= 6) BasicText("⚡", style = AppText.normal(8.5f).copy(color = c))
        }
    }
}

@Composable
internal fun ReplySheet(
    aid: Long,
    root: Reply,
    children: List<Reply>,
    loading: Boolean,
    /** 视频作者 mid：评论者一致就打红标 UP */
    upMid: Long = 0L,
    onDismiss: () -> Unit,
    onReply: (Long, Long, String) -> Unit,
    onOpenLink: (String) -> Unit,
) {
    // 平铺模式：还是从底部升上来的弹窗（上半屏继续看视频），但不留悬浮卡的边距、圆角和投影，
    // 整幅铺满屏幕宽度、背景不压暗
    val flat = !com.lihuan.bili.data.Settings.commentCard
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val window = (androidx.compose.ui.platform.LocalView.current.parent
            as? androidx.compose.ui.window.DialogWindowProvider)?.window
        androidx.compose.runtime.SideEffect {
            // 平铺是整条从底部升上来，不是浮在中间的卡，背景不压暗，上面那截视频照常亮着
            window?.setDimAmount(if (flat) 0f else 0.45f)
            window?.setBackgroundDrawable(
                android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)
            )
            window?.let { w ->
                // 每台机型给弹窗的安全区算得不一样：有的把状态栏、导航条算进去，有的不算，
                // 还有把挖孔那一圈也抠掉的 —— 结果就是这个弹层在这台手机贴满、在那台左右缩进一截，
                // 或者顶边压到视频上。这里统一强制成整屏、忽略挖孔，几何只由屏幕尺寸决定。
                w.setDecorFitsSystemWindows(false)
                val lp = w.attributes
                lp.width = android.view.WindowManager.LayoutParams.MATCH_PARENT
                lp.height = android.view.WindowManager.LayoutParams.MATCH_PARENT
                if (android.os.Build.VERSION.SDK_INT >= 28) {
                    lp.layoutInDisplayCutoutMode =
                        android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
                w.attributes = lp
                w.setLayout(
                    android.view.WindowManager.LayoutParams.MATCH_PARENT,
                    android.view.WindowManager.LayoutParams.MATCH_PARENT,
                )
            }
        }
        DetailFontScale {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // 高度写死，不再跟着加载条数跳：之前 0.32→0.56 分档，弹出来是一小截、
            // 回复到了再猛地撑高，看着像分两段弹、还卡。
            // 68% 屏高：顶边落在视频画面下沿再往下一点，绝不压住正在播的画面；
            // 之前 74% 贴得太近，各机型状态栏/导航条一不一样就压到视频上了
            // 平铺模式也还是这个高度、从底部升上来：上半屏留着看视频，只是不再是一张带边距的卡片
            // 高度按物理屏幕算，不按弹窗自报的可用高度：那个值各机型不一样（有的含导航条有的不含），
            // 68% 落在哪就跟机型有关，才会出现"这台对齐那台没对齐"
            val screenHpx = androidx.compose.ui.platform.LocalContext.current
                .resources.displayMetrics.heightPixels.toFloat()
            val densityNow = androidx.compose.ui.platform.LocalDensity.current
            // 顶边优先贴着视频画面下沿（见 SheetAnchor）；量不到才退回「屏幕高度的 68%」。
            // 视频区是 16:9 跟着屏宽走，各机型屏比不同，固定比例一定会在某些机器上留缝或压字。
            val anchorPx = com.lihuan.bili.data.SheetAnchor.videoBottom
            val landscape = androidx.compose.ui.platform.LocalContext.current
                .resources.displayMetrics.let { it.widthPixels > it.heightPixels }
            // 横屏整屏都是画面，没有"视频下沿"可贴，仍旧按 68% 从底部升
            val rawTopPx = if (!landscape && anchorPx > 0f && anchorPx < screenHpx * 0.78f) {
                anchorPx
            } else {
                screenHpx * 0.32f
            }
            val sheetHpx = (screenHpx - rawTopPx).coerceIn(screenHpx * 0.45f, screenHpx * 0.78f)
            val sheetH = with(densityNow) { sheetHpx.toDp() }
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .then(
                        if (flat) {
                            Modifier
                        } else {
                            // 卡片式也铺满整宽：上面视频区是满宽的，弹层左右一缩进就和视频对不齐了，
                            // 只保留上圆角 + 投影，卡片的质感还在，边缘和视频对齐
                            Modifier
                                .shadow(
                                    22.dp,
                                    RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
                                )
                                .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                        }
                    )
                    .height(if (sheetH < maxHeight) sheetH else maxHeight)
                    .background(
                        if (flat && AppColors.isDark) AppColors.card else AppColors.page,
                    ),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(
                            // 平铺：标头、根评论、子回复统一 14dp 起手，左边一条线对齐
                            start = if (flat) 14.dp else 18.dp,
                            end = if (flat) 12.dp else 10.dp,
                            top = 12.dp,
                            bottom = 10.dp,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        "共 ${root.count} 条回复",
                        style = AppText.title(15f).copy(color = AppColors.primary),
                    )
                    Spacer(Modifier.weight(1f))
                    BasicText(
                        "关闭",
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable(onClick = onDismiss)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        style = AppText.normal(13f).copy(color = AppColors.secondary),
                    )
                }
                Box(Modifier.fillMaxWidth().height(0.5.dp).background(AppColors.primary.copy(alpha = 0.08f)))

                LazyColumn(
                    Modifier.fillMaxSize(),
                    // 平铺时铺满整宽，底部多留一截给导航条
                    contentPadding = PaddingValues(bottom = if (flat) 34.dp else 24.dp),
                ) {
                    item {
                        // 根评论钉在顶部，看回复时知道自己看的是谁的楼
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(
                                    start = if (flat) 14.dp else 16.dp,
                                    end = if (flat) 14.dp else 16.dp,
                                    top = 12.dp,
                                    bottom = 10.dp,
                                ),
                            verticalAlignment = Alignment.Top,
                        ) {
                            FeedImage(root.avatar, Modifier.size(32.dp), CircleShape)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    BasicText(
                                        root.uname,
                                        style = AppText.normal(12.5f).copy(color = Color(0xFF00AEEC)),
                                    )
                                    if (upMid > 0L && root.mid == upMid) {
                                        Spacer(Modifier.width(4.dp))
                                        UpBadge()
                                    }
                                    if (com.lihuan.bili.data.AiCommentFilter.shouldBadge(root, upMid)) {
                                        Spacer(Modifier.width(4.dp))
                                        AiBadge()
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                CommentText(
                                    text = root.message,
                                    emotes = root.emotes,
                                    atMids = root.atMids,
                                    style = AppText.normal(13f).copy(color = AppColors.primary),
                                    onLink = onOpenLink,
                                )
                                // ★ 25.63.34：根评论（楼中楼顶上钉着那条）原来只画文字，
                                //   带九宫格/笔记图片的评论一进回复详情图就没了。这里和外面
                                //   评论区一样把 pictures 铺出来，点开能看大图。
                                if (root.pictures.isNotEmpty()) {
                                    Spacer(Modifier.height(6.dp))
                                    CommentPictures(root.pictures)
                                }
                                Spacer(Modifier.height(4.dp))
                                BasicText(
                                    buildString {
                                        append(formatDate(root.time))
                                        if (root.location.isNotBlank()) append(" · ${root.location}")
                                    },
                                    style = AppText.numbers(10.5f).copy(color = AppColors.secondary.copy(alpha = 0.8f)),
                                )
                            }
                        }
                        Box(Modifier.fillMaxWidth().height(0.5.dp).background(AppColors.primary.copy(alpha = 0.08f)))
                    }
                    if (loading) {
                        item { LoadingRow() }
                    } else if (children.isEmpty()) {
                        item {
                            BasicText(
                                "还没有人回复",
                                style = AppText.normal(12f).copy(color = AppColors.secondary),
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    } else {
                        items(children, key = { it.rpid }) { child ->
                            Column(Modifier.padding(horizontal = if (flat) 14.dp else 16.dp)) {
                                ChildReplyRow(
                                    aid = aid,
                                    rootId = root.rpid,
                                    child = child,
                                    nested = children.filter { it.parent == child.rpid && child.rpid > 0L },
                                    fallbackEmotes = root.emotes,
                                    flat = flat,
                                    upMid = upMid,
                                    onReply = onReply,
                                    onOpenLink = onOpenLink,
                                )
                                // 平铺模式：每条之间垫一条极淡的分隔线，比纯靠留白更清爽，也不显空
                                if (flat) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .height(0.6.dp)
                                            .background(AppColors.primary.copy(alpha = 0.07f)),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            // 弹窗是独立窗口：评论配图点开放大时要在这一层画，否则会被弹窗盖住
            com.lihuan.bili.ui.components.ImageViewerHost()
        }
        }
    }
}

@Composable
private fun ChildReplyRow(
    aid: Long,
    rootId: Long,
    child: Reply,
    nested: List<Reply>,
    fallbackEmotes: Map<String, String>,
    /** 平铺模式：行距再松一点，头像大一档 */
    flat: Boolean = false,
    /** 视频作者 mid：一致就打红标 UP */
    upMid: Long = 0L,
    onReply: (Long, Long, String) -> Unit,
    onOpenLink: (String) -> Unit = { com.lihuan.bili.ui.components.LinkOpener.open(it) },
) {
    // ★ 25.63.107.0：楼中楼同样走 AI 过滤（隐藏模式下直接不显示）
    if (com.lihuan.bili.data.AiCommentFilter.shouldHide(child, upMid)) return
    val childEmotes = if (child.emotes.isNotEmpty()) child.emotes else fallbackEmotes
    val childIsUp = upMid > 0L && child.mid == upMid
    Column(
        Modifier
            .fillMaxWidth()
            .padding(
                top = if (flat) 13.dp else 11.dp,
                bottom = if (flat) 13.dp else 4.dp,
            ),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            FeedImage(child.avatar, Modifier.size(if (flat) 26.dp else 24.dp), CircleShape)
            Spacer(Modifier.width(if (flat) 10.dp else 8.dp))
            Column(Modifier.weight(1f)) {
                // ★ 25.46：名字统一拎出来单独一行，后面跟等级牌（再跟 UP 红标）
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText(
                        child.uname + "：",
                        style = AppText.normal(if (flat) 13.5f else 13f).copy(color = Color(0xFF00AEEC)),
                    )
                    if (child.level > 0) {
                        Spacer(Modifier.width(4.dp))
                        LevelBadge(child.level)
                    }
                    if (childIsUp) {
                        Spacer(Modifier.width(4.dp))
                        UpBadge()
                    }
                    if (com.lihuan.bili.data.AiCommentFilter.shouldBadge(child, upMid)) {
                        Spacer(Modifier.width(4.dp))
                        AiBadge()
                    }
                }
                CommentText(
                    text = child.message,
                    emotes = childEmotes,
                    atMids = child.atMids,
                    style = AppText.normal(if (flat) 13.5f else 13f).copy(
                        color = AppColors.primary,
                        lineHeight = (if (flat) 20f else 19f).sp,
                    ),
                    prefix = "",
                    prefixColor = Color(0xFF00AEEC),
                    onLink = onOpenLink,
                )
                if (child.pictures.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    CommentPictures(child.pictures)
                }
                Spacer(Modifier.height(if (flat) 4.dp else 2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText(
                        buildString {
                            append(formatDate(child.time))
                            if (child.location.isNotBlank()) append(" · ${child.location}")
                        },
                        style = AppText.numbers(10f).copy(color = AppColors.secondary.copy(alpha = 0.8f)),
                        modifier = Modifier.weight(1f),
                    )
                    CommentLikeButton(aid, child.rpid, child.like)
                    Spacer(Modifier.width(2.dp))
                    BasicText(
                        "回复",
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { onReply(rootId, child.rpid, child.uname) }
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                        style = AppText.normal(11f).copy(color = AppColors.accent),
                    )
                }
            }
        }
        nested.forEach { sub ->
            if (com.lihuan.bili.data.AiCommentFilter.shouldHide(sub, upMid)) return@forEach
            Row(
                Modifier.fillMaxWidth().padding(start = 32.dp, top = if (flat) 12.dp else 8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                FeedImage(sub.avatar, Modifier.size(20.dp), CircleShape)
                Spacer(Modifier.width(7.dp))
                Column(Modifier.weight(1f)) {
                    CommentText(
                        text = sub.message,
                        emotes = if (sub.emotes.isNotEmpty()) sub.emotes else childEmotes,
                        atMids = sub.atMids,
                        style = AppText.normal(12.5f).copy(color = AppColors.primary),
                        prefix = "${sub.uname}：",
                        prefixColor = Color(0xFF00AEEC),
                        emoteSize = 16.sp,
                        onLink = onOpenLink,
                    )
                    if (sub.pictures.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        CommentPictures(sub.pictures)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BasicText(
                            buildString {
                                append(formatDate(sub.time))
                                if (sub.location.isNotBlank()) append(" · ${sub.location}")
                            },
                            style = AppText.numbers(10f).copy(color = AppColors.secondary.copy(alpha = 0.8f)),
                            modifier = Modifier.weight(1f),
                        )
                        CommentLikeButton(aid, sub.rpid, sub.like)
                        BasicText(
                            "回复",
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { onReply(rootId, sub.rpid, sub.uname) }
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                            style = AppText.normal(11f).copy(color = AppColors.accent),
                        )
                    }
                }
            }
        }
    }
}

/* ---------------- 选集 / 发弹幕 ---------------- */

private data class PlayPart(
    val bvid: String = "",
    val cid: Long = 0L,
    val title: String = "",
    val duration: Int = 0,
    val cover: String = "",
    val pubDate: Long = 0L,
    val views: Long = 0L,
    /** PGC 集数短标（「1上」「3」），普通分P为空 */
    val label: String = "",
    /** PGC 剧集角标（「会员」），空表示免费 */
    val badge: String = "",
)

/** 分P 与合集统一成一张选集表；只有一 P 且不是合集时返回空表，不显示入口。 */
private fun playParts(data: VideoDetail): List<PlayPart> {
    if (data.seasonEpisodes.isNotEmpty()) {
        return data.seasonEpisodes.map {
            PlayPart(
                bvid = it.bvid,
                cid = it.cid,
                title = it.title,
                duration = it.durationSec,
                cover = it.cover.ifBlank { data.cover },
                pubDate = it.pubDate,
                views = it.views,
                label = it.epLabel,
                badge = it.badgeText,
            )
        }
    }
    if (data.pages.size <= 1) return emptyList()
    return data.pages.map {
        PlayPart(
            bvid = data.bvid,
            cid = it.cid,
            title = "P" + it.page + " " + it.part,
            duration = it.duration,
            cover = data.cover,
            pubDate = data.pubDate,
            views = data.views,
        )
    }
}

@Composable
private fun PartsBar(title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 7.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(AppColors.card)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            title,
            style = AppText.title(12f).copy(color = AppColors.primary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Spacer(Modifier.width(8.dp))
        BasicText(subtitle, style = AppText.numbers(10.5f).copy(color = AppColors.secondary))
        Spacer(Modifier.width(2.dp))
        AppIcon(Icons.Rounded.KeyboardArrowRight, AppColors.secondary, 16.dp)
    }
}

@Composable
private fun PartsSheet(
    data: VideoDetail,
    currentCid: Long,
    onDismiss: () -> Unit,
    onSelect: (PlayPart) -> Unit,
) {
    // 合集面板里也要能切季：同一部作品第1季…第N季，点一下换一季的剧集列表
    val seasonId0 = remember(data.bvid) { com.lihuan.bili.data.PgcCtx.seasonOf(data.bvid) }
    var seasonList by remember(data.bvid) { mutableStateOf(emptyList<com.lihuan.bili.data.PgcSeason>()) }
    var activeSeason by remember(data.bvid) { mutableStateOf(0L) }
    var allParts by remember(data.bvid) { mutableStateOf(playParts(data)) }
    var sheetDesc by remember(data.bvid) { mutableStateOf(data.seasonDesc) }
    var sheetScore by remember(data.bvid) { mutableStateOf(data.seasonScore) }
    LaunchedEffect(seasonId0) {
        if (seasonId0 > 0L) {
            val d = runCatching { com.lihuan.bili.data.PgcApi.detail(seasonId0) }.getOrNull()
            if (d != null) {
                seasonList = d.seasons
                activeSeason = seasonId0
                sheetDesc = d.season.desc
                sheetScore = d.season.score
                d.episodes.forEach {
                    com.lihuan.bili.data.PgcCtx.put(it.bvid, it.epId, d.season.seasonId)
                }
            }
        }
    }
    var desc by remember { mutableStateOf(false) }
    val lastCid = com.lihuan.bili.data.Prefs.long("last_cid_${data.bvid}", 0L)
    var partQuery by remember { mutableStateOf("") }
    val parts = remember(allParts, partQuery, desc) {
        val ordered = if (desc) allParts.reversed() else allParts
        if (partQuery.isBlank()) ordered else ordered.filter {
            it.title.contains(partQuery, true) || it.label.contains(partQuery, true)
        }
    }
    val currentIndex = parts.indexOfFirst {
        if (data.seasonEpisodes.isNotEmpty()) it.bvid == data.bvid else it.cid == currentCid
    }
    // 打开合集时自动定位到「正在播放」的那一集，上面留一集做上下文，不用用户自己翻几十集
    val listState = androidx.compose.foundation.lazy.rememberLazyListState(
        initialFirstVisibleItemIndex = (currentIndex - 1).coerceAtLeast(0),
    )
    LaunchedEffect(currentIndex, parts.size) {
        if (currentIndex >= 0) listState.scrollToItem((currentIndex - 1).coerceAtLeast(0))
    }
    // 跟官方同一个手感：整块面板从底边弹上来，高度跟着内容走，内容少就不会拖一条白边
    val slide = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        slide.animateTo(0f, spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow))
    }
    val screenH = LocalConfiguration.current.screenHeightDp.dp
    // 键盘弹起来时整块面板跟着抬高，列表高度相应收窄，搜索框不会被顶到屏幕外
    val imeDp = androidx.compose.foundation.layout.WindowInsets.ime
        .asPaddingValues().calculateBottomPadding()
    val maxListHeight = (screenH * 0.72f - 64.dp - imeDp).coerceAtLeast(120.dp)
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    fun closeSheet(after: () -> Unit = {}) {
        if (closing) return
        closing = true
        scope.launch {
            slide.animateTo(1f, spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow))
            after()
            onDismiss()
        }
    }
    // 面板开着的时候，系统返回手势只收面板，不能把整个视频页一起退掉
    BackHandler { closeSheet() }
    Box(Modifier.fillMaxSize().imePadding()) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = (1f - slide.value) * 0.32f }
                .background(Color.Black)
                .clickable(
                    interactionSource = remember {
                        androidx.compose.foundation.interaction.MutableInteractionSource()
                    },
                    indication = null,
                ) { closeSheet() },
        )
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 10.dp)
                .padding(bottom = 8.dp)
                .graphicsLayer { translationY = slide.value * size.height }
                .clip(RoundedCornerShape(24.dp))
                .background(AppColors.card)
                .padding(top = 14.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    if (data.seasonTitle.isNotBlank()) data.seasonTitle else "选集",
                    style = AppText.title(15f).copy(color = AppColors.primary, fontWeight = AppText.weight(FontWeight.SemiBold)),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                BasicText(
                    if (data.seasonEpisodes.isNotEmpty()) "共 ${parts.size} 集" else "共 ${parts.size} P",
                    style = AppText.numbers(11f).copy(color = AppColors.secondary),
                )
                Spacer(Modifier.width(8.dp))
                // 正序/倒序切换，和评论排序同一个胶囊语言
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(AppColors.page)
                        .clickable {
                            desc = !desc
                            com.lihuan.bili.ui.components.Haptics.tick()
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        if (desc) "倒序" else "正序",
                        style = AppText.numbers(10.5f).copy(color = AppColors.primary),
                    )
                    Spacer(Modifier.width(2.dp))
                    AppIcon(Icons.Rounded.SwapVert, AppColors.secondary, 13.dp)
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier.size(28.dp).clip(CircleShape).clickable { closeSheet() },
                    contentAlignment = Alignment.Center,
                ) {
                    AppIcon(Icons.Rounded.Close, AppColors.secondary, 16.dp)
                }
            }
            Spacer(Modifier.height(6.dp))
            if (seasonList.size > 1) {
                androidx.compose.foundation.lazy.LazyRow(
                    Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    items(seasonList.size) { index ->
                        val s = seasonList[index]
                        val on = s.seasonId == activeSeason
                        Column(
                            Modifier.clickable {
                                if (!on) {
                                    scope.launch {
                                        val d = runCatching {
                                            com.lihuan.bili.data.PgcApi.detail(s.seasonId)
                                        }.getOrNull() ?: return@launch
                                        d.episodes.forEach {
                                            com.lihuan.bili.data.PgcCtx.put(
                                                it.bvid, it.epId, d.season.seasonId,
                                            )
                                        }
                                        allParts = d.episodes.map {
                                            PlayPart(
                                                bvid = it.bvid,
                                                cid = it.cid,
                                                title = it.longTitle.ifBlank { it.title },
                                                duration = it.durationSec,
                                                cover = it.cover.ifBlank { data.cover },
                                                pubDate = it.pubDate,
                                                label = it.title,
                                                badge = it.badge,
                                            )
                                        }
                                        sheetDesc = d.season.desc
                                        sheetScore = d.season.score
                                        activeSeason = s.seasonId
                                        partQuery = ""
                                        desc = false
                                        listState.scrollToItem(0)
                                    }
                                }
                            },
                        ) {
                            BasicText(
                                s.title.ifBlank { "第${index + 1}季" },
                                style = AppText.normal(12.5f).copy(
                                    color = if (on) AppColors.accent else AppColors.secondary,
                                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                            )
                            Spacer(Modifier.height(4.dp))
                            Box(
                                Modifier
                                    .width(22.dp)
                                    .height(2.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(if (on) AppColors.accent else Color.Transparent),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
            // 番剧/影视：整季简介、评分也放进面板，别只剩一串集数
            if ((data.seasonEpisodes.isNotEmpty() || seasonId0 > 0L) && sheetDesc.isNotBlank()) {
                var descOpen by remember(data.bvid) { mutableStateOf(false) }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(AppColors.primary.copy(alpha = 0.04f))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BasicText(
                            "简介",
                            style = AppText.normal(11f).copy(
                                color = AppColors.secondary,
                                fontWeight = AppText.weight(FontWeight.SemiBold),
                            ),
                        )
                        if (sheetScore.isNotBlank() && sheetScore != "0.0") {
                            Spacer(Modifier.width(6.dp))
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(AppColors.accent.copy(alpha = 0.12f))
                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                            ) {
                                BasicText(
                                    "$sheetScore 分",
                                    style = AppText.numbers(9.5f).copy(color = AppColors.accent),
                                )
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        if (sheetDesc.length > 40) {
                            BasicText(
                                if (descOpen) "收起" else "展开",
                                style = AppText.normal(10f).copy(color = AppColors.secondary),
                                modifier = Modifier.clickable {
                                    descOpen = !descOpen
                                    com.lihuan.bili.ui.components.Haptics.tick()
                                },
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    BasicText(
                        sheetDesc,
                        style = AppText.normal(11f).copy(color = AppColors.primary.copy(alpha = 0.78f)),
                        maxLines = if (descOpen) 12 else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(2.dp))
            }
            if (allParts.size > 6) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp)
                        .clip(RoundedCornerShape(50))
                        .background(AppColors.primary.copy(alpha = 0.05f))
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                ) {
                    if (partQuery.isBlank()) {
                        BasicText(
                            if (data.seasonEpisodes.isNotEmpty()) "在合集里搜" else "在分P里搜",
                            style = AppText.normal(11.5f).copy(color = AppColors.secondary.copy(alpha = 0.7f)),
                        )
                    }
                    androidx.compose.foundation.text.BasicTextField(
                        value = partQuery,
                        onValueChange = { partQuery = it },
                        singleLine = true,
                        textStyle = AppText.normal(11.5f).copy(color = AppColors.primary),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(AppColors.accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.height(4.dp))
            }
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = maxListHeight),
                state = listState,
                contentPadding = PaddingValues(bottom = 20.dp),
            ) {
                items(parts.size) { index ->
                    val part = parts[index]
                    val selected = index == currentIndex
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { closeSheet { onSelect(part) } }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box {
                            FeedImage(
                                part.cover,
                                Modifier.size(width = 104.dp, height = 58.dp),
                                RoundedCornerShape(8.dp),
                            )
                            if (part.duration > 0 && part.label.isBlank()) {
                                BasicText(
                                    formatDuration(part.duration),
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(4.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(Color(0x99000000))
                                        .padding(horizontal = 4.dp, vertical = 1.dp),
                                    style = AppText.numbers(9f).copy(color = Color.White),
                                )
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            BasicText(
                                part.title,
                                style = AppText.normal(12.5f).copy(
                                    color = if (selected) AppColors.accent else AppColors.primary,
                                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                ),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(4.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                // 番剧/影视：集数短标 + 会员角标 + 时长/更新日期，跟官方选集一条一条对得上
                                if (part.label.isNotBlank()) {
                                    Box(
                                        Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(
                                                if (selected) AppColors.accent.copy(alpha = 0.14f)
                                                else AppColors.primary.copy(alpha = 0.06f),
                                            )
                                            .padding(horizontal = 5.dp, vertical = 1.dp),
                                    ) {
                                        BasicText(
                                            if (part.label.all { it.isDigit() }) "第${part.label}话" else part.label,
                                            style = AppText.numbers(9.5f).copy(
                                                color = if (selected) AppColors.accent else AppColors.secondary,
                                            ),
                                        )
                                    }
                                    Spacer(Modifier.width(6.dp))
                                }
                                if (part.badge.contains("会员")) {
                                    Box(
                                        Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(AppColors.accent.copy(alpha = 0.12f))
                                            .padding(horizontal = 4.dp, vertical = 1.dp),
                                    ) {
                                        BasicText(
                                            "会员",
                                            style = AppText.numbers(9f).copy(color = AppColors.accent),
                                        )
                                    }
                                    Spacer(Modifier.width(6.dp))
                                }
                                val meta = listOf(
                                    if (part.duration > 0) formatDuration(part.duration) else "",
                                    if (part.pubDate > 0L) formatDate(part.pubDate) else "",
                                    if (part.views > 0L) "${formatCount(part.views)} 播放" else "",
                                ).filter { it.isNotBlank() }
                                if (meta.isNotEmpty()) {
                                    BasicText(
                                        meta.joinToString("  ·  "),
                                        style = AppText.numbers(9.5f).copy(color = AppColors.secondary),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        if (selected) {
                            Spacer(Modifier.width(8.dp))
                            BasicText(
                                "播放中",
                                style = AppText.numbers(9.5f).copy(color = AppColors.accent),
                            )
                        } else if (lastCid > 0L && part.cid == lastCid) {
                            Spacer(Modifier.width(8.dp))
                            BasicText(
                                "上次看到这",
                                style = AppText.numbers(9.5f).copy(color = AppColors.secondary),
                            )
                        }
                    }
                }
            }
        }
    }
}

/* ---------------- 收藏夹选择 ---------------- */

/**
 * 收藏面板：进来先回显这个视频已经在哪些夹子里，勾选/取消后一次性提交差量。
 * 支持多选，也支持就地新建一个夹子。
 */
@Composable
private fun FavSheet(
    aid: Long,
    onDismiss: () -> Unit,
    onSaved: (nowFavoured: Boolean, delta: Int) -> Unit,
) {
    var folders by remember { mutableStateOf<List<com.lihuan.bili.data.FavFolder>>(emptyList()) }
    var selected by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var original by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var newTitle by remember { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }
    var creatingError by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    LaunchedEffect(aid) {
        val list = runCatching { BiliApi.favFolders() }.getOrDefault(emptyList())
        folders = list
        val ids = runCatching { BiliApi.favFolderIds(aid) }.getOrNull().orEmpty().toSet()
        original = ids
        selected = ids
        loading = false
    }

    fun create() {
        val title = newTitle.trim()
        if (title.isEmpty() || creating) return
        creating = true
        creatingError = false
        scope.launch {
            val result = runCatching { BiliApi.createFavFolder(title) }
                .getOrDefault(false to "创建失败")
            creating = false
            if (result.first) {
                folders = runCatching { BiliApi.favFolders() }.getOrDefault(folders)
                newTitle = ""
            } else {
                creatingError = true
            }
        }
    }

    com.itos.coui.dialog.Dialog(
        onDismissRequest = { if (!saving) onDismiss() },
        confirmAction = com.itos.coui.dialog.CouiDialogAction(
            text = if (saving) "保存中…" else "保存",
            onClick = {
                if (!saving) {
                    val add = (selected - original).toList()
                    val del = (original - selected).toList()
                    if (add.isEmpty() && del.isEmpty()) {
                        onDismiss()
                    } else {
                        saving = true
                        scope.launch {
                            val ok = runCatching { BiliApi.favDeal(aid, add, del) }.getOrDefault(false)
                            saving = false
                            if (ok) {
                                val was = original.isNotEmpty()
                                val now = selected.isNotEmpty()
                                com.lihuan.bili.data.Prefs.put(
                                    "fav_last_ids",
                                    selected.joinToString(","),
                                )
                                onSaved(now, if (was == now) 0 else if (now) 1 else -1)
                                onDismiss()
                            } else {
                                android.widget.Toast.makeText(
                                    context,
                                    "收藏失败，请稍后再试",
                                    android.widget.Toast.LENGTH_SHORT,
                                ).show()
                            }
                        }
                    }
                }
            },
        ),
        title = "收藏到",
        dismissAction = com.itos.coui.dialog.CouiDialogAction(text = "取消", onClick = onDismiss),
        content = {
            Column(Modifier.fillMaxWidth()) {
                if (loading) {
                    Box(Modifier.fillMaxWidth()) { LoadingRow() }
                } else {
                    if (folders.isEmpty()) {
                        BasicText(
                            "还没有收藏夹，先在下面建一个",
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
                            style = AppText.normal(12f).copy(color = AppColors.secondary),
                        )
                    }
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                        items(folders, key = { it.id }) { folder ->
                            val checked = folder.id in selected
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selected = if (checked) selected - folder.id else selected + folder.id
                                        com.lihuan.bili.ui.components.Haptics.tick()
                                    }
                                    .padding(horizontal = 18.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                BasicText(
                                    folder.title,
                                    modifier = Modifier.weight(1f),
                                    style = AppText.title(13f).copy(color = AppColors.primary),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                BasicText(
                                    "${folder.count} 个",
                                    style = AppText.numbers(10.5f).copy(color = AppColors.secondary),
                                )
                                Spacer(Modifier.width(12.dp))
                                Box(
                                    Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (checked) AppColors.accent else AppColors.page,
                                        )
                                        .then(
                                            if (!checked) Modifier.border(
                                                1.dp,
                                                AppColors.secondary.copy(alpha = 0.35f),
                                                CircleShape,
                                            ) else Modifier
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (checked) {
                                        BasicText(
                                            "✓",
                                            style = AppText.normal(12f).copy(color = Color.White),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(AppColors.page)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f)) {
                            if (newTitle.isEmpty()) {
                                BasicText(
                                    "新建收藏夹",
                                    style = AppText.normal(12f).copy(color = AppColors.secondary.copy(alpha = 0.7f)),
                                )
                            }
                            androidx.compose.foundation.text.BasicTextField(
                                value = newTitle,
                                onValueChange = {
                                    newTitle = it.take(40)
                                    creatingError = false
                                },
                                singleLine = true,
                                textStyle = AppText.normal(12f).copy(color = AppColors.primary),
                                cursorBrush = SolidColor(AppColors.accent),
                                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                    imeAction = androidx.compose.ui.text.input.ImeAction.Done,
                                ),
                                keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                                    onDone = { create() },
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        BasicText(
                            if (creating) "创建中" else "新建",
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { create() }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            style = AppText.normal(12f).copy(
                                color = if (newTitle.isBlank()) AppColors.secondary else AppColors.accent,
                            ),
                        )
                    }
                    if (creatingError) {
                        BasicText(
                            "创建失败，换个名字再试",
                            modifier = Modifier.padding(start = 18.dp, bottom = 4.dp),
                            style = AppText.normal(11f).copy(color = AppColors.accent),
                        )
                    }
                }
            }
        },
    )
}

@Composable
private fun DanmakuComposer(
    bvid: String,
    cid: Long,
    onDismiss: () -> Unit,
    onSent: (String) -> Unit,
) {
    var value by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue("")) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    fun send() {
        val text = value.text.trim()
        if (sending || text.isEmpty()) return
        scope.launch {
            sending = true
            error = ""
            val result = BiliApi.sendDanmaku(bvid, cid, text, PlayerHolder.position())
            sending = false
            if (result.first) {
                onSent(text)
                onDismiss()
            } else {
                error = result.second.ifBlank { "发送失败，请稍后再试" }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.4f))
                .clickable(
                    interactionSource = remember {
                        androidx.compose.foundation.interaction.MutableInteractionSource()
                    },
                    indication = null,
                ) { onDismiss() },
        )
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .background(AppColors.card)
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    "发弹幕",
                    style = AppText.title(14f).copy(color = AppColors.primary, fontWeight = AppText.weight(FontWeight.SemiBold)),
                    modifier = Modifier.weight(1f),
                )
                BasicText(
                    value.text.length.toString() + "/100",
                    style = AppText.numbers(10.5f).copy(color = AppColors.secondary),
                )
            }
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(AppColors.page)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                if (value.text.isEmpty()) {
                    BasicText("发一条友善的弹幕", style = AppText.normal(13f).copy(color = AppColors.secondary))
                }
                androidx.compose.foundation.text.BasicTextField(
                    value = value,
                    onValueChange = {
                        if (it.text.length <= 100) {
                            value = it
                            if (error.isNotEmpty()) error = ""
                        }
                    },
                    textStyle = AppText.normal(13.5f).copy(color = AppColors.primary),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(AppColors.accent),
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 3,
                )
            }
            if (error.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                BasicText(error, style = AppText.normal(11.5f).copy(color = AppColors.accent))
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(
                            AppColors.accent.copy(
                                alpha = if (sending || value.text.isBlank()) 0.4f else 1f,
                            ),
                        )
                        .clickable(enabled = !sending && value.text.isNotBlank()) { send() }
                        .padding(horizontal = 22.dp, vertical = 8.dp),
                ) {
                    BasicText(
                        if (sending) "发送中…" else "发送",
                        style = AppText.normal(12.5f).copy(color = Color.White),
                    )
                }
            }
        }
    }
}

/** 评论点赞：先本地翻状态，接口失败再回滚。 */
@Composable
private fun CommentLikeButton(aid: Long, rpid: Long, initial: Long) {
    var liked by remember(rpid) { mutableStateOf(false) }
    var count by remember(rpid) { mutableLongStateOf(initial) }
    val scope = rememberCoroutineScope()
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .clickable {
                if (!Session.isLogin || rpid <= 0L) return@clickable
                com.lihuan.bili.ui.components.Haptics.tap()
                val target = !liked
                liked = target
                count = (count + if (target) 1L else -1L).coerceAtLeast(0L)
                scope.launch {
                    if (!BiliApi.likeReply(aid, rpid, target)) {
                        liked = !target
                        count = initial
                    }
                }
            }
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(
            Icons.Rounded.ThumbUp,
            if (liked) AppColors.accent else AppColors.secondary,
            13.dp,
        )
        Spacer(Modifier.width(3.dp))
        BasicText(
            formatCount(count),
            style = AppText.numbers(10.5f).copy(
                color = if (liked) AppColors.accent else AppColors.secondary,
            ),
        )
    }
}

@Composable
private fun MoreRow(label: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { com.lihuan.bili.ui.components.Haptics.tick(); onClick() }
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(label, style = AppText.normal(13f).copy(color = Color(0xF2FFFFFF)))
        Spacer(Modifier.weight(1f))
        if (value.isNotEmpty()) {
            BasicText(value, style = AppText.normal(11.5f).copy(color = Color(0x8AFFFFFF)))
        }
    }
}

/** 弹幕设置：透明度 / 字号 / 显示区域屏蔽，全部写回 Settings，退出重进也记得。 */
@Composable
private fun DanmakuSettingsPanel(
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
        Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
            alphas.forEach { a ->
                MiniChip(if (a == 40) "淡" else "$a%", Settings.danmakuAlpha == a) { onAlpha(a) }
            }
        }
        Spacer(Modifier.height(7.dp))
        BasicText("字号", style = AppText.normal(11f).copy(color = Color(0x8AFFFFFF)))
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
            scales.forEachIndexed { i, s ->
                MiniChip(listOf("小", "中", "大")[i], Settings.danmakuScale == s) { onScale(s) }
            }
        }
        Spacer(Modifier.height(7.dp))
        BasicText("显示区域", style = AppText.normal(11f).copy(color = Color(0x8AFFFFFF)))
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
            listOf("全屏", "1/2", "1/3", "1/4").forEachIndexed { i, label ->
                MiniChip(label, Settings.danmakuArea == i) { onArea(i) }
            }
        }
        Spacer(Modifier.height(7.dp))
        BasicText("屏蔽区域", style = AppText.normal(11f).copy(color = Color(0x8AFFFFFF)))
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
            MiniChip("滚动", Settings.danmakuShieldScroll) { onShieldScroll(!Settings.danmakuShieldScroll) }
            MiniChip("顶部", Settings.danmakuShieldTop) { onShieldTop(!Settings.danmakuShieldTop) }
            MiniChip("底部", Settings.danmakuShieldBottom) { onShieldBottom(!Settings.danmakuShieldBottom) }
        }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun MiniChip(label: String, on: Boolean, onClick: () -> Unit) {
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




/**
 * 字幕按时间轴取当前这一句：二分找最后一条 from <= 进度。
 * AI 字幕每句之间常有一小段空隙（官方会保留上一句直到下一句出来），
 * 这里 1.5 秒以内的空隙继续显示上一句，避免字幕一闪一闪、看着像没字幕。
 */
private fun subtitleAt(cues: List<com.lihuan.bili.data.BiliApi.SubtitleCue>, ms: Long): String {
    if (cues.isEmpty() || ms <= 0L) return ""
    var lo = 0
    var hi = cues.size - 1
    var hit = -1
    while (lo <= hi) {
        val mid = (lo + hi) / 2
        if (cues[mid].fromMs <= ms) {
            hit = mid
            lo = mid + 1
        } else {
            hi = mid - 1
        }
    }
    if (hit < 0) return ""
    val cue = cues[hit]
    if (ms <= cue.toMs + 120L) return cue.text
    val nextFrom = cues.getOrNull(hit + 1)?.fromMs ?: Long.MAX_VALUE
    return if (nextFrom - cue.toMs <= 1500L && ms < nextFrom) cue.text else ""
}




