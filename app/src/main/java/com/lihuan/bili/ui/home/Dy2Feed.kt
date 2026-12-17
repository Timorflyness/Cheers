package com.lihuan.bili.ui.home

import android.annotation.SuppressLint
import android.content.Intent
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ScreenRotationAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.upstream.BandwidthMeter
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.lihuan.bili.data.DebugLog
import com.lihuan.bili.data.Settings
import com.lihuan.bili.data.DouyinApi
import com.lihuan.bili.data.Dy2Api
import com.lihuan.bili.data.Dy2MineApi
import com.lihuan.bili.data.Dy2Prefs
import com.lihuan.bili.data.Dy2Dl
import com.lihuan.bili.data.Dy2Dislike
import com.lihuan.bili.data.DyCache
import com.lihuan.bili.ui.components.AppIcon
import com.lihuan.bili.ui.components.RotatingLoader
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 上次那屏推荐流存这儿：只在一条都取不到时兜底（首屏不再拿它铺） */
private const val CACHE_KEY = "dy2:feed"

/** 网页签名通道 + 本机签名直连并发赛跑，谁先拿到非空的一页就用谁（进分区提速的关键） */
private suspend fun raceFeed(cursor: Long, count: Int, ri: Int): Dy2Api.Flow? {
    // ★ 25.63.36：不再两条通道同时赛跑。一个 feed 包 100~700KB，并发发两份等于双倍流量，
    //   而且慢的那条取消不了（WebView 里的 XHR 照常跑完），每次进分区/补货都白烧一包。
    //   现在先走主路（签名页面取数），失败了才让本机直连兜底。
    val main = runCatching { Dy2Api.feed(cursor, count, ri) }.getOrNull()
    if (main != null && main.list.isNotEmpty()) return main
    return runCatching { Dy2Api.feedCore(cursor, count, ri) }.getOrNull()
}

/** 从推荐流跳去「搜索结果/我的」播放前，把推荐流现场存一份，返回时恢复 */
private data class Dy2FeedSnapshot(
    val posts: List<DouyinApi.Post>,
    val cursor: Long,
    val hasMore: Boolean,
    val fromSpace: Boolean,
    val spaceSec: String,
    val page: Int,
    val refreshIndex: Int,
)

/**
 * 把抖音评论里的 [表情名] 占位符兑成真正的 emoji，让弹幕能正确显示表情。
 * 复用老抖音分区那张映射表（[微笑]→🙂、[狗头]→🐶…）；表里没有的原样留着。
 */
private val emotePattern = Regex("""\[[^\[\]]{1,10}]""")
private fun emojify(text: String): String =
    emotePattern.replace(text) { m ->
        val name = m.value.trim('[', ']')
        // ★ 先查评论区那张大表（带模糊匹配），再查这张小表。
        //   以前只查 DouyinEmoji 小表：抖音常见的 [捂脸笑] [给我买] [DOGE] 之类查不到，
        //   于是在弹幕里原样挂着 "[xxx]"，看着就是「表情没显示」。
        //   和评论区统一到 emojiOf 后，绝大多数表情都能兑出来。
        DouyinEmoji.of(name) ?: emojiOf(m.value) ?: m.value
    }

/** 每条的弹幕文案（就是评论），拉过一次就记住，别再重复花那几十 KB */
private val dmCache = HashMap<String, List<String>>()

/** 这一进程里已经解出过首帧的片子：封面只给「从没出过画面」的片子垫，
 *  预加载已经出过画面的，滑进来直接是视频，不再闪一帧封面 */
private val renderedOnce = HashSet<String>()

/**
 * 从这一批里挑「该给用户看的」：
 * 1. 没刷到过的优先；
 * 2. 一条新的都没有时，按「最久没刷到」排序取前半轮换 ——
 *    推荐流在短时间里就那么一批，不轮换的话第一屏永远一模一样。
 */
private fun pickFresh(
    all: List<DouyinApi.Post>,
    seen: List<String>,
): List<DouyinApi.Post> {
    if (all.isEmpty()) return all
    val unseen = all.filter { it.id !in seen }
    if (unseen.size >= 8) return unseen
    val idx = HashMap<String, Int>(seen.size)
    seen.forEachIndexed { i, id -> idx[id] = i }
    val ranked = all.sortedBy { idx[it.id] ?: -1 }
    val half = maxOf(8, ranked.size / 2)
    return ranked.take(half)
}

/**
 * 「抖新」分区 —— 竖滑流。
 *
 * 取数全在隐藏的抖音页里走（Dy2Api），播放只开一只 ExoPlayer；
 * 只有落位那一页挂 PlayerView，滑走立刻换源。
 *
 * 这一版（25.53）按用户反馈改的几处：
 * 1. 画面按原比例完整显示，上下用封面本身铺底，不再出现「裁掉字幕」也不会顶一块死黑；
 * 2. 进度条从左往右长（以前父容器居中，fillMaxWidth(frac) 就从中间往两头扩）；
 * 3. 去掉长按 2 倍速 —— 那一下会把手指「吃掉」，竖滑就变成「滑不动」；
 * 4. 手势只留单击暂停、双击点赞，翻页手势完全交给 pager；
 * 5. 换片做 90ms 去抖，快速连滑只 prepare 最后停住的那条，不再每条都抢解码器。
 */
@Composable
fun Dy2Feed(
    onExit: () -> Unit,
    padding: androidx.compose.foundation.layout.PaddingValues =
        androidx.compose.foundation.layout.PaddingValues(),
    /** 墙开着（试用窗/捐赠墙）= 不是全屏：让外壳把顶栏/底栏露出来，别把墙压在栏下面 */
    onGateChange: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 捐赠门槛：和 AI剧 共用同一份云端解锁名单 + 同一份一天试用记录。
    // 捐一次，抖新和 AI剧 一起开；试用也一起给一天，弹窗样式和文案与 AI剧 完全一致。
    var payStamp by remember { mutableIntStateOf(0) }
    var trialStamp by remember { mutableIntStateOf(0) }
    var verifying by remember { mutableStateOf(false) }
    var gateReady by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.withTimeoutOrNull(4_000) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { com.lihuan.bili.data.PayGate.refreshRemoteThrottled(context) }
                runCatching { com.lihuan.bili.data.PayGate.settleTrial(context) }
            }
        }
        gateReady = true
        payStamp++
    }
    val gate = remember(payStamp, trialStamp, com.lihuan.bili.data.Session.stateVersion) {
        com.lihuan.bili.data.PayGate.gate(context)
    }
    val locked = gate != com.lihuan.bili.data.PayGate.Gate.OPEN
    LaunchedEffect(locked) { onGateChange(locked) }
    DisposableEffect(Unit) { onDispose { onGateChange(false) } }
    // 门口（试用窗/捐赠墙）还没进分区本体时，本体里的分层 BackHandler 没组合，
    // 这里补一个：系统返回 = 退出抖新，别直接退桌面
    if (locked) {
        BackHandler(enabled = true) { onExit() }
    }
    if (!gateReady && gate != com.lihuan.bili.data.PayGate.Gate.OPEN) {
        Box(
            Modifier.fillMaxSize().background(Color.Black).padding(padding),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(
                "正在核对解锁名单…",
                style = androidx.compose.ui.text.TextStyle(
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 14.sp,
                ),
            )
        }
        return
    }
    when (gate) {
        com.lihuan.bili.data.PayGate.Gate.ASK_TRIAL -> {
            TrialDialog(
                onBack = onExit,
                onStart = {
                    com.lihuan.bili.data.PayGate.startTrial(context)
                    trialStamp++
                    android.widget.Toast.makeText(
                        context,
                        "试用已开始，${com.lihuan.bili.data.PayGate.trialText()}内可以随便进",
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                },
            )
            return
        }
        com.lihuan.bili.data.PayGate.Gate.PAYWALL -> {
            PayWall(
                padding = padding,
                verifying = verifying,
                trialEnded = remember(payStamp, trialStamp) {
                    com.lihuan.bili.data.PayGate.trialEnded(context)
                },
                onVerify = {
                    if (!verifying) scope.launch {
                        verifying = true
                        val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            com.lihuan.bili.data.PayGate.refreshRemote(context)
                        }
                        verifying = false
                        payStamp++
                        val nowPaid = !com.lihuan.bili.data.PayGate.needPay(context)
                        com.lihuan.bili.data.DebugLog.log(
                            "GATE",
                            "抖新 我已捐赠 刷新名单 ok=$ok uid=${com.lihuan.bili.data.Session.mid} 现在免付费=$nowPaid",
                        )
                        android.widget.Toast.makeText(
                            context,
                            when {
                                !ok -> "名单暂时拉不到，检查网络再试"
                                nowPaid -> "已解锁，这就进"
                                else -> "名单里还没有 uid ${com.lihuan.bili.data.Session.mid}，GitHub 上的号码对不对？"
                            },
                            android.widget.Toast.LENGTH_LONG,
                        ).show()
                    }
                },
            )
            return
        }
        else -> {}
    }
    LaunchedEffect(Unit) {
        if (com.lihuan.bili.data.PayGate.trialWarnDue(context)) {
            com.lihuan.bili.data.PayGate.markTrialWarned(context)
            android.widget.Toast.makeText(
                context,
                "试用还剩 ${com.lihuan.bili.data.PayGate.leftText(com.lihuan.bili.data.PayGate.trialLeft(context))}，到期后要解锁才能进",
                android.widget.Toast.LENGTH_LONG,
            ).show()
        }
    }
    Dy2FeedContent(onExit)
}

