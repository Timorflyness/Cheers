package com.lihuan.bili.data

import android.webkit.WebView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 抖音相关网络活干在这个 App 级作用域里。
 *
 * 之前搜索和楼中楼都写在 composable 的 rememberCoroutineScope 里，页面一重组、
 * 面板一收，请求直接被砍（日志里那行「The coroutine was canceled because it left
 * the composition」就是它），搜索就一直卡在「正在搜…」。这里换成 App 级 job。
 */
object DouyinWork {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** 页面自己取消（关面板/离开）不算失败，别把它当错误写进界面 */
    fun isCancel(t: Throwable): Boolean = t is CancellationException
}

/**
 * 抖音接口（23.41）：只做读，签名交给 DouyinSign。
 *
 * 参数顺序会被签名吃进去，所以这里统一用 LinkedHashMap 并按原样拼 query，
 * 拼完签名、再把 a_bogus 追加在最后发出去——顺序错了抖音直接拒。
 */
object DouyinApi {

    /** 楼中楼接口哪一档参数能通（-1 = 还没试过）。同上一次成功后就不用每条评论都试三遍 */
    private var replyLevel = -1

    /**
     * 网页那条路（导航视频页 → 点「展开」）同一时间只许一个请求跑。
     * 签名页只有一只 WebView：两条楼中楼并发去导航，页面互相被抢走，
     * 24.18 日志里那几串交错的「导航视频页 → 面板 → 钩到 0 字节」就是这么来的。
     */
    private val pageLock = kotlinx.coroutines.sync.Mutex()

    /**
     * ★ 25.19：楼中楼正在用这只 WebView。
     *
     * feed 的自动补货也在抢同一只页面：日志里 21:33:00 面板刚开出来，21:33:10 就被刷走了，
     * 用户点下去时页面已经不是视频页。补货那边看到这个标记就先别动（本来就只是补货，
     * 晚半秒不要紧），把页面让给「用户正等着结果」的那件事。
     */
    @Volatile
    var replyBusy: Boolean = false
        private set

    /** 最近一次楼中楼请求到底返回了什么（一行字的诊断，只拉不到的时候在界面上露出来） */
    var replyDebug: String = ""
        private set

    data class Post(
        val id: String,
        val title: String,
        val cover: String,
        val play: String,
        /** 同一个视频的备选线路（play_addr.url_list 里那几条），第一条 403 就换下一条 */
        val playList: List<String> = emptyList(),
        val author: String,
        val authorAvatar: String,
        /** 作者是否已被当前账号关注：0=未关注 1/2=已关注；接口没给就是 null（不画加号） */
        val followed: Boolean? = null,
        val likes: String,
        val comments: String,
        /** 收藏数（statistics.collect_count 原样字符串；接口没给就是空） */
        val collects: String = "",
        /** 作者的 sec_uid：点头像进他的空间要用 */
        val secUid: String = "",
        /** 作者主页上的三个数（aweme 里的 author 自带，进他的空间直接用） */
        val followers: String = "",
        val following: String = "",
        val awemeCount: String = "",
        /**
         * 清晰度档位：档名 → 播放地址（来自 video.bit_rate，720p/1080p/2K 那几档）。
         * 抖音网页版只给一条 play_addr，真正有多档的只有这个数组，所以单独带出来给播放器切。
         */
        val qualities: List<Pair<String, String>> = emptyList(),
        /** 发布时间（毫秒）：aweme.create_time 是秒，解析时已乘 1000；没给就是 0 */
        val createTime: Long = 0L,
        /**
         * ★ 24.76：片子的原始宽高（video.width / video.height，接口基本都给）。
         * 有了它，**播放器还没报尺寸的时候** UI 就能知道该怎么摆画面：
         * 封面按这个比例垫上去，和第一帧一模一样，既不拉伸也不黑屏。
         */
        val width: Int = 0,
        val height: Int = 0,
        /** 视频时长（毫秒）：精选卡片右下角时长角标用；接口没给就是 0 */
        val durationMs: Long = 0L,
        /** 作者的获赞总数（author.total_favorited；接口没给就是空） */
        val authorLikes: String = "",
        /** IP 属地（aweme.ip_label / author.ip_location；接口没给就是空） */
        val ip: String = "",
        /**
         * ★ 25.63.84：抖音官方的「作者声明：内容由 AI 生成」。
         * 有声明就是这句提示语，没有就是空串（界面据此显示/隐藏那一行灰字）。
         */
        val aiLabel: String = "",
    )

    data class Page(
        val list: List<Post>,
        val cursor: Int,
        val hasMore: Boolean,
        /** 毫秒级游标（主页作品那种 max_cursor 是 1.7e12 的毫秒数，Int 装不下，必须单独给一个 Long） */
        val cursorMs: Long = 0L,
    )

    data class Comment(
        val id: String,
        val user: String,
        val avatar: String,
        val text: String,
        val likes: String,
        /** 图片评论 / 表情包评论的第一张图；没图就是空串 */
        val image: String = "",
        /** 图片宽高（接口给了就带上，没给就 0，按方图摆） */
        val imgW: Int = 0,
        val imgH: Int = 0,
        /** 正文里的表情段（[捂脸] 这种），url 空的话 UI 用 emoji 兑 */
        val emotes: List<Emote> = emptyList(),
        /** 楼中楼有多少条回复（只有主评论才带，子评论一律 0 —— 抖音只显示一层楼中楼） */
        val replyCount: Int = 0,
        /** 接口顺手带回来的前几条楼中楼 */
        val replies: List<Comment> = emptyList(),
        /** 发布时间（毫秒，接口给的是秒）。0 = 接口没给 */
        val createdAt: Long = 0L,
        /** 这条是回复谁的（楼中楼的 reply_id）；主评论为空 */
        val replyTo: String = "",
        /** IP 属地（ip_label）；接口没给就是空 */
        val ip: String = "",
    )

    /** 一个表情段：在 text 的 [start, end) 区间 */
    data class Emote(val start: Int, val end: Int, val name: String, val url: String = "")

    data class CommentPage(val list: List<Comment>, val cursor: Int, val hasMore: Boolean)

    /** 搜索「用户」标签里的一行：头像、昵称、粉丝数、抖音号、sec_uid */
    data class DyUser(
        val name: String,
        val avatar: String,
        val fans: String,
        val douyinId: String,
        val secUid: String,
    )

    class NeedLogin(message: String = "抖音要登录") : Exception(message)
    class ApiError(message: String) : Exception(message)

    private const val BASE = "https://www.douyin.com"

    private val client by lazy {
        okhttp3.OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .addInterceptor(DouyinSign.cookieInterceptor)
            .build()
    }

    /**
     * 推荐流（要登录）。
     *
     * ★ 24.76：一次要 12 条，不再 6 条。日志里每次调用回来只有 **2 条**能用
     * （其余是图文/直播回放/没有 play_addr 的条目，全被 parse 丢掉），而这一趟要 2.4~2.8 秒。
     * 也就是说用户每滑 1~2 条视频就要等一次 2.5 秒的接口 —— 这才是「滑下一条出不来」的底。
     * 要 12 条能拿到 4~5 条可播的，接口耗时涨得很少（大头是签名和服务端排队，不是传输量）
     */
    /**
     * ★ 25.49.6：把签名页里网页自己的 `<video>` 全部摁停。
     * 那只隐藏 WebView 只是借来算签名 / 读 DOM 的。它要是停在推荐流页面上，
     * 网页自己会一条接一条往下播、还往后预取下一条 —— 用户在外面刷我们的流，
     * 等于**两份流量同时在走**（他感觉就是「随便看两三条就两三百兆，户外根本不够用」）。
     * 这里不改页面结构、只禁播，签名和 DOM 都不受影响。
     */
    suspend fun mutePageVideos(web: WebView) {
        runCatching {
            DouyinSign.eval(
                web,
                "(function(){try{" +
                    "if(!window.__dyMute){" +
                    "window.__dyMute=1;" +
                    "document.addEventListener('play',function(e){" +
                    "try{if(e.target&&e.target.tagName==='VIDEO')e.target.pause()}catch(z){}},true);" +
                    "setInterval(function(){try{" +
                    "var vs=document.querySelectorAll('video');" +
                    "for(var i=0;i<vs.length;i++){var v=vs[i];" +
                    "try{if(!v.paused)v.pause();" +
                    "if(v.preload!=='none')v.preload='none';" +
                    "if(v.autoplay)v.autoplay=false}catch(z){}}}catch(z){}},1500)}" +
                    "var vs=document.querySelectorAll('video');" +
                    "for(var i=0;i<vs.length;i++){try{vs[i].pause();vs[i].preload='none'}catch(z){}}" +
                    "return String(vs.length)}catch(e){return '0'}})()",
            )
        }
    }

    /**
     * ★ 25.49.37：网页路整条挂掉时的兜底 —— 走 `:dycore` 的 `tab/feed` 直连。
     *
     * 只在 [feedWeb] 抛异常（风控、空 body、签名页不在状态…）时触发，正常情况一行都不会多走。
     * 需要登录这件事不变：`NeedLogin` 一律原样往上抛，页面还是停在「需要登录」，
     * 不能让匿名兜底把「没登录」伪装成「有内容」。
     */
    suspend fun feed(web: WebView, cursor: Int = 0, count: Int = 20, refreshIndex: Int = 0): Page {
        return try {
            feedWeb(web, cursor, count, refreshIndex)
        } catch (e: NeedLogin) {
            throw e
        } catch (e: Exception) {
            val fb = runCatching { DouyinNet.page(cursor, count, refreshIndex) }.getOrNull()
            val list = fb?.items?.mapNotNull { DouyinNet.toPost(it) }.orEmpty()
            if (list.isEmpty()) throw e
            DebugLog.log(
                "DYCORE",
                "网页路失败（${e.javaClass.simpleName}: ${e.message?.take(60)}）" +
                    " → 库兜底 cursor=$cursor 拿到=${list.size}条 next=${fb!!.nextCursor}",
            )
            Page(list = list, cursor = fb.nextCursor, hasMore = fb.hasMore)
        }
    }

    private suspend fun feedWeb(web: WebView, cursor: Int = 0, count: Int = 20, refreshIndex: Int = 0): Page {
        // 拉流这一下顺手把网页自己的播放摁停（页面重载后标记会丢，所以每次都补一次，几十毫秒）
        mutePageVideos(web)
        val tree = get(web, "/aweme/v1/web/tab/feed/", baseParams(cursor, count, refreshIndex))
        val arr = tree.optJSONArray("aweme_list") ?: throw ApiError("推荐流没返回内容")
        // ★ 25.49.35：**cursor 只能往前**。
        // 探针实测（F:\workbuddy\probe10.log，8 页连打）：服务端每一页都回
        // `max_cursor=0`（不是 20、不是 40），而 has_more 一直是 1。
        // 以前这里 `optInt("max_cursor", ...)` 拿到的就是 0，于是 loadMore 成功一次
        // 就把 cursor 写回 0 —— 下一次又从第一页拿同样的 2 条，全部「整页都见过」，
        // 池子被已看滤光（日志 `池=60 可选=0 摆出=12 新=0 垫=12 已看=2701`），
        // 用户看到的就是「怎么老是这几条」「看不了几个就卡」。
        val mc = tree.optInt("max_cursor", 0)
        // ★ 25.49.36：步长按**页窗口** 20 走，不按回来的条数走。
        // probe11/10 实测：服务端一次只回 2 条、但内部窗口是 20；
        // cursor 每次只 +10 就等于在窗口里半格半步地蹭，窗口重叠 →
        // 25.49.35 的日志里「拿到=7 新=1」正是这么来的（5~6 条是上一窗见过的）。
        // 按 20 走（probe10 连打 8 页）每页 2 条全是新的。
        val next = if (mc > cursor) mc else cursor + 20
        return Page(
            list = parseList(arr),
            cursor = next,
            hasMore = tree.optInt("has_more", 0) == 1,
        )
    }
    /** 搜索页参数：接口版和页面版共用。verifyFp / webid / msToken 是搜索接口的硬门槛 */
    /** 搜索参数：接口版和页面版共用。verifyFp / webid / msToken 是搜索接口的硬门槛 */
    private suspend fun searchParams(
        web: WebView,
        keyword: String,
        cursor: Int,
        count: Int,
        videoOnly: Boolean,
        sort: Int = 0,
    ): LinkedHashMap<String, String> {
        val p = baseParams(cursor, count)
        p["keyword"] = keyword
        p["search_channel"] = if (videoOnly) "aweme_video_web" else "aweme_general"
        p["enable_history"] = "1"
        p["search_source"] = "normal_search"
        p["query_correct_type"] = "1"
        p["is_filter_search"] = "0"
        // 0 综合 / 1 最新发布 / 2 最多点赞：和抖音搜索页那三个筛选项同一套参数
        p["sort_type"] = when (sort) {
            1 -> "1"
            2 -> "2"
            else -> "0"
        }
        p["publish_time"] = "0"
        p["filter_duration"] = ""
        p["offset"] = cursor.toString()
        p["search_id"] = ""
        p["backtrace"] = ""
        p["content_type"] = "0"
        p["need_filter_settings"] = "1"
        p["from_group_id"] = ""
        // 网页版搜索请求一定带这几个；少了任何一个，服务端就是 200 + data:[]
        val ms = runCatching { DouyinSign.msToken(web) }.getOrDefault("")
        p["msToken"] = ms
        val fp = runCatching { DouyinSign.verifyFp(web) }.getOrDefault("")
        p["verifyFp"] = fp
        p["fp"] = fp
        val wid = runCatching { DouyinSign.webId(web) }.getOrDefault("")
        p["webid"] = wid
        val uifid = runCatching { DouyinSign.uifid(web) }.getOrDefault("")
        if (uifid.isNotBlank()) p["uifid"] = uifid
        DebugLog.log(
            "抖音搜索",
            "搜索参数 msToken=${ms.length} verifyFp=${fp.length} webid=${wid.length} uifid=${uifid.length}",
        )
        return p
    }

    /** 搜索结果 JSON：data[] 里 type=1 的视频是 aweme_info */
    private fun parseSearchTree(t: JSONObject?): List<Post> {
        t ?: return emptyList()
        val arr = t.optJSONArray("data")
            ?: t.optJSONArray("aweme_list")
            ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.has("type") && o.optInt("type", 1) != 1) continue
                val aweme = o.optJSONObject("aweme_info") ?: if (o.has("aweme_id")) o else null
                aweme?.let { parse(it) }?.let { add(it) }
            }
        }
    }

    /**
     * 搜索：抖音的搜索结果本来就铺在它自己的网页上，直接开搜索页读渲染结果最靠得住 ——
     * ① 真导航到 douyin.com/search/关键词（页面自己发请求、自己把卡片铺出来）
     * ② 读页面上的结果卡片（DOM）
     * ③ 两条都不行才退回接口（页面 fetch → OkHttp）
     * 卡片上能拿到 id/标题/封面；播放地址等真正点开那一条时再查详情（fillPlay）
     */
    suspend fun search(
        web: WebView,
        keyword: String,
        cursor: Int = 0,
        count: Int = 12,
        /** 0 综合 / 1 最新 / 2 最热：页面 xhr 和接口版都带上，排序才算真生效 */
        sort: Int = 0,
    ): Page {
        val t0 = android.os.SystemClock.elapsedRealtime()
        // 一屏至少 20 条：以前把 UI 的 8 条原样传下去，所以搜出来永远只有几条
        val cnt = maxOf(count, 20)
        val kwUrl = "https://www.douyin.com/search/" + java.net.URLEncoder.encode(keyword, "UTF-8") + "?type=video"
        // 同一个词续页时页面已经停在这个搜索页上，再导航一次纯属白等半秒
        val nav = if (searchPageKey == keyword) {
            true
        } else {
            runCatching { DouyinSign.navigate(web, kwUrl, 5_000) }.getOrDefault(false)
                .also { if (it) searchPageKey = keyword }
        }
        DebugLog.log(
            "抖音搜索",
            "导航搜索页 ready=$nav 耗时=${android.os.SystemClock.elapsedRealtime() - t0}ms 关键词=$keyword",
        )
        if (keyword != lastKeyword) {
            searchSid = ""
            lastKeyword = keyword
        }

        // ① 页面 XHR 优先：抖音自己的 SDK 会钩住 XHR 现场签名，签的是它最新那版 a_bogus。
        // 23.95 的日志里这条路 1.68 秒就回了 863KB JSON，8 条全在 —— 比先傻等 4 秒 DOM 强太多，
        // 所以改成先打它，失败再退。
        if (nav) {
            kotlinx.coroutines.delay(120)
            var body: String? = null
            for (tryIdx in 0 until 2) {
                val p = searchParams(web, keyword, cursor, cnt, videoOnly = false, sort = sort)
                if (searchSid.isNotBlank()) p["search_id"] = searchSid
                body = runCatching {
                    DouyinSign.xhr(web, "/aweme/v1/web/general/search/single/", p, 5_000)
                }.getOrNull()
                val ok = body != null && !body.isBlank() && !body.trimStart().startsWith("<")
                DebugLog.log(
                    "抖音搜索",
                    "页面 xhr 第${tryIdx + 1}次 长度=${body?.length ?: 0} json=$ok " +
                        "耗时=${android.os.SystemClock.elapsedRealtime() - t0}ms",
                )
                if (ok) break
                body = null
                kotlinx.coroutines.delay(300)
            }
            if (body != null) {
                val obj = runCatching { JSONObject(body) }.getOrNull()
                if (obj != null) {
                    val list = parseSearchTree(obj)
                    obj.optJSONObject("log_pb")?.optString("impr_id")
                        ?.takeIf { it.isNotBlank() }?.let { searchSid = it }
                    if (list.isNotEmpty()) {
                        DebugLog.log("抖音搜索", "页面 xhr 命中 $keyword → ${list.size} 条 累计=${cursor + list.size}")
                        return Page(list, cursor + list.size, list.isNotEmpty())
                    }
                    DebugLog.log("抖音搜索", "页面 xhr 空 ${obj.toString().take(90)}")
                }
            }
        }

        // ② OkHttp 直连「综合搜索」，参数和页面那份完全一样
        runCatching {
            val p = searchParams(web, keyword, cursor, cnt, videoOnly = false, sort = sort)
            if (searchSid.isNotBlank()) p["search_id"] = searchSid
            get(web, "/aweme/v1/web/general/search/single/", p)
        }.getOrNull()?.let { t ->
            val list = parseSearchTree(t)
            t.optJSONObject("log_pb")?.optString("impr_id")
                ?.takeIf { it.isNotBlank() }?.let { searchSid = it }
            if (list.isNotEmpty()) {
                DebugLog.log("抖音搜索", "综合接口命中 $keyword → ${list.size} 条")
                return Page(list, cursor + list.size, true)
            }
            DebugLog.log("抖音搜索", "综合接口空 ${t.toString().take(90)}")
        }

        // ③ 视频单频道接口
        runCatching {
            val p = searchParams(web, keyword, cursor, cnt, videoOnly = true, sort = sort)
            if (searchSid.isNotBlank()) p["search_id"] = searchSid
            get(web, "/aweme/v1/web/search/item/", p)
        }.getOrNull()?.let { t ->
            val list = parseSearchTree(t)
            if (list.isNotEmpty()) {
                DebugLog.log("抖音搜索", "item 接口命中 $keyword → ${list.size} 条")
                return Page(list, cursor + list.size, true)
            }
            DebugLog.log("抖音搜索", "item 接口空 ${t.toString().take(90)}")
        }

        // ④ 最后才读页面 DOM（兜底，只给一次机会，不再连等）
        kotlinx.coroutines.delay(300)
        val dom = runCatching { domSearch(web, cnt) }.getOrNull().orEmpty()
        DebugLog.log(
            "抖音搜索",
            "DOM 兜底 ${dom.size} 条 耗时=${android.os.SystemClock.elapsedRealtime() - t0}ms",
        )
        if (dom.isNotEmpty()) return Page(dom, cursor + dom.size, true)

        throw ApiError("这次没搜到结果，换个词或稍后再试")
    }

    @Volatile
    private var searchSid = ""

    /** 签名页当前停在哪一个搜索页上（同一个词翻页就不必再导航） */
    @Volatile
    private var searchPageKey = ""

    @Volatile
    private var lastKeyword = ""

    /** 单条详情：DOM 抓到的只有 id，播之前得用它换成能播的地址 */
    suspend fun detail(web: WebView, id: String): Post? {
        val p = baseParams(0, 1)
        p["aweme_id"] = id
        p["item_id"] = id
        val path = "/aweme/v1/web/aweme/detail/"
        // 25.49.2：页面现签这条路手算签名会被 Argus 挡成签名无效；页面这条路超时了再补一次，
        // 连着打太密时第一次常抛 8s 超时，等半秒重发一般就回来了。
        var viaPage = DouyinSign.xhr(web, path, p, 8_000)
        if (viaPage == null) {
            kotlinx.coroutines.delay(500)
            viaPage = DouyinSign.xhr(web, path, p, 8_000)
        }
        val t = (viaPage
            ?.takeIf { it.trimStart().startsWith("{") }
            ?.let { runCatching { JSONObject(it) }.getOrNull() })
            ?: runCatching { get(web, path, p) }.getOrNull()
        val post = t?.optJSONObject("aweme_detail")?.let { parse(it) }
        DebugLog.log(
            "抖音搜索",
            "详情 ${id.takeLast(6)} 拿到=${post != null} 播放地址=${post?.play?.isNotBlank() == true} " +
                "封面=${post?.cover?.isNotBlank() == true}",
        )
        return post
    }

    /**
     * ★ 25.23：把「别人转发过来的抖音分享文案 / 链接」解析成 awemeId。
     *
     * 用户要的「消息页」里有一类是「别人给我转发视频我看」——微信/QQ 里点转发，
     * 落到我们这儿就是一段文字，里面有 `https://v.douyin.com/xxxx/` 这种短链。
     * 短链要跟一次跳转才看得到 `/video/<id>`，所以这里用 okhttp 直接跟着 302 走到最终地址。
     */
    suspend fun resolveShareId(link: String): String? = withContext(Dispatchers.IO) {
        val raw = link.trim()
        if (raw.isBlank()) return@withContext null
        Regex("(?:/video/|/note/|modal_id=|item_ids=)(\\d{15,25})")
            .find(raw)?.groupValues?.getOrNull(1)?.let { return@withContext it }
        if (Regex("^\\d{15,25}$").matches(raw)) return@withContext raw
        if (!raw.contains("douyin.com")) return@withContext null
        runCatching {
            val req = okhttp3.Request.Builder().url(raw)
                .header("User-Agent", DouyinSign.API_UA)
                .get().build()
            client.newBuilder().followRedirects(true).followSslRedirects(true).build()
                .newCall(req).execute().use { r ->
                    val u = r.request.url.toString()
                    Regex("/(?:video|note|share/video|share/slides)/(\\d{15,25})")
                        .find(u)?.groupValues?.getOrNull(1)
                }
        }.getOrNull()?.also {
            DebugLog.log("IM", "转发链接 ${raw.take(40)} → awemeId=$it")
        }
    }

    /** 一条私信会话（消息页「聊天」那一栏用） */
    data class DyChat(
        val id: String,
        val name: String,
        val avatar: String,
        val text: String,
        val ts: Long,
        /** 网页上本来就是「4 分钟前 / 昨天 14:23」这种字样，原样显示，比时间戳准 */
        val timeText: String = "",
    )

    /**
     * ★ 25.25：抖音私信会话列表 —— 走网页版自己的私信页 `www.douyin.com/chat`。
     *
     * 之前是去猜 `/aweme/v1/web/im/session/list/`，那条路网页端压根不用：网页私信是
     * WebSocket + protobuf（frontier 通道），REST 拉列表永远是 200 空包。真正的入口是
     * 独立私信页 `/chat?isPopup=1`（`/messages` 是 404），页面把会话渲染成 DOM，
     * 我们的签名页本来就已经登录着，导航过去把行读出来就有真数据。
     */
    /**
     * ★ 25.49.4：上一次读到的会话列表。分享面板先拿这份直接上屏，
     * 不用每次打开都干等一趟导航。
     */
    @Volatile
    var imCache: List<DyChat> = emptyList()

    // ★ 25.49.11：会话列表落盘。以前只在内存里，重开 App 就空 —— 进消息页必然
    // 「正在读私信…」白等一趟（用户说的「每次进消息页面都要重新加载」）。
    private const val IM_KEY = "dy_im_sessions"
    private var imLoaded = false

    /** 本机会话：内存优先，内存空了读盘；进消息页先用这份把界面填满，再后台刷新 */
    fun imCached(): List<DyChat> {
        if (!imLoaded) {
            imLoaded = true
            if (imCache.isEmpty()) {
                val raw = runCatching { Prefs.str(IM_KEY) }.getOrDefault("")
                if (raw.isNotBlank()) imCache = parseImStore(raw)
            }
        }
        return imCache
    }

    private fun parseImStore(raw: String): List<DyChat> {
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = ArrayList<DyChat>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val n = o.optString("n").trim()
            if (n.isBlank()) continue
            out.add(
                DyChat(
                    id = n + "#$i",
                    name = n,
                    avatar = o.optString("a"),
                    text = o.optString("p"),
                    ts = o.optLong("ts"),
                    timeText = o.optString("t"),
                ),
            )
        }
        return out
    }

    private fun saveIm(list: List<DyChat>) {
        if (list.isEmpty()) return
        runCatching {
            val arr = JSONArray()
            list.take(40).forEach { c ->
                val o = JSONObject()
                o.put("n", c.name)
                o.put("a", c.avatar)
                o.put("p", c.text)
                o.put("t", c.timeText)
                o.put("ts", c.ts)
                arr.put(o)
            }
            Prefs.put(IM_KEY, arr.toString())
        }
    }

    suspend fun imSessions(web: WebView, deep: Boolean = true): List<DyChat> {
        // ★ 25.49.4：页面已经停在私信页上、而且读得到会话，就不再重新导航一遍（省 2~3 秒）
        val here = runCatching {
            DouyinSign.unquote(DouyinSign.eval(web, "(String(location.href||''))"))
        }.getOrDefault("")
        if (here.contains("douyin.com/chat")) {
            val quick = runCatching { DouyinSign.unquote(DouyinSign.eval(web, IM_JS_ROWS)) }
                .getOrDefault("")
            val rows0 = parseImRows(quick)
            if (rows0.isNotEmpty()) {
                val more0 = if (deep) imScrollMore(web, rows0) else rows0
                imCache = more0
                saveIm(more0)
                DebugLog.log("IM", "私信页已就绪，直接读 ${more0.size} 条会话")
                return more0
            }
        }
        DouyinSign.navigate(web, "https://www.douyin.com/chat?isPopup=1", 25_000)
        kotlinx.coroutines.delay(1_200)
        for (i in 0 until 12) {
            val raw = runCatching { DouyinSign.unquote(DouyinSign.eval(web, IM_JS_ROWS)) }
                .getOrDefault("")
            val rows = parseImRows(raw)
            if (rows.isNotEmpty()) {
                val more = if (deep) imScrollMore(web, rows) else rows
                imCache = more
                saveIm(more)
                DebugLog.log("IM", "私信页读到 ${more.size} 条会话（第${i + 1}轮）")
                return more
            }
            if (i == 4) {
                val st = runCatching {
                    DouyinSign.unquote(
                        DouyinSign.eval(
                            web,
                            "(function(){try{return JSON.stringify([String(location.href||'')," +
                                "document.querySelectorAll('img').length," +
                                "(document.body?document.body.innerText:'').replace(/\\n+/g,'|').slice(0,180)])}catch(e){return '[]'}})()",
                        ),
                    )
                }.getOrDefault("")
                DebugLog.log("IM", "私信页还没出会话 实况=$st")
            }
            kotlinx.coroutines.delay(700)
        }
        // 等不到就再给一次机会：有的账号首屏要等 websocket 建链，刷新一次常常就出来了
        DouyinSign.navigate(web, "https://www.douyin.com/chat?isPopup=1", 20_000)
        kotlinx.coroutines.delay(2_000)
        val again = runCatching { DouyinSign.unquote(DouyinSign.eval(web, IM_JS_ROWS)) }
            .getOrDefault("")
        val rows2 = parseImRows(again)
        val more2 = if (rows2.isEmpty()) rows2 else if (deep) imScrollMore(web, rows2) else rows2
        if (more2.isNotEmpty()) { imCache = more2; saveIm(more2) }
        DebugLog.log("IM", "私信页重进后 ${more2.size} 条会话")
        return more2
    }

    /** 把会话列表容器往下滚一屏（抖音是虚拟滚动，首屏只有十来个会话） */
    private const val IM_JS_MORE =
        "(function(){try{" +
            "var s=document.querySelectorAll('[data-e2e=\"conversation-item\"],[class*=\"ConversationItem\"]');" +
            "if(!s.length)return '0';" +
            "var box=s[0];" +
            "for(var i=0;i<14&&box;i++){var cs=getComputedStyle(box);" +
            "if(/(auto|scroll)/.test(cs.overflowY)&&box.scrollHeight>box.clientHeight+40)break;box=box.parentElement}" +
            "if(!box)return '0';" +
            // 到底了就别再滚（避免反复空转）
            "if(box.scrollTop+box.clientHeight>=box.scrollHeight-8)return '0';" +
            "box.scrollTop=box.scrollHeight;return '1'}catch(e){return '0'}})()"

    /**
     * ★ 25.49.4：会话列表是虚拟滚动的，首屏 DOM 里只挂着十来个会话。
     * 用户要「我加的好友都应该展示在里面」，所以往下滚几屏，把后面的会话也读出来、按名字去重合并。
     */
    private suspend fun imScrollMore(web: WebView, base: List<DyChat>): List<DyChat> {
        val out = ArrayList(base)
        val seen = base.map { it.name }.toHashSet()
        for (k in 0 until 3) {
            val ok = runCatching {
                DouyinSign.unquote(DouyinSign.eval(web, IM_JS_MORE)).trim() == "1"
            }.getOrDefault(false)
            if (!ok) break
            kotlinx.coroutines.delay(600)
            val raw = runCatching { DouyinSign.unquote(DouyinSign.eval(web, IM_JS_ROWS)) }
                .getOrDefault("")
            var added = 0
            for (c in parseImRows(raw)) {
                if (c.name.isBlank() || seen.contains(c.name)) continue
                seen.add(c.name)
                out.add(c)
                added++
            }
            DebugLog.log("IM", "会话下滑第${k + 1}屏 +$added 条，共 ${out.size}")
            if (added == 0) break
        }
        return out
    }

    /**
     * 私信页的会话行：整页扫「有头像 + 2~5 行文字」的最内层块，取第一行当昵称、
     * 时间样式的那行当时间、剩下的当最后一条消息。抖音 DOM 类名常换，这边只认形状。
     */
    private const val IM_JS_ROWS =
        "(function(){try{var all=document.querySelectorAll('div,li,a,section'),cand=[];" +
            "var isT=function(s){return /^(刚刚|昨天|前天|今天|\\d{1,2}:\\d{2}|\\d{1,2}[-\\/月]\\d{1,2}.*|星期.|周.|\\d+\\s*分钟前|\\d+\\s*小时前|\\d+\\s*天前)$/.test(s)};" +
            // ★ 25.49.3：私信面板开着的时候，右侧聊天区里每条消息也是「头像 + 时间 + 内容」两块三行，
            // 以前被当成会话行读了出来，消息页就多出一串「刚刚 / 57分钟前 / 09:28」的假会话（用户截图那些猫头）。
            // 真正的会话行只长在 data-e2e="conversation-item" 里，有它的时候就只认它。
            "var seeds=document.querySelectorAll('[data-e2e=\"conversation-item\"],[class*=\"ConversationItem\"]');var hasSeed=seeds.length>0;" +
            "for(var i=0;i<all.length;i++){var e=all[i];if(!e.querySelector)continue;" +
            "if(hasSeed&&!e.closest('[data-e2e=\"conversation-item\"],[class*=\"ConversationItem\"]'))continue;" +
            "var img=e.querySelector('img');if(!img)continue;" +
            "var r=e.getBoundingClientRect();if(r.height<36||r.height>170||r.width<120)continue;" +
            "var t=(e.innerText||'').trim();if(!t)continue;" +
            "var lines=t.split('\\n').map(function(s){return s.trim()}).filter(function(s){return s.length>0});" +
            "if(lines.length<2||lines.length>5)continue;" +
            // 第一行就是时间的，是聊天气泡，不是会话（会话第一行永远是昵称）
            "if(isT(lines[0]))continue;" +
            "cand.push([e,lines,img])}" +
            "var res=[];" +
            "for(var i=0;i<cand.length;i++){var inside=false;" +
            "for(var j=0;j<cand.length;j++){if(i!=j&&cand[i][0]!==cand[j][0]&&cand[i][0].contains(cand[j][0])){inside=true;break}}" +
            "if(!inside)res.push(cand[i])}" +
            "var out=[],seen={},seenN={};" +
            "for(var i=0;i<res.length;i++){var lines=res[i][1],name=lines[0],time='',rest=[];" +
            "for(var k=1;k<lines.length;k++){if(!time&&isT(lines[k])){time=lines[k]}else{rest.push(lines[k])}}" +
            "if(name.length>28)continue;if(isT(name))continue;" +
            // 同一路会话只留一条（最上面那条最新）
            "if(seenN[name])continue;seenN[name]=1;" +
            "var key=name+'|'+rest.join(' ');if(seen[key])continue;seen[key]=1;" +
            "out.push({n:name,p:rest.join(' ').slice(0,60),t:time,a:(res[i][2].src||res[i][2].getAttribute('src')||res[i][2].getAttribute('data-src')||'')})}" +
            "return JSON.stringify(out)}catch(e){return '[]'}})()"

    private fun parseImRows(raw: String): List<DyChat> {
        if (raw.isBlank()) return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = ArrayList<DyChat>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.optString("n").trim()
            if (name.isBlank()) continue
            val p = o.optString("p").trim()
            var av = o.optString("a").trim()
            if (av.startsWith("//")) av = "https:" + av
            out.add(
                DyChat(
                    id = name + "#" + i,
                    name = name,
                    avatar = av,
                    text = p,
                    ts = 0L,
                    timeText = o.optString("t").trim(),
                ),
            )
        }
        return out
    }

    /** 会话里的一条消息（聊天页用） */
    data class DyMsgLine(
        val text: String,
        val mine: Boolean,
        val time: String,
        val avatar: String,
        /** ★ 25.38：系统提示（「你们已互相关注对方」「XX 加入了群聊」）—— 居中小灰字，不画气泡 */
        val sys: Boolean = false,
        /** ★ 25.39：图片消息（照片 / 表情包）的地址，非空就画图不画文字 */
        val image: String = "",
        /** ★ 25.42：卡片消息里带的链接（分享视频那条），点一下能跳过去 */
        val link: String = "",
    )

    /**
     * ★ 25.47：私信会话的本地缓存。用户抱怨「每次进别人的聊天窗口都很慢，像每次都要重新读一遍」——
     * 确实如此：以前每次进都要点会话行 + 等网页渲染 + 重读 DOM，2~4 秒起。
     * 现在读完就按会话名存一份，下次进先把这份直接摆出来（秒开），再后台刷新覆盖。
     */
    object DyChatCache {
        private val map = java.util.concurrent.ConcurrentHashMap<String, List<DyMsgLine>>()
        private val at = java.util.concurrent.ConcurrentHashMap<String, Long>()

        // ★ 25.49.11：落盘。以前这份缓存只在内存里，杀进程 / 重开 App 就没了 ——
        // 用户说的「每次进消息页面都要重新加载」有一半是它：进来先白等 2~4 秒读网页。
        private const val KEY = "dy_chat_cache"
        private val io = java.util.concurrent.Executors.newSingleThreadExecutor()
        private var loaded = false
        private var lastSave = 0L

        private fun loadOnce() {
            if (loaded) return
            loaded = true
            val raw = runCatching { com.lihuan.bili.data.Prefs.str(KEY) }.getOrDefault("")
            if (raw.isBlank()) return
            val root = runCatching { JSONObject(raw) }.getOrNull() ?: return
            val ks = root.keys()
            while (ks.hasNext()) {
                val k = ks.next()
                val arr = root.optJSONArray(k) ?: continue
                val ls = ArrayList<DyMsgLine>(arr.length())
                for (i in 0 until arr.length()) {
                    val a = arr.optJSONArray(i) ?: continue
                    ls.add(
                        DyMsgLine(
                            text = a.optString(0),
                            mine = a.optInt(1) == 1,
                            time = a.optString(2),
                            avatar = a.optString(3),
                            sys = a.optInt(4) == 1,
                            image = a.optString(5),
                            link = a.optString(6),
                        ),
                    )
                }
                if (ls.isNotEmpty()) map[k] = ls
            }
        }

        private fun saveSoon() {
            val now = System.currentTimeMillis()
            if (now - lastSave < 2_000L) return
            lastSave = now
            runCatching {
                io.execute {
                    runCatching {
                        val root = JSONObject()
                        // 只存最近 12 路、每路最近 200 条，免得 Prefs 被撑大
                        map.entries.take(12).forEach { (k, v) ->
                            val arr = JSONArray()
                            v.takeLast(200).forEach { l ->
                                val one = JSONArray()
                                one.put(l.text)
                                one.put(if (l.mine) 1 else 0)
                                one.put(l.time)
                                one.put(l.avatar)
                                one.put(if (l.sys) 1 else 0)
                                one.put(l.image)
                                one.put(l.link)
                                arr.put(one)
                            }
                            root.put(k, arr)
                        }
                        com.lihuan.bili.data.Prefs.put(KEY, root.toString())
                    }
                }
            }
        }

        fun put(name: String, lines: List<DyMsgLine>) {
            val k = name.trim()
            if (k.isBlank() || lines.isEmpty()) return
            loadOnce()
            map[k] = lines
            at[k] = System.currentTimeMillis()
            saveSoon()
        }

        fun get(name: String): List<DyMsgLine> {
            loadOnce()
            return map[name.trim()] ?: emptyList()
        }

        /** ★ 25.48：自己刚发出去的一条先在本地记上（网页常常读不回自己发的那条） */
        fun append(name: String, line: DyMsgLine) {
            val k = name.trim()
            if (k.isBlank()) return
            loadOnce()
            val cur = map[k].orEmpty()
            if (line.link.isNotBlank() && cur.any { it.link == line.link }) return
            map[k] = cur + line
            at[k] = System.currentTimeMillis()
            saveSoon()
        }

        /** 新鲜度：默认 5 分钟内的缓存可以直接先亮出来 */
        fun fresh(name: String, ttlMs: Long = 5 * 60_000L): Boolean {
            val t = at[name.trim()] ?: return false
            return System.currentTimeMillis() - t < ttlMs
        }

        fun clear() {
            map.clear()
            at.clear()
        }
    }

    /** ★ 25.47：右栏现在开的是不是这一路会话（是的话不必再点会话行，直接读 DOM） */
    suspend fun onChat(web: WebView, name: String): Boolean =
        runCatching { sameChat(panelTitle(web), name) }.getOrDefault(false)

    /** 确认签名页停在私信页上；不在就导航过去并等一等 */
    private suspend fun ensureChatPage(web: WebView) {
        val cur = runCatching {
            DouyinSign.unquote(DouyinSign.eval(web, "(String(location.href||''))"))
        }.getOrDefault("")
        // ★ 25.49.4：这里原来是「含 /chat 且不含 isPopup 才直接返回」，于是从消息页/分享面板进来时
        // （页面本来就停在 /chat?isPopup=1）每次都要再 navigate 一遍同一个地址 ——
        // 整个私信页重新加载 1.5~3 秒，全耗在这。用户说的「点进聊天框好慢好慢」就是它。
        // 页面上已经在私信页了就直接用，别再重载。
        if (cur.contains("douyin.com/chat")) return
        // ★ 25.49.4：不再先试整页版 /chat（那版本来就没有输入框，25.33 已经验过），
        // 白等 2 秒再退回来 —— 直接去验证过能用的弹窗版，省掉这一趟
        DouyinSign.navigate(web, "https://www.douyin.com/chat?isPopup=1", 25_000)
        kotlinx.coroutines.delay(1_500)
    }

    /**
     * ★ 25.27：点开某个会话。
     *
     * 25.26 只点了一下「行左侧头像」就当成功了，其实面板没开，接着读到的 6 个节点
     * 就是左边那列会话列表 —— 界面上把「昵称/日期/预览」当成一条条气泡画了出来。
     * 现在：优先点昵称文字，点完**必须**看到右边出现输入框（textarea/contenteditable）
     * 才算真打开；打不开就换两个落点再试，三次都不行就如实返回 false，不再硬读。
     */
    suspend fun chatOpen(web: WebView, name: String): Boolean =
        chatOpenAndRead(web, name).isNotEmpty()

    /**
     * ★ 25.30：点开会话并且把消息读回来，一步到位。
     *
     * 25.29 的日志说明了真相：mouse 这套是能点开的（有的会话第一次轮询输入框就出现了），
     * 之所以还是白页，是「读」那一步没读到 —— 读的容器要求「必须能滚、必须在右半边」，
     * 消息少的会话压根不滚，于是被排除了。
     * 所以现在成功标准改成「真的读到消息」：每一种点法点完都去读一次，读到就返回。
     */
    suspend fun chatOpenAndRead(web: WebView, name: String): List<DyMsgLine> {
        val t0 = DouyinSign.uidNow()
        val got = chatOpenInner(web, name)
        DouyinSign.span("开会话「$name」", t0)
        return got
    }

    suspend fun chatOpenInner(web: WebView, name: String): List<DyMsgLine> {
        ensureChatPage(web)
        val nm = JSONObject.quote(name)
        // ★ 25.39：面板开着 ≠ 开的是这一路。
        // 25.36 那句「面板还开着就先直接读」把好几个会话都读成了同一个人的记录：
        // 点 up 时面板上还挂着 yy，于是 up 里显示了 yy 的「欧坤欧坤」（用户截图就是这个）。
        // 现在先看右栏标题，只有标题对上这一路才敢直接读。
        val title0 = panelTitle(web)
        if (hasInput(web) && sameChat(title0, name)) {
            val again = chatMessages(web)
            DebugLog.log("IM", "开会话「$name」 面板正开着这一路（标题=$title0），直接读 ${again.size} 条")
            if (again.isNotEmpty()) return again
        } else if (title0.isNotBlank()) {
            DebugLog.log("IM", "开会话「$name」 面板现在开的是「$title0」，得先切过去")
        }
        val find = "(function(){try{window.__row=null;var nm=$nm,cand=[];" +
            "var all=document.querySelectorAll('div,li,a');" +
            "for(var i=0;i<all.length;i++){var e=all[i];if(!e.querySelector)continue;" +
            "if(!e.querySelector('img'))continue;" +
            "var r=e.getBoundingClientRect();if(r.height<36||r.height>190||r.width<120)continue;" +
            "var t=(e.innerText||'').trim();if(!t)continue;" +
            "if(t.split('\\n')[0].trim()!==nm)continue;" +
            "cand.push(e)}" +
            "if(!cand.length)return '0';" +
            "var e=cand[0];for(var i=1;i<cand.length;i++){" +
            "if(cand[i].getBoundingClientRect().height<e.getBoundingClientRect().height)e=cand[i]}" +
            "window.__row=e;var r=e.getBoundingClientRect();" +
            "try{window.__rowInfo='<'+(e.tagName||'')+'> role='+(e.getAttribute?String(e.getAttribute('role')||''):'')" +
            "+' a='+((e.closest&&e.closest('a'))?'Y':'N')+' html='+((e.outerHTML||'').replace(/\\s+/g,' ').slice(0,520))}catch(z){window.__rowInfo=''}" +
            "try{var a=e.closest?e.closest('a'):null;window.__href=a?(a.href||''):''}catch(z){window.__href=''}" +
            "window.__cxy=[r.left+r.width*0.4,r.top+r.height/2,window.innerWidth,window.innerHeight];" +
            "window.__cxy2=[r.left+26,r.top+r.height/2,window.innerWidth,window.innerHeight];" +
            "return '1'}catch(x){return '9'}})()"
        val probe = "(function(){try{var a=document.querySelectorAll('textarea').length," +
            "b=document.querySelectorAll('[contenteditable=\"true\"]').length," +
            "im=document.querySelectorAll('img').length," +
            "tx=(document.body.innerText||'').replace(/\\s+/g,' ').slice(0,110);" +
            "return 'ta='+a+' ce='+b+' img='+im+' href='+(location.href||'').slice(0,50)+" +
            "' 正文='+tx}catch(e){return 'probeErr'}})()"
        // 在页面里给这一行补一整套 pointer/mouse/click（React 代理认合成事件的情况）
        val jsClick = "(function(){try{var e=window.__row;if(!e)return '0';" +
            "var r=e.getBoundingClientRect(),x=r.left+r.width*0.4,y=r.top+r.height/2;" +
            "try{e.scrollIntoView({block:'center'})}catch(z){}" +
            "var deep=e;try{var d=document.elementFromPoint(x,y);if(d&&e.contains(d))deep=d}catch(z){}" +
            "function fireOn(node,t){try{var ev;" +
            "if(t.indexOf('pointer')===0&&window.PointerEvent){" +
            "ev=new PointerEvent(t,{bubbles:true,cancelable:true,composed:true,clientX:x,clientY:y,pointerId:1,pointerType:'mouse',isPrimary:true,button:0,buttons:1})" +
            "}else{ev=new MouseEvent(t,{bubbles:true,cancelable:true,composed:true,clientX:x,clientY:y,button:0,buttons:1})}" +
            "node.dispatchEvent(ev)}catch(z){}}" +
            "var order=['pointerover','mouseover','pointermove','mousemove','pointerdown','mousedown','pointerup','mouseup','click'];" +
            "for(var i=0;i<order.length;i++){fireOn(e,order[i])}" +
            "for(var i=0;i<order.length;i++){fireOn(deep,order[i])}" +
            "try{deep.click()}catch(z){}try{e.click()}catch(z){}" +
            "return '1'}catch(x){return '9'}})()"
        // ★ 25.35：25.34 的「行直点」也没成（ok=1 但页面没反应），说明 React 的代理监听
        // 压根没收到我们合成的 click —— 要么那段监听挂在别的根上，要么它在 handler 里
        // 判了 isTrusted。这一版换成**直接调 React 自己的 onClick 属性**（fiber 上挂着
        // __reactProps$xxx），绕过事件系统；同时装一个探子，把 window.open 和
        // pushState/replaceState 的跳转意图记下来，就知道「点了但页面自己没跳」还是
        // 「它想跳、被我们挡了」。
        val spyJs = "(function(){try{if(!window.__spy){window.__spy=1;window.__lastOpen='';window.__route='';" +
            "window.open=function(u){try{window.__lastOpen=String(u||'')}catch(z){}try{if(u)location.href=u}catch(z){}return null};" +
            "var ps=history.pushState,rs=history.replaceState;" +
            "history.pushState=function(a,b,c){try{window.__route=String(c||'')}catch(z){}return ps.apply(history,arguments)};" +
            "history.replaceState=function(a,b,c){try{window.__route=String(c||'')}catch(z){}return rs.apply(history,arguments)};}" +
            "return '1'}catch(x){return '0'}})()"
        val reactJs = "(function(){try{var e=window.__row;if(!e)return '0';var hit=[];" +
            "function call(node){if(!node)return;var ks=[];try{ks=Object.keys(node)}catch(z){return}" +
            "for(var i=0;i<ks.length;i++){var k=ks[i];if(k.indexOf('__reactProps$')!==0)continue;" +
            "var p=node[k];if(!p)continue;var ns=['onClick','onMouseDown','onPointerDown','onTouchStart'];" +
            "for(var j=0;j<ns.length;j++){var f=p[ns[j]];if(typeof f!=='function')continue;" +
            "try{f({type:'click',target:node,currentTarget:node,clientX:0,clientY:0,button:0,buttons:1,which:1," +
            "isTrusted:false,preventDefault:function(){},stopPropagation:function(){},persist:function(){},nativeEvent:{}});" +
            "hit.push(ns[j])}catch(z){hit.push('!'+ns[j])}}}}" +
            "function walk(node,d){if(!node||d>3)return;call(node);var ch=node.children||[];" +
            "for(var i=0;i<ch.length&&i<10;i++)walk(ch[i],d+1)}" +
            "var t=e.querySelector('[data-e2e=\"conversation-item\"]')||e;walk(t,0);if(!hit.length)walk(e,0);" +
            "window.__hit='react='+hit.join(',');return hit.length?'1':'0'}catch(x){window.__hit='react异常 '+x;return '9'}})()"
        val ways = listOf("react", "row", "hit", "hit2", "touch", "mouse", "href")
        // ★ 25.32：先按坐标做一次命中测试，顺着 elementFromPoint 往上找「手型/role=button/a」的壳，
        // 在它身上补一整套 pointer/mouse/click；顺手把 window.open 劫成同页跳转（弹出窗在
        // 没有 WebChromeClient 的 WebView 里会被直接丢弃），并把命中链写进日志。
        val hitJs = "(function(){try{window.__hit='';" +
            "try{window.open=function(u){try{if(u)location.href=u}catch(z){}return null}}catch(z){}" +
            "var c=window.__cxy;if(!c){window.__hit='无坐标';return '0'}" +
            "var x=c[0],y=c[1];" +
            "var e=document.elementFromPoint(x,y);" +
            "window.__hit='xy='+Math.round(x)+','+Math.round(y)+' 命中='+(e?e.tagName+'/'+String(e.className||'').slice(0,20):'null');" +
            "if(!e)return '0';" +
            "var n=e;for(var i=0;i<9&&n;i++){var cs2=getComputedStyle(n);" +
            "if(cs2.cursor==='pointer'||(n.getAttribute&&n.getAttribute('role')==='button')||n.tagName==='A'||n.tagName==='BUTTON')break;" +
            "n=n.parentElement}" +
            "if(!n)n=e;" +
            "window.__hit=window.__hit+' 点='+n.tagName+'/'+(n.getAttribute?String(n.getAttribute('role')||''):'');" +
            "function fire(node,tp){try{var ev;if(tp.indexOf('pointer')===0&&window.PointerEvent){" +
            "ev=new PointerEvent(tp,{bubbles:true,cancelable:true,composed:true,clientX:x,clientY:y,pointerId:1,pointerType:'mouse',isPrimary:true,button:0,buttons:1})" +
            "}else{ev=new MouseEvent(tp,{bubbles:true,cancelable:true,composed:true,clientX:x,clientY:y,button:0,buttons:1})}" +
            "node.dispatchEvent(ev)}catch(z){}}" +
            "var order=['pointerover','mouseover','pointermove','mousemove','pointerdown','mousedown','pointerup','mouseup','click'];" +
            "for(var i=0;i<order.length;i++){fire(n,order[i])}" +
            "try{n.click()}catch(z){}" +
            "return '1'}catch(x2){window.__hit='异常 '+x2;return '9'}})()"
        // ★ 25.34：25.33 的行结构日志把话说清了 —— 会话行是
        // <div data-index><div data-e2e="conversation-item">…，行里根本没有 <a>，
        // 而且 elementFromPoint 命中的是盖在上面的 DIV/parent-route-contain，
        // 也就是我们所有「按坐标点」都被那层壳吃掉了，一次都没落到行上。
        // 所以这一步绕开命中测试：直接在 conversation-item 上派发整套事件（React 是
        // 根节点代理监听，冒泡上去就能收到），另外把吃到点击的那层壳临时 pointer-events 关掉再点一次。
        val rowClickJs = "(function(){try{var e=window.__row;if(!e)return '0';" +
            "var t=e.querySelector('[data-e2e=\"conversation-item\"]')||e;" +
            "var r=t.getBoundingClientRect(),x=r.left+r.width*0.5,y=r.top+r.height/2;" +
            "function fire(node,tp){try{var ev;if(tp.indexOf('pointer')===0&&window.PointerEvent){" +
            "ev=new PointerEvent(tp,{bubbles:true,cancelable:true,composed:true,clientX:x,clientY:y,pointerId:1,pointerType:'mouse',isPrimary:true,button:0,buttons:1})" +
            "}else{ev=new MouseEvent(tp,{bubbles:true,cancelable:true,composed:true,clientX:x,clientY:y,button:0,buttons:1})}" +
            "node.dispatchEvent(ev)}catch(z){}}" +
            "var order=['pointerover','mouseover','pointerdown','mousedown','pointerup','mouseup','click'];" +
            "var nodes=[t,t.firstElementChild,e];" +
            "for(var k=0;k<nodes.length;k++){var n=nodes[k];if(!n)continue;" +
            "for(var i=0;i<order.length;i++)fire(n,order[i]);try{n.click()}catch(z){}}" +
            "try{var c=window.__cxy;if(c){var st=document.elementsFromPoint(c[0],c[1]),g=[];" +
            "for(var j=0;j<st.length;j++){var q=st[j];if(q===window.__row||q.contains(window.__row))break;" +
            "if(q.style){q.style.pointerEvents='none';g.push(q.tagName)}}window.__gone=g.join(',')}}catch(z){}" +
            "return '1'}catch(xa){window.__hit='行点异常 '+xa;return '9'}})()"

        val dump = "(function(){try{return 'ta='+document.querySelectorAll('textarea').length+" +
            "' ce='+document.querySelectorAll('[contenteditable=\"true\"]').length+" +
            "' btn='+document.querySelectorAll('[role=\"button\"],button').length+" +
            "' iframe='+document.querySelectorAll('iframe').length+" +
            "' html='+(document.body.innerHTML||'').replace(/\\s+/g,' ').slice(0,700)}catch(e){return 'dumpErr'}})()"
        for ((i, w) in ways.withIndex()) {
            try {
                val hit = runCatching { DouyinSign.unquote(DouyinSign.eval(web, find)) }.getOrDefault("0")
                if (hit != "1") {
                    DebugLog.log("IM", "开会话「$name」 第${i + 1}种($w)：没找到这一行")
                    continue
                }
                if (i == 0) {
                    val ri = runCatching {
                        DouyinSign.unquote(DouyinSign.eval(web, "(window.__rowInfo||'')"))
                    }.getOrDefault("")
                    DebugLog.log("IM", "行结构 ${ri.take(600)}")
                }
                if (w == "mouse" || w == "touch") {
                    val cxy = runCatching {
                        JSONArray(
                            DouyinSign.unquote(DouyinSign.eval(web, "(window.__cxy?JSON.stringify(window.__cxy):'')")),
                        )
                    }.getOrNull()
                    if (cxy == null || cxy.length() < 4) {
                        DebugLog.log("IM", "开会话「$name」 第${i + 1}种($w)：坐标没拿到")
                        continue
                    }
                    val cx = cxy.optDouble(0).toFloat()
                    val cy = cxy.optDouble(1).toFloat()
                    val iw = cxy.optDouble(2).toFloat()
                    val ih = cxy.optDouble(3).toFloat()
                    val ok = if (w == "mouse") DouyinSign.tapMouse(web, cx, cy, iw, ih)
                    else DouyinSign.tapCss(web, cx, cy, iw, ih)
                    DebugLog.log("IM", "开会话「$name」 第${i + 1}种($w) 投递=$ok 点=${cx.toInt()},${cy.toInt()}")
                } else if (w == "href") {
                    val href = runCatching {
                        DouyinSign.unquote(DouyinSign.eval(web, "(window.__href||'')"))
                    }.getOrDefault("")
                    DebugLog.log("IM", "开会话「$name」 行链接=${href.take(80)}")
                    if (href.isNotBlank() && href.startsWith("http") &&
                        (href.contains("/chat") || href.contains("conversation") || href.contains("im"))
                    ) {
                        DouyinSign.navigate(web, href, 20_000)
                        kotlinx.coroutines.delay(1_500)
                    } else {
                        continue
                    }
                } else if (w == "react") {
                    runCatching { DouyinSign.eval(web, spyJs) }
                    val ok = runCatching {
                        DouyinSign.unquote(DouyinSign.eval(web, reactJs))
                    }.getOrDefault("0")
                    val info = runCatching {
                        JSONArray(
                            DouyinSign.unquote(
                                DouyinSign.eval(
                                    web,
                                    "(function(){try{return JSON.stringify([String(window.__hit||'')," +
                                        "String(window.__lastOpen||''),String(window.__route||'')])}catch(e){return '[]'}})()",
                                ),
                            ),
                        )
                    }.getOrNull()
                    val hitInfo = info?.optString(0) ?: ""
                    val opened = info?.optString(1) ?: ""
                    val route = info?.optString(2) ?: ""
                    DebugLog.log(
                        "IM",
                        "开会话「$name」 React直调 ok=$ok ${hitInfo.take(80)} 新窗=${opened.take(70)} 路由=${route.take(70)}",
                    )
                    // 它要是想开新窗（window.open）就自己跳过去：我们的 WebView 没有
                    // WebChromeClient / 多窗口支持，这种请求平时是直接被丢掉的
                    val go = if (opened.startsWith("http")) opened
                    else if (route.startsWith("http")) route
                    else if (route.startsWith("/")) "https://www.douyin.com$route"
                    else ""
                    if (go.isNotBlank()) {
                        DebugLog.log("IM", "开会话「$name」 顺着跳转去 ${go.take(90)}")
                        DouyinSign.navigate(web, go, 20_000)
                        kotlinx.coroutines.delay(1_500)
                    }
                } else if (w == "row") {
                    val ok = runCatching {
                        DouyinSign.unquote(DouyinSign.eval(web, rowClickJs))
                    }.getOrDefault("0")
                    val gone = runCatching {
                        DouyinSign.unquote(DouyinSign.eval(web, "(window.__gone||'')"))
                    }.getOrDefault("")
                    DebugLog.log("IM", "开会话「$name」 行直点 ok=$ok 摘掉盖层=${gone.take(60)}")
                } else if (w == "hit" || w == "hit2") {
                    // hit2 换成点头像那个落点再试一次：有的会话行只有头像那一块绑了打开动作
                    if (w == "hit2") {
                        DouyinSign.eval(web, "(function(){var a=window.__cxy2;if(a){window.__cxy=a;return '1'}return '0'})()")
                    }
                    DouyinSign.unquote(DouyinSign.eval(web, hitJs))
                    val chain = runCatching {
                        DouyinSign.unquote(DouyinSign.eval(web, "(window.__hit||'')"))
                    }.getOrDefault("")
                    DebugLog.log("IM", "开会话「$name」 命中链 ${chain.take(160)}")
                } else {
                    tapByJs(web, "(function(){return '1'})()", keepCxy = true)
                }
                // ★ 25.39：读之前先确认右栏标题真的切到这一路了，否则读到的就是上一个人的记录
                var onTarget = false
                for (k in 0 until 8) {
                    if (sameChat(panelTitle(web), name)) {
                        onTarget = true
                        break
                    }
                    kotlinx.coroutines.delay(250)
                }
                if (!onTarget) {
                    DebugLog.log(
                        "IM",
                        "开会话「$name」 第${i + 1}种($w) 标题还是「${panelTitle(web)}」，换下一种",
                    )
                    continue
                }
                var got: List<DyMsgLine> = emptyList()
                for (k in 0 until 8) {
                    // ★ 25.49.4：首读的固定等待 400→250ms，标题已经确认切过来了，早读两轮只会更快
                    kotlinx.coroutines.delay(250)
                    got = chatMessages(web)
                    if (got.isNotEmpty()) break
                }
                if (got.isEmpty() && i == 0) {
                    val info0 = runCatching { DouyinSign.unquote(DouyinSign.eval(web, probe)) }.getOrDefault("")
                    DebugLog.log("IM", "开会话「$name」 第${i + 1}种($w) 没打开 探针 $info0")
                }
                DebugLog.log("IM", "开会话「$name」 第${i + 1}种($w) 读到=${got.size}")
                if (got.isNotEmpty()) {
                    DyChatCache.put(name, got)
                    return got
                }
                // 面板已经切在这一路上、但还没渲染出消息 —— 别再往下试别的点法（会点到别人主页）
                if (onTarget) {
                    DebugLog.log("IM", "开会话「$name」 面板已切过来，等消息渲染")
                    for (k in 0 until 10) {
                        kotlinx.coroutines.delay(600)
                        got = chatMessages(web)
                        if (got.isNotEmpty()) {
                            DebugLog.log("IM", "开会话「$name」 面板内读到 ${got.size} 个节点")
                            DyChatCache.put(name, got)
                            return got
                        }
                    }
                    // ★ 25.39：这一路真的没有可见消息时，不要伪造任何内容，返回空让界面如实说明
                    DebugLog.log("IM", "开会话「$name」 面板开了但没读到消息")
                    return emptyList()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                // ★ 25.38：页面被关掉/切走时协程会被取消，以前这里被 Throwable 吞掉，
                // 于是取消之后还继续换点法乱点（25.37 日志里连打 6 条「没找到这一行」）。
                throw e
            } catch (e: Throwable) {
                DebugLog.log("IM", "开会话「$name」 第${i + 1}种($w) 出错 ${e.javaClass.simpleName}:${e.message}")
            }
        }
        // ★ 25.33：点击全失效时，把页面里所有像「会话链接」的东西抓出来，逐个直连试一遍。
        // 抖音网页私信如果行本身就是 <a href="/chat/xxx">，那根本不需要点，导航过去更稳。
        try {
            val linksRaw = runCatching {
                DouyinSign.unquote(
                    DouyinSign.eval(
                        web,
                        "(function(){try{var out=[],as=document.querySelectorAll('a[href]');" +
                            "for(var i=0;i<as.length&&out.length<8;i++){var h=as[i].href||'';" +
                            "if(h.indexOf('douyin.com')>0&&/\\/chat|conversation|\\/im\\//.test(h))out.push(h)}" +
                            "var e=window.__row;if(e&&e.getAttributeNames){var ns=e.getAttributeNames();" +
                            "for(var j=0;j<ns.length;j++){out.push('attr:'+ns[j]+'='+String(e.getAttribute(ns[j])).slice(0,40))}}" +
                            "return out.join(' ~ ').slice(0,600)}catch(x){return 'linkErr'}})()",
                    ),
                )
            }.getOrDefault("")
            DebugLog.log("IM", "开会话「$name」 页面链接 $linksRaw")
            val cands = linksRaw.split(" ~ ").filter {
                it.startsWith("http") && (it.contains("/chat") || it.contains("conversation"))
            }.distinct().take(4)
            for (u in cands) {
                val now = runCatching {
                    DouyinSign.unquote(DouyinSign.eval(web, "(location.href||'')"))
                }.getOrDefault("")
                if (now.startsWith(u)) continue
                DebugLog.log("IM", "开会话「$name」 直连试 ${u.take(90)}")
                DouyinSign.navigate(web, u, 20_000)
                kotlinx.coroutines.delay(1_200)
                var got: List<DyMsgLine> = emptyList()
                for (k in 0 until 6) {
                    got = chatMessages(web)
                    if (got.isNotEmpty()) break
                    kotlinx.coroutines.delay(500)
                }
                DebugLog.log("IM", "开会话「$name」 直连读到=${got.size}")
                if (got.isNotEmpty()) return got
            }
        } catch (e: Throwable) {
            DebugLog.log("IM", "开会话「$name」 直连出错 ${e.javaClass.simpleName}:${e.message}")
        }
        val info = runCatching { DouyinSign.unquote(DouyinSign.eval(web, probe)) }.getOrDefault("")
        DebugLog.log("IM", "聊天页探针 $info")
        val dmp = runCatching { DouyinSign.unquote(DouyinSign.eval(web, dump)) }.getOrDefault("")
        DebugLog.log("IM", "聊天页现场 $dmp")
        return emptyList()
    }

    /** ★ 25.39：右栏现在开的是哪一路（标题就是会话名，群名后面带人数如「教学文档领取群(452)」） */
    private suspend fun panelTitle(web: WebView): String = runCatching {
        DouyinSign.unquote(
            DouyinSign.eval(
                web,
                "(function(){try{var a=document.querySelectorAll('[class*=\"RightPanelHeadertitle\"]');" +
                    "for(var i=0;i<a.length;i++){var r=a[i].getBoundingClientRect();" +
                    "var t=(a[i].innerText||'').trim();if(t&&r.width>4)return t.slice(0,40)}" +
                    "return ''}catch(e){return ''}})()",
            ),
        )
    }.getOrDefault("")

    /** 标题和会话名算不算同一路（群名常带 (452) 这种人数后缀） */
    private fun sameChat(title: String, name: String): Boolean {
        val a = title.trim().replace(" ", "")
        val b = name.trim().replace(" ", "")
        if (a.isBlank() || b.isBlank()) return false
        return a == b || a.startsWith(b) || b.startsWith(a)
    }

    /** ★ 25.36：聊天面板到底开没开 —— 只认「有输入框」，不看它在屏幕哪个位置。
     *  ★ 25.37：iframe 里也一起找（页面上有 3 个 iframe，输入框未必在主文档）。 */
    internal suspend fun hasInput(web: WebView): Boolean {
        val n = runCatching {
            DouyinSign.unquote(
                DouyinSign.eval(
                    web,
                    "(function(){try{var c=0,ifn=document.querySelectorAll('iframe');" +
                        "function cnt(d){try{var q=d.querySelectorAll('[contenteditable=\"true\"],textarea');" +
                        "for(var i=0;i<q.length;i++){var r=q[i].getBoundingClientRect();" +
                        "if(r.width>16&&r.height>2)c++}}catch(e){}}" +
                        "cnt(document);" +
                        "for(var f=0;f<ifn.length;f++){try{var d=ifn[f].contentDocument;" +
                        "if(d&&d.body)cnt(d)}catch(e){}}" +
                        "return String(c)}catch(e){return '0'}})()",
                ),
            )
        }.getOrDefault("0")
        return (n.trim().toIntOrNull() ?: 0) > 0
    }

    /**
     * 读当前会话已经渲染出来的消息。
     *
     * ★ 25.38：照 25.37 拍回来的真结构取，不再靠坐标。
     *
     * 取证日志（yy / up / 教学文档领取群 三次）里，聊天页的元素 class 是有语义的：
     *   DIV|MessageBoxTimetimeLayout    时间分隔，如 08/14
     *   SPAN|TextMessageTextpureText    文本气泡
     *   SPAN|SystemNormalSystemtext     系统提示
     *   DIV|MessageItemHititle          「打个招呼吧」（不是消息）
     *   DIV|conversationConversationItem 左侧会话列表行
     *   P（无 class，左边界与时间分隔对齐） 群里的系统消息
     * 而消息区的 getBoundingClientRect().top 全是负数（-841…-13），连输入框 top 都是 -22。
     * 25.36/25.37 都拿「在输入框上方」当条件，这条坐标根本不可信，于是整段消息被过滤光，
     * 一直读 0 条 —— 这就是四版都白页的根因。
     * 现在完全不看坐标，只认 class 语义 + 文档顺序。
     */
    suspend fun chatMessages(web: WebView): List<DyMsgLine> {
        val jsIm = "(function(){try{" +
            "var t0=document.querySelector('[class*=\"MessageBoxTime\"]');" +
            "if(!t0)return '__NOINPUT__';" +
            "var tl=Math.round(t0.getBoundingClientRect().left);" +
            "window.__imtl=tl;" +
            // ★ 25.41：以前在整页里找 img，结果把输入框旁边那排「快捷表情」
            // （早上好/比心/困/赞/捂脸）全当成了聊天里的表情包，凭空多出一堆图。
            // 现在先从时间分隔块往上找一个真能滚动的容器，只在它里面读，队列之外的一律不算。
            "var box=null,n=t0.parentElement;" +
            "for(var d=0;d<14&&n&&n!==document.body;d++){var cs=null;try{cs=getComputedStyle(n)}catch(z){}" +
            "if(cs&&/auto|scroll/.test(String(cs.overflowY||''))){box=n;break}n=n.parentElement}" +
            "var scoped=!!box;if(!box)box=document.body;" +
            "window.__imbox=scoped?1:0;" +
            "var all=box.querySelectorAll('div,span,p,img');" +
            "var out=[],dbg=[],cardTxts=[];" +
            "function inMsg(e){if(scoped)return true;for(var q=e;q&&q!==box;q=q.parentElement){" +
            "var qc='';try{qc=String(q.className||'')}catch(z){};if(/Message/.test(qc))return true}return false}" +
            "for(var i=0;i<all.length;i++){var e=all[i];" +
            // 图片消息：头像只有 50px，气泡里的照片/表情包更大，按尺寸分开
            "if(e.tagName==='IMG'){if(!inMsg(e))continue;var ir=e.getBoundingClientRect();" +
            "var iw=Math.round(ir.width),ih=Math.round(ir.height);" +
            "if(iw>=64&&ih>=64){var isrc=e.currentSrc||e.src||e.getAttribute('data-src')||'';" +
            // ★ 25.49.5：判「是不是自己发的」原来用「left - 时间戳left > 90」。时间戳是**居中**的，
            // 这个基准本身就飘，卡片又常是整行宽的容器，于是自己分享出去的视频被画到了别人那一侧
            // （用户截图：文字在右、视频卡在左，两边分裂）。改成拿元素横向中心跟屏幕一半比。
            "if(isrc){var imine=0;try{if((ir.left+ir.width/2)>window.innerWidth*0.5)imine=1}catch(z){}" +
            // URL 千万别截断，抖音图片链接后面挂的参数很长，截了就是坏图
            "out.push(['g',imine,isrc,'']);" +
            "if(dbg.length<30)dbg.push('g:'+iw+'x'+ih+':lk'+(1-imine)+':'+isrc.slice(-22))}}" +
            "continue}" +
            "if(e.children&&e.children.length){" +
            // ★ 25.41：卡片消息（分享视频 / 聊天记录）是带子元素的一整块，以前被整块跳过，
            // 于是对方发来的分享卡直接消失。这里只认形状明确的卡片，别的带子元素的照旧跳过。
            "if(!inMsg(e))continue;" +
            "var ct=(e.innerText||'').trim();" +
            "if(!ct||ct.length>200)continue;" +
            // ★ 25.48：我们自己分享出去的那条，卡片里就是一段抖音网址（会话列表预览也是它），
            // 以前只认「聊天记录/分享视频」这几个词，这种纯链接卡直接被跳过 ——
            // 于是聊天里只剩一条时间，看起来就是「点进去什么都没有」。
            "var linkish=/douyin\\.com\\/(video|note)\\/|v\\.douyin\\.com\\//.test(ct);" +
            "if(!linkish&&!/聊天记录|分享视频|分享的|共\\s*\\d+\\s*条消息/.test(ct))continue;" +
            "var cr=e.getBoundingClientRect();if(cr.height<30||cr.width<80)continue;" +
            // ★ 25.43：卡片开头的日期跟外面那条时间分隔是同一件事，剥掉，免得一行日期出现两回
            "var ctt=ct.replace(/^(?:\\d{1,2}[\\/\\-]\\d{1,2}(\\s+\\d{1,2}:\\d{2})?|\\d{1,2}:\\d{2}|刚刚|\\d+\\s*分钟前|\\d+\\s*小时前|昨天\\s*\\d{1,2}:\\d{2}|前天\\s*\\d{1,2}:\\d{2}|\\d+\\s*天前)\\s*\\n/,'').trim();" +
            "if(!ctt)ctt=ct;" +
            // ★ 25.43：外层卡片的文字包含内层，只用「互相包含」判断就是同一张卡，只留一份
            "var cnorm=ctt.replace(/\\s/g,'');var dup2=false;" +
            "for(var ci=0;ci<cardTxts.length;ci++){var co=cardTxts[ci];" +
            "if(co.indexOf(cnorm)>=0||cnorm.indexOf(co)>=0){dup2=true;break}}" +
            "if(dup2)continue;cardTxts.push(cnorm);" +
            // ★ 25.49.5：卡片这一侧的判定也修了。原来同样拿「卡片 left - 时间戳 left > 90」判断，
            // 而卡片外层往往是**整行宽**的容器（left 贴着屏幕左边），自己发的分享视频全被判成对方的，
            // 于是「我说的话在右、我分享的视频在左」两边分裂。现在两级判断：
            // ① 先找带 right/self/mine 的外层 class；② 再拿卡片里真正有内容的图（封面）横向中心比屏幕一半。
            "var cmine=0;" +
            "try{var q2=e;for(var d2=0;d2<6&&q2;d2++){var qc2='';try{qc2=String(q2.className||'')}catch(z){};" +
            "if(/[Rr]ight|[Ss]elf|[Mm]ine/.test(qc2)){cmine=1;break}q2=q2.parentElement}}catch(z){}" +
            // ★ 25.49.5：卡片外层常是整行宽的容器，位置判不出来。自己那一侧在网页里靠
            // margin-left:auto / align-self:flex-end / 父级 justify-content:flex-end 靠右，
            // 这一条比坐标稳得多。
            "if(!cmine){try{var q3=e;" +
            "for(var d3=0;d3<6&&q3&&q3!==box;d3++){var cs3=getComputedStyle(q3);" +
            "if(cs3.marginLeft==='auto'||cs3.alignSelf==='flex-end'||cs3.cssFloat==='right'){cmine=1;break}" +
            "var p3=q3.parentElement;" +
            "if(p3){var pcs=getComputedStyle(p3);" +
            "if(pcs.justifyContent==='flex-end'||pcs.alignItems==='flex-end'){cmine=1;break}}" +
            "q3=p3}}catch(z){}}" +
            "if(!cmine){try{var ctr=null;var ims2=e.querySelectorAll('img');" +
            "for(var ii2=0;ii2<ims2.length;ii2++){var rr=ims2[ii2].getBoundingClientRect();" +
            "if(rr.width>=80&&rr.height>=60){ctr=rr;break}}" +
            "var b2=ctr||cr;if((b2.left+b2.width/2)>window.innerWidth*0.5)cmine=1}catch(z){}}" +
            // 卡片里要是有链接就记下来，点一下能跳过去看
            "var clk='';try{var al=e.querySelector('a[href]');if(al)clk=al.href||''" +
            "}catch(z){}if(!clk){try{var da=e.querySelector('[data-id],[data-aweme-id]');" +
            "if(da){var di=da.getAttribute('data-aweme-id')||'';if(di)clk='https://www.douyin.com/video/'+di}}catch(z){}}" +
            // ★ 25.43：卡片封面（分享视频那张缩略图），有就拿来当封面
            // ★ 25.44：以前抓到的是对方头像（圆形那张），显示出来完全不对。
            //          只认不是头像、且尺寸够大的图。
            "var cimg='';try{var ims=e.querySelectorAll('img');" +
            "for(var ii=0;ii<ims.length;ii++){var s2=ims[ii].currentSrc||ims[ii].src||'';" +
            "if(!s2||s2.indexOf('aweme-avatar')>=0||s2.indexOf('Avatar')>=0)continue;" +
            "var r2=ims[ii].getBoundingClientRect();if(r2.width<100||r2.height<100)continue;" +
            "cimg=s2;break}}catch(z){}" +
            "out.push(['c',cmine,ctt.replace(/\\n{2,}/g,'\\n'),clk, cimg]);" +
            "if(dbg.length<30)dbg.push('c:'+ctt.slice(0,14)+'|'+(clk?'lk':'no')+'|'+(cimg?'img':'noimg'));continue}" +
            "if(!inMsg(e))continue;" +
            "var t=(e.innerText||'').trim();if(!t)continue;" +
            "var cl='';try{cl=String(e.className||'')}catch(z){}" +
            "var k='';" +
            "if(cl.indexOf('MessageBoxTime')>=0)k='t';" +
            "else if(cl.indexOf('TextMessage')>=0&&cl.indexOf('pureText')>=0)k='m';" +
            // ★ 25.48：整块文字就是一条抖音网址的（分享出去的链接消息），照文本消息收下，
            // 上层会把里面的视频 id 抽出来当成可点开的卡片
            "else if(/^https?:\\/\\/\\S{8,200}$/.test(t)&&t.indexOf('douyin.com')>0)k='m';" +
            "else if(cl.indexOf('SystemNormal')>=0)k='s';" +
            "else if(cl.indexOf('MessageItem')>=0)k='i';" +
            "else if(e.tagName==='P'&&!cl){var pr=e.getBoundingClientRect();" +
            "if(Math.abs(Math.round(pr.left)-tl)<44&&pr.width>150)k='p';else continue}" +
            "else continue;" +
            "if(k==='i')continue;" +
            "var mine=0;" +
            "if(k==='m'){var q=e;for(var d=0;d<7&&q;d++){var qc='';try{qc=String(q.className||'')}catch(z){}" +
            "if(/[Rr]ight|[Ss]elf|[Mm]ine/.test(qc)){mine=1;break}q=q.parentElement}" +
            "if(!mine){try{var mr=e.getBoundingClientRect();" +
            "if((mr.left+mr.width/2)>window.innerWidth*0.5)mine=1}catch(z){}}}" +
            "out.push([k,mine,t.slice(0,300),cl.slice(0,26)]);" +
            "if(dbg.length<30)dbg.push(k+':'+cl.slice(0,22)+':'+t.slice(0,26))}" +
            // ★ 25.42：网页的私信列表是「新的在最上面」，DOM 顺序和官方 APP 正好相反。
            // 以前照 DOM 原样摆，结果刚发的消息跑到顶部、老消息沉在下面（用户截图就是这个）。
            "out.reverse();" +
            "window.__imdbg=dbg.join(' ~ ');window.__imnum=out.length;" +
            "return JSON.stringify(out)}catch(e){return '[]'}})()"
        val raw0 = runCatching { DouyinSign.unquote(DouyinSign.eval(web, jsIm)) }.getOrDefault("[]")
        // 页面里没有消息区（没有时间分隔块）= 面板没打开，此时只有会话列表，绝不能当聊天读
        if (raw0 == "__NOINPUT__") return emptyList()
        // ★ 25.49.4：日志用的三个数以前分三次 eval 去取 —— 纯为打日志多花两趟跨进程调用。
        // 进会话慢有一截就是这么来的，合成一次。
        runCatching {
            val meta = DouyinSign.unquote(
                DouyinSign.eval(
                    web,
                    "(function(){try{return JSON.stringify([String(window.__imnum||0)," +
                        "String(window.__imdbg||''),String(window.__imbox||0)])}catch(e){return '[]'}})()",
                ),
            )
            val ma = JSONArray(meta)
            DebugLog.log(
                "IM",
                "聊天区命中=${ma.optString(0)} 条 限容器=${ma.optString(2)} ${ma.optString(1).take(600)}",
            )
        }
        val arr = runCatching { JSONArray(raw0) }.getOrNull() ?: return emptyList()
        val out = ArrayList<DyMsgLine>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONArray(i) ?: continue
            val k = o.optString(0)
            val mine = o.optInt(1) == 1
            val t = o.optString(2).trim()
            if (t.isBlank()) continue
            when (k) {
                "t" -> out.add(DyMsgLine(text = t, mine = false, time = t, avatar = ""))
                "m" -> out.add(DyMsgLine(text = t, mine = mine, time = "", avatar = ""))
                "g" -> out.add(
                    DyMsgLine(text = "", mine = mine, time = "", avatar = "", image = t),
                )
                "s", "p" -> out.add(
                    DyMsgLine(text = t, mine = false, time = "", avatar = "", sys = true),
                )
                // ★ 25.41：分享视频 / 聊天记录那种卡片，按普通消息画，别丢
                "c" -> out.add(
                    DyMsgLine(
                        text = t,
                        mine = mine,
                        time = "",
                        avatar = "",
                        link = o.optString(3).trim(),
                        image = o.optString(4).trim(),
                    ),
                )
            }
        }
        // ★ 25.45：抖音把「分享视频」这类消息在网页里拆成了两个节点 —— 上面一张封面图，
        // 下面一段标题。官方 APP 里那是**一条**视频卡。这里把紧挨着的「图 + 标题」合回一条，
        // 不然发出去之后自己这边看着像发了两条。
        val merged = ArrayList<DyMsgLine>(out.size)
        var mi = 0
        while (mi < out.size) {
            val cur = out[mi]
            val nxt = out.getOrNull(mi + 1)
            if (cur.image.isNotBlank() && cur.text.isBlank() && cur.time.isBlank() && cur.link.isBlank() &&
                !cur.sys && nxt != null &&
                nxt.image.isBlank() && nxt.time.isBlank() && nxt.link.isBlank() && !nxt.sys &&
                nxt.mine == cur.mine && nxt.text.length in 4..90 &&
                !nxt.text.contains("的聊天记录")
            ) {
                merged.add(cur.copy(text = nxt.text))
                mi += 2
            } else {
                merged.add(cur)
                mi++
            }
        }
        if (merged.size != out.size) {
            DebugLog.log("IM", "消息合并 图+标题 ${out.size}→${merged.size} 条")
        }
        // ★ 25.47：我们自己分享出去的那条，网页里就是一段纯文本链接
        // （会话列表的预览都能直接看到 https://www.douyin.com/video/7699…）。
        // ★ 25.49.1：实测这卡的 link 常被填成页面自己的锚点（…/chat?isPopup=1#），
        // 里面有 lk 但没有视频 id，于是「按 link 补封面」永远补不上。
        // 现在不管 link 原来是什么，只要文字里能抠出 video/note 的 id，就用它覆盖。
        var cardLinkFixed = 0
        val withLink = merged.map { m ->
            val vid = if (m.sys) null
            else Regex("douyin\\.com/(?:video|note)/(\\d{15,25})")
                .find(m.text)?.groupValues?.getOrNull(1)
                ?: Regex("douyin\\.com/(?:video|note)/(\\d{15,25})")
                    .find(m.link)?.groupValues?.getOrNull(1)
            if (vid != null && m.link != "https://www.douyin.com/video/$vid") {
                cardLinkFixed++
                m.copy(link = "https://www.douyin.com/video/$vid")
            } else m
        }
        if (cardLinkFixed > 0) DebugLog.log("IM", "卡片 链接归正 $cardLinkFixed 条")
        // ★ 25.46：时间分隔也会重复。网页里一条消息被拆成「图 + 标题」两个节点，
        // 每个节点前后都挂着一条时间行，合回一条之后中间就空出「19分钟前 / 9分钟前」这种连续时间。
        // 连着的时间只留最后一个；末尾没有消息跟着的时间直接丢掉。
        val tidy = ArrayList<DyMsgLine>(withLink.size)
        for (i in withLink.indices) {
            val cur = withLink[i]
            val isTime = cur.time.isNotBlank()
            if (isTime) {
                val next = withLink.getOrNull(i + 1)
                if (next == null || next.time.isNotBlank()) continue
            }
            tidy.add(cur)
        }
        if (tidy.size != merged.size) {
            DebugLog.log("IM", "时间去重 ${merged.size}→${tidy.size} 条")
        }
        if (tidy.isNotEmpty()) DebugLog.log("IM", "聊天页读到 ${tidy.size} 条")
        // ★ 25.49.5：自己在 App 内分享出去的链接，一定是「我发的」。
        // 网页里这类卡片常是整行宽的容器，左右判不出来，会被画到对方那一侧
        //（用户截图：我说的话在右、我分享的视频在左，两边分裂）。这里按本地发件记录纠正回来。
        val pt = runCatching { panelTitle(web) }.getOrDefault("")
        val myLinks = DyChatCache.get(pt)
            .filter { it.mine && it.link.isNotBlank() }
            .map { it.link }
            .toHashSet()
        val tidy2 = if (myLinks.isEmpty()) tidy else tidy.map { m ->
            if (!m.mine && m.link.isNotBlank() && myLinks.contains(m.link)) m.copy(mine = true) else m
        }
        val fixedSide = tidy2.count { it.mine } - tidy.count { it.mine }
        if (fixedSide > 0) DebugLog.log("IM", "卡片 归到自己这一侧 $fixedSide 条")
        // ★ 25.49.11：分享「聊天记录」的卡片在网页里是整行宽的容器，按坐标永远算在右边 ——
        // 用户截图里对方发来的「小熊糖果周 的聊天记录」被画到了自己那一侧。
        // 这张卡的归属看卡主：卡主是当前会话对方 → 对方的；卡主是我 → 我的。
        val meNow = runCatching { myName() }.getOrDefault("").trim()
        val tidy3 = tidy2.map { m ->
            if (!m.text.contains("的聊天记录")) m
            else {
                val owner = Regex("^\\s*(.{1,24}?)\\s*的聊天记录")
                    .find(m.text)?.groupValues?.get(1)?.trim().orEmpty()
                when {
                    owner.isBlank() -> m
                    pt.isNotBlank() && sameChat(owner, pt) -> m.copy(mine = false)
                    meNow.isNotBlank() && sameChat(owner, meNow) -> m.copy(mine = true)
                    else -> m
                }
            }
        }
        val sideFix = tidy3.count { it.mine } - tidy2.count { it.mine }
        if (sideFix != 0) DebugLog.log("IM", "记录卡 归位 $sideFix 条")
        DyChatCache.put(pt, tidy3)
        return tidy3
    }

    /**
     * 在当前会话里发一条文字。
     *
     * 把字塞进页面自己的输入框（textarea 要用原型上的 value setter，否则 React 收不到），
     * 再按「发送」按钮的坐标点一下。返回 false 说明输入框或按钮没找到 —— 不会瞎点。
     */
    suspend fun chatSend(web: WebView, text: String): Boolean {
        if (text.isBlank()) return false
        val q = JSONObject.quote(text)
        // ★ 25.36：输入框是 contenteditable（日志 ce=1 ta=0），光改 innerText React 不认。
        // 先给它焦点、把光标放进去，再用 execCommand('insertText') 走浏览器自己的输入管线，
        // 这样 React 的 onInput 才会真的收到；不行再退回改文本 + 派发 InputEvent。
        val fill = "(function(){try{var el=document.querySelector('div[contenteditable=\"true\"]')" +
            "||document.querySelector('[contenteditable=\"true\"]')||document.querySelector('textarea');" +
            "if(!el)return '0';try{el.focus()}catch(e){}" +
            "var tx=$q;" +
            "if(el.tagName==='TEXTAREA'){var d=Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype,'value');" +
            "if(d&&d.set){d.set.call(el,tx)}else{el.value=tx}" +
            "try{el.dispatchEvent(new Event('input',{bubbles:true}))}catch(e){}return '2'}" +
            "try{var sel=window.getSelection(),rg=document.createRange();rg.selectNodeContents(el);rg.collapse(false);" +
            "sel.removeAllRanges();sel.addRange(rg)}catch(e){}" +
            "var ok=false;try{ok=document.execCommand('insertText',false,tx)}catch(e){}" +
            "if(!ok||(el.innerText||'').trim().length===0){el.textContent=tx;" +
            "try{el.dispatchEvent(new InputEvent('input',{bubbles:true,data:tx,inputType:'insertText'}))}catch(e){}}" +
            "return '2:'+((el.innerText||'').trim().slice(0,20))}catch(e){return '0'}})()"
        val fr = runCatching { DouyinSign.unquote(DouyinSign.eval(web, fill)) }.getOrDefault("0")
        DebugLog.log("IM", "发送 填字=$fr")
        if (fr == "0") return false
        // 发送键：先找写着「发送」的那个，找不到就找输入框右侧/下方的按钮
        // ★ 25.40：以前加了「无子元素」限制，可网页里「发送」两个字常包在 span 里，
        // 外面的按钮有 children 被跳过、里面的 span 又太小被跳过，于是日志永远是「发送键=1」（没找到）。
        val btn = "(function(){try{var all=document.querySelectorAll('button,div,span,a'),best=null,bestS=1e9;" +
            "for(var i=0;i<all.length;i++){var e=all[i];" +
            "if((e.innerText||'').trim()!=='发送')continue;" +
            "var r=e.getBoundingClientRect();if(r.width<10||r.height<10)continue;" +
            "if(r.width>320||r.height>90)continue;" +
            "var s=r.width*r.height;if(s<bestS){bestS=s;best=e}}" +
            "if(!best)return '1';var br=best.getBoundingClientRect();" +
            "window.__sendEl=best;window.__cxy=[br.left+br.width/2,br.top+br.height/2,window.innerWidth,window.innerHeight];" +
            "return '2:'+Math.round(br.width)+'x'+Math.round(br.height)}catch(e){return '0'}})()"
        val r = runCatching { DouyinSign.unquote(DouyinSign.eval(web, btn)) }.getOrDefault("0")
        DebugLog.log("IM", "发送 发送键=$r")
        if (r.startsWith("2")) {
            // React 直调（会话行就是靠这招点开的），再补真实触摸
            runCatching {
                DouyinSign.eval(
                    web,
                    "(function(){try{var n=window.__sendEl;for(var d=0;d<4&&n;d++){var ks=Object.keys(n);" +
                        "for(var i=0;i<ks.length;i++){if(ks[i].indexOf('__reactProps$')!==0)continue;var p=n[ks[i]];" +
                        "if(p&&typeof p.onClick==='function'){p.onClick({type:'click',target:n,currentTarget:n," +
                        "preventDefault:function(){},stopPropagation:function(){},persist:function(){},nativeEvent:{}});" +
                        "return '1'}}n=n.parentElement}return '0'}catch(e){return '0'}})()",
                )
            }
            runCatching {
                DouyinSign.eval(
                    web,
                    "(function(){try{var n=window.__sendEl;if(!n)return '0';var r=n.getBoundingClientRect()," +
                        "x=r.left+r.width/2,y=r.top+r.height/2;" +
                        "['pointerdown','mousedown','pointerup','mouseup','click'].forEach(function(t){" +
                        "try{n.dispatchEvent(new MouseEvent(t,{bubbles:true,cancelable:true,clientX:x,clientY:y,button:0}))}catch(e){}});" +
                        "try{n.click()}catch(e){}return '1'}catch(e){return '0'}})()",
                )
            }
        }
        // 输入框还剩字才补回车兜底（网页私信回车即发）。
        // ★ 25.40：以前按钮点完不管结果都再按一次回车，一旦按钮其实生效了就会发两条。
        val stillThere: suspend () -> String = {
            val s = runCatching {
                DouyinSign.unquote(
                    DouyinSign.eval(
                        web,
                        "(function(){var e=document.querySelector('[contenteditable=\"true\"]')||document.querySelector('textarea');" +
                            "return e?((e.innerText||e.value||'').trim().slice(0,20)):''})()",
                    ),
                )
            }.getOrDefault("")
            s.replace(Regex("[\\u200B\\u200C\\u200D\\uFEFF\\u00A0\\s]"), "")
        }
        // ★ 25.49.4：固定等 600ms 改成每 150ms 探一次，发出去了立刻往下走（分享提速的一半在这）
        var leftClean = ""
        for (k in 0 until 5) {
            kotlinx.coroutines.delay(150)
            leftClean = stillThere()
            if (leftClean.isEmpty()) break
        }
        if (leftClean.isNotEmpty()) {
            val enter = "(function(){try{var el=document.querySelector('[contenteditable=\"true\"]')" +
                "||document.querySelector('textarea');if(!el)return '0';" +
                "['keydown','keypress','keyup'].forEach(function(t){try{el.dispatchEvent(new KeyboardEvent(t," +
                "{key:'Enter',code:'Enter',keyCode:13,which:13,bubbles:true,cancelable:true}))}catch(e){}});" +
                "return '1'}catch(e){return '0'}})()"
            runCatching { DouyinSign.eval(web, enter) }
            kotlinx.coroutines.delay(900)
            leftClean = stillThere()
        }
        DebugLog.log("IM", "发送后输入框剩余=「$leftClean」")
        // 输入框空了才算真发出去。
        // ★ 25.40：网页编辑器清空后总会留一个零宽字符（U+200B），以前拿它当「还有内容」，
        // 明明发出去了却报「没发出去」。上面已经先把零宽/不换行空格剔掉了。
        return leftClean.isEmpty()
    }

    /**
     * ★ 25.43：把网页私信的表情面板打开，并把面板里的贴纸抓出来。
     *
     * 官方那套贴纸（续火花 / 比心 / 毁灭博士 / 雷神 / 艾蒂夫 / 在干嘛 / 笑死 / 麻了 / 躺平 / 摇骰子…）
     * 只在网页的表情面板里才存在，没有公开的图片清单。所以这里做两步：
     *   ① 先记下当前页面所有图片，再点输入框旁边那个表情按钮；
     *   ② 等面板渲染完，把「新出现的图片」当成面板贴纸 —— 这样不用猜 class 名。
     * 顺手把输入框周围带 emoji/icon 字样的 class 打进日志，下一版好精确定位。
     */
    suspend fun emojiPanel(web: WebView): List<Pair<String, String>> {
        val before = runCatching {
            DouyinSign.unquote(
                DouyinSign.eval(
                    web,
                    "(function(){var a=document.images,o=[];for(var i=0;i<a.length;i++){o.push(a[i].currentSrc||a[i].src||'')}return o.join('|')})()",
                ),
            )
        }.getOrDefault("")

        // ① 点表情按钮：输入框往上找几层，取 class 里带 emoji / emotion / icon 的可点元素
        val click = "(function(){try{var ce=document.querySelector('div[contenteditable=\"true\"]');" +
            "if(!ce)return 'noce';var root=ce;" +
            "for(var d=0;d<7&&root&&root.parentElement;d++)root=root.parentElement;" +
            "var all=root.querySelectorAll('*'),best=null,bs=1e9,names=[];" +
            "for(var i=0;i<all.length;i++){var e=all[i];var c='';try{c=String(e.className||'')}catch(z){};" +
            "if(!/emoji|Emoji|emotion|Emotion|moji|sticker|Sticker|expression|Expression/i.test(c))continue;" +
            "var r=e.getBoundingClientRect();if(r.width<14||r.height<14||r.width>90||r.height>90)continue;" +
            "if(names.length<24)names.push(c.slice(0,28));" +
            "var s=r.width*r.height;if(s<bs){bs=s;best=e}}" +
            "window.__emojiNames=names.join(' ~ ');" +
            // 找不到就按尺寸把输入框附近那一排按钮的 class 全打出来，下一版好照着接
            "if(!best){var p2=ce,o2=[];for(var d2=0;d2<4&&p2;d2++){var es2=p2.querySelectorAll('*');" +
            "for(var j2=0;j2<es2.length;j2++){var q2=es2[j2],c2='';try{c2=String(q2.className||'')}catch(z){}" +
            "var r2=q2.getBoundingClientRect();if(r2.width<18||r2.width>56||r2.height<18||r2.height>56)continue;" +
            "if(o2.length<26)o2.push(c2.slice(0,20))}if(o2.length)break;p2=p2.parentElement}" +
            "window.__emojiNames='NC:'+o2.join(',');return 'nocand'}" +
            "window.__emojiBtn=best;" +
            "var br=best.getBoundingClientRect(),cx=br.left+br.width/2,cy=br.top+br.height/2;" +
            "for(var d=0;d<4&&best;d++){var ks=Object.keys(best);" +
            "for(var i=0;i<ks.length;i++){if(ks[i].indexOf('__reactProps$')!==0)continue;var p=best[ks[i]];" +
            "if(p&&typeof p.onClick==='function'){try{p.onClick({type:'click',target:best,currentTarget:best," +
            "preventDefault:function(){},stopPropagation:function(){},persist:function(){},nativeEvent:{}})}catch(e){}" +
            "break}}best=best.parentElement}" +
            "var el=window.__emojiBtn;" +
            "['pointerdown','mousedown','pointerup','mouseup','click'].forEach(function(t){try{" +
            "el.dispatchEvent(new MouseEvent(t,{bubbles:true,cancelable:true,clientX:cx,clientY:cy,button:0}))}catch(e){}});" +
            "try{el.click()}catch(e){}return 'ok'}catch(e){return 'err:'+e.message}})()"
        val cl = runCatching { DouyinSign.unquote(DouyinSign.eval(web, click)) }.getOrDefault("")
        val names = runCatching {
            DouyinSign.unquote(DouyinSign.eval(web, "(window.__emojiNames||'')"))
        }.getOrDefault("")
        DebugLog.log("IM", "表情 点面板=$cl 候选=${names.take(300)}")
        if (cl != "ok") return emptyList()
        kotlinx.coroutines.delay(1_400)

        // ② 点开之后新冒出来的图片 = 面板里的贴纸
        val q = JSONObject.quote(before)
        val js = "(function(){try{var b=$q.split('|'),seen={};" +
            "for(var i=0;i<b.length;i++){if(b[i])seen[b[i]]=1}" +
            "var a=document.images,out=[];" +
            "for(var i=0;i<a.length;i++){var s=a[i].currentSrc||a[i].src||'';if(!s||seen[s])continue;" +
            "var r=a[i].getBoundingClientRect();if(r.width<16||r.height<16)continue;" +
            "if(out.length>=120)break;seen[s]=1;" +
            "out.push([s,Math.round(r.width)+'x'+Math.round(r.height)])}" +
            "window.__emojiNew=out.length;return JSON.stringify(out)}catch(e){return '[]'}})()"
        val raw = runCatching { DouyinSign.unquote(DouyinSign.eval(web, js)) }.getOrDefault("[]")
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val res = ArrayList<Pair<String, String>>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONArray(i) ?: continue
            val src = o.optString(0)
            if (src.startsWith("http")) res.add(src to o.optString(1))
        }
        DebugLog.log("IM", "表情 面板抓到 ${res.size} 张 ${res.take(3).map { it.second }}")
        return res
    }

    /** ★ 25.43：点面板里第 index 张贴纸（按 src 精确定位，点完网页自己会把它发出去） */
    suspend fun sendSticker(web: WebView, src: String): Boolean {
        val q = JSONObject.quote(src)
        val js = "(function(){try{var a=document.images,t=null;" +
            "for(var i=0;i<a.length;i++){var s=a[i].currentSrc||a[i].src||'';if(s===$q){t=a[i];break}}" +
            "if(!t)return 'noimg';var r=t.getBoundingClientRect(),cx=r.left+r.width/2,cy=r.top+r.height/2;" +
            "var n=t;for(var d=0;d<5&&n;d++){var ks=Object.keys(n);" +
            "for(var i=0;i<ks.length;i++){if(ks[i].indexOf('__reactProps$')!==0)continue;var p=n[ks[i]];" +
            "if(p&&typeof p.onClick==='function'){try{p.onClick({type:'click',target:n,currentTarget:n," +
            "preventDefault:function(){},stopPropagation:function(){},persist:function(){},nativeEvent:{}})}catch(e){}" +
            "return 'react'}}n=n.parentElement}" +
            "['pointerdown','mousedown','pointerup','mouseup','click'].forEach(function(k){try{" +
            "t.dispatchEvent(new MouseEvent(k,{bubbles:true,cancelable:true,clientX:cx,clientY:cy,button:0}))}catch(e){}});" +
            "try{t.click()}catch(e){}return 'mouse'}catch(e){return 'err'}})()"
        val r = runCatching { DouyinSign.unquote(DouyinSign.eval(web, js)) }.getOrDefault("")
        DebugLog.log("IM", "表情 发贴纸=$r")
        return r == "react" || r == "mouse"
    }

    /**
     * ★ 25.44：点开一条「XX 的聊天记录 / 分享视频」卡片。
     *
     * 网页里这种卡片的跳转挂在 React 的 onClick 上，没有 href 可取（日志一直是 `c:…|no|img`），
     * 所以改成真去点它：按卡片文字找到那个尺寸最贴近的块，往上找带 onClick 的节点直接调，
     * 点完再等一会儿，从弹出来的详情里把视频 id 捞回来 —— 有了 id 就能在本机把它打开。
     */
    suspend fun openChatCard(web: WebView, frag: String): String {
        val key = frag.replace(Regex("\\s"), "").take(24)
        val q = JSONObject.quote(key)
        val click = "(function(){try{var key=$q;" +
            "var all=document.querySelectorAll('div,section,article,a'),t=null,ts=1e18;" +
            "for(var i=0;i<all.length;i++){var e=all[i];var tx=(e.innerText||'').replace(/\\s/g,'');" +
            "if(tx.indexOf(key)<0)continue;" +
            "var r=e.getBoundingClientRect();if(r.width<120||r.height<40)continue;" +
            "var s=r.width*r.height;if(s<ts){ts=s;t=e}}" +
            "if(!t)return 'nocard';window.__cardEl=t;" +
            // ★ 25.45：先别急着点。卡片挂在 React 上的 props 里常常就带着这条视频的 id，
            // 挖得到就直接用，比在网页上瞎点靠谱得多。
            "var found='';var nn=t;" +
            "for(var dd=0;dd<6&&nn&&!found;dd++){var kk=Object.keys(nn);" +
            "for(var ii=0;ii<kk.length;ii++){if(kk[ii].indexOf('__reactProps$')!==0)continue;" +
            "var ss='';try{ss=JSON.stringify(nn[kk[ii]],function(k,v){return typeof v==='function'?'':v})||''}catch(zz){ss=''}" +
            "if(ss.length>30000)ss=ss.slice(0,30000);" +
            // ★ 25.46：不能再抓「第一个15~25位数字」了——那个是消息 id（7637878433666893361 就是它，
            // 拿去开深链抖音直接报「抱歉出错了」）。只认字段名，别再猜。
            "var mm=/(?:aweme_id|awemeId|item_id|itemId|item_ids|itemIds|group_id|mv_id)\"?\\s*:\\s*\"?(\\d{15,25})/.exec(ss);" +
            "if(mm){found=mm[1];break}" +
            "if(dd===0){window.__cardDump=ss.slice(0,400)}}" +
            "nn=nn.parentElement}" +
            // ★ 25.47：DOM 属性上找不到就走 React fiber —— 网页私信的消息对象挂在 fiber 的
            // memoizedProps 上（payload 里有 aweme_id / share_url），比 DOM 属性全得多。
            "if(!found){var fk='';var oks=Object.keys(t);" +
            "for(var fi=0;fi<oks.length;fi++){if(oks[fi].indexOf('__reactFiber$')===0){fk=oks[fi];break}}" +
            "if(fk){var f=t[fk],dep=0;while(f&&dep<25&&!found){var mp=f.memoizedProps;" +
            "if(mp){var s2='';try{s2=JSON.stringify(mp,function(k,v){return typeof v==='function'?'':v})||''}catch(e2){s2=''}" +
            "var m2=/(?:aweme_id|awemeId|item_id|itemId|item_ids|groupId|group_id)\"?\\s*:\\s*\"?(\\d{15,25})/.exec(s2);" +
            "if(m2){found=m2[1];break}" +
            "var m3=/(?:\\/video\\/|modal_id=)(\\d{15,25})/.exec(s2);if(m3){found=m3[1];break}" +
            "if(dep===0&&s2&&!window.__cardDump)window.__cardDump=s2.slice(0,600)}" +
            "f=f.return;dep++}}}" +
            "if(found)return 'id:'+found;" +
            "var r=t.getBoundingClientRect(),cx=r.left+r.width/2,cy=r.top+r.height/2;" +
            "var n=t;" +
            "for(var d=0;d<5&&n;d++){var ks=Object.keys(n);" +
            "for(var i=0;i<ks.length;i++){if(ks[i].indexOf('__reactProps$')!==0)continue;var p=n[ks[i]];" +
            "if(p&&typeof p.onClick==='function'){try{p.onClick({type:'click',target:n,currentTarget:n," +
            "preventDefault:function(){},stopPropagation:function(){},persist:function(){},nativeEvent:{}})}catch(e){}" +
            "return 'react|'+(window.__cardDump||'')}}n=n.parentElement}" +
            "['pointerdown','mousedown','pointerup','mouseup','click'].forEach(function(k){try{" +
            "t.dispatchEvent(new MouseEvent(k,{bubbles:true,cancelable:true,clientX:cx,clientY:cy,button:0}))}catch(e){}});" +
            "try{t.click()}catch(e){}return 'mouse'}catch(e){return 'err:'+e.message}})()"
        val cl = runCatching { DouyinSign.unquote(DouyinSign.eval(web, click)) }.getOrDefault("")
        DebugLog.log("IM", "卡片 点开=${cl.take(40)} 片=${key.take(12)}")
        // props 里直接挖到了 id，不用点
        if (cl.startsWith("id:")) {
            DebugLog.log("IM", "卡片 从React里挖到 id=${cl.removePrefix("id:")}")
            return cl.removePrefix("id:")
        }
        if (cl != "react" && cl != "mouse" && !cl.startsWith("react|")) return ""
        if (cl.startsWith("react|")) {
            DebugLog.log("IM", "卡片 props=${cl.removePrefix("react|").take(240)}")
        }
        kotlinx.coroutines.delay(1_800)

        // 详情页里找视频 id：优先 a[href]，其次 data-aweme-id
        val js = "(function(){try{var o=[],a=document.querySelectorAll('a[href]');" +
            "for(var i=0;i<a.length;i++){var m=/\\/video\\/(\\d{15,25})/.exec(a[i].href||'');" +
            "if(m&&o.indexOf(m[1])<0)o.push(m[1])}" +
            "var d=document.querySelectorAll('[data-aweme-id]');" +
            "for(var i=0;i<d.length;i++){var v=d[i].getAttribute('data-aweme-id')||'';" +
            "if(v&&o.indexOf(v)<0)o.push(v)}" +
            "var body=(document.body.innerText||'').replace(/\\s+/g,' ').slice(0,120);" +
            "return JSON.stringify({ids:o.slice(0,6),href:location.href,txt:body})}catch(e){return '{\"ids\":[]}'}})()"
        val raw = runCatching { DouyinSign.unquote(DouyinSign.eval(web, js)) }.getOrDefault("")
        val o = runCatching { JSONObject(raw) }.getOrNull()
        val ids = o?.optJSONArray("ids") ?: JSONArray()
        DebugLog.log(
            "IM",
            "卡片 详情 ids=${ids.length()} href=${o?.optString("href")?.take(70)} 正文=${o?.optString("txt")?.take(80)}",
        )
        val cardId = if (ids.length() > 0) ids.optString(0) else ""
        // ★ 25.49.11：点完卡片把签名页带回私信页。
        // 以前点开一次分享卡，隐藏页就停在 /video/xxx 上了：下一次点 ⟳ 或者再进会话，
        // ensureChatPage 发现不在 /chat，就把整页重新载一遍（2~3 秒）——
        // 用户说的「每次都跑到抖音视频页面」「每次进消息页面都要重新加载」都是这条。
        backToChat(web)
        return cardId
    }

    /**
     * ★ 25.49.11：把签名页带回私信页（只回退一步，能回就不整页重载）。
     * 分享卡点开、表情面板戳开之后页面都会漂到别处，回来这一步是必须的 —— 否则
     * 下一步所有操作都得先花 2~3 秒重载一次私信页。
     */
    suspend fun backToChat(web: WebView) {
        val cur = runCatching {
            DouyinSign.unquote(DouyinSign.eval(web, "(String(location.href||''))"))
        }.getOrDefault("")
        if (cur.contains("douyin.com/chat")) return
        runCatching {
            DouyinSign.eval(web, "(function(){try{history.back();return '1'}catch(e){return '0'}})()")
        }
        kotlinx.coroutines.delay(900)
        val now = runCatching {
            DouyinSign.unquote(DouyinSign.eval(web, "(String(location.href||''))"))
        }.getOrDefault("")
        if (now.contains("douyin.com/chat")) {
            DebugLog.log("IM", "签名页退回私信页（history.back）")
            return
        }
        DouyinSign.navigate(web, "https://www.douyin.com/chat?isPopup=1", 20_000)
        kotlinx.coroutines.delay(1_000)
        DebugLog.log("IM", "签名页重新导航回私信页")
    }

    /** 互动消息（谁赞了 / 收藏了 / 访问了主页） */
    data class DyNotice(
        val name: String,
        val action: String,
        val time: String,
        val avatar: String,
        val thumb: String,
    )

    /**
     * ★ 25.26：互动消息。网页端的互动通知页地址不稳，这里按候选地址逐个试，
     * 拿到页面就按「头像 + 至少两行字 + 右侧小图」的形状读行；读不到就返回空。
     */
    suspend fun interactions(web: WebView): List<DyNotice> {
        val urls = listOf(
            "https://www.douyin.com/notice",
            "https://www.douyin.com/notice?tab=interaction",
        )
        for (u in urls) {
            val nav = runCatching { DouyinSign.navigate(web, u, 20_000) }.getOrDefault(false)
            kotlinx.coroutines.delay(1_800)
            val here = runCatching {
                DouyinSign.unquote(DouyinSign.eval(web, "(String(location.href||''))"))
            }.getOrDefault("")
            DebugLog.log("IM", "互动消息 打开=$u nav=$nav 落地=${here.take(60)}")
            val js = "(function(){try{var all=document.querySelectorAll('div,li,a'),cand=[];" +
                "for(var i=0;i<all.length;i++){var e=all[i];if(!e.querySelector)continue;" +
                "var imgs=e.querySelectorAll('img');if(imgs.length<1)continue;" +
                "var r=e.getBoundingClientRect();if(r.height<40||r.height>200||r.width<200)continue;" +
                "var t=(e.innerText||'').trim();if(!t)continue;" +
                "var ls=t.split('\\n').map(function(s){return s.trim()}).filter(function(s){return s});" +
                "if(ls.length<2||ls.length>4)continue;" +
                "cand.push([e,ls,imgs])}" +
                "var res=[];for(var i=0;i<cand.length;i++){var inside=false;" +
                "for(var j=0;j<cand.length;j++){if(i!=j&&cand[i][0]!==cand[j][0]&&cand[i][0].contains(cand[j][0])){inside=true;break}}" +
                "if(!inside)res.push(cand[i])}" +
                "var out=[],seen={};for(var i=0;i<res.length;i++){var ls=res[i][1],im=res[i][2];" +
                "var name=ls[0],time='',act=[];" +
                "for(var k=1;k<ls.length;k++){if(/^(\\d{1,2}[-\\/月]\\d{1,2}日?|\\d{1,2}:\\d{2}|刚刚|昨天.*|前天.*|星期.|周.|\\d+分钟前|\\d+小时前)$/.test(ls[k])){time=ls[k]}else{act.push(ls[k])}}" +
                "var key=name+'|'+act.join(' ');if(seen[key])continue;seen[key]=1;" +
                "out.push({n:name,a:act.join(' ').slice(0,60),t:time,av:(im[0].src||im[0].getAttribute('data-src')||'')," +
                "th:im.length>1?(im[im.length-1].src||im[im.length-1].getAttribute('data-src')||''):''})}" +
                "return JSON.stringify(out)}catch(e){return '[]'}})()"
            val raw = runCatching { DouyinSign.unquote(DouyinSign.eval(web, js)) }.getOrDefault("[]")
            val arr = runCatching { JSONArray(raw) }.getOrNull() ?: continue
            val out = ArrayList<DyNotice>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val n = o.optString("n").trim()
                if (n.isBlank()) continue
                var av = o.optString("av").trim()
                var th = o.optString("th").trim()
                if (av.startsWith("//")) av = "https:" + av
                if (th.startsWith("//")) th = "https:" + th
                out.add(DyNotice(n, o.optString("a").trim(), o.optString("t").trim(), av, th))
            }
            DebugLog.log("IM", "互动消息 $u → ${out.size} 条")
            if (out.isNotEmpty()) return out
        }
        return emptyList()
    }

    /** 在任意层级的 JSON 里把「像会话」的对象挑出来，字段名尽量猜全 */
    private fun parseChats(root: JSONObject): List<DyChat> {
        val out = ArrayList<DyChat>()
        fun walk(node: Any?) {
            when (node) {
                is JSONArray -> for (i in 0 until node.length()) walk(node.opt(i))
                is JSONObject -> {
                    val name = listOf(
                        "nickname", "name", "from_user_nickname", "to_user_nickname",
                        "title", "conversation_name", "user_name",
                    ).firstNotNullOfOrNull { k -> node.optString(k).takeIf { it.isNotBlank() } }
                    val text = listOf(
                        "content", "text", "last_message", "last_message_content",
                        "desc", "message", "sub_title",
                    ).firstNotNullOfOrNull { k -> node.optString(k).takeIf { it.isNotBlank() } }
                    if (name != null && text != null) {
                        val avatar = listOf("avatar", "avatar_url", "avatar_thumb", "avatar_small")
                            .firstNotNullOfOrNull { k ->
                                val v = node.optString(k)
                                if (v.startsWith("http")) v else node.optJSONObject(k)
                                    ?.optJSONArray("url_list")?.optString(0)
                            }.orEmpty()
                        val ts = listOf("timestamp", "create_time", "last_time", "time", "update_time")
                            .firstNotNullOfOrNull { k ->
                                node.optLong(k).takeIf { it > 0L }
                            } ?: 0L
                        val id = listOf("conversation_id", "session_id", "id", "uid")
                            .firstNotNullOfOrNull { k -> node.optString(k).takeIf { it.isNotBlank() } }
                            ?: name
                        out.add(DyChat(id, name, avatar, text, if (ts in 1L..99_999_999_999L) ts * 1000 else ts))
                    }
                    node.keys().forEach { k -> walk(node.opt(k)) }
                }
            }
        }
        runCatching { walk(root) }
        return out.distinctBy { it.id }.take(40)
    }

    /** 搜索卡片点到手之后补播放地址：详情给什么就用什么，卡片上的封面/标题留着 */
    suspend fun fillPlay(web: WebView, post: Post): Post {
        if (post.play.isNotBlank()) return post
        val d = detail(web, post.id) ?: return post
        return d.copy(
            cover = post.cover.ifBlank { d.cover },
            title = post.title.ifBlank { d.title },
        )
    }

    /**
     * 读搜索页已经渲染出来的结果卡片：只要 /video/<数字> 的链接就算一条，
     * 标题、封面从卡片文字和图片里拿；不再逐条打详情（那样一页要等好几秒）
     */
    private suspend fun domSearch(web: WebView, count: Int): List<Post> {
        val js = "(function(){try{var out=[],as=document.querySelectorAll('a[href*=\"/video/\"]');" +
            "for(var i=0;i<as.length;i++){var h=as[i].getAttribute('href')||'';" +
            "var m=h.match(/\\/video\\/(\\d+)/);if(!m)continue;" +
            "var li=as[i].closest('li')||as[i].parentElement;" +
            "var im=li?li.querySelector('img'):null;" +
            "var tx=(li?(li.innerText||''):'').replace(/\\s+/g,' ').trim();" +
            "out.push({id:m[1],txt:tx.slice(0,110),cover:im?(im.getAttribute('src')||''):''});}" +
            "return JSON.stringify(out.slice(0,40));}catch(e){return '[]'}})()"
        val txt = DouyinSign.unquote(runCatching { DouyinSign.eval(web, js) }.getOrDefault("[]"))
        val arr = runCatching { JSONArray(txt) }.getOrNull() ?: return emptyList()
        val seen = mutableSetOf<String>()
        val out = mutableListOf<Post>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            if (id.isBlank() || !seen.add(id)) continue
            out += Post(
                id = id,
                title = o.optString("txt"),
                cover = o.optString("cover"),
                play = "",
                author = "",
                authorAvatar = "",
                likes = "",
                comments = "",
            )
            if (out.size >= count) break
        }
        return out
    }


    /** 单条旁边那一批：推荐流刷到头、或者只想从一条开始刷时用这个 */
    suspend fun related(web: WebView, id: String): List<Post> {
        val params = baseParams(0, 12)
        params["aweme_id"] = id
        val tree = get(web, "/aweme/v1/web/aweme/related/", params)
        return parseList(tree.optJSONArray("aweme_list") ?: return emptyList())
    }

    /**
     * 某个 UP 主空间里的作品（点头像进他的主页用）
     * 网页版就是「用户主页」那条 aweme/post：按 sec_uid 翻页，一页十几条
     */
    suspend fun userPosts(
        web: WebView,
        secUid: String,
        cursorMs: Long = 0L,
        count: Int = 18,
    ) : Page {
        // ★ 25.49.61：**顺序再正一次** —— 直接打接口，一条就够。
        //
        // 60 版之前所有「借签重放 / 逐档试头 / 读 DOM 卡片」都是在治症状。真凶是视口宽度：
        // 那只隐藏页只有 720 CSS px，抖音判成平板/移动端，给它发移动版壳子，壳子里算不出
        // 桌面版的 a_bogus，于是连它自己发的请求都被拒。25.49.61 把隐藏页给成 1280×760 dp
        // 的真桌面视口之后，页面内一条**不带任何签名参数**的 fetch 就回 200 + 完整
        // aweme_list（本机桌面 Chromium 与 1440 宽页面实测）。
        // 所以这里回到最直白的样子：先打接口，拿不到再退回重放 / 读卡片。
        // 25.49.61 的关键自查：这一行必须是 1280x760 左右。还是 720 就说明宽度没生效，
        // 那样后面所有 403 都能一句话解释，不用再猜签名。
        runCatching {
            DebugLog.log(
                "DYAPI",
                "主页作品 视口 " + DouyinSign.unquote(DouyinSign.eval(web, "(innerWidth+'x'+innerHeight)")),
            )
        }
        val path = "/aweme/v1/web/aweme/post/"
        val params = baseParams(0, count)
        params.remove("refresh_index")
        params["sec_user_id"] = secUid
        params["user_type"] = "0"
        params["locate_query"] = "false"
        params["show_live_replay_strategy"] = "1"
        params["max_cursor"] = cursorMs.toString()
        for (mode in spaceModes()) {
            val (stop, p) = runCatching { spaceTry(web, path, params, secUid, cursorMs, mode) }
                .getOrDefault(false to null)
            if (p != null && p.list.isNotEmpty()) {
                if (spaceGood != mode) {
                    spaceGood = mode
                    DebugLog.log("DYAPI", "主页作品 记住命中档=$mode（下次先用它）")
                }
                spaceReplayOnly = false
                return p
            }
            if (stop) {
                DebugLog.log("DYAPI", "主页作品 档$mode 服务端认了但没数据，不再换档")
                break
            }
        }
        // 接口没给：借页面自己发过的那条完整地址重放一次
        val rep = runCatching { userPostsReplay(web, secUid, cursorMs) }.getOrNull()
        if (rep != null && rep.list.isNotEmpty()) {
            spaceReplayOnly = true
            DebugLog.log("DYAPI", "主页作品 借签重放成功 ${rep.list.size} 条")
            return rep
        }
        // 最后读页面已经铺出来的卡片
        val dom = runCatching { userPostsDom(web, secUid, 18, 0) }.getOrDefault(emptyList())
        if (dom.isNotEmpty()) {
            spaceReplayOnly = false
            DebugLog.log("DYAPI", "主页作品 读页面卡片 ${dom.size} 条")
            return Page(dom, 0, false)
        }
        throw ApiError("抖音没给数据（接口 ${DouyinSign.lastStatus}，页面 0 张卡）")
    }

    /**
     * ★ 25.49.60：这一轮空间是不是靠「借页面签名重放」拿到的。
     * 是的话说明页面作品墙本身没渲染，界面再去滚 360 屏也是白等 —— 见 DouyinUserSpace 的补齐条件。
     */
    @Volatile
    var spaceReplayOnly: Boolean = false

    /**
     * ★ 25.49.60：借签重放。四个动作：
     * ① 导航到对方主页（已经在这页就不重复导航，省 6MB 流量）；
     * ② 把视口撑到桌面宽，让页面按 PC 布局重排（57 版那堆 Signature Not Found 的怀疑点）；
     * ③ 等页面自己去要作品 —— 它一定会发，拦截层抄下完整地址（含它自己算好的 a_bogus）；
     * ④ 把那条地址原样重放一次，正文就是作品列表（和弹幕那条 200 一模一样的手法）。
     *
     * 为什么不再改 cursor 翻页：a_bogus 是把整个 query 一起算的，动一个字符就作废。
     * 所以能拿多少取决于页面自己发几页 —— 首屏这一页够把墙撑起来了。
     */
    private suspend fun userPostsReplay(web: WebView, secUid: String, cursorMs: Long): Page? {
        // 先记下「页面已经发过几次作品请求」——导航过程中它就会发第一页，
        // 等 readyState 再清空就把它丢了（59 版那次拦截层明明抄到了地址，JS 钩子却是 0 条）
        val seq0 = DouyinSign.postReqSeq
        val here = DouyinSign.currentUrl()
        val onThis = here.contains(secUid)
        if (!onThis) {
            runCatching { DouyinSign.freeLoad(12_000) }
            runCatching { DouyinSign.navigate(web, "https://www.douyin.com/user/$secUid", 20_000) }
        }
        // 页面可能还在下 chunk，等文档 complete（最多 8 秒）
        for (i in 0 until 16) {
            val st = runCatching {
                DouyinSign.unquote(DouyinSign.eval(web, "(document.readyState||'')"))
            }.getOrDefault("")
            if (st == "complete" && i >= 1) break
            kotlinx.coroutines.delay(500)
        }
        val vw = runCatching { DouyinSign.widenViewport(web) }.getOrDefault(-1)
        DebugLog.log("DYAPI", "主页作品 借签重放 innerWidth=$vw")
        if (vw in 1..1000) kotlinx.coroutines.delay(700)
        // 捕获窗口：等页面自己为这个 UP 发那条 aweme/post
        var waited = 0
        var tapped = false
        var usedSeq = seq0
        while (waited < 9_000) {
            if (DouyinSign.postReqSeq > usedSeq) {
                usedSeq = DouyinSign.postReqSeq
                val u = DouyinSign.lastPostReq
                if (!u.isNullOrEmpty()) {
                    DebugLog.log("DYAPI", "主页作品 借签 捕获 ${u.takeLast(70)}")
                    val text = DouyinSign.xhrRaw(web, u, 9_000, withUifid = true)
                    val p = parseSpaceBody(text, cursorMs)
                    if (p != null) return p
                    DebugLog.log("DYAPI", "主页作品 借签 这条没给作品（状态见上面 REPLY 行），继续等")
                }
            }
            kotlinx.coroutines.delay(400)
            waited += 400
            // 1.6 秒还没发：手动点一下「作品」分区逼它重发（和「我的」页同一套路）
            if (!tapped && waited >= 1_600) {
                tapped = true
                val r = runCatching { forceUserWorksTab(web) }.getOrDefault("fail")
                DebugLog.log("DYAPI", "主页作品 借签 点作品区 $r")
            }
            // 4.4 秒还没发：滚一屏，有时候它要看见卡片区才肯要数据
            if (waited == 4_400) runCatching { DouyinSign.eval(web, SCROLL_ONCE_JS) }
        }
        DebugLog.log("DYAPI", "主页作品 借签 9 秒内页面没发作品请求（seq=$seq0→${DouyinSign.postReqSeq}）")
        return null
    }

    /** 解析作品接口的正文：aweme_list（PC）和 data（移动版）都认 */
    private fun parseSpaceBody(text: String?, cursorMs: Long): Page? {
        if (text.isNullOrBlank()) return null
        val j = text.trimStart().takeIf { it.startsWith("{") }
            ?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return null
        val arr = j.optJSONArray("aweme_list") ?: j.optJSONArray("data") ?: return null
        val list = parseList(arr, true)
        val next = j.optLong("max_cursor", 0L)
        DebugLog.log(
            "DYAPI",
            "主页作品 借签 正文 ${text.length} 字节 数组=${arr.length()} 解析=${list.size} " +
                "has_more=${j.optInt("has_more", 0)} 头=${text.take(60)}",
        )
        if (list.isEmpty()) return null
        return Page(
            list = list,
            cursor = 0,
            // ★ 只能拿页面已经发过的这一页，翻页没签名可用 —— 交给界面决定要不要继续滚
            hasMore = false,
            cursorMs = if (next > 0L) next else cursorMs,
        )
    }

    /** 滚一屏（作品墙是个 overflow 容器在滚，不是 window） */
    private const val SCROLL_ONCE_JS =
        "(function(){try{var best=null,bh=0;var all=document.querySelectorAll('div,section,main');" +
            "for(var i=0;i<all.length;i++){var e=all[i];var d=(e.scrollHeight||0)-(e.clientHeight||0);" +
            "if(d>bh&&e.clientHeight>400){bh=d;best=e}}" +
            "if(best){best.scrollTop=(best.scrollTop||0)+1200;" +
            "best.dispatchEvent(new Event('scroll',{bubbles:true}))}window.scrollBy(0,1200);" +
            "return bh}catch(e){return -1}})()"
    /**
     * ★ 25.49.59：上一轮命中的档位（0~3）。命中过就不再每次都从最贵的那一档试起。
     * 0 = uifid 头 + 页面现签 a_bogus（网页版真发出去的样子）
     * 1 = 只带 uifid 头（签名交给页面 SDK 自己补）
     * 2 = 只带 a_bogus（倒退一档，uifid 取不到时用）
     * 3 = 都不带（25.49.20 的老样子，留作对照）
     */
    @Volatile
    private var spaceGood: Int = -1

    private fun spaceModes(): List<Int> {
        // ★ 25.49.60：只剩两档。59 版日志里 `ab=0` —— pageABogus 在移动壳页面上
        // 算不出签名（页面上没有那套 PC 版函数），所以 0/2 两档等于 1 档 + 白等 2 次。
        val all = listOf(1, 3)
        val g = spaceGood
        return if (g >= 0) listOf(g) + all.filter { it != g } else all
    }

    /**
     * 按一档「请求头 + 签名」组合去要一页作品。
     * 返回 (是否该停, 页面)：页面非空即成功；first=true 表示这一档被服务端正常受理了
     * （200 + JSON），只是没有数据 —— 那再换档位纯属浪费用户时间。
     */
    private suspend fun spaceTry(
        web: WebView,
        path: String,
        params: Map<String, String>,
        secUid: String,
        cursorMs: Long,
        mode: Int,
    ): Pair<Boolean, Page?> {
        val withUifid = mode == 0 || mode == 1
        val withAb = mode == 0 || mode == 2
        var ab = ""
        if (withAb) {
            ab = runCatching {
                DouyinSign.pageABogus(web, DouyinSign.BASE + path + "?" +
                    params.entries.joinToString("&") { (k, v) -> "$k=$v" })
            }.getOrDefault("")
        }
        val p = java.util.LinkedHashMap(params)
        if (ab.isNotBlank()) p["a_bogus"] = ab
        val text = DouyinSign.xhr(web, path, p, 9_000, withUifid)
        val j = text?.takeIf { it.trimStart().startsWith("{") }
            ?.let { runCatching { JSONObject(it) }.getOrNull() }
        val arrA = j?.optJSONArray("aweme_list")
        val arrB = j?.optJSONArray("data")
        val nA = arrA?.length() ?: 0
        val nB = if (nA == 0) (arrB?.length() ?: 0) else 0
        DebugLog.log(
            "DYAPI",
            "主页作品 档$mode${if (withUifid) "+uifid" else ""}${if (withAb) "+ab" else ""} " +
                "status=${DouyinSign.lastStatus} ab=${ab.length} 字节=${text?.length ?: 0} " +
                "条=$nA/${nB} 头=${text?.take(80) ?: "null"}",
        )
        val arr = when {
            nA > 0 -> arrA
            nB > 0 -> arrB
            else -> null
        }
        if (arr == null) {
            // 200 但结构正常、只是列表空 → 停
            return (DouyinSign.lastStatus == 200 && j != null) to null
        }
        val list = parseList(arr, true)
        if (list.isEmpty()) return true to null
        val next = j?.optLong("max_cursor", 0L) ?: 0L
        return false to Page(
            list = list,
            cursor = 0,
            hasMore = (j?.optInt("has_more", 0) ?: 0) != 0,
            cursorMs = if (next > 0L) next else cursorMs,
        )
    }

    /** 窃听法里每位 UP 已经交出去的 aweme_id（翻页时只交新货） */

    private val upDone = HashMap<String, LinkedHashSet<String>>()

    /**
     * ★ 25.49.50：移动端分享域。换域名换端，绕开 www.douyin.com 那套 Argus 签名。
     *
     * 25.49.49 的日志把 PC 这条路彻底钉死了：`/aweme/v1/web/aweme/post/` 三种走法
     * （本地算 a_bogus 直连、页面 XHR、页面自己发）**全都是** 403
     * `Blocked by ArgusSecurityPlugin Signature Not Found`，而同一时刻 `/aweme/v1/web/tab/feed/`
     * 用同一套签名返回 200、240KB —— 说明拦的不是「我们没有签名」，而是这条接口在服务端
     * 挂的是另一套更严的校验，PC 网页这条路对第三方程序已经关了。
     *
     * 移动端分享域 https://www.iesdouyin.com 不挂这套：它给的是给人看的分享页，
     * 页面里直接带 `window._ROUTER_DATA`（作品列表：标题、封面、点赞、发布时间都在里面）；
     * 顺带还有一条很老的纯 JSON 接口 `web/api/v2/aweme/post`（有就直接用，它带 has_more/max_cursor，
     * 能真正翻页）。两条都只认手机 UA，所以这里换 UA、不带 PC cookie、referer 指向分享页。
     */
    private suspend fun userPostsShare(web: WebView, secUid: String, cursorMs: Long, count: Int): Page? {
        val ua = DouyinSign.MOBILE_UA
        val share = "https://www.iesdouyin.com/share/user/$secUid"
        // ① 老版 v2 JSON 接口：有 aweme_list + max_cursor + has_more，最理想
        val u1 = "https://www.iesdouyin.com/web/api/v2/aweme/post/?sec_uid=$secUid" +
            "&count=${count.coerceIn(20, 35)}&max_cursor=$cursorMs&type=0&aid=1128"
        val t1 = runCatching {
            DouyinSign.get(u1, 9_000, ua = ua, referer = share, sendCookie = false, tag = "分享页v2")
        }.getOrNull()
        val j1 = t1?.trimStart()?.takeIf { it.startsWith("{") }
            ?.let { runCatching { JSONObject(it) }.getOrNull() }
        val n1 = j1?.optJSONArray("aweme_list")?.length() ?: 0
        DebugLog.log(
            "DYAPI",
            "主页作品 分享页v2 maxCursor=$cursorMs 字节=${t1?.length ?: 0} 条=$n1" +
                if (n1 > 0) " hasMore=${j1?.optInt("has_more", 0)}" else " 报文=${t1?.take(160) ?: "null"}",
        )
        if (j1 != null && n1 > 0) return pageOf(j1, cursorMs)

        // ② 分享页 HTML 里的 _ROUTER_DATA（作品墙首屏就在里面，通常 20~30 条）
        val t2 = runCatching {
            DouyinSign.get(
                share,
                12_000,
                ua = ua,
                referer = "https://www.iesdouyin.com/",
                sendCookie = false,
                tag = "分享页HTML",
            )
        }.getOrNull()
        val list2 = t2?.let { routerPosts(it) }.orEmpty()
        DebugLog.log(
            "DYAPI",
            "主页作品 分享页HTML 字节=${t2?.length ?: 0} 条=${list2.size}" +
                if (list2.isEmpty()) " 头=${t2?.take(120) ?: "null"}" else "",
        )
        return if (list2.isNotEmpty()) Page(list2, 0, false, cursorMs = cursorMs) else {
            // ③ 真开一只 WebView 去打分享页 —— 那 72KB 的挑战壳必须由 JS 跑完才出真页面，
            // OkHttp 拿到的永远只是壳（本机实测：200 / 72914 字节 / aweme_id=0）。
            val list3 = userPostsShareWeb(web, secUid)
            if (list3.isNotEmpty()) Page(list3, 0, false, cursorMs = cursorMs) else null
        }
    }

    /**
     * 用隐藏 WebView 打开移动端分享页，让页面自己的 JS 跑完，再读作品。
     * 读的时候不另写一套解析：直接复用 [readCardsFast]（它同时扫 script / RENDER_DATA /
     * _ROUTER_DATA / __INIT_PROPS__ / outerHTML，找 aweme_id + desc + digg_count + cover），
     * 日志里 dbg 的 ai/desc/dg/cov 四个数就能证明这只页里到底有没有作品数据。
     */
    private suspend fun userPostsShareWeb(web: WebView, secUid: String): List<Post> =
        withContext(Dispatchers.IO) {
            val share = "https://www.iesdouyin.com/share/user/$secUid"
            val nav = runCatching { DouyinSign.navigate(web, share, 15_000) }.getOrDefault(false)
            DebugLog.log(
                "DYAPI",
                "主页作品 分享页Web 导航=$nav url=${runCatching { web.url }.getOrNull()}",
            )
            repeat(8) { i ->
                android.os.SystemClock.sleep(if (i == 0) 1_200 else 800)
                // 25.49.51：先确认这只页真的停在分享页上。上一版导航被自家拦截器掐掉，
                // 页面还留在 UP 主页，于是一读就是主页那 7 张卡，被当成「分享页战果」交上去了。
                val nowUrl = runCatching { web.url }.getOrNull().orEmpty()
                if (!(nowUrl.contains("iesdouyin.com") || nowUrl.contains("/share/"))) {
                    if (i == 0) {
                        DebugLog.log("DYAPI", "主页作品 分享页Web 没停在分享页，放弃 url=$nowUrl")
                    }
                    return@withContext emptyList()
                }
                val got = runCatching { readCardsFast(web) }.getOrDefault(emptyList())
                if (got.isNotEmpty()) {
                    DebugLog.log("DYAPI", "主页作品 分享页Web 第${i + 1}轮 拿到=${got.size} 条")
                    return@withContext got
                }
                // 分享页也是懒加载，往下滚一段让它把后面的卡片摆出来
                runCatching {
                    DouyinSign.eval(
                        web,
                        "(function(){try{window.scrollTo(0,document.body.scrollHeight*" +
                            "${i + 1}/8);return 1}catch(e){return -1}})()",
                    )
                }
            }
            emptyList()
        }

    /** 把一条标准作品列表 JSON（aweme_list / max_cursor / has_more）转成 Page */
    private fun pageOf(j: JSONObject, cursorMs: Long): Page {
        val arr = j.optJSONArray("aweme_list") ?: return Page(emptyList(), 0, false, cursorMs)
        val list = parseList(arr, true)
        val nextMs = j.optLong("max_cursor", 0L).takeIf { it > 0L }
            ?: runCatching {
                arr.getJSONObject(arr.length() - 1).optLong("create_time", 0L) * 1000L
            }.getOrDefault(0L)
        return Page(
            list = list,
            cursor = 0,
            hasMore = j.optInt("has_more", 0) != 0 && list.isNotEmpty(),
            cursorMs = if (nextMs > 0L) nextMs else cursorMs,
        )
    }

    /**
     * 从分享页 HTML 里挖 `window._ROUTER_DATA = {...}`，再逐层找第一个「装 aweme 的数组」。
     * 抖音这个结构各版本改过好几次（videoList / post / aweme_list 都见过），
     * 所以不写死键名，只认「数组里第一个元素带 aweme_id」。
     */
    private fun routerPosts(html: String): List<Post> {
        val m = Regex(
            """window\._ROUTER_DATA\s*=\s*(\{.*?\})\s*;?\s*</script>""",
            RegexOption.DOT_MATCHES_ALL,
        ).find(html) ?: return emptyList()
        val root = runCatching { JSONObject(m.groupValues[1]) }.getOrNull() ?: return emptyList()
        val out = ArrayList<Post>()
        fun walk(o: Any?, depth: Int) {
            if (depth > 7 || out.isNotEmpty()) return
            when (o) {
                is JSONObject -> {
                    val it = o.keys()
                    while (it.hasNext()) {
                        val v = o.opt(it.next())
                        if (v is JSONArray && v.length() > 0 &&
                            v.optJSONObject(0)?.has("aweme_id") == true
                        ) {
                            out.addAll(parseList(v, true))
                            return
                        }
                        walk(v, depth + 1)
                        if (out.isNotEmpty()) return
                    }
                }
                is JSONArray -> {
                    for (i in 0 until minOf(o.length(), 4)) {
                        walk(o.opt(i), depth + 1)
                        if (out.isNotEmpty()) return
                    }
                }
            }
        }
        walk(root, 0)
        return out
    }

    /**
     * ★ 25.49.42：窃听法。页面自己渲染作品墙时发的 aweme/post 请求被 CAP_JS 抄在
     * window.__cap 里（URL 带页面自己算好的签名，回复是真 JSON）。我们只负责：
     * ① 导航到 UP 主页（钩子在 onPageStarted 就装好，赶在第一条请求前）；
     * ② 等它自己的第一包；③ 翻页时往下滚，让页面自己发下一包，接着抄。
     * 全程不算一个签名，Argus 无从拦起。
     */
    private suspend fun userPostsByCapture(
        web: WebView,
        secUid: String,
        cursorMs: Long,
        count: Int,
    ): Page? {
        val url = "https://www.douyin.com/user/$secUid"
        /**
         * ★ 25.49.43：抓取期间把这只页「挪回视口里、但设成全透明」。
         *
         * 25.49.42 的日志：页面 676KB 全下完、JS 也跑了，可作品墙 0 条、`aweme/post`
         * 一包都没发（native 拦截层也一包没见）。原因不在这条接口，而在这只页平时被
         * `translationX=-100000f` 挪到窗口外——抖音作品墙是懒加载的，用
         * IntersectionObserver 判断「卡片进没进视口」，元素永远不相交，
         * 它就永远不渲染、也永远不去发那条作品请求。
         * 现在抓取时把它放回 (0,0) 再 alpha=0：布局落在视口里、屏幕上依旧看不见。
         */
        val oldTx = web.translationX
        val oldAlpha = web.alpha
        runCatching { web.translationX = 0f; web.alpha = 0f }
        val cur = runCatching { web.url }.getOrNull().orEmpty()
        if (!cur.startsWith(url)) {
            runCatching { DouyinSign.navigate(web, url, 12_000) }
        }
        // 页面可能在我们装钩之前就发过第一包（复用旧文档）：补装 + 滚一下让它再发
        runCatching { DouyinSign.eval(web, DouyinSign.CAP_JS) }
        val seen = upDone.getOrPut(secUid) { LinkedHashSet() }
        // 重新进空间（游标=0）时从头交第一页；只有翻页才靠 seen 去重
        if (cursorMs <= 0L) seen.clear()
        val fresh = LinkedHashMap<String, JSONObject>()
        var lastTree: JSONObject? = null
        val scrollJs = "(function(){try{var best=null,bh=0;" +
            "var all=document.querySelectorAll('div,section,main');" +
            "for(var i=0;i<all.length;i++){var e=all[i];var d=(e.scrollHeight||0)-(e.clientHeight||0);" +
            "if(d>bh&&e.clientHeight>400){bh=d;best=e}}" +
            "if(best){best.scrollTop=(best.scrollTop||0)+1800;" +
            "best.dispatchEvent(new Event('scroll',{bubbles:true}));}" +
            "window.scrollBy(0,1800);return bh}catch(e){return -1}})()"
        var rounds = 0
        // SSR 首屏：PC 站把第一批作品直接塞在 #RENDER_DATA 里（URL 编码的 JSON），
        // 不走任何接口 —— 就算页面一条 XHR 都不发，这里也能拿到第一页
        val ssrJs = "(function(){try{var el=document.getElementById('RENDER_DATA');" +
            "if(!el||!el.textContent)return '[]';" +
            "var j=JSON.parse(decodeURIComponent(el.textContent));var out=[];" +
            "var walk=function(o,d){if(d>9||!o||typeof o!=='object')return;" +
            "if(Array.isArray(o)){for(var i=0;i<o.length;i++)walk(o[i],d+1);return;}" +
            "if(o.aweme_list&&Array.isArray(o.aweme_list)){out.push(o);return;}" +
            "for(var k in o){walk(o[k],d+1)}};walk(j,0);return JSON.stringify(out)}catch(e){return '[]'}})()"
        // 每轮把「页面到底长什么样」摊开：视口尺寸、视频链接数、正文长度、标题。
        // 25.49.42 只打了「空手」两个字，看不出是没渲染、没视口、还是撞了验证页。
        val statJs = "(function(){try{return JSON.stringify({" +
            "n:document.querySelectorAll('a[href*=\"/video/\"]').length," +
            "w:window.innerWidth,h:window.innerHeight,rs:document.readyState," +
            "t:(document.body?document.body.innerText:'').length,tt:document.title})}catch(e){return '{}'}})()"
        // ★ 25.49.45：页面自己已经把作品铺出来了（43/44 日志 `n=7~8` 就是 7~8 张卡片），
        // 接口签名和 a_bogus 我们永远追不上，所以这一版彻底改走「取页面已有的东西」：
        // 先等卡片出现，再把卡片读出来；读不到就翻页面内嵌的 SSR 数据（正则兜底）。
        // 每一步都打 n/c/src，下一轮日志能直接看出卡在哪一环。
        repeat(8) { round ->
            kotlinx.coroutines.delay(if (round == 0) 1_500 else 700)
            val quick = runCatching { readCardsFast(web) }.getOrDefault(emptyList())
            if (quick.isNotEmpty()) {
                DebugLog.log("DYAPI", "主页作品 卡片直取 ${quick.size} 条（第 $round 次）")
                runCatching { web.translationX = oldTx; web.alpha = oldAlpha }
                return Page(quick, 0, true)
            }
        }
        while (rounds < 28 && fresh.size < count) {
            val trees = ArrayList<JSONObject>()
            val raw = runCatching {
                DouyinSign.unquote(DouyinSign.eval(web, "JSON.stringify(window.__cap||[])"))
            }.getOrDefault("[]")
            val arr = runCatching { JSONArray(raw) }.getOrNull()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    runCatching { JSONObject(o.optString("b")) }.getOrNull()?.let { trees.add(it) }
                }
            }
            val ssrRaw = runCatching {
                DouyinSign.unquote(DouyinSign.eval(web, ssrJs))
            }.getOrDefault("[]")
            runCatching { JSONArray(ssrRaw) }.getOrNull()?.let { a ->
                for (i in 0 until a.length()) a.optJSONObject(i)?.let { trees.add(it) }
            }
            for (t in trees) {
                val list = t.optJSONArray("aweme_list") ?: continue
                lastTree = t
                for (j in 0 until list.length()) {
                    val a = list.optJSONObject(j) ?: continue
                    val id = a.optString("aweme_id")
                    if (id.isNotBlank() && id !in seen && id !in fresh) fresh[id] = a
                }
            }
            if (fresh.size >= count) break
            if (rounds % 4 == 0) {
                val st = runCatching {
                    DouyinSign.unquote(DouyinSign.eval(web, statJs))
                }.getOrDefault("{}")
                DebugLog.log(
                    "DYAPI",
                    "主页作品 抓取中 轮=$rounds 包=${arr?.length() ?: 0} 新=${fresh.size} " +
                        "原生post=${if (DouyinSign.lastPostReq != null) "有" else "无"} 现场=$st",
                )
            }
            // 10 轮（≈8 秒）还一包都没抄到：页面没在发作品请求，别空转
            if (rounds >= 10 && lastTree == null) break
            runCatching { DouyinSign.eval(web, scrollJs) }
            kotlinx.coroutines.delay(800)
            rounds++
        }
        runCatching { web.translationX = oldTx; web.alpha = oldAlpha }
        if (fresh.isEmpty()) {
            // ★ 25.49.44：页面自己发过那条请求（拦截层抄到完整签名地址）→ 原样重放。
            // 43 的日志里 `原生post=有` 但 `包=1 / 新=0`，说明钩子抄到的那包不是作品列表。
            // 重放用的是页面自己签的 URL，参数和签名都是它算的，成功率最高。
            val req = DouyinSign.lastPostReq
            if (req != null && req.contains(secUid)) {
                val txt = DouyinSign.get(req)
                val t = txt?.takeIf { it.trimStart().startsWith("{") }
                    ?.let { runCatching { JSONObject(it) }.getOrNull() }
                val arr2 = t?.optJSONArray("aweme_list")
                if (arr2 != null) {
                    for (j in 0 until arr2.length()) {
                        val a = arr2.optJSONObject(j) ?: continue
                        val id = a.optString("aweme_id")
                        if (id.isNotBlank()) fresh[id] = a
                    }
                    lastTree = t
                }
            } else {
                DebugLog.log("DYAPI", "主页作品 重放跳过 抄到地址=${req != null} 同一UP=${req?.contains(secUid)}")
            }
        }
        if (fresh.isEmpty()) {
            DebugLog.log("DYAPI", "主页作品 窃听法 空手 轮=$rounds 抄到包=${lastTree != null}")
            return null
        }
        seen.addAll(fresh.keys)
        // 上限：同一位 UP 记 2000 个 id 就够翻一百多页了
        while (seen.size > 2000) seen.remove(seen.first())
        val arr = JSONArray()
        fresh.values.forEach { arr.put(it) }
        val list = parseList(arr, true)
        val nextMs = lastTree?.optLong("max_cursor", 0L) ?: 0L
        val more = (lastTree?.optInt("has_more", 0) ?: 0) != 0
        DebugLog.log(
            "DYAPI",
            "主页作品 窃听法 新=${list.size} 轮=$rounds 已交=${seen.size} more=$more next=$nextMs",
        )
        return Page(
            list = list,
            cursor = 0,
            hasMore = more && list.isNotEmpty(),
            cursorMs = if (nextMs > 0L) nextMs else cursorMs,
        )
    }

    /**
     * 兜底 / 补齐：打开这位 UP 的主页，一边往下滚一边读页面自己铺出来的作品卡片。
     * 官方网页版就是靠这一页把作品全列出来的，所以这条路子拿到的顺序和数量都和官网一致，
     * 唯一代价是慢（每屏要等一下让它渲染）。卡片上的封面、标题、id 都是真的，
     * 播放地址留空（滑到那一条时再单独换地址）。
     */
    /**
     * ★ 25.49.56：页面自己的列表包钩子（和「我的」页 myListDomInner 里那套完全一致）。
     * 每个 `/aweme/v1/web/` 的 XHR / fetch 回复只要正文里有 aweme_list，就连 URL 一起存下来，
     * 后面按 URL 里的 `aweme/post` 认「作品」那一类。别人主页的作品墙也是这条接口，
     * 区别只是我们要先把它逼着发一次。
     */
    private const val PAGE_PACK_HOOK =
        "(function(){try{if(window.__mineOn)return '1';window.__mineOn=1;window.__mineRaw=[];" +
            "window.__mineTrace=[];" +
            "var trace=function(u,s,t){try{if(window.__mineTrace.length>24)window.__mineTrace.shift();" +
            "window.__mineTrace.push(String(u||'').slice(-58)+'#'+s+'#'+String(t||'').slice(0,70))}catch(e){}};" +
            "var push=function(u,t){try{if(!t||t.length<200)return;" +
            // ★ 25.49.59：aweme_list 和移动版的 data 两种都收（见 drainPostPacks）
            "if(t.indexOf('aweme_list')<0&&t.indexOf('\\\"data\\\"')<0)return;" +
            "if(window.__mineRaw.length>80)window.__mineRaw.shift();" +
            "window.__mineRaw.push(String(u||'')+'\\u0001'+t)}catch(e){}};" +
            "var OX=XMLHttpRequest.prototype.open,OS=XMLHttpRequest.prototype.send;" +
            "XMLHttpRequest.prototype.open=function(m,u){try{this.__mineU=String(u||'')}catch(e){};return OX.apply(this,arguments)};" +
            "XMLHttpRequest.prototype.send=function(){var s=this;" +
            "try{if((s.__mineU||'').indexOf('/aweme/v1/web/')>=0){" +
            "s.addEventListener('load',function(){try{push(s.__mineU,s.responseText);" +
            "trace(s.__mineU,s.status,s.responseText)}catch(e){}})}}catch(e){};" +
            "return OS.apply(this,arguments)};" +
            "if(window.fetch){var OF=window.fetch;window.fetch=function(u,o){var uu=String((u&&u.url)||u||'');" +
            "var p=OF.apply(this,arguments);" +
            "try{if(uu.indexOf('/aweme/v1/web/')>=0){" +
            "p.then(function(r){try{r.clone().text().then(function(t){push(uu,t);trace(uu,r.status,t)})}catch(e){}}).catch(function(){})}}catch(e){};return p}};" +
            "return '1'}catch(e){return '0'}})()"

    /** 取数前先看一眼这页到底是什么：地址、标题、视口、卡片数、视频链接数、登录墙 */
    private const val PAGE_PROBE_JS =
        "(function(){try{" +
            "var items=document.querySelectorAll('[data-e2e=\"user-post-item\"]').length;" +
            "var links=document.querySelectorAll('a[href*=\"/video/\"]').length;" +
            "var sc=0;var all=document.querySelectorAll('div,section,main');" +
            "for(var i=0;i<all.length;i++){var e=all[i];var d=(e.scrollHeight||0)-(e.clientHeight||0);" +
            "if(d>sc&&e.clientHeight>400)sc=d}" +
            "var tx=document.body?document.body.innerText:'';" +
            "return JSON.stringify({url:String(location.href).slice(-46),tt:(document.title||'').slice(0,36)," +
            "vs:document.visibilityState,w:innerWidth,h:innerHeight,items:items,links:links,scroll:sc," +
            "txt:tx.length,login:(/登录后|扫码登录|验证/.test(tx)?'1':'0')," +
            "snip:tx.replace(/\\s+/g,' ').slice(0,90)})" +
            "}catch(e){return '{\"err\":1}'}})()"

    /** 按 tab 文字找节点、拿坐标、发原生触摸（React 不认合成事件，见 tapByJs） */
    private suspend fun tapTabText(web: WebView, labels: List<String>): Boolean {
        val js = "(function(){try{var L=" + JSONArray(labels).toString() + ";" +
            "var all=document.querySelectorAll('span,div,a,p,li');var best=null;" +
            "for(var i=0;i<all.length;i++){var e=all[i];" +
            "if(e.children&&e.children.length>0)continue;" +
            "var t=(e.innerText||'').replace(/\\s+/g,' ').trim();if(!t)continue;" +
            "for(var j=0;j<L.length;j++){var lab=L[j];" +
            "if(t===lab||(t.indexOf(lab)===0&&t.length<=lab.length+8)){" +
            "var r=e.getBoundingClientRect();" +
            "if(r.width>4&&r.height>4&&r.top>=0&&r.top<window.innerHeight*0.92){best=e;break}}}" +
            "if(best)break}" +
            "if(!best)return '0';" +
            "try{best.scrollIntoView({block:'center'})}catch(e){}" +
            "var r2=best.getBoundingClientRect();" +
            "window.__cxy=[r2.left+r2.width/2,r2.top+r2.height/2,window.innerWidth,window.innerHeight];" +
            "return '1'}catch(e){return '9'}})()"
        return tapByJs(web, js)
    }

    /**
     * 把「作品」这一屏逼出来：先点别的分区（喜欢/收藏），让它离开作品墙，再点回「作品」——
     * 页面这时一定会重新发一包 aweme/post。「我的」页 24.53 就是这么解决
     * 「作品是默认 tab，那一包在打开时已经发完、点它不再发」的，这里照搬。
     */
    private suspend fun forceUserWorksTab(web: WebView): String {
        var other = ""
        for (l in listOf("喜欢", "收藏", "动态")) {
            if (tapTabText(web, listOf(l))) { other = l; break }
        }
        if (other.isNotEmpty()) kotlinx.coroutines.delay(700)
        var works = tapTabText(web, listOf("作品", "我的作品"))
        if (!works && other.isEmpty()) {
            kotlinx.coroutines.delay(400)
            works = tapTabText(web, listOf("作品"))
        }
        return "other=$other works=$works"
    }

    /**
     * 把钩子收到的「作品」包倒出来（倒完即清，避免同一包反复解析）。
     * ★ 25.49.57：也要读 onPageStarted 就装好的 [DouyinSign.CAP_JS]（`window.__cap`）——
     * 页面那条 aweme/post 往往在文档还在加载时就发完了，等 onPageFinished 再装钩子已经晚了一步。
     */
    private suspend fun drainPostPacks(web: WebView): List<Post> {
        val js = "(function(){try{var a=window.__mineRaw||[];var out=[];var keep=[];" +
            "for(var i=0;i<a.length;i++){var s=String(a[i]||'');var k=s.indexOf('\\u0001');if(k<0)continue;" +
            "var u=s.substring(0,k);var t=s.substring(k+1);" +
            // ★ 25.49.59：移动版那条接口回的是 {"data":[...]}，以前只认 aweme_list，
            // 白丢了一堆包（57 版日志里那几条 #200#{"data":...} 就是这么漏掉的）
            "if(u.indexOf('/aweme/post/')<0||(t.indexOf('aweme_list')<0&&t.indexOf('\\\"data\\\"')<0)){keep.push(s);continue}" +
            "out.push(t)}" +
            "window.__mineRaw=keep;" +
            "var c=window.__cap||[];window.__cap=[];" +
            "for(var j=0;j<c.length;j++){var uu=String(c[j].u||'');var bb=String(c[j].b||'');" +
            "if(uu.indexOf('/aweme/post/')<0||(bb.indexOf('aweme_list')<0&&bb.indexOf('\\\"data\\\"')<0))continue;out.push(bb)}" +
            "return JSON.stringify(out)}catch(e){return '[]'}})()"
        val raw = runCatching { DouyinSign.unquote(DouyinSign.eval(web, js)) }.getOrDefault("[]")
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = ArrayList<Post>()
        for (i in 0 until arr.length()) {
            val j = runCatching { JSONObject(arr.optString(i)) }.getOrNull() ?: continue
            val list = j.optJSONArray("aweme_list") ?: j.optJSONArray("data") ?: continue
            out += parseList(list, true)
        }
        if (out.isNotEmpty()) DebugLog.log("DYAPI", "主页作品 页面包 ${arr.length()} 包 / ${out.size} 条")
        return out
    }

    /**
     * ★ 25.49.57：把页面自己发过的 `/aweme/v1/web/` 请求逐条打进日志（地址尾巴+状态+正文头）。
     * 有了这一行就能一眼分清三种情况：① 页面根本没发作品请求（路由没挂上）；
     * ② 发了但被 403（签名/风控）；③ 发了 200 但列表为空（服务端不给这个号）。
     */
    private suspend fun pagePackTrace(web: WebView, tag: String) {
        val js = "(function(){try{return JSON.stringify(window.__mineTrace||[])}catch(e){return '[]'}})()"
        val raw = runCatching { DouyinSign.unquote(DouyinSign.eval(web, js)) }.getOrDefault("[]")
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return
        if (arr.length() == 0) {
            DebugLog.log("DYAPI", "主页作品 页面包追踪[$tag] 一条都没钩到")
            return
        }
        for (i in 0 until arr.length()) {
            DebugLog.log("DYAPI", "主页作品 页面包追踪[$tag] " + arr.optString(i))
        }
    }

    internal suspend fun userPostsDom(
        web: WebView,
        secUid: String,
        scrolls: Int = 120,
        /** 想要多少条：到数就收手，没到就一直往下滚（0 = 不设目标） */
        want: Int = 0,
        /** 每滚 5 屏把当前收到的卡片回吐一次，界面边补边显示，不用等十几秒一次性出来 */
        onGrow: ((List<Post>) -> Unit)? = null,
    ): List<Post> {
        /**
         * ★ 25.49.55：读卡片期间把这只页「放回视口里、但设成全透明」。
         *
         * 25.49.42 的日志已经证明过：页面 676KB 全下完、JS 也跑了，可作品墙 0 条、
         * `aweme/post` 一包都没发。原因不在接口，而在这只页平时被
         * `translationX=-100000f` 挪到窗口外 —— 抖音作品墙用 IntersectionObserver
         * 判断「卡片进没进视口」，元素永远不相交，它就永远不渲染、也不去要数据。
         *
         * ★ 25.49.57：**alpha 不能给 0**。Android 在 alpha==0 时整块子 View 直接不画，
         * 不画就没有合成帧，IntersectionObserver 一样永远等不到相交 —— 55 版「放回视口 +
         * 全透明」等于白放。现在给 0.01（人眼看不见，但这个 View 真的在画），
         * 渲染树和 IO 都活着，作品墙才会挂上去、才会发它自己那条 aweme/post。
         */
        val oldTx = web.translationX
        val oldAlpha = web.alpha
        runCatching {
            withContext(Dispatchers.Main) {
                web.translationX = 0f
                web.alpha = 0.01f
            }
        }
        try {
            // ★ 25.49.57：开全量窗口再导航 —— 页面要下的是「别人主页」这条路由的全部 chunk
            // 加上风控 SDK 的配置，缺一块就停在半截、作品墙不渲染也不发 aweme/post（见 freeLoad）
            runCatching { DouyinSign.freeLoad(12_000) }
            runCatching {
                DouyinSign.navigate(web, "https://www.douyin.com/user/$secUid", 20_000)
            }
            // 25.49.57：以前这里只 delay(900) 就开装钩子，页面还在下 chunk 的时候
            // 就已经开始读 DOM 了。现在先等文档真的 complete（最多 10 秒），
            // 别人主页那条路由挂上去、作品墙第一次请求发出来，都在这个等待里。
            for (i in 0 until 20) {
                val st = runCatching {
                    DouyinSign.unquote(DouyinSign.eval(web, "(document.readyState||'')"))
                }.getOrDefault("")
                if (st == "complete" && i >= 2) break
                kotlinx.coroutines.delay(500)
            }
            kotlinx.coroutines.delay(900)
            // 撑宽视口（meta viewport 1280）：59 版改 layoutParams 无效（w 还是 720），
            // 换成页面级的手段。这一行日志里 w 有没有变成 1280 一眼可见。
            val vw = runCatching { DouyinSign.widenViewport(web) }.getOrDefault(-1)
            DebugLog.log("DYAPI", "主页 DOM 撑宽 innerWidth=$vw")
            if (vw in 1..1000) kotlinx.coroutines.delay(600)
            val seen = LinkedHashMap<String, Post>()
            // ★ 25.49.56：不再干等页面自己发作品请求 —— 照「我的」页那条已经跑通的路子，
            // 先装包钩子，再用原生触摸切走分区再切回「作品」，页面一定会为它重发一包
            // `aweme/post`（带它自己的签名）。包里是完整 JSON（标题/封面/点赞/游标），
            // 比从卡片文字里拆出来的准。DOM 卡片仍然每屏读一次兜底。
            runCatching { DouyinSign.eval(web, PAGE_PACK_HOOK) }
            runCatching {
                DebugLog.log(
                    "DYAPI",
                    "主页 DOM 探针 " + DouyinSign.unquote(DouyinSign.eval(web, PAGE_PROBE_JS)),
                )
            }
            val tapRes = runCatching { forceUserWorksTab(web) }.getOrDefault("fail")
            DebugLog.log("DYAPI", "主页 DOM 切tab $tapRes")
            runCatching { DouyinSign.lastPostReq?.let { DebugLog.log("DYAPI", "主页作品 拦截层看到的原生post " + it.takeLast(60)) } }
            runCatching { pagePackTrace(web, "切tab后") }
            var lastCount = -1
            var idle = 0
            var n = 0
            // 一屏一屏滚：每滚一次就把当场能看到的卡片并进来。
            // 关键：作品墙不是 window 在滚，是页面里一个 overflow 容器自己在滚。以前只调
            // window.scrollBy，容器压根没动，所以滚 7 屏也只多出 3 条（21 条就停住）。
            // 现在找出能滚的最大容器，改它的 scrollTop 再发 scroll 事件，window 那下兜底。
            val scrollJs = "(function(){try{var best=null,bh=0;" +
                "var all=document.querySelectorAll('div,section,main');" +
                "for(var i=0;i<all.length;i++){var e=all[i];var d=(e.scrollHeight||0)-(e.clientHeight||0);" +
                "if(d>bh&&e.clientHeight>400){bh=d;best=e}}" +
                "if(best){best.scrollTop=(best.scrollTop||0)+1800;" +
                "best.dispatchEvent(new Event('scroll',{bubbles:true}));}" +
                "window.scrollBy(0,1800);return bh}catch(e){return -1}})()"
            // 切完 tab 先等页面自己那一包（通常 1~2 秒到）
            for (i in 0 until 6) {
                kotlinx.coroutines.delay(if (i == 0) 900 else 600)
                drainPostPacks(web).forEach { p -> seen[p.id] = p }
                if (seen.isNotEmpty()) break
            }
            if (seen.isNotEmpty()) DebugLog.log("DYAPI", "主页作品 页面包首屏 ${seen.size} 条")
            while (n < scrolls && idle < 8 && (want <= 0 || seen.size < want)) {
                // 25.49.20 原样：读卡片用 readCards（只认 data-e2e="user-post-item" / /video/ 链接，
                // 标题、点赞、封面都从卡片自己的文本里拆）。45~51 换成的 readCardsFast 会从
                // script/outerHTML 里乱捞，才出现同名卡、国徽假封面、♥0。
                for (p in readCards(web)) seen.putIfAbsent(p.id, p)
                // 页面自己的分页包（滚动会带出下一页），整条覆盖 DOM 那份（字段更全）
                drainPostPacks(web).forEach { p -> seen[p.id] = p }
                // 连着好几屏都没新卡片才判定滚到底；之前 4 屏就收手，页面稍慢就少一大截
                idle = if (seen.size == lastCount) idle + 1 else 0
                lastCount = seen.size
                // 每 3 屏回吐一次，界面边补边显示
                if (onGrow != null && n % 3 == 0 && seen.isNotEmpty()) onGrow(seen.values.toList())
                runCatching { DouyinSign.eval(web, scrollJs) }
                kotlinx.coroutines.delay(if (seen.isEmpty()) 500 else 320)
                n++
            }
            runCatching { DouyinSign.eval(web, "(function(){try{var best=null,bh=0;var all=document.querySelectorAll('div,section,main');for(var i=0;i<all.length;i++){var e=all[i];var d=(e.scrollHeight||0)-(e.clientHeight||0);if(d>bh&&e.clientHeight>400){bh=d;best=e}}if(best){best.scrollTop=0}window.scrollTo(0,0);return 1}catch(e){return 0}})()") }
            DebugLog.log("DYAPI", "主页作品 DOM 滚动 $n 屏 共 ${seen.size} 条")
            if (seen.isEmpty()) {
                // 25.49.57：0 条时必须留下「这页现在长什么样」—— 是登录墙、验证页，还是压根
                // 没进主页。下一份日志里这一行就能定性，不用再靠猜。
                runCatching {
                    DebugLog.log(
                        "DYAPI",
                        "主页 DOM 探针收尾 " + DouyinSign.unquote(DouyinSign.eval(web, PAGE_PROBE_JS)),
                    )
                }
                runCatching { pagePackTrace(web, "收尾") }
            }
            return seen.values.toList()
        } finally {
            // 读完立刻挪回窗口外：它停在那儿不动也不该占神色/被看见
            runCatching {
                withContext(Dispatchers.Main) {
                    web.translationX = oldTx
                    web.alpha = oldAlpha
                }
            }
        }
    }

    /** 把主页当前这一屏的作品卡片读出来（只认作品墙，不带下面的推荐位） */
    /**
     * ★ 25.49.45：取页面上已经铺出来的作品，怎么都读不到就翻页面内嵌数据。
     *
     * 和老的 readCards 比，这里刻意不碰 `closest()` / `innerText`（44 版 `n=7` 却 0 条，
     * 最可能就是这两样在老 WebView 里踩了坑），只用 `href` 属性 + `img[alt]`；
     * 再不行就把所有 `<script>` 里的 `aweme_id` 用正则捞出来（SSR 流式注入的数据也在这个面上）。
     * 返回的 {n,src,err} 会打进日志，一眼能看出是没卡片、还是选择器/解析出问题。
     */
    private suspend fun readCardsFast(web: WebView): List<Post> {
        val js = """
(function(){try{
var out=[],seen={};
function unesc(s){return (s||'').replace(/\\u([0-9a-fA-F]{4})/g,function(_,h){return String.fromCharCode(parseInt(h,16))}).replace(/\\\//g,'/');}
function pickCover(seg){
var m1=seg.match(/"(?:coverUrl|cover_url)"\s*:\s*"(https?:[^"]+)"/i);if(m1)return unesc(m1[1]);
var m=seg.match(/"(?:origin_cover|originCover|cover|dynamic_cover|dynamicCover)"\s*:\s*\{[\s\S]{0,240}?"url_?[lL]ist"\s*:\s*\[\s*"(https?:[^"]+)"/);if(m)return unesc(m[1]);
var m3=seg.match(/"(https?:\/\/[^"]*(?:douyinpic|byteimg)[^"]*\.(?:jpe?g|webp|png|avif)[^"]*)"/i);if(m3)return unesc(m3[1]);
return '';}
var blob='';
var ss=document.querySelectorAll('script');
for(var k=0;k<ss.length;k++){var tx=ss[k].textContent||'';if(tx.length>60)blob+=tx+'\n';}
try{var rd=document.getElementById('RENDER_DATA');if(rd){var rt=rd.textContent||'';try{rt=decodeURIComponent(rt)}catch(e){}blob+=rt;}}catch(e){}
try{blob+=JSON.stringify(window._ROUTER_DATA||{});}catch(e){}
try{blob+=JSON.stringify(window.__INIT_PROPS__||{});}catch(e){}
try{blob+=document.documentElement.outerHTML;}catch(e){}
blob=blob.replace(/\\"/g,'"').replace(/\\u002F/gi,'/');
var h1=(blob.match(/aweme[_-]?id/gi)||[]).length;
var h2=(blob.match(/"desc"/g)||[]).length;
var h3=(blob.match(/digg[_-]?count/gi)||[]).length;
var h4=(blob.match(/cover_?[uU]rl/gi)||[]).length;
var dbg='len='+blob.length+' ai='+h1+' desc='+h2+' dg='+h3+' cov='+h4;
var re=/"aweme[_-]?id"\s*:\s*"?(\d{15,25})"?/gi,mm;
while((mm=re.exec(blob))){var id0=mm[1];if(seen[id0])continue;seen[id0]=1;
var seg=blob.substr(mm.index,12000);
var d=seg.match(/"(?:desc|title)"\s*:\s*"((?:[^"\\]|\\.)*)"/);
var g=seg.match(/"digg[_-]?count"\s*:\s*(\d+)/i);
out.push({id:id0,txt:d?unesc(d[1]).slice(0,80):'',like:g?g[1]:'',cover:pickCover(seg)});}
dbg+=' data='+out.length;
var dom=[],dseen={};
var as=document.querySelectorAll('a[href*="/video/"]');
for(var i=0;i<as.length;i++){var h=as[i].href||'';var m2=h.match(/\/video\/(\d{15,25})/);if(!m2)continue;
var id=m2[1];if(dseen[id])continue;dseen[id]=1;
var bx=as[i],im=null,t='',cov='';
for(var d2=0;d2<4&&bx;d2++){try{var ims=bx.querySelectorAll('img');for(var q=0;q<ims.length;q++){var s0=ims[q].currentSrc||ims[q].getAttribute('src')||ims[q].getAttribute('data-src')||'';if(!s0){var st=ims[q].getAttribute('srcset')||'';if(st)s0=st.split(',')[0].trim().split(' ')[0];}
if(s0&&s0.indexOf('http')===0&&/(douyinpic|byteimg|douyinstatic)|\.(jpe?g|webp|png|avif)/i.test(s0)){im=ims[q];break}}}catch(e){}
var s1=((bx.innerText||'')+'').replace(/\s+/g,' ').trim();
if(s1&&s1.length<=120){t=s1;if(im)break}bx=bx.parentElement;}
if(im){try{cov=im.currentSrc||im.getAttribute('src')||''}catch(e){}}
if(!t&&im){try{t=im.getAttribute('alt')||''}catch(e){}}
var like2='';
var mt=t.match(/^(.*?)\s+(\d+(?:\.\d+)?[万wW]?)$/);if(mt){t=mt[1];like2=mt[2];}
if(!cov&&bx){try{var bg=getComputedStyle(bx).backgroundImage||'';var bm=bg.match(/url\("?(.*?)"?\)/);if(bm)cov=bm[1]}catch(e){}}
if(t==='icon')t='';
dom.push({id:id,cover:cov,txt:t.slice(0,80),like:like2});}
dbg+=' dom='+dom.length;
if(out.length){
var dm={};for(var q2=0;q2<dom.length;q2++){dm[dom[q2].id]=dom[q2];}
for(var q3=0;q3<out.length;q3++){var dd=dm[out[q3].id];if(!dd)continue;
if(!out[q3].cover&&dd.cover)out[q3].cover=dd.cover;
if(!out[q3].txt&&dd.txt)out[q3].txt=dd.txt;
if(!out[q3].like&&dd.like)out[q3].like=dd.like;}
return JSON.stringify({n:as.length,src:dom.length?'data+dom':'data',dbg:dbg,out:out.slice(0,120)});}
return JSON.stringify({n:as.length,src:dom.length?'dom':'none',dbg:dbg,out:dom.slice(0,120)});
}catch(e){return JSON.stringify({n:-1,src:'err',err:String((e&&e.message)||e),out:[]})}})()
        """
        val raw = DouyinSign.unquote(
            runCatching { DouyinSign.eval(web, js) }.getOrDefault("{}"),
        )
        val box = runCatching { JSONObject(raw) }.getOrNull()
        if (box == null) {
            DebugLog.log("DYAPI", "主页作品 卡片 解析失败 原始=${raw.take(120)}")
            return emptyList()
        }
        val arr = box.optJSONArray("out") ?: JSONArray()
        val list = buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id")
                if (id.isBlank()) continue
                // 卡片文字是「标题 1.2万」糊在一起，尾部那个纯数字/万 才是点赞数 —— 拆开，
                // 不然一屏卡片全是「♥ 0」（用户截图里就是这样）
                var txt = o.optString("txt").trim()
                var like = o.optString("like").trim()
                if (like.isBlank()) {
                    val mm = Regex("^(.*?)\\s+(\\d+(?:\\.\\d+)?[万wW]?)$").find(txt)
                    if (mm != null) {
                        txt = mm.groupValues[1].trim()
                        like = mm.groupValues[2]
                    }
                }
                add(
                    Post(
                        id = id,
                        title = txt,
                        cover = o.optString("cover"),
                        play = "",
                        playList = emptyList(),
                        author = "",
                        authorAvatar = "",
                        likes = like,
                        comments = "",
                    ),
                )
            }
        }
        DebugLog.log(
            "DYAPI",
            "主页作品 卡片 n=${box.optInt("n", -2)} src=${box.optString("src")} " +
                "取到=${list.size} err=${box.optString("err")} dbg=${box.optString("dbg")}",
        )
        return list
    }

    private suspend fun readCards(web: WebView): List<Post> {
        val js = "(function(){try{var out=[],seen={};" +
            "var as=document.querySelectorAll('[data-e2e=\"user-post-item\"],[data-e2e=\"user-post-list\"] a[href*=\"/video/\"]');" +
            "if(!as.length){as=document.querySelectorAll('a[href*=\"/video/\"]');}" +
            "for(var i=0;i<as.length;i++){var h=as[i].getAttribute('href')||'';" +
            "var m=h.match(/\\/video\\/(\\d+)/);if(!m)continue;var id=m[1];if(seen[id])continue;seen[id]=1;" +
            "var box=as[i].closest('li')||as[i].closest('div')||as[i].parentElement;" +
            "var tx=(box?(box.innerText||''):'').replace(/\\s+/g,' ').trim();" +
            "if(tx.indexOf('热门')===0||tx.indexOf('猜你喜欢')===0)continue;" +
            "var im=box?box.querySelector('img'):null;" +
            // 卡片的 innerText 是「标题 + 点赞数（1.2万 这种）+ 时长」糊在一起，
            // 以前整段当标题、点赞数一律空 → 列表里每条都是「♥ 0」。
            // 这里按行拆开：纯数字/万/w 的是点赞数，其余第一行是标题；「置顶」跳过
            "var lines=(box?(box.innerText||''):'').split('\\n');" +
            "var title='',like='';" +
            "for(var j=0;j<lines.length;j++){var s=(lines[j]||'').replace(/\\s+/g,' ').trim();" +
            "if(!s)continue;if(s==='置顶'||s==='热门')continue;" +
            "var clean=s.replace(/^[^0-9]*/,'');" +
            "if(/^\\d+(\\.\\d+)?[万wW]?$/.test(clean)&&clean.length<=8){if(!like)like=clean;continue;}" +
            "if(!title)title=s;}" +
            "if(!title&&im)title=(im.getAttribute('alt')||'');" +
            "if(!title)title=tx.slice(0,60);" +
            "out.push({id:id,cover:im?(im.getAttribute('src')||im.getAttribute('data-src')||''):'',txt:title.slice(0,80),like:like});}" +
            "return JSON.stringify(out.slice(0,2000))}catch(e){return '[]'}})()"
        val raw = DouyinSign.unquote(
            runCatching { DouyinSign.eval(web, js) }.getOrDefault("[]"),
        )
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id")
                if (id.isBlank()) continue
                add(
                    Post(
                        id = id,
                        title = o.optString("txt"),
                        cover = o.optString("cover"),
                        play = "",
                        playList = emptyList(),
                        author = "",
                        authorAvatar = "",
                        likes = o.optString("like"),
                        comments = "",
                    ),
                )
            }
        }
    }
    /** UP 主主页上的资料（昵称、头像、粉丝、关注、作品数） */
    data class Profile(
        val nickname: String = "",
        val avatar: String = "",
        val followers: String = "",
        val following: String = "",
        val awemeCount: String = "",
        val signature: String = "",
        /** 抖音号（unique_id 优先，没给就用数字 uid） */
        val dyId: String = "",
        /** 我关注他没有：1/2=已关注，0=没关注，-1=接口没说 */
        val followStatus: Int = -1,
    ) {
        val followed: Boolean? get() = when (followStatus) {
            1, 2 -> true
            0 -> false
            else -> null
        }
    }

    /** 取某个账号的公开资料：走页面 XHR（手算签名打这个接口会被 Argus 拦） */
    suspend fun userProfile(web: WebView, secUid: String): Profile {
        val params = baseParams(0, 0)
        params["sec_user_id"] = secUid
        val path = "/aweme/v1/web/user/profile/other/"
        val text = DouyinSign.xhr(web, path, params, 8_000)
            ?: throw ApiError("资料没返回")
        val t = runCatching { JSONObject(text) }.getOrNull()
            ?: throw ApiError("资料不是 JSON：${text.take(50)}")
        val u = t.optJSONObject("user") ?: throw ApiError("资料里没有 user")
        // ★ 25.49.9：关注状态。抖音这接口把它放在 user.follow_status（也见过
        // 塞在 user.relation.follow_status 里的版本，两种都认）
        val fs = when {
            u.has("follow_status") -> u.optInt("follow_status", -1)
            u.optJSONObject("relation")?.has("follow_status") == true ->
                u.optJSONObject("relation")!!.optInt("follow_status", -1)
            else -> -1
        }
        return Profile(
            nickname = u.optString("nickname"),
            avatar = urlList(u.optJSONObject("avatar_thumb")) ?: "",
            followers = num(u.opt("follower_count")),
            following = num(u.opt("following_count")),
            awemeCount = num(u.opt("aweme_count")),
            signature = u.optString("signature"),
            dyId = u.optString("unique_id").ifBlank { u.optString("uid") },
            followStatus = fs,
        )
    }

    /** 我在抖音里的四个列表：发布 / 收藏 / 历史 / 点赞（登录态，走页面 DOM 或 POST 现签） */
    enum class MyKind(val paths: List<String>) {
        // ★ 24.51：我的发布。接口那几条路早关了，只走「我的主页 → 作品」这一条 DOM
        POST(emptyList()),
        COLLECT(
            listOf(
                "/aweme/v1/web/aweme/listcollection/",
                "/aweme/v1/web/collect/list/",
            ),
        ),
        HISTORY(
            listOf(
                "/aweme/v1/web/history/read/",
                "/aweme/v1/web/aweme/history/",
            ),
        ),
        LIKE(
            listOf(
                "/aweme/v1/web/aweme/favorite/",
                "/aweme/v1/web/favorite/list/",
            ),
        ),
    }

    /** 我自己（登录态）的 sec_uid：点赞/历史这两个列表必须带它，不然只回一个 log_pb */
    private suspend fun selfSecUid(web: WebView): String {
        val p = baseParams(0, 0)
        val text = DouyinSign.xhr(web, "/aweme/v1/web/user/profile/self/", p, 8_000) ?: return ""
        val t = runCatching { JSONObject(text) }.getOrNull() ?: return ""
        val u = t.optJSONObject("user") ?: return ""
        return u.optString("sec_uid")
    }

    suspend fun myList(web: WebView, kind: MyKind, cursor: Int = 0, count: Int = 20): Page {
        // 发布只有 DOM 一条路（接口早关了），这里直接给空页，别让它抛错
        if (kind.paths.isEmpty()) return Page(emptyList(), cursor, false)
        val fp = DouyinSign.verifyFp(web)
        // 点赞、历史这两个列表必须带自己的 sec_user_id，不带就只能回一条 log_pb（红字就是这个）
        val sec = if (kind == MyKind.LIKE || kind == MyKind.HISTORY) selfSecUid(web) else ""
        val body = buildString {
            append("count=").append(count)
            append("&cursor=").append(cursor)
            append("&max_cursor=").append(cursor)
            append("&msToken=").append(DouyinSign.msToken(web))
            append("&verifyFp=").append(fp)
            append("&fp=").append(fp)
            if (sec.isNotBlank()) append("&sec_user_id=").append(sec)
        }
        var lastErr = ""
        // 每个列表都有几条候选路径，挨个试，谁能返回 aweme_list 就用谁。
        // 网页端收藏/历史/点赞这几个列表实际是 GET（cursor/max_cursor 都在 query 里）。
        // 两轮：第一轮直接打；全都空/被拦就把签名页重新导航回抖音首页（换新的 nonce），第二轮再打。
        for (pass in 0 until 2) {
        if (pass > 0) {
            runCatching { DouyinSign.navigate(web, DouyinSign.HOME, 8_000) }
            kotlinx.coroutines.delay(500)
        }
        for (path in kind.paths) {
            var text = DouyinSign.xhrPost(web, path, emptyMap(), body, 8_000)
            var how = "POST"
            if (runCatching { JSONObject(text ?: "") }.getOrNull() == null) {
                val ps = baseParams(cursor, count).toMutableMap()
                ps["max_cursor"] = cursor.toString()
                ps["count"] = count.toString()
                if (sec.isNotBlank()) ps["sec_user_id"] = sec
                text = DouyinSign.xhr(web, path, ps, 8_000)
                how = "GET"
            }
            DebugLog.log("DYAPI", "我的列表 $path via $how cursor=$cursor 返回=${(text ?: "").take(80)}")
            if (text.isNullOrBlank()) { lastErr = "$how 没返回"; continue }
            val t = runCatching { JSONObject(text) }.getOrNull()
            if (t == null) { lastErr = "不是 JSON：${text.take(50)}"; continue }
            val arr = t.optJSONArray("aweme_list") ?: t.optJSONArray("aweme_details")
                ?: t.optJSONArray("data")
            if (arr == null) {
                lastErr = if (t.optJSONObject("log_pb") != null) {
                    "抖音只回了 log_pb，这个列表没开放"
                } else "没有列表字段：${text.take(60)}"
                continue
            }
            val list = parseMixed(arr, keepNoPlay = true)
            if (list.isEmpty() && cursor == 0) { lastErr = "列表是空的"; continue }
            // 下一页游标：这几个列表接口回的是 cursor（偏移量，意思是「已经给了多少条」），
            // 不是 max_cursor。以前只读 max_cursor（没有就退回 list.size —— 被过滤掉几条后
            // 就变成 8），拿 8 去要下一页，服务端回 aweme_list:null，看着就是「只有一页」
            val next = t.optLong("cursor", -1L).takeIf { it > 0L }
                ?: t.optLong("max_cursor", -1L).takeIf { it > 0L }
                ?: (cursor + arr.length()).toLong()
            return Page(
                list = list,
                cursor = next.toInt(),
                hasMore = t.optInt("has_more", 0) != 0 && list.isNotEmpty(),
            )
        }
        }
        throw ApiError(lastErr.ifBlank { "抖音没返回（可能被风控）" })
    }

    /**
     * 按坐标在签名页里发一次**原生触摸**。
     * finder 只负责把坐标写进 `window.__cxy` 并返回 '1' —— 千万别在页面里造
     * MouseEvent：抖音那套 React 事件代理不认合成事件，24.42/24.43 日志里
     * 「点了等于没点」（DOM 新增 0、面板打不开）全是这个原因。
     */
    private suspend fun tapByJs(
        web: WebView,
        finder: String,
        keepCxy: Boolean = false,
    ): Boolean {
        val r = if (keepCxy) "1"
        else runCatching { DouyinSign.unquote(DouyinSign.eval(web, finder)) }.getOrDefault("0")
        if (r != "1") return false
        val cxy = runCatching {
            JSONArray(
                DouyinSign.unquote(DouyinSign.eval(web, "(window.__cxy?JSON.stringify(window.__cxy):'')")),
            )
        }.getOrNull() ?: return false
        if (cxy.length() < 4) return false
        return runCatching {
            DouyinSign.tapCss(
                web,
                cxy.optDouble(0).toFloat(),
                cxy.optDouble(1).toFloat(),
                cxy.optDouble(2).toFloat(),
                cxy.optDouble(3).toFloat(),
            )
        }.getOrDefault(false)
    }

    /**
     * 收藏 / 历史 / 点赞的兜底：接口那几条路子全被抖音关了（收藏 404、点赞 status_code:8、
     * 历史只回一页），改去官方「我的」主页点开对应 tab，把作品墙自己滚出来。
     * 页面上的 tab 文字是「收藏 / 观看历史 / 喜欢」，点完读卡片就够用
     */
    /** 每个分区上一次滚完的结果 + 时间：滚一面墙要拉十几包 ajax，14 秒内重复滚两遍纯属白烧 */
    private val mineCache = java.util.HashMap<MyKind, Pair<List<Post>, Long>>()

    suspend fun myListDom(
        web: WebView,
        kind: MyKind,
        want: Int = 100,
        onGrow: (List<Post>) -> Unit = {},
    ): List<Post> {
        val hit = mineCache[kind]
        if (hit != null && hit.first.isNotEmpty() &&
            System.currentTimeMillis() - hit.second < 3 * 60_000L
        ) {
            DebugLog.log("DYAPI", "我的列表 ${kind.name} 3 分钟内刚滚过，直接用存下的 ${hit.first.size} 条，不再滚")
            onGrow(hit.first)
            return hit.first
        }
        val t0 = DouyinSign.uidNow()
        val out = runCatching { myListDomInner(web, kind, want, onGrow) }.getOrDefault(emptyList())
        DouyinSign.span("我的列表 ${kind.name}", t0)
        if (out.isNotEmpty()) mineCache[kind] = out to System.currentTimeMillis()
        return out
    }

    suspend fun myListDomInner(
        web: WebView,
        kind: MyKind,
        want: Int = 100,
        onGrow: (List<Post>) -> Unit = {},
    ): List<Post> {
        // 同一个 tab 在不同版/不同账号上叫法不一样：收藏有时叫「收藏夹」，
        // 历史有「观看历史 / 历史 / 观看记录」，喜欢也有写成「点赞」的。
        // 以前只认一种写法，点空之后一直滚的还是上一个 tab 的墙 —— 这就是「加载不正确」
        val labels = when (kind) {
            MyKind.POST -> listOf("作品", "我的作品")
            MyKind.COLLECT -> listOf("收藏", "收藏夹")
            MyKind.HISTORY -> listOf("观看历史", "历史", "观看记录")
            MyKind.LIKE -> listOf("喜欢", "点赞")
        }
        // ★ 24.51：已经在「我的」页就别再整页重载（一次 3~5 秒，四个 tab 加一起就是
        // 用户说的「数据出来很慢」）。只有不在这个页上才导航。
        val cur = runCatching {
            DouyinSign.unquote(DouyinSign.eval(web, "(String(location.href||''))"))
        }.getOrDefault("")
        // ★ 25.49.4：只认 /user/self。以前只要是 douyin.com/user/ 就当成「我的页」，
        // 从别人的资料页退出来时就直接在别人页上读列表和资料头 ——
        // 消息页顶上变成别人的账号（up / PRETTY_XiaoXia）就是这么来的
        if (cur.contains("douyin.com/user/self")) {
            DebugLog.log("DYAPI", "我的列表 已在我的页，跳过导航 ${kind.name}")
            kotlinx.coroutines.delay(250)
        } else {
            DouyinSign.navigate(web, "https://www.douyin.com/user/self", 20_000)
            kotlinx.coroutines.delay(600)
        }
        // ★ 24.72：既然已经在「我的」页上了，顺手把头图那一排数字（获赞/关注/粉丝）
        // 和抖音号扒下来 —— 「我的」页顶上要摆账号信息，单独为它再导航一次太贵
        runCatching { refreshMyHead(web) }
        // 24.44：把页面自己发的列表包全收下来（aweme_list）。以前只从卡片 DOM 读，
        // 虚拟列表滚过去就回收，走过的那一段读不全；而页面自己的分页包是完整、带全字段的。
        runCatching {
            DouyinSign.eval(
                web,
                "(function(){try{if(window.__mineOn)return '1';window.__mineOn=1;window.__mineRaw=[];" +
                    // ★ 24.51：每个包连 URL 一起存。24.50 只存正文，读的时候分不出这包是
                    // 「作品」还是「收藏」—— 页面在切 tab 那一瞬间还会把上一个列表的包吐完，
                    // 于是收藏里混进自己的作品、历史里混进收藏（用户就是看着这个说「混乱」）。
                    // 现在按接口路径分类，只要自己那一类的包。
                    "var push=function(u,t){try{if(!t||t.length<200)return;" +
                    "if(t.indexOf('aweme_list')<0)return;" +
                    "if(window.__mineRaw.length>80)window.__mineRaw.shift();" +
                    "window.__mineRaw.push(String(u||'')+'\\u0001'+t)}catch(e){}};" +
                    "var OX=XMLHttpRequest.prototype.open,OS=XMLHttpRequest.prototype.send;" +
                    "XMLHttpRequest.prototype.open=function(m,u){try{this.__mineU=String(u||'')}catch(e){};return OX.apply(this,arguments)};" +
                    "XMLHttpRequest.prototype.send=function(){var s=this;" +
                    "try{if((s.__mineU||'').indexOf('/aweme/v1/web/')>=0){" +
                    "s.addEventListener('load',function(){try{push(s.__mineU,s.responseText)}catch(e){}})}}catch(e){};" +
                    "return OS.apply(this,arguments)};" +
                    "if(window.fetch){var OF=window.fetch;window.fetch=function(u,o){var uu=String((u&&u.url)||u||'');" +
                    "var p=OF.apply(this,arguments);" +
                    "try{if(uu.indexOf('/aweme/v1/web/')>=0){" +
                    "p.then(function(r){try{r.clone().text().then(function(t){push(uu,t)})}catch(e){}}).catch(function(){})}}catch(e){};return p}};" +
                    "return '1'}catch(e){return '0'}})()",
            )
        }
        var clicked = "no"
        // 这一类列表对应的接口路径标记：点完 tab 就盯着它，包真来了才算切成功
        val marker = when (kind) {
            MyKind.POST -> "aweme/post"
            MyKind.COLLECT -> "collection"
            MyKind.HISTORY -> "history"
            MyKind.LIKE -> "favorite"
        }
        val peekJs = "(function(){try{var a=window.__mineRaw||[];" +
            "for(var i=0;i<a.length;i++){if(String(a[i]).indexOf(" +
            org.json.JSONObject.quote(marker) + ")>=0)return '1'}return '0'}catch(e){return '0'}})()"
        // ★ 24.52：24.51 有个致命 bug —— 点 tab 前把 __mineRaw 清空了，而「作品」是默认 tab，
        // 它的包在页面加载时就发完了。清掉之后再点「作品」不会有新请求，于是「包到了=false」，
        // 然后回退去读 DOM —— 读到的正是刚点过的收藏墙，57 条被当成「发布」存了盘。
        // 现在：先看手头有没有这一类的包，有就直接用（不清缓冲，反正 drain 已按 URL 分类）。
        var switched = runCatching { DouyinSign.unquote(DouyinSign.eval(web, peekJs)) }
            .getOrDefault("0") == "1"
        if (switched) DebugLog.log("DYAPI", "我的列表 ${kind.name} 页面里已有${marker}包，不用再点")
        // 点某个 tab（只取坐标，原生触摸点下去）
        suspend fun tapTab(tab: String): Boolean {
            val js = "(function(){try{var t=" + org.json.JSONObject.quote(tab) + ";" +
                "var all=document.querySelectorAll('span,div,a,p,li');var best=null;" +
                "for(var i=0;i<all.length;i++){var e=all[i];" +
                "if(e.children.length>0)continue;" +
                "if((e.innerText||'').trim()!==t)continue;" +
                "var r=e.getBoundingClientRect();" +
                "if(r.width>4&&r.height>4){best=e;break}}" +
                "if(!best)return '0';" +
                "try{best.scrollIntoView({block:'center'})}catch(e){}" +
                "var r2=best.getBoundingClientRect();" +
                "window.__cxy=[r2.left+r2.width/2,r2.top+r2.height/2,window.innerWidth,window.innerHeight];" +
                "return '1'}catch(e){return '9'}})()"
            return tapByJs(web, js)
        }
        suspend fun waitPack(rounds: Int): Boolean {
            for (w in 0 until rounds) {
                kotlinx.coroutines.delay(450)
                val hit = runCatching { DouyinSign.unquote(DouyinSign.eval(web, peekJs)) }.getOrDefault("0")
                if (hit == "1") return true
            }
            return false
        }
        for (attempt in 0 until 2) {
            if (switched) break
            if (attempt > 0) {
                // ★ 24.53：「作品」是页面默认分区，打开 /user/self 时那一包已经发完了，
                // 点「作品」不会再发请求 —— 所以 POST 永远等不到包。
                // 先切到别的分区（逼页面离开作品墙），再点回来，它就会重新请求。
                val other = if (kind == MyKind.POST) "收藏" else "作品"
                val okOther = tapTab(other)
                DebugLog.log("DYAPI", "我的列表 ${kind.name} 先切到「$other」=$okOther 再点回来")
                kotlinx.coroutines.delay(900)
            }
            for (tab in labels) {
                val tapped = tapTab(tab)
                if (tapped) {
                    clicked = "ok:$tab"
                    break
                }
                kotlinx.coroutines.delay(250)
            }
            switched = waitPack(8)
            if (switched) break
            DebugLog.log("DYAPI", "我的列表 切tab ${kind.name} 第${attempt + 1}轮没等到${marker}包，重点一次 clicked=$clicked")
            runCatching { DouyinSign.eval(web, "(function(){window.__mineRaw=[];return 1})()") }
            clicked = "no"
        }
        DebugLog.log("DYAPI", "我的列表 切tab ${kind.name} 结果=$clicked 包到了=$switched")
        kotlinx.coroutines.delay(if (switched) 120 else 400)
        // ★ 24.52：这里原来「点完再清一次」。可 24.51 是刚等到这一类自己的包才算切成功，
        // 紧接着就把缓冲清了 —— 等到的包连同第一页一起被扔掉，白等一场。
        // 现在 buffer 一律不清：drain 已经按 URL 分类，别类的包进不来。
        if (!switched) {
            // 没切过去就别读 DOM：读到的会是上一个 tab 的墙（24.51 日志里
            // 「切tab POST 结果=no」之后 POST 直接存了 57 条收藏的内容，就是这么来的）
            DebugLog.log("DYAPI", "我的列表 ${kind.name} 没切到该分区，本轮不返回数据")
            return emptyList()
        }
        // 切完先把钩子收到的那几包读出来（第一页就在这里）
        val early = drainMineRaw(web, kind)
        val out = LinkedHashMap<String, Post>()
        early.forEach { p -> out.putIfAbsent(p.id, p) }
        var idle = 0
        var n = 0
        var lastPush = 0
        while (n < 260 && idle < 10 && out.size < want) {
            drainMineRaw(web, kind).forEach { p -> out.putIfAbsent(p.id, p) }
            // ★ 24.53：这里不再读 DOM 卡片。readCards 读的是「当前画面上那面墙」，
            // tab 视觉没切过去的时候读到的就是上一个分区的作品 —— 用户看到「我发布的内容
            // 跑到收藏里去了」正是它。只认 URL 对得上的接口包，宁可少几条也不给错数据。
            val before = out.size
            // 每多六个就先把这一批交出去，页面边滚边填，不用等全部滚完才出第一屏
            if (out.size - lastPush >= 6) {
                lastPush = out.size
                runCatching { onGrow(out.values.toList()) }
            }
            // 页面自己写了「暂时没有更多了」就不用再往下滚
            if (n % 4 == 0 && out.size > 0) {
                val end = runCatching {
                    DouyinSign.eval(
                        web,
                        "(function(){var t=document.body?document.body.innerText:'';" +
                            "return (t.indexOf('暂时没有更多了')>=0||t.indexOf('没有更多了')>=0)?'1':'0'})()",
                    )
                }.getOrDefault("0")
                if (end.contains('1')) break
            }
            DouyinSign.eval(
                web,
                "(function(){var best=null;" +
                    "var all=document.querySelectorAll('div,section,main');" +
                    "for(var i=0;i<all.length;i++){var e=all[i];" +
                    "if(e.clientHeight<300)continue;var s=e.scrollHeight-e.clientHeight;" +
                    "if(s>60&&(!best||s>best.s)){best={e:e,s:s}}}" +
                    "if(best){best.e.scrollTop+=best.e.clientHeight*0.82;" +
                    "best.e.dispatchEvent(new Event('scroll',{bubbles:true}))}" +
                    "window.scrollBy(0,window.innerHeight*0.82);return 'ok'})()",
            )
            kotlinx.coroutines.delay(340)
            idle = if (out.size == before) idle + 1 else 0
            n++
        }
        DebugLog.log(
            "DYAPI",
            "我的列表DOM ${kind.name} tab=${labels.joinToString("/")} 点中=${clicked.take(6)} 滚 $n 屏 共 ${out.size} 条",
        )
        return out.values.toList()
    }

    /**
     * 把页面钩子收到的列表包取空，解析成 Post（真实接口字段，不是从卡片文字里猜的）。
     * ★ 24.51：按接口路径过滤，只吃自己这一类（作品/收藏/历史/点赞各有自己的接口），
     * 从根上堵住「切 tab 途中旧列表的包混进来」。
     */
    private suspend fun drainMineRaw(web: WebView, kind: MyKind): List<Post> {
        val raw = runCatching {
            DouyinSign.unquote(
                DouyinSign.eval(
                    web,
                    "(function(){try{var a=window.__mineRaw||[];window.__mineRaw=[];return JSON.stringify(a)}catch(e){return '[]'}})()",
                ),
            )
        }.getOrDefault("[]")
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = ArrayList<Post>()
        var skipped = 0
        for (i in 0 until arr.length()) {
            val entry = arr.optString(i)
            var url = ""
            var body = entry
            val sp = entry.indexOf('\u0001')
            if (sp >= 0) {
                url = entry.substring(0, sp)
                body = entry.substring(sp + 1)
            }
            if (url.isNotBlank() && !mineKindMatch(kind, url)) {
                // ★ 25.63.17：把被丢的包地址记下来 —— 页面改用新接口时，
                //   日志里一眼就能看出该往 mineKindMatch 里加哪个词。
                if (skipped < 5) {
                    DebugLog.log("DYAPI", "我的列表 丢弃 ${kind.name} 别类包 ${url.substringBefore('?').take(80)}")
                }
                skipped++
                continue
            }
            val t = runCatching { JSONObject(body) }.getOrNull() ?: continue
            val alive = t.optJSONArray("aweme_list") ?: continue
            out.addAll(parseMixed(alive, keepNoPlay = true))
        }
        if (skipped > 0) DebugLog.log("DYAPI", "我的列表 丢弃 ${kind.name} 的别类包 $skipped 个")
        return out
    }

    private fun mineKindMatch(kind: MyKind, url: String): Boolean = when (kind) {
        MyKind.POST -> url.contains("aweme/post") || url.contains("/post/")
        MyKind.COLLECT -> url.contains("collection") || url.contains("collect")
        MyKind.HISTORY -> url.contains("history") || url.contains("read/")
        MyKind.LIKE -> url.contains("favorite") || url.contains("like/list")
    }

    /**
     * 抖音搜索的「用户」标签：官方搜索页 `?type=user` 上那一列人（头像 / 昵称 /
     * 粉丝指数 / 抖音号）。
     * 两条路：先读页面卡片；页面没给出人（改版/没登录时常常一个都读不到），
     * 再让签名页自己发一次搜索接口 —— 走的是页面里的 XHR，a_bogus 由抖音 SDK 现签。
     */
    suspend fun searchUsersDom(
        web: WebView,
        keyword: String,
        limit: Int = 30,
        /** 中途有更完整的列表（补到粉丝数）就回调一次，界面跟着刷新 */
        onGrow: ((List<DyUser>) -> Unit)? = null,
    ): List<DyUser> {
        val q = runCatching {
            java.net.URLEncoder.encode(keyword, "UTF-8")
        }.getOrDefault(keyword)
        // 先直接问接口：综合搜索那一包日志里能拿到 2MB 真数据，人的卡片就在里面，
        // 一两秒就出结果。页面那条路（导航 + 点 tab + 等渲染）要十几秒，只当兜底
        val api = runCatching { searchUsersApi(web, keyword, limit) }.getOrNull()
        if (!api.isNullOrEmpty()) {
            DebugLog.log("DYAPI", "搜索用户 关键词=$keyword 接口先出=${api.size} 个")
            // 接口那一包通常只给第一个人 follower_count，其余人只有昵称和 sec_uid。
            // 以前这里直接 return，界面上就是「只有第一条有粉丝数」——
            // 现在照页面那条路一样补一遍资料（直连，并发，几百毫秒）
            return enrichFans(web, api, onGrow)
        }
        DouyinSign.navigate(web, "https://www.douyin.com/search/$q?type=user", 20_000)
        // 网页版搜人不是「带上 type=user 就给你一列人」：那一页常常还是综合结果，
        // 得在页面上把「用户」这个 tab 点一下，它才会自己发人的那一包
        var clicks = 0
        var out = emptyList<DyUser>()
        while (clicks < 2) {
            kotlinx.coroutines.delay(700)
            // 先试着点「用户」tab（只认文字完全等于「用户」的那个叶子节点）
            val tap = runCatching {
                DouyinSign.unquote(
                    DouyinSign.eval(
                        web,
                        "(function(){var n=0;var es=document.querySelectorAll('span,div,a,li,button');" +
                            "for(var i=0;i<es.length;i++){var e=es[i];" +
                            "if(e.children.length===0&&(e.innerText||'').trim()==='用户'){e.click();n++}}" +
                            "return String(n)})()",
                    ),
                )
            }.getOrDefault("0")
            DebugLog.log("DYAPI", "搜索用户 点用户tab 次数=$tap 第${clicks + 1}轮")
            // 等人出现：最多等 3 秒
            var w = 0
            while (w < 6) {
                kotlinx.coroutines.delay(400)
                val n = runCatching {
                    DouyinSign.unquote(
                        DouyinSign.eval(
                            web,
                            "(String(document.querySelectorAll('a[href*=\"/user/\"]').length))",
                        ),
                    )
                }.getOrDefault("0").toIntOrNull() ?: 0
                if (n > 0) break
                w++
            }
            out = readUserCards(web, limit)
            if (out.isNotEmpty()) {
                // 一屏只挂五六个人：往下滚，把后面的人一屏一屏读上来，直到够 limit
                var idle = 0
                var round = 0
                while (out.size < limit && round < 6) {
                    round++
                    runCatching {
                        DouyinSign.eval(
                            web,
                            "(function(){window.scrollBy(0,Math.round(window.innerHeight*0.85));return '1'})()",
                        )
                    }
                    kotlinx.coroutines.delay(700)
                    val more = readUserCards(web, limit)
                    val add = more.filter { m -> m.secUid.isNotBlank() && out.none { it.secUid == m.secUid } }
                    if (add.isEmpty()) {
                        idle++
                        if (idle >= 2) break
                    } else {
                        idle = 0
                        out = out + add
                    }
                }
                DebugLog.log("DYAPI", "搜索用户 页面滚动 $round 轮 共 ${out.size} 个")
                break
            }
            clicks++
        }
        if (out.isEmpty()) {
            val api = runCatching { searchUsersApi(web, keyword, limit) }.getOrNull()
            if (!api.isNullOrEmpty()) {
                DebugLog.log("DYAPI", "搜索用户 关键词=$keyword 页面0个 接口拿到=${api.size} 个")
                return api
            }
        }
        DebugLog.log("DYAPI", "搜索用户 关键词=$keyword 拿到=${out.size} 个")
        return enrichFans(web, out, onGrow)
    }

    /**
     * 搜索页的粉丝数是懒加载的，一多半卡片上就是「粉丝 -」；接口那一包也只给第一个人 follower_count。
     *
     * 24.21 换成本地直连：`www.iesdouyin.com/web/api/v2/user/info/?sec_uid=` 这个口子
     * 不验签名、不验 cookie，一个 sec_uid 两百毫秒回一段 user_info，里面有
     * follower_count / mplatform_followers_count / unique_id / short_id。
     * 所以这里直接开线程池并发补，不再排队走 WebView（以前一次 0.6 秒、最多补 8 个，
     * 剩下的永远空着 —— 用户看到的就是「只有第一条有粉丝数」）。
     */
    private suspend fun enrichFans(
        web: WebView,
        users: List<DyUser>,
        onGrow: ((List<DyUser>) -> Unit)?,
    ): List<DyUser> {
        if (users.isEmpty()) return users
        if (users.none { it.fans.isBlank() }) return users
        val idx = users.indices.filter { users[it].fans.isBlank() }.take(40)
        return withContext(Dispatchers.IO) {
            val got = java.util.concurrent.ConcurrentHashMap<Int, DyUser>()
            val pool = java.util.concurrent.Executors.newFixedThreadPool(6)
            try {
                val jobs = idx.map { i ->
                    pool.submit {
                        val info = userInfoDirect(users[i].secUid) ?: return@submit
                        got[i] = users[i].copy(
                            fans = if (info.first.isNotBlank()) "粉丝指数：" + info.first else users[i].fans,
                            douyinId = if (info.second.isNotBlank()) "抖音号：" + info.second else users[i].douyinId,
                        )
                    }
                }
                jobs.forEach { runCatching { it.get(6, TimeUnit.SECONDS) } }
            } finally {
                pool.shutdown()
            }
            DebugLog.log("DYAPI", "搜索用户 补粉丝 并发补了 ${got.size}/${idx.size} 个")
            val rich = users.mapIndexed { i, u -> got[i] ?: u }
            withContext(Dispatchers.Main.immediate) { onGrow?.invoke(rich) }
            rich
        }
    }

    /** 直连 iesdouyin 的用户资料：返回（粉丝数文本, 抖音号）。不要在 UI 线程调 */
    private fun userInfoDirect(secUid: String): Pair<String, String>? {
        if (secUid.isBlank()) return null
        return runCatching {
            val u = java.net.URL(
                "https://www.iesdouyin.com/web/api/v2/user/info/?sec_uid=" +
                    java.net.URLEncoder.encode(secUid, "UTF-8"),
            )
            val c = u.openConnection() as java.net.HttpURLConnection
            c.connectTimeout = 5000
            c.readTimeout = 5000
            c.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 " +
                    "(KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1",
            )
            val body = try {
                if (c.responseCode !in 200..299) return null
                c.inputStream.bufferedReader().use { it.readText() }
            } finally {
                c.disconnect()
            }
            val o = JSONObject(body).optJSONObject("user_info") ?: return null
            val fans = o.optLong("follower_count", 0L)
                .takeIf { it > 0 } ?: o.optLong("mplatform_followers_count", 0L)
            val did = o.optString("unique_id").ifBlank { o.optString("short_id") }
                .let { if (it.isBlank() || it == "0") "" else it }
            (fansText(fans)) to did
        }.getOrNull()
    }

    /**
     * 抖音热搜榜。`www.iesdouyin.com/web/api/v2/hotsearch/billboard/word/` 这个口子
     * 不验签名也不验 cookie，一次 3.7KB，回 50 条 word + hot_value。
     * 拿不到就返回空，界面照旧只显示搜索框，不报错。
     */
    suspend fun hotWords(): List<Pair<String, Long>> = withContext(Dispatchers.IO) {
        runCatching {
            val c = java.net.URL(
                "https://www.iesdouyin.com/web/api/v2/hotsearch/billboard/word/",
            ).openConnection() as java.net.HttpURLConnection
            c.connectTimeout = 6000
            c.readTimeout = 6000
            c.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 " +
                    "(KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1",
            )
            val body = try {
                if (c.responseCode !in 200..299) return@runCatching emptyList()
                c.inputStream.bufferedReader().use { it.readText() }
            } finally {
                c.disconnect()
            }
            val arr = JSONObject(body).optJSONArray("word_list") ?: return@runCatching emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val w = o.optString("word").trim()
                    if (w.isBlank()) continue
                    add(w to o.optLong("hot_value", 0L))
                }
            }
        }.getOrDefault(emptyList())
    }

    /**
     * ★ 24.55：搜索联想词。用户打一个字（比如「豆」）就要能出「豆包」「豆浆」这类词条，
     * 以前只从热搜里过滤，命中太少、等于没有。
     * 先走抖音自己的 sug 接口（页面 SDK 现签），拿不到再试免签名的 iesdouyin 口子，
     * 两条都空就返回空列表，界面退回「热搜里含这几个字」的老逻辑。
     */
    suspend fun sugWords(web: WebView?, keyword: String, limit: Int = 10): List<String> {
        val k = keyword.trim()
        if (k.isEmpty()) return emptyList()
        // ① 签名接口
        if (web != null) {
            val out = runCatching {
                val p = baseParams(0, limit)
                p["keyword"] = k
                p["source"] = "normal_search"
                p["sug_type"] = "video"
                p["is_pull_refresh"] = "1"
                p["query_correct_type"] = "1"
                val ms = runCatching { DouyinSign.msToken(web) }.getOrDefault("")
                if (ms.isNotBlank()) p["msToken"] = ms
                val fp = runCatching { DouyinSign.verifyFp(web) }.getOrDefault("")
                if (fp.isNotBlank()) { p["verifyFp"] = fp; p["fp"] = fp }
                val wid = runCatching { DouyinSign.webId(web) }.getOrDefault("")
                if (wid.isNotBlank()) p["webid"] = wid
                val tree = get(web, "/aweme/v1/web/search/sug/", p)
                parseSug(tree)
            }.getOrDefault(emptyList())
            if (out.isNotEmpty()) {
                DebugLog.log("抖音搜索", "联想 接口 ${out.size} 条 关键词=$k")
                return out.take(limit)
            }
        }
        // ② 免签名老口子
        val out2 = runCatching {
            val u = "https://www.iesdouyin.com/web/api/v2/search/suggest/?keyword=" +
                java.net.URLEncoder.encode(k, "UTF-8")
            val conn = java.net.URL(u).openConnection() as java.net.HttpURLConnection
            conn.connectTimeout = 4000
            conn.readTimeout = 4000
            conn.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 " +
                    "(KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1",
            )
            val body = try {
                if (conn.responseCode !in 200..299) return@runCatching emptyList()
                conn.inputStream.bufferedReader().use { it.readText() }
            } finally {
                conn.disconnect()
            }
            parseSug(JSONObject(body))
        }.getOrDefault(emptyList())
        DebugLog.log("抖音搜索", "联想 免签 ${out2.size} 条 关键词=$k")
        return out2.take(limit)
    }

    /** sug 返回里词条字段各版本不一致：sug_list / data，content / word 都认 */
    private fun parseSug(tree: JSONObject?): List<String> {
        tree ?: return emptyList()
        val arr = tree.optJSONArray("sug_list")
            ?: tree.optJSONArray("data")
            ?: tree.optJSONArray("word_list")
            ?: return emptyList()
        val out = LinkedHashSet<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val w = o.optString("content").ifBlank {
                o.optString("word").ifBlank { o.optString("keyword") }
            }.trim()
            if (w.isNotBlank()) out.add(w)
            if (out.size >= 20) break
        }
        return out.toList()
    }

    /** 8802390 → 880.2万；45123 → 4.5万；893 → 893（跟官方 App 一样按万折） */
    private fun fansText(n: Long): String = when {
        n <= 0L -> ""
        n >= 100_000_000L -> {
            val v = n / 100_000_000.0
            (if (v >= 10) String.format("%.0f", v) else String.format("%.1f", v)) + "亿"
        }
        n >= 10_000L -> {
            val v = n / 10_000.0
            (if (v >= 100) String.format("%.0f", v) else String.format("%.1f", v)) + "万"
        }
        else -> n.toString()
    }

    /** 把搜索页上的人卡片读成结构：头像 / 昵称 / 粉丝数 / 抖音号 */
    private suspend fun readUserCards(web: WebView, limit: Int): List<DyUser> {
        val js = "(function(){var out=[];var seen={};" +
            "var as=document.querySelectorAll('a[href*=\"/user/\"]');" +
            "for(var i=0;i<as.length;i++){var a=as[i];" +
            "var t=(a.innerText||'').split('\\n').map(function(s){return s.trim()})" +
            ".filter(function(s){return s.length>0});if(t.length<1)continue;" +
            "var href=a.getAttribute('href')||'';if(!href||seen[href])continue;seen[href]=1;" +
            "var m=href.match(/\\/user\\/([^\\/?#]+)/);if(!m)continue;" +
            // 粉丝行有两种写法：「粉丝指数：18736663」和「粉丝 1873.6w」，还有一种是懒加载时的「粉丝 -」。
            // 这里只把数字/万 抠出来，抠不到就留空（以前把整行「粉丝 -」当数字塞进界面，显示成「粉丝 -」）
            "var fans='';var did='';for(var k=0;k<t.length;k++){var x=t[k];" +
            "if(!fans&&x.indexOf('粉丝')>=0){var f=x.replace(/^.*粉丝(指数)?[：:]?/,'').trim();" +
            "if(/^[0-9.]+\\s*[wW万]?$/.test(f))fans='粉丝指数：'+f; else if(/^[0-9.]+[亿]/.test(f))fans='粉丝指数：'+f}" +
            "if(!did&&x.indexOf('抖音号')>=0){did=x.replace(/^.*抖音号[：:]?/,'').trim()}}" +
            "var img=a.querySelector('img');" +
            "out.push({n:t[0],f:fans,d:did,a:(img?img.src:''),u:m[1]});}" +
            "return JSON.stringify(out.slice(0," + limit + "))})()"
        val raw = DouyinSign.eval(web, js)
        val arr = runCatching { org.json.JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = ArrayList<DyUser>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.optString("n").trim()
            val sec = o.optString("u").trim()
            if (name.isBlank() || sec.isBlank()) continue
            out.add(
                DyUser(
                    name = name,
                    avatar = o.optString("a"),
                    fans = o.optString("f"),
                    douyinId = o.optString("d"),
                    secUid = sec,
                ),
            )
        }
        return out
    }

    /**
     * 搜索「用户」的接口路：在签名页里用 XHR 打 `/aweme/v1/web/discover/search/`
     * （search_channel=aweme_user_web 就是人）。页面 SDK 会给它签 a_bogus。
     * 返回结构随版本变，这里不认死路径：递归找「同时有 sec_uid 和 nickname」的对象。
     */
    private suspend fun searchUsersApi(web: WebView, keyword: String, limit: Int): List<DyUser> {
        // 顺序有讲究：discover/search 那个口子回的是 664 字节空壳（风控），先打综合搜索。
        // 综合搜索这一包在日志里是能拿到 2MB 真数据的，人的卡片就混在里面。
        // 参数用和综合搜索**完全同一套**（baseParams + msToken/verifyFp/webid/uifid），
        // 只把 search_channel 换成 aweme_user_web —— 以前自己拼那几个参数，服务端一律回空
        val tries = listOf(
            "/aweme/v1/web/general/search/single/" to "aweme_user_web",
            "/aweme/v1/web/general/search/single/" to "aweme_general",
            "/aweme/v1/web/discover/search/" to "aweme_user_web",
        )
        for ((path, channel) in tries) {
            val ps = searchParams(web, keyword, 0, limit.coerceAtMost(20), videoOnly = false)
            ps["search_channel"] = channel
            val body = runCatching { DouyinSign.xhr(web, path, ps, 12_000) }.getOrNull() ?: continue
            if (body.isBlank() || body.trimStart().startsWith("<")) continue
            val tree = runCatching { org.json.JSONObject(body) }.getOrNull() ?: continue
            val found = ArrayList<DyUser>()
            collectUsers(tree, found, limit)
            DebugLog.log("DYAPI", "搜索用户接口 $channel 字节=${body.length} 拿到=${found.size} 个")
            if (found.isNotEmpty()) return found.distinctBy { it.secUid }
        }
        return emptyList()
    }

    /** 递归扫一遍 JSON：有 sec_uid + nickname 的对象就当一个人 */
    private fun collectUsers(node: Any?, out: MutableList<DyUser>, limit: Int) {
        if (out.size >= limit) return
        when (node) {
            is org.json.JSONObject -> {
                val sec = node.optJSONObject("user_info")?.optString("sec_uid")
                    ?: node.optString("sec_uid")
                val nick = node.optJSONObject("user_info")?.optString("nickname")
                    ?: node.optString("nickname")
                if (!sec.isNullOrBlank() && !nick.isNullOrBlank()) {
                    val ui = node.optJSONObject("user_info") ?: node
                    val av = ui.optJSONObject("avatar_thumb")?.optJSONArray("url_list")
                        ?.optString(0).orEmpty()
                    val fans = ui.optLong("follower_count", 0L)
                        .takeIf { it > 0 } ?: ui.optLong("mplatform_followers_count", 0L)
                    val did = ui.optString("unique_id").ifBlank {
                        ui.optString("short_id")
                    }.let { if (it == "0") "" else it }
                    out.add(
                        DyUser(
                            name = nick.trim(),
                            avatar = av,
                            fans = fansText(fans).let { if (it.isBlank()) "" else "粉丝指数：$it" },
                            douyinId = if (did.isBlank()) "" else "抖音号：$did",
                            secUid = sec,
                        ),
                    )
                    return
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    if (out.size >= limit) return
                    collectUsers(node.opt(keys.next()), out, limit)
                }
            }
            is org.json.JSONArray -> {
                for (i in 0 until node.length()) {
                    if (out.size >= limit) return
                    collectUsers(node.opt(i), out, limit)
                }
            }
        }
    }

    /**
     * 真去抖音收藏/取消收藏一条。成功返回 true，没开放/失败返回 false。
     * 走页面 POST（页面 SDK 现签），参数就是 item_ids + 动作。
     */
    suspend fun setCollect(web: WebView, awemeId: String, want: Boolean): String {
        val ms = DouyinSign.msToken(web)
        val body = buildString {
            append("aweme_id=").append(awemeId)
            append("&item_id=").append(awemeId)
            append("&action=").append(if (want) 1 else 0)
            append("&collect_action=").append(if (want) 1 else 0)
            append("&type=").append(if (want) 1 else 0)
        }
        // 查询串只留公共参数（签名只覆盖查询串）：msToken 放这里，页面 SDK 才认得这次请求
        val q = linkedMapOf(
            "device_platform" to "webapp",
            "aid" to "6383",
            "channel" to "channel_pc_web",
            "aweme_id" to awemeId,
            "item_id" to awemeId,
            "action" to (if (want) "1" else "0"),
            "msToken" to ms,
        )
        // ① 先试接口（快）：两个候选口子，任一 status_code=0 就算真成了
        for (p in listOf("/aweme/v1/web/commit/item/collect/", "/aweme/v1/web/aweme/collect/")) {
            val text = DouyinSign.xhrPost(web, p, q, body, 8_000) ?: continue
            DebugLog.log("DYAPI", "收藏写 $p aweme=$awemeId want=$want 返回=${text.take(160)}")
            if (text.isBlank()) continue
            val ok = runCatching {
                JSONObject(text).optInt("status_code", -1) == 0
            }.getOrDefault(false)
            if (ok) return "API"
        }
        // ② 接口被拒：直接去官方页面点那颗收藏按钮（请求由页面自己发，签不过的问题不存在）。
        // 24.42：这条以前必挂 —— 签名页只有 1px 宽，页面上那颗按钮根本量不出坐标、点不上。
        val r = runCatching { DouyinSign.collectByClick(web, awemeId, want) }.getOrDefault("ERR")
        return if (r == "OK") "CLICK" else "FAIL:$r"
    }

    /**
     * ★ 24.60：真去抖音关注/取关。以前点加号只记在本机（followedLocal），
     * 官方 App 里当然查不到。
     * ① 先打 commit/follow/user 接口（页面 SDK 现签）；② 被拒就去他的主页点「关注」按钮。
     * 返回 "API" / "CLICK" / "FAIL:原因"。
     */
    suspend fun setFollow(web: WebView, secUid: String, userId: String, want: Boolean): String {
        val sec = secUid.trim()
        if (sec.isBlank() && userId.isBlank()) return "FAIL:NOSEC"
        val ms = DouyinSign.msToken(web)
        // 官方 web 端关注：查询串带 user_id / sec_user_id / type，body 只放动作
        val q = linkedMapOf(
            "device_platform" to "webapp",
            "aid" to "6383",
            "channel" to "channel_pc_web",
            "type" to (if (want) "1" else "0"),
            "user_id" to userId,
            "sec_user_id" to sec,
            "from" to "0",
            "from_pre" to "0",
            "from_status" to "0",
            "msToken" to ms,
        )
        val body = buildString {
            append("type=").append(if (want) 1 else 0)
            if (userId.isNotBlank()) append("&user_id=").append(userId)
            if (sec.isNotBlank()) append("&sec_user_id=").append(sec)
            append("&action=").append(if (want) 1 else 0)
        }
        for (p in listOf(
            "/aweme/v1/web/commit/follow/user/",
            "/aweme/v1/web/relation/follow/",
        )) {
            val text = DouyinSign.xhrPost(web, p, q, body, 8_000) ?: continue
            DebugLog.log("DYAPI", "关注写 $p sec=$sec want=$want 返回=${text.take(160)}")
            if (text.isBlank()) continue
            val ok = runCatching {
                val o = JSONObject(text)
                if (o.optInt("status_code", -1) != 0) return@runCatching false
                // 关注成功时接口回 follow_status=1（已关注）；取关回 0
                val fs = o.optInt("follow_status", -1)
                if (fs >= 0) (fs != 0) == want else true
            }.getOrDefault(false)
            if (ok) return "API"
        }
        // 接口不通：去主页点那颗「关注」（请求由页面自己发，签名不用我们操心）
        val r = runCatching { DouyinSign.followByClick(web, sec, want) }.getOrDefault("ERR")
        return if (r == "OK") "CLICK" else "FAIL:$r"
    }

    /** 评论区 */
    suspend fun comments(web: WebView, awemeId: String, cursor: Int = 0, count: Int = 20): CommentPage {
        val params = baseParams(cursor, count)
        params["aweme_id"] = awemeId
        params["item_id"] = awemeId
        val tree = get(web, "/aweme/v1/web/comment/list/", params)
        val arr = tree.optJSONArray("comments") ?: return CommentPage(emptyList(), cursor, false)
        val list = buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(parseComment(o, "c$i", cursor))
            }
        }
        return CommentPage(
            list = list,
            cursor = tree.optInt("cursor", cursor + arr.length()),
            hasMore = tree.optInt("has_more", 0) == 1,
        )
    }

    /**
     * 发一条评论 / 回复某一条评论（24.42 新补）。
     *
     * 以前这个项目**只有读评论，根本没有写评论的入口和接口** —— 用户说的
     * 「评论功能还没搞好」，根子就在这里：连输入框都没有。
     *
     * 这里两条路：①页面里的 XHR POST（页面自己的 SDK 现签，参数照网页版
     * comment/publish 那一份）；②接口不认就真去页面上发（聚焦输入框、插字、点发送）。
     * 两条都失败就抛出来，交给界面明说，不再假成功。
     */
    // ★ 24.69：自己（当前登录账号）的头像/昵称。
    // 以前本地插入的那条评论 avatar 写死 ""，FeedImage 渲染出来就是一个白圆 ——
    // 用户截图里圈出的那个「白圈」。抖音的 web 页面在评论区/顶栏会画出自己的头像，
    // 面板一打开就顺手扒一次存盘，之后都用这个（拿不到时 UI 退化成字母圆，不再画白圈）。
    @Volatile
    private var dyMeAvatar: String? = null

    @Volatile
    private var dyMeName: String? = null

    @Volatile
    private var dyMeFixed = false

    /**
     * ★ 25.49.4：一次性清掉被写错的「我的资料」。
     * 之前进到**别人**的 /user/ 页时，把人家的昵称/抖音号/粉丝数写成了自己那份，
     * 消息页顶上就变成了对方（用户截图：顶着 up 和 PRETTY_XiaoXia）。
     * 这里升上来先清空一次，等真的在自己主页（/user/self）扒到再填回去。
     */
    private fun fixMeOnce() {
        if (dyMeFixed) return
        dyMeFixed = true
        runCatching {
            if (Prefs.str("dy_me_fix_2554", "") == "1") return@runCatching
            Prefs.put("dy_me_fix_2554", "1")
            Prefs.put("dy_my_name", "")
            Prefs.put("dy_my_avatar", "")
            Prefs.put("dy_my_like", "")
            Prefs.put("dy_my_follow", "")
            Prefs.put("dy_my_fans", "")
            Prefs.put("dy_my_uid", "")
            Prefs.flush()
            dyMeName = ""
            dyMeAvatar = ""
            dyMeLike = ""
            dyMeFollow = ""
            dyMeFans = ""
            dyMeUid = ""
            meRev.value += 1
            DebugLog.log("CM", "我的资料 清掉被写错的那份（25.49.4）")
        }
    }

    fun myAvatar(): String {
        fixMeOnce()
        dyMeAvatar?.let { return it }
        val v = runCatching { Prefs.str("dy_my_avatar", "") }.getOrDefault("")
        dyMeAvatar = v
        return v
    }

    fun myName(): String {
        fixMeOnce()
        dyMeName?.let { return it }
        val v = runCatching { Prefs.str("dy_my_name", "") }.getOrDefault("")
        dyMeName = v
        return v
    }

    /** 从抖音页面 DOM 里尽量扒一次自己的头像/昵称；拿到就存盘，拿不到就保持原样 */
    suspend fun refreshMe(web: WebView) {
        val js = "(function(){try{" +
            "var pick=null;" +
            "var sels=['[data-e2e=\"live-avatar\"]','[data-e2e=\"user-avatar\"]'," +
            "'[class*=\"avatar\"] img','img[class*=\"avatar\"]'," +
            "'img[src*=\"aweme-avatar\"]','header img'];" +
            "for(var i=0;i<sels.length&&!pick;i++){var a=document.querySelectorAll(sels[i]);" +
            "for(var j=0;j<a.length;j++){var e=a[j];if(!e||!e.getBoundingClientRect)continue;" +
            "var r=e.getBoundingClientRect();if(r.width<18||r.width>96)continue;" +
            "var im=(e.tagName==='IMG')?e:e.querySelector('img');if(!im)continue;" +
            "var src=im.src||im.getAttribute('src')||'';" +
            "if(!src||src.indexOf('data:')===0||src.indexOf('blob:')===0)continue;" +
            "if(src.indexOf('http')!==0&&src.indexOf('//')!==0)continue;" +
            // 只看上半屏：评论区里别人的头像是最大的误抓来源
            "if(r.top>window.innerHeight*0.4)continue;" +
            "pick=src;break}}" +
            "var nm='';" +
            "var n=document.querySelector('[data-e2e=\"user-name\"],[class*=\"nickname\"],[class*=\"user-name\"]');" +
            "if(n)nm=String(n.innerText||n.textContent||'').replace(/\\s+/g,'').slice(0,16);" +
            "return JSON.stringify({a:pick||'',n:nm})}catch(e){return '{}'}})()"
        val raw = runCatching { DouyinSign.unquote(DouyinSign.eval(web, js)) }.getOrDefault("{}")
        val o = runCatching { JSONObject(raw) }.getOrNull() ?: return
        val a = o.optString("a").takeIf { it.startsWith("http") || it.startsWith("//") }
        val n = o.optString("n").trim()
        if (!a.isNullOrBlank()) {
            dyMeAvatar = if (a.startsWith("//")) "https:$a" else a
            runCatching {
                Prefs.put("dy_my_avatar", dyMeAvatar ?: "")
                Prefs.flush()
            }
        }
        if (n.isNotBlank()) {
            dyMeName = n
            runCatching {
                Prefs.put("dy_my_name", n)
                Prefs.flush()
            }
        }
        DebugLog.log("CM", "我的资料 头像=${if (a.isNullOrBlank()) "没抓到" else "OK"} 名字=$n")
    }

    // ★ 24.72：「我的」页顶上那排数字（获赞 / 关注 / 粉丝），加上抖音号。
    // 只在官方 /user/self 页上扒（那页头上就有这四个东西），扒到存盘，
    // 下次打开 App 没网也有东西摆着，不再是「—」
    @Volatile
    private var dyMeLike: String? = null

    @Volatile
    private var dyMeFollow: String? = null

    @Volatile
    private var dyMeFans: String? = null

    @Volatile
    private var dyMeUid: String? = null

    /** 资料更新计数：界面上读它做 key，扒到新的一份就重组 */
    val meRev = androidx.compose.runtime.mutableIntStateOf(0)

    fun myLike(): String {
        fixMeOnce()
        dyMeLike?.let { return it }
        val v = runCatching { Prefs.str("dy_my_like", "") }.getOrDefault("")
        dyMeLike = v
        return v
    }

    fun myFollow(): String {
        fixMeOnce()
        dyMeFollow?.let { return it }
        val v = runCatching { Prefs.str("dy_my_follow", "") }.getOrDefault("")
        dyMeFollow = v
        return v
    }

    fun myFans(): String {
        fixMeOnce()
        dyMeFans?.let { return it }
        val v = runCatching { Prefs.str("dy_my_fans", "") }.getOrDefault("")
        dyMeFans = v
        return v
    }

    fun myUid(): String {
        fixMeOnce()
        dyMeUid?.let { return it }
        val v = runCatching { Prefs.str("dy_my_uid", "") }.getOrDefault("")
        dyMeUid = v
        return v
    }

    /**
     * ★ 24.72：在官方 /user/self 页上扒一次自己的资料头。
     * 那页的结构是「数字 / 文字」并排（1609 获赞、844 关注、164 粉丝），
     * 所以按「文字找到叶子节点，再往父级里找那个纯数字」来取；抖音号直接从正文正则捞。
     * 一次 eval，几十毫秒，跟列表加载同一趟做完，不额外等。
     */
    suspend fun refreshMyHead(web: WebView) {
        val js = "(function(){try{" +
            "var href=String(location.href||'');" +
            "var body=document.body?String(document.body.innerText||''):'';" +
            // 只在个人主页上扒：别的页面（视频页、搜索页）头上也有一堆数字，扒错了就是别人的
            "if(href.indexOf('/user/')<0)return '{}';" +
            // ★ 25.49.4：这里是**别人**的主页也满足 /user/ —— 之前进谁的资料页，就把谁的名字、抖音号、
            // 粉丝数写成了「我的」（用户截图里顶上变成了 up / PRETTY_XiaoXia）。
            // 只认自己：URL 是 /user/self，或者页面上有「编辑资料」。
            "if(!(/\\/user\\/self/.test(href)||body.indexOf('编辑资料')>=0))return '{}';" +
            "var out={l:'',f:'',n:'',uid:'',name:'',av:''};" +
            "var M={'获赞':'l','关注':'f','粉丝':'n','互关':'f'};" +
            "var all=document.querySelectorAll('div,span,p,li,em,strong');" +
            "for(var i=0;i<all.length;i++){var e=all[i];" +
            "if(e.children&&e.children.length>0)continue;" +
            "var t=String(e.innerText||'').replace(/\\s+/g,'');" +
            "var k=M[t];if(!k||out[k])continue;" +
            "var p=e.parentElement;" +
            "for(var d=0;d<3&&p;d++){var ks=p.children||[];" +
            "for(var j=0;j<ks.length;j++){var c=ks[j];" +
            "if(c===e)continue; if(c.contains&&c.contains(e))continue;" +
            "var v=String(c.innerText||'').replace(/\\s+/g,'');" +
            "if(/^[0-9][0-9.,]*[万亿wW]?$/.test(v)){out[k]=v;break}}" +
            "if(out[k])break;p=p.parentElement}}" +
            "var m=body.match(/抖音号[：:]\\s*([0-9A-Za-z_.\\-]{4,24})/);if(m)out.uid=m[1];" +
            "var h=document.querySelector('h1');" +
            "if(h)out.name=String(h.innerText||'').replace(/\\s+/g,'').slice(0,20);" +
            "var best='',bw=0,im=document.querySelectorAll('img[src*=\"aweme-avatar\"],img[class*=\"avatar\"]');" +
            "for(var q=0;q<im.length;q++){var r0=im[q].getBoundingClientRect();" +
            "if(r0.width>bw&&r0.top<window.innerHeight*0.45){bw=r0.width;best=im[q].src||''}}" +
            "if(best&&best.indexOf('http')===0)out.av=best;" +
            "return JSON.stringify(out)}catch(e){return '{}'}})()"
        val raw = runCatching { DouyinSign.unquote(DouyinSign.eval(web, js)) }.getOrDefault("{}")
        val o = runCatching { JSONObject(raw) }.getOrNull() ?: return
        var hit = false
        fun put(k: String, v: String, set: (String) -> Unit) {
            if (v.isBlank()) return
            set(v)
            runCatching {
                Prefs.put(k, v)
                Prefs.flush()
            }
            hit = true
        }
        put("dy_my_like", o.optString("l").trim()) { dyMeLike = it }
        put("dy_my_follow", o.optString("f").trim()) { dyMeFollow = it }
        put("dy_my_fans", o.optString("n").trim()) { dyMeFans = it }
        put("dy_my_uid", o.optString("uid").trim()) { dyMeUid = it }
        put("dy_my_name", o.optString("name").trim()) { dyMeName = it }
        runCatching { o.optString("av").trim() }.getOrNull()?.takeIf { it.startsWith("http") }
            ?.let { a ->
                dyMeAvatar = a
                runCatching {
                    Prefs.put("dy_my_avatar", a)
                    Prefs.flush()
                }
                hit = true
            }
        if (hit) meRev.value += 1
        DebugLog.log(
            "CM",
            "我的资料 获赞=${myLike()} 关注=${myFollow()} 粉丝=${myFans()} 抖音号=${myUid()}",
        )
    }

    /** ★ 24.80：把面板用过的「[表情名]」兑成 Unicode 表情；认不出来的原样留着 */
    private val dyEmojiRe = Regex("\\[([^\\[\\]]{1,6})]")

    private fun dyEmojiToUnicode(s: String): String {
        if (s.indexOf('[') < 0) return s
        return dyEmojiRe.replace(s) { m ->
            com.lihuan.bili.ui.home.DouyinEmoji.of(m.groupValues[1]) ?: m.value
        }
    }

    /**
     * ★ 25.63.47：发评论前把「空白文档」换成真页面。
     *
     * 判据：`document.scripts.length > 0` 且 host 是 douyin.com。我们自己
     * `loadDataWithBaseURL(BASE, BLANK_HTML)` 出来的文档脚本数是 0，一定会被认出来；
     * 真页面（首页/视频页）脚本几十上百个。
     *
     * 顺序：先开这条视频的网页版（Referer 也对得上），它 404 落到 /jingxuan 就退首页。
     * 两次都失败就算了 —— 上层还有页面直发/接口兜底，别在这儿卡死。
     */
    private suspend fun ensureRealPageForPublish(web: WebView, awemeId: String) {
        suspend fun scripts(): Int = runCatching {
            DouyinSign.unquote(DouyinSign.eval(web, "(document.scripts?document.scripts.length:0)+''"))
        }.getOrDefault("0").toIntOrNull() ?: 0
        val host = runCatching { DouyinSign.unquote(DouyinSign.eval(web, "location.host")) }
            .getOrDefault("")
        if (scripts() > 0 && host.contains("douyin.com")) return
        DebugLog.log("CM", "发评论前页面是空白文档（脚本=${scripts()} host=$host），先开真页面")
        var ok = runCatching {
            DouyinSign.navigate(web, "https://www.douyin.com/video/$awemeId", 12_000)
        }.getOrDefault(false)
        val path = runCatching { DouyinSign.unquote(DouyinSign.eval(web, "location.pathname")) }
            .getOrDefault("")
        if (!ok || !path.contains("/video/$awemeId") || scripts() <= 0) {
            DebugLog.log("CM", "视频页没停住（ok=$ok path=$path），改开首页")
            ok = runCatching { DouyinSign.navigate(web, "https://www.douyin.com/", 14_000) }
                .getOrDefault(false)
        }
        DebugLog.log("CM", "发评论前真页准备 ok=$ok 脚本=${scripts()}")
    }

    suspend fun publishComment(
        web: WebView,
        awemeId: String,
        text: String,
        replyTo: Comment? = null,
        awemeType: Int = 0,
        /** ★ 24.68：带一张图发（base64 原始字节，不含 data: 前缀）。只有图没字也允许 */
        imageB64: String = "",
        imageMime: String = "image/jpeg",
        /** ★ 24.69：自己那条本地评论用的头像/昵称（评论面板打开时从页面扒到的） */
        myAvatar: String = "",
        myName: String = "我",
    ): Comment {
        // ★ 24.80：表情先兑成 Unicode 再发。
        // 「[捂脸]」这种写法是我们自己的表情面板用的 token —— 页面直发时它是被当普通字
        // 塞进编辑器的，抖音服务端不认这个 token（不带 text_extra 就是一个方括号字符串），
        // 结果是本地看着发出去了、官方 App 里查不到。换成 😄🤦 这类真字符，任何一端都能正常存、正常显示。
        val bodyText = dyEmojiToUnicode(text.trim())
        if (bodyText.isEmpty() && imageB64.isEmpty()) throw ApiError("说点什么再发")
        if (!DouyinSign.loggedIn()) throw NeedLogin("发评论要先登录抖音")
        if (Dy2Api.authDead) throw NeedLogin("抖音登录已失效，请重新登录后再发评论")
        DebugLog.log(
            "CM",
            "发评论开始 aweme=$awemeId 文本=${bodyText.length}字 带图=${imageB64.isNotEmpty()} " +
                "回复=${replyTo?.id.orEmpty()}/${replyTo?.replyTo.orEmpty()} pub页=${DouyinSign.pubWeb != null}",
        )
        // ★ 24.49：整段发评论都在**专用页**上跑。以前用的是楼中楼那只页：
        // 这里一 navigate 就把正在展开的楼中楼打断（用户说的「刚刚还能出几条」），
        // 而它自己又抢不到 pageLock，页面直发永远轮不上。两只页 cookie 共用，互不干扰。
        val pw = DouyinSign.pubWeb ?: web
        // ★ 25.63.47：空白文档里发不出评论，必须先把这只页换成真页面。
        //   25.63.44 加了「DOM 用完立刻退回空白文档」省流量之后，发评论页经常停在我们自己
        //   loadDataWithBaseURL 出来的空白文档上：里面没有一行站点 JS，secsdk 的
        //   x-secsdk-web-signature 根本算不出来 → Argus 直接 403；
        //   退一步的无签名通道又被服务端回 code=8，界面就弹「登录已失效」。
        //   真页面（视频页优先，404 就退首页）自带官方风控运行时，写请求才有戏。
        runCatching { ensureRealPageForPublish(pw, awemeId) }
            .onFailure { DebugLog.log("CM", "发评论前真页准备异常 ${it.javaClass.simpleName}") }
        // ★ 24.69：**直接页面直发**。接口那条路（先导航 16 秒 → 等正文 8 秒 → 试写接口）
        // 实测每次都回 status_code=5，白等十几秒才落到页面直发 —— 用户说的
        // 「发一条评论要等十几秒」就是这两段导航叠出来的。现在页面先发，页面发不出去
        // 才回头试一次接口（原来那个兜底逻辑原样保留在后面）。
        // ★ 25.63.28：楼中楼回复绝不能走「页面输入框回车」—— publishByPage 压根没有
        //   回复参数，回车发出去的是一条一级评论（本地把它插在楼中楼里像回复，
        //   重开就没了；官方端评论数 +1，点进那条评论下面却没有）。
        //   回复改走「页面同款发布请求」：套用上次成功发布存下来的 query/body 模板，
        //   换上 reply_id / reply_to_reply_id，用页面里的 DYSign 重签 a_bogus 再发；
        //   发完到楼中楼接口核验这个 cid 是否真的挂在了目标评论下面。
        val isReply = replyTo != null && replyTo.id.isNotBlank() && replyTo.id != "0"
        if (isReply) {
            if (imageB64.isNotEmpty()) throw ApiError("楼中楼回复暂不支持带图")
            val parentCid = replyTo!!.id
            val subCid = replyTo.replyTo.ifBlank { "0" }
            val rp = runCatching { publishReplyByTemplate(pw, awemeId, bodyText, parentCid, subCid) }
                .onFailure {
                    DebugLog.log("CM", "楼中楼回复 模板通道异常 ${it.javaClass.simpleName}: ${it.message?.take(60)}")
                }
                .getOrNull()
            if (rp != null) {
                // ★ 25.63.29：核验改成后台做（同步核验要再等 2~3 秒，用户体感就是「发一条等十秒」）。
                //   只要抖音回包 code=0 且有 cid 就先算发出去，本机暂存这条回复，
                //   楼中楼列表里能一直看到它；后台核验只写日志。
                if (rp.id.isNotBlank()) {
                    runCatching { DyCache.putMyComment(awemeId, parentCid, rp) }
                    DouyinWork.scope.launch {
                        val vis = runCatching { verifyReplyVisible(pw, awemeId, parentCid, rp.id) }.getOrNull()
                        DebugLog.log(
                            "CM",
                            "楼中楼回复 后台核验 cid=${rp.id} 结果=" +
                                when (vis) { true -> "已出现在楼中楼"; false -> "楼中楼里没有"; null -> "核验不了" },
                        )
                    }
                }
                return rp
            }
            if (Dy2Api.authDead) throw NeedLogin("抖音登录已失效，请重新登录后再回复")
            DebugLog.log("CM", "楼中楼回复 模板通道没成，试页面 fetch")
            val rf = runCatching { publishReplyByPageFetch(pw, awemeId, bodyText, parentCid, subCid) }
                .onFailure { DebugLog.log("CM", "楼中楼回复 页面fetch异常 ${it.javaClass.simpleName}: ${it.message?.take(60)}") }
                .getOrNull()
            if (rf != null && rf.id.isNotBlank()) {
                runCatching { DyCache.putMyComment(awemeId, parentCid, rf) }
                DouyinWork.scope.launch {
                    val vis = runCatching { verifyReplyVisible(pw, awemeId, parentCid, rf.id) }.getOrNull()
                    DebugLog.log(
                        "CM",
                        "楼中楼回复 后台核验(页fetch) cid=${rf.id} 结果=" +
                            when (vis) { true -> "已出现在楼中楼"; false -> "楼中楼里没有"; null -> "核验不了" },
                    )
                }
                return rf
            }
            DebugLog.log("CM", "楼中楼回复 页面fetch没成，落回签名接口")
        }
        // ★ 25.63.32：一级纯文字评论先试模板直发：不加载视频页、几秒内就回包
        if (!isReply && imageB64.isEmpty()) {
            val quick = runCatching { publishTopByTemplate(pw, awemeId, bodyText) }
                .onFailure { DebugLog.log("CM", "发评论 模板直发异常 ${it.javaClass.simpleName}: ${it.message?.take(60)}") }
                .getOrNull()
            if (quick != null && quick.id.isNotBlank()) {
                val cid = quick.id
                runCatching { DyCache.putMyComment(awemeId, "", quick) }
                DouyinWork.scope.launch {
                    val vis = runCatching { verifyCommentVisible(pw, awemeId, cid) }.getOrNull()
                    DebugLog.log(
                        "CM",
                        "发评论 后台核验(模板) cid=$cid 结果=" +
                            when (vis) { true -> "已出现"; false -> "列表暂未出现(本地暂存兜底)"; null -> "核验不了" },
                    )
                }
                return quick
            }
            if (Dy2Api.authDead) throw NeedLogin("抖音登录已失效，请重新登录后再发评论")
            DebugLog.log("CM", "发评论 模板直发没成，走页面直发")
        }
        if (Dy2Api.authDead) throw NeedLogin("抖音登录已失效，请重新登录后再发评论")
        val pageFirst = if (isReply) false
        else runCatching { publishByPage(pw, awemeId, bodyText, imageB64, imageMime) }
            .onFailure { DebugLog.log("CM", "发评论 页面直发异常：${it.javaClass.simpleName} ${it.message?.take(80)}") }
            .getOrDefault(false)
        if (pageFirst) {
            DebugLog.log("CM", "发评论 页面直发成功（跳过接口）cid=$lastPubCid")
            // ★ 25.63.29：以前这里同步回头拉三次评论列表核验（2~3 秒），用户体感「发条评论要等十秒」。
            //   现在只要回包 code=0 且有 cid 就立刻返回；核验挪到后台只写日志。
            //   同时把这条评论记进本机暂存（DyCache），评论区重开时即使服务端列表暂时没它，
            //   也会合并显示在第一条；等服务端列表里出现同 cid 再自动摘掉暂存。
            val parsed = runCatching {
                JSONObject(lastPubRaw).optJSONObject("comment")?.let {
                    parseComment(it, "mine", 0, withReplies = false)
                }
            }.getOrNull() ?: Comment(
                id = lastPubCid.ifBlank { "local-" + System.currentTimeMillis() },
                user = myName.ifBlank { "我" },
                avatar = myAvatar,
                text = bodyText,
                likes = "0",
                createdAt = System.currentTimeMillis(),
            )
            val cid = parsed.id
            if (cid.isNotBlank() && !cid.startsWith("local-")) {
                runCatching { DyCache.putMyComment(awemeId, "", parsed) }
                DouyinWork.scope.launch {
                    val vis = runCatching { verifyCommentVisible(pw, awemeId, cid) }.getOrNull()
                    DebugLog.log(
                        "CM",
                        "发评论 后台核验 cid=$cid 结果=" +
                            when (vis) { true -> "已出现"; false -> "列表暂未出现(本地暂存兜底)"; null -> "核验不了" },
                    )
                }
            }
            return parsed
        }
        if (Dy2Api.authDead) throw NeedLogin("抖音登录已失效，请重新登录后再发评论")
        DebugLog.log("CM", "发评论 页面直发没成，回头试接口")
        if (imageB64.isNotEmpty()) {
            // ★ 24.80：带图的评论只有「页面直发」这一条路（图得由页面自己上传才拿到官方的 uri）。
            // 以前这里继续往下走纯文字接口：图丢了、字发出去了，本地还当成成功 ——
            // 用户去官方 App 一看，图根本没有。现在如实失败，别再假装发成功。
            throw ApiError("图片评论没发出去：抖音页面没接住这张图，换张小一点的再试")
        }
        val replyId = replyTo?.id?.takeIf { it.isNotBlank() } ?: "0"
        // 回复楼中楼里的某一条：reply_to_reply_id 指到那一条，reply_id 仍是它所属的主评论
        val subId = replyTo?.replyTo?.takeIf { it.isNotBlank() } ?: "0"
        // ★ 24.43：参数必须放**查询串**。抖音这套 web 接口（包括 publish）服务端是从
        // query 里读参数的，body 只是附带；24.42 只把 aweme_id 放 query、text 放 body，
        // 结果 status_code=5（参数不对）—— 日志里那条 200 + 90 字节的返回就是它。
        // 24.45：补上真实网页发评论时会带的那几样东西 —— 基础参数（verifyFp/fp/webid/uifid）
        // 和 header 里的 x-secsdk-csrf-token。之前一个都不带，服务端认出「不是页面自己发的」
        // 就直接回 status_code=5（200 + 90 字节那种空壳返回）
        val fp = runCatching { DouyinSign.verifyFp(pw) }.getOrDefault("")
        val wid = runCatching { DouyinSign.webId(pw) }.getOrDefault("")
        val uif = runCatching { DouyinSign.uifid(pw) }.getOrDefault("")
        // ★ 24.46：先站到这条视频页上（referer 变成 /video/<id>），再把页面**真实**的指纹捞出来。
        // 24.45 把 CSRF 和 verifyFp 都补齐了，返回还是 90 字节 code=5 —— 说明问题不在凭据，
        // 而在指纹：我们手写死 browser_platform=Win32、os_name=Windows，没有 screen_width /
        // cpu_core_num / device_memory / downlink，而页面真实发的是 Linux armv81 那一整套，
        // 风控一比就知道不是这台机器发的。
        // ★ 24.47：24.46 直接把页面那串 query 整串抄过来发，结果 **10 秒超时、一个字都没回**。
        // 那串是「读评论」的请求，字段组合放到写接口上过不了网关（连接被挂住）。
        // 现在改成：业务参数仍然自己写（24.45 那套至少能拿到 200+90B 的回应），
        // 只把指纹类的字段按页面真实值逐项覆盖 —— 既保住报文形状，又消掉指纹差。
        // ★ 24.51：接口这条路实测每次都是 code=5，却要先白等「导航 16 秒 + 等正文 8 秒 +
        // 等返回 10 秒」才落到页面直发 —— 用户体感就是点了发送干等半分钟。
        // 连拒两次就记住，后面直接走页面，不再陪接口耗时间。
        // ★ 24.62：那个「连拒两次」的计数是**没签名**那一版的结论 —— 现在补了 a_bogus，
        // 换一个新 key 从头算，别让旧标记把新路直接掐掉
        // ★ 24.65：这个「先导航」搬到了 apiBad 判断**之后**（原位置在上面）。
        // 24.64 日志里是「47.6 开始 → 49.8 详情页才就绪」——那 2.2 秒是这段导航，
        // 可紧接着页面直发自己还要再导航一次，等于同一条视频页白导两遍
        val apiBad = runCatching { Prefs.str("dy_pub_api_bad_v3", "0").toIntOrNull() ?: 0 }.getOrDefault(0)
        if (apiBad >= 2) {
            // ★ 24.69：页面直发在开头已经试过一轮了，这里不再陪它重跑一遍
            DebugLog.log("CM", "发评论 接口路已连续失败 $apiBad 次，跳过，直接报页面没发出去")
            throw ApiError("评论没发出去：页面那边没找到输入框（可到「更多→查看日志」看 CM 行）")
        }
        val navOk = runCatching {
            DouyinSign.navigate(pw, "https://www.douyin.com/video/$awemeId", 16_000)
        }.getOrDefault(false)
        if (navOk) runCatching { DouyinSign.awaitDetailBody(pw, 1200, 8_000) }
        val fpBase = runCatching { DouyinSign.pageApiQuery(pw) }.getOrDefault(emptyMap())
        DebugLog.log("CM", "发评论 指纹底子=${fpBase.size}个 导航=$navOk")
        val params = linkedMapOf(
            "device_platform" to "webapp",
            "aid" to "6383",
            "channel" to "channel_pc_web",
            "pc_client_type" to "1",
            "version_code" to "170400",
            "version_name" to "17.4.0",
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
        )
        // 指纹类字段：页面怎么发我们就怎么发（只覆盖这十来个，别的一概不动）
        for (k in listOf(
            "pc_libra_divert", "support_h265", "support_dash", "cpu_core_num", "device_memory",
            "downlink", "effective_type", "round_trip_time", "screen_width", "screen_height",
            "browser_platform", "browser_name", "browser_version", "engine_name", "engine_version",
            "os_name", "os_version", "platform", "browser_language", "update_version_code",
            "webid", "uifid", "verifyFp", "fp", "msToken",
        )) {
            fpBase[k]?.takeIf { it.isNotBlank() }?.let { params[k] = it }
        }
        params["aweme_id"] = awemeId
        params["item_id"] = awemeId
        params["text"] = bodyText
        params["text_extra"] = "[]"
        params["type"] = "1"
        params["comment_type"] = "0"
        params["reply_id"] = replyId
        params["reply_to_reply_id"] = subId
        params["aweme_type"] = awemeType.toString()
        params["is_comment"] = "1"
        params["sync_to_toutiao"] = "0"
        params["channel_id"] = "0"
        params["sticker_id"] = ""
        params["city"] = ""
        // ★ 24.63：msToken 一律现取。24.62 复制的还是页面 query 里那份，
        // 它和这次请求的 a_bogus 对不上（a_bogus 里绑着 msToken），服务端就回 5
        params["msToken"] = runCatching { DouyinSign.msToken(pw) }.getOrDefault("")
            .ifBlank { params["msToken"].orEmpty() }
        if (params["verifyFp"].isNullOrBlank()) params["verifyFp"] = fp
        if (params["fp"].isNullOrBlank()) params["fp"] = fp
        if (params["webid"].isNullOrBlank()) params["webid"] = wid
        if (params["uifid"].isNullOrBlank()) params["uifid"] = uif
        val form = params.entries.joinToString("&") { (k, v) ->
            k + "=" + java.net.URLEncoder.encode(v, "UTF-8")
        }
        // 写操作要 CSRF：值就是 cookie 里的 passport_csrf_token
        val csrf = DouyinSign.cookieValue("passport_csrf_token")
        val hdrs = if (csrf.isBlank()) emptyMap() else mapOf("x-secsdk-csrf-token" to csrf)
        DebugLog.log("CM", "发评论 参数=${params.size}个 csrf=${csrf.length} fp=${fp.length} webid=${wid.length}")
        val text2 = runCatching {
            // ★ 24.62：signBody=true —— 让页面里的签名 SDK 按「query + body」补上 a_bogus。
            // 24.42~24.61 这一路全是裸 POST，服务端回的 5 就是「没签名」的意思
            DouyinSign.xhrPost(pw, "/aweme/v1/web/comment/publish", params, form, 10_000, hdrs, signBody = true)
        }.getOrNull()
        DebugLog.log("CM", "发评论 aweme=$awemeId 回复=$replyId 返回=${text2?.take(200) ?: "null"}")
        val t = runCatching { JSONObject(text2 ?: "") }.getOrNull()
        if (t != null) {
            val c = t.optJSONObject("comment")
            if (c != null) return parseComment(c, "mine", 0, withReplies = false)
            val code = t.optInt("status_code", -1)
            if (code == 0) {
                return Comment(
                    id = "local-" + System.currentTimeMillis(),
                    user = myName.ifBlank { "我" },
                    avatar = myAvatar,
                    text = bodyText,
                    likes = "0",
                )
            }
            // 接口被拒（code=5 之类）先别急着报错：落到网页上直接插字点发送，
            // 那条路是真人操作，风控一般拦不住。两条都不行才把接口的话抛给用户
            runCatching {
                val prev = Prefs.str("dy_pub_api_bad_v3", "0").toIntOrNull() ?: 0
                Prefs.put("dy_pub_api_bad_v3", (prev + 1).toString())
                Prefs.flush()
            }
            val msg0 = t.optString("status_msg").ifBlank { "抖音拒了这条评论（code=$code）" }
            // 24.49：发评论已经改用独立页，不再被楼中楼占通道，那句提示留着只会误导
            val msg = msg0
            if (publishByPage(pw, awemeId, bodyText, imageB64, imageMime)) {
                return Comment(
                    id = lastPubCid.ifBlank { "local-" + System.currentTimeMillis() },
                    user = myName.ifBlank { "我" },
                    avatar = myAvatar,
                    text = bodyText,
                    likes = "0",
                )
            }
            throw ApiError(msg)
        }
        if (publishByPage(pw, awemeId, bodyText, imageB64, imageMime)) {
            return Comment(
                id = lastPubCid.ifBlank { "local-" + System.currentTimeMillis() },
                user = myName.ifBlank { "我" },
                avatar = myAvatar,
                text = bodyText,
                likes = "0",
            )
        }
        throw ApiError("评论没发出去：抖音把请求挡了，过一会儿再试")
    }

    /** 真去抖音页面上发一条评论：导航到视频页 → 找输入框 → 插字 → 点发送 → 看页面上有没有 */
    /** 页面直发这条路是不是刚被人占着（楼中楼整段握着 pageLock 时置位） */
    @Volatile
    private var pageBusyAt = 0L

    /** 页面里是不是真的把视频详情/评论入口画出来了（不是只有一段侧栏文字的壳子） */
    private suspend fun hasVideoDom(web: WebView): Boolean {
        val r = runCatching {
            DouyinSign.unquote(
                DouyinSign.eval(
                    web,
                    "(function(){try{" +
                        "if(document.querySelector('video'))return '1';" +
                        "if(document.querySelector('[data-e2e=\"feed-comment-icon\"],[data-e2e=\"comment-icon\"],[data-e2e=\"video-comment-icon\"],[class*=\"comment-icon\"]'))return '1';" +
                        "if(document.querySelector('[data-e2e*=\"comment\"]'))return '1';" +
                        "return '0'}catch(e){return '0'}})()",
                ),
            )
        }.getOrDefault("0")
        return r == "1"
    }

    /**
     * ★ 25.63.35：确保发评论专用页真的停在「这条视频的详情页」并把 SPA 画出来了。
     * 以前只看 location.href 含 /video/<id> 就当成已经在页上、跳过导航 ——
     * 可页面只是个 1496 字的侧栏壳子（没播放器、没评论图标），于是输入框永远找不到。
     * 现在：地址不对就导航；地址对但 DOM 还是壳子就强制 reload 一次；最后等 DOM 出来。
     */
    private suspend fun ensureVideoPage(web: WebView, awemeId: String): Boolean {
        val url = "https://www.douyin.com/video/$awemeId"
        val cur = runCatching {
            DouyinSign.unquote(DouyinSign.eval(web, "location.href||''"))
        }.getOrDefault("")
        val sameUrl = cur.contains("/video/$awemeId")
        if (!sameUrl) {
            runCatching { DouyinSign.navigate(web, url, 16_000) }
        } else if (!hasVideoDom(web)) {
            DebugLog.log("CM", "页面发评论 地址对但页面是空壳，重载一次")
            DouyinSign.freeLoad(12_000)
            DouyinSign.armDom(20_000)
            runCatching {
                DouyinSign.eval(web, "(function(){try{location.reload();return '1'}catch(e){return '0'}})()")
            }
            kotlinx.coroutines.delay(800)
            runCatching { DouyinSign.awaitReady(10_000) }
        }
        DouyinSign.awaitDetailBody(web, 1200, 12_000)
        // SPA 在加载完后还要再挂一会儿才画评论图标，最多等 9 秒
        for (w in 0 until 30) {
            if (hasVideoDom(web)) return true
            kotlinx.coroutines.delay(300)
        }
        val cur2 = runCatching {
            DouyinSign.unquote(DouyinSign.eval(web, "location.href||''"))
        }.getOrDefault("")
        return hasVideoDom(web) || cur2.contains("/video/$awemeId")
    }

    /**
     * ★ 25.63.35：**在真实抖音页面里用页面自己的 fetch 发评论**。
     *
     * 手动 xhrPost + 自己签 a_bogus 重放模板，从 25.63.32 起每次都回
     * `{"comment":null,"status_code":8}` —— 请求进了业务层但被拒。真实网页里
     * 站点自带的 webmssdk 会 hook 页面里的 fetch/XHR，自动补上写接口需要的签名/头，
     * 参考实现（douyin.user.js）就是直接在页面里 fetch 这组最简 query + 7 个表单字段。
     * 这里照它的形状发：query 只带设备/页面基础参数 + aweme_id，body 带 text/reply 等，
     * 由页面 SDK 自己签名，不再手抄上次的模板参数。
     */
    private suspend fun publishByPageFetch(
        web: WebView,
        awemeId: String,
        text: String,
        replyId: String = "0",
        replyToReplyId: String = "0",
    ): Pair<Comment, JSONObject>? {
        runCatching { Dy2Api.allowRequest("/aweme/v1/web/comment/publish/") }
        val key = "__dxpf" + (System.nanoTime() % 100000)
        val jsId = org.json.JSONObject.quote(awemeId)
        val jsText = org.json.JSONObject.quote(text)
        val jsRid = org.json.JSONObject.quote(replyId.ifBlank { "0" })
        val jsRrid = org.json.JSONObject.quote(replyToReplyId.ifBlank { "0" })
        val js = "(function(){try{" +
            "var K='" + key + "';window[K]='WAIT';" +
            "function gc(n){try{var a=(document.cookie||'').split(';');for(var i=0;i<a.length;i++){" +
                "var p=a[i].trim();if(p.indexOf(n+'=')===0)return decodeURIComponent(p.slice(n.length+1))}}catch(e){}return ''}" +
            "function ls(n){try{return localStorage.getItem(n)||''}catch(e){return ''}}" +
            "var ua=navigator.userAgent||'';var m=ua.match(/Chrome\\/([0-9.]+)/);var cv=m?m[1]:'131.0.0.0';" +
            "var conn=navigator.connection||{};var isWin=ua.indexOf('Windows')>=0;" +
            "var q={device_platform:'webapp',aid:'6383',channel:'channel_pc_web',pc_client_type:'1'," +
            "pc_libra_divert:(isWin?'Windows':'Linux'),update_version_code:'170400',support_h265:'1',support_dash:'1'," +
            "version_code:'170400',version_name:'17.4.0',cookie_enabled:'true'," +
            "screen_width:String(screen.width||1920),screen_height:String(screen.height||1080)," +
            "browser_language:navigator.language||'zh-CN',browser_platform:navigator.platform||'Win32'," +
            "browser_name:'Chrome',browser_version:cv,browser_online:'true',engine_name:'Blink',engine_version:cv," +
            "os_name:(isWin?'Windows':(ua.indexOf('Mac')>=0?'Mac OS':'Linux')),os_version:'10'," +
            "cpu_core_num:String(navigator.hardwareConcurrency||12),device_memory:String(navigator.deviceMemory||16)," +
            "platform:'PC',downlink:String(conn.downlink||10),effective_type:conn.effectiveType||'4g'," +
            "round_trip_time:String(conn.rtt||100),app_name:'aweme',enter_from:'video_detail'," +
            "previous_page:'video_detail',aweme_id:" + jsId + ",item_type:'0'," +
            "webid:gc('s_v_web_id')||gc('webid')||ls('webid')||''," +
            "uifid:gc('UIFID')||ls('UIFID')||ls('uifid')||''};" +
            "var qs=Object.keys(q).map(function(k){return k+'='+encodeURIComponent(q[k])}).join('&');" +
            "var url='/aweme/v1/web/comment/publish?'+qs;" +
            "var now=Math.max(1000,Math.round((window.performance&&performance.now)?performance.now():3000));" +
            "var send=String(now),vid=String(now+5000+Math.floor(Math.random()*30000));" +
            "var rid=" + jsRid + ",rrid=" + jsRrid + ";" +
            "var b='aweme_id='+encodeURIComponent(" + jsId + ")+" +
                "'&comment_send_celltime='+send+'&comment_video_celltime='+vid+" +
                "'&one_level_comment_rank='+((rid&&rid!=='0')?'1':'-1')+'&paste_edit_method=non_paste';" +
            "if(rid&&rid!=='0')b+='&reply_id='+encodeURIComponent(rid);" +
            "if(rrid&&rrid!=='0')b+='&reply_to_reply_id='+encodeURIComponent(rrid);" +
            "b+='&text='+encodeURIComponent(" + jsText + ")+'&text_extra='+encodeURIComponent('[]');" +
            "window['" + key + "_req']=url+' || '+b;" +
            "fetch(url,{method:'POST',credentials:'include',headers:{'content-type':'application/x-www-form-urlencoded'},body:b})" +
            ".then(function(r){return r.text().then(function(t){window[K]='OK:'+(r.status||0)+':'+t})})" +
            ".catch(function(e){window[K]='ERR:'+String(e)})" +
            "}catch(e){window['" + key + "']='ERR:'+String(e)}return '1'})()"
        val hasSiteSdk = runCatching {
            DouyinSign.unquote(
                DouyinSign.eval(
                    web,
                    "(function(){try{return (typeof window.byted_acrawler!=='undefined'||typeof window._0x5e!=='undefined')?'1':'0'}catch(e){return '0'}})()",
                ),
            )
        }.getOrDefault("0")
        runCatching { DouyinSign.eval(web, js) }
        val t0 = System.currentTimeMillis()
        val until = t0 + 12_000
        var raw = ""
        while (System.currentTimeMillis() < until) {
            kotlinx.coroutines.delay(200)
            raw = runCatching { DouyinSign.unquote(DouyinSign.eval(web, "window['$key']||''")) }.getOrDefault("")
            if (raw.startsWith("OK:") || raw.startsWith("ERR:")) break
        }
        val req = runCatching {
            DouyinSign.unquote(DouyinSign.eval(web, "window['$key" + "_req']||''"))
        }.getOrDefault("")
        DebugLog.log(
            "CM",
            "发评论 页面fetch 回包=${raw.take(260)} 站点SDK=$hasSiteSdk 请求=${req.take(200)}",
        )
        if (!raw.startsWith("OK:")) return null
        val rest = raw.removePrefix("OK:")
        val http = rest.substringBefore(":")
        val body = rest.substringAfter(":", rest)
        val jo = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val code = jo.optInt("status_code", -1)
        val cj = jo.optJSONObject("comment")
        val cid = cj?.optString("cid").orEmpty()
        DebugLog.log(
            "CM",
            "发评论 页面fetch 明细 http=$http code=$code msg=${jo.optString("status_msg").take(40)} cid=$cid " +
                "reply=${cj?.optString("reply_id").orEmpty()}/${cj?.optString("reply_to_reply_id").orEmpty()}",
        )
        if (code != 0 || cj == null || cid.isBlank()) return null
        lastPubCid = cid
        lastPubRaw = body
        val c = runCatching { parseComment(cj, "mine", 0, withReplies = false) }.getOrNull()
            ?: Comment(id = cid, user = myName(), avatar = myAvatar(), text = text, likes = "0")
        return c to jo
    }

    /** 楼中楼回复走「真页面 fetch」：确保页面在视频上，再把 reply_id / reply_to_reply_id 带进表单 */
    private suspend fun publishReplyByPageFetch(
        web: WebView,
        awemeId: String,
        text: String,
        replyId: String,
        replyToReplyId: String,
    ): Comment? {
        if (!DouyinSign.loggedIn()) return null
        return pubLock.withLock {
            lastPubCid = ""; lastPubRaw = ""; lastPubReqUrl = ""; lastPubReqBody = ""
            ensureVideoPage(web, awemeId)
            val r = publishByPageFetch(web, awemeId, text, replyId, replyToReplyId)?.first
            DebugLog.log("CM", "楼中楼回复 页面fetch结果 cid=${r?.id} reply=$replyId/$replyToReplyId")
            r
        }
    }

    private suspend fun publishByPage(
        web: WebView,
        awemeId: String,
        text: String,
        imageB64: String = "",
        imageMime: String = "image/jpeg",
    ): Boolean {
        // ★ 24.48：接口那条路实测稳定回 code=5，页面直发成了唯一能成的一手。
        // 以前只等锁 1.2 秒，楼中楼占着就立刻认命（日志「页面发评论 跳过」）——
        // 用户点发送永远等不到它跑。现在最多等 20 秒，等到了就老老实实发。
        val pw = DouyinSign.pubWeb ?: web
        DebugLog.log("CM", "页面发评论 用专用页=${DouyinSign.pubWeb != null} 带图=${imageB64.isNotEmpty()}")
        return pubLock.withLock { publishByPageLocked(pw, awemeId, text, imageB64, imageMime) }
    }

    /** ★ 24.49：发评论自己那把锁 —— 跟楼中楼的 pageLock 彻底分开 */
    private val pubLock = kotlinx.coroutines.sync.Mutex()

    // ★ 25.63.27：最近一次页面直发的回包明细（cid / 原始 JSON / 请求体）。
    //   以前 publishByPage 只回 true/false，cid 和请求参数全扔了 ——
    //   用户日志里「回包=0 带 cid，但列表里没有、官方 App 也查不到」时，
    //   根本看不出它是发到了别的视频、成了楼中楼回复，还是被审核藏了。
    @Volatile private var lastPubCid: String = ""
    @Volatile private var lastPubRaw: String = ""
    @Volatile private var lastPubReqUrl: String = ""
    @Volatile private var lastPubReqBody: String = ""

    private suspend fun publishByPageLocked(
        web: WebView,
        awemeId: String,
        text: String,
        imageB64: String = "",
        imageMime: String = "image/jpeg",
    ): Boolean =
        kotlinx.coroutines.coroutineScope {
            // 每一步都落日志：24.43 那条 code=5 之后这里一声没响，看不出是导航挂了、
            // 面板没开、还是输入框没找到（用户只看到「等了很久」然后报错）
            DebugLog.log("CM", "页面发评论 开始 item=$awemeId")
            lastPubCid = ""; lastPubRaw = ""; lastPubReqUrl = ""; lastPubReqBody = ""
            // ★ 24.69：这只页要是本来就停在这条视频上，就别再导一遍 ——
            // 每次导航两秒上下，叠加起来就是用户说的「发一条要等十几秒」
            // ★ 25.63.35：同址但 DOM 还是空壳时 ensureVideoPage 会强制 reload 并等评论入口出来
            val nav = ensureVideoPage(web, awemeId)
            DebugLog.log("CM", "页面发评论 视频页就绪 nav=$nav DOM=${hasVideoDom(web)}")
            val bodyLen = runCatching {
                DouyinSign.unquote(
                    DouyinSign.eval(web, "(String(document.body?document.body.innerText.length:0))"),
                )
            }.getOrDefault("0").toIntOrNull() ?: 0
            // ★ 24.62：24.61 的日志是「正文=474 字 / 输入框 NOINPUT:0 / 开面板 0」——
            // 说明那只页根本没把详情页画出来（不是找不到按钮，是整页是个空壳）。
            // 把标题和开头几十个字打出来，一眼就能看出是引导页、验证页还是「视频不存在」
            val head = runCatching {
                DouyinSign.unquote(
                    DouyinSign.eval(
                        web,
                        "(function(){try{return (document.title||'')+'|'+" +
                            "String(((document.body&&document.body.innerText)||'')" +
                            ".replace(/[\\r\\n\\t]+/g,' ').slice(0,90));}catch(e){return 'ERR'}})()",
                    ),
                )
            }.getOrDefault("")
            val vp = runCatching {
                DouyinSign.unquote(
                    DouyinSign.eval(
                        web,
                        "(function(){try{return (window.innerWidth||0)+'x'+(window.innerHeight||0);}catch(e){return '0x0'}})()",
                    ),
                )
            }.getOrDefault("0x0")
            DebugLog.log("CM", "页面发评论 视频页就绪 正文=$bodyLen 字 视口=$vp 样子=$head")
            // 空壳页（正文不到 800 字）里不可能有评论面板，别在这儿白点六轮
            if (bodyLen < 800) {
                DebugLog.log("CM", "页面发评论 详情页是空壳（$bodyLen 字），跳过页面直发")
                return@coroutineScope false
            }
            kotlinx.coroutines.delay(300)
            // 页面在后台放着别出声
            runCatching {
                DouyinSign.eval(
                    web,
                    "(function(){try{var v=document.querySelectorAll('video');for(var i=0;i<v.length;i++){v[i].muted=true}return 1}catch(e){return 0}})()",
                )
            }
            // ★ 25.63.35：先把「真页面 fetch」试了 —— 站点自己的 webmssdk 会给写接口补签名/头，
            //   不依赖输入框和 Draft 模型；成了就不用再摸 DOM，几秒内结束。
            if (imageB64.isEmpty() && text.isNotBlank()) {
                val pf = runCatching { publishByPageFetch(web, awemeId, text) }
                    .onFailure { DebugLog.log("CM", "页面发评论 fetch异常 ${it.javaClass.simpleName}: ${it.message?.take(60)}") }
                    .getOrNull()
                if (pf != null && pf.first.id.isNotBlank()) {
                    DebugLog.log("CM", "页面发评论 页面fetch成功 cid=${pf.first.id}")
                    return@coroutineScope true
                }
                DebugLog.log("CM", "页面发评论 页面fetch没成，继续走输入框直发")
            }
            val jsText = org.json.JSONObject.quote(text)
            // ★ 24.50：24.49 日志是「插字=（空）」然后「点发送 找到=NOSEND」——
            // 空串既不是 NOINPUT 也不是 EMPTY，被当成插字成功放过去了，其实面板根本没开。
            // 现在顺序反过来：**先开面板 → 原生点一下输入框拿到真焦点 → 再插字 → 回读校验**，
            // 任何非 OK/PART 的结果都算没插上，并且把原始返回打进日志。
            // ★ 24.51：24.50 日志是「第1~6轮 没找到输入框 → 插字失败=NOINPUT」，六轮全空。
            // 原因猜到了：桌面页的评论面板是 position:fixed（这类元素 offsetParent 恒为 null），
            // 而 24.50 的筛选用的是 `offsetParent!==null` —— 于是永远找不到那个输入框。
            // 现在改成只看「有没有真实可见矩形 + 在视口里 + 不是 hidden」，并把候选数打进日志。
            val inputJs = "(function(){try{" +
                "var H=window.innerHeight||800,W=window.innerWidth||400;" +
                "function vis(e){if(!e)return null;var r=e.getBoundingClientRect();" +
                "if(r.width<20||r.height<8)return null;" +
                "if(r.bottom<4||r.top>H-4)return null;" +
                "var s=window.getComputedStyle(e);" +
                "if(s.display==='none'||s.visibility==='hidden'||parseFloat(s.opacity||'1')<0.05)return null;" +
                "return r}" +
                "function okEl(e){return e&&(e.isContentEditable||e.tagName==='TEXTAREA'||e.tagName==='INPUT')}" +
                // ★ 25.63.26：先找真正的可编辑节点。以前第一个选择器命中的是外层容器
                // div.comment-input-inner-container（547x46），往里写 textContent / 派 beforeinput
                // 都落不到 Draft.js 编辑器上（日志：「Draft注入=NOEDITOR」「插字=OK 但发送键没有」）。
                // 现在优先取这个容器里面的 div[contenteditable=true]（public-DraftEditor-content）。
                "var el=null;" +
                "var box=document.querySelector('[data-e2e=\"comment-input\"]');" +
                "if(box){var inner=box.querySelectorAll('div[contenteditable=\"true\"],[contenteditable=\"true\"],textarea,input');" +
                "for(var bi=0;bi<inner.length;bi++){if(okEl(inner[bi])&&vis(inner[bi])){el=inner[bi];break}}" +
                "if(!el&&okEl(box)&&vis(box))el=box;}" +
                "if(!el){var sels=['div.public-DraftEditor-content','div[contenteditable=\"true\"]'," +
                "'[contenteditable=\"true\"]','div[role=\"textbox\"]','textarea','[class*=\"comment-input\"]'];" +
                "for(var i=0;i<sels.length&&!el;i++){var a=document.querySelectorAll(sels[i]);" +
                "for(var j=0;j<a.length;j++){if(okEl(a[j])&&vis(a[j])){el=a[j];break}}}}" +
                "if(!el){var n=document.querySelectorAll('[contenteditable],textarea,[data-e2e=\"comment-input\"]').length;" +
                "return 'NOINPUT:'+n}" +
                "window.__cinp=el;" +
                "try{el.scrollIntoView({block:'center'})}catch(e){}" +
                "var r2=el.getBoundingClientRect();" +
                "window.__cxy=[r2.left+r2.width/2,r2.top+Math.min(14,r2.height/2),W,H];" +
                "window.__cinfo=(el.tagName||'')+'|'+String(el.className||'').slice(0,40)+" +
                "'|'+Math.round(r2.width)+'x'+Math.round(r2.height)+'|ce='+(el.isContentEditable?1:0);" +
                "return '1'}catch(e){return 'ERR:'+String(e).slice(0,40)}})()"
            // 插字：execCommand → textContent/value setter + InputEvent，写完回读
            val typeJs = "(function(){try{" +
                "var el=window.__cinp;" +
                "if(!el||!document.contains(el))return 'NOINPUT';" +
                "var T=" + jsText + ";" +
                "var isBox=(el.tagName==='TEXTAREA'||el.tagName==='INPUT');" +
                "function rd(){try{return isBox?(el.value||''):(el.innerText||el.textContent||'')}catch(e){return ''}}" +
                "function nz(s){return (s||'').replace(/\\s+/g,'')}" +
                "try{el.focus()}catch(e){}" +
                "try{var sel=window.getSelection(),rg=document.createRange();" +
                "rg.selectNodeContents(el);rg.collapse(false);" +
                "sel.removeAllRanges();sel.addRange(rg);" +
                "document.execCommand('insertText',false,T)}catch(e){}" +
                "if(nz(rd()).indexOf(nz(T))<0){" +
                "try{if(isBox){var proto=(el.tagName==='INPUT')?HTMLInputElement.prototype:HTMLTextAreaElement.prototype;" +
                "var d=Object.getOwnPropertyDescriptor(proto,'value');d.set.call(el,T)}" +
                "else{el.textContent=T}}catch(e){}" +
                "try{el.dispatchEvent(new InputEvent('input',{bubbles:true,data:T,inputType:'insertText'}))}catch(e){}" +
                "try{el.dispatchEvent(new Event('change',{bubbles:true}))}catch(e){}}" +
                "var got=nz(rd());" +
                "if(got.indexOf(nz(T))>=0)return 'OK';" +
                "return got.length>0?('PART:'+got.length):'EMPTY'}catch(e){return 'ERR:'+String(e).slice(0,40)}})()"
            val openJs = "(function(){try{" +
                // ★ 24.51：原来只要页面上有 comment-item 节点就返回 9（「已经开着」），
                // 可桌面页把评论列表渲染在隐藏容器里，节点一直在 → 六轮都以为开好了，
                // 实际是关着的，输入框一个都点不到。现在改判「有没有可见的输入框/占位框」。
                "var ins=document.querySelectorAll('[data-e2e=\"comment-input\"],[contenteditable],textarea');" +
                "var H=window.innerHeight||800;" +
                "for(var q=0;q<ins.length;q++){var rq=ins[q].getBoundingClientRect();" +
                "if(rq.width>20&&rq.height>8&&rq.top<H-4&&rq.bottom>4)return '9';}" +
                "var cands=['[data-e2e=\"feed-comment-icon\"]','[data-e2e=\"comment-icon\"]'," +
                "'[data-e2e=\"video-comment-icon\"]','[class*=\"comment-icon\"]'];" +
                "var el=null;" +
                "for(var i=0;i<cands.length&&!el;i++){var a=document.querySelectorAll(cands[i]);" +
                "for(var j=0;j<a.length;j++){var r=a[j].getBoundingClientRect();" +
                "if(r.width>8&&r.height>8&&r.top>0){el=a[j];break}}}" +
                "if(!el){var all=document.querySelectorAll('div,span,p,button');" +
                "for(var k=0;k<all.length;k++){var e=all[k];if(e.children.length>1)continue;" +
                "var t=(e.innerText||'').replace(/\\s+/g,'');" +
                "if(/^(评论\\d*|留下你的精彩评论.*|善语结善缘.*|说点什么.*|写下你的评论.*)$/.test(t)&&t.length<=24){var r2=e.getBoundingClientRect();" +
                "if(r2.width>8&&r2.height>8){el=e;break}}}}" +
                "if(!el){var a3=document.querySelectorAll('[aria-label],[data-e2e],[class*=\"comment\"],[class*=\"Comment\"]');" +
                "for(var m=0;m<a3.length;m++){var e3=a3[m];" +
                "var lab=(e3.getAttribute&&((e3.getAttribute('aria-label')||'')+(e3.getAttribute('data-e2e')||'')+(e3.className||'')))||'';" +
                "if(lab.indexOf('comment')<0&&lab.indexOf('Comment')<0)continue;" +
                "var r5=e3.getBoundingClientRect();" +
                "if(r5.width>10&&r5.height>10&&r5.top>0&&r5.left>0){el=e3;break}}}" +
                "if(!el)return '0';" +
                "try{el.scrollIntoView({block:'center'})}catch(e){}" +
                "var r3=el.getBoundingClientRect();" +
                "window.__cxy=[r3.left+r3.width/2,r3.top+r3.height/2,window.innerWidth,window.innerHeight];" +
                "return '1'}catch(e){return '9'}})()"
            // ★ 24.53：24.52 的日志点破了真相 ——「插字=OK」但「候选=[]」，页面上根本没有发送
            // 按钮。因为这个编辑器是 Draft.js：execCommand 只改了 DOM 文本，React 内部状态
            // 还是空的，于是按钮不出来、提交也被它自己判成空内容。Draft 认的是 beforeinput，
            // 所以先派一个真的 beforeinput(insertText) 让 React 自己把字写进模型；
            // 页面不认这一套（不是 Draft 的版本）再退回老的 execCommand。
            val biJs = "(function(){try{var el=window.__cinp;if(!el||!document.contains(el))return 'NOINPUT';" +
                "var T=" + jsText + ";" +
                "try{el.focus()}catch(e){}" +
                "try{var sel=window.getSelection(),rg=document.createRange();" +
                "rg.selectNodeContents(el);rg.collapse(false);sel.removeAllRanges();sel.addRange(rg)}catch(e){}" +
                "var ev=null;" +
                "try{ev=new InputEvent('beforeinput',{bubbles:true,cancelable:true,inputType:'insertText',data:T})}catch(e){return 'NOBI'}" +
                "try{el.dispatchEvent(ev)}catch(e){return 'NOBI:'+String(e).slice(0,24)}" +
                "return '1'}catch(e){return 'ERR:'+String(e).slice(0,24)}})()"
            val verifyJs = "(function(){try{var el=window.__cinp;if(!el)return 'NONE';" +
                "var T=" + jsText + ";" +
                "var s=String(el.value!==undefined&&el.tagName==='TEXTAREA'?el.value:(el.innerText||el.textContent||'')).replace(/\\s+/g,'');" +
                "return s.indexOf(T.replace(/\\s+/g,''))>=0?'OK':'NONE'}catch(e){return 'NONE'}})()"
            var typed = "NOINPUT"
            // 图片注入的结果：SKIP=这次没带图 / OK=已交给页面上传 / NOFILE=页面没有图片入口
            var imgState = "SKIP"
            for (k in 0 until 6) {
                // ① 先看有没有现成的可见输入框（面板已经开着的视频页一般直接就有）
                var ir = runCatching { DouyinSign.unquote(DouyinSign.eval(web, inputJs)) }.getOrDefault("ERR")
                DebugLog.log("CM", "页面发评论 输入框 第${k + 1}轮=$ir")
                if (ir != "1") {
                    // ② 没有就找评论入口/占位框，原生点一下
                    val probe = runCatching { DouyinSign.unquote(DouyinSign.eval(web, openJs)) }.getOrDefault("0")
                    val opened = when (probe) {
                        "9" -> true
                        "1" -> tapByJs(web, openJs, keepCxy = true)
                        else -> false
                    }
                    DebugLog.log("CM", "页面发评论 开面板 第${k + 1}轮=$probe/$opened")
                    // ③ 最多再等 2.5 秒，输入框挂出来就往下走
                    for (w in 0 until 9) {
                        kotlinx.coroutines.delay(280)
                        ir = runCatching { DouyinSign.unquote(DouyinSign.eval(web, inputJs)) }.getOrDefault("ERR")
                        if (ir == "1") break
                    }
                }
                if (ir != "1") {
                    DebugLog.log("CM", "页面发评论 第${k + 1}轮 没找到输入框 ir=$ir")
                    continue
                }
                val cinfo = runCatching {
                    DouyinSign.unquote(DouyinSign.eval(web, "(window.__cinfo||'')"))
                }.getOrDefault("")
                DebugLog.log("CM", "页面发评论 输入框信息=$cinfo")
                // 原生点一下输入框：React 的富文本框要真焦点，事件才落得进去
                tapByJs(web, "(function(){return '1'})()", keepCxy = true)
                kotlinx.coroutines.delay(250)
                // ★ 24.80：24.68 那版只认「页面上现成就有 input[type=file]」。实际这版页面
                // 是「点一下图片按钮才造出 file input」，于是第一轮返回 CLICK，
                // 而这里原来只在 imgState=="SKIP" 时才注入 —— 点完按钮就再也不试了，图永远没上传。
                // 现在 CLICK 完下一轮接着注入，直到真把文件塞进去。
                if (imageB64.isNotEmpty() && (imgState == "SKIP" || imgState == "CLICK")) {
                    imgState = injectCommentImage(web, imageB64, imageMime)
                    DebugLog.log("CM", "页面发评论 图片注入=$imgState")
                    // 塞进去了还得等页面把它传完（有预览缩略图 + 没有「上传中」），
                    // 否则一点发送就是「图还没传完，只发了字」—— 官方 App 里看不到图就是这个
                    if (imgState == "OK") {
                        val up = awaitCommentImageUpload(web)
                        imgState = if (up == "OK") "READY" else "UPFAIL"
                        DebugLog.log("CM", "页面发评论 图片上传=$up 状态=$imgState")
                    }
                }
                // 只发图不写字：等图传完就直接发，不用再折腾文字注入
                if (text.isBlank()) {
                    if (imgState == "READY") {
                        typed = "OK(IMG)"
                        break
                    }
                    typed = "NOINPUT"
                    continue
                }
                // ★ 24.63：**先走输入法**。24.62 的日志已经说得很清楚：
                // execCommand 能把字写进 DOM（插字=OK），但 Draft.js 的模型还是空的，
                // 于是「点发送 找到=NOSEND 候选=[]」—— 按钮要等模型里有字才渲染。
                // 24.62 把 IME 放在最后、而且 execCommand「成功」就 break，等于永远轮不到它。
                // 现在反过来：先 commitText（这是真输入法上屏，Draft 会按正常输入收字），
                // 收下了就收工；收不下才退回合成事件那两条老路。
                val imeFirst = runCatching { DouyinSign.imeCommit(web, text) }.getOrDefault(false)
                // ★ 24.65：拿了不到 InputConnection 就立刻往下走，别再干等 0.6 秒
                // （24.64 日志里这一步永远是 false，白花近 1 秒）
                var vIme = "NONE"
                if (imeFirst) {
                    kotlinx.coroutines.delay(350)
                    vIme = runCatching { DouyinSign.unquote(DouyinSign.eval(web, verifyJs)) }.getOrDefault("NONE")
                }
                val focusProbe = runCatching {
                    DouyinSign.unquote(
                        DouyinSign.eval(
                            web,
                            "(function(){try{var a=document.activeElement;" +
                                "return a?((a.tagName||'')+'|'+String(a.className||'').slice(0,32)):'NONE'}catch(e){return 'ERR'}})()",
                        ),
                    )
                }.getOrDefault("")
                DebugLog.log("CM", "页面发评论 IME先试=$imeFirst 回读=$vIme 焦点=$focusProbe")
                if (vIme == "OK") {
                    typed = "OK(IME)"
                    break
                }
                // ★ 24.64：输入法这条路在 WebView 里拿不到 InputConnection（日志 IME先试=false），
                // 合成事件又被 Draft.js 丢掉（插字=OK 只是写进了 DOM，模型还是空的 → 发送键不出现）。
                // 那就绕过事件，直接从 React fiber 上把 Draft 的 EditorState 换掉：
                // 找到编辑器节点所属的那层 props（带 editorState / onChange），
                // 用同一套构造函数 push 一个 ContentState.createFromText(文本) 进去。
                // 模型一有字，「发送」按钮立刻渲染，点它走的是页面自己的发送逻辑（签名/头都是官方的）。
                val draftJs = "(function(){try{" +
                    "var el=window.__cinp;if(!el||!document.contains(el))return 'NOINPUT';" +
                    "function fiberOf(n){if(!n)return null;var ks=Object.keys(n);" +
                    "for(var i=0;i<ks.length;i++){var nm=ks[i];" +
                    "if(nm.indexOf('__reactFiber$')===0||nm.indexOf('__reactInternalInstance$')===0)return n[ks[i]]}" +
                    "return null}" +
                    "var rootFiber=fiberOf(el);if(!rootFiber)return 'NOFIBER';" +
                    "function pick(node){var d=0;while(node&&d<160){var p=node.memoizedProps;" +
                    "if(p&&p.editorState&&(typeof p.onChange==='function'||typeof p.onEditorStateChange==='function'))return node;" +
                    "node=node.return;d++}return null}" +
                    "var found=pick(rootFiber);" +
                    "if(!found&&rootFiber.alternate)found=pick(rootFiber.alternate);" +
                    "if(!found&&el.closest){var rt=el.closest('.DraftEditor-root');" +
                    "if(rt){var rf=fiberOf(rt);if(rf){found=pick(rf);if(!found&&rf.alternate)found=pick(rf.alternate)}}}" +
                    "if(!found)return 'NOEDITOR';" +
                    "var pr=found.memoizedProps;var st=pr.editorState;" +
                    "var ES=st.constructor;var CC=st.getCurrentContent().constructor;" +
                    "var T=" + jsText + ";" +
                    "var next=ES.push(st,CC.createFromText(T),'insert-characters');" +
                    "(typeof pr.onChange==='function'?pr.onChange:pr.onEditorStateChange)(next);" +
                    "try{var sel=window.getSelection(),rg=document.createRange();" +
                    "rg.selectNodeContents(el);rg.collapse(false);" +
                    "sel.removeAllRanges();sel.addRange(rg)}catch(e){}" +
                    "return 'OK'}catch(e){return 'ERR:'+String(e).slice(0,60)}})()"
                val draft = runCatching { DouyinSign.unquote(DouyinSign.eval(web, draftJs)) }.getOrDefault("ERR")
                // 注入完等 React 回写（400 → 260ms）
                kotlinx.coroutines.delay(260)
                val vDraft = runCatching { DouyinSign.unquote(DouyinSign.eval(web, verifyJs)) }.getOrDefault("NONE")
                DebugLog.log("CM", "页面发评论 Draft注入=$draft 回读=$vDraft")
                if (draft == "OK") {
                    typed = "OK(DRAFT)"
                    break
                }
                // ① 先派 beforeinput，问一下 React 有没有把字收进模型
                val bi = runCatching { DouyinSign.unquote(DouyinSign.eval(web, biJs)) }.getOrDefault("ERR")
                kotlinx.coroutines.delay(400)
                val v1 = runCatching { DouyinSign.unquote(DouyinSign.eval(web, verifyJs)) }.getOrDefault("NONE")
                DebugLog.log("CM", "页面发评论 beforeinput=$bi 回读=$v1")
                if (v1 == "OK") {
                    typed = "OK(BI)"
                    break
                }
                // ② 页面不吃 beforeinput：退回老的 execCommand 写法
                val rawType = runCatching { DouyinSign.eval(web, typeJs) }.getOrDefault("null")
                typed = runCatching { DouyinSign.unquote(rawType) }.getOrDefault("")
                DebugLog.log("CM", "页面发评论 插字=$typed 原始=${rawType.take(60)}")
                if (typed == "OK" || typed.startsWith("PART")) {
                    typed = "OK(EXEC)"
                    break
                }
                typed = typed.ifBlank { "NOINPUT" }
            }
            if (typed != "OK(BI)" && typed != "OK(EXEC)" && typed != "OK(IME)" && typed != "OK(DRAFT)" &&
                typed != "OK(IMG)"
            ) {
                // ★ 24.63：IME 已经在每轮最前面试过了，这里不再补第二次，免得把字打两遍
                DebugLog.log("CM", "页面发评论 插字失败=$typed")
                return@coroutineScope false
            }
            val imageOnly = typed == "OK(IMG)"
            // ★ 24.80：带了图、图却没进编辑器（没找到图片入口 / 传超时）—— 别发。
            // 发出去就是一条只有字的评论，用户还以为图上了。
            if (imageB64.isNotEmpty() && imgState != "READY") {
                DebugLog.log("CM", "页面发评论 图没上传成功（$imgState），这一条不发")
                return@coroutineScope false
            }
            // ★ 25.63.23：发送成功与否不再只看「输入框有没有清空」—— 页面把字清掉、
            // 但请求被风控拦下（或压根没发）时也会清空，以前就误报成功：
            // 本地插了一条、官方端根本没有，重新打开评论页也消失。
            // 这里在点发送前挂一个 XHR/fetch 钩子，记录 /comment/publish/ 的真实回包，
            // 只有 status_code==0 才算发出去。
            // ★ 25.63.24：钩子匹配去掉尾斜杠（有的版本 /comment/publish 不带 /），
            //   并把命中的请求地址记到 window.__pubReq，日志里能直接看到是没发请求、
            //   还是发了被拒（status_code=5 / 403 / 网络错误）。
            val pubHook = "(function(){try{if(window.__pubHook)return '1';window.__pubHook=1;" +
                "window.__pubRes='';window.__pubReq='';window.__pubBody='';" +
                "var O=XMLHttpRequest.prototype.open,S=XMLHttpRequest.prototype.send;" +
                "XMLHttpRequest.prototype.open=function(m,u){try{this.__pu=String(u||'')}catch(e){};return O.apply(this,arguments)};" +
                "XMLHttpRequest.prototype.send=function(b){var s=this;try{if((s.__pu||'').indexOf('comment/publish')>=0){" +
                "window.__pubReq=String(s.__pu||'').slice(0,2000);" +
                "try{window.__pubBody=String(b||'').slice(0,1500)}catch(e){}" +
                "s.addEventListener('load',function(){try{window.__pubHttp=String(s.status||0);" +
                "var t=s.responseText||'';var o=JSON.parse(t);" +
                "window.__pubRes=String(o.status_code)+'|'+t.slice(0,12000)}catch(e){" +
                "window.__pubRes='-1|'+String(s.responseText||'').slice(0,12000)}});" +
                "s.addEventListener('error',function(){window.__pubRes='-2|neterr'});}}catch(e){};return S.apply(this,arguments)};" +
                "var F=window.fetch;window.fetch=function(u,o){var p=String((u&&u.url)||u||'');var r=F.apply(this,arguments);" +
                "try{if(p.indexOf('comment/publish')>=0){window.__pubReq=p.slice(0,2000);" +
                "try{window.__pubBody=String((o&&o.body)||'').slice(0,1500)}catch(e){}" +
                "r.then(function(res){res.clone().text().then(function(t){" +
                "try{window.__pubRes=String(JSON.parse(t).status_code)+'|'+t.slice(0,12000)}catch(e){" +
                "window.__pubRes='-1|'+t.slice(0,12000)}})})}}catch(e){};return r};" +
                "return '1'}catch(e){return '0'}})()"
            val hookOk = runCatching { DouyinSign.unquote(DouyinSign.eval(web, pubHook)) }.getOrDefault("?")
            runCatching { DouyinSign.eval(web, "window.__pubRes='';window.__pubReq='';window.__pubBody='';1") }
            DebugLog.log("CM", "页面发评论 钩子=$hookOk")
            // 发送：24.51 日志「插字=OK」但「点发送 找到=NOSEND」——字进得去，按钮找不到。
            // 这版桌面页的发送键既没有 data-e2e，也不是「发送/发布/评论」这种纯文字叶子节点
            // （里面套着 span）。改成：在输入框同一行高度带里，把所有尺寸够大、文字短、
            // 或类名/aria 带 send·submit·publish 的元素全捞出来，优先「发送」两个字、其次最靠右，
            // 同时把候选清单打进日志，下次一眼能看出页面上到底长什么样。
            val sendJs = "(function(){try{" +
                "var el=window.__cinp;" +
                "var ir=el?el.getBoundingClientRect():{left:0,top:0,right:400,width:400,height:40};" +
                "var iy=ir.top+(ir.height||40)/2;var H=window.innerHeight||800;" +
                "var all=document.querySelectorAll('div,span,button,a,svg,i,em');" +
                "var cand=[];" +
                // ★ 24.64：先按官方那几号标记直接拿（有就别费劲扫了）
                "var direct=['[data-e2e=\"comment-publish\"]','[data-e2e=\"comment-send\"]'," +
                "'[data-e2e=\"video-comment-send\"]','[aria-label=\"发送\"]','[title=\"发送\"]']; " +
                "for(var d=0;d<direct.length;d++){var de=document.querySelector(direct[d]);" +
                "if(de){var dr=de.getBoundingClientRect();" +
                "if(dr.width>8&&dr.height>8&&dr.top>-20&&dr.bottom<H+20){" +
                "window.__cxy=[dr.left+dr.width/2,dr.top+dr.height/2,window.innerWidth,window.innerHeight];" +
                "window.__sendCand='DIRECT:'+direct[d];return '1'}}}" +
                "for(var i=0;i<all.length;i++){var e=all[i];var r=e.getBoundingClientRect();" +
                "if(r.width<16||r.height<12)continue;" +
                "if(r.top<0||r.bottom>H)continue;" +
                // 24.64：原来只认同一行 ±170px，可这版页面的发送键挂在输入框下面那条栏里，
                // 差得更远；放宽到 ±420，字多的容器也允许（里面套 span 是常态）
                "if(Math.abs((r.top+r.height/2)-iy)>420)continue;" +
                "if(e.children.length>6)continue;" +
                "var tx=String(e.innerText||e.textContent||'').replace(/\\s+/g,'');" +
                "var lab=String((e.getAttribute&&e.getAttribute('aria-label'))||'');" +
                "var cl=String(e.className||'');" +
                "var hitT=(tx.length<=6&&/发送|发布/.test(tx));" +
                "var hitC=/send|submit|publish|publishBtn|commentBtn/i.test(lab+' '+cl);" +
                "if(!hitT&&!hitC)continue;" +
                "cand.push({e:e,r:r,tx:tx,cl:cl.slice(0,26),lab:lab.slice(0,14)});}" +
                "window.__sendCand=JSON.stringify(cand.slice(0,10).map(function(o){" +
                "return o.tx+'|'+o.lab+'|'+o.cl+'|'+Math.round(o.r.width)+'x'+Math.round(o.r.height)+'@'+Math.round(o.r.left)+','+Math.round(o.r.top)}));" +
                "if(!cand.length)return 'NOSEND';" +
                "cand.sort(function(a,b){var ta=/^发送$/.test(a.tx)?0:1,tb=/^发送$/.test(b.tx)?0:1;" +
                "if(ta!==tb)return ta-tb;" +
                "if(a.tx.length!==b.tx.length)return a.tx.length-b.tx.length;" +
                "return b.r.left-a.r.left});" +
                "var pick=cand[0].e;" +
                "try{pick.scrollIntoView({block:'center'})}catch(e){}" +
                "var rr=pick.getBoundingClientRect();" +
                "window.__cxy=[rr.left+rr.width/2,rr.top+rr.height/2,window.innerWidth,window.innerHeight];" +
                "return '1'}catch(e){return 'ERR:'+String(e).slice(0,30)}})()"
            // ★ 24.53：按钮是 React 收到内容之后才渲染的，插完字立刻找往往还没有 ——
            // 先最多等 2.4 秒，按钮一出来就点
            var findSend = "NOSEND"
            // ★ 24.65：Draft 注入成功后这套页面里根本没有独立发送键（24.64 日志每轮
            // 都是「候选=[]」），再等 6×400ms 纯属白等 —— 直接交给真回车，那条已经验证能发出去
            if (typed == "OK(DRAFT)") {
                // ★ 25.63.29：25.63.26~28 日志里这条路每一轮都是「找发送键 → NOSEND」（候选空），
                //   白等 6×400ms ≈ 2.4 秒后才回车。既然官方页这个输入框本来就靠 Enter 发送，
                //   注入成功直接走真回车，省掉这 2.4 秒。
                findSend = "SKIP"
                DebugLog.log("CM", "页面发评论 Draft 已注入模型，直接走回车发送")
            }
            if (findSend != "SKIP") {
                for (w in 0 until 6) {
                    findSend = runCatching { DouyinSign.unquote(DouyinSign.eval(web, sendJs)) }.getOrDefault("ERR")
                    if (findSend == "1") break
                    kotlinx.coroutines.delay(400)
                }
            }
            // ★ 24.63：按钮还没出来 = Draft 模型里还是空的。把 DOM 里那串死字清掉，
            // 重新走一次输入法上屏（有些页面第一次 commitText 落在编辑器外），再找按钮
            if (findSend != "1" && typed != "OK(IME)" && typed != "OK(DRAFT)" && typed != "OK(IMG)") {
                runCatching {
                    DouyinSign.eval(
                        web,
                        "(function(){try{var el=window.__cinp;if(!el)return '0';el.focus();" +
                            "var sel=window.getSelection(),rg=document.createRange();" +
                            "rg.selectNodeContents(el);sel.removeAllRanges();sel.addRange(rg);" +
                            "document.execCommand('delete');" +
                            "try{el.textContent=''}catch(e){}return '1'}catch(e){return '0'}})()",
                    )
                }
                kotlinx.coroutines.delay(300)
                val ime2 = runCatching { DouyinSign.imeCommit(web, text) }.getOrDefault(false)
                kotlinx.coroutines.delay(900)
                for (w in 0 until 6) {
                    findSend = runCatching { DouyinSign.unquote(DouyinSign.eval(web, sendJs)) }.getOrDefault("ERR")
                    if (findSend == "1") break
                    kotlinx.coroutines.delay(400)
                }
                DebugLog.log("CM", "页面发评论 清空后重上屏 IME=$ime2 找发送=$findSend")
            }
            var sent = if (findSend == "1") tapByJs(web, "(function(){return '1'})()", keepCxy = true) else false
            val candDump = runCatching {
                DouyinSign.unquote(DouyinSign.eval(web, "(window.__sendCand||'')"))
            }.getOrDefault("")
            DebugLog.log("CM", "页面发评论 点发送 找到=$findSend 点中=$sent 候选=${candDump.take(220)}")
            if (!sent) {
                // ★ 24.52：先上真键盘回车（桌面版输入框里按 Enter 就是发送），
                // 合成 KeyboardEvent 页面不认，所以派真 KeyEvent 给 WebView
                val realEnter = runCatching { DouyinSign.pressEnter(web) }.getOrDefault(false)
                val enter = "(function(){try{var el=window.__cinp;if(!el)return '0';" +
                    "el.focus();" +
                    "var o={bubbles:true,cancelable:true,key:'Enter',code:'Enter',keyCode:13,which:13};" +
                    "el.dispatchEvent(new KeyboardEvent('keydown',o));" +
                    "el.dispatchEvent(new KeyboardEvent('keypress',o));" +
                    "el.dispatchEvent(new KeyboardEvent('keyup',o));" +
                    "return '1'}catch(e){return '0'}})()"
                val er = runCatching { DouyinSign.unquote(DouyinSign.eval(web, enter)) }.getOrDefault("0")
                DebugLog.log("CM", "页面发评论 真回车=$realEnter 合成回车=$er")
                if (!realEnter && er != "1") return@coroutineScope false
            }
            // 等页面把它渲染出来。判断必须同时满足：输入框清空了 + 评论列表里出现了这段字。
            // 24.43 之前只查 body.innerText —— 输入框里自己那行字也算命中，会误报成功
            val probe = "(function(){try{" +
                "var T=" + jsText + ";" +
                "var inp=(window.__cinp&&document.contains(window.__cinp))?window.__cinp:" +
                "document.querySelector('[data-e2e=\"comment-input\"],[contenteditable=\"true\"],textarea');" +
                "var it=inp?((inp.value!==undefined&&inp.tagName==='TEXTAREA')?inp.value:(inp.innerText||'')):'';" +
                "if(it.indexOf(T)>=0)return 'EDITING';" +
                "var es=document.querySelectorAll('[data-e2e=\"comment-item\"],div[class*=\"comment-item\"],[class*=\"commentItem\"],[data-e2e*=\"comment-item\"],[data-e2e=\"comment-list-item\"]');" +
                "for(var i=0;i<es.length;i++){if((es[i].innerText||'').indexOf(T)>=0)return 'YES'}" +
                // 输入框空了也是发出去的信号：评论按「最热」排，自己那条可能排在很后面，
                // DOM 里一时找不到它（24.48 加，免得已经发成功还报错）
                "if(inp&&(it.replace(/\\s+/g,'')===''))return 'GONE';" +
                "return 'NO'}catch(e){return 'NO'}})()"
            // ★ 24.68：只发图没写字时，那段文字探针会认错（空串在哪儿都「命中」），
            // 换成只看输入框有没有被清空
            val imgProbe = "(function(){try{" +
                "var inp=(window.__cinp&&document.contains(window.__cinp))?window.__cinp:" +
                "document.querySelector('[data-e2e=\"comment-input\"],[contenteditable=\"true\"],textarea');" +
                "if(!inp)return 'GONE';" +
                "var it=((inp.value!==undefined&&inp.tagName==='TEXTAREA')?inp.value:(inp.innerText||''));" +
                "var hasImg=document.querySelectorAll('img[src^=\"blob:\"]').length>0;" +
                "if(hasImg)return 'EDITING';" +
                "if(it.replace(/\\s+/g,'')==='')return 'GONE';" +
                "return 'NO'}catch(e){return 'NO'}})()"
            var ok = false
            var pubRaw = ""
            var pubReq = ""
            var retried = false
            for (i in 0 until 30) {
                kotlinx.coroutines.delay(if (i == 0) 250 else 300)
                pubRaw = runCatching {
                    DouyinSign.unquote(DouyinSign.eval(web, "(window.__pubRes||'')"))
                }.getOrDefault("").trim()
                if (pubRaw.isNotEmpty()) {
                    val code = pubRaw.substringBefore('|')
                    // 状态码 0 = 成功；有的版本状态码不在第一位，再兜一次 JSON 里找 "status_code":0
                    ok = code == "0" || (code != "-1" && Regex("\\\"status_code\\\"\\s*:\\s*0").containsMatchIn(pubRaw))
                    break
                }
                // 还没回包：如果输入框还留着字或页面没动，到中途补一次真回车
                if (!retried && i >= 6) {
                    val r = runCatching {
                        DouyinSign.unquote(DouyinSign.eval(web, if (imageOnly) imgProbe else probe))
                    }.getOrDefault("NO")
                    if (r == "EDITING" || r == "NO") {
                        retried = true
                        val pe = runCatching { DouyinSign.pressEnter(web) }.getOrDefault(false)
                        DebugLog.log("CM", "页面发评论 等回包中，再敲一次真回车=$pe 状态=$r")
                    }
                }
            }
            pubReq = runCatching {
                DouyinSign.unquote(DouyinSign.eval(web, "(window.__pubReq||'')"))
            }.getOrDefault("").trim()
            val pubBody = runCatching {
                DouyinSign.unquote(DouyinSign.eval(web, "(window.__pubBody||'')"))
            }.getOrDefault("").trim()
            val endState = runCatching {
                DouyinSign.unquote(DouyinSign.eval(web, if (imageOnly) imgProbe else probe))
            }.getOrDefault("?")
            val hrefNow = runCatching {
                DouyinSign.unquote(DouyinSign.eval(web, "(location.href||'').slice(0,120)"))
            }.getOrDefault("")
            // ★ 25.63.27：把回包拆开看清楚：发到哪条视频、是不是成了回复、comment.status 多少。
            //   「status_code=0 + cid 却在列表里消失」这种假成功，全靠这几行定位。
            val rawCode = pubRaw.substringBefore('|')
            val rawJson = if (pubRaw.contains('|')) pubRaw.substringAfter('|') else ""
            val rj = runCatching { JSONObject(rawJson) }.getOrNull()
            val rc = rj?.optJSONObject("comment")
            val cid = rc?.optString("cid").orEmpty()
            lastPubCid = cid
            lastPubRaw = rawJson
            lastPubReqUrl = pubReq
            lastPubReqBody = pubBody
            // ★ 25.63.28：把这条「页面自己发成功」的请求存成模板，楼中楼回复要照它的
            //   query / body 形状重放（只换 text 和 reply 字段），否则发出去就回 code=5。
            if (rawCode == "0" && cid.isNotBlank() && pubReq.contains('?') && pubBody.isNotBlank()) {
                runCatching {
                    Prefs.put("dy_pub_tpl_url", pubReq)
                    Prefs.put("dy_pub_tpl_body", pubBody)
                    Prefs.flush()
                }
            }
            val pubHttp = runCatching {
                DouyinSign.unquote(DouyinSign.eval(web, "(window.__pubHttp||'')"))
            }.getOrDefault("")
            DebugLog.log(
                "CM",
                "页面发评论 回包明细 http=$pubHttp code=$rawCode msg=${rj?.optString("status_msg").orEmpty().take(48)} " +
                    "cid=$cid aweme=${rc?.optString("aweme_id").orEmpty()} " +
                    "reply=${rc?.optString("reply_id").orEmpty()}/${rc?.optString("reply_to_reply_id").orEmpty()} " +
                    "status=${rc?.optInt("status", -999)} " +
                    "text=${rc?.optString("text").orEmpty().take(24)} " +
                    "昵称=${rc?.optJSONObject("user")?.optString("nickname").orEmpty().take(16)}",
            )
            DebugLog.log("CM", "页面发评论 请求体=${pubBody.take(560)}")
            // ★ 25.63.23：发完不把隐藏页导回首页（同 24.65），下次发评论自己会导航
            DebugLog.log(
                "CM",
                "页面发评论 回包=${pubRaw.take(140)} http=$pubHttp 结果=$ok 面板=$endState " +
                    "请求=${pubReq.take(90)} 页=$hrefNow",
            )
            ok
        }

    /** 把完整 URL 去掉 https://www.douyin.com 前缀，只留路径+查询；相对路径原样返回 */
    private fun afterHost(u: String): String {
        val noScheme = when {
            u.startsWith("https://") -> u.removePrefix("https://")
            u.startsWith("http://") -> u.removePrefix("http://")
            else -> return u
        }
        val i = noScheme.indexOf('/')
        return if (i >= 0) noScheme.substring(i) else "/"
    }

    /**
     * ★ 25.63.32：一级评论也走「模板直发」。
     *
     * 页面直发（导航视频页 → 找输入框 → Draft 注入 → 回车）有两个毛病：
     *  1) 每发一条都要把 PC 视频页整页重新拉一遍（150KB~1.2MB），还慢；
     *  2) 页面没渲染全 / 输入框状态不对时直接失败（08:04 日志「详情页是空壳（0 字）」）。
     * 上一次页面发成功时已经把真实请求的 query/body 存成了模板（dy_pub_tpl_url/body），
     * 这里只换 aweme_id / text、去掉 reply 字段，用页面里的 DYSign 现签 a_bogus 重放，
     * 不加载任何页面（只 replaceState 把文档路径改成视频页，让 Referer 对得上）。
     * 没模板或重放失败时上层会继续走原来的页面直发，不影响兜底。
     */
    private suspend fun publishTopByTemplate(
        web: WebView,
        awemeId: String,
        text: String,
    ): Comment? {
        var tplUrl = lastPubReqUrl
        var tplBody = lastPubReqBody
        if (tplUrl.isBlank() || tplBody.isBlank()) {
            tplUrl = runCatching { Prefs.str("dy_pub_tpl_url", "") }.getOrDefault("")
            tplBody = runCatching { Prefs.str("dy_pub_tpl_body", "") }.getOrDefault("")
        }
        if (tplUrl.isBlank() || tplBody.isBlank()) {
            DebugLog.log("CM", "发评论 模板直发 跳过：还没存过成功模板")
            return null
        }
        fun decode(kv: String): Pair<String, String>? {
            val i = kv.indexOf('=')
            if (i <= 0) return null
            val k = kv.substring(0, i)
            val v = runCatching { java.net.URLDecoder.decode(kv.substring(i + 1), "UTF-8") }
                .getOrDefault(kv.substring(i + 1))
            return k to v
        }
        val query = LinkedHashMap<String, String>()
        if (tplUrl.contains('?')) {
            val qs = tplUrl.substringAfter('?').substringBefore('#')
            for (kv in qs.split('&')) {
                val pp = decode(kv) ?: continue
                if (pp.first == "a_bogus") continue
                if (pp.first == "reply_id" || pp.first == "reply_to_reply_id") continue
                query[pp.first] = pp.second
            }
        }
        if (query.isEmpty()) return null
        if (query.containsKey("aweme_id")) query["aweme_id"] = awemeId
        if (query.containsKey("text")) query["text"] = text
        val ms = runCatching { DouyinSign.cookieValue("msToken") }.getOrDefault("")
        if (ms.length > 20) query["msToken"] = ms
        // ★ 25.63.33：模板里的设备指纹字段可能还是旧会话存的，按当前 cookie 刷新一遍
        runCatching { DouyinSign.verifyFp(web) }.getOrNull()?.takeIf { it.isNotBlank() }?.let { v ->
            if (query.containsKey("verifyFp")) query["verifyFp"] = v
            if (query.containsKey("fp")) query["fp"] = v
        }
        runCatching { DouyinSign.webId(web) }.getOrNull()?.takeIf { it.isNotBlank() }?.let { v ->
            if (query.containsKey("webid")) query["webid"] = v
        }
        runCatching { DouyinSign.uifid(web) }.getOrNull()?.takeIf { it.isNotBlank() }?.let { v ->
            if (query.containsKey("uifid")) query["uifid"] = v
        }

        val body = LinkedHashMap<String, String>()
        for (kv in tplBody.split('&')) {
            val pp = decode(kv) ?: continue
            if (pp.first == "reply_id" || pp.first == "reply_to_reply_id") continue
            body[pp.first] = pp.second
        }
        if (body.isEmpty()) return null
        body["aweme_id"] = awemeId
        body["text"] = text
        body["text_extra"] = "[]"
        body["comment_send_celltime"] = (2200 + (System.currentTimeMillis() % 2400)).toString()
        body["comment_video_celltime"] = (600 + (System.currentTimeMillis() % 1200)).toString()
        val form = body.entries.joinToString("&") { (k, v) ->
            k + "=" + java.net.URLEncoder.encode(v, "UTF-8")
        }
        // 不导航，只把当前文档路径临时改成视频页，让 XHR 的 Referer 对得上；
        // 发完立刻改回原路径 —— 否则这只页若正停在别的视频详情 DOM 上，
        // 地址写着 B 而 DOM 还是 A，后续楼中楼点击法会误判「已经在这条视频上」。
        val oldPath = runCatching {
            DouyinSign.unquote(DouyinSign.eval(web, "((location.pathname||'/')+(location.search||'')).slice(0,300)"))
        }.getOrDefault("/").ifBlank { "/" }
        runCatching {
            DouyinSign.eval(
                web,
                "(function(){try{history.replaceState(null,'','/video/$awemeId');return '1'}catch(e){return '0'}})()",
            )
        }
        val csrf = runCatching { DouyinSign.cookieValue("passport_csrf_token") }.getOrDefault("")
        val hdrs = if (csrf.isBlank()) emptyMap() else mapOf("x-secsdk-csrf-token" to csrf)
        // 页面真实发出的地址是 /aweme/v1/web/comment/publish（**没有尾斜杠**），
        // 以前写死成 /publish/，服务端会当成另一条路由直接 403 空包。
        val tplPath = run {
            val p0 = tplUrl.substringBefore('?').substringBefore('#')
            val p1 = afterHost(p0)
            if (p1.startsWith("/")) p1 else "/$p1"
        }
        DebugLog.log(
            "CM",
            "发评论 模板直发 开始 aweme=$awemeId q=${query.size}个 b=${body.size}个 path=$tplPath " +
                "form=${form.take(220)}",
        )
        // ★ 25.63.34：模板重放分三种发法依次试 —— 25.63.33 只重签了 a_bogus，
        //   回包一直是 {"comment":null,"status_code":8}（写接口业务校验不过）。
        //   ① 用 DYSign.secsdkSign 按当前 uifid/时间戳重算 x-secsdk-web-signature（去掉模板里
        //      上次留下的旧 timestamp / 旧签名），再签 a_bogus；
        //   ② 干脆不手签，像 GET 那样交给页面自己的 SDK 钩子补签名；
        //   ③ 老写法（原样模板参数 + 只重签 a_bogus），兜底。
        suspend fun sendVariant(tag: String, refreshSecsdk: Boolean, signBody: Boolean, stripSec: Boolean): JSONObject? {
            val q = LinkedHashMap(query)
            if (stripSec) {
                q.remove("x-secsdk-web-signature")
                q.remove("timestamp")
                if (refreshSecsdk) q.remove("uifid")
            }
            val raw = runCatching {
                DouyinSign.xhrPost(
                    web, tplPath, q, form, 8_000, hdrs,
                    signBody = signBody, refreshSecsdk = refreshSecsdk,
                )
            }.getOrNull()
            val jo = runCatching { JSONObject(raw ?: "") }.getOrNull()
            val c0 = jo?.optInt("status_code", -1) ?: -1
            DebugLog.log(
                "CM",
                "发评论 模板直发[$tag] 回包=${raw?.take(180) ?: "null"} code=$c0",
            )
            if (c0 == 0 && jo?.optJSONObject("comment") != null) return jo
            return null
        }
        var o: JSONObject? = sendVariant("secsdk", refreshSecsdk = true, signBody = false, stripSec = true)
        if (o == null) o = sendVariant("plain", refreshSecsdk = false, signBody = false, stripSec = true)
        if (o == null) o = sendVariant("abogus", refreshSecsdk = false, signBody = true, stripSec = false)
        runCatching {
            DouyinSign.eval(
                web,
                "(function(){try{history.replaceState(null,''," + org.json.JSONObject.quote(oldPath) +
                    ");return '1'}catch(e){return '0'}})()",
            )
        }
        o ?: return null
        val code = o.optInt("status_code", -1)
        val cj = o.optJSONObject("comment")
        val cid = cj?.optString("cid").orEmpty()
        DebugLog.log(
            "CM",
            "发评论 模板直发 明细 code=$code msg=${o.optString("status_msg").take(40)} cid=$cid " +
                "aweme=${cj?.optString("aweme_id").orEmpty()} status=${cj?.optInt("status", -999)} " +
                "text=${cj?.optString("text").orEmpty().take(20)}",
        )
        if (code != 0 || cj == null || cid.isBlank()) return null
        return runCatching { parseComment(cj, "mine", 0, withReplies = false) }.getOrNull()
            ?: Comment(id = cid, user = myName(), avatar = myAvatar(), text = text, likes = "0")
    }

    /**
     * ★ 25.63.28：楼中楼回复专用发布。
     * 照搬上一次「页面自己发成功」的 query / body 形状，只换 aweme_id、text 和
     * reply_id / reply_to_reply_id，用页面里注的 DYSign 重新签 a_bogus 后由视频页上下文发出。
     */
    private suspend fun publishReplyByTemplate(
        web: WebView,
        awemeId: String,
        text: String,
        replyId: String,
        replyToReplyId: String,
    ): Comment? {
        val t0 = System.currentTimeMillis()
        val onVideo = runCatching {
            DouyinSign.unquote(DouyinSign.eval(web, "location.href")).contains("/video/$awemeId")
        }.getOrDefault(false)
        if (!onVideo) {
            val nav = runCatching {
                DouyinSign.navigate(web, "https://www.douyin.com/video/$awemeId", 12_000)
            }.getOrDefault(false)
            DebugLog.log("CM", "楼中楼回复 导航视频页=$nav 耗时=${System.currentTimeMillis() - t0}ms")
            if (nav) runCatching { DouyinSign.awaitDetailBody(web, 600, 5_000) }
        }
        var tplUrl = lastPubReqUrl
        var tplBody = lastPubReqBody
        if (tplUrl.isBlank() || tplBody.isBlank()) {
            tplUrl = runCatching { Prefs.str("dy_pub_tpl_url", "") }.getOrDefault("")
            tplBody = runCatching { Prefs.str("dy_pub_tpl_body", "") }.getOrDefault("")
        }
        fun decode(kv: String): Pair<String, String>? {
            val i = kv.indexOf('=')
            if (i <= 0) return null
            val k = kv.substring(0, i)
            val v = runCatching { java.net.URLDecoder.decode(kv.substring(i + 1), "UTF-8") }
                .getOrDefault(kv.substring(i + 1))
            return k to v
        }
        val query = LinkedHashMap<String, String>()
        if (tplUrl.contains('?')) {
            val qs = tplUrl.substringAfter('?').substringBefore('#')
            for (kv in qs.split('&')) {
                val pp = decode(kv) ?: continue
                if (pp.first != "a_bogus") query[pp.first] = pp.second
            }
        }
        if (query.isEmpty()) {
            // 没模板：拿页面最近一条 /aweme/v1/web/ 请求的 query 当底子，补上发布口必备字段
            runCatching { DouyinSign.pageApiQuery(web) }.getOrNull()?.let { m ->
                for ((k, v) in m) if (k != "a_bogus") query[k] = v
            }
            query.putIfAbsent("app_name", "aweme")
            query.putIfAbsent("enter_from", "video_detail")
            query.putIfAbsent("previous_page", "video_detail")
        }
        if (query.containsKey("aweme_id")) query["aweme_id"] = awemeId
        if (query.containsKey("text")) query["text"] = text
        if (query.containsKey("reply_id")) query["reply_id"] = replyId
        if (query.containsKey("reply_to_reply_id")) query["reply_to_reply_id"] = replyToReplyId.ifBlank { "0" }
        val ms = runCatching { DouyinSign.cookieValue("msToken") }.getOrDefault("")
        if (ms.length > 20) query["msToken"] = ms
        runCatching { DouyinSign.verifyFp(web) }.getOrNull()?.takeIf { it.isNotBlank() }?.let { v ->
            if (query.containsKey("verifyFp")) query["verifyFp"] = v
            if (query.containsKey("fp")) query["fp"] = v
        }
        runCatching { DouyinSign.webId(web) }.getOrNull()?.takeIf { it.isNotBlank() }?.let { v ->
            if (query.containsKey("webid")) query["webid"] = v
        }
        runCatching { DouyinSign.uifid(web) }.getOrNull()?.takeIf { it.isNotBlank() }?.let { v ->
            if (query.containsKey("uifid")) query["uifid"] = v
        }
        val body = LinkedHashMap<String, String>()
        if (tplBody.isNotBlank()) {
            for (kv in tplBody.split('&')) {
                val pp = decode(kv) ?: continue
                body[pp.first] = pp.second
            }
        }
        if (body.isEmpty()) {
            body["comment_send_celltime"] = (2200 + (System.currentTimeMillis() % 2400)).toString()
            body["comment_video_celltime"] = (600 + (System.currentTimeMillis() % 1200)).toString()
            body["one_level_comment_rank"] = "-1"
            body["paste_edit_method"] = "non_paste"
        }
        body["aweme_id"] = awemeId
        body["text"] = text
        body["text_extra"] = "[]"
        body["reply_id"] = replyId
        body["reply_to_reply_id"] = replyToReplyId.ifBlank { "0" }
        val form = body.entries.joinToString("&") { (k, v) ->
            k + "=" + java.net.URLEncoder.encode(v, "UTF-8")
        }
        val csrf = runCatching { DouyinSign.cookieValue("passport_csrf_token") }.getOrDefault("")
        val hdrs = if (csrf.isBlank()) emptyMap() else mapOf("x-secsdk-csrf-token" to csrf)
        DebugLog.log(
            "CM",
            "楼中楼回复 模板 q=${query.size}个 b=${body.size}个 模板源=${if (tplBody.isNotBlank()) "已存" else "现拼"} " +
                "回复主=${replyId.take(18)} 子=${replyToReplyId.ifBlank { "0" }.take(18)} 在视频页=$onVideo",
        )
        val tplPath = if (tplUrl.isNotBlank()) {
            val p0 = tplUrl.substringBefore('?').substringBefore('#')
            val p1 = afterHost(p0)
            if (p1.startsWith("/")) p1 else "/$p1"
        } else "/aweme/v1/web/comment/publish"
        val raw = runCatching {
            DouyinSign.xhrPost(web, tplPath, query, form, 12_000, hdrs, signBody = true)
        }.getOrNull()
        DebugLog.log("CM", "楼中楼回复 回包=${raw?.take(220) ?: "null"}")
        val o = runCatching { JSONObject(raw ?: "") }.getOrNull() ?: return null
        val code = o.optInt("status_code", -1)
        val cj = o.optJSONObject("comment")
        val cid = cj?.optString("cid").orEmpty()
        DebugLog.log(
            "CM",
            "楼中楼回复 回包明细 code=$code msg=${o.optString("status_msg").take(40)} cid=$cid " +
                "aweme=${cj?.optString("aweme_id").orEmpty()} reply=${cj?.optString("reply_id").orEmpty()}/" +
                "${cj?.optString("reply_to_reply_id").orEmpty()} text=${cj?.optString("text").orEmpty().take(20)}",
        )
        if (code != 0 || cid.isBlank() || cj == null) return null
        return runCatching { parseComment(cj, "mine", 0, withReplies = false) }.getOrNull()
            ?: Comment(id = cid, user = "", avatar = "", text = text, likes = "0")
    }

    /**
     * ★ 25.63.28：回复发完后到楼中楼接口核验 cid 是否真的挂在这条评论下面。
     */
    private suspend fun verifyReplyVisible(
        web: WebView,
        awemeId: String,
        parentId: String,
        cid: String,
    ): Boolean? {
        if (cid.isBlank()) return null
        var fetched = false
        var wait = 350L
        for (round in 0 until 3) {
            kotlinx.coroutines.delay(wait)
            wait = 900L
            val ms = runCatching { DouyinSign.cookieValue("msToken") }.getOrDefault("")
                .takeIf { it.length > 20 } ?: ""
            val wid = runCatching { DouyinSign.cookieValue("webid") }.getOrDefault("")
                .takeIf { it.length >= 15 } ?: ""
            val q = linkedMapOf(
                "device_platform" to "webapp", "aid" to "6383", "channel" to "channel_pc_web",
                "item_id" to awemeId, "comment_id" to parentId, "cut_version" to "1",
                "cursor" to "0", "count" to "20", "item_type" to "0",
                "update_version_code" to "170400", "pc_client_type" to "1",
                "pc_libra_divert" to "Windows", "version_code" to "170400", "version_name" to "17.4.0",
                "cookie_enabled" to "true", "screen_width" to "1920", "screen_height" to "1080",
                "browser_language" to "zh-CN", "browser_platform" to "Win32",
                "browser_name" to "Chrome", "browser_version" to "131.0.0.0", "browser_online" to "true",
                "engine_name" to "Blink", "engine_version" to "131.0.0.0", "os_name" to "Windows",
                "os_version" to "10", "cpu_core_num" to "8", "device_memory" to "8",
                "platform" to "PC", "downlink" to "10", "effective_type" to "4g",
                "round_trip_time" to "50", "webid" to wid, "msToken" to ms,
            )
            val body = runCatching {
                withTimeoutOrNull(6_000) {
                    DouyinSign.xhr(web, "/aweme/v1/web/comment/list/reply/", q, 5_000)
                }
            }.getOrNull()
            if (body.isNullOrBlank()) continue
            val o = runCatching { JSONObject(body) }.getOrNull() ?: continue
            val arr = o.optJSONArray("comments") ?: continue
            fetched = true
            for (i in 0 until arr.length()) {
                val c = arr.optJSONObject(i) ?: continue
                if (c.optString("cid") == cid) return true
            }
        }
        return if (fetched) false else null
    }

    /**
     * ★ 25.63.27：发完评论，回头在评论列表里把这个 cid 找一遍。
     * 返回 true=列表里真有这条；false=列表拉到了但没有它；null=列表没拉下来，核验不了。
     */
    private suspend fun verifyCommentVisible(web: WebView, awemeId: String, cid: String): Boolean? {
        if (cid.isBlank()) return null
        var fetched = false
        var wait = 350L
        for (round in 0 until 3) {
            kotlinx.coroutines.delay(wait)
            wait = 900L
            val page = runCatching {
                withTimeoutOrNull(6_000) { comments(web, awemeId, 0, 50) }
            }.getOrNull()
            if (page != null && page.list.isNotEmpty()) {
                fetched = true
                if (page.list.any { it.id == cid }) return true
                // 有的版本自己刚发的那条会排在第二页，再翻一页看看
                val p2 = runCatching {
                    withTimeoutOrNull(5_000) { comments(web, awemeId, 50, 20) }
                }.getOrNull()
                if (p2 != null && p2.list.any { it.id == cid }) return true
            }
        }
        return if (fetched) false else null
    }

    /**
     * ★ 24.68：把一张图交给抖音页面自己上传。
     * 做法是把 base64 分块写进页面变量，再在页面里拼成 File 塞进 <input type=file> 并派发 change —
     * 上传走的是页面自己的通道（签名、token、cookie 全是官方的），比我们自己拼 multipart 靠谱得多。
     * 返回 OK=已交给页面 / CLICK=先点了页面的图片按钮，下一轮再试 / NOFILE=页面没有图片入口
     */
    private suspend fun injectCommentImage(web: WebView, b64: String, mime: String): String {
        runCatching { DouyinSign.eval(web, "window.__cmImg=''") }
        var i = 0
        val step = 160_000
        while (i < b64.length) {
            val part = b64.substring(i, minOf(i + step, b64.length))
            val ok = runCatching {
                DouyinSign.eval(web, "window.__cmImg += \"" + part + "\";1")
            }.isSuccess
            if (!ok) return "CHUNKFAIL"
            i += step
        }
        val js = "(function(){try{" +
            "var inp=document.querySelector('input[type=file]');" +
            "if(!inp){" +
            "var els=document.querySelectorAll('div,span,button,label,i');" +
            "for(var i=0;i<els.length;i++){var e=els[i];" +
            "var t=(e.getAttribute('aria-label')||'')+' '+(e.title||'');" +
            "var r=e.getBoundingClientRect();" +
            "if(r.width>0&&r.height>0&&/图片|相册|photo|image/i.test(t)){e.click();return 'CLICK'}}" +
            "return 'NOFILE'}" +
            "var b=atob(window.__cmImg),u=new Uint8Array(b.length);" +
            "for(var j=0;j<b.length;j++)u[j]=b.charCodeAt(j);" +
            "var f=new File([u],'cheers.jpg',{type:'" + mime + "'});" +
            "var dt=new DataTransfer();dt.items.add(f);" +
            "inp.files=dt.files;" +
            "inp.dispatchEvent(new Event('change',{bubbles:true}));" +
            "return 'OK'}catch(e){return 'ERR:'+String(e).slice(0,50)}})()"
        return runCatching { DouyinSign.unquote(DouyinSign.eval(web, js)) }.getOrDefault("ERR")
    }

    /** ★ 24.68：等页面上传完（评论框里出现预览缩略图、且没有「上传中」字样） */
    private suspend fun awaitCommentImageUpload(web: WebView): String {
        val probe = "(function(){try{" +
            "var busy=/上传中|正在上传/.test(document.body.innerText||'');" +
            "var n=document.querySelectorAll('img[src^=\"blob:\"]').length;" +
            "return (busy?'BUSY':'IDLE')+'|'+n}catch(e){return 'ERR|0'}})()"
        for (i in 0 until 18) {
            kotlinx.coroutines.delay(700)
            val r = runCatching { DouyinSign.unquote(DouyinSign.eval(web, probe)) }.getOrDefault("ERR|0")
            if (r.startsWith("IDLE|") && r.removePrefix("IDLE|").toIntOrNull().let { (it ?: 0) > 0 }) {
                return "OK"
            }
        }
        return "TIMEOUT"
    }

    /** 楼中楼：某一条评论下面的回复（同样是分页的） */
    suspend fun replies(        web: WebView,
        awemeId: String,
        commentId: String,
        cursor: Int = 0,
        count: Int = 20,
        /** 这条评论在网页上标着的「展开 N 条回复」，点按钮时要按这个数找 */
        expectReply: Int = 0,
        /** 这条评论的正文和用户名：页面上找不到评论 id（节点压根不写 id），只能靠正文认人 */
        expectText: String = "",
        expectUser: String = "",
        /** 这条评论在主列表里排第几（0 起）。4917 条评论的视频，光靠一屏屏翻永远够不着 */
        expectIndex: Int = -1,
    ): CommentPage {
        // ★ 25.19：整段期间举牌「这只 WebView 我在用」，feed 的自动补货先让路
        replyBusy = true
        try {
            val page = repliesInner(
                web, awemeId, commentId, cursor, count, expectReply, expectText, expectUser, expectIndex,
            )
            // 一条通路试完统一落一条日志：设置里能直接导出来看是哪一档出了空
            DebugLog.log(
                "REPLY",
                "楼中楼结果 item=$awemeId cid=$commentId 拿到=${page.list.size}条 " +
                    "more=${page.hasMore} 过程=$replyDebug",
            )
            return page
        } finally {
            replyBusy = false
        }
    }

    /**
     * 24.47 新增：老接口直连兜底 —— `iesdouyin` 的 v2 comment/list/reply。
     *
     * 为什么值得试：新接口（/aweme/v1/web/comment/list/reply/）在 24.45/24.46 的日志里表现是
     * 「页面自己每次只要 count=3」「点了展开更多十次一包都没钩到」。这条老接口不吃 a_bogus，
     * 一次能要 50 条，抓到就直接够看，不依赖点页面按钮。
     */
    private suspend fun repliesLegacy(
        web: WebView,
        awemeId: String,
        commentId: String,
        count: Int = 50,
    ): List<Comment> = withContext(Dispatchers.IO) {
        val out = ArrayList<Comment>()
        val ck = runCatching { DouyinSign.cookie() }.getOrDefault("")
        var cursor = 0
        for (page in 0 until 3) {
            val url = "https://www.iesdouyin.com/web/api/v2/comment/list/reply/?" +
                "item_id=$awemeId&comment_id=$commentId&cursor=$cursor&count=$count&aid=1128"
            val req = okhttp3.Request.Builder()
                .url(url)
                .header("User-Agent", DouyinSign.DESKTOP_UA)
                .header("Referer", "https://www.douyin.com/video/$awemeId")
                .apply { if (ck.isNotBlank()) header("Cookie", ck) }
                .build()
            val body = runCatching {
                client.newCall(req).execute().use { it.body?.string().orEmpty() }
            }.getOrDefault("")
            if (body.isBlank() || body.trimStart().startsWith("<")) break
            val t = runCatching { JSONObject(body) }.getOrNull() ?: break
            val arr = t.optJSONArray("comments") ?: break
            if (arr.length() == 0) break
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(parseComment(o, "L${page}_$i", cursor, withReplies = false))
            }
            cursor = t.optInt("cursor", cursor + arr.length())
            if (t.optInt("has_more", 0) != 1) break
        }
        out.distinctBy { it.id }
    }

    private suspend fun repliesInner(
        web: WebView,
        awemeId: String,
        commentId: String,
        cursor: Int,
        count: Int,
        expectReply: Int = 0,
        expectText: String = "",
        expectUser: String = "",
        expectIndex: Int = -1,
    ): CommentPage {
        // ★ 24.52：模板重放这条路 **一次都没成功过**（24.49/24.50/24.51 日志里全是
        // 3500ms 超时或 200+0 字节），可每条楼中楼都要先白等 3.5 秒 —— 用户说的
        // 「还是要等一会才出来」有一半是它。实测点击法稳定能拿到（37 条 / 83 条），
        // 所以直接跳过模板，先把最快的点击法交出去。
        if (false) {
            val tpl = replyTemplate()
            val got = runCatching { repliesByTpl(web, tpl, awemeId, commentId, expectReply) }
                .getOrDefault(emptyList())
            if (got.isNotEmpty()) {
                replyDebug = "tpl=" + got.size
                return CommentPage(got, got.size, false)
            }
        }
        // 网页版这两个接口都带 verifyFp / fp / webid / msToken，缺哪个都可能 200+空。
        // ★ 25.05：这四样只有下面那几档（手算签名）在用，而那几档已经全停用了，
        // 每展开一条楼中楼却还要在签名页上跑四次 eval —— 25.04 日志里点一次回复
        // 光这一段就 1.7 秒（52.477 → 54.231 才开始点）。这里不再白跑
        val replyFp = ""
        val replyWid = ""
        val replyUifid = ""
        val replyMs = ""
        DebugLog.log(
            "REPLY",
            "楼中楼参数 msToken=${replyMs.length} verifyFp=${replyFp.length} " +
                "webid=${replyWid.length} uifid=${replyUifid.length} 登录=${DouyinSign.loggedIn()}",
        )
        // 这条接口对参数很挑，而且「多给」和「少给」都可能 200 + 空。
        // 网页版实际发的只有 item_id / comment_id / cursor / count（item_type 看版本），
        // aweme_id、cut_version、channel_id 是我们自己加上去的 —— 有些版本反而因此认不出来。
        // 所以按「最少 → 最多」三档各打一次，哪一档先给出非空列表就用哪一档，并把
        // 成功的档位记住（同一个进程后面都走这一档，不用每条评论都试三遍）
        // 照抄网页版真实发出的那一串（开源源码里抓到的原包，主机是 www-hj.douyin.com）：
        // device_platform/aid/channel/item_id/comment_id/cut_version/cursor/count/item_type/
        // update_version_code/version_code=170400/version_name=17.4.0/.../webid/msToken。
        // 关键：真实请求里**没有** aweme_id、channel_id、insert_ids、whale_cut_token、rcFT，
        // 也没有 verifyFp；我们以前把这些全塞进去，服务端就当成伪造请求回 200 + 0 字节。
        // 主评论接口不挑参数，所以以前的写法一直没暴露问题；这条接口挑得厉害。
        fun buildExact(): Map<String, String> = linkedMapOf(
            "device_platform" to "webapp",
            "aid" to "6383",
            "channel" to "channel_pc_web",
            "item_id" to awemeId,
            "comment_id" to commentId,
            "cut_version" to "1",
            "cursor" to cursor.toString(),
            "count" to count.toString(),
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
            "webid" to replyWid,
            "msToken" to replyMs,
        )

        val dbg = StringBuilder()
        // ★ 24.42：先把「页面 XHR + 页面 SDK 现签」这一档放回来（最快，约 1 秒，不用导航 DOM）。
        // 它以前一直被记成「200 + 0 字节」，真正的原因是签名页只有 1 个像素宽
        // （HomePage.DouyinBridge 里的 Modifier.size(1.dp)）：1px 视口下页面的风控 SDK
        // 拿不到正常的 window 尺寸，签出来的包一律被判空。现在视口改成真实屏幕大小，
        // 这一档才是它本来的样子；不行再落到下面的 DOM 点击法。
        run {
            // ★ 24.52：这条路实测只有「200+0 字节」和「3 秒超时」两种结果，一次都没成过，
            // 却要在每条楼中楼前面多花 3 秒。直接置死，第一轮就去点页面（那才是真能成的）。
            replyXhrDead = true
            if (replyXhrDead) {
                dbg.append("x:跳过;")
            } else {
            val ps = linkedMapOf(
                "device_platform" to "webapp",
                "aid" to "6383",
                "channel" to "channel_pc_web",
                "item_id" to awemeId,
                "comment_id" to commentId,
                "cut_version" to "1",
                "cursor" to cursor.toString(),
                "count" to (if (count > 0) count else 20).toString(),
                "item_type" to "0",
            )
            // 3 秒就够：日志里这条每次都是「8000ms 超时」，页面 SDK 压根不回包，
            // 白等 8 秒还把用户卡在那儿。超时一次就记下来，这次进程里不再走它
            val text = runCatching {
                DouyinSign.xhr(web, "/aweme/v1/web/comment/list/reply/", ps, 3_000)
            }.getOrNull()
            if (text == null) replyXhrDead = true
            dbg.append("x:").append(if (text.isNullOrBlank()) "空" else "${text.length}B").append(";")
            val arr = runCatching { JSONObject(text ?: "") }.getOrNull()?.optJSONArray("comments")
            if (arr != null && arr.length() > 0) {
                replyDebug = dbg.toString()
                val list = buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        add(parseComment(o, "r$i", cursor, withReplies = false))
                    }
                }.distinctBy { it.id }
                if (list.isNotEmpty()) {
                    return CommentPage(
                        list = list,
                        cursor = runCatching { JSONObject(text ?: "") }.getOrNull()
                            ?.optInt("cursor", cursor + list.size) ?: (cursor + list.size),
                        hasMore = runCatching { JSONObject(text ?: "") }.getOrNull()
                            ?.optInt("has_more", 0) == 1,
                    )
                }
            }
            }
        }
        // ★ 25.21：接口先行。25.20 日志把「页面现签」这条也证死了：
        // `[API] comment/list/reply 返回 2743ms（签名2601ms） 0字节` —— 那 2.6 秒全花在
        // 轮询 window.a_bogus 上（bdmsInvokeList 那套是 2023 年的接口，现在的网页版
        // 早就不往里写签名了），最后发出去的是**空 a_bogus**，服务端当然回 0 字节。
        // 而同一套手算签名打主评论接口是能拿回 73KB 的（日志每屏都有），所以 signer 没问题，
        // 0 字节只能出在参数 / 风控标记上。这里改用手算签名 + cookie 里真实的
        // msToken / s_v_web_id / webid / uifid 做一套小矩阵，每档只花一次请求（150~300ms），
        // 谁先给出非空列表就用谁；整轮都空就记下来，本次进程不再重试（别每条评论都白等一轮）
        if (!replyApiDead) {
            // ★ 25.22：25.21 日志把上一版四档为什么全空说清楚了 ——
            // `楼中楼 cookie 值 msToken=0 ... webid=0`：WebView 的 douyin.com cookie 里
            // **根本没有 msToken、没有 webid**。所以「v3/v4 带 token」那两档其实一枚都没带上，
            // 四档等于「两档一样的最小包 + 两档一样的 +aweme_id」，全空是必然的。
            // 这次改成用 DouyinSign 那套会「先生成再兜底」的取法（cookie → localStorage →
            // 本地造一个格式合法的 msToken/verifyFp/webid），这才是第一次真正带着 token 去问。
            val msTok = runCatching { DouyinSign.msToken(web) }.getOrDefault("")
            val vFp = runCatching { DouyinSign.verifyFp(web) }.getOrDefault("")
            val wId = runCatching { DouyinSign.webId(web) }.getOrDefault("")
            val ufId = runCatching { DouyinSign.uifid(web) }.getOrDefault("")
            DebugLog.log(
                "REPLY",
                "楼中楼 25.22 参数 msToken=${msTok.length} verifyFp=${vFp.length} " +
                    "webid=${wId.length} uifid=${ufId.length}",
            )
            fun biz(m: MutableMap<String, String>) {
                m["item_id"] = awemeId
                m["comment_id"] = commentId
                m["cut_version"] = "1"
                m["item_type"] = "0"
            }
            fun tokenize(m: MutableMap<String, String>) {
                if (msTok.isNotBlank()) m["msToken"] = msTok
                if (vFp.isNotBlank()) {
                    m["verifyFp"] = vFp
                    m["fp"] = vFp
                }
                if (wId.isNotBlank()) m["webid"] = wId
                if (ufId.isNotBlank()) m["uifid"] = ufId
            }
            /** 页面自己刚发出去的那一串 /aweme/v1/web/ 请求参数（含它真实的指纹与 token） */
            val pqRaw = runCatching { DouyinSign.pageApiQuery(web) }.getOrDefault(emptyMap())
            DebugLog.log("REPLY", "楼中楼 页面真实参数=${pqRaw.size}个")
            fun pageQuery(): MutableMap<String, String> {
                if (pqRaw.isEmpty()) return linkedMapOf()
                val m = linkedMapOf<String, String>()
                pqRaw.forEach { (k, v) -> if (k != "a_bogus" && v.isNotBlank()) m[k] = v }
                return m
            }
            suspend fun oneTry(tag: String, params: Map<String, String>): CommentPage? {
                val tree = runCatching {
                    get(
                        web,
                        "/aweme/v1/web/comment/list/reply/",
                        params,
                        referer = "https://www.douyin.com/video/$awemeId",
                    )
                }.getOrNull()
                if (tree == null) {
                    dbg.append(tag).append(":空;")
                    return null
                }
                val arr = tree.optJSONArray("comments")
                dbg.append(tag).append(":n=").append(arr?.length() ?: -1).append(";")
                if (arr == null || arr.length() == 0) return null
                val list = buildList {
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let {
                            add(parseComment(it, "r$i", cursor, withReplies = false))
                        }
                    }
                }.distinctBy { it.id }
                if (list.isEmpty()) return null
                return CommentPage(
                    list = list,
                    cursor = tree.optInt("cursor", cursor + list.size),
                    hasMore = tree.optInt("has_more", 0) == 1,
                )
            }
            val tries = buildList {
                // p1：页面真实那一串（指纹、msToken 全是它自己的），只换业务字段
                val pq = pageQuery()
                if (pq.isNotEmpty()) {
                    biz(pq)
                    pq["cursor"] = cursor.toString()
                    pq["count"] = "20"
                    add("p1页面真实" to pq)
                }
                // p2：标准 baseParams + 真正带上的 msToken/verifyFp/webid/uifid
                val p2 = baseParams(0, 20).also {
                    biz(it); tokenize(it)
                }
                add("p2带token" to p2)
                // p3：同上但要得少
                val p3 = baseParams(0, 3).also {
                    biz(it); tokenize(it)
                }
                add("p3带token少" to p3)
                // p4：再叠一个 aweme_id（有些版本两个 id 都要）
                val p4 = baseParams(0, 20).also {
                    biz(it); tokenize(it); it["aweme_id"] = awemeId
                }
                add("p4带aweme" to p4)
            }
            for ((tag, ps) in tries) {
                val page = oneTry(tag, ps)
                if (page != null) {
                    replyDebug = dbg.toString()
                    DebugLog.log("REPLY", "楼中楼接口 $tag 拿到 ${page.list.size} 条 cid=$commentId")
                    return page
                }
            }
            replyApiDead = true
            DebugLog.log("REPLY", "楼中楼接口四档全空 $dbg cid=$commentId")
        }

        // 三档全用手算签名（23.97 日志实证：页面官方签名那条 2.5 秒才算出来、而且照样 0 字节，
        // 每点一次「展开」白等十几秒，先砍掉）。主评论接口用同一套手算签名是能拿到 73KB 的，
        // 所以签名没问题，问题在参数：
        // 0 档：跟主评论接口完全同一套 baseParams（当前版本号），只加 item_id/comment_id/item_type
        // 1 档：0 档去掉 item_type（有些版本带这个反倒认不出来）
        // 2 档：照抄 17.4.0 那一版原包，count=3，主机 www-hj
        // 0/1/2 三档 GET 已经实证四版都是 200 + 0 字节（手算签名在 reply 上必被判空），不再白等 8 秒
        for (lv in listOf(0, 1, 2)) {
            // 三档全部停用（实证 200 + 0 字节），直接跳过，不再白等
            if (lv >= 0) continue
            val host = if (lv == 2) "https://www-hj.douyin.com" else BASE
            val ps = when (lv) {
                0 -> {
                    val m = baseParams(0, 3)
                    m["item_id"] = awemeId
                    m["comment_id"] = commentId
                    m["item_type"] = "0"
                    m
                }
                1 -> {
                    val m = baseParams(0, 3)
                    m["item_id"] = awemeId
                    m["comment_id"] = commentId
                    m
                }
                else -> buildExact() + ("count" to "3")
            }
            val tree = try {
                // Referer 指向这条视频本身：之前一直发首页 Referer，是唯一没换过的变量
                get(
                    web,
                    "/aweme/v1/web/comment/list/reply/",
                    ps,
                    referer = "https://www.douyin.com/video/$awemeId",
                    host = host,
                )
            } catch (e: NeedLogin) {
                throw e
            } catch (e: Throwable) {
                dbg.append("p$lv:").append(e.message?.take(18) ?: "?").append(";")
                null
            } ?: continue
            val arr = tree.optJSONArray("comments")
            if (arr == null) {
                // 有 body、但没有 comments 字段：说明结构不一样，记一下顶层的键，方便定位
                dbg.append("p$lv:no-arr(")
                dbg.append(tree.keys().asSequence().take(4).joinToString(","))
                dbg.append(");")
                continue
            }
            dbg.append("p$lv:n=").append(arr.length()).append(";")
            if (arr.length() == 0) continue
            replyLevel = lv
            replyDebug = dbg.toString()
            val list = buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(parseComment(o, "r$i", cursor, withReplies = false))
                }
            }
            return CommentPage(
                list = list.distinctBy { it.id },
                cursor = tree.optInt("cursor", cursor + arr.length()),
                hasMore = tree.optInt("has_more", 0) == 1,
            )
        }

        // 4 档 POST 表单 / 5 档 aweme_id 换名 GET：24.17 日志两次都是 8000ms 超时，
        // 点一次「展开」先白等 16 秒才轮到真正有戏的点击法。这两档停用，直接走点击法
        for (lv in listOf(4, 5)) {
            if (lv >= 0) continue
            val ps = linkedMapOf(
                "item_id" to awemeId,
                "comment_id" to commentId,
                "cut_version" to "1",
                "cursor" to cursor.toString(),
                "count" to "3",
                "item_type" to "0",
                "msToken" to replyMs,
                "verifyFp" to replyFp,
                "fp" to replyFp,
                "webid" to replyWid,
            )
            if (lv == 5) { ps["aweme_id"] = ps.remove("item_id") ?: awemeId }
            val text = if (lv == 4) {
                runCatching {
                    DouyinSign.xhrPost(
                        web,
                        "/aweme/v1/web/comment/list/reply/",
                        emptyMap(),
                        ps.entries.joinToString("&") { (k, v) -> k + "=" + v },
                        8_000,
                    )
                }.getOrNull()
            } else {
                runCatching { DouyinSign.xhr(web, "/aweme/v1/web/comment/list/reply/", ps, 8_000) }.getOrNull()
            }
            dbg.append("p$lv:").append(if (text.isNullOrBlank()) "空" else "${text.length}B").append(";")
            val t = runCatching { JSONObject(text ?: "") }.getOrNull() ?: continue
            val arr = t.optJSONArray("comments") ?: continue
            dbg.append("n=").append(arr.length()).append(";")
            if (arr.length() == 0) continue
            replyLevel = lv
            replyDebug = dbg.toString()
            val list = buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(parseComment(o, "r$i", cursor, withReplies = false))
                }
            }
            return CommentPage(
                list = list.distinctBy { it.id },
                cursor = t.optInt("cursor", cursor + arr.length()),
                hasMore = t.optInt("has_more", 0) == 1,
            )
        }

        // 兜底那条「主评论接口 + comment_id」也去掉了：日志里它每次都是 n=20/match=0，
        // 白等一次请求，还容易把主评论原样铺进楼中楼里变成重复。
        // 抖音给多少就显示多少，拿不到就交给 UI 显示「已展示 N 条」

        // 页面那条路（真导航视频页 + 页面 XHR）23.96/23.97 日志里每次都是 12 秒超时、
        // 拿回 0 字节，纯粹让「展开回复」多卡十几秒，直接停用；拿不到就交给 UI 说清楚

        // 7 档：照网页版的做法，导航到视频页、点「展开 N 条回复」，让它自己发请求、自己签名，
        // 我们捡它发出去的 JSON；新版网页不发请求、直接渲染，那就读点完之后新冒出来的 DOM 行
        val dom = if (replyPanelFails >= 2) {
            // ★ 25.21：这台机器上评论面板已经连续两次开不出来（日志里都是「评论行=0」），
            // 再导航一次还是十几秒白等，还一直占着 pageLock。这一轮直接跳过，
            // UI 上「展开」秒回，显示接口已经给到的那些楼中楼
            DebugLog.log(
                "REPLY",
                "点击法 连续 $replyPanelFails 次开不出面板，跳过这一轮 item=$awemeId",
            )
            emptyList()
        } else runCatching {
            repliesByClicking(web, awemeId, commentId, expectReply, expectText, expectUser, expectIndex)
        }.getOrDefault(emptyList())
        if (dom.isNotEmpty()) {
            replyDebug = dbg.toString() + "p7:dom=" + dom.size + ";"
            return CommentPage(dom, dom.size, false)
        }
        // ★ 24.49：点击法没拿到，但这一轮很可能已经把模板钩下来了（借别人的回复也算）。
        // 再用模板直接问一次目标评论 —— 这才是「翻 55 屏找不到格子」那几条的正解。
        val tpl2 = replyTemplate()
        if (tpl2.isNotBlank() && tplFails < 1) {
            val got = runCatching { repliesByTpl(web, tpl2, awemeId, commentId, expectReply) }
                .getOrDefault(emptyList())
            if (got.isNotEmpty()) {
                replyDebug = dbg.toString() + "p7→tpl=" + got.size + ";"
                DebugLog.log("REPLY", "点击法落空后模板补上=${got.size}条 cid=$commentId")
                return CommentPage(got, got.size, false)
            }
        }

        replyDebug = dbg.toString()
        return CommentPage(emptyList(), cursor, false)
    }

    /**
     * 楼中楼最后一条路：把签名页真导航到这条视频页，然后用页面里的 **XHR** 发一次请求。
     *
     * 关键区别：抖音自己的 SDK 是全局钩住 XMLHttpRequest 的，页面里发出的 XHR 会被
     * 它现场签上它自己最新那版 a_bogus；fetch 不走那个钩子，只能我们手算，
     * 而楼中楼接口挑签名挑得最狠 —— 手算的一律 200 + 0 字节（日志里长度=0 就是它）。
     */
    /**
     * ★ 25.23：评论行的「自适应取行」脚本。
     *
     * 25.22 日志第一次把页面的真实情况打出来了：
     * `页面实况 om/video/7691558674212582513|body=1343|e2e=feed-comment-icon,comment-list`
     * —— 页面里只有 `comment-list`，**一个 `comment-item` 都没有**。也就是说我们那套行选择器
     * 早就过期了，面板开没开根本判不出来（一直被判成「没开 评论行=0」）。
     * 现在先按老选择器找，找不到就退到 `[data-e2e="comment-list"]` 的直接子节点，
     * 只收「里面有字」的那些。这样无论抖音把行叫什么，只要评论列表渲染出来了就能认出来。
     */
    private val JS_ROWS = "function dyRows(){try{var out=[];" +
        "var s='[data-e2e=\"comment-item\"],[data-e2e*=\"comment-item\"],[data-e2e=\"comment-list-item\"]," +
        "div[class*=\"comment-item\"],[class*=\"commentItem\"]';" +
        "var a=document.querySelectorAll(s);" +
        "for(var i=0;i<a.length;i++){out.push(a[i])}" +
        "if(out.length===0){var cl=document.querySelector('[data-e2e=\"comment-list\"]');" +
        "if(cl){var ch=cl.children;for(var j=0;j<ch.length;j++){" +
        "var tx=(ch[j].innerText||'').trim();if(tx.length>0)out.push(ch[j])}}}" +
        "return out}catch(e){return []}}"

    private fun rowsJs(): String = "(function(){" + JS_ROWS + ";return dyRows()})()"

    private var lastReplyPage = ""

    /**
     * ★ 24.95：签名页**现在**停在哪个视频页上。
     *
     * 以前每展开一条回复都要无条件 navigate 一次（18 秒超时，实际两三秒到十几秒），
     * 而一条视频下往往要点好几条评论的「更多回复」—— 同一支视频的第 2、3 条
     * 全是白等。记下当前页是哪个视频，同一条视频就不再导航，直接接着用这页点。
     */
    @Volatile
    private var replyPageId = ""

    /** 页面 XHR 打楼中楼接口一直不回包：这次进程里不再白等它 */
    private var replyXhrDead = false

    /** ★ 25.21：手算签名 + 真实 cookie 那四档全空：本次进程不再每条评论都试一轮 */
    @Volatile
    private var replyApiDead = false

    /** ★ 25.21：面板连开两次都开不出来（0 评论行）就认了，别再每次白等导航十几秒 */
    @Volatile
    private var replyPanelFails = 0

    // ★ 24.49：页面自己发过的那条 reply URL，留作模板（进程内一份 + 本机一份，重启也在）
    @Volatile
    private var replyTpl = ""

    /** 模板连着失败两次就先别试了：每次白等 6 秒，用户体感就是「等一两分钟」 */
    @Volatile
    private var tplFails = 0

    private fun replyTemplate(): String {
        if (replyTpl.isNotBlank()) return replyTpl
        replyTpl = runCatching { Prefs.str("dy_reply_tpl", "") }.getOrDefault("")
        return replyTpl
    }

    /** 把钩到的 URL 存成模板：a_bogus 是一次性的，必须摘掉，交给页面 SDK 重新签 */
    private fun saveReplyTemplate(url: String) {
        if (!url.contains("comment/list/reply")) return
        val full = if (url.startsWith("http")) url else DouyinSign.BASE + url
        val clean = full.split("&").filterNot { it.startsWith("a_bogus=") }.joinToString("&")
        if (clean == replyTpl) return
        replyTpl = clean
        tplFails = 0
        runCatching { Prefs.put("dy_reply_tpl", clean); Prefs.flush() }
        DebugLog.log("REPLY", "记下回复模板 长度=${clean.length}")
    }

    /** 换掉模板里的某几个参数值，其余（含顺序）一律不动 */
    private fun tplWith(tpl: String, vararg kv: Pair<String, String>): String {
        val head = tpl.substringBefore("?", "")
        val query = tpl.substringAfter("?", "")
        if (query.isBlank()) return tpl
        val map = LinkedHashMap<String, String>()
        query.split("&").forEach { p ->
            if (p.isBlank()) return@forEach
            val k = p.substringBefore("=", "")
            val v = p.substringAfter("=", "")
            map[k] = v
        }
        // 模板里原有的值已经是编码过的，原样保留；只有我们换进去的这几个要编码
        // （msToken 结尾常带 ==，不编码整条 query 就废了）
        kv.forEach { (k, v) -> map[k] = java.net.URLEncoder.encode(v, "UTF-8") }
        map.remove("a_bogus")
        return head + "?" + map.entries.joinToString("&") { (k, v) -> "$k=$v" }
    }

    /**
     * 用模板把某条评论的回复一次要满（count=50，最多翻 4 页）。
     * 这条路不需要在页面上找到那条评论 —— 只要模板在，任何 comment_id 都能直接问。
     */
    private suspend fun repliesByTpl(
        web: WebView,
        tpl: String,
        awemeId: String,
        commentId: String,
        want: Int,
    ): List<Comment> {
        val acc = LinkedHashMap<String, Comment>()
        var cursor = 0
        val target = if (want > 0) want else 20
        // msToken 会轮换，模板里那枚迟早过期：每次重放都换成页面此刻的
        val freshMs = runCatching { DouyinSign.msToken(web) }.getOrDefault("")
        for (page in 0 until 4) {
            val url = tplWith(
                tpl,
                "item_id" to awemeId,
                "comment_id" to commentId,
                "cursor" to cursor.toString(),
                "count" to "50",
            ).let { u -> if (freshMs.isNotBlank()) tplWith(u, "msToken" to freshMs) else u }
            // ★ 24.50：24.49 的模板重放每次都 9 秒超时 —— 因为我把 a_bogus 摘掉后
            // 指望页面 SDK 补签，但 SDK 只签它自己发出的请求，我们 new 出来的 XHR 它不管。
            // 主评论接口一直是**我们手算 a_bogus** 才通的，这里照做：
            // 拿模板那串完整 query（四十来个字段）自己算一遍签名贴上去。
            // 以前手算也失败，是因为参数只写了十来个；现在参数集合跟页面一模一样。
            val query = url.substringAfter("?", "")
            val ab = runCatching { DouyinSign.aBogus(web, query) }.getOrDefault("")
            val signed = if (ab.isBlank()) url else "$url&a_bogus=" +
                java.net.URLEncoder.encode(ab, "UTF-8")
            DebugLog.log("REPLY", "模板重放 第${page + 1}页 参数=${query.split("&").size}个 签名=${ab.length}")
            val body = DouyinSign.xhrRaw(web, signed, 3_500) ?: break
            if (body.isBlank() || body.trimStart().startsWith("<")) break
            val t = runCatching { JSONObject(body) }.getOrNull() ?: break
            val arr = t.optJSONArray("comments") ?: break
            if (arr.length() == 0) break
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val c = parseComment(o, "t$page-$i", cursor, withReplies = false)
                if (c.id.isNotBlank()) acc.putIfAbsent(c.id, c)
            }
            val more = t.optInt("has_more", 0) == 1
            val next = t.optInt("cursor", cursor + arr.length())
            DebugLog.log(
                "REPLY",
                "模板重放 第${page + 1}页 本包=${arr.length()} 累计=${acc.size} 还有=$more 游标=$next",
            )
            if (!more || next <= cursor || acc.size >= target) break
            cursor = next
        }
        return acc.values.toList().also {
            if (it.isEmpty()) tplFails++ else tplFails = 0
        }
    }

    private suspend fun repliesViaPage(
        web: WebView,
        awemeId: String,
        params: Map<String, String>,
    ): JSONObject? {
        // 同一个视频的其它评论再展开时，页面已经停在它上面了，不必再导航一次（一次 12 秒太贵）
        val navOk = if (lastReplyPage == awemeId) {
            true
        } else {
            runCatching { DouyinSign.navigate(web, "https://www.douyin.com/video/$awemeId", 12_000) }
                .getOrDefault(false)
                .also { if (it) lastReplyPage = awemeId }
        }
        DebugLog.log("REPLY", "导航到视频页 ready=$navOk item=$awemeId")
        if (!navOk) return null
        kotlinx.coroutines.delay(600)
        val body = DouyinSign.xhr(web, "/aweme/v1/web/comment/list/reply/", params) ?: return null
        if (body.isBlank()) return null
        if (body.trimStart().startsWith("<")) {
            DebugLog.log("REPLY", "xhr 回来的是 HTML，按没有处理")
            return null
        }
        return runCatching { JSONObject(body) }.getOrNull()
    }

    /**
     * 楼中楼最贴近网页版的一条路：不自己发请求，而是让抖音网页自己发。
     *
     * 网页版的「展开 N 条回复」是页面内部的按钮，点下去它会用自己那套最新签名发
     * `/aweme/v1/web/comment/list/reply/`，然后把结果渲染出来。我们把签名页导航到这条
     * 视频页、钩住 XMLHttpRequest 和 fetch，再按「展开 N 条回复」点一下，直接拿到它自己
     * 发出去的那份 JSON —— 这是唯一跟网页版完全同源的取法（手算签名在这个接口上必被判空）。
     *
     * 24.18 日志实证：点了展开、页面也确实变了，但钩子一次都没响（地址为空）—— 说明新版
     * 网页是拿主评论包里自带的回复数据直接渲染的，压根不发 reply 请求。所以这里不再死等
     * 钩子：点完就把评论区的 DOM 前后对比一遍，新冒出来的那几条就是楼中楼，直接读文字。
     */
    /**
     * ★ 25.13：评论面板一打开就先把签名页暖起来。
     *
     * 25.12 及以前，第一次点「看全部 N 条回复」要现导航到视频页（2~10 秒）、等评论入口、
     * 把评论面板点开，这些都干完了才轮到去找那一格按钮 —— 用户体感就是「展开还是有点慢」。
     * 这些活其实跟「展开哪一条」无关，完全可以趁用户在看评论时先做完。
     *
     * 预热成功之后 replyPageId 已经是这条视频，点击法开头那句复用判断直接命中，
     * 点下去就只剩「找格子 → 点 → 收包」。
     *
     * 失败一律吞掉：预热只是省时间，不影响正常那条路。
     */
    suspend fun warmReplyPage(web: WebView, awemeId: String) {
        // ★ 25.19：预热整条路停用。日志 21:32:58~21:33:23 说明白了：
        // 预热 21:33:00 把评论面板开出来，等用户真点下去（21:33:10 左右），面板已经被
        // feed 那头刷走/关掉了 —— 点击法于是「面板二次打开 结果=没开」，接着在空页面上
        // 翻 55 屏（十几秒）、一条回复都没拿到。宁可每次老老实实重新导航（多 1.5~2 秒），
        // 也不能拿一个随时会被别人改掉的页面当起点
        if (awemeId.isBlank()) return
        DebugLog.log("REPLY", "预热已停用（25.19），改为点击时现导航 item=$awemeId")
    }

    /**
     * ★ 25.63.26：抖新楼中楼直接走这套「页面点击法」（老抖音分区实测能出 37/83 条的那条路）。
     * 接口 /aweme/v1/web/comment/list/reply/ 在网页 XHR 下永远 200+0 字节，只有页面自己点
     * 「展开 N 条回复」发出的请求能过风控。使用 pubWeb（发评论专用页），并和发评论共用 pubLock。
     */
    suspend fun repliesByClickingPub(
        web: WebView,
        awemeId: String,
        commentId: String,
        expectReply: Int,
        expectText: String = "",
        expectUser: String = "",
        expectIndex: Int = -1,
    ): List<Comment> = repliesByClicking(
        web, awemeId, commentId, expectReply, expectText, expectUser, expectIndex, false,
    )

    private suspend fun repliesByClicking(
        web: WebView,
        awemeId: String,
        commentId: String,
        expectReply: Int,
        expectText: String = "",
        expectUser: String = "",
        expectIndex: Int = -1,
        /** ★ 25.13：只把签名页备到「能点展开」的状态就交差（预热用，见 warmReplyPage） */
        prepOnly: Boolean = false,
    ): List<Comment> = pubLock.withLock {
        // 上一次调过别的视频就先回去，页面停在旧视频上点按钮会拿到别人的回复
        // ★ 24.95：页面本来就停在这条视频上就不导航了（同一条视频连点几条评论的
        // 「更多回复」时，省掉每一次 2~10 秒的白等）。
        // ★ 25.19：不再复用页面。24.95 那套「页面已经在这条视频上就不导航」，前提是
        // 这只 WebView 只有我们在用；实际 feed 的补货、弹幕、预取都在动同一只页面，
        // 等用户真点下去时它早就不在视频页/面板也关了，复用判断却还给 true。
        // 现在一律重新导航一遍，代价两三秒，换来的是「每次都能展出来」
        val onIt = false
        val ok = if (onIt) {
            true
        } else {
            runCatching {
                DouyinSign.navigate(web, "https://www.douyin.com/video/$awemeId", 12_000)
            }.getOrDefault(false)
        }
        DebugLog.log("REPLY", "点击法 导航视频页 ready=$ok 复用=$onIt item=$awemeId")
        if (!ok) return@withLock emptyList()
        replyPageId = awemeId
        // 等详情真渲染出来（空壳页上点不到评论图标，钩子自然一次都不会响）
        // ★ 24.51：这里原来给 14 秒，日志里出现「详情页就绪 正文=… 耗时=13576ms 重载=true」——
        // 一条回复要白等十三秒。评论面板只要求评论图标/评论行挂出来，不必等正文齐，
        // 所以改成直接盯这两样，一般 1 秒内就绪，最多等 6 秒。
        var pageReady = false
        for (w in 0 until 14) {
            val n = runCatching {
                DouyinSign.unquote(
                    DouyinSign.eval(
                        web,
                        "(String(document.querySelectorAll('[data-e2e=\"comment-item\"]," +
                            "div[class*=\"comment-item\"],[class*=\"commentItem\"],[data-e2e*=\"comment-item\"],[data-e2e=\"comment-list-item\"],[data-e2e=\"comment-icon\"]," +
                            "[data-e2e=\"feed-comment-icon\"],[class*=\"comment-icon\"]').length))",
                    ),
                )
            }.getOrDefault("0").toIntOrNull() ?: 0
            if (n > 0) {
                pageReady = true
                break
            }
            kotlinx.coroutines.delay(if (w < 6) 300 else 500)
        }
        DebugLog.log("REPLY", "点击法 评论入口就绪=$pageReady item=$awemeId")
        // 复用的页面本来就把评论挂出来了，不用再等那 600ms
        // ★ 25.05：新导航的也只要 200ms —— 上面已经确认评论入口挂出来了
        if (!onIt) kotlinx.coroutines.delay(200)

        // 钩子只装一次；同时把页面里的视频静音暂停，别在后台出声
        val hook = "(function(){try{window.__rp='';window.__rpUrl='';" +
            "if(!window.__hooked){window.__hooked=1;" +
            "var O=XMLHttpRequest.prototype.open,S=XMLHttpRequest.prototype.send;" +
            "XMLHttpRequest.prototype.open=function(m,u){try{this.__u=String(u||'')}catch(e){};return O.apply(this,arguments)};" +
            "XMLHttpRequest.prototype.send=function(b){var s=this;try{if(s.__u.indexOf('comment/list/reply')>=0){" +
            "s.addEventListener('load',function(){try{window.__rp=s.responseText;window.__rpUrl=s.__u}catch(e){}});}}catch(e){};" +
            "return S.apply(this,arguments)};" +
            "var F=window.fetch;window.fetch=function(u,o){var p=String((u&&u.url)||u||'');" +
            "var r=F.apply(this,arguments);try{if(p.indexOf('comment/list/reply')>=0){" +
            "r.then(function(res){try{res.clone().text().then(function(t){window.__rp=t;window.__rpUrl=p})}catch(e){}});}}catch(e){};" +
            "return r};}" +
            "var vs=document.querySelectorAll('video');for(var i=0;i<vs.length;i++){try{vs[i].muted=true;vs[i].pause()}catch(e){}}" +
            "return 1}catch(e){return -1}})()"
        runCatching { DouyinSign.eval(web, hook) }

        // 评论面板默认是收起的：先把「评论」那个入口点开。
        // 24.44：原来这里 e.click()（合成事件），面板常常关着不动（日志「面板二次打开 结果=没开」）
        // 现在只判断开没开 + 取坐标，点由 Kotlin 用原生触摸发
        val openProbe = "(function(){try{" + JS_ROWS + ";" +
            "var cnt=dyRows().length;" +
            "if(cnt>0)return '9';" +
            "var cands=['[data-e2e=\"feed-comment-icon\"]','[data-e2e=\"comment-icon\"]'," +
            "'[data-e2e=\"video-comment-icon\"]','[class*=\"comment-icon\"]'];" +
            "var el=null;" +
            "for(var i=0;i<cands.length&&!el;i++){var a=document.querySelectorAll(cands[i]);" +
            "for(var j=0;j<a.length;j++){var r=a[j].getBoundingClientRect();" +
            "if(r.width>8&&r.height>8&&r.top>0){el=a[j];break}}}" +
            "if(!el){var all=document.querySelectorAll('div,span,p,button');" +
            "for(var k=0;k<all.length;k++){var e=all[k];if(e.children.length>1)continue;" +
            "var t=(e.innerText||'').replace(/\\s+/g,'');" +
            "if(/^评论\\d*$/.test(t)&&t.length<=8){var r2=e.getBoundingClientRect();" +
            "if(r2.width>8&&r2.height>8){el=e;break}}}}" +
            // 24.46：桌面版入口不一定带 data-e2e，也不写「评论」两个字，按 aria-label/类名兜一层
            "if(!el){var a3=document.querySelectorAll('[aria-label],[data-e2e],[class*=\"comment\"],[class*=\"Comment\"]');" +
            "for(var m=0;m<a3.length;m++){var e3=a3[m];" +
            "var lab=(e3.getAttribute&&((e3.getAttribute('aria-label')||'')+(e3.getAttribute('data-e2e')||'')+(e3.className||'')))||'';" +
            "if(lab.indexOf('comment')<0&&lab.indexOf('Comment')<0)continue;" +
            "var r5=e3.getBoundingClientRect();" +
            "if(r5.width>10&&r5.height>10&&r5.top>0&&r5.left>0){el=e3;break}}}" +
            "if(!el)return '0';" +
            "try{el.scrollIntoView({block:'center'})}catch(e){}" +
            // ★ 25.20：把命中的节点留在页面里（__cel），下面「页面内事件串」要用它
            "window.__cel=el;" +
            "var r3=el.getBoundingClientRect();" +
            "window.__cxy=[r3.left+r3.width/2,r3.top+r3.height/2,window.innerWidth,window.innerHeight];" +
            "return '1'}catch(e){return '-1'}})()"
        suspend fun panelCount(): Int = runCatching {
            DouyinSign.unquote(
                DouyinSign.eval(
                    web,
                    "(String(" + rowsJs() + ".length))",
                ),
            )
        }.getOrDefault("0").toIntOrNull() ?: 0

        // 把「鼠标」挪到画面中间。桌面版抖音右侧那一排操作按钮是 hover 才展开的，
        // 一只永远没有鼠标的隐藏页里它多半压根没渲染 —— 25.19 日志里
        // 「打开评论面板 结果=0」（连入口都找不到）最可能就是它
        suspend fun hoverCenter() {
            runCatching {
                DouyinSign.eval(
                    web,
                    "(function(){try{var x=innerWidth*0.5,y=innerHeight*0.55;" +
                        "var t=document.elementFromPoint(x,y);if(!t)return 0;" +
                        "['mouseover','mouseenter','mousemove','pointerover','pointermove']" +
                        ".forEach(function(n){try{t.dispatchEvent(new MouseEvent(n," +
                        "{bubbles:true,cancelable:true,clientX:x,clientY:y,view:window}))}catch(e){}});" +
                        "return 1}catch(e){return 0}})()",
                )
            }
        }

        // ① 页面内事件串：不做坐标换算、不看命中测试，直接把整套 mouse/pointer
        // 序列派给目标节点。24.44 那次只发了 el.click() 一个事件就下结论说合成事件
        // 不认 —— React 的代理要的是 down/up/click 成套，这里补全
        val jsClick = "(function(){try{var el=window.__cel;if(!el)return '0';" +
            "var r=el.getBoundingClientRect(),x=r.left+r.width/2,y=r.top+r.height/2;" +
            "function D(T,n,ex){var o={bubbles:true,cancelable:true,composed:true,view:window," +
            "clientX:x,clientY:y,screenX:x,screenY:y,button:0,buttons:0};" +
            "if(ex){for(var k in ex)o[k]=ex[k]}" +
            "try{el.dispatchEvent(new T(n,o))}catch(e){try{el.dispatchEvent(new MouseEvent(n,o))}catch(e2){}}}}" +
            "D(MouseEvent,'mouseover');D(MouseEvent,'mouseenter');D(MouseEvent,'mousemove');" +
            "D(PointerEvent,'pointerover',{pointerId:1,pointerType:'mouse',isPrimary:true});" +
            "D(PointerEvent,'pointerdown',{pointerId:1,pointerType:'mouse',isPrimary:true,buttons:1});" +
            "D(MouseEvent,'mousedown',{buttons:1});" +
            "D(PointerEvent,'pointerup',{pointerId:1,pointerType:'mouse',isPrimary:true});" +
            "D(MouseEvent,'mouseup');D(MouseEvent,'click');" +
            "return '1'}catch(e){return '-1'}})()"

        var panelNow = panelCount()
        var how = if (panelNow > 0) "本来就是开的" else ""
        if (panelNow <= 0) {
            hoverCenter()
            kotlinx.coroutines.delay(300)
            for (round in 0 until 3) {
                val st = runCatching { DouyinSign.unquote(DouyinSign.eval(web, openProbe)) }.getOrDefault("0")
                if (st == "9") {
                    panelNow = panelCount()
                    if (panelNow > 0) {
                        how = "本来就是开的"
                        break
                    }
                }
                if (st == "1") {
                    runCatching { DouyinSign.eval(web, jsClick) }
                    for (w in 0 until 10) {
                        kotlinx.coroutines.delay(250)
                        panelNow = panelCount()
                        if (panelNow > 0) break
                    }
                    if (panelNow > 0) {
                        how = "页面内点"
                        break
                    }
                    if (tapByJs(web, openProbe, keepCxy = true)) {
                        for (w in 0 until 10) {
                            kotlinx.coroutines.delay(250)
                            panelNow = panelCount()
                            if (panelNow > 0) break
                        }
                        if (panelNow > 0) {
                            how = "原生点"
                            break
                        }
                    }
                }
                // 换一轮：再唤一次 hover、把入口滚到画面中间重来
                hoverCenter()
                runCatching {
                    DouyinSign.eval(
                        web,
                        "(function(){try{var el=window.__cel;if(el)el.scrollIntoView({block:'center'});" +
                            "return 1}catch(e){return 0}})()",
                    )
                }
                kotlinx.coroutines.delay(500)
            }
        }
        DebugLog.log("REPLY", "点击法 打开评论面板 结果=${how.ifBlank { "没开" }} 评论行=$panelNow item=$awemeId")

        // ★ 25.19：面板压根没开就别往下走。以前照样去翻 55 屏（二十秒），pageLock 一直
        // 被占着，用户连点几条全排队，看着就是「点了没反应、还一条都出不来」。
        // 日志 21:33:13「面板二次打开 结果=没开」→ 21:33:23「翻了=55 屏 命中=」就是这段空转
        if (panelNow <= 0) {
            // ★ 25.22：到这里为止，日志一直说不清「面板到底开没开」—— 我们只知道自己那套
            // 选择器一行都没匹配上。这一次把页面此刻的真实情况打出来：地址、正文长度、
            // 页面上真实存在的 data-e2e 值（只留含 comment 的）。下一份日志就能直接判定
            // 是「面板没开」还是「开了但抖音改了 DOM 命名」
            runCatching {
                val info = DouyinSign.unquote(
                    DouyinSign.eval(
                        web,
                        "(function(){try{" + JS_ROWS + ";" +
                            "var s=[];var es=document.querySelectorAll('[data-e2e]');" +
                            "for(var i=0;i<es.length;i++){var v=es[i].getAttribute('data-e2e')||'';" +
                            "if(v.toLowerCase().indexOf('comment')>=0&&s.indexOf(v)<0)s.push(v)}" +
                            "var cl=document.querySelector('[data-e2e=\"comment-list\"]');" +
                            "return (location.href.slice(-28))+'|body='+(document.body?document.body.innerText.length:0)" +
                            "+'|rows='+dyRows().length+'|cl='+(cl?cl.children.length:-1)" +
                            "+'|e2e='+s.slice(0,8).join(',')}catch(e){return 'ERR'}})()",
                    ),
                )
                DebugLog.log("REPLY", "点击法 页面实况 $info item=$awemeId")
            }
            // ★ 25.21：25.20 的「页面现签兜底」删掉了。日志里它是
            // `返回 2743ms（签名2601ms） 0字节` —— pageABogus 那套 bdmsInvokeList 早失效，
            // 2.6 秒全在轮询一个永远是空的 window.a_bogus，发出去的 a_bogus 是空的。
            // 参数矩阵已经在本函数开头（repliesInner）用真实 cookie 试过了，这里没成才走到这，
            // 就别再白等这 2.6 秒，直接让 UI 显示现有的预览楼中楼
            replyPanelFails += 1
            DebugLog.log(
                "REPLY",
                "点击法 面板没开，放弃（本进程第 $replyPanelFails 次） item=$awemeId",
            )
            replyPageId = ""
            return@withLock emptyList()
        }
        replyPanelFails = 0

        // ★ 25.13：预热到这里就够了 —— 页面已停在这条视频、评论面板已开、钩子已装。
        // 用户点「看全部 N 条回复」时再从这儿往下走（不导航、不重点面板），省掉那 2~10 秒
        if (prepOnly) return@withLock emptyList()

        // 点之前先把此刻评论区的每一行文本记下来：点完多出来的那几条就是楼中楼
        val DOM = "(function(){try{" + JS_ROWS + ";" +
            "var es=dyRows();var out=[];" +
            "for(var i=0;i<es.length;i++){var t=(es[i].innerText||'').split('\\n');" +
            "var a=[];for(var j=0;j<t.length;j++){var s=t[j].replace(/\\s+/g,' ').trim();if(s)a.push(s)}" +
            "out.push(a.join('\\u0001'))}return JSON.stringify(out)}catch(e){return '[]'}})()"
        suspend fun snap(): List<String> = runCatching {
            val raw = DouyinSign.unquote(DouyinSign.eval(web, DOM))
            val a = JSONArray(raw)
            (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() }
        }.getOrDefault(emptyList())
        val before = snap()

        // 关键一步：在页面里找到「这条评论」自己那一格。
        // 以前按评论 id 找，但抖音网页的评论节点上根本不写 id —— 日志里
        // 「定位评论格 cid=… 结果=0」全是没找到，于是退回「点第一个展开按钮」，
        // 那永远是别人的评论，展开的是别人的回复（18 轮 DOM新增=0 就是这么来的）。
        // 现在改成认正文：正文是我们自己从接口拿的，页面上一定长得一样。
        // 24.42：认正文之前先把表情码剥掉。接口给的是 "[捂脸]太好了"，网页上渲染成一张
        // 表情图、纯文本里根本没有那五个字 —— 以前带着它去比对，永远差几个字，
        // 「定位评论格 结果=0」就是这么来的（于是永远展开的是别人的回复）。
        // 24.44：两边都做同一套「净化」再比对。日志里「定位并点 结果=0 翻了=12 屏」那几条，
        // 正文都带标点/表情/换行（「第二天拉粑粑的时候，那场」「作弊技巧：开赛之前先炫5」），
        // 页面 innerText 里表情变成图、标点还在，逐字比就永远差几个字 —— 找不到格子，
        // 于是有时候能展开、有时候什么都没显示
        val wantTxt = expectText
            .replace(Regex("\\[[^\\]]{1,12}\\]"), "")
            .replace(Regex("[^\\p{L}\\p{N}]"), "")
            .take(10)
        val wantUsr = expectUser.replace(Regex("[^\\p{L}\\p{N}]"), "").take(8)
        val findTap = "(function(){try{" + JS_ROWS + ";" +
            // ★ 25.06：清钩子并进同一次 eval。原来每轮先单独跑一趟「清钩子」再跑这一趟，
            // 55 轮就是 55 趟白花的 JSBridge 往返（一趟 40~80ms，加起来两三秒）
            "window.__rp='';window.__rpUrl='';" +
            "var want=" + org.json.JSONObject.quote(wantTxt) + ",user=" + org.json.JSONObject.quote(wantUsr) + ";" +
            "var wantN=" + expectReply + ";" +
            // 页面这一侧也做同一套净化：去掉表情码、标点、空白，只留字和数字
            "function cl(s){return (s||'').replace(/\\[[^\\]]{1,12}\\]/g,'').replace(/[^0-9A-Za-z\\u4e00-\\u9fff]/g,'')}" +
            // 24.48：页面把长评论折叠成「…全文」、表情变图、换行变空格，逐字比对几乎必失手。
            // 这里改成「按 want 的 3 字切片命中率」打分：10 个字里命中 5 片以上就算同一条。
            "function ov(t,w){if(!t||!w||w.length<3)return 0;var hit=0,all=0;" +
            "for(var i=0;i+3<=w.length;i++){all++;if(t.indexOf(w.slice(i,i+3))>=0)hit++}" +
            "return all>0?hit/all:0}" +
            "var es=dyRows();var best=null,sc=0;" +
            "for(var i=0;i<es.length;i++){var raw=es[i].innerText||'';var t=cl(raw);var s=0;" +
            "if(user&&t.indexOf(user)>=0)s+=2;" +
            "if(want.length>=4&&t.indexOf(want)>=0)s+=5;" +
            "else if(want.length>=6&&t.indexOf(want.slice(0,6))>=0)s+=3;" +
            "else{var o=ov(t,want);if(o>=0.6)s+=4;else if(o>=0.4)s+=2}" +
            // 行里已经写着「展开 N 条回复」且 N 对得上：再给一分（同屏好几条时靠它区分）
            "if(wantN>0&&raw.indexOf('展开'+(wantN)+'条回复')>=0)s+=1;" +
            "if(s>sc){sc=s;best=es[i]}}" +
            // ★ 24.52：没命中就**在同一次 eval 里顺手往下滚一屏**。原来是「找一次 +
            // 滚一次」两次 eval，45 屏就是 90 次往返；合成一次能把扫屏时间砍掉约四成
            "if(!best||sc<2){window.__chost=null;window.__pre='';" +
            "try{var r0=dyRows();var it0=r0.length?r0[0]:null;var pp=it0?it0.parentElement:null,kk=0;" +
            "while(pp&&kk<10){if(pp.scrollHeight>pp.clientHeight+40&&pp.clientHeight>120){" +
            "pp.scrollTop=pp.scrollTop+Math.max(280,pp.clientHeight*0.9);break}pp=pp.parentElement;kk++}" +
            "if(!pp||kk>=10)window.scrollBy(0,window.innerHeight*0.9)}catch(e){}" +
            "return '0'}" +
            "window.__chost=best;window.__pre=(best.innerText||'');" +
            // 只认叶子级的「展开 N 条回复」：整块容器 innerText 里也有这几个字，
            // 以前先匹配到的就是容器，点上去等于点了个空
            "var xs=best.querySelectorAll('*'),b=null;" +
            "for(var j=0;j<xs.length;j++){var x=xs[j];" +
            "var tx=(x.innerText||'').replace(/\\s+/g,'');" +
            "if(tx.length>12)continue;" +
            "if(/^(展开|共)?\\d+条回复$/.test(tx)||tx.indexOf('展开')===0||" +
            "String(x.className||'').indexOf('comment-reply-expand-btn')>=0){b=x}}" +
            "if(!b){window.__cbtn=null;return '2'}" +
            "window.__cbtn=b;" +
            "try{b.scrollIntoView({block:'center'})}catch(e){}" +
            "var r=b.getBoundingClientRect();" +
            "var cx=r.left+r.width/2,cy=r.top+r.height/2;" +
            // 屏幕上那个点最上面盖着谁：有些版本按钮上压着一层透明点击层，
            // 事件发给按钮本身不生效，得发给真正被点到的那一层
            "var top=null;try{top=document.elementFromPoint(cx,cy)}catch(e){}" +
            "var el=(top&&(b.contains(top)||top.contains(b)))?top:b;" +
            "window.__tapinfo=(el?((el.innerText||'').slice(0,16)+'|'+String(el.className||'').slice(0,24)):'none');" +
            // 不在页面里造事件了：只把坐标存下来，交给 Kotlin 用原生触摸点下去
            // （JS 造的 MouseEvent 页面那套 React 代理不认，24.42 日志里点完 DOM=0）
            "window.__cxy=[cx,cy,window.innerWidth,window.innerHeight];" +
            "return '1'}catch(e){return '9'}})()"
        // 列表是虚拟滚动的：目标评论多半不在头 8 条里，一屏屏往下翻着找
        // 24.50：容器判定放宽。以前只认 overflowY 恰好等于 auto/scroll，
        // 这一版桌面页是 overlay（日志「按第N条跳转 结果=2」就是没找到容器、
        // 退化成 window.scrollTo，等于根本没滚），于是翻 55 屏也停在原地。
        val scrollPanel = "(function(){try{" + JS_ROWS + ";" +
            "var r0=dyRows();var it=r0.length?r0[0]:null;" +
            "if(!it)return '0';var p=it.parentElement,n=0;" +
            "while(p&&n<10){" +
            "if(p.scrollHeight>p.clientHeight+40&&p.clientHeight>120){" +
            "p.scrollTop=p.scrollTop+Math.max(280,p.clientHeight*0.9);return '1'}" +
            "p=p.parentElement;n++}" +
            "try{window.scrollBy(0,window.innerHeight*0.9);return '2'}catch(e){}" +
            "return '3'}catch(e){return '-1'}})()"
        var host = "0"
        var scrolled = 0
        // ★ 25.06：从进这个函数到出结果的总耗时，落一行日志，方便和上一版对账
        val t0 = android.os.SystemClock.elapsedRealtime()
        // 先把评论面板滚回顶部，否则可能在列表中间
        // ★ 25.18：回到 240ms —— 150ms 时列表还没滚到顶，后面「按第 N 条」那一下是在错的
        // 起点上估的，越估越偏，最后整条链路空手而归
        runCatching { DouyinSign.eval(web, "(function(){try{" + JS_ROWS + ";var r0=dyRows();var it=r0.length?r0[0]:null;if(!it)return 0;var p=it.parentElement,n=0;while(p&&n<10){if(p.scrollHeight>p.clientHeight+40&&p.clientHeight>120){p.scrollTop=0;break}p=p.parentElement;n++}return 1}catch(e){return 0}})()") }
        kotlinx.coroutines.delay(240)
        // ★ 24.45：这条评论在主列表里排第几，就直接按平均行高估算 scrollTop 跳过去。
        // 以前是从顶部一屏屏往下翻 26 屏（≈130 条），碰上 4917 条评论的视频（日志里那个
        // 「点赞没毛病是吧」的视频）根本到不了目标那一条，于是「翻了=26 屏 命中=」空手而归。
        // 24.51：先确认评论行真的挂出来了再跳。日志里「按第8条跳转 结果=0」就是
        // 那一刻一条评论行都没有（面板还在骨架屏），跳了个空 → 后面全盘皆输
        for (w in 0 until 6) {
            val n = runCatching {
                DouyinSign.unquote(
                    DouyinSign.eval(web, "(String(" + rowsJs() + ".length))"),
                )
            }.getOrDefault("0").toIntOrNull() ?: 0
            if (n > 0) break
            kotlinx.coroutines.delay(500)
        }
        if (expectIndex > 1) {
            val jump = "(function(){try{" + JS_ROWS + ";" +
                "var r0=dyRows();var it=r0.length?r0[0]:null;" +
                "if(!it)return '0';var p=it.parentElement,n=0;" +
                "while(p&&n<10){if(p.scrollHeight>p.clientHeight+40&&p.clientHeight>120)break;p=p.parentElement;n++}" +
                "var idx=" + expectIndex + ";" +
                "if(p&&n<10){var es=dyRows();" +
                "var h=0,c=0;for(var i=0;i<es.length&&i<6;i++){var r=es[i].getBoundingClientRect();" +
                "if(r.height>30){h+=r.height;c++}}" +
                "if(c>0)h=h/c;else h=150;" +
                "p.scrollTop=Math.max(0,idx*h-p.clientHeight*0.35);return '1'}" +
                "try{window.scrollTo(0,idx*150);return '2'}catch(e){}return '3'}catch(e){return '9'}})()"
            val jr = runCatching { DouyinSign.unquote(DouyinSign.eval(web, jump)) }.getOrDefault("-")
            kotlinx.coroutines.delay(450)
            DebugLog.log("REPLY", "点击法 按第${expectIndex}条跳转 结果=$jr")
            if (jr == "0") {
                // 还是没有评论行：再等一会儿重跳一次
                kotlinx.coroutines.delay(800)
                val jr2 = runCatching { DouyinSign.unquote(DouyinSign.eval(web, jump)) }.getOrDefault("-")
                kotlinx.coroutines.delay(600)
                DebugLog.log("REPLY", "点击法 按第${expectIndex}条重跳 结果=$jr2")
            }
        }
        // 24.51：模板重放实测每次都是 6 秒超时（自己算 a_bogus 打这个接口，网关直接挂住），
        // 所以只给一次机会、3.5 秒；失败就整个进程不再试，省下每条 6 秒的干等
        // （用户说的「要等一两分钟」里，一半是这个）
        val maxRound = 55
        for (round in 0 until maxRound) {
            // 钩子在 findTap 里一并清（25.06），这里不再单独跑一趟 eval
            host = runCatching { DouyinSign.unquote(DouyinSign.eval(web, findTap)) }.getOrDefault("0")
            if (host == "1" || host == "2") break
            // 滚动已经在 findTap 内部做掉了（同一次 eval），这里只计数
            scrolled++
            // ★ 25.18：回退到 25.13 的 180/110。25.15 压到 110/85 之后，虚拟列表还没把新行
            // 画出来就被下一次「找 + 滚」越过去了 —— 楼中楼直接展不出来（用户 21:21 的录屏）。
            // 这个等待买的就是「同一屏的 DOM 已经换好」，压不得
            kotlinx.coroutines.delay(if (scrolled < 12) 180 else 110)
        }
        val hitInfo = runCatching {
            DouyinSign.unquote(DouyinSign.eval(web, "(window.__tapinfo||'')"))
        }.getOrDefault("")
        DebugLog.log(
            "REPLY",
            "点击法 定位并点 结果=$host 翻了=$scrolled 屏 认的正文=「${wantTxt}」/「$wantUsr」 命中=$hitInfo",
        )
        val tap = host

        // 24.42 日志实证：按钮的文本已经命中了（「展开4条回复」），但那一下是
        // JS 造的 MouseEvent，页面里的 React 事件代理不认，点完 DOM 一条都没多。
        // 这里改成「原生手指」：用 WebView 自己的 dispatchTouchEvent 按坐标点下去，
        // 页面收到的就是真人触摸那一整套 pointer/touch/click。
        if (host == "1") {
            val cxy = runCatching {
                org.json.JSONArray(
                    DouyinSign.unquote(DouyinSign.eval(web, "(window.__cxy?JSON.stringify(window.__cxy):'')")),
                )
            }.getOrNull()
            var tapped = false
            if (cxy != null && cxy.length() >= 4) {
                tapped = runCatching {
                    DouyinSign.tapCss(
                        web,
                        cxy.optDouble(0).toFloat(),
                        cxy.optDouble(1).toFloat(),
                        cxy.optDouble(2).toFloat(),
                        cxy.optDouble(3).toFloat(),
                    )
                }.getOrDefault(false)
            }
            DebugLog.log("REPLY", "点击法 原生触摸=$tapped 坐标=${cxy?.toString() ?: "无"}")
        }

        if (host != "1") {
            val retry = "(function(){try{window.__rp='';window.__rpUrl='';" +
                "function cl(s){return (s||'').replace(/\\[[^\\]]{1,12}\\]/g,'').replace(/[^0-9A-Za-z\\u4e00-\\u9fff]/g,'')}" +
                "var c='[data-e2e=\"comment-item\"],div[class*=\"comment-item\"],[class*=\"commentItem\"],[data-e2e*=\"comment-item\"],[data-e2e=\"comment-list-item\"]';" +
                "var es=document.querySelectorAll(c);var ev=null;" +
                "var want=" + org.json.JSONObject.quote(wantTxt) + ";" +
                "for(var i=0;i<es.length;i++){var t=cl(es[i].innerText);" +
                "if(want.length>=4&&t.indexOf(want)>=0){ev=es[i];break}}" +
                "if(!ev){return '0'}" +
                "try{ev.scrollIntoView({block:'center'})}catch(e){}" +
                "var r=ev.getBoundingClientRect();" +
                "window.__cxy=[r.left+8,r.top+r.height/2,window.innerWidth,window.innerHeight];" +
                "return '1'}catch(e){return '9'}})()"
            val r2 = runCatching { DouyinSign.unquote(DouyinSign.eval(web, retry)) }.getOrDefault("-1")
            if (r2 == "1") {
                val cxy = runCatching {
                    org.json.JSONArray(
                        DouyinSign.unquote(DouyinSign.eval(web, "(window.__cxy?JSON.stringify(window.__cxy):'')")),
                    )
                }.getOrNull()
                if (cxy != null && cxy.length() >= 4) {
                    runCatching {
                        DouyinSign.tapCss(
                            web,
                            cxy.optDouble(0).toFloat(),
                            cxy.optDouble(1).toFloat(),
                            cxy.optDouble(2).toFloat(),
                            cxy.optDouble(3).toFloat(),
                        )
                    }
                }
            }
            DebugLog.log("REPLY", "点击法 定位评论格 结果=重试 $r2")
            // ★ 24.49：目标那一格实在找不到（7399 条评论的视频里翻 55 屏也够不着）。
            // 但我们要的其实只是**一条页面自己发出去的 reply URL**：随便点开一条
            // 靠前的「展开 N 条回复」，把那条 URL 钩下来存成模板，
            // 真正的目标评论随后用模板直接问接口，根本不用在页面上找到它。
            if (replyTemplate().isBlank()) {
                val anyJs = "(function(){try{window.__rp='';window.__rpUrl='';" +
                    "var xs=document.querySelectorAll('*');" +
                    "for(var i=0;i<xs.length;i++){var x=xs[i];" +
                    "if(x.children.length>0)continue;" +
                    "var t=(x.innerText||'').replace(/\\s+/g,'');" +
                    "if(!/^展开\\d+条回复$/.test(t))continue;" +
                    "var r=x.getBoundingClientRect();" +
                    "if(r.width<4||r.height<4||r.top<0)continue;" +
                    "window.__cxy=[r.left+r.width/2,r.top+r.height/2,window.innerWidth,window.innerHeight];" +
                    "return '1'}return '0'}catch(e){return '9'}})()"
                val ok = tapByJs(web, anyJs)
                DebugLog.log("REPLY", "点击法 借一条回复取模板 点中=$ok")
                if (ok) {
                    var w = 0
                    while (w < 10) {
                        kotlinx.coroutines.delay(400)
                        val u = runCatching {
                            DouyinSign.unquote(DouyinSign.eval(web, "(window.__rpUrl||'')"))
                        }.getOrDefault("")
                        if (u.isNotBlank()) {
                            saveReplyTemplate(u)
                            break
                        }
                        w++
                    }
                }
            }
        }

        // 两条线一起等：①钩到页面自己发的 reply 包就解析 JSON；
        // ②没有包（新版是直接渲染的）就看那一格 DOM 多出来的几行，读它们的文字。
        var raw = ""
        var rows: List<String> = emptyList()
        var hostLines: List<String> = emptyList()
        var tries = 0
        // ★ 25.06：一轮只跑一次 eval。原来「钩到的包 / 那一格现在的文字 / 点之前的文字」
        // 分三次往返，每轮白花两趟 JSBridge（一趟 40~80ms），14 轮下来就是一两秒。
        // 现在一次性拿回三段，Kotlin 侧再拆
        val pollJs = "(function(){try{return JSON.stringify([window.__rp||''," +
            "(window.__chost?window.__chost.innerText:''),(window.__pre||'')])}catch(e){return '[]'}})()"
        // 24.50：没点中目标格（host!=1）时不会有任何包，等满 14 轮（7 秒）纯属白等
        while (tries < (if (host == "1") 14 else 6)) {
            // ★ 25.18：回到 300ms 一探。25.15 压到 180ms 时探得太早，页面那头还在滚/还没渲染，
            // 读到的是空，几轮空转就把「等回复」这段耗光
            kotlinx.coroutines.delay(300)
            val poll = runCatching {
                JSONArray(DouyinSign.unquote(DouyinSign.eval(web, pollJs)))
            }.getOrNull()
            raw = poll?.optString(0).orEmpty()
            if (raw.isNotBlank() && !raw.trimStart().startsWith("<")) break
            // 定点模式：只盯这一条评论那一格的文字，前后对比，新冒出来的就是它的楼中楼
            if (host == "1") {
                val nowTxt = poll?.optString(1).orEmpty()
                val preTxt = poll?.optString(2).orEmpty()
                if (nowTxt.isNotBlank()) {
                    val pre = preTxt.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
                    val now = nowTxt.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
                    // ★ 24.49：以前一冒出两行就 break，网络包还没到就被扔了 ——
                    // 于是永远只读到 DOM 里那一两条，而且模板也存不下来。
                    // 现在包优先：只有等了 2.5 秒还没包，才认 DOM 那几行。
                    if (now.size - pre.size >= 2 && tries >= 7) {
                        hostLines = now.drop(pre.size)
                        break
                    }
                }
            } else if (tries >= 2) {
                // 兜底：找不到那一格（页面属性里不带评论 id）就整页对比
                val now = snap()
                val fresh = now.filter { it.isNotBlank() && before.none { b -> b == it } }
                if (fresh.isNotEmpty() && tries >= 3) { rows = fresh; break }
            }
            // 第一下点完两秒还没动静：坐标重取再点一次（滚动惯性/懒挂载常让第一下落在空白上）
            if (tries == 4 && host == "1" && hostLines.isEmpty() &&
                raw.isBlank()
            ) {
                val again = tapByJs(web, findTap)
                DebugLog.log("REPLY", "点击法 二次原生触摸=$again")
            }
            tries++
        }
        val hookedUrl = runCatching {
            DouyinSign.unquote(DouyinSign.eval(web, "(window.__rpUrl||'')"))
        }.getOrDefault("")
        // ★ 24.49：不管这次目标找没找到，只要页面发过一次 reply 请求，就把那条 URL 存成模板。
        // 下次任何一条评论都能直接问接口，不用再翻屏找格子。
        if (hookedUrl.isNotBlank()) saveReplyTemplate(hookedUrl)
        DebugLog.log(
            "REPLY",
            "点击法 钩到回复包 长度=${raw.length} 轮=$tries DOM新增=${rows.size} 定点行=${hostLines.size} 地址=" +
                hookedUrl,
        )
        // 先别回首页：后面「展开更多回复」还要在这一页上点
        val acc = LinkedHashMap<String, Comment>()
        fun eat(txt: String) {
            if (txt.isBlank() || txt.trimStart().startsWith("<")) return
            val t = runCatching { JSONObject(txt) }.getOrNull() ?: return
            val arr = t.optJSONArray("comments") ?: return
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val c = parseComment(o, "r$i", 0, withReplies = false)
                acc.putIfAbsent(c.id, c)
            }
        }
        eat(raw)
        // ★ 24.46：页面自己发的那个请求固定只要 count=3（日志里那条带 count=3 的 URL 就是它），
        // 所以第一次点「展开」永远只回来 3 条 —— 这就是「只出现几条」的全部原因。
        // 剩下那些靠继续点「展开更多回复 / 查看更多」：每点一次页面再发一包，我们接着钩、接着攒。
        if (acc.size < expectReply) {
            // ★ 25.06：这一版找按钮顺手把坐标一起带回来，并且自己先清掉上一轮的钩子 ——
            // 原来「清钩子」「找按钮取坐标」是两趟 eval，加 Kotlin 再取一次坐标就是三趟；
            // 一条 41 条回复的楼要点十几下，光往返就白花一两秒
            val moreJs = "(function(){try{window.__rp='';window.__rpUrl='';" +
                "var root=window.__chost||document;" +
                "var xs=root.querySelectorAll('*'),b=null;" +
                "for(var i=0;i<xs.length;i++){var x=xs[i];" +
                "var t=(x.innerText||'').replace(/\\s+/g,'');" +
                "if(t.length>24)continue;" +
                // ★ 25.05：网页版「点开 3 条之后」那颗按钮的文案有好几种：
                // 展开更多回复 / 查看更多回复 / 展开剩余 38 条 / 展开38条回复 ——
                // 以前只认前两种，日志里「第2次 没找到按钮，累计=3条」就是它，
                // 于是一条 41 条回复的楼永远只出 3 条。全部认上
                "if(/^(展开更多|查看更多|展开剩余|展开\\d+)/.test(t)){" +
                "var r=x.getBoundingClientRect();if(r.width>4&&r.height>4){b=x}}}" +
                "if(!b)return '0';" +
                "try{b.scrollIntoView({block:'center'})}catch(e){}" +
                "var r2=b.getBoundingClientRect();" +
                "return JSON.stringify([r2.left+r2.width/2,r2.top+r2.height/2,window.innerWidth,window.innerHeight])" +
                "}catch(e){return '9'}})()"
            var rounds = 0
            var stale = 0
            var lastLen = -1
            while (acc.size < expectReply && rounds < 12 && stale < 2) {
                val tapped = runCatching {
                    val arr = JSONArray(DouyinSign.unquote(DouyinSign.eval(web, moreJs)))
                    if (arr.length() < 4) {
                        false
                    } else {
                        DouyinSign.tapCss(
                            web,
                            arr.optDouble(0).toFloat(),
                            arr.optDouble(1).toFloat(),
                            arr.optDouble(2).toFloat(),
                            arr.optDouble(3).toFloat(),
                        )
                    }
                }.getOrDefault(false)
                if (!tapped) {
                    DebugLog.log("REPLY", "展开更多 第${rounds + 1}次 没找到按钮 累计=${acc.size}条")
                    break
                }
                // 24.52：每点一次「展开更多」页面就要发一次 count=3 的请求，等 1 秒太保守，
                // 600ms 足够回包（日志里 reply 请求都是 200~400ms），91 条能省三四秒
                // 24.95：600 → 420ms（日志里 reply 包都是 200~400ms 回）
                // 25.05：420 → 300ms。包回来得晚一点就多等一轮，比每下都干等便宜
                // 25.06：300 → 240ms，并把「包 + 那格文字 + 点之前的文字」合成一趟 eval
                kotlinx.coroutines.delay(240)
                val before = acc.size
                val poll = runCatching {
                    JSONArray(DouyinSign.unquote(DouyinSign.eval(web, pollJs)))
                }.getOrNull()
                val pack = poll?.optString(0).orEmpty()
                eat(pack)
                // 24.47：判断「这一下到底有没有新东西」看那一格文字长度（之前只看 acc，
                // 页面直接渲染的版本 acc 一直是 0，于是空转 10 次、每次白等 1 秒）
                val nowTxt = poll?.optString(1).orEmpty()
                val len = nowTxt.length
                if (acc.size > before || (lastLen >= 0 && len > lastLen)) {
                    stale = 0
                } else {
                    stale++
                }
                lastLen = len
                // 没钩到包：把那一格多出来的行记下来（页面直接渲染的版本就只有这条路）
                if (acc.isEmpty() && host == "1") {
                    val preTxt = poll?.optString(2).orEmpty()
                    val pre = preTxt.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
                    val now = nowTxt.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
                    if (now.size > pre.size) {
                        rows = listOf(now.drop(pre.size).joinToString("\u0001"))
                    }
                }
                rounds++
                DebugLog.log(
                    "REPLY",
                    "展开更多 第$rounds 次 累计=${acc.size}条 期望=$expectReply 那格字长=$len",
                )
            }
        }
        // ★ 24.49：页面一次只放 3 条（它自己的请求就写着 count=3），点「展开更多」又常常
        // 找不到按钮。既然这一轮已经钩到 URL 了，直接用模板把剩下的补齐 —— 一次 50 条。
        // ★ 24.52：模板补齐也停用（同上，一次没成过，白等 3.5 秒）
        if (false && acc.size < expectReply) {
            val top = runCatching {
                repliesByTpl(web, replyTemplate(), awemeId, commentId, expectReply)
            }.getOrDefault(emptyList())
            top.forEach { acc.putIfAbsent(it.id, it) }
            DebugLog.log("REPLY", "模板补齐 累计=${acc.size}条 期望=$expectReply")
        }
        // ★ 24.95：不再每次都「收工回首页」（那一步 12 秒超时，实际又要两三秒）。
        // 页面就停在视频页上，replyPageId 记着是哪一条；下一条评论的「更多回复」
        // 直接接着用这页点，省掉一次导航。别的接口要么走 HTTP，要么自己会导航，不受影响。
        if (acc.isNotEmpty()) {
            // ★ 25.06：整段耗时落一行，装机后直接和上一版对账（25.05 一条 41 条回复的楼要十几秒）
            DebugLog.log(
                "REPLY",
                "点击法 收工 用时=${android.os.SystemClock.elapsedRealtime() - t0}ms " +
                    "拿到=${acc.size}条 期望=$expectReply",
            )
            return@withLock acc.values.toList()
        }
        // 一行条的评论在 DOM 里是「用户名 / 正文 / 时间·地点 / 赞 12 / 回复 / 展开 N 条回复」，
        // 先摊平成一行行，再成对读：用户名 + 下面那一行正文
        val skip = Regex(
            """^(\d{1,2}-\d{2}|刚刚|\d+分钟前|\d+小时前|\d+天前|\d+月前|赞\s*\d*|回复|展开.*|收起|作者|置顶|翻译|分享)$"""
        )
        val lines = (if (hostLines.isNotEmpty()) hostLines else rows.flatMap { it.split('\u0001') })
            .map { it.trim() }
            .filter { it.isNotEmpty() && !skip.matches(it) && !it.contains('·') }
        if (lines.isEmpty()) return@withLock emptyList()
        val out = ArrayList<Comment>()
        var i = 0
        while (i + 1 < lines.size) {
            val u = lines[i]
            val txt = lines[i + 1]
            // 用户名不会太长，正文也不会和用户名长得一样
            if (u.length in 1..24 && txt.length >= 1 && txt != u) {
                out.add(Comment(id = "dom-${out.size}", user = u, avatar = "", text = txt.take(300), likes = ""))
                i += 2
            } else {
                i++
            }
        }
        val domOut = out.distinctBy { it.user + "|" + it.text }
        DebugLog.log(
            "REPLY",
            "点击法 收工(DOM) 用时=${android.os.SystemClock.elapsedRealtime() - t0}ms 拿到=${domOut.size}条",
        )
        return@withLock domOut
    }

    /**
     * 一条评论：文字 + 图片评论 + 表情 + 楼中楼数量。
     * 表情（[捂脸] 这种）在 text_extra 里按 start/end 标出位置，有的版本带 url，
     * 没 url 的就交给 UI 用 emoji 兑；这里两种都解析出来。
     */
    internal fun parseComment(o: JSONObject, idx: String, cursor: Int, withReplies: Boolean = true): Comment {
        val u = o.optJSONObject("user")
        val raw = o.optString("text")
        val img = o.optJSONArray("image_list")?.optJSONObject(0)
        val sticker = o.optJSONObject("sticker")
        val imgUrl = urlList(img?.optJSONObject("origin_url"))
            ?: urlList(img?.optJSONObject("thumb_url"))
            ?: urlList(img?.optJSONObject("download_url"))
            ?: urlList(sticker?.optJSONObject("static_url"))
            ?: urlList(sticker?.optJSONObject("anim_url"))
            ?: ""
        val iw = img?.optInt("width", 0) ?: 0
        val ih = img?.optInt("height", 0) ?: 0

        val emotes = mutableListOf<Emote>()
        val extra = o.optJSONArray("text_extra")
        if (extra != null) {
            for (k in 0 until extra.length()) {
                val e = extra.optJSONObject(k) ?: continue
                val s = e.optInt("start", -1)
                val en = e.optInt("end", -1)
                if (s < 0 || en <= s || en > raw.length) continue
                val token = raw.substring(s, en)
                // 只认 [xxx] 这种表情；#话题# 和 @人 不动
                if (!token.startsWith("[")) continue
                val name = token.trim('[', ']')
                val url = findEmoteUrl(e)
                emotes += Emote(start = s, end = en, name = name, url = url)
            }
        }
        // 有的版本不发 text_extra，只在正文里塞 [捂脸]：这里补一遍，交给 UI 兑 emoji
        if (emotes.isEmpty() && raw.contains('[')) {
            Regex("""\[[^\]]{1,8}\]""").findAll(raw).forEach { m ->
                emotes += Emote(
                    start = m.range.first,
                    end = m.range.last + 1,
                    name = m.value.trim('[', ']'),
                    url = "",
                )
            }
        }
        return Comment(
            id = o.optString("cid").ifBlank { "${idx}_$cursor" },
            user = u?.optString("nickname").orEmpty(),
            avatar = urlList(u?.optJSONObject("avatar_thumb")) ?: "",
            text = raw,
            likes = num(o.opt("digg_count")),
            image = imgUrl,
            imgW = iw,
            imgH = ih,
            emotes = emotes.sortedBy { it.start },
            // 子评论不再往下解析 reply_comment：接口每条都带自己那串 replies，
            // 递归下去就是「阿歪 / Claude / 小勋」无限循环 —— 抖音本身也只铺一层楼中楼
            replyCount = if (!withReplies) 0 else o.optInt("reply_comment_total", 0)
                .let { if (it > 0) it else o.optJSONArray("reply_comment")?.length() ?: 0 },
            replies = if (!withReplies) emptyList() else o.optJSONArray("reply_comment")?.let { ra ->
                buildList {
                    for (k in 0 until ra.length()) {
                        ra.optJSONObject(k)?.let {
                            add(parseComment(it, "${idx}_$k", 0, withReplies = false))
                        }
                    }
                }
            } ?: emptyList(),
            // create_time 是秒；乘 1000 统一成毫秒，UI 那边直接格式化
            createdAt = o.optLong("create_time", 0L).let { if (it in 1..9_999_999_999L) it * 1000 else it },
            replyTo = o.optString("reply_id").let { if (it == "0") "" else it },
            ip = o.optString("ip_label"),
        )
    }

    /** 表情对象里的图：不同版本字段名不一样，扫一遍任何一个子对象里的 url_list 都能用 */
    private fun findEmoteUrl(e: JSONObject): String {
        val keys = listOf("emoticon", "emoji", "sticker", "image", "static_image")
        for (k in keys) {
            val sub = e.optJSONObject(k) ?: continue
            urlList(sub.optJSONObject("origin_url"))?.let { return it }
            urlList(sub.optJSONObject("thumb_url"))?.let { return it }
            urlList(sub.optJSONObject("static_url"))?.let { return it }
            urlList(sub.optJSONObject("anim_url"))?.let { return it }
            urlList(sub)?.let { return it }
        }
        // 再兜一次：任何带 url_list 的字段
        for (k in e.keys()) {
            val sub = e.optJSONObject(k) ?: continue
            urlList(sub)?.let { return it }
        }
        return ""
    }

    fun awemeId(text: String): String? {
        Regex("""(?:video/|modal_id=|item_ids=)(\d{15,20})""").find(text)
            ?.let { return it.groupValues[1] }
        return Regex("""\d{18,20}""").find(text)?.value
    }

    // ------------------------------------------------------------------ 内部

    private fun baseParams(cursor: Int, count: Int, refreshIndex: Int = 0) = linkedMapOf(
        "device_platform" to "webapp",
        "aid" to "6383",
        "channel" to "channel_pc_web",
        "pc_client_type" to "1",
        "pc_libra_divert" to "Windows",
        "version_code" to "190500",
        "version_name" to "19.5.0",
        "cookie_enabled" to "true",
        "screen_width" to "1920",
        "screen_height" to "1080",
        "browser_language" to "zh-CN",
        "browser_platform" to "Win32",
        "browser_name" to "Chrome",
        "browser_version" to "150.0.0.0",
        "browser_online" to "true",
        "engine_name" to "Blink",
        "engine_version" to "150.0.0.0",
        "os_name" to "Windows",
        "os_version" to "10",
        "cpu_core_num" to "8",
        "device_memory" to "8",
        "platform" to "PC",
        "downlink" to "10",
        "effective_type" to "4g",
        "round_trip_time" to "50",
        "count" to count.toString(),
        "cursor" to cursor.toString(),
        // ★ 25.49.35：换一批的开关。实测同一个 cursor=0，refresh_index 0/1/2 回的是
        // 三批完全不重合的货（probe10：重合 0 条）—— 这是「服务端一直回旧片」的正解
        "refresh_index" to refreshIndex.toString(),
    )

    /**
     * ★ 25.49.37：被风控时的自愈顺序改了一下。
     *
     * 先让 `:dycore` 那套纯 HTTP 换一套 ttwid（一个页面都不导航，几十毫秒），换到了就直接重试；
     * 它换不到（库没起来 / 注册接口也没给）才退回老的「真开一次首页」——
     * 那条路会触发导航风暴，还会把网页自己的预加载带起来（收工对账差的那 113MB 就是它），
     * 现在降级成最后手段。
     */
    /** ★ 25.49.38：开首页自愈的时间戳 —— 每次都要真拉一遍 PC 首页（2.6MB、128 个静态请求），必须限流 */
    @Volatile
    private var lastHomeHealAt: Long = 0L

    private suspend fun selfHeal(web: WebView): Boolean {
        val ok = runCatching { DouyinNet.heal() }.getOrDefault(false)
        if (ok) {
            DebugLog.log("DYCORE", "换 ttwid 完成，原样重试一次（没开首页）")
            return true
        }
        // 刚刚才换过 ttwid 还是不认：说明换身份这条路走不通，别接着开首页
        // （25.49.37 的日志：换完 ttwid 重试仍 0 字节 → 回车首页 → 网页 2.6MB / 255 个请求，一点没救回来）
        if (DouyinNet.healedWithin(30_000L)) return false
        // 开首页 10 分钟最多一次：这条路的代价是把整个 PC 站前端拉一遍
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastHomeHealAt < 600_000L) return false
        lastHomeHealAt = now
        DebugLog.log("DYCORE", "ttwid 没救回来，开一次首页自愈（10 分钟内只许一次）")
        return runCatching { DouyinSign.healToHome(web) }.getOrDefault(false)
    }

    private suspend fun get(
        web: WebView,
        path: String,
        params: Map<String, String>,
        /** 部分接口（楼中楼）会挑 Referer：带上具体的视频页比带首页更容易给数据 */
        referer: String? = null,
        /** 抖音网页版有两个同源主机：www 和 www-hj，楼中楼在后者上更愿意给数据 */
        host: String = BASE,
        /** true = 让页面自己的签名 SDK 算（当前有效的那一版）；false = 用本地脚本手算 */
        pageSign: Boolean = false,
        /** ★ 25.49.34：自愈重试过一次就不再重试（避免死循环） */
        retried: Boolean = false,
    ): JSONObject {
        val t0 = android.os.SystemClock.elapsedRealtime()
        val qs = params.entries.joinToString("&") { (k, v) ->
            k + "=" + java.net.URLEncoder.encode(v, "UTF-8")
        }
        var ab = ""
        if (pageSign) ab = runCatching { DouyinSign.pageABogus(web, host + path + "?" + qs) }
            .getOrDefault("")
        if (ab.isBlank()) ab = DouyinSign.aBogus(web, qs)
        val tSign = android.os.SystemClock.elapsedRealtime() - t0
        val url = host + path + "?" + qs + "&a_bogus=" + java.net.URLEncoder.encode(ab, "UTF-8")

        // uifid 网页版是**请求头**带一份的（不是只放 query）；楼中楼这种挑得狠的接口认它
        val uifidHeader = DouyinSign.uifid(web)
        val cookie = buildString {
            append(DouyinSign.cookie())
            // 网页版登录态里的这条 cookie 是大写 UIFID（以前写成小写，等于没带）
            if (uifidHeader.isNotBlank()) append("; UIFID=").append(uifidHeader)
        }

        val body = withContext(Dispatchers.IO) {
            val req = okhttp3.Request.Builder()
                .url(url)
                .header("User-Agent", DouyinSign.API_UA)
                .header("Referer", referer ?: "https://www.douyin.com/")
                .header("Accept", "application/json, text/plain, */*")
                // 网页版签名时会带上这三个 ticket-guard 版本头；楼中楼这类挑得狠的
                // 接口少了它们同样会 200 + 0 字节（逆向文档里这几条是固定常量）
                .header("bd-ticket-guard-web-version", "2")
                .header("bd-ticket-guard-version", "2")
                .header("bd-ticket-guard-iteration-version", "1")
                .apply {
                    if (uifidHeader.isNotBlank()) {
                        header("uifid", uifidHeader)
                        header("UIFID", uifidHeader)
                    }
                }
                .header("Cookie", cookie)
                .build()
            runCatching { client.newCall(req).execute().use { it.body?.string().orEmpty() } }
                .getOrElse {
                    DebugLog.log(
                        "API",
                        "$path 失败 after ${android.os.SystemClock.elapsedRealtime() - t0}ms  " +
                            "签名${tSign}ms  ${it.javaClass.simpleName}: ${it.message?.take(80)}",
                    )
                    throw ApiError("网络失败：${it.message}")
                }
        }
        DebugLog.log(
            "API",
            "$path 返回 ${android.os.SystemClock.elapsedRealtime() - t0}ms（签名${tSign}ms）" +
                " ${body.length}字节",
        )
        // ★ 25.49.10：抖音这边的接口字节单独入账（跟视频流分开），退出分区时一起报出来
        runCatching { com.lihuan.bili.ui.home.DyBytes.addApi(body.length.toLong()) }

        if (body.isBlank()) {
            // ★ 25.49.34：空白文档下被风控（0 字节）→ 真开一次首页自愈再重试
            if (!retried && selfHeal(web)) {
                return get(web, path, params, referer, host, pageSign, true)
            }
            throw ApiError("抖音返回空（可能被风控）")
        }
        val json = runCatching { JSONObject(body) }
            .getOrElse { throw ApiError("返回的不是 JSON：${body.take(40)}") }
        val code = json.optInt("status_code", 0)
        if (code == 2483 || code == 2096) {
            if (!retried && selfHeal(web)) {
                return get(web, path, params, referer, host, pageSign, true)
            }
            throw NeedLogin(json.optString("status_msg"))
        }
        if (code != 0) {
            if (!retried && selfHeal(web)) {
                return get(web, path, params, referer, host, pageSign, true)
            }
            throw ApiError(json.optString("status_msg").ifBlank { "抖音错误码 $code" })
        }
        return json
    }

    /**
     * 收藏/历史/点赞这三种列表，条目有时是裸的 aweme，有时外面套一层 {aweme_info: {...}}，
     * 两种都认（以前只认裸的，收藏页就只显示出一两条，用户说「收藏显示不全」）
     */
    private fun parseMixed(arr: JSONArray, keepNoPlay: Boolean = false): List<Post> = buildList {
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val inner = o.optJSONObject("aweme_info")
                ?: if (o.has("video") || o.has("desc")) o else null
            inner?.let { parse(it, keepNoPlay)?.let { p -> add(p) } }
        }
    }

    // 「抖新」分区（Dy2Api）也要用这份解析，放宽到 internal
    internal fun parseList(arr: JSONArray, keepNoPlay: Boolean = false): List<Post> = buildList {
        for (i in 0 until arr.length()) {
            arr.optJSONObject(i)?.let { o -> parse(o, keepNoPlay)?.let { add(it) } }
        }
    }

    /**
     * 这条 aweme 是不是广告投放。
     *
     * 认的标记（出现任意一个就当广告）：is_ad / is_ads 为真、
     * ad_info / raw_ad_data / ad 这几个对象存在、promotions 非空、
     * aweme_type 属于 1000~1002（抖音站内投放 / 下载引导那几类）、
     * 作者自己挂着 is_ad。
     */
    private fun isAdItem(o: JSONObject): Boolean {
        fun truthy(key: String): Boolean = when (val v = o.opt(key)) {
            is Boolean -> v
            is Number -> v.toInt() != 0
            is String -> v == "1" || v.equals("true", true)
            else -> false
        }
        if (truthy("is_ad") || truthy("is_ads") || truthy("is_advertisement")) return true
        if (o.optJSONObject("ad_info") != null) return true
        if (o.optJSONObject("raw_ad_data") != null) return true
        if (o.optJSONObject("ad") != null) return true
        val promo = o.optJSONArray("promotions")
        if (promo != null && promo.length() > 0) return true
        // 不按 aweme_type 判：那套编号里混着正常的图文/长视频，误杀比漏掉更糟
        val author = o.optJSONObject("author")
        if (author != null) {
            val a = author.opt("is_ad")
            val ad = when (a) {
                is Boolean -> a
                is Number -> a.toInt() != 0
                else -> false
            }
            if (ad) return true
        }
        return false
    }

    private fun parse(o: JSONObject, keepNoPlay: Boolean = false): Post? {
        // ★ 25.49.39：广告条一律不进池。
        // tab/feed 里混着「巨量引擎」那类投放（用户截图里那条「9.9元 能帮你做什么？」），
        // 它们在结构上和普通 aweme 一样，唯一区别就是身上带着 is_ad / ad_info / promotions 这些标记，
        // 不滤掉的话它会被当成普通视频摆进信息流，而且滑不走、还会一直重来
        if (isAdItem(o)) return null
        val video = o.optJSONObject("video") ?: if (keepNoPlay) JSONObject() else return null
        // 23.83：日志实证——play_addr.url_list 里的 CDN 直链（v11-web-prime / v26-web-prime
        // 这类 douyinvod.com 域名）现在全部秒回 403，只有当列表里那条
        // https://www.douyin.com/aweme/v1/play/?video_id=… 的转发地址是通的
        // （302 跳到 CDN，带登录 cookie 放行）。以前按数组顺序试，前两条必 403，
        // 每条还要走完 ExoPlayer 的三次重试退避，二十秒才轮到第三条 —— 就是「黑屏很久才出视频」
        // ★ 24.77：先算出档位表。档位表里那几条是「video_id + ratio」的转发地址，
// 只要 aweme 里带了 bit_rate.uri 就能拼出来 —— 而 play_addr.url_list 常常是空的。
        // 以前只认 play_addr/play_addr_h264/download_addr，这一类直接当「没有播放地址」扔掉，
        // 于是接口一次回来一大把、真正留下的只有 2 条（日志里每次都是「拿到=2条」）。
        // 现在把档位地址也当成可用地址，一页能用的条数会多出好几倍，
        // 也就少了「滑两条就要等一次 2.5 秒接口」这件事
        val quals = qualitiesOf(video)
        val raw = buildList {
            add(urlList(video.optJSONObject("play_addr")))
            addAll(urlListAll(video.optJSONObject("play_addr")))
            add(urlList(video.optJSONObject("play_addr_h264")))
            addAll(urlListAll(video.optJSONObject("play_addr_h264")))
            add(urlList(video.optJSONObject("download_addr")))
            // 兜底：档位表里的转发地址（只要 uri 在就能拼）
            addAll(quals.map { it.second })
        }.filterNotNull()
            .filter { it.startsWith("http") }
            .map { it.replace("/playwm/", "/play/") }
            .distinct()
            // ★ 25.49.31：必 403 的 CDN 直链不进候选（见 deadCdnUrl 的注释）。
            // 全被滤掉就退回原样 —— 宁可试一次，也不要把这条视频整条丢掉
            .let { all ->
                val alive = all.filterNot { com.lihuan.bili.ui.home.deadCdnUrl(it) }
                alive.ifEmpty { all }
            }
        // keepNoPlay：主页/收藏/历史这类列表里，图文与直播回放条目没有 play_addr，
        // 以前一律当废条扔掉，一页 20 条只剩 6 条。列表场景保留卡片，播放前再补地址
        if (raw.isEmpty() && !keepNoPlay) return null
        // ★ 25.03：默认档位不能再拿「最高档」。
        // 以前 ordered 只按「是不是转发地址」排，而档位表是高清在前，于是默认播的
        // 往往是 1080p/2K —— 一条几十秒的片子就是十几兆，配上三格预加载，
        // 状态栏直接「十几兆每秒」。官方 App 默认给的是 720p 一档，这里也照这个来：
        // 有 720p 用 720p，没有就退到 540/480，再没有才用最小的那档
        val fit = quals.firstOrNull { it.first == "720p" }
            ?: quals.filter { (it.first.removeSuffix("p").toIntOrNull() ?: 9999) <= 720 }
                .maxByOrNull { it.first.removeSuffix("p").toIntOrNull() ?: 0 }
            ?: quals.lastOrNull()
        val fitUrl = fit?.second
        val ordered = raw.sortedBy {
            when {
                fitUrl != null && it == fitUrl -> 0
                it.contains("/aweme/v1/play/") -> 1
                else -> 2
            }
        }
        val play = ordered.firstOrNull() ?: ""
        val cover = urlList(video.optJSONObject("cover"))
            ?: urlList(video.optJSONObject("dynamic_cover"))
            ?: urlList(video.optJSONObject("origin_cover"))
            ?: ""
        val author = o.optJSONObject("author")
        val stats = o.optJSONObject("statistics")
        val followRaw = author?.opt("follow_status") ?: o.opt("follow_status")
        val followStatus = when (followRaw) {
            is Number -> followRaw.toInt()
            is String -> followRaw.toIntOrNull()
            else -> null
        }
        return Post(
            id = o.optString("aweme_id"),
            title = o.optString("desc"),
            cover = cover,
            play = play,
            playList = ordered,
            author = author?.optString("nickname").orEmpty(),
            authorAvatar = urlList(author?.optJSONObject("avatar_thumb")) ?: "",
            followed = followStatus?.let { it != 0 },
            likes = num(stats?.opt("digg_count")),
            comments = num(stats?.opt("comment_count")),
            collects = num(stats?.opt("collect_count")),
            secUid = author?.optString("sec_uid").orEmpty(),
            followers = num(author?.opt("follower_count")),
            following = num(author?.opt("following_count")),
            awemeCount = num(author?.opt("aweme_count")),
            qualities = quals,
            // create_time 是秒，统一乘成毫秒给 UI
            createTime = o.optLong("create_time", 0L).let { if (it in 1..9_999_999_999L) it * 1000 else it },
            // 宽高优先取 video 上的；拿不到就退回 play_addr 里那个（两个都有 rotate 的情况以 video 为准）
            width = when {
                video.optInt("width", 0) > 0 -> video.optInt("width", 0)
                else -> video.optJSONObject("play_addr")?.optInt("width", 0) ?: 0
            },
            height = when {
                video.optInt("height", 0) > 0 -> video.optInt("height", 0)
                else -> video.optJSONObject("play_addr")?.optInt("height", 0) ?: 0
            },
            durationMs = video.optLong("duration", 0L).let { if (it in 1..9_999) it * 1000 else it },
            authorLikes = num(author?.opt("total_favorited")),
            ip = o.optString("ip_label").ifBlank { author?.optString("ip_location").orEmpty() }
                .ifBlank { video.optString("ip_label") },
            aiLabel = aiLabelOf(o, video),
        )
    }

    /**
     * ★ 25.63.84：抖音官方的「内容由 AI 生成」声明。
     *
     * 网页端不同版本把它放在不同位置（ai_create_info / ai_generated / content_ai_label …），
     * 这里把认识的键都探一遍，键名和结构变了也能兜住；一个都没命中就返回空串，界面不显示。
     */
    /**
     * ★ 25.63.87：官方那行声明其实写在「风险提示位」里 —— 网页端视频页的
     * 「作者声明：内容由 AI 生成」就是 risk_infos.content 这串文字，不是布尔标记。
     * 所以先在声明类子树里找这句话，再退回认布尔/对象键。
     */
    private fun aiLabelOf(aweme: JSONObject, video: JSONObject): String {
        val declRoots = listOf(
            aweme.opt("risk_infos"), aweme.opt("content_tag"), aweme.opt("content_tag_info"),
            aweme.opt("declaration_info"), aweme.opt("ai_create_info"), aweme.opt("ai_gen_info"),
            aweme.opt("video_control"), aweme.opt("seo_info"),
            video.opt("risk_infos"), video.opt("ai_create_info"), video.opt("ai_gen_info"),
        )
        for (r in declRoots) {
            if (r != null && hasAiDeclText(r, 0)) return "内容由 AI 生成"
        }
        val keys = listOf(
            "ai_create_info", "ai_generated", "ai_gen_info",
            "content_ai_label", "ai_label", "ai_creator_label",
        )
        for (k in keys) {
            when (val v = aweme.opt(k)) {
                is JSONObject -> if (v.length() > 0) return "内容由 AI 生成"
                is org.json.JSONArray -> if (v.length() > 0) return "内容由 AI 生成"
                is Boolean -> if (v) return "内容由 AI 生成"
                is String -> if (v.isNotBlank() && v != "0" && v != "false") return "内容由 AI 生成"
            }
        }
        val inVideo = video.opt("ai_generated") ?: video.opt("ai_create_info")
        when (inVideo) {
            is JSONObject -> if (inVideo.length() > 0) return "内容由 AI 生成"
            is Boolean -> if (inVideo) return "内容由 AI 生成"
            is String -> if (inVideo.isNotBlank() && inVideo != "0") return "内容由 AI 生成"
        }
        return ""
    }

    /** 只在声明类子树里找「AI 生成」这句话，不去碰标题/描述，免得普通视频误报。 */
    private fun hasAiDeclText(o: Any?, depth: Int): Boolean {
        if (depth > 5) return false
        return when (o) {
            is JSONObject -> {
                var hit = false
                val it = o.keys()
                while (it.hasNext()) {
                    val v = o.opt(it.next())
                    if (v is String) {
                        if (AI_DECL_RE.containsMatchIn(v)) {
                            hit = true
                            break
                        }
                    } else if (v is JSONObject || v is org.json.JSONArray) {
                        if (hasAiDeclText(v, depth + 1)) {
                            hit = true
                            break
                        }
                    }
                }
                hit
            }
            is org.json.JSONArray -> {
                var hit = false
                for (i in 0 until o.length()) {
                    if (hasAiDeclText(o.opt(i), depth + 1)) {
                        hit = true
                        break
                    }
                }
                hit
            }
            else -> false
        }
    }

    private val AI_DECL_RE = Regex("""AI\s*生成|人工智能生成|由\s*AI""")

    /**
     * video.bit_rate → 档位表（高清在前）。
     *
     * 里面那一堆 gear_name 是给内部用的（normal_1080_0、adapt_lowest_1440_1、720_1_1…），
     * 直接摆给用户看就是一堆乱码。这里只认「分辨率」这一件事：
     * 1080/720/540/480/360 归成 1080p 这种；adapt_* 是码率自适应，跳过；
     * 同一个分辨率往往有四五条（不同码率/不同封装），只留码率最高那条。
     */
    private fun qualitiesOf(video: JSONObject): List<Pair<String, String>> {
        val arr = video.optJSONArray("bit_rate")
        // 整片自己的 video_id：某些接口裁剪掉了 bit_rate 里的 uri，用它兜底。
        // ★ 25.63.24：以前只认 play_addr.uri 这一处、而且要求它不带 & 也不是 URL；
        //   可网页推荐流里 play_addr.uri 经常是空的，或者给的是整条转发 URL
        //   （https://www.douyin.com/aweme/v1/play/?video_id=v0200…&ratio=…），
        //   于是「合成档位」直接空手 → 更多面板里永远只剩「自动」。
        //   现在把 play_addr / play_addr_h264 / download_addr 的 uri 和 url_list 全翻一遍，
        //   从 URL 里抠 video_id=… 出来，只要拿到 game id 就能拼出 1080p / 720p 等档位。
        val topUri = videoIdOf(video)
        // ★ 25.63.23/24：网页推荐流/收藏列表经常把 video.bit_rate 整个裁掉。
        // 官方转发口 /aweme/v1/play/?video_id=…&ratio=XXp 本身就支持按分辨率取流 ——
        // 按片子尺寸列出一组可用档位（1080p/720p/540p/480p/360p），手动切清晰度就有得选。
        fun synth(): List<Pair<String, String>> {
            if (topUri.isBlank()) return emptyList()
            val ow = video.optInt("width", 0)
            val oh = video.optInt("height", 0)
            val maxH = maxOf(ow, oh)
            val ladder = listOf(1440, 1080, 720, 540, 480, 360)
                .filter { maxH <= 0 || it <= maxH }
                .ifEmpty { listOf(maxH) }
            return ladder.map { "${it}p" to forwardOf(topUri, it) }
        }
        if (arr == null) return synth()
        val out = ArrayList<Triple<Int, Long, String>>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val pa = o.optJSONObject("play_addr")
            val gear = o.optString("gear_name").trim()
            if (gear.startsWith("adapt")) continue
            val h = when {
                gear.contains("1440") -> 1440
                gear.contains("1080") -> 1080
                gear.contains("720") -> 720
                gear.contains("540") -> 540
                gear.contains("480") -> 480
                gear.contains("360") -> 360
                else -> when (o.optInt("quality_type", -1)) {
                    32 -> 1440
                    28 -> 1080
                    22 -> 720
                    21 -> 540
                    20 -> 480
                    else -> 0
                }
            }
            if (h <= 0) continue
            // 档位地址：优先用 aweme/v1/play 转发 + ratio（和 post.play 同一 host，带 cookie 能过）；
            // 这条 CDN 直链在真机上实测一律 403，以前就是靠它换档才换来一片黑屏
            val uri = videoIdFrom(pa?.optString("uri").orEmpty()) ?: videoIdFrom(
                urlList(pa).orEmpty(),
            ) ?: topUri
            // ★ 25.49.31：档位地址一律拼成「转发口」。以前 uri 里带 `&`（或者干脆是整条 URL）
            // 就直接拿 urlList(pa) 的 CDN 直链 —— 那条在真机上实测 403，
            // 于是「切 720p 就黑屏」。uri 脏了就用整片的 video_id（topUri）拼同分辨率的转发口，
            // 官方网页播放器也是这么取流的
            val u = if (uri.isNotBlank()) forwardOf(uri, h) else {
                urlList(pa)?.replace("/playwm/", "/play/") ?: continue
            }
            if (!u.startsWith("http")) continue
            out += Triple(h, o.optLong("bit_rate", 0L), u)
        }
        val qout = out.sortedWith(compareByDescending<Triple<Int, Long, String>> { it.first }.thenByDescending { it.second })
            .distinctBy { it.first }
            .map { "${it.first}p" to it.third }
        // bit_rate 存在但一条可用档位都没解析出来（字段被裁/gear 名变了）：同样退回合成档位
        return qout.ifEmpty { synth() }
    }

    /** 官方网页播放器就是这么取流的：先按 video_id + ratio 拿转发地址，再 302 到 CDN */
    private fun forwardOf(uri: String, h: Int): String =
        "https://www.douyin.com/aweme/v1/play/?video_id=$uri&ratio=${h}p&line=0"

    /** 把 ur[i] / 整条转发 URL 里的纯 video_id 抠出来；抠不出返回 null */
    private fun videoIdFrom(raw: String): String? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        val m = Regex("[?&]video_id=([^&#]+)").find(s)
        if (m != null) return java.net.URLDecoder.decode(m.groupValues[1], "UTF-8").takeIf { it.isNotBlank() }
        if (!s.contains('&') && !s.contains('?') && !s.startsWith("http") && !s.contains('/')) return s
        return null
    }

    /** 从 video 对象里尽量拿到这条片子的 video_id（bit_rate 被裁时合成清晰度档位要用） */
    private fun videoIdOf(video: JSONObject): String {
        val addrs = listOf("play_addr", "play_addr_h264", "download_addr")
        for (k in addrs) {
            val o = video.optJSONObject(k) ?: continue
            videoIdFrom(o.optString("uri"))?.let { return it }
            val arr = o.optJSONArray("url_list")
            if (arr != null) for (i in 0 until arr.length()) {
                videoIdFrom(arr.optString(i))?.let { return it }
            }
        }
        video.optString("video_id").takeIf { it.isNotBlank() }?.let { return it }
        return ""
    }

    /**
     * ★ 25.63.24：给 UI 用的清晰度档位兜底。
     * 缓存里的老条目 / 接口裁掉 bit_rate 的条目 qualities 是空的，
     * 就用它的播放地址（/aweme/v1/play/?video_id=…）和宽高现拼一组 1080p/720p/540p…，
     * 「更多 → 清晰度」里不再永远只有「自动」。
     */
    internal fun qualitiesFor(p: Post): List<Pair<String, String>> {
        if (p.qualities.isNotEmpty()) return p.qualities
        val urls = buildList {
            add(p.play)
            addAll(p.playList)
        }
        val vid = urls.firstNotNullOfOrNull { videoIdFrom(it) } ?: return emptyList()
        val maxH = maxOf(p.width, p.height)
        val ladder = listOf(1440, 1080, 720, 540, 480, 360)
            .filter { maxH <= 0 || it <= maxH }
            .ifEmpty { listOf(maxH) }
        return ladder.map { "${it}p" to forwardOf(vid, it) }
    }

    private fun urlList(o: JSONObject?): String? {
        val arr = o?.optJSONArray("url_list") ?: return null
        for (i in 0 until arr.length()) {
            val u = arr.optString(i)
            if (u.startsWith("http")) return u
        }
        return null
    }

    /**
     * 从 video.bit_rate 里挑一档「够清楚又不肥」的：
     * 1.6Mbps 以内挑最高的一档（通常就是 720p）；
     * 全都不在范围内就挑最小的那档，实在没有返回 null（外面回落到 play_addr）。
     */
    private fun pickPlayUrl(video: JSONObject): String? {
        val arr = video.optJSONArray("bit_rate") ?: return null
        var best = ""
        var bestRate = -1L
        var least = ""
        var leastRate = Long.MAX_VALUE
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val rate = o.optLong("bit_rate", 0L)
            if (rate <= 0L) continue
            val u = urlList(o.optJSONObject("play_addr")) ?: continue
            if (rate <= 1_600_000L && rate > bestRate) {
                bestRate = rate
                best = u
            }
            if (rate < leastRate) {
                leastRate = rate
                least = u
            }
        }
        return best.ifBlank { least }.ifBlank { null }?.replace("/playwm/", "/play/")
    }

    /** 同一个字段的全部分线路（最多 3 条，多了没意义） */
    private fun urlListAll(o: JSONObject?): List<String> {
        val arr = o?.optJSONArray("url_list") ?: return emptyList()
        val out = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val u = arr.optString(i)
            if (u.startsWith("http")) out.add(u.replace("/playwm/", "/play/"))
            if (out.size >= 3) break
        }
        return out
    }

    private fun num(v: Any?): String {
        val n = when (v) {
            is Number -> v.toLong()
            is String -> v.toLongOrNull() ?: 0L
            else -> 0L
        }
        return when {
            n >= 10_000L -> "${n / 10_000}万"
            n > 0L -> n.toString()
            else -> ""
        }
    }
}















