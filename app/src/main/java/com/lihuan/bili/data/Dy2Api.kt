package com.lihuan.bili.data

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * 「抖新」分区（Dy2）的取数层。
 *
 * 一条铁律：**所有请求都在抖音自己的页面里发**。页面里那套 sdk-glue 会替我们现签
 * a_bogus、带 uifid、带 csrf，服务端认；我们在 Kotlin 这边手算签名、或者裸 fetch，
 * 一律被 Argus 挡住（表现是 200 + 空 body，或者干脆回一整页 HTML）。
 *
 * 页面只有**一只**，常驻，取数串行。以前每次进分区都新建、重新 load douyin.com，
 * 用户看到的就是「进分区要等三四秒」；现在退出去只把视图摘下来，再进来页面还是热的。
 */
object Dy2Api {

    const val HOST = "https://www.douyin.com"

    /** 桌面 Chrome UA：和 1280dp 视口配套，别再改回移动 UA */
    private const val PC_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    /** 当前那只取数页 */
    var web: WebView? = null
        private set

    /** ★ 25.63.44：楼中楼「点击法」上次整页导航的时刻 / 那条视频的 id（限流用） */
    @Volatile
    private var clickAt = 0L

    @Volatile
    private var clickAweme = ""

    /**
     * ★ 25.63.47：网页版打不开的视频（PC 站 404 落到 /jingxuan）。
     * 25.63.46 日志：同一视频点了两次，两次都是 body=1081|rows=0、
     * 地址被跳到 `/jingxuan?previous_page=web_video_404_`，白花 8~12 秒。
     * 记下来，30 分钟内不再对它试点「点击法」。
     */
    private val clickDead = HashMap<String, Long>()

    /** 页面是否已经落到 douyin.com */
    var pageReady by mutableStateOf(false)
        private set

    /** 页面自报的视口，形如 "1280x760"，日志和自检都用它 */
    var viewport by mutableStateOf("")
        private set

    /** 最近一次取数的结论，UI 直接显示给用户看 */
    var lastNote by mutableStateOf("")
        private set

    /** 搜索被「请先登录」拦住了（网页版搜索对游客一律回 2483） */
    var searchNeedLogin by mutableStateOf(false)
        private set