/** 抖新分区本体（门口检查通过之后才组合：取流、播放器、评论等都在这里面） */
@Composable
private fun Dy2FeedContent(onExit: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val topInset = dyStatusTop()

    // ★ 首屏**不再**先铺缓存：以前一进分区就是缓存里那 40 条，
    //   顺序和第一条永远一样，看着就是「每次都同样的视频」。
    //   缓存留着只当「一条都取不到时」的兜底（断网/被风控）。
    // ★ 每次进分区都重新推荐：不再沿用上次那批缓存当首屏
    var posts by remember { mutableStateOf<List<DouyinApi.Post>>(emptyList()) }
    // ★ 游标跨会话续上：上次刷到哪，这次从哪继续要，不再每次从 0 拿同一批热门池。
    var cursor by remember { mutableLongStateOf(0L) }
    var hasMore by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    // 弹幕开关：默认开，跟官方一样在右侧有个「弹」字按钮
    var danmakuOn by remember { mutableStateOf(Dy2Prefs.danmaku(ctx)) }
    var loginOpen by remember { mutableStateOf(false) }
    var authPromptSnoozed by remember { mutableStateOf(false) }
    LaunchedEffect(Dy2Api.authDead) {
        if (Dy2Api.authDead) authPromptSnoozed = false
    }
    var commentFor by remember { mutableStateOf<DouyinApi.Post?>(null) }
    var userFor by remember { mutableStateOf<DouyinApi.Post?>(null) }
    var mineOpen by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    // ★ 25.63.89：直播分区（live.douyin.com）整页浮层
    var liveOpen by remember { mutableStateOf(false) }
    // ★ 25.63.99：精选分区整页浮层（从「更多」进）+ 是否正播着精选里的视频
    var jxOpen by remember { mutableStateOf(false) }
    var jxPlaying by remember { mutableStateOf(false) }
    // ★ 25.63.104.1：精选里的横屏视频不再自动横屏全屏（用户明确不要自动旋转），
    //   保持竖屏页面，想横屏自己点「全屏观看」。
    // ★ 25.63.40：点视频文案里的 #话题 进来时，把词交给搜索页直接开搜
    var searchSeed by remember { mutableStateOf("") }
    // ★ 25.63.11：从搜索结果 / 我的 点进去播放后，按返回要回上一级（搜索页 / 我的），
    //   不是直接掉回推荐流首页。这两个标记表明「当前播的是来源页里的列表」。
    var searchPlaying by remember { mutableStateOf(false) }
    var minePlaying by remember { mutableStateOf(false) }
    var feedBackup by remember { mutableStateOf<Dy2FeedSnapshot?>(null) }
    var refreshKey by remember { mutableIntStateOf(0) }
    // 取数页换代计数：登录后旧页的签名环境还是游客身份，必须整只重建（见 Dy2Api.reset）
    var pageGen by remember { mutableIntStateOf(0) }
    // 每次进分区都用一个新的 refresh_index：一直发同一个值，服务端就会一直给同一屏
    var refreshIndex by remember { mutableIntStateOf(Dy2Prefs.bumpRefreshIndex(ctx)) }
    // ★ 播放设置全部读本机记忆：换页面、重进分区都保持上次的选择。
    var muted by remember { mutableStateOf(Dy2Prefs.muted(ctx)) }
    var speed by remember { mutableFloatStateOf(Dy2Prefs.speed(ctx)) }
    var qualitySel by remember {
        // ★ 25.63.48：用户要求「最低 720p」，把 25.63.46 的强制回退撤掉。
        //   现在只做两件事：① 存档档位超过 1080p（2K/4K）才按「自动」走，
        //   因为那是真·几个 M 一秒；② 存档低于 720p（540p/480p）抬到 720p。
        //   1080p 及以下一律尊重用户的存档，不再偷偷改。
        val saved = Dy2Prefs.quality(ctx)
        val px = saved.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
        when {
            px > 1080 -> {
                runCatching { Dy2Prefs.setQuality(ctx, "") }
                DebugLog.log("DY2", "清晰度 $saved 超过 1080p，改按「自动」（自动档保底 720p）")
                mutableStateOf("")
            }
            px in 1..719 -> {
                runCatching { Dy2Prefs.setQuality(ctx, "720p") }
                DebugLog.log("DY2", "清晰度 $saved 低于 720p，抬到 720p")
                mutableStateOf("720p")
            }
            else -> mutableStateOf(saved)
        }
    }
    var videoMode by remember { mutableStateOf(Dy2Prefs.videoMode(ctx)) }
    // 清屏：只留视频画面，其余 UI 全隐藏
    var cleanScreen by remember { mutableStateOf(Dy2Prefs.clean(ctx)) }
    var moreOpen by remember { mutableStateOf(false) }
    var logOpen by remember { mutableStateOf(false) }
    var trafficOpen by remember { mutableStateOf(false) }

    fun requestDy2Login(expired: Boolean = false) {
        if (expired) {
            // 服务端已明确判登录失效：清掉残留 cookie 和上一个账号的本机网格，
            // 避免重新登录前“标题是未登录、下面还摆着旧账号收藏/点赞”。
            Dy2Api.clearAuthDead()
            runCatching { com.lihuan.bili.data.DouyinSign.logout() }
            dy2ClearLocalAccount(ctx)
        }
        loginOpen = true
    }

    // ★ 25.63.36：抖新在前台时告诉 B 站推荐流别在后台预取片源（同一根网管抢带宽也费流量）；
    // 同时记下「本次抖音」流量起点。
    DisposableEffect(Unit) {
        DyActive.on = true
        com.lihuan.bili.data.TrafficMeter.markDouyinStart()
        onDispose {
            DyActive.on = false
            com.lihuan.bili.data.TrafficMeter.markDouyinEnd()
        }
    }
    // 退到后台：把取数页的 JS 定时器也按住，别在后台还悄悄发请求
    val dyLifecycle = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(dyLifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> runCatching {
                    Dy2Api.web?.onPause()
                    // ★ 25.63.40：退后台连 WebView 的 JS 定时器一起停，配合拦截层断网
                    Dy2Api.web?.pauseTimers()
                }
                androidx.lifecycle.Lifecycle.Event.ON_START -> runCatching {
                    Dy2Api.web?.resumeTimers()
                    Dy2Api.web?.onResume()
                }
                else -> {}
            }
        }
        dyLifecycle.lifecycle.addObserver(obs)
        onDispose { dyLifecycle.lifecycle.removeObserver(obs) }
    }
    var fromSpace by remember { mutableStateOf(false) }
    var spaceSec by remember { mutableStateOf("") }
    // ★ 全屏播放：当前进全屏的那条片子。放顶层是为了 BackHandler 分层（先退全屏）。
    //   浮层本身在 Dy2Page 里画，好直接复用那一页的播放器，不另开解码器。
    var fullscreenPost by remember { mutableStateOf<DouyinApi.Post?>(null) }
    // 全屏下控制条是否唤出（点击屏幕切换），顶层据此联动状态栏显隐
    var fsBars by remember { mutableStateOf(false) }
    val liked = remember { mutableStateMapOf<String, Boolean>() }
    val collected = remember { mutableStateMapOf<String, Boolean>() }
    val followMap = remember { mutableStateMapOf<String, Boolean>() }
    // ★ 25.63.24：这条 UP 的关注状态是否正在后台核对，防重复打请求
    val followChecking = remember { HashSet<String>() }
    fun resolveFollow(secUid: String, force: Boolean = false) {
        val s = secUid.trim()
        if (s.isEmpty()) return
        if (!force && (followMap[s] != null || DyFollow.state(s) != null)) return
        if (!followChecking.add(s)) return
        scope.launch {
            try {
                val st = runCatching { Dy2Api.followState(s) }.getOrNull()
                if (st != null) {
                    followMap[s] = st
                    DyFollow.remember(s, st)
                    DebugLog.log("FOLLOW", "关注态已校正 ${s.take(14)}… -> ${if (st) "已关注" else "未关注"}")
                }
            } finally {
                followChecking.remove(s)
            }
        }
    }
    /** 这次打开分区里已经给用户看过的 id：刷新/续页都拿它去重，不然老是同一屏 */
    val shownIds = remember { HashSet<String>() }
    /** 这一场里拿到过的所有片子：网络给不出新的时，靠它按「最久没看」补上去，手指不会停在最后一条 */
    val stash = remember { LinkedHashMap<String, DouyinApi.Post>() }
    /** 以前刷到过的 id（跨会话存本机、按顺序）：进来先按它剔一遍，别再给同一批 */
    var seenIds by remember { mutableStateOf(Dy2Prefs.seenOrder(ctx)) }

    /** 记住这一批「已经推给用户看过」，下次进来就不会再是这几条开屏 */
    fun rememberSeen(ids: List<String>) {
        if (ids.isEmpty()) return
        runCatching { Dy2Prefs.addSeen(ctx, ids) }
        val merged = (seenIds - ids.toSet()) + ids
        seenIds = if (merged.size > 800) merged.takeLast(800) else merged
    }

    val pager = rememberPagerState { posts.size.coerceAtLeast(1) }

    /** 从来源页进入播放前保存推荐流现场，保证返回来源页再退回时还是原来那一屏 */
    fun rememberFeedBeforeSource() {
        if (feedBackup == null) {
            feedBackup = Dy2FeedSnapshot(
                posts = posts,
                cursor = cursor,
                hasMore = hasMore,
                fromSpace = fromSpace,
                spaceSec = spaceSec,
                page = pager.currentPage,
                refreshIndex = refreshIndex,
            )
        }
    }

    /** 跳到新列表的第 index 条 */
    fun jumpPage(index: Int) {
        scope.launch {
            // ★ 25.63.70：等 pager 的页数跟上新列表再滚。
            //   以前 posts 一换就立刻 scrollToPage：那一刻 pageCount 还是上一个列表的条数，
            //   空间里点第 20 条会被夹到旧列表的最大页，结果播出来是另一条（看着像「点进去又退回去了」）。
            var guard = 0
            while (guard < 60 && pager.pageCount <= index) {
                withFrameNanos { }
                guard++
            }
            val target = index.coerceIn(0, (pager.pageCount - 1).coerceAtLeast(0))
            runCatching { pager.scrollToPage(target) }
            DebugLog.log("DY2", "跳页 $target（页数 ${pager.pageCount} 列表 ${posts.size}）")
        }
    }

    fun restoreFeed() {
        val b = feedBackup ?: return
        feedBackup = null
        if (b.posts.isEmpty()) return
        // ★ 25.63.78：快照也可能是「不感兴趣」之前拍的，还原时按当前黑名单再过一遍
        posts = Dy2Dislike.apply(ctx, b.posts)
        cursor = b.cursor
        hasMore = b.hasMore
        fromSpace = b.fromSpace
        spaceSec = b.spaceSec
        refreshIndex = b.refreshIndex
        note = ""
        scope.launch {
            val target = b.page.coerceIn(0, (b.posts.size - 1).coerceAtLeast(0))
            runCatching { pager.scrollToPage(target) }
        }
    }

    // 离开抖新分区就把池子里的播放器全收掉：别让解码器挂在后台占资源、白耗电
    DisposableEffect(Unit) {
        onDispose { runCatching { Dy2Players.releaseAll() } }
    }

    // ★ 进抖新分区先把 B 站这边会出声的全部按住：右下角小球、竖屏 slot、主播放器。
    //   用户反馈：B 站视频退到桌面小球后小球还在放，再打开抖音分区，小球里仍继续播放
    //   → 进抖音分区时应该自动停止。和旧抖音分区同一套处理。
    DisposableEffect(Unit) {
        val ball = com.lihuan.bili.ui.components.MiniReturn.handoff
        val ballWasPlaying = ball?.playWhenReady == true
        runCatching { ball?.pause() }
        runCatching { if (ball != null) ball.playWhenReady = false }
        runCatching { com.lihuan.bili.player.PlayerHolder.pauseSlots() }
        runCatching {
            com.lihuan.bili.player.PlayerHolder.player()?.let { p ->
                p.pause()
                p.playWhenReady = false
            }
        }
        onDispose {
            // 离开抖音回 B 站：进抖音前小球在播的话，回来接着播
            if (ballWasPlaying) runCatching { ball?.play() }
        }
    }

    // 下载保存位置：系统目录选择器挑一次，权限被持久化，下次直接往那写
    val dirPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) Dy2Dl.rememberDir(ctx, uri)
    }

    /** 整屏高度，评论面板和视频收缩按同一把尺子算，免得对不上 */
    var screenH by remember { mutableStateOf(0.dp) }

    // ── 隐藏取数页（1280×760，常驻，只有 1px 占地） ──────────────────────────
    Box(Modifier.size(1.dp).clipToBounds()) {
        key(pageGen) {
            AndroidView(
                factory = { c -> Dy2Api.shared(c) },
                modifier = Modifier.requiredSize(1280.dp, 760.dp).alpha(0f),
                onRelease = { Dy2Api.detach(it) },
            )
        }
    }

    LaunchedEffect(Dy2Api.pageReady) {
        if (Dy2Api.pageReady) {
            runCatching { DouyinApi.mutePageVideos(Dy2Api.web ?: return@LaunchedEffect) }
        }
    }

    // ★ 25.63.82：把隐藏取数页自己拉了多少页内资源（JS chunk / CSS / 页面接口）记下来。
    //   这部分不经过我们的 OkHttp，只在系统口径里露头 —— 之前「系统 60MB、视频 20MB」
    //   那三十多兆说不清的去处，主要就是它。页面里读 performance 的 transferSize 汇总，
    //   只增不减，按最大值记。
    LaunchedEffect(Dy2Api.pageReady) {
        while (true) {
            kotlinx.coroutines.delay(6_000)
            val w = Dy2Api.web ?: continue
            runCatching {
                w.evaluateJavascript(
                    "(function(){try{var s=0,e=performance.getEntriesByType('resource');" +
                        "for(var i=0;i<e.length;i++){s+=(e[i].transferSize||0);}return s;}catch(x){return 0}})()",
                ) { r ->
                    val n = r?.trim()?.trim('"')?.toLongOrNull() ?: 0L
                    com.lihuan.bili.data.TrafficMeter.noteWebPageTotal(n)
                }
            }
        }
    }

    // ── 刷抖新时不熄屏（★ 25.63.41）。
    //    之前只有 B 站详情页挂了常亮，抖新这层没有：竖屏视频看两三分钟手一停，
    //    系统按「屏幕超时」直接锁屏，回来再点亮就掉出全屏。
    //    抖新里的评论区/我的/作者主页都是同一扇窗里的浮层（不是独立 Dialog），
    //    所以给这扇窗挂 FLAG_KEEP_SCREEN_ON 就够了；清一下只在退出抖新时发生。
    val awakeAct = remember(ctx) {
        var c: android.content.Context? = ctx
        var act: android.app.Activity? = null
        while (c != null) {
            if (c is android.app.Activity) { act = c; break }
            c = (c as? android.content.ContextWrapper)?.baseContext
        }
        act
    }
    DisposableEffect(awakeAct) {
        val win = awakeAct?.window
        win?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            win?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // ── 返回一级一级退（唯一入口，遵循系统手势）：
    //    聊天/互动消息 > 更多/日志 > 登录 > 评论 > 搜索 > 用户主页 > 我的 > 作品来源 > 退出。
    //    ★ 之前 HomePage 浮层外还挂了一个 enabled=true 的 BackHandler，两个一起响应，
    //      一次返回直接把整个分区关掉，所以「不分层」。那个已删，这里成为唯一出口。
    BackHandler(enabled = true) {
        when {
            // 全屏最优先：系统返回键/手势先退出全屏，回到正常竖滑流
            fullscreenPost != null -> {
                fullscreenPost = null; fsBars = false
            }
            liveOpen -> liveOpen = false
            jxOpen -> {
                jxOpen = false
                if (jxPlaying) {
                    jxPlaying = false
                    restoreFeed()
                }
            }
            logOpen -> logOpen = false
            trafficOpen -> trafficOpen = false
            moreOpen -> moreOpen = false
            loginOpen -> loginOpen = false
            commentFor != null -> commentFor = null
            // ★ 25.63.99：正在播精选里的视频，返回先回精选列表（和搜索/我的 同一套逻辑）
            jxPlaying -> {
                jxPlaying = false
                fromSpace = false
                spaceSec = ""
                if (feedBackup != null) restoreFeed()
                jxOpen = true
            }
            // 搜索页开着：直接关掉；若这次是从搜索结果点进视频后返回来的，顺手恢复推荐流
            searchOpen -> {
                searchOpen = false
                if (searchPlaying) {
                    searchPlaying = false
                    restoreFeed()
                }
            }
            // 正在播搜索结果的视频：返回要回**搜索页**（不是推荐流、不是首页）。
            // ★ 25.63.72：从空间点进来的那条也走到这里 —— 以前 searchPlaying 和 fromSpace
            //   同时为真时，先命中 searchPlaying 只把搜索页盖回来、列表还是空间那批；
            //   后来把 fromSpace 提到前面，又变成直接还原成推荐流 → 用户看到「返回回首页」。
            //   现在统一：清 fromSpace、有现场就把列表还原成进空间前的搜索结果，再盖上搜索页。
            searchPlaying -> {
                searchPlaying = false
                fromSpace = false
                spaceSec = ""
                if (feedBackup != null) restoreFeed()
                searchOpen = true
            }
            userFor != null -> userFor = null
            mineOpen -> {
                mineOpen = false
                if (minePlaying) {
                    minePlaying = false
                    restoreFeed()
                }
            }
            // 正在播「我的」里的视频：返回先回「我的」页
            minePlaying -> {
                minePlaying = false
                fromSpace = false
                spaceSec = ""
                if (feedBackup != null) restoreFeed()
                mineOpen = true
            }
            // 从作者空间点进来、且不是搜索/我的这两条来源的（例如推荐流里点作者）：
            //   返回到「进空间之前那一屏」
            fromSpace -> {
                fromSpace = false
                spaceSec = ""
                if (feedBackup != null) restoreFeed() else refreshKey++
            }
            else -> {
                // 退出抖新回上一级：先把正在播的视频停掉并释放，不留后台声音
                runCatching { Dy2Players.pauseAll() }
                onExit()
            }
        }
    }

    // ── 全屏的系统栏 + 横竖屏：只在顶层按 fullscreenPost 统一驱动 ──────────
    // ★ 不能放到每个 Dy2Page 里：Pager 会预加载相邻几页，它们的 fullscreen=false
    //   effect 一重组就会把屏幕转回竖屏、把状态栏 show 回来，直接把全屏冲掉。
    val fsAct = ctx as? android.app.Activity
    DisposableEffect(fullscreenPost != null, fsBars) {
        val inFs = fullscreenPost != null
        val window = fsAct?.window
        val controller = window?.let { androidx.core.view.WindowCompat.getInsetsController(it, it.decorView) }
        fsAct?.requestedOrientation = if (inFs) {
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        }
        if (controller != null) {
            controller.systemBarsBehavior =
                androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            runCatching {
                @Suppress("DEPRECATION")
                window.statusBarColor = 0xFF000000.toInt()
                @Suppress("DEPRECATION")
                window.navigationBarColor = 0xFF000000.toInt()
            }
            controller.isAppearanceLightStatusBars = false
            controller.isAppearanceLightNavigationBars = false
            // 全屏里：控制条唤出(fsBars)才显示状态栏，否则干净画面；非全屏恒显示
            if (inFs && !fsBars) {
                controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            if (!inFs) {
                controller?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                fsAct?.requestedOrientation =
                    android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            }
        }
    }

    // 播放器：★ 25.63 改成「一页一只」，不再全屏共用一只。
    // 共用一只的问题是：滑动时这一页还没拿到画面，只能铺封面兜着，
    // 于是必然出现「一帧封面」+「黑一下」。现在下一条自己带着 player 提前起播，
    // 滑进来的时候它已经在放了，全程没有黑面，也没有换片的一顿。
    // 估速用：带宽计仍然共用一个，三条视频算的是同一张网。
    val bwm = remember { androidx.media3.exoplayer.upstream.DefaultBandwidthMeter.Builder(ctx).build() }

    // ── 首屏：缓存先顶上（按刷过的顺序轮换），新的一批在后台接着要 ─────────
    // ★ 以前这里「首屏不铺缓存」，一进分区就是黑屏转圈，等三个 600KB 的包回来
    //   才出第一条 —— 用户看到的就是「卡很久一直转圈」。
    //   现在缓存立刻铺出来，能刷了；网络那一批回来直接接在后面。
    //   因为缓存是按「刷过的顺序」轮换挑的，第一屏也不至于每次都是那几条。
    LaunchedEffect(refreshKey) {
        // ★ 25.63.14：进分区只把「上次没刷到过」的缓存条摆出来（秒开）。
        //   以前整屏缓存原样铺 —— 用户一进来看到的就是上一场同样的视频，
        //   这就是「每次进抖音分区都是重复的」的直接来源。
        //   缓存里全是看过的就什么都不铺，等下面那批新推荐回来。
        note = ""
        if (posts.isEmpty()) {
            val seenNow = seenIds.toHashSet()
            val cached = runCatching { DyCache.posts(CACHE_KEY) }.getOrNull()
                .orEmpty()
                .filter { it.id !in seenNow }
            if (cached.isNotEmpty()) {
                // ★ 25.63.78：缓存里可能还躺着被「不感兴趣」挡掉的条目
                posts = Dy2Dislike.apply(ctx, cached)
                DebugLog.log("DY2", "进分区铺未看过的缓存 ${cached.size} 条")
            }
        }
        // 拉新期间用 loading 挡住底部补货循环并发抢网络；界面有 posts 就不会转圈
        loading = true
        val seenBefore = seenIds.toHashSet()
        val gathered = ArrayList<DouyinApi.Post>()
        val gatheredIds = HashSet<String>()
        // ★ 游标接着上次的用：一直从 0 要，服务端给的就是热门池头那几页 —— 永远撞同一批
        var c = runCatching { Dy2Prefs.feedCursor(ctx) }.getOrDefault(0L)
        var ri = refreshIndex
        var rounds = 0
        var unseenN = 0
        // ★ 25.63.21：整段取流给硬预算 —— 以前请求一慢就是四轮连等、界面一直转圈，
        //   到点就收手，把「超时」明确写出来，让用户点重试，绝不再无限等
        val deadline = System.currentTimeMillis() + 16_000
        // ★ 凑「没看过」的凑够 10 条（或 4 轮）才停：只取一页的话，
        //   十有八九全是看过的，退而求其次就又是一样的开屏
        while (rounds < 4 && unseenN < 10 && System.currentTimeMillis() < deadline) {
            val f = raceFeed(c, 12, ri)
            if (f == null || f.list.isEmpty()) {
                ri = (ri + 1) % 3
                break
            }
            f.list.forEach { p ->
                if (p.id.isNotBlank() && gatheredIds.add(p.id)) {
                    gathered.add(p)
                    if (p.id !in seenBefore && p.id !in shownIds) unseenN++
                }
            }
            c = maxOf(f.cursor, c + 12L)
            ri = (ri + 1) % 3
            rounds++
        }
        val unseen = gathered.filter { it.id !in seenBefore && it.id !in shownIds }
        // ★ 一条没看过的都拿不到才退回整批（断网/被风控时的兜底），平时绝不给看过的
        val chosen = if (unseen.isNotEmpty()) unseen else gathered
        refreshIndex = ri
        Dy2Prefs.setRefreshIndex(ctx, ri)
        if (chosen.isNotEmpty()) {
            val fresh = chosen.take(18)
            // ★ 25.63.46：**用户已经在看的时候，绝不能再换掉整个列表**。
            //   以前这里无条件 `posts = fresh` + `scrollToPage(0)`：
            //   进分区先铺缓存（秒开），用户已经开始刷；8 秒后这段 16 秒预算的取流一回来，
            //   直接把列表换成一整批新的、还把页码踢回 0 —— 表现就是
            //   「这条才看两秒，画面自己跳到下一条」。现在分两种情况：
            //   · 已经有片在看 → 新的一批只往后面接，页码一动不动
            //   · 列表还是空的（冷启动）→ 才铺满 + 回第一页
            val watching = posts.isNotEmpty() && posts.getOrNull(pager.settledPage) != null
            if (watching) {
                val old = posts.map { it.id }.toHashSet()
                val add = Dy2Dislike.apply(ctx, fresh.filter { it.id !in old })
                if (add.isNotEmpty()) {
                    posts = posts + add
                    add.forEach {
                        shownIds.add(it.id)
                        stash[it.id] = it
                    }
                }
                if (c == cursor) { /* 游标没推进就不动 */ } else {
                    cursor = c
                    Dy2Prefs.setFeedCursor(ctx, cursor)
                }
                runCatching { DyCache.putPosts(CACHE_KEY, posts.take(40)) }
                DebugLog.log("DY2", "进分区追加新推荐 ${add.size} 条（保持当前页 ${pager.settledPage}）")
            } else {
                val fresh2 = Dy2Dislike.apply(ctx, fresh)
                posts = fresh2
                fresh2.forEach {
                    shownIds.add(it.id)
                    stash[it.id] = it
                }
                cursor = c
                Dy2Prefs.setFeedCursor(ctx, cursor)
                runCatching { pager.scrollToPage(0) }
                note = ""
                DyCache.putPosts(CACHE_KEY, fresh.distinctBy { it.id })
                DebugLog.log("DY2", "进分区新推荐 ${fresh.size} 条 cursor=$c ri=$ri rounds=$rounds")
            }
        } else if (posts.isEmpty()) {
            note = when {
                !Dy2Api.loggedIn() -> "还没登录抖音"
                System.currentTimeMillis() >= deadline -> "取推荐流超时了，点「重新取一次」"
                else -> Dy2Api.lastNote.take(70).ifBlank { "没取到推荐视频，点重试" }
            }
            DebugLog.log("DY2", "首屏没取到：$note last=${Dy2Api.lastNote.take(80)}")
        }
        // ★ 25.63.70：不再无条件 `fromSpace = false`。
        //   首屏那段 16 秒预算的取流还没收尾时，用户完全可能已经从搜索结果点进了视频、
        //   又点作者进了空间；这一清就把「来源」标记抹掉了 —— 之后按返回直接退出分区
        //   或回推荐流，表现就是「点进空间里的视频，然后又退出来了」。
        loading = false
    }

    // ── 补货：官方是「一直往下滑就永远有」，所以这里不做「到底了」的判断 ──
    // ★ 25.63.8 修的就是这个死结：以前只要接口回一次 has_more=0，或者这一批和
    //   手里的一模一样（去重后 0 条），hasMore 就置假、补货条件再也不会重新触发，
    //   于是刷七八条之后手指就滑不动了 —— 只能退出去重进。
    //   现在改成常驻的补货轮询：滑到倒数第四条就补一段（推荐流靠 refresh_index
    //   一段一段换），连换几段都撞车，就从这一场拿过的片子里按「最久没看」补上，
    //   永远不断流。被反复喂同一条时退避 1 秒再试，不拿网络当耗材。
    LaunchedEffect(Unit) {
        var miss = 0
        var lastPg = -1
        while (true) {
            delay(if (miss > 0) 1_000 else 200)
            if (loading || posts.isEmpty()) continue
            val pg = pager.settledPage
            if (pg != lastPg) {
                lastPg = pg
                miss = 0
            }
            if (posts.size - pg > 3) continue
            // ★ 25.63.11：正在播来源页列表（搜索/我的）时不要推进补货的 miss 计数，
            //   否则回到推荐流后 miss 已经超过 5，补货会永久停摆，滑到底不再出新片。
            if (fromSpace && !hasMore) continue
            loading = true
            var added = 0
            if (fromSpace) {
                if (hasMore) {
                    val f = runCatching { Dy2Api.userPosts(spaceSec, cursor) }.getOrNull()
                    if (f == null) {
                        hasMore = false
                    } else {
                        val old = posts.map { it.id }.toSet()
                        val add = Dy2Dislike.apply(ctx, f.list.distinctBy { it.id }.filter { it.id !in old })
                        if (add.isNotEmpty()) {
                            posts = posts + add
                            added = add.size
                            add.forEach { stash[it.id] = it }
                        }
                        if (f.list.isEmpty()) hasMore = false
                        cursor = f.cursor
                        if (!f.hasMore) hasMore = false
                    }
                }
            } else if (miss < 5) {
                var round = 0
                var c2 = cursor
                var ri2 = refreshIndex
                var blank2 = 0
                // ★ 一次补货最多试 8 个「批次」；整批都看过就继续推进游标往下掏
                //   （网页接口吃 cursor），掏几页还没有再归零换 refresh_index 档位。
                while (round < 8 && added == 0) {
                    val f = runCatching { Dy2Api.feed(c2, count = 20, refreshIndex = ri2) }.getOrNull()
                    val src = if (f != null && f.list.isNotEmpty()) f else
                        runCatching { Dy2Api.feedCore(c2, 20, ri2) }.getOrNull()
                    if (src == null || src.list.isEmpty()) {
                        blank2++
                        ri2 = (ri2 + 1) % 3
                        c2 = 0L
                        if (blank2 >= 4) break
                        round++
                        continue
                    }
                    val old = posts.map { it.id }.toSet()
                    // 严格排除上次看过（seenIds）：既不在本场列表、也不在历史记录里，才是真新片
                    val add = Dy2Dislike.apply(
                        ctx,
                        src.list.distinctBy { it.id }.filter {
                            it.id !in old && it.id !in shownIds && it.id !in seenIds
                        },
                    )
                    if (add.isNotEmpty()) {
                        posts = posts + add
                        added = add.size
                        add.forEach { stash[it.id] = it }
                        add.forEach { shownIds.add(it.id) }
                        c2 = maxOf(src.cursor, c2 + 20L)
                        ri2 = (ri2 + 1) % 3
                        blank2 = 0
                    } else {
                        ri2 = (ri2 + 1) % 3
                        blank2++
                        if (blank2 <= 5) {
                            c2 = maxOf(src.cursor, c2 + 20L)
                        } else {
                            c2 = 0L
                            if (blank2 >= 7) break
                        }
                    }
                    round++
                }
                refreshIndex = ri2
                Dy2Prefs.setRefreshIndex(ctx, ri2)
                cursor = c2
                Dy2Prefs.setFeedCursor(ctx, cursor)
                if (added == 0) {
                    // 连换 5 批都撞车，才用这一场见过的片子补，手指不能停在最后一条。
                    // ★ 按「最久没刷到」取：linked 表里最靠前的就是最早入库的，优先复用它们，
                    //   最近刚看过的（表尾）尽量不碰，重复感压到最低。
                    val inList = posts.map { it.id }.toSet()
                    var rescue = Dy2Dislike.apply(ctx, stash.values.filter { it.id !in inList }).take(6)
                    if (rescue.isEmpty()) {
                        val tail = posts.takeLast(12).map { it.id }.toSet()
                        rescue = Dy2Dislike.apply(ctx, stash.values.filter { it.id !in tail }).take(6)
                    }
                    if (rescue.isNotEmpty()) {
                        posts = posts + rescue
                        added = rescue.size
                    }
                }
            }
            if (added == 0) miss++ else miss = 0
            if (added > 0) DyCache.putPosts(CACHE_KEY, posts.take(40))
            DebugLog.log("DY2", "补货 +$added 总=${posts.size} 页=$pg miss=$miss cursor=$cursor")
            loading = false
        }
    }

    // ── 当前页 ────────────────────────────────────────────────────────────
    // 换片现在由每条 page 自己的 player 负责（见 Dy2Page），这里只留「停在哪一页」。
    val settled = pager.settledPage

    // ★ 25.63.11：只有真正刷到用户眼前的那条才记「已看」，
    //   别在拿到整批时就把没展示的也一起标掉（下次会被过滤，越刷越只能回退旧池）。
    LaunchedEffect(settled, posts) {
        val p = posts.getOrNull(settled) ?: return@LaunchedEffect
        rememberSeen(listOf(p.id))
        // 当前这条（以及下一条预加载）的作者，关注状态先从接口核对一次，
        // 不再拿推荐流里缺失/陈旧的 follow_status 当真
        resolveFollow(p.secUid)
        posts.getOrNull(settled + 1)?.let { resolveFollow(it.secUid) }
    }

    LaunchedEffect(note) {
        if (note.isBlank()) return@LaunchedEffect
        delay(2_000)
        if (note.isNotBlank()) note = ""
    }

    // ★ 打开搜索 / 我的 / 用户主页 / 登录 / 更多 / 日志这些页面时，正在播的视频暂停；
    //   评论区保持视频继续播（官方也是边看边评）。
    val feedObscured = searchOpen || mineOpen || userFor != null || loginOpen || moreOpen || logOpen || trafficOpen || liveOpen || jxOpen

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        // 评论一开，视频往上让出空间继续播；评论区占下面一半多点（约 52%），
        // 上面露出的视频比原来多，边看边评更舒服。
        val commentH = maxHeight * 0.52f
        SideEffect { screenH = maxHeight }

        if (posts.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                RotatingLoader(size = 22.dp, color = Color.White)
                Spacer(Modifier.height(14.dp))
                BasicText(
                    "正在取推荐流…",
                    style = AppText.normal(14f, FontWeight.Normal).copy(color = Color(0xFFE0E0E0)),
                )
                if (note.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    BasicText(
                        note,
                        style = AppText.normal(12f, FontWeight.Normal).copy(color = Color(0xFF9E9E9E)),
                    )
                }
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassBtn("重新取一次") { refreshKey++ }
                    if (!Dy2Api.loggedIn()) GlassBtn("登录抖音") { loginOpen = true }
                }
            }
        } else {
            // ★ 25.62：画面不再挂在 Pager 外面。以前靠「算位移」把画面推到手指位置，
            // 只要符号或取值时机差一点，整条视频就和页面错位（这就是反复没修好的原因）。
            // 现在视频在每个 page 里，跟着这一页一起被拖走，指到哪它到哪，不存在算错。

            VerticalPager(
                state = pager,
                // ★ 打开评论时把视频区收缩到上半屏：视频整体往上让，
                //   人物主体正好落在露出的上半截，边看边评；关掉评论恢复满屏。
                //   用 height 而不是 padding：每页的视频相对这个高度 ZOOM 铺满，
                //   画面始终"顶到上边"，不会出现视频沉在下半被评论盖住的情况。
                modifier = Modifier
                    .fillMaxWidth()
                    .height(
                        if (commentFor != null && screenH > 0.dp) screenH - commentH
                        else maxHeight
                    ),
                // ★ 前后各多养两屏：滑到的下两条在到之前就已经挂好 surface、解出首帧，
                //   滑动过程中不再临时建 SurfaceView / 开解码器（那一下就是「卡一顿」）
                beyondViewportPageCount = 2,
                // ★ 25.63.46：页码绑定到视频 id，而不是「第几个格」。
                //   列表被追加/重排时，正在看的那条不会因为下标换算变成别人。
                key = { posts.getOrNull(it)?.id ?: it },
            ) { page ->
                val post = posts.getOrNull(page) ?: return@VerticalPager
                Dy2Page(
                    post = post,
                    active = page == settled && !feedObscured,
                    // 下一条提前把 player 挂上、静音滚起来：滑进来时第一帧已经在放
                    // ★ 25.63.36：只预加载下一条（以前下两条一起，第二条大多没滑到就白下）
                    preload = !feedObscured && page == settled + 1,
                    // 上一屏 + 自己 + 下一条把 player 挂着（省流量：不再预取隔一条）
                    near = page >= settled - 1 && page <= settled + 1,
                    muted = muted,
                    speed = speed,
                    qualitySel = qualitySel,
                    bwm = bwm,
                    liked = liked[post.id] == true,
                    collected = collected[post.id] == true,
                    followed = followMap[post.secUid] ?: DyFollow.state(post.secUid) ?: post.followed,
                    videoMode = videoMode,
                    slot = page % 4,
                    danmaku = danmakuOn,
                    cleanScreen = cleanScreen,
                    commentOpen = commentFor != null,
                    navBottom = navBottom,
                    // 只有当前页、且没被其它浮层盖住时，全屏按钮才可见可用
                    fullscreen = fullscreenPost?.id == post.id,
                    onFullscreen = { fullscreenPost = post; fsBars = false },
                    onExitFullscreen = {
                        fullscreenPost = null; fsBars = false
                    },
                    onCtl = { fsBars = it },
                    onDeadSkip = {
                        val target = pager.currentPage + 1
                        if (target < posts.size) {
                            scope.launch { runCatching { pager.animateScrollToPage(target) } }
                        }
                    },
                    onLike = {
                        val want = liked[post.id] != true
                        liked[post.id] = want
                        scope.launch {
                            val ok = runCatching { Dy2Api.digg(post.id, want) }.getOrDefault(false)
                            if (!ok) {
                                liked[post.id] = !want
                                when {
                                    Dy2Api.authDead -> {
                                        note = "抖音登录已失效，请重新登录"
                                        requestDy2Login(true)
                                    }
                                    !Dy2Api.loggedIn() -> note = "点赞要登录抖音"
                                    else -> note = "点赞没同步（${Dy2Api.lastNote.take(46)}）"
                                }
                            } else {
                                note = if (want) "已点赞" else "已取消点赞"
                                // ★ 25.63.20：刚赞的这条立刻排到「我的 → 点赞」第一位；取消就摘掉
                                if (want) Dy2MinePins.pin(Dy2MineApi.Kind.LIKE, post)
                                else Dy2MinePins.unpin(Dy2MineApi.Kind.LIKE, post.id)
                            }
                        }
                    },
                    onCollect = {
                        val want = collected[post.id] != true
                        collected[post.id] = want
                        scope.launch {
                            val ok = runCatching { Dy2Api.collect(post.id, want) }.getOrDefault(false)
                            if (!ok) {
                                collected[post.id] = !want
                                if (Dy2Api.authDead) {
                                    note = "抖音登录已失效，请重新登录"
                                    requestDy2Login(true)
                                } else {
                                    note = "收藏没同步（${Dy2Api.lastNote.take(46)}）"
                                }
                            } else {
                                note = if (want) "已收藏" else "已取消收藏"
                                // ★ 25.63.20：刚收藏的这条立刻排到「我的 → 收藏」第一位；取消就摘掉
                                if (want) Dy2MinePins.pin(Dy2MineApi.Kind.COLLECT, post)
                                else Dy2MinePins.unpin(Dy2MineApi.Kind.COLLECT, post.id)
                            }
                        }
                    },
                    onFollow = {
                        val was = followMap[post.secUid] ?: DyFollow.state(post.secUid) ?: post.followed ?: false
                        val want = !was
                        followMap[post.secUid] = want
                        scope.launch {
                            val ok = runCatching { Dy2Api.follow(post.secUid, want) }.getOrDefault(false)
                            if (ok) {
                                DyFollow.remember(post.secUid, want)
                                note = if (want) "已关注 ${post.author}" else "已取消关注"
                            } else {
                                followMap[post.secUid] = !want
                                note = if (!Dy2Api.loggedIn()) "关注要登录抖音" else "关注没成功，抖音没响应"
                            }
                        }
                    },
                    onComment = { commentFor = post },
                    onShare = {
                        runCatching {
                            val i = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(
                                    Intent.EXTRA_TEXT,
                                    "${post.title}\nhttps://www.douyin.com/video/${post.id}",
                                )
                            }
                            ctx.startActivity(Intent.createChooser(i, "分享到"))
                        }
                    },
                    onUser = { userFor = post },
                    onMine = { mineOpen = true },
                    onLive = { liveOpen = true },
                    onSearch = {
                        searchSeed = ""
                        searchOpen = true
                    },
                    // ★ 25.63.40：点文案里的 #话题 → 带着这个词直接搜
                    onTag = { tag ->
                        searchSeed = tag
                        searchOpen = true
                    },
                    onMore = {
                        runCatching {
                            val qs = DouyinApi.qualitiesFor(post).joinToString(",") { it.first }
                            DebugLog.log("DY2", "更多面板 ${post.id} 清晰度档=$qs 默认=${qualitySel.ifBlank { "自动" }}")
                        }
                        moreOpen = true
                    },
                )
            }
        }

        // 顶部只留一层很薄的压暗，给状态栏图标托底；标题/箭头/刷新都去掉了。清屏/全屏/评论区打开时全隐藏。
        if (!cleanScreen && fullscreenPost == null && commentFor == null) Box(
            Modifier
                .fillMaxWidth()
                .height(topInset + 64.dp)
                .background(
                    Brush.verticalGradient(
                        0f to Color(0x8C000000),
                        0.55f to Color(0x26000000),
                        1f to Color.Transparent,
                    ),
                ),
        )
        // 没登录才留一颗小药丸，登录了这块什么都不放
        if (!cleanScreen && fullscreenPost == null && commentFor == null &&
            (!Dy2Api.loggedIn() || Dy2Api.authDead)
        ) {
            BasicText(
                if (Dy2Api.authDead) "重新登录" else "登录",
                style = AppText.normal(12f).copy(color = Color.White),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = topInset + 10.dp, end = 64.dp)
                    .clip(RoundedCornerShape(50))
                    .background(AppColors.accent)
                    .clickable { requestDy2Login(Dy2Api.authDead) }
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
        // 轻提示：两秒自己消失的一小块，别挡画面。清屏/全屏时隐藏。
        if (!cleanScreen && fullscreenPost == null && commentFor == null && note.isNotBlank() && posts.isNotEmpty()) {
            // ★ 25.63.20：换成彩色提示条 —— 成了是红橙渐变带对勾，没成是琥珀带感叹号
            Dy2TipPill(
                text = note,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 40.dp)
                    .padding(bottom = navBottom + 84.dp),
            )
        }
    }

    if (loginOpen) {
        Dy2Login(onClose = {
            loginOpen = false
            runCatching { com.lihuan.bili.data.DouyinSign.persistCookies() }
            // ★ 25.63.21：不要再 reload 取数页！登录后一 reload，这只隐藏页会变成
            //   「登录态完整 PC 首页」，页面自己不停整页重载，把 JS 线程占死 →
            //   签名 XHR 全部超时，进分区就永远停在「正在取推荐流…」。
            //   cookie 本来就在共享的 CookieManager 里，XHR 带 credentials 自动带上新登录态，
            //   页面留在原来的轻量壳子上就行。
            DebugLog.log("DY2", "登录完成 loggedIn=${Dy2Api.loggedIn()}，重建取数页")
            // ★ 25.63.22：登录后必须重建取数页。旧页是登录前加载的，里面 bdms 签名 SDK
            //   缓存的是游客身份；Cookie 换了签名环境没换 → Argus 回 403 Sign Invalid。
            //   重建而不是 reload：reload 会让它留在登录态 PC 首页不停自刷（25.63.20 卡死的原因）。
            runCatching { Dy2Api.reset() }
            // ★ 25.63.24：发评论的那只隐藏页也是登录前加载的，签名环境还是游客身份；
            //   和取数页一样整只重建，评论/回复才不会被 Argus 拦。
            runCatching { com.lihuan.bili.data.DouyinSign.resetPub() }
            pageGen++
            refreshIndex++
            refreshKey++
            if (Dy2Api.loggedIn()) {
                scope.launch {
                    val me = runCatching { Dy2Api.me(force = true) }.getOrNull()
                    if (me?.name?.isNotBlank() == true) Dy2Api.clearAuthDead()
                }
            }
        })
    }

    if (Dy2Api.authDead && !loginOpen && !authPromptSnoozed) {
        Dialog(
            onDismissRequest = { authPromptSnoozed = true },
            properties = DialogProperties(
                dismissOnBackPress = true,
                dismissOnClickOutside = false,
                usePlatformDefaultWidth = false,
            ),
        ) {
            Column(
                Modifier
                    .padding(horizontal = 34.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xFF202024))
                    .padding(22.dp),
            ) {
                BasicText(
                    "抖音登录已失效",
                    style = AppText.title(17f).copy(color = Color.White),
                )
                Spacer(Modifier.height(8.dp))
                BasicText(
                    (Dy2Api.authDeadMsg.ifBlank { "服务端要求重新登录" }) +
                        "。点赞、评论和“我的”数据会暂停使用，请重新登录。",
                    style = AppText.normal(12.5f, FontWeight.Normal).copy(color = Color(0xFFB8B8C0)),
                )
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Spacer(Modifier.weight(1f))
                    BasicText(
                        "稍后",
                        style = AppText.normal(13.5f).copy(color = Color(0xFFC7C7D0)),
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .clickable { authPromptSnoozed = true }
                            .padding(horizontal = 16.dp, vertical = 9.dp),
                    )
                    BasicText(
                        "重新登录",
                        style = AppText.normal(13.5f, FontWeight.Medium).copy(color = Color.White),
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(AppColors.accent)
                            .clickable { requestDy2Login(true) }
                            .padding(horizontal = 18.dp, vertical = 9.dp),
                    )
                }
            }
        }
    }

    commentFor?.let { p ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Dy2CommentSheet(
                post = p,
                height = (if (screenH > 0.dp) screenH else 640.dp) * 0.52f,
                onClose = {
                    commentFor = null
                    scope.launch { runCatching { DouyinApi.mutePageVideos(Dy2Api.web ?: return@launch) } }
                },
            )
        }
    }

    if (moreOpen) {
        val cur = posts.getOrNull(pager.settledPage)
        Dy2MorePanel(
            post = cur,
            speed = speed,
            quality = qualitySel,
            mode = videoMode,
            muted = muted,
            danmaku = danmakuOn,
            clean = cleanScreen,
            onSpeed = { speed = it; Dy2Prefs.setSpeed(ctx, it) },
            // 换清晰度：这一页的 player 自己会按新档位重挂源、保留进度
            onQuality = { label -> qualitySel = label; Dy2Prefs.setQuality(ctx, label) },
            onMode = { videoMode = it; Dy2Prefs.setVideoMode(ctx, it) },
            onMute = { muted = !muted; Dy2Prefs.setMuted(ctx, muted) },
            onDanmaku = {
                danmakuOn = !danmakuOn
                Dy2Prefs.setDanmaku(ctx, danmakuOn)
            },
            onClean = { cleanScreen = !cleanScreen; Dy2Prefs.setClean(ctx, cleanScreen) },
            // ★ 25.63.99：直播入口从右侧按钮列挪进「更多」；同处新增「精选」
            onOpenLive = {
                moreOpen = false
                liveOpen = true
            },
            onOpenJingxuan = {
                moreOpen = false
                jxOpen = true
            },
            onShowLog = {
                moreOpen = false
                logOpen = true
            },
            onShowTraffic = {
                moreOpen = false
                trafficOpen = true
            },
            onPickDir = { runCatching { dirPicker.launch(null) } },
            onDownload = {
                val p = cur
                if (p == null) {
                    note = "这条没地址，换一条再试"
                } else if (Dy2Dl.dirName(ctx).isBlank()) {
                    note = "先挑个保存文件夹"
                } else {
                    val u = pickUrl(p, qualitySel)
                    Dy2Dl.start(ctx, u, p.title.ifBlank { p.id })
                    moreOpen = false
                }
            },
            onClose = { moreOpen = false },
            // ★ 25.63.79：不感兴趣 —— 记本机黑名单，把「这一条 + 它后面同类的」当场摘掉，
            //   当前下标删完还是原点位，正好落在下一条上；前面的看过的留着不动，
            //   免得列表整体往前塌一格、下标跟画面错开。
            onDislike = {
                val p = cur
                if (p == null) {
                    note = "这条没内容，换一条再试"
                    moreOpen = false
                } else {
                    Dy2Dislike.add(ctx, p)
                    val idx = posts.indexOfFirst { it.id == p.id }.coerceAtLeast(0)
                    // 一次读黑名单，别在循环里反复读 SP
                    val pass = Dy2Dislike.apply(ctx, posts).map { it.id }.toSet()
                    val keep = posts.filterIndexed { i, it ->
                        i < idx || it.id in pass
                    }
                    moreOpen = false
                    if (keep.isEmpty()) {
                        posts = emptyList()
                        refreshKey++
                    } else {
                        val target = idx.coerceIn(0, keep.size - 1)
                        posts = keep
                        // ★ 25.63.80：不感兴趣之后画面必须跟着一起走，而且不能黑屏。
                        //   25.63.79 只把槽位里的片子 clear 掉、等页面层自己重挂源 ——
                        //   换页那一下 Composable 重建/near 判定都可能还没到位，没人挂源就是黑屏。
                        //   现在当场把下一条指着这个槽位挂好、起播；页面层稍后看到
                        //   mediaId 已经就是自己这条，就不会再重挂（也不会丢掉刚缓好的段）。
                        val next = keep.getOrNull(target)
                        if (next != null) {
                            runCatching {
                                val pl = Dy2Players.get(ctx, target % 4, bwm)
                                val u = if (qualitySel.isBlank()) {
                                    pickAuto(next, bwm.bitrateEstimate)
                                } else pickUrl(next, qualitySel)
                                if (u.isNotBlank()) {
                                    pl.setMediaItem(
                                        MediaItem.Builder().setUri(u).setMediaId(next.id).build(),
                                    )
                                    pl.prepare()
                                    pl.seekTo(0)
                                    pl.volume = if (muted) 0f else 1f
                                    pl.play()
                                    // 落页那一下页面层还在切换 active，可能顺手把我 pause 一下；
                                    // 等它稳下来再补一次 play，免得停成黑屏
                                    scope.launch {
                                        delay(700)
                                        runCatching {
                                            if (pl.currentMediaItem?.mediaId == next.id) pl.play()
                                        }
                                    }
                                }
                            }
                        }
                        jumpPage(target)
                    }
                    note = "已减少「${p.author.ifBlank { "这类" }}」的内容"
                }
            },
            onClearDislike = {
                Dy2Dislike.clear(ctx)
                note = "已恢复默认推荐"
            },
        )
    }

    if (mineOpen) {
        Dy2Mine(
            onClose = {
                mineOpen = false
                if (minePlaying) {
                    minePlaying = false
                    restoreFeed()
                }
            },
            onPlay = { list, index ->
                if (list.isNotEmpty()) {
                    rememberFeedBeforeSource()
                    mineOpen = false
                    minePlaying = true
                    posts = list
                    cursor = 0
                    hasMore = false
                    spaceSec = ""
                    fromSpace = true
                    note = ""
                    jumpPage(index)
                } else {
                    mineOpen = false
                }
            },
            onLogin = { requestDy2Login(true) },
        )
    }

    if (searchOpen) {
        Dy2SearchPage(
            seedQuery = searchSeed,
            onClose = {
                searchOpen = false
                searchSeed = ""
                if (searchPlaying) {
                    searchPlaying = false
                    restoreFeed()
                }
            },
            onLogin = {
                searchOpen = false
                if (searchPlaying) {
                    searchPlaying = false
                    restoreFeed()
                }
                loginOpen = true
            },
            onPlay = { list, index ->
                if (list.isNotEmpty()) {
                    rememberFeedBeforeSource()
                    searchOpen = false
                    searchPlaying = true
                    posts = list
                    cursor = 0
                    hasMore = false
                    spaceSec = ""
                    fromSpace = true
                    note = ""
                    jumpPage(index)
                } else {
                    searchOpen = false
                }
            },
            // ★ 25.63.19：搜索页用户卡点头像/昵称 → 直接进他的个人空间（搜索页留在下面，返回还在这）
            onOpenUser = { userFor = it },
        )
    }

    // ★ 25.63.89：直播分区整页浮层（压在推荐流上面，关掉就回到原来的视频）
    if (liveOpen) {
        Dy2LivePage(onClose = { liveOpen = false })
    }

    // ★ 25.63.99：精选分区整页浮层（从「更多」进）；点卡片直接进竖滑播放，返回还在精选
    if (jxOpen) {
        Dy2JingxuanPage(
            onClose = {
                jxOpen = false
                if (jxPlaying) {
                    jxPlaying = false
                    restoreFeed()
                }
            },
            onPick = { list, index ->
                if (list.isNotEmpty()) {
                    val idx = index.coerceIn(0, list.lastIndex)
                    rememberFeedBeforeSource()
                    jxOpen = false
                    jxPlaying = true
                    posts = list
                    cursor = 0
                    hasMore = false
                    spaceSec = ""
                    fromSpace = true
                    note = ""
                    jumpPage(idx)
                }
            },
        )
    }

    userFor?.let { p ->
        Dy2UserSheet(
            post = p,
            onClose = { userFor = null },
            onPick = { list, index ->
                userFor = null
                if (list.isNotEmpty()) {
                    // ★ 25.63.70：进空间点片之前先把「上一屏」存下来，
                    //   返回时才能回到原来的列表（搜索视频/推荐流），不是被重拉成别的流
                    rememberFeedBeforeSource()
                    // ★ 25.63.71：搜索页 / 我的页是压在播放页上的全屏浮层。
                    //   从搜索页点作者进空间、再点空间里的视频时，这两层如果还开着，
                    //   空间一关它们立刻重新盖回来 —— 用户看到的就是「点进去又退出来了」。
                    //   这里把它们转成「正在播这个来源的片」，返回时由 BackHandler 恢复。
                    if (searchOpen) { searchOpen = false; searchPlaying = true }
                    if (mineOpen) { mineOpen = false; minePlaying = true }
                    posts = list
                    cursor = 0
                    hasMore = true
                    spaceSec = p.secUid
                    fromSpace = true
                    note = ""
                    jumpPage(index)
                }
            },
        )
    }

    if (logOpen) Dy2LogPanel(onClose = { logOpen = false })
    if (trafficOpen) Dy2TrafficPanel(onClose = { trafficOpen = false })
}

