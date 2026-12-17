package com.lihuan.bili.ui.home

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.os.Looper
import android.view.TextureView
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import coil.compose.AsyncImage
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import com.lihuan.bili.data.DouyinApi
import com.lihuan.bili.data.DouyinSign
import com.lihuan.bili.data.DouyinWork
import com.lihuan.bili.ui.components.AppIcon
import com.lihuan.bili.ui.components.FeedImage
import com.lihuan.bili.ui.theme.AppText
import com.lihuan.bili.ui.theme.DyColors
import com.lihuan.bili.ui.theme.dyInk
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 从任意 Context 往上找 Activity（窗口方向、insets 这些要用） */
internal fun findActivity(context: Context): Activity? {
    var c: Context? = context
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/** 取流地址里的主机名，日志和排错用 */
internal fun hostOf(url: String): String = runCatching {
    android.net.Uri.parse(url).host ?: "?"
}.getOrDefault("?")

/**
 * ★ 25.49.31：这条地址是不是**必 403 的 CDN 直链**。
 *
 * 25.49.30 之后在电脑上把抖音的取流链路原样跑了一遍（httpx + 本地 a_bogus），结论很硬：
 *   - `https://www.douyin.com/aweme/v1/play/?video_id=…&ratio=720p&line=0` 这条转发口，
 *     裸 UA + Range 就回 **206 video/mp4**，首字节 130~370ms，302 跳到 `*-cold` / `*-ali-northeast`；
 *   - `play_addr.url_list` 里原样那两条 `v26-web-prime.douyinvod.com` / `v11-web-prime.douyinvod.com`
 *     **换四种请求头全是 403**（一条回 319 字节 html，一条直接空 body）。
 *
 * 也就是说 url_list 的顺序是「两条死链 + 一条转发口」，而 25.49.30 的日志里
 * `[WAIT] 零字节 0.6→1.2→1.8→2.4s` 之后换条线 0.6 秒就出画，正是先撞了死链。
 * 从此往后，直链一律不进候播队列（转发口 302 过去的那台 CDN 是另一回事，我们从不直接请求它）。
 */
internal fun deadCdnUrl(url: String): Boolean {
    if (url.isBlank()) return false
    // 转发口本身是 www.douyin.com 上的，永远不会命中下面几条
    val h = hostOf(url).lowercase()
    if (h.isEmpty() || h == "?") return false
    if (h.endsWith("douyinvod.com") || h.endsWith("bytevcloudvod.com") ||
        h.endsWith("zjcdn.com") || h.contains("volccdn")
    ) {
        // 极少数接口会直接把 /aweme/v1/play/ 挂在 CDN host 上，这种是好的
        return !url.contains("/aweme/v1/play/")
    }
    return false
}

/** 播放器状态的可读名字 */
internal fun stateName(state: Int): String = when (state) {
    Player.STATE_IDLE -> "IDLE"
    Player.STATE_BUFFERING -> "BUFFERING"
    Player.STATE_READY -> "READY"
    Player.STATE_ENDED -> "ENDED"
    else -> "S$state"
}

/** 轻提示：底部弹一句就走 */
internal object CopyTip {
    private var lastAt = 0L
    private var lastText = ""

    fun showText(ctx: Context, text: String) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (text == lastText && now - lastAt < 1200L) return
        lastAt = now
        lastText = text
        runCatching {
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(ctx.applicationContext, text, Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun show(ctx: Context) = showText(ctx, "已复制")
}

/** 圆角小胶囊按钮 */
@Composable
internal fun Pill(text: String, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(Color(0x33FFFFFF))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text, style = AppText.normal(12f).copy(color = Color(0xEEFFFFFF)))
    }
}

/**
 * 右侧那一竖排：赞 / 评论 / 收藏 / 分享 / 我的。
 * 照官方那一版做：图标本身放大到 32dp，不加灰色圆底和描边，数字紧贴图标下方——
 * 之前那圈 46dp 半透明圆底看着像「按钮」，官方是没有底的。
 */
@Composable
internal fun Action(
    icon: ImageVector,
    label: String,
    tint: Color = Color(0xFFFFFFFF),
    onClick: () -> Unit,
    /** ★ 24.55：已赞 / 已收藏要一眼看出来 —— 图标换实心 + 一圈同色淡底 + 数字跟着变色 */
    active: Boolean = false,
) {
    // ★ 24.57：整列宽度写死 52dp。以前宽度跟着最宽的那行文字走，收藏后标签
    // 从数字变成「已收藏」把列撑宽，右对齐时直接顶出屏幕，星标和字都被切掉一半
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(1.dp),
        modifier = Modifier
            .width(52.dp)
            .clickable(onClick = onClick)
            .padding(vertical = 5.dp),
    ) {
        Box(
            Modifier.size(38.dp),
            contentAlignment = Alignment.Center,
        ) {
            // ★ 24.59：颜色填在图形里面 —— 实心心=红心、实心星=黄星，
            // 外面不加圆底（用户明确要的是「爱心里面红、星星里面黄」）
            AppIcon(
                icon,
                tint = tint,
                size = if (active) 35.dp else 31.dp,
            )
        }
        BasicText(
            label,
            style = AppText.normal(11.5f).copy(
                // 点过之后数字也变成同色，红心 / 黄星一眼能认出来
                color = if (active) tint else Color(0xF5FFFFFF),
                fontWeight = if (active) androidx.compose.ui.text.font.FontWeight.Bold
                else androidx.compose.ui.text.font.FontWeight.Normal,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            ),
            maxLines = 1,
            softWrap = false,
        )
    }
}

/**
 * 抖音的视频面：SurfaceTexture 由这里给出，尺寸由外层 requiredSize 决定。
 *
 * ★ 25.49.39：**再兜一层「不拉伸」**。
 * 裸 TextureView 的默认矩阵就是把解码帧横竖各自拉满视图 —— 只要外层那个框的比例算错
 * （尺寸没回调、接口宽高转过 90°、铺满裁切用错档），画面就是被拉长的，用户一眼看出「比例不对」。
 * 这里把视频真实宽高喂进来，自己算一个「等比放进视图」的矩阵：
 * 框对的时候它正好是单位矩阵（一点副作用没有），框错的时候画面会留黑边，但**比例永远不歪**。
 */
internal class CropTextureView(context: Context) : TextureView(context) {
    private var vw = 0
    private var vh = 0

    fun bindVideoSize(w: Int, h: Int) {
        if (w == vw && h == vh) return
        vw = w
        vh = h
        applyFit()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        applyFit()
    }

    private fun applyFit() {
        if (vw <= 0 || vh <= 0 || width <= 0 || height <= 0) {
            runCatching { setTransform(android.graphics.Matrix()) }
            return
        }
        val s = minOf(width.toFloat() / vw, height.toFloat() / vh)
        val sx = vw * s / width
        val sy = vh * s / height
        val m = android.graphics.Matrix()
        // 差得不多就别动，免得每帧都重设矩阵把画面抖一下
        if (kotlin.math.abs(sx - 1f) > 0.004f || kotlin.math.abs(sy - 1f) > 0.004f) {
            m.setScale(sx, sy)
        }
        runCatching { setTransform(m) }
    }
}

/**
 * ★ 25.49.8：抖音这条链路上**真正从网上读了多少字节**，只在这里记账。
 *
 * 以前靠 ExoPlayer 的 AnalyticsListener：`onLoadCompleted/onLoadCanceled` 才会累加，
 * 而我们每次滑走都在 main 线程 `stop()` + 立刻 `removeAnalyticsListener`，
 * 取消回调还在播放线程上排队就没了 —— 日志里每条都是「共下 0KB」，对账全是假的。
 * 现在把计数贴在**上游 DataSource**上（CacheDataSource 下面那层），
 * 读到几个字节就加几个字节，缓存命中的不算（那本来就没走网）。
 */
/**
 * ★ 25.49.33：现在是不是正停在抖音分区。
 *
 * 25.49.32 的日志里，进抖音的那 20 秒同时发生两件事：抖音在翻 15 次 tab/feed（每次 170~260KB），
 * B 站首页又在给推荐流预取片源（`view` ×20、`playurl` ×12，每条 4 个 UP 主 + 4 条片子）。
 * 两根管子抢同一个网络，正在播的抖音那条就被挤到零字节（639652 三次 `[WAIT] 零字节`）。
 * 抖音在前台时，B 站那边的「顺手预取」让路就行 —— 它本来就是空闲时才做的事。
 */
internal object DyActive {
    @Volatile
    var on = false
}

internal object DyBytes {
    private val total = java.util.concurrent.atomic.AtomicLong(0)
    // ★ 25.49.10：单独再记一笔「列表接口」的字节。
    // total 只包在视频流的数据源上（真·视频流量），列表接口是另外走的 OkHttp，
    // 手机系统的流量统计把两者都算进去 —— 想跟系统对账，两个数都得有
    private val api = java.util.concurrent.atomic.AtomicLong(0)
    private var logged = 0L

    fun add(n: Int) {
        if (n <= 0) return
        val t = total.addAndGet(n.toLong())
        synchronized(this) {
            if (t - logged >= 5L * 1024 * 1024) {
                logged = t
                com.lihuan.bili.data.DebugLog.log(
                    "BYTE",
                    "抖音累计下载 ${t / 1024 / 1024}MB",
                )
            }
        }
    }

    fun addApi(n: Long) {
        if (n > 0) api.addAndGet(n)
    }

    /** ★ 25.49.26：给取流口量「这一次 open→close 期间系统一共收了多少」，用来分辨超读 */
    fun uidNow(): Long = runCatching {
        android.net.TrafficStats.getUidRxBytes(android.os.Process.myUid())
    }.getOrDefault(-1L)

    /**
     * ★ 25.49.25：**B 站自己的取流**（首页/推荐/播放器、后台预载）也记一笔。
     * 25.49.24 的 131MB 差额，要么出在签名页，要么是自己人还在后台下 ——
     * 这一栏一出来就能分家，不用再猜。
     */
    private val bili = java.util.concurrent.atomic.AtomicLong(0)

    fun addBili(n: Int) {
        if (n > 0) bili.addAndGet(n.toLong())
    }

    fun biliSum(): Long = bili.get()

    fun sum(): Long = total.get()

    fun apiSum(): Long = api.get()

    /**
     * ★ 25.49.11：系统口径。`TrafficStats.getUidRxBytes(本 App 的 uid)` 是内核给这个 UID
     * 记的收字节数，连 WebView、Coil 图片、接口全算在内 —— 跟手机「流量统计」里那一栏是同一个来源。
     * 用户说刷二十几个视频花了 200 多兆，而我们自己只记到 34MB，到底差在哪儿，用这一条来对。
     */
    private val uidBase = java.util.concurrent.atomic.AtomicLong(-1L)

    fun markUidStart() {
        uidBase.set(runCatching { android.net.TrafficStats.getUidRxBytes(android.os.Process.myUid()) }.getOrDefault(-1L))
        com.lihuan.bili.data.DouyinSign.webBytes.set(0)
    }

    fun uidDelta(): Long {
        val b = uidBase.get()
        val n = runCatching { android.net.TrafficStats.getUidRxBytes(android.os.Process.myUid()) }.getOrDefault(-1L)
        return if (b < 0L || n < 0L || n < b) -1L else n - b
    }

    fun reset() {
        total.set(0)
        api.set(0)
        bili.set(0)
        logged = 0
        beatAt = 0L
        beatTotal = 0L
        com.lihuan.bili.data.NetBytes.reset()
    }

