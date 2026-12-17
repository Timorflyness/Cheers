package com.lihuan.bili.ui.home

import android.content.Context
import android.graphics.SurfaceTexture
import android.view.TextureView
import android.webkit.CookieManager
import android.webkit.WebView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.lihuan.bili.R
import com.lihuan.bili.data.PayGate
import com.lihuan.bili.data.Session
import com.lihuan.bili.data.Settings
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.DyColors
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Search
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.lihuan.bili.data.DouyinApi
import com.lihuan.bili.data.DouyinWork
import com.lihuan.bili.data.DouyinSign
import com.lihuan.bili.player.ScreenAwake
import com.lihuan.bili.ui.components.FeedImage
import com.lihuan.bili.ui.theme.AppText
import kotlinx.coroutines.launch

/**
 * 抖音全屏开关：全屏时 B 站外壳（顶部 Cheers 头部、底部导航、页面上下留白）整块收掉。
 * 以前全屏只把窗口转成横屏，底栏还照旧画着 —— 横过来之后它就变成屏幕右边一条竖着的
 * 导航条（用户录屏里看到的就是这个）。
 */
internal object DyFullscreen {
    var on by mutableStateOf(false)
}

/**
 * 冷启动闸：App 刚起来、用户一根手指都还没碰屏幕的时候，任何视频都不许自己播。
 *
 * 日志里每次冷启动都是这样：进程起来 40ms，抖音那条就已经 `play=true`、658ms 出首帧，
 * 用户看到的就是「一进软件视频自己动起来、还有声音」。
 * 现在只有 MainActivity 收到过真实的按下事件（dispatchTouchEvent ACTION_DOWN）才放开这个闸。
 */
internal object DyAutoGate {
    @Volatile var armed = false
}

/**
 * ★ 24.74：手机物理方向。
 *
 * 以前「横过来就进全屏」靠的是 LocalConfiguration.orientation。可窗口转屏是有过程的：
 * 退出全屏后要几百毫秒才真转回竖屏，这段时间里任何一次重组读到的还是「横的」，
 * 新摆进来的格子据此就自己进了全屏 —— 用户说的「退出以后竖着滑几条又自动转过去」
 * 一直修不干净，根子就在这里：判据本身在撒谎。
 *
 * 现在直接听方向传感器：它是手机的真实姿态，跟窗口有没有转完完全无关。
 * 而且只认「竖 → 横」这一下**边沿**（token +1）：退出全屏后手机还横着也不算新的一次，
 * 所以不会再被拽回去。
 */
internal object DyOrient {
    /** 手机现在是不是横着（带 40° 死区，临界不会来回抖） */
    var land by androidx.compose.runtime.mutableStateOf(false)

    /** 「竖 → 横」发生了几次：只有真的转了一下手机才 +1 */
    var token by androidx.compose.runtime.mutableIntStateOf(0)

    /** 上一次转动发生的时刻：太旧的 token 不再认（免得半天之后忽然进全屏） */
    var tokenAt: Long = 0L

    fun push(landscape: Boolean) {
        if (landscape == land) return
        land = landscape
        com.lihuan.bili.data.DebugLog.log("ROT", "手机姿态=${if (landscape) "横" else "竖"}")
        if (landscape) {
            token += 1
            tokenAt = System.currentTimeMillis()
        }
    }
}

/** 窗口现在是不是被我们钉在横屏 —— 只有我们自己锁的才由我们还原 */
internal object DyLand {
    @Volatile var locked = false
}

/** 系统「自动旋转」开着没有。每次现读：用户可能在设置里刚改过 */
internal fun dyAutoRotate(ctx: android.content.Context): Boolean = runCatching {
    android.provider.Settings.System.getInt(
        ctx.contentResolver,
        android.provider.Settings.System.ACCELEROMETER_ROTATION,
        0,
    ) == 1
}.getOrDefault(true)

/**
 * 全屏状态的「外部保管箱」。
 *
 * 转屏时整个窗口重新量，pager 会把这一格重新摆位 —— 有时这一格会先被拆掉再建一遍。
 * 全屏状态原来是 remember(post.id) 的，一拆就没了：全屏自己消失、方向还按「刚关掉全屏」
 * 那条路直接站回竖屏 —— 用户看到的「刚横过来马上又弹回竖屏」就是这么来的。
 * 把「哪条片子、是不是点按钮进来的全屏」记在组合之外，重建时原样恢复。
 */
internal object DyFsHold {
    // ★ 24.69：改成可观察状态 —— 全屏里下滑换视频时，全屏要「交接」给下一条，
    // 下一条得知道自己该直接进全屏（见 DouyinSlot 里 else 分支的 handed 判断）
    var postId by androidx.compose.runtime.mutableStateOf("")
    var force: Boolean = false

    /**
     * ★ 24.72：换条计数。每翻一页 +1，所有格子都跟着重新「对账」一次：
     * 只要不是自己掌着全屏，手里的 fullscreen 一律清掉。
     * 以前只有「播出权从 true 变 false」那一下才清一次，交接/暂停把 play 顶住不动，
     * 僵尸值就能一直挂着 —— 表现就是「全屏滑了几条 → 退出 → 竖屏滑同样条数又自动转全屏」。
     */
    var rev by androidx.compose.runtime.mutableIntStateOf(0)

    /** 刚退出全屏的时刻：之后 1.5 秒内不许「横屏就自动进全屏」 */
    var quietAt: Long = 0L

    /** 上次交手全屏的时刻：只有刚交接的那几秒才允许接手，避免拿一份过期的持有点又进全屏 */
    var at: Long = 0L

    fun bump() {
        rev += 1
    }
}

/** 抖音流的内存缓存：这一页被拆掉再回来时接着刷，不从第一条重来 */
/**
 * ★ 25.49.14：同一个作者别挨着连着来。
 *
 * 只做一件事：从左往右扫，如果这一条的作者在前 [gap] 条里已经出现过，就把它往后挪一位
 * （挪不动就丢掉）。作者为空的不参与（图文号、合集号经常是空串）。
 */
private fun spreadAuthors(list: List<DouyinApi.Post>, gap: Int = 6): List<DouyinApi.Post> {
    if (list.size <= 2) return list
    val out = ArrayList<DouyinApi.Post>(list.size)
    val rest = ArrayDeque(list)
    var guard = 0
    while (rest.isNotEmpty() && guard < list.size * 8) {
        guard += 1
        val p = rest.removeFirst()
        val a = p.author
        val clash = a.isNotBlank() && out.takeLast(gap).any { it.author == a }
        if (!clash) {
            out += p
            continue
        }
        // 往后找一条能放的
        val idx = rest.indexOfFirst { q -> a.isBlank() || q.author != a }
        if (idx < 0) continue
        out += rest.removeAt(idx)
        rest.addFirst(p)
    }
    return out
}

internal object DouyinCache {
    var posts by androidx.compose.runtime.mutableStateOf(listOf<DouyinApi.Post>())
    var cursor by androidx.compose.runtime.mutableIntStateOf(0)
    var hasMore by androidx.compose.runtime.mutableStateOf(true)
    /** 签名用的那只隐藏 WebView：常驻在 HomePage 里（见 DouyinBridge），不跟着浮层生死 */
    var web by androidx.compose.runtime.mutableStateOf<android.webkit.WebView?>(null)

    // —— 预取：抖音没开着的时候先把首页那一页流拉好 ——
    // 用户的原话是「滑进去就马上出来视频」，所以不能等落位之后再 request：
    // 那样一定先看见「正在刷抖音…」那块卡片几秒
    var warmPosts: List<DouyinApi.Post> = emptyList()
    var warmCursor: Int = 0
    var warmMore: Boolean = true

    /**
     * ★ 24.75：退出分区的时间戳。5 分钟内再进来就直接用这一批，
     * 不用再从 WebView 里重新拉（那 2 秒「正在刷新抖音」就是这么来的）。
     * 超过 5 分钟才当过期丢掉 —— 既不会「每次都是同一批视频」，也不会「刚退出去又进来等两秒」
     */
    var savedAt: Long = 0L

    /**
     * ★ 24.87：上一次退出分区时排在最前面的那几条。
     * 抖音推荐流第一页在同一个登录态下是钉死的，网络那边给不出新东西时，
     * 至少把「上次第一眼看到的那几条」剔掉 —— 用户再进来看到的就不是同一屏了
     */
    var headIds: List<String> = emptyList()

    /**
     * ★ 24.90：扫描指针。每进一次分区就从这儿接着往深翻，翻完把指针推到最后拿到的 cursor。
     * 以前每次都从缓存/第一页开始，服务端第一页钉死 → 永远是同一批；指针只往前走不回头，
     * 才会「每次进来都是新的」
     */
    var scanCursor: Int = 0

    /**
     * ★ 24.88：攒下来的「池子」。抖音推荐流一页只给 2 条能播的（其余全是图文），
     * 而且第一页在同一个登录态下钉死；只靠一页永远只有那几条。
     * 这里把每次拉回来的都攒着（最多 200 条），进分区时优先拿**还没看过的**打头
     */
    var pool: List<DouyinApi.Post> = emptyList()

    /**
     * ★ 25.49.35：tab/feed 的「换一批」档位（0/1/2 轮转）。
     * 实测同一个 cursor=0 只要换 refresh_index，服务端就回另外一批（重合 0 条）。
     * 一页里全是看过的时候，换这个比死磕游标有效得多。
     */
    var refreshIndex: Int = 0

    /**
     * ★ 25.49.21：这次运行里**真的翻到过**的 id（最近 200 条）。
     * 用户说「经常出现重复的，官方也不会这么推荐吧」——
     * 服务端一页回不出新货时，补货/垫片那条路只挡「当前列表里有的」，
     * 于是三五分钟前刚看过的那条又能被接回来，滑两屏就见一次同样的。
     * 这里记一份最近的曝光，补货和回填都先避开它（真有新货就不受影响，
     * 只有实在没货、且最近 200 条全都看过时才允许复用）
     */
    private val recentShown = ArrayDeque<String>()

    fun markShown(id: String) {
        if (id.isBlank()) return
        if (recentShown.contains(id)) return
        recentShown.addLast(id)
        while (recentShown.size > 200) recentShown.removeFirst()
    }

    fun shownRecently(id: String): Boolean = recentShown.contains(id)

    fun putPool(add: List<DouyinApi.Post>) {
        if (add.isEmpty()) return
        val m = LinkedHashMap<String, DouyinApi.Post>()
        for (p in add) m[p.id] = p
        for (p in pool) if (!m.containsKey(p.id)) m[p.id] = p
        // ★ 25.49.10：撤回 25.49.9 这条「池子只留没看过的」。
        // 它把冷启动的底裤扒了：刷一轮池子就被清空，下次进来一条都摆不出来，
        // 只能干等接口 —— 用户看到的就是「进分区一片黑 + 正在刷抖音…」那两秒。
        // 池子只当**兜底存货**：第一屏优先摆没看过的（见入口 never()），
        // 实在一条没看过的都没有，才拿它垫着先出画面
        pool = m.values.toList().take(200)
    }

    /** 本机那份池子只在启动时读一次 */
    private var poolLoaded = false

    /**
     * ★ 25.02：池子落盘。以前 pool 只活在内存里，冷启动（杀进程再点开）池子是空的，
     * 进抖音分区只能等预取或接口 —— 用户看到的就是那几秒黑屏「正在刷抖音…」。
     * 现在把上次攒下的留在本机，第一屏立刻能摆出封面和标题。
     */
    fun loadPoolOnce() {
        if (poolLoaded) return
        poolLoaded = true
        if (pool.isEmpty()) pool = DyPoolStore.load()
    }

    /** 登录/退出登录之后把这一批全扔掉：旧列表带着旧 cookie 的播放地址，换号了放不出来 */
    fun reset() {
        posts = emptyList()
        cursor = 0
        hasMore = true
        warmPosts = emptyList()
        warmCursor = 0
        warmMore = true
        scanCursor = 0
        pool = emptyList()
        poolLoaded = true
        runCatching { DyPoolStore.save(emptyList()) }
    }

    /** 取走预取的这一页（取完就清空，别让下次进来又吃到同一批） */
    fun takeWarm(): Triple<List<DouyinApi.Post>, Int, Boolean>? {
        if (warmPosts.isEmpty()) return null
        val r = Triple(warmPosts, warmCursor, warmMore)
        warmPosts = emptyList()
        warmCursor = 0
        warmMore = true
        return r
    }
}

/**
 * ★ 25.02：App 在不在前台。
 * 隐藏签名页的预取只在「人在 App 里」的时候做：用户按了 Home、切去别的 App 之后
 * 还继续拉一整页 feed，就是后台流量和耗电的来源。
 */
internal object DyApp {
    @Volatile
    var fg: Boolean = true
}

/**
 * ★ 25.02：抖音流池子的本机存盘。
 * 只存渲染第一屏要用的那几个字段（和「我的」列表同一套字段），最多 60 条，
 * 免得 Prefs 被撑大。播放地址还是进来之后再补，这里只负责「一进来就有画面」。
 */
internal object DyPoolStore {
    private const val KEY = "dy_pool_cache_v1"
    private const val MAX = 60

    fun load(): List<DouyinApi.Post> = runCatching {
        val raw = com.lihuan.bili.data.Prefs.str(KEY, "")
        if (raw.isBlank()) return emptyList()
        val arr = org.json.JSONArray(raw)
        val out = ArrayList<DouyinApi.Post>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            if (id.isBlank()) continue
            out.add(
                DouyinApi.Post(
                    id = id,
                    title = o.optString("t"),
                    cover = o.optString("c"),
                    play = o.optString("p"),
                    author = o.optString("a"),
                    authorAvatar = o.optString("av"),
                    likes = o.optString("l"),
                    comments = o.optString("cm"),
                    secUid = o.optString("s"),
                    createTime = o.optLong("d", 0L),
                ),
            )
        }
        out
    }.getOrDefault(emptyList())

    fun save(list: List<DouyinApi.Post>) = runCatching {
        val arr = org.json.JSONArray()
        list.take(MAX).forEach { x ->
            if (x.id.isBlank()) return@forEach
            arr.put(
                org.json.JSONObject()
                    .put("id", x.id).put("t", x.title).put("c", x.cover)
                    .put("p", x.play).put("a", x.author).put("av", x.authorAvatar)
                    .put("l", x.likes).put("s", x.secUid).put("cm", x.comments)
                    .put("d", x.createTime),
            )
        }
        com.lihuan.bili.data.Prefs.put(KEY, arr.toString())
        com.lihuan.bili.data.Prefs.flush()
    }.also {
        com.lihuan.bili.data.DebugLog.log("DYAPI", "池子存盘 ${list.size.coerceAtMost(MAX)} 条")
    }
}

/**
 * 记住「上一支视频是哪套请求头放出来的」，下一支先用同一套。
 *
 * 抖音这种环境里，同一台机器上能用的请求头是固定的：要么带 cookie + 站点根，
 * 要么带 cookie + 视频页，要么不带 cookie。以前每条视频都从第 0 套开始挨个试，
 * 一旦第 0 套这条走不通，就要白等一次超时才换到能用的那套 —— 用户看到的就是
 * 「黑屏很久才出视频」「连着两条好、第三条又黑」。
 *
 * 开源项目（openhongguo）的做法也是这样：设备档案只注册一次，之后一直复用，
 * 不做「多套身份挨个硬试」。
 */
internal object DouyinPlayHint {
    /** 上次真正渲出画面的那套 profile 下标；-1 表示还没成功过 */
    var profile = -1

    /**
     * ★ 25.49.33：上一次「全部线路零字节 → 自动上滑」的时刻（SystemClock）。
     * 放这儿是为了**跨条**生效：一条跳一次，20 秒内不再跳，
     * 免得整段网络都不好时一路空翻几十条。
     */
    @Volatile
    var lastZeroSkipAt = 0L

    /**
     * ★ 25.23：每条视频「上次真正放出画面」的那一套（请求头, 线路）。
     *
     * 25.22 日志把「往回滑为什么卡」钉死了：往回滑时那一格是**重建**的，
     * urlIdx 回到 0，于是又把 p=0 u=0 撞一遍零字节 → 2.2s → p=1 → 1.2s → p=2
     * → 1.2s，最后才发现 u=1 能放（`出首帧 共 9558ms / 15463ms / 15597ms`，
     * 而 v=0 u=1 那次只花了 4478ms）。往前滑不卡，是因为第一次就撞对了线。
     *
     * 记住这条视频上次成功的那一套，重建时直接站在上面 —— 回看就不用再挨个试死线。
     */
    private val good = java.util.LinkedHashMap<String, IntArray>()

    fun goodLine(id: String): IntArray? = good[id]

    fun markGood(id: String, p: Int, u: Int) {
        if (id.isBlank()) return
        good.remove(id)
        good[id] = intArrayOf(p, u)
        if (good.size > 240) good.remove(good.keys.first())
    }

    fun forget(id: String) {
        good.remove(id)
    }

    /**
     * ★ 25.49.30：打头那条线的「体检」。
     *
     * 25.49.29 的日志（Wi-Fi、26 条）里，凡是慢的页面都是同一个形状：
     * `[WAIT] 零字节 0.6s → 1.2s → 1.8s → 2.4s` → `[FALLBACK] 换线路` → `u=1` 只花 0.6 秒就出画
     * （185402 共 9845ms、260342 共 12080ms）。也就是说打头的转发口这会儿在本机是不通的，
     * 而每一条新片子都要为它白等 2 秒多。
     *
     * 连着三条都零字节就认账：新片子直接从第 2 条线路开局。真要是备用线也不通，
     * nextFallback 照样会退回第 1 条，不会少一条路。
     */
    private var headZero = 0

    fun noteZero(u: Int) {
        if (u == 0) headZero += 1
    }

    fun noteOk(u: Int) {
        if (u == 0) headZero = 0
    }

    fun skipHead(): Boolean = headZero >= 3
}

/** 预取和「签名页」的活都在这个后台 scope 里干，不跟着浮层的组合销毁 */
private val douyinWarmScope = kotlinx.coroutines.CoroutineScope(
    kotlinx.coroutines.Dispatchers.IO + kotlinx.coroutines.SupervisorJob()
)

internal object DouyinWarm {
    private var busy = false
    /** 上次真正拉到一页的时间：太短的间隔不再重复拉，退出分区那一下不再白烧一页流量 */
    private var lastAt = 0L

    /**
     * 拉一页新的推荐流放进缓存。签名页刚起来时 DYSign 可能还没注入好，
     * 失败就隔一会儿再来，最多试 6 轮。间隔从 1200/1900/… 收到 700/1200/…，
     * 首屏能早 2 秒拿到；人不在前台直接不拉。
     */
    fun pull(force: Boolean = false) {
        if (busy) return
        // 退到后台还拉一整页 feed = 白烧流量，直接不干
        if (!DyApp.fg) return
        if (!force && System.currentTimeMillis() - lastAt < 180_000L) return
        val w = DouyinCache.web ?: return
        busy = true
        douyinWarmScope.launch {
            try {
                for (i in 0 until 6) {
                    if (!DyApp.fg) return@launch
                    // ★ 25.49.35：预取也轮换 refresh_index。以前每次都拉 cursor=0，
                    // 服务端同一个 index 回的是同一批 2 条，池子永远是那几条（可选=0 的成因之一）
                    val ri = DouyinCache.refreshIndex
                    val page = runCatching { DouyinApi.feed(w, 0, 20, ri) }.getOrNull()
                    if (page != null && page.list.isNotEmpty()) {
                        DouyinCache.refreshIndex = (ri + 1) % 3
                        DouyinCache.warmPosts = page.list
                        DouyinCache.warmCursor = page.cursor
                        DouyinCache.warmMore = page.hasMore
                        lastAt = System.currentTimeMillis()
                        return@launch
                    }
                    kotlinx.coroutines.delay(700L + i * 500L)
                }
            } finally {
                busy = false
            }
        }
    }
}

/**
 * 抖音分区（23.46）：原生竖屏刷，安静版。
 *
 * 一屏一条，上下滑换片；每条自己一只 ExoPlayer + TextureView 挂在 pager 页里，
 * 所以滑动时画面是跟着手指走的、下一屏提前 prepare，不闪黑（和 AI 剧场竖屏一个做法）。
 * 页面只剩视频 + 右侧头像/点赞/评论/分享 + 底部文案：没有顶部 tabs，没有 App 底栏。
 * 离开分区 / 切后台立刻停声，回来接着放。
 */
