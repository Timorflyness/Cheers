package com.lihuan.bili.data

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONTokener
import kotlin.coroutines.resume

/**
 * 抖音本地签名（23.41）：不开网关、不装 SDK，签名在手机里算。
 *
 * assets/douyin_sign.js 是 MIT 开源的 abogus（纯 JS，33KB，无依赖），
 * 由隐藏 WebView 执行；cookie / uifid 也从这同一个 WebView 的站点上下文里取，
 * 所以登录一次之后所有请求都带着登录态。
 */
object DouyinSign {

    const val HOME = "https://www.douyin.com/?recommend=1"

    /**
     * 拼接口地址用的裸域名。以前这里写的是 HOME.trimEnd('/')，而 HOME 尾巴上是
     * `/?recommend=1`（trimEnd('/') 去不掉它），拼出来就是
     * `https://www.douyin.com/?recommend=1/aweme/v1/...` —— 一个根本不存在的地址，
     * 每次都拿到抖音首页那 1MB HTML（日志里「状态=200 长度=1014825 开头=<!DOCTYPE html>」
     * 就是它），于是楼中楼永远 0 条、搜索永远空。这里是根因，别再改回去。
     */
    const val BASE = "https://www.douyin.com"

    /**
     * ★ 25.63.109：把登录 Cookie 额外留一份本地快照。
     *
     * 抖音网页版登录态只存在 WebView 的 CookieManager 里，而且不少登录项是会话级 Cookie。
     * App 被系统回收 / 杀后台后，WebView 的会话 Cookie 会直接没；登录窗关掉时如果异步落盘
     * 还没完成，也会丢。这里在每次 Cookie 变化时同步存一份完整 Cookie 串，启动时如果
     * CookieManager 里已经没有登录态，就用快照补回去。
     */
    private const val KEY_COOKIE_BACKUP = "dy_cookie_backup"
    private const val KEY_COOKIE_BACKUP_AT = "dy_cookie_backup_at"
    private const val COOKIE_BACKUP_MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000
    private const val COOKIE_PERSIST_AGE_SEC = 90L * 24 * 60 * 60

    private val SESSION_COOKIE_KEYS = setOf(
        "sessionid", "sessionid_ss", "sid_guard", "sid_tt", "uid_tt", "uid_tt_ss",
    )
    private val PERSIST_COOKIE_KEYS = SESSION_COOKIE_KEYS + setOf(
        "ttwid", "msToken", "passport_csrf_token", "passport_csrf_token_default",
        "s_v_web_id", "webid", "UIFID", "uifid",
    )

    @Volatile private var lastSnapshot: String = ""

    /**
     * ★ 25.49.43：页面最近一次自己去要作品列表的完整地址（含它自己签好的 a_bogus）。
     * 只做证据用：日志里能看到「原生 post=有/无」，一眼分清是页面没发还是发了没抄到。
     */
    @Volatile
    var lastPostReq: String? = null

    /**
     * ★ 25.49.60：页面发过几次作品请求。翻页/切 tab 都要靠它判断「这是新的一条」，
     * 不然永远拿着上一次那条已经作废的地址在重放。
     */
    @Volatile
    var postReqSeq: Int = 0

    /** 这只页现在停在哪个地址（frameUrl 是 onPageStarted 记的，比 location.href 稳） */
    fun currentUrl(): String = frameUrl

    /**
     * ★ 25.49.44：把拦截层抄到的那条地址（页面自己签好的 a_bogus）原样重放一次。
     *
     * 25.49.43 的日志证明了两件事：`原生post=有`（页面确实发了作品请求）、
     * `包=1`（JS 钩子也抄到了一包），但解析出来 0 条 —— 说明那包内容不是我们要的
     * （可能是风控回执或空列表）。页面那条 URL 自带它算好的签名和全部真人参数，
     * 用页面 cookie 原样 GET 一次，就是一份完整、合法的作品列表；解析失败时把报文头打出来。
     */
    /**
     * 移动端 UA（iPhone Safari）。25.49.50：抖音的移动分享域 iesdouyin 只认手机 UA，
     * 拿桌面 UA 去要分享页会被导回 www.douyin.com 的壳子。
     */
    const val MOBILE_UA =
        "Mozilla/5.0 (iPhone; CPU iPhone OS 17_5 like Mac OS X) AppleWebKit/605.1.15 " +
            "(KHTML, like Gecko) Version/17.5 Mobile/15E148 Safari/604.1"