    /**
     * ★ 25.49.24：此刻「系统口径 - 已记」的差额。
     * 在签名页每次导航开始/结束时各打一次，就能知道一次「点击时现导航」到底花了多少流量。
     */
    fun gapNow(): Long {
        val u = uidDelta()
        if (u < 0L) return -1L
        val counted = total.get() + api.get() + bili.get() + com.lihuan.bili.data.DouyinSign.webBytes.get() +
            com.lihuan.bili.data.NetBytes.imageSum() + com.lihuan.bili.data.NetBytes.total()
        return u - counted
    }

    /**
     * ★ 25.49.12：5 秒心跳。只打「这 5 秒本 App 又收了多少」，跟视频账、网页账并列。
     * 谁在偷偷吃流量，把时间轴和当时的动作一对就看出来了。
     */
    private var beatAt = 0L

    fun beat() {
        val u = uidDelta()
        if (u < 0L) return
        val now = System.currentTimeMillis()
        val since = if (beatAt <= 0L) 5_000L else (now - beatAt).coerceAtLeast(1L)
        beatAt = now
        val prev = beatTotal
        beatTotal = u
        val d = (u - prev).coerceAtLeast(0L)
        if (d < 64L * 1024) return
        val nb = com.lihuan.bili.data.NetBytes.total()
        // ★ 25.49.22：把「没被自己尺子量到的那部分」直接摆到心跳上。
        // 25.49.21 的 973 条日志里，系统口径 193MB、自己只记到 50MB，差额 143MB
        // 全是签名页那只 WebView 拉的（它的 webBytes 恒为 0，没有计数口子）。
        // 这一栏就是它的实时读数：签名页限流生效后，这个数应该掉到几十 KB。
        val gap = u - (total.get() + api.get() + bili.get() + com.lihuan.bili.data.DouyinSign.webBytes.get() +
            com.lihuan.bili.data.NetBytes.imageSum() + nb)
        com.lihuan.bili.data.DebugLog.log(
            "NET",
            "心跳 ${since / 1000}s 本 App +${d / 1024}KB（均 ${d / since}KB/s）" +
                " 本次累计 ${u / 1024 / 1024}MB（视频 ${total.get() / 1024}KB" +
                " 列表 ${api.get() / 1024}KB 站内 ${bili.get() / 1024}KB" +
                " 网页 ${com.lihuan.bili.data.DouyinSign.webBytes.get() / 1024}KB" +
                " 图片 ${com.lihuan.bili.data.NetBytes.imageSum() / 1024}KB 接口 ${nb / 1024}KB" +
                " 未计入 ${gap.coerceAtLeast(0L) / 1024}KB）" +
                if (nb > 0) "｜接口大头 ${com.lihuan.bili.data.NetBytes.top()}" else "",
        )
        // ★ 25.49.14：网页那边掐掉了多少视频请求，单独一行（确认 193MB 的来路）
        val blk = com.lihuan.bili.data.DouyinSign.blockedTotal()
        if (blk > 0) {
            com.lihuan.bili.data.DebugLog.log(
                "NET",
                "网页拦截累计 ${blk} 个视频请求｜${com.lihuan.bili.data.DouyinSign.blockedHostsText()}",
            )
        }
        // ★ 25.49.15：这只页面一共发了多少请求、都发去哪
        val rq = com.lihuan.bili.data.DouyinSign.reqTotal()
        if (rq > 0) {
            com.lihuan.bili.data.DebugLog.log(
                "NET",
                "网页请求累计 ${rq} 个｜${com.lihuan.bili.data.DouyinSign.reqHostsText()}",
            )
        }
    }

    private var beatTotal = 0L

    /** 退出分区时打一条汇总，拿它跟手机「流量统计」里本 App 的用量对账 */
    fun report(tag: String) {
        val v = total.get()
        val a = api.get()
        val u = uidDelta()
        val w = com.lihuan.bili.data.DouyinSign.webBytes.get()
        val nb = com.lihuan.bili.data.NetBytes.total()
        val im = com.lihuan.bili.data.NetBytes.imageSum()
        com.lihuan.bili.data.DebugLog.log(
            "BYTE",
            "$tag 视频 ${v / 1024}KB（${v / 1024 / 1024}MB）" +
                " 列表 ${a / 1024}KB 站内 ${bili.get() / 1024}KB" +
                " 网页 ${w / 1024}KB（${w / 1024 / 1024}MB）" +
                " 图片 ${im / 1024}KB（${im / 1024 / 1024}MB）" +
                " 接口 ${nb / 1024}KB（${nb / 1024 / 1024}MB）" +
                " 合计 ${(v + a + bili.get() + w + nb + im) / 1024}KB（${(v + a + bili.get() + w + nb + im) / 1024 / 1024}MB）" +
                if (u >= 0) " | 系统口径本 App ${u / 1024}KB（${u / 1024 / 1024}MB）" else " | 系统口径 ?",
        )
        if (nb > 0) {
            com.lihuan.bili.data.DebugLog.log("BYTE", "$tag 接口大头 ${com.lihuan.bili.data.NetBytes.top(4)}")
        }
        if (u >= 0) {
            val gap = u - (v + a + bili.get() + w + nb + im)
            com.lihuan.bili.data.DebugLog.log(
                "BYTE",
                "$tag 对账 系统口径-已记 = ${gap / 1024}KB（${gap / 1024 / 1024}MB）" +
                    "（这部分是 WebView 内部没经拦截层的：SW/Worker 请求、MSE 分段）",
            )
        }
    }
}

/** 上游包一层：每次 open→close 报一条「这一趟读了多少 / 服务端说这文件多大」 */
private class CountSource(
    private val up: androidx.media3.datasource.DataSource,
    private val tag: String,
) : androidx.media3.datasource.DataSource {
    private var n = 0L
    private var size = -1L
    private var sys0 = -1L

    override fun open(dataSpec: androidx.media3.datasource.DataSpec): Long {
        n = 0L
        size = -1L
        sys0 = DyBytes.uidNow()
        val len = up.open(dataSpec)
        size = len
        return len
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val r = up.read(buffer, offset, length)
        if (r > 0) {
            n += r
            DyBytes.add(r)
        }
        return r
    }

    override fun getUri(): android.net.Uri? = up.uri

    override fun getResponseHeaders(): Map<String, List<String>> = up.responseHeaders

    override fun close() {
        // ★ 25.49.26：顺便记「这一趟系统口径收了多少」。
        // 若系统 ≫ 本次，说明这条流在网络上收到的远多于我们读走的（超读/重复拉），
        // 若两者差不多，那 200MB 就与取流无关，只能是 WebView 内部那条看不见的网络栈
        val sys = DyBytes.uidNow()
        val sysD = if (sys > 0L && sys0 > 0L && sys >= sys0) sys - sys0 else -1L
        com.lihuan.bili.data.DebugLog.log(
            "BYTE",
            "$tag 本次 ${n / 1024}KB " +
                "文件 ${if (size > 0) "${size / 1024}KB" else "?"} " +
                "系统 ${if (sysD >= 0L) "${sysD / 1024}KB" else "?"} " +
                "累计 ${DyBytes.sum() / 1024 / 1024}MB",
        )
        runCatching { up.close() }
    }

    override fun addTransferListener(
        transferListener: androidx.media3.datasource.TransferListener,
    ) {
        up.addTransferListener(transferListener)
    }
}

/**
 * 抖音的取流源：带上 Referer（精确到视频页）、Cookie（登录态）和抖音自己的 UA，
 * 网络一抖就重试两次。
 */
internal fun douyinMediaSource(
    url: String,
    cookie: String,
    referer: String,
    title: String = "",
    artist: String = "",
    id: String = "",
): MediaSource {
    val headers = HashMap<String, String>()
    headers["Referer"] = referer.ifBlank { "https://www.douyin.com/" }
    headers["User-Agent"] = DouyinSign.API_UA
    headers["Accept"] = "*/*"
    headers["Accept-Language"] = "zh-CN,zh;q=0.9"
    if (cookie.isNotBlank()) headers["Cookie"] = cookie
    val base = DefaultHttpDataSource.Factory()
        .setDefaultRequestProperties(headers)
        .setUserAgent(DouyinSign.API_UA)
        .setAllowCrossProtocolRedirects(true)
        // ★ 25.49.32：8 秒 → 3.5 秒。
        // 25.49.31 的日志：`[LOAD] #1 失败 8210ms java.net.SocketTimeoutException:
        // failed to connect to v95-hzyy-thr-daily-colda.douyinvod.com/219.152.87.111 (port 443)`
        // —— 转发口 302 到的这个 CDN 节点在这台机上根本连不上，而连接超时是 8 秒，
        // 这一格就干等了 8.2 秒（用户看到的就是「一直在加载下一条」）。
        // 抖音的 CDN 是「通就 200ms 出字节，不通就一直挂着」，3.5 秒足够判定死线
        .setConnectTimeoutMs(3_500)
        .setReadTimeoutMs(6_000)
    // ★ 25.49.6：抖音这条也接上磁盘缓存（PlayerHolder 里那 256MB）。
    // 抖音的取流地址是 /aweme/v1/play/?video_id=…&ratio=720p&line=0 —— 同一个视频每次都是同一个 URL，
    // 所以回滑、重进分区、看门狗换线路重试，都不会再整条重下。
    // 用户说的「随便看两三条就两三百兆」里，重复下载占了很大一块。
    val cache = runCatching { com.lihuan.bili.player.PlayerHolder.cache() }.getOrNull()
    // ★ 25.49.8：记账贴在**上游**（缓存下面那层），读网络字节才算数
    val tag = id.takeLast(6).ifBlank { "douyin" }
    val counted: androidx.media3.datasource.DataSource.Factory =
        androidx.media3.datasource.DataSource.Factory { CountSource(base.createDataSource(), tag) }
    val dataFactory: androidx.media3.datasource.DataSource.Factory =
        if (cache != null) {
            androidx.media3.datasource.cache.CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(counted)
                .setFlags(androidx.media3.datasource.cache.CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        } else {
            counted
        }
    val msFactory = DefaultMediaSourceFactory(dataFactory)
        // 以前是 DefaultLoadErrorHandlingPolicy(2)：同一条地址连敲三次才换线路。
        // 抖音的签名直链一旦 403 就永远 403，那两次重试等于让每条片子多黑屏一秒多
        .setLoadErrorHandlingPolicy(DyHttpErrorPolicy())
    // 标题/作者写进媒体项：退后台挂灵动岛、媒体卡、蓝牙车机才有字可显示，
    // 否则那边是一片空白（只有一条进度）
    val meta = androidx.media3.common.MediaMetadata.Builder()
        .setTitle(title.ifBlank { "抖音" })
        .setArtist(artist.ifBlank { "抖音" })
        .build()
    val item = androidx.media3.common.MediaItem.Builder()
        .setUri(url)
        .setMediaId(id.ifBlank { url })
        .setMediaMetadata(meta)
        .build()
    return msFactory.createMediaSource(item)
}

/** 抖音进度条：竖屏和全屏共用一条贴底细线，按住左右拖能拉进度 */
@Composable
internal fun DouyinProgressBar(
    player: Player,
    active: Boolean,
    modifier: Modifier = Modifier,
    /** ★ 24.69：竖屏那串时间已经挪到左下角作者信息行里了，这里就不再画（全屏仍然要） */
    showTime: Boolean = true,
) {
    var pos by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf(0L) }
    var dragging by remember { mutableStateOf(false) }
    var frac by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(player, active) {
        while (true) {
            delay(200)
            if (!active || dragging) continue
            runCatching {
                pos = player.currentPosition.coerceAtLeast(0L)
                val d = player.duration
                dur = if (d in 1L..86_400_000L) d else 0L
            }
        }
    }

    val pct = if (dragging) frac else if (dur > 0L) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f
    val labelMs = if (dragging) (frac * dur).toLong() else pos

    fun mmss(ms: Long): String {
        val s = (ms / 1000L).coerceAtLeast(0L)
        return "%d:%02d".format(s / 60L, s % 60L)
    }

    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(46.dp)
            .pointerInput(dur) {
                detectHorizontalDragGestures(
                    onDragStart = { o ->
                        if (dur > 0L) {
                            dragging = true
                            frac = (o.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                        }
                    },
                    onHorizontalDrag = { ch, _ ->
                        if (dragging) {
                            frac = (ch.position.x / size.width.toFloat().coerceAtLeast(1f))
                                .coerceIn(0f, 1f)
                        }
                    },
                    onDragEnd = {
                        if (dragging && dur > 0L) {
                            runCatching { player.seekTo((frac * dur).toLong()) }
                        }
                        dragging = false
                    },
                    onDragCancel = { dragging = false },
                )
            },
        contentAlignment = Alignment.BottomStart,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            // ★ 24.72：线加粗一档 + 前面加一颗小圆点，看得出是「能拖」的那一条
            val y = size.height - 4f
            drawLine(
                color = Color(0x4DFFFFFF),
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 3f,
            )
            if (pct > 0f) {
                drawLine(
                    color = Color(0xFF2F8FFF),
                    start = Offset(0f, y),
                    end = Offset(size.width * pct, y),
                    strokeWidth = 3.5f,
                )
            }
            drawCircle(
                color = Color(0xFFFFFFFF),
                radius = 3.2f,
                center = Offset((size.width * pct).coerceIn(0f, size.width), y),
            )
        }
        // 小黄鸭：蹲在进度条上，跟着播放位置一格一格挪（和 B 站视频页那只一样）
        // 开关和 B 站视频/竖屏/横屏共用同一个「陪看形象」设置：选了「不出现」这里也没有
        val duckW = 22.dp
        val track = (maxWidth - duckW).coerceAtLeast(0.dp)
        if (com.lihuan.bili.data.Settings.duckBar) {
            com.lihuan.bili.ui.video.VideoDuck(
                positionMs = if (dragging) labelMs else pos,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .offset(x = track * pct, y = (-7).dp),
                duckWidth = duckW,
            )
        }
        if (dragging && dur > 0L) {
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .clip(RoundedCornerShape(50))
                    .background(Color(0x99000000))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                BasicText(
                    mmss(labelMs) + " / " + mmss(dur),
                    style = AppText.normal(11f).copy(color = Color.White),
                )
            }
        } else if (dur > 0L && showTime) {
            // ★ 24.68：平时也常驻一个时间（当前 / 总长），以前只有拖动时才闪一下数字
            BasicText(
                mmss(pos) + " / " + mmss(dur),
                style = AppText.numbers(10.5f).copy(color = Color(0xCCFFFFFF)),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(y = (-6).dp),
            )
        }
    }
}