@Composable
fun DouyinFeed(
    padding: PaddingValues,
    homeReset: Int,
    active: Boolean = true,
    onExit: () -> Unit = {},
    /** 从搜索结果里点开的那条看完/返回时走这条：直接回首页推荐，不回搜索那一屏 */
    onExitHome: () -> Unit = onExit,
    /** 捐赠墙开没开：开着的时候这一页不算「抖音全屏」，头部和底栏要露出来（跟 AI剧 的墙一致） */
    onGateChange: (Boolean) -> Unit = {},
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val view = LocalView.current

    // 捐赠门槛：抖音和 AI剧两个分区共用同一份云端解锁名单 —— 捐一次，两个分区一起开。
    // 点「我已捐赠」不会直接放行，只是重新拉一次名单，名单里有这个 uid 才进来。
    var payStamp by remember { mutableIntStateOf(0) }
    // ★ 25.08：点了「试用」要马上重算门口三态
    var trialStamp by remember { mutableIntStateOf(0) }
    var verifying by remember { mutableStateOf(false) }
    // ★ 25.14：这一趟名单到底刷过没有。没刷完之前不许弹试用窗 ——
    // 用户这次问的「GitHub 上明明有我的 uid，为什么还提示试用」就是这一步的锅：
    // 以前第一帧就按本地旧名单判，名单还在路上，人被当成没付过，弹出试用窗；
    // 点一下，两天的试用就白烧了，之后还一直挂着「试用中，还剩 46 小时」。
    var gateReady by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.withTimeoutOrNull(4_000) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                PayGate.refreshRemoteThrottled(ctx)
                // 名单到了：已经靠名单进来的人，把那次白点的试用清掉
                PayGate.settleTrial(ctx)
            }
        }
        gateReady = true
        payStamp++
    }
    // 登录态（退出账号）也要参与判断：只看 payStamp 的话，账号退出后这堵墙不会重算，
    // 还是照旧走进视频；把 Session.stateVersion 一起当 key，退出/登录立刻重新判一次
    // ★ 25.08：三态 —— OPEN 直接进 / ASK_TRIAL 弹试用说明 / PAYWALL 捐赠墙
    val gate = remember(payStamp, trialStamp, Session.stateVersion) { PayGate.gate(ctx) }
    val locked = gate != PayGate.Gate.OPEN
    // 墙开着 = 不是全屏：告诉首页把顶部 Cheers/chips 和底栏露出来
    LaunchedEffect(locked) { onGateChange(locked) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { onGateChange(false) } }
    // 进抖音这一页先把 B 站这边会出声的全部按住：右下角小球、竖屏 slot、主播放器。
    // 用户反馈：B 站退到小球后小球还在响，再看抖音时两边音轨叠在一起
    androidx.compose.runtime.DisposableEffect(Unit) {
        val ball = com.lihuan.bili.ui.components.MiniReturn.handoff
        val ballWasPlaying = ball?.playWhenReady == true
        runCatching { ball?.pause() }
        runCatching { if (ball != null) ball.playWhenReady = false }
        runCatching { com.lihuan.bili.player.PlayerHolder.pauseSlots() }
        runCatching { com.lihuan.bili.player.PlayerHolder.player()?.let { p ->
            p.pause()
            p.playWhenReady = false
        } }
        // 离开抖音回 B 站：进抖音前小球在响的话，回来接着响
        onDispose {
            if (ballWasPlaying) runCatching { ball?.play() }
        }
    }
    // ★ 24.74：抖音这一页**始终钉竖屏**。
    // 以前开了自动旋转就设成 SENSOR：手机稍微一晃，整个窗口就横过来，界面在横竖之间
    // 来回翻、画面被横着画成竖版（用户录屏里那一下整屏转了 90°）。而「横过来就全屏」
    // 又得靠判断窗口方向，判据在转屏过渡期是滞后的 —— 两件事互相喂，就成了
    //「自动转过去、又转回来」的死循环。
    // 现在的分工很干净：窗口永远只听我们的；要横，只有「全屏」这一个原因。
    // 手机真的横过来时，由方向传感器（DyOrient）通知那一条进全屏、再由它去锁横屏
    androidx.compose.runtime.DisposableEffect(Unit) {
        val act = findActivity(ctx)
        runCatching {
            act?.requestedOrientation =
                android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        onDispose {
            // ★ 24.76：离开分区一律回竖屏。以前是还原「进分区之前那个值」（通常是
            // UNSPECIFIED，也就是跟着系统走），手还横着的时候退出去，整个 B 站首页就被
            // 横着画成竖版 —— 用户录屏里那一下「整屏转了 90°」
            com.lihuan.bili.data.DebugLog.log("ROT", "离开抖音分区 → 钉竖屏")
            runCatching {
                act?.requestedOrientation =
                    android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
        }
    }
    // ★ 25.14：名单还在路上、而本地这份又不认这个人 —— 先别急着弹试用窗。
    // 等这一趟刷新落地（最多 4 秒）再判，作者本人的 uid 就不会再被当成「没付过」
    if (!gateReady && gate != PayGate.Gate.OPEN) {
        Box(
            Modifier.fillMaxSize().padding(padding),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(
                "正在核对解锁名单…",
                style = androidx.compose.ui.text.TextStyle(
                    color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.7f),
                    fontSize = 14.sp,
                ),
            )
        }
        return
    }
    // ★ 25.08：还没点过试用的，先弹说明窗（点返回就退出分区，下次点进来还弹）
    if (gate == PayGate.Gate.ASK_TRIAL) {
        TrialDialog(
            onBack = onExit,
            onStart = {
                PayGate.startTrial(ctx)
                trialStamp++
                android.widget.Toast.makeText(
                    ctx,
                    "试用已开始，${PayGate.trialText()}内可以随便进",
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
            },
        )
        return
    }
    if (gate == PayGate.Gate.PAYWALL) {
        // 和 AI剧 的墙完全同一份（同一个 composable、同一段文案、同一套间距），
        // 留白也用首页传下来的真实留白 —— 顶部头部、底部导航的高度都在里面
        PayWall(
            padding = padding,
            verifying = verifying,
            trialEnded = remember(payStamp, trialStamp) { PayGate.trialEnded(ctx) },
            onVerify = {
                if (!verifying) scope.launch {
                    verifying = true
                    val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        PayGate.refreshRemote(ctx)
                    }
                    verifying = false
                    payStamp++
                    // ★ 25.09：以前不管刷到没有都提示「请联系群主，1 分钟之后退出软件重进」，
                    // 已经拉到名单的人被这句赶出去重启。现在照实说：刷到了就说解锁了
                    val nowPaid = !PayGate.needPay(ctx)
                    com.lihuan.bili.data.DebugLog.log(
                        "GATE",
                        "我已捐赠 刷新名单 ok=$ok uid=${Session.mid} 现在免付费=$nowPaid",
                    )
                    android.widget.Toast.makeText(
                        ctx,
                        when {
                            !ok -> "名单暂时拉不到，检查网络再试"
                            nowPaid -> "已解锁，这就进"
                            else -> "名单里还没有 uid ${Session.mid}，GitHub 上的号码对不对？"
                        },
                        android.widget.Toast.LENGTH_LONG,
                    ).show()
                }
            },
        )
        return
    }
    // 试用快到期：★ 25.15 起两天里只在最后半小时提一次（用户嫌每进一次都弹）
    LaunchedEffect(Unit) {
        if (PayGate.trialWarnDue(ctx)) {
            PayGate.markTrialWarned(ctx)
            android.widget.Toast.makeText(
                ctx,
                "试用还剩 ${PayGate.leftText(PayGate.trialLeft(ctx))}，到期后要解锁才能进",
                android.widget.Toast.LENGTH_LONG,
            ).show()
        }
    }

    // 签名页是 HomePage 里那只常驻的 WebView（DouyinBridge），这里只是读它
    val web = DouyinCache.web
    // 刷抖音时不让屏幕自己灭（WakeLock 在新系统上不稳，直接给 Activity 窗口挂
    // FLAG_KEEP_SCREEN_ON，一离开抖音页就摘掉）
    androidx.compose.runtime.DisposableEffect(active) {
        val act = (ctx as? android.app.Activity) ?: run {
            var c = ctx as android.content.Context
            var found: android.app.Activity? = null
            while (c is android.content.ContextWrapper) {
                if (c is android.app.Activity) { found = c; break }
                c = c.baseContext
            }
            found
        }
        if (active) act?.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // ★ 25.49.33：告诉 B 站那边「抖音在前台」，让它别在这时候预取片源抢带宽
        DyActive.on = active
        onDispose {
            if (active) {
                act?.window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                DyActive.on = false
            }
        }
    }
    // 进来先吃预取的那一页（DouyinBridge 在抖音没开的时候就拉好了），
    // 有它就立刻有视频，不会先看见「正在刷抖音…」
    // ★ 25.02：先把本机存的池子读出来（一次）。这样冷启动进来也有内容可摆，
    // 不用干等预取/接口那几秒
    remember { DouyinCache.loadPoolOnce() }
    val warm = remember { DouyinCache.takeWarm() }
    // 上一次的流还新鲜（45 秒内）就直接用，进分区立刻有画面。
    // ★ 24.86：窗口从 5 分钟缩到 45 秒 —— 5 分钟太长了，退出去一趟回来还是同一串视频；
    // 45 秒只够「误触退出马上回来」这种场景，正常再进来都会重新拉新的
    val fresh = DouyinCache.posts.isNotEmpty() &&
        System.currentTimeMillis() - DouyinCache.savedAt < 45_000L
    // ★ 24.79：预取那一页只有 2 条，而手上这一批可能是 50 多条。
    // 以前是「warm 优先」，于是从后台回来 / 重建一次，列表就从 50 多条塌成 2 条 ——
    // 2 条的时候往下滑没有下一条，用户看到的就是「怎么滑都滑不动，重进又好了」。
    // 现在谁的条数多用谁，条数一样才用预取
    val warmList = warm?.first.orEmpty()
    val useCache = fresh && DouyinCache.posts.size >= warmList.size
    // ★ 24.87：把上次退出时的头几条剔掉（剔完太少就整批照旧，别为了换新把画面搞空）
    val lastHead = DouyinCache.headIds.toSet()
    fun skipLastHead(l: List<DouyinApi.Post>): List<DouyinApi.Post> {
        if (lastHead.isEmpty() || l.isEmpty()) return l
        val f = l.filter { it.id !in lastHead }
        return if (f.size >= 3) f else l
    }
    // ★ 24.87：再把这批「转一格」，起点随机。
    // 抖音推荐流第一页在同一个登录态下是钉死的 —— 不管怎么重拉都是那一条打头，
    // 所以光靠网络换不出新东西。至少让每次进来的**第一屏**不一样：
    // 从这批里的随机位置开始往下放（条数够就至少转开一条）
    fun rotateFeed(l: List<DouyinApi.Post>): List<DouyinApi.Post> {
        val base = skipLastHead(l)
        if (base.size <= 2) return base
        val at = 1 + java.util.Random().nextInt(base.size - 1)
        return base.drop(at) + base.take(at)
    }
    // ★ 25.49.15：25.49.13 日志第一行就是 `[DEDUP] 进分区 池=60 可选=0 摆出=12` ——
    // 池子里 60 条全看过，于是又拿旧片垫了一屏；而垫完 posts 就非空了，
    // 进场刷新那条 5 分钟节流一看「已有内容」直接 return，**永远不去要新货**。
    // 用户看到的「老是那几条」有一半是这个死循环。垫过旧片的这一次必须放行刷新
    var seededOld by remember { mutableStateOf(false) }
    var posts by remember {
        mutableStateOf(
            // ★ 24.91：写死的规则 —— 看过的、出现过的，一律不再出现。
            // 以前池子里全是看过的时会拿「看过的」来垫，于是又冒出同一批；
            // 现在宁可空着（空态有「刷新」按钮），也不摆看过的
            run {
                // ★ 25.49.25：先把「已看清单」绑到当前抖音号上，再挑片
                runCatching { DySeen.bind(com.lihuan.bili.data.DouyinApi.myUid()) }
                val seen = DySeen.load()
                // ★ 25.12：上次离开时停在最前面那几条，这次不许再摆出来
                val heads = DouyinCache.headIds.toSet()
                // ★ 25.49.9：不感兴趣的 id / 作者，池子里也别再摆
                val negI = Settings.dyNegIds.split(',').filter { it.isNotBlank() }.toSet()
                val negA = Settings.dyNegAuthors.split(',').filter { it.isNotBlank() }.toSet()
                fun never(p: DouyinApi.Post): Boolean {
                    if (p.id.isBlank() || p.id in seen || p.id in heads) return false
                    if (p.id in negI || (p.author.isNotBlank() && p.author in negA)) return false
                    val s = DySeen.sigOf(p)
                    return s.isEmpty() || s !in seen
                }
                val src = DouyinCache.pool.ifEmpty {
                    when {
                        useCache -> DouyinCache.posts
                        warmList.isNotEmpty() -> warmList
                        fresh -> DouyinCache.posts
                        else -> emptyList()
                    }
                }
                // ★ 25.49.10：撤销 25.49.9 那个「宁可空着也不摆看过的」。
                // 它让冷启动第一屏必然是 0 条 → 一整屏黑 + 「正在刷抖音…」，用户直接开骂。
                // 现在的口径：先按没看过的挑；一条都挑不出来，就用池子里的**把画面先垫上**，
                // 下面进场刷新那条路会立刻去换新货，用户至少不是在黑屏前面等接口
                val picked = src.filter { p -> never(p) }.shuffled().take(24)
                seededOld = picked.isEmpty()
                fun notNeg(p: DouyinApi.Post): Boolean =
                    p.id.isNotBlank() && p.id !in negI &&
                        (p.author.isBlank() || p.author !in negA)
                // ★ 25.49.33：**第一屏一定铺满 12 条**，不够就拿池子里的长尾补齐。
                // 25.49.32 的日志第一行就是 `池=78 可选=4 摆出=4` —— 进来只有 4 条，
                // 之后每补一页只回来 1 条（`整页都见过` 连了 13 次），用户滑到第 6 条
                // 就滑进了空页（`停在空页 6（实有 5 条）`），眼里全是「正在加载下一条」。
                // 现在：真新片优先排前面，不够 12 条就拿「这次还没曝光过的旧片」垫满 ——
                // 垫的只求「久没看过」，不碰刚滑过去的那几条（shownRecently）。
                val padIds = picked.map { it.id }.toSet()
                val pad = if (picked.size >= 12) emptyList() else {
                    val rest = src.filter { it.id !in padIds && notNeg(it) }
                    val tail = rest.filter { !DouyinCache.shownRecently(it.id) && it.id !in heads }
                    (if (tail.isNotEmpty()) tail else rest)
                        .shuffled()
                        .take(12 - picked.size)
                }
                val shaped = spreadAuthors(picked + pad)
                // ★ 25.49.14：用户说「经常重复的，看的很烦」。日志里 30 多条的 id 全是唯一的，
                // 那重复感只能来自两处：同一个 UP 连刷好几条、以及同一条片子换 id 回来。
                // 前者这里打散（6 条内不重复作者），后者靠 sigOf 指纹；同时把每条的
                // id/作者/指纹打出来，下一份日志能直接看出到底重在哪
                runCatching {
                    com.lihuan.bili.data.DebugLog.log(
                        "DEDUP",
                        "进分区 池=${src.size} 可选=${src.count { never(it) }} 摆出=${shaped.size}" +
                            " 新=${picked.size} 垫=${pad.size}" +
                            " 账号=${DySeen.currentKey()} 已看=${seen.size}" +
                            " 批=${DouyinCache.refreshIndex} 扫=${DouyinCache.scanCursor}" + "｜" +
                            shaped.take(8).joinToString(" / ") {
                                "${it.id.takeLast(6)}·${it.author.take(6)}·${DySeen.sigOf(it)}"
                            },
                    )
                }
                shaped
            },
        )
    }
    var cursor by remember {
        mutableIntStateOf(
            when {
                useCache -> DouyinCache.cursor
                warmList.isNotEmpty() -> warm?.second ?: 0
                else -> 0
            },
        )
    }
    var hasMore by remember {
        mutableStateOf(
            when {
                useCache -> DouyinCache.hasMore
                warmList.isNotEmpty() -> warm?.third ?: true
                else -> true
            },
        )
    }
    androidx.compose.runtime.SideEffect {
        DouyinCache.posts = posts
        DouyinCache.cursor = cursor
        DouyinCache.hasMore = hasMore
        DouyinCache.putPool(posts)
    }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        // ★ 25.49.10：流量账本每次进分区归零，只算这一次刷抖音的量（视频流 + 列表接口分开记）
        DyBytes.reset()
        DyBytes.markUidStart()
        com.lihuan.bili.data.DebugLog.log(
            "ENTRY",
            "进抖音分区 预取=${warm?.first?.size ?: 0} 缓存=${if (fresh) DouyinCache.posts.size else 0} 共${posts.size}条",
        )
        // ★ 25.49.12：5 秒一次流量心跳。视频/接口每一笔本来就有日志，可系统口径里
        // 那 130MB 谁也没认领 —— 只有把「这 5 秒又多了多少」按时间轴打出来，
        // 才能跟同一时刻在干什么（翻页 / 开我的页 / 读私信 / 什么都没干）对上。
        while (true) {
            kotlinx.coroutines.delay(5_000)
            DyBytes.beat()
        }
    }
    // 退出抖音（浮层拆掉）就把这一批流丢掉：下次进来重新拉一页。
    // 之前为了「回来不用等」把 posts 一直留到进程里，结果每次点抖音都是同一批视频 ——
    // 用户说得对，那就别留内容，只留签名用的那只 WebView（那个留着才省时间）
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            // ★ 24.75：不再一退出就清空。清掉之后 5 分钟内再进来又要从 WebView 拉一遍，
            // 那 2 秒「正在刷新抖音…」就是这么来的。改成留着 + 记时间戳，进分区时按 5 分钟判新鲜
            DouyinCache.savedAt = System.currentTimeMillis()
            // ★ 24.87：记下这次看到的头几条，下次进来先剔掉它们
            DouyinCache.headIds = posts.take(8).map { it.id }
            // ★ 25.02：池子顺手落盘（IO 线程写），下次冷启动第一屏直接有画面
            val snap = DouyinCache.pool
            douyinWarmScope.launch { DyPoolStore.save(snap) }
            // ★ 25.49.10：离开分区打一条本次流量汇总（视频 / 列表分开），
            // 拿它跟手机「流量统计」里本 App 的用量对账
            DyBytes.report("抖音本次收工")
            // ★ 24.82：退出分区不再偷偷预取下一页。
            // 这一步原来是「走的时候顺手拉一页」，可用户离开抖音之后那只隐藏 WebView
            // 还在后台跑抖音网页版，再叠上一整页 feed（12 条 + 封面），
            // 系统耗电面板里就成了「后台活动 38 分钟」。预取只在**进分区时、缓存空了**才做。
        }
    }
    // ★ 24.82：分区不可见就把签名页摁住（定时器 / JS 全挂起），回来再放开。
    // 不摁的话 www.douyin.com 这页在后台照样自己刷推荐、跑心跳，电量全耗在这儿。
    // 注意顺序：进分区第一件事就是 resume，后面所有请求都在「已放开」的状态下跑。
    androidx.compose.runtime.DisposableEffect(active) {
        val w = DouyinCache.web
        if (w != null) {
            runCatching {
                if (active) {
                    w.onResume()
                    w.resumeTimers()
                    // ★ 25.49.6：进分区先把网页自己的播放摁停（那只页只是借来签名的）。
                    // 不摁的话它会一条接一条自动播、还往后预取下一条 —— 两份流量同时在走
                    DouyinWork.scope.launch {
                        runCatching { DouyinApi.mutePageVideos(w) }
                    }
                } else {
                    w.onPause()
                    w.pauseTimers()
                }
            }
        }
        onDispose {
            val v = DouyinCache.web
            if (v != null) runCatching { v.onPause(); v.pauseTimers() }
        }
    }
    var loading by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    // 进分区首拉失败时自动重试的次数（签名页刚起来那一下最容易超时）
    var retryCount by remember { mutableStateOf(0) }
    // 搜索面板的状态挂在外面这一层：面板关掉再打开，结果和关键词都还在
    // （以前 state 写进面板里，一关就没了，再打开只剩搜索记录）
    val dySearch = remember { DySearchHolder() }
    // 搜索结果铺成流之前，先把「原本那一批推荐」存下来；离开搜索再恢复，
    // 这样看完一条还能回到刚才刷到的那条视频，而不是从搜索结果里循环
    var savedFeed by remember { mutableStateOf<List<DouyinApi.Post>?>(null) }
    var savedCursor by remember { mutableIntStateOf(0) }
    // 连续拉回来「整页都刷过」的次数：最多再要两页，免得一直空转
    var emptyRounds by remember { mutableIntStateOf(0) }
    // ★ 24.79：连续补货次数（一页太少时用），拿到 8 条就归零
    var fillRounds by remember { mutableIntStateOf(0) }
    // ★ 25.49.5：服务端一直回同一批、怎么跳游标都接不上新内容时的连败计数（最多 5 轮就歇着）
    var stallRounds by remember { mutableIntStateOf(0) }
    var savedHasMore by remember { mutableStateOf(true) }
    var savedPage by remember { mutableIntStateOf(0) }
    var loginOpen by remember { mutableStateOf(false) }
    var liked by remember { mutableStateOf(setOf<String>()) }
    // 收藏状态（本机记）：数字用接口的真实 collect_count
    var collected by remember { mutableStateOf(setOf<String>()) }
    // ★ 24.57：自己画的提示条（收藏/点赞/关注）。ColorOS 会掐第三方 App 的 Toast，
    // 用户那边「没有任何提示」，所以改成画面里自己弹一条，一定看得见
    var dyTip by remember { mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(dyTip) {
        val t = dyTip ?: return@LaunchedEffect
        kotlinx.coroutines.delay(1800)
        if (dyTip == t) dyTip = null
    }
    // 「不感兴趣」过的视频 id：本机持久记，拉回来的批次里直接滤掉，后面不再冒出来
    var negIds by remember {
        mutableStateOf(
            Settings.dyNegIds.split(',').filter { it.isNotBlank() }.toSet(),
        )
    }
    // ★ 25.49.9：点过「不感兴趣」的作者名。抖音那个「不感兴趣」本来就是「这类别再推」，
    // 只扣掉那一条的话，同一个人的下一条立刻就又顶上来了 —— 用户说的「点了还重复」就是这个。
    // 现在作者也记一笔，他的其它作品一起不再推（最多记 200 个）
    var negAuthors by remember {
        mutableStateOf(
            Settings.dyNegAuthors.split(',').filter { it.isNotBlank() }.toSet(),
        )
    }
    fun isNeg(p: DouyinApi.Post): Boolean =
        p.id in negIds || (p.author.isNotBlank() && p.author in negAuthors)
    // 点开的 UP 主空间（他所有作品）
    var userFor by remember { mutableStateOf<DouyinApi.Post?>(null) }
    // 「我的」面板：收藏 / 历史 / 点赞
    var mineOpen by remember { mutableStateOf(false) }
    // 分享面板：微信 / 朋友圈 / QQ / QQ空间 / 复制链接
    var shareFor by remember { mutableStateOf<DouyinApi.Post?>(null) }
    // 从空间 / 我的 列表点进视频后，返回要先回到那个面板（一层一层往上退）
    var spaceBack by remember { mutableStateOf<DouyinApi.Post?>(null) }
    var mineBack by remember { mutableStateOf(false) }
    var watchHist by remember { mutableStateOf(DyHistory.load()) }
    var followedLocal by remember { mutableStateOf(setOf<String>()) }
    var commentFor by remember { mutableStateOf<DouyinApi.Post?>(null) }
    var accountOpen by remember { mutableStateOf(false) }
    var loggedIn by remember { mutableStateOf(DouyinSign.loggedIn()) }
    // 搜索：搜索面板开没开；点中结果直接把结果铺进竖屏流
    var searchOpen by remember { mutableStateOf(false) }

    // 左右拖动快进快退：落点时间 + 画面中间那行提示（竖屏和全屏共用）
    var dySeekHint by remember { mutableStateOf<String?>(null) }
    var dySeekTo by remember { mutableLongStateOf(0L) }
    // 现在这一屏流是从哪儿铺进来的：决定返回键往上退到哪一层
    var origin by remember { mutableStateOf(DyOrigin.NONE) }

    // ★ 25.49.22：尾巴上垫 3 格「占位页」。
    // 用户「上下滑得比较快就滑不动」，是因为 pageCount 直接等于 posts.size ——
    // 垫 1 格就够（★ 25.49.32：3 → 1）。
    // 垫 3 格的代价在 25.49.31 的日志里很直白：22:14:30 和 22:14:32 连着两屏
    // `翻到第20条 p=` / `翻到第21条 p=`（p 是空的 = 滑到垫出来的空格），
    // 用户截图就是那屏「正在加载下一条…」—— 画面只有上一条的封面压暗。
    // 一格足够接住一次快滑，多了只会让人停在空屏上。
    val tailPad = if (hasMore) 1 else 0
    val pagerState = rememberPagerState(pageCount = { posts.size.coerceAtLeast(1) + tailPad })

    // ★ 24.90：进分区**立刻**去要新的一页，并且直接换掉这一屏（不再「垫着旧的、后面补」）。
    // 关键在于「扫描指针」：每次进都从上一次停下的 cursor 继续往深翻，而不是又回第一页 ——
    // 第一页在同一个登录态下是钉死的，回第一页永远还是那几条。
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (!loggedIn) return@LaunchedEffect
        val w = DouyinCache.web ?: return@LaunchedEffect
        // ★ 25.05：进场刷新加节流。以前每次重新组合都要连翻最多 10 页（一页 200KB+），
        // 而且它把整屏 posts 换掉 —— pager 里那几格跟着重建，同一条视频从 0 重下。
        // 5 分钟内只刷一次，已经在刷的这几条不再被抽掉
        val now = System.currentTimeMillis()
        // ★ 25.49.9：手里一条都没有（池子里那几十条全被「看过」滤光了）就别等那 5 分钟，
        // 立刻去要新的 —— 不然用户进来就是一屏空白
        // ★ 25.49.15：垫的是旧片就不算「手里有货」，这一次必须去要新的
        if (posts.isNotEmpty() && !seededOld && now - DyEntry.lastRefreshAt < 5 * 60_000L) return@LaunchedEffect
        DyEntry.lastRefreshAt = now
        kotlinx.coroutines.delay(120)
        dyTip = "正在刷新推荐…"
        var cur = maxOf(DouyinCache.scanCursor, cursor)
        var lastCursor = cur
        var lastMore = hasMore
        val seen = DySeen.load()
        val have = posts.map { it.id }.toSet()
        val out = ArrayList<DouyinApi.Post>()
        val outSig = HashSet<String>()
        // 一页 30 条里能播的只有 3~5 条（其余全是图文），所以要多翻几页凑够一屏。
        // ★ 25.05：手里已经有货时最多翻 3 页（不是 10 页），省下来的都是流量
        val rounds = if (posts.size >= 10 && !seededOld) 3 else 6
        for (round in 0 until rounds) {
            val page = runCatching {
                kotlinx.coroutines.withTimeout(12_000) {
                    DouyinApi.feed(w, cur, 30, DouyinCache.refreshIndex)
                }
            }.getOrNull() ?: break
            if (page.list.isEmpty()) break
            // ★ 24.91 写死的去重：id 看过、或「作者+标题」指纹看过，一律不要
            out += page.list.filter { p ->
                if (p.id.isBlank() || isNeg(p) || p.id in seen || p.id in have) return@filter false
                val s = DySeen.sigOf(p)
                (s.isEmpty() || s !in seen) && s !in outSig
            }.onEach { p ->
                val s = DySeen.sigOf(p)
                if (s.isNotEmpty()) outSig.add(s)
            }
            lastCursor = page.cursor
            lastMore = page.hasMore
            if (out.size >= 10 || !page.hasMore) break
            // ★ 25.49.35：这一页一条新的都没挑出来 → 换一批（refresh_index 轮转 + 游标归零），
            // 比在旧游标上硬跳 10 格有用（实测换批回来的货与基准重合 0 条）
            if (out.isEmpty()) {
                DouyinCache.refreshIndex = (DouyinCache.refreshIndex + 1) % 3
                cur = 0
            } else {
                // 服务端经常把 max_cursor 原样吐回来：按页窗口 20 往前跳（见 DouyinApi.feed 的注释）
                cur = maxOf(page.cursor, cur + 20)
            }
        }
        // 指针往下走，下次进来从这儿接着扫（这是「每次都不一样」的关键）
        DouyinCache.scanCursor = maxOf(lastCursor, DouyinCache.scanCursor)
        if (out.isEmpty()) {
            dyTip = "这次没刷到新视频，稍后再进来"
            return@LaunchedEffect
        }
        com.lihuan.bili.data.DebugLog.log(
            "OPEN",
            "进分区刷新 起点=$cursor 新=${out.size}条 池=${DouyinCache.pool.size} 旧=${posts.size}",
        )
        DouyinCache.putPool(out)
        // ★ 25.49.25：**不再「拉回来就算看过」**。
        // 25.12 起这里把整页都记进已看清单，于是日志里永远是 `池=60 可选=0` ——
        // 池子一进来就被记满，下一屏只能用看过的垫，用户点进去当然全是重复的。
        // 现在只认「真的摆到屏幕上」那一刻（[PAGE] 翻到第N条 里那次 markShown + mark），
        // 没滑到的留着，下次进来还能当新片用
        cursor = lastCursor
        hasMore = lastMore
        // 还没往下滑（就停在第 0 条）就把这一屏整个换掉；已经滑走了就接在后面，别把人正在看的抽掉
        // ★ 25.22：25.21 日志里 22:56:13 那一笔就是这个分支干的坏事 ——
        // 「进分区刷新 起点=30 新=3条 旧=4」落下时用户正停在第一条，
        // currentPage==0 → 整屏被换掉：正在播的 post=119695 当场 IDLE + 「本条收工 共下 0KB」，
        // 另外两条在建的格子也一起被拆，紧接着 781875 / 278760 重新 `#1 开始`，
        // 画面就这么在眼前跳了一条、还要重新起播。第一次进来（列表还空）才整屏换，
        // 已经有东西在播就只往后接，绝不抽正在看的
        // ★ 25.49.25：`seededOld` = 刚进来那一屏全是「已经看过的」垫片。这一种情况必须
        // **整屏换掉**（还停在第一条时），否则新片只会接在垫片后面 —— 用户看到的第一屏
        // 永远还是那几条重复的，这就是「每次点进去都是重复的」最直白的来源
        val replaceAll = posts.isEmpty() ||
            (seededOld && pagerState.currentPage == 0)
        if (replaceAll) {
            val ids = out.map { it.id }.toSet()
            posts = (out + posts.filter { it.id !in ids }).take(60)
            runCatching { pagerState.scrollToPage(0) }
            seededOld = false
            dyTip = "已刷新 ${out.size} 条新视频"
        } else {
            val ids = out.map { it.id }.toSet()
            posts = (posts.filter { it.id !in ids } + out).take(60)
        }
    }

    // 撤掉这一条：从当前流里剔掉（pager 停在同一下标，自然露出下一条），并记进黑名单
    fun hidePost(p: DouyinApi.Post) {
        // ★ 25.09：以前只记 id。而抖音把同一条片子换个 aweme_id 再推回来很常见
        // （我们自己的 sigOf 就是为了认这种「重发/换 id」写的），所以「不感兴趣」之后
        // 它换个 id 又出现了 —— 这就是「点了还老重复」的直接原因。id 和指纹一起记
        negIds = (negIds + p.id).let { if (it.size > 800) it.toList().takeLast(800).toSet() else it }
        Settings.dyNegIds = negIds.joinToString(",")
        // ★ 25.49.9：作者也记一笔。抖音里「不感兴趣」是「这类别再推」，
        // 只扣一条的话下一个还是他 —— 用户说的「点了还重复」正是这个
        if (p.author.isNotBlank()) {
            negAuthors = (negAuthors + p.author).let {
                if (it.size > 200) it.toList().takeLast(200).toSet() else it
            }
            Settings.dyNegAuthors = negAuthors.joinToString(",")
        }
        runCatching { Settings.persistAll() }
        runCatching {
            DySeen.mark(listOf(p.id))
            DySeen.markSig(listOf(DySeen.sigOf(p)))
        }
        // 池子里同一个作者 / 同一条的也一起清掉：不清的话下次进分区又从池子摆出来
        runCatching {
            val kept = DouyinCache.pool.filter {
                it.id != p.id && (p.author.isBlank() || it.author != p.author)
            }
            if (kept.size != DouyinCache.pool.size) {
                DouyinCache.pool = kept
                douyinWarmScope.launch { DyPoolStore.save(kept) }
            }
        }
        com.lihuan.bili.data.DebugLog.log(
            "NEG",
            "不感兴趣  post=${p.id} 作者=${p.author} 指纹=${DySeen.sigOf(p)} 名单=${negIds.size}",
        )
        val at = posts.indexOfFirst { it.id == p.id }
        if (at < 0) return
        val next = posts.toMutableList().also { it.removeAt(at) }
        posts = next
        val to = at.coerceAtMost((next.size - 1).coerceAtLeast(0))
        if (next.isNotEmpty()) scope.launch { runCatching { pagerState.scrollToPage(to) } }
        CopyTip.showText(ctx, "已减少这类推荐：该作者的不再出现")
    }

    // 离开这一批外来列表，回到原来那批推荐（连停在哪一条都还原）
    fun restoreFeed() {
        val s = savedFeed ?: return
        posts = s
        cursor = savedCursor
        hasMore = savedHasMore
        origin = DyOrigin.NONE
        spaceBack = null
        mineBack = false
        savedFeed = null
        scope.launch { runCatching { pagerState.scrollToPage(savedPage) } }
    }

    // 把一整批（搜索结果 / 某个 UP 主的作品 / 我的列表）铺成竖屏流，从第 i 条开始放。
    // 第一次铺之前先把原来那批推荐存起来，退出时还原
    fun playList(list: List<DouyinApi.Post>, i: Int, from: DyOrigin) {
        if (savedFeed == null) {
            savedFeed = posts
            savedCursor = cursor
            savedHasMore = hasMore
            savedPage = pagerState.currentPage
        }
        posts = list
        cursor = 0
        hasMore = false
        origin = from
        commentFor = null
        scope.launch { runCatching { pagerState.scrollToPage(i) } }
    }

    // 抖音这一屏不再动系统栏：以前进入时 show(systemBars()) 会让整块布局按新的
    // insets 重排一次，切回热门/AI 分区就看见「屏幕黑一下」。状态栏露出这件事
    // 交给 App 正常的窗口设置，抖音页自己不再插一脚。

    fun loadMore(force: Boolean = false, chain: Boolean = false) {
        // 没登录一律不拉流：抖音推荐流是登录态的，匿名拉回来也会被判风控/空壳，
        // 页面就停在「需要登录」那一步（用户要的行为）
        if (!loggedIn) return
        val w = web ?: return
        // ★ 25.05：换页是**同一次拉流**里的下一轮，不能先把 loading 放开再递归 ——
        // 一放开，pager 的「剩 5 条」那次也会进来，同一个 cursor 并发打两包（日志里
        // cursor=20 连着两次「拉流开始」就是它），一页 200KB 白烧
        // ★ 25.49.33：**force 不再越过飞行锁**。25.49.32 的 408 条日志里，
        // 22 秒出现 15 次 `拉流开始`（cursor=32 连两次、44 连两次、54 连两次…），
        // 5 秒心跳一度 +23MB/4.7MB/s —— 是我给「空页自动补货」加的 loadMore(true)
        // 每次 posts/cursor 一变就再叫一次，force 把 loading 这道门直接跳了，
        // 于是几条链路同时翻页、互相抢带宽，正在播的那条被挤到零字节（639652 就是这么卡的）。
        // 现在 force 只表示「不因为 hasMore=false 而退出」，串行这条铁律谁都别想绕。
        if (loading && !chain) return
        if (!hasMore && !force) return
        loading = true
        scope.launch {
            val t0 = System.currentTimeMillis()
            var retryLater = false
            // ★ 25.05：换页交给下一轮时，这一轮不再收尾把 loading 放开（否则又并发）
            var handed = false
            com.lihuan.bili.data.DebugLog.log("OPEN", "拉流开始 cursor=$cursor 已有=${posts.size}条")
            // 12 秒硬超时：签名页在重载 / aBogus 卡住时，请求会在 awaitReady 里干等 20 秒，
            // 界面就一直是「正在刷抖音…」，用户只能看着转。超时就把「重试」还给他
            runCatching {
                kotlinx.coroutines.withTimeout(12_000) {
                    DouyinApi.feed(w, cursor, 20, DouyinCache.refreshIndex)
                }
            }
                .onSuccess { page ->
                    // 每次进来抖音都是同一批：抖音推荐流第一页本身就高度重复，我们以前
                    // 又把「离开时清空列表」和「回来重新拉第一页」配在一起，于是每次点进来
                    // 看到的还是刚才那几条。这里把刷过的 id 记在本机（最近 2000 条），
                    // 新回来的这一页先滤掉见过的
                    val seen = DySeen.load()
                    val fresh = page.list.filter {
                        it.id !in seen &&
                            DySeen.sigOf(it).let { s -> s.isEmpty() || s !in seen } &&
                            it.id !in negIds && posts.none { p -> p.id == it.id }
                    }
                    // 再筛掉太老的：老是刷到几个月前的旧视频，也是「怎么又是它」的来源
                    val cutoff = System.currentTimeMillis() - 30L * 86_400_000L
                    val recent = fresh.filter { it.createTime <= 0L || it.createTime >= cutoff }
                    val use = if (recent.isNotEmpty()) recent else fresh
                    // ★ 25.49.36：一页只给出 1 条新货时，下一包换一批再试。
                    // 25.49.35 的日志里，翻 11 页（每页 200~350KB）只拿到 12 条新的，
                    // 其中 8 页是「拿到 6~7 条、新 1~2 条」—— 服务端把老货又塞回来了。
                    // probe10/11 实测：同一个 cursor 换 refresh_index 系数就换一整批，
                    // 所以低产的一页之后轮换一下，别再顺着同一个 ref 一路蹭
                    if (use.isNotEmpty() && use.size <= 1) {
                        DouyinCache.refreshIndex = (DouyinCache.refreshIndex + 1) % 3
                        com.lihuan.bili.data.DebugLog.log(
                            "DEDUP",
                            "这一页只回 ${use.size} 条新货 → 下一包换批 refresh_index=${DouyinCache.refreshIndex}",
                        )
                    }
                    if (use.isEmpty() && emptyRounds < 2) {
                        // 整页都刷过了：直接再要一页，别把重复的摆回来
                        emptyRounds += 1
                        // ★ 24.88：服务端的 max_cursor 一页只往前挪 2（因为一页 12 条里只有
                        // 2 条能播，其余全是图文），「整页都见过」就这么一页一页磨原地打转。
                        // 这里强制往前跳一截，才可能翻到真正没看过的内容
                        // ★ 25.03：最多换 3 页。25.02 的日志里一次进场换了 10 页，
                        // 一页接口 200KB+，光这一项就 7MB —— 移动网络上白烧
                        cursor = maxOf(page.cursor, cursor + 20)
                        hasMore = page.hasMore
                        com.lihuan.bili.data.DebugLog.log("OPEN", "整页都见过，换一页 到 cursor=$cursor")
                        // ★ 25.49.17：连打 7 包 200KB 的 tab/feed，把播放中的那条挤到零字节。
                        // 25.49.14 日志 13:57:33~13:57:54 就是一条 7 连换页的长链，同一段里
                        // 全是 [WAIT] 零字节 0.6s/1.2s 和 1.3~1.8s 的首帧 —— 用户看到的卡顿。
                        // 现在最多换 2 页，且两包之间让 700ms 给播放器抢带宽
                        kotlinx.coroutines.delay(700)
                        // ★ 25.05：不放开 loading，直接接着这一轮往下翻
                        handed = true
                        loadMore(force = true, chain = true)
                        return@onSuccess
                    }
                    // ★ 24.91：翻完还是全见过 —— ★ 25.49.5 改了行为：
                    // 用户要的是「像官方那样一直往下刷、一直有」，而不是刷到一半弹一句
                    // 「没有没看过的了，点刷新再要一批」。所以这里不再停下、也不再弹提示：
                    // ① 先把这几页里当前列表还没摆过的接上（偶尔重复没关系，官方也这样）；
                    // ② 真的一条都接不上（服务端一直回同一批），跳一段游标再要，最多 5 轮就歇着。
                    if (use.isEmpty()) {
                        // ★ 25.49.10：撤销 25.49.9 给这里加的那三道（seen / 指纹）闸。
                        // 加了之后「整页都见过」再也补不上货，于是每一轮都要再跳游标再要一页，
                        // 日志里就是两秒一次「拉流开始」、十几包 200KB 的列表接口 —— 这是这一版
                        // 比上一版费流量、进分区还黑屏的直接原因。
                        // 退回 25.49.8 的口径：只挡「当前列表里已经有的」和「不感兴趣的」，
                        // 允许偶尔重复（官方流也这样），换来的是画面马上有东西、请求不再刷屏
                        val seenNow = DySeen.load()
                        val can = page.list.filter { np ->
                            np.id.isNotBlank() && !isNeg(np) && posts.none { it.id == np.id }
                        }
                        // ★ 25.49.14：25.49.10 把这批「整页都见过」的补货放宽成「只要列表里没有就接」，
                        // 于是几分钟前刚看过的片子又被接了回来 —— 用户原话「经常重复的，看的很烦」。
                        // 现在分两层：先只接真没看过的；一条都没有，才拿 1 条旧片垫一下，
                        // 且单独打一行日志，下一份日志就能数出「服务端到底还给不给新货」
                        val freshS = can.filter { np ->
                            np.id !in seenNow && DySeen.sigOf(np).let { it.isEmpty() || it !in seenNow }
                        }
                        // ★ 25.49.21：连「这次运行里已经翻到过的」也一并避开
                        val notShown = can.filter { np -> !DouyinCache.shownRecently(np.id) }
                        val salvage = when {
                            // ★ 25.49.33：垫 1 条 → 垫 3 条。
                            // 25.49.32 的日志：22 秒里 13 次「整页都见过」，每次只接 1 条，
                            // 而用户两秒滑一条 —— 手里的货永远追不上手指，滑到空页就停住。
                            // 一页 200KB 都花了，那就把这一页里能用的都接上
                            freshS.isNotEmpty() -> freshS
                            notShown.isNotEmpty() -> notShown.take(3)
                            else -> can.take(3)
                        }
                        if (freshS.isEmpty() && salvage.isNotEmpty()) {
                            com.lihuan.bili.data.DebugLog.log(
                                "DEDUP",
                                "这一页没有新货，重复垫 1 条 id=${salvage.first().id.takeLast(6)} " +
                                    "旧片=${can.size} 条 未曝光=${notShown.size}",
                            )
                        }
                        emptyRounds = 0
                        // ★ 25.49.35：这一整页全是看过的 → 说明「这一批额度」用完了。
                        // 探针实测（probe10）：同一个 cursor=0，把 refresh_index 换成 1/2，
                        // 回来的是一批完全不重合的货；而 cursor 往前翻也能拿到新的。
                        // 所以真没新货时**换一批 + 游标归零**，别在原地拿同一页反复磨
                        if (freshS.isEmpty()) {
                            DouyinCache.refreshIndex = (DouyinCache.refreshIndex + 1) % 3
                            cursor = 0
                            com.lihuan.bili.data.DebugLog.log(
                                "DEDUP",
                                "这一批没新货 → 换批 refresh_index=${DouyinCache.refreshIndex}",
                            )
                        } else {
                            cursor = maxOf(page.cursor, cursor + 20)
                        }
                        hasMore = true
                        err = null
                        if (salvage.isNotEmpty()) {
                            posts = (posts + salvage).distinctBy { it.id }
                            DouyinCache.putPool(salvage)
                            DySeen.mark(salvage.map { it.id })
                            stallRounds = 0
                            loading = false
                            com.lihuan.bili.data.DebugLog.log(
                                "OPEN",
                                "补货 接上 ${salvage.size} 条/共${posts.size}条",
                            )
                            return@onSuccess
                        }
                        stallRounds += 1
                        loading = false
                        com.lihuan.bili.data.DebugLog.log(
                            "OPEN",
                            "这一页全在列表里，第${stallRounds}次换游标再要",
                        )
                        if (stallRounds <= 5) {
                            val f = force
                            scope.launch {
                                kotlinx.coroutines.delay(400)
                                loadMore(force = f)
                            }
                        } else {
                            // ★ 25.49.15：用户「划着划着就划不动了」就是这里 ——
                            // 列表只有 29 条，服务端连着 5 轮只回看过的，补货又被卡死，
                            // pager 到底了，再往上划没有任何东西，手势就跟「卡住」一样。
                            // 宁可回填几条旧的让人还能继续划（官方流也会绕回来），也别把人钉死在最后一格
                            val lastIds = posts.takeLast(6).map { it.id }.toSet()
                            // ★ 25.49.21：回填优先挑这次还没翻到过的，别把刚才那几条又摆回来
                            val backPool = DouyinCache.pool
                                .filter { it.id !in lastIds && !isNeg(it) }
                            val backFresh = backPool.filter { !DouyinCache.shownRecently(it.id) }
                            val back = (if (backFresh.size >= 3) backFresh else backPool)
                                .shuffled()
                                .take(10)
                            stallRounds = 0
                            if (back.isNotEmpty()) {
                                posts = (posts + back).distinctBy { it.id }
                                com.lihuan.bili.data.DebugLog.log(
                                    "OPEN",
                                    "到底了没新片，回填 ${back.size} 条旧的/共${posts.size}条（保证还能往下划）",
                                )
                            } else {
                                dyTip = "这批真没了，下拉刷新再要一批"
                            }
                        }
                        return@onSuccess
                    }
                    val add = use
                    emptyRounds = 0
                    stallRounds = 0
                    posts = (posts + add).distinctBy { it.id }
                    DouyinCache.putPool(add)
                    // ★ 25.49.25：这里原来是「补货进列表就记成看过」，等于把还没露脸的
                    // 也永久拉黑（日志 `可选=0` 的另一半原因）。记账统一挪到真正翻到那一条时
                    cursor = page.cursor
                    hasMore = page.hasMore
                    err = null
                    retryCount = 0
                    loggedIn = DouyinSign.loggedIn()
                    com.lihuan.bili.data.DebugLog.log(
                        "OPEN",
                        "拉流完成 拿到=${page.list.size}条 新=${add.size}条/共${posts.size}条 " +
                            "耗时=${System.currentTimeMillis() - t0}ms",
                    )
                    // ★ 24.79：补货。接口一页经常只给 2 条能播的，
                    // 「剩 3 条才补」等于刚进来就没货。
                    // ★ 25.19：目标从 8 条降到 5 条、每轮之间等 700ms —— 用户说「比官方费流量、
                    // 也没那么顺」，日志里一页 130~260KB 只换回 1 条能播的，为了凑 8 条连拉
                    // 好几页，全是在后台白烧。5 条够滑一阵，缺了再补。
                    // 楼中楼正在用那只 WebView 时不补（它会和评论面板抢页面）
                    if (posts.size >= 5) fillRounds = 0
                    if (posts.size < 5 && hasMore && fillRounds < 2 && !com.lihuan.bili.data.DouyinApi.replyBusy) {
                        fillRounds += 1
                        scope.launch {
                            kotlinx.coroutines.delay(700)
                            if (!loading && !com.lihuan.bili.data.DouyinApi.replyBusy) loadMore()
                        }
                    }
                }
                .onFailure { e ->
                    err = when (e) {
                        is kotlinx.coroutines.TimeoutCancellationException -> "拉得太慢，超时了，点「重试」再来"
                        is DouyinApi.NeedLogin -> "抖音要登录：点下面「登录抖音」扫一次码"
                        else -> e.message ?: "拿不到推荐流"
                    }
                    // ★ 25.01：刚进分区时签名页常还没热透，第一次请求十有八九超时/拿不到。
                    // 以前就停在这个错误页上等人点「重试」，现在自己悄悄再试两次
                    // ★ 25.49.30：25.49.29 日志里有一条「拉流失败，自动重试第1次：The coroutine was
                    // canceled because it left the composition」—— 退出分区那种取消也当成失败去重试了，
                    // 白记一笔账。取消就不要再排重试
                    if (e !is DouyinApi.NeedLogin &&
                        (e is kotlinx.coroutines.TimeoutCancellationException ||
                            e !is kotlinx.coroutines.CancellationException) &&
                        retryCount < 2
                    ) {
                        retryCount += 1
                        retryLater = true
                        com.lihuan.bili.data.DebugLog.log("OPEN", "拉流失败，自动重试第${retryCount}次：${err}")
                    }
                }
            if (!handed) loading = false
            if (retryLater) {
                kotlinx.coroutines.delay(1500L)
                if (hasMore) loadMore()
            }
        }
    }

    // 每次进抖音分区都重新读一次登录态：「我的」页登录/退出之后回来要立刻生效，
    // 不能还拿着进页面那一刻的旧状态
    LaunchedEffect(active, homeReset) {
        val now = DouyinSign.loggedIn()
        if (now != loggedIn) {
            loggedIn = now
            posts = emptyList()
            cursor = 0
            hasMore = true
            err = null
            loading = false
        }
    }

    // 签名页不在这里建了：HomePage 里有一只常驻的（DouyinBridge），
    // 它在抖音没开的时候就跑好了签名 + 预取第一页，这里等它出现即可
    LaunchedEffect(web, loggedIn) { if (loggedIn && web != null && posts.isEmpty()) loadMore() }
    LaunchedEffect(homeReset, loggedIn) { if (loggedIn && posts.isEmpty()) loadMore() }

    LaunchedEffect(pagerState.currentPage, posts.size) {
        // ★ 24.77：提前到「还剩 3 条」就补货（以前是 2 条）。一页现在回 12 条，
        // 但拉一次要 1.7~8 秒，滑得快就会把列表滑空 → 停在那儿划不动
        // ★ 25.02：再提前到剩 5 条。接口一次 1.7~8 秒，剩 3 条时滑得快还是会滑空，
        // 用户感觉就是「刷着刷着突然卡住、要等」
        // ★ 25.19：门槛从「剩 5 条」收到「剩 3 条」，而且只往 3 条那条线上补。
        // 以前手里 5 条就开始补，补回来的又只有 1 条能播，于是每滑一条就再打一包
        // （一包 130~260KB，日志里 20 秒打了十几包）—— 后台白烧流量、还把 WebView 抢走
        if (posts.isNotEmpty() && pagerState.currentPage >= posts.size - 3) loadMore()
    }

    /**
     * ★ 25.49.23：把「补货」从「撞墙才补」改成「一直保持 4 条余量」。
     *
     * 25.49.22 的日志写得很直白：一页 tab/feed 要 1.7~2.5 秒，回来 12 条里只有 2 条能播，
     * 而用户 18 秒能滑掉 11 条 —— 于是必然滑到空档，看到的就是那屏「正在加载下一条…」。
     * 光靠「剩 3 条时补一包」永远追不上，得在他还在看的时候就把后面的货备出来：
     * 只要余量 ≤ 4 就一轮一轮地要，直到余量回满或者服务端没货。
     * 每轮之间留 1.2 秒给正在播的那条抢带宽（25.49.17 的教训：连打会让首帧掉到零字节）。
     */
    LaunchedEffect(pagerState.currentPage, posts.size, hasMore, loggedIn) {
        if (!loggedIn || !hasMore) return@LaunchedEffect
        if (posts.size - pagerState.currentPage > 4) return@LaunchedEffect
        kotlinx.coroutines.delay(500)
        var guard = 0
        while (hasMore && !loading && posts.size - pagerState.currentPage <= 4 && guard < 5) {
            val before = posts.size
            loadMore()
            kotlinx.coroutines.delay(1200)
            guard += 1
            // 这一轮真进了货就把计数清掉，可以接着顶；连着 5 轮都不进，就别再刷接口了
            if (posts.size > before) guard = 0
        }
    }

    /**
     * ★ 25.49.32：滑到「垫出来的空页」不许把人晾在那儿。
     *
     * 25.49.31 的日志：22:14:30.803 `翻到第20条 p=`、22:14:32.246 `翻到第21条 p=`，
     * 两次都是空 id（= 滑出了真实列表，停在垫片上），而补货那一轮一页只回来 1 条新的，
     * 用户就只能看着「正在加载下一条…」。现在的规矩：
     *   ① 一停到空页就 force 补一次（不看节流）；
     *   ② 2.2 秒还进不了货，退回最后一条真视频，顺手再要一批 ——
     *      宁可停在一条能播的画面上，也不留一屏假 loading。
     */
    LaunchedEffect(pagerState.currentPage, posts.size) {
        val at = pagerState.currentPage
        if (posts.isEmpty() || at < posts.size) return@LaunchedEffect
        // ★ 25.49.33：**这里不许再把请求打出去第二轮**。
        // 25.49.32 的日志 22:26:47~22:26:57 里 `停在空页 6/7/8/14` 连着四次，
        // 每次后面都跟一次 `拉流开始`；而这个 effect 的 key 是 (currentPage, posts.size)，
        // 每进一条新货就重来一次 —— 15 次拉流有一半是它叫出来的。
        // 现在：正在拉就只等结果，不另起一炉；确实空着才补一次。
        if (!loading) {
            com.lihuan.bili.data.DebugLog.log(
                "PAGE",
                "停在空页 ${at + 1}（实有 ${posts.size} 条），补一次",
            )
            loadMore(true)
        }
        kotlinx.coroutines.delay(2_600)
        if (pagerState.currentPage >= posts.size && posts.isNotEmpty()) {
            com.lihuan.bili.data.DebugLog.log(
                "PAGE",
                "空页 ${pagerState.currentPage + 1} 2.6 秒没等到货，退回第${posts.size}条",
            )
            runCatching { pagerState.scrollToPage(posts.lastIndex) }
            dyTip = "这条流到底了，正在换一批"
        }
    }

    // 真自己滑了一下抖音：之后拍到的视频才允许自动播。
    LaunchedEffect(pagerState.isScrollInProgress) {
        if (pagerState.isScrollInProgress) DyAutoGate.armed = true
    }

    // 看过的记一笔：抖音的历史接口要是没返回，这个「本机看过」还能兜底
    LaunchedEffect(pagerState.currentPage) {
        val at = pagerState.currentPage
        val p = posts.getOrNull(at)
        if (p != null && p.id.isNotBlank()) {
            DyHistory.add(p)
            watchHist = DyHistory.load()
            // 这一条真的露脸了：立刻记进「看过」，下次拉流就不会再推同一条
            runCatching { DySeen.mark(listOf(p.id)) }
            runCatching { DySeen.markSig(listOf(DySeen.sigOf(p))) }
            // 主页/收藏/历史这些列表里，抖音给的是没有 play_addr 的条目（图文、直播回放），
            // 以前直接把这类条目丢掉 = 一页 20 条只剩 6 条。现在留着卡片，滑到它时
            // 单独打一次详情换播放地址，换不到就由这一条自己把「打不开」写在画面上
            if (p.play.isBlank()) {
                val w = web
                if (w != null) {
                    scope.launch {
                        val f = runCatching { DouyinApi.fillPlay(w, p) }.getOrNull()
                        if (f != null && f.play.isNotBlank() && posts.getOrNull(at)?.id == p.id) {
                            posts = posts.toMutableList().also { it[at] = f }
                        }
                    }
                }
            }
        }
    }

    // ★ 24.69：全屏里上下滑换视频时，把全屏「交接」给新的一条。
    // 以前的做法是上一格退出全屏（窗口被按回竖屏）→ 新的一条再重新进全屏，
    // 中间那一下手机还横着、窗口已经竖了，整屏 UI 就被横着画成竖版，看着就是
    //「自动旋转又转回来」。现在横屏不动，只换片子（竖片在全屏里左右留黑边）
    // ★ 24.71：交接只认「刚走掉的那一页确实在放全屏」。
    // 以前判据是 DyFullscreen.on（= fullscreen || 当前是横屏）：只要有一格残留着
    // fullscreen=true 它就变成 true，于是纯竖屏刷视频翻页也会被交接、被锁成横屏 ——
    // 用户录屏里「竖着刷、滑一下整屏突然转过去，过一会儿又转回来」就是这一下
    var dyPageId by remember { mutableStateOf("") }
    // ★ 25.49.7：自动翻下一条的闸门。25.49.6 的日志里，一进抖音分区就
    // 「翻到第1条 → 第2条 → … → 第24条」在 1.7 秒内走完（三次进场都是），
    // 用户录屏就是「进来嗖嗖闪二十几条、中间一堆封面一闪而过」。
    // 根子是每建一格播放器就先抛一次 STATE_ENDED（p=0 u=0，还没装源），
    // onEnded 照样往下翻，下一格再抛一次 —— 一条链把整屏滑到底。
    // 除了下面「真播完才算结束」的判据，这里再压一道：同一时间只许翻一次
    val autoNextAt = remember { longArrayOf(0L) }
    LaunchedEffect(pagerState.currentPage) {
        val at = pagerState.currentPage
        val now = posts.getOrNull(at)?.id.orEmpty()
        val prev = dyPageId
        dyPageId = now
        // ★ 24.72：不管有没有交接，翻页都要让所有格子对一次账 ——
        // 「不是自己掌着全屏就把 fullscreen 清掉」这件事不能只靠 play 变化来触发
        DyFsHold.bump()
        com.lihuan.bili.data.DebugLog.log(
            "PAGE",
            "翻到第${at + 1}条 p=${now.takeLast(6)} 全屏owner=${DyFsHold.postId.takeLast(6).ifBlank { "-" }}",
        )
        // ★ 25.49.21：记一份「这次运行里真翻到过」，补货/回填靠它避开刚看过的
        DouyinCache.markShown(now)
        if (prev.isBlank() || now.isBlank() || prev == now) return@LaunchedEffect
        // 走掉的那条根本没在放全屏：一个字段都不许交接，新的一条老老实实竖着播
        if (DyFsHold.postId != prev) return@LaunchedEffect
        DyFsHold.postId = now
        DyFsHold.force = true
        DyFsHold.at = System.currentTimeMillis()
        com.lihuan.bili.data.DebugLog.log("CM", "全屏交接 $prev → $now")
    }

    val owner = LocalLifecycleOwner.current
    var foreground by remember { mutableStateOf(true) }
    // ★ 24.71：整页被拆掉（退出抖音分区）时兜一次底：全屏标记清掉、系统栏还回去。
    // 系统栏现在只由各格那条 LaunchedEffect 管，格子被拆时它已经没有机会跑 onDispose 了
    val dyCtx = androidx.compose.ui.platform.LocalContext.current
    DisposableEffect(Unit) {
        onDispose {
            DyFullscreen.on = false
            // ★ 24.74：离开分区时把「横屏是我们锁的」这个账也清了，别让首页带着横屏出去
            DyLand.locked = false
            runCatching {
                val act = findActivity(dyCtx)
                act?.requestedOrientation =
                    android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                val ctrl = act?.window?.let {
                    androidx.core.view.WindowCompat.getInsetsController(it, it.decorView)
                }
                ctrl?.systemBarsBehavior =
                    androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
                ctrl?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            }
        }
    }
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> foreground = false
                Lifecycle.Event.ON_START -> foreground = true
                else -> {}
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }

    val cookie = remember(loggedIn) { DouyinSign.cookie() }

    // ★ 24.74：物理方向传感器。整页只挂这一只，所有格子的「横过来就全屏」都看它。
    // 以前是每格自己读 LocalConfiguration：窗口转屏有过渡期，读到的值是滞后的，
    // 退出全屏后新摆进来的格子拿到的还是「横的」，于是自己又进全屏 —— 循环就是这么来的
    DisposableEffect(Unit) {
        val sm = dyCtx.getSystemService(android.content.Context.SENSOR_SERVICE)
            as? android.hardware.SensorManager
        val el = if (sm == null) null else object :
            android.view.OrientationEventListener(dyCtx, android.hardware.SensorManager.SENSOR_DELAY_NORMAL) {
            override fun onOrientationChanged(orientation: Int) {
                if (orientation == ORIENTATION_UNKNOWN) return
                // 55~125 / 235~305 算「横着」；中间留 40° 死区，临界姿态不会来回触发
                DyOrient.push(orientation in 55..125 || orientation in 235..305)
            }
        }
        runCatching { el?.enable() }
        onDispose { runCatching { el?.disable() } }
    }

    // 窗口**真的**转过去/转回来时记一笔：跟上面「手机姿态」对照着看，
    // 就能一眼看出是哪一边在乱动（用户反馈问题时发日志过来用）
    val dyRootCfg = androidx.compose.ui.platform.LocalConfiguration.current
    LaunchedEffect(dyRootCfg.orientation) {
        com.lihuan.bili.data.DebugLog.log(
            "ROT",
            "窗口变成" + if (dyRootCfg.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE)
                "横屏" else "竖屏",
        )
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            // 这一页永远是黑的：抖音就应该是黑底。以前没内容时铺页面浅色底，点进来先
            // 出来一整屏白（上面还有「正在刷抖音…」的卡片），等流拉到了再翻成黑、再出视频 ——
            // 用户说的「上面还是白的 / 不是整页一次进去」就是这三段。现在从头到尾黑底，
            // 视频第一帧到了才画东西
            .background(Color.Black)
            .pointerInput(Unit) {
                // 水平手势在这一层统一处理（竖屏/全屏都能拿到）：
                // 从最左边缘 ≤28dp 起手右滑 = 退出抖音；其余左右拖 = 快进快退
                var dx = 0f
                var fromMs = 0L
                var totMs = 0L
                var seeking = false
                var edgeExit = false
                fun fmt(ms: Long): String {
                    val s = (ms / 1000L).coerceAtLeast(0L)
                    return "%d:%02d".format(s / 60L, s % 60L)
                }
                detectHorizontalDragGestures(
                    onDragStart = { o ->
                        dx = 0f
                        edgeExit = o.x <= 28.dp.toPx()
                        val d = runCatching { DySeek.player?.duration ?: 0L }.getOrDefault(0L)
                        totMs = if (!edgeExit && d in 1L..86_400_000L) d else 0L
                        fromMs = if (totMs > 0L) {
                            runCatching { DySeek.player?.currentPosition ?: 0L }.getOrDefault(0L)
                        } else {
                            0L
                        }
                        seeking = false
                        dySeekTo = fromMs
                    },
                    onHorizontalDrag = { _, d ->
                        dx += d
                        if (totMs <= 0L) return@detectHorizontalDragGestures
                        seeking = true
                        DyAutoGate.armed = true
                        val delta = (dx / size.width.toFloat().coerceAtLeast(1f)) * 60_000f
                        val target = (fromMs + delta.toLong()).coerceIn(0L, totMs)
                        dySeekTo = target
                        val arrow = if (delta >= 0f) "快进 " else "快退 "
                        dySeekHint = arrow + (kotlin.math.abs(delta) / 1000L).toInt() + " 秒   " +
                            fmt(target) + " / " + fmt(totMs)
                    },
                    onDragEnd = {
                        if (seeking && totMs > 0L) {
                            runCatching { DySeek.player?.seekTo(dySeekTo) }
                            dySeekHint = null
                        } else if (dx > 90.dp.toPx() && (edgeExit || totMs <= 0L)) {
                            // 从边缘起手，或者这条片子还没就绪（时长未知）→ 右滑照旧退出抖音
                            onExit()
                        }
                        seeking = false
                        totMs = 0L
                    },
                    onDragCancel = {
                        seeking = false
                        totMs = 0L
                        dySeekHint = null
                    },
                )
            },
    ) {
        // 评论面板占 58%：打开时整块视频跟着缩到上面 42%，视频在评论框上面继续播
        // （跟竖屏详情页一个路子）；不放评论时就是满屏
        val sheetH = maxHeight * 0.58f
        val commentOpen = commentFor != null

        // 返回键：开着评论先关评论，开着头像面板先关面板，都没有才退出抖音回上一层。
        // 以前这里没人接，全局那个返回直接把首页切回推荐页 —— 用户说「手势返回直接回首页」
        BackHandler(enabled = active) {
            when {
                commentFor != null -> commentFor = null
                loginOpen -> loginOpen = false
                accountOpen -> accountOpen = false
                // 弹在上面的面板先关掉（我的 / UP 主空间）；关面板＝退回原来那批流，不再多留一层
                mineOpen -> {
                    mineOpen = false
                    mineBack = false
                    if (origin == DyOrigin.MINE) restoreFeed()
                }
                userFor != null -> {
                    userFor = null
                    spaceBack = null
                    if (origin == DyOrigin.USER) restoreFeed()
                }
                // 从搜索结果点进来的：返回＝回到搜索面板（结果还在），不是首页
                origin == DyOrigin.SEARCH -> searchOpen = true
                // 从 UP 主空间 / 我的列表点进来的：返回＝先回那个面板，再关面板才回原来那批流
                origin == DyOrigin.USER && spaceBack != null -> userFor = spaceBack
                origin == DyOrigin.MINE && mineBack -> mineOpen = true
                origin != DyOrigin.NONE -> restoreFeed()
                else -> onExit()
            }
        }
        if (!loggedIn) {
            // 没登录就停在门这里，不去拉流（用户要求：没登录进抖音分区提示需要登录）
            Column(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                BasicText("抖音", style = AppText.title(30f).copy(color = Color(0x33FFFFFF)))
                Spacer(Modifier.height(18.dp))
                Column(
                    Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0x1AFFFFFF))
                        .padding(horizontal = 24.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    BasicText(
                        "需要登录抖音账号",
                        style = AppText.normal(14f).copy(color = Color(0xEEFFFFFF)),
                    )
                    Spacer(Modifier.height(8.dp))
                    BasicText(
                        "点下面的按钮，在弹出的抖音网页里用抖音 App 扫码；扫完点「完成」回来就能刷了",
                        style = AppText.normal(11f).copy(
                            color = Color(0xA6FFFFFF),
                            lineHeight = 17.sp,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        ),
                    )
                    Spacer(Modifier.height(16.dp))
                    Pill("登录抖音") { loginOpen = true }
                }
            }
        } else if (posts.isEmpty()) {
            // 黑底上的空态：字改成浅色（以前是浅底深字，换黑底就全看不见了）
            Column(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                BasicText("抖音", style = AppText.title(30f).copy(color = Color(0x33FFFFFF)))
                Spacer(Modifier.height(18.dp))
                Column(
                    Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0x1AFFFFFF))
                        .padding(horizontal = 24.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    BasicText(
                        if (loading) "正在刷抖音…" else "抖音还没加载出来",
                        style = AppText.normal(12.5f).copy(color = Color(0xEEFFFFFF)),
                    )
                    err?.let {
                        Spacer(Modifier.height(8.dp))
                        BasicText(it, style = AppText.normal(11f).copy(color = Color(0xFFFF8A80)))
                    }
                    Spacer(Modifier.height(14.dp))
                    Pill(if (err == null) "刷新" else "重试") {
                        err = null
                        loading = false
                        hasMore = true
                        loadMore()
                    }
                }
            }
        } else {
            VerticalPager(
                state = pagerState,
                // ★ 25.21：往上滑卡、往下滑不卡，根子就在这个数字上。
                // 25.20 日志：往下滑那条 `[PLAY] 轮到这条 … 已有源=true` 直接出画（400~600ms）；
                // 往上滑每一条都是 `[LOAD] #1 开始` → 从零重新拉流，4000ms 才出首帧
                // （22:44:12 那条还先 `[WAIT] 零字节` 再 `[FALLBACK] 换线路`，3499ms）。
                // 原因是 pager 只留 ±1 屏：滑走两屏，那一格就被拆掉，onDispose 里
                // player.stop() + release() 把已经下好的缓冲全扔了；往回流只能重来。
                // 改成 ±2 屏：刚看过的那条还活着、缓冲还在，往回滑就是「就地续上」
                // ★ 25.49.8：±2 → ±1。五个格子同时活着就是五个 ExoPlayer + 五个解码器，
                // 滑起来掉帧、内存也紧；现在下一条的首块会先进磁盘缓存，
                // 往回滑直接命中缓存重开（不走网），±1 够用
                // ★ 25.49.13：±1 → 提前两面（只往前，不往后）。
                // 25.49.12 的日志把封面闪现的原因写得很清楚：用户每 2~3 秒滑一条，
                // 而「下一条」从 OPEN 到出首帧要 3~4.6 秒（移动网络到抖音的往返本身就 1.8~2 秒，
                // 日志里一条条 `[WAIT] 零字节 0.6s/1.2s/1.8s`），等它出帧人已经滑到了。
                // 提前两条准备，等滑过去时首帧早在缓存里了 —— 只往前留两条，往回仍靠磁盘缓存，
                // 所以同时活着的是 3 只播放器（25.49.8 的 ±2 是 5 只，那才掉帧）
                // ★ 25.49.33：提前两面 → 只提前一面。
                // 25.49.32 的日志：5 秒心跳里 `本 App +23336KB（均 4778KB/s）`，
                // `[WARM] 预载停在 2229ms 下了 12903KB 累计` —— 进分区 20 秒里
                // 三只播放器各吃了 4~6 秒缓冲（约 12.9MB），而用户正看的那条同时在
                // 抢同一根管子（639652 三次零字节就是这么来的）。
                // 现在同时只活两只（当前 + 下一条），下一条的缓冲也只走到 400ms 就停，
                // 带宽先保证「正在看的那一条」不卡
                beyondViewportPageCount = 1,
                // ★ 25.03：pager 自己的 key 也要按作品 id 给。
                // 以前只在页面内部套了一层 key(p.id)，列表一追加下一条（拉流一回来就是一次），
                // pager 按「下标」重排，这一格连同播放器被拆掉重建 —— 25.02 的日志里
                // 同一条片子两秒内被拆了四五次，每次都从 0 重新下载，这才是「十几兆每秒」的主因
                key = { i -> posts.getOrNull(i)?.id ?: "dy-$i" },
                // 评论打开时整块视频缩到上面，剩下的高度留给评论面板
                modifier = Modifier.fillMaxSize().padding(bottom = if (commentOpen) sheetH else 0.dp),
            ) { page ->
                val p = posts.getOrNull(page)
                if (p == null) {
                    // 25.49.22：占位页 —— 滑到还没到货的格子，给一屏「正在加载」，
                    // 顺便再踢一脚 loadMore（已在拉的话它自己会忽略）
                    DyTailLoading(cover = posts.lastOrNull()?.cover.orEmpty(), page = page) {
                        if (!loading) loadMore()
                    }
                    return@VerticalPager
                }
                key(p.id) {
                    DouyinSlot(
                        post = p,
                        posts = posts,
                        index = page,
                        onGoTo = { i ->
                            if (i in posts.indices) scope.launch { pagerState.scrollToPage(i) }
                        },
                        play = active && foreground && page == pagerState.currentPage,
                        web = web,
                        // ★ 25.49.13：当前 + 后面两条都预载。+2 那条只走 warmStop 的
                        // 那一小段（400ms 缓冲就停），字节留在磁盘缓存里，滑到就是现成的首帧
                        // ★ 25.49.21：收到「当前 + 下一条」。25.49.20 的日志（17:14:28~45，
                        // 移动网络）里一进场就是三条同时 [LOAD] #1 开始、每条 2MB 上下，
                        // 同一段里 B 站接口全被挤到 4~6 秒（view 5950ms、relation 5250ms、
                        // playurl 4302ms、tab/feed 6471ms），用户体感就是「有时候会卡」。
                        // 少开一格预载，让正在播的和下一条先吃饱
                        preload = page == pagerState.currentPage || page == pagerState.currentPage + 1,
                        // 缩起来的时候视频按「完整显示」来，别把竖屏片裁成一条
                        compact = commentOpen,
                        loggedIn = loggedIn,
                        liked = p.id in liked,
                        onToggleLike = {
                            val want = p.id !in liked
                            // ★ 24.58：这里以前写反了 —— want 为真（要赞）时执行的是「减」，
                            // 等于每次点都把自己从集合里删掉，心永远是空心
                            liked = if (want) liked + p.id else liked - p.id
                            // ★ 24.54：刚点赞的排到「我的 → 点赞」最前面（取消就摘掉）
                            if (want) DyMineStore.pin(DouyinApi.MyKind.LIKE, p)
                            else DyMineStore.unpin(DouyinApi.MyKind.LIKE, p.id)
                            dyTip = if (want) "已点赞" else "已取消点赞"
                        },
                        showFollow = p.followed == false && p.id !in followedLocal,
                        onFollow = {
                            val name = p.author
                            val w = web
                            if (w == null || !loggedIn) {
                                dyTip = "关注没同步：抖音还没登录"
                            } else {
                                followedLocal = followedLocal + p.id
                                dyTip = "正在关注 $name…"
                                DouyinWork.scope.launch {
                                    val r = runCatching {
                                        DouyinApi.setFollow(w, p.secUid, "", true)
                                    }.getOrDefault("FAIL:ERR")
                                    val ok = r == "API" || r == "CLICK"
                                    if (!ok) followedLocal = followedLocal - p.id
                                    dyTip = if (ok) "已关注 $name" else when (r.removePrefix("FAIL:")) {
                                        "NOLOGIN" -> "关注没同步：抖音没登录"
                                        "NOBTN" -> "关注没同步：没找到关注按钮"
                                        "NOEFFECT" -> "关注没同步：抖音没响应"
                                        "NOSEC" -> "关注没同步：缺作者信息"
                                        else -> "关注没同步（" + r.removePrefix("FAIL:") + "）"
                                    }
                                }
                            }
                        },
                        onComment = { commentFor = p },
                        onToggleCollect = {
                            val want = p.id !in collected
                            collected = if (want) collected + p.id else collected - p.id
                            // 点下去马上给个反馈，不用等接口回来
                            dyTip = if (want) "已收藏" else "已取消收藏"
                            if (loggedIn && web != null) {
                                // 登录了就走抖音真正的收藏接口（页面现签）；成了就报「已收藏到你的抖音」，
                                // 被拒就老实说被拒（星标留在本机，不当成已同步）
                                DouyinWork.scope.launch {
                                    val r = runCatching {
                                        DouyinApi.setCollect(web, p.id, want)
                                    }.getOrDefault("FAIL:ERR")
                                    val why = when (r.removePrefix("FAIL:")) {
                                        "NOLOGIN" -> "签名页没登录"
                                        "NOBTN" -> "页面上没找到收藏按钮"
                                        "NOEFFECT" -> "点了没生效"
                                        else -> "接口和页面都拒了"
                                    }
                                    val okApi = r == "API" || r == "CLICK"
                                    // ★ 24.54：真收藏成功就把这条插到「我的 → 收藏」最前面；取消则摘掉
                                    // ★ 24.78：不管接口成没成，只要用户点了收藏就置顶 ——
                                    // 以前套在 okApi 里，接口一失败这条就没被 pin，进「我的」
                                    // 只能按服务端顺序排在最后（用户反馈的原话：别放最后一位）
                                    if (want) {
                                        DyMineStore.pin(DouyinApi.MyKind.COLLECT, p)
                                    } else {
                                        DyMineStore.unpin(DouyinApi.MyKind.COLLECT, p.id)
                                    }
                                    dyTip = when {
                                        r == "API" && want -> "已收藏到你的抖音"
                                        r == "API" -> "已取消收藏"
                                        r == "CLICK" && want -> "已收藏到你的抖音"
                                        r == "CLICK" -> "已取消收藏"
                                        want -> "没收藏成功（$why），先记在本机"
                                        else -> "没取消成功（$why），先在本机取消"
                                    }
                                }
                            } else {
                                // 没登录：也照「最新的在最前」摆到本机收藏里
                                if (want) DyMineStore.pin(DouyinApi.MyKind.COLLECT, p)
                                else DyMineStore.unpin(DouyinApi.MyKind.COLLECT, p.id)
                                dyTip = if (want) "已收藏（没登录抖音，只在本机）" else "已取消收藏"
                            }
                        },
                        collected = p.id in collected,
                        onOpenUser = { userFor = p },
                        onOpenMine = { mineOpen = true },
                        onShare = { shareFor = p },
                        cookie = cookie,
                        onAccount = { accountOpen = true },
                        onLogin = { loginOpen = true },
                        onSearch = { searchOpen = true },
                        // ★ 24.82：点文案里的 #话题 → 拿这个词直接开搜
                        onTag = { tag ->
                            dySearch.key = tag
                            dySearch.res = emptyList()
                            dySearch.searched = false
                            dySearch.err = null
                            dySearch.tab = 0
                            dySearch.autoRun = true
                            searchOpen = true
                        },
                        // 这条播完自动翻下一条：翻到还剩两条时顺手拉下一页，别断流
                        // ★ 25.49.7：只认「正在看的这条自己播完」。以前任何一格抛 ENDED
                        // 都会翻（预载的邻居、刚开始装的格子也抛），叠上每格播放器
                        // 建出来就抛一次假 ENDED，就成了「进来连翻二十几条」
                        onEnded = {
                            val at = posts.indexOfFirst { it.id == p.id }
                            val cur = pagerState.currentPage
                            val t = android.os.SystemClock.elapsedRealtime()
                            if (at < 0 || at != cur) {
                                // 不是眼前这条在报结束：别人的结束（邻居/已滑走的格子）不算
                            } else if (t - autoNextAt[0] < 1200L) {
                                com.lihuan.bili.data.DebugLog.log(
                                    "AUTO",
                                    "1.2s 内已经翻过一条，这次的结束忽略 p=${p.id.takeLast(6)}",
                                )
                            } else {
                                val next = cur + 1
                                if (next < posts.size) {
                                    autoNextAt[0] = t
                                    com.lihuan.bili.data.DebugLog.log(
                                        "AUTO",
                                        "播完自动下一条 p=${p.id.takeLast(6)} → 第${next + 1}条",
                                    )
                                    scope.launch { pagerState.animateScrollToPage(next) }
                                } else {
                                    // 已经是最后一条：先补数据，补到了再翻
                                    loadMore()
                                }
                            }
                        },
                        onNotInterested = { hidePost(p) },
                    )
                }
            }
        }

        // ★ 24.74：这一块原来整屏铺一张封面垫黑。问题：封面是整屏裁切，而视频是
        // 按自己的比例摆的 —— 于是「第一帧」是一张放大过的静图，然后才跳成正常比例，
        // 用户看到的就是「进分区第一帧被拉伸」。现在封面挪进每一格的画面框里
        // （跟视频同一块大小、同一种裁切），换进去的那一下几乎看不出来

        // 搜索：右上角一枚放大镜，点开半屏搜抖音（关键词、UP 主都行），
        // 结果点一条就直接用全屏那套播放（全屏里还能继续上下滑看后面的结果）
        // 全屏时不画：横过来之后这枚按钮正压在「退出全屏」上，点击全被它吃掉，
        // 用户按右上角就退不出去了（全屏里也不需要搜索）
        if (commentFor == null && !DyFullscreen.on) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 12.dp, top = 64.dp)
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(Color(0x66000000))
                    .clickable { searchOpen = true },
                contentAlignment = Alignment.Center,
            ) {
                com.lihuan.bili.ui.components.AppIcon(
                    androidx.compose.material.icons.Icons.Rounded.Search,
                    tint = Color(0xF2FFFFFF),
                    size = 19.dp,
                )
            }
        }

        // ★ 24.57：自己画的提示条（点赞 / 收藏 / 取消）。系统 Toast 在 ColorOS 上会被掐掉，
        // 用户那边「点了没有任何提示」；这里直接画在画面底部，一定看得见
        dyTip?.let { t ->
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 96.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xF01C1C1E))
                    .border(0.6.dp, Color(0x33FFFFFF), RoundedCornerShape(50))
                    .padding(horizontal = 16.dp, vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(t, style = AppText.normal(12.5f).copy(color = Color.White))
            }
        }

        // 左右拖动快进快退的提示：画在所有内容之上，竖屏/全屏都能看见
        dySeekHint?.let { hint ->
            Box(
                Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(50))
                    .background(Color(0x99000000))
                    .padding(horizontal = 14.dp, vertical = 7.dp),
            ) {
                BasicText(hint, style = AppText.numbers(13f).copy(color = Color.White))
            }
        }

        // 右上角那个小「登录」删了：小屏上它会撞进状态栏（电池、信号那一排），点不到。
        // 登录入口现在只在空态卡片正中那一个（未登录时本来就刷不出流，一定在空态里）
        // 评论：贴在底部半屏，上面那截视频照样看得见、照样在播（跟竖屏详情页一个路子）。
        // 以前用 Dialog 整块盖住，黑底一挡就只剩评论，视频完全看不到
        commentFor?.let { post ->
            // ★ 24.67：面板高度重新固定成半屏（不吃键盘高度），键盘避让交给面板里那只
            // 悬浮输入框自己做（imePadding + 浮在列表之上）。24.65/24.66 在面板这层算
            // 「半屏 − 键盘」，一算偏就把输入框算到键盘后面去了，还顺手把列表挤没了
            DouyinCommentSheet(
                post = post,
                web = web,
                onClose = { commentFor = null },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(sheetH),
            )
        }

    }

    if (loginOpen) {
        DouyinLoginDialog(
            onClose = {
                // 登录成功、点完成 → 回到这一页，立刻开始换新会话拉流。
                // 用户要的就是"点完完成马上能刷"，所以不在中间加等待动画
                loginOpen = false
                runCatching { com.lihuan.bili.data.DouyinSign.persistCookies() }
                loggedIn = DouyinSign.loggedIn()
                err = null
                loading = false
                hasMore = true
                posts = emptyList()
                cursor = 0
                // 不重载签名页：一 loadUrl 就把 ready 打成 false，正在算的 a_bogus 要干等 20 秒
                // （界面就卡在「正在刷抖音…」）。cookie 已经在 CookieManager 里，下一次请求自然带上，
                // 23.67 那版登录完就是直接关弹窗、马上去拉，刷得动
                scope.launch {
                    loadMore()
                    // 万一第一批赶巧撞上会话切换被拒，补两次
                    listOf(1500L, 3000L).forEach { wait ->
                        kotlinx.coroutines.delay(wait)
                        if (posts.isEmpty()) {
                            err = null
                            loading = false
                            hasMore = true
                            loadMore()
                        }
                    }
                }
            },
            onCancel = { loginOpen = false },
        )
    }

    if (accountOpen) {
        DouyinAccountDialog(
            loggedIn = loggedIn,
            onClose = { accountOpen = false },
            onLogin = { accountOpen = false; loginOpen = true },
        )
    }
    if (searchOpen) {
        DouyinSearchSheet(
            web = web,
            hold = dySearch,
            onClose = {
                searchOpen = false
                // 从搜索结果点进来的，关掉搜索面板＝回到原来那条视频
                if (origin == DyOrigin.SEARCH) restoreFeed()
            },
            onPick = { list, i ->
                searchOpen = false
                // 竖屏播放：不另开全屏那套播放器，直接把结果铺成这一页的流，
                // 再让 pager 翻到点中的那条（跟刷推荐时一模一样的竖屏体验）
                playList(list, i, DyOrigin.SEARCH)
            },
            onOpenUser = { u ->
                searchOpen = false
                userFor = DouyinApi.Post(
                    id = u.secUid,
                    title = "",
                    cover = "",
                    play = "",
                    author = u.name,
                    authorAvatar = u.avatar,
                    likes = "",
                    comments = "",
                    secUid = u.secUid,
                )
            },
        )
    }

    // 点开某个 UP 主的空间：拉他所有作品，点其中一条就整批铺成竖屏流
    userFor?.let { u ->
        if (u.secUid.isBlank()) {
            CopyTip.showText(ctx, "这条没带作者 id，进不去空间")
            userFor = null
        } else {
            DouyinUserSpace(
                web = web,
                name = u.author,
                avatar = u.authorAvatar,
                secUid = u.secUid,
                followers = u.followers,
                following = u.following,
                awemeCount = u.awemeCount,
                followedHint = u.followed,
                onClose = {
                    userFor = null
                    spaceBack = null
                    if (origin == DyOrigin.USER) restoreFeed()
                },
                onPlay = { list, i ->
                    // 记住是哪个空间点进来的：返回时先回这个空间，再关空间才回原来那批流
                    spaceBack = u
                    userFor = null
                    playList(list, i, DyOrigin.USER)
                },
            )
        }
    }

    // 分享面板：直接跳微信/QQ 的转发页，不再只往剪贴板塞链接
    shareFor?.let { sp ->
        DyShareSheet(post = sp) { shareFor = null }
    }

    // ★ 25.34：打开「我的」页时把正在播的短视频按住（暂停 + 静音），退回来再自动接着播。
    // 用 LaunchedEffect 而不是直接在组合里改状态，避免在测量阶段写 state。
    LaunchedEffect(mineOpen) {
        DyHold.holding = mineOpen
        com.lihuan.bili.data.DebugLog.log("DY", "我的页 ${if (mineOpen) "打开→按住播放" else "关闭→恢复播放"}")
        // 面板盖上来时立刻停住当前这条；缓冲回调/续播逻辑可能把它又拉起来，
        // 所以头 3 秒再盯几次（只按正在播的这一只，不动别的格子）
        if (mineOpen) {
            DyPlayers.holdAll()
            com.lihuan.bili.data.DebugLog.log(
                "DY",
                "我的页 打开→按住播放 登记播放器=${DyPlayers.count} 当前=${if (DySeek.player == null) "无" else "有"}",
            )
            repeat(15) {
                DyPlayers.holdAll()
                runCatching { DySeek.player?.pause() }
                runCatching { DySeek.player?.playWhenReady = false }
                kotlinx.coroutines.delay(200)
            }
        } else {
            DyPlayers.releaseCurrent()
        }
    }
    DisposableEffect(Unit) { onDispose { DyHold.holding = false } }

    if (mineOpen) {
        DouyinMineSheet(
            web = web,
            loggedIn = loggedIn,
            localHistory = watchHist,
            onClose = {
                mineOpen = false
                mineBack = false
                if (origin == DyOrigin.MINE) restoreFeed()
            },
            onPlay = { list, i, k ->
                mineBack = true
                mineOpen = false
                // ★ 24.80：从「喜欢 / 收藏」点进来的那一批，状态本来就是点亮的。
                // 以前这里不带分区，进去右边的心和星星都是灰的，再点一下就成了重复点赞 ——
                // 现在先把整批 id 记进状态表，按钮是亮的，再点就是取消。
                when (k) {
                    DouyinApi.MyKind.LIKE -> liked = liked + list.map { it.id }
                    DouyinApi.MyKind.COLLECT -> collected = collected + list.map { it.id }
                    else -> {}
                }
                playList(list, i, DyOrigin.MINE)
            },
        )
    }

    // 搜索结果不再走全屏那套播放器：点开就是竖屏流里的这一条（见上面的 onPick）
}