    /**
     * ★ 25.63.77：判死前的探针要跑在协程里（接口回调是同步的，探针是 suspend）。
     *   主线程 scope，生命周期跟着进程走，不做 UI 相关的事。
     */
    private val authScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate
    )

    /**
     * 服务端明确回了 status_code=8「用户未登录」。
     * 本地 Cookie 里可能还残留 uid_tt/sid_tt，[loggedIn] 不能代表服务端 session 仍有效；
     * 写接口和 profile/self 一旦明确判 8，就进入“需重新登录”状态，UI 不再展示旧账号网格。
     */
    var authDead by mutableStateOf(false)
        private set
    var authDeadMsg by mutableStateOf("")
        private set

    fun clearAuthDead() {
        authDead = false
        authDeadMsg = ""
    }

    /** ★ 25.63.47：探针确认服务端真判未登录时，才由调用方手动置脏 */
    fun markAuthDead(msg: String) {
        if (authDead) return
        authDeadMsg = msg
        authDead = true
        DebugLog.log("AUTH", "探针确认登录失效：$msg cookies=${cookieStat()}")
    }

    @Volatile private var probeAt = 0L
    @Volatile private var probeAlive: Boolean? = null

    /**
     * ★ 25.63.47：登录态真探针（只读，不改任何状态）。
     *
     * 为什么需要它：抖音的**写**接口（发评论/回复）现在很容易被 Argus 判「签名缺失」
     * 回 403，再退到无签名通道又回 `status_code=8`。但 8 在写接口上既可能是
     * 「会话真失效」，也可能只是「这次请求没通过校验」——25.63.46 的日志里，
     * 同一分钟取数页的签名 XHR、关注态、他人主页全是 200，说明会话是活的。
     *
     * 所以判死只认一条：GET 一个必须登录才给数据的身份接口，它明确回 8 才算死。
     * 回 true（仍然在线）/ false（真失效）/ null（判不了，别动状态）。
     */
    suspend fun probeSession(force: Boolean = false): Boolean? {
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && now - probeAt < 60_000L) return probeAlive
        if (!DouyinSign.loggedIn()) {
            probeAt = now
            probeAlive = false
            return false
        }
        if (web == null) return null
        val body = runCatching {
            withTimeoutOrNull(9_000) {
                fetchText(
                    "/aweme/v1/web/im/user/info/",
                    baseParams(),
                    timeoutMs = 8_000,
                    logTag = "登录探针",
                    signed = true,
                )
            }
        }.getOrNull()
        runCatching { DouyinSign.snapshotCookies() }
        val o = body?.let { firstJson(it) }
        val code = o?.optInt("status_code", -1) ?: -1
        val data = o?.optJSONObject("data")
        val hasUser = data != null && (
            data.optString("user_id").isNotBlank() ||
                data.optString("uid").isNotBlank() ||
                data.optJSONObject("user") != null ||
                data.optString("sec_uid").isNotBlank()
            )
        val alive: Boolean? = when {
            hasUser -> true
            code == 8 -> false
            code == 0 -> true
            else -> null
        }
        probeAt = now
        probeAlive = alive
        DebugLog.log(
            "AUTH",
            "登录态探针 结果=${alive?.let { if (it) "仍有效" else "已失效" } ?: "判不了"} " +
                "状态=${DouyinSign.lastStatus} code=$code 长度=${body?.length ?: 0}",
        )
        return alive
    }

    fun noteAuthResult(path: String, body: String?) {
        // ★ 25.63.109：任何一次接口响应回来都先检查 Cookie 有没有被抖音轮换，有就同步落盘
        runCatching { DouyinSign.snapshotCookies() }
        if (body.isNullOrBlank() || !DouyinSign.loggedIn()) return
        val p = path.lowercase()
        // 只认「自己的资料 / 点赞收藏列表 / 点赞收藏写操作」这些身份接口，
        // 避免某个他人主页或评论参数错误恰好回 8 时把全局误判成掉登录。
        // ★ 25.63.47：comment/publish 从这里**摘掉**。25.63.46 的日志铁证：
        //   发评论回 403（Argus 判签名缺失）→ 再退 plain/abogus 被服务端回 code=8，
        //   这一下就把全局打成「登录失效」，我的页隐藏、弹重登窗 —— 用户看到的就是
        //   「账号又被退出来了」。可同一时刻取数页的签名 XHR、关注态、主页都还是 200，
        //   说明会话没死，是「空白文档里发不出写请求」。写失败只报错，不再动全局登录态，
        //   真要判死交给 probeSession() 探针（GET 身份接口，能明确回 8 才算死）。
        val identityApi = p.contains("profile/self") ||
            p.contains("commit/item/digg") ||
            p.contains("/favorite") ||
            p.contains("listcollection") ||
            p.contains("/collect/list")
        if (!identityApi) return
        val o = runCatching { JSONObject(body) }.getOrNull() ?: return
        val code = o.optInt("status_code", o.optInt("status", 0))
        val msg = o.optString("status_msg").orEmpty()
        val dead = code == 8 || msg.contains("用户未登录")
        if (!dead) return
        if (authDead) return
        // ★ 25.63.77：单条身份接口回 8 不再「立刻判死」。
        //   签名抖动、CDN 抖一下、wasm 还没注入完，服务端都会把这一次当游客回 8；
        //   以前它直接 authDead=true，「我的页」下一帧就变成「登录已失效，重新登录」——
        //   用户那边的感受就是「明明刚登上，又被踢下去了」。现在先跑一次真探针，
        //   探针明确回 8 才置死；探针说还活着就不动任何状态。
        val why = msg.ifBlank { "登录已失效（$code）" }
        DebugLog.log("AUTH", "身份接口回 $code msg=$msg path=$path，先跑探针确认 cookies=${cookieStat()}")
        authScope.launch {
            var alive = runCatching { probeSession(force = true) }.getOrNull()
            // ★ 25.63.109：一次探针回 8 可能只是 Cookie 正在轮换或签名抖动，隔 1.5 秒再确认一次；
            //   连续两次都明确判未登录才算真掉线，避免把正在续期的会话误判成退出登录。
            if (alive == false) {
                kotlinx.coroutines.delay(1_500)
                runCatching { DouyinSign.snapshotCookies() }
                alive = runCatching { probeSession(force = true) }.getOrNull()
            }
            if (alive == false) {
                markAuthDead(why)
            } else {
                DebugLog.log(
                    "AUTH",
                    "探针结果=${alive?.let { "仍有效" } ?: "判不了"}，不置死（path=$path code=$code）",
                )
            }
        }
    }

    private fun cookieStat(): String = runCatching {
        val c = DouyinSign.cookie()
        listOf(
            "sessionid", "sessionid_ss", "sid_guard", "sid_tt", "uid_tt", "passport_csrf_token",
        ).joinToString(",") { name ->
            val v = Regex("(?:^|;\\s*)" + Regex.escape(name) + "=([^;]*)").find(c)
                ?.groupValues?.getOrNull(1).orEmpty()
            "$name=${if (v.isBlank()) 0 else v.length}"
        }
    }.getOrDefault("cookie读取失败")

    private var resident: WebView? = null

    /** ★ 25.63.37：取数页拦下的视频/分段请求数（给流量统计页做证据） */
    @Volatile
    private var blockedMedia = 0
    /** ★ 25.63.39：取数页拦下的其他杂项请求（页面自己的推荐流、埋点、图片、字体等） */
    @Volatile
    private var blockedOther = 0
    /** ★ 25.63.48：取数页放行过的网页静态资源计数（对账用） */
    @Volatile
    private var allowedStatic = 0
    /** ★ 25.63.85：取数页一共来过多少请求（含被拦的），用来对账「三十多兆到底谁在拉」 */
    private val reqTotal = java.util.concurrent.atomic.AtomicLong(0L)
    /** ★ 25.63.85：取数页被整站导航过几次（每次导航都要重拉一遍整站资源） */
    private val pageLoads = java.util.concurrent.atomic.AtomicLong(0L)

    fun webRequestTotal(): Long = reqTotal.get()
    fun webPageLoads(): Long = pageLoads.get()

    // ★ 25.63.89：Service Worker 网络的计数（这块以前完全不在账上）
    private val swReq = java.util.concurrent.atomic.AtomicLong(0L)
    private val swBlocked = java.util.concurrent.atomic.AtomicLong(0L)
    @Volatile private var swInstalled = false
    fun swRequestTotal(): Long = swReq.get()
    fun swBlockedTotal(): Long = swBlocked.get()

    /**
     * ★ 25.63.89：把 Service Worker 的网络也关进笼子。
     *
     * WebView 的 shouldInterceptRequest 只接「页面主网络栈」的请求，页面里注册的 SW
     * 自己开网络栈下的东西（媒体分段、静态、接口）它一条都看不见 —— 这就是
     * 「拦网页只有 2 次、取数页才几百 K、系统口径却多出几十兆」剩下的那个黑箱。
     * 全局 SW 客户端：只放我们登记过的接口路径，其余一律回空并计数；
     * 页面就绪后再注入 JS 把已注册的 SW 反注册并把 register 封死（源头断掉）。
     */
    private fun installSwGuard() {
        if (swInstalled) return
        swInstalled = true
        runCatching {
            android.webkit.ServiceWorkerController.getInstance().setServiceWorkerClient(
                object : android.webkit.ServiceWorkerClient() {
                    override fun shouldInterceptRequest(
                        request: android.webkit.WebResourceRequest?,
                    ): android.webkit.WebResourceResponse? {
                        val u = request?.url?.toString().orEmpty()
                        if (u.isBlank()) return null
                        swReq.incrementAndGet()
                        val now = android.os.SystemClock.elapsedRealtime()
                        if (TrafficMeter.isForeground() && pathAllowed(u, now)) return null
                        val n = swBlocked.incrementAndGet()
                        if (n <= 5) DebugLog.log("DY2", "SW 拦下 #$n ${u.take(90)}")
                        return android.webkit.WebResourceResponse(
                            "text/plain",
                            "utf-8",
                            java.io.ByteArrayInputStream(ByteArray(0)),
                        )
                    }
                },
            )
        }
    }

    /** 页面里把 SW 反注册 + 封掉 register（只影响我们自己的 WebView 进程） */
    private const val SW_KILL_JS =
        "(function(){try{if(navigator.serviceWorker){" +
            "try{navigator.serviceWorker.getRegistrations().then(function(rs){for(var i=0;i<rs.length;i++){try{rs[i].unregister()}catch(e){}}}).catch(function(){});}catch(e){}" +
            "try{navigator.serviceWorker.register=function(){return Promise.reject(new Error('sw off'))};}catch(e){}" +
            "}}catch(e){}})();"
    fun webAllowedStatic(): Long = allowedStatic.toLong()
    /** 冷启动首屏的暖窗截止点（SystemClock.elapsedRealtime）：只给站点 SDK 初始化用 */
    @Volatile
    private var warmUntil = 0L
    /** 首次 onPageFinished 只收紧一次暖窗，后面导航不再无限续期 */
    @Volatile
    private var warmSettled = false

    fun blockedWebOther(): Long = blockedOther.toLong()

    /**
     * ★ 25.63.40：不再往请求里塞自定义头（怕影响风控签名 / 触发预检），
     * 改成在 Kotlin 这边把「我们自己要发的接口路径」登记几秒，拦截层按路径放行。
     * 同时顺手打开 20 秒的「JS chunk 窗口」：签名 SDK 按需加载的懒加载 chunk 能拿到，
     * 评论/搜索这些不常走的接口不会再因为缺 chunk 卡十几秒。
     */
    private val allowedPaths = java.util.concurrent.ConcurrentHashMap<String, Long>()

    @Volatile
    private var chunkUntil = 0L

    fun allowRequest(path: String, ms: Long = 12_000L) {
        if (path.isBlank()) return
        val p = path.substringBefore('?').trimEnd('/')
        if (p.isNotBlank()) allowedPaths[p] = android.os.SystemClock.elapsedRealtime() + ms
        val c = android.os.SystemClock.elapsedRealtime() + 20_000L
        if (c > chunkUntil) chunkUntil = c
        if (allowedPaths.size > 64) {
            val now = android.os.SystemClock.elapsedRealtime()
            allowedPaths.entries.removeAll { it.value < now }
        }
    }

    private fun pathAllowed(fullUrl: String, now: Long): Boolean {
        val p = runCatching { android.net.Uri.parse(fullUrl).path }.getOrNull()
            ?.trimEnd('/') ?: return false
        val until = allowedPaths[p] ?: return false
        return until > now
    }

    /**
     * ★ 25.63.109：登录态保持相关的网页请求一律放行（不限时）。
     * 只放 passport / sso / 身份查询，不放推荐流和内容大包，不会让流量涨回去。
     */
    private fun sessionKeepPath(low: String): Boolean {
        if (low.contains("/passport/") || low.contains("/sso/")) return true
        if (!low.contains("/aweme/v1/web/")) return false
        return low.contains("/user/info") || low.contains("/user/profile/self") ||
            low.contains("/im/user/info") || low.contains("/user/self")
    }

    /** 常驻取数页是否已经真正加载完成（退出分区只是把视图摘下来，页面本身还是热的）。
     *  以前 detach 把 pageReady 置假，再进来时 AndroidView 复用同一只已加载完的 WebView，
     *  onPageFinished 不会再来一次 → awaitReady 干等 8 秒超时，表现就是「进分区转圈特别慢」。 */
    private var residentReady = false

    // ── 页面生命周期 ─────────────────────────────────────────────────────────

    fun shared(ctx: Context): WebView {
        runCatching { DouyinSign.restoreCookiesIfNeeded() }
        val w = resident ?: create(ctx).also { resident = it; residentReady = false }
        runCatching { (w.parent as? android.view.ViewGroup)?.removeView(w) }
        attach(w)
        touchPage()
        return w
    }

    fun attach(w: WebView) {
        web = w
        if (w === resident && residentReady) pageReady = true
    }

    /**
     * ★ 25.63.22：扔掉当前取数页，下次 [shared] 会按当前 cookie 新建一只。
     *
     * 为什么必须重建而不是 reload：这只页是登录**之前**加载的，页面里的 bdms 签名 SDK
     * 缓存的是游客身份（内部 cookie/env 快照）。登录是在另一个窗口完成的，cookie 变了，
     * 页面里 SDK 的签名环境却没跟着变 → 请求带着新登录 cookie、却配着旧环境的 a_bogus，
     * Argus 判「Blocked by ArgusSecurityPlugin Sign Invalid」（日志截图里的 403 就是它）。
     * 重建后页面以登录态重新加载，SDK 和 cookie 是同一套身份，签名即恢复有效。
     */
    fun reset() {
        val old = resident
        resident = null
        residentReady = false
        web = null
        pageReady = false
        viewport = ""
        runCatching { (old?.parent as? android.view.ViewGroup)?.removeView(old) }
        runCatching { old?.destroy() }
        DebugLog.log("DY2", "取数页已重置（登录态变化，按新 cookie 重建）")
    }

    /** 新页刚加载完要让它把签名 SDK 挂好再发请求，否则第一条可能还没被 SDK 接管 */
    private var freshAt = 0L

    fun detach(w: WebView) {
        if (web === w) {
            web = null
            pageReady = false
        }
        // 离开抖新分区立刻解冻：pauseTimers 是 WebView 的全局开关，
        // 别把别处的网页（登录页、详情里的内嵌页）一起冻住
        thaw()
    }

    // ── ★ 25.63.86：取数页「空闲冻结」 ──────────────────────────────────────
    // 上一版实测：系统 64.18MB / 视频 17.49MB / 接口 1.87MB / 取数页 8.15MB，
    // 扣干净之后还有 36MB 没有任何一本账认领。能下这么多、又不经过我们 OkHttp
    // 和播放器的，只剩这只停在 PC 版抖音首页的隐藏 WebView —— 它的心跳、埋点定时器、
    // 预取队列在页面存活期间一直跑，每个请求虽然都过 shouldInterceptRequest，
    // 但被放行的 JS chunk / 主文档 / 跨域资源照实下载，而页面自行统计
    // （performance.resource 的 transferSize）对跨域恒为 0，所以永远量不到。
    // 手段不是再猜，而是直接关掉：抖新分区开着、页面闲置 25 秒，就 pauseTimers 把整页定时器冻住；
    // 下一次真正要取数（shared/evalJs/fetch）之前解冻。
    @Volatile private var lastUseAt = 0L
    @Volatile private var frozen = false
    private var idleThread: Thread? = null

    fun touchPage() {
        lastUseAt = android.os.SystemClock.elapsedRealtime()
        if (frozen) {
            frozen = false
            timers(false)
        }
    }

    private fun thaw() {
        if (!frozen) return
        frozen = false
        timers(false)
    }

    /**
     * ★ 25.63.86：WebView 的 pauseTimers/resumeTimers 是静态方法，但 compileSdk 37 的
     * stub 里已经不直接暴露，走反射调（不存在就静默跳过，绝不影响取数）。
     */
    private fun timers(pause: Boolean) {
        runCatching {
            val name = if (pause) "pauseTimers" else "resumeTimers"
            val m = android.webkit.WebView::class.java.getMethod(name)
            m.invoke(null)
        }
    }

    fun isFrozen(): Boolean = frozen

    /** 空闲冻结看门狗：只负责「冻」，解冻一律走 touchPage/thaw */
    private fun ensureIdleWatch() {
        if (idleThread != null) return
        idleThread = Thread({
            while (true) {
                runCatching { Thread.sleep(5_000L) }
                runCatching {
                    if (frozen) continue
                    if (web == null) continue
                    if (!TrafficMeter.isForeground()) continue
                    val idle = android.os.SystemClock.elapsedRealtime() - lastUseAt
                    if (idle > 25_000L) {
                        frozen = true
                        timers(true)
                        DebugLog.log("DY2", "取数页闲置 ${idle / 1000}s，已冻住页面定时器")
                    }
                }
            }
        }, "dy2-idle").apply { isDaemon = true; start() }
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun create(ctx: Context): WebView {
        ensureIdleWatch()
        installSwGuard()
        lastUseAt = android.os.SystemClock.elapsedRealtime()
        val w = WebView(ctx)
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            // ★ 25.63.38：播放设置改回原样（true 会让页面部分初始化逻辑拿不到播放许可），
            //   防偷跑改由「页面就绪后请求层拦视频 + 注入静音脚本」来保证，不影响进分区。
            mediaPlaybackRequiresUserGesture = false
            userAgentString = PC_UA
            // 关键：让页面按真实布局宽度算 CSS px，别被压成 720（那样会被判指纹矛盾）
            useWideViewPort = true
            loadWithOverviewMode = false
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            // 这只页只是「签名机 + 取数器」，图片一律不加载，省流量
            blockNetworkImage = true
            cacheMode = WebSettings.LOAD_DEFAULT
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)
        blockedOther = 0
        warmSettled = false
        // ★ 25.63.81：初始暖窗 20s → 12s。20 秒足够 PC 首页把整站 JS chunk、埋点、
        //   首屏预取全拉一遍（几十兆），而签名用的 secsdk/a_bogus 十几秒内早到了。
        warmUntil = android.os.SystemClock.elapsedRealtime() + 12_000L
        w.webViewClient = object : WebViewClient() {
            /**
             * ★ 25.63.37：请求层直接掐死视频/分段请求。
             * 这只页的活儿只有两件：让站点 JS 给我们的 XHR 补签名、存 cookie。
             * 它停在 PC 版抖音首页，页面自己的播放器会按 1080p 分段预拉（MSE 不经过 play()），
             * 以前这是「系统口径比视频+接口多出六七十兆」的唯一去处。命中就回空响应，
             * 连接根本不会发出去。
             */
            override fun shouldInterceptRequest(
                view: WebView?,
                request: android.webkit.WebResourceRequest?,
            ): android.webkit.WebResourceResponse? {
                val u = request?.url?.toString().orEmpty()
                if (u.isBlank()) return null
                // ★ 25.63.85：给取数页装两个「体检表」——一共来过多少请求、页面被导航过几次。
                //   系统口径里那三十多兆一直说不清，有了这两个数就能判断是「页面在狂发请求」
                //   还是「页面被反复整站重载」，而不是继续猜。
                reqTotal.incrementAndGet()
                val low = u.lowercase()
                val hdrs = request?.requestHeaders
                fun hdr(name: String): String {
                    if (hdrs == null) return ""
                    for ((k, v) in hdrs) if (k.equals(name, true)) return v
                    return ""
                }
                val now = android.os.SystemClock.elapsedRealtime()
                // ★ 25.63.40：App 退到后台，取数页一个请求都不许再出网（后台流量 20MB 的堵口）
                if (!TrafficMeter.isForeground()) {
                    blockedOther += 1
                    return emptyWebResponse()
                }
                // ★ 25.63.40：我们自己登记过的取数/评论/发评论接口路径，永远放行
                if (pathAllowed(u, now)) return null
                // ★ 25.63.109：放行抖音网页自己的登录态续期/校验请求。
                //   以前除白名单外一律拦，续期 Cookie 的 passport / user info 请求也被拦掉，
                //   网页会话过了几个小时就等不到续期，服务端直接判未登录。
                if (sessionKeepPath(low)) return null

                val free = DouyinSign.freeWindowActive()
                val warm = now < warmUntil
                val dest = hdr("sec-fetch-dest").lowercase()
                val accept = hdr("accept").lowercase()
                val isRange = hdr("range").startsWith("bytes=")

                // 1) 视频/音频/分段：从建页第一刻就拦（首屏自动播也拦掉），不让连接发出去
                if (DouyinSign.isMediaUrl(u) || dest == "video" || dest == "audio" || isRange) {
                    blockedMedia += 1
                    TrafficMeter.addBlockedWebMedia()
                    if (blockedMedia <= 3) {
                        DebugLog.log("DY2", "取数页拦下视频请求 ${u.take(100)}")
                    }
                    return emptyWebResponse()
                }

                // 2) 图片 / 字体：这只页纯取数，一律不需要
                if (dest == "image" || dest == "font" || accept.startsWith("image/") ||
                    low.contains(".woff") || low.contains(".ttf") || low.contains(".otf") ||
                    low.contains(".eot?") ||
                    Regex("\\.(jpe?g|png|gif|webp|avif|ico|svg)(\\?.*)?$").containsMatchIn(low)
                ) {
                    return blockOther(u)
                }

                // 3) 主文档：只放行「我们自己刚刚发起的那次导航」（navOpen 窗口）。
                //    ★ 25.63.48：以前这里无条件放行，结果是页面自己每跳一次（404 跳精选、
                //    站内推荐跳转）都整页重拉一遍 PC 站 —— 抖音侧「其他/未归类」的大头就是它。
                //    现在不是我们发起的换页一律拦掉；真要读 DOM 的走 freeLoad 自由窗口。
                if (request?.isForMainFrame == true) {
                    if (DouyinSign.navOpen() || free) return null
                    return blockOther(u)
                }
                // 子框架（广告 iframe、验证码浮层）一律不要
                if (dest == "iframe" || dest == "frame" || dest == "embed" || dest == "object") {
                    return blockOther(u)
                }

                // 4) 域名白名单：只留抖音本体和静态 JS 域；自由窗口里再放行主页/风控那几家
                val host = runCatching { android.net.Uri.parse(u).host }.getOrNull()?.lowercase().orEmpty()
                // ★ 25.63.49：Argus / 设备安全 SDK 的脚本必须放行。25.63.48 收紧域名后，
                //   lf-security.bytegoofy.com 的 secsdk runtime、rc-client-security 的
                //   webmssdk 被当成杂项拦掉，页面里没有签名组件，收藏 / 作品 / 点赞 / 发评论
                //   就全部 403「Blocked by ArgusSecurityPlugin Signature Not Found」。
                //   只放安全相关的 js/css，图片、埋点、其它路径仍按原规则拦。
                val secHost = host.endsWith("bytegoofy.com") || host.endsWith("bytetos.com")
                val secPath = low.contains("secsdk") || low.contains("security") ||
                    low.contains("webmssdk") || low.contains("mssdk") ||
                    low.contains("captcha") || low.contains("rc-client-security")
                val secAsset = low.endsWith(".js") || low.contains(".js?") ||
                    low.endsWith(".css") || low.contains(".css?")
                if (secHost && secPath && secAsset) return null
                val hostOk = host.endsWith("douyin.com") || host.endsWith("douyinstatic.com") ||
                    (free && (host.endsWith("iesdouyin.com") || host.endsWith("zijieapi.com") ||
                        host.endsWith("yhgfb-cn-static.com")))
                if (!hostOk) return blockOther(u)

                // 5) JS / CSS：★ 25.63.48 —— 暖窗里**只放 JS**（a_bogus/secsdk 要站点 chunk），
                //    CSS、图片字体、埋点一概不放；要完整渲染（读 DOM）的走自由窗口。
                val isJs = low.endsWith(".js") || low.contains(".js?")
                val isCss = low.endsWith(".css") || low.contains(".css?")
                if (isJs) {
                    if (warm || free || now < chunkUntil) {
                        noteAllowedStatic(u)
                        return null
                    }
                    return blockOther(u)
                }
                if (isCss) {
                    if (free || now < chunkUntil) {
                        noteAllowedStatic(u)
                        return null
                    }
                    return blockOther(u)
                }

                // 6) 页面自己的接口：只有读 DOM 的自由窗口放行；
                //    首屏暖窗里只放非内容型的小接口（拿 cookie/风控配置），
                //    推荐流/详情/评论/搜索这些大包一律拦 —— 那些我们自己带标记取，会单独记账
                //    ★ 25.63.85：自由窗口也拦内容大包。以前 free 一开就整站全放（20~25 秒），
                //    页面在这段时间把首屏推荐流、详情、评论一条条全拉下来，既不进「接口」也不进
                //    「视频」，全落到「系统」里 —— 面板上那三十多兆对不上的账，大头就是这里。
                //    风控/签名只认 cookie 和 secsdk，不需要内容流。
                if (low.contains("/aweme/v1/web/")) {
                    if (heavyPageApi(low)) {
                        blockedOther += 1
                        return emptyWebResponse()
                    }
                    if (free) return null
                    if (warm) return null
                    return blockOther(u)
                }

                // 7) 其他（埋点、SLA 上报、直播预热、杂项）：只有需要读 DOM 的自由窗口才放。
                //    ★ 25.63.81：暖窗不再兜底放行 —— PC 首页在 20 秒暖窗里会狂发埋点/预取，
                //    用户看到的「后台一直几兆每秒」大头就是这里。暖窗只放 JS（第 5 条已管）。
                if (free) return null
                return blockOther(u)
            }

            /**
             * ★ 25.63.39：页面自己拉内容的大包接口（不是我们要的，带 x-dy2 的请求在更前面已放行）
             */
            fun heavyPageApi(s: String): Boolean {
                return s.contains("/tab/feed") || s.contains("/module/feed") ||
                    s.contains("/aweme/post/") || s.contains("/aweme/detail/") ||
                    s.contains("/comment/list") || s.contains("/comment/replies") ||
                    s.contains("/search/") || s.contains("/hot/") || s.contains("/recommend") ||
                    s.contains("/aweme/favorite") || s.contains("/listcollection") ||
                    s.contains("/user/profile/other") || s.contains("/im/") ||
                    s.contains("/message/") || s.contains("/following/") ||
                    s.contains("/follower/") || s.contains("/mix/")
            }

            /**
             * ★ 25.63.48：放行的静态资源记账（只记前 12 条 + 计数）。
             * 流量统计里「其他/未归类」一直对不上账，就是因为不知道网页链路到底放了哪些包出去。
             */
            fun noteAllowedStatic(u: String) {
                allowedStatic += 1
                if (allowedStatic <= 12) {
                    val h = runCatching { android.net.Uri.parse(u).host }.getOrNull() ?: ""
                    DebugLog.log("DY2", "取数页放行静态 #$allowedStatic $h ${u.take(90)}")
                }
            }

            fun blockOther(u: String): android.webkit.WebResourceResponse {
                blockedOther += 1
                if (blockedOther <= 3) {
                    DebugLog.log("DY2", "取数页拦下杂项请求 ${u.take(100)}")
                }
                return emptyWebResponse()
            }

            fun emptyWebResponse(): android.webkit.WebResourceResponse =
                android.webkit.WebResourceResponse(
                    "text/plain",
                    "utf-8",
                    java.io.ByteArrayInputStream(ByteArray(0)),
                )

            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                super.onPageStarted(view, url, favicon)
                // 首屏之后每次导航（视频页/用户页等）给 2 秒暖窗（★ 25.63.48：从 5 秒收到 2 秒）；
                // 要读 DOM 的走 freeLoad 长窗
                if (pageReady) {
                    val t = android.os.SystemClock.elapsedRealtime() + 2_000L
                    if (t > warmUntil) warmUntil = t
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                markReady(view)
                // ★ 25.63.37：加载完把页面里的 video/audio 按住（含 play 覆盖 + 定时 pause）
                runCatching { view?.evaluateJavascript(DouyinSign.QUIET_JS, null) }
                // ★ 25.63.89：把页面注册的 Service Worker 反注册并封掉 register
                runCatching { view?.evaluateJavascript(SW_KILL_JS, null) }
            }
        }
        pageLoads.incrementAndGet()
        w.loadUrl("$HOST/")
        return w
    }

    private fun markReady(v: WebView?) {
        // ★ 25.63.39：首屏 onPageFinished 后只再给 5 秒让站点 SDK/风控收尾，然后严格白名单
        if (!warmSettled) {
            warmSettled = true
            warmUntil = android.os.SystemClock.elapsedRealtime() + 5_000L
        }
        if (v != null && v === resident) residentReady = true
        runCatching {
            v?.evaluateJavascript("(innerWidth||0)+'x'+(innerHeight||0)") { r ->
                viewport = r.orEmpty().trim('"')
            }
        }
        pageReady = true
        freshAt = android.os.SystemClock.elapsedRealtime()
        DebugLog.log("DY2", "取数页就绪 视口=$viewport")
    }

    /** 等页面就绪；onPageFinished 有时候不回调（SPA 改路由），到点也放行 */
    private suspend fun awaitReady(timeoutMs: Long = 8_000): Boolean {
        if (pageReady) return true
        val t0 = System.currentTimeMillis()
        while (System.currentTimeMillis() - t0 < timeoutMs) {
            delay(150)
            if (pageReady) return true
        }
        markReady(web)
        return web != null
    }

    private suspend fun evalJs(w: WebView, js: String): String {
        // ★ 25.63.86：真要动页面了 —— 先解冻（页面被 pauseTimers 冻着的话 JS 不会跑）
        touchPage()
        val r = withTimeoutOrNull(8_000) {
            withContext(Dispatchers.Main) {
                suspendCancellableCoroutine { cont ->
                    val once = AtomicBoolean(false)
                    val ok = runCatching {
                        w.evaluateJavascript(js) { r ->
                            if (once.compareAndSet(false, true) && cont.isActive) cont.resume(r ?: "null")
                        }
                    }.isSuccess
                    if (!ok && once.compareAndSet(false, true) && cont.isActive) cont.resume("null")
                }
            }
        }
        return r ?: "null"
    }

    private fun qs(params: Map<String, String>): String = params.entries.joinToString("&") { (k, v) ->
        URLEncoder.encode(k, "UTF-8") + "=" + URLEncoder.encode(v, "UTF-8")
    }

    // ── 取数核心：在页面里 fetch，再把 body 分片搬回 Kotlin ────────────────

    /**
     * 为什么分片：作品列表那一条实测 1.88MB，一次性从 evaluateJavascript 的回调里
     * 拿回来会被截断。所以页面先把 body 挂在 window 上，Kotlin 侧每 200k 取一片。
     */
    private suspend fun fetchText(
        path: String,
        query: Map<String, String>,
        method: String = "GET",
        form: String = "",
        timeoutMs: Long = 20_000,
        logTag: String = path,
        /** true = 走页面 XHR（bdms SDK 会现场补 a_bogus）；false = 裸 fetch（不被签名钩子接管） */
        signed: Boolean = false,
    ): String? {
        val w = web ?: run {
            lastNote = "取数页没起来"
            return null
        }
        runCatching { allowRequest(path) }
        awaitReady()
        // 新页刚落地时 bdms 签名 SDK 还在注入，抢发第一条会被判未签名/签名无效
        val sinceFresh = android.os.SystemClock.elapsedRealtime() - freshAt
        if (freshAt > 0L && sinceFresh in 0 until 1_500L) delay(1_500L - sinceFresh)
        val key = "__dy2f" + (System.nanoTime() % 1_000_000L)
        val url = "$HOST$path" + qs(query).let { if (it.isEmpty()) "" else "?$it" }
        val opts = if (method == "POST") {
            "{method:'POST',credentials:'include',headers:{accept:'application/json, text/plain, */*'," +
                "'content-type':'application/x-www-form-urlencoded; charset=UTF-8'},body:" +
                JSONObject.quote(form) + "}"
        } else {
            "{credentials:'include',headers:{accept:'application/json, text/plain, */*'}}"
        }
        val js = if (signed) {
            // ★ 签名通道：XMLHttpRequest 会被页面 bdms SDK 接管补 a_bogus，fetch 不会。
            //   推荐流、评论、收藏/点赞这些「千人千面 + 一段一段往后给」的接口，
            //   没签名就被风控降级成固定池/只给第一页。
            //   ★ 25.63.9：POST 也走这条通道（收藏/点赞列表接口要带表单），
            //   以前只有 GET 能签名，收藏/点赞走裸 fetch 被拦，所以永远只显示第一页。
            val uf = runCatching { DouyinSign.uifid(w) }.getOrDefault("")
            val open = if (method == "POST") {
                "x.open('POST'," + JSONObject.quote(url) + ",true);x.withCredentials=true;" +
                    "x.setRequestHeader('accept','application/json, text/plain, */*');" +
                    "x.setRequestHeader('content-type','application/x-www-form-urlencoded; charset=UTF-8');"
            } else {
                "x.open('GET'," + JSONObject.quote(url) + ",true);x.withCredentials=true;" +
                    "x.setRequestHeader('accept','application/json, text/plain, */*');"
            }
            val send = if (method == "POST") "x.send(" + JSONObject.quote(form) + ");"
            else "x.send();"
            "(function(){window['$key']={d:0,s:0,n:0,b:''};try{" +
                "var x=new XMLHttpRequest();" +
                "x.onload=function(){var t=x.responseText||'';window['$key']={d:1,s:x.status,n:t.length,b:t};};" +
                "x.onerror=function(){window['$key']={d:1,s:-1,n:0,b:'net'};};" +
                open +
                "var uf=" + JSONObject.quote(uf) + ";" +
                "if(!uf){try{uf=localStorage.getItem('UIFID')||localStorage.getItem('uifid')||''}catch(e){}}" +
                "if(uf){x.setRequestHeader('uifid',uf);x.setRequestHeader('UIFID',uf);}" +
                "var cs='';try{var cc=document.cookie.match(/(?:^|;\\s*)passport_csrf_token=([^;]+)/);if(cc)cs=cc[1];}catch(e){}" +
                "if(cs){x.setRequestHeader('x-secsdk-csrf-token',cs);}" +
                send + "}catch(e){window['$key']={d:1,s:-2,n:0,b:String(e)};}return 'go';})()"
        } else {
            "(function(){window['$key']={d:0,s:0,n:0,b:''};try{" +
                "fetch(" + JSONObject.quote(url) + "," + opts + ")" +
                ".then(function(r){return r.text().then(function(t){" +
                "window['$key']={d:1,s:r.status,n:t.length,b:t};});})" +
                ".catch(function(e){window['$key']={d:1,s:-1,n:0,b:String(e)};});}" +
                "catch(e){window['$key']={d:1,s:-2,n:0,b:String(e)};}return 'go';})()"
        }
        evalJs(w, js)

        val t0 = System.currentTimeMillis()
        var status = 0
        var len = 0
        while (System.currentTimeMillis() - t0 < timeoutMs) {
            delay(80)
            val meta = DouyinSign.unquote(
                evalJs(w, "window['$key']?(window['$key'].d+':'+window['$key'].s+':'+window['$key'].n):'0:0:0'"),
            )
            if (meta.startsWith("1:")) {
                val f = meta.split(":")
                status = f.getOrNull(1)?.trim()?.toIntOrNull() ?: 0
                len = f.getOrNull(2)?.trim()?.toIntOrNull() ?: 0
                break
            }
        }
        if (status != 200 || len <= 0) {
            val head = DouyinSign.unquote(evalJs(w, "window['$key']?(window['$key'].b||'').substring(0,180):''"))
            lastNote = "取数 $logTag 状态=$status 长度=$len [${if (signed) "签" else "裸"}] ${head.replace("\n", " ").take(80)}"
            DebugLog.log("DY2", "$lastNote 通道=${if (signed) "签名XHR" else "裸fetch"}")
            evalJs(w, "window['$key']=null")
            return null
        }

        val sb = StringBuilder(len)
        var off = 0
        while (off < len) {
            var step = 200_000
            var piece = ""
            var guard = 0
            while (piece.isEmpty() && guard < 5) {
                piece = DouyinSign.unquote(evalJs(w, "window['$key'].b.substr($off,$step)"))
                if (piece.isEmpty()) {
                    step = (step / 2).coerceAtLeast(20_000)
                    guard++
                }
            }
            if (piece.isEmpty()) break
            sb.append(piece)
            off += piece.length
        }
        evalJs(w, "window['$key']=null")
        lastNote = "取数 $logTag 状态=200 长度=${sb.length}/$len"
        DebugLog.log("DY2", "$lastNote 视口=$viewport 通道=${if (signed) "签名XHR" else "裸fetch"}")
        if (sb.length >= len) {
            // 流量账：抖音取数接口的回包大小（推荐流/评论/关注态/搜索都走这里）
            TrafficMeter.addDouyinApi(sb.length.toLong())
            // ★ 25.63.109：页面 XHR 回来的 Set-Cookie 已由 WebView 写入 CookieManager，
            //   这里同步检查并落盘快照，续期 Cookie 不会等到退后台才丢
            runCatching { DouyinSign.snapshotCookies() }
            return sb.toString()
        }
        return null
    }

    suspend fun getJson(
        path: String,
        params: Map<String, String>,
        timeoutMs: Long = 20_000,
        logTag: String = path,
        signed: Boolean = false,
    ): String? = fetchText(path, params, "GET", "", timeoutMs, logTag, signed)

    suspend fun postJson(
        path: String,
        form: Map<String, String>,
        query: Map<String, String> = emptyMap(),
        timeoutMs: Long = 20_000,
        logTag: String = path,
        signed: Boolean = false,
    ): String? = fetchText(path, query, "POST", qs(form), timeoutMs, logTag, signed)

    // ── 公共参数 ─────────────────────────────────────────────────────────────

    private fun baseParams(): LinkedHashMap<String, String> = linkedMapOf(
        "device_platform" to "webapp",
        "aid" to "6383",
        "channel" to "channel_pc_web",
        "pc_client_type" to "1",
        "version_code" to "190500",
        "version_name" to "19.5.0",
        "cookie_enabled" to "true",
        "platform" to "PC",
        "browser_language" to "zh-CN",
        "browser_platform" to "Win32",
        "browser_name" to "Chrome",
        "browser_version" to "131.0.0.0",
        "browser_online" to "true",
        "engine_name" to "Blink",
        "engine_version" to "131.0.0.0",
        "os_name" to "Windows",
        "os_version" to "10",
        "cpu_core_num" to "8",
        "device_memory" to "8",
        "downlink" to "10",
        "effective_type" to "4g",
        "round_trip_time" to "50",
    )

    data class Flow(val list: List<DouyinApi.Post>, val cursor: Long, val hasMore: Boolean)

    // ── 推荐流 / 作品墙 ──────────────────────────────────────────────────────

    suspend fun feed(cursor: Long = 0, count: Int = 20, refreshIndex: Int = 1): Flow? {
        val p = baseParams()
        p["count"] = count.toString()
        // ★ 25.63.11 根因修复：网页推荐接口真正吃的是 `cursor`（偏移），
        //   以前这里只发了 max_cursor，服务端读不到 cursor 就永远按 cursor=0 给同一批兜底池，
        //   所以不管 refresh_index 怎么轮换，每次进来看到的都是同一屏 —— 「每次进都是重复视频」。
        //   老抖音分区 baseParams 里一直带着 cursor，这里漏了。现在 cursor / max_cursor 一起带，
        //   并补齐网页版那些参数（video_type_select / 分辨率 / Chrome 版本）。
        p["cursor"] = cursor.toString()
        p["max_cursor"] = cursor.toString()
        // 官方网页每下拉刷新一次 refresh_index +1；一直发 1 会被当成「反复刷同一屏」
        p["refresh_index"] = refreshIndex.toString()
        p["video_type_select"] = "0"
        p["pc_libra_divert"] = "Windows"
        p["screen_width"] = "1920"
        p["screen_height"] = "1080"
        p["browser_version"] = "150.0.0.0"
        p["engine_version"] = "150.0.0.0"
        // 带上页面自己的 msToken / verifyFp / webid / uifid：没有它们，推荐池会按「游客」给
        runCatching {
            val ww = web ?: return@runCatching
            val t = DouyinSign.msToken(ww)
            if (t.isNotBlank()) p["msToken"] = t
            val fp = DouyinSign.verifyFp(ww)
            if (fp.isNotBlank()) { p["verifyFp"] = fp; p["fp"] = fp }
            val wid = DouyinSign.webId(ww)
            if (wid.isNotBlank()) p["webid"] = wid
            val uf = DouyinSign.uifid(ww)
            if (uf.isNotBlank()) p["uifid"] = uf
        }
        // ★ 25.63.9：走签名 XHR（bdms 现场补 a_bogus + uifid 头），body 仍分片搬回。
        val body = getJson("/aweme/v1/web/tab/feed/", p, logTag = "推荐流", signed = true)
            ?: getJson("/aweme/v1/web/tab/feed/", p, logTag = "推荐流")
        // ★ 一个 feed 包 700KB，JSONObject + parseList 全在主线程跑，就是进分区那几秒的卡顿。
        //   挪到 Default 线程，UI 该滑就滑，两边不抢。
        val flow = if (body != null) withContext(Dispatchers.Default) {
            val o = runCatching { JSONObject(body) }.getOrNull() ?: return@withContext null
            val arr = o.optJSONArray("aweme_list") ?: return@withContext null
            val parsed = DouyinApi.parseList(arr)
            // 顺手把「几十个赞的小号帖」筛掉：官方推荐里基本不会出现，留着只会让整屏更不像抖音
            val list = if (parsed.size > 8) {
                parsed.filter { (it.likes.toLongOrNull() ?: 0L) >= 200 }.ifEmpty { parsed }
            } else parsed
            // ★ 25.63：一屏里同一个号最多两条。官方推荐是「千人千面 + 同号不连坐」，
            // 我们以前把接口顺序原样排下来，经常三条全是同一个号，看着就很假。
            val out = ArrayList<DouyinApi.Post>(list.size)
            val spill = ArrayList<DouyinApi.Post>()
            val perAuthor = HashMap<String, Int>()
            for (p in list) {
                val n = perAuthor[p.author] ?: 0
                if (n < 2) {
                    out.add(p)
                    perAuthor[p.author] = n + 1
                } else {
                    spill.add(p)
                }
            }
            if (out.size < 10 && spill.isNotEmpty()) out.addAll(spill)
            // ★ 游标只进不退：max_cursor 经常是 0（换批靠 refresh_index / cursor 步进）
            //   步长必须按「页窗口 20」走：一页窗口 20 条，步长小了窗口重叠会拿到大半旧条。
            val serverNext = o.optLong("max_cursor", o.optLong("cursor", 0L))
            val step = maxOf(20L, count.toLong(), out.size.toLong())
            val next = if (serverNext > cursor) serverNext else cursor + step
            Flow(out, next, out.isNotEmpty() && o.optInt("has_more", 1) != 0)
        } else null
        // ★ 25.63.13：不再在这里串行兜底 feedCore（那会让一次进分区等两轮网络）；
        //   由调用方把网页路与 dycore 并发赛跑，谁先返回用谁。
        return flow
    }

    // ── ★ 25.63.99：抖音网页端「精选」分区 ─────────────────────────────────
    // 网页端 /jingxuan 的列表走 /aweme/v2/web/module/feed/?module_id=3003101，
    // 每翻一页 refresh_index+1（首屏 pull_type=0，之后 pull_type=2），一页 20 条。
    suspend fun jingxuan(refreshIndex: Int = 1, pullType: Int = 0, count: Int = 20): Flow? {
        val p = baseParams()
        p["module_id"] = "3003101"
        p["count"] = count.toString()
        p["filterGids"] = ""
        p["presented_ids"] = ""
        p["refresh_index"] = refreshIndex.toString()
        p["refer_id"] = ""
        p["refer_type"] = "10"
        p["pull_type"] = pullType.toString()
        p["awemePcRecRawData"] = "{\"is_xigua_user\":0,\"danmaku_switch_status\":0,\"is_client\":false}"
        p["Seo-Flag"] = "0"
        p["install_time"] = ((System.currentTimeMillis() / 1000L - 86400L * 30L).coerceAtLeast(1L)).toString()
        p["tag_id"] = ""
        p["active_id"] = ""
        // ★ 25.63.100：网页端这个接口是 POST（不是 GET，GET 会被网关回 404 Unsupported path(Janus)）。
        //   首屏 use_lite_type=2、翻页 0；其余参数与网页端抓包一致。
        p["use_lite_type"] = if (pullType == 0) "2" else "0"
        p["xigua_user"] = "0"
        p["pre_log_id"] = ""
        p["pre_item_ids"] = ""
        p["pre_room_ids"] = ""
        if (pullType == 0) p["pre_item_from"] = "sati" else p["is_active_tab"] = "false"
        p["screen_width"] = "1920"
        p["screen_height"] = "1080"
        p["pc_libra_divert"] = "Windows"
        p["update_version_code"] = "170400"
        p["version_code"] = "170400"
        p["version_name"] = "17.4.0"
        p["support_h265"] = "0"
        p["support_dash"] = "0"
        runCatching {
            val ww = web ?: return@runCatching
            val t = DouyinSign.msToken(ww)
            if (t.isNotBlank()) p["msToken"] = t
            val fp = DouyinSign.verifyFp(ww)
            if (fp.isNotBlank()) { p["verifyFp"] = fp; p["fp"] = fp }
            val wid = DouyinSign.webId(ww)
            if (wid.isNotBlank()) p["webid"] = wid
            val uf = DouyinSign.uifid(ww)
            if (uf.isNotBlank()) p["uifid"] = uf
        }
        val body = postJson("/aweme/v2/web/module/feed/", emptyMap(), p, logTag = "精选", signed = true)
            ?: postJson("/aweme/v2/web/module/feed/", emptyMap(), p, logTag = "精选")
        val flow = if (body != null) withContext(Dispatchers.Default) {
            val o = runCatching { JSONObject(body) }.getOrNull() ?: return@withContext null
            val arr = o.optJSONArray("aweme_list") ?: return@withContext null
            val parsed = DouyinApi.parseList(arr)
            // 一屏里同一个号最多两条，避免整屏都是同一个作者
            val out = ArrayList<DouyinApi.Post>(parsed.size)
            val spill = ArrayList<DouyinApi.Post>()
            val perAuthor = HashMap<String, Int>()
            for (it in parsed) {
                val n = perAuthor[it.author] ?: 0
                if (n < 2) { out.add(it); perAuthor[it.author] = n + 1 } else spill.add(it)
            }
            if (out.size < 10 && spill.isNotEmpty()) out.addAll(spill)
            val hasMore = out.isNotEmpty() && o.optInt("has_more", 1) != 0
            DebugLog.log("DY2", "精选 第${refreshIndex}页 回来=${out.size}条 还有=$hasMore")
            Flow(out, (refreshIndex + 1).toLong(), hasMore)
        } else null
        if (flow == null) DebugLog.log("DY2", "精选 第${refreshIndex}页 失败: ${lastNote}")
        return flow
    }

    /** 走 :dycore 本机签名直连拉一页推荐流（和网页路是两条独立通道，用来兜底/换批） */
    suspend fun feedCore(cursor: Long = 0, count: Int = 20, refreshIndex: Int = 1): Flow? {
        val fb = runCatching {
            DouyinNet.page(cursor.toInt().coerceAtLeast(0), count, refreshIndex)
        }.getOrNull() ?: return null
        val list = fb.items.mapNotNull { runCatching { DouyinNet.toPost(it) }.getOrNull() }
            .filter { it.id.isNotBlank() }
        if (list.isEmpty()) return null
        val step = maxOf(20L, count.toLong(), list.size.toLong())
        val next = maxOf(fb.nextCursor.toLong(), cursor + step)
        return Flow(list, next, fb.hasMore)
    }

    suspend fun userPosts(secUid: String, cursor: Long = 0, count: Int = 18): Flow? {
        if (secUid.isBlank()) return null
        val p = linkedMapOf(
            "device_platform" to "webapp",
            "aid" to "6383",
            "channel" to "channel_pc_web",
            "sec_user_id" to secUid,
            "max_cursor" to cursor.toString(),
            "locate_query" to "false",
            "show_live_replay_strategy" to "1",
            "count" to count.toString(),
            "publish_video_strategy_type" to "2",
            "from_user_page" to "1",
            "version_code" to "290100",
            "version_name" to "29.1.0",
            "cookie_enabled" to "true",
            "platform" to "PC",
        )
        val body = getJson("/aweme/v1/web/aweme/post/", p, timeoutMs = 25_000, logTag = "作品墙", signed = true)
            ?: getJson("/aweme/v1/web/aweme/post/", p, timeoutMs = 25_000, logTag = "作品墙")
            ?: return null
        val o = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val arr = o.optJSONArray("aweme_list") ?: return null
        val list = DouyinApi.parseList(arr)
        val next = o.optLong("max_cursor", cursor)
        return Flow(list, next, o.optInt("has_more", 0) != 0)
    }

    /**
     * 按视频 id 反查作者的 sec_uid（UP 主空间页兜底用）。
     *
     * 两条路，都走页面：
     * ① `/aweme/v1/web/aweme/detail/` 页面 XHR —— 和评论/资料同一条通道，日志证明这条路通；
     *    dycore 本机直连那条路会被 Argus 拦（Uifid Not Found），不在这用。
     * ② 免登录分享页 `iesdouyin.com/share/video/<id>/` 的静态 HTML 里抠 MS4wLjABAAAA 开头的 sec_uid。
     *
     * 两条都空手而归返回 ""（调用方才报「没带 sec_uid」）。
     */
    suspend fun detailSec(awemeId: String): String {
        val w = web ?: return ""
        if (awemeId.isBlank()) return ""
        // ① 详情接口（页面 XHR）
        runCatching {
            val q = newBaseParams().apply {
                put("aweme_id", awemeId)
                val ms = runCatching { DouyinSign.msToken(w) }.getOrDefault("")
                if (ms.isNotBlank()) put("msToken", ms)
            }
            val t = DouyinSign.xhr(w, "/aweme/v1/web/aweme/detail/", q, 9_000)
            val sec = JSONObject(t ?: "")
                .optJSONObject("aweme_detail")?.optJSONObject("author")
                ?.optString("sec_uid").orEmpty()
            if (sec.isNotBlank()) {
                DebugLog.log("DY2", "详情接口反查 sec_uid 成功 ${sec.take(12)}…")
                return sec
            }
        }
        DebugLog.log("DY2", "详情接口反查 sec_uid 失败（${DouyinSign.lastStatus}），试分享页")
        // ② 分享页静态 HTML
        runCatching {
            DouyinSign.navigate(w, "https://www.iesdouyin.com/share/video/$awemeId/", 15_000)
            delay(1_500)
            val html = runCatching {
                DouyinSign.unquote(
                    DouyinSign.eval(w, "(document.documentElement.innerHTML.slice(0,500000))"),
                )
            }.getOrDefault("")
            val sec = Regex("MS4wLjABAAAA[0-9A-Za-z_-]{20,}").find(html)?.value.orEmpty()
            if (sec.isNotBlank()) {
                DebugLog.log("DY2", "分享页反查 sec_uid 成功 ${sec.take(12)}…")
                return sec
            }
        }
        runCatching { backToFeed() }
        DebugLog.log("DY2", "视频 $awemeId 两条反查路都没拿到 sec_uid")
        return ""
    }

    // ── 写操作：点赞 / 收藏 / 关注 ──────────────────────────────────────────

    private fun csrfHeader(): Map<String, String> {
        val csrf = runCatching { DouyinSign.cookieValue("passport_csrf_token") }.getOrDefault("")
        return if (csrf.isBlank()) emptyMap() else mapOf("x-secsdk-csrf-token" to csrf)
    }

    /**
     * 点赞。走页面自己的 XHR（SDK 现签），body 用官方那一套
     * `aweme_id=&item_type=0&type=1`；裸 fetch 会被 Argus 挡成「签名不对」，
     * 于是点赞看着成功、官方 App 里查不到。
     */
    suspend fun digg(awemeId: String, want: Boolean): Boolean {
        val w = web ?: return false
        if (awemeId.isBlank()) return false
        val act = if (want) "1" else "0"
        val q = baseParams().apply {
            put("aweme_id", awemeId)
            put("item_type", "0")
            put("type", act)
            put("msToken", runCatching { DouyinSign.msToken(w) }.getOrDefault(""))
        }
        val body = "aweme_id=$awemeId&item_type=0&type=$act"
        val text = runCatching {
            DouyinSign.xhrPost(w, "/aweme/v1/web/commit/item/digg/", q, body, 8_000, csrfHeader(), signBody = true)
        }.getOrNull()
        val o = runCatching { JSONObject(text ?: "") }.getOrNull()
        val ok = o != null && o.optInt("status_code", -1) == 0
        lastNote = if (ok) "点赞已同步" else "点赞返回 ${(text ?: "无").take(100)}"
        DebugLog.log("DY2", lastNote)
        return ok
    }

    /** 收藏动作：先试几条写接口，全被挡就退回「打开详情页点那颗收藏」——那条一定过 */
    private val collectPaths = listOf(
        "/aweme/v1/web/commit/item/collect/",
        "/aweme/v1/web/aweme/collect/",
        "/aweme/v1/web/commit/collect/",
    )

    suspend fun collect(awemeId: String, want: Boolean): Boolean {
        val w = web ?: return false
        if (awemeId.isBlank()) return false
        if (!loggedIn()) {
            lastNote = "收藏要登录抖音"
            return false
        }
        val act = if (want) "1" else "0"
        val tried = StringBuilder()
        for (path in collectPaths) {
            val q = baseParams().apply {
                put("aweme_id", awemeId)
                put("item_type", "0")
                put("action", act)
                put("type", act)
                put("msToken", runCatching { DouyinSign.msToken(w) }.getOrDefault(""))
            }
            val body = "aweme_id=$awemeId&item_type=0&action=$act&type=$act"
            val text = runCatching {
                DouyinSign.xhrPost(w, path, q, body, 8_000, csrfHeader(), signBody = true)
            }.getOrNull()
            val o = runCatching { JSONObject(text ?: "") }.getOrNull()
            if (o != null && o.optInt("status_code", -1) == 0) {
                lastNote = "收藏已同步"
                return true
            }
            tried.append(path.substringAfterLast('/').ifBlank { "?" }).append(':')
                .append((text ?: "无").take(60)).append(' ')
        }
        // 接口全被挡：走页面点按（请求是页面自己发的，官方一定认）
        val r = runCatching { DouyinSign.collectByClick(w, awemeId, want) }.getOrDefault("ERR")
        DebugLog.log("DY2", "收藏点按=$r 接口试过=$tried")
        lastNote = when (r) {
            "OK" -> "收藏已同步"
            "NOEFFECT" -> "点了收藏，官方没响应"
            "NOBTN" -> "收藏按钮没找到（详情页没铺开）"
            "NOLOGIN" -> "收藏要登录抖音"
            else -> "收藏失败（${tried.take(60)}）"
        }
        return r == "OK"
    }

    /** 关注态内存缓存：同一条 UP 10 分钟内不再重复拉 10KB 的 profile（每次刷到都查太费流量） */
    private val followStateCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Boolean, Long>>()
    private const val FOLLOW_TTL_MS = 10 * 60_000L

    /** 关注 / 取关：借旧分区那套（接口优先，接口不认就点页面上的按钮） */
    suspend fun follow(secUid: String, want: Boolean): Boolean {
        val w = web ?: return false
        if (secUid.isBlank()) return false
        val r = runCatching { DouyinApi.setFollow(w, secUid, "", want) }.getOrDefault("FAIL:ERR")
        val ok = r == "API" || r == "CLICK"
        if (ok) followStateCache[secUid.trim()] = want to System.currentTimeMillis()
        DebugLog.log("FOLLOW", "关注写 sec=${secUid.take(14)}… want=$want 结果=$r ok=$ok")
        return ok
    }

    /**
     * ★ 25.63.24：查「这个 UP 我到底关注没有」。
     *
     * 问题：推荐流/搜索接口给回来的 author.follow_status 经常是缺的（或者 0），
     * 以前 UI 直接把缺失当未关注 → 头像下面一直挂个加号，关注过的 UP 也显示没关注。
     * 这里用和「UP 空间」同一条已经验证能通的页面 XHR 打 user/profile/other，
     * 读 user.follow_status（1/2=已关注，0=未关注）。调用方拿到后写进 DyFollow 本机记忆。
     */
    suspend fun followState(secUid: String): Boolean? {
        val s = secUid.trim()
        if (s.isBlank()) return null
        followStateCache[s]?.let { (st, at) ->
            if (System.currentTimeMillis() - at < FOLLOW_TTL_MS) return st
        }
        val w = web ?: run {
            DebugLog.log("FOLLOW", "关注态查不了：取数页没起来")
            return null
        }
        val p = newBaseParams().apply {
            put("sec_user_id", s)
            runCatching { DouyinSign.msToken(w) }.getOrDefault("")
                .takeIf { it.isNotBlank() }?.let { put("msToken", it) }
        }
        var text = runCatching {
            withTimeoutOrNull(8_000) {
                DouyinSign.xhr(w, "/aweme/v1/web/user/profile/other/", p, 6_500)
            }
        }.getOrNull()
        if (text.isNullOrBlank() || text.trimStart().startsWith("<")) {
            // XHR 空包时和评论一样退回页面 SDK 签名后 fetch
            text = runCatching {
                withTimeoutOrNull(8_000) {
                    signedJson("/aweme/v1/web/user/profile/other/", p, "关注态", 6_000)
                }
            }.getOrNull()
        }
        if (text.isNullOrBlank() || text.trimStart().startsWith("<")) {
            DebugLog.log("FOLLOW", "关注态 空手 sec=${s.take(14)}… 状态=${DouyinSign.lastStatus}")
            return null
        }
        val o = runCatching { JSONObject(text) }.getOrNull()
        val u = o?.optJSONObject("user")
        val fs = when {
            u == null -> -1
            u.has("follow_status") -> u.optInt("follow_status", -1)
            u.optJSONObject("relation")?.has("follow_status") == true ->
                u.optJSONObject("relation")!!.optInt("follow_status", -1)
            else -> -1
        }
        val res = when (fs) {
            1, 2 -> true
            0 -> false
            else -> null
        }
        if (res != null) followStateCache[s] = res to System.currentTimeMillis()
        DebugLog.log("FOLLOW", "关注态 sec=${s.take(14)}… follow_status=$fs -> ${res ?: "未知"}")
        return res
    }

    // ── 评论 / 楼中楼 ────────────────────────────────────────────────────────

    data class CmPage(val list: List<DouyinApi.Comment>, val cursor: Long, val hasMore: Boolean)

    /** 主评论列表（和推荐流同一条路，签名交给页面自己补） */
    suspend fun comments(awemeId: String, cursor: Long = 0, count: Int = 20): CmPage? {
        if (awemeId.isBlank()) return null
        val p = baseParams()
        p["aweme_id"] = awemeId
        p["cursor"] = cursor.toString()
        p["count"] = count.toString()
        p["item_type"] = "0"
        val path = "/aweme/v1/web/comment/list/"
        // ★ 25.63.44：评论接口的取数顺序改了。以前固定先等页面 XHR 的 9 秒超时，
        //   超时后再跑「页面签名 + 自家签名」两套，用户看到的就是点开评论白屏 5 秒以上。
        //   现在：① 页面 XHR 只给 2.5 秒 → ② 裸 fetch → ③ 全都不行才走完整签名链。
        // ★ 25.63.46：串行还是慢（日志里 0.2s 空壳 + 0.2s 空壳 + 2.4s 签名 ≈ 3 秒）。
        //   改成**两路并发**：页面 XHR 和「自家签名 + fetch」同时发，谁先拿到有效报文用谁。
        //   签名那一路把自家 aBogus 放在前面 —— 日志里真正出数据的正是它。
        val body = coroutineScope {
            val done = CompletableDeferred<String?>()
            val left = java.util.concurrent.atomic.AtomicInteger(2)
            fun finish(v: String?) {
                if (v != null) {
                    done.complete(v)
                } else if (left.decrementAndGet() <= 0) {
                    done.complete(null)
                }
            }
            launch(Dispatchers.IO) {
                val x = runCatching { web?.let { DouyinSign.xhr(it, path, p, 2_500) } }.getOrNull()
                val ok = if (!x.isNullOrBlank() && !x.trimStart().startsWith("<") && x.length > 60) {
                    DebugLog.log("DY2", "评论 走页面 XHR 长度=${x.length}")
                    x
                } else {
                    null
                }
                finish(ok)
            }
            launch(Dispatchers.IO) {
                finish(runCatching { commentSignedBody(path, p) }.getOrNull())
            }
            withTimeoutOrNull(9_000) { done.await() }
        } ?: return null
        // 一页评论 90~180KB，解析同样挪开主线程（评论面板打开那一下的卡顿就是它）
        return withContext(Dispatchers.Default) { parseCm(body, cursor) }
    }

    /** 评论接口专用：自家 aBogus 优先（日志里只有它稳定出数据），失败再试页面 SDK 签名 */
    private suspend fun commentSignedBody(
        path: String,
        p: Map<String, String>,
    ): String? {
        val w = web ?: return null
        val q = qs(p)
        val ab2 = runCatching { DouyinSign.aBogus(w, q) }.getOrDefault("")
        if (ab2.isNotBlank()) {
            val body = fetchText(path, p + ("a_bogus" to ab2), timeoutMs = 8_000, logTag = "评论")
            if (!body.isNullOrBlank() && (body.contains("\"comments\"") || body.contains("\"cursor\""))) {
                DebugLog.log("DY2", "评论 自家签名后拿到 ${body.length}")
                return body
            }
        }
        val ab = runCatching { DouyinSign.pageABogus(w, "$HOST$path?$q") }.getOrDefault("")
        if (ab.isNotBlank()) {
            val body = fetchText(path, p + ("a_bogus" to ab), timeoutMs = 8_000, logTag = "评论")
            if (!body.isNullOrBlank() && (body.contains("\"comments\"") || body.contains("\"cursor\""))) {
                DebugLog.log("DY2", "评论 页面 SDK 签名后拿到 ${body.length}")
                return body
            }
        }
        return null
    }

    /**
     * 楼中楼：某一条评论下面的回复。
     *
     * ★ 根因修复（用户反馈「点开楼中楼显示的是下方的一级评论」）：
     *   旧实现把主评论接口 /comment/list/ + comment_id 当成楼中楼通道。但抖音的
     *   /comment/list/ 根本不认 comment_id，返回的仍是这条视频的一级评论列表；
     *   代码再把「id != 被展开条」的评论全当回复，于是点开看到的就是下面那批一级评论。
     *
     *   现在改成真正的楼中楼接口 /comment/list/reply/，参数是老抖音分区实测过的
     *   item_id / aweme_id + comment_id + cut_version=1 + item_type=0，走页面签名 XHR。
     *   只有 reply 接口确实空手时，才退到主评论通道，并且严格按 reply_id 归属过滤，
     *   绝不再把一级评论冒充成回复。
     */
    suspend fun replies(
        awemeId: String,
        commentId: String,
        cursor: Long = 0,
        count: Int = 20,
        expectReply: Int = 0,
        expectText: String = "",
        expectUser: String = "",
        expectIndex: Int = -1,
    ): CmPage? {
        if (awemeId.isBlank() || commentId.isBlank()) return null
        // ★ 25.63.44：点击法要先把隐藏页整页导航到视频页 —— 一次就是好几兆的 JS/CSS
        //   （流量统计里「其他/未归类」55MB 的大头就是它）。所以先花 2.5 秒试一次
        //   楼中楼接口：能出数据就完全不用导航，出不来再点。
        if (cursor == 0L) {
            val quick = runCatching { repliesQuick(awemeId, commentId, count) }.getOrNull()
            if (quick != null && quick.list.isNotEmpty()) {
                DebugLog.log("DY2", "楼中楼 接口直取 cid=$commentId 拿到=${quick.list.size}（没导航）")
                return quick
            }
        }
        // ★ 25.63.26：楼中楼接口 /comment/list/reply/ 的网页 XHR 在 25.63.25 日志里
        //   依然是「状态=200 长度=0」（四档参数全空、app 接口 0 条、ies 报 Url doesn't match）。
        //   老抖音分区实测唯一能出数据的是「点击法」：把隐藏页导航到视频页、点开评论区、
        //   找到这条评论点「展开 N 条回复」，让页面自己发请求/渲染，捡它的 JSON 或读 DOM。
        //   这里重新把这条路接回来，用 pubWeb（和发评论共用一把锁，互不打断）。
        val budget = if (cursor == 0L) 75_000L else 30_000L
        return withTimeoutOrNull(budget) {
            val pw = DouyinSign.pubWeb
            // ★ 25.63.44：换一条视频才允许再整页导航一次，同一条视频 12 秒内不重复导航
            //   （页面还停在那一页上，DOM 便宜；换页才是真烧流量）。
            val nowMs = android.os.SystemClock.elapsedRealtime()
            val ok = cursor == 0L && !(clickAweme != awemeId && nowMs - clickAt < 12_000L) &&
                (clickDead[awemeId]?.let { nowMs - it < 1_800_000L } != true)
            val page = pw?.takeIf { ok }
            if (page != null) {
                clickAt = nowMs
                clickAweme = awemeId
                val t0 = System.currentTimeMillis()
                val dom = runCatching {
                    com.lihuan.bili.data.DouyinApi.repliesByClickingPub(
                        page, awemeId, commentId, expectReply, expectText, expectUser, expectIndex,
                    )
                }.onFailure {
                    DebugLog.log("DY2", "楼中楼 点击法异常 ${it.javaClass.simpleName}: ${it.message}")
                }.getOrDefault(emptyList())
                DebugLog.log(
                    "DY2",
                    "楼中楼 点击法 cid=$commentId 拿到=${dom.size} 期望=$expectReply " +
                        "耗时=${System.currentTimeMillis() - t0}ms",
                )
                if (dom.isNotEmpty()) {
                    // ★ 25.63.44：点完立刻排队退空白，别让 PC 站留在视频页自己往下播
                    runCatching { DouyinSign.retireLater(page, 4_000) }
                    return@withTimeoutOrNull CmPage(dom, dom.size.toLong(), false)
                }
                // ★ 25.63.47：网页版本身就 404（被跳到 /jingxuan）时记一笔，
                //   这条视频 30 分钟内不再试点开评论区 —— 省下每次 8~12 秒和整页流量。
                val pp = runCatching {
                    DouyinSign.unquote(DouyinSign.eval(page, "location.pathname"))
                }.getOrDefault("")
                if (pp.contains("jingxuan")) {
                    clickDead[awemeId] = nowMs
                    DebugLog.log("REPLY", "点击法 网页版打不开（落在 $pp），这条视频 30 分钟内不再点")
                }
                runCatching { DouyinSign.retireLater(page, 2_000) }
            }
            // 点击法也空手时才退回原来的接口通道（偶尔接口会恢复）
            repliesInner(awemeId, commentId, cursor, count)
        }
    }

    /** 楼中楼接口真正吃的参数集：不要 aweme_id / verifyFp / channel_id 这些多余的（多给反而回 200+0 字节） */
    private fun replyQuery(
        w: WebView,
        awemeId: String,
        commentId: String,
        cursor: Long,
        count: Int,
        key: String = "item_id",
    ): LinkedHashMap<String, String> {
        val ms = runCatching { DouyinSign.cookieValue("msToken") }.getOrDefault("")
            .takeIf { it.length > 20 } ?: ""
        val wid = runCatching { DouyinSign.cookieValue("webid") }.getOrDefault("")
            .takeIf { it.length >= 15 } ?: ""
        return linkedMapOf(
            "device_platform" to "webapp",
            "aid" to "6383",
            "channel" to "channel_pc_web",
            key to awemeId,
            "comment_id" to commentId,
            "cut_version" to "1",
            "cursor" to cursor.toString(),
            "count" to count.coerceAtLeast(3).toString(),
            "item_type" to "0",
            "update_version_code" to "170400",
            "pc_client_type" to "1",
            "pc_libra_divert" to "Windows",
            "version_code" to "170400",
            "version_name" to "17.4.0",
            "cookie_enabled" to "true",
            "screen_width" to "1920",
            "screen_height" to "1080",
            "browser_language" to "zh-CN",
            "browser_platform" to "Win32",
            "browser_name" to "Chrome",
            "browser_version" to "131.0.0.0",
            "browser_online" to "true",
            "engine_name" to "Blink",
            "engine_version" to "131.0.0.0",
            "os_name" to "Windows",
            "os_version" to "10",
            "cpu_core_num" to "8",
            "device_memory" to "8",
            "platform" to "PC",
            "downlink" to "10",
            "effective_type" to "4g",
            "round_trip_time" to "50",
            "webid" to wid,
            "msToken" to ms,
        )
    }

    /**
     * ★ 25.63.44：楼中楼的「便宜探针」——只发一次页面 XHR（2.5 秒），不导航、不点击。
     * 出得来就用，出不来才让调用方走点击法（整页导航，贵且慢）。
     */
    private suspend fun repliesQuick(awemeId: String, commentId: String, count: Int): CmPage? {
        val w = web ?: return null
        val p = replyQuery(w, awemeId, commentId, 0, count)
        val x = runCatching {
            DouyinSign.xhr(w, "/aweme/v1/web/comment/list/reply/", p, 2_500)
        }.getOrNull()
        if (x.isNullOrBlank() || x.length < 60 || x.trimStart().startsWith("<")) return null
        return parseReplyBody(x, 0, "探针XHR")
    }

    private suspend fun parseReplyBody(body: String?, cursor: Long, tag: String): CmPage? {
        if (body.isNullOrBlank()) return null
        val o = firstJson(body) ?: return null
        val code = o.optInt("status_code", 0)
        if (code != 0) {
            DebugLog.log("REPLY", "楼中楼 $tag 业务码=$code msg=${o.optString("status_msg").take(40)}")
            return null
        }
        val arr = o.optJSONArray("comments") ?: return null
        if (arr.length() == 0) return null
        val out = ArrayList<DouyinApi.Comment>(arr.length())
        for (i in 0 until arr.length()) {
            val c = arr.optJSONObject(i) ?: continue
            out.add(DouyinApi.parseComment(c, "r$i", cursor.toInt(), withReplies = false))
        }
        if (out.isEmpty()) return null
        val next = o.optLong("cursor", cursor + out.size)
        return CmPage(out.distinctBy { it.id }, next, o.optInt("has_more", 0) != 0)
    }

    private suspend fun repliesInner(
        awemeId: String,
        commentId: String,
        cursor: Long,
        count: Int,
    ): CmPage? {
        val t0 = System.currentTimeMillis()
        fun el() = System.currentTimeMillis() - t0
        val path = "/aweme/v1/web/comment/list/reply/"

        val w = web
        if (w == null) {
            DebugLog.log("DY2", "楼中楼 取数页还没起来，先不跑（${el()}ms）")
            lastNote = "取数页还没起来，等一下再点"
            return null
        }
        DebugLog.log("DY2", "楼中楼 开始 cid=$commentId cursor=$cursor count=$count 登录=${loggedIn()}")

        // ① 页面签名 XHR 打真正的楼中楼接口（item_id 版）
        val q1 = replyQuery(w, awemeId, commentId, cursor, count, "item_id")
        val x1 = runCatching {
            withTimeoutOrNull(7_000) { DouyinSign.xhr(w, path, q1, 6_000) }
        }.getOrNull()
        DebugLog.log("REPLY", "楼中楼 ①xhr 状态=${DouyinSign.lastStatus} 长度=${x1?.length ?: 0} 耗时=${el()}ms")
        parseReplyBody(x1, cursor, "①xhr")?.let {
            DebugLog.log("DY2", "楼中楼 ①xhr 拿到 ${it.list.size} 条 ${el()}ms")
            return it
        }

        // ② 页面 SDK 现算 a_bogus，再 fetch 一次同一接口（有些版本 XHR 被拦、带 a_bogus 的 fetch 能过）
        runCatching {
            val qs0 = qs(q1)
            val ab = withTimeoutOrNull(4_000) { DouyinSign.pageABogus(w, "$HOST$path?$qs0") }.orEmpty()
            DebugLog.log("REPLY", "楼中楼 ②页面签名=${ab.length} 耗时=${el()}ms")
            if (ab.isNotBlank()) {
                val body = getJson(
                    path,
                    q1 + ("a_bogus" to ab),
                    timeoutMs = 8_000,
                    logTag = "楼中楼②",
                )
                DebugLog.log("REPLY", "楼中楼 ②fetch 长度=${body?.length ?: 0} 耗时=${el()}ms")
                parseReplyBody(body, cursor, "②fetch")?.let {
                    DebugLog.log("DY2", "楼中楼 ②fetch 拿到 ${it.list.size} 条 ${el()}ms")
                    return it
                }
            }
        }

        // ③ aweme_id 参数变体（老版本只认这个）
        val q3 = replyQuery(w, awemeId, commentId, cursor, count, "aweme_id")
        val x3 = runCatching {
            withTimeoutOrNull(4_000) { DouyinSign.xhr(w, path, q3, 3_500) }
        }.getOrNull()
        DebugLog.log("REPLY", "楼中楼 ③aweme_id xhr 状态=${DouyinSign.lastStatus} 长度=${x3?.length ?: 0} 耗时=${el()}ms")
        parseReplyBody(x3, cursor, "③aweme_id")?.let {
            DebugLog.log("DY2", "楼中楼 ③aweme_id 拿到 ${it.list.size} 条 ${el()}ms")
            return it
        }

        // ④ 主评论通道兜底：只认「被展开那条」自带的 reply_comment / reply_id 指向它的，
        //    绝不再把别人的楼中楼算进来。主评论列表走页面 XHR 一般只要 400ms。
        run {
            val p = baseParams()
            p["aweme_id"] = awemeId
            p["cursor"] = cursor.toString()
            p["count"] = "20"
            p["item_type"] = "0"
            p["comment_id"] = commentId
            val x = runCatching {
                withTimeoutOrNull(6_000) { DouyinSign.xhr(w, "/aweme/v1/web/comment/list/", p, 5_500) }
            }.getOrNull() ?: runCatching {
                withTimeoutOrNull(6_000) { signedJson("/aweme/v1/web/comment/list/", p, "楼中楼④", 4_000) }
            }.getOrNull()
            if (!x.isNullOrBlank() && x.length > 60) {
                val sub = ArrayList<DouyinApi.Comment>()
                runCatching {
                    val o = firstJson(x) ?: return@runCatching
                    o.optJSONArray("comments")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            val c = arr.optJSONObject(i) ?: continue
                            val cid = c.optString("cid").ifBlank { c.optString("comment_id") }
                            // 顶层评论 reply_id 明确指向被展开条
                            if (c.optString("reply_id") == commentId && cid != commentId) {
                                val pc = DouyinApi.parseComment(c, "$cursor.i$i", cursor.toInt(), withReplies = false)
                                if (pc.id.isNotBlank() && sub.none { s -> s.id == pc.id }) sub.add(pc)
                            }
                            // 只有「被展开的那条主评论」自带的 reply_comment 才是它的楼中楼
                            if (cid == commentId) {
                                c.optJSONArray("reply_comment")?.let { nested ->
                                    for (k in 0 until nested.length()) {
                                        nested.optJSONObject(k)?.let { rc ->
                                            val pc = DouyinApi.parseComment(rc, "$cursor.$i.$k", cursor.toInt(), withReplies = false)
                                            if (pc.id.isNotBlank() && pc.id != commentId && sub.none { s -> s.id == pc.id }) {
                                                sub.add(pc)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                DebugLog.log("REPLY", "楼中楼 ④主评论兜底 长度=${x.length} 认出=${sub.size} 耗时=${el()}ms")
                if (sub.isNotEmpty()) return CmPage(sub, cursor, false)
            } else {
                DebugLog.log("REPLY", "楼中楼 ④主评论兜底 空手 状态=${DouyinSign.lastStatus} 耗时=${el()}ms")
            }
        }

        // ⑤ App 端老接口（aweme.snssdk.com，快）
        val app = appReplies(awemeId, commentId, cursor, maxOf(count, 20))
        DebugLog.log("REPLY", "楼中楼 ⑤app 条=${app?.list?.size ?: 0} 耗时=${el()}ms")
        if (app != null && app.list.isNotEmpty()) {
            DebugLog.log("DY2", "楼中楼 ⑤app 拿到 ${app.list.size} 条 ${el()}ms")
            return app
        }

        // ⑥ iesdouyin 老接口（免签，OkHttp 直连）
        val leg = legacyReplies(awemeId, commentId, cursor, maxOf(count, 20))
        DebugLog.log("REPLY", "楼中楼 ⑥ies 条=${leg?.list?.size ?: 0} 耗时=${el()}ms")
        if (leg != null && leg.list.isNotEmpty()) {
            DebugLog.log("DY2", "楼中楼 ⑥ies 拿到 ${leg.list.size} 条 ${el()}ms")
            return leg
        }

        DebugLog.log("DY2", "楼中楼 全部空手 ${el()}ms " + lastNote.take(40))
        lastNote = "回复没取到（${el()}ms）"
        return null
    }

    /** 楼中楼最后一个便宜备胎：iesdouyin 的 v2 接口，免网页签名 */
    private suspend fun legacyReplies(
        awemeId: String,
        commentId: String,
        cursor: Long,
        count: Int,
    ): CmPage? = withContext(Dispatchers.IO) {
        runCatching {
            withTimeoutOrNull(4_000) {
                val ck = runCatching { DouyinSign.cookie() }.getOrDefault("")
                val url = "https://www.iesdouyin.com/web/api/v2/comment/list/reply/?" +
                    "item_id=$awemeId&comment_id=$commentId&cursor=$cursor&count=$count&aid=1128"
                val req = okhttp3.Request.Builder()
                    .url(url)
                    .header("User-Agent", DouyinSign.DESKTOP_UA)
                    .header("Referer", "https://www.douyin.com/video/$awemeId")
                    .apply { if (ck.isNotBlank()) header("Cookie", ck) }
                    .build()
                val body = http.newCall(req).execute().use { it.body?.string().orEmpty() }
                parseReplyBody(body, cursor, "⑥ies")
            }
        }.getOrNull()
    }

    private val http by lazy {
        okhttp3.OkHttpClient.Builder()
            .connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(12, java.util.concurrent.TimeUnit.SECONDS)
            .addInterceptor(DouyinSign.cookieInterceptor)
            .build()
    }

    /**
     * 楼中楼第三备胎：App 端的老接口（aweme.snssdk.com），不吃网页签名，
     * 只要 comment_id / aweme_id 对就回 JSON。网页那两条都空手的时候靠它。
     */
    private suspend fun appReplies(
        awemeId: String,
        commentId: String,
        cursor: Long,
        count: Int,
    ): CmPage? = withContext(Dispatchers.IO) {
        val url = "https://aweme.snssdk.com/aweme/v1/comment/list/reply/?" +
            "aweme_id=$awemeId&comment_id=$commentId&cursor=$cursor&count=$count" +
            "&aid=1128&app_name=aweme&device_platform=android&version_code=290000"
        runCatching {
            withTimeoutOrNull(3_000) {
                val req = okhttp3.Request.Builder()
                    .url(url)
                    .header(
                        "User-Agent",
                        "com.ss.android.ugc.aweme/290000 (Linux; U; Android 14; zh_CN; Pixel 7; " +
                            "Build/UQ1A.240105.004; Cronet/58.0.2991.0)",
                    )
                    .build()
                val body = http.newCall(req).execute().use { it.body?.string().orEmpty() }
                if (body.isBlank() || body.trimStart().startsWith("<")) return@withTimeoutOrNull null
                // ★ App 端接口的响应是「两段 JSON 拼在一起」：
                //   {"comments":[...]}\n{"log_pb":{...}}
                //   直接 JSONObject(body) 一定抛异常，于是这条路永远返回 null，
                //   而且外面 runCatching 把异常吞了 —— 日志里只剩个「没拿到」。
                val o = firstJson(body) ?: return@withTimeoutOrNull null
                if (o.optInt("status_code", 0) != 0) return@withTimeoutOrNull null
                val arr = o.optJSONArray("comments") ?: return@withTimeoutOrNull null
                val out = ArrayList<DouyinApi.Comment>(arr.length())
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let {
                        out.add(DouyinApi.parseComment(it, "A$i", cursor.toInt(), withReplies = false))
                    }
                }
                val next = o.optLong("cursor", cursor + out.size)
                CmPage(out, next, o.optInt("has_more", 0) == 1)
            }
        }.getOrNull()
    }

    /**
     * 抖的 App 接口经常把「数据 JSON + log_pb JSON」两段拼一起返回：
     *   {"comments":[...]}\n{"log_pb":{...}}
     * 直接 JSONObject(整段) 必然抛异常，异常又被外层 runCatching 吞掉，
     * 表现就是「这条路永远返回 null，日志里什么都没有」。这里只取第一段完整对象。
     */
    private fun firstJson(raw: String): JSONObject? {
        val s = raw.trim()
        if (s.isEmpty() || s.startsWith("<")) return null
        val start = s.indexOf('{')
        if (start < 0) return null
        var depth = 0
        var inStr = false
        var esc = false
        for (i in start until s.length) {
            val ch = s[i]
            if (inStr) {
                when {
                    esc -> esc = false
                    ch == '\\' -> esc = true
                    ch == '"' -> inStr = false
                }
            } else {
                when (ch) {
                    '"' -> inStr = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) {
                            return runCatching { JSONObject(s.substring(start, i + 1)) }.getOrNull()
                        }
                    }
                }
            }
        }
        return runCatching { JSONObject(s.substring(start)) }.getOrNull()
    }

    private fun parseCm(body: String, cursor: Long): CmPage? {
        val o = firstJson(body) ?: return null
        val arr = o.optJSONArray("comments") ?: return CmPage(emptyList(), cursor, false)
        val out = ArrayList<DouyinApi.Comment>(arr.length())
        for (i in 0 until arr.length()) {
            val c = arr.optJSONObject(i) ?: continue
            out.add(DouyinApi.parseComment(c, "$cursor", cursor.toInt()))
        }
        val next = o.optLong("cursor", cursor)
        return CmPage(out, next, o.optInt("has_more", 0) != 0)
    }

    /** ★ 25.63.29：最近一次发成功的评论（带真实 cid）——界面插本地那条时用它，重开也能靠 cid 对齐 */
    @Volatile var lastPubComment: DouyinApi.Comment? = null

    /** 发评论 / 回复。成功返回空串，失败返回一句给人看的短句 */
    suspend fun publishComment(
        awemeId: String,
        text: String,
        replyId: String = "",
        replyToReplyId: String = "",
    ): String {
        val t = text.trim()
        if (t.isEmpty()) return "先写点什么"
        if (!loggedIn()) return "抖音还没登录"
        // ★ 25.63.47：以前这里见到 authDead 就直接拒绝发。现在先探一次真登录态：
        //   探针说还在线就当场撤销误判（25.63.46 的误判就是这么来的），别让用户以为被踢了。
        if (authDead) {
            val alive = probeSession(force = true)
            if (alive == true) {
                clearAuthDead()
                DebugLog.log("AUTH", "发评论前探针说登录仍有效，撤销之前的失效判定")
            } else {
                return "抖音登录已失效，请重新登录后再发评论"
            }
        }
        // ★ 25.63.20：comment/publish 接口这条路实测稳定回 status_code=5（截图里「状态码 5」就是它）。
        //   老抖音分区早就踩过这个坑（24.43~24.69 一路试出来的结论）：唯一稳定能成的是
        //   「页面直发」—— 真导航到视频页、把字插进输入框、点发送按钮，由页面自己的 SDK
        //   带全套指纹发出去，官方端可见。这里直接复用那套（先页面直发，不成再回头试一次
        //   签名接口），用的是发评论专用页，不会把抖新这只取数页导走。
        // 登录后发评论页刚被重建时可能还没挂回来，先等最多 4 秒
        if (DouyinSign.pubWeb == null) {
            withTimeoutOrNull(4_000) {
                while (DouyinSign.pubWeb == null) delay(150)
            }
        }
        val pw = DouyinSign.pubWeb ?: web ?: return "页面还没准备好，等一下再发"
        DebugLog.log(
            "CM",
            "抖新发评论 开始 aweme=$awemeId 字数=${t.length} 回复=$replyId/$replyToReplyId " +
                "登录=${loggedIn()} pub页=${DouyinSign.pubWeb != null} 取数页=${web != null}",
        )
        // ★ 25.63.24：修正回复参数传反的 bug。
        //   DouyinApi.publishComment 读的是 replyTo.id（主评论 id）和 replyTo.replyTo（楼中楼子评论 id）。
        //   以前这里把 id 填成子评论 id、replyTo 填成主评论 id，结果回复根本发不到正确的地方。
        val replyTo = if (replyId.isNotBlank() && replyId != "0") {
            DouyinApi.Comment(
                id = replyId,
                user = "",
                avatar = "",
                text = "",
                likes = "0",
                replyTo = replyToReplyId,
            )
        } else {
            null
        }
        return try {
            val c = DouyinApi.publishComment(
                web = pw,
                awemeId = awemeId,
                text = t,
                replyTo = replyTo,
                myAvatar = DouyinApi.myAvatar(),
                myName = DouyinApi.myName(),
            )
            lastPubComment = c
            DebugLog.log("DY2", "发评论 成功 aweme=$awemeId id=${c.id}")
            ""
        } catch (e: DouyinApi.NeedLogin) {
            // ★ 25.63.47：别听写接口一句话就判死。发评论/回复回 code=8 时探一次登录态：
            //   探针说在线 → 只是这一次请求被拒，给一句普通失败；探针判不了 → 原样透传；
            //   探针明确 8 → 才真的置失效（这时才弹重登）。
            val alive = probeSession(force = true)
            DebugLog.log("CM", "抖新发评论 要登录：${e.message} 探针=${alive}")
            when (alive) {
                true -> "这次没发出去（抖音拒了本次请求），过会儿再试"
                null -> e.message ?: "抖音还没登录"
                false -> {
                    markAuthDead("发评论时服务端回未登录，探针也确认了")
                    "抖音登录已失效，请重新登录后再发评论"
                }
            }
        } catch (e: DouyinApi.ApiError) {
            DebugLog.log("CM", "抖新发评论 失败：${e.message}")
            e.message?.take(60) ?: "没发出去，过会儿再试"
        } catch (e: Throwable) {
            DebugLog.log("CM", "抖新发评论 异常 ${e.javaClass.simpleName}: ${e.message}")
            "没发出去（${e.message?.take(36) ?: e.javaClass.simpleName}）"
        }
    }

    // ── 带签名的读接口 ──────────────────────────────────────────────────────

    /**
     * 有些接口（搜索、热搜、联想、个人资料）裸 fetch 是拿不到数据的：
     * 服务端认 a_bogus，不带就回 200 + 一百来字节的空壳（用户看到的就是「没搜到」）。
     * 这里按可靠度排三级：
     *  ① 页面自己的 XHR（走页面的请求栈，SDK 会补签名）
     *  ② 让页面签名 SDK 现算 a_bogus，再把 URL 带上它去 fetch
     *  ③ 自家 DYSign 再算一次
     */
    private suspend fun signedJson(
        path: String,
        params: Map<String, String>,
        tag: String,
        timeoutMs: Long = 12_000,
    ): String? {
        val w = web ?: return null
        val x = runCatching { DouyinSign.xhr(w, path, params, 9_000) }.getOrNull()
        if (!x.isNullOrBlank() && x.trimStart().let { !it.startsWith("<") } && x.length > 60) {
            DebugLog.log("DY2", "$tag 走页面 XHR 长度=${x.length}")
            return x
        }
        val q = qs(params)
        val ab = runCatching { DouyinSign.pageABogus(w, "$HOST$path?$q") }.getOrDefault("")
        if (ab.isNotBlank()) {
            val body = fetchText(path, params + ("a_bogus" to ab), timeoutMs = timeoutMs, logTag = tag)
            if (!body.isNullOrBlank()) {
                DebugLog.log("DY2", "$tag 页面 SDK 签名后拿到 ${body.length}")
                return body
            }
        }
        val ab2 = runCatching { DouyinSign.aBogus(w, q) }.getOrDefault("")
        if (ab2.isNotBlank()) {
            val body = fetchText(path, params + ("a_bogus" to ab2), timeoutMs = timeoutMs, logTag = tag)
            if (!body.isNullOrBlank()) {
                DebugLog.log("DY2", "$tag 自家签名后拿到 ${body.length}")
                return body
            }
        }
        return null
    }

    // ── 搜索 ────────────────────────────────────────────────────────────────

    /**
     * 兜底：真把搜索页打开，等它把结果渲染出来，再从 DOM 里把视频 id 捡走。
     *
     * 为什么捡 DOM 而不是捡 SSR：搜索结果是页面异步拉的，返回的 HTML 里根本没有
     * _ROUTER_DATA（实测 72KB 空壳，一个 aweme_id 都没有）。页面自己去拉的时候带的是
     * 它自己的签名和 cookie，只要这台机登录过抖音，页面就能出结果——我们捡现成的。
     */
    private suspend fun searchByDom(kw: String, sort: Int): List<DouyinApi.Post>? {
        val w = web ?: return null
        val enc = runCatching { java.net.URLEncoder.encode(kw, "UTF-8") }.getOrDefault(kw)
        val url = "$HOST/search/$enc?type=general" + if (sort == 2) "&sort_type=1" else ""
        val js = "(function(){try{" +
            "var out=[],seen={};" +
            "var as=document.querySelectorAll('a[href*=\"/video/\"]');" +
            "for(var i=0;i<as.length&&out.length<30;i++){var a=as[i];" +
            "var h=a.getAttribute('href')||'';var m=h.match(/\\/video\\/(\\d+)/);if(!m)continue;" +
            "var id=m[1];if(seen[id])continue;seen[id]=1;" +
            "var img=a.querySelector('img');" +
            "var c=img?(img.getAttribute('src')||img.getAttribute('data-src')||''):'';" +
            "var t=(a.getAttribute('title')||a.innerText||'').replace(/\\s+/g,' ').slice(0,80);" +
            "out.push({id:id,c:c,t:t});}" +
            "return JSON.stringify(out)}catch(e){return 'ERR'}})()"
        runCatching { DouyinSign.navigate(w, url, 15_000) }
        var ids: List<Pair<String, String>> = emptyList()
        for (tryIdx in 0..5) {
            delay(700L)
            val txt = DouyinSign.unquote(runCatching { DouyinSign.eval(w, js) }.getOrDefault(""))
            if (txt.startsWith("ERR")) continue
            val a = runCatching { org.json.JSONArray(txt) }.getOrNull() ?: continue
            if (a.length() == 0) continue
            val got = ArrayList<Pair<String, String>>()
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val id = o.optString("id")
                if (id.isBlank()) continue
                got.add(id to o.optString("c"))
            }
            if (got.isNotEmpty()) {
                ids = got
                break
            }
        }
        // 一个视频链接都没抓到：多半是页面只给了个登录墙
        if (ids.isEmpty()) {
            val wall = DouyinSign.unquote(
                runCatching {
                    DouyinSign.eval(w, "(document.body?document.body.innerText:'').slice(0,300)")
                }.getOrDefault(""),
            )
            runCatching { DouyinSign.navigate(w, "$HOST/", 9_000) }
            if (wall.contains("登录")) {
                searchNeedLogin = true
                lastNote = "搜索要登录抖音"
            }
            DebugLog.log("DY2", "搜索页没抓到视频链接：${wall.replace("\n", " ").take(90)}")
            return null
        }
        DebugLog.log("DY2", "搜索页抓到 ${ids.size} 个视频 id，逐条换播放地址")
        val out = ArrayList<DouyinApi.Post>(ids.size)
        for ((id, cover) in ids.take(12)) {
            val p = detail(id) ?: continue
            out.add(if (p.cover.isBlank() && cover.isNotBlank()) p.copy(cover = cover) else p)
        }
        runCatching { DouyinSign.navigate(w, "$HOST/", 9_000) }
        if (out.isEmpty()) {
            lastNote = "抓到链接但换不出播放地址（${lastNote.take(40)}）"
        } else {
            DebugLog.log("DY2", "搜索兜底成 ${out.size} 条")
        }
        return out.ifEmpty { null }
    }

    /** 单条详情：搜索结果只给 id 的时候，用它换播放地址 */
    suspend fun detail(id: String): DouyinApi.Post? {
        if (id.isBlank()) return null
        val p = baseParams()
        p["aweme_id"] = id
        val txt = signedJson("/aweme/v1/web/aweme/detail/", p, "详情", 12_000) ?: return null
        val o = runCatching { JSONObject(txt) }.getOrNull() ?: return null
        val d = o.optJSONObject("aweme_detail") ?: return null
        return DouyinApi.parseList(org.json.JSONArray().put(d)).firstOrNull()
    }

    data class HotWord(val word: String, val hot: String)

    /** 抖音热搜榜 */
    suspend fun hotSearch(): List<HotWord> {
        val p = baseParams()
        p["detail_list"] = "1"
        p["source"] = "6"
        p["board_type"] = "0"
        p["board_sub_type"] = ""
        val text = signedJson("/aweme/v1/web/hot/search/list/", p, "热搜")
            ?: return domHot()
        val d = runCatching { JSONObject(text).optJSONObject("data") }.getOrNull() ?: return emptyList()
        val out = ArrayList<HotWord>()
        d.optJSONArray("word_list")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val w = o.optString("word").ifBlank { o.optString("sentence") }
                if (w.isBlank()) continue
                out.add(HotWord(w, hotText(o.optLong("hot_value", 0L))))
            }
        }
        if (out.isEmpty()) {
            // 老版本只给一串词
            d.optJSONArray("trending_list")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val w = arr.optString(i)
                    if (w.isNotBlank()) out.add(HotWord(w, ""))
                }
            }
        }
        if (out.isEmpty()) return domHot()
        return out
    }

    /** 热搜兜底：打开热搜榜页，把它 SSR 里的词捞出来 */
    private suspend fun domHot(): List<HotWord> {
        val w = web ?: return emptyList()
        val js = "(function(){try{" +
            "var r=window._ROUTER_DATA||window._SSR_HYDRATED_DATA||null;if(!r)return 'NONE';" +
            "var out=[],seen={};" +
            "function walk(o,d){if(!o||typeof o!=='object'||d>16||out.length>=60)return;" +
            "if(!Array.isArray(o)){var s=o.word||o.sentence;" +
            "if(typeof s==='string'&&s.length>1&&(o.hot_value!==undefined||o.sentence_id!==undefined||o.rank!==undefined)&&!seen[s]){" +
            "seen[s]=1;out.push({w:s,h:o.hot_value||0});}}" +
            "for(var k in o){if(k==='__proto__')continue;try{walk(o[k],d+1)}catch(e){}}}" +
            "walk(r,0);return JSON.stringify(out)}catch(e){return 'ERR'}})()"
        runCatching { DouyinSign.navigate(w, "$HOST/hot", 14_000) }
        var list: List<HotWord> = emptyList()
        for (tryIdx in 0..2) {
            if (tryIdx > 0) kotlinx.coroutines.delay(900L)
            val raw = runCatching { DouyinSign.eval(w, js) }.getOrDefault("")
            val txt = DouyinSign.unquote(raw)
            if (txt.isBlank() || txt.startsWith("NONE") || txt.startsWith("ERR")) continue
            val a = runCatching { org.json.JSONArray(txt) }.getOrNull() ?: continue
            if (a.length() == 0) continue
            val out = ArrayList<HotWord>()
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val word = o.optString("w")
                if (word.isBlank()) continue
                out.add(HotWord(word, hotText(o.optLong("h", 0L))))
            }
            if (out.isNotEmpty()) {
                list = out
                break
            }
        }
        runCatching { DouyinSign.navigate(w, "$HOST/", 9_000) }
        if (list.isNotEmpty()) DebugLog.log("DY2", "热搜走页面兜底 ${list.size} 条")
        return list
    }
    private fun hotText(n: Long): String = when {
        n >= 100_000_000L -> String.format(java.util.Locale.US, "%.1f亿", n / 100_000_000.0)
        n >= 10_000L -> String.format(java.util.Locale.US, "%.1f万", n / 10_000.0)
        n <= 0L -> ""
        else -> n.toString()
    }

    /** 输入时的联想词 */
    suspend fun suggest(kw: String): List<String> {
        val k = kw.trim()
        if (k.isBlank()) return emptyList()
        val p = baseParams()
        p["keyword"] = k
        p["count"] = "10"
        val text = signedJson("/aweme/v1/web/search/sug/", p, "联想", 6_000) ?: return emptyList()
        val o = runCatching { JSONObject(text) }.getOrNull() ?: return emptyList()
        val arr = o.optJSONArray("sug_list") ?: return emptyList()
        val out = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val s = arr.optJSONObject(i)?.optString("content").orEmpty()
            if (s.isNotBlank() && s !in out) out.add(s)
        }
        return out
    }

    /**
     * 搜索结果。sortType：0=综合，2=最新（时间）。offset 就是 cursor。
     *
     * ★ 25.63：网页版搜索对「没登录」的请求一律回
     * `{"status_code":2483,"status_msg":"请先登录，再继续搜索吧"}`（实测 105~127 字节，
     * 用户看到的就是「搜不出任何东西」）。所以这里先把 2483 翻成人话给 UI，
     * 参数也补齐成官方网页那份（msToken / search_id / enable_history / filter_selected），
     * 接口再不给就退到「真打开搜索页捡渲染结果」。
     */
    private var searchIdKey: String = ""
    private var searchIdVal: String = ""

    suspend fun search(kw: String, sortType: Int = 0, offset: Int = 0, count: Int = 20): Flow? {
        val k = kw.trim()
        if (k.isBlank()) return null
        searchNeedLogin = false
        val p = baseParams()
        p["keyword"] = k
        p["search_channel"] = "aweme_general"
        p["offset"] = offset.toString()
        p["count"] = count.toString()
        p["sort_type"] = sortType.toString()
        p["publish_time"] = "0"
        p["search_source"] = "normal_search"
        p["query_correct_type"] = "1"
        p["is_filter_search"] = "0"
        p["enable_history"] = "1"
        p["filter_selected"] = "{}"
        // ★ 同一次搜索的翻页必须带同一个 search_id：以前每页都新生成，
        //   服务端当成一次新搜索，翻页永远回第一页 → 去重后为空 → 「只有几条就到头」。
        val sidKey = "$k|$sortType"
        if (offset == 0 || sidKey != searchIdKey || searchIdVal.isBlank()) {
            searchIdKey = sidKey
            searchIdVal = System.currentTimeMillis().toString() + (1000..9999).random()
        }
        p["search_id"] = searchIdVal
        runCatching {
            val t = DouyinSign.msToken(web ?: return@runCatching "")
            if (t.isNotBlank()) p["msToken"] = t
        }
        // ① 接口（带签名）先试
        val text = signedJson("/aweme/v1/web/general/search/single/", p, "搜索", 18_000)
        var list: List<DouyinApi.Post> = emptyList()
        var next = (offset + count).toLong()
        var more = false
        if (text != null) {
            val o = runCatching { JSONObject(text) }.getOrNull()
            val code = o?.optInt("status_code", 0) ?: 0
            val msg = o?.optString("status_msg").orEmpty()
            if (code == 2483 || msg.contains("登录")) {
                searchNeedLogin = true
                lastNote = if (msg.isBlank()) "搜索要登录抖音" else msg
                DebugLog.log("DY2", "搜索被登录拦住 code=$code msg=$msg")
            }
            val arr = o?.optJSONArray("data")
            if (o != null && arr != null) {
                val awemes = org.json.JSONArray()
                for (i in 0 until arr.length()) {
                    val it = arr.optJSONObject(i) ?: continue
                    // 综合搜索的数据长这样：{type:1, aweme_info:{...}}；
                    // 有些卡片直接给 aweme_detail，或者是「合集」卡，兜一圈都试一下
                    val info = it.optJSONObject("aweme_info")
                        ?: it.optJSONObject("aweme_detail")
                        ?: it.takeIf { x -> x.optString("aweme_id").isNotBlank() }
                        ?: continue
                    awemes.put(info)
                }
                if (awemes.length() > 0) list = DouyinApi.parseList(awemes)
                // ★ 搜索分页：抖音 general/search 用 offset 递增翻页，has_more 经常缺字段。
                //   只要这一批拿到了数据，就当「还有」，让 UI 继续往下取；拿空了才真的停。
                //   这样才「一直往下滑一直有」，不会因为一个缺失的 has_more=0 就只剩几条。
                val serverCursor = o.optLong("cursor", 0L)
                next = if (serverCursor > offset) serverCursor else (offset + maxOf(count, list.size, 1)).toLong()
                val serverMore = o.has("has_more") && o.optInt("has_more", 0) != 0
                more = list.isNotEmpty() && (serverMore || o.optInt("has_more", -1) == -1 || list.size >= count / 2)
                if (awemes.length() == 0) {
                    DebugLog.log("DY2", "搜索接口回了 code=$code 条数=0 msg=$msg")
                }
            }
        }
        if (list.isEmpty() && offset == 0) {
            // ② 接口不给就打开搜索页捡它渲染出来的结果（不吃我们的签名）
            val dom = searchByDom(k, sortType)
            if (!dom.isNullOrEmpty()) return Flow(dom, (offset + dom.size).toLong(), true)
        }
        if (list.isEmpty() && text == null) return null
        return Flow(list, next, more)
    }

    /** 搜索结果第一行要展示的用户信息卡 */
    data class SearchUser(
        val secUid: String,
        val name: String,
        val avatar: String,
        val fans: String,
        val works: String,
        val signature: String,
    )

    /**
     * 按关键词搜一个最匹配的用户（官方综合搜索顶部那张用户卡）。
     * 走和视频搜索同一条签名 XHR 通道，search_channel=aweme_user_web 就是「人」。
     */
    suspend fun searchUser(kw: String): SearchUser? {
        val k = kw.trim()
        if (k.isBlank()) return null
        val p = baseParams()
        p["keyword"] = k
        p["search_channel"] = "aweme_user_web"
        p["offset"] = "0"
        p["count"] = "5"
        p["search_source"] = "normal_search"
        p["query_correct_type"] = "1"
        p["enable_history"] = "1"
        p["filter_selected"] = "{}"
        runCatching {
            val ww = web ?: return@runCatching
            val t = DouyinSign.msToken(ww)
            if (t.isNotBlank()) p["msToken"] = t
            val fp = DouyinSign.verifyFp(ww)
            if (fp.isNotBlank()) { p["verifyFp"] = fp; p["fp"] = fp }
            val wid = DouyinSign.webId(ww)
            if (wid.isNotBlank()) p["webid"] = wid
            val uf = DouyinSign.uifid(ww)
            if (uf.isNotBlank()) p["uifid"] = uf
        }
        p["search_id"] = System.currentTimeMillis().toString() + (1000..9999).random()
        val text = signedJson("/aweme/v1/web/general/search/single/", p, "搜用户", 10_000)
            ?: return null
        val o = runCatching { JSONObject(text) }.getOrNull() ?: return null
        val out = ArrayList<SearchUser>()
        collectSearchUser(o, out)
        if (out.isNotEmpty()) DebugLog.log("DY2", "搜用户 '$k' 命中 ${out[0].name} 粉丝=${out[0].fans}")
        return out.firstOrNull()
    }

    private fun collectSearchUser(node: Any?, out: MutableList<SearchUser>) {
        if (out.size >= 1) return
        when (node) {
            is JSONObject -> {
                val ui = node.optJSONObject("user_info")
                val cand = ui ?: node
                val sec = cand.optString("sec_uid")
                val nick = cand.optString("nickname")
                val looksUser = ui != null || cand.has("follower_count") ||
                    cand.has("aweme_count") || cand.has("signature")
                if (sec.isNotBlank() && nick.isNotBlank() && looksUser) {
                    val av = cand.optJSONObject("avatar_thumb")?.optJSONArray("url_list")
                        ?.optString(0).orEmpty()
                    out.add(
                        SearchUser(
                            secUid = sec,
                            name = nick.trim(),
                            avatar = av,
                            fans = fmtN(cand.optLong("follower_count", 0L)),
                            works = fmtN(cand.optLong("aweme_count", 0L)),
                            signature = cand.optString("signature").trim(),
                        ),
                    )
                    return
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    if (out.size >= 1) return
                    collectSearchUser(node.opt(keys.next()), out)
                }
            }
            is org.json.JSONArray -> {
                for (i in 0 until node.length()) {
                    if (out.size >= 1) return
                    collectSearchUser(node.opt(i), out)
                }
            }
        }
    }

    // ── 我的：资料 / 收藏 / 点赞 / 作品 ────────────────────────────────────

    data class Me(
        val secUid: String,
        val name: String,
        val avatar: String,
        val fans: String,
        val following: String,
        val works: String,
        val liked: String,
    )

    enum class Tab(val key: String) {
        COLLECT("dy2:my:collect"),
        LIKE("dy2:my:like"),
        POST("dy2:my:post"),
    }

    /** 每一个列表的保鲜期：期内打开「我的」一次网络都不发 */
    private const val TTL_MY = 30 * 60 * 1000L

    private fun fmtN(n: Long): String = when {
        n >= 100_000_000 -> String.format(java.util.Locale.US, "%.1f亿", n / 100_000_000.0)
        n >= 10_000 -> String.format(java.util.Locale.US, "%.1f万", n / 10_000.0)
        else -> n.toString()
    }

    private var meCache: Me? = null
    private var meAt = 0L

    /** 退出登录时清掉内存里的资料，避免下一个号还看到上一个号的头部 */
    fun clearMeCache() {
        meCache = null
        meAt = 0L
    }

    suspend fun me(force: Boolean = false): Me? {
        if (!force && meCache != null && System.currentTimeMillis() - meAt < 10 * 60_000L) return meCache
        val w = web ?: return meCache
        val text = signedJson("/aweme/v1/web/user/profile/self/", baseParams(), "我的资料", 10_000)
            ?.takeIf { it.contains("\"user\"") }
        var me: Me? = null
        if (text != null) {
            val o = runCatching { JSONObject(text) }.getOrNull()
            val u = o?.optJSONObject("user")
            if (u != null) {
                val av = u.optJSONObject("avatar_thumb")?.optJSONArray("url_list")?.optString(0).orEmpty()
                me = Me(
                    secUid = u.optString("sec_uid"),
                    name = u.optString("nickname"),
                    avatar = av,
                    fans = fmtN(u.optLong("follower_count", 0L)),
                    following = fmtN(u.optLong("following_count", 0L)),
                    works = fmtN(u.optLong("aweme_count", 0L)),
                    liked = fmtN(u.optLong("total_favorited", 0L)),
                )
            }
        }
        if (me == null || me.name.isBlank()) {
            // 接口彻底不给，就从登录着的「我的」页面上直接扒头像/昵称/数据，
            // 这是老逻辑一直在用的兜底，网页里一定有这些字样。
            runCatching { DouyinApi.refreshMyHead(w) }
            val n = DouyinApi.myName()
            if (n.isNotBlank()) {
                val works = cachedMy(Tab.POST)?.size?.toString().orEmpty()
                me = Me(
                    secUid = meCache?.secUid.orEmpty(),
                    name = n,
                    avatar = DouyinApi.myAvatar(),
                    fans = DouyinApi.myFans(),
                    following = DouyinApi.myFollow(),
                    works = works,
                    liked = DouyinApi.myLike(),
                )
                DebugLog.log("DY2", "我的资料退回 DOM：$n")
            }
        }
        if (me != null && me.name.isNotBlank()) {
            meCache = me
            meAt = System.currentTimeMillis()
        }
        return me ?: meCache
    }

    /** 「我的」三个列表的本机缓存（存盘，进页面立刻铺） */
    fun cachedMy(tab: Tab): List<DouyinApi.Post>? = DyCache.posts(tab.key)

    fun myFresh(tab: Tab): Boolean = DyCache.fresh(tab.key, TTL_MY)

    /**
     * 我的收藏 / 点赞 / 作品。
     *
     * 顺序：**先接口**（快、字段全）→ 接口不认（回 HTML 或空）→ **退回读页面自己的请求包**
     * （DouyinApi.myListDom，抖音页面点 tab 后自己发的那几个 aweme_list，官方数据）。
     * 拿到就落盘，下次进来直接用缓存。
     */
    private data class MyPage(
        val list: List<DouyinApi.Post>,
        val cursor: Long,
        val hasMore: Boolean,
    )

    data class MyFlow(
        val list: List<DouyinApi.Post>,
        val hasMore: Boolean,
    )

    /** 每个列表下一页的游标：加载更多从上次停下的地方接着取（刷新时清掉重来） */
    private val myCursorMemo = HashMap<Tab, Long>()
    private val myEndedMemo = HashMap<Tab, Boolean>()

    private fun parseMyPage(body: String, cursor: Long): MyPage {
        val o = runCatching { JSONObject(body) }.getOrNull()
            ?: return MyPage(emptyList(), cursor, false)
        val arr = o.optJSONArray("aweme_list")
            ?: o.optJSONArray("aweme_details")
            ?: o.optJSONArray("data")
        val list = if (arr != null) DouyinApi.parseList(arr, keepNoPlay = true) else emptyList()
        val rawCount = maxOf(arr?.length() ?: 0, list.size, 1)
        val c1 = o.optLong("cursor", -1L)
        val mc = o.optLong("max_cursor", -1L)
        // ★ 25.63.11 根因修复：收藏/点赞列表的游标是 `cursor`（偏移量，0/20/40…）；
        //   `max_cursor` 有时是一个时间戳或异常大数。以前取两者更大的 → 第二页拿假游标去请求，
        //   服务端回空 → 循环直接 break → 永远只有第一页二三十条，滚动也不再加载。
        //   现在只认「在当前游标之后、且没有离谱跳变」的值；离谱就按本页条数正常步进。
        val maxStep = maxOf(rawCount.toLong() * 4L, 200L)
        val next = when {
            c1 > cursor && c1 <= cursor + maxStep -> c1
            mc > cursor && mc <= cursor + maxStep -> mc
            else -> cursor + rawCount.toLong()
        }
        val hasMore = if (o.has("has_more")) o.optInt("has_more", 1) != 0 else list.isNotEmpty()
        DebugLog.log(
            "DY2",
            "我的分页 cursor=$cursor -> next=$next raw=$rawCount 解析=${list.size} " +
                "c1=$c1 mc=$mc has_more=${o.opt("has_more")}",
        )
        return MyPage(list, next, hasMore && list.isNotEmpty())
    }

    suspend fun myList(
        tab: Tab,
        want: Int = 30,
        onGrow: (List<DouyinApi.Post>) -> Unit = {},
        force: Boolean = false,
        append: Boolean = false,
    ): MyFlow? {
        val w = web ?: return cachedMy(tab)?.let { MyFlow(it, myEndedMemo[tab] != true) }
        val hit = cachedMy(tab)
        if (!force && hit != null && myFresh(tab) && hit.size >= want) {
            DebugLog.log("DY2", "我的 ${tab.name} 命中缓存 ${hit.size} 条")
            return MyFlow(hit, myEndedMemo[tab] != true)
        }
        // ★ 25.63.9：以前只按「每页 20 条」猜轮数，接口一页给不满 20 条（或只给 10 条）
        //   时两轮就停，收藏/点赞永远只显示二十来条。现在一直翻到凑够 want 条为止；
        //   游标记住上次停的位置，加载更多从那里接着取，刷新才归零重来。
        val old = hit.orEmpty()
        val acc = LinkedHashMap<String, DouyinApi.Post>()
        // 加载更多：先把已有内容放进累积器，新页只补不删
        if (!force && append) old.forEach { acc[it.id] = it }
        // ★ 25.63.10：游标没记住（进程重启后从磁盘缓存直接铺出来，内存里 memo 是空的）时，
        //   以前从 0 开始要下一页 → 拿回来的全是已在 acc 里的旧条 → 连撞三页就判「到底」，
        //   于是点赞列表永远停在缓存那二三十条。现在没有 memo 就从 0 起扫，但只有翻过
        //   「已缓存条数」之后还连续没新增，才真的算到底。
        var cursor = if (force) 0L else (myCursorMemo[tab] ?: 0L)
        if (force) {
            myCursorMemo.remove(tab)
            myEndedMemo.remove(tab)
        }
        // ★ 25.63.11：进程重启后内存游标没了，加载更多以前从 0 重扫一大串旧条。
        //   收藏/点赞的 cursor 就是偏移量，直接拿已缓存条数当偏移先试一页；不对再退回 0。
        var guessFromCache = false
        if (!force && append && myCursorMemo[tab] == null && old.isNotEmpty()) {
            cursor = old.size.toLong()
            guessFromCache = true
        }
        var rounds = 0
        var more = true
        var silent = 0
        var scanned = 0
        while (rounds < 60 && more && acc.size < want) {
            val before = acc.size
            val page = when (tab) {
                Tab.COLLECT -> myCollectPage(cursor, 20)
                Tab.LIKE -> myLikePage(cursor, 20)
                Tab.POST -> {
                    val sec = me()?.secUid.orEmpty()
                    if (sec.isBlank()) MyPage(emptyList(), cursor, false)
                    else {
                        val f = runCatching { userPosts(sec, cursor, 20) }.getOrNull()
                        if (f == null) MyPage(emptyList(), cursor, false)
                        else {
                            val next = if (f.cursor > cursor) f.cursor else cursor + maxOf(f.list.size, 1)
                            MyPage(f.list, next, f.hasMore && f.list.isNotEmpty())
                        }
                    }
                }
            }
            if (page.list.isEmpty()) {
                // 用「已缓存条数」猜的偏移不对（回空）：退回从头扫一次
                if (guessFromCache && rounds == 0) {
                    guessFromCache = false
                    cursor = 0L
                    rounds++
                    continue
                }
                more = false
                break
            }
            guessFromCache = false
            page.list.forEach { acc.putIfAbsent(it.id, it) }
            scanned += page.list.size
            if (page.cursor > cursor) cursor = page.cursor else cursor += maxOf(page.list.size, 1)
            more = page.hasMore
            silent = if (acc.size > before) 0 else silent + 1
            // 连续 4 页一条新内容都没进（游标没动/服务端反复给同一批）才算到底，
            // 期间游标继续推进，给服务端机会翻到下一段新货。
            if (silent >= 4) { more = false; break }
            rounds++
        }
        myCursorMemo[tab] = cursor
        myEndedMemo[tab] = !more
        if (acc.isNotEmpty()) {
            // ★ 合并已有缓存：接口偶尔只给一小段，不能让先前滚出来的更多内容被覆盖掉
            old.forEach { acc.putIfAbsent(it.id, it) }
            val out = acc.values.toList()
            DebugLog.log("DY2", "我的 ${tab.name} 取到 ${out.size} 条 (want=$want rounds=$rounds more=$more cursor=$cursor)")
            DyCache.putPosts(tab.key, out)
            return MyFlow(out, more)
        }
        val kind = when (tab) {
            Tab.COLLECT -> DouyinApi.MyKind.COLLECT
            Tab.LIKE -> DouyinApi.MyKind.LIKE
            Tab.POST -> DouyinApi.MyKind.POST
        }
        DebugLog.log("DY2", "我的 ${tab.name} 接口没给，退回读页面的列表包")
        val dom = runCatching { DouyinApi.myListDom(w, kind, want, onGrow) }.getOrDefault(emptyList())
        // 页面这会儿停在「我的」页，把它自己的播放器摁掉，别在后台放视频
        if (dom.isNotEmpty()) {
            runCatching { DouyinApi.mutePageVideos(w) }
            val merged = LinkedHashMap<String, DouyinApi.Post>()
            dom.forEach { merged[it.id] = it }
            old.forEach { merged.putIfAbsent(it.id, it) }
            val out = merged.values.toList()
            DyCache.putPosts(tab.key, out)
            myEndedMemo[tab] = true
            return MyFlow(out, false)
        }
        return hit?.let { MyFlow(it, myEndedMemo[tab] != true) }
    }

    private suspend fun myCollectPage(cursor: Long, count: Int): MyPage {
        val path = "/aweme/v1/web/aweme/listcollection/"
        val query = baseParams().apply {
            put("count", count.toString())
            put("cursor", cursor.toString())
            put("max_cursor", cursor.toString())
            // 带上页面自己的 msToken，跟网页版一致，减少风控降级
            runCatching {
                val ww = web ?: return@runCatching
                val t = DouyinSign.msToken(ww)
                if (t.isNotBlank()) put("msToken", t)
                val fp = DouyinSign.verifyFp(ww)
                if (fp.isNotBlank()) { put("verifyFp", fp); put("fp", fp) }
                val wid = DouyinSign.webId(ww)
                if (wid.isNotBlank()) put("webid", wid)
                val uf = DouyinSign.uifid(ww)
                if (uf.isNotBlank()) put("uifid", uf)
            }
        }
        val form = linkedMapOf(
            "count" to count.toString(),
            "cursor" to cursor.toString(),
            "max_cursor" to cursor.toString(),
        ).apply {
            // ★ 25.63.11：和网页版表单对齐，把签名相关的几个也放进 body（有的网关只看 body）
            runCatching {
                val ww = web ?: return@runCatching
                val t = DouyinSign.msToken(ww)
                if (t.isNotBlank()) put("msToken", t)
                val fp = DouyinSign.verifyFp(ww)
                if (fp.isNotBlank()) { put("verifyFp", fp); put("fp", fp) }
            }
        }
        // ★ 走页面签名 XHR：以前是裸 fetch 没签名被风控压成「只给第一页」，
        //   所以收藏永远显示不全。先 POST 表单，拿不到 JSON 再退 GET，最后才退旧路径。
        var body = fetchText(path, query, "POST", qs(form), 20_000, "我的收藏", signed = true)
            ?.takeIf { it.contains("aweme_list") || it.contains("aweme_details") }
        if (body == null) {
            body = fetchText(path, query, "GET", "", 20_000, "我的收藏", signed = true)
                ?.takeIf { it.contains("aweme_list") || it.contains("aweme_details") }
        }
        if (body == null) {
            body = postJson(path, form, query, 20_000, "我的收藏")
                ?: getJson(path, query, 20_000, "我的收藏")
        }
        if (body == null) return MyPage(emptyList(), cursor, false)
        return parseMyPage(body, cursor)
    }

    private suspend fun myLikePage(cursor: Long, count: Int): MyPage {
        var sec = me()?.secUid.orEmpty()
        if (sec.isBlank()) {
            // 资料缓存里没带 sec_uid：强刷一次资料；再不行去页面里抠一次
            sec = runCatching { me(force = true)?.secUid.orEmpty() }.getOrDefault("")
        }
        if (sec.isBlank()) {
            val ww = web
            if (ww != null) {
                val raw = runCatching {
                    DouyinSign.unquote(
                        DouyinSign.eval(
                            ww,
                            "(function(){try{var h=document.documentElement.innerHTML;" +
                                "var m=h.match(/\\\"sec_uid\\\"\\s*:\\s*\\\"([^\\\"]{20,})\\\"/);" +
                                "if(m)return m[1];var s=localStorage.getItem('userInfo')||'';" +
                                "if(s){var j=JSON.parse(s);if(j&&j.sec_uid)return j.sec_uid;}" +
                                "return '';}catch(e){return ''}})()",
                        ),
                    )
                }.getOrDefault("")
                sec = raw.trim().trim('"').replace("\\", "")
            }
        }
        if (sec.isBlank()) return MyPage(emptyList(), cursor, false)
        val paths = listOf("/aweme/v1/web/aweme/favorite/", "/aweme/v1/web/favorite/list/")
        for (path in paths) {
            val query = baseParams().apply {
                put("count", count.toString())
                put("cursor", cursor.toString())
                put("max_cursor", cursor.toString())
                put("sec_user_id", sec)
                runCatching {
                    val ww = web ?: return@runCatching
                    val t = DouyinSign.msToken(ww)
                    if (t.isNotBlank()) put("msToken", t)
                    val fp = DouyinSign.verifyFp(ww)
                    if (fp.isNotBlank()) { put("verifyFp", fp); put("fp", fp) }
                    val wid = DouyinSign.webId(ww)
                    if (wid.isNotBlank()) put("webid", wid)
                    val uf = DouyinSign.uifid(ww)
                    if (uf.isNotBlank()) put("uifid", uf)
                }
            }
            val form = linkedMapOf(
                "count" to count.toString(),
                "cursor" to cursor.toString(),
                "max_cursor" to cursor.toString(),
                "sec_user_id" to sec,
            ).apply {
                runCatching {
                    val ww = web ?: return@runCatching
                    val t = DouyinSign.msToken(ww)
                    if (t.isNotBlank()) put("msToken", t)
                    val fp = DouyinSign.verifyFp(ww)
                    if (fp.isNotBlank()) { put("verifyFp", fp); put("fp", fp) }
                }
            }
            var body = fetchText(path, query, "POST", qs(form), 20_000, "我的点赞", signed = true)
                ?.takeIf { it.contains("aweme_list") || it.contains("aweme_details") }
            if (body == null) {
                body = fetchText(path, query, "GET", "", 20_000, "我的点赞", signed = true)
                    ?.takeIf { it.contains("aweme_list") || it.contains("aweme_details") }
            }
            if (body == null) {
                body = postJson(path, form, query, 20_000, "我的点赞")
                    ?: getJson(path, query, 20_000, "我的点赞")
            }
            if (body != null) {
                val page = parseMyPage(body, cursor)
                if (page.list.isNotEmpty()) return page
            }
        }
        return MyPage(emptyList(), cursor, false)
    }

    // ── 给「我的」新版取数用的底层传输桥（只负责发请求，不含任何列表逻辑） ──
    internal fun newBaseParams(): LinkedHashMap<String, String> = baseParams()

    internal fun encodeForm(m: Map<String, String>): String = qs(m)

    internal suspend fun newFetch(
        path: String,
        params: Map<String, String>,
        method: String = "GET",
        form: String = "",
        timeoutMs: Long = 20_000,
        logTag: String = path,
    ): String? {
        val a = fetchText(path, params, method, form, timeoutMs, logTag, signed = true)
        if (a != null && a.trimStart().startsWith("{")) return a
        val b = fetchText(path, params, method, form, timeoutMs, logTag, signed = false)
        if (b != null && b.trimStart().startsWith("{")) return b
        return a ?: b
    }

    private fun parsePosts(body: String): List<DouyinApi.Post> {
        val o = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
        val arr = o.optJSONArray("aweme_list")
            ?: o.optJSONArray("aweme_details")
            ?: o.optJSONArray("data")
            ?: return emptyList()
        return DouyinApi.parseList(arr, keepNoPlay = true)
    }

    /** 登录态：cookie 里有 sessionid 就算登录 */
    fun loggedIn(): Boolean = DouyinSign.loggedIn()

    /** 让页面回到推荐流，别停在上一次「我的」列表页 */
    suspend fun backToFeed() {
        val w = web ?: return
        runCatching { DouyinSign.navigate(w, "$HOST/", 8_000) }
    }
}