/**
 * ★ 24.69：AI 生成内容提示。
 * 抖音网页版对 AI 内容有官方声明，但接口里没有对应字段，只能从标题/话题里认；
 * 认出来就在作者信息下面挂一枚「内容由 AI 生成」的小标，认不出就不写 ——
 * 宁可少提示，也不给普通视频乱扣帽子。
 */
internal fun dyAiFlag(p: DouyinApi.Post): Boolean {
    val s = (p.title + " " + p.author).lowercase()
    val keys = listOf(
        "ai生成", "ai 生成", "由ai", "ai创作", "ai视频", "ai动画", "ai制作", "ai制",
        "ai绘画", "ai短剧", "ai合成", "aigc", "ai漫", "ai影视", "ai写真",
        "ai换脸", "ai翻唱", "ai配音", "ai特效", "ai剧", "#ai", "ai感",
        "sora", "可灵", "即梦", "runway", "midjourney", "veo3",
    )
    return keys.any { s.contains(it) }
}

/** 抖音进度条用的 mm:ss（作者信息行也复用这一份） */
internal fun dyTime(ms: Long): String {
    val s = (ms / 1000L).coerceAtLeast(0L)
    return "%d:%02d".format(s / 60L, s % 60L)
}

/** 视频发布时间：一律写具体日期（用户不要「N 天前」这种） */
internal fun postDay(ms: Long): String {
    if (ms <= 0L) return ""
    val cal = java.util.Calendar.getInstance().apply { timeInMillis = ms }
    val y = cal.get(java.util.Calendar.YEAR)
    val m = cal.get(java.util.Calendar.MONTH) + 1
    val d = cal.get(java.util.Calendar.DAY_OF_MONTH)
    return "%d-%02d-%02d".format(y, m, d)
}

/** 评论时间：刚刚 / N 分钟前 / N 小时前 / N 天前 / 月日 / 年月日 */
internal fun commentTime(ms: Long): String {
    if (ms <= 0L) return ""
    val diff = System.currentTimeMillis() - ms
    return when {
        diff < 60_000L -> "刚刚"
        diff < 3_600_000L -> "${diff / 60_000L} 分钟前"
        diff < 86_400_000L -> "${diff / 3_600_000L} 小时前"
        diff < 30L * 86_400_000L -> "${diff / 86_400_000L} 天前"
        diff < 365L * 86_400_000L -> {
            val c = java.util.Calendar.getInstance().apply { timeInMillis = ms }
            "%d-%02d".format(c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH))
        }
        else -> {
            val c = java.util.Calendar.getInstance().apply { timeInMillis = ms }
            "%d-%02d-%02d".format(
                c.get(java.util.Calendar.YEAR),
                c.get(java.util.Calendar.MONTH) + 1,
                c.get(java.util.Calendar.DAY_OF_MONTH),
            )
        }
    }
}

/** 点赞数文本转 Long，排序用 */
/**
 * 评论正文 + 表情：抖音这套表情分「图文表情」和「贴纸」两类，接口给的是表情图地址，
 * 有地址就把图按行内尺寸贴进去（跟官方一样大小），没地址就用最接近的 emoji 顶上，
 * 保证 [大笑]、[泪奔]、[送花] 这些全部都能显示出来，而不是露一串方括号。
 */