/** 这一屏流是从哪儿铺进来的：返回键按它决定退到哪一层 */
private enum class DyOrigin { NONE, SEARCH, USER, MINE }

private class DySearchHolder {
    var key: String = ""
    var res: List<DouyinApi.Post> = emptyList()
    var searched: Boolean = false
    var noMore: Boolean = false
    var err: String? = null
    var tab: Int = 0
    var users: List<DouyinApi.DyUser> = emptyList()
    var usersKey: String = ""
    /** 0 综合 / 1 最新 / 2 最热 */
    var sort: Int = 0
    /** ★ 24.82：带着关键词进来（点了文案里的话题），开面板就自己搜一次 */
    var autoRun: Boolean = false
}

/** 抖音搜索面板：关键词、UP 主名字都能搜，结果一条行一项，点开即全屏播放 */
@Composable
private fun DouyinSearchSheet(
    web: WebView?,
    hold: DySearchHolder,
    onClose: () -> Unit,
    onPick: (List<DouyinApi.Post>, Int) -> Unit,
    /** 「用户」标签里点一行：直接进他的空间 */
    onOpenUser: (DouyinApi.DyUser) -> Unit = {},
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // 初值从外层那个 holder 拿：面板重开时结果、关键词、错误都还在
    var key by remember { mutableStateOf(hold.key) }
    var loading by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf(hold.err) }
    var res by remember { mutableStateOf(hold.res) }
    var searched by remember { mutableStateOf(hold.searched) }
    var opening by remember { mutableStateOf(false) }
    var moreLoading by remember { mutableStateOf(false) }
    var noMore by remember { mutableStateOf(hold.noMore) }
    // 结果排序：0 综合 / 1 最新（按发布时间）/ 2 最热（按点赞）。接口认 sort_type，
    // 本地再按时间/点赞排一遍兜底 —— 就算接口把 sort_type 忽略了，顺序也是对的
    var sort by remember { mutableIntStateOf(hold.sort) }
    // 0 = 综合（关键词出的视频），1 = 用户（搜 UP 主名，出来的是一列人）
    // tab / users 都从 holder 恢复：关掉面板再打开，标签停在原处、人列表还在
    var tab by remember { mutableIntStateOf(hold.tab) }
    var users by remember { mutableStateOf(hold.users) }
    var usersKey by remember { mutableStateOf(hold.usersKey) }
    var uLoading by remember { mutableStateOf(false) }
    var uErr by remember { mutableStateOf<String?>(null) }
    // 上次真正点了「搜索」的那个词：key 跟它不一样 = 还在打字，这时给建议而不是结果
    var searchedKey by remember { mutableStateOf(if (hold.searched) hold.key else "") }
    // 抖音热搜榜（一次请求 50 条，进来拉一次就够）
    var hot by remember { mutableStateOf(listOf<Pair<String, Long>>()) }
    var hotAsked by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!hotAsked) {
            hotAsked = true
            hot = runCatching { DouyinApi.hotWords() }.getOrDefault(emptyList())
            com.lihuan.bili.data.DebugLog.log("DYAPI", "热搜榜 拿到=${hot.size} 条")
        }
    }
    // 本地记的「已关注」：抖音网页的关注接口没开放，这里只做本机标记，别假装同步
    var followed by remember { mutableStateOf<Set<String>>(emptySet()) }
    // 面板被关掉时把状态交出去（不然重开又变回空白/只剩搜索记录）
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            hold.key = key
            hold.res = res
            hold.searched = searched
            hold.noMore = noMore
            hold.err = err
            hold.tab = tab
            hold.users = users
            hold.usersKey = usersKey
            hold.sort = sort
        }
    }
    // 搜索记录（本地存，最多 12 条，最新的在最前）
    var hist by remember {
        mutableStateOf(
            com.lihuan.bili.data.Prefs.str("dy_search_hist").split("\n")
                .map { it.trim() }.filter { it.isNotEmpty() }.take(12)
        )
    }
    fun pushHist(k: String) {
        val n = (listOf(k) + hist.filter { it != k }).take(12)
        com.lihuan.bili.data.Prefs.put("dy_search_hist", n.joinToString("\n"))
        hist = n
    }

    // 接着上一批往下要：抖音一页最多二十来条，官方也是无限下滑，这里按 cursor 续
    fun more() {
        val k = key.trim()
        if (k.isEmpty() || loading || moreLoading || noMore) return
        com.lihuan.bili.data.DouyinWork.scope.launch {
            moreLoading = true
            val w = web ?: run { moreLoading = false; return@launch }
            try {
                val page = DouyinApi.search(w, k, res.size, 20, sort)
                val add = page.list.filter { np -> res.none { it.id == np.id } }
                if (add.isEmpty()) {
                    noMore = true
                } else {
                    res = res + add
                    if (!page.hasMore) noMore = true
                }
                com.lihuan.bili.data.DebugLog.log("抖音搜索", "续页 关键词=$k 新增=${add.size} 累计=${res.size}")
            } catch (t: Throwable) {
                if (!com.lihuan.bili.data.DouyinWork.isCancel(t)) {
                    noMore = true
                    com.lihuan.bili.data.DebugLog.log("抖音搜索", "续页失败 ${t.message}")
                }
            }
            moreLoading = false
        }
    }

    // 搜「用户」：整列 UP 主，点一行进他的空间
    fun runUsers() {
        val k = key.trim()
        if (k.isEmpty() || uLoading) return
        pushHist(k)
        uErr = null
        val uk = com.lihuan.bili.data.DyCache.kUsers(k)
        // 同一个词搜过就先把上次那批人摆出来（切标签、关面板再开都是立刻有人）
        val cached = com.lihuan.bili.data.DyCache.users(uk)
        if (cached != null) {
            users = cached
            usersKey = k
            if (com.lihuan.bili.data.DyCache.fresh(uk, com.lihuan.bili.data.DyCache.TTL_USERS)) {
                com.lihuan.bili.data.DebugLog.log("DYAPI", "搜索用户走缓存 $k ${cached.size} 个")
                return
            }
        }
        uLoading = true
        DouyinWork.scope.launch {
            val w = web
            if (w == null) { uLoading = false; uErr = "签名页还没好"; return@launch }
            try {
                val list = DouyinApi.searchUsersDom(w, k, 30) { grow ->
                    if (grow.isNotEmpty()) {
                        users = grow
                        usersKey = k
                    }
                }
                if (list.isNotEmpty()) {
                    users = list
                    usersKey = k
                    com.lihuan.bili.data.DyCache.putUsers(uk, list)
                } else if (users.isEmpty()) {
                    uErr = "没搜到 UP 主"
                }
            } catch (t: Throwable) {
                if (!DouyinWork.isCancel(t) && users.isEmpty()) {
                    uErr = t.message?.take(90) ?: "搜索失败"
                }
            }
            uLoading = false
        }
    }

    fun run() {
        searchedKey = key.trim()
        if (tab == 1) { runUsers(); return }
        val k = key.trim()
        if (k.isEmpty() || loading) return
        pushHist(k)
        // 这个词搜过：先把上次的结果摆出来，缓存还新鲜就不再打接口
        val sk = "sv:$k:$sort"
        val cached = com.lihuan.bili.data.DyCache.posts(sk)
        if (cached != null) {
            res = cached
            searched = true
            noMore = true
            if (com.lihuan.bili.data.DyCache.fresh(sk, com.lihuan.bili.data.DyCache.TTL_SPACE)) {
                com.lihuan.bili.data.DebugLog.log("抖音搜索", "走缓存 关键词=$k sort=$sort ${cached.size} 条")
                return
            }
        }
        // 走 App 级作用域：面板一重组、一收，请求也不会被砍（上一版就是被这个砍掉的）
        com.lihuan.bili.data.DouyinWork.scope.launch {
            loading = true
            err = null
            noMore = false
            com.lihuan.bili.data.DebugLog.log("抖音搜索", "开始 关键词=$k")
            val w = web
            if (w == null) { loading = false; err = "签名页还没好"; return@launch }
            try {
                val page = DouyinApi.search(w, k, 0, 20, sort)
                if (page.list.isNotEmpty()) {
                    res = page.list
                    com.lihuan.bili.data.DyCache.putPosts(sk, page.list)
                }
                searched = true
                noMore = !page.hasMore || page.list.isEmpty()
                com.lihuan.bili.data.DebugLog.log("抖音搜索", "关键词=$k 结果=${page.list.size} more=${page.hasMore}")
            } catch (t: Throwable) {
                if (!com.lihuan.bili.data.DouyinWork.isCancel(t)) {
                    if (res.isEmpty()) res = emptyList()
                    searched = true
                    err = t.message?.take(90) ?: "搜索失败"
                    com.lihuan.bili.data.DebugLog.log("抖音搜索", "失败 关键词=$k ${t.message}")
                }
            }
            loading = false
            if (res.isNotEmpty()) com.lihuan.bili.data.DyCache.putPosts(sk, res)
            // 第一页一出来就在后台把第二页预取好：用户往下滑/点加载更多是瞬间的，
            // 不用再等一次 1.7 秒的页面 XHR（这就是"搜出来有点慢"的一半体感）
            if (res.isNotEmpty() && !noMore) more()
        }
    }

    // ★ 24.82：从文案里点 #话题 进来的 —— 面板一出现就直接搜这个词，不用用户再按一次搜索
    LaunchedEffect(Unit) {
        if (hold.autoRun) {
            hold.autoRun = false
            if (key.trim().isNotEmpty() && !loading) run()
        }
    }

    // 兜底：只要停在「用户」标签且手上一个人也没有，就自己搜一次。
    // 24.17 日志里连一条「搜索用户」都没有，说明光靠点标签那一下触发不保险
    LaunchedEffect(tab, key) {
        if (tab == 1 && key.trim().isNotEmpty() && users.isEmpty() && !uLoading) runUsers()
    }

    // 点一条结果：DOM 抓到的卡片只有 id，播放地址要现查（详情接口），查不到就说清楚。
    // 按「哪一条」找，不按下标 —— 结果列表会按最新/最热重排，下标和原始顺序不一样
    fun pick(p: com.lihuan.bili.data.DouyinApi.Post) {
        val at = res.indexOfFirst { it.id == p.id }
        if (at < 0) return
        if (p.play.isNotBlank()) {
            onPick(res, at)
            return
        }
        if (opening) return
        opening = true
        err = null
        com.lihuan.bili.data.DouyinWork.scope.launch {
            val w = web
            if (w == null) {
                opening = false
                err = "签名页还没好"
                return@launch
            }
            val filled = runCatching { DouyinApi.fillPlay(w, p) }.getOrDefault(p)
            opening = false
            if (filled.play.isBlank()) {
                err = "这条没取到播放地址，换一条试试"
            } else {
                val nl = res.toMutableList().also { it.forEachIndexed { i, q -> if (q.id == p.id) it[i] = filled } }
                res = nl
                onPick(nl, nl.indexOfFirst { it.id == p.id })
            }
        }
    }

    // ★ 24.55：打字就出联想词（打一个字也有），抖音 sug 接口拉回来的，拉不到就只出热搜命中
    var sugg by remember { mutableStateOf<List<String>>(emptyList()) }
    val typed = key.trim()
    LaunchedEffect(typed) {
        if (typed.isEmpty()) {
            sugg = emptyList()
            return@LaunchedEffect
        }
        kotlinx.coroutines.delay(260)
        val r = runCatching { DouyinApi.sugWords(web, typed) }.getOrDefault(emptyList())
        if (typed == key.trim()) sugg = r
    }

    Dialog(onDismissRequest = onClose) {
        Column(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.86f)
                .clip(RoundedCornerShape(22.dp))
                .background(DyColors.page),
        ) {
            // 顶部：返回 + 输入框 + 搜
            Row(
                Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp, top = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(34.dp).clip(CircleShape).clickable(onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) {
                    com.lihuan.bili.ui.components.AppIcon(
                        androidx.compose.material.icons.Icons.Rounded.Close,
                        tint = DyColors.icon,
                        size = 19.dp,
                    )
                }
                BasicTextField(
                    value = key,
                    onValueChange = { key = it },
                    singleLine = true,
                    textStyle = AppText.normal(13f).copy(color = DyColors.t1),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(Color(0xFF3B82F6)),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        imeAction = androidx.compose.ui.text.input.ImeAction.Search,
                    ),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                        onSearch = { run() },
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(50))
                        .background(DyColors.field)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    decorationBox = { inner ->
                        if (key.isEmpty()) {
                            BasicText(
                                "搜抖音视频、UP 主",
                                style = AppText.normal(13f).copy(color = DyColors.t3),
                            )
                        }
                        inner()
                    },
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xFF3B82F6))
                        .clickable { run() }
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                ) {
                    BasicText(
                        when {
                            loading -> "搜…"
                            opening -> "开…"
                            else -> "搜索"
                        },
                        style = AppText.normal(12f).copy(color = Color.White),
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // 综合 / 用户 两个标签：综合就是现在这套关键词出视频，用户是搜 UP 主名字
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                listOf(0 to "综合", 1 to "用户").forEach { (t, label) ->
                    val on = tab == t
                    Column(
                        Modifier.clickable {
                            if (tab != t) {
                                tab = t
                                // 切到「用户」：这个词没搜过人、或上次一个都没搜到，都再搜一把
                                if (t == 1 && (key.trim() != usersKey || users.isEmpty())) runUsers()
                            }
                        }.padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        BasicText(
                            label,
                            style = (if (on) AppText.title(14.5f) else AppText.normal(14.5f))
                                .copy(color = if (on) DyColors.t1 else DyColors.t2),
                        )
                        Spacer(Modifier.height(4.dp))
                        Box(
                            Modifier
                                .width(18.dp)
                                .height(2.5.dp)
                                .clip(RoundedCornerShape(50))
                                .background(if (on) Color(0xFFFE2C55) else Color(0x00000000)),
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))

            // 空着没输：先给搜索记录（有才显示），下面是抖音热搜榜。
            // 以前这里直接 return 去画热搜，历史永远露不出来 —— 用户说「搜索历史没有了」
            val kNow = key.trim()
            if (kNow.isEmpty()) {
                if (hist.isNotEmpty()) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BasicText(
                                "搜索记录",
                                style = AppText.normal(12f).copy(color = DyColors.t2),
                                modifier = Modifier.weight(1f),
                            )
                            BasicText(
                                "清空",
                                style = AppText.normal(11.5f).copy(color = DyColors.t3),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable {
                                        com.lihuan.bili.data.Prefs.put("dy_search_hist", "")
                                        hist = emptyList()
                                    }
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        androidx.compose.foundation.lazy.LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            hist.take(12).forEach { k ->
                                item {
                                    Box(
                                        Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(DyColors.field)
                                            .clickable { key = k; run() }
                                            .padding(horizontal = 12.dp, vertical = 6.dp),
                                    ) {
                                        BasicText(
                                            k,
                                            style = AppText.normal(12f).copy(color = DyColors.t1),
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
                HotBoard(hot) { w -> key = w; run() }
                return@Column
            }
            // 正在打字、还没点过搜索：给建议（热搜里含这几个字的 + 「搜索 xxx」）
            if (kNow != searchedKey && !loading) {
                SuggList(kNow, hot, sugg) { w -> key = w; run() }
                return@Column
            }

            if (tab == 1) {
                // —— 用户标签 ——
                when {
                    uLoading && users.isEmpty() -> Box(
                        Modifier.fillMaxWidth().padding(top = 60.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText("正在找 UP 主…", style = AppText.normal(12f).copy(color = DyColors.t2))
                    }

                    uErr != null && users.isEmpty() -> Box(
                        Modifier.fillMaxWidth().padding(top = 60.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(uErr!!, style = AppText.normal(12f).copy(color = Color(0xFFFF8A80)))
                    }

                    key.trim().isEmpty() -> Box(
                        Modifier.fillMaxWidth().padding(top = 60.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText("输入 UP 主的名字", style = AppText.normal(12f).copy(color = DyColors.t3))
                    }

                    else -> LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                        items(users, key = { it.secUid }) { u ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenUser(u) }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    Modifier.size(52.dp).clip(CircleShape).background(DyColors.field),
                                ) {
                                    if (u.avatar.isNotBlank()) {
                                        coil.compose.AsyncImage(
                                            model = u.avatar,
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    BasicText(
                                        u.name,
                                        style = AppText.title(15f).copy(color = DyColors.t1),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.height(3.dp))
                                    // 粉丝数接口/页面都可能不给（页面是懒加载的，出来就是「粉丝 -」）。
                                    // 有数字就写「粉丝 1.2w」，没有就不写这一行，别留个「粉丝 -」
                                    if (u.fans.isNotBlank()) {
                                        BasicText(
                                            u.fans,
                                            style = AppText.normal(12f).copy(color = DyColors.t2),
                                            maxLines = 1,
                                        )
                                        Spacer(Modifier.height(2.dp))
                                    }
                                    if (u.douyinId.isNotBlank()) {
                                        BasicText(
                                            u.douyinId,
                                            style = AppText.normal(11.5f).copy(color = DyColors.t3),
                                            maxLines = 1,
                                        )
                                    }
                                }
                                Spacer(Modifier.width(10.dp))
                                val isOn = u.secUid in followed
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(if (isOn) DyColors.field else Color(0xFFFE2C55))
                                        .border(
                                            0.6.dp,
                                            if (isOn) Color(0x33FFFFFF) else Color(0x00000000),
                                            RoundedCornerShape(50),
                                        )
                                        .clickable {
                                            followed = if (isOn) followed - u.secUid else followed + u.secUid
                                            if (!isOn) CopyTip.showText(ctx, "已关注 ${u.name}")
                                        }
                                        .padding(horizontal = 18.dp, vertical = 7.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    BasicText(
                                        if (isOn) "已关注" else "关注",
                                        style = AppText.normal(12.5f).copy(
                                            color = if (isOn) DyColors.t2 else Color.White,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
            } else
            when {
                loading && res.isEmpty() -> Box(Modifier.fillMaxWidth().padding(top = 60.dp), contentAlignment = Alignment.Center) {
                    BasicText("正在搜…", style = AppText.normal(12f).copy(color = DyColors.t2))
                }
                err != null -> Box(Modifier.fillMaxWidth().padding(top = 60.dp), contentAlignment = Alignment.Center) {
                    BasicText(err!!, style = AppText.normal(12f).copy(color = Color(0xFFFF8A80)))
                }
                // 输入框被清空、或者刚改了词还没搜：回到「搜索记录 + 热搜」，
                // 以前只看 searched 这个标志，面板关一次再开就永远停在旧结果上，历史再也露不出来
                key.trim().isEmpty() || key.trim() != searchedKey -> if (hist.isEmpty()) {
                    Box(Modifier.fillMaxWidth().padding(top = 60.dp), contentAlignment = Alignment.Center) {
                        BasicText("输入关键词或 UP 主名字", style = AppText.normal(12f).copy(color = DyColors.t3))
                    }
                } else {
                    // 搜索记录：跟别的搜索页一样，进来先看到上次搜过的词，点一下就重搜
                    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BasicText(
                                "搜索记录",
                                style = AppText.normal(12f).copy(color = DyColors.t2),
                                modifier = Modifier.weight(1f),
                            )
                            BasicText(
                                "清空",
                                style = AppText.normal(11.5f).copy(color = DyColors.t3),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable {
                                        com.lihuan.bili.data.Prefs.put("dy_search_hist", "")
                                        hist = emptyList()
                                    }
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                            items(hist.size) { i ->
                                val k = hist[i]
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { key = k; run() }
                                        .padding(vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    BasicText(
                                        k,
                                        style = AppText.normal(12.5f).copy(color = DyColors.t1),
                                        maxLines = 1,
                                        modifier = Modifier.weight(1f),
                                    )
                                    BasicText(
                                        "↖",
                                        style = AppText.normal(10f).copy(color = DyColors.t4),
                                    )
                                }
                            }
                        }
                    }
                }
                res.isEmpty() -> Box(Modifier.fillMaxWidth().padding(top = 60.dp), contentAlignment = Alignment.Center) {
                    BasicText("没搜到视频", style = AppText.normal(12f).copy(color = DyColors.t3))
                }
                else -> Column(Modifier.fillMaxWidth().weight(1f)) {
                    // 综合 / 最新 / 最热：点一下重搜一次（带 sort_type），同时本地按时间/点赞再排一遍
                    Row(
                        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf("综合" to 0, "最新" to 1, "最热" to 2).forEach { (label, v) ->
                            val on = sort == v
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (on) Color(0xFFFE2C55) else DyColors.field)
                                    .clickable {
                                        if (sort != v) {
                                            sort = v
                                            run()
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 5.dp),
                            ) {
                                BasicText(
                                    label,
                                    style = AppText.normal(11.5f)
                                        .copy(color = if (on) Color.White else DyColors.t2),
                                )
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        BasicText(
                            "${res.size} 条",
                            style = AppText.numbers(10f).copy(color = DyColors.t3),
                        )
                    }
                    val shown = when (sort) {
                        1 -> res.sortedByDescending { it.createTime }
                        2 -> res.sortedByDescending { likeNum(it.likes) }
                        else -> res
                    }
                    // 滑到快见底就自动接着拉，页面上不再摆「加载更多」按钮
                    val gs = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
                    androidx.compose.runtime.LaunchedEffect(gs, shown.size) {
                        androidx.compose.runtime.snapshotFlow {
                            gs.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                        }.collect { last -> if (last >= shown.size - 4) more() }
                    }
                    // 照官方搜索页做双列大图卡片流：封面 4:5、标题两行、作者+点赞
                    LazyVerticalGrid(
                        state = gs,
                        columns = GridCells.Fixed(2),
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 2.dp, bottom = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        gridItems(shown) { p ->
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { pick(p) },
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(0.78f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(DyColors.field),
                                ) {
                                    coil.compose.AsyncImage(
                                        model = p.cover,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    Box(
                                        Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(6.dp)
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(Color(0x66000000)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        com.lihuan.bili.ui.components.AppIcon(
                                            androidx.compose.material.icons.Icons.Rounded.PlayArrow,
                                            tint = Color(0xEEFFFFFF),
                                            size = 13.dp,
                                        )
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                BasicText(
                                    p.title.ifBlank { "无标题" },
                                    style = AppText.normal(12f).copy(color = DyColors.t1, lineHeight = 16.sp),
                                    maxLines = 2,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                )
                                // 发布日期：搜出来按时间挑的时候得看见是哪天发的
                                val day = postDay(p.createTime)
                                if (day.isNotBlank()) {
                                    Spacer(Modifier.height(3.dp))
                                    BasicText(
                                        day,
                                        style = AppText.numbers(10f).copy(color = DyColors.t3),
                                        maxLines = 1,
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    coil.compose.AsyncImage(
                                        model = p.authorAvatar,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(15.dp)
                                            .clip(CircleShape)
                                            .background(DyColors.field),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    BasicText(
                                        p.author.ifBlank { "抖音用户" },
                                        style = AppText.normal(10f).copy(color = DyColors.t2),
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    com.lihuan.bili.ui.components.AppIcon(
                                        androidx.compose.material.icons.Icons.Rounded.FavoriteBorder,
                                        tint = DyColors.t3,
                                        size = 11.dp,
                                    )
                                    Spacer(Modifier.width(2.dp))
                                    BasicText(
                                        p.likes.ifBlank { "0" },
                                        style = AppText.normal(10f).copy(color = DyColors.t2),
                                        maxLines = 1,
                                    )
                                    // 发布日期已摆在标题下面了，作者行只留作者和点赞
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 热搜榜：编号 + 词 + 热度（万）。前三名标红，跟抖音一样 */
@Composable
private fun ColumnScope.HotBoard(hot: List<Pair<String, Long>>, onPick: (String) -> Unit) {
    if (hot.isEmpty()) {
        Box(Modifier.fillMaxWidth().padding(top = 60.dp), contentAlignment = Alignment.Center) {
            BasicText("输入关键词，或直接搜 UP 主", style = AppText.normal(12f).copy(color = DyColors.t3))
        }
        return
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        BasicText("抖音热搜", style = AppText.normal(13f).copy(color = DyColors.t2))
        Spacer(Modifier.height(6.dp))
    }
    LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
        items(hot.take(30)) { (w, hv) ->
            val rank = hot.indexOfFirst { it.first == w } + 1
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onPick(w) }
                    .padding(horizontal = 16.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    rank.toString(),
                    style = AppText.title(14f).copy(
                        color = when (rank) {
                            1 -> Color(0xFFFF3B5C)
                            2 -> Color(0xFFFF7A45)
                            3 -> Color(0xFFFFB020)
                            else -> DyColors.t3
                        },
                    ),
                    modifier = Modifier.width(24.dp),
                )
                BasicText(
                    w,
                    style = AppText.normal(13.5f).copy(color = DyColors.t1),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (hv > 0) {
                    Spacer(Modifier.width(8.dp))
                    BasicText(
                        hotText(hv),
                        style = AppText.normal(11f).copy(color = DyColors.t3),
                    )
                }
            }
        }
    }
}

/** 打字时的建议：第一行永远是「搜索 xxx」，后面是抖音联想词 + 热搜里含这几个字的词 */
@Composable
private fun ColumnScope.SuggList(
    k: String,
    hot: List<Pair<String, Long>>,
    extra: List<String> = emptyList(),
    onPick: (String) -> Unit,
) {
    // 联想词排在前面（去掉和用户输入一模一样的），再补热搜里撞上的词，去重
    val hotHits = hot.map { it.first }.filter { it.contains(k, ignoreCase = true) }
    val hits = (extra.filter { it.isNotBlank() && it != k } + hotHits)
        .distinct()
        .take(14)
    LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onPick(k) }
                    .padding(horizontal = 16.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                com.lihuan.bili.ui.components.AppIcon(
                    androidx.compose.material.icons.Icons.Rounded.Search,
                    tint = DyColors.t2,
                    size = 16.dp,
                )
                Spacer(Modifier.width(8.dp))
                BasicText("搜索 「$k」", style = AppText.normal(13.5f).copy(color = DyColors.t1))
            }
        }
        items(hits) { w ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onPick(w) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                com.lihuan.bili.ui.components.AppIcon(
                    androidx.compose.material.icons.Icons.Rounded.Search,
                    tint = DyColors.t4,
                    size = 15.dp,
                )
                Spacer(Modifier.width(8.dp))
                BasicText(
                    w,
                    style = AppText.normal(13f).copy(color = DyColors.t1),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 热度 12161454 → 1216.1万 */
private fun hotText(v: Long): String = when {
    v >= 100_000_000L -> String.format("%.1f亿", v / 100_000_000.0)
    v >= 10_000L -> String.format("%.1f万", v / 10_000.0)
    else -> v.toString()
}

@Composable
private fun DouyinAccountDialog(
    loggedIn: Boolean,
    onClose: () -> Unit,
    onLogin: () -> Unit,
) {
    Dialog(onDismissRequest = onClose) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(DyColors.page)
                .padding(horizontal = 20.dp, vertical = 18.dp),
        ) {
            BasicText("抖音账号", style = AppText.title(15f).copy(color = DyColors.t1))
            Spacer(Modifier.height(6.dp))
            BasicText(
                if (loggedIn) "当前已登录，关注/点赞会跟着你的账号走" else "还没登录抖音",
                style = AppText.normal(11.5f).copy(color = DyColors.t2),
            )
            Spacer(Modifier.height(16.dp))
            if (loggedIn) {
                // 退出登录不在视频页做（用户明确要求别放在这儿），指个路就行
                BasicText(
                    "要退出登录：我的 → 设置 → 首页与推荐 → 抖音登录 → 退出登录",
                    style = AppText.normal(11.5f).copy(color = DyColors.t3, lineHeight = 17.sp),
                )
            } else {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xFF3B82F6))
                        .clickable(onClick = onLogin)
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText("去登录", style = AppText.normal(13f).copy(color = Color.White))
                }
            }
            Spacer(Modifier.height(8.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(50))
                    .clickable(onClick = onClose)
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicText("取消", style = AppText.normal(12f).copy(color = DyColors.t2))
            }
        }
    }
}

/**
 * ★ 25.49.22：列表尾部的占位页。
 *
 * 用户「上下滑得比较快就滑不动，因为下一条还没加载出来」：pager 的 pageCount 原来直接
 * 等于 posts.size，最后一页就是一道死墙 —— 接口一次要 1.7~8 秒，滑得快必然撞上去。
 * 现在真数据后面垫 3 格，滑到空档就显示这一屏，同时把 loadMore 再踢一脚；
 * 数据一到，同一格就地换成真视频，滑动不再被网络咬住。
 */
@Composable
private fun DyTailLoading(cover: String, page: Int, onKick: () -> Unit) {
    LaunchedEffect(page) { onKick() }
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        // ★ 25.49.23：25.49.22 那一版这块是纯黑 + 一行字，用户截图直接说「又报错了」。
        // 现在把刚看过那条的封面铺满、压一层暗罩，看起来是「下一条在缓冲」，不是白屏/黑屏
        if (cover.isNotBlank()) {
            coil.compose.AsyncImage(
                model = cover,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(Modifier.fillMaxSize().background(Color(0xC4000000)))
        }
        BasicText(
            "正在加载下一条…",
            style = AppText.normal(12.5f).copy(color = Color(0x99FFFFFF)),
        )
    }
}

/** 一条视频：自己一只播放器 + 一只 TextureView，跟着 pager 页一起滚，滑动不闪 */
@Composable
private fun DouyinSlot(
    post: DouyinApi.Post,
    /** 整个流 + 自己在下标里的位置：全屏里上下滑要在这份列表里翻，不退回竖屏 */
    posts: List<DouyinApi.Post> = emptyList(),
    index: Int = 0,
    /** 全屏关了以后要落到第几条：让外面的 pager 翻过去 */
    onGoTo: (Int) -> Unit = {},
    play: Boolean,
    /** ★ 24.77：弹幕接口要借签名的那只 WebView */
    web: WebView? = null,
    preload: Boolean,
    compact: Boolean = false,
    loggedIn: Boolean = false,
    liked: Boolean,
    showFollow: Boolean,
    onToggleLike: () -> Unit,
    onFollow: () -> Unit,
    onComment: () -> Unit,
    onShare: () -> Unit,
    /** 收藏：本地记状态，数字用接口里的真实 collect_count */
    onToggleCollect: () -> Unit = {},
    collected: Boolean = false,
    /** 点头像：进他的空间看全部作品 */
    onOpenUser: () -> Unit = {},
    /** 分享下面那颗「我的」：收藏 / 历史 / 点赞 */
    onOpenMine: () -> Unit = {},
    onAccount: () -> Unit,
    onLogin: () -> Unit,
    cookie: String,
    onEnded: () -> Unit = {},
    /** 长按松手后点「不感兴趣」：把这条从流里撤掉，并记住不再推 */
    onNotInterested: () -> Unit = {},
    /** 右上角放大镜：搜抖音（关键词 / UP 主）；null 就是不显示这颗钮 */
    onSearch: (() -> Unit)? = null,
    /** ★ 24.82：点文案里的 #话题 —— 拿这个词去搜抖音 */
    onTag: (String) -> Unit = {},
) {
    val ctx = LocalContext.current
    // ★ 25.49.6：移动数据上**默认就省**，不再要求用户先去设置里开开关。
    // 用户反馈「刷两三条就两三百兆，户外流量根本不够用、还特别耗电」。
    // 省流模式：这一格只在自己被滑到时才取流、邻居完全不预下载、缓冲收到 1 秒多。
    // Wi-Fi 上还是原来那套（saver=false，预载邻居）。
    val saver = remember(post.id) {
        runCatching { DyNet.metered(ctx) || com.lihuan.bili.data.Settings.dySaver }
            .getOrDefault(false)
    }
    // 这一格是什么时候被组合出来的：日志里用它算「从进来到出首帧」一共多久
    val bornAt = remember(post.id) { android.os.SystemClock.elapsedRealtime() }
    // ★ 25.10：这一格「播到一半断粮」的次数（用数组兜一下，listener 里要改它）
    val stallBox = remember(post.id) { intArrayOf(0) }
    // 每条只自动降一档，别再连降
    val dropBox = remember(post.id) { intArrayOf(0) }
    // 进抖音分区就是来看视频的，第一条直接开播（用户明确要求：不要停在那里等我点）
    var paused by remember(post.id) { mutableStateOf(false) }
    // 清晰度：-1 = 用接口默认那条（起播最快）；其余是 video.bit_rate 里的档位下标。
    // 用户手动选过一档就按"名字"记住（DyQuality），下一条有同档就直接用那条。
    // 只在「这个档在本机确实拉出来过，或者还没被证死」时才信它 —— 记忆档的地址经常 403，
    // 每条片子都先撞一遍就是黑屏四秒 + 白烧流量
    var qPick by remember(post.id) {
        mutableIntStateOf(
            if (DyQuality.name.isBlank() || !DyQuality.usable(DyQuality.name)) -1
            else post.qualities.indexOfFirst { it.first == DyQuality.name },
        )
    }
    var appliedQ by remember(post.id) { mutableIntStateOf(if (qPick >= 0) qPick else -1) }
    // ★ 24.56：清晰度挪进右侧「更多」面板，屏幕右上角不再压一颗常驻按钮
    // 正在换清晰度：新源还没出第一帧，这期间画面隐藏，免得用旧比例拉新帧（看着像扭曲）
    var qSwitch by remember(post.id) { mutableStateOf(false) }
    var playErr by remember(post.id) { mutableStateOf<String?>(null) }
    // ★ 25.12：这一格「第几次装源」。给下面「2.6 秒没等到首帧就强制放行」那个兜底用的 ——
    // 以前它只认 (play, post.id)，同一格重装一次源（还停在当前页，play 一直是 true）
    // 它就不再重跑。25.11 日志里 081139 重装后 buffered 有 6 秒却一直 framed=false，
    // 兜底根本没执行，硬黑了 13 秒
    var openSeq by remember(post.id) { mutableIntStateOf(0) }
    // 长按 2 倍速：按住期间 2x，松手回 1x。提示挂在顶部，不压画面中间
    var speeding by remember(post.id) { mutableStateOf(false) }
    // ★ 24.56：倍速是全局状态（DySpeed.value），不是这一格自己的 remember ——
    // 预加载的下一格早就组合过了，per-post 的 remember 会一直停在旧值，换条就变回 1 倍
    val speed = DySpeed.value
    // 右侧竖排最下面那颗「更多」：点开是「不感兴趣」。长按已经被 2 倍速占着，
    // 把操作入口挪到看得见的地方，比让用户掐着秒数长按靠谱
    var moreOpen by remember(post.id) { mutableStateOf(false) }
    // ★ 24.86：下载面板
    var dlOpen by remember(post.id) { mutableStateOf(false) }
    LaunchedEffect(moreOpen) {
        if (moreOpen) {
            kotlinx.coroutines.delay(6000)
            moreOpen = false
        }
    }
    // 宽片点「全屏播放」：横过来、独立一只播放器铺满屏幕（原播放器同时暂停，不然两条声）
    val fsHeld = remember(post.id) { DyFsHold.postId == post.id }
    var fullscreen by remember(post.id) { mutableStateOf(fsHeld) }
    // ★ 24.71：全屏里的控制条（进度条 + 系统栏）开关。
    // 进全屏先收起来，点一下屏幕两个一起出来，3 秒没动再一起收
    var fsCtl by remember(post.id) { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(fullscreen) {
        if (fullscreen) fsCtl = false
    }
    androidx.compose.runtime.LaunchedEffect(fsCtl, paused) {
        if (fsCtl && !paused) {
            kotlinx.coroutines.delay(3200)
            fsCtl = false
        }
    }
    // 点全屏那一瞬间截下的当前画面：全屏那只播放器还在起流，先用这张静态图顶着，
    // 用户看到的是「画面直接横过来」，而不是「先黑一帧再出画面」
    var fsSnap by remember(post.id) { mutableStateOf<android.graphics.Bitmap?>(null) }
    // 这条片子真的渲出第一帧没有：没有之前，右侧头像/点赞/评论、底部文案一律不画。
    // 以前视频还在解码、字先冒出来了，滑过来就看见「先出文案、再出画面」，
    // 用户说的「像几个地方分次进去」就是这么来的。等第一帧到了整块一起出来
    var framed by remember(post.id) { mutableStateOf(false) }
    // ★ 24.77：弹幕。开关一关就什么都不做（连请求都不发）
    var dmOn by remember { mutableStateOf(Settings.dyDanmaku) }
    var dmRows by remember(post.id) {
        mutableStateOf(DyDmStore.cached(post.id) ?: emptyList())
    }
    // 这一条**曾经**出过画面：出过之后封面就永久撤掉（换清晰度时会短暂 framed=false，
    // 那时候不能又冒出一张封面盖住画面）
    // 出第一帧的耗时记一笔：排查「加载慢 / 滑下一条出不来」全靠这个数
    val slotAt = remember(post.id) { System.currentTimeMillis() }
    LaunchedEffect(framed) {
        if (framed) {
            com.lihuan.bili.data.DebugLog.log(
                "LOAD",
                "出画 p=${post.id.takeLast(6)} 距建格=${System.currentTimeMillis() - slotAt}ms",
            )
        }
    }
    // ★ 25.12：这一条**真的在屏幕上放出来了**，就记进「看过」。
    // 以前只有「pager 停在这一页」那一个时机记（currentPage），而 25.11 日志里
    // 741897 明明已经出画、页码却算在隔壁那条上 —— 它没进看过名单，退出时又被存进池子，
    // 下次进分区原样摆回来，就是用户说的「老给我重复的」。
    // 判据用 framed && play（play = 这一格就是屏上在放的那条），
    // 只看预加载不出画的邻居不记 —— 否则一页 60 条会被白白记掉一半
    LaunchedEffect(framed, play) {
        if (framed && play) {
            runCatching {
                DySeen.mark(listOf(post.id))
                DySeen.markSig(listOf(DySeen.sigOf(post)))
            }
        }
    }
    // 这一格已经见过的那次「真的转了一下手机」
    val seenTick = remember(post.id) { mutableIntStateOf(DyOrient.token) }

    val tex = remember(post.id) { CropTextureView(ctx) }
    // ★ 24.86：告诉系统「这块画面是 30fps 的内容」。官方抖音就是这么做的 ——
    // 片源本身 20~30 帧，不声明的话合成器会一直按 60Hz 刷新整屏，
    // 白白多一倍的合成功耗（用户看耗电详情时发现的「官方 30 帧、我们 60 帧」）。
    androidx.compose.runtime.LaunchedEffect(post.id) {
        if (android.os.Build.VERSION.SDK_INT < 30) return@LaunchedEffect
        repeat(8) {
            val ok = runCatching {
                val st = tex.surfaceTexture ?: return@runCatching false
                // setFrameRate 不是每个 SDK 桩都有，反射调，调不到就算了（只是个省电建议）
                val m = android.graphics.SurfaceTexture::class.java.getMethod(
                    "setFrameRate",
                    Float::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType,
                )
                m.invoke(
                    st,
                    30f,
                    android.view.Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
                )
                true
            }.getOrDefault(false)
            if (ok) return@LaunchedEffect
            kotlinx.coroutines.delay(250)
        }
    }
    val cfgNow = androidx.compose.ui.platform.LocalConfiguration.current
    // 这次全屏是「点按钮」进来的（而不是把手机横过来）：按钮进来的一定要真转成横屏
    var fsForce by remember(post.id) { mutableStateOf(fsHeld && DyFsHold.force) }
    // 手机横过来 = 我要全屏。★ 24.74：只认传感器给的「竖 → 横」边沿（token），
    // 不再看窗口方向 —— 窗口方向的判据在转屏过渡期是滞后的，正是死循环的源头
    LaunchedEffect(DyOrient.token, play, framed, fullscreen) {
        if (DyOrient.token == seenTick.intValue) return@LaunchedEffect
        if (!play || !framed || fullscreen) return@LaunchedEffect
        // 系统锁着竖屏（自动旋转关着）：不许自己转过去。跟官方一致 —— 这时只有
        // 点「全屏播放」才横过来
        if (!dyAutoRotate(ctx)) {
            seenTick.intValue = DyOrient.token
            return@LaunchedEffect
        }
        // 手机已经不是横着了（转回去了）：这次转动作废，别让后面滑到的条目替它执行
        if (!DyOrient.land) {
            seenTick.intValue = DyOrient.token
            return@LaunchedEffect
        }
        // 太旧的 token 不认：别让人滑到某一条时忽然被一个陈年旋转拽进全屏
        if (System.currentTimeMillis() - DyOrient.tokenAt > 10_000L) {
            seenTick.intValue = DyOrient.token
            return@LaunchedEffect
        }
        if (compact || playErr != null) return@LaunchedEffect
        if (DyFsHold.postId.isNotBlank()) return@LaunchedEffect
        if (System.currentTimeMillis() < DyFsHold.quietAt) {
            com.lihuan.bili.data.DebugLog.log(
                "FS",
                "横过来想进全屏，但刚退出过（还差 ${DyFsHold.quietAt - System.currentTimeMillis()}ms）",
            )
            return@LaunchedEffect
        }
        seenTick.intValue = DyOrient.token
        fsSnap = runCatching { tex.bitmap }.getOrNull()
        fsForce = false
        fullscreen = true
        com.lihuan.bili.data.DebugLog.log("FS", "横过来 → 自动进全屏 p=${post.id.takeLast(6)}")
    }
    // 手机转回竖着：传感器进来的全屏跟着退（点按钮进来的必须自己关，转手机不管用）
    LaunchedEffect(DyOrient.land, fullscreen) {
        if (!fullscreen || fsForce || DyOrient.land) return@LaunchedEffect
        kotlinx.coroutines.delay(500)
        if (fullscreen && !fsForce && !DyOrient.land) {
            com.lihuan.bili.data.DebugLog.log("FS", "手机转回竖着 → 退全屏 p=${post.id.takeLast(6)}")
            fullscreen = false
        }
    }
    // 滑走 / 失去播放权，全屏必须跟着退（别留一只看不见的播放器在后台出声）。
    // 但**不能一听 play=false 就退**：转屏那一两秒里 pager 要重新量、这一条会短暂
    // 掉出「正在播」，立刻跟着退就是用户说的「刚横过来马上又弹回竖屏」。
    // 所以等 900ms，期间又回到播放就什么都不做；下面按 fsForce 再判一次
    val fsPlayNow = androidx.compose.runtime.rememberUpdatedState(play)
    val playNow2 = androidx.compose.runtime.rememberUpdatedState(play)
    val fullscreenNow = androidx.compose.runtime.rememberUpdatedState(fullscreen)
    // 全屏状态同步到保管箱：这一格被拆掉重建时，能从保管箱里原样恢复
    androidx.compose.runtime.SideEffect {
        // ★ 24.69：全屏已经交给别的条（滑走了）就别再抢回来 —— 以前这里每次重组都写一次
        // post.id，会把交接刚写的目标覆盖掉，结果两条都在争全屏
        // ★ 24.72：**只有正在播的这一条能认领全屏**。以前「保管箱空着我就填」这条规则，
        // 让一条退出全屏时留下的僵尸格子（fullscreen 还是 true、又没在播）在保管箱一清空的
        // 瞬间把全屏抢回去，接着整页被当成「还在全屏」、滑到它又自动转横屏 —— 用户说的
        // 「全屏滑几条第、退出、竖屏滑同样条数又自动转过去」就是这么循环起来的
        val holder = DyFsHold.postId
        if (fullscreen && play && holder != post.id) {
            DyFsHold.postId = post.id
            DyFsHold.force = fsForce
        } else if (!fullscreen && holder == post.id) {
            DyFsHold.postId = ""
            DyFsHold.force = false
            // 退出后 3 秒内「横过来」不再自动进全屏：刚退出来那一会儿用户手是横着拿的，
            // 1.5 秒太短，手一晃又进去了
            DyFsHold.quietAt = System.currentTimeMillis() + 3000L
            DyFsHold.bump()
            com.lihuan.bili.data.DebugLog.log("FS", "退出全屏、交出保管箱 p=${post.id.takeLast(6)}")
        }
    }
    // ★ 24.72：每次换条都跟保管箱对一次账。只认保管箱里那一条，别的格子手里的
    // fullscreen / fsForce 一律当僵尸清掉 —— 这才是「全屏滑几条 → 退出 → 竖屏又自动转全屏」的根治
    androidx.compose.runtime.LaunchedEffect(DyFsHold.rev) {
        if (fullscreen && DyFsHold.postId != post.id) {
            fsForce = false
            fullscreen = false
            com.lihuan.bili.data.DebugLog.log("CM", "清掉僵尸全屏 ${post.id}")
        }
    }
    // 失去播放权才退全屏，而且必须「持续 900ms 都没恢复播放」才算真的滑走了
    // ★ 24.72：key 里加上保管箱 —— 以前只看 play，暂停状态下换条 play 不变，
    // 这条 effect 就再也不跑，格子停在全屏里出不来
    LaunchedEffect(play, DyFsHold.postId) {
        if (play) return@LaunchedEffect
        kotlinx.coroutines.delay(900)
        // ★ 24.69：全屏已经交给下一条时，这一格必须放手（否则退不出全屏、外壳也回不来），
        // 但放手不会去改方向 —— 方向由接手的那一条接着锁横屏
        // ★ 24.71：只要「不是我掌着全屏」就放手。以前这里被 fsForce 挡了一道：
        // 一条被交接走、再也没播过的格子会永远停在 fullscreen=true，这个值又会把
        // DyFullscreen.on 顶起来，翻页逻辑就误判「整页还在全屏」—— 竖屏刷视频时
        // 滑一下整屏突然转横屏，根子就在这一格没放手
        if (!fsPlayNow.value && fullscreen && DyFsHold.postId != post.id) {
            fsForce = false
            fullscreen = false
        }
    }
    // 全屏要连外壳一起收：以前只转了窗口，B 站底栏还在，横过来就变成右边一条竖导航。
    // 用 SideEffect 同步写：转屏那一两帧里，fullscreen 状态还没真值，如果等
    // DisposableEffect 异步补，底栏会先露出来一下 —— 就是用户说的「转屏容易漏底栏」
    androidx.compose.runtime.SideEffect {
        // ★ 24.74：全屏只由「保管箱里有没有 owner」决定，别再掺「当前窗口是不是横的」——
        // 以前那一句 `|| orientation == LANDSCAPE` 让任何一次转屏（包括转屏过渡）都算全屏，
        // 外壳收起来、翻页被当成「全屏里换条」，转回去又放开，一收一放就是用户看到的闪
        DyFullscreen.on = DyFsHold.postId.isNotBlank()
    }
    // 全屏只把窗口转成横屏，画面还是这一只播放器、这一块 TextureView：
    // 以前是「另开一个 Dialog + 另一个播放器」，两条片子同时在放，才会出现
    // 「切全屏时下一条盖上来」「两条声音叠在一起」。退出时把方向原样还回去
    val fsAct = remember { findActivity(ctx) }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            // ★ 24.76：这里原来记的是「这一格出生时的 requestedOrientation」，销毁时原样还回去。
            // 全屏里建出来的格子，出生方向就是 SENSOR_LANDSCAPE(6)；等你退出全屏、窗口刚转回竖屏，
            // pager 一回收这个格子，它就把窗口又掰成横屏 —— 日志里那一行
            //   09:23:19.803 窗口变成竖屏 / 09:23:20.391 窗口变成横屏（中间没有任何 [FS] 进全屏）
            // 就是它干的。现在一律只还「竖屏」：不在全屏时，方向只可能是竖的
            if (!DyFullscreen.on) {
                runCatching {
                    fsAct?.requestedOrientation =
                        android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                }
            }
        }
    }
    // ★ 24.74：窗口方向只由这一处说了算，而且规则简单到不可能打架：
    //  - 在全屏：往横屏钉（点按钮进来的每 500ms 重钉一次，防别处改回去）；
    //  - 不在全屏：往竖屏钉。页面根上已经锁了竖屏，这一句是兜底 + 退出全屏时把窗口扳回来。
    // 不再有「跟系统走 / 跟传感器走 / 交接时别碰」这些分支 —— 上一版的死循环就是这些分支
    // 在各种时机互相踩出来的。判据换成传感器之后，「横着」只有全屏一个来源
    androidx.compose.runtime.LaunchedEffect(fullscreen, fsForce, play) {
        // 只有「正在播的这一格」有资格改方向。pager 会把前后两条也摆进组合里，
        // 它们跟着乱喊「我要竖屏」就是「横竖屏一直循环转」的来源
        if (!play) return@LaunchedEffect
        val a = fsAct ?: return@LaunchedEffect
        if (fullscreen) {
            // ★ 24.75：只有「全屏归我」这一格能钉横屏。以前只要手里 fullscreen=true
            // 就钉，于是一条被交接走、留在后面的格子（僵尸值 true）等用户滑回它，
            // 它立刻又把 window 钉成横屏 —— 用户看到的就是「退出全屏后往下滑几条，
            // 又自己转回全屏」。这里直接判归属，不是我的就当场把自己的僵尸值清掉
            val owner = DyFsHold.postId
            if (owner.isNotBlank() && owner != post.id) {
                com.lihuan.bili.data.DebugLog.log(
                    "FS",
                    "我不是全屏owner（owner=${owner.takeLast(6)}）→ 清掉僵尸全屏 p=${post.id.takeLast(6)}",
                )
                fsForce = false
                fullscreen = false
                return@LaunchedEffect
            }
            if (owner.isBlank()) DyFsHold.postId = post.id
            // 全屏里也要接住「交接」：上一格滑走、这一格接手时窗口不能先落回竖屏
            DyLand.locked = true
            val repin = fsForce
            com.lihuan.bili.data.DebugLog.log(
                "FS",
                "进全屏 p=${post.id.takeLast(6)} force=$fsForce 传感器横=${DyOrient.land}",
            )
            while (true) {
                runCatching {
                    a.requestedOrientation =
                        android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                }
                kotlinx.coroutines.delay(500)
                // 已经不在播 / 已经退出全屏：立刻停手
                if (!playNow2.value || !fullscreenNow.value) break
                // 传感器进来的全屏（没点按钮）：手机已经转回竖着了就交给下面那条管
                if (!repin && !DyOrient.land) break
            }
        } else {
            val holder = DyFsHold.postId
            // ★ 24.74：全屏里滑到下一条时的「接手」——上一格在横屏里把全屏交给了我，
            // 我这里直接把 fullscreen 顶起来，窗口一秒都不用落回竖屏。
            // 只认刚交接的那 4 秒，过期就当没这回事（免得一份旧持有点把后面每条都拽进全屏）
            if (holder == post.id && System.currentTimeMillis() - DyFsHold.at < 4000L) {
                fsSnap = runCatching { tex.bitmap }.getOrNull()
                fsForce = true
                fullscreen = true
                com.lihuan.bili.data.DebugLog.log(
                    "FS",
                    "接手全屏 p=${post.id.takeLast(6)} 距交接=${System.currentTimeMillis() - DyFsHold.at}ms",
                )
                return@LaunchedEffect
            }
            // 还在交接中：别抢在接手的那一条前面把窗口按回竖屏，
            // 否则手机横着、窗口竖着，整屏就被横着画成竖版（就是「转 90°」那一下）
            if (holder.isNotBlank()) return@LaunchedEffect
            if (a.requestedOrientation != android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT) {
                com.lihuan.bili.data.DebugLog.log(
                    "ROT",
                    "钉竖屏 p=${post.id.takeLast(6)} 原=${a.requestedOrientation} locked=${DyLand.locked}",
                )
            }
            runCatching {
                a.requestedOrientation =
                    android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
            if (DyLand.locked) {
                // 刚退出全屏：等窗口真转回竖屏，再把「自动旋转」交还给系统设置
                DyLand.locked = false
                kotlinx.coroutines.delay(450)
            }
        }
    }
    // ★ 24.71：全屏里「状态栏 + 进度条」只有这一处在管，而且两个永远同进同出。
    // 以前是三处各写一遍：进全屏 hide 一次、换条时这一格被拆掉 onDispose 又 show 一次、
    // fsForce 每 500ms 再 hide 一次 —— 互相拉扯的结果就是用户录屏里状态栏
    //「藏 → 露 → 藏」闪两下、切条时顶部图标还被切掉一半。
    // 现在的规则：一进全屏就收（fsCtl=false），点一下屏幕两个一起出来，3 秒没动一起收。
    androidx.compose.runtime.LaunchedEffect(fullscreen, fsCtl, cfgNow.orientation, play) {
        // 只有正在播的这一格能碰窗口状态，别的格子跟着乱收乱放就会闪
        if (!play) return@LaunchedEffect
        val ctrl = fsAct?.window?.let {
            androidx.core.view.WindowCompat.getInsetsController(it, it.decorView)
        }
        runCatching {
            val bars = androidx.core.view.WindowInsetsCompat.Type.systemBars()
            if (fullscreen && !fsCtl) {
                // 全屏且控制条收着：系统栏一起收（从边缘划一下能临时叫出来）
                ctrl?.systemBarsBehavior =
                    androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                ctrl?.hide(bars)
            } else {
                // 控制条露出来的时候系统栏也留着，不设成 transient —— 否则系统几秒后
                // 自己把它收起来，进度条还在，又变成「一半有、一半没有」
                ctrl?.systemBarsBehavior =
                    androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
                ctrl?.show(bars)
            }
        }
    }
    // 矩阵在 Surface 重建的那一下会丢，默认矩阵就是把画面横竖各自拉满，
    // 看着就是「滑过去中间有一帧被拉长」。改成直接把 TextureView 量成视频比例的位置：
    // 铺满时按「裁切」算尺寸、留边时按「完整」算尺寸，画面永远不会被非等比拉伸
    var vidW by remember(post.id) { mutableIntStateOf(0) }
    var vidH by remember(post.id) { mutableIntStateOf(0) }
    var vidPar by remember(post.id) { mutableFloatStateOf(1f) }
    // 同一个视频接口会给几条线路（v3-web / v5-web / v26-web…）。登录之后第一条偶尔被 CDN
    // 挡成 403，换一条就好 —— 但换线路**不能重建播放器**：重建要重新绑 Surface、重新缓冲，
    // 用户看到的就是「刷着刷着黑一下」。所以播放器只有一只，换线路只换 MediaItem
    // 移动数据省流量：记忆里的 1080p 先压到 720p（没有就 540p/480p/360p）。
    // 用户这次运行里自己挑过档（DyQuality.manual）就不压，按他挑的走
    val qCap = remember(post.id, saver) {
        if (saver && !DyQuality.manual) {
            listOf("720p", "540p", "480p", "360p")
                .firstNotNullOfOrNull { n -> post.qualities.firstOrNull { it.first == n }?.second }
        } else {
            null
        }
    }
    val urls = remember(post.id, qPick, qCap) {
        // 选了档位就从那一档起播；没选还是接口给的那条（转发口打头，CDN 兜底）
        val forced = post.qualities.getOrNull(qPick)?.second
        val raw = (listOf(qCap ?: "", forced ?: "") + listOf(post.play) + post.playList)
            .filter { it.isNotBlank() }.distinct()
        // ★ 25.49.31：死链一条都不进候播队列（deadCdnUrl 里有电脑上一次实跑的证据：
        // v26-web-prime / v11-web-prime 这类直链换四种请求头都是 403，转发口裸 UA 就 206）。
        // 全被滤掉才退回原样，避免这条视频彻底播不了
        val alive = raw.filterNot { deadCdnUrl(it) }.ifEmpty { raw }
        // 转发口排前面：url_list 的原始顺序是「两条死链 + 一条转发口」，
        // 照着顺序试就是每条片子先黑 2.2 秒再换线（25.49.30 日志里那 5 条慢页面）
        val ordered = if (qPick >= 0 || qCap != null) alive
        else alive.sortedBy { if (it.contains("/aweme/v1/play/")) 0 else 1 }
        ordered.take(4)
    }
    // ★ 25.23：起始线路也照「上次放出来的那条」来，别每次都从 0 试
    var urlIdx by remember(post.id) {
        val remembered = DouyinPlayHint.goodLine(post.id)?.get(1)?.coerceAtLeast(0) ?: 0
        // ★ 25.49.30：这条视频没记过线路，但打头那条（接口给的转发口）最近连着几条都是零字节 ——
        // 说明它这会儿在本机就是不通。新片子直接从备用线开局，别再每条都先黑 2 秒撞一次
        val start = if (remembered == 0 && urls.size > 1 && DouyinPlayHint.skipHead()) 1 else remembered
        mutableIntStateOf(start)
    }
    // 请求头也要轮着试：登录之后同一台机器上，有的片子要带登录 cookie、有的要 Referer 精确到
    // 视频页、有的反而不能带 cookie（带了就 403）。只靠一套请求头，就会出现
    // 「能刷几条、忽然又黑一片」。三条路子挨个试，全都试完才报错
    val profiles = remember(post.id) {
        // ★ 25.12：顺序换了。25.11 日志里 833650 / 255019 那几条前面几条线路全是零字节，
        // 最后靠「精确到视频页的 Referer」才活；CDN 直链（*.douyinvod.com）更是没有精确
        // Referer 直接 403。网页播放器本来就用 /video/<id> 当 Referer，所以精确那条先试
        listOf(
            cookie to "https://www.douyin.com/video/${post.id}",
            cookie to "https://www.douyin.com/",
            "" to "https://www.douyin.com/video/${post.id}",
        )
    }
    // 起始就从上次放出来的那套请求头开始试；没成功过才从第 0 套开始
    var profileIdx by remember(post.id) {
        val g = DouyinPlayHint.goodLine(post.id)?.get(0) ?: DouyinPlayHint.profile
        mutableIntStateOf(g.coerceIn(0, profiles.size - 1))
    }
    // ★ 25.04：整套 LoadControl 包一层兜底。参数配错（比如 25.03 那两个毫秒值写反了）
    // 会在构造时就抛 IllegalArgumentException，直接崩掉整个分区 —— 以后再错也只是
    // 退回 media3 默认缓冲，不至于连抖音都进不去
    val player = remember(post.id, saver) {
        val built = runCatching {
            ExoPlayer.Builder(ctx)
                .setLoadControl(
                // 抖音这种一条几十秒的片子，media3 默认往前缓冲 50 秒，等于把整条片子
                // 全拉下来：状态栏网速那串数字直接飙上去，流量和功耗都白烧。收紧成
                // 「够播就行」，滑走立刻停机
                // 起播阈值回到早期那版：凑够 250ms 就开播（现在默认是 700ms），
                // 重缓冲也只要 500ms 就继续。抖音这种一条几十秒的片子，700ms 那一版
                // 用户感觉就是「每条都要等一下」；250/500 是十几版之前滑得飞快时的值
                androidx.media3.exoplayer.DefaultLoadControl.Builder()
                    // ★ 25.03：日志（25.02，移动网络）里每条视频都下到 4MB 的字节闸上限，
                    // 三条格子同时开工 + 滑走重来，状态栏就是「十几兆每秒」。官方 App 一条
                    // 只看几秒缓冲，所以这里把时间窗和字节闸一起砍下来：
                    //   起播 600ms、最多往后 1500ms（省流量 1200ms）
                    //   字节闸 1.2MB（省流量 800KB）—— 4MB 相当于把一条短视频整条下下来
                    // ★ 25.04：这里有一条硬约束 —— DefaultLoadControl 要求
                    // minBufferMs >= bufferForPlaybackAfterRebufferMs，否则构造时直接抛
                    // IllegalArgumentException（25.03 一进分区就崩，就是我把这两个写反了）。
                    // 现在的取值：起播门槛 700/800ms、断粮后 500/600ms、时间窗 1200/1500ms
                    // ★ 25.10：断粮门槛再抬一档。25.09 的 1.2s 仍然偏紧 —— 网速一抖就见底，
                    // 断一次补 1.2s、播一秒又断，看着就是「划几个卡一下」。现在维持 2 秒余量、
                    // 最多往前缓冲 3.6 秒，宁可多下一点，也别一阵一阵卡
                    .setBufferDurationsMs(
                        // ★ 25.13：再抬一档。25.12 用户真机上还是「不少视频会卡住」，
                        // 2 秒余量 / 3.6 秒缓冲窗在 1080p（码率 2.5Mbps 上下）只有 1 兆出头，
                        // 网络一抖就见底，断一次补一秒、播一秒又断。现在 Wi-Fi 下 3 秒余量、
                        // 最多往前 7 秒（约 2.6MB，一条短视频看几秒就够，不会一直下）
                        // ★ 25.49.8：对着官方（TikTok）的实测策略收 —— 它一条片子平均 4.9MB，
                        // 但**只给下一条预下 0.5~1.8MB 的「第一块」**，第二条分片要等真开播才拉。
                        // 我们这边同理：移动网络上窗口收到 1 秒多一点，够 3~4 秒的片子连播，
                        // 真遇上长片再补就是了（补的一次也就几百 KB）
                        if (saver) 1200 else 2400,
                        if (saver) 2400 else 6000,
                        250,
                        if (saver) 900 else 1800,
                    )
                    .setTargetBufferBytes(
                        // ★ 25.49.8：字节闸跟着收（0.8MB / 2.4MB）。
                        // 720p 约 0.3MB/s，1.2 秒余量 + 2.4 秒窗口 ≈ 0.7~1MB，跟字节闸对得上
                        if (saver) 800_000 else 2_400_000,
                    )
                    .setBackBuffer(
                        // ★ 25.21：留 4 秒回看缓冲。以前是 0（一点不留），
                        // 往回滑 / 手指往回拖一点点都要重新拉；4 秒约 1.2MB，
                        // 换「往回不卡」这个体感值得
                        4_000,
                        false,
                    )
                    .build(),
                )
                .build()
        }.getOrElse {
            com.lihuan.bili.data.DebugLog.log("PLAY", "缓冲参数不被接受，退回默认 LoadControl：${it.message}")
            ExoPlayer.Builder(ctx).build()
        }
        built
            // 播完就换下一条（以前是单条循环，一条片子来回放）
            .apply { repeatMode = Player.REPEAT_MODE_OFF }
            // ★ 24.56：播放器一建出来就套上全局倍速，换条不会跳回 1 倍
            .apply { runCatching { setPlaybackSpeed(DySpeed.value) } }
    }

    // listener 是随播放器一起建的，读不到最新的 play / onEnded，用 State 兜一下。
    // 声明必须在 openCurrent / nextFallback 之前：这两处都要判断「这一格现在是不是当前条」
    val playNow = androidx.compose.runtime.rememberUpdatedState(play)
    val endedNow = androidx.compose.runtime.rememberUpdatedState(onEnded)

    // ★ 24.77：兜底防黑屏。源已经装好、解码器也报出了画面尺寸，却在 2.6 秒里一直
    // 没收到 onRenderedFirstFrame（某些编码/线路偶发不回调），画面会一直藏着 —— 用户看到
    // 就是「上下滑的时候偶尔整块黑」。这时候把画面放回来，宁可比封面糙一点，也不要黑屏
    androidx.compose.runtime.LaunchedEffect(play, post.id, openSeq) {
        if (!play) return@LaunchedEffect
        kotlinx.coroutines.delay(2600)
        // ★ 25.07：只有「确实在下、就是没回调首帧」才放行。25.06 日志里 349632 是
        // buffered=0ms —— 一个字节都没下来，这时候放行等于把一块黑画面摆给用户看，
        // 然后还要再等 2 秒才轮到看门狗换线路。零字节就交给看门狗 1.5 秒切线路
        val got = runCatching { player.bufferedPosition }.getOrDefault(0L)
        if (!framed && play && player.mediaItemCount > 0 && got > 0) {
            framed = true
            com.lihuan.bili.data.DebugLog.log(
                "PLAY",
                "2.6s 没等到首帧回调，强制放行 p=${post.id.takeLast(6)} state=${player.playbackState} buffered=${got}ms",
            )
        }
    }

    // 把这只播放器交给外层手势层：手指左右拖的时候由 DouyinFeed 统一 seek
    androidx.compose.runtime.LaunchedEffect(player, play) {
        if (play) DySeek.player = player else if (DySeek.player === player) DySeek.player = null
    }
    // ★ 24.77：轮到自己播了再去拉弹幕（一次一条，滑过去的不拉），拉过的进程内记着
    androidx.compose.runtime.LaunchedEffect(post.id, play, dmOn) {
        if (!play || !dmOn) return@LaunchedEffect
        if (DyDmStore.known(post.id)) {
            dmRows = DyDmStore.cached(post.id) ?: emptyList()
            return@LaunchedEffect
        }
        val dur = runCatching { player.duration }.getOrDefault(60_000L)
        dmRows = DyDmStore.load(web, post.id, if (dur in 1_000L..3_600_000L) dur else 60_000L)
    }
    androidx.compose.runtime.DisposableEffect(player) {
        DyPlayers.add(player)
        onDispose {
            DyPlayers.remove(player)
            if (DySeek.player === player) DySeek.player = null
        }
    }

    // 按当前 urlIdx + profileIdx 重新装一条源
    fun openCurrent() {
        // 收藏/历史/点赞这些列表里，卡片是先出来的、播放地址是点开之后才补的。
        // 地址还没到就不要装空源（装了必报错，接着就是黑屏 + 看门狗白等 5 秒）。
        // 等 post.play 补上，LaunchedEffect(post.play) 会再叫一次
        if (post.play.isBlank() && urls.isEmpty()) return
        // 第 0 条是「记忆档」的直链，实测经常 403。两种情况别拿它去撞：
        //  · 这个档已经被证死（连续撞两次）——之后再刷每条都直接走接口默认那条
        //  · 这一格只是预加载的邻居 —— 只为先出一帧，没必要按偏好去试死链，还抢带宽
        val memoName = post.qualities.getOrNull(qPick)?.first.orEmpty()
        // qCap != null 时第 0 条是省流量压过的档，不是记忆档，别拿它去记「记忆档能不能用」
        val skipForced = urlIdx == 0 && qPick >= 0 && qCap == null &&
            (!playNow.value || memoName == DyQuality.dead)
        if (skipForced && urlIdx == 0) urlIdx = 1
        val u = urls.getOrElse(urlIdx) { post.play }
        val p = profiles.getOrElse(profileIdx) { profiles.first() }
        // ★ 25.05：同一个地址不重复装。日志里 post=332123 连着 OPEN 了五次、
        // 每次都从 0 重新下 900KB —— setMediaSource 一装就把已经下好的进度全扔了。
        // 地址没变、源还在、也没报错，就只是对齐一下「放不放」
        val cur = runCatching { player.currentMediaItem?.localConfiguration?.uri?.toString() }.getOrNull()
        if (cur != null && cur == u && player.mediaItemCount > 0 && playErr == null) {
            runCatching { player.playWhenReady = play && !paused }
            return
        }
        com.lihuan.bili.data.DebugLog.log(
            "OPEN",
            "post=${post.id.takeLast(6)} p=$profileIdx u=$urlIdx host=${hostOf(u)} cookie=${p.first.isNotBlank()} " +
                "ref=${p.second.removePrefix("https://www.douyin.com")}",
        )
        runCatching {
            val src = douyinMediaSource(u, p.first, p.second, post.title, post.author, post.id)
            player.setMediaSource(src)
            // 装源这一步不负责「放不放」：预加载的邻居装源时也要保持静音暂停，
            // 否则换线路/换清晰度之后它自己就开播了（两条声音叠一起）
            runCatching { player.playWhenReady = play && !paused }
            player.prepare()
            openSeq += 1
        }.onFailure { playErr = it.message ?: "视频起不来" }
    }

    // 切档位：从当前位置接着播，不回到片头，也不停一下再重来
    LaunchedEffect(qPick) {
        if (qPick < 0 || appliedQ == qPick) return@LaunchedEffect
        appliedQ = qPick
        val at = runCatching { player.currentPosition }.getOrDefault(0L)
        val going = play && !paused
        urlIdx = 0
        profileIdx = 0
        // 旧尺寸一律作废：新源的分辨率和旧档可能不一样，留着旧值就会按错比例拉一帧
        qSwitch = true
        vidW = 0
        vidH = 0
        framed = false
        openCurrent()
        runCatching { player.seekTo(at) }
        runCatching { player.playWhenReady = going }
        // 兜底：万一这一档拉不出来（403），四秒后把画面放回来，别一直黑着
        kotlinx.coroutines.delay(4000)
        if (qSwitch) {
            qSwitch = false
            framed = true
        }
        com.lihuan.bili.data.DebugLog.log(
            "PLAY",
            "切清晰度 post=${post.id.takeLast(6)} 档=${post.qualities.getOrNull(qPick)?.first} 从 ${at}ms 续",
        )
    }

    // 一层层退：先换请求头，再换线路，全试完才把错误摆出来
    // ★ 25.07：zeroBytes=true 表示这条线路一个字节都没吐（buffered 一直是 0），
    // 那不是鉴权/请求头的问题，换请求头没用 —— 直接跳过剩下的请求头，换下一条线路
    fun nextFallback(reason: String, zeroBytes: Boolean = false) {
        com.lihuan.bili.data.DebugLog.log(
            "FALLBACK",
            "reason=$reason  from p=$profileIdx u=$urlIdx urlCount=${urls.size} zero=$zeroBytes",
        )
        // 预加载的邻居撞墙就到此为止：在这儿一层层试是白烧流量、还跟当前这条抢带宽。
        // 等真轮到它时再从第一条线路重新装（LaunchedEffect(play…) 里那段）
        if (!playNow.value) {
            playErr = reason
            return
        }
        // ★ 25.09：zeroBytes = 这条线路一个字节都没回来。25.08 还先换一次请求头，
        // 结果两次都是「换了照样零字节，再换线路才好」—— 白扔 2 秒。现在直接跳线路；
        // 线路都试完了才退回来换请求头兜底
        // ★ 25.12：同一批线路里往往有好几条是**同一个 host**（都是 www.douyin.com 的转发口），
        // host 不通就全不通。25.11 日志里 833650 连试 u=0/1/2 三条全零字节、白等 2.7 秒，
        // 而 u=3 是 CDN 直链、一装就出画。现在零字节直接跳到「host 不一样」的那条
        if (zeroBytes) {
            DouyinPlayHint.noteZero(urlIdx)
            val curHost = hostOf(urls.getOrElse(urlIdx) { post.play })
            val other = (urlIdx + 1 until urls.size).firstOrNull { hostOf(urls[it]) != curHost }
            when {
                other != null -> {
                    urlIdx = other
                    profileIdx = 0
                }
                // ★ 25.23：没有不同 host 的线路时，先换**下一条线路**，别再换请求头。
                // 25.22 日志：775433 是 p=0 u=0 零字节 → p=1 零 → p=2 零（白等 4.6 秒），
                // 最后 u=1 p=0 一下就出画了。线路本身才是问题，请求头不是
                urlIdx < urls.size - 1 -> {
                    urlIdx += 1
                    profileIdx = 0
                }
                profileIdx < profiles.size - 1 -> profileIdx += 1
                else -> {
                    // ★ 25.49.33：**全都零字节 = 这条真放不出来，别把人钉在黑影上**。
                    // 25.49.32 的日志：639652 从 22:26:36.88 到 22:26:45.97 一直是 0KB
                    // （p=2 u=0 零 → p=0 u=1 零），用户在这一格上滑不动也看不到东西。
                    // 这种情况 20 秒内自动上滑一条（只跳一次，免得网络整体不好时一路空翻）
                    playErr = reason
                    val nowT = android.os.SystemClock.elapsedRealtime()
                    if (nowT - DouyinPlayHint.lastZeroSkipAt > 20_000L) {
                        DouyinPlayHint.lastZeroSkipAt = nowT
                        com.lihuan.bili.data.DebugLog.log(
                            "SKIP",
                            "全部线路零字节，自动上滑下一条 post=${post.id.takeLast(6)}",
                        )
                        onGoTo(index + 1)
                    }
                    return
                }
            }
        } else if (profileIdx < profiles.size - 1) {
            profileIdx += 1
        } else if (urlIdx < urls.size - 1) {
            urlIdx += 1
            profileIdx = 0
        } else {
            playErr = reason
            return
        }
        // ★ 25.13：换线路时记住放到哪儿了，装完源立刻 seek 回去。
        // 以前换线路一律从 0 开始，已经出过画面的视频「卡一下」之后跳回片头，
        // 看着就是「卡住不动/重新开始」—— 这也是用户说的卡顿里最扎眼的一种
        val resumeAt = if (framed) runCatching { player.currentPosition }.getOrDefault(0L) else 0L
        openCurrent()
        if (resumeAt > 1_000L) runCatching { player.seekTo(resumeAt) }
        // 换线路只在「当前这条」才继续放；预加载的邻居换线路时保持静音不播
        runCatching { player.playWhenReady = play && !paused }
        runCatching { if (!play) player.volume = 0f }
    }

    // 倍速跟着状态走：长按 2x、松手回到「更多」里选的那个倍速（全局那个值）
    LaunchedEffect(player, speeding, speed) {
        runCatching { player.setPlaybackSpeed(if (speeding) 2f else speed) }
    }

    // 全屏那只播放器自己也出声，所以这期间把屏幕上这条先停掉；关掉全屏再接着放
    LaunchedEffect(fullscreen) {
        // 全屏不再是「另开一只播放器」，这一只就是全屏那只，所以进来时不能暂停它
        if (!fullscreen && play && !DyHold.holding) runCatching { player.play() }
    }

    fun ensureSource() {
        if (player.mediaItemCount > 0) return
        openCurrent()
    }

    DisposableEffect(player) {
        ScreenAwake.acquire(ctx)
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(size: VideoSize) {
                // 直接用 media3 报的宽高：解码到 Surface 时系统已经按 rotation 把画面转正了，
                // 再自己按 unappliedRotationDegrees 换一次宽高等于转了两遍 —— 横着拍的片子会被
                // 当成竖屏，满屏放大裁切，看着就是「比例不对」。像素宽高比照旧带上
                // ★ 25.49.21：上面这条对绝大多数机子成立，但个别片源 media3 不会替我们转正
                // （unappliedRotationDegrees 非 0，常见于竖拍但按横向编码的片子）。
                // 那时候框会按「横」摆，而画面是「竖」的 —— TextureView 的默认矩阵是把画面
                // 横竖各自拉满，于是整幅被拉长。用户截图里那条 insta 运动相机片子就是这么来的：
                // 偶尔一条，但一出来就「完全变形」。这里把没转的那 90° 补上；
                // 像素宽高比也夹一下，避免个别流报个离谱的 SAR 把比例带偏
                vidPar = if (size.pixelWidthHeightRatio > 0f) {
                    size.pixelWidthHeightRatio.coerceIn(0.5f, 2f)
                } else 1f
                if (size.unappliedRotationDegrees == 90 || size.unappliedRotationDegrees == 270) {
                    vidW = size.height
                    vidH = size.width
                } else {
                    vidW = size.width
                    vidH = size.height
                }
            }

            override fun onRenderedFirstFrame() {
                framed = true
                qSwitch = false
                // ★ 25.49.21：个别片源 onVideoSizeChanged 压根不回调（换线 / 预载格子先绑了
                // Surface 再注册监听之类的时序），vidH 永远是 0，于是框按接口给的宽高摆 ——
                // 接口那对宽高经常是转过 90° 的，画面就被拉长成「完全变形」。
                // 已经出首帧了，player.videoSize 一定有值，直接补一次
                if (vidH <= 0) {
                    runCatching { player.videoSize }.getOrNull()?.let { s ->
                        if (s.height > 0) {
                            vidPar = if (s.pixelWidthHeightRatio > 0f) {
                                s.pixelWidthHeightRatio.coerceIn(0.5f, 2f)
                            } else 1f
                            if (s.unappliedRotationDegrees == 90 || s.unappliedRotationDegrees == 270) {
                                vidW = s.height
                                vidH = s.width
                            } else {
                                vidW = s.width
                                vidH = s.height
                            }
                            com.lihuan.bili.data.DebugLog.log(
                                "FRAME",
                                "补尺寸 post=${post.id.takeLast(6)} ${vidW}x${vidH}",
                            )
                        }
                    }
                }
                // 这一套请求头确实能把画面拉出来，记下来给后面每一条先用
                DouyinPlayHint.profile = profileIdx
                // ★ 25.23：这条视频这次是靠 (p,u) 这一对出的画 —— 记到「这条视频」头上。
                // 往回滑重建这一格时直接从这一对开始，不用再把死线撞一遍
                DouyinPlayHint.markGood(post.id, profileIdx, urlIdx)
                // ★ 25.49.30：这条线真能出画，把「打头线不通」的账清掉
                DouyinPlayHint.noteOk(urlIdx)
                // 走记忆档那条（u=0）真的出了画面：这档在本机是能用的，清掉之前的失败账
                if (urlIdx == 0 && qPick >= 0 && qCap == null) {
                    post.qualities.getOrNull(qPick)?.first?.let { n -> DyQuality.markOk(n) }
                }
                com.lihuan.bili.data.DebugLog.log(
                    "FRAME",
                    "post=${post.id.takeLast(6)} 出首帧  p=$profileIdx u=$urlIdx  " +
                        "共 ${android.os.SystemClock.elapsedRealtime() - bornAt}ms",
                )
            }

            override fun onPlayerError(error: PlaybackException) {
                // 记忆档的直链撞墙 → 记一笔账。连续两次都拉不出来，就判它在本机不可用，
                // 后面每条片子都不再先撞它（不然每条黑屏前都要白等一两个来回）
                if (urlIdx == 0 && qPick >= 0 && qCap == null) {
                    post.qualities.getOrNull(qPick)?.first?.let { n ->
                        if (DyQuality.markFail(n)) {
                            com.lihuan.bili.data.DebugLog.log(
                                "PLAY",
                                "记忆档 $n 在本机拉不出来，先不按它切（只在本次运行内）",
                            )
                        }
                    }
                }
                // 403 / 400 这种多半是这条线路配这套请求头被挡：换下一条（同一只播放器，
                // 不重建、不重绑 Surface，所以画面不会整块黑一下），全试完才把错误摆出来
                nextFallback("视频地址打不开（${error.errorCodeName}）")
            }

            // 最后一道保险：这一格已经不是当前条，却真的开始出声了（不管哪条路径漏掉），
            // 立刻掐掉。宁可这一帧不出声，也不让两条声音叠在一起
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying && !playNow.value) {
                    com.lihuan.bili.data.DebugLog.log(
                        "STATE",
                        "邻居出声了 post=${post.id.takeLast(6)} 立刻掐掉 p=$profileIdx u=$urlIdx",
                    )
                    runCatching { player.volume = 0f }
                    runCatching { player.playWhenReady = false }
                    runCatching { player.pause() }
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                com.lihuan.bili.data.DebugLog.log(
                    "STATE",
                    "post=${post.id.takeLast(6)} ${stateName(state)}  p=$profileIdx u=$urlIdx play=${playNow.value}",
                )
                // ★ 25.10：「划几个就卡一下」到底是起播等缓冲，还是播到一半断粮 ——
                // 已经出过画面又回到 BUFFERING 就是后者，单独记一行，带上卡住时的缓冲和进度
                if (state == Player.STATE_BUFFERING && framed && playNow.value) {
                    val b = runCatching { player.bufferedPosition }.getOrDefault(0L)
                    val pos = runCatching { player.currentPosition }.getOrDefault(0L)
                    stallBox[0] += 1
                    com.lihuan.bili.data.DebugLog.log(
                        "STUTTER",
                        "播放中卡住 #${stallBox[0]} post=${post.id.takeLast(6)} pos=${pos}ms buffered=${b}ms " +
                            "p=$profileIdx u=$urlIdx",
                    )
                    // ★ 25.12：把 25.10 那个「两次断粮就自动降一档」删了。
                    // 25.11 日志里 081139 是「buffered 有 6 秒、就是不出帧」，断粮计数在
                    // 这种假卡上照样往上走，于是它自己把档切了 —— setMediaSource 一装，
                    // 缓冲全扔、Surface 解绑，本来只差一帧的片子又从头来，黑得更久。
                    // 断粮就交给 LoadControl 补，真拉不动由看门狗换线路，不再中途改档
                    if (stallBox[0] >= 2 && dropBox[0] == 0) {
                        dropBox[0] = 1
                        com.lihuan.bili.data.DebugLog.log(
                            "STUTTER",
                            "这一条反复断粮，先按原档扛着（不再自动降档）p=$profileIdx u=$urlIdx",
                        )
                    }
                }
                // 播完这一条就翻到下一条，别在同一条上循环
                // ★ 25.49.7：以前只要是 ENDED 就翻。可媒体3 在「刚建好、还没装源」
                // 的那一格里也会抛一次 ENDED（日志里每格都是 `ENDED p=0 u=0` 打头），
                // 于是一进场就连翻二十几条。真播完必须同时满足：出过画面、时长有效、
                // 进度已经走到片尾（差不到 0.8 秒）
                if (state == Player.STATE_ENDED && playNow.value) {
                    val dur = runCatching { player.duration }.getOrDefault(0L)
                    val pos = runCatching { player.currentPosition }.getOrDefault(0L)
                    if (framed && dur > 0L && pos >= dur - 800L) {
                        endedNow.value()
                    } else {
                        com.lihuan.bili.data.DebugLog.log(
                            "STATE",
                            "忽略一次假结束 post=${post.id.takeLast(6)} " +
                                "framed=$framed dur=${dur}ms pos=${pos}ms",
                        )
                    }
                }
            }
        }
        player.addListener(listener)
        // 每一次真的发出去的取流请求都记一笔：什么时候发、多少毫秒回、回了多少字节、失败是什么码。
        // 「黑屏十几秒」到底是没连上、连上了不给数据、还是数据到了但解码慢，看这一段就能分清
        val analytics = object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            private var n = 0
            private var t0 = 0L
            // ★ 25.05：这一格一共下了多少字节（关格时落一行日志，用来和官方 App 对账）
            private var bytes = 0L
            fun total() = bytes
            override fun onLoadStarted(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                loadEventInfo: androidx.media3.exoplayer.source.LoadEventInfo,
                mediaLoadData: androidx.media3.exoplayer.source.MediaLoadData,
            ) {
                n += 1
                t0 = android.os.SystemClock.elapsedRealtime()
                com.lihuan.bili.data.DebugLog.log(
                    "LOAD",
                    "#$n 开始  post=${post.id.takeLast(6)} p=$profileIdx u=$urlIdx " +
                        "host=${hostOf(urls.getOrElse(urlIdx) { post.play })}",
                )
            }

            override fun onLoadCompleted(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                loadEventInfo: androidx.media3.exoplayer.source.LoadEventInfo,
                mediaLoadData: androidx.media3.exoplayer.source.MediaLoadData,
            ) {
                bytes += loadEventInfo.bytesLoaded
                com.lihuan.bili.data.DebugLog.log(
                    "LOAD",
                    "#$n 完成  ${android.os.SystemClock.elapsedRealtime() - t0}ms  ${loadEventInfo.bytesLoaded}B",
                )
            }

            override fun onLoadCanceled(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                loadEventInfo: androidx.media3.exoplayer.source.LoadEventInfo,
                mediaLoadData: androidx.media3.exoplayer.source.MediaLoadData,
            ) {
                // ★ 25.07：视频流是边下边播，缓冲够了 ExoPlayer 就把这次 load 掐断 —— 走的是
                // 这个回调，不是 onLoadCompleted。25.06 只认 Completed，所以每条都记成「共下 0KB」，
                // 对账数字全是假的。掐断的字节也要算进去
                bytes += loadEventInfo.bytesLoaded
            }

            override fun onLoadError(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                loadEventInfo: androidx.media3.exoplayer.source.LoadEventInfo,
                mediaLoadData: androidx.media3.exoplayer.source.MediaLoadData,
                error: java.io.IOException,
                wasCanceled: Boolean,
            ) {
                val code = (error as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode
                com.lihuan.bili.data.DebugLog.log(
                    "LOAD",
                    "#$n 失败  ${android.os.SystemClock.elapsedRealtime() - t0}ms  code=${code ?: "-"} " +
                        "${error.javaClass.simpleName}: ${error.message?.take(120)}",
                )
            }
        }
        player.addAnalyticsListener(analytics)
        player.setVideoTextureView(tex)
        onDispose {
            // ★ 25.49.8：这里不再读 ExoPlayer 的 onLoadCompleted/Canceled 计数了 ——
            // 滑走时 stop() 一掐，取消回调还在播放线程排队，removeAnalyticsListener 就先把它扔了，
            // 日志里每条都是「共下 0KB」，等于没记。真正的网卡字节数在 DyBytes 里（CountSource 那只）
            runCatching { player.stop() }
            com.lihuan.bili.data.DebugLog.log(
                "LOAD",
                "本条收工 post=${post.id.takeLast(6)} 抖音累计 ${DyBytes.sum() / 1024}KB " +
                    "断粮×${stallBox[0]}",
            )
            runCatching { player.pause() }
            // 滑走那一下就把在飞的请求掐掉：release 还要等 400ms，这段时间它仍在往下拉，
            // 连划十条就是白白多下好几兆（移动数据上尤其明显）
            runCatching { player.clearVideoTextureView(tex) }
            player.removeListener(listener)
            player.removeAnalyticsListener(analytics)
            ScreenAwake.release()
            // 一屏三条视频，滑走时三条播放器一起 release 会在主线程上抖一帧，
            // 看着就是切分区时闪一下；挪到 400ms 后再放，错开这一帧
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                { runCatching { player.release() } },
                400,
            )
        }
    }

    // 下一页提前 prepare，滑过去直接有第一帧，不会先黑一下。
    // ★ 24.75：移动数据也预加载了。原来「省流量」时邻居一律不取流，结果下一条要等
    // 半秒到两秒才出画面 —— 用户感知就是「滑下一条出不来、要求网速极高」。
    // 现在邻居照样预加载（只预加载紧邻的一条 + 只取前 1MB），流畅优先。
    LaunchedEffect(preload, cookie) {
        // ★ 25.49.8：移动网络下也预载下一条了，但只给它「头一小段」——
        // 见下面 warmStop()。官方（TikTok）安卓端是常驻 5 条首块、每条 0.5~1.8MB，
        // 我们只留 1 条、只留 0.4 秒左右，够滑过去立刻出画，又不至于白下整条
        if (preload) ensureSource()
    }

    // ★ 25.49.8：预载的邻居只许下「第一块」。
    // 以前移动网络干脆不预载 → 每次滑过去都要现场 302 + 建连（日志里 `零字节` 0.6~1.8 秒），
    // 于是每滑一条都先看见一帧封面，用户说的「下滑出现一帧封面、卡一下」就是这段。
    // 现在：等到真有数据（buffered > 400ms）再补 300ms 就停，剩下的字节留在磁盘缓存里，
    // 真滑过去时从缓存续上，不走网 —— 既不卡，也不重复下
    LaunchedEffect(preload, play, cookie) {
        if (play || !preload) return@LaunchedEffect
        var waited = 0
        while (waited < 3000 && !playNow.value) {
            kotlinx.coroutines.delay(100)
            waited += 100
            val got = runCatching { player.bufferedPosition }.getOrDefault(0L)
            if (got >= 400L) break
        }
        if (!playNow.value) {
            kotlinx.coroutines.delay(300)
            if (!playNow.value) {
                val got = runCatching { player.bufferedPosition }.getOrDefault(0L)
                com.lihuan.bili.data.DebugLog.log(
                    "WARM",
                    "预载停在 ${got}ms  下了 ${DyBytes.sum() / 1024}KB 累计  p=${post.id.takeLast(6)}",
                )
                // ★ 25.49.11：这里原来 `stop()`，把播放器打回 IDLE、解码器一起放掉 ——
                // 于是滑到这一条时表面没有一帧可用，先露出封面再等重新 prepare（用户说的
                // 「滑的时候偶尔冒出封面」就是这段）。改成「暂停 + 留着缓冲」：
                // 字节也不会多下（LoadControl 的额度就那么多），滑过去直接接着放
                runCatching {
                    player.pause()
                    player.playWhenReady = false
                }
            }
        }
    }

    // ★ 25.03：邻居页只准先下一小段（300KB 级的额度由 LoadControl 管，见上面），
    // 轮到自己播了才允许继续往里填 —— 这里只负责「轮到了」就把额度放开
    LaunchedEffect(play) {
        if (play) runCatching { player.prepare() }
    }

    // 从收藏/历史/点赞点进来的条目：播放地址是随后补的，补上之后要重新装一次源，
    // 否则会停在「空源报错」那一帧，等 5 秒看门狗才动
    LaunchedEffect(post.play) {
        // ★ 25.07：以前只要是这一格有地址就装源，哪怕它既不是当前条也不是预载的邻居。
        // 25.06 日志里 post=297763 在 5 秒里被 OPEN 了七八次、每次都从 0 重下，
        // 就是「补货把列表换了一遍 → 这一格重建 → 又白下一条」。
        // 没轮到、也不预载的格子先不装，等真的轮到它（play / preload 变 true）再装
        if (post.play.isNotBlank() && player.mediaItemCount == 0 && (play || preload)) {
            playErr = null
            openCurrent()
            if (playNow.value && !paused && !DyHold.holding) runCatching { player.play() }
        }
    }

    val dyHold = DyHold.holding
    LaunchedEffect(play, dyHold, paused, preload) {
        if (play && !dyHold && !paused) {
            // ★ 25.12：这一格以前写成「只要 playErr 非空、或状态是 IDLE 就把线路清零重装」。
            // 25.11 日志里 081139 明明已经出过画面（framed），轮到它时状态是 IDLE，
            // 于是被当成「没救」整条 setMediaSource 重来：Surface 一解绑，画面就黑，
            // 一直黑到重新缓冲出帧为止（那一条硬等 13 秒，就是这里来的）。
            // 现在分三种：
            //   · 有源、出过画面、只是停了 → 就地续上，什么都不重装
            //   · 有源但没出过画面（预加载撞墙） → prepare 继续缓冲，也不重装
            //   · 根本没装过源 → 才装
            if (player.mediaItemCount > 0) {
                if (player.playbackState == Player.STATE_IDLE) {
                    runCatching { player.prepare() }
                }
                if (!framed && playErr != null) {
                    // 预加载时那条线路确实撞死了：从第一条线路重来（此时画面还没露过，重装没损失）
                    playErr = null
                    // ★ 25.23：这条视频以前放出来过，就直接站回上次成功的那条；
                    // 没记录才从头试（往回滑卡住的根儿就是这个「从头试」）
                    val g = DouyinPlayHint.goodLine(post.id)
                    urlIdx = g?.get(1) ?: 0
                    profileIdx = (g?.get(0) ?: 0).coerceIn(0, profiles.size - 1)
                    openCurrent()
                }
            } else {
                playErr = null
                val g = DouyinPlayHint.goodLine(post.id)
                urlIdx = g?.get(1) ?: 0
                profileIdx = (g?.get(0) ?: 0).coerceIn(0, profiles.size - 1)
                openCurrent()
            }
            com.lihuan.bili.data.DebugLog.log(
                "PLAY",
                "轮到这条  post=${post.id.takeLast(6)} 已有源=${player.mediaItemCount > 0} " +
                    "p=$profileIdx u=$urlIdx",
            )
            // 先给声音再交给播放器：非当前条一律音量 0，防「下一条也在出声」
            runCatching { player.volume = 1f }
            runCatching { player.playWhenReady = true }
            ensureSource()
            runCatching { player.play() }
        } else {
            // 关键：这一格不是当前条（预加载的邻居），除了暂停还要把 playWhenReady 关掉、
            // 音量清零 —— 换线路/换清晰度那条路径里有 playWhenReady = true，
            // 一旦它落到预加载的邻居身上，就是「看这条时下一条也在出声」
            runCatching { player.volume = 0f }
            runCatching { player.pause() }
            runCatching { player.playWhenReady = false }
        }
    }

    // 卡缓冲看门狗：5 秒还没出第一帧、缓冲也不涨，就当这条卡死了，自动换下一组请求头 / 下一条线路。
    // 「黑屏很久才出视频」就是这里以前按 8 秒等、三套请求头等三遍等出来的
    // ★ 25.07：再加一条「零字节快切」——25.06 日志里 349632、602931 这几条都是
    // buffered=0ms 干等 5 秒，再按请求头换一遍又等 5 秒，最后 9~11 秒才出画。
    // 一个字节都没回来的，换请求头没用（那是线路不通，不是 403），
    // 1.5 秒还没动静就直接跳到下一条线路，8 条线路都在 6 秒内试完
    // ★ 25.49.30：看门狗要读「这一格现在有几条线、跨不跨 host」，用 State 兜住最新那份
    val urlsNow = androidx.compose.runtime.rememberUpdatedState(urls)
    LaunchedEffect(player) {
        var stuck = 0L
        var zero = 0L
        // ★ 25.22：这条格子已经因为「零字节」换过几次线路 —— 第一次宽容 2.2 秒，之后收紧
        var zeroTries = 0
        var lastBuffered = -1L
        // ★ 25.13：出过画面之后断粮，就地重发了几次（见下面 framed 那一支）
        var reSeek = 0
        // ★ 25.09：轮询从 1 秒收到 300ms。25.08 判 1500ms 但一秒才看一次，实际要
        // 2 秒才动手；日志里 179931 / 233570 各白等 2 秒 × 2 次 = 4 秒
        while (true) {
            kotlinx.coroutines.delay(300)
            if (!playNow.value) {
                stuck = 0
                zero = 0
                lastBuffered = -1L
                continue
            }
            val state = runCatching { player.playbackState }.getOrDefault(Player.STATE_IDLE)
            val buffered = runCatching { player.bufferedPosition }.getOrDefault(0L)
            val ok = framed && state == Player.STATE_READY
            if (ok || (buffered > 0 && buffered > lastBuffered)) {
                stuck = 0
                zero = 0
                zeroTries = 0
                lastBuffered = buffered
                continue
            }
            // 一个字节都没回来：不是鉴权问题（换请求头没用 —— 25.08 的日志里
            // 179931、233570 换到 p=1 照样零字节，换下一条线路立刻出画），
            // ★ 25.22：但 900ms 太急了。25.21 日志里几乎**每一次**正常起播都先报一次
            // `[WAIT] 零字节 0.9s` 再 `[FALLBACK]`，而 470ms 后画面其实自己出来了
            // （22:56:14.775 零字节 → 15.203 出首帧 1335ms；22:56:04.899 → 04.944 出帧 957ms）——
            // 也就是说这一跳经常是「抢跑」：把一条正在正常握手的线路扔掉、换线路重新开始，
            // 白白多等一截。现在第一次给 2.2 秒，真跳过一回之后才回到 1.2 秒，
            // 死线路照样能甩掉，正常线路不再被误杀
            if (!framed && buffered <= 0) {
                zero += 300
                if (zero % 600 == 0L) {
                    com.lihuan.bili.data.DebugLog.log(
                        "WAIT",
                        "零字节 ${zero / 1000f}s  ${stateName(state)}  p=$profileIdx u=$urlIdx",
                    )
                }
                // ★ 25.49.30：25.49.29 日志里死线一律是「等到 2.4 秒才换，换过去 0.6 秒就出画」。
                // ★ 25.49.36：只要手里**还有第二条线**就给 1.3 秒，不再要求跨 host。
                // 25.49.35 的日志：`[WAIT] 零字节 0.6→1.2→1.8→2.4s` 之后换 u=1，
                // 413ms 就出画（urlCount=2、两条同 host）—— 那 2 秒纯白等。
                // 已经换过线还是零字节，900ms 就走；一条备线都没有才保留 2.2 秒
                val spare = urlsNow.value.size > 1
                val patience = when {
                    zeroTries >= 1 -> 900L
                    spare -> 1300L
                    else -> 2200L
                }
                if (zero >= patience) {
                    zero = 0
                    zeroTries += 1
                    stuck = 0
                    nextFallback("零字节，直接换线路", zeroBytes = true)
                }
                continue
            }
            zero = 0
            if (state == Player.STATE_BUFFERING || (!framed && state == Player.STATE_READY)) {
                stuck += 300
                if (stuck % 1500 == 0L) {
                    com.lihuan.bili.data.DebugLog.log(
                        "WAIT",
                        "还在等  ${stuck / 1000}s  ${stateName(state)}  buffered=${buffered}ms  " +
                            "p=$profileIdx u=$urlIdx framed=$framed",
                    )
                }
                if (framed) {
                    // ★ 25.13：已经出过画面的断粮，**别换线路**。换线路是 setMediaSource，
                    // 缓冲全扔、Surface 解绑，画面黑一下再从头缓冲 —— 「看着看着卡住不动」
                    // 有一半就是这么来的。先就地重发一次请求（seek 到自己当前位置会让
                    // ExoPlayer 对同一个 URI 重新开一次 load），两次都不行才换线路，
                    // 而换线路也会 seek 回原位置（见 nextFallback），不会跳回片头
                    if (stuck >= 6000L) {
                        stuck = 0
                        reSeek += 1
                        val pos = runCatching { player.currentPosition }.getOrDefault(0L)
                        com.lihuan.bili.data.DebugLog.log(
                            "STUTTER",
                            "断粮第 ${reSeek} 次就地重发 pos=${pos}ms buffered=${buffered}ms " +
                                "p=$profileIdx u=$urlIdx",
                        )
                        if (reSeek <= 2) {
                            runCatching { player.seekTo(pos) }
                        } else {
                            reSeek = 0
                            nextFallback("断粮太久，换线路接着放")
                        }
                    }
                } else if (stuck >= 900L) {
                    // ★ 25.49.14：25.49.13 日志里 651045 / 136906 两次「卡住」都是同一个形状 ——
                    // `[WAIT] 还在等 1s READY buffered=30001ms framed=false`：数据早下满了
                    // （30 秒），解码器就是不出帧，然后干等到 2 秒才 `[FALLBACK] 换线路`，
                    // 可 urlCount=1 没线路可换，最后 2.6 秒强制放行，一共 6 秒看不到画面。
                    // 这种「有缓冲没画面」十有八九是首帧没喂进去，seek 回 0 会让解码器
                    // 重新拿一次关键帧，通常 200ms 内就出画；两次还不行再走换线路
                    stuck = 0
                    reSeek += 1
                    if (reSeek <= 2) {
                        com.lihuan.bili.data.DebugLog.log(
                            "STALL",
                            "有缓冲没画面，nud 第 ${reSeek} 次 buffered=${buffered}ms " +
                                "p=$profileIdx u=$urlIdx",
                        )
                        runCatching { player.seekTo(0) }
                        runCatching { player.playWhenReady = true }
                    } else {
                        reSeek = 0
                        nextFallback("这条一直转圈，先跳过")
                    }
                }
            } else {
                stuck = 0
                if (framed) reSeek = 0
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(post.id) {
                // 单击暂停 / 继续；长按 2 倍速，松手回到 1 倍（和抖音一样）。
                // 「不感兴趣」不再靠长按计时触发，挪到右侧那颗「更多」上
                detectTapGestures(
                    onPress = {
                        tryAwaitRelease()
                        speeding = false
                    },
                    onLongPress = {
                        if (playNow.value) speeding = true
                    },
                    onTap = {
                        // 真人碰过屏幕了：冷启动闸放开，后面滑到哪条就正常播
                        DyAutoGate.armed = true
                        if (moreOpen) {
                            moreOpen = false
                        } else if (fullscreen) {
                            // ★ 24.72：两段式 —— 第一下只把「状态栏 + 进度条」叫出来，**不暂停**；
                            // 控制条已经在的时候再点一下才是暂停 / 继续。
                            // 以前第一下就顺手暂停了，用户划到一半点一下屏幕画面就停住
                            if (!fsCtl) {
                                fsCtl = true
                            } else {
                                paused = !paused
                            }
                        } else if (playNow.value) {
                            paused = !paused
                        }
                    },
                )
            },
    ) {
        // 全屏加一层自己的返回处理：横屏状态下按返回先退出全屏，而不是退整个抖音
        if (fullscreen) {
            BackHandler {
                com.lihuan.bili.data.DebugLog.log("FS", "按返回退全屏 p=${post.id.takeLast(6)}")
                fullscreen = false
            }
        }
        // 出帧之前就留黑底，别再垫封面：竖版封面按满屏裁一刀，那一帧看着就像
        // 视频被拉长（就是上下滑中间那一下）。真打不开才把封面挂出来提示
        if (playErr != null) {
            FeedImage(
                post.cover,
                Modifier.fillMaxSize(),
                shape = RoundedCornerShape(0.dp),
                showShimmer = false,
            )
            // 光盖一张封面等于黑屏：退出登录、cookie 清空之后视频地址全变成 403，
            // 满屏黑什么都不写，用户只会觉得「抖音坏了」。这里把原因和重试摆出来
            Column(
                Modifier.align(Alignment.Center).padding(horizontal = 44.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                BasicText(
                    playErr ?: "",
                    style = AppText.normal(12f).copy(color = Color(0xEEFFFFFF)),
                )
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0x66000000))
                        .clickable {
                            // 手动重试：从第一条线路重新来一遍，不重建播放器
                            playErr = null
                            urlIdx = 0
                            runCatching {
                                player.setMediaItem(MediaItem.fromUri(urls.firstOrNull() ?: post.play))
                                player.prepare()
                                player.playWhenReady = play && !paused
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 7.dp),
                ) {
                    BasicText("重试", style = AppText.normal(12f).copy(color = Color.White))
                }
            }
        }
        // ★ 25.07：零字节的时候画面是藏着的（纯黑），用户看到的就是「卡住 → 黑屏 → 播不了」。
        // 现在零字节会在 1.5 秒后自动换线路，这中间摆一句「缓冲中…」，让人知道它在动，
        // 而不是以为播放器挂了。不带点击，不吃手势
        if (play && !framed && playErr == null) {
            var hintOn by remember(post.id) { androidx.compose.runtime.mutableStateOf(false) }
            androidx.compose.runtime.LaunchedEffect(play, framed) {
                if (play && !framed) {
                    kotlinx.coroutines.delay(700)
                    if (!framed) hintOn = true
                } else {
                    hintOn = false
                }
            }
            if (hintOn && !framed) {
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .clip(RoundedCornerShape(50))
                        .background(Color(0x59000000))
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    BasicText("缓冲中…", style = AppText.normal(12f).copy(color = Color(0xCCFFFFFF)))
                }
            }
        }
        // 视频画面：View 自己量成视频比例的大小，居中摆、超出的部分裁掉。
        // TextureView 内部不会再缩放，所以任何一帧（包括刚绑上 Surface 的第一帧）
        // 都是正确比例，不会闪一下被拉长
        BoxWithConstraints(
            Modifier.fillMaxSize().clipToBounds(),
            // 评论打开时（视频缩到上半屏）把画面贴到底 —— 横片 contain 的话上下都是黑边，
            // 居中的话下黑边就压在评论区上面，看着「评论和视频中间有一块黑」；
            // 贴底之后黑边全归到上半部，画面下沿紧贴评论面板上沿
            contentAlignment = if (compact) Alignment.BottomCenter else Alignment.Center,
        ) {
            val cw = maxWidth.value
            val ch = maxHeight.value
            // ★ 24.74：视频尺寸还没回来之前，先按 3:4（抖音最常见的竖片比例）摆。
            // 以前这里是「先用整屏装着」—— 第一帧一路按屏幕尺寸渲染，看着就是被拉长，
            // 等 onVideoSizeChanged 回来才跳回正常比例。这就是「第一帧拉伸」的直接原因。
            // 换清晰度时旧尺寸会被清掉，这时候沿用刚才那个比例（别又退回默认值抖一下）
            val aspectRaw = if (vidH > 0) vidW * vidPar / vidH else 0f
            var lastAspect by remember(post.id) { mutableFloatStateOf(0f) }
            androidx.compose.runtime.SideEffect {
                if (aspectRaw > 0f) lastAspect = aspectRaw
            }
            // ★ 24.76：接口给的片子原始宽高。播放器报尺寸之前就能知道比例，
            // 封面按它垫上去和第一帧完全重合 —— 既不拉伸，也不用干等一片黑
            val postAspect = if (post.width > 0 && post.height > 0)
                post.width.toFloat() / post.height else 0f
            val aspectGuess = when {
                aspectRaw > 0f -> aspectRaw
                lastAspect > 0f -> lastAspect
                postAspect > 0f -> postAspect
                else -> 0.75f
            }
            // ★ 24.86：抖音偶尔会给出一个离谱的比例（竖拍片被报成 1920x1080 这种转过 90° 的，
            // 或者干脆 0.3），按它摆框就会把封面放大三四倍塞进屏幕 —— 用户看到的就是
            // 「第一帧一个巨大的脸」。正常片子不会超出 9:21 ~ 21:9，超了就当它不知道，退回 3:4
            val aspect = if (aspectGuess in 0.42f..2.34f) aspectGuess else 0.75f
            // ★ 24.75：视频尺寸还没回来之前，画面**一律不露**。
            // 24.74 是把封面按 3:4 垫上，但真片可能是 16:9 横片 —— 垫的那一下照样
            // 和最终画面差一大截，用户看到的还是「第一帧先放大一下再缩回去」。
            // 现在改成「不知道比例就先黑着」，等 onVideoSizeChanged 回来一次性摆对位置。
            // 留一个 1.5s 的兜底：极少数流永远不报尺寸，那就照旧直接放出来，别整屏黑
            var szGiveUp by remember(post.id) { mutableStateOf(false) }
            androidx.compose.runtime.LaunchedEffect(post.id, framed) {
                if (framed && vidH <= 0) {
                    // ★ 25.49.21：兜底时间从 1.5s 抬到 3s。这个兜底一旦触发，
                    // 框就只能按接口给的宽高摆，而接口那对宽高对竖拍片经常是转过 90° 的，
                    // 摆出来就是「完全变形」的那一条。现在下面有个 4.5 秒的轮询会去补尺寸，
                    // 多等一会儿，宁可多看一眼封面也别给出一条拉长的画面
                    kotlinx.coroutines.delay(3000)
                    if (vidH <= 0) szGiveUp = true
                }
            }
            // ★ 25.49.21：等尺寸这件事再加一道保险。onVideoSizeChanged 漏回调的时候，
            // 每 150ms 直接问播放器要一次 videoSize（Player.getVideoSize 随时可取），
            // 拿到就补上 —— 比让用户看一条被拉长的画面强
            androidx.compose.runtime.LaunchedEffect(post.id, framed) {
                var tries = 0
                while (vidH <= 0 && tries < 30) {
                    kotlinx.coroutines.delay(150)
                    tries += 1
                    val s = runCatching { player.videoSize }.getOrNull() ?: continue
                    if (s.height > 0) {
                        vidPar = if (s.pixelWidthHeightRatio > 0f) {
                            s.pixelWidthHeightRatio.coerceIn(0.5f, 2f)
                        } else 1f
                        if (s.unappliedRotationDegrees == 90 || s.unappliedRotationDegrees == 270) {
                            vidW = s.height
                            vidH = s.width
                        } else {
                            vidW = s.width
                            vidH = s.height
                        }
                    }
                }
            }
            val sized = vidH > 0 || lastAspect > 0f || postAspect > 0f || szGiveUp
            // ★ 24.79：真正的画面只有在「解码器报过真实尺寸」之后才让露出来。
            // 24.76 那版只靠 postAspect（接口给的 width/height）就算「尺寸已知」，
            // 但抖音给的这对宽高对竖拍片经常是转过 90° 的（1920x1080），
            // 于是框被摆成 16:9、第一帧按 16:9 拉出来 —— 就是用户反复说的
            // 「进去第一帧是拉长的，然后马上开始播放、又跳回正常」。
            // 现在画面这一步只认 onVideoSizeChanged 报出来的（media3 已经按 rotation 转正），
            // 没报到就继续用封面顶着 —— 宁可多看一眼封面，也不给一帧错的。
            val realSize = vidH > 0 || lastAspect > 0f || szGiveUp
            val vw: androidx.compose.ui.unit.Dp
            val vh: androidx.compose.ui.unit.Dp
            if (cw <= 0f || ch <= 0f) {
                vw = maxWidth
                vh = maxHeight
            } else {
                // 照抖音的做法来：整幅画面完整显示，绝不拉伸。
                // 但「完整显示」不等于「一定留黑边」：官方 App 遇到比例接近屏幕的片子
                // （9:16 的竖片放到 9:19.8 的屏上）是铺满整个屏幕、把多出来的一点点裁掉 ——
                // 用户对比截图看到的那块顶到天灵盖的黑边就是这里来的。
                // ★ 24.87：这里以前有一档「比例接近屏幕就铺满（等比放大 + 裁掉溢出）」，
                // 但 TextureView 根本不会裁 —— 框一旦比屏幕宽/高，画面就被整体放大，
                // 右边那排数字按钮和底部文案一起被顶出屏幕。用户看到的「第一帧把视频放大了」
                // 就是这一档 + 封面 Crop 叠出来的。现在一律「完整显示」，框绝不超过容器。
                val boxAspect = cw / ch
                // ★ 25.12：竖片改成抖音的做法 —— 铺满 + 裁掉溢出。
                // 以前一律「完整显示」，9:16 的竖片放进 9:19.8 的屏，上下就各留一条黑边，
                // 用户截图里画面上方那块黑就是它（官方 App 同一台机器上是铺满的，没有黑边）。
                // 只对竖片（宽高比 ≤ 0.86，约 5:6 以内）铺满；方片/横片照旧完整显示，
                // 硬铺会把画面裁掉一大半，反而更不对。
                // 溢出部分由外层 clipToBounds 裁掉，浮在画面上的按钮/文案是另外一层，不受影响
                // ★ 25.49.39：铺满档只在「真正接近 9:16」时才用（≤0.60）。
                // 上一版门槛是 0.86（≈5:6），于是 3:4 / 4:5 的影视解说片也被铺满：
                // 一条 0.75 的片放到 0.45 的屏上，左右各裁掉近两成 —— 画面里烧进去的字幕
                // 两边直接被切掉，用户看到的就是「比例不对」。9:16 及更竖的照旧铺满（跟官方一致）
                val fill = !compact && !fullscreen && aspect <= 0.60f
                if (fill) {
                    if (aspect >= boxAspect) {
                        vh = maxHeight
                        vw = (ch * aspect).dp
                    } else {
                        vw = maxWidth
                        vh = (cw / aspect).dp
                    }
                } else if (aspect >= boxAspect) {
                    vw = maxWidth
                    vh = (cw / aspect).dp
                } else {
                    vh = maxHeight
                    vw = (ch * aspect).dp
                }
            }
            // ★ 24.74：第一帧还没渲出来之前，在这个**同一个框**里垫这一条的封面。
            // 大小和裁切跟视频完全一致，所以换进去的时候几乎看不出来 ——
            // 以前是整屏铺一张封面（放大了 1.3 倍左右再一路缩回正常比例），
            // 用户看到的就是「第一帧被拉伸」
            // ★ 25.49.7：封面一直顶到「画面真的能露出来」为止 —— 判据跟下面那层
            // AndroidView 的 alpha 完全一致（!framed || !realSize）。
            // 25.49.6 只看 !framed：解码器报了首帧、但尺寸还没回来的那一小段里，
            // 封面已经撤掉、画面还藏着，于是中间黑一下/闪一帧 —— 用户说的
            // 「有时候会出现一帧视频封面，感觉不流畅」就是这个缝
            // ★ 25.49.16：封面改成「等急了才拉」。
            // 25.49.13 的账里，图片这条通道（Coil 自己那只 OkHttp）从来没人量过；
            // 而每个格子一建出来就去拉一张抖音原尺寸封面（几百 KB 到 1MB+），
            // 一次滑 3 个格子就是三四张。日志里首帧其实只要 169~232ms，
            // 封面根本没机会露脸 —— 白下的。现在先等 600ms，真出不来画面才去拉封面
            var coverDue by remember(post.id) { mutableStateOf(false) }
            androidx.compose.runtime.LaunchedEffect(post.id, framed) {
                if (framed) {
                    coverDue = false
                    return@LaunchedEffect
                }
                kotlinx.coroutines.delay(600)
                if (!framed) coverDue = true
            }
            if ((!framed || !realSize) && coverDue) {
                val cv = post.cover
                if (cv.isNotBlank()) {
                    // ★ 24.87：封面只「等比完整显示」，绝不再裁。
                    // 前几版用 Crop，一旦封面图的比例和视频框对不上（抖音有的封面是横的），
                    // 裁完就是放大两三倍的一张大脸 —— 用户反复说的「第一帧把视频放大了」就是它。
                    // 现在宁可上下留点黑，也保证第一眼看到的是完整的封面，不误导人
                    FeedImage(
                        cv,
                        Modifier.fillMaxSize(),
                        shape = RoundedCornerShape(0.dp),
                        contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                        showShimmer = false,
                        placeholder = Color.Black,
                    )
                }
            }
            AndroidView(
                factory = { tex },
                // 换清晰度那一下：新源的第一帧还没到、旧尺寸已经被清掉，
                // 这时候把画面藏起来（黑底），不然会用旧的比例去拉新的一帧，看着就是「扭曲一下」
                // ★ 24.74：第一帧没出来之前也一律藏起来 —— 宁可让底下的封面多顶一会儿，
                // 也不让任何一帧带着还没算准的比例露出来
                // ★ 24.79：改成只认 realSize（解码器报的真实宽高），别再用接口给的宽高凑数
                modifier = Modifier.requiredSize(vw, vh)
                    .alpha(if (qSwitch || !framed || !realSize) 0f else 1f),
            )
            // ★ 25.49.39：把真实宽高交给 TextureView 自己兜底（等比放进视图），
            // 框算错的时候最多留黑边，绝不会把画面拉长
            androidx.compose.runtime.LaunchedEffect(vidW, vidH) {
                if (vidW > 0 && vidH > 0) tex.bindVideoSize(vidW, vidH)
            }

            // ★ 24.77：弹幕层（跟着视频框走，不会盖到评论面板/全屏浮层上）。
            // ★ 24.83：画面上下有黑边（竖片放在这么长的屏上、或者 16:9 的横片）时，
            // 弹幕放进**上面那条黑边**里飘 —— 用户的原话是「弹幕别挡住视频」。
            // ★ 24.84：上一版把整条黑边都占满了，黑边高的时候第一道直接顶到状态栏/摄像头去了。
            // 现在只贴着**视频上沿**往上摆最多 4 道（约 104dp），并且离屏幕顶至少 46dp，
            // 既不挡画面，也不压状态栏那一行。
            val dmBand = ((ch - vh.value) / 2f).coerceAtLeast(0f)
            val dmInBand = dmBand >= 96f
            if (framed && dmOn && !compact && !fullscreen && dmRows.isNotEmpty()) {
                if (dmInBand) {
                    // 让开状态栏（46dp）之后，能摆几道摆几道，但最多 4 道
                    val laneN = ((dmBand - 46f) / 26f).toInt().coerceIn(1, 4)
                    val layerH = laneN * 26f
                    DyDanmakuLayer(
                        rows = dmRows,
                        posMs = { runCatching { player.currentPosition }.getOrDefault(0L) },
                        lanes = laneN,
                        topPad = 0.dp,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .height(layerH.dp)
                            // 往上贴住视频上沿：黑边高多少，就往下挪多少减掉自己的高度
                            .offset(y = (dmBand - layerH).dp),
                    )
                } else {
                    DyDanmakuLayer(
                        rows = dmRows,
                        posMs = { runCatching { player.currentPosition }.getOrDefault(0L) },
                        // ★ 25.12：铺满模式下 vw/vh 可能比屏幕大，弹幕层不能再跟着放大，
                        // 否则航道起点跑到屏幕外，字直接从半空冒出来
                        modifier = Modifier.requiredSize(
                            vw.coerceAtMost(maxWidth),
                            vh.coerceAtMost(maxHeight),
                        ),
                    )
                }
            }

            // 宽片（电影比例那种）上下会留出两条黑边：在下边那条黑边正中放「全屏播放」，
            // 点了横过来铺满屏幕。只有横片才给（aspect ≥ 1.15），竖片就算上下留了点边也不给 ——
            // 竖片横过来只会更小
            val band = ((ch - vh.value) / 2f).coerceAtLeast(0f)
            if (aspect >= 1.15f && band >= 34f && framed && !compact && !fullscreen && playErr == null) {
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .offset(y = (vh.value / 2f + 22f).dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color(0x59000000))
                        .clickable {
                            // 先把眼前这一帧抓下来，全屏用它垫底
                            fsSnap = runCatching { tex.bitmap }.getOrNull()
                            fsForce = true
                            fullscreen = true
                        }
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    BasicText(
                        "全屏播放",
                        style = AppText.normal(11.5f).copy(color = Color(0xEEFFFFFF)),
                    )
                }
            }
        }

        // 2 倍速提示：放在屏幕上方、状态栏/摄像头下面那一段，
        // 固定 64dp 起（不靠 insets —— 全屏时 insets 被上层吃掉，量出来是 0，就压到挖孔上了）
        if (speeding) {
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 64.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color(0x66000000))
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            ) {
                BasicText(
                    "2 倍速播放中",
                    style = AppText.normal(11.5f).copy(color = Color.White),
                )
            }
        }

        // 第一帧没到之前，所有浮在画面上的东西都不画：整页要么全在、要么全不在。
        // 评论面板打开时也一样不画：右侧头像/点赞/评论/分享、底部作者文案全部收起来，
        // 只留视频和评论（官方就是这么做的，图三）
        // 全屏时把整套浮层（头像、点赞、文案、进度条）全收起来，只留画面：
        // 以前全屏是另开一个窗口，竖屏这层还照样画着，两条片子叠在一起
        // ★ 25.18：退出全屏时整套浮层（右侧图标 + 下方文案/进度条）别「啪」一下整块压上来。
        // 用户说的「全屏转竖屏要闪一下」，就是画面刚从横屏铺满缩回竖屏这一下，一层不透明内容
        // 同时出现在新位置上。给它 200ms 渐显，看着是淡回来，不是闪一下。
        // 顺带把「滑到新一条、首帧刚到」的那一下也柔和掉了（以前也是硬跳）
        val ovAlpha = remember { androidx.compose.animation.core.Animatable(0f) }
        LaunchedEffect(framed, compact, fullscreen) {
            if (framed && !compact && !fullscreen) {
                ovAlpha.animateTo(1f, androidx.compose.animation.core.tween(200))
            } else {
                ovAlpha.snapTo(0f)
            }
        }
        if (framed && !compact && !fullscreen) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = ovAlpha.value }) {
        // 没登录就常驻一枚「登录」小钮在左上角：以前登录入口只挂在空态卡片里，
        // 匿名还能刷出视频，于是那块卡片永远不出现 —— 退出登录后就再也找不到登录按钮了。
        // 已登录时什么都不画（退出登录在 我的 → 设置 里，不占视频画面）
        if (!loggedIn) {
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 12.dp, top = 64.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color(0x66000000))
                    .clickable { onLogin() }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                BasicText("登录", style = AppText.normal(11.5f).copy(color = Color(0xEEFFFFFF)))
            }
        }

        // 底部压暗，白字才压得住画面
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(240.dp)
                .background(
                    Brush.verticalGradient(listOf(Color.Transparent, Color(0xA6000000))),
                ),
        )

        Column(
            Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 10.dp, bottom = 150.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            Box(contentAlignment = Alignment.BottomCenter) {
                if (post.authorAvatar.isNotBlank()) {
                    FeedImage(
                        post.authorAvatar,
                        // 跟下面那排 33dp 的图标对齐：以前 60dp，一整列就它最扎眼
                        Modifier
                            .size(46.dp)
                            .clickable { onOpenUser() },
                        shape = CircleShape,
                    )
                } else {
                    Box(
                        Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(Color(0x33FFFFFF))
                            .clickable { onOpenUser() },
                    )
                }
                if (showFollow) {
                    Box(
                        Modifier
                            .padding(top = 27.dp)
                            .size(21.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFFF2C55))
                            .clickable(onClick = onFollow),
                        contentAlignment = Alignment.Center,
                    ) {
                        com.lihuan.bili.ui.components.AppIcon(
                            androidx.compose.material.icons.Icons.Rounded.Add,
                            tint = Color.White,
                            size = 14.dp,
                        )
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
            // 点赞：没赞是白色空心心，赞过是红色实心心 + 红底 + 红色数字（官方那套反差）
            Action(
                if (liked) androidx.compose.material.icons.Icons.Rounded.Favorite
                else androidx.compose.material.icons.Icons.Rounded.FavoriteBorder,
                post.likes,
                tint = if (liked) Color(0xFFFF2C55) else Color(0xFFFFFFFF),
                onClick = onToggleLike,
                active = liked,
            )
            Action(
                androidx.compose.material.icons.Icons.Rounded.ChatBubbleOutline,
                post.comments,
                onClick = onComment,
            )
            // 收藏：没收藏白空心星，收藏过实心黄星 + 黄底，数字直接换「已收藏」
            Action(
                if (collected) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                if (collected) "已收藏" else post.collects.ifBlank { "收藏" },
                tint = if (collected) Color(0xFFFFC94D) else Color(0xFFFFFFFF),
                onClick = onToggleCollect,
                active = collected,
            )
            Action(
                Icons.Rounded.Share,
                "分享",
                onClick = onShare,
            )
            // 分享下面那颗「我的」：进抖音的收藏 / 历史 / 点赞
            Action(
                Icons.Rounded.Person,
                "我的",
                onClick = onOpenMine,
            )
            // ★ 24.81：右侧栏不再挂「弹」+「弹幕开」那两行字，开关挪进「更多」面板
            // 更多：给「不感兴趣」一个看得见、点得中的入口（长按留给 2 倍速）
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clickable { moreOpen = true }
                    .padding(vertical = 5.dp),
            ) {
                BasicText(
                    "···",
                    style = AppText.normal(18f).copy(
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                    ),
                )
                Spacer(Modifier.height(3.dp))
                BasicText("更多", style = AppText.normal(13f).copy(color = Color(0xF5FFFFFF)))
            }
        }

        // ★ 24.69：当前时间 / 总长挪到下面那行作者信息里。
        // 以前画在进度条右下角，被底部手势条和鸭子压住一半（用户截图圈出来的就是它）
        var infoPos by remember(post.id) { mutableLongStateOf(0L) }
        var infoDur by remember(post.id) { mutableLongStateOf(0L) }
        LaunchedEffect(player, play, paused) {
            while (true) {
                kotlinx.coroutines.delay(500)
                runCatching {
                    infoPos = player.currentPosition.coerceAtLeast(0L)
                    val d = player.duration
                    if (d in 1L..86_400_000L) infoDur = d
                }
            }
        }

        Column(
            Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(start = 14.dp, end = 92.dp, bottom = 26.dp),
        ) {
            BasicText(
                "@" + post.author.ifBlank { "抖音用户" },
                style = AppText.normal(14f).copy(color = Color.White),
            )
            Spacer(Modifier.height(6.dp))
            // ★ 24.82：文案里的 #话题 单独上色、能点（点进去直接用这个话题搜抖音）
            val titleAnn = remember(post.title, onTag) {
                dyTitleWithTags(post.title, Color(0xFF7FC4FF), onTag)
            }
            BasicText(
                titleAnn,
                style = AppText.normal(12.5f).copy(color = Color(0xEEFFFFFF)),
                maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            )
            // 时间 / 总长 + 发布时间，一行搞定（B 站竖屏那种信息行）
            // ★ 24.81：这一行以前直接读 infoPos（每 500ms 变一次）→ 整个播放格跟着重组，
            // 连视频容器和右侧一排按钮都要重算一遍。挪进小 composable，只有这一行重画。
            val whenTxt = postDay(post.createTime)
            DyInfoLine({ infoPos }, { infoDur }, whenTxt)
            // ★ 24.72：AI 内容声明，照抖音官方那条摆：文案下面单独一行
            // 「作者声明：内容由 AI 生成」，前面挂一枚 AI 小标（跟图三一致）
            if (dyAiFlag(post)) {
                Spacer(Modifier.height(7.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(3.dp))
                            .background(Color(0x3DFFFFFF))
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    ) {
                        BasicText(
                            "AI",
                            style = AppText.normal(8.5f).copy(color = Color(0xF0FFFFFF)),
                        )
                    }
                    BasicText(
                        "作者声明：内容由 AI 生成",
                        style = AppText.normal(11f).copy(color = Color(0xB8FFFFFF)),
                        modifier = Modifier.padding(start = 6.dp),
                    )
                    BasicText(
                        "›",
                        style = AppText.normal(12f).copy(color = Color(0x80FFFFFF)),
                        modifier = Modifier.padding(start = 3.dp),
                    )
                }
            }
        }


        if (paused) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                BasicText("▶", style = AppText.normal(44f).copy(color = Color(0x66FFFFFF)))
            }
        }

        // 进度条：贴在手势条上方（不再压在手势条上/被系统手势抢走触摸），
        // 按住左右拖就是快进快退
        DouyinProgressBar(
            player = player,
            active = play && !paused,
            showTime = false,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                // ★ 25.49.2：沉浸式下 navigationBarsPadding 会是 0，进度条贴着屏幕底边像「没浮起来」，
                // 给它一个固定底距，永远离底边一段距离
                .padding(bottom = 20.dp, start = 6.dp, end = 6.dp),
        )

        }
        }
    // 全屏：**不另开播放器**，就用屏幕上这一只、这一块画面，只把窗口转成横屏。
    // 之前全屏是 Dialog + 独立播放器，等于同一时刻两条片子都在出声，
    // 用户看到的就是「切全屏时下一条盖上来」、听到两条声音叠一起
    if (fullscreen) {
        if (paused) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                BasicText("▶", style = AppText.normal(44f).copy(color = Color(0x66FFFFFF)))
            }
        }
        // ★ 24.71：进度条跟系统栏共用一个开关（fsCtl）：一进全屏都不在，
        // 点一下屏幕两个一起出来，3 秒没动一起收 —— 以前它一直挂着，
        // 进全屏、换条各闪一次
        androidx.compose.animation.AnimatedVisibility(
            visible = fsCtl,
            enter = androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            DouyinProgressBar(
                player = player,
                active = play && !paused,
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(bottom = 6.dp),
            )
        }
        androidx.compose.animation.AnimatedVisibility(
            // 返回按钮不跟着控制条一起淡出：以前 3 秒后整块隐藏，用户去点右上角那一下
            // 落到的是「暂停/继续」，看着就是「返回按钮按了没反应、退不出全屏」
            visible = true,
            enter = androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.fadeOut(),
            modifier = Modifier.align(Alignment.TopEnd),
        ) {
            Box(
                Modifier
                    // 命中区域比图标大一圈，横屏时手指在角落也点得到
                    .padding(10.dp)
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(if (fsCtl) Color(0x4D000000) else Color(0x33000000))
                    .border(0.6.dp, Color(0x33FFFFFF), CircleShape)
                    .clickable {
                        com.lihuan.bili.data.DebugLog.log("FS", "点×退全屏 p=${post.id.takeLast(6)}")
                        fullscreen = false
                    },
                contentAlignment = Alignment.Center,
            ) {
                com.lihuan.bili.ui.components.AppIcon(
                    androidx.compose.material.icons.Icons.Rounded.Close,
                    tint = Color(0xF2FFFFFF),
                    size = 20.dp,
                )
            }
        }
        }

        // 点右侧「更多」后浮出来的操作条：上面一排倍速，下面一排动作，6 秒没动自己收
        if (moreOpen && !fullscreen) {
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 126.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // ★ 24.54：倍速 0.5 / 1 / 1.5 / 2 / 2.5 / 3
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xD91C1C1E))
                        .border(0.6.dp, Color(0x33FFFFFF), RoundedCornerShape(50))
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    listOf(0.5f, 1f, 1.5f, 2f, 2.5f, 3f).forEach { v ->
                        val on = kotlin.math.abs(speed - v) < 0.01f
                        BasicText(
                            if (v == 1f) "1X" else "${v}X",
                            style = AppText.normal(12.5f).copy(
                                color = if (on) Color(0xFFFFFFFF) else Color(0xCCFFFFFF),
                                fontWeight = if (on) FontWeight.Medium else FontWeight.Normal,
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (on) Color(0x33FFFFFF) else Color(0x00000000))
                                .clickable {
                                    // 只改全局那一个值，所有播放格跟着变
                                    DySpeed.set(v)
                                    moreOpen = true
                                }
                                .padding(horizontal = 9.dp, vertical = 7.dp),
                        )
                    }
                }
                // ★ 24.56：清晰度也搬进「更多」——接口给了多档才出现
                if (post.qualities.size > 1) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color(0xD91C1C1E))
                            .border(0.6.dp, Color(0x33FFFFFF), RoundedCornerShape(50))
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        post.qualities.forEachIndexed { i, q ->
                            val on = i == qPick
                            BasicText(
                                q.first,
                                style = AppText.normal(12.5f).copy(
                                    color = if (on) Color(0xFFFFC94D) else Color(0xCCFFFFFF),
                                    fontWeight = if (on) FontWeight.Medium else FontWeight.Normal,
                                ),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (on) Color(0x26FFC94D) else Color(0x00000000))
                                    .clickable {
                                        qPick = i
                                        // 按名字记住这一档，后面每条片子默认都用它
                                        DyQuality.remember(q.first)
                                        moreOpen = false
                                    }
                                    .padding(horizontal = 11.dp, vertical = 7.dp),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                // ★ 24.87：弹幕 + 下载 并成一行，省一行高度
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xD91C1C1E))
                        .border(0.6.dp, Color(0x33FFFFFF), RoundedCornerShape(50))
                        .padding(horizontal = 4.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // 弹幕开关：开着是红的，关着就是普通白字（不要「弹幕开/关」这些字）
                    BasicText(
                        "弹幕",
                        style = AppText.normal(13f).copy(
                            color = if (dmOn) Color(0xFFFF2C55) else Color(0xCCFFFFFF),
                            fontWeight = FontWeight.Medium,
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (dmOn) Color(0x2EFF2C55) else Color(0x00000000))
                            .clickable {
                                val v = !dmOn
                                dmOn = v
                                Settings.dyDanmaku = v
                                if (v && dmRows.isEmpty()) {
                                    com.lihuan.bili.data.DebugLog.log(
                                        "DM",
                                        "用户打开弹幕 p=${post.id.takeLast(6)}",
                                    )
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                    )
                    Box(Modifier.width(0.6.dp).height(15.dp).background(Color(0x33FFFFFF)))
                    // 下载：下载中报百分比，下完就写「已完成」
                    val dlRun = com.lihuan.bili.data.DyDownload.running(post.id)
                    val dlP = com.lihuan.bili.data.DyDownload.progress[post.id] ?: 0f
                    val dlDone = com.lihuan.bili.data.DyDownload.isDone(post.id)
                    val dlLabel = when {
                        dlRun -> "下载中 ${(dlP.coerceIn(0f, 1f) * 100f).toInt()}%"
                        dlDone -> "已完成"
                        else -> "下载"
                    }
                    BasicText(
                        dlLabel,
                        style = AppText.normal(13f).copy(
                            color = if (dlDone && !dlRun) Color(0xFF5FD68C) else Color(0xFFFFFFFF),
                            fontWeight = FontWeight.Medium,
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable {
                                moreOpen = false
                                dlOpen = true
                            }
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xD91C1C1E))
                        .border(0.6.dp, Color(0x33FFFFFF), RoundedCornerShape(50))
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        "不感兴趣",
                        style = AppText.normal(13f).copy(
                            color = Color(0xFFFF6B81),
                            fontWeight = FontWeight.Medium,
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable {
                                moreOpen = false
                                onNotInterested()
                            }
                            .padding(horizontal = 16.dp, vertical = 9.dp),
                    )
                    BasicText(
                        "取消",
                        style = AppText.normal(13f).copy(color = Color(0xCCFFFFFF)),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { moreOpen = false }
                            .padding(horizontal = 16.dp, vertical = 9.dp),
                    )
                }
            }
        }

        // ★ 24.86：下载面板（选文件夹 / 看进度 / 取消）
        if (dlOpen) {
            DyDownloadSheet(post) { dlOpen = false }
        }
    }
}


/**
 * ★ 24.82：文案里把 #话题 挑出来，单独上色 + 可点。
 * 抖音的文案就是一段纯文本，「#a2olite #NEON #翻跳」这种话题混在正文里，
 * 以前的 BasicText 点哪儿都没反应。现在用 AnnotatedString 的 LinkAnnotation 做：
 * 点击就带着这个词去抖音搜（和官方 App 里点话题进话题页是一个意思）。
 */
private fun dyTitleWithTags(
    raw: String,
    tagColor: Color,
    onTag: (String) -> Unit,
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
                    withLink(
                        LinkAnnotation.Clickable(
                            tag = "dy-tag:" + tag,
                            styles = TextLinkStyles(SpanStyle(color = tagColor)),
                            linkInteractionListener = { onTag(tag) },
                        ),
                    ) {
                        append(raw.substring(i, j))
                    }
                    i = j
                    continue
                }
            }
            append(c)
            i++
        }
    }
}