    suspend fun get(
        url: String,
        timeoutMs: Long = 9_000,
        ua: String = DESKTOP_UA,
        referer: String = "$BASE/",
        sendCookie: Boolean = true,
        /** 日志前缀，默认沿用老样子「重放」，新通道写自己的名字，免得混在一起看不出是谁返回的 */
        tag: String = "重放",
    ): String? = withContext(Dispatchers.IO) {
        runCatching {
            val ck = if (sendCookie) CookieManager.getInstance().getCookie(BASE).orEmpty() else ""
            val req = okhttp3.Request.Builder()
                .url(url)
                .header("User-Agent", ua)
                .header("Referer", referer)
                .apply { if (ck.isNotBlank()) header("Cookie", ck) }
                .build()
            val cli = okhttp3.OkHttpClient.Builder()
                .connectTimeout(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                .readTimeout(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                .build()
            cli.newCall(req).execute().use { resp ->
                val t = resp.body?.string().orEmpty()
                // ★ 25.63.77：抖音会把续期后的 sessionid / sid_guard / ttwid 放在 Set-Cookie 里下发。
                //   以前这里把响应头一扔，CookieManager 里一直是登录那一下的旧值，等它过期
                //   服务端就回 status_code=8，用户看到的就是「登上了用一会儿又被踢下线」。
                absorbSetCookie(
                    resp.headers("Set-Cookie"),
                    runCatching { java.net.URI(url).host.orEmpty() }.getOrDefault(""),
                )
                DebugLog.log("DYAPI", "$tag ${resp.code} 字节=${t.length} 头=${t.take(140)}")
                t
            }
        }.getOrNull()
    }

    /**
     * ★ 25.49.42：作品接口的「窃听钩」。
     *
     * 25.49.41 日志把死因写明白了：`aweme/post` 三次全是
     * `403 Blocked by ArgusSecurityPlugin Signature Not Found` —— 页面 SDK **不给**
     * 我们发的这条 XHR 补签名（danmaku/list、profile/other 都补，唯独 post 不补）。
     * 那就不自己发：UP 主页自己渲染作品墙时一定会发这条请求，我们在文档一开页就把
     * XHR/fetch 钩上，把它**自己的请求和回复**原样抄下来（URL 带它自己算好的签名）。
     * 翻页也一样：往下滚，页面自己发下一页，我们接着抄。一个签名都不用算。
     */
    const val CAP_JS = "(function(){try{if(window.__capHook)return 1;window.__capHook=1;window.__cap=[];" +
        "var push=function(u,b){try{window.__cap.push({u:String(u||''),b:String(b||'')});" +
        "if(window.__cap.length>16)window.__cap.shift()}catch(e){}};" +
        "var O=XMLHttpRequest.prototype.open,S=XMLHttpRequest.prototype.send;" +
        "XMLHttpRequest.prototype.open=function(m,u){try{this.__cu=String(u||'')}catch(e){};return O.apply(this,arguments)};" +
        "XMLHttpRequest.prototype.send=function(b){var s=this;try{if((s.__cu||'').indexOf('/aweme/v1/web/aweme/post/')>=0){" +
        "s.addEventListener('load',function(){push(s.__cu,s.responseText)})}}catch(e){};return S.apply(this,arguments)};" +
        "var F=window.fetch;window.fetch=function(u,o){var p=String((u&&u.url)||u||'');var r=F.apply(this,arguments);" +
        "try{if(p.indexOf('/aweme/v1/web/aweme/post/')>=0){r.then(function(res){try{res.clone().text().then(function(t){push(p,t)})}catch(e){}})}}catch(e){};" +
        "return r};return 1}catch(e){return -1}})()"

    /**
     * ★ 25.49.29：签名页真正的「底」——空文档。
     *
     * 25.49.26/27/28 三版日志指向同一个根因：让这只隐藏页**停在抖音 PC 站首页**上，
     * 它会 4~5 次/秒地要求整页重载（`导航开始 booted=true` 20 分钟刷了上千条，
     * 每 200ms 一条，直到我们主动离开分区还在刷），一秒能拉 3MB，
     * 十几分钟烧掉 60MB —— 而它唯一要干的活儿只是**跑一段我们自己注进去的签名脚本**。
     *
     * 抖音站那套 SPA 路由在被我们断掉 chunk 之后会不断重试导航，这就是环。
     * 那就不给它页面：loadDataWithBaseURL 把 base 设成 www.douyin.com，
     * 文档是这张空白的 HTML —— 同源、带 cookie、XHR 能打 /aweme/v1/web/，
     * 但没有一行站点 JS，没人会去重载，流量直接归零。
     * 真需要点 DOM（楼中楼、关注、私信）时仍由 [navigate] 导航到真实页面。
     */
    private const val BLANK_HTML =
        "<!doctype html><html><head><meta charset=\"utf-8\"><title></title></head><body></body></html>"

    /** 和 abogus 默认环境里写死的 UA 保持一致，指纹才对得上 */
    const val API_UA =
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/150.0.0.0 Safari/537.36"

    const val WARM_UA =
        "Mozilla/5.0 (Linux; Android 15; Pixel 8) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    /**
     * 扫码登录专用 UA：必须是桌面。
     * 手机 UA 打开 www.douyin.com，抖音只给一张「抖音 logo + 下载APP」的引导页，
     * 正文一片白（用户截图就是这样），根本点不到登录；桌面 UA 才是能扫码的 PC 站。
     * cookie 仍然落在同一个 CookieManager 里，跟签名用的那个 WebView 共用。
     */
    const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    @Volatile
    var ready = false
        private set

    /**
     * ★ 24.49：发评论专用的第二只隐藏页。
     *
     * 24.48 日志：`页面发评论 跳过：签名页等锁 20s 没拿到` —— 楼中楼整段握着同一只
     * WebView（导航 + 翻屏 + 点击），发评论永远排不进去；更糟的是发评论自己还会把
     * 这只页导航到视频页，把正在展开的楼中楼打断（「刚刚还能出几条」就是这么没的）。
     * 两只页各自独立、cookie 共用（CookieManager 是全局的），从此互不打扰。
     */
    @Volatile
    var pubWeb: WebView? = null

    /**
     * ★ 25.63.24：发评论页的「第几代」。登录后这只页也跟取数页一样要整只重建：
     * 它是登录前加载的，页面里的签名/环境快照还是游客身份，发评论会被 Argus 判签名不对；
     * Compose 里用 key(pubGen) 监听这个值变化，一变就销毁重建。
     */
    private val pubGenState = androidx.compose.runtime.mutableStateOf(0)
    val pubGen: Int get() = pubGenState.value

    fun resetPub() {
        val old = pubWeb
        pubWeb = null
        runCatching { (old?.parent as? android.view.ViewGroup)?.removeView(old) }
        runCatching { old?.destroy() }
        pubGenState.value += 1
        DebugLog.log("DY2", "发评论页已重置（登录态变化，按新 cookie 重建）")
    }

    @Volatile
    private var signJs: String? = null

    private fun asset(ctx: Context): String = signJs ?: synchronized(this) {
        signJs ?: ctx.assets.open("douyin_sign.js").use {
            it.readBytes().decodeToString()
        }.also { signJs = it }
    }

    /**
     * 隐藏的“签名 + 登录态”页面：加载抖音首页，把 abogus 注入进去。
     * desktop = true 时是**扫码登录那个可见的 WebView**：桌面 UA、可缩放、加载能出二维码的 PC 站。
     */
    @SuppressLint("SetJavaScriptEnabled")
    fun create(ctx: Context, onReady: () -> Unit = {}, desktop: Boolean = false): WebView {
        runCatching { restoreCookiesIfNeeded() }
        val web = WebView(ctx)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            // 一律桌面 UA。这不是为了扫码：**手机 UA 打开 www.douyin.com 拿到的是
            // 「下载抖音APP」引导页**，那种页面里根本没有 msToken / s_v_web_id / webid，
            // 也没有搜索结果卡片和评论面板 —— 日志里「msToken=false verifyFp=false
            // webid=false uifid=false」全是空、搜索页 DOM 抓 0 条，根子就在这。
            // 换成桌面 UA 之后打开的是真正的 PC 网页版，这些东西页面自己会写进 cookie。
            userAgentString = DESKTOP_UA
            // PC 站是给 1280 宽写的，铺到手机这条窄屏上要让它整体缩进来
            useWideViewPort = true
            loadWithOverviewMode = true
            if (desktop) {
                // 扫码那个可见的 WebView：允许双指放大，二维码小的时候得能拉近
                setSupportZoom(true)
                builtInZoomControls = true
                displayZoomControls = false
            }
            // 这个页面只负责算签名和存 cookie，不能出声也不能自动播
            mediaPlaybackRequiresUserGesture = true
            // ★ 25.03：隐藏页不加载图片。网页版首页那一屏封面 / 头像 / 推荐卡一次就是
            // 一两兆，而且它自己会隔一会儿再刷一批 —— 我们这页只用来算签名、存 cookie、
            // 必要时点一下 DOM，图片一张都用不上。DOM 尺寸不变，元素坐标照旧
            if (!desktop) blockNetworkImage = true
            // ★ 25.49.24：能走缓存就别走网。PC 站那套 chunk 名称带哈希、本来就能长缓存，
            // 默认策略下每次导航还会去问一遍（304 也是流量），这里直接优先吃本地缓存
            cacheMode = android.webkit.WebSettings.LOAD_CACHE_ELSE_NETWORK
        }
        web.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        /**
         * ★ 25.49.26：**掐掉 Service Worker 的网络** —— 这是 203MB 唯一可能的去处。
         *
         * 25.49.25 的账（1044 条）把三个嫌疑人排除干净了：
         *  · B 站自己人：新加的「站内」一栏全程 0KB，不是它；
         *  · 拦截层看得见的请求：`网页请求累计` 从 19:05:57 起就冻在 481 个，之后一分钱没动；
         *  · 抖音视频本体：取流层只读到 63MB（45 条、每条 1.4MB，正好是缓冲到一半的量）。
         * 可系统口径一路涨到 273MB —— 差的 203MB 是**在拦截层下面**流过去的。
         * WebView 里唯一一个 shouldInterceptRequest 看不见的网络栈就是 ServiceWorker
         * （PC 版抖音正是用它给 MSE 拉视频分段，pause() 停得下播放器、停不下它的 fetch）。
         * ServiceWorkerWebSettings.setBlockNetworkLoads(true) 直接把这个网络栈封死，
         * 页面主线程自己的 XHR（我们签名要用的那些）不受影响。
         */
        // ★ 25.49.28：不碰 SW（见下面 25.49.28 的注释），建页什么都不封
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(web, true)
            flush()
        }
        web.webViewClient = object : WebViewClient() {
            /**
             * ★ 25.05：隐藏页**不许下视频**。
             *
             * 25.04 日志（移动网络）：抖音分区里 52 秒内只起了 22 次取流、每次上限 900KB，
             * 加起来不到 20MB，可状态栏一直是「十几兆每秒」—— 差的那一大截就出在这两只
             * 隐藏页上：它们停在 PC 版抖音，PC 版是**自动播**的，一条视频按 1080p 分段拉，
             * 手机上一秒就是几兆。QUIET_JS 只是每 5 秒去 pause 一下，根本追不上，
             * 而且每次导航到视频页（展开楼中楼）又会从头拉一遍。
             *
             * 页面只用来算签名、存 cookie、点 DOM，一个字节的视频都用不上，直接在
             * 请求层掐死：命中就回一个空响应，连接根本不会发出去。
             */
            override fun shouldInterceptRequest(
                view: WebView?,
                request: android.webkit.WebResourceRequest?,
            ): android.webkit.WebResourceResponse? {
                val u = request?.url?.toString().orEmpty()
                // ★ 25.49.43：拦截层抄一份「页面自己去要作品列表」的完整地址。
                // 这是最靠得住的证据：只要页面发过，这里一定有（JS 钩子会漏，这层不会）。
                if (u.contains("/aweme/v1/web/aweme/post/")) {
                    lastPostReq = u
                    postReqSeq += 1
                }
                tapHost(u)
                // ★ 25.63.40：App 在后台时这两只隐藏页一律断网，不再漏后台流量
                if (!TrafficMeter.isForeground()) return denyBlocked(u)
                // ★ 25.49.19：签名页改成「白名单放行」，默认全拦。

                // 25.49.17 的账：图片 585KB、视频 24MB、列表 4.2MB，系统口径 154MB，
                // 差额 124MB 全在这只页面里（网页那一栏是 0KB —— 它根本没有计数的口子）。
                // 页面对外只干两件事：① 拿 cookie / msToken；② 用注进去的 DYSign 算 a_bogus。
                // 这两件事都只走 www.douyin.com，加上它自己的 JS（douyinstatic.com）。
                // 其余 host —— douyinpic 的图（本来就 blockNetworkImage 关了）、
                // bytetos / byteeffecttos / byteimg 的媒体分段（H5 推荐流在偷偷 preload）、
                // zijieapi 的埋点 —— 一个都不需要，回空。
                if (!desktop) {
                    // ★ 25.49.57：自由窗口（打开某人的主页那 20 秒）里，除了视频本体一律放行，
                    // 让 PC 站把主页这条路由和风控 SDK 完整拉起来（见 freeLoad 的注释）
                    val nowFree = android.os.SystemClock.elapsedRealtime()
                    if (nowFree < freeUntil && freeHostOk(u)) {
                        if (!isMediaRequest(u)) return null
                        return denyBlocked(u)
                    }
                    if (!signHostOk(u)) return denyBlocked(u)
                    // ★ 25.49.22：白名单只留了「页面本体 + JS + 接口」，25.49.21 的 973 条日志
                    // 证明这一层还是漏的：193MB 系统口径里只有 50MB 被自己的尺子量到，
                    // 剩下 143MB（2 分半、均速≈950KB/s、峰值 4MB/s）全出在这只看不见的页上
                    // —— 668 个请求，lf-douyin-pc-web.douyinstatic.com 一个 host 就 329 个 chunk。
                    // 它唯一的活儿是算 a_bogus：JS 运行时在 onPageFinished 注入完就齐了，
                    // 之后还要的 chunk / 页面 / 接口都是它自己在后台刷推荐流。
                    // 所以首屏给 8 秒（onPageFinished 后收敛到 3 秒）随它加载，
                    // 之后只放我们自己要用到的接口路径。
                    val t = android.os.SystemClock.elapsedRealtime()
                    if (quietAt == 0L) quietAt = t + 8000
                    // ★ 25.49.24：**只有第一次开机**给那么长的窗。
                    // 25.49.23 的账（878 条）把它照出来了：视频 35MB + 列表 4.8MB + 图片 8MB
                    // + 接口 8MB = 56MB，可系统口径 229MB —— 差 172MB，而「未计入」正好在
                    // 每次 `[REPLY] 预热已停用，改为点击时现导航` 之后四五秒里一次涨 14~22MB。
                    // 原因就是 onPageStarted 把 quietAt 清 0 了：每点一次评论，这只页导航到
                    // 视频页，就重新拿到 8 秒「随便下」的通行证，把 PC 站那套 JS chunk、
                    // 封面、埋点又拉一遍（日志里 lf-douyin-pc-web 累计 227 个请求）。
                    // 签名靠的是我们自己注进去的 DYSign，页面自己的 JS 只在第一次开机时有用，
                    // 所以：开机之后每次导航只给 1.5 秒，且只放主文档 + 我们的接口。
                    // ★ 25.49.25：页面外壳那套 chunk 只在 DOM 窗口里放（见 [armDom]）。
                    // 25.49.24 是「开机之后一直放」，241 个 chunk 全在后台下完了
                    // ★ 25.49.27：主文档**任何时候都放行**。25.49.26 里它挂在 booted 下面，
                    // 一旦首屏那 8 秒窗口没赶上（网络慢 / 页面自跳转），主文档就被一直拦，
                    // 页面永远进不了 onPageFinished，booted 再也翻不了身 —— 死锁。
                    // 主文档只有几十 KB，真正烧流量的是外壳 chunk 和 MSE 分段，不是它
                    val keepDoc = request?.isForMainFrame == true ||
                        (booted && t < domUntil && (u.contains(".js") || u.contains(".css")))
                    if (t > quietAt && !signKeepPath(u) && !keepDoc) {
                        if (quietKilled < 3) {
                            quietKilled += 1
                            DebugLog.log("PAGE", "签名页静音后拦下 ${u.take(120)}")
                        }
                        return denyBlocked(u)
                    }
                    if (!isMediaRequest(u)) return null
                    return denyBlocked(u)
                }
                if (!isMediaRequest(u)) return null
                // ★ 25.49.14：25.05 起这里第一行是 `if (desktop) return null` ——
                // 那只给评论 / 私信用的 desktop 页面等于**一个视频请求都没拦**。
                // 25.49.13 的账摊得明明白白：30 条视频本体 49MB，系统口径 246MB，
                // 差额 193MB 全在没有尺子的地方（OkHttp 那条只有 3KB、导航 0KB）。
                // 页面停在抖音 PC 站，视频是 MSE 拉的，`play()` 覆盖 + 5 秒 pause 都拦不住
                // ——它不打 play 也在往里 append 分段。现在按请求层掐：
                // desktop 页面只放过「图片」，其余视频分段一律回空。图片不能碰（头像、
                // 作品封面、评论图都挂在 douyinpic / byteimg 上，私信行全靠它）
                if (desktop && !isHardVideo(u)) return null
                return denyBlocked(u)
            }

            /**
             * ★ 25.49.29：掐断「页面自己反复重载」。
             * 只有 [navAllowUntil] 窗口内（= 我们自己调 navigate() 的那几秒）才放行换页，
             * 其余时间主框架的渲染层跳转直接 return true 拦掉 —— 不发起请求，
             * 也就没有流量、没有 onPageStarted、没有环。
             */
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: android.webkit.WebResourceRequest?,
            ): Boolean {
                if (request?.isForMainFrame != true) return false
                val nowT = android.os.SystemClock.elapsedRealtime()
                val u = request.url?.toString().orEmpty()
                // ★ 25.49.32：**同址重载 = 页面自己在刷，不是跳转**。
                // 兜底判在 `booted` 之后，可日志里的环其实从首屏就开始转（52.5~59 一次
                // `导航完成` 都没有），所以现在改看「这份文档的地址」：onPageStarted 里
                // 就记下来，同一个 URL 再来一律拦掉。真人点击 / 302 / 登录回跳都会换 URL，
                // 而 navigate() 自己遇到同址会直接复用当前文档、根本不会走到这里。
                // ★ 25.49.51：这段原来不分时机地拦「同址重载」，把我们自己发起的导航也拦死了 ——
                // 25.49.50 日志里导航到分享页后紧跟一行 `拦住同址重载 .../share/user/...`，
                // 然后 `导航完成 花了 0KB`、`url=null`：那页 72KB 的 JS 挑战根本没机会跑，
                // 「分享页Web」这条通道其实一次都没真正打开过。现在只在导航窗口结束之后才拦。
                if (frameUrl.isNotEmpty() && u == frameUrl && nowT > navAllowUntil) {
                    if (sameUrlBlocked < 5) {
                        sameUrlBlocked += 1
                        DebugLog.log("PAGE", "拦住同址重载 ${u.take(70)}")
                    }
                    return true
                }
                if (nowT <= navAllowUntil) return false
                if (navBlockedLog < 5) {
                    navBlockedLog += 1
                    DebugLog.log(
                        "PAGE",
                        "拦住页面自跳转 ${u.take(70)}",
                    )
                }
                return true
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                // 页面一导航，上一份注入的 DYSign 就没了，标记成不可用，等这一页加载完再注
                ready = false
                // ★ 25.49.42：文档一开页就装「作品窃听钩」——要赶在站点 JS 发第一条
                // aweme/post 之前钩住 XHR/fetch，等 onPageFinished 再装就晚了
                if (url.orEmpty().contains("douyin.com/user/")) {
                    runCatching { view?.evaluateJavascript(CAP_JS, null) }
                }
                // ★ 25.49.32：这份文档的地址（同址重载的判据），首屏就要有
                if (!url.isNullOrBlank()) {
                    frameUrl = url
                    frameAt = android.os.SystemClock.elapsedRealtime()
                }
                // ★ 25.49.22：换页重新给加载窗（导航本身要拉文档 + chunk）
                // ★ 25.49.24：只给 1.5 秒。第一次开机（booted=false）才给完整 8 秒 ——
                // 之后每次「点击时现导航」都重开 8 秒，就是那 172MB 的来源
                quietAt = if (booted) {
                    android.os.SystemClock.elapsedRealtime() + 1500
                } else {
                    0L
                }
                // ★ 25.49.24：导航前后各记一次「未计入」，一次导航花了多少流量，下一份日志能直接算
                navGap = com.lihuan.bili.ui.home.DyBytes.gapNow()

                // ★ 25.49.28：**导航成环的熔断**。
                // 25.49.26/27 的日志里，同一个 ?recommend=1 在 30 秒内触发上千次
                // `导航开始`（30 条/秒），页面永远加载不完、booted 永远 false、
                // 签名脚本永远注入不上 —— 抖音分区就卡在「正在加载下一条」。
                // 只要出现「同一地址 3 秒内第 6 次开始加载」，就直接掐掉这次加载，
                // 并在当前文档上手动注入签名脚本（脚本自带，不依赖页面加载完成）。
                val now = android.os.SystemClock.elapsedRealtime()
                val u = url.orEmpty()
                if (u == loopUrl && now - loopAt < 3000) loopHits += 1 else loopHits = 1
                loopUrl = u
                loopAt = now
                // ★ 25.63.32：详情/主页/搜索这些我们要用的真实页面不再「掐掉」。
                //   08:04 日志里发评论导航 /video/<id>，onPageStarted 在 140ms 内连响 6 次
                //   （页面自己的重定向 + 上一次残留的计数），这里直接把这次加载 stopLoading，
                //   正文永远 0 字 → 评论输入框找不到 → 页面直发与接口双失败（用户截图
                //   「抖音把请求挡了」）。成环熔断只留给首页推荐流那种空转，
                //   真实内容页让它自己加载完；同时 onPageFinished 会把计数清零。
                val contentPage = u.contains("/video/") || u.contains("/user/") ||
                    u.contains("/search/") || u.contains("/note/") || u.contains("/share/") ||
                    u.contains("/chat") || u.contains("/collection") || u.contains("/following")
                if (loopHits == 6 && !contentPage) {
                    DebugLog.log("PAGE", "导航成环 3 秒内第6次，掐掉并手动注入签名 ${u.take(60)}")
                    loopHits = 0
                    runCatching { view?.stopLoading() }
                    view?.let { w ->
                        w.evaluateJavascript(asset(ctx)) {
                            ready = true
                            booted = true
                            onReady()
                        }
                    }
                }
                // ★ 25.49.28：这行日志本身在成环时会 30 条/秒地写盘，也一起限流
                if (now - navLogAt >= 200) {
                    navLogAt = now
                    DebugLog.log(
                        "PAGE",
                        "导航开始 booted=$booted 未计入=${navGap / 1024}KB ${u.take(60)}",
                    )
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                view ?: return
                // 一次加载正常收尾，成环计数清零，避免把下一次正常导航误判成环
                loopHits = 0
                // ★ 25.49.32：记住「这份文档在哪儿、什么时候加载完」，给同址重载的判定用
                if (!url.isNullOrBlank()) {
                    frameUrl = url
                    frameAt = android.os.SystemClock.elapsedRealtime()
                }
                view.evaluateJavascript(asset(ctx)) {
                    ready = true
                    booted = true
                    // ★ 25.49.22：注入完 → JS 运行时已经齐了 → 3 秒后开始静音，
                    // 只留 /aweme/v1/web/ 这类接口，页面自己的推荐流/埋点/图片全断
                    // ★ 25.49.24：只缩短不延长（导航后 quietAt 已经是 now+1.5s）
                    val t2 = android.os.SystemClock.elapsedRealtime() + 3000
                    quietAt = if (quietAt == 0L || t2 < quietAt) t2 else quietAt
                    // ★ 24.82：注入完签名 SDK 顺手把页面「摁安静」——它自己会在后台
                    // 一直往下刷推荐、预取封面和播放流，用户看到的「后台疯狂下载」有它一份
                    view.evaluateJavascript(QUIET_JS, null)
                    // ★ 25.49.24：这次导航总共花了多少（= 完成时差额 - 开始时差额）
                    val g = com.lihuan.bili.ui.home.DyBytes.gapNow()
                    if (navGap >= 0L && g >= navGap) {
                        DebugLog.log("PAGE", "导航完成 花了 ${(g - navGap) / 1024}KB")
                    }
                    onReady()
                    // ★ 25.49.34：真页面（不是空白文档）加载完 25 秒后自动退回空白，
                    // 免得它一直挂在 douyin.com 上跑推荐流/封面/MSE（那 80MB 的来历）
                    if (!desktop) {
                        val cur = view.url.orEmpty()
                        val blank = cur.startsWith("about:") || cur.startsWith("data:")
                        if (!blank) {
                            android.os.Handler(android.os.Looper.getMainLooper())
                                .postDelayed({ maybeBlankOut(view, desktop) }, 25_000L)
                        }
                    }
                }
            }
        }
        // ★ 25.49.29：首屏还是真实首页（cookie/msToken/ttwid 得让站点自己写一遍），
        // 但从此**不许它自己再跳**：见 shouldOverrideUrlLoading 里的 navAllowUntil。
        // 首屏给 15 秒窗口：302、登录态回跳、站点自己的首屏重定向都在这段里放行，
        // 之后窗口过期，页面再想整页重载就会被拦掉（这才是那个 200ms 一次的环）。
        navAllowUntil = android.os.SystemClock.elapsedRealtime() + 15_000
        // ★ 25.49.34：**已登录就不再加载首页**（见 blankDoc 的注释）。
        // 没登录必须真开一次：扫码、cookie、ttwid 都是站点自己写进去的。
        // 已登录时用空白文档：签名脚本照注，页面一个字节都不下。
        val bootHome = desktop || !loggedIn()
        if (bootHome) {
            web.loadUrl(HOME)
        } else {
            blankDoc = true
            DebugLog.log("PAGE", "签名页以空白文档启动（不再加载首页）")
            web.loadDataWithBaseURL(BASE + "/", BLANK_HTML, "text/html", "utf-8", null)
        }
        // ★ 25.49.28：**首屏兜底注入**。
        // 25.49.27 的日志：网络差的时候 PC 站首屏 15 秒都跑不完（`出首帧 共 15255ms`），
        // onPageFinished 迟迟不来 → ready 一直 false → `拉流失败：签名脚本没跑起来`。
        // 可签名脚本是我们自己注进去的（不依赖站点 chunk 是否下完），页面只要有文档
        // 对象就能跑。所以 12 秒还没就绪，就直接注一次，把 ready 顶起来。
        runCatching {
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                runCatching {
                    if (!ready) {
                        DebugLog.log("PAGE", "首屏 12 秒没跑完，手动注入签名兜底")
                        web.evaluateJavascript(asset(ctx)) {
                            ready = true
                            booted = true
                            onReady()
                        }
                    }
                }
            }, 12_000L)
        }
        return web
    }

    /**
     * ★ 24.82：让隐藏页「安静」。
     *
     * 这两只页只干三件事：算签名、存 cookie、必要时在页面上点一下。
     * 可抖音网页版自己会在后台不停预取封面 / 猜你喜欢的流 / 跑心跳，
     * 用户看到的「看视频时后台疯狂下载」有一大半来自这里。
     *
     * 只动媒体，不碰接口和 DOM：
     *   1) 现有的 video/audio 全部暂停；
     *   2) 以后任何 play() 直接拒绝（我们从不靠页面播视频）；
     *   3) 每 5 秒再扫一遍，防它自己又造出来。
     */
    internal const val QUIET_JS = "(function(){try{window.__dyQuiet=1;" +
        // ★ 25.49.28：注销 ServiceWorker 这一步撤掉。25.49.26/27 两次实测证明：
        // 只要动 SW（封网络或注销），PC 站就进入「文档反复重载」的循环 ——
        // 页面永远加载不完、booted 永远 false、签名注入不上。省流量不能拿功能换。
        "var kill=function(){try{var v=document.querySelectorAll('video,audio');" +
        "for(var i=0;i<v.length;i++){try{v[i].pause()}catch(e){}" +
        "try{var s=v[i].currentSrc||v[i].src||'';if(s&&s.indexOf('blob:')!==0){" +
        "v[i].removeAttribute('src');v[i].removeAttribute('autoplay');" +
        "if(v[i].load)v[i].load()}}catch(e){}}}catch(e){}};" +
        "kill();" +
        "try{HTMLMediaElement.prototype.play=function(){try{this.pause()}catch(e){};" +
        "return Promise.resolve()}}catch(e){};" +
        "if(!window.__dyQuietTimer){window.__dyQuietTimer=setInterval(kill,5000)}" +
        "return '1'}catch(e){return '0'}})()"

    /** ★ 25.05：隐藏页累计拦下多少次视频请求（只用来打一行日志，方便日后对数） */
    private var blocked = 0

    /**
     * ★ 25.49.22：签名页的「静音时刻」（SystemClock.elapsedRealtime）。
     * 0 = 还没开始计时；页面一导航就清 0，onPageFinished 注入完成后设为 now+3s。
     * 过了这个点，除了 [signKeepPath] 认得的那几个接口，页面自己要的东西一律回空。
     */
    @Volatile
    private var quietAt = 0L

    @Volatile
    private var quietKilled = 0

    /**
     * ★ 25.49.55：上一次 [xhr] 的 HTTP 状态码（-1 还没发过 / 0 网络失败或超时）。
     * 只为了让主页作品那行报错能说清「是被拦了(403) 还是根本没发出去」，
     * 以前只写「长度=46」，界面上一句「抖音这次拦了主页接口」谁也不知道拦在哪。
     */
    @Volatile
    var lastStatus: Int = -1
        private set

    /**
     * ★ 25.49.24：页面「运行时已经加载过一次」。
     * 第一次开机要让 PC 站的 JS 下完（msToken、s_v_web_id 那些 cookie 是站点 JS 写的）；
     * 之后每次导航（点评论会现导航到视频页）就只放主文档，别的全断 —— 签名用的是我们
     * 自己注进去的 DYSign，不靠站点自己的 chunk。
     */
    @Volatile
    private var booted = false

    /** ★ 25.49.24：导航开始那一刻的「未计入」差额，用来算一次导航花了多少流量 */
    @Volatile
    private var navGap = -1L

    /**
     * ★ 25.49.25：**DOM 窗口**（SystemClock.elapsedRealtime 的截止点）。
     *
     * 25.49.24 的账（780 条）：视频 37MB + 列表 3.5MB + 图片 1MB + 接口 1MB = 42MB，
     * 系统口径 174MB —— 还有 131MB 没认领，而且「网页请求累计」里
     * `lf-douyin-pc-web.douyinstatic.com` 一家就 241 个（PC 站整包 SPA 的 JS chunk）。
     * 那 241 个 chunk 是 25.49.24 里 `keepDoc` 放行的（为了让关注/收藏能点到 DOM 按钮），
     * 可它们只在「我们主动导航过去点一下」的那几秒才有用。
     * 所以：只有 [armDom] 打开窗口的这段时间才放 .js/.css，窗口一关就全断 ——
     * 页面停在那儿不动时，一个 chunk 都拉不走。
     */
    @Volatile
    private var domUntil = 0L

    /** ★ 25.49.27：导航成环的闸门（同址 20 秒内最多 3 次） */
    @Volatile
    private var lastNavUrl = ""
    @Volatile
    private var lastNavAt = 0L
    @Volatile
    private var navRepeat = 0

    /** ★ 25.49.28：onPageStarted 层面的成环检测（3 秒内同址第 6 次就熔断） */
    @Volatile
    private var loopUrl = ""
    @Volatile
    private var loopAt = 0L
    @Volatile
    private var loopHits = 0

    /** ★ 25.49.28：`导航开始` 这行日志限流（成环时它本来会 30 条/秒写盘） */
    @Volatile
    private var navLogAt = 0L

    /**
     * ★ 25.49.29：**「我们自己要导航」的截止时刻**（SystemClock.elapsedRealtime）。
     *
     * 25.49.28 的 640 条日志把真凶钉死了：`导航开始 booted=true` 每 200ms 一条、
     * 连着刷十几分钟，`未计入` 从 67KB 一路涨到 62MB，人早退出抖音分区了它还在刷。
     * 这些导航**不经过 navigate()**（所以 25.49.27 的同址节流一次都没触发），
     * 是网页自己那套 SPA 在我们断掉 chunk 之后不停要求重载整页。
     *
     * 那就从渲染层直接掐：主框架的「页面自己发起的跳转」只在下面这个窗口里放行
     * （navigate() 会把它推开到本次导航结束），其余时间一律拦下来 ——
     * 拦掉的导航不出网、不耗流量、也不会再回 onPageStarted，环就断了。
     * 当前文档里的 cookie 和已注入的 DYSign 都还在，签名照常。
     */
    @Volatile
    private var navAllowUntil = 0L

    @Volatile
    private var navBlockedLog = 0

    /**
     * ★ 25.49.32：**当前文档的地址 + 它是什么时候加载完的**。
     *
     * 25.49.31 的 472 条日志：`导航开始 … https://www.douyin.com/?recommend=1` 又是
     * 每 200ms 一条（22:13:52~22:14:00 连着十几秒），`未计入` 从 0 一路涨到 41MB。
     * 而 25.49.29 那版是按 `navAllowUntil`（建页后 15 秒）放行的 —— 冷启动那一轮
     * 页面自己的 SPA 正好在这 15 秒里，所以等于没拦。
     *
     * 观察到的环有一个很干净的特征：**重载的是同一个地址**（连 query 都一模一样）。
     * 真人点击、302、登录回跳都会换 URL，只有「页面自己 reload」是同一个字符串。
     * 所以不靠时间窗，直接按「同址重复」掐：加载完之后，同址再来就 return true。
     */
    @Volatile
    private var frameUrl = ""

    @Volatile
    private var frameAt = 0L

    /** 同址重载被拦了几次（只打前几条日志） */
    @Volatile
    private var sameUrlBlocked = 0

    /**
     * ★ 25.49.34：这只页现在是不是**空白文档**（不加载 douyin.com）。
     *
     * 25.49.33 的账：82 秒里视频 30MB、列表 4.4MB、图片 6.4MB、接口 6.4MB = 46MB，
     * 可系统口径 127MB —— 差 80MB，而 `网页请求累计` 只有 30 来个（都是我们自己的接口）。
     * 也就是说这 80MB 全部来自那只停在 PC 版抖音首页的隐藏页，走的是 we 看不见的网络栈
     * （SW / worker / MSE 分段）。签名靠的是我们自己注进去的 33KB DYSign，不依赖站点 chunk，
     * 所以：**已经登录的情况下，这只页一开机就是空白文档**，只在
     * ①没登录（要扫码/让站点写 cookie）②接口被风控需要自愈 ③点评论/私信要读 DOM 时，
     * 才真正导航回 douyin.com。
     */
    @Volatile
    private var blankDoc = false

    /** 上次「空白文档被风控 → 真开首页自愈」的时刻 */
    @Volatile
    private var healAt = 0L

    fun isBlankDoc(): Boolean = blankDoc

    /**
     * ★ 25.49.34：真页面**用完自动退回空白**。
     *
     * 只要这只页还停在 douyin.com 上（搜索页、视频页、私信页），它就会自己继续跑
     * 推荐流、预取封面、MSE 分段，而那些流量走的是 shouldInterceptRequest 看不见的
     * 网络栈（25.49.33 的账：82 秒 46MB 记到、系统 127MB，差的 80MB 全在这儿）。
     * 所以真页面加载完 25 秒、且没有正在进行的 DOM 操作时，就换回空白文档。
     */
    private fun maybeBlankOut(web: WebView, desk: Boolean) {
        runCatching {
            if (desk || blankDoc) return
            val now = android.os.SystemClock.elapsedRealtime()
            // 有 DOM 操作（armDom 开窗）或刚导航完，先让它活着，过一会儿再说
            if (now < domUntil + 3_000L || now < navAllowUntil + 3_000L || now - healAt < 60_000L) {
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    maybeBlankOut(web, desk)
                }, 8_000L)
                return
            }
            blankDoc = true
            DebugLog.log("PAGE", "真页面闲置，退回空白文档")
            web.loadDataWithBaseURL(BASE + "/", BLANK_HTML, "text/html", "utf-8", null)
        }
    }

    /**
     * 空白文档下接口返回空/被风控时，真开一次首页把 cookie/ttwid 刷一遍再重试。
     * 10 分钟内最多一次，避免一直风控时反复整页加载（那才是烧流量）。
     */
    suspend fun healToHome(web: WebView): Boolean {
        val now = android.os.SystemClock.elapsedRealtime()
        if (!blankDoc || now - healAt < 600_000L) return false
        healAt = now
        DebugLog.log("PAGE", "空白文档被风控，真开一次首页自愈")
        blankDoc = false
        val ok = runCatching { navigate(web, HOME, 20_000) }.getOrDefault(false)
        if (!ok) {
            blankDoc = true
            DebugLog.log("PAGE", "自愈失败，继续用空白文档")
        }
        return ok
    }

    /** 即将用这只页面点 DOM（关注/收藏/私信/楼中楼）时打开窗口 */
    fun armDom(ms: Long = 20_000) {
        domUntil = android.os.SystemClock.elapsedRealtime() + ms
    }

    /**
     * ★ 25.63.44：**用完就退**。
     *
     * 点完楼中楼 / 发完评论，页面会一直停在那个视频页上（PC 站会自动往下播、预取
     * 推荐流和封面），流量统计里「其他/未归类」那五十多兆就是这么来的。
     * 以前只有闲置 25 秒才退回空白文档，现在dom操作一结束，再宽限几秒就退。
     * 还有排队中的 DOM 操作（armDom 开着的窗口）就顺延，不打断。
     */
    fun retireLater(web: WebView, delayMs: Long = 4_000) {
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            runCatching {
                if (blankDoc) return@runCatching
                val now = android.os.SystemClock.elapsedRealtime()
                if (now < domUntil) return@runCatching
                blankDoc = true
                DebugLog.log("PAGE", "DOM 用完，立刻退回空白文档")
                web.loadDataWithBaseURL(BASE + "/", BLANK_HTML, "text/html", "utf-8", null)
            }
        }, delayMs)
    }

    /**
     * ★ 25.49.57：**整页放行的自由窗口**（SystemClock.elapsedRealtime 的截止点）。
     *
     * 25.49.21 日志把 UP 空间的死法写清楚了：导航过去之后网页链路拉了 28MB、936 个请求，
     * 可页面自己的 `aweme/post` 一包都没发、DOM 9 屏 0 张卡 —— 说明这只 PC 站**没走到渲染
     * 作品墙那一步**。原因在省流量那套：`quietAt` 只给导航后 1.5 秒，`signHostOk` 只放
     * douyin.com / douyinstatic.com，别人主页这条路由还要 iesdouyin / zijieapi / 优达那几家
     * 静态域，缺一个 chunk 路由就挂在那儿。签名（a_bogus）也在这一整套里，
     * 缺料时它算出来的签名会被服务端判「Signature Not Found」。
     *
     * 所以：只有「主动打开某人的主页」这一件事期间，开一个 20 秒的全量窗口（视频照样掐），
     * 页面爱下什么下什么，让它把路由、风控 SDK、作品墙一起拉起来。窗口一过自动回到
     * 原来的白名单 + 静音。用户点一次才发生一次，不会在后台烧流量。
     */
    @Volatile
    private var freeUntil = 0L

    fun freeLoad(ms: Long = 20_000) {
        val until = android.os.SystemClock.elapsedRealtime() + ms
        freeUntil = until
        if (domUntil < until) domUntil = until
        // ★ 25.63.85：给流量面板留个「自由窗口总共开了多少秒」的对账单
        freeMsTotal += ms
    }

    /** ★ 25.63.85：本会话累计开过多少毫秒的全量放行窗口 */
    @Volatile
    private var freeMsTotal = 0L

    fun freeWindowTotalMs(): Long = freeMsTotal

    /** ★ 25.63.39：取数页拦截层用 —— 现在是不是「要读页面 DOM」的自由窗口 */
    fun freeWindowActive(): Boolean {
        val t = android.os.SystemClock.elapsedRealtime()
        return t < freeUntil || t < domUntil
    }

    /** ★ 25.63.48：拦截层用 —— 现在是不是我们自己刚发起的导航（允许换主文档） */
    fun navOpen(): Boolean = android.os.SystemClock.elapsedRealtime() <= navAllowUntil

    /** 自由窗口里放行的域：页面本体 / 静态 chunk / 风控 SDK 的配置与埋点 */
    private fun freeHostOk(u: String): Boolean {
        val h = runCatching { android.net.Uri.parse(u).host }.getOrNull()?.lowercase().orEmpty()
        if (h.isEmpty()) return false
        return h.endsWith("douyin.com") || h.endsWith("douyinstatic.com") ||
            h.endsWith("iesdouyin.com") || h.endsWith("zijieapi.com") ||
            h.endsWith("yhgfb-cn-static.com") || h.endsWith("snssdk.com") ||
            h.endsWith("byteimg.com") || h.endsWith("douyinpic.com") ||
            h.endsWith("bytedance.com") || h.endsWith("pstatp.com")
    }

    /**
     * ★ 25.49.28：SW 相关的一整套（blockNetworkLoads / 注销）全部撤掉。
     * 25.49.26 从建页就封、25.49.27 改成加载完再封 —— 两次都实测把 PC 站搞进
     * 「文档反复重载」的循环（30 秒刷上千条 `导航开始`、booted 永远 false）。
     * 省流量的目标仍然保留，但只靠**请求层拦截**（shouldInterceptRequest）来做，
     * 不再碰 WebView 的 ServiceWorker 全局开关。
     */

    /**
     * ★ 25.49.22：静音之后还放行的路径。
     *
     * 只放我们**主动**经这只页面发出去的接口：
     *   `/aweme/v1/web/` —— feed / 评论 / 点赞 / 关注 / 私信，全在这一棵下面；
     *   `/passport/`     —— 登录态跳转；
     *   尾巴是 `.json` 的 —— 少数接口会把扩展名挂在 query 后面。
     * 页面自己的 HTML、chunk、图片、埋点全都落不到这里面，正是要断的。
     */
    private fun signKeepPath(u: String): Boolean {
        val s = u.lowercase()
        if (s.contains("/aweme/v1/web/")) return true
        if (s.contains("/passport/")) return true
        // 25.49.24：`.json` 这一条撤掉 —— PC 站自己的推荐流/详情全都是 .json，
        // 放它等于给站点开一扇永远开着的门
        return false
    }

    /**
     * ★ 25.49.14：desktop 页面（评论 / 私信那只）只掐「确定是视频」的请求。
     *
     * 和 [isMediaRequest] 的区别就一条：**不碰图片**。原先那份图案里有
     * `/tos-cn-`、`tos-cn-i-` 这种，而 `p3.douyinpic.com/img/aweme-avatar/tos-cn-i-0813_...`
     * 头像正好也长这样 —— 一刀切会让私信列表整排空头像。所以这里只认宿主和扩展名。
     */
    private fun isHardVideo(u: String): Boolean {
        val s = u.lowercase()
        // ★ 25.49.15：脚本永远不是视频。25.49.14 忘了这一条，`p-pc-weboff.../bdms_*.js`
        // （查询串里带 mime_type=video）被拦了 12 次 —— 页面拿不到这个 chunk 会一直重试，
        // 白白多烧流量
        if (s.endsWith(".js") || s.contains(".js?")) return false
        if (s.contains("mime_type=video")) return true
        if (s.contains("/aweme/v1/play/")) return true
        if (s.contains("douyinvod") || s.contains("bytevcloudvod") || s.contains("douyincdn")) return true
        if (s.contains("vod-cdn")) return true
        if (s.contains(".m4s") || s.contains(".mp4") || s.contains(".m3u8") || s.contains(".flv")) return true
        if (s.endsWith(".ts") || s.contains(".ts?") || s.contains(".ts&")) return true
        // zjcdn 既发图也发视频，按路径区分
        if (s.contains("zjcdn.com") && (s.contains("/video/") || s.contains("tos-cn-ve"))) return true
        return false
    }

    /** ★ 25.49.14：拦下来的都是哪家（每 5 秒心跳里读一次，确认 193MB 是不是这里） */
    private val blockedHosts = java.util.concurrent.ConcurrentHashMap<String, Int>()

    fun blockedHostsText(k: Int = 4): String = blockedHosts.entries
        .sortedByDescending { it.value }
        .take(k)
        .joinToString("、") { "${it.key}×${it.value}" }

    fun blockedTotal(): Int = blocked

    /** ★ 25.49.19：拦一个请求（回空响应）并记账，签名页白名单和视频分段都走这里 */
    private fun denyBlocked(u: String): android.webkit.WebResourceResponse {
        if (blocked + 1 == 1) {
            DebugLog.log("PAGE", "隐藏页拦下请求 ${u.take(110)}")
        }
        blocked += 1
        blockedBytesNote(u)
        return android.webkit.WebResourceResponse(
            "text/plain",
            "utf-8",
            java.io.ByteArrayInputStream(ByteArray(0)),
        )
    }

    /**
     * ★ 25.49.19：签名页只放这两家。
     * `*.douyin.com` —— 页面本体、cookie、msToken、以及所有 /aweme/v1/web/ 的签名请求；
     * `*.douyinstatic.com` —— 页面自己的 JS 包（注进去的 DYSign 就在这上面跑）。
     *
     * 25.49.17 的账里，差额那 124MB 落在 bytetos / byteeffecttos / byteimg / zijieapi
     * 这些 host 上：H5 推荐流在后台偷偷 preload 视频分段（MSE 的 append 不经过 play()，
     * 25.05 覆盖 play + 5 秒 pause 根本管不住），外加埋点。这些一个都不需要，全掐。
     */
    private fun signHostOk(u: String): Boolean {
        val h = runCatching { android.net.Uri.parse(u).host }.getOrNull()?.lowercase().orEmpty()
        if (h.isEmpty()) return false
        return h.endsWith("douyin.com") || h.endsWith("douyinstatic.com")
    }

    private fun blockedBytesNote(u: String) {
        runCatching {
            val host = android.net.Uri.parse(u).host ?: return
            blockedHosts.merge(host, 1, Int::plus)
        }
    }

    /** ★ 25.49.15：隐藏页**所有**请求按 host 计数（含被拦的和放过的），确认 138MB 是谁拉的 */
    private val reqHosts = java.util.concurrent.ConcurrentHashMap<String, Int>()

    fun reqHostsText(k: Int = 5): String = reqHosts.entries
        .sortedByDescending { it.value }
        .take(k)
        .joinToString("、") { "${it.key}×${it.value}" }

    fun reqTotal(): Int = reqHosts.values.sum()

    private fun tapHost(u: String) {
        if (u.isBlank()) return
        runCatching {
            val uri = android.net.Uri.parse(u)
            val host = uri.host ?: return
            val key = if (host.contains("douyinvod") || host.contains("zjcdn")) {
                host + uri.path.orEmpty().take(24)
            } else host
            reqHosts.merge(key, 1, Int::plus)
        }
    }

    /**
     * ★ 25.05：这条请求是不是「视频本体」。
     *
     * 只认视频/音轨，不碰接口、不碰 HTML：`/aweme/v1/web/...` 那种 JSON、
     * 页面本身、以及楼中楼点击要用的 DOM 全都要放过去，否则签名和评论一起废掉。
     */
    /** ★ 25.63.37：给取数页的请求拦截层共用同一套「是不是视频」判定 */
    fun isMediaUrl(u: String): Boolean = isMediaRequest(u)

    private fun isMediaRequest(u: String): Boolean {
        if (u.isBlank()) return false
        val s = u.lowercase()
        if (s.contains("/aweme/v1/web/") && !s.contains("/aweme/v1/play/")) return false
        // ★ 25.49.12：脚本不是视频。以前 `/tos-cn-` 这一条把
        // `p-pc-weboff.byteimg.com/tos-cn-.../bdms_1.0.1.19_fix.js` 也算成视频回了个空，
        // 页面拿不到这个 chunk 会自己重试，白烧流量还吵日志。.js 一律放过去
        if (s.endsWith(".js") || s.contains(".js?")) return false
        return s.contains("mime_type=video") ||
            s.contains("/aweme/v1/play/") ||
            s.contains("/video/tos/") ||
            s.contains("douyinvod") ||
            s.contains("bytevcloudvod") ||
            // ★ 25.06：25.05 只认了 douyinvod / bytevcloudvod，日志里还有几家没兜住：
            // 字节自己的 zjcdn、火山 volccdn、TOS 桶（/tos-cn-），以及 HLS 的分片 .ts。
            // 隐藏页一个字节的视频都用不上，这些一律回空
            s.contains("zjcdn.com") ||
            s.contains("volccdn") ||
            s.contains("vod-cdn") ||
            s.contains("/tos-cn-") ||
            s.contains("tos-cn-i-") ||
            s.contains(".ts?") ||
            s.contains(".ts&") ||
            s.endsWith(".ts") ||
            s.contains("douyincdn") ||
            s.contains(".mp4") ||
            s.contains(".m4s") ||
            s.contains(".m3u8") ||
            s.contains(".flv") ||
            s.contains(".mpd")
    }

    /** 页面导航丢了 DYSign 时重新注入，返回是否真的有 DYSign 了 */
    private suspend fun reinject(web: WebView, ctx: Context? = null): Boolean {
        val c = ctx ?: web.context
        runCatching { eval(web, asset(c)) }
        val probe = runCatching { unquote(eval(web, "(typeof DYSign==='undefined')?'NO':'YES'")) }.getOrDefault("")
        return probe == "YES"
    }

    suspend fun awaitReady(timeoutMs: Long = 20_000): Boolean {
        val until = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < until) {
            if (ready) return true
            kotlinx.coroutines.delay(250)
        }
        return ready
    }

    /**
     * ★ 25.49.29：把签名页重新装回那张空白文档（换一份新的 nonce / 干净的运行时），
     * 而不是导航回抖音首页 —— 回首页就会把「整页反复重载」那套又请回来。
     */
    suspend fun reloadBlank(web: WebView) {
        withContext(Dispatchers.Main) {
            runCatching {
                web.loadDataWithBaseURL(BASE + "/", BLANK_HTML, "text/html", "utf-8", null)
            }
        }
        kotlinx.coroutines.delay(400)
        awaitReady(8_000)
    }

    /**
     * 把签名页**真正导航**到某个页面（如某条视频页），等这一页加载完、签名脚本重新注入。
     *
     * 之前楼中楼试过 replaceState 改文档地址，被 302 打回首页；真实导航不一样：
     * 文档、Referer、页面里的 msToken/ttwid 全是这个视频页自己的，跟真人浏览器一致。
     */
    suspend fun navigate(web: WebView, url: String, timeoutMs: Long = 15_000): Boolean {
        // ★ 25.49.27：防「导航成环」。25.49.26 日志里同一个 ?recommend=1 在 35 秒内
        // 开了上千次导航（每条都打一行 `导航开始`），页面永远加载不完、签名永远注入不上。
        // 这里加一道闸：同一个地址 20 秒内最多真导航 3 次，再叫就直接放弃，让上层走兜底
        val nowT = android.os.SystemClock.elapsedRealtime()
        if (url == lastNavUrl && nowT - lastNavAt < 20_000) navRepeat += 1 else navRepeat = 0
        lastNavUrl = url
        lastNavAt = nowT
        if (navRepeat >= 3) {
            DebugLog.log("PAGE", "导航节流 同址第${navRepeat}次，跳过 ${url.take(60)}")
            return false
        }
        // ★ 25.49.29：这是「我们自己要导航」，把窗口推开，让这一页能真的换过去；
        // 加载完窗口自动过期，页面再想自己跳就被 shouldOverrideUrlLoading 拦掉
        navAllowUntil = nowT + timeoutMs + 2_000
        // ★ 25.49.25：导航 = 要去那页上点 DOM（楼中楼、私信、关注/收藏），
        // 把 JS 窗口开到这次导航结束之后；其余时间一个 chunk 都不放
        armDom(timeoutMs + 8_000)
        // ★ 25.63.35：视频详情页 / 用户主页和首页一样是整包 SPA，要的东西不只在 douyinstatic：
        //   iesdouyin / zijieapi / 字节几个静态域各缺一个 chunk 路由就挂在那儿 ——
        //   日志里视频页正文永远停在 1490 字的壳子、没有播放器也没有评论图标，
        //   页面直发六轮找不到输入框、楼中楼点击法也打不开面板。导航这种「用户主动点一次」
        //   的场景开一个自由窗口（视频本体仍掐），让页面把 JS / 路由 / 风控 SDK 真正拉起来。
        if (url.contains("/video/") || url.contains("/user/")) {
            freeLoad(maxOf(timeoutMs + 8_000L, 16_000L))
        }
        val cur = runCatching { web.url }.getOrNull().orEmpty()
        if (cur.startsWith(url)) return awaitReady(timeoutMs)
        val t0 = uidNow()
        // ★ 25.49.34：真导航出去了就不再是空白文档（DOM 读得到、cookie 也会被站点重写）
        blankDoc = false
        withContext(Dispatchers.Main) { runCatching { web.loadUrl(url) } }
        kotlinx.coroutines.delay(500)
        val ok = awaitReady(timeoutMs)
        span("导航 ${url.removePrefix("https://www.douyin.com").take(40)}", t0)
        return ok
    }

    /**
     * ★ 25.49.12：网页链路流量尺。
     *
     * 25.49.11 日志里最刺眼的一件事：抖音分区里刷了 23 个视频 149 秒，
     * 取流层只读了 26MB、列表 7MB，可内核给本 App 记的收字节是 167MB。
     * 差的 134MB 全都发生在同一个 UID 里，而我们的 OkHttp/ExoPlayer 每一笔都打了日志 ——
     * 所以只可能在隐藏页 WebView 那条线（PC 版抖音是整包 SPA：JS、CSS、接口包、懒加载的 chunk）。
     *
     * 这两把尺子只做一件事：在任何「可能吃流量」的操作前后各取一次
     * `TrafficStats.getUidRxBytes`，把差值打出来，并记进网页账。
     * 下一份日志就能看出到底是「一次导航几十兆」还是「哪个滚动/接口包在漏」。
     */
    fun uidNow(): Long = runCatching {
        android.net.TrafficStats.getUidRxBytes(android.os.Process.myUid())
    }.getOrDefault(-1L)

    /** 网页链路累计（给退出时的汇总用） */
    val webBytes = java.util.concurrent.atomic.AtomicLong(0)

    fun span(tag: String, from: Long): Long {
        val n = uidNow()
        if (from < 0L || n < 0L || n < from) return -1L
        val d = n - from
        webBytes.addAndGet(d)
        DebugLog.log("NET", "$tag 本 App +${d / 1024}KB（网页链路累计 ${webBytes.get() / 1024 / 1024}MB）")
        return d
    }

    /** 在页面里跑一段 JS，拿回字符串结果 */
    /**
     * ★ 25.49.60：把这只页的视口撑成桌面宽（1280 CSS px）。
     *
     * 59 版想用改 layoutParams 的宽度来撑，日志里 `w` 还是 720 —— Compose 的 AndroidView
     * 由 Compose 测量，改 layoutParams 根本不生效。真正管用的是页面的 `<meta name=viewport>`：
     * WebView 开了 useWideViewPort，meta 一改就会重排。页面重排成 PC 布局之后，
     * 视口 / UA / 页面自己算的签名三样才一致（57 版那堆 `Signature Not Found` 的怀疑点）。
     * 返回执行后的 innerWidth，日志里能看到到底变没变。
     */
    suspend fun widenViewport(web: WebView): Int {
        val js = "(function(){try{var w=1280;var h=document.head||document.documentElement;" +
            "if(!h)return -1;var m=document.querySelector('meta[name=\"viewport\"]');" +
            "if(!m){m=document.createElement('meta');m.setAttribute('name','viewport');h.appendChild(m)}" +
            "m.setAttribute('content','width='+w);return window.innerWidth}catch(e){return -2}})()"
        val r = runCatching { unquote(eval(web, js)) }.getOrDefault("").trim()
        return r.toIntOrNull() ?: -1
    }

    suspend fun eval(web: WebView, js: String): String = withTimeout(10_000) {
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                web.evaluateJavascript(js) { v ->
                    cont.resume(v ?: "null")
                }
            }
        }
    }

    /**
     * 用「签名页自己的身份」发一个 GET 请求，把响应体原样拿回来（拿不到返回 null）。
     *
     * 楼中楼那个接口用 OkHttp + a_bogus 打，一直是 200 + 空 body（风控）。页面里的
     * fetch 带的是这只 WebView 自己的 UA、sec-ch-ua、referer、cookie，跟真人浏览器
     * 一模一样，而且 a_bogus 就在页面里现算，最接近网页版真实发出的那一下。
     */
    suspend fun fetch(
        web: WebView,
        path: String,
        params: Map<String, String>,
        /** 带上一个同源的 referer：抖音的风控会看这个，光有首页 referer 会被 302 回首页 HTML */
        referrer: String? = null,
        /** 把文档地址临时改到某个页面路径（replaceState）：fetch 的 Referer 会跟着变 */
        pagePath: String? = null,
    ): String? {
        runCatching { Dy2Api.allowRequest(path) }
        val key = "__dy" + (System.nanoTime() % 100000).toString()
        // 导航到新页面后注入的那份脚本有可能还没就位，先确认 DYSign 在；
        // 不在就没有 a_bogus，这一下必被风控扔掉
        runCatching {
            val probe = unquote(eval(web, "(typeof DYSign==='undefined')?'NO':'YES'"))
            if (probe != "YES") reinject(web)
        }
        val pairs = params.entries.joinToString(",") { (k, v) ->
            "[" + org.json.JSONObject.quote(k) + "," + org.json.JSONObject.quote(v) + "]"
        }
        val js = buildString {
            append("(function(){")
            append("var q=null;")
            append("try{")
            append("var ps=[")
            append(pairs)
            append("];")
            append("var qs=ps.map(function(p){return p[0]+'='+encodeURIComponent(p[1])}).join('&');")
            append("var ab=(typeof DYSign==='undefined')?'':DYSign.abogus(qs,'');")
            append("var u=").append(org.json.JSONObject.quote(BASE))
            append("+").append(org.json.JSONObject.quote(path))
            append("+'?'+qs+(ab?('&a_bogus='+encodeURIComponent(ab)):'');")
            append("window['").append(key).append("']='WAIT';")
            if (!pagePath.isNullOrBlank()) {
                // 不导航、只把文档地址换掉：签名脚本还在，fetch 的 Referer 变成视频页，
                // 跟真人从评论区里点「展开回复」发出去的那一下最接近
                append("try{history.replaceState(null,'',")
                append(org.json.JSONObject.quote(pagePath)).append(")}catch(e){}")
            }
            append("fetch(u,{credentials:'include',")
            if (!referrer.isNullOrBlank()) {
                // referer 只能同源：这里指到具体那条视频页，跟真人从视频页点开评论一模一样
                append(",referrer:").append(org.json.JSONObject.quote(referrer))
            }
            append("})")
            append(".then(function(r){return r.text().then(function(t){window['").append(key)
            append("']='OK:'+r.status+':'+t})})")
            append(".catch(function(e){window['").append(key).append("']='ERR:'+e});")
            append("q='go'")
            append("}catch(e){window['").append(key).append("']='ERR:'+e;q='err'}")
            append("return q})()")
        }
        runCatching { eval(web, js) }
        val t0 = System.currentTimeMillis()
        val until = t0 + 15_000
        while (System.currentTimeMillis() < until) {
            kotlinx.coroutines.delay(250)
            val raw = runCatching { unquote(eval(web, "window['$key']||''")) }.getOrDefault("")
            when {
                raw.startsWith("OK:") -> {
                    // 页面里带回了 HTTP 状态码：分回复一直不出来，先看是 200+空 还是 4xx
                    val rest = raw.removePrefix("OK:")
                    val status = rest.substringBefore(":", "")
                    val body = if (status.isNotEmpty()) rest.substringAfter(":", rest) else rest
                    DebugLog.log(
                        "REPLY",
                        "page $path 状态=$status 耗时=${System.currentTimeMillis() - t0}ms " +
                            "长度=${body.length} 开头=${body.take(160).replace("\n", " ")}",
                    )
                    runCatching { snapshotCookies() }
                    return body
                }
                raw.startsWith("ERR:") -> {
                    DebugLog.log("REPLY", "page $path 失败 ${raw.take(160)} 耗时=${System.currentTimeMillis() - t0}ms")
                    return null
                }
            }
        }
        DebugLog.log("REPLY", "page $path 15s 超时没拿到结果")
        return null
    }

    /**
     * 用页面里的 XMLHttpRequest 发一个 GET —— 这是和 fetch 关键的区别：
     * 抖音自己的 sdk-glue 是**全局钩住 XHR** 的，从页面里发出的 XHR 会被它的
     * bdms 现成 SDK 现场签上 a_bogus（用的是它自己那套最新算法）；
     * 而 fetch 不走那条钩子，只能用我们本地那份手算的签名，遇到挑签名的接口
     * （楼中楼、搜索）就是 200 + 0 字节。
     *
     * 所以这里故意**不带** a_bogus 参数，让页面的 SDK 补。
     */
    suspend fun xhr(
        web: WebView,
        path: String,
        params: Map<String, String>,
        timeoutMs: Long = 12_000,
        /** 带不带 uifid 请求头；重构后的档位矩阵要逐档试，所以做成开关 */
        withUifid: Boolean = true,
    ): String? {
        runCatching { Dy2Api.allowRequest(path) }
        val key = "__dx" + (System.nanoTime() % 100000).toString()
        val pairs = params.entries.joinToString(",") { (k, v) ->
            "[" + org.json.JSONObject.quote(k) + "," + org.json.JSONObject.quote(v) + "]"
        }
        // ★ 25.49.58：Argus 这次把话说明白了 —— `Blocked by ArgusSecurityPlugin Uifid Not Found`。
        // 网页版发请求时**请求头**里带一份 uifid（不是 query 参数），Argus 先查它、再看签名，
        // 我们这条 XHR 以前只带 accept，所以连签名那一步都没走到。
        // 现在 uifid 由 Kotlin 这边先从 cookie 取好（取不到再让页面从 localStorage 兜底），
        // 按网页版的样子挂到请求头上。
        val uf = if (withUifid) runCatching { uifid(web) }.getOrDefault("") else ""
        val js = buildString {
            append("(function(){var q='na';window['").append(key).append("']='WAIT';")
            append("try{var ps=[").append(pairs).append("];")
            append("var qs=ps.map(function(p){return p[0]+'='+encodeURIComponent(p[1])}).join('&');")
            append("var u=").append(org.json.JSONObject.quote(BASE)).append("+")
            append(org.json.JSONObject.quote(path)).append("+'?'+qs;")
            append("var x=new XMLHttpRequest();")
            append("x.onload=function(){window['").append(key)
            append("']='OK:'+(x.status||0)+':'+(x.responseText||'')};")
            append("x.onerror=function(){window['").append(key).append("']='ERR:net'};")
            append("x.open('GET',u,true);x.withCredentials=true;")
            append("x.setRequestHeader('accept','application/json, text/plain, */*');")
            append("var uf=").append(org.json.JSONObject.quote(uf)).append(";")
            if (withUifid) {
                // 只有这一档要 uifid；别的档位必须真的不带，否则档位就分不出来了
                append("if(!uf){try{uf=localStorage.getItem('UIFID')||localStorage.getItem('uifid')" +
                    "||localStorage.getItem('__UIFID')||''}catch(e){}}")
                append("if(uf){x.setRequestHeader('uifid',uf);x.setRequestHeader('UIFID',uf);}")
            }
            // csrf token 也带上：写操作要它，读接口带着也无害（网页版一直带）
            append("var cs='';try{var cc=document.cookie.match(/(?:^|;\\s*)passport_csrf_token=([^;]+)/);")
            append("if(cc)cs=cc[1];}catch(e){}")
            append("if(cs){x.setRequestHeader('x-secsdk-csrf-token',cs);}")
            append("x.send();q='go'")
            append("}catch(e){window['").append(key).append("']='ERR:'+e}return q})()")
        }
        runCatching { eval(web, js) }
        val t0 = System.currentTimeMillis()
        val until = t0 + timeoutMs
        while (System.currentTimeMillis() < until) {
            kotlinx.coroutines.delay(200)
            val raw = runCatching { unquote(eval(web, "window['$key']||''") ) }.getOrDefault("")
            when {
                raw.startsWith("OK:") -> {
                    val rest = raw.removePrefix("OK:")
                    val status = rest.substringBefore(":", "")
                    val body = rest.substringAfter(":", rest)
                    // ★ 25.49.41：非 200 一定要把报文头带上 —— 25.49.40 只打了「长度=46」，
                    // 谁都猜不出那 46 字节是 Argus 的哪句拒绝
                    val head = if (status.trim() == "200") "" else " 报文=${body.take(180)}"
                    lastStatus = status.trim().toIntOrNull() ?: 0
                    DebugLog.log(
                        "REPLY",
                        "xhr $path 状态=$status 耗时=${System.currentTimeMillis() - t0}ms " +
                            "长度=${body.length} uifid=${uf.length}$head",
                    )
                    if (status.trim() == "200" && body.isNotEmpty()) {
                        TrafficMeter.addDouyinApi(body.length.toLong())
                    }
                    runCatching { Dy2Api.noteAuthResult(path, body) }
                    return body
                }
                raw.startsWith("ERR:") -> {
                    lastStatus = 0
                    DebugLog.log("REPLY", "xhr $path 失败 ${raw.take(120)}")
                    return null
                }
            }
        }
        lastStatus = 0
        DebugLog.log("REPLY", "xhr $path ${timeoutMs}ms 超时")
        return null
    }

    /**
     * ★ 24.49：拿**页面自己发过的那条完整 URL** 再发一次。
     *
     * 为什么非这么做不可：楼中楼接口对参数集合挑得极狠 —— 我们手写十来个参数发过去，
     * 一律 3 秒超时 / 200 + 0 字节（24.43～24.48 日志全是它）。而页面自己那条 URL
     * 带着四十来个字段（cut_version、item_type、pc_libra_divert、screen_*、engine_*、
     * downlink、uifid…），实测能回 5360 字节的真回复。
     * 所以把那条 URL 留着当模板，只换 item_id / comment_id / cursor / count，
     * 其余原样不动，再交给页面 SDK 现签 —— 报文形状和真人一模一样。
     */
    suspend fun xhrRaw(
        web: WebView,
        fullUrl: String,
        timeoutMs: Long = 12_000,
        /** 作品接口要 uifid 请求头（57 版日志：不带它是 Uifid Not Found，带了才轮到验签） */
        withUifid: Boolean = false,
    ): String? {
        runCatching { Dy2Api.allowRequest(android.net.Uri.parse(fullUrl).path.orEmpty()) }
        val key = "__dxr" + (System.nanoTime() % 100000).toString()
        val uf = if (withUifid) runCatching { uifid(web) }.getOrDefault("") else ""
        val js = buildString {
            append("(function(){var q='na';window['").append(key).append("']='WAIT';")
            append("try{var u=").append(org.json.JSONObject.quote(fullUrl)).append(";")
            append("var x=new XMLHttpRequest();")
            append("x.onload=function(){window['").append(key)
            append("']='OK:'+(x.status||0)+':'+(x.responseText||'')};")
            append("x.onerror=function(){window['").append(key).append("']='ERR:net'};")
            append("x.open('GET',u,true);x.withCredentials=true;")
            append("x.setRequestHeader('accept','application/json, text/plain, */*');")
            if (uf.isNotEmpty()) {
                append("x.setRequestHeader('uifid',").append(org.json.JSONObject.quote(uf)).append(");")
                append("x.setRequestHeader('UIFID',").append(org.json.JSONObject.quote(uf)).append(");")
            }
            append("x.send();q='go'")
            append("}catch(e){window['").append(key).append("']='ERR:'+e}return q})()")
        }
        runCatching { eval(web, js) }
        val t0 = System.currentTimeMillis()
        val until = t0 + timeoutMs
        while (System.currentTimeMillis() < until) {
            kotlinx.coroutines.delay(200)
            val raw = runCatching { unquote(eval(web, "window['$key']||''")) }.getOrDefault("")
            when {
                raw.startsWith("OK:") -> {
                    val rest = raw.removePrefix("OK:")
                    val status = rest.substringBefore(":", "")
                    val body = rest.substringAfter(":", rest)
                    DebugLog.log(
                        "REPLY",
                        "模板重放 状态=$status 耗时=${System.currentTimeMillis() - t0}ms 长度=${body.length}",
                    )
                    if (status.trim() == "200" && body.isNotEmpty()) {
                        TrafficMeter.addDouyinApi(body.length.toLong())
                    }
                    runCatching { Dy2Api.noteAuthResult(fullUrl, body) }
                    return body
                }
                raw.startsWith("ERR:") -> {
                    DebugLog.log("REPLY", "模板重放 失败 ${raw.take(120)}")
                    return null
                }
            }
        }
        DebugLog.log("REPLY", "模板重放 ${timeoutMs}ms 超时")
        return null
    }

    /**
     * 用页面里的 XMLHttpRequest 发一个 POST（表单体）。
     * 收藏列表 / 历史 / 点赞 / 收藏这个动作这些接口，手算签名一律被
     * ArgusSecurityPlugin 挡成「Blocked by … Signature」，只有页面自己的 SDK 现签才过，
     * 所以跟 [xhr] 一样，不带 a_bogus，交给页面补。
     */
    suspend fun xhrPost(
        web: WebView,
        path: String,
        params: Map<String, String>,
        body: String,
        timeoutMs: Long = 12_000,
        /** 额外的请求头：抖音的写操作（发评论）要 x-secsdk-csrf-token */
        headers: Map<String, String> = emptyMap(),
        /**
         * ★ 24.62：要不要给这条 POST 补 a_bogus。
         *
         * 发评论一直 status_code=5，回头查到这里：**读**接口都带 a_bogus（`get()` 里签的），
         * 而这条 `xhrPost` 从 24.42 起压根没签过名 —— 抖音的写接口比读接口查得严，
         * 一份没有 a_bogus 的表单提交，服务端只会当成「参数不对」直接打回 5。
         * 签名的输入必须是「不含 a_bogus 的 query + body」，所以只能在页面里串好 query 再算。
         */
        signBody: Boolean = false,
        /**
         * ★ 25.63.34：query 里原本的 x-secsdk-web-signature / timestamp 是上一次页面发请求时
         * 算的，重放时早过期了。true 时先在页面里用 DYSign.secsdkSign 按当前 uifid + 时间戳
         * 重算一遍（连同 uifid/timestamp 一起补进 query），再签 a_bogus。
         */
        refreshSecsdk: Boolean = false,
    ): String? {
        runCatching { Dy2Api.allowRequest(path) }
        val key = "__dxp" + (System.nanoTime() % 100000).toString()
        val uf = runCatching { uifid(web) }.getOrDefault("")
        val pairs = params.entries.joinToString(",") { (k, v) ->
            "[" + org.json.JSONObject.quote(k) + "," + org.json.JSONObject.quote(v) + "]"
        }
        val js = buildString {
            append("(function(){var q='na';window['").append(key).append("']='WAIT';")
            append("try{var ps=[").append(pairs).append("];")
            append("var qs=ps.map(function(p){return p[0]+'='+encodeURIComponent(p[1])}).join('&');")
            append("var body=").append(org.json.JSONObject.quote(body)).append(";")
            append("var uf=").append(org.json.JSONObject.quote(uf)).append(";")
            append("if(!uf){try{uf=localStorage.getItem('UIFID')||localStorage.getItem('uifid')||''}catch(e){}}")
            append("var u=").append(org.json.JSONObject.quote(BASE)).append("+")
            append(org.json.JSONObject.quote(path)).append("+'?'+qs;")
            if (refreshSecsdk) {
                append("try{if(typeof DYSign!=='undefined'&&DYSign.secsdkSign){")
                append("var ux=DYSign.secsdkSign(u,{uifid:uf});")
                append("var qi=ux.indexOf('?');var qx=qi<0?'':ux.slice(qi+1);")
                append("var sx=(DYSign.abogus?DYSign.abogus(qx,body):'');")
                append("if(sx&&qx.indexOf('a_bogus=')<0)ux=ux+'&a_bogus='+encodeURIComponent(sx);")
                append("u=ux;window['").append(key).append("_sig']=String(sx||'').length;")
                append("}else{window['").append(key).append("_sig']=-2;}}catch(e){window['")
                    .append(key).append("_sig']=-1;}")
            } else if (signBody) {
                // 签名输入 = 不含 a_bogus 的 query + body，算完再挂到 URL 尾巴上
                append("try{var sg=(typeof DYSign!=='undefined'&&DYSign.abogus)?DYSign.abogus(qs,body):'';")
                append("if(sg)u=u+'&a_bogus='+encodeURIComponent(sg);")
                append("window['").append(key).append("_sig']=String(sg||'').length;}catch(e){window['")
                    .append(key).append("_sig']=-1;}")
            }
            append("var x=new XMLHttpRequest();")
            append("x.onload=function(){window['").append(key)
            append("']='OK:'+(x.status||0)+':'+(x.responseText||'')};")
            append("x.onerror=function(){window['").append(key).append("']='ERR:net'};")
            append("x.open('POST',u,true);x.withCredentials=true;")
            append("try{x.setRequestHeader('origin','https://www.douyin.com');}catch(e){}")
            append("x.setRequestHeader('content-type','application/x-www-form-urlencoded; charset=UTF-8');")
            append("x.setRequestHeader('accept','application/json, text/plain, */*');")
            // ★ 25.63.33：网页版每条 /aweme/v1/web/ 请求都挂 uifid 请求头，Argus 先查它再看签名；
            //   xhrPost 之前只带了 CSRF，POST 发评论一直被 403 空包挡回来，这里跟 GET 一样补上。
            append("if(uf){try{x.setRequestHeader('uifid',uf);x.setRequestHeader('UIFID',uf);}catch(e){}}")
            headers.forEach { (k, v) ->
                append("try{x.setRequestHeader(").append(org.json.JSONObject.quote(k)).append(",")
                    .append(org.json.JSONObject.quote(v)).append(")}catch(e){};")
            }
            append("x.send(").append(org.json.JSONObject.quote(body)).append(");q='go'")
            append("}catch(e){window['").append(key).append("']='ERR:'+e}return q})()")
        }
        if (signBody || refreshSecsdk) {
            // 签名脚本（DYSign）不在就直接重注一次，否则那次请求等于没签
            val probe = runCatching { unquote(eval(web, "(typeof DYSign==='undefined')?'NO':'YES'")) }
                .getOrDefault("NO")
            if (probe != "YES") runCatching { reinject(web) }
        }
        runCatching { eval(web, js) }
        val t0 = System.currentTimeMillis()
        val until = t0 + timeoutMs
        while (System.currentTimeMillis() < until) {
            kotlinx.coroutines.delay(200)
            val raw = runCatching { unquote(eval(web, "window['$key']||''") ) }.getOrDefault("")
            when {
                raw.startsWith("OK:") -> {
                    val rest = raw.removePrefix("OK:")
                    val status = rest.substringBefore(":", "")
                    val text = rest.substringAfter(":", rest)
                    val sig = if (signBody || refreshSecsdk) {
                        runCatching { unquote(eval(web, "String(window['$key" + "_sig']||'')")) }
                            .getOrDefault("")
                    } else ""
                    DebugLog.log(
                        "DYAPI",
                        "post $path 状态=$status 耗时=${System.currentTimeMillis() - t0}ms " +
                            "长度=${text.length} uifid=${uf.length}" + (if (signBody || refreshSecsdk) " a_bogus长度=$sig" else ""),
                    )
                    if (status.trim() == "200" && text.isNotEmpty()) {
                        TrafficMeter.addDouyinApi(text.length.toLong())
                    }
                    runCatching { Dy2Api.noteAuthResult(path, text) }
                    return text
                }
                raw.startsWith("ERR:") -> {
                    DebugLog.log("DYAPI", "post $path 失败 ${raw.take(120)}")
                    return null
                }
            }
        }
        DebugLog.log("DYAPI", "post $path ${timeoutMs}ms 超时")
        return null
    }

    /**
     * 真去抖音点一次「收藏」：把签名页导航到这条视频的官方页，点页面右上角那颗收藏按钮，
     * 再读按钮的 aria-pressed 确认状态真的变了。接口层被 Argus 拦的时候只有这条是真可靠 ——
     * 请求是页面自己发的，参数、头、签名全是官方的。
     * 返回 "OK" / "NOBTN"（页面上没找到按钮，多半是没登录/被拦）/ "NOEFFECT" / "ERR"。
     */
    suspend fun collectByClick(web: WebView, videoId: String, want: Boolean): String {
        if (!loggedIn()) {
            DebugLog.log("DYAPI", "收藏点按 没有登录态（CookieManager 里没 sessionid）")
            return "NOLOGIN"
        }
        // 视频详情页上那颗收藏按钮。官方 PC 页有两种入口：/video/<id> 和首页的 ?modal_id=<id>，
        // 两种写法都试；选择器也从 data-e2e 一路兜到「文字正好是收藏/已收藏的最里层节点」
        val FIND = "(function(){var b=null;" +
            "var sels=['[data-e2e=\"video-player-collect\"]','[data-e2e=\"video-collect\"]'," +
            "'[data-e2e=\"video-detail-collect\"]','[aria-label*=\"收藏\"]','[title*=\"收藏\"]'];" +
            "for(var i=0;i<sels.length;i++){var e=document.querySelector(sels[i]);if(e){b=e;break;}}" +
            "if(!b){var ns=document.querySelectorAll('span,div,p,a,button');" +
            "for(var j=0;j<ns.length;j++){var el=ns[j];if(el.childElementCount>0)continue;" +
            "var tx=(el.textContent||'').trim();if(tx==='收藏'||tx==='已收藏'){b=el.parentElement||el;break;}}}" +
            "if(!b)return 'NOBTN:'+location.href+':'+(document.body?document.body.innerText.length:0);" +
            "window.__dcbtn=b;var st=b.getAttribute('aria-pressed')||'';" +
            "if(!st){st=((b.textContent||'').indexOf('已收藏')>=0)?'true':'false';}" +
            "return 'OK:'+st})()"
        val STATE = "(function(){var b=window.__dcbtn;if(!b)return 'NOBTN';" +
            "var st=b.getAttribute('aria-pressed')||'';" +
            "if(!st){st=((b.textContent||'').indexOf('已收藏')>=0)?'true':'false';}" +
            "return 'OK:'+st})()"
        // 两种入口轮流试；页面没铺好（作品页要等它把右侧栏画出来）就多等一会儿
        val urls = listOf(
            "https://www.douyin.com/video/$videoId",
            "https://www.douyin.com/?modal_id=$videoId",
        )
        var hit = ""
        for (u in urls) {
            runCatching { navigate(web, u, 12_000) }
            // 等页面真把详情画出来再找按钮（以前固定等 1.6 秒，探到的永远是空壳）
            val len = awaitDetailBody(web, 1500, 14_000)
            // 按钮在右侧栏，是懒挂的：正文够了再给它 1 秒
            kotlinx.coroutines.delay(1_000)
            var probe = runCatching { unquote(eval(web, FIND)) }.getOrDefault("NOBTN")
            if (!probe.startsWith("OK:")) {
                // 还没找到：先滚到顶再点一下播放区（很多版本要「交互过」才把侧栏那几个按钮画出来）
                runCatching {
                    eval(
                        web,
                        "(function(){try{window.scrollTo(0,0);" +
                            "var v=document.querySelector('video,[data-e2e=\"video-detail\"]');" +
                            "if(v){v.click()}}catch(e){}return '1'})()",
                    )
                }
                kotlinx.coroutines.delay(1_500)
                probe = runCatching { unquote(eval(web, FIND)) }.getOrDefault("NOBTN")
            }
            DebugLog.log("DYAPI", "收藏点按 探针 $u 正文=$len 字 → ${probe.take(120)}")
            if (probe.startsWith("OK:")) { hit = probe.removePrefix("OK:"); break }
        }
        if (hit.isBlank()) {
            runCatching { navigate(web, HOME, 6_000) }
            return "NOBTN"
        }
        val before = hit.trim().equals("true", true)
        if (before != want) {
            runCatching { eval(web, "(function(){var b=window.__dcbtn;if(b)b.click();return 'OK'})()") }
            kotlinx.coroutines.delay(1_800)
        }
        val afterRaw = runCatching { unquote(eval(web, STATE)) }.getOrDefault("NOBTN")
        val after = afterRaw.startsWith("OK:") && afterRaw.removePrefix("OK:").trim()
            .equals("true", true)
        // 把页面自己发的收藏请求记下来：以后要改接口就是照这几条抄
        val res = runCatching {
            unquote(
                eval(
                    web,
                    "(function(){try{var a=performance.getEntriesByType('resource')" +
                        ".map(function(e){return e.name}).filter(function(n){" +
                        "return n.indexOf('collect')>=0||n.indexOf('commit')>=0});" +
                        "return JSON.stringify(a.slice(-6))}catch(e){return '[]'}})()",
                ),
            )
        }.getOrDefault("[]")
        runCatching { navigate(web, HOME, 6_000) }
        DebugLog.log(
            "DYAPI",
            "收藏点按 video=$videoId want=$want before=$before after=$afterRaw 页面请求=$res",
        )
        return if (after == want) "OK" else "NOEFFECT"
    }

    /**
     * ★ 24.60：真去抖音关注一位 UP 主 —— 打开他的主页，点那颗「关注」，
     * 再读按钮文字确认变成了「已关注」。接口被 Argus 拦的时候只有这条靠得住。
     * 返回 "OK" / "NOBTN" / "NOEFFECT" / "NOLOGIN" / "ERR"。
     */
    suspend fun followByClick(web: WebView, secUid: String, want: Boolean): String {
        if (!loggedIn()) {
            DebugLog.log("DYAPI", "关注点按 没有登录态")
            return "NOLOGIN"
        }
        if (secUid.isBlank()) return "NOBTN"
        val FIND = "(function(){var b=null;" +
            "var sels=['[data-e2e=\"user-detail-follow\"]','[data-e2e=\"user-follow\"]'," +
            "'[data-e2e=\"follow-btn\"]','[aria-label*=\"关注\"]']; " +
            "for(var i=0;i<sels.length;i++){var e=document.querySelector(sels[i]);if(e){b=e;break;}}" +
            "if(!b){var ns=document.querySelectorAll('button,span,div');" +
            "for(var j=0;j<ns.length;j++){var el=ns[j];if(el.childElementCount>0)continue;" +
            "var tx=(el.textContent||'').trim();if(tx==='关注'||tx==='已关注'||tx==='+ 关注'){b=el.parentElement||el;break;}}}" +
            "if(!b)return 'NOBTN:'+(document.body?document.body.innerText.length:0);" +
            "window.__dfbtn=b;var on=((b.textContent||'').indexOf('已关注')>=0);" +
            "return 'OK:'+(on?'true':'false')})()"
        val STATE = "(function(){var b=window.__dfbtn;if(!b)return 'NOBTN';" +
            "return 'OK:'+(((b.textContent||'').indexOf('已关注')>=0)?'true':'false')})()"
        runCatching { navigate(web, "https://www.douyin.com/user/$secUid", 12_000) }
        val len = awaitDetailBody(web, 1200, 14_000)
        kotlinx.coroutines.delay(900)
        var probe = runCatching { unquote(eval(web, FIND)) }.getOrDefault("NOBTN")
        if (!probe.startsWith("OK:")) {
            // 主页有时候要先滚一下才把头部按钮画出来
            runCatching {
                eval(web, "(function(){try{window.scrollTo(0,0);window.scrollBy(0,120);window.scrollTo(0,0)}catch(e){}return '1'})()")
            }
            kotlinx.coroutines.delay(1_200)
            probe = runCatching { unquote(eval(web, FIND)) }.getOrDefault("NOBTN")
        }
        DebugLog.log("DYAPI", "关注点按 sec=$secUid 正文=$len 字 → ${probe.take(120)}")
        if (!probe.startsWith("OK:")) {
            runCatching { navigate(web, HOME, 6_000) }
            return "NOBTN"
        }
        val before = probe.removePrefix("OK:").trim().equals("true", true)
        if (before != want) {
            runCatching { eval(web, "(function(){var b=window.__dfbtn;if(b)b.click();return 'OK'})()") }
            kotlinx.coroutines.delay(1_800)
        }
        val afterRaw = runCatching { unquote(eval(web, STATE)) }.getOrDefault("NOBTN")
        val after = afterRaw.startsWith("OK:") && afterRaw.removePrefix("OK:").trim()
            .equals("true", true)
        runCatching { navigate(web, HOME, 6_000) }
        DebugLog.log("DYAPI", "关注点按 sec=$secUid want=$want before=$before after=$afterRaw")
        return if (after == want) "OK" else "NOEFFECT"
    }

    /**
     * 等抖音把视频详情页真正画出来。
     *
     * 24.17 日志里 `/video/<id>` 探到的正文只有 1008 字 —— 那是个空壳（SPA 还没把
     * 详情渲染出来，或者被风控换成了引导页）。以前只固定等 1.2~1.6 秒就去找按钮，
     * 于是「收藏找不到按钮」「楼中楼面板没打开」全是同一个原因。
     * 这里改成：轮询正文长度，4 秒还没长起来就 reload 一次，最多等到 maxMs。
     */
    suspend fun awaitDetailBody(web: WebView, minChars: Int = 1500, maxMs: Int = 14_000): Int {
        val t0 = android.os.SystemClock.elapsedRealtime()
        var reloaded = false
        var len = 0
        while (android.os.SystemClock.elapsedRealtime() - t0 < maxMs) {
            len = runCatching {
                unquote(eval(web, "(String(document.body?document.body.innerText.length:0))"))
            }.getOrDefault("0").toIntOrNull() ?: 0
            if (len >= minChars) break
            val spent = android.os.SystemClock.elapsedRealtime() - t0
            if (!reloaded && spent > 4_000) {
                reloaded = true
                runCatching { eval(web, "(function(){location.reload();return '1'})()") }
                DebugLog.log("DYAPI", "详情页正文只有 $len 字，重载一次")
                kotlinx.coroutines.delay(1_500)
            }
            kotlinx.coroutines.delay(500)
        }
        DebugLog.log(
            "DYAPI",
            "详情页就绪 正文=$len 字 耗时=${android.os.SystemClock.elapsedRealtime() - t0}ms 重载=$reloaded",
        )
        return len
    }

    /**
     * 用「真的手指」点一下页面里的某个位置（CSS 像素坐标，左上角为原点）。
     *
     * 为什么非要用原生触摸：`el.dispatchEvent(new MouseEvent('click'))` 造出来的事件
     * 页面里那套 React 事件代理经常直接不认（24.42 日志实证：按钮文本已经命中了
     * 「展开 4 条回复」，点下去 DOM 一条都没多出来）。dispatchTouchEvent 是从
     * WebView 根上下发的真触摸，页面收到的是跟人手一模一样的 pointer/touch/click 序列。
     *
     * 坐标换算：JS 给的是 CSS 像素，WebView 收的是 view 像素，比例 = view 宽 / innerWidth。
     */
    suspend fun tapCss(web: WebView, cx: Float, cy: Float, innerW: Float, innerH: Float): Boolean {
        val vw = web.width.toFloat()
        val vh = web.height.toFloat()
        if (vw <= 0f || vh <= 0f || innerW <= 0f || innerH <= 0f) return false
        val x = (cx * vw / innerW).coerceIn(1f, vw - 1f)
        val y = (cy * vh / innerH).coerceIn(1f, vh - 1f)
        return withContext(Dispatchers.Main) {
            runCatching {
                val t0 = android.os.SystemClock.uptimeMillis()
                fun ev(action: Int, at: Long): android.view.MotionEvent =
                    android.view.MotionEvent.obtain(t0, t0 + at, action, x, y, 0).also {
                        // ★ 25.29：source 必须是触摸屏，否则 Chrome 的输入管线会把这条事件丢掉，
                        // 页面等于什么都没收到（这就是「点了没反应」的一种根源）
                        it.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                    }
                val down = ev(android.view.MotionEvent.ACTION_DOWN, 0L)
                web.dispatchTouchEvent(down)
                down.recycle()
                kotlinx.coroutines.delay(60)
                val move = ev(android.view.MotionEvent.ACTION_MOVE, 70L)
                web.dispatchTouchEvent(move)
                move.recycle()
                kotlinx.coroutines.delay(40)
                val up = ev(android.view.MotionEvent.ACTION_UP, 130L)
                web.dispatchTouchEvent(up)
                up.recycle()
                true
            }.getOrDefault(false)
        }
    }

    /**
     * ★ 25.29：用「真的鼠标」点一下（源设成 SOURCE_MOUSE）。
     *
     * 抖音私信面板是给桌面写的：会话行上挂的是 pointerdown/mousedown，而且有的地方
     * 会看 pointerType 是不是 mouse。以前只发触摸事件，页面拿到的是 touch 指针，
     * 点了半天下班（25.27/25.28 日志「第 1/2/3 种都没打开」就是这个）。
     * 这里先发 hover，再按下抬起，Chrome 会把它翻成 mousedown/mouseup/click。
     */
    suspend fun tapMouse(web: WebView, cx: Float, cy: Float, innerW: Float, innerH: Float): Boolean {
        val vw = web.width.toFloat()
        val vh = web.height.toFloat()
        if (vw <= 0f || vh <= 0f || innerW <= 0f || innerH <= 0f) return false
        val x = (cx * vw / innerW).coerceIn(2f, vw - 2f)
        val y = (cy * vh / innerH).coerceIn(2f, vh - 2f)
        return withContext(Dispatchers.Main) {
            runCatching {
                web.requestFocus()
                val t0 = android.os.SystemClock.uptimeMillis()
                fun ev(action: Int, at: Long, src: Int): android.view.MotionEvent =
                    android.view.MotionEvent.obtain(t0, t0 + at, action, x, y, 0).also {
                        it.source = src
                    }
                val hover = ev(android.view.MotionEvent.ACTION_HOVER_MOVE, 0L, android.view.InputDevice.SOURCE_MOUSE)
                web.dispatchGenericMotionEvent(hover)
                hover.recycle()
                kotlinx.coroutines.delay(60)
                val down = ev(android.view.MotionEvent.ACTION_DOWN, 90L, android.view.InputDevice.SOURCE_MOUSE)
                web.dispatchTouchEvent(down)
                down.recycle()
                kotlinx.coroutines.delay(70)
                val up = ev(android.view.MotionEvent.ACTION_UP, 170L, android.view.InputDevice.SOURCE_MOUSE)
                web.dispatchTouchEvent(up)
                up.recycle()
                true
            }.getOrDefault(false)
        }
    }

    /**
     * 用真键盘按一下回车。桌面版评论框（Draft.js）点了发送没反应时，
     * 页面自己在输入区按 Enter 就会提交 —— 合成 KeyboardEvent 页面不认，
     * 这里直接把 KeyEvent 派给 WebView，走的是真人按键同一条路。
     */
    suspend fun pressEnter(web: WebView): Boolean = withContext(Dispatchers.Main) {
        runCatching {
            web.requestFocus()
            val t0 = android.os.SystemClock.uptimeMillis()
            val down = android.view.KeyEvent(t0, t0, android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_ENTER, 0)
            val up = android.view.KeyEvent(t0, t0 + 40, android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_ENTER, 0)
            web.dispatchKeyEvent(down)
            kotlinx.coroutines.delay(60)
            web.dispatchKeyEvent(up)
            true
        }.getOrDefault(false)
    }
    /**
     * ★ 24.61：走 WebView 自己的输入法通道把字「真敲」进去。
     *
     * 抖音评论框是 Draft.js，JS 合成的 beforeinput / KeyboardEvent / execCommand 它一律
     * 当成假的丢掉（24.43~24.53 反复验证过）。这里拿 WebView 给输入法的那个
     * InputConnection 直接 commitText —— 在渲染进程看来这就是输入法上屏，
     * Draft.js 会按正常输入收字，发送键才会出现。
     */
    suspend fun imeCommit(web: WebView, text: String): Boolean = withContext(Dispatchers.Main) {
        runCatching {
            web.requestFocus()
            val ic = web.onCreateInputConnection(android.view.inputmethod.EditorInfo())
                ?: return@runCatching false
            ic.beginBatchEdit()
            val ok = ic.commitText(text, 1)
            ic.finishComposingText()
            ic.endBatchEdit()
            ok
        }.getOrDefault(false)
    }

    /** JSON 字符串结果反转义 */
    fun unquote(raw: String): String {
        val t = raw.trim()
        if (t.isEmpty() || t == "null") return ""
        return runCatching { JSONTokener(t).nextValue()?.toString() ?: "" }.getOrDefault("")
    }

    /** 算一次 a_bogus；query 必须和真正发出去的参数【完全一致、顺序一致】 */
    suspend fun aBogus(web: WebView, query: String, body: String = ""): String {
        val js = "DYSign?DYSign.abogus(${org.json.JSONObject.quote(query)}," +
            "${org.json.JSONObject.quote(body)}):'NONE'"
        // 不再 awaitReady(20s)：那个标志只在 onPageFinished 时置真，页面导航到视频页/搜索页
        // 之后往往一直不置真，于是每一次签名都干等满 20 秒 —— 日志里签名20018ms / 20030ms
        // 就是这么来的，抖音流、评论区、搜索全被拖成 20 秒一笔。这里改成直接算，
        // 算不出来（脚本不在）就当场重新注入一次，几十毫秒的事
        var v = unquote(runCatching { eval(web, js) }.getOrDefault("null"))
        if (v.isBlank() || v == "NONE") {
            if (reinject(web)) v = unquote(runCatching { eval(web, js) }.getOrDefault("null"))
        }
        if (v.isBlank() || v == "NONE") throw IllegalStateException("签名脚本没跑起来")
        return v
    }

    /** 登录后才有：uifid 是抖音新的 Argus 校验要的，先看 cookie，再看 localStorage */
    suspend fun uifid(web: WebView): String {
        cookieValue("UIFID").takeIf { it.isNotBlank() }?.let { return it }
        val js = "(function(){try{return localStorage.getItem('UIFID')||localStorage.getItem('uifid')" +
            "||localStorage.getItem('__UIFID')||''}catch(e){return ''}})()"
        return unquote(runCatching { eval(web, js) }.getOrDefault("'')")).trim()
    }

    /**
     * 让页面自己的签名 SDK 给这条 URL 算一次：把 URL 挂进 bdmsInvokeList 再 send，
     * 官方签名会把结果写回 window.a_bogus。
     * 手算的 a_bogus 在 reply / search 这种风控严的接口上会被判空（200 + 0 字节），
     * 只有页面自己的这一版签名才是「当前有效」的，所以楼中楼先走这条。
     */
    suspend fun pageABogus(web: WebView, urlNoAbogus: String): String {
        val u = org.json.JSONObject.quote(urlNoAbogus)
        val js = "(function(){try{window.a_bogus='';var x=new XMLHttpRequest();" +
            "x.bdmsInvokeList=[{args:['GET'," + u + ",true],func:function(){}}," +
            "{args:['Accept','application/json, text/plain, */*'],func:function(){}}," +
            "{args:['bd-ticket-guard-web-version',2],func:function(){}}," +
            "{args:['bd-ticket-guard-version',2],func:function(){}}," +
            "{args:['bd-ticket-guard-iteration-version',1],func:function(){}}];" +
            "x.invokeList=[{name:'addEventListener',args:['load',null]}," +
            "{name:'addEventListener',args:['error',null]}];" +
            "x.send();return 'go'}catch(e){return 'ERR:'+e}})()"
        runCatching { eval(web, js) }
        val until = System.currentTimeMillis() + 2_500
        while (System.currentTimeMillis() < until) {
            kotlinx.coroutines.delay(120)
            val v = unquote(runCatching { eval(web, "(window.a_bogus||'')") }.getOrDefault("''"))
            if (v.length >= 20) return v
        }
        return ""
    }

    /**
     * ★ 25.63.109：完整保留 Set-Cookie 里的属性，不再只写 name=value。
     *
     * 之前只写 `kv`，Expires / Path / Domain 全丢了，续期后的 Cookie 会变成会话级；
     * 而且跳过所有 Max-Age=0 / 1970 的删除指令，服务端作废旧 Cookie 后本地还留着。
     * 现在：原样把 Set-Cookie 交给 CookieManager，只有域名明确不属于抖音才跳过；
     * 登录关键的会话 Cookie 如果服务端没给过期时间，本地补 90 天持久化，避免进程回收就丢。
     */
    fun absorbSetCookie(setCookies: List<String>, sourceHost: String = "www.douyin.com") {
        if (setCookies.isEmpty()) return
        val sh = sourceHost.lowercase().removePrefix(".")
        if (sh.isEmpty() || sh == "iesdouyin.com" || sh.endsWith(".iesdouyin.com")) return
        if (sh != "douyin.com" && !sh.endsWith(".douyin.com")) return
        runCatching {
            val cm = CookieManager.getInstance()
            var n = 0
            for (raw in setCookies) {
                val line = raw.trim()
                if (line.isEmpty()) continue
                val kv = line.substringBefore(';').trim()
                val name = kv.substringBefore('=', "").trim()
                if (name.isEmpty() || !kv.contains('=')) continue
                val domain = Regex("(?i)(?:^|;)\\s*Domain=([^;]+)").find(line)
                    ?.groupValues?.getOrNull(1)?.trim()?.lowercase().orEmpty()
                if (domain.isNotEmpty()) {
                    val host = domain.removePrefix(".")
                    if (host.endsWith("iesdouyin.com") ||
                        (host != "douyin.com" && !host.endsWith(".douyin.com"))) continue
                }
                val url = when {
                    domain.startsWith("sso.") -> "https://sso.douyin.com/"
                    domain.startsWith("passport.") -> "https://passport.douyin.com/"
                    else -> "$BASE/"
                }
                val expired = line.contains("Max-Age=0", ignoreCase = true) ||
                    line.contains("1970", ignoreCase = true)
                val hasExpiry = Regex("(?i)(?:Max-Age=|Expires=)").containsMatchIn(line)
                val cookie = if (!expired && name in PERSIST_COOKIE_KEYS && !hasExpiry) {
                    "$line; Max-Age=$COOKIE_PERSIST_AGE_SEC"
                } else {
                    line
                }
                cm.setCookie(url, cookie)
                n++
            }
            if (n > 0) {
                cm.flush()
                snapshotCookies()
            }
        }.onFailure {
            DebugLog.log("DYAPI", "吸收 Set-Cookie 失败 ${it.javaClass.simpleName}: ${it.message?.take(80)}")
        }
    }

    private fun hasSessionCookie(c: String): Boolean {
        if (c.isEmpty()) return false
        return c.contains("sessionid=") || c.contains("sessionid_ss=") ||
            c.contains("sid_guard=") || c.contains("sid_tt=") || c.contains("uid_tt=")
    }

    /** 把当前 WebView Cookie 完整落盘一份快照（仅当当前仍是登录态时才覆盖，避免空 Cookie 冲掉好快照） */
    fun snapshotCookies(force: Boolean = false): Boolean {
        return runCatching {
            val cm = CookieManager.getInstance()
            runCatching { cm.flush() }
            val c = cookie()
            if (!hasSessionCookie(c)) return false
            if (!force && c == lastSnapshot && c == Prefs.str(KEY_COOKIE_BACKUP)) return true
            Prefs.putSync(KEY_COOKIE_BACKUP, c)
            Prefs.putSync(KEY_COOKIE_BACKUP_AT, System.currentTimeMillis().toString())
            lastSnapshot = c
            DebugLog.log("DYAPI", "抖音 Cookie 已落盘 长度=${c.length}")
            true
        }.getOrDefault(false)
    }

    /** 登录完成 / App 退后台时调用：先让 CookieManager 落盘，再同步快照 */
    fun persistCookies() {
        runCatching {
            CookieManager.getInstance().flush()
            snapshotCookies(force = true)
        }
    }

    /**
     * 启动或新建 WebView 前调用：如果 CookieManager 里已经没有登录态，但本地有 30 天内的快照，
     * 就把快照里的 Cookie 补回 CookieManager，并给足持久化过期时间。
     */
    fun restoreCookiesIfNeeded() {
        runCatching {
            val cur = cookie()
            if (hasSessionCookie(cur)) {
                snapshotCookies()
                return
            }
            val bak = Prefs.str(KEY_COOKIE_BACKUP)
            if (!hasSessionCookie(bak)) return
            val at = Prefs.long(KEY_COOKIE_BACKUP_AT, 0L)
            if (at > 0L && System.currentTimeMillis() - at > COOKIE_BACKUP_MAX_AGE_MS) {
                DebugLog.log("DYAPI", "Cookie 快照超过 30 天，已忽略")
                return
            }
            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)
            var n = 0
            bak.split(';').forEach { part ->
                val kv = part.trim()
                val name = kv.substringBefore('=', "").trim()
                if (name.isEmpty() || !kv.contains('=')) return@forEach
                cm.setCookie(
                    "https://www.douyin.com/",
                    "$kv; Domain=.douyin.com; Path=/; Max-Age=$COOKIE_PERSIST_AGE_SEC; Secure",
                )
                n++
            }
            cm.flush()
            lastSnapshot = cookie()
            DebugLog.log("DYAPI", "已从本地快照恢复抖音 Cookie 条数=$n 登录=${loggedIn()}")
        }.onFailure {
            DebugLog.log("DYAPI", "恢复 Cookie 快照失败 ${it.javaClass.simpleName}: ${it.message?.take(80)}")
        }
    }

    /** OkHttp 直连通道也把响应里的 Set-Cookie 吃回来（以前这些通道的续期 Cookie 全丢了） */
    val cookieInterceptor: okhttp3.Interceptor by lazy {
        okhttp3.Interceptor { chain ->
            val resp = chain.proceed(chain.request())
            runCatching { absorbSetCookie(resp.headers("Set-Cookie"), chain.request().url.host) }
            resp
        }
    }

    /**
     * 从 CookieManager 的 cookie 串里取一个值 */
    fun cookieValue(name: String): String {
        val c = cookie()
        if (c.isEmpty()) return ""
        return Regex("(?:^|;)\\s*" + Regex.escape(name) + "=([^;]*)")
            .find(c)?.groupValues?.get(1)?.trim().orEmpty()
    }

    private fun randStr(n: Int, extra: String = "-_"): String {
        val pool = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789" + extra
        val r = java.security.SecureRandom()
        return buildString(n) { repeat(n) { append(pool[r.nextInt(pool.length)]) } }
    }

    fun cookie(): String =
        runCatching { CookieManager.getInstance().getCookie(HOME) }.getOrNull().orEmpty()

    /**
     * 退出抖音登录：只清 douyin 域的 cookie（不碰别的站点），
     * 否则下次打开还是登录态，「退出」等于没退。
     */
    fun logout() {
        runCatching {
            val cm = CookieManager.getInstance()
            val hosts = listOf(
                "https://www.douyin.com/",
                "https://douyin.com/",
                "https://sso.douyin.com/",
            )
            val names = cm.getCookie(HOME).orEmpty()
                .split(";")
                .map { it.trim() }
                .filter { it.contains("=") }
                .map { it.substringBefore("=") }
                .filter { it.isNotBlank() }
            for (h in hosts) {
                for (n in names) {
                    cm.setCookie(h, "$n=; Max-Age=0; Path=/")
                    cm.setCookie(h, "$n=; Max-Age=0; Path=/; Domain=.douyin.com")
                }
                // 没进 cookie 串、但会让服务端认定已登录的那几个，单独清一遍
                for (n in listOf("sessionid", "sessionid_ss", "sid_tt", "sid_guard", "uid_tt", "uid_tt_ss")) {
                    cm.setCookie(h, "$n=; Max-Age=0; Path=/")
                    cm.setCookie(h, "$n=; Max-Age=0; Path=/; Domain=.douyin.com")
                }
            }
            cm.flush()
            // 手动退出登录：备份也一起清掉，否则下次启动会把刚退掉的会话又补回来
            runCatching {
                Prefs.putSync(KEY_COOKIE_BACKUP, "")
                Prefs.putSync(KEY_COOKIE_BACKUP_AT, "0")
                Prefs.flush()
                lastSnapshot = ""
            }
            // 不动 ready：签名脚本还在那只页面的内存里，设成 false 会让下一次算签名白等 20 秒
        }
    }

    /**
     * 有没有登录：抖音登录成功后会给 sessionid / sid_guard 这类 cookie。
     * 判据放宽到 sid_tt / uid_tt —— 有些账号（尤其是扫码后走 passport 跳转的）
     * sessionid 写得比别的慢，只认 sessionid 会误判成没登录。
     */
    fun loggedIn(): Boolean = hasSessionCookie(cookie())

    /**
     * 网页版每个请求都会带 msToken。抖音是页面自己生成、放在 cookie 里（部分版本在
     * localStorage 的 xmst），两处都没有就本地造一个 128 字符的 —— 服务端只校验它
     * 存在且格式对，不校验内容，这一点开源实现（Douyin_TikTok_Download_API /
     * douyinmcp / f2）都是这么干的。
     */
    suspend fun msToken(web: WebView): String {
        cookieValue("msToken").takeIf { it.length > 20 }?.let { return it }
        val js = "(function(){try{return localStorage.getItem('xmst')||localStorage.getItem('msToken')" +
            "||localStorage.getItem('__msToken')||''}catch(e){return ''}})()"
        unquote(runCatching { eval(web, js) }.getOrDefault("'')"))
            .takeIf { it.length > 20 }?.let { return it }
        return randStr(128, "-_=")
    }

    /**
     * verifyFp / fp 就是网页版的 s_v_web_id：cookie 里有就用 cookie 的，
     * 没有就用「verify_+随机」的格式造一个（开源实现里也是这个口径）。
     */
    suspend fun verifyFp(web: WebView): String {
        cookieValue("s_v_web_id").takeIf { it.length > 10 }?.let { return it }
        val js = "(function(){try{return sessionStorage.getItem('s_v_web_id')" +
            "||localStorage.getItem('s_v_web_id')||localStorage.getItem('verifyFp')||''}" +
            "catch(e){return ''}})()"
        unquote(runCatching { eval(web, js) }.getOrDefault("'')")).trim()
            .takeIf { it.isNotBlank() }?.let { return it }
        return "verify_" + randStr(32, "").lowercase()
    }

    /** webid：cookie/localStorage 里有就用，没有就造一个 19 位数字（首位 7） */
    suspend fun webId(web: WebView): String {
        cookieValue("webid").takeIf { it.length >= 15 }?.let { return it }
        val js = "(function(){try{return localStorage.getItem('webid')||''}catch(e){return ''}})()"
        unquote(runCatching { eval(web, js) }.getOrDefault("'')")).trim()
            .takeIf { it.length >= 15 }?.let { return it }
        val r = java.security.SecureRandom()
        return buildString(19) {
            append('7')
            repeat(18) { append(('0' + r.nextInt(10))) }
        }
    }

    /**
     * 页面自己刚才发出去的那条 /aweme/v1/web/ 请求的完整 query（性能条目里能直接读到）。
     *
     * 24.46 用来干什么：发评论被 code=5 顶回来，根子很可能不是签名而是**指纹对不上**——
     * 我们手写死的 browser_platform=Win32 / os_name=Windows / screen 尺寸，跟页面真实发的
     * （日志里是 browser_platform=Linux+armv81、pc_libra_divert=Linux、cpu_core_num=8 那一套）
     * 完全两张皮，风控一比对就判伪造。与其一条条猜，不如把页面刚发过的真实 query 整串拿来，
     * 只替换业务字段。
     */
    suspend fun pageApiQuery(web: WebView): Map<String, String> {
        val js = "(function(){try{var e=performance.getEntriesByType('resource');" +
            "for(var i=e.length-1;i>=0;i--){var n=e[i].name||'';" +
            "if(n.indexOf('/aweme/v1/web/')>=0&&n.indexOf('?')>0)return n.substring(n.indexOf('?')+1)}" +
            "return ''}catch(x){return ''}})()"
        val raw = unquote(runCatching { eval(web, js) }.getOrDefault("''")).trim()
        if (raw.isBlank()) return emptyMap()
        val out = linkedMapOf<String, String>()
        for (kv in raw.split("&")) {
            val i = kv.indexOf('=')
            if (i <= 0) continue
            val k = kv.substring(0, i)
            val v = runCatching {
                java.net.URLDecoder.decode(kv.substring(i + 1), "UTF-8")
            }.getOrDefault(kv.substring(i + 1))
            if (k.isNotBlank()) out[k] = v
        }
        return out
    }
}