@Composable
private fun RoundIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(Color(0x33000000))
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) { AppIcon(icon, Color.White, 21.dp) }
}

@Composable
private fun GlassBtn(text: String, onClick: () -> Unit) {
    BasicText(
        text,
        style = AppText.normal(13f).copy(color = Color.White),
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Color(0x33FFFFFF))
            .clickable { onClick() }
            .padding(horizontal = 18.dp, vertical = 9.dp),
    )
}

private fun fmtTime(ms: Long): String {
    if (ms <= 0) return "0:00"
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

/** 按档位名挑播放地址；没指定档位时优先 720p（用户要求最低 720p），再退 1080p、540p、第一条线路 */
private fun pickUrl(p: DouyinApi.Post, label: String): String {
    // ★ 25.63.24：缓存里/接口裁掉 bit_rate 的条目 qualities 可能为空，
    //   统一走 qualitiesFor 现拼档位，手动选的 1080p/720p 才真的切得动
    val qs = DouyinApi.qualitiesFor(p)
    if (label.isNotBlank()) {
        qs.firstOrNull { it.first == label }?.second?.let { if (it.isNotBlank()) return it }
    } else {
        // ★ 25.63.48：默认档从 540p 抬到 720p —— 540p 在竖屏手机上糊得明显，
        //   而省流量的钱该从「不加载网页杂项」里省，不该从画质里抠。
        for (want in listOf("720p", "1080p", "540p")) {
            qs.firstOrNull { it.first == want }?.second?.let { if (it.isNotBlank()) return it }
        }
    }
    qs.firstOrNull { it.first == "720p" }?.second?.let { if (it.isNotBlank()) return it }
    return p.playList.firstOrNull().orEmpty().ifBlank { p.play }
}

/** 档位名 → 大致码率（bit/s）。抖音各档的码率是稳定的，按分辨率估就够用 */
private fun brOf(label: String): Int {
    val px = label.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
    return when {
        px >= 2000 -> 7_000_000
        px >= 1080 -> 3_200_000
        px >= 720 -> 1_300_000
        px >= 540 -> 650_000
        px >= 480 -> 450_000
        px >= 360 -> 300_000
        else -> 500_000
    }
}

/**
 * 按实测网速挑档（「自动」就走这里）。
 *
 * ★ 25.63.48：**自动档下限抬到 720p**（25.63.44 那版压到 540p 是抠画质换流量）。
 *   用户明确要求「最低 720p 播放」，省流量该从「不许网页端拉杂项」里去省
 *   （25.63.48 的取数页拦截已收紧：主文档只放我们自己发起的导航、暖窗只放 JS）。
 *   所以这里只在 720p 及以上挑：网速够就给 720p，不够也不降到 540p。
 *   1080p 只有用户手动选才用，自动档不主动上。
 */
private fun pickAuto(p: DouyinApi.Post, estBps: Long): String {
    val qs = DouyinApi.qualitiesFor(p).filter { it.second.isNotBlank() }
    if (qs.isEmpty()) return p.playList.firstOrNull().orEmpty().ifBlank { p.play }
    val budget = if (estBps > 200_000) estBps * 0.8 else 500_000.0
    // 720p 起步：只在这档及以上里挑，低档只在整条视频没有 720p 才被迫用
    val usable = qs.filter { brOf(it.first) >= 1_200_000 }
        .ifEmpty { listOf(qs.maxByOrNull { brOf(it.first) }!!) }
        .sortedBy { brOf(it.first) }
    return (usable.firstOrNull { budget >= brOf(it.first) * 1.2 } ?: usable.first()).second
}

/** 发布时间：一天内给「x小时前」，一周内给「x天前」，再早就给日期 */
internal fun fmtDate(ms: Long): String {
    if (ms <= 0) return ""
    val d = System.currentTimeMillis() - ms
    return when {
        d < 60_000L -> "刚刚"
        d < 3_600_000L -> "${d / 60_000L}分钟前"
        d < 86_400_000L -> "${d / 3_600_000L}小时前"
        d < 7 * 86_400_000L -> "${d / 86_400_000L}天前"
        else -> java.text.SimpleDateFormat("yyyy.MM.dd", java.util.Locale.CHINA)
            .format(java.util.Date(ms))
    }
}

/** 一屏一条：这一页自己带一只 player，滑进来之前就已经起播了 */
@Composable
private fun Dy2Page(
    post: DouyinApi.Post,
    active: Boolean,
    preload: Boolean,
    /** 相邻屏（含自己）：这几屏才把 player 挂到 PlayerView 上，其它屏彻底黑着 */
    near: Boolean,
    muted: Boolean,
    speed: Float,
    qualitySel: String,
    bwm: BandwidthMeter,
    liked: Boolean,
    collected: Boolean,
    followed: Boolean?,
    videoMode: String,
    slot: Int,
    danmaku: Boolean,
    cleanScreen: Boolean,
    /** 评论区是否正打开着：打开时视频收缩到上半屏，中间不要再挂全屏按钮 */
    commentOpen: Boolean = false,
    navBottom: Dp,
    /** 这一页是否处于全屏播放（由顶层 fullscreenPost 决定） */
    fullscreen: Boolean,
    onFullscreen: () -> Unit,
    onExitFullscreen: () -> Unit,
    onCtl: (Boolean) -> Unit,
    onLike: () -> Unit,
    onComment: () -> Unit,
    onCollect: () -> Unit,
    onFollow: () -> Unit,
    onShare: () -> Unit,
    onUser: () -> Unit,
    onMine: () -> Unit,
    onSearch: () -> Unit,
    /** ★ 25.63.89：进直播分区 */
    onLive: () -> Unit = {},
    // ★ 25.63.40：文案里的 #话题 被点击（tag 不带 #）
    onTag: (String) -> Unit = {},
    onMore: () -> Unit,
    /** 所有线路都卡死 / 报错耗尽时，由外层自动切到下一条，不再让用户手动滑 */
    onDeadSkip: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var pausedHint by remember { mutableStateOf(false) }
    /** ★ 25.63.102：播放器真实在放才让弹幕走；暂停/缓冲/划走都停住 */
    var playing by remember(post.id) { mutableStateOf(false) }
    val heart = remember { Animatable(0f) }
    val heartAlpha = remember { Animatable(0f) }
    var dragging by remember(post.id) { mutableStateOf(false) }
    var seeking by remember(post.id) { mutableStateOf(false) }
    var seekFrac by remember(post.id) { mutableFloatStateOf(0f) }
    var dragAcc by remember(post.id) { mutableFloatStateOf(0f) }
    var dragFrac by remember(post.id) { mutableFloatStateOf(0f) }

    // ── 全屏播放 ────────────────────────────────────────────────────────────
    // 进全屏时自动隐藏状态栏和控制条（干净画面），点一下屏幕把它们唤出来，几秒后自动收起。
    // setCtl 同步把显隐告诉顶层，让状态栏跟着控制条一起显隐。
    var fsCtl by remember(post.id) { mutableStateOf(false) }
    fun setCtl(v: Boolean) { fsCtl = v; onCtl(v) }
    LaunchedEffect(fullscreen) { if (!fullscreen && fsCtl) setCtl(false) }
    // 控制条显示后 3.2 秒自动隐藏（和官方一致：给个干净画面）
    LaunchedEffect(fullscreen, fsCtl) {
        if (fullscreen && fsCtl) {
            delay(3_200)
            setCtl(false)
        }
    }
    // 系统栏显隐 + 横竖屏切换已在 Dy2Feed 顶层按 fullscreenPost 统一驱动（见上），
    // 这里不再各页各管一套，免得预加载页把全屏冲掉。

    // ★ 进度 / 时长只以 State 对象往下传，本页本体里一次都不读。
    //   以前 pos 每 250ms 变一次，整个页面（视频层、封面、手势层、所有文案）就跟着重组一次，
    //   滑动时等于每秒固定掉几次帧 —— 这是「还是有点卡」的主要来源。
    //   现在只有底部那条小进度条自己重组。
    val durS = remember(post.id) { mutableLongStateOf(0L) }
    val posS = remember(post.id) { mutableLongStateOf(0L) }
    var barW by remember { mutableIntStateOf(1) }

    // 长按 2 倍速：按住加速、松手回 1 倍
    var boosting by remember(post.id) { mutableStateOf(false) }
    // ★ 25.63.28：长按松手的那一刻，单击检测也会收到一次 onTap（detectTapGestures 没有
    //   onLongPress 时会把「按住很久再松手」也当单击）→ 倍速一松手视频就被暂停了。
    //   记一下倍速结束时刻，300ms 内的 onTap 忽略掉。
    val boostEndAt = remember { longArrayOf(0L) }
    LaunchedEffect(active) { if (!active) boosting = false }

    // ── 这一页的播放器：从池子里拿，不跟着页面销毁重建 ─────────────────
    // 官方那套顺滑的核心其实不是控件，是**解码器不重开**。
    // 以前每翻一页都 new 一只 ExoPlayer，解码器初始化几百毫秒，手指还在滑画面就顿一下。
    val pageCtx = androidx.compose.ui.platform.LocalContext.current
    val exo = remember(slot) { Dy2Players.get(pageCtx, slot, bwm) }
    /** 首帧出来了没有：没出来之前由封面压在上面，所以永远看不到黑面和残影 */
    var firstFrame by remember(post.id) { mutableStateOf(false) }
    /** 解码器报上来的真实画面尺寸。接口里的宽高经常是封面的、或者是裁过的，
     *  TextureView 又会把内容硬拉满整个 View —— 尺寸错一点就整体变形。 */
    var realW by remember(post.id) { mutableIntStateOf(0) }
    var realH by remember(post.id) { mutableIntStateOf(0) }
    // ★ 只有「横屏尺寸」（宽 > 高）的视频才显示全屏观看按钮，竖屏短视频不显示；
    //   接口带了宽高就以接口为准，没带就看解码器报上来的真实尺寸。
    // ★ 25.63.105：解码器报的真实尺寸优先（接口宽高有时是封面的方图，会把横屏片误判成竖屏）。
    val wideVideo = if (realW > 0 && realH > 0) realW > realH
        else (post.width > 0 && post.height > 0 && post.width > post.height)
    // 监听里要判断「我是不是当前页」，但不能让它随 active 重挂监听
    val activeNow by rememberUpdatedState(active)
    val skipDeadNow by rememberUpdatedState(onDeadSkip)
    // 同一页自救次数 / 是否已自动跳过：防止错误回调反复触发跳条
    val rescueCount = remember(post.id) { intArrayOf(0) }
    val deadSkipped = remember(post.id) { booleanArrayOf(false) }
    /** 播完自动下一条的闸：防止同一轮状态回调连开好几页（两秒后放开） */
    val endedSkip = remember(post.id) { booleanArrayOf(false) }

    /**
     * 这条地址 403 / 断流 / 卡死时的统一自救：顺着候选线路换下一条；
     * 线路耗尽或自救超过 4 次，就由外层自动切到下一个视频，不再停在黑屏等用户手滑。
     */
    fun rescueNext(reason: String) {
        if (exo.currentMediaItem?.mediaId != post.id) return
        val cands = buildList {
            addAll(post.playList)
            if (post.play.isNotBlank() && post.play !in this) add(post.play)
        }
        val curUri = exo.currentMediaItem?.localConfiguration?.uri?.toString()
        val idx = cands.indexOf(curUri)
        rescueCount[0] += 1
        val nextIdx = if (idx >= 0) idx + 1 else 0
        when {
            nextIdx < cands.size && rescueCount[0] <= 4 -> {
                DebugLog.log("DY2", "$reason，换下一条地址 ${nextIdx + 1}/${cands.size}")
                runCatching {
                    exo.setMediaItem(
                        MediaItem.Builder().setUri(cands[nextIdx]).setMediaId(post.id).build(),
                    )
                    exo.prepare()
                    exo.play()
                }
            }
            !deadSkipped[0] -> {
                deadSkipped[0] = true
                DebugLog.log("DY2", "$reason，线路耗尽，自动切下一条")
                skipDeadNow()
            }
        }
    }

    // ★ key 必须带 post.id：player 是池子复用的，不带的话换了下一条时监听还挂在旧状态上，
    //   首帧标志写进上一页的对象里 → 封面永远盖着不撤。
    DisposableEffect(exo, post.id) {
        val l = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                // 播放器是池子复用的：只认当前挂着的确实是这条，别把邻居的尺寸记到自己头上
                if (exo.currentMediaItem?.mediaId == post.id &&
                    videoSize.width > 0 && videoSize.height > 0
                ) {
                    realW = videoSize.width
                    realH = videoSize.height
                }
            }

            override fun onRenderedFirstFrame() {
                // ★ 只认「现在挂在播放器上的就是我这条」：
                //   player 是池子里共用的，隔壁页换源时回调也会打到这个监听上，
                //   不判断就会把别人的首帧记到自己头上，封面该撤的时候撤不掉。
                if (exo.currentMediaItem?.mediaId == post.id) {
                    firstFrame = true
                    renderedOnce.add(post.id)
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (mediaItem?.mediaId == post.id) firstFrame = false
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (exo.currentMediaItem?.mediaId == post.id) playing = isPlaying
            }

            // ★ 25.63.80：播完自动下一条。播放器不再单条循环（REPEAT_MODE_OFF），
            //   走到末尾只认「这条正在我这儿播、而且我就是当前页」，才往下翻一页，
            //   免得预加载页播到尾巴也把主界面顶走。
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState != Player.STATE_ENDED) return
                if (exo.currentMediaItem?.mediaId != post.id) return
                if (!activeNow) return
                if (endedSkip[0]) return
                endedSkip[0] = true
                runCatching { DebugLog.log("DY2", "播完自动下一条 ${post.id}") }
                skipDeadNow()
                // 两秒后放开：万一到底了翻不动，回来重播/重试还能再触发
                scope.launch {
                    delay(2_000)
                    endedSkip[0] = false
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (exo.currentMediaItem?.mediaId != post.id) return
                firstFrame = false
                rescueNext("播放失败(code=${error.errorCode})")
            }
        }
        exo.addListener(l)
        onDispose {
            exo.removeListener(l)
            // ★ 只解绑，不回收：这只 player 属于池子，下一页还要接着用。
            //   只有当前挂的确实是这条时才暂停，别把同槽位正在用的邻居/当前页按停。
            if (exo.currentMediaItem?.mediaId == post.id) runCatching { exo.pause() }
        }
    }
    // 挂源：只管「把这条片子挂到这只播放器上」。
    // ★ 关键修复：以前这里同时做 setMediaItem + play/pause，而下面还有一个
    //   LaunchedEffect(active) 也做 play/pause。两条协程抢同一只 player：
    //   预加载那条刚 play()，另一条立刻 pause()，结果缓冲根本没攒起来 ——
    //   滑进来就是「先闪一帧封面、再顿一下起播」。现在职责拆开：这里只挂源，
    //   播放/暂停统一交给下面唯一的一段，互不打架。
    //   key 里去掉 near：翻页时 near 会翻好几次，带它进来会把已挂好的源
    //   （以及缓冲）反复 setMediaItem 掉。出场时挂一次就够，池子复用会保住缓冲。
    // ★ 25.63.30：只有「当前页 + 上一页 + 下两页」（near）才允许碰池子里的播放器。
    //   以前 Pager 为了预取会在可视页前后多组合两页，快速上下滑时可视范围外第 4 页
    //   会和当前页撞上同一个槽位（page % 4），它一挂源就把当前正在播的播放器
    //   setMediaItem + seekTo(0) 抢走 —— 表现就是「播一会儿画面刷新、自动跳到下一条」。
    //   现在不在这几屏里的页只保留 Composable，一个字都不往播放器上写。
    LaunchedEffect(post.id, qualitySel, near) {
        if (!near) return@LaunchedEffect
        val u = if (qualitySel.isBlank()) pickAuto(post, bwm.bitrateEstimate) else pickUrl(post, qualitySel)
        if (u.isBlank()) return@LaunchedEffect
        val cur = exo.currentMediaItem?.localConfiguration?.uri?.toString()
        // 同一条 + 同一档位就什么都不用做：重挂一次 mediaItem 会把已经缓好的那段丢掉重下，
        // 快划时就是白白多一次起播（这也是「卡一下」的来源之一）。
        val same = exo.currentMediaItem?.mediaId == post.id && cur == u
        if (!same) {
            runCatching {
                exo.setMediaItem(MediaItem.Builder().setUri(u).setMediaId(post.id).build())
                exo.prepare()
                exo.seekTo(0)
            }
        }
    }
    // 播放/暂停只在这一处决定，避免多条协程互相打断导致预加载失效。
    LaunchedEffect(post.id, active, preload, near) {
        if (!near) {
            if (exo.currentMediaItem?.mediaId == post.id) runCatching { exo.pause() }
            return@LaunchedEffect
        }
        when {
            active -> runCatching { exo.play() }
            preload -> {
                // ★ 预加载：静音先滚起来，攒够缓冲并保持出帧；滑进来时画面已经在放，
                //   不再「先闪一帧封面再起播」。滚 1.4 秒后按停，避免多只解码器长期抢 CPU。
                runCatching { exo.play() }
                delay(1_400)
                if (!activeNow && exo.currentMediaItem?.mediaId == post.id) runCatching { exo.pause() }
            }
            else -> if (exo.currentMediaItem?.mediaId == post.id) runCatching { exo.pause() }
        }
    }
    // 播放卡死看门狗：有些 CDN 不是直接报错，而是连上后一直缓冲、位置不动（用户看到的
    // 就是「刷着刷着下一条卡住，再切一条才好」）。active 且我们本意要播（playWhenReady，
    // 用户/面板主动暂停时为 false，不会误判）时，连续约 6 秒位置不推进就主动换线，
    // 线路耗尽由 rescueNext 自动切下一条。
    LaunchedEffect(post.id, active) {
        if (!active) return@LaunchedEffect
        var lastPos = Long.MIN_VALUE
        var stuck = 0
        while (true) {
            delay(1_000)
            if (!activeNow || exo.currentMediaItem?.mediaId != post.id) {
                stuck = 0
                continue
            }
            val st = exo.playbackState
            val pos = runCatching { exo.currentPosition }.getOrDefault(0L)
            val frozen = exo.playWhenReady &&
                st != Player.STATE_ENDED &&
                (st == Player.STATE_BUFFERING || st == Player.STATE_READY) &&
                pos == lastPos
            if (frozen && lastPos != Long.MIN_VALUE) {
                stuck++
                if (stuck >= 6) {
                    stuck = 0
                    rescueNext("播放卡住(${if (st == Player.STATE_BUFFERING) "缓冲" else "无进度"})")
                }
            } else {
                stuck = 0
            }
            lastPos = pos
        }
    }

    // ★ key 带上 post.id：player 是池子里复用的，同一只换了下一条时这两个值可能没变，
    //   不带 post.id 就不会重跑，上一页的音量和倍速会带过来。
    LaunchedEffect(post.id, muted, active, near) {
        if (!near) return@LaunchedEffect
        runCatching { exo.volume = if (muted || !active) 0f else 1f }
    }
    LaunchedEffect(post.id, speed, boosting, near) {
        if (!near) return@LaunchedEffect
        runCatching { exo.setPlaybackSpeed(if (boosting) 2f else speed) }
    }

    // 后台播放跟随「设置 → 后台播放」：
    //   关 → 一退到桌面就按住这只 player，回来再接着放（以前是暂停了还照样出声）
    //   开 → 什么都不做，退桌面继续播
    val pageOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    var resumeOnReturn by remember(post.id) { mutableStateOf(false) }
    DisposableEffect(pageOwner, active) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> {
                    if (!Settings.backgroundPlay) {
                        resumeOnReturn = runCatching { exo.isPlaying }.getOrDefault(false)
                        runCatching { exo.pause() }
                    }
                }

                androidx.lifecycle.Lifecycle.Event.ON_START -> {
                    if (resumeOnReturn && active) {
                        resumeOnReturn = false
                        runCatching { exo.play() }
                    }
                }

                else -> {}
            }
        }
        pageOwner.lifecycle.addObserver(obs)
        onDispose { pageOwner.lifecycle.removeObserver(obs) }
    }

    // 弹幕：用评论区的话自己在画面上滚，不用另外那套（抖音也没给公开的弹幕接口）
    // ★ 这条以前是「每滑到一条就拉一页 100KB 评论」，日志里 5 秒拉 5 次、六十万字节，
    //   用户的「特别耗流量」有一大半是它。现在：默认关；开了也只拉 10 条；同一条缓存住。
    var dmTexts by remember(post.id) {
        mutableStateOf(dmCache[post.id] ?: emptyList())
    }
    // ★ 25.63.102：真正的抖音弹幕（带出现时间，跟播放进度走）。
    //   以前拿评论区十来条话循环滚，同一条隔几秒就再来一遍，而且动画不看播放器状态，
    //   暂停了还在飘。现在用网页播放器自己的 danmaku/list 接口（和旧抖音分区同一套），
    //   按 exo 当前进度排班：暂停/缓冲时进度不动，弹幕自然定格；也不存在死循环。
    var dmRows by remember(post.id) {
        mutableStateOf(DyDmStore.cached(post.id) ?: emptyList())
    }
    LaunchedEffect(post.id, active, danmaku) {
        if (!active || !danmaku) return@LaunchedEffect
        if (DyDmStore.known(post.id)) {
            dmRows = DyDmStore.cached(post.id) ?: emptyList()
            return@LaunchedEffect
        }
        if (dmRows.isNotEmpty()) return@LaunchedEffect
        // 等画面稳定一下再拉：快划过去的不浪费这一趟请求
        delay(900)
        if (!activeNow) return@LaunchedEffect
        val dur = post.durationMs.takeIf { it in 1_000L..3_600_000L }
            ?: runCatching { exo.duration }.getOrDefault(60_000L)
                .let { if (it in 1_000L..3_600_000L) it else 60_000L }
        val rows = runCatching { DyDmStore.load(Dy2Api.web, post.id, dur) }.getOrDefault(emptyList())
        if (activeNow) dmRows = rows
    }
    LaunchedEffect(post.id, active, danmaku) {
        if (!active || dmTexts.isNotEmpty()) return@LaunchedEffect
        // ★ 25.63.32：弹幕文案曾经每条视频 0.7 秒后就去拉一页评论（30~75KB），
        //   08:04 那份日志 3 分钟刷了 36 次评论列表 ≈ 1.7MB，是后台最大的流量来源。
        //   现在等视频停住 2.5 秒（快划的不会拉）、一次只取 10 条，够三轨循环用。
        // ★ 25.63.44：这一页顺手写进评论缓存 —— 以前从这里拿到的 6 条评论用完就扔，
        //   用户点「评论」时面板里还是空的，只能干等网络（实测 5 秒以上）。
        //   现在面板一开就先铺这页缓存，真正的第一页在后台接着刷。
        // ★ 25.63.46：提前到 0.6 秒就开拉。评论接口真正出数据要 2~3 秒（签名要塞进 JS 里算），
        //   等 2.5 秒再发，用户点开评论时第一页往往还没落盘 —— 这就是「还是等 5 秒」的原因。
        //   现在只要这条视频停住半秒就开始预热，看完标题再点评论，缓存里已经有第一页了。
        delay(600)
        if (!activeNow) return@LaunchedEffect
        val f = runCatching { Dy2Api.comments(post.id, 0, 12) }.getOrNull() ?: return@LaunchedEffect
        runCatching {
            DyCache.putComments(DyCache.kComments(post.id, 0), f.list, f.cursor.toInt(), f.hasMore)
        }
        if (!danmaku) return@LaunchedEffect
        // ★ 把 [微笑] / [狗头] 这类抖音表情占位符兑成真正的 emoji，弹幕里不再挂着方括号
        val t = f.list.map { emojify(it.text).replace("\n", " ").trim() }
            .filter { it.isNotBlank() }
            // ★ 25.63.31：评论区里刷屏的重复句（一模一样的好几句）直接去掉，弹幕不再重复飘
            .distinct()
        if (t.isNotEmpty()) {
            dmCache[post.id] = t
            dmTexts = t
        }
    }

    LaunchedEffect(active) { if (!active) pausedHint = false }

    LaunchedEffect(active, post.id) {
        if (!active) return@LaunchedEffect
        while (active) {
            runCatching {
                val d = exo.duration
                if (d > 0 && d != Long.MIN_VALUE) durS.longValue = d
                if (!dragging) posS.longValue = exo.currentPosition.coerceAtLeast(0L)
            }
            delay(250)
        }
    }

    // 竖片 / 横片：宽高比以解码器报的为准（接口里那个经常和真片不一样）
    val portrait = when {
        realW > 0 && realH > 0 -> realW < realH
        post.width > 0 && post.height > 0 -> post.width < post.height
        else -> true
    }
    // 画面怎么摆，交给 PlayerView 自己的 resizeMode 干（官方也是这么做的）。
    // ★ 25.63.69：竖片不再默认 ZOOM。手机屏（1440×3168 ≈ 0.45）比 9:16（0.5625）更瘦长，
    //   ZOOM 是按「高度」填满视图、左右被整块裁掉 —— 同一支视频在官方 App 里能看到完整的
    //   顶部大标题和底部字幕，在我们这里左右各被切掉一截、人也整体放大，就是这个原因。
    //   改成 FIT：按宽度铺满、整幅画面都在，上下只留很窄的黑（跟官方观感一致），
    //   也不再变形。想要铺满裁切的用户仍可在设置里选「填充」(fill)。
    val resizeMode = when {
        // ★ 打开评论区时上面只露视频：按完整画面显示（竖片居中、两边黑），不裁切
        commentOpen -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        videoMode == "fill" -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
    }
    // ★ 全屏时这一页的 PlayerView 让出播放器，交给全屏层那只 PlayerView 挂，
    //   避免两只 view 同时挂同一只 exo 争抢 surface（退出全屏黑屏）。
    //   退出全屏后 wantVideo 恢复，update 里会把 exo 重新挂回来。
    val wantVideo = (active || near) && !fullscreen

    Box(Modifier.fillMaxSize().background(Color.Black).clipToBounds()) {
        // 视频：这一页自己的 player + 自己的 PlayerView（SurfaceView）。
        // ★ 用 SurfaceView 而不是 TextureView：TextureView 每帧要多拷一遍纹理，
        //   满屏 1080P 下就是几毫秒的硬开销，滑动时掉帧主要来自这里；
        //   SurfaceView 由系统直接合成，才撑得住手指跟手。
        // ★ 永远挂着，不随 active/preload 增删：条件增删会让 Compose 反复销毁重建
        //   AndroidView，上一帧会残留在屏幕上（一屏好几条视频、来回闪就是这么来的）。
        // ★ 打开评论区时：视频按完整比例显示，并且贴住页面底边（评论区上沿），
        //   不再居中留出一大块黑边把视频和评论隔开。
        val displayModifier = if (commentOpen && !portrait) {
            val vw = if (realW > 0) realW else post.width
            val vh = if (realH > 0) realH else post.height
            if (vw > 0 && vh > 0 && vw > vh) {
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(vw.toFloat() / vh.toFloat())
                    .align(Alignment.BottomCenter)
            } else Modifier.fillMaxSize()
        } else Modifier.fillMaxSize()

        AndroidView(
            factory = { c ->
                PlayerView(c).apply {
                    useController = false
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    // ★ 25.63.71：这里改成不保留上一帧了。
                    //   以前设 true 是为了避免「换源先黑一下」，但同时带来一个更烦的问题：
                    //   新视频还在缓冲时，画面上是**上一条视频的某一帧** —— 用户看到的就是
                    //   「上个视频的画面跑进来了，像卡住了」。现在 reset 即清屏，
                    //   首帧出来之前由下面那张封面（改成一直垫到首帧）接住这一小段。
                    setKeepContentOnPlayerReset(false)
                    // ★ 关键一击：SurfaceView 在 Compose 里跟手势不同步 ——
                    //   视频层是一个独立的 surface 窗口，Compose 把它当「洞」抠出来再叠，
                    //   滑动时 View 已经移了、surface 那一层还停在上一帧的位置，
                    //   于是卡一下、还残着上一页的画面。media3 专门给了这个方法，把
                    //   surface 的位置和视图帧绑在同一个 SurfaceSyncGroup 里下发（Android 14+）。
                    runCatching { setEnableComposeSurfaceSyncWorkaround(true) }
                    setUseArtwork(false)
                    setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_ZOOM)
                    if (wantVideo) player = exo
                }
            },
            modifier = displayModifier,
            update = { v ->
                // ZOOM/FIT 在这里跟着真实比例走；换档时顺手重排一次，
                // 免得 surface 还按上一档的尺寸挂在中间（方块画面）
                if (v.resizeMode != resizeMode) {
                    v.resizeMode = resizeMode
                    v.requestLayout()
                }
                // 只有当前页 / 预加载页才挂 player，其它页彻底黑着，
                // 不会再把上一页的画面留在那儿
                val want = if (wantVideo) exo else null
                if (v.player !== want) v.player = want
                v.visibility = if (wantVideo) android.view.View.VISIBLE else android.view.View.INVISIBLE
            },
            onRelease = { v -> v.player = null },
        )

        // 封面只做「垫底」：首帧一出来就淡出，绝不允许封面盖在已解码画面上闪一下。
        // ★ 用 alpha 渐变而不是直接撤掉：直接撤会在首帧与封面之间露一帧黑/封面，
        //   这就是用户说的「滑动时出现一帧封面」。渐出 180ms，视觉上和画面连成一体。
        // ★ 25.63.71：首帧没出来之前，封面一直垫着（不再判断「这条播过没有」）。
        //   以前播过的条目不再铺封面，配合 keepContent=true，就会把上一条的最后一帧
        //   直接露出来 —— 「视频里出现上个视频的一帧」就是这么来的。
        val coverAlpha by animateFloatAsState(
            targetValue = if (post.cover.isNotBlank() && !firstFrame) 1f else 0f,
            animationSpec = tween(180),
            label = "dy2cover",
        )
        // ★ 25.63.39：封面只是首帧前的垫底图，移动网络（5G/流量）下一律不拉 —— 一张封面几百 KB，
        //   滑几条就上兆，全部落进「其他/未归类」。Wi‑Fi 下照旧显示，不影响体验
        if (com.lihuan.bili.data.Net.unmeteredNow() && coverAlpha > 0.001f && post.cover.isNotBlank()) {
            AsyncImage(
                // ★ 25.63.17：封面原图常常是 1280 宽的大 JPG，整张解码一页就是几十毫秒主线程，
                //   滑动时每页都来一次 → 「出现封面还很卡」。限定 720x1280 解码，省一半以上。
                model = coil.request.ImageRequest.Builder(LocalContext.current)
                    .data(post.cover)
                    .size(720, 1280)
                    .crossfade(false)
                    .build(),
                contentDescription = null,
                // ★ 25.63.80：封面一律按「铺满裁切」画，不再跟视频模式联动。
                //   以前 FIT 档用 ContentScale.Fit：封面是方图/宽图时会被整张缩进屏幕中间，
                //   四周露出底下的视频 —— 用户看到的就是「视频中间有个方块在播」。
                //   封面只垫首帧前那一小段，裁一点边完全无感。
                contentScale = ContentScale.Crop,
                modifier = displayModifier.alpha(coverAlpha),
            )
        }

        // 弹幕层：压在画面上，不接手势（点穿给下面那层）。清屏时一并隐藏。
        // ★ 25.63.102：真实弹幕严格按播放进度（exo.currentPosition）上屏 —— 暂停时进度不走，弹幕定格；
        //   接口没给弹幕时退回评论文案，每条只出现一次（按进度排到前 20 秒），不再循环重复。
        val fbRows = remember(dmTexts) {
            dmTexts.mapIndexed { i, t -> DyDm(t, at = 700L + i * 1_500L) }
        }
        val showRows = if (dmRows.isNotEmpty()) dmRows else fbRows
        if (!cleanScreen && !commentOpen && danmaku && active && showRows.isNotEmpty()) {
            DyDanmakuLayer(
                rows = showRows,
                posMs = { runCatching { exo.currentPosition }.getOrDefault(0L) },
                lanes = 4,
                topPad = 56.dp,
                modifier = Modifier.fillMaxSize(),
            )
        }

        // 手势层：★ 25.57 合成一层。
        // 以前「左右拖」和「单击/双击」是两个上下叠着的 Box，上面那个 Box 把命中测试全吃掉了，
        // 下面那层永远收不到指针事件 —— 所以横滑一点反应都没有。现在同一个节点挂两个 pointerInput，
        // 横向拖给 seek，单击/双击给播放和点赞，竖向让给 Pager 翻页。
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(post.id, active) {
                    if (!active) return@pointerInput
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    detectHorizontalDragGestures(
                        onDragStart = {
                            if (durS.longValue > 0) {
                                seeking = true
                                seekFrac = (posS.longValue.toFloat() / durS.longValue).coerceIn(0f, 1f)
                                dragAcc = seekFrac
                            }
                        },
                        onHorizontalDrag = { change, dx ->
                            if (seeking) {
                                // 整屏宽度大约扫过全片，留一点余量，手感不至于太灵敏
                                dragAcc = (dragAcc + dx / (w * 0.9f)).coerceIn(0f, 1f)
                                seekFrac = dragAcc
                                change.consume()
                            }
                        },
                        onDragEnd = {
                            if (seeking && durS.longValue > 0) {
                                val to = (seekFrac * durS.longValue).toLong()
                                runCatching { exo.seekTo(to) }
                                posS.longValue = to
                            }
                            seeking = false
                        },
                        onDragCancel = { seeking = false },
                    )
                }
                .pointerInput(post.id, active) {
                    if (!active) return@pointerInput
                    detectTapGestures(
                        onTap = {
                            // 长按倍速刚松手：这一下不算单击，别把视频暂停了
                            if (android.os.SystemClock.elapsedRealtime() - boostEndAt[0] < 320L) {
                                return@detectTapGestures
                            }
                            runCatching {
                                if (exo.isPlaying) {
                                    exo.pause()
                                    pausedHint = true
                                } else {
                                    exo.play()
                                    pausedHint = false
                                }
                            }
                        },
                        onDoubleTap = {
                            if (!liked) onLike()
                            scope.launch {
                                heart.snapTo(0.7f)
                                heartAlpha.snapTo(1f)
                                heart.animateTo(1.5f, tween(320))
                                heartAlpha.animateTo(0f, tween(180))
                            }
                        },
                    )
                }
                // ★ 长按 2 倍速。第三种手势：只看「按住了多久」，不消费任何事件，
                // 所以单击/双击/左右拖快进都照旧。手指一动就退出。
                // ★ 25.63.28：以前是在 awaitPointerEvent 的循环里拿 ch.uptimeMillis 判 500ms ——
                //   可手指按着不动时根本没有新的 pointer 事件，循环一直挂在 awaitPointerEvent 上，
                //   直到手指微微一动（或抬起）才轮到判断，所以「按一会才出倍速、不灵」。
                //   现在改成按下就用协程定时器倒计时 380ms，到点立刻进倍速；抬手/滑动就取消。
                .pointerInput(post.id, active) {
                    if (!active) return@pointerInput
                    val slop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var on = false
                        val timer = scope.launch {
                            delay(380L)
                            on = true
                            boosting = true
                        }
                        try {
                            while (true) {
                                val ev = awaitPointerEvent()
                                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if (!ch.pressed) break
                                val dx = ch.position.x - down.position.x
                                val dy = ch.position.y - down.position.y
                                if (dx * dx + dy * dy > slop * slop * 1.44f) break
                            }
                        } finally {
                            timer.cancel()
                            if (on) {
                                boosting = false
                                boostEndAt[0] = android.os.SystemClock.elapsedRealtime()
                            }
                        }
                    }
                },
        )

        if (heartAlpha.value > 0.01f) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Box(Modifier.scale(heart.value).alpha(heartAlpha.value)) {
                    AppIcon(Icons.Rounded.Favorite, AppColors.accent, 92.dp)
                }
            }
        }

        if (pausedHint) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.size(64.dp).clip(CircleShape).background(Color(0x59000000)),
                    contentAlignment = Alignment.Center,
                ) { AppIcon(Icons.Rounded.PlayArrow, Color.White, 32.dp) }
            }
        }

        // 长按加速时的提示：官方也是左上角一个小胶囊
        if (boosting) {
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 14.dp, top = 64.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0x4D000000))
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            ) {
                BasicText(
                    "2× 倍速播放中",
                    style = AppText.normal(12.5f).copy(color = Color.White),
                )
            }
        }

        // 拖拽快进快退时的读数：一条时间 + 一根进度，松手就收
        if (seeking) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0x99000000))
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    BasicText(
                        fmtTime((seekFrac * durS.longValue).toLong()) + " / " + fmtTime(durS.longValue),
                        style = AppText.title(17f).copy(color = Color.White),
                    )
                    Spacer(Modifier.height(8.dp))
                    Box(
                        Modifier
                            .width(160.dp)
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Color(0x40FFFFFF)),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(seekFrac.coerceIn(0f, 1f))
                                .height(3.dp)
                                .background(Color.White),
                        )
                    }
                }
            }
        }

        // 底部渐变，给文字和按钮托底（打开评论区时只露视频，整层隐藏）
        if (!commentOpen) Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(300.dp)
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.45f to Color(0x66000000),
                        1f to Color(0xD9000000),
                    ),
                ),
        )

        // 右侧按钮列：★ 25.57 收紧。之前 18dp 间隔 + 52dp 头像，一列顶到半屏高，
        // 和官方（图二）比太散。现在 8dp 间隔、图标 28dp，整列贴着底边排上去。
        // ★ 打开评论区时整列隐藏：上方只留视频（参考官方截图）。
        if (!commentOpen) Column(
            Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 10.dp, bottom = navBottom + 96.dp)
                // ★ 25.63.42：按钮之间 8dp 的缝隙也吃掉点击，别让它穿到全屏手势层触发暂停。
                //   不加水波纹：这层只是防误触，真正的反馈在每个 SideBtn 自己身上。
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 清屏时只留下面那颗「更多」，用它把清屏关掉；其余互动按钮全隐藏
            if (!cleanScreen) {
                // ★ 25.63.99：直播入口已挪进「更多」面板，右侧列不再单挂一颗「直播」。
                // ★ 25.63.31：搜索入口从右上角挪到头像正上方（用户反馈右上角太高、够不着），
                //   跟着右侧按钮列一起排，清屏/评论区打开时一并隐藏。
                // ★ 25.63.42：视觉仍是 36dp 小圆底，外面套 48dp 热区，减少点空暂停
                Box(
                    Modifier
                        .size(48.dp)
                        .clickable { onSearch() },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Color(0x40000000)),
                        contentAlignment = Alignment.Center,
                    ) { AppIcon(Icons.Rounded.Search, Color.White, 19.dp) }
                }

                Box(Modifier.size(50.dp)) {
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color(0x26FFFFFF))
                            .clickable { onUser() },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (post.authorAvatar.isNotBlank()) {
                            AsyncImage(
                                model = post.authorAvatar,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize().clip(CircleShape),
                            )
                        }
                    }
                    // 只有明确「没关注」才挂加号；状态未知（还没核对回来）先不画，免得已关注也冒加号
                    if (followed == false) {
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .size(19.dp)
                                .clip(CircleShape)
                                .background(AppColors.accent)
                                .clickable { onFollow() },
                            contentAlignment = Alignment.Center,
                        ) { AppIcon(Icons.Rounded.Add, Color.White, 13.dp) }
                    }
                }

                SideBtn(
                    icon = if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    tint = if (liked) AppColors.accent else Color.White,
                    count = fmtWan(post.likes),
                    onClick = onLike,
                )
                SideBtn(
                    icon = Icons.Rounded.ChatBubbleOutline,
                    tint = Color.White,
                    count = fmtWan(post.comments),
                    onClick = onComment,
                )
                SideBtn(
                    icon = if (collected) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                    tint = if (collected) Color(0xFFFFC53D) else Color.White,
                    count = post.collects.ifBlank { "收藏" }.let { if (it.length > 6) fmtWan(it) else it },
                    onClick = onCollect,
                )
                SideBtn(
                    icon = Icons.Rounded.Share,
                    tint = Color.White,
                    count = "转发",
                    onClick = onShare,
                )
                // 我的：收藏 / 点赞 / 我发的，都在里面
                SideBtn(
                    icon = Icons.Rounded.Person,
                    tint = Color.White,
                    count = "我的",
                    onClick = onMine,
                )
            }
            // 更多：倍速 / 清晰度 / 弹幕 / 清屏 / 下载 —— 清屏时保留，用来退出清屏
            SideBtn(
                icon = Icons.Rounded.MoreHoriz,
                tint = Color.White,
                count = "",
                onClick = onMore,
            )
        }

        // ★ 全屏观看按钮（参考图一）：视频画面下方居中的灰色胶囊，带旋转图标 + 文字。
        //   ★ 只在横屏尺寸的视频上显示（用户截图那种宽>高的画面）；竖屏短视频不显示。
        //   ★ 打开评论区时隐藏：边看视频边看评论，视频中间不要挂着这颗按钮。
        //   只有当前正在播的这一页能点，避免点到相邻预加载页黑屏。
        //   ★ 25.63.31：清屏时和底部信息/按钮一样一起隐藏，只留画面。
        if (wideVideo && !commentOpen && !cleanScreen) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = navBottom + 168.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color(0x8A2B2B2B))
                    .clickable { if (active) onFullscreen() }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(Icons.Rounded.ScreenRotationAlt, Color.White, 18.dp)
                    Spacer(Modifier.width(7.dp))
                    BasicText(
                        "全屏观看",
                        style = AppText.normal(13f, FontWeight.Medium).copy(color = Color.White),
                    )
                }
            }
        }

        // 底部信息（清屏 / 打开评论区时隐藏）
        if (!cleanScreen && !commentOpen) Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(0.74f)
                .padding(start = 16.dp, end = 4.dp, bottom = navBottom + 42.dp)
                // ★ 25.63.42：文案 / 作者 / 时间这一整块都消费点击。
                //   以前点在文字或行间隙上会落到全屏 onTap，看着像「点标签却把视频暂停了」。
                //   ★ 25.63.79：这一层只隔离空白处的点击；文案里的 #话题 由下面 BasicText
                //   自己的 pointerInput 精确接管（点标签 → 搜这个话题）。
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
        ) {
            BasicText(
                "@" + post.author,
                style = AppText.title(15.5f).copy(color = Color.White),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            // ★ 25.63.79：话题重新做成可点（25.63.41 曾因误触整个关掉）。
            //   只认「真的压在标签文字上」的点击：先拿 onTextLayout 的排版结果，
            //   点下去算出落在第几个字，再查这个字有没有落在 "tag" annotation 里；
            //   点在正文/空白处照旧不响应，不会再出现「蹭一下就弹一整页搜索」。
            val titleAnn = remember(post.title) {
                dy2TitleWithTags(post.title, Color(0xFF7FC4FF))
            }
            var titleLayout by remember(post.id) { mutableStateOf<TextLayoutResult?>(null) }
            BasicText(
                titleAnn,
                style = AppText.normal(13f).copy(color = Color(0xF2FFFFFF)),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { titleLayout = it },
                modifier = Modifier.pointerInput(post.id, titleAnn) {
                    detectTapGestures { off ->
                        val lr = titleLayout ?: return@detectTapGestures
                        val ch = runCatching { lr.getOffsetForPosition(off) }.getOrDefault(-1)
                        if (ch < 0) return@detectTapGestures
                        val tag = runCatching {
                            titleAnn.getStringAnnotations("tag", ch, ch).firstOrNull()?.item
                        }.getOrNull()
                        if (!tag.isNullOrBlank() && active) onTag(tag)
                    }
                },
            )
            // ★ 25.63.84：作者声明「内容由 AI 生成」。抖音官方就摆在文案下、合集上，
            //   半透明小胶囊 + 小喇叭 + 一行灰字；接口没给声明就整行不出现。
            if (post.aiLabel.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(Color(0x1FFFFFFF))
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText("🎙", style = AppText.normal(11f))
                    Spacer(Modifier.width(5.dp))
                    BasicText(
                        "作者声明：${post.aiLabel}",
                        style = AppText.normal(11f, FontWeight.Normal).copy(color = Color(0xD9FFFFFF)),
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(4.dp))
                    BasicText("›", style = AppText.normal(11f).copy(color = Color(0x8CFFFFFF)))
                }
            }
            // 发布时间 + IP 属地（官方也摆在文案下面这一行）
            val meta = listOfNotNull(
                fmtDate(post.createTime).takeIf { it.isNotBlank() },
                post.ip.takeIf { it.isNotBlank() }?.let { "IP属地 $it" },
            ).joinToString("  ·  ")
            if (meta.isNotBlank()) {
                Spacer(Modifier.height(5.dp))
                BasicText(
                    meta,
                    style = AppText.normal(11f, FontWeight.Normal).copy(color = Color(0xB3FFFFFF)),
                    maxLines = 1,
                )
            }
        }

        // 底部进度条：从左往右长。
        // ★ 单独抽成一个 composable：pos 每秒变 4 次，只让它自己重组，
        //   不再把整页（视频层/封面/手势层）一起拖下水。
        if (!cleanScreen && !commentOpen) Dy2Bar(
            exo = exo,
            active = active,
            posS = posS,
            durS = durS,
            dragging = dragging,
            onDragging = { dragging = it },
            navBottom = navBottom,
            modifier = Modifier.align(Alignment.BottomCenter),
        )

        // ── 全屏播放浮层：盖满整屏，复用本页那只播放器 ──────────────────────
        if (fullscreen) {
            Dy2FullscreenLayer(
                exo = exo,
                post = post,
                active = active,
                ctl = fsCtl,
                onToggleCtl = { setCtl(!fsCtl) },
                posS = posS,
                durS = durS,
                muted = muted,
                onExit = onExitFullscreen,
            )
        }
    }
}