/**
 * ★ 24.81：播放位置那一行单独拆出来。
 * 位置每 500ms 变一次，写在播放格主体里就是「整页跟着重组」——视频容器、右侧按钮、
 * 弹幕层全被重算，滑起来发涩。这里用 state 的 lambda 形式读，重组范围只剩这一行字。
 */
@Composable
private fun DyInfoLine(posMs: () -> Long, durMs: () -> Long, whenTxt: String) {
    val d = durMs()
    val t = if (d > 0L) dyTime(posMs()) + " / " + dyTime(d) else ""
    val line = listOf(t, whenTxt).filter { it.isNotBlank() }.joinToString("  ")
    if (line.isBlank()) return
    Spacer(Modifier.height(6.dp))
    BasicText(line, style = AppText.normal(11f).copy(color = Color(0xA6FFFFFF)))
}

/**
 * 抖音播放倍速的**全局记忆**（用户要求：所有视频用同一个倍速，退出重进也保留）。
 * 用 Compose 状态存，哪一格在放都能立刻跟着变；同时落 Prefs，重启还是它。
 */
/**
 * ★ 25.06：进程内抖音播放器的累计下载量（只用来打日志对账）。
 * 每条收工时把这一格下的字节加进来，「本次累计」跟状态栏那个数一对，
 * 就知道十几兆到底是播放器下的、还是别的地方（隐藏页 / 接口）下的。
 */