@Composable
internal fun EmoteText(c: DouyinApi.Comment, size: Float, color: Color = dyInk(0.95f)) {
    val maps = remember(c.id) { HashMap<String, InlineTextContent>() }
    val txt = remember(c.id, c.text, c.emotes.size, size) {
        maps.clear()
        val sb = AnnotatedString.Builder()
        var last = 0
        // 楼中楼是从网页 DOM 里读的文字，没有 text_extra：正文里的 [笑哭] 得自己认一遍
        val es = if (c.emotes.isEmpty() && c.text.contains('[')) {
            Regex("""\[[^\]]{1,10}\]""").findAll(c.text).map { m ->
                DouyinApi.Emote(m.range.first, m.range.last + 1, m.value.trim('[', ']'), "")
            }.toList()
        } else c.emotes
        for ((i, e) in es.withIndex()) {
            if (e.start < last || e.end > c.text.length || e.start >= e.end) continue
            sb.append(c.text.substring(last, e.start))
            // ★ 25.63.104：抖音官方表情（214 枚，/aweme/v1/web/emoji/list 拉下来的原图已内置在
            //   assets/dy_emoji）直接按行内图片渲染，跟官方一模一样；不再用 emoji 顶替，
            //   也不再画写着名字的灰色胶囊。词表里都没有的才退回 emoji / 名字胶囊。
            val nmRaw = e.name.trim().trim('[', ']')
            val asset = DyEmojiCatalog.fileOf(nmRaw)
            when {
                asset != null -> {
                    val key = "em$i"
                    val eh = (size * 1.30f).sp
                    maps[key] = InlineTextContent(
                        Placeholder(eh, eh, PlaceholderVerticalAlign.Center),
                    ) {
                        AsyncImage(
                            model = "file:///android_asset/dy_emoji/$asset",
                            contentDescription = nmRaw,
                            contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                            modifier = Modifier.fillMaxSize().padding(0.5.dp),
                        )
                    }
                    sb.appendInlineContent(key, "\u2009")
                }
                emojiOf(e.name) != null -> sb.append(emojiOf(e.name)!!)
                else -> {
                    val nm = nmRaw
                    val key = "em$i"
                    val w = (9f * nm.length + 12f).coerceIn(26f, 72f)
                    maps[key] = InlineTextContent(
                        Placeholder(w.sp, 17.sp, PlaceholderVerticalAlign.Center),
                    ) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .padding(vertical = 1.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(dyInk(0.20f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText(
                                nm,
                                style = AppText.normal(9f).copy(color = dyInk(0.80f)),
                                maxLines = 1,
                            )
                        }
                    }
                    sb.appendInlineContent(key, "　")
                }
            }
            last = e.end
        }
        sb.append(c.text.substring(last))
        sb.toAnnotatedString()
    }
    BasicText(
        txt,
        style = AppText.normal(size).copy(color = color),
        inlineContent = maps,
    )
}

/** 表情名 → 最接近的 emoji（词表里查不到就返回 null，由调用方画成名字胶囊） */
internal fun emojiOf(name: String): String? {
    val n = name.trim().replace("[", "").replace("]", "")
    return EMOJI_MAP[n]
        ?: EMOJI_MAP.entries.firstOrNull { n.contains(it.key) || it.key.contains(n) }?.value
}

private val EMOJI_MAP: Map<String, String> = mapOf(
    "大笑" to "😆", "憨笑" to "😄", "微笑" to "🙂", "笑哭" to "😂", "捂脸" to "🤦",
    "泪奔" to "😭", "大哭" to "😭", "流泪" to "😢", "委屈" to "🥺", "可怜" to "🥹",
    "送花" to "💐", "玫瑰" to "🌹", "比心" to "🫶", "赞" to "👍", "鼓掌" to "👏",
    "黄脸祈祷" to "🙏", "祈祷" to "🙏", "保佑" to "🙏", "灵机一动" to "💡", "思考" to "🤔",
    "狗头" to "🐶", "看" to "👀", "呆无辜" to "😐", "无辜笑" to "😊", "害羞" to "😳",
    "色" to "😍", "喜欢" to "😍", "舔屏" to "🤤", "飞吻" to "😘", "亲亲" to "😚",
    "呲牙" to "😁", "坏笑" to "😏", "奸笑" to "😼", "滑稽" to "🤪", "冷" to "🥶",
    "酷" to "😎", "得意" to "😏", "耶" to "✌️", "胜利" to "✌️", "加油" to "💪",
    "握手" to "🤝", "抱拳" to "🙏", "拳头" to "👊", "ok" to "👌", "OK" to "👌",
    "发怒" to "😠", "怒" to "😡", "生气" to "😤", "白眼" to "🙄", "鄙视" to "😒",
    "吐" to "🤮", "呕吐" to "🤮", "裂开" to "💔", "心碎" to "💔", "爱心" to "❤️",
    "心" to "❤️", "红包" to "🧧", "礼物" to "🎁", "蛋糕" to "🎂", "咖啡" to "☕",
    "啤酒" to "🍺", "干杯" to "🍻", "西瓜" to "🍉", "吃瓜" to "🍉", "辣" to "🌶️",
    "饥饿" to "🍚", "困" to "😪", "睡" to "😴", "哈欠" to "🥱", "晕" to "😵",
    "震惊" to "😱", "惊讶" to "😮", "疑问" to "❓", "问号" to "❓", "机智" to "🤓",
    // 抖音自家的那一批（表情图带防盗链，只认名字）——24.43 补
    "戳手手" to "👉", "鼓掌" to "👏", "中国赞" to "👍", "强壮" to "💪", "合十" to "🙏",
    "虔诚" to "🙏", "流汗" to "😅", "汗" to "😅", "看呆" to "😳", "吃鲸" to "🐳",
    "裂开笑" to "😂", "抠鼻" to "🫤", "翻白眼" to "🙄", "惊恐" to "😱", "骷髅" to "💀",
    "吐舌" to "😛", "舔" to "😋", "美味" to "😋", "哇" to "😲", "注意" to "⚠️",
    "杀马特" to "🤘", "呲牙笑" to "😁", "感谢" to "🙏", "比心手" to "🫰", "爱心手" to "🫶",
    "666" to "🔥", "牛" to "🐮", "太阳" to "☀️", "月亮" to "🌙", "星星" to "⭐",
    "火" to "🔥", "炸弹" to "💣", "鞭炮" to "🧨", "烟花" to "🎆", "撒花" to "🎉",
    "庆祝" to "🎉", "泪目" to "🥹", "破防" to "😭", "委屈巴巴" to "🥺", "无语" to "😑",
    "呵" to "🙃", "微笑褶" to "😊", "眯眼" to "😌", "放松" to "😌", "哼" to "😤",
    "汗颜" to "😅", "尴尬" to "😅", "腼腆" to "☺️", "爱上" to "😍", "花痴" to "🤩",
    "星星眼" to "🤩", "么么哒" to "😘", "爱心眼" to "😍", "嗨" to "👋", "挥手" to "👋",
    "摸头" to "🤚", "抱抱" to "🤗", "贴贴" to "🫂", "秃头" to "🧑‍🦲", "头秃" to "🧑‍🦲",
    "饭菜" to "🍚", "奶茶" to "🧋", "可乐" to "🥤", "水果" to "🍎", "樱桃" to "🍒",
    "锦鲤" to "🐟", "狗" to "🐶", "猫" to "🐱", "猪" to "🐷", "鸭" to "🦆",
    // ★ 25.63.86：这一批是评论区里最常被漏成「名字胶囊」的抖音专属表情。
    //   以前「展开说说」查不到就画成一枚写着「展开说说」的小方块，连同一条评论里
    //   出现三个，看着像乱码 —— 用户说的「有的表情它不显示」就是这些。
    "展开说说" to "🫴", "听歌" to "🎧", "挥手手" to "👋", "戳一戳" to "👉",
    "尴尬笑" to "😅", "呲大牙" to "😁", "笑不活" to "🤣", "笑死" to "🤣",
    "痛哭" to "😭", "嚎啕大哭" to "😭", "抽泣" to "🥹", "憋泪" to "🥺",
    "摸下巴" to "🤔", "思考中" to "🤔", "不明白" to "😕", "疑惑" to "🤨",
    "翻个白眼" to "🙄", "嫌弃" to "😒", "撇嘴" to "😒", "不服" to "😤",
    "傲娇" to "😤", "害羞脸" to "☺️", "脸红" to "😊", "偷看" to "🫣",
    "暗中观察" to "👀", "盯" to "👁️", "看不下去" to "🙈", "辣眼睛" to "🙈",
    "拍桌" to "🤜", "打call" to "🙌", "举双手" to "🙌", "敬礼" to "🫡",
    "收到" to "🫡", "点头" to "🙂", "摇头" to "🙃", "摊手手" to "🤷",
    "无语子" to "😶", "沉默" to "😶", "呆住" to "😳", "石化" to "🪨",
    "裂开了" to "💔", "栓Q" to "🙏", "谢谢你" to "🙏", "磕头" to "🙇",
    "比心啦" to "🫰", "发射爱心" to "💘", "心动" to "💓", "贴贴脸" to "🫂",
    "抱一抱" to "🤗", "摸鱼中" to "🐟", "加班" to "💼", "上课" to "📚",
    "加油鸭" to "💪", "冲鸭" to "🏃", "睡大觉" to "😴", "起床" to "⏰",
    "干饭" to "🍚", "炫饭" to "🍚", "喝水" to "🥤", "奶茶续命" to "🧋",
    "蛋糕脸" to "🍰", "糖果脸" to "🍬", "烧烤" to "🍢", "小龙虾" to "🦞",
    "大雪" to "❄️", "打雷" to "⛈️", "彩虹" to "🌈", "花开" to "🌸",
    "满分" to "💯", "第一名" to "🥇", "奖杯" to "🏆", "皇冠" to "👑",
)

private fun likesOf(s: String): Long = s.filter { it.isDigit() }.toLongOrNull() ?: 0L

/**
 * 抖音评论面板：底部半屏，上面那截视频照样在播。
 * 顶部「N 条评论」+ 最热 / 最新 两个排序 + 关闭；每条带发布时间、点赞数、楼中楼。
 */
@Composable
internal fun DouyinCommentSheet(
    post: DouyinApi.Post,
    web: android.webkit.WebView?,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    // 上次看过的评论直接从本机拿出来：第二次点开同一条视频，评论是立刻满屏的，
    // 不再等接口。缓存还在保鲜期内就一次网络都不发
    val seedCm = remember(post.id) { com.lihuan.bili.data.DyCache.comments(com.lihuan.bili.data.DyCache.kComments(post.id, 0)) }
    var list by remember(post.id) { mutableStateOf(seedCm?.list ?: emptyList()) }
    // 注意：这里必须是 false。24.14 写成 true，load() 开头那句「正在拉就别重复进」
    // 直接把第一次请求挡掉了，于是评论区永远空着 —— 用户看到的「评论区出不来了」
    var loading by remember(post.id) { mutableStateOf(false) }
    var err by remember(post.id) { mutableStateOf<String?>(null) }
    var cursor by remember(post.id) { mutableIntStateOf(seedCm?.cursor ?: 0) }
    var hasMore by remember(post.id) { mutableStateOf(seedCm?.hasMore ?: true) }
    // 0 = 最热（按点赞），1 = 最新（按发布时间）。抖音网页版也是这两个口径
    var sort by remember(post.id) { mutableIntStateOf(0) }
    // 展开过的楼中楼：主评论 id -> 子评论
    var opened by remember(post.id) { mutableStateOf<Map<String, List<DouyinApi.Comment>>>(emptyMap()) }
    var opening by remember(post.id) { mutableStateOf<String?>(null) }
    // 24.42：发评论。以前这块面板只能看，根本没有输入框 —— 用户说的「评论功能还没搞好」
    var draft by remember(post.id) { mutableStateOf("") }
    var sending by remember(post.id) { mutableStateOf(false) }
    // ★ 24.68：发完一条自己评论，列表滚回顶部让用户看见它
    var jumpTop by remember(post.id) { mutableIntStateOf(0) }
    // 正在回复谁：null = 发主评论；非空 = 发到这条评论下面
    var replyTo by remember(post.id) { mutableStateOf<DouyinApi.Comment?>(null) }
    // ★ 24.65：表情面板。抖音网页的表情其实就是一个 emoji 字符，插进正文即可，
    // 发出去和官方 App 看到的一样
    var showEmoji by remember(post.id) { mutableStateOf(false) }
    // ★ 24.68：发完评论要把输入框收起来、键盘一起收回去
    val kbSheet = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focusSheet = androidx.compose.ui.platform.LocalFocusManager.current
    // ★ 24.68：评论带图。选一张本地图，转成 base64 交给页面自己上传（不走我们自己的接口）
    var pickedB64 by remember(post.id) { mutableStateOf("") }
    var pickedUri by remember(post.id) { mutableStateOf<android.net.Uri?>(null) }
    // ★ 24.69：刚发完一条评论，输入条先锁着别浮回来 —— 发完列表会自动滚到顶，
    // composerIdle 一关一开，输入条跟着晃两下，看起来就像键盘弹了两回
    var hideComposer by remember(post.id) { mutableStateOf(false) }
    val rootView = LocalView.current
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                // ★ 24.68：原图动辄 5～10MB，整张转 base64 再塞进 JS 字符串会卡一两秒，
                // 页面上传也慢。先按最长边 1280 缩一版、JPEG 88 压一遍，边角料全丢掉
                val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                ctx.contentResolver.openInputStream(uri)?.use {
                    android.graphics.BitmapFactory.decodeStream(it, null, opts)
                }
                var scale = 1
                val longest = maxOf(opts.outWidth, opts.outHeight)
                while (longest / scale > 1280) scale *= 2
                val decodeOpts = android.graphics.BitmapFactory.Options().apply { inSampleSize = scale }
                val bmp = ctx.contentResolver.openInputStream(uri)?.use {
                    android.graphics.BitmapFactory.decodeStream(it, null, decodeOpts)
                }
                if (bmp == null) throw IllegalStateException("decode fail")
                val longSide = maxOf(bmp.width, bmp.height)
                val scaled = if (longSide > 1280) {
                    val r = 1280f / longSide
                    android.graphics.Bitmap.createScaledBitmap(
                        bmp,
                        (bmp.width * r).toInt().coerceAtLeast(1),
                        (bmp.height * r).toInt().coerceAtLeast(1),
                        true,
                    )
                } else {
                    bmp
                }
                val out = java.io.ByteArrayOutputStream()
                scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, out)
                if (scaled !== bmp) scaled.recycle()
                bmp.recycle()
                val bytes = out.toByteArray()
                if (bytes.isNotEmpty()) {
                    pickedB64 = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
                    pickedUri = uri
                }
            }.onFailure { CopyTip.showText(ctx, "这张图读不出来") }
        }
    }

    fun send() {
        val w = web
        val t = draft.trim()
        // 只发图、不写字也允许
        if ((t.isEmpty() && pickedB64.isEmpty()) || sending) return
        if (w == null) {
            CopyTip.showText(ctx, "签名页还没好，发不了")
            return
        }
        sending = true
        val withImg = pickedB64
        // 发出去以后要把刚选的那张图挂回本地这条评论上，先把地址留住（下面会清空）
        val withUri = pickedUri
        // ★ 24.69：发完立刻收键盘，别再等接口回来 —— 以前要等十几秒，
        // 这十几秒里键盘一直杵在屏幕下半截
        focusSheet.clearFocus(force = true)
        hideIme(rootView)
        DouyinWork.scope.launch {
            val target = replyTo
            runCatching {
                DouyinApi.publishComment(
                    w,
                    post.id,
                    t,
                    target,
                    imageB64 = withImg,
                    // 自己那条评论的头像/昵称：面板打开时从页面扒到的，扒不到就留空走字母圆
                    myAvatar = DouyinApi.myAvatar(),
                    myName = DouyinApi.myName().ifBlank { "我" },
                )
            }
                .onSuccess { raw ->
                    // 只发图的那条：接口回来的本地评论不带图，列表里会是一条空白行，
                    // 把刚选的图补上去，发完立刻能看见自己发的是什么
                    val c = (if (raw.image.isBlank() && withUri != null) {
                        raw.copy(image = withUri.toString())
                    } else {
                        raw
                    }).copy(createdAt = System.currentTimeMillis())
                    if (target == null) {
                        list = listOf(c) + list
                        // 发完要能立刻看见自己那条：最热排序里新评论 0 赞会沉到最底下，
                        // 切到「最新」再滚回顶部（抖音/B 站都是这个行为）
                        sort = 1
                        jumpTop++
                    } else {
                        val key = target.id
                        val cur = opened[key] ?: target.replies
                        opened = opened + (key to (cur + c))
                        // 楼主那条的「N 条回复」跟着 +1，不然还写着旧数字
                        list = list.map {
                            if (it.id == key) it.copy(replyCount = it.replyCount + 1) else it
                        }
                    }
                    draft = ""
                    replyTo = null
                    pickedB64 = ""
                    pickedUri = null
                    // ★ 24.68：发完立刻把输入框和键盘都收起来，别让键盘一直挡着刚发出去的评论
                    showEmoji = false
                    hideComposer = true
                    focusSheet.clearFocus(force = true)
                    kbSheet?.hide()
                    hideIme(rootView)
                    CopyTip.showText(ctx, "评论已发出")
                    // 滚回顶部那一下会让 composerIdle 关一下再开，输入条跟着闪两下；
                    // 锁 1.2 秒等它彻底安顿好再放回来
                    DouyinWork.scope.launch {
                        kotlinx.coroutines.delay(1200)
                        hideComposer = false
                    }
                }
                .onFailure { e ->
                    CopyTip.showText(ctx, e.message?.take(40) ?: "评论没发出去")
                    hideComposer = false
                }
            sending = false
        }
    }

    suspend fun load(more: Boolean, maxRounds: Int = 3) {
        val w = web
        if (w == null) {
            err = "签名页还没好，评论拉不到"
            loading = false
            return
        }
        if (loading) return
        loading = true
        if (!more) { cursor = 0; hasMore = true }
        // 一进来就一次拉够 3 页（60 条），别让用户点开评论区只看到十几条
        var rounds = 0
        try {
            while (true) {
                val page = DouyinApi.comments(w, post.id, if (rounds == 0 && !more) 0 else cursor, 20)
                val base = list
                val fresh = page.list.filter { n -> base.none { it.id == n.id } }
                list = base + fresh
                // 回来的这一页是空的、但服务端说还有：游标没往前挪就按条数往后推一格，
                // 别把「这页空」当成「到底了」—— 以前正是这样半路停住，用户看到的就是
                // 「划到一部分就没了」
                val nextCursor = if (page.cursor > cursor) page.cursor else cursor + page.list.size
                cursor = nextCursor
                hasMore = page.hasMore && page.list.isNotEmpty()
                com.lihuan.bili.data.DebugLog.log(
                    "CM",
                    "评论 more=$more 回来=${page.list.size} 游标=$cursor 还有更多=$hasMore 累计=${list.size}",
                )
                err = null
                rounds++
                // 下滑时一次补两页，比一页一页等快；首屏 3 页先铺满
                if (rounds >= maxRounds || !hasMore) break
                if (page.list.isEmpty() && fresh.isEmpty()) break
            }
        } catch (t: Throwable) {
            if (!DouyinWork.isCancel(t)) err = t.message?.take(60) ?: "评论没拉到"
        }
        loading = false
        // 拉到就存盘：下次点开这条视频直接秒出
        if (list.isNotEmpty()) {
            com.lihuan.bili.data.DyCache.putComments(
                com.lihuan.bili.data.DyCache.kComments(post.id, 0), list, cursor, hasMore,
            )
        }
    }

    LaunchedEffect(post.id) {
        val ck = com.lihuan.bili.data.DyCache.kComments(post.id, 0)
        // 缓存还新鲜：直接用上次那批，一次接口都不发（用户要的「第二次进来很快」）
        if (list.isNotEmpty() && com.lihuan.bili.data.DyCache.fresh(ck, com.lihuan.bili.data.DyCache.TTL_COMMENTS)) {
            com.lihuan.bili.data.DebugLog.log("CM", "评论走缓存 ${list.size} 条，不发请求")
            return@LaunchedEffect
        }
        // 先铺三页，让用户马上有东西看（60 条）
        load(false, 3)
        // ★ 25.03：不再在后台一路补到 400 条。
        // 25.02 的日志里，人只是上下滑、根本没开评论区，评论接口也在一条接一条地拉
        // （一条视频 5~6 次、每次 60~95KB，热评视频更多），移动网络上纯属白烧流量。
        // 往下滑到底时列表自己会继续拉（见下面 tail 那个 LaunchedEffect），够用就行
    }

    val sorted = remember(list, sort) {
        if (sort == 0) list.sortedByDescending { likesOf(it.likes) }
        else list.sortedByDescending { it.createdAt }
    }

    // ★ 24.67：评论面板改成「列表铺满 + 输入框悬浮」。
    // 以前输入框是列表下面的一格固定布局：键盘一弹，要么它被压在键盘后面（24.65/24.66
    // 用户说的「还是被挡住」），要么把评论列表挤成一条缝。现在照 B 站评论区那套：
    // 列表占满整块面板（内容底部留出输入框的高度），输入框单独浮在最下面；
    // 往下滑看评论时它自动收起来，手一停再浮回来
    val listState = rememberLazyListState()
    // ★ 24.68：发完自己的评论滚回顶部（列表还没重排时先等一帧）
    LaunchedEffect(jumpTop) {
        if (jumpTop <= 0 || sorted.isEmpty()) return@LaunchedEffect
        kotlinx.coroutines.delay(60)
        runCatching { listState.animateScrollToItem(0) }
    }
    val scrolling by remember { derivedStateOf { listState.isScrollInProgress } }
    var composerIdle by remember(post.id) { mutableStateOf(true) }
    LaunchedEffect(scrolling) {
        if (scrolling) {
            composerIdle = false
        } else {
            kotlinx.coroutines.delay(450)
            composerIdle = true
        }
    }
    // 正在打字 / 回复某人 / 表情面板开着 / 正在发 —— 输入框必须一直在，不许躲
    val composerPinned = draft.isNotEmpty() || replyTo != null || showEmoji || sending
    // ★ 24.69：评论 id → 作者名。楼中楼里「回复的是谁」只能靠这个反查出来
    val userOf = remember(list, opened) {
        val m = HashMap<String, String>(list.size + 32)
        list.forEach { if (it.id.isNotBlank()) m[it.id] = it.user }
        opened.values.forEach { rs0 ->
            rs0.forEach { if (it.id.isNotBlank()) m[it.id] = it.user }
        }
        m
    }
    // 面板一开就把自己的头像/昵称从页面扒一次，扒到就存盘，之后本地那条评论用它
    LaunchedEffect(post.id) {
        val w = web ?: return@LaunchedEffect
        runCatching { DouyinApi.refreshMe(w) }
    }
    // ★ 25.18：回到 1.2 秒再预热。0.6 秒那版会在 feed 自己还在用这只 WebView 的时候插进去导航，
    // 两边抢页面，楼中楼反而展不出来。这点提前量换不来体感，稳比快重要
    LaunchedEffect(post.id, list.isNotEmpty(), opening) {
        if (list.isEmpty() || opening != null) return@LaunchedEffect
        val w = web ?: return@LaunchedEffect
        kotlinx.coroutines.delay(1200)
        if (opening != null) return@LaunchedEffect
        runCatching { DouyinApi.warmReplyPage(w, post.id) }
    }

    Box(
        modifier
            .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
            .background(DyColors.bg),
    ) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 10.dp).padding(top = 12.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                if (post.comments.isBlank()) "${list.size} 条评论" else "${post.comments} 条评论",
                style = AppText.normal(13.5f).copy(color = dyInk(0.93f)),
            )
            Spacer(Modifier.weight(1f))
            SortChip("最热", sort == 0) { sort = 0 }
            Spacer(Modifier.width(6.dp))
            SortChip("最新", sort == 1) { sort = 1 }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.size(30.dp).clip(CircleShape).clickable(onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                AppIcon(Icons.Rounded.Close, tint = dyInk(0.80f), size = 17.dp)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(dyInk(0.08f)))
        if (loading && list.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                BasicText("正在拉评论…", style = AppText.normal(12f).copy(color = dyInk(0.60f)))
            }
        } else if (list.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                BasicText(err ?: "还没有评论", style = AppText.normal(12f).copy(color = dyInk(0.65f)))
            }
        } else {
            val tail by remember { derivedStateOf { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 } }
            LaunchedEffect(tail, hasMore, loading) {
                if (hasMore && !loading && tail >= sorted.size - 6) load(true)
            }
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f),
                state = listState,
                // 最后一条也要能滑到悬浮输入框上面去，不然永远被它压着看不全
                contentPadding = PaddingValues(bottom = 84.dp),
            ) {
                itemsIndexed(sorted, key = { _, c -> c.id }) { idx, c ->
                    CommentRow(
                        c = c,
                        replies = opened[c.id],
                        expanded = opened.containsKey(c.id),
                        loadingReplies = opening == c.id,
                        onOpenReplies = {
                            val inline = c.replies
                            val rk = com.lihuan.bili.data.DyCache.kReplies(post.id, c.id)
                            val saved = com.lihuan.bili.data.DyCache.replies(rk)
                            // 先摆能立刻摆的：接口顺带回来的那几条 + 上次存下来的整份
                            val now = ((saved ?: emptyList()) + inline).distinctBy { it.id }
                            if (now.isNotEmpty()) opened = opened + (c.id to now)
                            // 上次已经拉全过（或缓存还新鲜），这次一个请求都不发
                            val enough = now.size >= c.replyCount && c.replyCount > 0
                            val freshRp = com.lihuan.bili.data.DyCache.fresh(rk, com.lihuan.bili.data.DyCache.TTL_REPLIES)
                            val w = web
                            if (w == null || enough || freshRp) {
                                opening = null
                                return@CommentRow
                            }
                            opening = c.id
                            DouyinWork.scope.launch {
                                runCatching { DouyinApi.replies(w, post.id, c.id, 0, 30, c.replyCount, c.text, c.user, idx) }
                                    .onSuccess { page ->
                                        val all = (now + page.list).distinctBy { it.id }
                                        opened = opened + (c.id to all)
                                        if (all.isNotEmpty()) com.lihuan.bili.data.DyCache.putReplies(rk, all)
                                    }
                                    .onFailure {
                                        opened = opened + (c.id to now)
                                    }
                                opening = null
                            }
                        },
                        onReply = { replyTo = c },
                        replyNameOf = { id -> userOf[id].orEmpty() },
                    )
                }
                // 不再放「加载更多评论」这类要点的入口：滑到底自动接着拉，
                // 拉不动了就地停住，不占地方也不打扰阅读
            }
        }
    }
        // 悬浮输入框：贴面板底边浮着；键盘弹起时抬到键盘上沿
        // ★ 24.69：不再用 AnimatedVisibility 包着。它「退出」时会把整棵子树（连同
        // BasicTextField 和它的焦点节点）从组合里拆掉，发完评论列表一滚、输入条一收一放，
        // 输入框就被重建一次，键盘跟着又弹一下 —— 用户说的「评论完键盘弹两次」。
        // 现在始终在组合里，只靠位移 + 透明度做进出；藏起来时整块被推到屏幕外，不会挡点击。
        val composerShown = (composerPinned || composerIdle) && !hideComposer
        val composerSlide by androidx.compose.animation.core.animateFloatAsState(
            targetValue = if (composerShown) 0f else 1f,
            animationSpec = androidx.compose.animation.core.tween(durationMillis = 180),
            label = "dyComposerSlide",
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(bottom = rememberKeyboardHeight())
                .graphicsLayer {
                    translationY = size.height * composerSlide
                    alpha = 1f - composerSlide
                },
        ) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp))
                .background(DyColors.bg),
        ) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(dyInk(0.08f)))
            replyTo?.let { r ->
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        "回复 @" + r.user.ifBlank { "抖音用户" },
                        style = AppText.normal(11f).copy(color = dyInk(0.60f)),
                        modifier = Modifier.weight(1f),
                    )
                    BasicText(
                        "取消",
                        style = AppText.normal(11f).copy(color = DyColors.link),
                        modifier = Modifier.clickable { replyTo = null }.padding(horizontal = 6.dp),
                    )
                }
            }
            // ★ 24.68：选好的图挂在输入框上方，点一下撤掉
            if (pickedUri != null) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 14.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FeedImage(
                        pickedUri.toString(),
                        Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)),
                        RoundedCornerShape(8.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    BasicText(
                        "取消这张图",
                        style = AppText.normal(11f).copy(color = DyColors.link),
                        modifier = Modifier
                            .clickable { pickedB64 = ""; pickedUri = null }
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                    )
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // ★ 24.65：表情按钮。点开在下面铺一排 emoji，点一个就插进正文
                // ★ 24.66：表情面板和键盘二选一 —— 点表情就把键盘收起来，
                // 点输入框就把表情面板收起。两个同时占着，面板里能留给评论列表的地方就没了
                val kb = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
                Box(
                    Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(if (showEmoji) dyInk(0.20f) else dyInk(0.08f))
                        .clickable {
                            showEmoji = !showEmoji
                            if (showEmoji) kb?.hide()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        if (showEmoji) "⌨" else "☺",
                        style = AppText.normal(16f).copy(color = dyInk(0.95f)),
                    )
                }
                Spacer(Modifier.width(6.dp))
                // ★ 24.68：发图。从相册选一张，缩略图挂在输入框上面，点 × 撤掉
                Box(
                    Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(if (pickedB64.isNotEmpty()) dyInk(0.20f) else dyInk(0.08f))
                        .clickable { picker.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText("🖼", style = AppText.normal(14f).copy(color = dyInk(0.95f)))
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(50))
                        .background(dyInk(0.12f))
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                ) {
                    if (draft.isEmpty()) {
                        BasicText(
                            if (replyTo == null) "说点什么…" else "回复 @" + (replyTo?.user ?: ""),
                            style = AppText.normal(12.5f).copy(color = dyInk(0.40f)),
                        )
                    }
                    BasicTextField(
                        value = draft,
                        onValueChange = { draft = it.take(200) },
                        textStyle = AppText.normal(12.5f).copy(color = dyInk(0.95f)),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(Color(0xFF3B82F6)),
                        maxLines = 3,
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { if (it.isFocused) showEmoji = false },
                    )
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (sending || (draft.isBlank() && pickedB64.isEmpty())) dyInk(0.12f)
                            else Color(0xFF3B82F6)
                        )
                        .clickable(enabled = !sending && (draft.isNotBlank() || pickedB64.isNotEmpty())) { send() }
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                ) {
                    BasicText(
                        if (sending) "发…" else "发送",
                        style = AppText.normal(12f).copy(
                            color = if (sending || (draft.isBlank() && pickedB64.isEmpty())) dyInk(0.40f)
                            else Color.White
                        ),
                    )
                }
            }
            // ★ 24.65：表情面板（点一个插到正文尾部）
            if (showEmoji) {
                val emojis = listOf(
                    "😀", "😂", "🥰", "😍", "🤣", "😊", "😭", "😅",
                    "🙈", "👍", "👏", "🔥", "❤️", "🎉", "💯", "🥺",
                    "😳", "🤔", "😴", "🙏", "✨", "🌹", "😎", "🤝",
                )
                Column(
                    Modifier.fillMaxWidth()
                        .padding(start = 14.dp, end = 12.dp, bottom = 10.dp),
                ) {
                    emojis.chunked(8).forEach { line ->
                        Row(Modifier.fillMaxWidth()) {
                            line.forEach { e ->
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .height(36.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            if (draft.length + e.length <= 200) draft = draft + e
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    BasicText(e, style = AppText.normal(20f))
                                }
                            }
                        }
                    }
                }
            }
        }
        }
    }
}