/**
 * 全屏播放浮层。
 * - 用同一只 ExoPlayer（另起一只会重开解码器、丢失进度），PlayerView 只在这里挂一次；
 * - 点屏幕切换控制条（返回 / 标题 / 进度条 / 播放状态），隐藏时状态栏也一起收掉；
 * - 左右滑前进后退，双击暂停/播放；
 * - 返回交给 [onExit]，由顶层的分层 BackHandler 和这里的返回按钮共同处理。
 */
@Composable
private fun Dy2FullscreenLayer(
    exo: ExoPlayer,
    post: DouyinApi.Post,
    active: Boolean,
    ctl: Boolean,
    onToggleCtl: () -> Unit,
    posS: androidx.compose.runtime.MutableLongState,
    durS: androidx.compose.runtime.MutableLongState,
    muted: Boolean,
    onExit: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var fsSeek by remember(post.id) { mutableStateOf(false) }
    var fsFrac by remember(post.id) { mutableFloatStateOf(0f) }
    var fsScreenW by remember { mutableIntStateOf(1) }
    var fsPaused by remember(post.id) { mutableStateOf(false) }
    var fsDragging by remember(post.id) { mutableStateOf(false) }

    // ★ 控制条要避开状态栏 / 挖孔：以前返回按钮贴 top=10dp，一唤出控制条（状态栏跟着显示）
    //   返回键就和状态栏叠在一起、按不到。用「即使隐藏也按状态栏高度预留」的 inset 垫下去，
    //   横屏时还要避开屏幕侧边/顶部的挖孔。底部进度条也避开导航栏。
    val cutPad = WindowInsets.displayCutout.asPaddingValues()
    val statusTopPad = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding()
    val ctlTopPad = maxOf(statusTopPad, cutPad.calculateTopPadding()) + 8.dp
    val ctlStartPad = cutPad.calculateStartPadding(LayoutDirection.Ltr) + 8.dp
    val fsNavPad = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 12.dp

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { fsScreenW = it.width.coerceAtLeast(1) }
            // 左右滑 seek + 点一下切控制条 + 双击暂停，都放在同一层，竖向让给系统返回手势
            .pointerInput(post.id) {
                detectHorizontalDragGestures(
                    onDragStart = {
                        if (durS.longValue > 0) {
                            fsSeek = true
                            fsFrac = (posS.longValue.toFloat() / durS.longValue).coerceIn(0f, 1f)
                        }
                    },
                    onHorizontalDrag = { change, dx ->
                        if (fsSeek) {
                            fsFrac = (fsFrac + dx / (fsScreenW * 0.9f)).coerceIn(0f, 1f)
                            change.consume()
                        }
                    },
                    onDragEnd = {
                        if (fsSeek && durS.longValue > 0) {
                            val to = (fsFrac * durS.longValue).toLong()
                            runCatching { exo.seekTo(to) }
                            posS.longValue = to
                        }
                        fsSeek = false
                    },
                    onDragCancel = { fsSeek = false },
                )
            }
            .pointerInput(post.id) {
                detectTapGestures(
                    onTap = { onToggleCtl() },
                    onDoubleTap = {
                        runCatching {
                            if (exo.isPlaying) { exo.pause(); fsPaused = true }
                            else { exo.play(); fsPaused = false }
                        }
                    },
                )
            }
            // 全屏下吞掉竖向拖动，别让Pager把手势当成翻页切到下一条
            .pointerInput(post.id) {
                detectVerticalDragGestures { change, _ -> change.consume() }
            },
    ) {
        // 画面：PlayerView 复用本页播放器，横屏按真实比例完整显示（图二那样上下留黑边，
        // 字幕和画面都不裁切），所以用 FIT 而不是 ZOOM。
        AndroidView(
            factory = { c ->
                PlayerView(c).apply {
                    useController = false
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    setKeepContentOnPlayerReset(true)
                    setUseArtwork(false)
                    setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT)
                    player = exo
                }
            },
            modifier = Modifier.fillMaxSize(),
            update = { v ->
                if (v.player !== exo) v.player = exo
                v.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            },
            onRelease = { v -> v.player = null },
        )

        // 拖拽 seek 时的居中读数
        if (fsSeek) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    BasicText(
                        fmtTime((fsFrac * durS.longValue).toLong()) + " / " + fmtTime(durS.longValue),
                        style = AppText.title(20f).copy(color = Color.White),
                    )
                    Spacer(Modifier.height(10.dp))
                    Box(
                        Modifier
                            .fillMaxWidth(0.7f)
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Color(0x55FFFFFF)),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(fsFrac.coerceIn(0f, 1f))
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(AppColors.accent),
                        )
                    }
                }
            }
        }

        // 暂停时的播放图标
        if (fsPaused && !exo.isPlaying) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.size(72.dp).clip(CircleShape).background(Color(0x59000000)),
                    contentAlignment = Alignment.Center,
                ) { AppIcon(Icons.Rounded.PlayArrow, Color.White, 40.dp) }
            }
        }

        // 控制条：显示时顶部返回 + 标题，底部进度条；隐藏时只留干净的画面
        if (ctl && !fsSeek) {
            // 顶部：返回按钮（一层层退：先退全屏）+ 标题
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(start = ctlStartPad, top = ctlTopPad)
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(Color(0x33000000))
                    .clickable { onExit() },
                contentAlignment = Alignment.Center,
            ) { AppIcon(Icons.Rounded.ArrowBack, Color.White, 26.dp) }

            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(
                        start = ctlStartPad + 54.dp,
                        top = ctlTopPad + 4.dp,
                        end = 16.dp,
                    ),
            ) {
                BasicText(
                    "@" + post.author,
                    style = AppText.title(15f).copy(color = Color.White),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // 底部渐变 + 可拖动的进度条（全屏下点进度条也能跳转）
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(160.dp)
                    .background(
                        Brush.verticalGradient(0f to Color.Transparent, 1f to Color(0xCC000000)),
                    ),
            )
            Dy2Bar(
                exo = exo,
                active = active,
                posS = posS,
                durS = durS,
                dragging = fsDragging,
                onDragging = { fsDragging = it },
                navBottom = fsNavPad,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

/**
 * 底部那条进度：时间 + 2.5dp 细条。
 * 这里读 pos/dur 是安全的 —— 重组范围只到这一小块。
 */
@Composable
private fun Dy2Bar(
    exo: ExoPlayer,
    active: Boolean,
    posS: androidx.compose.runtime.MutableLongState,
    durS: androidx.compose.runtime.MutableLongState,
    dragging: Boolean,
    onDragging: (Boolean) -> Unit,
    navBottom: Dp,
    modifier: Modifier = Modifier,
) {
    val pos = posS.longValue
    val dur = durS.longValue
    var dragFrac by remember { mutableFloatStateOf(0f) }
    var barW by remember { mutableIntStateOf(1) }
    val frac = when {
        dragging -> dragFrac
        dur > 0 -> (pos.toFloat() / dur).coerceIn(0f, 1f)
        else -> 0f
    }
    Column(
        modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = navBottom + 8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BasicText(
                fmtTime(if (dragging) (dragFrac * dur).toLong() else pos),
                style = AppText.normal(10f, FontWeight.Normal).copy(color = Color(0xCCFFFFFF)),
            )
            Spacer(Modifier.weight(1f))
            BasicText(
                fmtTime(dur),
                style = AppText.normal(10f, FontWeight.Normal).copy(color = Color(0xCCFFFFFF)),
            )
        }
        Spacer(Modifier.height(3.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(20.dp)
                .onSizeChanged { barW = it.width.coerceAtLeast(1) }
                .pointerInput(active, dur) {
                    if (!active || dur <= 0) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { off ->
                            onDragging(true)
                            dragFrac = (off.x / barW).coerceIn(0f, 1f)
                        },
                        onHorizontalDrag = { change, dx ->
                            dragFrac = ((dragFrac * barW + dx) / barW).coerceIn(0f, 1f)
                            change.consume()
                        },
                        onDragEnd = {
                            val to = (dragFrac * dur).toLong()
                            runCatching { exo.seekTo(to) }
                            posS.longValue = to
                            onDragging(false)
                        },
                        onDragCancel = { onDragging(false) },
                    )
                }
                .pointerInput(active, dur) {
                    if (!active || dur <= 0) return@pointerInput
                    detectTapGestures { off ->
                        val f = (off.x / barW).coerceIn(0f, 1f)
                        val to = (f * dur).toLong()
                        runCatching { exo.seekTo(to) }
                        posS.longValue = to
                    }
                },
            // ★ 关键：CenterStart。以前是 Center，fillMaxWidth(frac) 就从中间往两头长
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color(0x40FFFFFF)),
            )
            Box(
                Modifier
                    .fillMaxWidth(frac.coerceIn(0f, 1f))
                    .height(2.5.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color.White),
            )
        }
    }
}