internal object DyTraffic {
    private var total = 0L

    fun add(n: Long): Long {
        if (n > 0) total += n
        return total
    }

    fun reset() {
        total = 0L
    }
}

internal object DySpeed {
    private const val KEY = "dy_speed"
    private fun load(): Float {
        val v = runCatching { com.lihuan.bili.data.Prefs.str(KEY, "").toFloat() }.getOrDefault(0f)
        return if (v in 0.25f..4f) v else 1f
    }
    /** 当前倍速：**全局唯一**，所有抖音播放格共用 */
    var value: Float by androidx.compose.runtime.mutableFloatStateOf(load())
        private set

    fun get(): Float = value

    fun set(v: Float) {
        value = v
        runCatching { com.lihuan.bili.data.Prefs.put(KEY, v.toString()) }
    }
}

/**
 * 刷过的抖音（本机留最近 3000 条）：下次进来先把见过的滤掉，不然每次都是同一批。
 * 25 版修两个坑：
 *  1. 以前用 HashSet + takeLast(MAX) 截断，集合本身无序，截断等于随机丢，
 *     真正刚看过的很可能被扔了；现在用 LinkedHashSet 严格按「先来后到」淘汰最老的。
 *  2. 只认 aweme id，可同一条视频换 id 重发、或者接口换了个 id 推同一条，
 *     就照样漏过来；现在同时记「作者+标题」的指纹，id 变了也能认出来。
 */