/**
 * ★ 24.69：收键盘。clearFocus + KeyboardController.hide() 在这台机子上偶尔只收一半
 * （收下去又弹回来一次），所以再直接找 IMM 把窗口关一次，两条路都走。
 */
private fun hideIme(view: android.view.View) {
    runCatching {
        val imm = view.context.getSystemService(android.content.Context.INPUT_METHOD_SERVICE)
            as? android.view.inputmethod.InputMethodManager
        imm?.hideSoftInputFromWindow(view.windowToken, 0)
    }
}

/**
 * ★ 24.67：真实键盘高度。不能只信 Compose 的 ime insets —— 这台机子上它报得比实际矮
 * （录屏里键盘实际盖住约 190dp，insets 只报 121dp，输入框正好被压在键盘后面）。
 * 再拿「窗口可见区底边到根视图底边」的距离兜一次，两个取大的，谁准用谁。
 */
@Composable
private fun rememberKeyboardHeight(): Dp {
    val view = LocalView.current
    val density = LocalDensity.current
    val insetIme = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
    var realPx by remember { mutableStateOf(0) }
    DisposableEffect(view) {
        val vto = view.viewTreeObserver
        val listener = android.view.ViewTreeObserver.OnGlobalLayoutListener {
            val r = android.graphics.Rect()
            view.getWindowVisibleDisplayFrame(r)
            val vh = view.rootView.height
            if (vh > 0) realPx = (vh - r.bottom).coerceAtLeast(0)
        }
        vto.addOnGlobalLayoutListener(listener)
        onDispose { if (vto.isAlive) vto.removeOnGlobalLayoutListener(listener) }
    }
    val realDp = with(density) { realPx.toDp() }
    return if (realDp > insetIme) realDp else insetIme
}