@Composable
private fun SideBtn(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    count: String,
    onClick: () -> Unit,
) {
    // ★ 25.63.42：以前只有 42dp 的图标圆能点，下面的数字/文字不接收点击，
    //   手指稍微偏下点到「赞 1336」「评论」字样上，事件就落到全屏手势层变成暂停。
    //   现在整列（图标 + 计数 + 内边距）都是同一个按钮，热区约 56×60dp。
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Box(
            Modifier.size(42.dp),
            contentAlignment = Alignment.Center,
        ) { AppIcon(icon, tint, 28.dp) }
        if (count.isNotBlank()) {
            BasicText(
                count,
                style = AppText.normal(10.5f, FontWeight.Normal).copy(color = Color.White),
                maxLines = 1,
            )
        }
    }
}

/**
 * 「更多」面板：倍速 / 清晰度 / 画面比例 / 静音 / 下载。
 *
 * 只占下半屏、点空白处就收起，不挡上面正在播的画面。
 */
@Composable
private fun Dy2MorePanel(
    post: DouyinApi.Post?,
    speed: Float,
    quality: String,
    mode: String,
    muted: Boolean,
    danmaku: Boolean,
    clean: Boolean,
    onSpeed: (Float) -> Unit,
    onQuality: (String) -> Unit,
    onMode: (String) -> Unit,
    onMute: () -> Unit,
    onDanmaku: () -> Unit,
    onClean: () -> Unit,
    /** ★ 25.63.99：直播 / 精选 两个分区从这里进 */
    onOpenLive: () -> Unit = {},
    onOpenJingxuan: () -> Unit = {},
    onShowLog: () -> Unit,
    onShowTraffic: () -> Unit,
    onPickDir: () -> Unit,
    onDownload: () -> Unit,
    /** ★ 25.63.78：不感兴趣 —— 这条、这位作者、这类题材都不再推 */
    onDislike: () -> Unit,
    /** 清空本机黑名单 */
    onClearDislike: () -> Unit,
    onClose: () -> Unit,
) {
    val ctx = LocalContext.current
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // 选完文件夹后 lastText 会变，这一行才会重算（不然还写着「还没选」）
    val dir = remember(Dy2Dl.lastText) { Dy2Dl.dirName(ctx) }
    val blocked = remember(Dy2Dislike.total(ctx)) { Dy2Dislike.total(ctx) }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0x33000000))
                .clickable(interactionSource = androidx.compose.foundation.interaction.MutableInteractionSource(), indication = null) {
                    onClose()
                },
        )
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                .background(Color(0xF21A1A1C))
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 12.dp, bottom = navBottom + 14.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                BasicText("播放设置", style = AppText.title(15f).copy(color = Color.White))
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier.size(28.dp).clip(CircleShape).clickable { onClose() },
                    contentAlignment = Alignment.Center,
                ) { AppIcon(Icons.Rounded.Close, Color(0x99FFFFFF), 16.dp) }
            }
            Spacer(Modifier.height(12.dp))

            // ★ 25.63.99：精选 / 直播 分区入口（直播从右侧按钮列挪进「更多」，同处新增精选）
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    BasicText("精选", style = AppText.normal(13f).copy(color = Color.White))
                    Spacer(Modifier.height(2.dp))
                    BasicText(
                        "抖音网页端精选分区，优质视频一批批刷",
                        style = AppText.normal(11f, FontWeight.Normal).copy(color = Color(0x99FFFFFF)),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicText(
                    "进入",
                    style = AppText.normal(12f).copy(color = Color.White),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0x26FFFFFF))
                        .clickable { onOpenJingxuan() }
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    BasicText("直播", style = AppText.normal(13f).copy(color = Color.White))
                    Spacer(Modifier.height(2.dp))
                    BasicText(
                        "抖音直播分区，按分类找直播间",
                        style = AppText.normal(11f, FontWeight.Normal).copy(color = Color(0x99FFFFFF)),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicText(
                    "进入",
                    style = AppText.normal(12f).copy(color = Color.White),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0x26FFFFFF))
                        .clickable { onOpenLive() }
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                )
            }
            Spacer(Modifier.height(12.dp))

            // ★ 25.63.78：不感兴趣 —— 放在最上面，一进来就找得到。
            //   点了之后这位作者 + 这条 + 标题里的同类话题都不会再进推荐流。
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    BasicText("不感兴趣", style = AppText.normal(13f).copy(color = Color.White))
                    Spacer(Modifier.height(2.dp))
                    BasicText(
                        post?.let { "少推「${it.author}」和这类题材" } ?: "少推这类视频",
                        style = AppText.normal(11f, FontWeight.Normal).copy(color = Color(0x99FFFFFF)),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicText(
                    "不感兴趣",
                    style = AppText.normal(12f).copy(color = Color.White),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0x26FFFFFF))
                        .clickable(enabled = post != null) { onDislike() }
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                )
            }
            if (blocked > 0) {
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    BasicText(
                        "已挡掉 $blocked 位作者/条视频",
                        style = AppText.normal(10.5f, FontWeight.Normal).copy(color = Color(0x80FFFFFF)),
                    )
                    Spacer(Modifier.weight(1f))
                    BasicText(
                        "清除记录",
                        style = AppText.normal(10.5f, FontWeight.Normal).copy(color = Color(0x99FFFFFF)),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color(0x1AFFFFFF))
                            .clickable { onClearDislike() }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))

            // ★ 25.63.100：更多面板里的流量统计文案和日志入口按用户要求移除
            PaneLabel("倍速")
            ChipRow(
                opts = listOf("0.5" to "0.5x", "0.75" to "0.75x", "1" to "1x", "1.25" to "1.25x", "1.5" to "1.5x", "2" to "2x"),
                selected = speed.toString().let { if (it.endsWith(".0")) it.dropLast(2) else it },
                onPick = { onSpeed(it.toFloatOrNull() ?: 1f) },
            )
            Spacer(Modifier.height(12.dp))

            val qs = post?.let { DouyinApi.qualitiesFor(it) }.orEmpty().map { it.first }.filter { it.isNotBlank() }
            PaneLabel("清晰度" + if (qs.isEmpty()) "（这条只有一档）" else "")
            ChipRow(
                opts = buildList {
                    add("" to "自动")
                    qs.forEach { add(it to it) }
                },
                selected = quality,
                onPick = onQuality,
            )
            // ★ 25.63.48：口径改了 —— 「自动」现在保底就是 720p，只有 2K/4K 才值得提醒。
            //   720p/1080p 是正常选择，不再弹「最费流量」的警告条。
            if (quality.isNotBlank() && (quality.takeWhile { it.isDigit() }.toIntOrNull() ?: 0) > 1080) {
                Spacer(Modifier.height(6.dp))
                BasicText(
                    "当前手动 $quality，一条短片能吃几十兆；「自动」保底 720p，更划算",
                    style = AppText.normal(11f).copy(color = Color(0xFFFFC46B)),
                )
            }
            Spacer(Modifier.height(12.dp))

            PaneLabel("画面")
            ChipRow(
                opts = listOf("auto" to "自适应", "fill" to "铺满", "fit" to "完整"),
                selected = mode,
                onPick = { onMode(it) },
            )
            Spacer(Modifier.height(12.dp))

            // 开关一行：静音 / 弹幕（弹幕原来在右侧单挂一个「弹」，现在收进来）
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                BasicText("弹幕", style = AppText.normal(13f).copy(color = Color.White))
                Spacer(Modifier.weight(1f))
                SwitchPill(on = danmaku, onClick = onDanmaku)
            }
            Spacer(Modifier.height(10.dp))

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                BasicText("静音", style = AppText.normal(13f).copy(color = Color.White))
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(if (muted) AppColors.accent else Color(0x26FFFFFF))
                        .clickable { onMute() },
                    contentAlignment = Alignment.Center,
                ) {
                    AppIcon(
                        if (muted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                        Color.White,
                        16.dp,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))

            // 清屏：只留视频画面，其余 UI 全隐藏。开着时也能从右下角三个点进来关掉。
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    BasicText("清屏模式", style = AppText.normal(13f).copy(color = Color.White))
                    Spacer(Modifier.height(2.dp))
                    BasicText(
                        "开启后只显示视频画面，其它全部隐藏",
                        style = AppText.normal(11f, FontWeight.Normal).copy(color = Color(0x99FFFFFF)),
                    )
                }
                SwitchPill(on = clean, onClick = onClean)
            }
            Spacer(Modifier.height(10.dp))

            // 下载：多线程 + 自己挑文件夹
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    BasicText("下载视频", style = AppText.normal(13f).copy(color = Color.White))
                    Spacer(Modifier.height(2.dp))
                    BasicText(
                        "保存到 " + dir.ifBlank { "（还没选文件夹）" },
                        style = AppText.normal(11f, FontWeight.Normal).copy(color = Color(0x99FFFFFF)),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicText(
                    "选文件夹",
                    style = AppText.normal(12f).copy(color = Color(0xCCFFFFFF)),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0x26FFFFFF))
                        .clickable { onPickDir() }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                )
                Spacer(Modifier.width(8.dp))
                BasicText(
                    if (Dy2Dl.running) "下载中" else "下载",
                    style = AppText.normal(12f).copy(color = Color.White),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (Dy2Dl.running) Color(0x33FFFFFF) else AppColors.accent)
                        .clickable(enabled = !Dy2Dl.running) { onDownload() }
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                )
            }
            if (Dy2Dl.running || Dy2Dl.lastText.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color(0x26FFFFFF)),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(Dy2Dl.progress.coerceIn(0f, 1f))
                            .height(3.dp)
                            .background(AppColors.accent),
                    )
                }
                Spacer(Modifier.height(5.dp))
                BasicText(
                    Dy2Dl.lastText,
                    style = AppText.normal(10.5f, FontWeight.Normal).copy(color = Color(0x99FFFFFF)),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun PaneLabel(text: String) {
    BasicText(
        text,
        style = AppText.normal(11.5f, FontWeight.Normal).copy(color = Color(0x99FFFFFF)),
        modifier = Modifier.padding(bottom = 6.dp),
    )
}

@Composable
private fun ChipRow(
    opts: List<Pair<String, String>>,
    selected: String,
    onPick: (String) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        opts.take(6).forEach { (key, label) ->
            val on = key == selected
            BasicText(
                label,
                style = AppText.normal(12f).copy(color = if (on) Color(0xFF111111) else Color(0xE6FFFFFF)),
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (on) Color.White else Color(0x1FFFFFFF))
                    .clickable { onPick(key) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

/** 登录：一只可见的抖音网页，用户自己扫码/输手机号 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun Dy2Login(onClose: () -> Unit) {
    val topInset = dyStatusTop()
    DisposableEffect(Unit) {
        onDispose { runCatching { com.lihuan.bili.data.DouyinSign.persistCookies() } }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = topInset)
                    .height(48.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RoundIcon(Icons.Rounded.Close) { onClose() }
                BasicText(
                    "登录抖音",
                    style = AppText.title(16f).copy(color = Color.White),
                )
                Spacer(Modifier.weight(1f))
                BasicText(
                    "我登录好了",
                    style = AppText.normal(13f).copy(color = Color.White),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(AppColors.accent)
                        .clickable { onClose() }
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                )
                Spacer(Modifier.width(6.dp))
            }
            AndroidView(
                factory = { c ->
                    WebView(c).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        // 登录窗必须和签名/取数页使用同一套桌面站点环境；移动 UA 容易只给下载引导页，
                        // 且登录后下发的会话/风控环境与 PC 签名页不一致。
                        settings.userAgentString = com.lihuan.bili.data.DouyinSign.DESKTOP_UA
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        settings.setSupportZoom(true)
                        settings.builtInZoomControls = true
                        settings.displayZoomControls = false
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {}
                        }
                        loadUrl("https://www.douyin.com/")
                    }
                },
                modifier = Modifier.fillMaxSize(),
                onRelease = { runCatching { it.stopLoading() } },
            )
        }
    }
}

/** 新分区的开关放这：点了底栏那颗「抖新」才置真 */
object Dy2Route {
    var open by mutableStateOf(false)
}

/**
 * 弹幕：三行，各自从右往左滚，滚完换下一条。
 * ★ 25.63.31 重做：
 *   1. 文案先去重（评论区刷屏的「哈哈哈」「666」以前会一模一样飘好几遍）；
 *   2. 同一条文案只分到一条轨道，轨道之间不会撞词；
 *   3. 每条轨道内部每轮重新打乱顺序，不再固定按同一顺序死循环；
 *   4. 按实测文字宽度算滚动距离和时长，长弹幕能完整飘出屏幕，不会被右边/左边切掉。
 */
@Composable
private fun Dy2Danmaku(texts: List<String>, modifier: Modifier = Modifier) {
    val unique = remember(texts) {
        texts.map { it.replace(Regex("\\s+"), " ").trim() }
            .filter { it.isNotBlank() }
            .distinct()
    }
    if (unique.isEmpty()) return
    BoxWithConstraints(modifier) {
        val w = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val lanes = minOf(3, unique.size)
        val groups = remember(unique, lanes) {
            val shuffled = unique.shuffled()
            List(lanes) { lane -> shuffled.filterIndexed { i, _ -> i % lanes == lane } }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .padding(top = 78.dp, start = 0.dp, end = 0.dp),
        ) {
            for (lane in 0 until lanes) {
                val mine = groups[lane]
                if (mine.isEmpty()) continue
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(26.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Dy2DanmakuLane(mine, lane, w)
                }
            }
        }
    }
}

@Composable
private fun Dy2DanmakuLane(items: List<String>, lane: Int, screenW: Float) {
    val measurer = rememberTextMeasurer()
    val style = remember {
        AppText.normal(13f).copy(
            color = Color(0xF2FFFFFF),
            shadow = Shadow(Color(0xCC000000), Offset(0f, 1.5f), 4f),
        )
    }
    // items 变了（换了一条视频 / 文案补齐）就整轨重来，别把上一条的序号和位置带过来
    var order by remember(items) { mutableStateOf(items.shuffled()) }
    var idx by remember(items) { mutableIntStateOf(0) }
    val anim = remember(items) { Animatable(screenW + 8f) }
    val text = order.getOrNull(idx) ?: items.first()

    LaunchedEffect(items) {
        while (true) {
            val cur = order.getOrNull(idx) ?: break
            // 实测宽度：长文案要从屏幕右边完整滚到左边外面
            val tw = runCatching {
                measurer.measure(cur, style, softWrap = false, maxLines = 1).size.width.toFloat()
            }.getOrDefault(screenW * 0.6f)
            val start = screenW + 8f
            val end = -(tw + 16f)
            anim.snapTo(start)
            // 固定视觉速度约每分钟 6400 像素屏宽，长句自动多给时间
            val dur = ((start - end) / screenW * 6400f).toInt().coerceIn(4200, 14000)
            anim.animateTo(end, tween(durationMillis = dur, easing = LinearEasing))
            if (idx + 1 >= order.size) {
                // 一轮结束重洗，避免同一顺序来回循环视觉上像「重复刚才那条」
                order = items.shuffled()
                idx = 0
            } else {
                idx++
            }
            delay(280L + lane * 120L)
        }
    }
    BasicText(
        text,
        style = style,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier.graphicsLayer { translationX = anim.value },
    )
}
/** 一个小的圆角开关，用在「更多」面板里（弹幕那类开关） */
@Composable
private fun SwitchPill(on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(width = 42.dp, height = 24.dp)
            .clip(RoundedCornerShape(50))
            .background(if (on) AppColors.accent else Color(0x33FFFFFF))
            .clickable { onClick() },
        contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .padding(horizontal = 3.dp)
                .size(18.dp)
                .clip(CircleShape)
                .background(Color.White),
        )
    }
}

/**
 * 流量统计面板：系统 / 视频 / 接口 / 后台 对账。
 * 数据每秒刷新一次，方便一边刷一边看哪一栏在涨。
 */
@Composable
private fun Dy2TrafficPanel(onClose: () -> Unit) {
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var st by remember { mutableStateOf(com.lihuan.bili.data.TrafficMeter.snapshot()) }
    var tip by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        while (true) {
            st = com.lihuan.bili.data.TrafficMeter.snapshot()
            delay(1_000)
        }
    }
    val dayTotal = st.dayRx + st.dayTx
    val bgTotal = st.dayBgRx + st.dayBgTx
    // ★ 25.63.40：B站/直播等其他播放器流量单独一栏后，「其他/未归类」才是真正的残余
    val other = (dayTotal - st.dayVideo - st.dayApi - st.dayOtherVideo).coerceAtLeast(0L)
    val sSys = st.sessionSysRx + st.sessionSysTx
    val sBg = st.sessionBgRx + st.sessionBgTx
    val sSaved = (st.sessionRead - st.sessionVideo).coerceAtLeast(0L)
    val sSec = st.sessionMs / 1000L

    fun pct(v: Long, total: Long): Float =
        if (total <= 0L) 0f else (v.toDouble() / total.toDouble()).coerceIn(0.0, 1.0).toFloat()
    fun pctText(v: Long, total: Long): String =
        String.format(java.util.Locale.CHINA, "%.1f%%", pct(v, total) * 100f)

    Box(Modifier.fillMaxSize().background(Color(0xF2000000))) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = dyStatusTop() + 10.dp, bottom = navBottom + 10.dp)
                .padding(horizontal = 14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText("流量统计", style = AppText.title(15f).copy(color = Color.White))
                Spacer(Modifier.weight(1f))
                GlassBtn("重置") {
                    com.lihuan.bili.data.TrafficMeter.resetAll()
                    st = com.lihuan.bili.data.TrafficMeter.snapshot()
                    tip = "已清零，从头开始统计"
                }
                Spacer(Modifier.width(8.dp))
                RoundIcon(Icons.Rounded.Close) { onClose() }
            }
            BasicText(
                "系统 = 本 App 全部流量（含 B站等其他页面与后台）；视频 = 播放器真正走网的字节；后台 = App 不在前台时产生的流量（2 秒采样）",
                style = AppText.normal(10f, FontWeight.Normal).copy(color = Color(0x99FFFFFF)),
            )
            if (tip.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                BasicText(tip, style = AppText.normal(11f).copy(color = Color(0xFF7BD88F)))
            }
            Spacer(Modifier.height(10.dp))

            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // ── 总览 ────────────────────────────────────────────────────
                FlowCard("系统流量（今日）") {
                    BasicText(
                        fmtFlow(dayTotal),
                        style = AppText.title(26f).copy(color = Color.White),
                    )
                    Spacer(Modifier.height(3.dp))
                    BasicText(
                        "收 ${fmtFlow(st.dayRx)} · 发 ${fmtFlow(st.dayTx)}" +
                            if (st.uidOk) "" else "（系统未提供 UID 统计）",
                        style = AppText.normal(11f, FontWeight.Normal).copy(color = Color(0x99FFFFFF)),
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FlowMetric("本次抖音", fmtFlow(sSys), AppColors.accent, Modifier.weight(1f))
                        FlowMetric("今日后台", fmtFlow(bgTotal), Color(0xFFFFB020), Modifier.weight(1f))
                        FlowMetric("本次运行", fmtFlow(st.appRx + st.appTx), Color.White, Modifier.weight(1f))
                    }
                }

                // ── 构成对比 ────────────────────────────────────────────────
                FlowCard("今日系统流量构成（对比）") {
                    FlowBarRow("抖新视频流量", st.dayVideo, dayTotal, AppColors.accent)
                    FlowBarRow("抖音取数接口", st.dayApi, dayTotal, Color(0xFF4C9AFF))
                    if (st.dayOtherVideo > 0L) {
                        FlowBarRow("B站 / 直播等其他视频", st.dayOtherVideo, dayTotal, Color(0xFFA78BFA))
                    }
                    FlowBarRow(
                        "其他 / 未归类",
                        other,
                        dayTotal,
                        Color(0xFF8E8E93),
                        "含隐藏取数页网页资源、图片、B站接口/后台等；本次运行其他接口 ${fmtFlow(st.netOther)} · 图片 ${fmtFlow(st.netImage)}" +
                            (if (st.webMediaBlocked > 0L) " · 取数页已拦视频请求 ${st.webMediaBlocked} 次" else "") +
                            (if (st.webOtherBlocked > 0L) " · 网页杂项拦截 ${st.webOtherBlocked} 次" else ""),
                    )
                    if (st.topHosts.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        BasicText(
                            "本次运行接口大头：${st.topHosts}",
                            style = AppText.normal(10f, FontWeight.Normal).copy(color = Color(0x80FFFFFF)),
                        )
                    }
                }

                // ── 本次抖音 ────────────────────────────────────────────────
                FlowCard("本次抖音（进分区起）") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FlowMetric("系统流量", fmtFlow(sSys), Color.White, Modifier.weight(1f))
                        FlowMetric("视频流量", fmtFlow(st.sessionVideo), AppColors.accent, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FlowMetric("抖音接口", fmtFlow(st.sessionApi), Color(0xFF4C9AFF), Modifier.weight(1f))
                        FlowMetric("后台流量", fmtFlow(sBg), Color(0xFFFFB020), Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FlowMetric("缓存省下", fmtFlow(sSaved), Color(0xFF7BD88F), Modifier.weight(1f))
                        FlowMetric("已刷时长", "${sSec / 60}分${sSec % 60}秒", Color.White, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(8.dp))
                    BasicText(
                        "视频占系统 ${pctText(st.sessionVideo, sSys)} · 接口占 ${pctText(st.sessionApi, sSys)}" +
                            " · 后台占 ${pctText(sBg, sSys)} · 缓存命中省下 ${fmtFlow(sSaved)}",
                        style = AppText.normal(10.5f, FontWeight.Normal).copy(color = Color(0xB3FFFFFF)),
                    )
                }

                // ── 后台流量 ────────────────────────────────────────────────
                FlowCard("后台流量（今日）") {
                    BasicText(
                        "${fmtFlow(bgTotal)} · 占今日系统 ${pctText(bgTotal, dayTotal)}",
                        style = AppText.normal(14f, FontWeight.SemiBold).copy(color = Color(0xFFFFB020)),
                    )
                    Spacer(Modifier.height(4.dp))
                    BasicText(
                        "收 ${fmtFlow(st.dayBgRx)} · 发 ${fmtFlow(st.dayBgTx)}。后台播放开关：" +
                            if (Settings.backgroundPlay) {
                                "开 —— 退到后台仍会继续播当前视频，会继续产生流量；同一条循环已走磁盘缓存，不会反复重下"
                            } else {
                                "关 —— 退到后台会暂停视频"
                            },
                        style = AppText.normal(11f, FontWeight.Normal).copy(color = Color(0xB3FFFFFF)),
                    )
                }

                // ── 排查说明 ────────────────────────────────────────────────
                FlowCard("排查结论 / 流量都去哪了") {
                    val lines = buildList {
                        if (dayTotal > 0L) {
                            add("• 今日视频流量占 ${pctText(st.dayVideo, dayTotal)}（${fmtFlow(st.dayVideo)}），是最主要来源")
                            if (st.dayApi > 0L) add("• 抖音取数接口占 ${pctText(st.dayApi, dayTotal)}（${fmtFlow(st.dayApi)}）：推荐流一包较大，弹幕每条约取 6 条评论，每条滑停还会核对作者关注态")
                            if (bgTotal > 0L) add("• 后台流量占 ${pctText(bgTotal, dayTotal)}（${fmtFlow(bgTotal)}）：退到后台时的流量")
                            if (other > 0L) add("• 其他/未归类占 ${pctText(other, dayTotal)}（${fmtFlow(other)}）：签名取数页 WebView 页面资源、B站后台预取、图片等")
                        }
                        if (st.dayOtherVideo > 0L) add("• B站/直播等其他视频占 ${pctText(st.dayOtherVideo, dayTotal)}（${fmtFlow(st.dayOtherVideo)}）：这是 B 站播放器的正常播放流量，之前没单独记账，被算进了「其他」，现已单列")
                        if (st.webOtherBlocked > 0L) add("• 本次已在取数页拦下 ${st.webOtherBlocked} 次网页杂项请求（页面自己的推荐流、埋点、图片、字体等）：取数页只放行我们登记过的取数/评论/发评论路径和必要 JS，其余请求层直接回空")
                        add("• 已处理：App 退到后台时，两只隐藏 WebView 一律断网并暂停 JS 定时器 —— 后台流量不再漏")
                        if (st.webMediaBlocked > 0L) add("• 本次已在取数页拦下 ${st.webMediaBlocked} 次网页视频/分段请求：以前隐藏的抖音 PC 页会自己按高码率预拉视频，1 分半就能吃掉六七十兆，现在请求层直接回空")
                        add("• 已处理的最大问题：隐藏取数页（PC 版抖音）已改成严格白名单 —— 只放行带标记的取数/发评论请求、主文档和必要的 JS；页面自己的推荐流、埋点、图片、字体、视频分段全部在请求层回空，首屏暖窗也只留几秒给签名 SDK 初始化")
                        add("• 已处理：移动网络下抖音封面占位图不再下载（只留黑底等首帧），头像/评论图照常；Wi‑Fi 下封面照旧")
                        add("• 已处理的大头：抖新播放器原先没接磁盘缓存，循环播放/回看/预加载都会把整条视频重新下一遍；现已接入 256MB 缓存并单独计量，缓存命中的字节不再走网")
                        add("• 已处理：预加载从「下两条」收窄为「下一条」；进入分区时原本两条通道同时抢同一包推荐流，现改为顺序兜底；抖音在前台时 B站推荐流暂停片源预取")
                        add("• 提示：想要更省流量，可在「更多 → 清晰度」选 540p；后台播放不用时可以到设置里关掉")
                    }
                    lines.forEach { line ->
                        BasicText(
                            line,
                            style = AppText.normal(11f, FontWeight.Normal).copy(color = Color(0xCCFFFFFF)),
                            modifier = Modifier.padding(bottom = 5.dp),
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}

@Composable
private fun FlowCard(
    title: String,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF17171A))
            .padding(14.dp),
    ) {
        BasicText(
            title,
            style = AppText.normal(12f, FontWeight.SemiBold).copy(color = Color(0xCCFFFFFF)),
        )
        Spacer(Modifier.height(9.dp))
        content()
    }
}

@Composable
private fun FlowMetric(
    label: String,
    value: String,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF212125))
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        BasicText(
            label,
            style = AppText.normal(10f, FontWeight.Normal).copy(color = Color(0x99FFFFFF)),
        )
        Spacer(Modifier.height(3.dp))
        BasicText(value, style = AppText.title(14.5f).copy(color = tint))
    }
}