internal object DySeen {
    private const val KEY = "dy_seen_ids"
    // ★ 25.49.9：3000 → 6000。用户的要求是「播过一次的这个 ID 以后就不能再出现」，
    // 3000 条大概只够刷一天，昨天看过的今天就漏回来了
    private const val MAX = 6000
    private var mem: MutableSet<String>? = null

    /**
     * ★ 25.49.25：**按抖音账号隔离**。
     *
     * 用户的原话：「把视频 ID 和我自己的账户 ID 绑定一下，如果我的 ID 已经记录过，
     * 就不会再出现这个视频了」。以前只有一份全局清单，换账号 / 清数据就全乱，
     * 而且清单是「拉回来就算看过」，池子里 60 条一进分区就被记满（日志里 `可选=0`），
     * 下一屏只能拿看过的垫 —— 这就是「每次点进去都是重复的」。
     * 现在：key 带上抖音号，且**只有真的摆到屏幕上**才记账（见 [markShown] 调用处）。
     */
    private var uid: String = ""
    private var key: String = KEY

    /** 进分区前调一次；账号变了就换一套清单，老的那份不动 */
    fun bind(u: String) {
        val n = u.trim()
        if (n == uid) return
        uid = n
        key = if (n.isEmpty()) KEY else "$KEY.$n"
        mem = null
        // 第一次带上账号：把以前那份没分账号的清单搬过来，别让用户刚升级就满屏重复
        if (n.isNotEmpty()) runCatching {
            if (com.lihuan.bili.data.Prefs.str(key, "").isBlank()) {
                val legacy = com.lihuan.bili.data.Prefs.str(KEY, "")
                if (legacy.isNotBlank()) {
                    com.lihuan.bili.data.Prefs.put(key, legacy)
                    com.lihuan.bili.data.Prefs.flush()
                }
            }
        }
    }