@Composable
private fun SortChip(text: String, on: Boolean, onClick: () -> Unit) {    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (on) dyInk(0.20f) else dyInk(0.06f))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        BasicText(
            text,
            style = AppText.normal(11.5f).copy(color = if (on) dyInk(0.95f) else dyInk(0.54f)),
        )
    }
}

/**
 * ★ 24.69：评论头像。抖音那边没给出自己账号的头像时（刚发出去的那条本地评论），
 * 原来 avatar="" 会被画成一个白色空圆 —— 用户截图里圈的就是它。
 * 现在没地址就画一个带首字的色块，不会再出现白圈。
 */
@Composable
private fun DyCommentAvatar(c: DouyinApi.Comment, size: Dp = 32.dp) {
    val url = c.avatar.trim()
    if (url.isNotEmpty()) {
        FeedImage(url, Modifier.size(size).clip(CircleShape), shape = CircleShape, showShimmer = false)
    } else {
        val name = c.user.ifBlank { "抖" }
        // 按名字取色：同一个人每次都是同一个颜色
        val colors = listOf(
            0xFF4E7CF6, 0xFFE05B4C, 0xFF2FA36B,
            0xFF9A5BD6, 0xFFD98A2B, 0xFF2C9BB5,
        )
        val bg = colors[(name.hashCode() and 0x7FFFFFFF) % colors.size]
        Box(
            Modifier.size(size).clip(CircleShape).background(Color(bg)),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(
                name.take(1),
                style = AppText.normal(size.value * 0.44f).copy(color = Color.White),
            )
        }
    }
}