@Composable
private fun FlowBarRow(
    label: String,
    value: Long,
    total: Long,
    color: Color,
    sub: String = "",
) {
    val frac = if (total > 0L) (value.toDouble() / total.toDouble()).coerceIn(0.0, 1.0).toFloat() else 0f
    Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText(label, style = AppText.normal(12f).copy(color = Color(0xE6FFFFFF)))
            Spacer(Modifier.weight(1f))
            BasicText(
                fmtFlow(value) + " · " + String.format(java.util.Locale.CHINA, "%.1f%%", frac * 100f),
                style = AppText.normal(11f).copy(color = Color(0xB3FFFFFF)),
            )
        }
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color(0x1FFFFFFF)),
        ) {
            if (value > 0L) {
                Box(
                    Modifier
                        .fillMaxWidth(frac.coerceAtLeast(0.012f))
                        .height(6.dp)
                        .background(color),
                )
            }
        }
        if (sub.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            BasicText(
                sub,
                style = AppText.normal(9.5f, FontWeight.Normal).copy(color = Color(0x80FFFFFF)),
            )
        }
    }
}

private fun fmtFlow(n: Long): String {
    if (n < 1024L) return "${n}B"
    val kb = n / 1024.0
    if (kb < 1024.0) return String.format(java.util.Locale.CHINA, "%.1fKB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(java.util.Locale.CHINA, "%.2fMB", mb)
    return String.format(java.util.Locale.CHINA, "%.2fGB", mb / 1024.0)
}


/**
 * 调试日志面板：搜不到 / 卡住 / 黑一下的时候，在这里一键复制或分享出去。
 * 内容就是 DebugLog.snapshot()，带版本、登录状态和最近 2000 条操作记录。
 */
@Composable
private fun Dy2LogPanel(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var text by remember { mutableStateOf(DebugLog.snapshot()) }
    var tip by remember { mutableStateOf("") }
    val scroll = rememberScrollState()

    fun copyOut() {
        runCatching {
            val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("Cheers log", text))
        }
        tip = "已复制，发我就行"
    }

    fun shareOut() {
        val i = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Cheers 调试日志")
            putExtra(Intent.EXTRA_TEXT, text)
        }
        runCatching {
            ctx.startActivity(
                Intent.createChooser(i, "把日志发出去").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
        tip = ""
    }

    Box(Modifier.fillMaxSize().background(Color(0xE6000000))) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = dyStatusTop() + 10.dp, bottom = navBottom + 10.dp)
                .padding(horizontal = 14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText("调试日志", style = AppText.title(15f).copy(color = Color.White))
                Spacer(Modifier.weight(1f))
                GlassBtn("刷新") { text = DebugLog.snapshot() }
                Spacer(Modifier.width(8.dp))
                GlassBtn("复制") { copyOut() }
                Spacer(Modifier.width(8.dp))
                GlassBtn("分享") { shareOut() }
                Spacer(Modifier.width(8.dp))
                RoundIcon(Icons.Rounded.Close) { onClose() }
            }
            BasicText(
                "直播看 LIVE 行；评论/楼中楼看 CM、DY2 楼中楼、REPLY；打开后点「刷新」拿最新",
                style = AppText.normal(10.5f, FontWeight.Normal).copy(color = Color(0x99FFFFFF)),
            )
            Spacer(Modifier.height(8.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF101012))
                    .padding(12.dp),
            ) {
                BasicText(
                    text,
                    style = AppText.normal(10.5f, FontWeight.Normal).copy(color = Color(0xFFC9C9C9)),
                    modifier = Modifier.fillMaxSize().verticalScroll(scroll),
                )
            }
            if (tip.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                BasicText(
                    tip,
                    style = AppText.normal(12f).copy(color = Color(0xFF7BD88F)),
                )
            }
        }
    }
}