    fun currentKey(): String = key

    fun load(): MutableSet<String> {
        mem?.let { return it }
        val set = runCatching {
            val raw = com.lihuan.bili.data.Prefs.str(key, "")
            if (raw.isBlank()) LinkedHashSet() else
                raw.split(',').filter { it.isNotBlank() }.toCollection(LinkedHashSet())
        }.getOrDefault(LinkedHashSet())
        mem = set
        return set
    }

    /** 同一条视频的指纹：作者 + 标题，忽略 id（重发/换 id 也能认出来） */
    fun sigOf(author: String, title: String): String {
        val t = title.trim().replace(Regex("\\s+"), " ")
        if (t.isEmpty() && author.isBlank()) return ""
        val raw = author.trim() + "|" + t
        return "s:" + raw.hashCode().toUInt().toString(16) + ":" + t.take(12)
    }

    fun sigOf(p: com.lihuan.bili.data.DouyinApi.Post): String = sigOf(p.author, p.title)

    fun mark(ids: List<String>) {
        if (ids.isEmpty()) return
        val set = load()
        ids.forEach { if (it.isNotBlank()) set.add(it) }
        persist(set)
    }

    fun markSig(sigs: List<String>) {
        val list = sigs.filter { it.isNotBlank() }
        if (list.isEmpty()) return
        val set = load()
        list.forEach { set.add(it) }
        persist(set)
    }