@Composable
private fun CommentRow(
    c: DouyinApi.Comment,
    replies: List<DouyinApi.Comment>?,
    expanded: Boolean,
    loadingReplies: Boolean,
    onOpenReplies: () -> Unit,
    onReply: () -> Unit = {},
    /** ★ 24.69：按评论 id 查作者名，楼中楼里要写「A 回复 B」 */
    replyNameOf: (String) -> String = { "" },
) {
    val clip = androidx.compose.ui.platform.LocalClipboardManager.current
    val ctx2 = LocalContext.current
    // 长按整条 = 弹「复制全部 / 自由复制」两个选项；文字区域里长按仍然交给 SelectionContainer，
    // 可以自由选词、只复制半句
    var copyMenu by remember(c.id) { mutableStateOf(false) }
    var freeSel by remember(c.id) { mutableStateOf(false) }
    fun copyAll() {
        val body = c.text.trim()
        if (body.isBlank() && c.image.isBlank()) return
        val line = (c.user.ifBlank { "抖音用户" } + "：" + body).trim()
        runCatching { clip.setText(AnnotatedString(line)) }
        CopyTip.showText(ctx2, "已复制这条评论")
    }
    // ★ 24.87：长按不再直接复制，先弹菜单：复制全部 / 自由复制
    if (copyMenu) {
        Dialog(onDismissRequest = { copyMenu = false }) {
            Column(
                Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (com.lihuan.bili.ui.theme.AppColors.isDark) Color(0xFF232326) else Color.White)
                    .padding(vertical = 6.dp),
            ) {
                BasicText(
                    "复制全部",
                    style = AppText.normal(14.5f).copy(color = dyInk(0.92f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            copyMenu = false
                            copyAll()
                        }
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                )
                Box(Modifier.fillMaxWidth().height(0.6.dp).background(dyInk(0.10f)))
                BasicText(
                    "自由复制",
                    style = AppText.normal(14.5f).copy(color = dyInk(0.92f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            copyMenu = false
                            freeSel = true
                        }
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                )
            }
        }
    }
    // 自由复制：整段文字放出来，自己拖着选，选完点系统的「复制」
    if (freeSel) {
        Dialog(
            onDismissRequest = { freeSel = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0x66000000))
                    .clickable { freeSel = false },
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 22.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (com.lihuan.bili.ui.theme.AppColors.isDark) Color(0xFF232326) else Color.White)
                        .clickable { }
                        .padding(18.dp),
                ) {
                    BasicText(
                        "长按选中要复制的文字",
                        style = AppText.normal(11.5f).copy(color = dyInk(0.50f)),
                    )
                    Spacer(Modifier.height(10.dp))
                    Box(Modifier.heightIn(max = 420.dp)) {
                        SelectionContainer {
                            BasicText(
                                c.text,
                                style = AppText.normal(14.5f).copy(color = dyInk(0.92f)),
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        BasicText(
                            "关闭",
                            style = AppText.normal(13.5f).copy(color = dyInk(0.86f)),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { freeSel = false }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }
    }
    // ★ 25.22：评论区改成卡片式，整体向我们自己的风格靠（圆角 16、浅底、卡片之间留缝），
    // 字号也从 12 / 13.5 抬到 13 / 15 —— 原来是论坛那种「一行挨一行」的密排，
    // 在手机上看着又小又挤
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(dyInk(0.05f))
            .pointerInput(c.id) {
                detectTapGestures(onLongPress = { copyMenu = true })
            }
            .padding(horizontal = 12.dp, vertical = 12.dp),
    ) {
        DyCommentAvatar(c)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            BasicText(
                c.user.ifBlank { "抖音用户" },
                style = AppText.normal(13f).copy(color = dyInk(0.62f)),
            )
            Spacer(Modifier.height(5.dp))
            // ★ 24.69：正文包一层 SelectionContainer —— 长按可以自由选词/选段，
            // 用系统的复制菜单只复制想要的那一句（用户要的「自由复制」）
            SelectionContainer {
                EmoteText(c, 15f)
            }
            if (c.image.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                // 评论图按原图比例铺，尺寸给够（图片地址优先原图，不是缩略图）
                val iw = c.imgW.takeIf { it > 0 } ?: 4
                val ih = c.imgH.takeIf { it > 0 } ?: 3
                val boxH = (260f * ih / iw).coerceIn(110f, 420f)
                // 点开看大图：评论里的图都缩到 260dp 宽，字和图上的字根本看不清
                var zoom by remember(c.id) { mutableStateOf(false) }
                FeedImage(
                    c.image,
                    Modifier
                        .width(260.dp)
                        .height(boxH.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { zoom = true },
                    shape = RoundedCornerShape(8.dp),
                    contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                    showShimmer = false,
                    sharp = true,
                    // 底色透明：原来是主题那层浅灰，等比缩放留出的那一圈就成了「白边」
                    placeholder = Color(0x00000000),
                )
                if (zoom) {
                    Dialog(
                        onDismissRequest = { zoom = false },
                        properties = DialogProperties(usePlatformDefaultWidth = false),
                    ) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .background(Color(0xF2000000))
                                .clickable { zoom = false },
                            contentAlignment = Alignment.Center,
                        ) {
                            FeedImage(
                                c.image,
                                Modifier.fillMaxWidth().padding(6.dp),
                                shape = RoundedCornerShape(4.dp),
                                contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                                showShimmer = false,
                                sharp = true,
                                placeholder = Color(0x00000000),
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val t = commentTime(c.createdAt)
                if (t.isNotBlank()) {
                    BasicText(t, style = AppText.normal(11.5f).copy(color = dyInk(0.50f)))
                    Spacer(Modifier.width(12.dp))
                }
                BasicText(
                    "赞 " + c.likes.ifBlank { "0" },
                    style = AppText.normal(11.5f).copy(color = dyInk(0.50f)),
                )
                Spacer(Modifier.width(14.dp))
                BasicText(
                    "回复",
                    style = AppText.normal(11.5f).copy(color = dyInk(0.80f)),
                    modifier = Modifier.clickable(onClick = onReply).padding(vertical = 2.dp),
                )
                // ★ 24.69：整条一键复制（连作者名一起），长按文字则是自由选词
                Spacer(Modifier.width(14.dp))
                BasicText(
                    "复制",
                    style = AppText.normal(11.5f).copy(color = dyInk(0.60f)),
                    modifier = Modifier
                        .clickable { copyAll() }
                        .padding(vertical = 2.dp),
                )
                if (c.replyCount > 0) {
                    Spacer(Modifier.width(12.dp))
                    // 接口顺带回来的那几条不用点就已经摆在下面了，这里给的是「看全部」
                    val shownNow = (replies ?: c.replies).size
                    BasicText(
                        when {
                            loadingReplies -> "正在拉回复…"
                            shownNow > 0 && shownNow < c.replyCount -> "看全部 ${c.replyCount} 条回复"
                            shownNow >= c.replyCount -> "共 ${c.replyCount} 条回复"
                            else -> "展开 ${c.replyCount} 条回复"
                        },
                        style = AppText.normal(12f).copy(color = DyColors.link),
                        modifier = Modifier.clickable(onClick = onOpenReplies),
                    )
                }
            }
            // 楼中楼：不用点也先把接口顺带回来的那几条铺出来（用户说「楼中楼不显示」，
            // 就是以前非要点了才摆，而点下去那条接口又常年被风控挡掉）
            val rs = replies ?: c.replies
            rs.forEach { r ->
                // ★ 24.69：楼中楼原来只有「头像 + 名字 + 正文」，看着分不清谁回谁。
                // 现在按 replyTo 把被回复的人找出来，写成「A 回复 @B」，整块再往右缩一点、
                // 加个浅底色气泡，层级一眼能看出来
                val targetName = when {
                    r.replyTo.isBlank() || r.replyTo == c.id -> c.user.ifBlank { "抖音用户" }
                    else -> replyNameOf(r.replyTo)
                }
                Row(
                    Modifier
                        .padding(top = 8.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(dyInk(0.07f))
                        .pointerInput(r.id) {
                            detectTapGestures(
                                onLongPress = {
                                    val line = (
                                        r.user.ifBlank { "抖音用户" } +
                                            if (targetName.isNotBlank()) " 回复 @" + targetName else ""
                                        ) + "：" + r.text.trim()
                                    runCatching { clip.setText(AnnotatedString(line)) }
                                    CopyTip.showText(ctx2, "已复制这条回复")
                                },
                            )
                        }
                        .padding(horizontal = 9.dp, vertical = 8.dp),
                ) {
                    DyCommentAvatar(r, 26.dp)
                    Spacer(Modifier.width(9.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BasicText(
                                r.user.ifBlank { "抖音用户" },
                                style = AppText.normal(12f).copy(color = dyInk(0.72f)),
                            )
                            if (targetName.isNotBlank()) {
                                Spacer(Modifier.width(4.dp))
                                BasicText(
                                    "回复",
                                    style = AppText.normal(11.5f).copy(color = dyInk(0.45f)),
                                )
                                Spacer(Modifier.width(4.dp))
                                BasicText(
                                    "@" + targetName,
                                    style = AppText.normal(11.5f).copy(color = DyColors.link),
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        // ★ 24.65：楼中楼原来只写 r.text，[表情] 段和图片全丢了。
                        // 现在跟主评论走同一套：表情按 Emote 渲染，图按原比例摆，点了能放大
                        SelectionContainer { EmoteText(r, 13.5f) }
                        if (r.image.isNotBlank()) {
                            Spacer(Modifier.height(5.dp))
                            var rZoom by remember(r.id) { mutableStateOf(false) }
                            val rw = r.imgW.takeIf { it > 0 } ?: 4
                            val rh = r.imgH.takeIf { it > 0 } ?: 3
                            val rH = (210f * rh / rw).coerceIn(90f, 330f)
                            FeedImage(
                                r.image,
                                Modifier
                                    .width(210.dp)
                                    .height(rH.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { rZoom = true },
                                shape = RoundedCornerShape(8.dp),
                                contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                                showShimmer = false,
                                sharp = true,
                                placeholder = Color(0x00000000),
                            )
                            if (rZoom) {
                                Dialog(
                                    onDismissRequest = { rZoom = false },
                                    properties = DialogProperties(usePlatformDefaultWidth = false),
                                ) {
                                    Box(
                                        Modifier
                                            .fillMaxSize()
                                            .background(Color(0xF2000000))
                                            .clickable { rZoom = false },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        FeedImage(
                                            r.image,
                                            Modifier.fillMaxWidth().padding(6.dp),
                                            shape = RoundedCornerShape(4.dp),
                                            contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                                            showShimmer = false,
                                            sharp = true,
                                            placeholder = Color(0x00000000),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            // 楼中楼接口常年返回空：能摆出来的就只有主列表带回来的那几条，
            // 缺多少就明写多少，不再用弹窗把正文盖住（只在用户点过「看全部」后才提示）
            val shown = rs.size
            if (expanded && shown < c.replyCount) {
                val miss = c.replyCount - shown
                BasicText(
                    if (shown == 0) "这 $miss 条回复没取到，可以在抖音 App 里看"
                    else "已取到 $shown 条，其余 $miss 条网页一次只放几条，再点一次「展开」能接着拿",
                    style = AppText.normal(10.5f).copy(color = dyInk(0.35f)),
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

/** 抖音登录：弹一个网页，用户在里扫码，扫完点「完成」回来就能刷 */
@Composable
internal fun DouyinLoginDialog(onClose: () -> Unit, onCancel: () -> Unit) {
    // 登录窗一旦关掉就立刻把 Cookie 落盘并留快照；会话级 Cookie 不会因为进程回收丢掉
    DisposableEffect(Unit) {
        onDispose { runCatching { com.lihuan.bili.data.DouyinSign.persistCookies() } }
    }
    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(Modifier.fillMaxSize().background(DyColors.page)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText("登录抖音", style = AppText.normal(13f).copy(color = dyInk(0.93f)))
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(dyInk(0.20f))
                        .clickable(onClick = onCancel)
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                ) {
                    BasicText("取消", style = AppText.normal(11.5f).copy(color = dyInk(0.93f)))
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xFF2F8FFF))
                        .clickable(onClick = onClose)
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                ) {
                    BasicText("完成", style = AppText.normal(11.5f).copy(color = Color.White))
                }
            }
            BasicText(
                "用抖音 App 扫下面的二维码，扫完点右上角「完成」",
                style = AppText.normal(11f).copy(color = dyInk(0.60f)),
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp),
            )
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { c ->
                    android.webkit.WebView(c).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.userAgentString = DouyinSign.DESKTOP_UA
                        loadUrl("https://www.douyin.com/")
                    }
                },
            )
        }
    }
}







/**
 * 抖音分享面板：微信好友 / 朋友圈 / QQ / QQ空间 / 复制链接。
 *
 * 以前点分享只是把链接塞进剪贴板，用户还得自己去微信粘贴。这里直接发 ACTION_SEND，
 * 指名给微信 / QQ 的包，点一下就跳到那个 App 的「发给谁」页面。
 * 对方没装、或者那版不支持纯文字分享，就退回系统分享面板，不会什么都不发生。
 */
@Composable
internal fun DyShareSheet(post: DouyinApi.Post, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val url = "https://www.douyin.com/video/${post.id}"
    val text = (if (post.title.isBlank()) "分享一条抖音视频" else post.title) + "\n" + url
    // ★ 24.85：封面卡片。点一下现场合成「封面 + 标题 + 作者 + 二维码」的图，
    // 走系统分享当图片发出去 —— 微信/朋友圈/QQ 都能直接看到封面，比纯文字链接体面。
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var cardBusy by remember { mutableStateOf(false) }

    // ★ 25.43：照官方那条「分享给」—— 面板顶上先摆一排抖音私信会话头像，
    // 点谁就把这条视频的标题 + 链接发到那一路私信里（走签名页打开会话再发）。
    var convs by remember { mutableStateOf(emptyList<DouyinApi.DyChat>()) }
    var convLoading by remember { mutableStateOf(true) }
    var convTip by remember { mutableStateOf("") }
    // ★ 25.49.2：照官方那套「选中好友 → 下面写一句话 → 点发送」。
    // 以前点头像就直接把链接甩出去，连句「哈哈」都加不上。
    var picked by remember { mutableStateOf<DouyinApi.DyChat?>(null) }
    var msg by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var sentTo by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        // ★ 25.49.4：上一次读到的会话先直接摆出来 —— 面板一开就有「分享给」那排，
        // 不再先空着白等一趟导航
        if (convs.isEmpty() && DouyinApi.imCache.isNotEmpty()) {
            convs = DouyinApi.imCache.filter { it.name.isNotBlank() }
            convLoading = false
        }
        val w = DouyinCache.web
        if (w == null) {
            convLoading = false
            convTip = "签名页还没好，先刷新一下抖音"
            return@LaunchedEffect
        }
        // ★ 25.49.4：先只要首屏（快），面板马上有东西；再后台往下滚几屏把剩下的会话补齐。
        // 以前不管三七二十一先滚 3 屏，第一次打开分享面板要干等两秒。
        val first = runCatching { DouyinApi.imSessions(w, deep = false) }
            .getOrDefault(emptyList())
            .filter { it.name.isNotBlank() }
        if (first.isNotEmpty()) {
            convs = first
            convLoading = false
        }
        val all = runCatching { DouyinApi.imSessions(w, deep = true) }
            .getOrDefault(emptyList())
            .filter { it.name.isNotBlank() }
        if (all.isNotEmpty()) convs = all
        if (convs.isEmpty()) convTip = "没读到私信会话"
        convLoading = false
    }
    fun shareTo(c: DouyinApi.DyChat, note: String) {
        val w = DouyinCache.web ?: return
        if (sending) return
        sending = true
        scope.launch {
            convTip = ""
            val t0 = System.currentTimeMillis()
            val opened = runCatching { DouyinApi.chatOpen(w, c.name) }.getOrDefault(false)
            // ★ 25.49.4：以前是死等 900ms。现在每 120ms 探一次输入框出来没有，
            // 一出来立刻发 —— 用户要的「速度快一点」主要就卡在这段死等上
            var ready = false
            for (k in 0 until 12) {
                ready = runCatching { DouyinApi.hasInput(w) }.getOrDefault(false)
                if (ready) break
                kotlinx.coroutines.delay(120)
            }
            // 先把自己那句话发出去，再单独发链接（网页输入框一次只吃一行）
            var noteOk = true
            if (note.isNotBlank()) {
                noteOk = runCatching { DouyinApi.chatSend(w, note.trim()) }.getOrDefault(false)
                if (noteOk) kotlinx.coroutines.delay(500)
            }
            val sent = runCatching { DouyinApi.chatSend(w, url) }.getOrDefault(false)
            com.lihuan.bili.data.DebugLog.log(
                "IM",
                "分享发送 会话=${c.name} 打开=$opened 输入框=$ready 发出=$sent 用时=${System.currentTimeMillis() - t0}ms",
            )
            // ★ 25.48：发出去以后本地先记一条。网页那边我们发的是纯网址消息，
            // DOM 里经常只渲染出一个时间行、正文读不回来，进会话就是一片空白。
            // 先在缓存里垫上这两条（自己那句话 + 链接卡），进聊天页立刻能看到、能点开播。
            if (sent) {
                runCatching {
                    if (note.isNotBlank() && noteOk) {
                        DouyinApi.DyChatCache.append(
                            c.name,
                            DouyinApi.DyMsgLine(text = note.trim(), mine = true, time = "刚刚", avatar = ""),
                        )
                    }
                    DouyinApi.DyChatCache.append(
                        c.name,
                        DouyinApi.DyMsgLine(
                            text = url,
                            mine = true,
                            time = "刚刚",
                            avatar = "",
                            link = url,
                        ),
                    )
                }
                msg = ""
                picked = null
                sentTo = c.name
            } else {
                convTip = if (opened) "打开了和 ${c.name} 的会话，但消息没发出去"
                else "没打开 ${c.name} 的会话，去消息页点一次再回来"
            }
            sending = false
        }
    }

    fun shareCard() {
        if (cardBusy) return
        cardBusy = true
        scope.launch {
            val f = DyShareCard.build(ctx, post)
            cardBusy = false
            if (f == null) {
                Toast.makeText(ctx, "封面卡片没生成出来，稍后再试", Toast.LENGTH_SHORT).show()
            } else {
                DyShareCard.share(ctx, f, DyShareCard.caption(post))
                onClose()
            }
        }
    }

    fun sendTo(pkg: String?, comp: android.content.ComponentName?, image: Boolean) {
        val base = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = if (image) "image/*" else "text/plain"
            putExtra(android.content.Intent.EXTRA_TEXT, text)
            putExtra(android.content.Intent.EXTRA_SUBJECT, post.title)
            addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (comp != null) base.component = comp
        if (pkg != null) base.setPackage(pkg)
        val ok = pkg != null && runCatching { base.resolveActivity(ctx.packageManager) != null }
            .getOrDefault(false)
        if (ok) {
            runCatching { ctx.startActivity(base) }
        } else {
            // 没装 / 这版不认纯文字：退回系统分享，至少能选到任何一个已装的 App
            val plain = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(android.content.Intent.EXTRA_TEXT, text)
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching {
                ctx.startActivity(
                    android.content.Intent.createChooser(plain, "分享到")
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
        onClose()
    }

    fun copyLink() {
        runCatching {
            val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                as? android.content.ClipboardManager
            cm?.setPrimaryClip(android.content.ClipData.newPlainText("抖音", url))
        }
        CopyTip.show(ctx)
        onClose()
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().background(Color(0x66000000)).clickable(onClick = onClose))
            Column(
                Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                    .background(DyColors.page)
                    // ★ 25.49.2：留言框要用键盘，面板跟着键盘抬起来；底部也让开手势条
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(top = 18.dp, bottom = 26.dp),
            ) {
            BasicText(
                "分享到",
                style = AppText.title(14.5f).copy(color = dyInk(0.95f)),
                modifier = Modifier.padding(horizontal = 18.dp),
            )
            Spacer(Modifier.height(4.dp))
            BasicText(
                post.title.take(40),
                style = AppText.normal(11.5f).copy(color = dyInk(0.54f)),
                maxLines = 2,
                modifier = Modifier.padding(horizontal = 18.dp),
            )
            Spacer(Modifier.height(16.dp))
            // ★ 25.43：分享给（抖音私信会话横排，和官方那张「分享给」一个样）
            if (convLoading || convs.isNotEmpty()) {
                BasicText(
                    "分享给",
                    style = AppText.title(12.5f).copy(color = dyInk(0.90f)),
                    modifier = Modifier.padding(horizontal = 18.dp),
                )
                Spacer(Modifier.height(8.dp))
                androidx.compose.foundation.lazy.LazyRow(
                    Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 14.dp),
                ) {
                    // ★ 25.49.4：会话还没到的时候先摆几个灰圆，面板不显得卡住
                    if (convs.isEmpty() && convLoading) {
                        repeat(6) {
                            item {
                                Column(
                                    Modifier.width(74.dp).padding(vertical = 4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Box(
                                        Modifier.size(50.dp).clip(CircleShape).background(DyColors.field),
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Box(
                                        Modifier.height(8.dp).width(40.dp)
                                            .clip(RoundedCornerShape(4.dp)).background(DyColors.field),
                                    )
                                }
                            }
                        }
                    }
                    items(convs.size) { i ->
                        val c = convs[i]
                        val on = picked?.name == c.name
                        Column(
                            Modifier
                                .width(74.dp)
                                .clickable { picked = if (on) null else c }
                                .padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(Modifier.size(58.dp), contentAlignment = Alignment.Center) {
                                Box(
                                    Modifier.size(50.dp).clip(CircleShape).background(DyColors.field),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (c.avatar.isNotBlank()) {
                                        FeedImage(c.avatar, Modifier.size(50.dp), shape = CircleShape, showShimmer = false)
                                    } else {
                                        BasicText(
                                            c.name.take(1),
                                            style = AppText.title(17f).copy(color = dyInk(0.8f)),
                                        )
                                    }
                                }
                                // ★ 25.49.2：选中的那个描一圈抖音红 + 右下角打勾（照官方那张）
                                if (on) {
                                    Box(
                                        Modifier
                                            .size(54.dp)
                                            .border(2.dp, Color(0xFFFE2C55), CircleShape),
                                    )
                                    Box(
                                        Modifier
                                            .align(Alignment.BottomEnd)
                                            .size(19.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFFFE2C55))
                                            .border(1.5.dp, Color.White, CircleShape),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        BasicText(
                                            "✓",
                                            style = AppText.normal(10f).copy(color = Color.White),
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(5.dp))
                            BasicText(
                                c.name,
                                style = AppText.normal(10.5f).copy(color = dyInk(0.72f), textAlign = TextAlign.Center),
                                maxLines = 1,
                            )
                        }
                    }
                }
                if (convTip.isNotBlank()) {
                    BasicText(
                        convTip,
                        style = AppText.normal(11f).copy(color = Color(0xFFFE2C55)),
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
                    )
                }
                // ★ 25.49.2：选中好友之后，这里跟官方一样能写一句话，右边带这条视频的缩略图
                val pc = picked
                if (pc != null) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .weight(1f)
                                .height(46.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(DyColors.field)
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (msg.isEmpty()) {
                                BasicText(
                                    "说点什么…",
                                    style = AppText.normal(12.5f).copy(color = dyInk(0.34f)),
                                )
                            }
                            androidx.compose.foundation.text.BasicTextField(
                                value = msg,
                                onValueChange = { msg = it.take(40) },
                                singleLine = true,
                                textStyle = AppText.normal(12.5f).copy(color = dyInk(0.92f)),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Box(
                            Modifier.size(46.dp).clip(RoundedCornerShape(8.dp)).background(DyColors.field),
                        ) {
                            if (post.cover.isNotBlank()) {
                                FeedImage(post.cover, Modifier.fillMaxSize(), showShimmer = false)
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (sending) Color(0xFF3A3C42) else Color(0xFFFE2C55))
                            .clickable(enabled = !sending) { shareTo(pc, msg) }
                            .padding(vertical = 13.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            if (sending) "正在发送…" else "➤ 发送",
                            style = AppText.title(14f).copy(color = Color.White),
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
            // 封面卡片：图 + 链接一起发
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (cardBusy) Color(0xFF3A3C42) else Color(0xFFFE2C55))
                    .clickable(onClick = { shareCard() })
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    if (cardBusy) "正在生成封面卡片…" else "生成封面卡片 · 图片和链接一起发",
                    style = AppText.title(13.5f).copy(color = Color.White),
                )
            }
            Spacer(Modifier.height(18.dp))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                ShareTarget("微信", Color(0xFF07C160), "微") {
                    sendTo("com.tencent.mm", null, false)
                }
                ShareTarget("朋友圈", Color(0xFF2AAE67), "圈") {
                    sendTo(
                        "com.tencent.mm",
                        android.content.ComponentName(
                            "com.tencent.mm",
                            "com.tencent.mm.ui.tools.ShareToTimeLineUI",
                        ),
                        true,
                    )
                }
                ShareTarget("QQ", Color(0xFF12B7F5), "Q") {
                    sendTo("com.tencent.mobileqq", null, false)
                }
                ShareTarget("QQ空间", Color(0xFFF5C242), "空") {
                    sendTo(
                        "com.tencent.mobileqq",
                        android.content.ComponentName(
                            "com.tencent.mobileqq",
                            "com.tencent.mobileqq.activity.JumpActivity",
                        ),
                        false,
                    )
                }
                ShareTarget("复制链接", Color(0xFF5A5C63), "链") { copyLink() }
                }
            }
        }
    }

    // ★ 25.49.2：发送成功单独弹一下，明确告诉用户「已经发出去了」
    if (sentTo.isNotBlank()) {
        LaunchedEffect(sentTo) {
            kotlinx.coroutines.delay(1_600)
            sentTo = ""
            onClose()
        }
        Dialog(onDismissRequest = { sentTo = "" }) {
            Column(
                Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White)
                    .padding(horizontal = 34.dp, vertical = 26.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(46.dp).clip(CircleShape).background(Color(0xFFFE2C55)),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText("✓", style = AppText.title(22f).copy(color = Color.White))
                }
                Spacer(Modifier.height(12.dp))
                BasicText(
                    "已发送给 $sentTo",
                    style = AppText.title(14f).copy(color = dyInk(0.92f)),
                )
            }
        }
    }
}

@Composable
private fun ShareTarget(label: String, bg: Color, glyph: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(50.dp)
                .clip(CircleShape)
                .background(bg)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(glyph, style = AppText.title(19f).copy(color = Color.White))
        }
        Spacer(Modifier.height(6.dp))
        BasicText(label, style = AppText.normal(11f).copy(color = dyInk(0.80f)))
    }
}


/**
 * 403 这类 HTTP 错误不重试。
 * media3 默认对同一条地址会连敲三次（间隔递增），抖音这种签名直链一旦 403 就永远 403，
 * 那三次重试纯属让用户多黑屏两秒、多条片子一起空转。
 */
internal class DyHttpErrorPolicy : androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy {
    override fun getRetryDelayMsFor(
        loadErrorInfo: androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo,
    ): Long {
        val e = loadErrorInfo.exception
        if (e is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException &&
            e.responseCode in 400..499
        ) {
            return androidx.media3.common.C.TIME_UNSET
        }
        // 其它类型（断网、超时）给一次短退避，再失败就交给上层换线路
        return if (loadErrorInfo.errorCount <= 1) 400L else androidx.media3.common.C.TIME_UNSET
    }

    override fun getMinimumLoadableRetryCount(dataType: Int): Int = 1

    override fun getFallbackSelectionFor(
        fallbackOptions: androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.FallbackOptions,
        loadErrorInfo: androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo,
    ): androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.FallbackSelection? = null
}


/**
 * 点赞数文本 → 数值：接口给的常是「7万」「1.2万」「948」这种。
 * 搜索结果的「最热」排序要靠它，不然字符串比大小就是乱的。
 */
internal fun likeNum(s: String): Long {
    val t = s.trim().replace("+", "").replace(",", "")
    if (t.isEmpty()) return 0L
    val mult = when {
        t.endsWith("万") || t.endsWith("w") || t.endsWith("W") -> 10_000.0
        t.endsWith("亿") -> 100_000_000.0
        else -> 1.0
    }
    val body = if (mult > 1.0) t.dropLast(1).trim() else t
    val num = body.toDoubleOrNull() ?: return 0L
    return (num * mult).toLong()
}