/**
 * 抖新的播放器池：固定 3 只 ExoPlayer，按「页码 % 3」轮着用。
 *
 * 为什么必须池化：官方那种顺滑，靠的是**解码器不重开**。
 * 每翻一页 new 一只 ExoPlayer 时，解码器初始化要几百毫秒，手指还在滑画面就顿一下；
 * 池化之后同一只 player 只换 mediaItem，解码器能复用，换流几乎无感。
 *
 * 3 只是刚好够：当前页 + 下一屏预加载 + 上一屏（回划时不用重开）。
 * 再多就是白占解码器（很多机器硬解实例有限，超了反而起不来）；
 * 再少就会出现「滑回去要重新开解码器」。
 */
internal object Dy2Players {
    private const val POOL = 4
    private val pool = arrayOfNulls<ExoPlayer>(POOL)

    fun get(ctx: android.content.Context, slot: Int, bwm: BandwidthMeter): ExoPlayer {
        val i = ((slot % POOL) + POOL) % POOL
        pool[i]?.let { return it }
        // ★ 解码器兜底：池子里同时挂着 3 只播放器，有些机器硬解实例就那么两三个，
        //   满了以后新建的那只会直接起不来（画面黑着、声音也没有）。打开 fallback
        //   让它自动退到软解，宁可这一条软解也不整页黑。
        val renderers = androidx.media3.exoplayer.DefaultRenderersFactory(ctx)
            .setEnableDecoderFallback(true)
        // ★ 25.63.36：抖新的取流终于接上 256MB 磁盘缓存 + 流量计数（Dy2Media）。
        //   以前直接走 ExoPlayer 默认网络源：循环播放（REPEAT_MODE_ONE）每一圈都把整条视频
        //   从头再下一遍，回划/重进也重下 —— 这是刷抖音流量特别大的头号原因。
        val msFactory = runCatching {
            androidx.media3.exoplayer.source.DefaultMediaSourceFactory(
                com.lihuan.bili.data.Dy2Media.source(ctx.applicationContext),
            )
        }.getOrNull()
        val builder = ExoPlayer.Builder(ctx, renderers)
            .setBandwidthMeter(bwm)
        if (msFactory != null) builder.setMediaSourceFactory(msFactory)
        val p = builder
            .setLoadControl(
                DefaultLoadControl.Builder()
                    // 参数顺序：minBuffer / maxBuffer / 起播缓冲 / 卡顿后重缓冲。
                    // ★ minBuffer 必须 ≥ 重缓冲（1500 ≥ 1200），否则 ExoPlayer 直接抛
                    // IllegalArgumentException 闪退（25.63.0 就是这么挂的）。
                    // 上限 2 秒（25.63.44 从 3 秒收窄）：抖音官方后台也就几百 K/s，
                    // 缓太多就是白烧流量，快划的时候缓了没看就丢掉。
                    .setBufferDurationsMs(1_000, 2_000, 250, 500)
                    .setPrioritizeTimeOverSizeThresholds(false)
                    .build(),
            )
            .build()
            .apply {
                // ★ 25.63.80：以前是单条循环（REPEAT_MODE_ONE），用户要的是「播完自己走到下一条」。
                //   改成 OFF，播到末尾由页面层收到 STATE_ENDED 再往下翻，跟抖音一致。
                repeatMode = Player.REPEAT_MODE_OFF
                // 默认不许自己起播：预加载那条一 prepare 就出声会很怪
                playWhenReady = false
                volume = 0f
            }
        pool[i] = p
        return p
    }