    private fun persist(set: MutableSet<String>) {
        // 只留最近 MAX 条：这个集合是「刚刚刷过的一批」，不是永久黑名单
        while (set.size > MAX) {
            val oldest = set.firstOrNull() ?: break
            set.remove(oldest)
        }
        mem = set
        runCatching {
            com.lihuan.bili.data.Prefs.put(key, set.joinToString(","))
            com.lihuan.bili.data.Prefs.flush()
        }
    }
}



/** 当前这一屏正在播的那只短视频播放器：外层手势层（左右拖快进快退）要能拿到它 */
internal object DySeek {
    @Volatile var player: androidx.media3.exoplayer.ExoPlayer? = null
}

/**
 * ★ 25.34：整个抖音分区共用的「先按住别出声」开关。
 *
 * 用户反馈：短视频正放着，点进「我的」页，声音还在响；退回来又不自动接着放。
 * 打开面板时把 holding 置 true，每个视频格的播放副效应都会把这一格暂停 + 音量清零；
 * 面板关了置回 false，同一格从头（原来的播放位置）接着播。
 */
internal object DyHold {
    private val s = androidx.compose.runtime.mutableStateOf(false)
    var holding: Boolean
        get() = s.value
        set(v) { s.value = v }
}

/**
 * ★ 25.36：所有活着的短视频播放器登记表。
 *
 * 只按住 DySeek.player 一只不够 —— 那是「当前条」的引用，面板盖上来时它可能已经
 * 指向别的格子。这里把每只播放器登记进来，按住时一次全部静音暂停，恢复时只放开当前那一只。
 */
internal object DyPlayers {
    private val set = java.util.Collections.synchronizedSet(
        java.util.Collections.newSetFromMap(
            java.util.IdentityHashMap<androidx.media3.exoplayer.ExoPlayer, Boolean>(),
        ),
    )

    fun add(p: androidx.media3.exoplayer.ExoPlayer) { set.add(p) }

    fun remove(p: androidx.media3.exoplayer.ExoPlayer) { set.remove(p) }

    /** 现在登记了几只（写日志用） */
    val count: Int get() = synchronized(set) { set.size }

    /** 按住：全部暂停 + 音量 0 */
    fun holdAll() {
        val snap = synchronized(set) { set.toList() }
        for (p in snap) runCatching {
            p.pause()
            p.playWhenReady = false
            p.volume = 0f
        }
    }

    /** 放开：只给当前这一只恢复音量和播放，其余保持静音 */
    fun releaseCurrent() {
        val snap = synchronized(set) { set.toList() }
        val cur = DySeek.player
        for (p in snap) runCatching {
            if (p === cur) {
                p.volume = 1f
            } else {
                p.volume = 0f
                p.pause()
                p.playWhenReady = false
            }
        }
    }
}

/**
 * ★ 25.05：进分区刷新的节流账。
 *
 * 25.04 日志里那次「进分区刷新」是在人已经滑到第 3 条时才落下来的：它连翻十页、
 * 再把整屏 posts 换掉，pager 里的格子跟着重建，同一条视频又从 0 开始下（日志里
 * 一条片子 `[LOAD] #1 开始` 出现四五次就是这么来的）。5 分钟内只许刷一次。
 */
internal object DyEntry {
    @Volatile var lastRefreshAt = 0L
}

/**
 * 现在这条网是不是「按流量计费」的（移动数据、计费热点）。
 * 省流量只在计费网络上生效：Wi-Fi 上该预加载还是预加载，滑得跟以前一样快。
 * 结果缓存 5 秒，一个页面里十几条视频不至于每条都去查一次系统。
 */
internal object DyNet {
    private var at = 0L
    private var meteredNow = false

    fun metered(ctx: android.content.Context): Boolean {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - at in 1L..5_000L) return meteredNow
        at = now
        meteredNow = runCatching {
            val cm = ctx.getSystemService(android.content.Context.CONNECTIVITY_SERVICE)
                as? android.net.ConnectivityManager
            val caps = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
            caps != null &&
                !caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        }.getOrDefault(false)
        return meteredNow
    }
}

/**
 * 抖音清晰度记忆：按"档位名字"（1080p / 720p…）记住，不按索引 ——
 * 每条片子的档位列表不一样，记索引会串档。下次进来有同档就默认用它，没有就回自动。
 */
internal object DyQuality {
    private const val KEY = "dy_q_name"

    var name: String by androidx.compose.runtime.mutableStateOf(
        runCatching { com.lihuan.bili.data.Prefs.str(KEY, "") }.getOrDefault(""),
    )
        private set

    /**
     * 这个档位在本机被证实拉不出来（连续两次 403）。
     * 只记在内存里：重启 App 会再试一次 —— 有些档换一批片子/换网络又能用，
     * 永久拉黑就变成「选了 1080p 却永远不生效」。
     */
    var dead: String by androidx.compose.runtime.mutableStateOf("")
        private set

    private var streak = 0

    /** 这一档现在能不能直接拿来起播 */
    fun usable(picked: String): Boolean = picked.isNotBlank() && picked != dead

    /** 撞墙记一笔；连续两次返回 true（本次运行内判死） */
    fun markFail(picked: String): Boolean {
        if (picked.isBlank() || picked != name) return false
        streak += 1
        if (streak >= 2) {
            streak = 0
            dead = picked
            return true
        }
        return false
    }

    /** 真出画面了：这一档可用，账清零 */
    fun markOk(picked: String) {
        if (picked == name) streak = 0
        if (picked == dead) dead = ""
    }

    fun remember(picked: String) {
        if (picked.isBlank()) return
        // 用户主动选了另一档：把「不可用」的结论作废，按新的这档试
        if (picked != name) dead = ""
        streak = 0
        name = picked
        // 这次运行里用户自己挑过档：省流量不再偷偷把档位压下去（重启恢复自动）
        manual = true
        runCatching {
            com.lihuan.bili.data.Prefs.put(KEY, picked)
            com.lihuan.bili.data.Prefs.flush()
        }
    }

    /** 本次运行内用户手动挑过清晰度：移动数据下也不再自动压到 720p */
    var manual: Boolean = false
}