    /**
     * ★ 25.63.79：把某个槽位上的片子直接摘掉（「不感兴趣」换条时用）。
     * 只 stop + clearMediaItems，不 release —— 这只 player 还要留给下一页复用。
     * 不清的话旧片还挂在槽里，Pager 换页时不一定当场重挂源，
     * 表现就是「标题到下一条了，画面还是上一条」。
     */
    fun resetSlot(slot: Int) {
        val i = ((slot % POOL) + POOL) % POOL
        pool[i]?.let {
            runCatching {
                it.stop()
                it.clearMediaItems()
                it.playWhenReady = false
            }
        }
    }

    /** 暂停池子里所有播放器（进其它页面 / 退出分区时调用） */
    fun pauseAll() {
        for (i in 0 until POOL) {
            pool[i]?.let {
                runCatching {
                    it.pause()
                    it.playWhenReady = false
                }
            }
        }
    }

    /** 离开抖新分区时统一收掉，别把解码器挂在后台 */
    fun releaseAll() {
        for (i in 0 until POOL) {
            pool[i]?.let { runCatching { it.stop(); it.release() } }
            pool[i] = null
        }
        // 播放器都收了，「出过首帧」的记录也作废：下次冷进来该垫封面还垫封面
        renderedOnce.clear()
    }
}


/**
 * ★ 25.63.79：把视频文案里的 #话题 挑出来单独上色，并带上 "tag" annotation。
 * 25.63.41 曾经因为「竖滑时手指蹭到标签就弹搜索」把点击整个关掉，用户这轮明确要求能点，
 * 所以恢复点击 —— 但不是整块响应，而是点下去先算出落在第几个字上，
 * 只有真的压在话题文字里才走搜索，点正文其它地方照样什么都不发生。
 */
private fun dy2TitleWithTags(
    raw: String,
    tagColor: Color,
): AnnotatedString {
    if (raw.isBlank()) return AnnotatedString(" ")
    return buildAnnotatedString {
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '#' || c == '＃') {
                var j = i + 1
                while (j < raw.length && !raw[j].isWhitespace() && raw[j] != '#' && raw[j] != '＃') j++
                val tag = raw.substring(i + 1, j).trim()
                if (tag.isNotEmpty()) {
                    // ★ 25.63.79：话题带上 annotation，点击时按「手指落在第几个字」判断是不是压在这段标签上
                    pushStringAnnotation("tag", tag)
                    withStyle(SpanStyle(color = tagColor)) {
                        append(raw.substring(i, j))
                    }
                    pop()
                    i = j
                    continue
                }
            }
            append(c)
            i++
        }
    }
}
