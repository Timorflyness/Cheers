package com.lihuan.bili.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import java.util.zip.Inflater

object BiliApi {

    private const val REFERER = "https://www.bilibili.com/"

    private fun img(url: String): String {
        if (url.isBlank()) return ""
        return when {
            url.startsWith("//") -> "https:$url"
            url.startsWith("http://") -> url.replaceFirst("http://", "https://")
            else -> url
        }
    }

    private fun parseDuration(value: String): Int {
        if (value.isBlank()) return 0
        value.toIntOrNull()?.let { return it }
        var total = 0
        value.split(':').forEach { part -> total = total * 60 + (part.toIntOrNull() ?: 0) }
        return total
    }

    private fun durationOf(obj: JsonObject?): Int = parseDuration(obj.s("duration"))

    private fun mapVideos(array: JsonArray?): List<VideoItem> {
        if (array == null) return emptyList()
        val out = ArrayList<VideoItem>(array.size)
        for (element in array) {
            val obj = element as? JsonObject ?: continue
            videoFrom(obj)?.let { out.add(it) }
        }
        return out
    }

    private fun videoFrom(obj: JsonObject?): VideoItem? {
        if (obj == null) return null
        val bvid = obj.s("bvid")
        val aid = obj.l("aid").takeIf { it > 0 } ?: obj.l("id")
        if (!bvid.startsWith("BV")) return null
        val owner = obj.o("owner")
        val stat = obj.o("stat")
        // 推荐接口的 dimension 给出真实画面宽高，高大于宽就是竖屏视频
        val dim = obj.o("dimension")
        val dimW = dim.l("width")
        val dimH = dim.l("height")
        return VideoItem(
            aid = aid,
            bvid = bvid,
            cid = obj.l("cid"),
            title = obj.s("title").ifBlank { obj.s("name") },
            cover = img(obj.s("pic").ifBlank { obj.s("cover") }),
            upMid = owner.l("mid").takeIf { it > 0 }
                ?: obj.o("args").l("up_id").takeIf { it > 0 }
                ?: obj.l("mid"),
            upName = owner.s("name").ifBlank { obj.s("author") }.ifBlank { obj.s("up_name") },
            upFace = img(owner.s("face")),
            views = stat.l("view").takeIf { it > 0 } ?: obj.l("play"),
            danmaku = stat.l("danmaku").takeIf { it > 0 } ?: obj.l("video_review"),
            durationSec = durationOf(obj),
            pubDate = obj.l("pubdate").takeIf { it > 0 } ?: obj.l("senddate"),
            desc = obj.s("desc"),
            followed = obj.b("is_followed"),
            portrait = dimH > dimW && dimW > 0L,
            badgeText = badgeText(obj),
        )
    }

    /** 服务端下发的内容角标（如「AI 生成」）：兼容推荐流里几种可能的角标对象位置。 */
    private fun badgeText(obj: JsonObject): String {
        val candidates = listOf(
            obj.o("badge").s("text").ifBlank { obj.o("badge").s("name") },
            obj.o("label").s("text"),
            obj.o("card_label").s("text"),
            obj.o("common").o("badge").s("text"),
        )
        return candidates.firstOrNull { it.isNotBlank() && it != "竖屏" }.orEmpty()
    }

    /* ---------------- 首页推荐 ---------------- */

    /** 刷新一批固定给 16 条 */
    private const val REFRESH_COUNT = 10

    /** 首页推荐的时间闸门按设置：选了多少天内就只留多少天内，0 表示不限 */
    private suspend fun recentGate(list: List<VideoItem>): List<VideoItem> {
        val days = com.lihuan.bili.data.Settings.recentDays
        return if (days > 0) Recent.recent(list, days) else list
    }

    /** 首页推荐：按设置的时间范围过滤；下拉刷新那一批固定凑够 16 条。 */
    suspend fun recommend(index: Int, dataSource: Int = 1, brush: Int = 0): List<VideoItem> {
        val first = recentGate(BlockRules.filter(recommendRaw(index, dataSource, brush)))
        if (brush <= 0) return first
        // 刷新只要 16 条新的：不够就顺着服务端游标继续翻，翻到的照样过同一道时间闸门
        var out = first
        var page = index
        var round = 0
        while (out.size < REFRESH_COUNT && round < 4) {
            page += 1
            round += 1
            val more = recentGate(BlockRules.filter(recommendRaw(page, dataSource, brush)))
                .filter { n -> out.none { sameFeed(it, n) } }
            if (more.isEmpty()) break
            out = (out + more).take(REFRESH_COUNT)
        }
        com.lihuan.bili.data.DebugLog.player(
            "推荐",
            "刷新一批 ${out.size} 条（${if (com.lihuan.bili.data.Settings.recentDays > 0) "只留 ${com.lihuan.bili.data.Settings.recentDays} 天内" else "不限时间"}）",
        )
        return out
    }

    /** 同一条视频：有 bvid 按 bvid，没有按 aid */
    private fun sameFeed(a: VideoItem, b: VideoItem): Boolean =
        if (a.bvid.isNotBlank() && b.bvid.isNotBlank()) a.bvid == b.bvid else a.aid == b.aid


    private suspend fun recommendRaw(index: Int, dataSource: Int = 1, brush: Int = 0): List<VideoItem> {
        // 官方 App 首页走的就是 App 流（带登录态才是个性化、才会混进关注的 UP 和竖屏视频）；
        // 以前无条件先吃网页端 rcmd，那是 PC 首页那套"热门拼盘"，跟官方 App 内容差很多
        // 设置里选的是"App 端推荐"就必须真的走 App 流；以前不管选哪个都先吃网页端 rcmd，
        // 于是这个开关等于没生效
        if (dataSource == 1) {
            val app = appFeedPaged(index, brush)
            if (app.isNotEmpty()) {
                // brush>0 是下拉刷新那一批：关注内容照混，但不许占第一格，
                // 之前刷新后第一张永远是同一个关注 UP 的最新投稿，看着就像"没刷新"
                // 刷新时不再额外等动态接口（以前多等 440ms，转圈拖得老长）
                // ★ 25.63.68：首屏（index<=1）也混关注了，否则首页放眼望去全是没关注的 UP
                return if (Session.isLogin && brush <= 0) {
                    hydrateFollow(mixFollowed(app, front = index <= 1))
                } else hydrateFollow(app)
            }
        }
        val web = wbiRcmd(index, brush)
        if (web.isNotEmpty()) {
            // 首页推荐里混进关注 UP 的最新投稿：官方 App 首页也是这么混的，
            // 只用 PC 那套 rcmd 的话整屏看不到几个自己关注的人
            if (Session.isLogin && brush <= 0) {
                return hydrateFollow(mixFollowed(web, front = index <= 1))
            }
            return hydrateFollow(web)
        }
        // ★ 25.63.34：网页端（dataSource=0）拿不到时也不要偷偷换回 App 端流 ——
        //   用户明确说 App 端推荐越改越差，网上端失败宁可退回分区流。
        return regionFeed(index)
    }

    /** 关注 UP 的最新投稿：先吃动态流里的视频卡，不够就直接挨个查关注 UP 的最新一条 */
    suspend fun followedVideos(limit: Int = 8): List<VideoItem> {
        if (!Session.isLogin) return emptyList()
        val out = ArrayList<VideoItem>(limit)
        val entries: List<DynamicEntry> = runCatching {
            dynamics(1, "", "video")
        }.getOrNull()?.first ?: emptyList()
        for (e in entries) {
            val v = e.video ?: continue
            if (v.bvid.isBlank()) continue
            out.add(v)
            if (out.size >= limit) break
        }
        val byDyn = out.size
        if (out.size < limit) {
            runCatching { followedUpsLatest(limit - out.size) }.getOrDefault(emptyList())
                .forEach { v -> if (out.none { it.bvid == v.bvid }) out.add(v) }
        }
        com.lihuan.bili.data.DebugLog.player(
            "推荐", "关注混入 动态=$byDyn 合计=${out.size}",
        )
        return out
    }

    /** 我关注的 UP（按最近互动排）各自最新一条投稿，最多发 N 条请求，别把风控引出来 */
    private suspend fun followedUpsLatest(limit: Int): List<VideoItem> {
        val mid = Session.mid
        if (mid <= 0L) return emptyList()
        val root = runCatching {
            Net.json(
                "https://api.bilibili.com/x/relation/followings?vmid=$mid&pn=1&ps=30" +
                    "&order=desc&order_type=attention",
                "https://space.bilibili.com/$mid/fans/follow",
            )
        }.getOrNull() ?: return emptyList()
        val list = root.o("data").a("list") ?: return emptyList()
        val ups = list.mapNotNull { (it as? JsonObject)?.l("mid") }
            .filter { it > 0L }.take(limit)
        if (ups.isEmpty()) return emptyList()
        val out = ArrayList<VideoItem>(ups.size)
        ups.chunked(3).forEach { chunk ->
            val got = coroutineScope {
                chunk.map { upMid -> async { runCatching { latestUpVideo(upMid) }.getOrNull() } }
                    .awaitAll()
            }
            got.filterNotNull().forEach { out.add(it) }
        }
        return out
    }

    /** 某个 UP 最新一条投稿（空间 arc/search，按发布时间倒序） */
    private suspend fun latestUpVideo(mid: Long): VideoItem? {
        val params = mapOf(
            "mid" to mid.toString(),
            "pn" to "1",
            "ps" to "5",
            "order" to "pubdate",
        )
        val root = runCatching {
            Net.json(
                "https://api.bilibili.com/x/space/wbi/arc/search?${Wbi.sign(params)}",
                "https://space.bilibili.com/$mid/video",
            )
        }.getOrNull() ?: return null
        if (root.l("code") != 0L) return null
        val list = root.o("data").o("list").a("vlist") ?: return null
        return mapVideos(list).firstOrNull()
    }


    /**
     * 把关注 UP 的稿件少量点缀进推荐流：最多 3 条、间隔 5~8 格、绝不给第一格。
     * ★ 25.63.68：首屏也要混。以前只有第 3 页起才混，用户进首页看到的全是陌生人，
     *   第一反应就是「这推荐的不是我关注的人，跟官方 App 完全不一样」。
     */
    private suspend fun mixFollowed(base: List<VideoItem>, front: Boolean = false): List<VideoItem> {
        // 只要 3 条：动态接口一次就能给够，绝大多数情况不会再多打关注 UP 的空间接口，
        // 首屏多这一下不会把加载拖慢多少（也省流量）
        val extra = runCatching { followedVideos(3) }.getOrDefault(emptyList())
        if (extra.isEmpty()) return base
        val seen = base.map { it.bvid }.toMutableSet()
        val pool = extra.filter { it.bvid.isNotBlank() && seen.add(it.bvid) }.take(3)
        com.lihuan.bili.data.DebugLog.player("推荐", "混入关注 ${pool.size} 条 首屏=$front")
        if (pool.isEmpty()) return base
        // 首屏：从第 3 格开始、每 5 格插一条；后续页：从第 6 格开始、每 8 格插一条
        val start = if (front) 2 else 5
        val gap = if (front) 5 else 8
        val out = ArrayList<VideoItem>(base.size + pool.size)
        var k = 0
        base.forEachIndexed { i, item ->
            if (i >= start && (i - start) % gap == 0 && k < pool.size) out.add(pool[k++])
            out.add(item)
        }
        return out
    }

    /** 关注状态：只把服务端明确说"已关注"的灌进来，其余 UP 批量查一次关系，别让卡片各发一条 */
    private suspend fun hydrateFollow(list: List<VideoItem>): List<VideoItem> {
        if (!Session.isLogin) return list
        val followed = list.filter { it.upMid > 0L && it.followed }.associate { it.upMid to true }
        FollowStore.applyRemoteBatch(followed)
        // ★ 25.63.38：先把这一屏 UP 的关注关系同步核完，再让列表上屏；
        // 以前是页面上屏后再后台查，「已关注」晚一拍才跳出来。
        FollowStore.warm(list.map { it.upMid })
        FollowStore.ensure(list.map { it.upMid })
        return list
    }

    /* ---------------- WBI 签名（web 首页推荐、搜索这些接口都要） ---------------- */

    private var wbiMixKey: String? = null
    private var wbiMixAt = 0L

    private val WBI_MIXIN = intArrayOf(
        46, 47, 18, 2, 53, 8, 23, 32, 15, 50, 10, 31, 58, 3, 45, 35,
        27, 43, 5, 49, 33, 9, 42, 19, 29, 28, 14, 39, 12, 38, 41, 13,
        37, 48, 7, 16, 24, 55, 40, 61, 26, 17, 0, 1, 60, 51, 30, 4,
        22, 25, 54, 21, 56, 59, 6, 63, 57, 62, 11, 36, 20, 34, 44, 52,
    )

    /** nav 接口的 img_key/sub_key 打乱成 32 位 mixinKey，缓存一小时。 */
    private suspend fun wbiMixin(): String {
        val cached = wbiMixKey
        if (cached != null && System.currentTimeMillis() - wbiMixAt < 3_600_000L) return cached
        val wbi = Net.json("https://api.bilibili.com/x/web-interface/nav").o("data").o("wbi_img")
        val img = wbi.s("img_url").substringAfterLast('/').substringBefore('.')
        val sub = wbi.s("sub_url").substringAfterLast('/').substringBefore('.')
        if (img.length < 32 || sub.length < 32) return cached.orEmpty()
        val raw = img + sub
        val key = buildString { WBI_MIXIN.forEach { if (it < raw.length) append(raw[it]) } }.take(32)
        wbiMixKey = key
        wbiMixAt = System.currentTimeMillis()
        return key
    }

    private fun md5Hex(text: String): String {
        val bytes = java.security.MessageDigest.getInstance("MD5").digest(text.toByteArray())
        return bytes.joinToString("") { String.format("%02x", it.toInt() and 0xFF) }
    }

    /** web 端官方首页推荐：带 wbi 签名，返回的每条都有 bvid、完整播放量/时长。 */
    suspend fun wbiRcmd(index: Int, brush: Int = 0): List<VideoItem> {
        val mixin = wbiMixin()
        if (mixin.isBlank()) return emptyList()
        val params = mapOf(
            "fresh_type" to "4",
            "feed_version" to "V8",
            "ps" to "10",
            "plat" to "web",
            "homepage_ver" to "1",
            "brush" to brush.coerceAtLeast(0).toString(),
            "fresh_idx" to (index + brush).toString(),
            "fresh_idx_1h" to (index + brush).toString(),
            "wts" to (System.currentTimeMillis() / 1000L).toString(),
        )
        val query = params.toSortedMap().entries.joinToString("&") { "${it.key}=${it.value}" }
        val signed = query + "&w_rid=" + md5Hex(query + mixin)
        val root = Net.json("https://api.bilibili.com/x/web-interface/wbi/index/top/feed/rcmd?$signed", REFERER)
        // 首页每批固定 10 条：接口多给也不要，页面一屏就是 5 行双列
        return mapVideos(root.o("data").a("item")).take(10)
    }

    /**
     * 首页推荐续页：官方 App 的 idx 是「上一批最后一条的 idx」这个游标，不是页码。
     * 以前首页把页码当 idx 传，服务端每次都从首页附近发，第 2、3 页开始就和官方不一样、还爱重复。
     */
    private var appFeedCursorIdx = 0L
    private var appFeedCursorBrush = -1

    private suspend fun appFeedPaged(index: Int, brush: Int): List<VideoItem> {
        // 只有「冷启动首屏」才从游标 0 开始。
        // 下拉刷新和翻页都顺着服务端游标往下走：以前刷新就把游标归零、每次都从同一屏重发，
        // 刷新后第一张老是同一条；刷新完再往下翻还会绕回第一页。
        if (index <= 1 && brush <= 0) {
            appFeedCursorIdx = 0L
        }
        appFeedCursorBrush = brush
        val firstPage = appFeedCursorIdx <= 0L
        return appFeedNext(if (firstPage && brush <= 0) 5 else 0)
    }

    /** 首页和竖屏共用同一条推荐游标：官方两边本来就是同一个推荐池，
     *  以前各从 0 开始各翻各的，用户切到竖屏会不断撞到刚在首页看过的视频。 */
    suspend fun appFeedNext(flush: Int = 0): List<VideoItem> {
        val (list, next) = appFeedCursor(appFeedCursorIdx, flush)
        if (next > appFeedCursorIdx) appFeedCursorIdx = next
        return list
    }

    /** App 推荐流：字段是扁平的（标题/封面/UP 名/播放量文本/时长文本），需要自己解析。 */
    suspend fun appFeed(index: Int, brush: Int = 0): List<VideoItem> =
        BlockRules.filter(appFeedRaw(index, brush))

    private suspend fun appFeedRaw(index: Int, brush: Int = 0): List<VideoItem> {
        // ★ 25.63.68：版本号对齐官方。之前一直硬传 build 8000300 / appver 8000300（8.0.3），
        //   服务端认版本号发流，太老就走老策略 —— 池子偏旧、偏冷门，用户看到的就是
        //   「点了 App 端，推的全是没关注的陌生人，跟官方 App 完全不一样」。
        //   先用较新版本号请求；被拒（items 缺失/为空）再用老版本号兜一次，避免整屏空。
        val builds = listOf("8300000" to "8.30.0", "8000300" to "8.0.3")
        builds.forEachIndexed { attempt, (build, version) ->
            val query = AppApi.query(
                mapOf(
                    // 官方首页请求带的几个无害参数：补上以后服务端给的池子更接近官方 App
                    "splash_idx" to "0",
                    "y_num" to "0",
                    "appver" to build,
                    "build" to build,
                    "version" to version,
                    // 官方 App 登录后 login_event 是 1：服务端才会按「这个人看过什么」推；
                    // 以前写死 0，等于每次都当游客首访，个性化完全没开。
                    "login_event" to if (Session.isLogin) "1" else "0",
                    // 官方 App 的 idx 从 0 开始，pull=true 只在第一屏
                    // brush 每次刷新递增：带 0 的话服务端会把同一批首屏原样吐回来，
                    // 刷新后第一张卡片永远是旧的那条
                    "idx" to (index - 1).coerceAtLeast(0).toString(),
                    "pull" to if (index <= 1) "true" else "false",
                    "flush" to if (brush > 0) "0" else if (index <= 0) "5" else "0",
                    "brush" to brush.coerceAtLeast(0).toString(),
                    "fresh_idx" to (index - 1 + brush).coerceAtLeast(0).toString(),
                    "fresh_idx_1h" to (index - 1 + brush).coerceAtLeast(0).toString(),
                    "teenagers_mode" to "0",
                    "network" to "wifi",
                )
            )
            val root = runCatching {
                Net.json("https://app.bilibili.com/x/v2/feed/index?$query", REFERER)
            }.getOrNull()
            val array = root?.o("data")?.a("items")
            if (array != null) {
                val out = parseAppItems(array)
                if (out.isNotEmpty()) {
                    return fillBvids(out)
                }
            }
            kotlinx.coroutines.delay(300L + attempt * 400L)
        }
        return emptyList()
    }

    /**
     * App 流的正确续页方式：idx 是服务端游标（上一页最后一条的 idx），不是页码。
     * 之前竖屏流拿页码当 idx 传，服务端每次都当第一页附近处理，翻来翻去都是同一批，
     * 「往下滑全是重复」的根子就在这。
     */
    suspend fun appFeedCursor(idx: Long, flush: Int = 0): Pair<List<VideoItem>, Long> {
        // 和 appFeedRaw 同一套版本号策略：先新版本、被拒再老版本
        val builds = listOf("8300000" to "8.30.0", "8000300" to "8.0.3")
        for ((build, version) in builds) {
            val query = AppApi.query(
                mapOf(
                    // 和官方首页 App 请求对齐：首页字段越全，服务端给的池子越接近手机端
                    "splash_idx" to "0",
                    "y_num" to "0",
                    "appver" to build,
                    "build" to build,
                    "version" to version,
                    "idx" to idx.coerceAtLeast(0L).toString(),
                    "pull" to if (idx <= 0L) "true" else "false",
                    "flush" to flush.toString(),
                    "brush" to "0",
                    "fresh_idx" to "0",
                    "fresh_idx_1h" to "0",
                    "login_event" to if (Session.isLogin) "1" else "0",
                    "teenagers_mode" to "0",
                    "network" to "wifi",
                )
            )
            val root = runCatching {
                Net.json("https://app.bilibili.com/x/v2/feed/index?$query", REFERER)
            }.getOrNull() ?: continue
            val array = root.o("data").a("items") ?: continue
            var next = idx
            array.forEach { element ->
                val cursor = (element as? JsonObject)?.l("idx") ?: 0L
                if (cursor > next) next = cursor
            }
            val out = BlockRules.filter(fillBvids(parseAppItems(array)))
            if (out.isEmpty()) continue
            return out to next
        }
        return emptyList<VideoItem>() to idx
    }

    /** App 流条目解析（av / vertical_av 都收），appFeed 和 appFeedCursor 共用。 */
    private fun parseAppItems(array: JsonArray): List<VideoItem> {
        val out = ArrayList<VideoItem>(array.size)
        array.forEach { element ->
            val obj = element as? JsonObject ?: return@forEach
            // App 流里竖屏视频的 goto 是 vertical_av，之前只认 av，把竖屏全过滤掉了，
            // 首页自然一条红标都看不到
            val go = obj.s("goto").ifBlank { obj.s("card_goto") }
            if (go != "av" && go != "vertical_av") return@forEach
            val aid = obj.l("param")
            val bvid = obj.s("bvid")
            val args = obj.o("args")
            val dw = args.l("width")
            val dh = args.l("height")
            val portrait = go == "vertical_av" || (dw > 0 && dh > dw)
            val title = cleanTitle(obj.s("title"))
            if (aid <= 0L || title.isBlank()) return@forEach
            out.add(
                VideoItem(
                    aid = aid,
                    bvid = bvid,
                    title = title,
                    cover = img(obj.s("cover")),
                    upMid = args.l("up_id").takeIf { it > 0 } ?: args.l("mid"),
                    upName = obj.o("desc_button").s("text")
                        .ifBlank { args.s("up_name") }.ifBlank { obj.s("author") },
                    upFace = "",
                    views = parseCountText(obj.s("cover_left_text_1")),
                    // 竖屏卡片(vertical_av)的 cover_right_text 是毫秒数（"82291"），
                    // 以前当秒解析，列表上显示成 22:51:31 这种离谱时长
                    durationSec = run {
                        val raw = obj.s("cover_right_text")
                        val ms = raw.toLongOrNull()
                        if (go == "vertical_av" && ms != null && ms > 60_000L) {
                            (ms / 1000L).toInt()
                        } else {
                            parseDuration(raw)
                        }
                    },
                    pubDate = 0L,
                    followed = args.b("is_followed"),
                    portrait = portrait,
                    badgeText = obj.o("badge").s("text").ifBlank { obj.o("label").s("text") },
                )
            )
        }
        return out
    }

    /** 并发补 bvid（一次 4 个），appFeed 和 appFeedCursor 共用。 */
    private suspend fun fillBvids(out: List<VideoItem>): List<VideoItem> {
        val missing = out.filter { it.bvid.isBlank() && it.aid > 0L }
        if (missing.isEmpty()) return out
        val resolved = HashMap<Long, String>()
        missing.chunked(4).forEach { chunk ->
            coroutineScope {
                chunk.map { item -> async { item.aid to bvidOfAid(item.aid) } }.awaitAll()
            }.forEach { (aid, bv) -> if (bv.isNotBlank()) resolved[aid] = bv }
        }
        if (resolved.isEmpty()) return out
        return out.map { item ->
            if (item.bvid.isBlank()) item.copy(bvid = resolved[item.aid].orEmpty()) else item
        }
    }

    /** "37.6万" / "1.2亿" / "5049" 这类播放量文本转成数字。 */
    private fun parseCountText(text: String): Long {
        val clean = text.trim().removeSuffix("播放").removeSuffix("观看").trim()
        if (clean.isBlank()) return 0L
        val unit = when {
            clean.endsWith("亿") -> 100_000_000.0
            clean.endsWith("万") -> 10_000.0
            else -> 1.0
        }
        val number = clean.removeSuffix("亿").removeSuffix("万").trim()
        return (number.toDoubleOrNull()?.times(unit))?.toLong() ?: 0L
    }

    /** App 端只有 aid，进播放页需要 bvid，按 aid 反查一次（结果就地缓存）。 */
    private val aidBvids = HashMap<Long, String>()

    suspend fun bvidOfAid(aid: Long): String {
        if (aid <= 0L) return ""
        synchronized(aidBvids) { aidBvids[aid] }?.let { return it }
        repeat(2) {
            val root = Net.json("https://api.bilibili.com/x/web-interface/view?aid=$aid", REFERER)
            val data = root.o("data")
            val bvid = data.s("bvid")
            if (bvid.isNotBlank()) {
                synchronized(aidBvids) { aidBvids[aid] = bvid }
                // 顺手把发布时间记进 Recent：首页时间闸门就不用再为同一条多发一次 view 请求
                val ts = data.l("pubdate").takeIf { it > 0L } ?: data.l("ctime")
                if (ts > 0L) Recent.note(bvid, ts)
                return bvid
            }
            kotlinx.coroutines.delay(200L)
        }
        return ""
    }

    /** 无风控回退：分区最新投稿。 */
    suspend fun regionFeed(index: Int): List<VideoItem> {
        val list = regionVideos(1, index)
        if (list.isNotEmpty()) return list
        return popular(index)
    }

    /** 指定分区的投稿流，分区浏览页用；rid 沿用官方分区 id。 */
    suspend fun regionVideos(rid: Int, page: Int = 1): List<VideoItem> {
        val root = Net.json(
            "https://api.bilibili.com/x/web-interface/dynamic/region?rid=$rid&pn=$page&ps=20",
            REFERER
        )
        return mapVideos(root.o("data").a("archives"))
    }

    /* ---------------- 热门 ---------------- */

    suspend fun popular(pn: Int): List<VideoItem> = BlockRules.filter(popularRaw(pn))

    private suspend fun popularRaw(pn: Int): List<VideoItem> {
        val root = Net.json("https://api.bilibili.com/x/web-interface/popular?ps=20&pn=$pn&web_location=333.934", REFERER)
        val list = mapVideos(root.o("data").a("list"))
        if (list.isNotEmpty()) return list
        return ranking(0)
    }

    suspend fun ranking(rid: Int): List<VideoItem> = BlockRules.filter(rankingRaw(rid))

    private suspend fun rankingRaw(rid: Int): List<VideoItem> {
        val root = Net.json("https://api.bilibili.com/x/web-interface/ranking/v2?rid=$rid&type=all&web_location=333.934", REFERER)
        return mapVideos(root.o("data").a("list"))
    }

    /* ---------------- 视频详情 ---------------- */

    /** 详情短缓存：点卡片那一刻先拉一次，进页面直接命中，少一个网络往返 */
    private data class CachedDetail(val detail: VideoDetail, val at: Long)

    private val detailCache = java.util.Collections.synchronizedMap(
        HashMap<String, CachedDetail>()
    )

    suspend fun videoDetail(bvid: String): VideoDetail? {
        if (bvid.isBlank()) return null
        detailCache[bvid]?.let {
            if (System.currentTimeMillis() - it.at < 120_000L) return it.detail
            detailCache.remove(bvid)
        }
        val root = Net.json("https://api.bilibili.com/x/web-interface/view?bvid=$bvid", REFERER)
        val data = root.o("data") ?: return null
        val owner = data.o("owner")
        val stat = data.o("stat")
        val pages = ArrayList<VideoPage>()
        val pageArray = data.a("pages")
        if (pageArray != null) {
            for (element in pageArray) {
                val p = element as? JsonObject ?: continue
                pages.add(VideoPage(p.l("cid"), p.i("page"), p.s("part"), p.i("duration")))
            }
        }
        // 合集（ugc_season）：把各分节的单集拉平，播放页底部用来选集
        val season = data.o("ugc_season")
        val seasonTitle = season.s("title")
        val episodes = ArrayList<VideoItem>()
        val sections = season.a("sections")
        if (sections != null) {
            for (element in sections) {
                val section = element as? JsonObject ?: continue
                val eps = section.a("episodes") ?: continue
                for (e in eps) {
                    val ep = e as? JsonObject ?: continue
                    val epBvid = ep.s("bvid")
                    if (!epBvid.startsWith("BV")) continue
                    val arc = ep.o("arc")
                    episodes.add(
                        VideoItem(
                            aid = ep.l("aid"),
                            bvid = epBvid,
                            cid = ep.l("cid"),
                            title = ep.s("title").ifBlank { arc.s("title") },
                            cover = img(arc.s("pic")),
                            durationSec = ep.i("duration").takeIf { it > 0 } ?: arc.i("duration"),
                            pubDate = arc.l("pubdate"),
                            views = arc.o("stat").l("view"),
                        )
                    )
                }
            }
        }
        val out = VideoDetail(
            aid = data.l("aid"),
            bvid = data.s("bvid").ifBlank { bvid },
            cid = data.l("cid"),
            seasonTitle = seasonTitle,
            seasonEpisodes = episodes,
            title = data.s("title"),
            cover = img(data.s("pic")),
            desc = data.s("desc"),
            upMid = owner.l("mid"),
            upName = owner.s("name"),
            upFace = img(owner.s("face")),
            views = stat.l("view"),
            danmaku = stat.l("danmaku"),
            like = stat.l("like"),
            coin = stat.l("coin"),
            favorite = stat.l("favorite"),
            share = stat.l("share"),
            reply = stat.l("reply"),
            duration = data.i("duration"),
            pubDate = data.l("pubdate"),
            pages = pages,
            progress = data.l("progress"),
            tname = data.s("tname"),
            // 发布 IP 属地：登录态/部分稿件会带，没给就空着，别编
            pubLocation = data.s("pub_location").trim(),
            portrait = run {
                val dim = data.o("dimension")
                val w = dim.l("width")
                val h = dim.l("height")
                h > w && w > 0L
            },
        )
        detailCache[out.bvid] = CachedDetail(out, System.currentTimeMillis())
        return out
    }

    /** 字幕轨：一条视频可能有中文、英文、AI 中文等多条，lan 是语言码，label 是给人看的名字。 */
    data class SubtitleTrack(val lan: String, val label: String, val url: String)

    /** 一句字幕：起止毫秒（播放器进度也是毫秒，直接比大小）。 */
    data class SubtitleCue(val fromMs: Long, val toMs: Long, val text: String)

    private val subtitleTrackCache =
        java.util.Collections.synchronizedMap(HashMap<String, Pair<List<SubtitleTrack>, Long>>())

    /**
     * 字幕列表：官方 web 播放器走的是 wbi 签名的 player/wbi/v2，
     * 只有这条才会把「中文（自动生成）」这类 AI 字幕一起返回；player/v2 经常只回空数组。
     * 所以先 wbi、空了再降级到老的 player/v2。空结果只缓存 30 秒，
     * 避免一次网络抖动就把这条视频 10 分钟内都判成「无字幕」。
     */
    suspend fun subtitleTracks(
        aid: Long,
        cid: Long,
        bvid: String = "",
        epId: Long = 0L,
        seasonId: Long = 0L,
    ): List<SubtitleTrack> {
        if (aid <= 0L || cid <= 0L) return emptyList()
        val key = "$aid-$cid-$epId"
        subtitleTrackCache[key]?.let { (tracks, at) ->
            val ttl = if (tracks.isEmpty()) 30_000L else 3 * 60_000L
            if (System.currentTimeMillis() - at < ttl) return tracks
        }
        val referer = if (bvid.isNotBlank()) "https://www.bilibili.com/video/$bvid" else REFERER
        val params = linkedMapOf("aid" to aid.toString(), "cid" to cid.toString())
        if (bvid.isNotBlank()) params["bvid"] = bvid
        // 番剧/影视官方是带 ep_id/season_id 调的，只传 aid/cid 时字幕经常是空数组
        if (epId > 0L) params["ep_id"] = epId.toString()
        if (seasonId > 0L) params["season_id"] = seasonId.toString()
        val signed = runCatching { Wbi.sign(params) }.getOrNull().orEmpty()
        var raw: JsonArray? = null
        if (signed.isNotBlank()) {
            raw = runCatching {
                Net.json("https://api.bilibili.com/x/player/wbi/v2?$signed", referer)
            }.getOrNull()?.o("data")?.o("subtitle")?.a("subtitles")
        }
        if (raw.isNullOrEmpty()) {
            val plainUrl = buildString {
                append("https://api.bilibili.com/x/player/v2?aid=$aid&cid=$cid")
                if (bvid.isNotBlank()) append("&bvid=$bvid")
            }
            raw = runCatching { Net.json(plainUrl, referer) }
                .getOrNull()?.o("data")?.o("subtitle")?.a("subtitles")
        }
        val out = ArrayList<SubtitleTrack>()
        if (raw != null) {
            for (e in raw) {
                val o = e as? JsonObject ?: continue
                val url = o.s("subtitle_url").ifBlank { o.s("subtitle_url_v2") }
                if (url.isBlank()) continue
                val lan = o.s("lan")
                val fixed = if (url.startsWith("//")) "https:$url" else url
                if (out.any { it.lan == lan && it.url == fixed }) continue
                out.add(
                    SubtitleTrack(
                        lan = lan,
                        label = o.s("lan_doc").ifBlank { lan },
                        url = fixed,
                    )
                )
            }
        }
        subtitleTrackCache[key] = out to System.currentTimeMillis()
        return out
    }

    private val subtitleCueCache = java.util.Collections.synchronizedMap(
        HashMap<String, Pair<List<SubtitleCue>, Long>>()
    )

    /** 字幕正文：一个 json，body 里每项 from/to 是秒，这里统一换成毫秒。 */
    suspend fun subtitleCues(url: String, referer: String = REFERER): List<SubtitleCue> {
        if (url.isBlank()) return emptyList()
        subtitleCueCache[url]?.let { (cues, at) ->
            if (System.currentTimeMillis() - at < 30 * 60_000L) return cues
        }
        val root = runCatching { Net.json(url, referer) }.getOrNull()
        val body = root?.a("body") ?: runCatching {
            // 部分字幕站返回的是裸数组而不是带 body 的对象
            json.parseToJsonElement(Net.text(url, referer)).jarr
        }.getOrNull()
        val out = ArrayList<SubtitleCue>()
        if (body != null) {
            for (e in body) {
                val o = e as? JsonObject ?: continue
                val text = o.s("content").trim()
                if (text.isEmpty()) continue
                val from = (o.s("from").toDoubleOrNull() ?: continue) * 1000.0
                val to = (o.s("to").toDoubleOrNull() ?: continue) * 1000.0
                out.add(SubtitleCue(from.toLong(), to.toLong(), text))
            }
        }
        subtitleCueCache[url] = out to System.currentTimeMillis()
        return out
    }

    /** 视频标签：官方简介下面那一排，点一个就是按这个标签搜索。 */
    suspend fun videoTags(bvid: String): List<String> {
        if (bvid.isBlank()) return emptyList()
        val root = runCatching {
            Net.json(
                "https://api.bilibili.com/x/tag/archive/tags?bvid=$bvid",
                REFERER,
                ttlMs = 30 * 60_000L,
            )
        }.getOrNull()
        val list = root?.a("data")
        val out = ArrayList<String>()
        if (list != null) {
            for (e in list) {
                val name = (e as? JsonObject)?.s("tag_name").orEmpty()
                if (name.isNotBlank()) out.add(name)
            }
        }
        if (out.isNotEmpty()) return out
        // 兜底：详情接口里的 Tag 列表
        val detail = runCatching {
            Net.json("https://api.bilibili.com/x/web-interface/view/detail?bvid=$bvid", REFERER)
        }.getOrNull()
        val tags = detail?.o("data")?.a("Tags")
        if (tags != null) {
            for (e in tags) {
                val name = (e as? JsonObject)?.s("tag_name").orEmpty()
                if (name.isNotBlank()) out.add(name)
            }
        }
        return out
    }

    /** 当前有多少人正在看这条视频（官方「xx 人正在看」）。 */
    suspend fun onlineTotal(bvid: String, cid: Long): Long {
        if (bvid.isBlank() || cid <= 0L) return 0L
        val root = Net.json(
            "https://api.bilibili.com/x/player/online/total?bvid=$bvid&cid=$cid",
            REFERER,
        )
        // total 是「网页+App」的总在线，比实际在看的人虚高不少；count 才是播放器内的实时人数
        val data = root.o("data")
        return data?.s("count")?.toLongOrNull()?.takeIf { it > 0L }
            ?: data?.s("total")?.toLongOrNull() ?: 0L
    }

    /** 把 b23.tv 短链展开成真实地址，再从中找 BV 号。 */
    suspend fun resolveShortLink(url: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
            conn.instanceFollowRedirects = true
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
            )
            conn.responseCode
            conn.url.toString().also { conn.disconnect() }
        }.getOrNull()
    }

    suspend fun related(bvid: String): List<VideoItem> {
        val root = Net.json(
            "https://api.bilibili.com/x/web-interface/archive/related?bvid=$bvid",
            REFERER,
            ttlMs = 3 * 60_000L,
        )
        return mapVideos(root.a("data"))
    }

    /* ---------------- 播放地址 ---------------- */

    /* 取流结果短缓存：点卡片的那一刻就开始拉，等播放页真的取流时直接命中，
       省掉 150~300ms 的 playurl 往返，这就是"点进去就开播"的第一步 */
    private class CachedSource(val at: Long, val source: PlaySource)

    private val sourceCache = java.util.Collections.synchronizedMap(
        HashMap<String, CachedSource>()
    )

    private fun sourceKey(bvid: String, cid: Long, qn: Int) = "$bvid-$cid-$qn"

    /** 改了音质开关之后，之前缓存的取流结果里带着旧音轨，得清掉才会重新按新设置挑 */
    fun clearSourceCache() {
        runCatching { sourceCache.clear() }
    }

    /** 点击卡片时预取：详情补 cid，再抢先把 playurl 拉回来放进缓存 */
/**
     * 点卡片那一刻就把详情和 playurl 一起抢回来（首页前几条也会静默预热）。
     * 详情页点进去时这两个请求都能直接命中缓存，播放器只要 prepare 就能出画面。
     */
    suspend fun prefetchVideo(bvid: String) {
        if (bvid.isBlank()) return
        runCatching {
            val d = videoDetail(bvid) ?: return
            val picked = Prefs.int("qn_$bvid", 0).takeIf { it > 0 }
                ?: Settings.defaultQn.takeIf { it > 0 }
            val qn = com.lihuan.bili.player.PlayerHolder.autoQn(picked ?: 0)
            if (d.cid > 0L) playSource(bvid, d.cid, qn)
        }
    }

    suspend fun prefetchPlay(bvid: String, cid: Long, qn: Int = 64) {
        if (bvid.isBlank()) return
        runCatching {
            val realCid = if (cid > 0L) cid else videoDetail(bvid)?.cid ?: 0L
            if (realCid > 0L) playSource(bvid, realCid, qn)
        }
    }

    /** 两路 playurl 谁的 dash 档位更高就用谁，参数是整段响应。 */
    private fun maxVideoQn(root: JsonElement?): Int {
        val videos = root.o("data").o("dash")?.a("video") ?: return 0
        var max = 0
        for (element in videos) {
            val id = (element as? JsonObject)?.i("id") ?: 0
            if (id > max) max = id
        }
        return max
    }

    /** 复用 wbiMixin 给 playurl 签名：参数按字典序拼好，wts 参与签名。 */
    private suspend fun wbiSignedUrl(base: String, params: Map<String, String>): String? {
        val mixin = wbiMixin()
        if (mixin.isBlank()) return null
        val wts = System.currentTimeMillis() / 1000L
        val query = (params + ("wts" to wts.toString())).toSortedMap()
            .entries.joinToString("&") { "${it.key}=${it.value}" }
        val signed = query + "&w_rid=" + md5Hex(query + mixin)
        return "$base?$signed"
    }


    suspend fun playSource(bvid: String, cid: Long, qn: Int): PlaySource {
        val ck = sourceKey(bvid, cid, qn)
        sourceCache[ck]?.let { c ->
            if (System.currentTimeMillis() - c.at < 150_000L && c.source.qualities.isNotEmpty()) {
                DebugLog.player("取流", "命中预取 bvid=$bvid qn=$qn")
                return c.source
            }
            sourceCache.remove(ck)
        }
        val t0 = System.currentTimeMillis()
        // 关键：带上官方 App 的参数（platform=android / high_quality / try_look），
        // 网页端的 playurl 只给 480P 一档，而且首选的 baseUrl 常常是第三方 PCDN 节点
        // （edge.mountaintoys.cn:4483 这类，实测 20 秒只下 3KB，就是"点进去黑屏"的真凶）；
        // android 参数会额外给 cn-<城市>-cm 运营商节点和 upos 云厂商节点，起步快得多
        val epId = PgcCtx.epOf(bvid)
        val ref = if (epId > 0L) {
            "https://www.bilibili.com/bangumi/play/ep$epId"
        } else {
            "https://www.bilibili.com/video/$bvid/"
        }
        val playParams = "&qn=127&fnval=4048&fnver=0&fourk=1" +
            "&platform=android&high_quality=1&try_look=1&mobi_app=android"
        // 未开通大会员的番剧 / 影视：官方给的就是一段 mp4 试看（is_preview=1，6 分钟左右）。
        // 登录态下 fnval=4048 有时会返回「dash 预览」——地址是空的或带 DRM，怎么放都
        // 「视频加载失败」。所以非大会员 + PGC 干脆按 fnval=0 直接要 mp4 试看片段。
        val pgcAndroid = epId > 0L || PgcCtx.seasonOf(bvid) > 0L
        val appUrl = if (epId > 0L) {
            // 番剧 / 影视走 PGC 取流那一路：普通 playurl 对大会员片源会直接拒（-404），
            // PGC 接口返回体在 result 里，下面统一用 data ?: result 取
            "https://api.bilibili.com/pgc/player/web/playurl?ep_id=$epId&cid=$cid$playParams"
        } else {
            "https://api.bilibili.com/x/player/playurl?bvid=$bvid&cid=$cid$playParams"
        }
        var pgcTrialRoot: kotlinx.serialization.json.JsonElement? = null
        var appRoot = runCatching { Net.json(appUrl, ref) }.getOrNull()
        // 官方试看逻辑：PGC 片源先按 mp4 单流试一次，接口回 is_preview=1 就说明这个账号没有全片权限，
        // 直接用这段 mp4 试看（1~6 分钟，随片源和账号不同）。不能只看 Session.vip：
        // 它只在登录时写一次，换号/会员过期后会一直留着旧值，之前两版就是被这个旧标记骗过去，
        // 继续拿 dash 预览，播一分钟就断，表现为「视频加载失败」。
        if (epId > 0L || PgcCtx.seasonOf(bvid) > 0L) {
            val trialParams = "&qn=32&fnval=0&fnver=0&fourk=0&platform=android&mobi_app=android&try_look=1"
            val trialUrl = if (epId > 0L) {
                "https://api.bilibili.com/pgc/player/web/playurl?ep_id=$epId&cid=$cid$trialParams"
            } else {
                "https://api.bilibili.com/pgc/player/web/playurl?bvid=$bvid&cid=$cid$trialParams"
            }
            val trial = runCatching { Net.json(trialUrl, ref) }.getOrNull()
            val trialData = trial?.takeIf { it.i("code") == 0 }
                ?.let { it.o("data") ?: it.o("result") }
            if (trialData != null && trialData.i("is_preview") == 1 &&
                trialData.a("durl")?.isNotEmpty() == true
            ) {
                DebugLog.player("取流", "试看：mp4 单流 ep=$epId")
                appRoot = trial
                pgcTrialRoot = trial
            }
        }
        // PGC 兜底：bvid→ep_id 只记在内存里，进程重启、从历史/继续观看点进来时映射会丢，
        // 那样普通 playurl 对番剧影视只会回 -404。这里按 bvid 再走一次 PGC 接口兜住。
        var usedPgcBvid = false
        if (epId <= 0L && (appRoot == null || appRoot.i("code") != 0)) {
            val pgcByBvid = "https://api.bilibili.com/pgc/player/web/playurl?bvid=$bvid&cid=$cid$playParams"
            val alt = runCatching { Net.json(pgcByBvid, ref) }.getOrNull()
            if (alt != null && alt.i("code") == 0) appRoot = alt
            usedPgcBvid = true
        }
        // 大会员档位（4K / HDR / 杜比视界 / 8K）只有 wbi 签名的网页接口才给全，APP 那一路封顶 1080P。
        // 但网页那一路签的是桌面 UA，非大会员的番剧/影视走它会 403（表现为 1080P 但一直加载失败），
        // 所以只有真大会员才去取 web 那一路，其余 PGC 一律用 android 签名的那份。
        val webRoot = if (Session.isLogin && Session.vip) {
            wbiSignedUrl(
                "https://api.bilibili.com/x/player/wbi/playurl",
                mapOf(
                    "bvid" to bvid,
                    "cid" to cid.toString(),
                    "qn" to "127",
                    "fnval" to "4048",
                    "fnver" to "0",
                    "fourk" to "1",
                ),
            )?.let { url -> runCatching { Net.json(url, ref) }.getOrNull() }
        } else null
        // 两路都取，谁的 dash 档位更高就用谁，避免大会员被 1080P 封顶；
        // 但只有真正拿到 dash 的那一路才算数：未开通大会员的影视两路都只有试看 durl
        // （web 那一路还会回 -404），不能因为 web 返回了错误体就把它当成片源
        val webOk = webRoot != null && webRoot.i("code") == 0 && webRoot.o("data")?.o("dash") != null
        val root = pgcTrialRoot ?: when {
            // 非大会员的番剧/影视只认 android 那一份：地址是按 platform=android 签的，
            // 混用网页片源会因为 UA 对不上被 CDN 403（免费集没有 is_preview，以前就是在这里挂的）
            pgcAndroid && !Session.vip -> appRoot ?: webRoot
            appRoot == null -> if (webOk) webRoot else null
            !webOk -> appRoot
            else -> if (maxVideoQn(webRoot!!) >= maxVideoQn(appRoot)) webRoot else appRoot
        }
        val fromWeb = root != null && root === webRoot
        if (root == null || root.i("code") != 0) {
            DebugLog.api("playurl", bvid, root?.i("code") ?: -1, System.currentTimeMillis() - t0)
            return PlaySource(message = root?.s("message").orEmpty())
        }
        // PGC 接口把数据放在 result 里，普通 playurl 放在 data 里，两路都认
        var data = root.o("data") ?: root.o("result") ?: return PlaySource()
        var gotDashQuality = false
        val dash = data.o("dash")
        if (dash != null) {
            val labels = mutableMapOf<Int, String>()
            val formats = data.a("support_formats")
            if (formats != null) {
                for (element in formats) {
                    val f = element as? JsonObject ?: continue
                    labels[f.i("quality")] = f.s("new_description")
                }
            }
            val videos = dash.a("video")
            val qualities = ArrayList<Quality>()
            val seen = mutableSetOf<Int>()
            if (videos != null) {
                // App 参数下同档位会同时给 AVC / HEVC / AV1 三份，按 id 去重时先挑 AVC（codecid=7），
                // 否则可能选到硬解不支持的 AV1，起播直接黑屏或只有声音
                val sorted = videos.mapNotNull { it as? JsonObject }
                    .sortedWith(
                        compareByDescending<JsonObject> { it.i("id") }
                            .thenBy { if (it.i("codecid") == 7 || it.i("codecid") == 0) 0 else 1 }
                    )
                for (v in sorted) {
                    val id = v.i("id")
                    if (!seen.add(id)) continue
                    val url = v.s("baseUrl").ifBlank { v.s("base_url") }
                    // 未开通大会员的预览 dash 有时只给空 baseUrl（带 DRM 的片源），
                    // 空地址塞进播放器就是"视频加载失败"，直接跳过
                    if (url.isBlank()) continue
                    val mirrors = ArrayList<String>()
                    mirrors.add(url)
                    v.a("backupUrl")?.forEach { item ->
                        val u = item.raw()
                        if (u.isNotBlank() && u !in mirrors) mirrors.add(u)
                    }
                    v.a("backup_url")?.forEach { item ->
                        val u = item.raw()
                        if (u.isNotBlank() && u !in mirrors) mirrors.add(u)
                    }
                    val label = labels[id].orEmpty().ifBlank { qnLabel(id) }
                    qualities.add(Quality(id, label, url, mirrors))
                }
            }
            // 杜比视界单独的 dash.dolby.video（id=126），普通 dash.video 里没有这一路，
            // 大会员 + 杜比片源才给；不并进来菜单里就永远少一档
            dash.o("dolby")?.a("video")?.forEach { element ->
                val v = element as? JsonObject ?: return@forEach
                val id = v.i("id")
                if (id <= 0 || !seen.add(id)) return@forEach
                val url = v.s("baseUrl").ifBlank { v.s("base_url") }
                if (url.isBlank()) return@forEach
                val mirrors = ArrayList<String>()
                mirrors.add(url)
                v.a("backupUrl")?.forEach { item ->
                    val u = item.raw()
                    if (u.isNotBlank() && u !in mirrors) mirrors.add(u)
                }
                v.a("backup_url")?.forEach { item ->
                    val u = item.raw()
                    if (u.isNotBlank() && u !in mirrors) mirrors.add(u)
                }
                qualities.add(Quality(id, labels[id] ?: "杜比视界", url, mirrors))
            }            // 音轨挑选：从好到差依次是
            //   dash.flac.audio   Hi-Res 无损（FLAC，大会员 + 该视频支持）
            //   id 30251          Hi-Res 音轨（部分片源走这里）
            //   id 30280          192K
            //   id 30232 / 30216  132K / 64K
            // 30250 是杜比全景声，手机端大多数解不了、选了反而没声音，只在实在没别的音轨时才用
            val audios = dash.a("audio")?.mapNotNull { it as? JsonObject }.orEmpty()
            val byId = { id: Int -> audios.firstOrNull { it.i("id") == id } }
            val flacAudio = dash.o("flac")?.o("audio")
            val flacUrl = flacAudio?.s("baseUrl")?.ifBlank { flacAudio.s("base_url") }.orEmpty()
            val dolbyAudio = dash.o("dolby")?.o("audio")

            var audioUrl: String? = null
            var audioMime = ""
            var audioLabel = ""
            val audioUrls = ArrayList<String>()

            fun takeAudio(obj: JsonObject?, mime: String, label: String) {
                if (obj == null || audioUrl != null) return
                val url = obj.s("baseUrl").ifBlank { obj.s("base_url") }
                if (url.isBlank()) return
                audioUrl = url
                audioMime = mime
                val kbps = (obj.l("bandwidth") / 1000L).coerceAtLeast(0L)
                audioLabel = if (kbps > 0L) "$label ${kbps}kbps" else label
                audioUrls.add(url)
                obj.a("backupUrl")?.forEach { item ->
                    val u = item.raw()
                    if (u.isNotBlank() && u !in audioUrls) audioUrls.add(u)
                }
                obj.a("backup_url")?.forEach { item ->
                    val u = item.raw()
                    if (u.isNotBlank() && u !in audioUrls) audioUrls.add(u)
                }
            }

            if (com.lihuan.bili.data.Settings.hiResAudio) {
                takeAudio(flacAudio, "audio/flac", "Hi-Res 无损")
                takeAudio(byId(30251), "audio/mp4", "Hi-Res")
            }
            takeAudio(byId(30280), "audio/mp4", "192K")
            takeAudio(byId(30232), "audio/mp4", "132K")
            takeAudio(byId(30216), "audio/mp4", "64K")
            // 兜底：剩下的里挑码率最高的（杜比排最后）
            if (audioUrl == null) {
                val rest = audios.filter { it.i("id") != 30250 }.ifEmpty { audios }
                val best = rest.maxByOrNull { it.l("bandwidth") }
                takeAudio(best, "audio/mp4", if (best?.i("id") == 30250) "杜比全景声" else "音轨")
            }
            takeAudio(dolbyAudio, "audio/mp4", "杜比全景声")
            if (qualities.isNotEmpty()) {
                DebugLog.api(
                    "playurl",
                    "$bvid qn=$qn",
                    0,
                    System.currentTimeMillis() - t0,
                )
                val bestQ = qualities.firstOrNull { it.qn == qn }?.qn ?: qualities.maxByOrNull { it.qn }?.qn ?: 0
                // 试看：dash 的流同样不能带 Referer，播放器按这个标记切换请求头。
                // 免费集（is_preview=0）不算试看，别给它顶一条「试看」提示
                val previewDash = data.i("is_preview") == 1
                val mobileUa = pgcAndroid && !fromWeb
                // 老接口 dash.duration 是「秒」（279 = 4:39），不是毫秒；
                // 以前直接当 ms 用，进度条永远 00:00/00:00、弹幕也只切了一段
                val rawDur = dash.l("duration")
                val durMs = if (rawDur in 1..99_999L) rawDur * 1000L else rawDur
                DebugLog.player(
                    "playurl",
                    "bvid=$bvid 档位=${qualities.joinToString { it.qn.toString() }} 选中=$bestQ 伴音=${!audioUrl.isNullOrBlank()} 镜像=${audioUrls.size} 时长=${durMs}ms",
                )
                if (audioLabel.isNotBlank()) DebugLog.player("音质", "$bvid 音轨=$audioLabel")
                gotDashQuality = true
                return PlaySource(qualities, audioUrl, durMs, audioUrls, audioMime, audioLabel, preview = previewDash, mobileUa = mobileUa)
                    .also { sourceCache[ck] = CachedSource(System.currentTimeMillis(), it) }
            }
        }
        // dash 一条可用地址都没解析出来（试看片源的 dash baseUrl 是空的 / 带 DRM），
        // 再按 mp4 单流取一次试看片段：能拿到 durl 就交给下面的单流分支，
        // 至少能像官方一样先放几分钟，而不是直接「视频加载失败」
        if (!gotDashQuality && (epId > 0L || usedPgcBvid) && data.a("durl").isNullOrEmpty()) {
            val trialUrl = if (epId > 0L) {
                "https://api.bilibili.com/pgc/player/web/playurl?ep_id=$epId&cid=$cid" +
                    "&qn=32&fnval=0&fnver=0&fourk=0&platform=android&mobi_app=android&try_look=1"
            } else {
                "https://api.bilibili.com/pgc/player/web/playurl?bvid=$bvid&cid=$cid" +
                    "&qn=32&fnval=0&fnver=0&fourk=0&platform=android&mobi_app=android&try_look=1"
            }
            val trialData = runCatching { Net.json(trialUrl, ref) }.getOrNull()
                ?.takeIf { it.i("code") == 0 }
                ?.let { it.o("data") ?: it.o("result") }
            if (trialData != null && !trialData.a("durl").isNullOrEmpty()) {
                DebugLog.player("playurl", "bvid=$bvid dash 不可用，改用 mp4 试看片段")
                data = trialData
            }
        }
        val durl = data.a("durl")
        val first = durl?.firstOrNull() as? JsonObject
        // 试看片源的 CDN 节点差异很大：主地址不通时要有备用地址可换，http/https 也都留着
        val mirrors = ArrayList<String>()
        fun addMirror(u: String) {
            val v = u.trim()
            if (v.isBlank()) return
            if (v !in mirrors) mirrors.add(v)
            val alt = if (v.startsWith("http://")) "https://" + v.removePrefix("http://")
            else if (v.startsWith("https://")) "http://" + v.removePrefix("https://") else ""
            if (alt.isNotBlank() && alt !in mirrors) mirrors.add(alt)
        }
        addMirror(first.s("url"))
        first.a("backup_url")?.forEach { addMirror(it.raw()) }
        first.a("backupUrl")?.forEach { addMirror(it.raw()) }
        val url = mirrors.firstOrNull().orEmpty()
        if (url.isNotBlank()) {
            val qn = data.i("quality")
            val label = data.s("quality_label").ifBlank {
                // 影视的 mp4 单流没有 support_formats，档位文字在 accept_quality/accept_description 里
                val qs = data.a("accept_quality")?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() }
                val descs = data.a("accept_description")
                    ?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                val idx = qs?.indexOf(qn) ?: -1
                if (idx >= 0) descs?.getOrNull(idx).orEmpty().ifBlank { qnLabel(qn) } else qnLabel(qn)
            }
            val segMs = durl?.mapNotNull { it as? JsonObject }?.sumOf { it.l("length") } ?: 0L
            // 试看片段：接口给的 timelength 是全片，拿它当进度条会一直卡在 0%，按片段长度算
            val preview = data.i("is_preview") == 1
            val durMs = if (preview) segMs.takeIf { it > 0L } ?: data.l("timelength")
            else data.l("timelength").takeIf { it > 0L } ?: segMs
            val mobileUa = pgcAndroid && !fromWeb
            return PlaySource(listOf(Quality(qn, label, url, mirrors)), null, durMs, preview = preview, mobileUa = mobileUa)
                .also { sourceCache[ck] = CachedSource(System.currentTimeMillis(), it) }
        }
        return PlaySource(message = data.s("message"))
    }

    fun qnLabel(qn: Int): String = when (qn) {
        127 -> "8K 超高清"
        126 -> "杜比视界"
        125 -> "HDR 真彩"
        120 -> "4K 超清"
        116 -> "1080P60"
        112 -> "1080P+"
        80 -> "1080P 高清"
        74 -> "720P60"
        64 -> "720P 高清"
        32 -> "480P 清晰"
        16 -> "360P 流畅"
        else -> "自动"
    }

    /* ---------------- 弹幕 ---------------- */

    suspend fun danmaku(
        cid: Long,
        aid: Long = 0L,
        durationMs: Long = 0L,
        /** 稿件总弹幕数（stat.danmaku），用于判断 seg.so 是否被游客云屏蔽裁过 */
        totalCount: Long = 0L,
    ): List<DanmakuItem> {
        if (cid <= 0L) return emptyList()

        // 主通道：seg.so protobuf，长视频按 6 分钟分段拉满。
        val seg = runCatching { segmentDanmaku(cid, aid, durationMs) }.getOrDefault(emptyList())
        val expected = totalCount.takeIf { it > 0L }

        // 25.63.103：未登录时 seg.so 会按 8 级云屏蔽只回一小撮（实测同一视频 125 条，
        // 老 XML 池有 1200 条）；登录态异常/服务端裁剪时也可能明显少于 stat.danmaku。
        // 10 分钟内或总弹幕 5000 以内的中短视频，XML 老池基本能覆盖，直接合并，
        // 不再等 seg 数量不足才补，避免登录态判断异常时少弹幕。按 dmid 合并去重。
        val shortOrSmall = durationMs in 1L..600_000L ||
            (expected != null && expected in 1L..5_000L)
        val needXml = seg.isEmpty() ||
            !Session.isLogin ||
            shortOrSmall ||
            (expected != null && seg.size < expected * 0.7) ||
            (durationMs in 1L..360_000L && seg.size < 800)

        val xml = if (needXml) {
            runCatching { xmlDanmaku(cid) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        val merged = mergeDanmaku(seg, xml)
        DebugLog.log(
            "DM",
            "弹幕 cid=$cid 总=$totalCount 登录=${Session.isLogin} " +
                "seg=${seg.size} xml=${xml.size} 合并=${merged.size}",
        )
        return merged
    }

    private fun mergeDanmaku(a: List<DanmakuItem>, b: List<DanmakuItem>): List<DanmakuItem> {
        val seen = HashSet<String>((a.size + b.size) * 2)
        val out = ArrayList<DanmakuItem>(a.size + b.size)
        for (item in a + b) {
            val key = if (item.id != 0L) {
                "id:${item.id}"
            } else {
                // XML 时间是秒小数、proto 是毫秒；同秒同文案视为同一条
                "k:${item.timeMs / 1000}:${item.mode}:${item.text}"
            }
            if (seen.add(key)) out.add(item)
        }
        out.sortBy { it.timeMs }
        return out
    }

    private suspend fun xmlDanmaku(cid: Long): List<DanmakuItem> {
        val raw = Net.bytes("https://api.bilibili.com/x/v1/dm/list.so?oid=$cid", REFERER)
        val xml = decodeXmlBytes(raw)
        if (xml.isBlank()) return emptyList()
        val regex = Regex("<d p=\"([^\"]*)\"[^>]*>([^<]*)</d>")
        val items = ArrayList<DanmakuItem>(1200)
        regex.findAll(xml).forEach { match ->
            val p = match.groupValues[1].split(',')
            if (p.size >= 4) {
                val time = ((p[0].toFloatOrNull() ?: 0f) * 1000f).toLong()
                val mode = p[1].toIntOrNull() ?: 1
                val color = p[3].toIntOrNull() ?: 0xFFFFFF
                val id = p.getOrNull(7)?.toLongOrNull() ?: 0L
                val text = unescape(match.groupValues[2])
                if (text.isNotBlank()) items.add(DanmakuItem(time, mode, color, text, id))
            }
        }
        items.sortBy { it.timeMs }
        return items
    }

    /** 6 分钟一段，按视频时长把段号拉满，拼成整片弹幕。 */
    private suspend fun segmentDanmaku(cid: Long, aid: Long, durationMs: Long): List<DanmakuItem> {
        if (cid <= 0L) return emptyList()
        val count = if (durationMs > 0L) (durationMs / 360_000L + 1L).toInt().coerceIn(1, 12) else 1
        val out = ArrayList<DanmakuItem>(1200)
        for (index in 1..count) {
            val url = "https://api.bilibili.com/x/v2/dm/web/seg.so?type=1&oid=$cid&pid=$aid&segment_index=$index"
            val raw = Net.bytes(url)
            if (raw.isEmpty()) continue
            out.addAll(parseDmSegment(raw))
        }
        out.sortBy { it.timeMs }
        return out
    }

    private fun inflateBytes(raw: ByteArray): ByteArray {
        if (raw.size > 2 && raw[0] == 0x1F.toByte() && raw[1] == 0x8B.toByte()) {
            return java.util.zip.GZIPInputStream(raw.inputStream()).readBytes()
        }
        for (nowrap in listOf(false, true)) {
            val bytes = runCatching {
                val inflater = Inflater(nowrap)
                inflater.setInput(raw)
                val buffer = ByteArray(64 * 1024)
                val out = java.io.ByteArrayOutputStream()
                while (!inflater.finished()) {
                    val n = inflater.inflate(buffer)
                    if (n == 0) {
                        if (inflater.needsInput() || inflater.needsDictionary()) break
                    }
                    out.write(buffer, 0, n)
                }
                inflater.end()
                out.toByteArray()
            }.getOrNull()
            if (bytes != null && bytes.isNotEmpty()) return bytes
        }
        return raw
    }

    private fun parseDmSegment(raw: ByteArray): List<DanmakuItem> {
        val direct = parseDmProto(raw)
        if (direct.isNotEmpty()) return direct
        return runCatching { parseDmProto(inflateBytes(raw)) }.getOrDefault(emptyList())
    }

    /** 手搓的极简 protobuf 读取：只认 DmSegMobileReply.elems 里的 progress/mode/color/content。 */
    private fun parseDmProto(data: ByteArray): List<DanmakuItem> {
        val out = ArrayList<DanmakuItem>(300)
        var pos = 0

        fun varint(at: Int): Pair<Long, Int> {
            var i = at
            var shift = 0
            var value = 0L
            while (i < data.size && shift <= 63) {
                val b = data[i++].toInt() and 0xFF
                value = value or ((b and 0x7F).toLong() shl shift)
                if (b and 0x80 == 0) break
                shift += 7
            }
            return value to i
        }

        while (pos + 1 < data.size) {
            val (tag, next) = varint(pos)
            pos = next
            val field = (tag shr 3).toInt()
            when ((tag and 7L).toInt()) {
                0 -> pos = varint(pos).second
                1 -> pos += 8
                5 -> pos += 4
                2 -> {
                    val (lenValue, start) = varint(pos)
                    val end = (start + lenValue.toInt()).coerceAtMost(data.size)
                    if (field == 1 && end > start) {
                        var p = start
                        var id = 0L
                        var progress = 0L
                        var mode = 1
                        var color = 0xFFFFFF
                        var content = ""
                        while (p + 1 < end) {
                            val (etag, epos) = varint(p)
                            if (epos > end) break
                            p = epos
                            when ((etag and 7L).toInt()) {
                                0 -> {
                                    val (v, np) = varint(p)
                                    p = np
                                    when ((etag shr 3).toInt()) {
                                        1 -> id = v
                                        2 -> progress = v
                                        3 -> mode = v.toInt()
                                        5 -> color = v.toInt()
                                    }
                                }
                                2 -> {
                                    val (l, sp) = varint(p)
                                    val se = (sp + l.toInt()).coerceAtMost(end)
                                    if ((etag shr 3).toInt() == 7 && se > sp) {
                                        content = String(data, sp, se - sp, Charsets.UTF_8)
                                    }
                                    p = se
                                }
                                1 -> p += 8
                                5 -> p += 4
                            }
                        }
                        if (content.isNotBlank()) {
                            out.add(DanmakuItem(progress, mode, color, content, id))
                        }
                    }
                    pos = end
                }
                else -> return out
            }
        }
        return out
    }

    private fun decodeXmlBytes(raw: ByteArray): String {
        if (raw.isEmpty()) return ""
        // 弹幕接口现在回的是 Content-Encoding: deflate（raw，没有 zlib 头），
        // 老逻辑只认 gzip / 0x78 开头的 zlib，zip 解不开就直接空列表——所以一直看不到弹幕。
        val plain = runCatching { raw.toString(Charsets.UTF_8) }.getOrDefault("")
        if (plain.contains("<d p=")) return plain
        val gunzipped = if (raw.size > 1 && raw[0] == 0x1F.toByte() && raw[1] == 0x8B.toByte()) {
            runCatching {
                java.util.zip.GZIPInputStream(raw.inputStream()).readBytes().toString(Charsets.UTF_8)
            }.getOrDefault("")
        } else ""
        if (gunzipped.contains("<d p=")) return gunzipped
        // zlib 与 raw deflate 各试一次，谁解出 <d 就用谁
        for (nowrap in listOf(false, true)) {
            val text = runCatching {
                val inflater = Inflater(nowrap)
                inflater.setInput(raw)
                val buffer = ByteArray(64 * 1024)
                val out = java.io.ByteArrayOutputStream()
                while (!inflater.finished()) {
                    val n = inflater.inflate(buffer)
                    if (n == 0) {
                        if (inflater.needsInput() || inflater.needsDictionary()) break
                    }
                    out.write(buffer, 0, n)
                }
                inflater.end()
                out.toByteArray().toString(Charsets.UTF_8)
            }.getOrDefault("")
            if (text.contains("<d p=")) return text
        }
        return gunzipped.ifBlank { plain }
    }

    private fun unescape(text: String): String = text
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&amp;", "&")

    /* ---------------- 评论 ---------------- */

    private fun replyFrom(obj: JsonObject): Reply {
        val member = obj.o("member")
        val content = obj.o("content")
        val control = obj.o("reply_control")
        val preview = ArrayList<Reply>()
        val replies = obj.a("replies")
        if (replies != null) {
            for (element in replies) {
                val r = element as? JsonObject ?: continue
                preview.add(replyFrom(r))
            }
        }
        val emoteObj = content.o("emote")
        val emotes = mutableMapOf<String, String>()
        if (emoteObj != null) {
            for ((key, value) in emoteObj.entries) {
                val url = img((value as? JsonObject)?.s("url").orEmpty())
                if (url.isNotBlank()) {
                    emotes[key.trim('[', ']')] = url
                    emotes[key] = url
                }
            }
        }
        val pictureArr = content.a("pictures")
        val pictures = ArrayList<String>()
        if (pictureArr != null) {
            for (element in pictureArr) {
                val p = element as? JsonObject ?: continue
                val src = img(p.s("img_src").ifBlank { p.s("img_url") })
                if (src.isNotBlank()) pictures.add(src)
            }
        }
        // 正文里 @ 到的人：评论接口把被 @ 的人挂在 content.members，名字对得上就能点进空间
        val atMids = LinkedHashMap<String, Long>()
        content.a("members")?.forEach { element ->
            val o = element as? JsonObject ?: return@forEach
            val name = o.s("uname").ifBlank { o.s("name") }
            val mid = o.l("mid")
            if (name.isNotBlank() && mid > 0L) atMids[name] = mid
        }
        return Reply(
            rpid = obj.l("rpid"),
            uname = member.s("uname").ifBlank { obj.s("uname") },
            mid = member.l("mid").takeIf { it > 0L } ?: obj.l("mid"),
            avatar = img(member.s("avatar").ifBlank { obj.s("avatar") }),
            message = content.s("message").ifBlank { obj.s("message") },
            like = obj.l("like"),
            count = obj.l("rcount"),
            time = obj.l("ctime"),
            location = control.s("location"),
            subReplies = preview,
            emotes = emotes,
            pictures = pictures,
            atMids = atMids,
            level = member.o("level_info").i("current_level"),
        )
    }

    /* ---------------- 评论发送 ---------------- */

    suspend fun emotePanel(): List<Emote> {
        val root = Net.json(
            "https://api.bilibili.com/x/emote/user/panel/web?business=reply",
            "https://www.bilibili.com/",
            ttlMs = 30 * 60_000L,
        )
        val out = ArrayList<Emote>()
        val packages = root.o("data").a("packages")
        if (packages != null) {
            for (element in packages) {
                val pack = element as? JsonObject ?: continue
                val emotes = pack.a("emote") ?: continue
                for (e in emotes) {
                    val emo = e as? JsonObject ?: continue
                    val name = emo.s("text").trim('[', ']')
                    val url = img(emo.s("url"))
                    if (name.isNotBlank() && url.isNotBlank()) out.add(Emote(name, url))
                }
            }
        }
        return out
    }

    suspend fun uploadCommentImage(bytes: ByteArray, fileName: String): String {
        if (!Session.isLogin) return ""
        val root = Net.upload(
            url = "https://api.bilibili.com/x/dynamic/feed/draw/upload_bfs",
            fileName = fileName,
            bytes = bytes,
            extra = mapOf("category" to "daily", "csrf" to Session.csrf),
        )
        return img(root.o("data").s("image_url"))
    }

    suspend fun postReply(
        aid: Long,
        message: String,
        root: Long,
        parent: Long,
        pictures: List<String>,
    ): Pair<Boolean, String> {
        if (!Session.isLogin) return false to "请先登录后再评论"
        val form = mutableMapOf(
            "type" to "1",
            "oid" to aid.toString(),
            "message" to message,
            "plat" to "1",
            "ordering" to "time",
            "csrf" to Session.csrf,
        )
        if (root > 0L) form["root"] = root.toString()
        if (parent > 0L) form["parent"] = parent.toString()
        if (pictures.isNotEmpty()) {
            val json = pictures.joinToString(",", "[", "]") { "{\"img_src\":\"$it\"}" }
            form["pictures"] = json
        }
        val response = Net.post("https://api.bilibili.com/x/v2/reply/add", form)
        val code = response.i("code")
        return (code == 0) to response.s("message").ifBlank { if (code == 0) "ok" else "发送失败" }
    }

    data class ReplyPage(
        val items: List<Reply> = emptyList(),
        val next: Int = 0,
        val end: Boolean = true,
        /** 服务端给的真实评论总数（page.count）；-1 表示这页没带，界面退回动态自带的统计值 */
        val total: Int = -1,
    )

    /** 视频内发弹幕：progress 用毫秒，颜色默认白色。成功返回 true。 */
    suspend fun sendDanmaku(
        aid: Long,
        bvid: String,
        progressMs: Long,
        msg: String,
        color: Int = 0xFFFFFF,
    ): Pair<Boolean, String> {
        val text = msg.trim()
        if (text.isEmpty()) return false to "弹幕不能为空"
        if (aid <= 0L) return false to "视频信息还没加载好"
        if (Session.csrf.isBlank()) return false to "请先登录"
        val form = mapOf(
            "type" to "1",
            "oid" to aid.toString(),
            "msg" to text,
            "bvid" to bvid,
            "progress" to progressMs.coerceAtLeast(0L).toString(),
            "mode" to "1",
            "fontsize" to "25",
            "color" to color.toString(),
            "pool" to "0",
            "plat" to "2",
            "csrf" to Session.csrf,
        )
        val response = runCatching {
            Net.post("https://api.bilibili.com/x/v2/dm/post", form, "https://www.bilibili.com/video/$bvid")
        }.getOrNull() ?: return false to "网络异常，弹幕没发出去"
        val code = response.i("code")
        val message = response.s("message").ifBlank { if (code == 0) "ok" else "发送失败" }
        return (code == 0) to when {
            code == 0 -> "弹幕已发送"
            code == -101 -> "账号未登录"
            code == -111 -> "csrf 校验失败，重新登录后再试"
            code == 36703 -> "弹幕发得太快，歇一会儿"
            else -> message
        }
    }

    /** 解析 /x/v2/reply/main 或 /x/v2/reply/wbi/main 的返回；接口失败（-412/-352 等）返回 null。 */
    private fun parseReplyMain(root: JsonElement?, aid: Long, tag: String): ReplyPage? {
        if (root == null) {
            DebugLog.log("REPLY", "$tag aid=$aid 无响应")
            return null
        }
        val code = root.i("code")
        if (code != 0) {
            DebugLog.log("REPLY", "$tag aid=$aid code=$code ${root.s("message")}")
            return null
        }
        val data = root.o("data") ?: return ReplyPage()
        val out = ArrayList<Reply>()
        // 置顶评论单独挂在 top_replies，不在 replies 数组里；只解析 replies 会出现
        // 「评论数 1、列表却空」的情况，置顶必须先拼进来
        data.a("top_replies")?.forEach { element ->
            (element as? JsonObject)?.let { out.add(replyFrom(it)) }
        }
        data.a("replies")?.forEach { element ->
            (element as? JsonObject)?.let { out.add(replyFrom(it)) }
        }
        val cursor = data.o("cursor")
        val total = data.o("page").i("count")
        if (out.isEmpty()) {
            // 空返回也记一笔：真没评论、还是被风控掐了，日志里能分开看
            DebugLog.log("REPLY", "$tag aid=$aid 空 code=0 总数=$total")
        }
        return ReplyPage(
            items = out,
            next = cursor.i("next"),
            end = cursor.b("is_end") || out.isEmpty(),
            total = total,
        )
    }

    /** 老接口 /x/v2/reply（pn 分页），风控或新接口抖动时的兜底。 */
    private suspend fun replyByOldApi(aid: Long, sort: Int, page: Int): ReplyPage? {
        val sortParam = if (sort == 1) 2 else 0 // 0=按时间 2=按热度
        val root = runCatching {
            Net.json(
                "https://api.bilibili.com/x/v2/reply?type=1&oid=$aid&pn=$page&ps=20&sort=$sortParam&nohot=1",
                "https://www.bilibili.com/video/",
            )
        }.getOrNull() ?: return null
        val code = root.i("code")
        if (code != 0) {
            DebugLog.log("REPLY", "老接口 aid=$aid code=$code ${root.s("message")}")
            return null
        }
        val data = root.o("data") ?: return ReplyPage()
        val out = ArrayList<Reply>()
        data.a("top_replies")?.forEach { e -> (e as? JsonObject)?.let { out.add(replyFrom(it)) } }
        data.a("replies")?.forEach { e -> (e as? JsonObject)?.let { out.add(replyFrom(it)) } }
        val total = data.o("page").i("count")
        if (out.isEmpty()) DebugLog.log("REPLY", "老接口 aid=$aid 空 code=0 总数=$total")
        return ReplyPage(out, page + 1, out.size < 20 || page * 20 >= total, total)
    }

    /**
     * 一级评论。别人的号上偶发「评论区偶尔空白」，根子是这个接口对未登录/异地/同 IP 高频访问
     * 会间歇性回 -412（请求被拦截）或 -352，以前只发一次、失败就当空列表，界面就成了「没有评论」。
     * 现在按 ①WBI 签名版 → ②老 main → ③老 /x/v2/reply 逐级兜底，全挂再隔 400ms 重试一轮。
     */
    /** 评论首页缓存：同一个视频进来出去再进来，不必重新等一轮网络，评论区立刻就有内容 */
    private class ReplyMemo(val page: ReplyPage, val at: Long)
    private val replyMemo = java.util.concurrent.ConcurrentHashMap<String, ReplyMemo>()

    suspend fun replies(
        aid: Long,
        sort: Int,
        next: Int = 0,
        /** 评论挂载类型：1=视频，12=专栏，17=图文动态 */
        commentType: Int = 1,
        refererUrl: String = "https://www.bilibili.com/video/",
    ): ReplyPage {
        if (aid <= 0L) {
            DebugLog.log("REPLY", "aid 无效，跳过拉评论")
            return ReplyPage()
        }
        val memoKey = "$aid#$sort#$next#$commentType"
        replyMemo[memoKey]?.takeIf { System.currentTimeMillis() - it.at < 180_000L }?.let { return it.page }
        val mode = if (sort == 1) 3 else 2 // 3=热度 2=时间
        val referer = refererUrl
        suspend fun once(): ReplyPage? {
            // ① WBI 签名版：和网页端同一条，抗风控最好
            val wbi = runCatching {
                val query = Wbi.sign(
                    mapOf(
                        "type" to commentType.toString(),
                        "oid" to aid.toString(),
                        "mode" to mode.toString(),
                        "ps" to "20",
                        "next" to next.toString(),
                        "web_location" to "333.788",
                    )
                )
                Net.json("https://api.bilibili.com/x/v2/reply/wbi/main?$query", referer)
            }.getOrNull()
            parseReplyMain(wbi, aid, "wbi")?.let { return it }
            // ② 老 main（不带签名）
            val main = runCatching {
                Net.json(
                    "https://api.bilibili.com/x/v2/reply/main?type=$commentType&oid=$aid&mode=$mode&ps=20&next=$next&web_location=333.788",
                    referer,
                )
            }.getOrNull()
            parseReplyMain(main, aid, "main")?.let { return it }
            // ③ 最老的 /x/v2/reply：只适合第一页兜底（只有视频走这条）
            if (next == 0 && commentType == 1) replyByOldApi(aid, sort, 1)?.let { return it }
            return null
        }
        once()?.let {
            replyMemo[memoKey] = ReplyMemo(it, System.currentTimeMillis())
            return it
        }
        delay(400)
        val second = once()
        if (second == null) {
            DebugLog.log("REPLY", "评论三路都失败 aid=$aid sort=$sort next=$next 已重试一次")
            return ReplyPage()
        }
        replyMemo[memoKey] = ReplyMemo(second, System.currentTimeMillis())
        return second
    }

    /**
     * 评论区「按热度」：服务端热度榜对不少视频只挂 1~3 条（含置顶），直接翻页就变成
     * 「没有更多评论了」。这里把热度榜和时间序各翻 depth 页，去重合并后按点赞降序重排，
     * 既保证是真正的高赞在前，也不会像之前那样后面接一串零赞的新评论。
     */
    suspend fun hotReplies(aid: Long, depth: Int = 3): ReplyPage = coroutineScope {
        // 服务端热度榜常常只挂 1 条（含置顶），光翻热度页就是「只有一条热评」。
        // 这里热度榜 + 时间序先各挖 depth 页，去重后如果还不够一屏，再继续往深挖时间序，
        // 最后统一按点赞降序重排：既有真高赞在前，也不会出现只有一两条的情况。
        val hot = async { pullReplies(aid, 1, depth.coerceAtLeast(2)) }
        val latest = async { pullReplies(aid, 2, depth.coerceAtLeast(2)) }
        val merged = LinkedHashMap<Long, Reply>()
        for (r in hot.await() + latest.await()) {
            if (r.rpid <= 0L || !merged.containsKey(r.rpid)) merged[r.rpid] = r
        }
        var round = 0
        while (merged.size < 30 && round < 2) {
            round += 1
            val more = runCatching {
                pullReplies(aid, 2, depth.coerceAtLeast(2) + round * 2)
            }.getOrDefault(emptyList())
            if (more.isEmpty()) break
            for (r in more) {
                if (r.rpid > 0L && !merged.containsKey(r.rpid)) merged[r.rpid] = r
            }
        }
        val sorted = merged.values.sortedWith(
            compareByDescending<Reply> { it.like }.thenByDescending { it.time },
        )
        ReplyPage(items = sorted, next = 0, end = sorted.isEmpty())
    }

    private suspend fun pullReplies(aid: Long, sort: Int, depth: Int): List<Reply> {
        val out = ArrayList<Reply>()
        var next = 0
        var pages = 0
        var lastNext = -1
        while (pages < depth) {
            val page = runCatching { replies(aid, sort, next) }.getOrDefault(ReplyPage())
            if (page.items.isEmpty()) break
            out.addAll(page.items)
            if (page.end || page.next == lastNext) break
            lastNext = page.next
            next = page.next
            pages += 1
        }
        return out
    }

    suspend fun subReplies(aid: Long, rootId: Long, pn: Int): List<Reply> {
        val result = Net.json(
            "https://api.bilibili.com/x/v2/reply/reply?type=1&oid=$aid&root=$rootId&ps=10&pn=$pn",
            "https://www.bilibili.com/video/"
        )
        val out = ArrayList<Reply>()
        val array = result.o("data").a("replies")
        if (array != null) {
            for (element in array) {
                val obj = element as? JsonObject ?: continue
                out.add(replyFrom(obj))
            }
        }
        return out
    }

    /* ---------------- 互动 ---------------- */

    suspend fun isLiked(aid: Long): Boolean {
        if (!Session.isLogin) return false
        val root = Net.json("https://api.bilibili.com/x/web-interface/archive/has/like?aid=$aid", REFERER)
        val text = root["data"].raw()
        return text == "1" || text == "true"
    }

    suspend fun setLike(aid: Long, like: Boolean): Boolean {
        if (!Session.isLogin) return false
        val root = Net.post(
            "https://api.bilibili.com/x/web-interface/archive/like",
            mapOf("aid" to aid.toString(), "like" to if (like) "1" else "0", "csrf" to Session.csrf)
        )
        return root.i("code") == 0
    }

    suspend fun coinCount(aid: Long): Int {
        if (!Session.isLogin) return 0
        val root = Net.json("https://api.bilibili.com/x/web-interface/archive/coins?aid=$aid", REFERER)
        return root.o("data").i("multiply")
    }

    suspend fun giveCoin(aid: Long, count: Int, alsoLike: Boolean): Boolean {
        if (!Session.isLogin) return false
        val root = Net.post(
            "https://api.bilibili.com/x/web-interface/coin/add",
            mapOf(
                "aid" to aid.toString(),
                "multiply" to count.toString(),
                "select_like" to if (alsoLike) "1" else "0",
                "csrf" to Session.csrf,
            )
        )
        return root.i("code") == 0
    }

    suspend fun shareAdd(aid: Long): Boolean {
        if (!Session.isLogin) return false
        val root = Net.post(
            "https://api.bilibili.com/x/web-interface/share/add",
            mapOf("aid" to aid.toString(), "csrf" to Session.csrf)
        )
        return root.i("code") == 0
    }

    /** 是否已收藏。data 是 {count, favoured} 对象，以前把整个 data 当原始值读，永远解析成 false。
     *  接口失败返回 null，绝不把「查不到」当成「没收藏」。 */
    suspend fun isFavoured(aid: Long): Boolean? {
        if (!Session.isLogin) return null
        val root = Net.json("https://api.bilibili.com/x/v2/fav/video/favoured?aid=$aid", REFERER)
            ?: return null
        if (root.l("code") != 0L) return null
        val data = root["data"]
        val obj = data as? JsonObject
        if (obj != null) return obj.b("favoured")
        return when (data.raw()) {
            "1", "true" -> true
            "0", "false" -> false
            else -> null
        }
    }

    suspend fun favFolders(): List<FavFolder> {
        if (!Session.isLogin) return emptyList()
        val root = Net.json(
            "https://api.bilibili.com/x/v3/fav/folder/created/list-all?up_mid=${Session.mid}&web_location=333.1387",
            REFERER,
            ttlMs = 60_000L,
        )
        val out = ArrayList<FavFolder>()
        val array = root.o("data").a("list")
        if (array != null) {
            for (element in array) {
                val f = element as? JsonObject ?: continue
                out.add(FavFolder(f.l("id"), f.s("title"), f.i("media_count")))
            }
        }
        return out
    }

    /** 这个视频当前被收进了哪几个收藏夹（用于收藏面板回显勾选）。
     *  走 created/list-all 带 rid=aid：每个收藏夹会带 fav_state（1=收了这条）。
     *  以前用 /x/v3/fav/resource/ids?media_id=aid —— 那个接口的 media_id 是收藏夹 mlid，
     *  拿视频 aid 去查必然 -400，日志里每次开视频都刷一条。失败返回 null，别当成「没收藏」。 */
    suspend fun favFolderIds(aid: Long): List<Long>? {
        if (!Session.isLogin || aid <= 0L) return null
        val root = Net.json(
            "https://api.bilibili.com/x/v3/fav/folder/created/list-all" +
                "?up_mid=${Session.mid}&rid=$aid&type=2&web_location=333.999",
            REFERER,
        ) ?: return null
        if (root.l("code") != 0L) return null
        val array = root.o("data").a("list") ?: return null
        val out = ArrayList<Long>()
        for (element in array) {
            val obj = element as? JsonObject ?: continue
            if (obj.l("fav_state") == 1L) {
                val id = obj.l("id")
                if (id > 0L) out.add(id)
            }
        }
        return out
    }

    /** 新建收藏夹，返回 (成功, 提示)。 */
    suspend fun createFavFolder(title: String, privacy: Int = 0): Pair<Boolean, String> {
        if (!Session.isLogin) return false to "请先登录"
        if (title.isBlank()) return false to "名字不能为空"
        val root = Net.post(
            "https://api.bilibili.com/x/v3/fav/folder/add",
            mapOf("title" to title.trim(), "privacy" to privacy.toString(), "csrf" to Session.csrf),
            REFERER,
        )
        val code = root.i("code")
        return (code == 0) to root.s("message").ifBlank { if (code == 0) "ok" else "创建失败" }
    }

    /** 删除收藏夹（里面的视频仍在，只是夹子没了）。 */
    suspend fun deleteFavFolder(mediaId: Long): Pair<Boolean, String> {
        if (!Session.isLogin) return false to "请先登录"
        if (mediaId <= 0L) return false to "收藏夹不存在"
        val root = Net.post(
            "https://api.bilibili.com/x/v3/fav/folder/del",
            mapOf("media_id" to mediaId.toString(), "csrf" to Session.csrf),
            REFERER,
        )
        val code = root.i("code")
        return (code == 0) to root.s("message").ifBlank { if (code == 0) "ok" else "删除失败" }
    }

    suspend fun favDeal(aid: Long, add: List<Long>, del: List<Long>): Boolean {
        if (!Session.isLogin) return false
        val root = Net.post(
            "https://api.bilibili.com/x/v3/fav/resource/deal",
            mapOf(
                "rid" to aid.toString(),
                "type" to "2",
                "add_media_ids" to add.joinToString(","),
                "del_media_ids" to del.joinToString(","),
                "csrf" to Session.csrf,
            )
        )
        return root.i("code") == 0
    }

    /* ---------------- 直播 ---------------- */

    suspend fun liveRecommend(page: Int): List<LiveRoom> {
        // 官方首页直播推荐是算法排出来的（兴趣 + 分区多样性），
        // 以前用的 area/getRoomList(parent_area_id=0, sort=online) 只是「全站按人气排序」，
        // 所以怎么刷都跟官方不是一回事。这里换成官方网页首页同一个推荐源。
        val out = ArrayList<LiveRoom>()
        val root = runCatching {
            Net.json(
                "https://api.live.bilibili.com/xlive/web-interface/v1/index/getList" +
                    "?platform=web&page=$page&page_size=30",
                "https://live.bilibili.com/",
            )
        }.getOrNull()
        val data = root?.o("data")
        data?.a("recommend_room_list")?.forEach { element ->
            val o = element as? JsonObject ?: return@forEach
            liveFrom(o)?.let { out.add(it) }
        }
        data?.a("room_list")?.forEach { element ->
            val o = element as? JsonObject ?: return@forEach
            val room = liveFrom(o) ?: return@forEach
            if (out.none { it.roomId == room.roomId }) out.add(room)
        }
        // 推荐不够一屏就补一页全站热门，别让列表停在几条上
        if (out.size < 12) {
            liveByArea(0, page).forEach { room ->
                if (out.none { it.roomId == room.roomId }) out.add(room)
            }
        }
        return out
    }

    suspend fun liveByArea(parentAreaId: Int, page: Int, areaId: Int = 0): List<LiveRoom> {
        val root = Net.json(
            "https://api.live.bilibili.com/room/v1/area/getRoomList?platform=web&parent_area_id=$parentAreaId" +
                "&area_id=$areaId&sort_type=online&page=$page&page_size=20",
            "https://live.bilibili.com/"
        )
        return liveFromArray(root.a("data"))
    }

    /** 直播大分区（官方网页顶栏那一排：网游/手游/单机/虚拟主播/娱乐/聊天室…）。 */
    private var liveAreaCache: Pair<Long, List<LiveArea>>? = null

    suspend fun liveAreas(): List<LiveArea> {
        liveAreaCache?.let { (at, list) ->
            if (System.currentTimeMillis() - at < 30 * 60_000L && list.isNotEmpty()) return list
        }
        val root = runCatching {
            Net.json(
                "https://api.live.bilibili.com/xlive/web-interface/v1/index/getWebAreaList?source_id=2",
                "https://live.bilibili.com/",
            )
        }.getOrNull() ?: return emptyList()
        val out = ArrayList<LiveArea>()
        root.o("data").a("data")?.forEach { element ->
            val o = element as? JsonObject ?: return@forEach
            val id = o.i("id")
            val name = o.s("name")
            // 301＝「帮我玩」：网页端 getRoomList 对这个 parent 直接 404，拉回来是空的/串成赛事，
            // 官方 app 才有。宁可不给这个 tab，也不能点进去显示别人分区的内容
            if (id > 0 && name.isNotBlank() && id != 301) out.add(LiveArea(id, name))
        }
        if (out.isNotEmpty()) liveAreaCache = System.currentTimeMillis() to out
        return out
    }

    /** 「全部标签」页要的一级 + 二级分区树（带每个二级分区的图标）。 */
    private var liveAreaTreeCache: Pair<Long, List<com.lihuan.bili.data.LiveAreaGroup>>? = null

    suspend fun liveAreaTree(): List<com.lihuan.bili.data.LiveAreaGroup> {
        liveAreaTreeCache?.let { (at, list) ->
            if (System.currentTimeMillis() - at < 30 * 60_000L && list.isNotEmpty()) return list
        }
        val root = runCatching {
            Net.json(
                "https://api.live.bilibili.com/xlive/web-interface/v1/index/getWebAreaList?source_id=2",
                "https://live.bilibili.com/",
            )
        }.getOrNull() ?: return emptyList()
        val out = ArrayList<com.lihuan.bili.data.LiveAreaGroup>()
        root.o("data").a("data")?.forEach { element ->
            val o = element as? JsonObject ?: return@forEach
            val pid = o.i("id")
            val pname = o.s("name")
            if (pid <= 0 || pname.isBlank()) return@forEach
            // 「帮我玩」网页接口拉不到房间，不进标签墙
            if (pid == 301) return@forEach
            val subs = ArrayList<com.lihuan.bili.data.LiveSubArea>()
            o.a("list")?.forEach { sEl ->
                val sub = sEl as? JsonObject ?: return@forEach
                // 这里 id 是字符串（"86"），按字符串取再转数字，别直接用 i()
                val sid = sub.s("id").toIntOrNull() ?: sub.i("id")
                val sname = sub.s("name")
                if (sid <= 0 || sname.isBlank()) return@forEach
                subs.add(
                    com.lihuan.bili.data.LiveSubArea(
                        id = sid,
                        name = sname,
                        pic = img(sub.s("pic")),
                        parentId = pid,
                    )
                )
            }
            out.add(com.lihuan.bili.data.LiveAreaGroup(pid, pname, subs))
        }
        if (out.isNotEmpty()) liveAreaTreeCache = System.currentTimeMillis() to out
        return out
    }

    private fun liveFromArray(array: JsonArray?): List<LiveRoom> {
        if (array == null) return emptyList()
        val out = ArrayList<LiveRoom>(array.size)
        for (element in array) {
            val obj = element as? JsonObject ?: continue
            liveFrom(obj)?.let { out.add(it) }
        }
        return out
    }

    private fun liveFrom(o: JsonObject): LiveRoom? {
        val roomId = o.l("roomid").takeIf { it > 0 } ?: o.l("room_id")
        if (roomId <= 0L) return null
        val cover = o.s("user_cover").ifBlank { o.s("cover") }
            .ifBlank { o.s("system_cover") }
            .ifBlank { o.o("cover")?.s("src").orEmpty() }
        return LiveRoom(
            roomId = roomId,
            title = o.s("title"),
            cover = img(cover),
            uname = o.s("uname").ifBlank { o.s("name") },
            face = img(o.s("face").ifBlank { o.s("uface") }),
            online = o.l("online").takeIf { it > 0 } ?: o.o("watched_show").l("num"),
            area = o.s("area_name").ifBlank { o.s("area_v2_name") }.ifBlank { o.s("area_v2_parent_name") },
        )
    }

    /** 刚拉到的直播地址（30 秒内直接用）：列表里提前拉好，点进直播间就少等一个来回 */
    private val liveSourceMemo = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, LiveSource>>()

    suspend fun prefetchLive(roomId: Long) {
        if (roomId <= 0L) return
        runCatching { liveSource(roomId) }
    }

    suspend fun liveSource(roomId: Long, qn: Int = 10000): LiveSource {
        val key = "$roomId#$qn"
        liveSourceMemo[key]?.let { (at, cached) ->
            if (System.currentTimeMillis() - at < 30_000L) return cached
        }
        val root = Net.json(
            "https://api.live.bilibili.com/xlive/web-room/v2/index/getRoomPlayInfo?room_id=$roomId" +
                "&protocol=0,1&format=0,1,2&codec=0,1&qn=$qn&platform=web&ptype=8&dolby=5&panorama=1",
            "https://live.bilibili.com/"
        )
        val data = root.o("data")
        val streams = data.o("playurl_info").o("playurl").a("stream")
        // 同一路清晰度会回好几个 host（官方 CDN、阿里/腾讯、还有 PCDN 的 mcdn）。
        // 以前只取第一个，撞上 mcdn 那种 P2P 节点就会卡半天才出画面。
        val hlsCandidates = ArrayList<String>()
        val flvCandidates = ArrayList<String>()
        var fallback = ""
        var currentQn = 0
        if (streams != null) {
            for (element in streams) {
                val stream = element as? JsonObject ?: continue
                val protocol = stream.s("protocol_name")
                val formats = stream.a("format") ?: continue
                for (fElement in formats) {
                    val format = fElement as? JsonObject ?: continue
                    val codecs = format.a("codec") ?: continue
                    for (cElement in codecs) {
                        val codec = cElement as? JsonObject ?: continue
                        val infos = codec.a("url_info").orEmpty()
                        val base = codec.s("base_url")
                        if (infos.isEmpty() || base.isBlank()) continue
                        for (infoEl in infos) {
                            val info = infoEl as? JsonObject ?: continue
                            val host = info.s("host")
                            val extra = info.s("extra")
                            if (host.isBlank()) continue
                            val url = host + base + extra
                            val isHls = protocol.contains("hls", ignoreCase = true) ||
                                base.contains(".m3u8", ignoreCase = true)
                            if (isHls) {
                                if (!hlsCandidates.contains(url)) hlsCandidates.add(url)
                            } else if (format.s("format_name") == "flv" && url.contains(".flv")) {
                                if (!flvCandidates.contains(url)) flvCandidates.add(url)
                            } else if (fallback.isBlank() && format.s("format_name") == "fmp4") {
                                fallback = url
                            }
                        }
                        if (currentQn == 0 && codec.i("current_qn") > 0) currentQn = codec.i("current_qn")
                    }
                }
            }
        }
        // 选线打分：官方 bilivideo.com 直连最好，其次是其它 CDN 域名，PCDN（mcdn / szbdyd）最差
        fun lineScore(u: String): Int = when {
            u.contains(".mcdn.") || u.contains("szbdyd") -> 3
            u.contains(".bilivideo.com") -> 0
            u.contains(".bilivideo.cn") -> 1
            else -> 2
        }
        val hls = hlsCandidates.minByOrNull { lineScore(it) }.orEmpty()
        // FLV：minihevc 是 HEVC 小体积流，很多机器硬解不了，排到最后
        val flv = flvCandidates.minByOrNull { lineScore(it) + if (it.contains("minihevc")) 4 else 0 }
            .orEmpty()
        // 可用清晰度：官方直接给 g_qn_desc 列表
        val qualities = ArrayList<LiveQuality>()
        data.o("playurl_info").o("playurl").a("g_qn_desc")?.forEach { element ->
            val o = element as? JsonObject ?: return@forEach
            val qnValue = o.i("qn")
            val name = o.s("desc")
            if (qnValue > 0 && name.isNotBlank()) qualities.add(LiveQuality(qnValue, name))
        }
        val title = data.o("room_info").s("title").ifBlank { "直播" }
        val uname = data.o("anchor_info").o("base_info").s("uname")
        val cover = img(data.o("room_info").s("cover"))
        val built = LiveSource(
            hlsUrl = hls.ifBlank { fallback },
            flvUrl = flv,
            title = title,
            uname = uname,
            cover = cover,
            roomId = roomId,
            qualities = qualities,
            currentQn = currentQn.takeIf { it > 0 } ?: qn,
        )
        if (built.hlsUrl.isNotBlank()) {
            if (liveSourceMemo.size > 24) liveSourceMemo.clear()
            liveSourceMemo[key] = System.currentTimeMillis() to built
        }
        return built
    }

    /** 直播间聊天/弹幕列表（带昵称），轮询即可当评论区用。 */
    suspend fun liveChat(roomId: Long): List<LiveChat> {
        val root = Net.json(
            "https://api.live.bilibili.com/xlive/web-room/v1/dM/gethistory?roomid=$roomId&room_type=0",
            "https://live.bilibili.com/"
        )
        val out = ArrayList<LiveChat>()

        /**
         * 历史弹幕里其实带着 uid / 用户等级 / 粉丝牌，和 websocket 推的 DANMU_MSG 是同一套身份。
         * 以前只取了 nickname + text，进房那批历史留言就光秃秃没有等级灯牌，看着像"根本没做"。
         * 字段各家版本不一致，能取到就填，取不到留空，不影响出留言。
         */
        fun toChat(o: JsonObject, isAdminList: Boolean): LiveChat? {
            val text = o.s("text")
            if (text.isBlank()) return null
            // 历史留言里带的表情：emoticon 是这条用的那张（text/url 都在），emots 是整包名单。
            // 以前完全没读，进房那批「[笑]」就只能显示方括号——表情时有时无就是这么来的
            runCatching {
                o.o("emoticon")?.let { e ->
                    val url = e.s("url").ifBlank { e.s("gif_url") }
                    if (url.isNotBlank()) {
                        listOf(
                            e.s("text"),
                            e.s("emoticon_unique"),
                            e.s("emoji"),
                        ).forEach { name ->
                            if (name.isNotBlank()) Emotes.remember(name, url)
                        }
                    }
                }
                o.o("emots")?.forEach { (name, value) ->
                    val e = value as? JsonObject ?: return@forEach
                    val url = e.s("url").ifBlank { e.s("gif_url") }
                    if (url.isNotBlank()) Emotes.remember(name, url)
                }
            }
            val uid = o.l("uid").takeIf { it > 0L } ?: o.o("user").l("uid")
            // 用户等级：历史弹幕里 user_level 是数组 [等级, ?, 颜色, 排名]，websocket 那边同名字段是整数
            val level = (o["user_level"] as? JsonArray)?.getOrNull(0)?.let {
                (it as? JsonPrimitive)?.content?.toIntOrNull()
            } ?: o.i("user_level").takeIf { it in 1..100 }
                ?: o.i("level").takeIf { it in 1..100 }
                ?: 0
            // 粉丝牌：绝大多数是 [{level, medal_name, medal_color}]，也见过 [等级, 名字, ...] 的数组写法
            val medalEl = (o["medal"] as? JsonArray)?.firstOrNull { it is JsonObject }
                ?: (o.o("user")["medal"] as? JsonArray)?.firstOrNull { it is JsonObject }
            val medalObj = medalEl as? JsonObject
            val medalArr = (o["medal"] as? JsonArray)?.takeIf {
                it.isNotEmpty() && it[0] !is JsonObject
            }
            val medalLevel = medalObj?.i("level") ?: (medalArr?.getOrNull(0) as? JsonPrimitive)
                ?.content?.toIntOrNull() ?: 0
            val medalName = medalObj?.s("medal_name").orEmpty().ifBlank {
                (medalArr?.getOrNull(1) as? JsonPrimitive)?.content.orEmpty()
            }
            val medalColor = run {
                val dec = medalObj?.i("medal_color")
                    ?: (medalArr?.getOrNull(4) as? JsonPrimitive)?.content?.toIntOrNull() ?: 0
                if (dec != 0) return@run dec
                // 新版给的是 "#ff7f00" 这种字符串，转成 RGB 整数，灯牌才是主播设的那个颜色
                val hex = medalObj?.s("v2_medal_color_start").orEmpty()
                    .ifBlank { medalObj?.s("medal_color_start").orEmpty() }
                    .removePrefix("#")
                hex.takeLast(6).toIntOrNull(16) ?: 0
            }
            return LiveChat(
                nick = o.s("nickname").ifBlank { o.o("user").s("uname") }
                    .ifBlank { if (isAdminList) "房管" else "观众" },
                text = text,
                uid = uid,
                level = level,
                medalName = medalName.takeIf { medalLevel > 0 }.orEmpty(),
                medalLevel = if (medalName.isBlank()) 0 else medalLevel,
                medalColor = medalColor,
                isAdmin = isAdminList || o.i("isadmin") == 1,
            )
        }

        // admin 是房管最近的几条，混在普通弹幕前面一起当留言
        root.o("data").a("admin")?.forEach { element ->
            val o = element as? JsonObject ?: return@forEach
            toChat(o, true)?.let { out.add(it) }
        }
        root.o("data").a("room")?.forEach { element ->
            val o = element as? JsonObject ?: return@forEach
            toChat(o, false)?.let { out.add(it) }
        }
        return out
    }

    /** 弹幕服务器 token + 地址列表（getDanmuInfo 现在必须带 wbi 签名，不然 -352）。 */
    /** 短号 → 真实房间号：getDanmuInfo 和弹幕认证都必须用真实房间号，传短号会拿到无效 token */
    private val realRoomIds = java.util.concurrent.ConcurrentHashMap<Long, Long>()

    suspend fun realRoomId(roomId: Long): Long {
        if (roomId <= 0L) return 0L
        realRoomIds[roomId]?.let { return it }
        val id = runCatching {
            Net.json(
                "https://api.live.bilibili.com/room/v1/Room/room_init?id=$roomId",
                "https://live.bilibili.com/",
            ).o("data").l("room_id")
        }.getOrDefault(0L)
        if (id > 0L) realRoomIds[roomId] = id
        return if (id > 0L) id else roomId
    }

    suspend fun liveDanmuInfo(roomId: Long): Pair<String, List<String>>? {
        val real = realRoomId(roomId)
        val query = Wbi.sign(mapOf("id" to real.toString(), "type" to "0"))
        val root = runCatching {
            Net.json(
                "https://api.live.bilibili.com/xlive/web-room/v1/index/getDanmuInfo?$query",
                "https://live.bilibili.com/",
            )
        }.getOrNull() ?: return null
        val data = root.o("data")
        val token = data.s("token")
        if (token.isBlank()) return null
        val urls = ArrayList<String>()
        data.a("host_list")?.forEach { element ->
            val o = element as? JsonObject ?: return@forEach
            val host = o.s("host")
            val port = o.i("wss_port")
            if (host.isNotBlank() && port > 0) urls.add("wss://$host:$port/sub")
        }
        if (urls.isEmpty()) urls.add("wss://broadcastlv.chat.bilibili.com:443/sub")
        return token to urls
    }

    /** 设备指纹 buvid3：弹幕认证要带，没登录态时本地也没有，现取一个存着。 */
    private var buvidCache = ""

    suspend fun buvid3(): String {
        val local = Session.cookie("buvid3")
        if (local.isNotBlank()) return local
        if (buvidCache.isNotBlank()) return buvidCache
        val v = runCatching {
            Net.json(
                "https://api.bilibili.com/x/frontend/finger/spi",
                "https://www.bilibili.com/",
                withCookie = false,
            ).o("data").s("b_3")
        }.getOrNull().orEmpty()
        if (v.isNotBlank()) buvidCache = v
        return v
    }

    /**
     * 「X人看过」的累计值（room/get_info 的 watched_show.num）。
     * 注意 get_info 里的 online 是人气值，比真实在线人数大几十倍，别拿它当人数显示；
     * 真实在线数走弹幕服务器的 ONLINE_RANK_COUNT 推送。
     */
    suspend fun liveOnline(roomId: Long): Long {
        if (roomId <= 0L) return 0L
        val real = realRoomId(roomId)
        // ① getInfoByRoom 加上 wbi 签名才会给数据，而且 watched_show 是有值的
        //（room/get_info 那条现在 watched_show 恒为 null，只剩一个 online 人气值）
        val watched = runCatching {
            val q = Wbi.sign(mapOf("room_id" to real.toString()))
            Net.json(
                "https://api.live.bilibili.com/xlive/web-room/v1/index/getInfoByRoom?$q",
                "https://live.bilibili.com/$real",
            ).o("data").o("watched_show").l("num")
        }.getOrDefault(0L)
        if (watched > 0L) return watched
        // ② 老接口兜底，有些房间只在这里给
        val old = runCatching {
            Net.json(
                "https://api.live.bilibili.com/room/v1/Room/get_info?room_id=$real",
                "https://live.bilibili.com/$real",
            ).o("data").o("watched_show").l("num")
        }.getOrDefault(0L)
        // 注意：这两个接口里的 online 都是人气值，绝不能当在线人数返回
        return old.coerceAtLeast(0L)
    }

    /* ---------------- 动态 ---------------- */

    private val portraitCache = HashMap<String, Boolean>()

    suspend fun dynamics(
        page: Int,
        offset: String,
        type: String = "all",
    ): Triple<List<DynamicEntry>, String, Boolean>? {
        // 官方 web 这条分页只认 offset 游标，page 恒为 1。
        // 以前跟着 page 一起递增，服务端每次都当成"又点了一次第一页"，第二页直接回空，
        // 列表划几条就"没有更多了"，就是这个 page 参数害的
        // 注意：游标这里必须传原样。签名和拼 query 都要自己编一次，
        // 之前先 URLEncoder 编了一遍再交给 Wbi.sign 编第二遍，% 变成 %25，
        // 第二页起服务端认不出游标、直接回空，看着就像「刷几条就没有了」
        val first = fetchFeed(type, offset, offset)
        // 首屏没有游标，直接返回结果（失败时是 null，交给上层重试，不当成到底）
        if (offset.isBlank()) return first
        if (first != null && first.first.isNotEmpty()) return first
        // 还是没数据：把游标再原样重试一次（限流/抖一下就回空的常见）
        val raw = fetchFeed(type, offset, offset)
        return when {
            raw != null && raw.first.isNotEmpty() -> raw
            first != null -> first
            else -> raw
        }
    }

    /** 动态流的一页：offset 原样（或编码后）拼进 query，由调用方决定用哪种。
     *  返回 null 表示这一轮请求根本没成功（风控/超时/非 200），**不等于**服务端说没有更多了。 */
    private suspend fun fetchFeed(
        type: String,
        offsetParam: String,
        prevOffset: String,
    ): Triple<List<DynamicEntry>, String, Boolean>? {
        // 未签名的那条 URL 自己编一次（签名那条由 Wbi.sign 负责编码，
        // 传进来的 offsetParam 一律当原文，避免编两遍把游标弄坏）
        val plainOffset = runCatching {
            java.net.URLEncoder.encode(offsetParam, "UTF-8").replace("+", "%20")
        }.getOrDefault(offsetParam)
        // 官方 web 端 feed/all 带的是一整套 features（不止 itemOpusStyle）。
        // 只给 itemOpusStyle 时服务端会退回旧版动态结构：图文/新版 opus 动态被吞掉，
        // 一页回来的条数也少，看着就是「好多 UP 的动态没上来」
        val features = "itemOpusStyle,listOnlyfans,opusBigCover,onlyfansVote," +
            "decorationCard,onlyfansAssetsV2,forwardListHidden,ugcDelete"
        val plainFeatures = runCatching {
            java.net.URLEncoder.encode(features, "UTF-8").replace("+", "%20")
        }.getOrDefault(features)
        val plain = "type=$type&offset=$plainOffset" +
            "&features=$plainFeatures&timezone_offset=-480&web_location=333.1365"
        // 动态流现在也会被 WBI 风控：不带签名偶发 -352，返回里没有 data，
        // 页面就当成"到底了"，滑几条就没了。先签一次，签名版失败再退回原样
        val signed = runCatching {
            Wbi.sign(
                mapOf(
                    "type" to type,
                    "offset" to offsetParam,
                    "features" to features,
                    "timezone_offset" to "-480",
                    "web_location" to "333.1365",
                )
            )
        }.getOrNull()
        val urls = buildList {
            if (!signed.isNullOrBlank()) {
                add("https://api.bilibili.com/x/polymer/web-dynamic/v1/feed/all?$signed")
            }
            add("https://api.bilibili.com/x/polymer/web-dynamic/v1/feed/all?$plain")
        }.distinct()
        for (url in urls) {
            repeat(2) { attempt ->
                val root = runCatching { Net.json(url, REFERER) }.getOrNull()
                val data = root?.o("data")
                val array = data?.a("items")
                // 只有真拿到 items 数组才算这页成功（空数组也算：服务端确实给到这儿了）
                if (data != null && array != null) {
                    val out = ArrayList<DynamicEntry>(array.size)
                    for (element in array) {
                        val obj = element as? JsonObject ?: continue
                        dynamicFrom(obj)?.let { out.add(it) }
                    }
                    val next = data.s("offset")
                    // has_more 缺字段时用"游标有没有前进"兜底，别一上来就判到底
                    val more = data.b("has_more") || (next.isNotBlank() && next != prevOffset)
                    return Triple(out, next, more)
                }
                if (attempt == 0) delay(250)
            }
        }
        return null
    }

    /**
     * 任意 B 站文章链接 → 正文。
     * 专栏是 read/cv<id>；新版「图文」给的是 opus/<id>，真正的 cv 号只在页面里，
     * 先抓一次图文页 HTML 换 cv（普通 GET，没有 JS，不会像 WebView 那样闪）；
     * 换不到就当它是纯图文，走动态详情接口，把标题和整段文字拿回来。
     */
    suspend fun openArticle(rawUrl: String): ArticleDetail? {
        val url = rawUrl.trim()
        val cv = Regex("/read/cv(\\d+)").find(url)?.groupValues?.getOrNull(1)
            ?: Regex("bilibili://article/(\\d+)").find(url)?.groupValues?.getOrNull(1)
        if (cv != null) article(cv.toLongOrNull() ?: 0L)?.let { return it }
        val opusId = Regex("(?:bilibili://opus/|/opus/)(\\d+)").find(url)
            ?.groupValues?.getOrNull(1)?.toLongOrNull() ?: return null
        runCatching {
            val html = Net.text(
                "https://www.bilibili.com/opus/$opusId",
                "https://www.bilibili.com/",
            )
            Regex("(?:read/cv|article/)(\\d{5,})").find(html)
                ?.groupValues?.getOrNull(1)?.toLongOrNull()
        }.getOrNull()?.let { fromHtml -> article(fromHtml)?.let { return it } }
        return opusArticle(opusId)
    }

    /** 纯图文（没有专栏号）：走动态详情，拿标题、正文和配图，按文章页排版。 */
    private suspend fun opusArticle(opusId: Long): ArticleDetail? {
        // 两条都试：opus/detail 是图文详情页用的，正文更全；detail 兜底
        val urls = ArrayList<String>(2)
        runCatching {
            Wbi.sign(
                mapOf(
                    "id" to opusId.toString(),
                    "timezone_offset" to "-480",
                    "features" to "itemOpusStyle",
                )
            )
        }.getOrNull()?.let {
            urls.add("https://api.bilibili.com/x/polymer/web-dynamic/v1/opus/detail?$it")
        }
        runCatching {
            Wbi.sign(mapOf("id" to opusId.toString(), "features" to "itemOpusStyle"))
        }.getOrNull()?.let {
            urls.add("https://api.bilibili.com/x/polymer/web-dynamic/v1/detail?$it")
        }
        var best: ArticleDetail? = null
        for (u in urls) {
            val one = parseOpus(opusId, u) ?: continue
            val cur = best
            if (cur == null || one.content.length > cur.content.length) best = one
        }
        return best
    }

    private suspend fun parseOpus(opusId: Long, url: String): ArticleDetail? {
        val root = runCatching { Net.json(url, REFERER) }.getOrNull()
        val item = root?.o("data")?.o("item") ?: return null
        // basic 里带着评论挂载点：comment_type=12 时 comment_id_str 就是真正的专栏号，
        // 走 x/article/view 能拿到整篇 content（summary 是截断过的，末尾带省略号）
        val basic = item.o("basic") ?: item.o("modules")?.o("module_basic")
        val cType = basic.l("comment_type").toInt()
        val cIdStr = basic.s("comment_id_str").ifBlank { basic.s("rid_str") }
        val cId = cIdStr.toLongOrNull() ?: 0L
        if (cType == 12 && cId > 0L) {
            article(cId)?.let { return it }
        }
        // basic 没给 12 的，再从跳转链接里抠一次专栏号（有的条目只在 jump_url 里带 article/xxx）
        val jumpAll = listOf(
            item.s("basic").ifBlank { item.o("basic").s("jump_url") },
            item.o("modules")?.o("module_dynamic")?.o("major")?.o("opus")?.s("jump_url").orEmpty(),
        ).joinToString(" ")
        Regex("""article/(\d+)""").find(jumpAll)?.groupValues?.get(1)?.toLongOrNull()?.let { cv ->
            if (cv > 0L) article(cv)?.let { return it }
        }
        val modules = item.o("modules")
        val author = modules.o("module_author")
        val opus = modules.o("module_dynamic").o("major").o("opus")
        val summary = opus.o("summary")
        var text = summary.s("text").ifBlank { modules.o("module_dynamic").s("desc") }
        // 富文本节点拼起来常常比 summary.text 更全（summary 会在省略号处截断）
        val nodes = summary.a("rich_text_nodes")
        if (nodes != null && nodes.isNotEmpty()) {
            val joined = buildString {
                for (n in nodes) {
                    val node = n as? JsonObject ?: continue
                    append(node.s("text").ifBlank { node.s("orig_text") })
                }
            }
            if (joined.length > text.length) text = joined
        }
        if (text.isBlank()) return null
        val pics = ArrayList<String>()
        opus.a("pics")?.forEach { p ->
            val pic = p as? JsonObject ?: return@forEach
            pics.add(img(pic.s("url").ifBlank { pic.s("src") }))
        }
        return ArticleDetail(
            id = opusId,
            title = summary.s("title").ifBlank { author.s("name") },
            cover = pics.firstOrNull().orEmpty(),
            authorName = author.s("name"),
            authorFace = img(author.s("face")),
            authorMid = author.l("mid"),
            pubDate = author.l("pub_ts"),
            content = text,
            likes = modules.o("module_stat").o("like").l("count"),
            comments = modules.o("module_stat").o("comment").l("count"),
            commentType = if (cType > 0) cType else 17,
            commentOid = if (cId > 0L) cId else opusId,
            dynamicId = opusId.toString(),
            referer = "https://www.bilibili.com/opus/$opusId",
        )
    }

    /** 专栏/图文正文：web 端 x/article/view 直接给整篇 content，按原生页排版，不再塞 WebView。 */
    suspend fun article(id: Long): ArticleDetail? {
        if (id <= 0L) return null
        val url = "https://api.bilibili.com/x/article/view?id=$id"
        repeat(2) { attempt ->
            val root = runCatching {
                Net.json(url, "https://www.bilibili.com/read/cv$id")
            }.getOrNull()
            val data = root?.o("data")
            if (data != null) {
                val author = data.o("author")
                val stats = data.o("stats")
                val cover = (data.a("image_urls")?.firstOrNull() as? String).orEmpty()
                val body = data.s("content").ifBlank { data.s("summary") }
                return ArticleDetail(
                    id = id,
                    title = data.s("title"),
                    cover = img(cover),
                    authorName = author.s("name"),
                    authorFace = img(author.s("face")),
                    authorMid = author.l("mid"),
                    pubDate = data.l("publish_time"),
                    content = body,
                    views = stats.l("view"),
                    likes = stats.l("like"),
                    comments = stats.l("reply"),
                    shares = stats.l("share"),
                    commentType = 12,
                    commentOid = id,
                    referer = "https://www.bilibili.com/read/cv$id",
                )
            }
            if (attempt == 0) delay(300)
        }
        return null
    }

    private fun dynamicFrom(o: JsonObject): DynamicEntry? {
        val modules = o.o("modules") ?: return null
        val author = modules.o("module_author")
        val dynamic = modules.o("module_dynamic")
        val major = dynamic.o("major")
        val type = o.s("type")
        val id = o.s("id_str")
        val text = dynamic.s("desc").ifBlank { dynamic.o("desc").s("text") }
            .ifBlank { major.o("opus").o("summary").s("text") }
        val images = ArrayList<String>()
        var picW = 0
        var picH = 0
        val pics = major.o("opus").a("pics")
        if (pics != null) {
            for (p in pics) {
                val pic = p as? JsonObject ?: continue
                if (images.isEmpty()) {
                    picW = pic.l("width").toInt()
                    picH = pic.l("height").toInt()
                }
                images.add(img(pic.s("url").ifBlank { pic.s("src") }))
            }
        }
        val drawItems = major.o("draw").a("items")
        if (drawItems != null) {
            for (p in drawItems) {
                val pic = p as? JsonObject ?: continue
                if (images.isEmpty()) {
                    picW = pic.l("width").toInt()
                    picH = pic.l("height").toInt()
                }
                images.add(img(pic.s("src")))
            }
        }
        var video: VideoItem? = null
        val archive = major.o("archive")
        if (archive != null) {
            val stat = archive.o("stat")
            val dim = archive.o("dimension")
            val dimW = dim?.l("width") ?: 0L
            val dimH = dim?.l("height") ?: 0L
            // 个别稿件节点只给 jump_url 不给 bvid：从链接里把 BV 号抠出来，不然卡片点进去是空页
            var bvid = archive.s("bvid")
            if (bvid.isBlank()) {
                bvid = Regex("BV[0-9A-Za-z]{10}").find(archive.s("jump_url"))?.value.orEmpty()
            }
            video = VideoItem(
                aid = archive.l("aid"),
                bvid = bvid,
                title = archive.s("title"),
                cover = img(archive.s("cover")),
                // 以前这里没带 UP 的 mid：动态混进推荐流后，这些"已关注 UP 的视频"
                // 在竖屏页会显示成未关注、不显示粉丝数、左滑也打不开 UP 面板
                upMid = author.l("mid"),
                upName = author.s("name"),
                upFace = img(author.s("face")),
                views = stat.l("play"),
                danmaku = stat.l("danmaku"),
                durationSec = parseDuration(archive.s("duration_text")),
                // 动态里的竖屏视频也标出来，点进动态卡片直接进竖屏播放
                portrait = dimH > dimW && dimW > 0L,
            )
        }
        var forwardAuthor = ""
        var forwardText = ""
        var forwardImages: List<String> = emptyList()
        var forwardVideo: VideoItem? = null
        var forwardId = ""
        var forwardType = ""
        var forwardArticleId = 0L
        var forwardTitle = ""
        var forwardUrl = ""
        var forwardBv = ""
        // jump_url 经常是 bilibili://article/53758638?jump_opus=1 这种唤醒 App 的 deeplink，
        // 直接丢给 WebView 会 ERR_UNKNOWN_URL_SCHEME。这里统一还原成官方 https 落地页。
        fun httpOf(jump: String, fallback: String): String {
            val j = jump.trim()
            if (j.startsWith("http://") || j.startsWith("https://")) return j
            if (j.startsWith("bilibili://", ignoreCase = true)) {
                val path = j.substring("bilibili://".length).substringBefore('?').trim('/')
                val parts = path.split('/')
                if (parts.size >= 2) {
                    val sid = parts[1].trim()
                    when (parts[0].lowercase()) {
                        "article", "read" ->
                            if (sid.all { it.isDigit() }) return "https://www.bilibili.com/read/cv$sid"
                        "opus" ->
                            if (sid.isNotBlank()) return "https://www.bilibili.com/opus/$sid"
                        "video", "bv" ->
                            if (sid.startsWith("BV", ignoreCase = true)) return "https://www.bilibili.com/video/$sid"
                    }
                }
            }
            return fallback
        }
        val orig = o.o("orig")
        var forwardAuthorFace = ""
        var forwardAuthorMid = 0L
        if (orig != null) {
            val om = orig.o("modules")
            val oa = om.o("module_author")
            val od = om.o("module_dynamic")
            val omajor = od.o("major")
            forwardId = orig.s("id_str")
            forwardType = orig.s("type")
            forwardAuthor = oa.s("name")
            forwardAuthorFace = oa.s("face")
            forwardAuthorMid = oa.l("mid")
            // 原动态自己的 BV/专栏号：转发卡上那张视频/专栏必须点得进去
            od.o("desc").a("rich_text_nodes")?.forEach { n ->
                val node = n as? JsonObject ?: return@forEach
                val bv = Regex("BV[0-9A-Za-z]{10}").find(node.s("jump_url"))?.value
                if (bv != null && forwardBv.isBlank()) forwardBv = bv
            }
            omajor.o("opus").s("jump_url").let {
                val bv = Regex("BV[0-9A-Za-z]{10}").find(it)?.value
                if (bv != null && forwardBv.isBlank()) forwardBv = bv
            }
            if (forwardArticleId == 0L) forwardArticleId = omajor.o("article").l("id")
            // 图文型转发没有 article 节点，但 basic 里带着评论挂载点：
            // comment_type=12 时 comment_id_str 就是专栏号（官方就是用这个跳 read/cv 的完整正文）
            if (forwardArticleId == 0L) {
                val basic = orig.o("basic")
                val cType = basic.l("comment_type")
                if (cType == 12L || cType == 17L) {
                    val cId = basic.s("comment_id_str").toLongOrNull() ?: 0L
                    if (cType == 12L) forwardArticleId = cId
                }
            }
            forwardTitle = omajor.o("article").s("title")
                .ifBlank { omajor.o("opus").o("summary").s("title") }
            forwardText = od.s("desc")
                .ifBlank { od.o("desc").s("text") }
                .ifBlank { omajor.o("opus").o("summary").s("text") }
            // 转发的原动态也要把图和视频拿出来，否则只剩「分享视频」四个字
            val opics = ArrayList<String>()
            omajor.o("opus").a("pics")?.forEach { p ->
                val pic = p as? JsonObject ?: return@forEach
                opics.add(img(pic.s("url").ifBlank { pic.s("src") }))
            }
            omajor.o("draw").a("items")?.forEach { p ->
                val pic = p as? JsonObject ?: return@forEach
                opics.add(img(pic.s("src")))
            }
            forwardImages = opics
            omajor.o("archive")?.let { archive ->
                val stat = archive.o("stat")
                val dim = archive.o("dimension")
                val dimW = dim?.l("width") ?: 0L
                val dimH = dim?.l("height") ?: 0L
                var bvid = archive.s("bvid")
                if (bvid.isBlank()) {
                    bvid = Regex("BV[0-9A-Za-z]{10}").find(archive.s("jump_url"))?.value.orEmpty()
                }
                if (bvid.isNotBlank()) {
                    forwardVideo = VideoItem(
                        aid = archive.l("aid"),
                        bvid = bvid,
                        title = archive.s("title"),
                        cover = img(archive.s("cover")),
                        upMid = oa.l("mid"),
                        upName = oa.s("name"),
                        upFace = img(oa.s("face")),
                        views = stat.l("play"),
                        danmaku = stat.l("danmaku"),
                        durationSec = parseDuration(archive.s("duration_text")),
                        portrait = dimH > dimW && dimW > 0L,
                    )
                }
            }
            if (forwardBv.isBlank()) forwardBv = forwardVideo?.bvid.orEmpty()
            // 转发的原动态是专栏/图文时要能点进原文：
            // 老专栏走 read/cv；新版「图文」没有 article 节点，只有 opus.jump_url（opus/<id>）
            forwardUrl = when {
                forwardArticleId > 0L -> "https://www.bilibili.com/read/cv$forwardArticleId"
                forwardType == "DYNAMIC_TYPE_ARTICLE" || forwardType == "DYNAMIC_TYPE_WORD" ->
                    httpOf(
                        omajor.o("opus").s("jump_url"),
                        if (forwardId.isNotBlank() && forwardId.all { it.isDigit() }) {
                            "https://www.bilibili.com/opus/$forwardId"
                        } else "",
                    )
                else -> ""
            }
        }
        // 专栏/图文：major.article 里有 cvid、标题和封面，点开走 read/cv
        val art = major.o("article")
        var articleId = if (art != null) art.l("id") else 0L
        var articleTitle = if (art != null) art.s("title") else ""
        var articleDesc = if (art != null) art.s("desc") else ""
        val articleCovers = ArrayList<String>()
        art?.a("covers")?.forEach { c ->
            val u = (c as? kotlinx.serialization.json.JsonPrimitive)?.content
            if (!u.isNullOrBlank()) articleCovers.add(img(u))
        }
        // 新版「图文」没有 article，只有 opus：标题在 opus.summary.title
        // 这类动态的 type 有时是 WORD/DRAW，光看动态 type 会漏，得连 major.type 一起看
        val majorType = major.s("type")
        val opusLike = type == "DYNAMIC_TYPE_ARTICLE" ||
            majorType == "MAJOR_TYPE_ARTICLE" || majorType == "MAJOR_TYPE_OPUS"
        if (articleId == 0L && opusLike) {
            val opus = major.o("opus")
            if (opus != null) {
                articleTitle = articleTitle.ifBlank { opus.o("summary").s("title") }
                articleDesc = articleDesc.ifBlank { opus.o("summary").s("text") }
                if (articleCovers.isEmpty()) images.take(1).forEach { articleCovers.add(it) }
            }
        }
        // 文章卡真正点开的地址：专栏 read/cv，图文 opus（官方就是这两种落地页）
        var articleUrl = if (articleId > 0L) "https://www.bilibili.com/read/cv$articleId" else ""
        // 自己发的图文也靠 basic.comment_type=12 拿到专栏号，才能读到完整正文和阅读数
        if (articleId == 0L) {
            val basic = o.o("basic")
            if (basic.l("comment_type") == 12L) {
                val cId = basic.s("comment_id_str").toLongOrNull() ?: 0L
                if (cId > 0L) {
                    articleId = cId
                    articleUrl = "https://www.bilibili.com/read/cv$cId"
                }
            }
        }
        if (articleUrl.isBlank() && articleId == 0L && opusLike) {
            articleUrl = httpOf(
                major.o("opus").s("jump_url"),
                if (id.all { it.isDigit() }) "https://www.bilibili.com/opus/$id" else "",
            )
        }
        val rich = ArrayList<RichNode>()
        var nodes = dynamic.o("desc").a("rich_text_nodes")
        if (nodes == null || nodes.size == 0) {
            nodes = major.o("opus").o("summary").a("rich_text_nodes")
        }
        if (nodes != null) {
            for (n in nodes) {
                val node = n as? JsonObject ?: continue
                val piece = node.s("text").ifBlank { node.s("orig_text") }
                if (piece.isBlank()) continue
                // 表情节点：icon_url 是「[腾讯招聘_惊呆]」这类自定义表情的图，正文要画图不是画方括号
                val emojiRaw = node.o("emoji").s("icon_url")
                val emojiUrl = when {
                    emojiRaw.startsWith("//") -> "https:$emojiRaw"
                    emojiRaw.startsWith("http") -> emojiRaw
                    else -> ""
                }
                rich.add(RichNode(piece, node.s("type"), node.s("jump_url"), emojiUrl))
            }
        }
        // 直播动态：major.live_rcmd.content 是一段 JSON 字符串，里面才有 room_id / 封面 / 人气
        var liveRoom = 0L
        var liveTitle = ""
        var liveCover = ""
        var liveOnline = 0L
        var liveOn = false
        val liveRaw = major.o("live_rcmd")?.s("content").orEmpty()
        if (liveRaw.isNotBlank()) {
            val info = runCatching {
                kotlinx.serialization.json.Json.parseToJsonElement(liveRaw).o("live_play_info")
            }.getOrNull()
            if (info != null) {
                liveRoom = info.l("room_id")
                liveTitle = info.s("title")
                liveCover = img(info.s("cover"))
                liveOnline = info.l("online")
                liveOn = info.l("live_status") == 1L
            }
        }
        val statObj = modules.o("module_stat")
        val basic = o.o("basic") ?: o.o("modules")?.o("module_basic")
        var cType = basic?.i("comment_type") ?: 0
        var cOid = basic?.s("comment_id_str").orEmpty()
            .ifBlank { basic?.s("rid_str").orEmpty() }
        // basic 偶尔整个缺失：图文动态的评论挂在 opus 上，从跳转链接里把 opus_id 抠出来当挂载点，
        // 有它就不用再去打详情接口（详情接口要 wbi 签名，一抖就空）
        if (cType <= 0 || cOid.isBlank()) {
            val jump = major.o("opus").s("jump_url")
            val opusId = Regex("""opus/(\d+)""").find(jump)?.groupValues?.get(1).orEmpty()
            if (opusId.isNotBlank()) {
                cType = 11
                cOid = opusId
            }
        }
        return DynamicEntry(
            id = id,
            commentType = cType,
            commentOid = cOid,
            type = type,
            authorName = author.s("name"),
            authorFace = img(author.s("face")),
            authorMid = author.l("mid"),
            liked = statObj.o("like").b("status"),
            time = author.l("pub_ts"),
            text = text,
            richText = rich,
            images = images,
            imageW = picW,
            imageH = picH,
            video = video,
            forwardAuthor = forwardAuthor,
            forwardAuthorFace = forwardAuthorFace,
            forwardAuthorMid = forwardAuthorMid,
            forwardText = forwardText,
            forwardImages = forwardImages,
            forwardVideo = forwardVideo,
            forwardId = forwardId,
            forwardType = forwardType,
            forwardArticleId = forwardArticleId,
            forwardTitle = forwardTitle,
            forwardUrl = forwardUrl,
            forwardBv = forwardBv,
            likes = statObj.o("like").l("count"),
            comments = statObj.o("comment").l("count"),
            liveRoomId = liveRoom,
            liveTitle = liveTitle,
            liveCover = liveCover,
            liveOnline = liveOnline,
            liveOn = liveOn,
            articleId = articleId,
            articleTitle = articleTitle,
            articleCovers = articleCovers,
            articleDesc = articleDesc,
            articleUrl = articleUrl,
        )
    }

    /* ---------------- 搜索 ---------------- */

    private fun enc(value: String): String = java.net.URLEncoder.encode(value, "UTF-8")

    /** 搜索页的一次查询结果：视频 + UP 主 + 失败原因（为空表示正常）。 */
    data class SearchResult(
        val videos: List<VideoItem> = emptyList(),
        val users: List<SearchUser> = emptyList(),
        val error: String = "",
        /** 服务端给的总页数，0 表示没拿到（老接口/风控）。用来判断是不是真的到底了 */
        val pages: Int = 0,
    )

    private fun cleanTitle(raw: String): String =
        raw.replace(Regex("<[^>]+>"), "").replace("&quot;", "\"").replace("&amp;", "&").trim()

    /**
     * 调 wbi 版搜索接口；失败时退回旧版接口。
     * 注意 Referer 里的关键词必须 URL 编码，否则 OkHttp 会因非 ASCII 头直接抛异常。
     */
    private suspend fun searchType(
        keyword: String,
        type: String,
        page: Int,
        order: String = "totalrank",
        duration: Int = 0,
    ): JsonElement? {
        val referer = "https://search.bilibili.com/all?keyword=" + enc(keyword)
        val params = LinkedHashMap<String, String>()
        params["search_type"] = type
        params["keyword"] = keyword
        params["page"] = page.toString()
        params["page_size"] = "20"
        // 官方搜索的排序 / 时长筛选；不传就是综合排序、全部时长
        if (order.isNotBlank()) params["order"] = order
        if (duration > 0) params["duration"] = duration.toString()
        val query = Wbi.sign(params)
        val wbi = Net.json("https://api.bilibili.com/x/web-interface/wbi/search/type?$query", referer)
        if (wbi != null && wbi.l("code") == 0L) return wbi
        val legacy = "https://api.bilibili.com/x/web-interface/search/type?search_type=$type" +
            "&keyword=${enc(keyword)}&page=$page&page_size=20" +
            (if (order.isNotBlank()) "&order=$order" else "") +
            (if (duration > 0) "&duration=$duration" else "")
        return Net.json(legacy, referer)
    }

    suspend fun searchVideos(keyword: String, page: Int = 1): List<VideoItem> =
        search(keyword, page).videos

    suspend fun search(
        keyword: String,
        page: Int = 1,
        order: String = "totalrank",
        duration: Int = 0,
    ): SearchResult {
        val result = searchRaw(keyword, page, order, duration)
        return result.copy(videos = BlockRules.filter(result.videos))
    }

    private suspend fun searchRaw(
        keyword: String,
        page: Int,
        order: String,
        duration: Int,
    ): SearchResult {
        if (keyword.isBlank()) return SearchResult()
        val referer = "https://search.bilibili.com/all?keyword=" + enc(keyword)
        var root = searchType(keyword, "video", page, order, duration)
        if (root == null) return SearchResult(error = "网络不可用")
        if (root.l("code") != 0L) {
            // 风控时退回不带签名的最简请求
            root = Net.json(
                "https://api.bilibili.com/x/web-interface/search/type?search_type=video" +
                    "&keyword=${enc(keyword)}&page=$page",
                referer,
            )
            if (root == null || root.l("code") != 0L) {
                val code = root?.l("code") ?: -1L
                val message = root?.s("message").orEmpty()
                return SearchResult(error = "接口返回 $code $message".trim())
            }
        }

        val items = ArrayList<VideoItem>()
        root.o("data").a("result")?.forEach { element ->
            val item = element as? JsonObject ?: return@forEach
            val type = item.s("type")
            if (type.isNotBlank() && type != "video") return@forEach
            val bvid = item.s("bvid")
            if (bvid.isBlank()) return@forEach
            items.add(
                VideoItem(
                    aid = item.l("aid"),
                    bvid = bvid,
                    title = cleanTitle(item.s("title")),
                    cover = img(item.s("pic")),
                    upMid = item.l("mid"),
                    upName = item.s("author"),
                    upFace = "",
                    views = item.l("play"),
                    danmaku = item.l("video_review"),
                    durationSec = parseDuration(item.s("duration")),
                    pubDate = item.l("pubdate").takeIf { it > 0 } ?: item.l("senddate"),
                )
            )
        }

        val users = ArrayList<SearchUser>()
        val userRoot = searchType(keyword, "bili_user", page)
        userRoot?.o("data")?.a("result")?.forEach { element ->
            val item = element as? JsonObject ?: return@forEach
            val mid = item.l("mid")
            if (mid <= 0L) return@forEach
            users.add(
                SearchUser(
                    mid = mid,
                    name = item.s("uname"),
                    face = img(item.s("upic")),
                    fans = item.l("fans"),
                    videos = item.l("videos"),
                    sign = cleanTitle(item.s("usign")),
                )
            )
        }
        // 用服务端给的总页数判断「到底」，别再拿「这页不满 20 条」猜：
        // 有些关键词首页只回几条，按条数猜会直接以为搜完了，后面几十页全拿不到
        val data = root.o("data")
        var pages = data.i("numPages")
        if (pages <= 0) pages = data.i("pages")
        return SearchResult(videos = items, users = users, pages = pages)
    }

    /**
     * UP 主的投稿：走 App 空间归档接口（匿名可用、分页稳定、支持排序），
     * 拿不到时退回空间 wbi 接口，再退回按昵称搜索。
     * order：pubdate 最新发布 / click 最多播放。
     */
    suspend fun userVideos(
        mid: Long,
        name: String,
        page: Int = 1,
        order: String = "pubdate",
    ): List<VideoItem> {
        if (mid <= 0L) {
            if (name.isBlank()) return emptyList()
            return runCatching { searchVideos(name, page) }.getOrDefault(emptyList())
        }
        // 第 1 路：网页老接口。不带 wbi、不带设备指纹，风控最弱，真机上最稳
        val legacy = runCatching {
            kotlinx.coroutines.withTimeoutOrNull(8000L) { spaceVideosLegacy(mid, page, order, name) }
        }.getOrNull().orEmpty()
        if (legacy.isNotEmpty()) return legacy
        // 第 2 路：App 空间归档（只发最小参数集，带全设备指纹会被它判成非法客户端）
        val app = runCatching {
            kotlinx.coroutines.withTimeoutOrNull(8000L) { appSpaceVideos(mid, page, order, name) }
        }.getOrNull().orEmpty()
        if (app.isNotEmpty()) return app
        // 第 3 路：网页 wbi 签名接口
        val web = runCatching {
            kotlinx.coroutines.withTimeoutOrNull(8000L) { spaceVideosWeb(mid, page, order, name) }
        }.getOrNull().orEmpty()
        if (web.isNotEmpty()) return web
        // 第 4 路：按 UP 昵称搜视频再按 UP 名过滤。宁可排序粗糙，也不能让空间一片空白
        if (name.isNotBlank()) {
            val byName = runCatching {
                kotlinx.coroutines.withTimeoutOrNull(8000L) { searchVideos(name, page) }
            }.getOrNull().orEmpty()
            val filtered = byName.filter { it.upMid == mid || it.upName == name }
            if (filtered.isNotEmpty()) {
                DebugLog.api("空间", "按昵称兜底 ${filtered.size} 条", 0, 0L)
                return filtered
            }
        }
        return emptyList()
    }

    /** App 空间归档接口，拆出来好加超时与重试。 */
    private suspend fun appSpaceVideos(
        mid: Long,
        page: Int,
        order: String,
        name: String,
    ): List<VideoItem> {
        repeat(2) { attempt ->
            val query = AppApi.query(
                mapOf(
                    "vmid" to mid.toString(),
                    "pn" to page.toString(),
                    "ps" to "20",
                    "order" to order,
                ),
                device = false,
            )
            val url = "https://app.bilibili.com/x/v2/space/archive?$query"
            val referer = "https://space.bilibili.com/$mid"
            // 带 Cookie 与服务端 appkey 签名对不上时会被判未授权，匿名再打一次
            var root = Net.json(url, referer)
            if (root == null || root.o("data").a("item") == null) {
                root = Net.json(url, referer, withCookie = false)
            }
            val array = root?.o("data")?.a("item") ?: return@repeat
            val out = ArrayList<VideoItem>(array.size)
            array.forEach { element ->
                val item = element as? JsonObject ?: return@forEach
                val bvid = item.s("bvid")
                if (bvid.isBlank()) return@forEach
                // 合集/折叠（is_fold）的投稿照样算投稿，不跳过
                out.add(
                    VideoItem(
                        aid = item.l("param").takeIf { it > 0 } ?: item.l("aid"),
                        bvid = bvid,
                        title = cleanTitle(item.s("title")),
                        cover = img(item.s("cover")),
                        upMid = mid,
                        upName = item.s("author").ifBlank { name },
                        views = item.l("play"),
                        danmaku = item.l("danmaku"),
                        durationSec = item.l("duration").toInt(),
                        pubDate = item.l("ctime"),
                        followed = FollowStore.isFollowing(mid),
                    )
                )
            }
            if (out.isNotEmpty() || array.isEmpty()) return out
            kotlinx.coroutines.delay(300L + attempt * 400L)
        }
        return emptyList()
    }

    /** "12:34" / "1:02:03" -> 秒 */
    private fun lengthSec(text: String): Int {
        if (text.isBlank()) return 0
        var total = 0
        for (part in text.split(":")) {
            val n = part.trim().toIntOrNull() ?: return 0
            total = total * 60 + n
        }
        return total
    }

    /** 网页空间老接口：无签名无指纹，真机上最不容易被风控的一道。 */
    private suspend fun spaceVideosLegacy(
        mid: Long,
        page: Int,
        order: String,
        name: String,
    ): List<VideoItem> {
        val url = "https://api.bilibili.com/x/space/arc/search?mid=$mid&pn=$page&ps=20&order=$order&jsonp=jsonp"
        val referer = "https://space.bilibili.com/$mid"
        // 先带登录 Cookie（正常情况）；被 -352/-799/-412 拦了就匿名再来一次。
        // 这个接口对「带 Cookie 但签名对不上」的请求特别敏感，匿名反而通
        var root = runCatching { Net.json(url, referer) }.getOrNull()
        if (root == null || root.l("code") != 0L) {
            val code = root?.l("code") ?: -1L
            DebugLog.api("空间", "老接口 code=$code，改匿名重试", 0, 0L)
            root = runCatching { Net.json(url, referer, withCookie = false) }.getOrNull()
        }
        if (root == null || root.l("code") != 0L) {
            DebugLog.api("空间", "老接口匿名也失败 code=${root?.l("code") ?: -1L}", 0, 0L)
            return emptyList()
        }
        val vlist = root.o("data").o("list").a("vlist") ?: return emptyList()
        val out = ArrayList<VideoItem>(vlist.size)
        vlist.forEach { element ->
            val o = element as? JsonObject ?: return@forEach
            val bvid = o.s("bvid")
            if (bvid.isBlank()) return@forEach
            out.add(
                VideoItem(
                    aid = o.l("aid"),
                    bvid = bvid,
                    title = cleanTitle(o.s("title")),
                    cover = img(o.s("pic")),
                    upMid = mid,
                    upName = o.s("author").ifBlank { name },
                    views = o.l("play"),
                    danmaku = o.l("video_review"),
                    durationSec = lengthSec(o.s("length")),
                    pubDate = o.l("created"),
                    followed = FollowStore.isFollowing(mid),
                )
            )
        }
        if (out.isNotEmpty()) DebugLog.api("空间", "老接口 ${out.size} 条", 0, 0L)
        return out
    }

    /** 网页空间投稿：wbi 签名接口为主，老的 arc/search 兜底。 */
    private suspend fun spaceVideosWeb(
        mid: Long,
        page: Int,
        order: String,
        name: String,
    ): List<VideoItem> {
        val referer = "https://space.bilibili.com/$mid"
        val urls = ArrayList<String>(2)
        runCatching {
            urls.add(
                "https://api.bilibili.com/x/space/wbi/arc/search?" + Wbi.sign(
                    mapOf(
                        "mid" to mid.toString(),
                        "pn" to page.toString(),
                        "ps" to "20",
                        "order" to order,
                        "platform" to "web",
                        "web_location" to "1550101",
                    )
                )
            )
        }
        urls.add(
            "https://api.bilibili.com/x/space/arc/search?mid=$mid&pn=$page&ps=20&order=$order&jsonp=jsonp"
        )
        for (url in urls) {
            val root = runCatching { Net.json(url, referer) }.getOrNull() ?: continue
            val vlist = root.o("data").o("list").a("vlist") ?: continue
            if (vlist.isEmpty()) continue
            val out = ArrayList<VideoItem>(vlist.size)
            vlist.forEach { element ->
                val o = element as? JsonObject ?: return@forEach
                val bvid = o.s("bvid")
                if (bvid.isBlank()) return@forEach
                out.add(
                    VideoItem(
                        aid = o.l("aid"),
                        bvid = bvid,
                        title = cleanTitle(o.s("title")),
                        cover = img(o.s("pic")),
                        upMid = mid,
                        upName = o.s("author").ifBlank { name },
                        views = o.l("play"),
                        danmaku = o.l("video_review"),
                        durationSec = lengthSec(o.s("length")),
                        pubDate = o.l("created"),
                        followed = FollowStore.isFollowing(mid),
                    )
                )
            }
            if (out.isNotEmpty()) {
                com.lihuan.bili.data.DebugLog.api("空间", "web 兜底 ${out.size} 条", 0, 0L)
                return out
            }
        }
        return emptyList()
    }

    /** 在该 UP 主投稿里按关键词搜视频（web 空间 arc/search，带 wbi 签名）。 */
    suspend fun userVideosSearch(
        mid: Long,
        name: String,
        keyword: String,
        page: Int = 1,
    ): List<VideoItem> {
        if (mid <= 0L || keyword.isBlank()) return emptyList()
        val params = mapOf(
            "mid" to mid.toString(),
            "pn" to page.toString(),
            "ps" to "20",
            "keyword" to keyword,
            "order" to "pubdate",
        )
        val signed = Wbi.sign(params)
        val root = Net.json(
            "https://api.bilibili.com/x/space/wbi/arc/search?$signed",
            "https://space.bilibili.com/$mid/video",
        )
        if (root == null || root.l("code") != 0L) return emptyList()
        val list = root.o("data").o("list").a("vlist")
        if (list != null) {
            val mapped = mapVideos(list)
            if (mapped.isNotEmpty() || page == 1) return mapped
        }
        return emptyList()
    }

    suspend fun hotSearch(limit: Int = 20): List<Pair<String, Long>> {
        val root = Net.json(
            "https://api.bilibili.com/x/web-interface/search/square?limit=$limit",
            ttlMs = 10 * 60_000L,
        )
        val list = root.o("data").o("trending").a("list") ?: return emptyList()
        val out = ArrayList<Pair<String, Long>>()
        for (element in list) {
            val item = element as? JsonObject ?: continue
            val keyword = item.s("keyword").ifBlank { item.s("show_name") }
            if (keyword.isBlank()) continue
            out.add(keyword to item.l("heat_score"))
        }
        return out
    }

    /** 搜索联想词，边打字边给建议。 */
    suspend fun searchSuggest(term: String): List<String> {
        if (term.isBlank()) return emptyList()
        val key = java.net.URLEncoder.encode(term, "UTF-8")
        val root = Net.json(
            "https://s.search.bilibili.com/main/suggest?term=$key&main_ver=v1&highlight=",
            "https://search.bilibili.com/",
        )
        val tags = root.o("result").a("tag") ?: return emptyList()
        val out = ArrayList<String>(tags.size)
        for (element in tags) {
            val item = element as? JsonObject ?: continue
            val word = item.s("value").ifBlank { item.s("term") }
            if (word.isNotBlank() && word != term) out.add(word)
        }
        return out.take(10)
    }

    /* ---------------- 账号 ---------------- */

    suspend fun nav(): UserInfo? {
        val root = Net.json("https://api.bilibili.com/x/web-interface/nav", REFERER)
        val data = root.o("data") ?: return null
        if (!data.b("isLogin")) return null
        // 大会员：nav 的 vip.status（1=月度 2=年度）大于 0 才算；没有这个字段的老账号看 vipStatus
        Session.vip = (data.o("vip")?.i("status") ?: data.i("vipStatus")) > 0
        val mid = data.l("mid")
        val stat = Net.json("https://api.bilibili.com/x/relation/stat?vmid=$mid", REFERER).o("data")
        // nav 的 money 字段可能是小数或缺失，另外用 myinfo 的 coins 兜底，避免硬币显示成 0
        val moneyFromNav = data.s("money").toDoubleOrNull() ?: 0.0
        val myinfo = Net.json(
            "https://api.bilibili.com/x/space/myinfo?mid=$mid",
            "https://space.bilibili.com/$mid",
        ).o("data")
        val coinsFromMy = myinfo?.s("coins")?.toDoubleOrNull()
            ?: myinfo?.s("money")?.toDoubleOrNull()
            ?: 0.0
        return UserInfo(
            mid = mid,
            name = data.s("uname"),
            face = img(data.s("face")),
            following = stat.l("following"),
            follower = stat.l("follower"),
            level = data.o("level_info").i("current_level"),
            coins = (if (coinsFromMy > 0) coinsFromMy else moneyFromNav).toLong(),
        )
    }

    /* ---------------- 关注关系 ---------------- */

    /** attribute：0 未关注 / 2 已关注 / 6 互相关注 / 128 已拉黑。 */
    suspend fun relationArticles(mids: List<Long>): Map<Long, Int> {
        if (mids.isEmpty() || !Session.isLogin) return emptyMap()
        val ids = mids.distinct().take(50).joinToString(",")
        val root = Net.json("https://api.bilibili.com/x/relation/relations?fids=$ids", REFERER)
        val array = root.a("data") ?: return emptyMap()
        val out = HashMap<Long, Int>()
        for (element in array) {
            val obj = element as? JsonObject ?: continue
            val mid = obj.l("mid")
            if (mid > 0L) out[mid] = obj.i("attribute")
        }
        return out
    }

    /**
     * 服务端权威的关注状态：true 已关注（含互关），false 未关注，null 表示查询失败/未登录
     * （拿不到时 UI 不能乱改，否则会把"已关注"误显示成"关注"）。
     */
    suspend fun followingOf(mid: Long): Boolean? {
        if (!Session.isLogin || mid <= 0L) return null
        val referer = "https://space.bilibili.com/$mid"
        repeat(2) {
            val root = Net.json("https://api.bilibili.com/x/relation?fid=$mid&jsonp=jsonp", referer)
            if (root != null && root.l("code") == 0L) {
                val attribute = root.o("data").i("attribute")
                return attribute == 2 || attribute == 6
            }
            kotlinx.coroutines.delay(300L)
        }
        return null
    }

    /**
     * 关注 / 取关。返回接口 code（0 表示成功，其它值直接告诉用户，方便一眼看出是风控还是登录态）。
     * 表单和 referer 各家客户端写法不一，这里按网页端 → 空间页 → query 带 csrf 三种依次试。
     */
    suspend fun setFollow(mid: Long, follow: Boolean, bvid: String = ""): Long {
        if (!Session.isLogin) return -101L
        if (mid <= 0L) return -400L
        val csrf = Session.csrf
        if (csrf.isBlank()) return -111L
        val act = if (follow) "1" else "2"
        val url = "https://api.bilibili.com/x/relation/modify"
        val base = mapOf("fid" to mid.toString(), "act" to act, "re_src" to "14", "csrf" to csrf)
        // Referer 和 Origin 必须是同一个站点：网页端从视频页/空间页发请求时两者一致，
        // 只换 Referer 不改 Origin 会被当成跨站写操作直接拒掉
        val www = "https://www.bilibili.com"
        val space = "https://space.bilibili.com"
        val videoRef = if (bvid.isBlank()) "$www/" else "$www/video/$bvid"
        val variants = listOf(
            Triple(videoRef, www, base),
            Triple("$space/$mid", space, base + mapOf("spmid" to "333.1387")),
            Triple(videoRef, www, base),
            Triple("$space/$mid", space, base + mapOf("from_spmid" to "main.my-main.0.0")),
        )
        var last = -1L
        for ((referer, origin, form) in variants) {
            val root = Net.post(url, form, referer, origin)
            val code = root.l("code")
            if (root != null && code == 0L) return 0L
            if (root == null) continue
            last = code
            // 账号状态类错误（未登录 / csrf 失效 / 风控）换写法也没用，直接回给 UI
            if (code == -101L || code == -111L) return code
        }
        // 最后再把 csrf 挪到 query 上试一次（老版网页接口的兼容写法）
        val root = Net.post("$url?csrf=$csrf", base, videoRef, www)
        if (root != null && root.l("code") == 0L) return 0L
        if (root != null) last = root.l("code")
        return last
    }

    /* ---------------- 稍后再看 ---------------- */

    /** 动态点赞 / 取消点赞：up=1 点赞，up=2 取消。 */
    suspend fun likeDynamic(dynamicId: String, like: Boolean): Boolean =
        likeDynamicEx(dynamicId, like).first

    /**
     * ★ 25.31：动态点赞的「如实版」—— 把服务器返回的 code/message 一起带出来。
     *
     * 之前只回 Boolean，失败时界面上既没红心也没提示，用户看到的是「点了像没点，
     * 刷新一下还是没赞」，分不清是本地没画还是根本没发出去。现在：
     * ① 先按网页端现在这套（body 里带 csrf）发；
     * ② 不是 0 就再按老的兼容写法（csrf 挂 query）发一次；
     * ③ 两次都不行就把 code + message 原样交回去，界面直接说清楚。
     */
    suspend fun likeDynamicEx(dynamicId: String, like: Boolean): Pair<Boolean, String> {
        if (!Session.isLogin) return false to "未登录"
        val csrf = Session.csrf
        if (dynamicId.isBlank() || csrf.isBlank()) return false to "动态 id 或 csrf 缺失"
        val up = if (like) "1" else "2"
        // ★ 25.35：官方文档（bilibili-API-collect「点赞动态」）写得很清楚：
        //   POST https://api.bilibili.com/x/dynamic/feed/dyn/thumb?csrf=xxx
        //   正文是 application/json：{"dyn_id_str":"<动态id>","up":1}
        //   up: 0 切换 / 1 点赞 / 2 取消
        // 25.34 我们用的是**表单**加 type 参数，所以那条接口永远回 4100001 参数错误；
        // 而 vc 那条老接口虽然回 code=0，实际并不改状态（用户刷新后计数没变）。
        // 现在按文档走 JSON 体，vc 那条留作兜底。
        var code = -1L
        var msg = ""
        run {
            val url = "https://api.bilibili.com/x/dynamic/feed/dyn/thumb?csrf=$csrf"
            val body = "{\"dyn_id_str\":\"$dynamicId\",\"up\":$up}"
            val root = Net.postJson(url, body, "https://t.bilibili.com/", "https://t.bilibili.com")
            code = root?.l("code") ?: -1L
            msg = root?.s("message").orEmpty()
            DebugLog.log("BILI", "动态赞#1(x/dyn/thumb json) up=$up code=$code $msg 回包=${root?.toString()?.take(160).orEmpty()}")
        }
        if (code != 0L) {
            val root = Net.post(
                "https://api.vc.bilibili.com/dynamic_like/v1/dynamic_like/thumb",
                mapOf("dynamic_id" to dynamicId, "up" to up, "csrf" to csrf),
                "https://t.bilibili.com/",
                "https://t.bilibili.com",
            )
            code = root?.l("code") ?: -1L
            msg = root?.s("message").orEmpty()
            DebugLog.log("BILI", "动态赞#2(vc/thumb form) code=$code $msg 回包=${root?.toString()?.take(160).orEmpty()}")
        }
        if (code == 0L) {
            // 动态列表是内存 + OkHttp 磁盘两层缓存，只清内存的话「刷新一下赞又没了」还会复现
            Net.dropDisk()
            return true to ""
        }
        return false to (if (msg.isBlank()) "code=$code" else "$msg（$code）")
    }

    /** 转发一条动态（type=1）：成功之后自己主页动态里就能看到这条转发。 */
    suspend fun repostDynamic(dynamicId: String, content: String): Pair<Boolean, String> {
        if (!Session.isLogin) return false to "请先登录"
        val csrf = Session.csrf
        if (dynamicId.isBlank() || csrf.isBlank()) return false to "动态参数不全"
        val root = Net.post(
            "https://api.vc.bilibili.com/dynamic_svr/v1/dynamic_svr/create",
            mapOf(
                "dynamic_id" to dynamicId,
                "type" to "1",
                "content" to content.trim(),
                "csrf" to csrf,
                "csrf_token" to csrf,
            ),
            "https://t.bilibili.com/",
            "https://t.bilibili.com",
        )
        val code = root.l("code")
        return if (code == 0L) true to "" else false to root.s("message").ifBlank { "转发失败($code)" }
    }

    suspend fun addWatchLater(aid: Long): Boolean {
        if (!Session.isLogin || aid <= 0L) return false
        val root = Net.post(
            "https://api.bilibili.com/x/v2/history/toview/add",
            mapOf("aid" to aid.toString(), "csrf" to Session.csrf),
        )
        return root.l("code") == 0L
    }

    /** UP 主空间动态（wbi 版，未登录也能拉到公开动态）。 */
    suspend fun spaceDynamics(mid: Long, offset: String = ""): Pair<List<DynamicEntry>, String> {
        if (mid <= 0L) return emptyList<DynamicEntry>() to ""
        val query = Wbi.sign(
            mapOf(
                "host_mid" to mid.toString(),
                "offset" to offset,
                "features" to "itemOpusStyle",
                "timezone_offset" to "-480",
                "platform" to "web",
            )
        )
        val root = Net.json(
            "https://api.bilibili.com/x/polymer/web-dynamic/v1/feed/space?$query",
            "https://space.bilibili.com/$mid/dynamic",
        )
        val data = root.o("data") ?: return emptyList<DynamicEntry>() to ""
        val array = data.a("items") ?: return emptyList<DynamicEntry>() to ""
        val out = ArrayList<DynamicEntry>(array.size)
        for (element in array) {
            val obj = element as? JsonObject ?: continue
            dynamicFrom(obj)?.let { out.add(it) }
        }
        return out to data.s("offset")
    }

    suspend fun userStat(mid: Long): Pair<Long, Long> {
        val stat = Net.json("https://api.bilibili.com/x/relation/stat?vmid=$mid", REFERER).o("data")
        return stat.l("follower") to stat.l("following")
    }

    /** 用 card 接口拿头像/昵称/粉丝/签名/投稿数；登录态下还带 following。 */
    suspend fun userCard(mid: Long): UserCardInfo? {
        if (mid <= 0L) return null
        val root = Net.json(
            "https://api.bilibili.com/x/web-interface/card?mid=$mid&photo=true",
            "https://space.bilibili.com/$mid",
            ttlMs = 5 * 60_000L,
        )
        val data = root.o("data") ?: return null
        val card = data.o("card") ?: return null
        val followingRaw = data["following"]
        return UserCardInfo(
            mid = mid,
            name = card.s("name"),
            face = img(card.s("face")),
            fans = card.l("fans"),
            sign = card.s("sign"),
            archives = data.l("archive_count"),
            following = data.b("following"),
            followingKnown = followingRaw != null,
        )
    }

    private val ipLocationCache =
        java.util.Collections.synchronizedMap(HashMap<Long, Pair<String, Long>>())

    /**
     * UP 主当前 IP 属地（空间页那个「IP属地：xx」）。
     * 走 wbi 签名的 space/acc/info，接口把属地放在 ip_location；未登录或被风控时拿不到，返回空串。
     * 结果缓存 30 分钟，空间页来回进出不会反复打接口。
     */
    suspend fun userIpLocation(mid: Long): String {
        if (mid <= 0L) return ""
        ipLocationCache[mid]?.let { (v, at) ->
            if (System.currentTimeMillis() - at < 30 * 60_000L) return v
        }
        var loc = runCatching { accountIpLocation(mid) }.getOrDefault("")
        if (loc.isBlank()) {
            // 空间接口被风控时，退一步用这个 UP 最新一条稿件的发布属地
            val bvid = runCatching { userVideos(mid, "").firstOrNull()?.bvid }.getOrNull().orEmpty()
            if (bvid.isNotBlank()) loc = runCatching { videoPubLocation(bvid) }.getOrDefault("")
        }
        // 空结果不写缓存：登录态刚恢复或接口偶发失败时，下次进来还能重试
        if (loc.isNotBlank()) ipLocationCache[mid] = loc to System.currentTimeMillis()
        return loc
    }

    /** space/acc/info 的 ip_location：登录态下才稳定，被风控就返回空 */
    private suspend fun accountIpLocation(mid: Long): String {
        // 先走不带 wbi 的老接口：它只校验登录态（匿名 -401），不碰 -352 那套风控指纹，
        // 登录之后反而比 wbi 版更容易拿到数据
        val plain = runCatching {
            Net.json(
                "https://api.bilibili.com/x/space/acc/info?mid=$mid&jsonp=jsonp",
                "https://space.bilibili.com/$mid",
                ttlMs = 5 * 60_000L,
            ).o("data")
        }.getOrNull()
        val plainLoc = plain?.s("ip_location").orEmpty().cleanIp()
        if (plainLoc.isNotBlank()) return plainLoc

        // 2024 年起 acc/info 除了 wbi 签名还要这几个播放器指纹参数，缺了会被判 -352
        val params = linkedMapOf(
            "mid" to mid.toString(),
            "dm_img_list" to "[]",
            "dm_img_str" to "V2ViR0wgMS4wIChPcGVuR0wgRVMgMi4wIENocm9taXVtKQ",
            "dm_cover_img_str" to "QU5HTEUgKEludGVsLCBJbnRlbChSKSBVSEQgR3JhcGhpY3MgNjMwICgweDAwMDAzRTlCKSBEaXJlY3QzRDExIHZzXzVfMCBwc181XzApLCBvciBzaW1pbGFy",
            "dm_img_inter" to "{\"ds\":[],\"wh\":[0,0,0],\"of\":[0,0,0]}",
        )
        val signed = runCatching { Wbi.sign(params) }.getOrNull().orEmpty()
        if (signed.isBlank()) return ""
        val data = runCatching {
            Net.json(
                "https://api.bilibili.com/x/space/wbi/acc/info?$signed",
                "https://space.bilibili.com/$mid",
                ttlMs = 5 * 60_000L,
            ).o("data")
        }.getOrNull() ?: return ""
        return data.s("ip_location").ifBlank { data.s("ipLocation") }.cleanIp()
    }

    private fun String.cleanIp(): String = replace("IP属地：", "").replace("IP属地:", "").trim()

    /**
     * 单条视频的发布 IP 属地：x/web-interface/view/detail 的 View.pub_location。
     * 普通 view 接口不带这个字段，detail 接口才有；接口没给（很多稿件就是 null）返回空串。
     */
    suspend fun videoPubLocation(bvid: String): String {
        if (bvid.isBlank()) return ""
        val view = runCatching {
            Net.json(
                "https://api.bilibili.com/x/web-interface/view/detail?bvid=$bvid",
                "https://www.bilibili.com/video/$bvid",
                ttlMs = 5 * 60_000L,
            ).o("data")?.o("View")
        }.getOrNull() ?: return ""
        return view.s("pub_location")
            .replace("IP属地：", "")
            .replace("IP属地:", "")
            .trim()
    }

    suspend fun history(max: Long = 0L, viewAt: Long = 0L): List<VideoItem> {
        if (!Session.isLogin) return emptyList()
        val root = Net.json(
            "https://api.bilibili.com/x/web-interface/history/cursor?ps=30" +
                "&max=$max&view_at=$viewAt&business=",
            REFERER
        )
        val array = root.o("data").a("list") ?: return emptyList()
        val out = ArrayList<VideoItem>(array.size)
        for (element in array) {
            val o = element as? JsonObject ?: continue
            val h = o.o("history") ?: continue
            out.add(
                VideoItem(
                    aid = h.l("oid"),
                    bvid = h.s("bvid"),
                    cid = h.s("cid").toLongOrNull() ?: 0L,
                    page = h.i("page"),
                    title = o.s("title"),
                    cover = img(o.s("cover")),
                    upName = o.s("author_name"),
                    views = o.l("progress"),
                    durationSec = o.i("duration"),
                    pubDate = o.l("view_at"),
                    kid = o.l("kid"),
                    business = h.s("business"),
                )
            )
        }
        return out
    }

    /**
     * 观看历史分页：额外带出下一段游标。
     * 「考古」要从最近的记录一路翻到一两年前，只有 history() 拿不到 cursor，翻不动。
     */
    data class HistoryPage(
        val items: List<VideoItem> = emptyList(),
        val nextMax: Long = 0L,
        val nextViewAt: Long = 0L,
    )

    suspend fun historyPage(max: Long, viewAt: Long): HistoryPage {
        if (!Session.isLogin) return HistoryPage()
        val root = runCatching {
            Net.json(
                "https://api.bilibili.com/x/web-interface/history/cursor?ps=30" +
                    "&max=$max&view_at=$viewAt&business=",
                REFERER,
            )
        }.getOrNull() ?: return HistoryPage()
        val data = root.o("data") ?: return HistoryPage()
        val cursor = data.o("cursor")
        val array = data.a("list") ?: return HistoryPage()
        val out = ArrayList<VideoItem>(array.size)
        for (element in array) {
            val o = element as? JsonObject ?: continue
            val h = o.o("history") ?: continue
            out.add(
                VideoItem(
                    aid = h.l("oid"),
                    bvid = h.s("bvid"),
                    cid = h.s("cid").toLongOrNull() ?: 0L,
                    page = h.i("page"),
                    title = o.s("title"),
                    cover = img(o.s("cover")),
                    upName = o.s("author_name"),
                    views = o.l("progress"),
                    durationSec = o.i("duration"),
                    pubDate = o.l("view_at"),
                    kid = o.l("kid"),
                    business = h.s("business"),
                )
            )
        }
        return HistoryPage(
            items = out,
            nextMax = cursor?.l("max") ?: 0L,
            nextViewAt = cursor?.l("view_at") ?: 0L,
        )
    }

    /**
     * 云端续播进度：从观看历史里匹配当前视频，返回上次看到的秒数；没记录/看完返回 0。
     * 换设备登录同一账号也能读到，不依赖本地缓存。
     */
    suspend fun watchProgress(bvid: String, aid: Long): Long {
        if (!Session.isLogin) return 0L
        val list = runCatching { history() }.getOrDefault(emptyList())
        val hit = list.firstOrNull { it.bvid.isNotBlank() && it.bvid == bvid }
            ?: list.firstOrNull { aid > 0L && it.aid == aid }
        val sec = hit?.views ?: 0L
        return if (sec < 0L) 0L else sec
    }

    /**
     * 观看历史里这条视频最后一次看到哪一 P、看到第几秒。
     * 多P合集在官方客户端看到 P5，这里能拿到 P5 的 cid，进详情页直接落到那一 P，
     * 而不是永远从 P1 开始。
     */
    data class HistoryPos(val cid: Long, val sec: Long, val page: Int = 0)

    suspend fun historyHit(bvid: String, aid: Long): HistoryPos? {
        if (!Session.isLogin || bvid.isBlank()) return null
        val list = runCatching { history() }.getOrDefault(emptyList())
        val hit = list.firstOrNull { it.bvid.isNotBlank() && it.bvid == bvid }
            ?: list.firstOrNull { aid > 0L && it.aid == aid }
        return hit?.let { HistoryPos(cid = it.cid, sec = it.views, page = it.page) }
    }

    /* ---------------- 视频分段 / 章节（player/wbi/v2 的 view_points） ---------------- */

    data class Chapter(val startMs: Long, val endMs: Long, val title: String)

    private val chapterCache = java.util.Collections.synchronizedMap(
        HashMap<String, List<Chapter>>()
    )

    /**
     * 官方那个「分段」：player/wbi/v2 里 data.view_points，type=2 的才是分段，
     * from/to 是秒。没登录也能拿到，但 wbi 签名失败时降级到 player/v2 再试一次。
     */
    suspend fun videoChapters(aid: Long, cid: Long, bvid: String = ""): List<Chapter> {
        if (aid <= 0L || cid <= 0L) return emptyList()
        val cacheKey = "$aid-$cid"
        chapterCache[cacheKey]?.let { if (it.isNotEmpty()) return it }
        val referer = if (bvid.isNotBlank()) "https://www.bilibili.com/video/$bvid" else REFERER
        fun parse(root: JsonElement?): List<Chapter> {
            val arr = root?.o("data")?.a("view_points") ?: return emptyList()
            val out = ArrayList<Chapter>()
            for (e in arr) {
                val o = e as? JsonObject ?: continue
                val type = o.l("type")
                if (type != 2L) continue
                val title = o.s("content").trim()
                if (title.isBlank()) continue
                val from = (o.l("from").coerceAtLeast(0L)) * 1000L
                val to = (o.l("to").coerceAtLeast(0L)) * 1000L
                out.add(Chapter(from, to, title))
            }
            return out.sortedBy { it.startMs }
        }
        val params = linkedMapOf("aid" to aid.toString(), "cid" to cid.toString())
        if (bvid.isNotBlank()) params["bvid"] = bvid
        val signed = runCatching { Wbi.sign(params) }.getOrNull().orEmpty()
        var out = emptyList<Chapter>()
        if (signed.isNotBlank()) {
            out = runCatching {
                parse(Net.json("https://api.bilibili.com/x/player/wbi/v2?$signed", referer))
            }.getOrDefault(emptyList())
        }
        if (out.isEmpty()) {
            val plain = buildString {
                append("https://api.bilibili.com/x/player/v2?aid=$aid&cid=$cid")
                if (bvid.isNotBlank()) append("&bvid=$bvid")
            }
            out = runCatching { parse(Net.json(plain, referer)) }.getOrDefault(emptyList())
        }
        if (out.isNotEmpty()) chapterCache[cacheKey] = out
        return out
    }

    /* ---------------- 官方 AI 总结（view/conclusion） ---------------- */

    data class ConclusionPoint(val atSec: Long, val text: String)

    data class ConclusionPart(val title: String, val points: List<ConclusionPoint>)

    data class Conclusion(val summary: String, val parts: List<ConclusionPart>)

    private val conclusionCache = java.util.Collections.synchronizedMap(
        HashMap<String, Conclusion?>()
    )

    /** 已经拉过就直接用缓存，避免每次进页面都重新请求 */
    fun videoConclusionCached(bvid: String, cid: Long): Conclusion? =
        if (bvid.isBlank() || cid <= 0L) null else conclusionCache["$bvid-$cid"]

    /** 上次取总结失败的原因（UI 用它区分「这条真没总结」和「这次没取到」） */
    @Volatile
    var conclusionNote: String = ""
        private set

    /** 最近一次请求失败的时间：30 秒内不重复打，避免连点把风控引出来 */
    private val conclusionFailedAt = java.util.Collections.synchronizedMap(
        HashMap<String, Long>()
    )

    /**
     * 官方网页/App 的"AI 总结"：需要登录态 + wbi 签名，没总结的视频返回 null。
     *
     * ★ 25.63.71：以前不管什么原因（网络断、-352 风控、签名过期）拿不到，都往缓存里塞
     *   null，而且这个 null 是永久的 —— 于是这条视频「一次没取到，之后就永远显示
     *   这条还没有 AI 总结」，跟用户说的"有时候出不来总结"完全对上。
     *   现在只有**请求成功且服务端确实没有总结**才落缓存；失败一律不缓存、只节流 30 秒，
     *   点一下卡片就能重试。
     */
    suspend fun videoConclusion(
        bvid: String,
        cid: Long,
        upMid: Long,
        force: Boolean = false,
    ): Conclusion? {
        if (!Session.isLogin || bvid.isBlank() || cid <= 0L) return null
        val cacheKey = "$bvid-$cid"
        if (!force) {
            if (conclusionCache.containsKey(cacheKey)) return conclusionCache[cacheKey]
            val failedAt = conclusionFailedAt[cacheKey]
            if (failedAt != null && System.currentTimeMillis() - failedAt < 30_000L) return null
        }
        val t0 = System.currentTimeMillis()
        var lastCode = -1L
        // ★ 25.63.73：这个接口的 -101（账号未登录）说明服务端压根没看到我们的 SESSDATA，
        //   跟签名无关。所以先花一次 nav 确认「我们手里的 Cookie 服务端认不认」，
        //   不认就直接告诉用户要重新登录，别让他对着一个永远 -101 的按钮点重试。
        val navOk = runCatching {
            Net.json("https://api.bilibili.com/x/web-interface/nav")
                .o("data").s("isLogin").equals("true", ignoreCase = true)
        }.getOrDefault(true)
        if (!navOk) {
            conclusionNote = "B 站登录态已失效，重新登录后再试"
            DebugLog.player("总结", "bvid=$bvid nav 显示未登录，不发了")
            return null
        }
        // ★ 25.63.72：这个接口在网页端除了 wbi，还要带设备指纹 w_webid 和 web_location，
        //   少一个就是「-403 访问权限不足」。每次都带登录 Cookie（这个接口匿名一定 -101），
        //   第二次先强制重拉一次 wbi key，排除 key 过期。
        // ★ 25.63.74：这个接口网关超时（-504）很常见，再给一次机会，三次都败才认输。
        val b3 = runCatching { buvid3() }.getOrDefault("")
        repeat(3) { attempt ->
            if (attempt == 1) Wbi.reset()
            val query = Wbi.sign(
                mapOf(
                    "bvid" to bvid,
                    "cid" to cid.toString(),
                    "up_mid" to upMid.toString().ifBlank { "0" },
                    "platform" to "web",
                    "web_location" to "333.788",
                    "w_webid" to b3,
                )
            )
            val root = runCatching {
                Net.json(
                    "https://api.bilibili.com/x/web-interface/view/conclusion/get?$query",
                    "https://www.bilibili.com/video/$bvid/",
                )
            }.getOrNull()
            lastCode = root?.l("code") ?: -1L
            if (root != null && lastCode == 0L) {
                val data = root.o("data")
                // data.code：0=有总结，其它=还没生成/生成中/被风控。
                // 只有 0 才往下走；非 0 归到「失败」分支，不缓存，过一会儿还能再试。
                val dataCode = data.l("code")
                if (dataCode != 0L) {
                    conclusionFailedAt[cacheKey] = System.currentTimeMillis()
                    conclusionNote = "B 站侧还没生成这条的 AI 总结"
                    DebugLog.player("总结", "bvid=$bvid 外层0 内层=$dataCode 耗时=${System.currentTimeMillis() - t0}ms")
                    return null
                }
                val model = data.o("model_result")
                val summary = model.s("summary").trim()
                val parts = ArrayList<ConclusionPart>()
                model.a("outline")?.forEach { element ->
                    val o = element as? JsonObject ?: return@forEach
                    val points = ArrayList<ConclusionPoint>()
                    o.a("part_outline")?.forEach { sub ->
                        val s = sub as? JsonObject ?: return@forEach
                        val text = s.s("content").trim()
                        if (text.isNotBlank()) {
                            points.add(ConclusionPoint(s.l("timestamp").coerceAtLeast(0L), text))
                        }
                    }
                    val title = o.s("title").trim()
                    if (title.isNotBlank() || points.isNotEmpty()) parts.add(ConclusionPart(title, points))
                }
                val result = if (summary.isBlank() && parts.isEmpty()) null
                else Conclusion(summary, parts)
                // 服务端确实没有总结：缓存 null，下次进页面不再白问一遍
                conclusionCache[cacheKey] = result
                conclusionFailedAt.remove(cacheKey)
                conclusionNote = ""
                DebugLog.player(
                    "总结",
                    "bvid=$bvid code=0 耗时=${System.currentTimeMillis() - t0}ms 有结果=${result != null}",
                )
                return result
            }
            // 失败：不写缓存，记下时间节流，下一次重试前退避一会儿
            if (attempt < 2) kotlinx.coroutines.delay(350L * (attempt + 1))
        }
        conclusionFailedAt[cacheKey] = System.currentTimeMillis()
        conclusionNote = when (lastCode) {
            -504L -> "服务端超时（-504），点这里重试"
            -101L -> "B 站没认到登录态，去设置重新登录一次"
            -403L -> "没取到（-403 权限不足），点这里重试"
            else -> "没取到（code=$lastCode），点这里重试"
        }
        DebugLog.player(
            "总结",
            "bvid=$bvid 取失败 code=$lastCode 耗时=${System.currentTimeMillis() - t0}ms",
        )
        return null
    }

    /* ---------- 官方没给总结时的兜底：用字幕自己整理 ---------- */

    private val subtitleConclusionCache = java.util.Collections.synchronizedMap(
        HashMap<String, Conclusion?>()
    )

    private fun mmssOf(sec: Long): String =
        if (sec >= 3600) "%d:%02d:%02d".format(sec / 3600, (sec % 3600) / 60, sec % 60)
        else "%d:%02d".format(sec / 60, sec % 60)

    /**
     * ★ 25.63.74：官方 AI 总结只覆盖一部分视频（B 站侧没生成的，点「生成」也不会出来）。
     *   这里用这条视频自己的字幕整理成分段要点：按时间切成几段，每段挑最长的一两句，
     *   点时间点可以跳播放进度 —— 等于「有一份能看的大纲」，而不是一个空卡片。
     */
    suspend fun conclusionFromSubtitle(bvid: String, cid: Long): Conclusion? {
        if (bvid.isBlank() || cid <= 0L) return null
        val cacheKey = "sub-$bvid-$cid"
        if (subtitleConclusionCache.containsKey(cacheKey)) return subtitleConclusionCache[cacheKey]
        val aid = runCatching {
            Net.json("https://api.bilibili.com/x/web-interface/view?bvid=$bvid", ttlMs = 10 * 60_000L)
                .o("data").l("aid")
        }.getOrDefault(0L)
        if (aid <= 0L) return null
        val tracks = runCatching { subtitleTracks(aid, cid, bvid) }.getOrDefault(emptyList())
        if (tracks.isEmpty()) return null
        val track = tracks.firstOrNull { it.lan == "ai-zh" }
            ?: tracks.firstOrNull { it.lan.startsWith("zh") }
            ?: tracks.firstOrNull { it.lan.startsWith("ai") }
            ?: tracks.first()
        val cues = runCatching { subtitleCues(track.url) }.getOrDefault(emptyList())
        if (cues.size < 6) return null

        val totalSec = ((cues.lastOrNull()?.toMs ?: 0L) / 1000L).coerceAtLeast(1L)
        val windows = when {
            totalSec <= 120L -> 3
            totalSec <= 300L -> 5
            else -> 8
        }
        val step = (totalSec / windows).coerceAtLeast(20L)
        val buckets = Array(windows) { ArrayList<Pair<Long, String>>() }
        cues.forEach { c ->
            val sec = c.fromMs / 1000L
            val text = c.text.trim()
            if (text.length < 4) return@forEach
            val idx = ((sec / step).toInt()).coerceIn(0, windows - 1)
            buckets[idx].add(sec to text)
        }
        val parts = ArrayList<ConclusionPart>()
        buckets.forEach { bucket ->
            if (bucket.isEmpty()) return@forEach
            val best = bucket.sortedByDescending { it.second.length }.take(2).sortedBy { it.first }
            val title = mmssOf(bucket.first().first)
            parts.add(
                ConclusionPart(
                    title,
                    best.map { (sec, text) -> ConclusionPoint(sec, text.take(120)) },
                )
            )
        }
        if (parts.isEmpty()) return null
        val summary = parts.take(3).flatMap { it.points }.joinToString("；") { it.text }.take(160)
        val result = Conclusion(summary, parts)
        subtitleConclusionCache[cacheKey] = result
        DebugLog.player("总结", "bvid=$bvid 用字幕整理出 ${parts.size} 段（字幕轨 ${track.label}）")
        return result
    }

    /** 稍后再看的条数（我的页显示用） */
    suspend fun watchLaterCount(): Int {
        if (!Session.isLogin) return 0
        val root = runCatching {
            Net.json("https://api.bilibili.com/x/v2/history/toview?ps=1&pn=1", REFERER)
        }.getOrNull() ?: return 0
        val count = root.o("data").l("count")
        return if (count > 0L) count.toInt() else root.o("data").a("list")?.size ?: 0
    }

    suspend fun watchLater(): List<VideoItem> {
        if (!Session.isLogin) return emptyList()
        val root = Net.json("https://api.bilibili.com/x/v2/history/toview?ps=30&pn=1", REFERER)
        return mapVideos(root.o("data").a("list"))
    }

    suspend fun favVideos(mediaId: Long, pn: Int, order: String = "mtime"): List<VideoItem> {
        if (!Session.isLogin) return emptyList()
        val root = Net.json(
            "https://api.bilibili.com/x/v3/fav/resource/list?media_id=$mediaId&pn=$pn&ps=20&platform=web&order=$order",
            REFERER
        )
        val array = root.o("data").a("medias") ?: return emptyList()
        val out = ArrayList<VideoItem>(array.size)
        for (element in array) {
            val o = element as? JsonObject ?: continue
            val bvid = o.s("bvid")
            if (bvid.isBlank()) continue
            out.add(
                VideoItem(
                    aid = o.l("id"),
                    bvid = bvid,
                    title = o.s("title"),
                    cover = img(o.s("cover")),
                    upName = o.o("upper").s("name").ifBlank { o.s("author") },
                    views = o.o("cnt_info").l("play"),
                    danmaku = o.o("cnt_info").l("danmaku"),
                    durationSec = parseDuration(o.s("duration")),
                )
            )
        }
        return out
    }

    /* ---------------- 稍后再看 / 历史：批量管理 ---------------- */

    suspend fun deleteWatchLater(aid: Long): Boolean {
        if (!Session.isLogin || aid <= 0L) return false
        val root = Net.post(
            "https://api.bilibili.com/x/v2/history/toview/del",
            mapOf("aid" to aid.toString(), "csrf" to Session.csrf),
            "https://www.bilibili.com/video/",
        )
        return root?.l("code") == 0L
    }

    suspend fun clearWatchLater(): Boolean {
        if (!Session.isLogin) return false
        val root = Net.post(
            "https://api.bilibili.com/x/v2/history/toview/clear",
            mapOf("csrf" to Session.csrf),
            "https://www.bilibili.com/",
        )
        return root?.l("code") == 0L
    }

    /**
     * 删除一条观看历史（服务端同步删）。
     * 服务端要的 kid 不是列表里那个数字，而是 `业务类型_目标id` 的字符串：
     * 稿件 `archive_{avid}`、直播 `live_{房间号}`、专栏 `article_{cvid}`、剧集 `pgc_{ssid}`。
     * 以前直接把数字 kid 丢上去，接口回 -400，页面只能提示「删除失败」。
     */
    /**
     * 删一条观看历史（服务端同步删，不是只在本机藏起来）。
     * 返回 0 = 成功，其它为服务端 code / -1 网络失败，调用方据此给出可读原因。
     *
     * 服务端要的 kid 是「业务类型_目标id」这种字符串（archive_{avid}、live_{房间号}…），
     * 老接口认数字 kid。两者都试一遍；再叠上 Referer 变体：官方网页是从历史页发这个
     * 写请求的，个别账号只给 www 首页当 Referer 会被判成跨站直接打回。
     */
    suspend fun deleteHistory(kid: Long, aid: Long = 0L, business: String = "archive"): Long {
        if (!Session.isLogin) return -101L
        val csrf = Session.csrf
        if (csrf.isBlank()) return -111L
        val target = if (aid > 0L) aid else kid
        val type = when (business) {
            "", "archive" -> "archive"
            "live", "article", "pgc", "article-list" -> business
            else -> business
        }
        val keys = LinkedHashSet<String>()
        if (target > 0L) keys.add("${type}_$target")
        if (kid > 0L) keys.add(kid.toString())
        if (keys.isEmpty()) return -400L
        val referers = listOf(
            "https://www.bilibili.com/account/history",
            "https://www.bilibili.com/",
        )
        val base = "https://api.bilibili.com/x/v2/history/delete"
        fun enc(v: String) = java.net.URLEncoder.encode(v, "UTF-8")
        var last = -1L
        for (ref in referers) {
            for (k in keys) {
                // 1) 参数放表单体：网页端 POST 的主流写法
                var root = Net.post(base, mapOf("kid" to k, "csrf" to csrf), ref)
                var code = (root?.o("code")?.i("code") ?: root?.i("code") ?: -1).toLong()
                if (code == 0L) return 0L
                last = code
                com.lihuan.bili.data.DebugLog.player("历史", "删除 body kid=$k ref=$ref code=$code")
                // 2) 参数拼在 query 上再来一次：同一套接口两种读法服务端都认过，
                //    有的账号走表单体被前置网关当成空参直接 -400
                root = Net.post("$base?kid=${enc(k)}&csrf=${enc(csrf)}", emptyMap(), ref)
                code = (root?.o("code")?.i("code") ?: root?.i("code") ?: -1).toLong()
                if (code == 0L) return 0L
                last = code
                com.lihuan.bili.data.DebugLog.player("历史", "删除 query kid=$k ref=$ref code=$code")
            }
        }
        return last
    }

    suspend fun clearHistory(): Boolean {
        if (!Session.isLogin) return false
        val root = Net.post(
            "https://api.bilibili.com/x/v2/history/clear",
            mapOf("csrf" to Session.csrf),
            "https://www.bilibili.com/",
        )
        return root?.l("code") == 0L
    }

    /* ---------------- 离线缓存 ---------------- */

    data class CacheUrl(
        val url: String = "",
        val size: Long = 0L,
        val durationMs: Long = 0L,
        /** 同一份文件的备用镜像，下载时把分片摊到不同域名上，绕开单域名限速 */
        val backups: List<String> = emptyList(),
    )

    /** 取整段 mp4 的直链（fnval=1 是带音轨的单文件，直接落盘就能播）。 */
    suspend fun cacheUrl(bvid: String, cid: Long, qn: Int): CacheUrl? =
        cacheSegments(bvid, cid, qn).firstOrNull()

    /**
     * 一条视频可能被切成多段 durl（长视频/某些清晰度），以前只取第一段，
     * 落盘的就是个"半截文件"，播到一半卡住。这里把所有分段按顺序返回。
     */
    suspend fun cacheSegments(bvid: String, cid: Long, qn: Int): List<CacheUrl> {
        if (bvid.isBlank() || cid <= 0L) return emptyList()
        val root = Net.json(
            "https://api.bilibili.com/x/player/playurl?bvid=$bvid&cid=$cid&qn=$qn&fnval=1&fnver=0&fourk=1",
            "https://www.bilibili.com/video/$bvid/",
        )
        val data = root.o("data") ?: return emptyList()
        val array = data.a("durl") ?: return emptyList()
        val durationMs = data.l("timelength")
        return array.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val url = obj.s("url")
            if (url.isBlank()) return@mapNotNull null
            val backups = obj.a("backup_url")
                ?.mapNotNull { it.raw().takeIf { u -> u.isNotBlank() && u != url } }
                ?.distinct()
                .orEmpty()
            CacheUrl(url, obj.l("size"), durationMs, backups)
        }
    }

    /* ---------------- 直播：关注开播 / 发弹幕 ---------------- */

    suspend fun liveFollows(limit: Int = 30): List<LiveFollow> {
        if (!Session.isLogin) return emptyList()
        val mid = Session.mid
        if (mid <= 0L) return emptyList()
        val root = Net.json(
            "https://api.bilibili.com/x/relation/followings?vmid=$mid&pn=1&ps=50&order=desc&order_type=attention",
            "https://space.bilibili.com/$mid/fans/follow",
        )
        val array = root.o("data").a("list") ?: return emptyList()
        val out = ArrayList<LiveFollow>()
        for (element in array) {
            if (out.size >= limit) break
            val up = element as? JsonObject ?: continue
            val upMid = up.l("mid")
            if (upMid <= 0L) continue
            val base = LiveFollow(
                mid = upMid,
                uname = up.s("uname"),
                face = img(up.s("face")),
            )
            val room = runCatching {
                Net.json(
                    "https://api.live.bilibili.com/room/v1/Room/getRoomInfoOld?mid=$upMid",
                    "https://live.bilibili.com/",
                ).o("data")
            }.getOrNull()
            val status = room.i("liveStatus")
            out.add(
                if (room != null && status == 1) {
                    base.copy(
                        roomId = room.l("roomid"),
                        title = room.s("title"),
                        cover = img(room.s("cover")),
                        online = room.l("online"),
                        live = true,
                    )
                } else {
                    base
                }
            )
        }
        // 正在播的排前面
        return out.sortedByDescending { it.live }
    }

    /**
     * 按 uid 补一份直播主的昵称 + 头像。
     *
     * 「关注的 UP 正在直播」那一排里，有些条目是从动态流的直播卡、或者上次落盘的缓存里拼出来的，
     * 只有 room_id / uid，没有头像没有昵称，渲染出来就是一圈空白灰底（用户反馈「经常显示不出来头像」）。
     * 这个接口是公开的，不用登录，一次一个 uid，够用且不占额度。结果记在内存里，不重复问。
     */
    private val liveBriefCache = HashMap<Long, Pair<String, String>>()

    suspend fun liveUserBrief(uid: Long): Pair<String, String>? {
        if (uid <= 0L) return null
        synchronized(liveBriefCache) { liveBriefCache[uid] }?.let { return it }
        val root = runCatching {
            Net.json(
                "https://api.live.bilibili.com/live_user/v1/Master/info?uid=$uid",
                "https://live.bilibili.com/",
            )
        }.getOrNull() ?: return null
        val info = root.o("data").o("info") ?: return null
        val uname = info.s("uname")
        val face = img(info.s("face"))
        if (uname.isBlank() && face.isBlank()) return null
        val brief = uname to face
        synchronized(liveBriefCache) { liveBriefCache[uid] = brief }
        return brief
    }

    /**
     * 关注列表的 mid。网页接口现在不带 wbi 签名一律回 -352，
     * 以前只有这一条路，被限流就整块「正在直播」消失；这里补 App 端接口和旧接口做第二、第三源。
     */
    private suspend fun followingIds(mid: Long): List<Long> {
        // 1) 网页关注列表（wbi 签名）。关注超过 50 个时只查第一页会漏，
        //    翻 3 页（最多 150 个），「关注的 UP 正在直播」才不会被砍在半路上
        runCatching {
            val out = ArrayList<Long>()
            for (pn in 1..8) {
                val q = Wbi.sign(
                    mapOf(
                        "vmid" to mid.toString(),
                        "pn" to pn.toString(),
                        "ps" to "50",
                        "order" to "desc",
                        "order_type" to "attention",
                        "platform" to "web",
                        "web_location" to "333.1387",
                    )
                )
                val root = Net.json(
                    "https://api.bilibili.com/x/relation/followings?$q",
                    "https://space.bilibili.com/$mid/fans/follow",
                )
                val page = root?.o("data")?.a("list")?.mapNotNull { element ->
                    (element as? JsonObject)?.l("mid")?.takeIf { it > 0L && it !in out }
                }.orEmpty()
                out.addAll(page)
                if (page.size < 50) break
            }
            if (out.isNotEmpty()) {
                rememberFollowingIds(out.take(400))
                return out.take(400)
            }
        }
        // 2) App 端关注列表
        runCatching {
            val q = AppApi.query(
                mapOf(
                    "vmid" to mid.toString(),
                    "pn" to "1",
                    "ps" to "50",
                    "order" to "desc",
                    "order_type" to "attention",
                )
            )
            val root = Net.json(
                "https://app.bilibili.com/x/relation/followings?$q",
                "https://space.bilibili.com/$mid/fans/follow",
            )
            val out = root?.o("data")?.a("list")?.mapNotNull { element ->
                (element as? JsonObject)?.l("mid")?.takeIf { it > 0L }
            }.orEmpty()
            if (out.isNotEmpty()) return out.take(50)
        }
        // 3) 不带签名的旧接口（偶尔还能过）
        runCatching {
            val root = Net.json(
                "https://api.bilibili.com/x/relation/followings?vmid=$mid&pn=1&ps=50&order=desc&order_type=attention",
                "https://space.bilibili.com/$mid/fans/follow",
            )
            val out = root?.o("data")?.a("list")?.mapNotNull { element ->
                (element as? JsonObject)?.l("mid")?.takeIf { it > 0L }
            }.orEmpty()
            if (out.isNotEmpty()) return out.take(50)
        }
        return emptyList()
    }

    /** 上次成功拿到的关注 mid 列表（落盘，7 天有效）：关注列表接口被限流时靠它兜住 */
    private fun rememberFollowingIds(ids: List<Long>) {
        if (ids.isEmpty()) return
        runCatching { Prefs.put("following_ids_v1", System.currentTimeMillis().toString() + "\t" + ids.joinToString(",")) }
    }

    private fun cachedFollowingIds(): List<Long> {
        val raw = runCatching { Prefs.str("following_ids_v1") }.getOrDefault("")
        if (raw.isBlank()) return emptyList()
        val parts = raw.split('\t', limit = 2)
        val at = parts.getOrNull(0)?.toLongOrNull() ?: 0L
        if (at <= 0L || System.currentTimeMillis() - at > 7L * 24 * 3600 * 1000) return emptyList()
        return parts.getOrNull(1).orEmpty().split(',').mapNotNull { it.toLongOrNull()?.takeIf { v -> v > 0L } }
    }

    /** 自己的 UID：Cookie 里有就用，没有就查一次 nav 并落盘 */
    suspend fun myMid(): Long {
        Session.mid.takeIf { it > 0L }?.let { return it }
        Prefs.str("self_mid").toLongOrNull()?.takeIf { it > 0L }?.let { return it }
        val uid = runCatching {
            Net.json("https://api.bilibili.com/x/web-interface/nav", REFERER).o("data").l("mid")
        }.getOrDefault(0L)
        if (uid > 0L) Prefs.put("self_mid", uid.toString())
        return uid
    }

    /**
     * 「关注」页顶部那一排正在直播。官方走的是关注直播流（relation/feed/feed_list），
     * 一次就能给出在播的关注，还能往后翻几页；比自己拿关注 uid 去批量查状态稳得多
     * （关注接口一被限流，那种路子就只剩两三个）。
     */
    suspend fun liveFollowingRooms(
        limit: Int = 30,
        extraUids: List<Long> = emptyList(),
    ): List<LiveFollow> {
        if (!Session.isLogin) return emptyList()
        val out = ArrayList<LiveFollow>()
        runCatching {
            for (pn in 1..3) {
                val root = Net.json(
                    "https://api.live.bilibili.com/relation/v1/feed/feed_list" +
                        "?page=$pn&page_size=10",
                    "https://live.bilibili.com/",
                )
                val list = root.o("data")?.a("list") ?: break
                var added = 0
                for (element in list) {
                    val o = element as? JsonObject ?: continue
                    val roomId = o.l("roomid").takeIf { it > 0L }
                        ?: o.o("room_info")?.l("room_id") ?: 0L
                    if (roomId <= 0L) continue
                    if (out.any { it.roomId == roomId }) continue
                    val info = o.o("room_info")
                    val base = o.o("anchor_info")?.o("base_info")
                    out.add(
                        LiveFollow(
                            mid = o.l("uid").takeIf { it > 0L } ?: base?.l("uid") ?: 0L,
                            uname = o.s("uname").ifBlank { base?.s("uname").orEmpty() },
                            face = img(o.s("face").ifBlank { base?.s("face").orEmpty() }),
                            roomId = roomId,
                            title = o.s("title").ifBlank { info?.s("title").orEmpty() },
                            cover = img(o.s("cover").ifBlank { info?.s("cover").orEmpty() }),
                            online = o.l("online"),
                            live = true,
                        )
                    )
                    added++
                }
                if (added == 0 || list.size < 10) break
            }
        }
        // 补一手：关注 uid 批量查在播状态，跟上面合并去重（两路互为兜底）
        if (out.size < limit) {
            runCatching { liveFollowingNow(limit, extraUids) }.getOrNull()?.forEach { f ->
                if (out.none { it.roomId == f.roomId || (f.mid > 0L && it.mid == f.mid) }) out.add(f)
            }
        }
        return out.take(limit)
    }

    suspend fun liveFollowingNow(
        limit: Int = 20,
        /** 页面顺手给的 uid（比如动态流里出现的作者，一定是自己关注的人） */
        extraUids: List<Long> = emptyList(),
    ): List<LiveFollow> {
        if (!Session.isLogin) return emptyList()
        // Session.mid 读的是 Cookie 里的 DedeUserID，扫码登录拿到的 Cookie 不一定带这一项；
        // 取不到就去问一次 nav 接口并缓存，别因为这个整块直播区直接消失（之前就是这么空的）
        val mid = myMid()
        val fromApi = if (mid > 0L) followingIds(mid) else emptyList()
        // 关注列表接口经常被 -352 限流，光靠它这一块就时有时无。
        // 这里并三路：接口拿到的关注 + 页面给的（动态流作者） + 上次落盘的关注 + 本地点过关注的
        val ids = (fromApi + extraUids + cachedFollowingIds() + FollowStore.followingMids())
            .filter { it > 0L }
            .distinct()
            .take(400)
        if (ids.isEmpty()) return liveUsersFallback(limit)
        // 批量查直播状态，一次最多 50 个 uid，多了会被截断；关注多就分几批
        val out = ArrayList<LiveFollow>()
        var anyOk = false
        // 关注几百号人时分批查，几批同时发，别一批一批排队（以前 8 批要 3 秒以上）
        val chunks = ids.chunked(50)
        val answers = coroutineScope {
            chunks.map { batch ->
                async {
                    val query = batch.joinToString("&") { "uids%5B%5D=$it" }
                    runCatching {
                        Net.json(
                            "https://api.live.bilibili.com/room/v1/Room/get_status_info_by_uids?$query",
                            "https://live.bilibili.com/",
                        )
                    }.getOrNull()
                }
            }.awaitAll()
        }
        for (live in answers) {
            val data = live?.o("data") ?: continue
            anyOk = true
            for (element in data.values) {
                val item = element as? JsonObject ?: continue
                if (item.i("live_status") != 1) continue
                val roomId = item.l("room_id")
                if (roomId <= 0L) continue
                if (out.any { it.roomId == roomId }) continue
                out.add(
                    LiveFollow(
                        mid = item.l("uid"),
                        uname = item.s("uname"),
                        face = img(item.s("face")),
                        roomId = roomId,
                        title = item.s("title"),
                        cover = img(item.s("cover_from_user")),
                        online = item.l("online"),
                        live = true,
                    )
                )
            }
        }
        // 接口都通、只是没人开播：返回空（不要拿别人的直播来凑）
        if (anyOk) return out.sortedByDescending { it.online }.take(limit)
        return liveUsersFallback(limit)
    }

    /**
     * 关注列表里正在直播的（旧版动态页接口）。
     * 只回在播的、带昵称头像房间号，一次 10~20 条，比批量查 uids 更省事。
     */
    private suspend fun liveUsersFallback(limit: Int): List<LiveFollow> {
        val root = runCatching {
            Net.json(
                "https://api.vc.bilibili.com/dynamic_svr/v1/dynamic_svr/w_live_users?size=" +
                    limit.coerceIn(1, 10),
                "https://t.bilibili.com/",
            )
        }.getOrNull() ?: return emptyList()
        val out = ArrayList<LiveFollow>()
        root.o("data").a("items")?.forEach { element ->
            val o = element as? JsonObject ?: return@forEach
            val roomId = o.l("roomid")
            val uid = o.l("uid")
            if (roomId <= 0L || uid <= 0L) return@forEach
            out.add(
                LiveFollow(
                    mid = uid,
                    uname = o.s("uname"),
                    face = img(o.s("face")),
                    roomId = roomId,
                    title = o.s("title"),
                    cover = img(o.s("cover")),
                    online = o.l("online"),
                    live = true,
                )
            )
        }
        if (out.isNotEmpty()) return out.take(limit)
        // 再退一步：网页版「关注的直播」列表
        val feed = runCatching {
            Net.json(
                "https://api.live.bilibili.com/relation/v1/feed/feed_list?page=1&page_size=" +
                    limit.coerceIn(1, 10),
                "https://live.bilibili.com/",
            )
        }.getOrNull() ?: return emptyList()
        feed.o("data").a("list")?.forEach { element ->
            val o = element as? JsonObject ?: return@forEach
            val roomId = o.l("roomid")
            val uid = o.l("uid")
            if (roomId <= 0L || uid <= 0L) return@forEach
            out.add(
                LiveFollow(
                    mid = uid,
                    uname = o.s("uname"),
                    face = img(o.s("face")),
                    roomId = roomId,
                    title = o.s("title"),
                    cover = img(o.s("cover")),
                    online = o.l("online"),
                    live = true,
                )
            )
        }
        if (out.isNotEmpty()) return out.take(limit)
        // 这里绝对不能再退到「全站热门/分区直播」：那一块摆出来的是没关注的人，
        // 用户看到的就是「为什么给我推这些」。关注的一个都没开播，就老老实实留空
        return emptyList()
    }

    /**
     * 直播间主播信息：老套的 getInfoByRoom 现在匿名直接 -352，
     * 换成 room/get_info（房间数据）+ get_anchor_in_room（主播昵称头像）两枪，
     * 这两个都不需要登录，直播间标题/头像/昵称/关注数一次齐活。
     */
    suspend fun liveAnchor(roomId: Long): LiveAnchor? {
        if (roomId <= 0L) return null
        val referer = "https://live.bilibili.com/$roomId"
        val room = runCatching {
            Net.json("https://api.live.bilibili.com/room/v1/Room/get_info?room_id=$roomId", referer)
        }.getOrNull()?.o("data")
        val anchor = runCatching {
            Net.json(
                "https://api.live.bilibili.com/live_user/v1/UserInfo/get_anchor_in_room?roomid=$roomId",
                referer,
            )
        }.getOrNull()?.o("data")?.o("info")
        val uid = anchor?.l("uid") ?: room?.l("uid") ?: 0L
        val uname = anchor?.s("uname").orEmpty()
        val face = img(anchor?.s("face").orEmpty())
        if (uid <= 0L && uname.isBlank()) return null
        return LiveAnchor(
            uid = uid,
            uname = uname,
            face = face,
            attention = room?.l("attention") ?: 0L,
            title = room?.s("title").orEmpty(),
            online = room?.l("online") ?: 0L,
            liveStatus = room?.i("live_status") ?: 0,
        )
    }

    suspend fun sendLiveDanmaku(roomId: Long, msg: String): Pair<Boolean, String> {
        if (!Session.isLogin) return false to "请先登录后再发弹幕"
        if (roomId <= 0L) return false to "房间信息还没加载好"
        if (msg.isBlank()) return false to "弹幕不能为空"
        val root = Net.post(
            "https://api.live.bilibili.com/msg/send",
            mapOf(
                "roomid" to roomId.toString(),
                "msg" to msg,
                "color" to "16777215",
                "fontsize" to "25",
                "mode" to "1",
                "pool" to "0",
                "rnd" to (System.currentTimeMillis() / 1000).toString(),
                "csrf" to Session.csrf,
            ),
            "https://live.bilibili.com/$roomId",
            "https://live.bilibili.com",
        )
        val code = root?.l("code") ?: -1L
        val message = root.s("message").ifBlank { if (code == 0L) "ok" else "发送失败（$code）" }
        return (code == 0L) to message
    }

    /** 给图文/动态发评论：动态的 oid/type 要按目标解析后逐个试，返回第一个成功的。 */
    suspend fun postDynamicReply(
        dynamicId: String,
        message: String,
        root: Long = 0L,
        parent: Long = 0L,
        pictures: List<String> = emptyList(),
    ): Pair<Boolean, String> {
        if (!Session.isLogin) return false to "请先登录后再评论"
        if (dynamicId.isBlank()) return false to "动态不存在"
        if (message.isBlank() && pictures.isEmpty()) return false to "内容不能为空"
        var last = 0L
        val hints = dynCommentHint(dynamicId)
        for (target in resolveDynamicCommentTargets(dynamicId, hints)) {
            val form = mutableMapOf(
                "type" to target.first.toString(),
                "oid" to target.second,
                "message" to message,
                "plat" to "1",
                "ordering" to "time",
                "csrf" to Session.csrf,
            )
            if (root > 0L) form["root"] = root.toString()
            if (parent > 0L) form["parent"] = parent.toString()
            if (pictures.isNotEmpty()) {
                form["pictures"] = pictures.joinToString(",", "[", "]") { "{\"img_src\":\"$it\"}" }
            }
            val response = runCatching { Net.post("https://api.bilibili.com/x/v2/reply/add", form) }.getOrNull()
            val code = response?.i("code") ?: -1
            if (code == 0) return true to "ok"
            last = code.toLong()
        }
        return false to (if (last != 0L) "发送失败（$last）" else "发送失败")
    }

    /* ---------------- 动态评论 / 转发 ---------------- */

    /** 最后一轮动态评论每一路的返回码；面板空着时直接摊给用户看，省得来回猜 */
    var lastCommentDebug: String = ""
        private set

    suspend fun dynamicComments(dynamicId: String, pn: Int): ReplyPage {
        if (dynamicId.isBlank()) return ReplyPage()
        lastCommentDebug = ""
        val targets = resolveDynamicCommentTargets(dynamicId, dynCommentHint(dynamicId))
        var fallback: ReplyPage? = null
        for (target in targets) {
            // 同一个 oid 换几种排序 + 新老接口再试：老接口 /x/v2/reply 对部分动态返回空，
            // 再用网页现在用的 /x/v2/reply/main 兜底
            // 4 = WBI 签名 main，和视频评论同一条路，放最前
            for (variant in intArrayOf(4, 3, 0, 1, 2)) {
                val page = fetchDynamicReplyPage(dynamicId, target, pn, variant) ?: continue
                if (page.items.isNotEmpty()) {
                    dynCommentTargets[dynamicId] = listOf(target)
                    return page
                }
                if (fallback == null || fallback.items.isEmpty()) fallback = page
            }
        }
        // 全空：可能是缓存的 oid 组合过期，清掉下次重新解析详情
        if (fallback == null || fallback.items.isEmpty()) dynCommentTargets.remove(dynamicId)
        return fallback ?: ReplyPage()
    }

    /** 拉一页动态评论；接口整体失败返回 null。 */
    private suspend fun fetchDynamicReplyPage(
        dynamicId: String,
        target: Pair<Int, String>,
        pn: Int,
        variant: Int = 0,
    ): ReplyPage? {
        // ⓪ WBI 签名 main：视频评论走的就是这条。动态评论以前只打不带签名的老接口，
        //    图文（type=17/11）被风控挡掉返回空，面板就显示"还没有评论"
        if (variant == 4) {
            // 翻页往后走用别的路：main 的分页是 cursor，混着用会把页码搞乱
            if (pn > 1) return null
            val root = runCatching {
                // 网页动态评论区用的就是这一条：pagination_str 是游标而不是 pn，
                // 少了它 type=11（图文/opus）会回 code 0 但 replies 是空的
                val query = Wbi.sign(
                    mapOf(
                        "oid" to target.second,
                        "type" to target.first.toString(),
                        "mode" to "3",
                        "pagination_str" to """{"offset":""}""",
                        "seek_rpid" to "",
                        "plat" to "1",
                        "web_location" to "1315875",
                    )
                )
                Net.json(
                    "https://api.bilibili.com/x/v2/reply/wbi/main?$query",
                    "https://www.bilibili.com/",
                )
            }.getOrNull()
            if (root == null) {
                lastCommentDebug = "$lastCommentDebug t${target.first}v4=net".trim()
                return null
            }
            if (root.l("code") != 0L) {
                lastCommentDebug = "$lastCommentDebug t${target.first}v4=${root.l("code")}".trim()
                return null
            }
            val data = root.o("data") ?: return null
            val out = ArrayList<Reply>()
            // 置顶评论和普通评论分两个数组放，合并去重，别漏掉唯一那条置顶
            for (key in listOf("top_replies", "replies")) {
                for (element in data.a(key).orEmpty()) {
                    val obj = element as? JsonObject ?: continue
                    val r = replyFrom(obj)
                    if (out.none { it.rpid == r.rpid }) out.add(r)
                }
            }
            if (out.isEmpty()) {
                lastCommentDebug = "$lastCommentDebug t${target.first}v4=empty".trim()
                return ReplyPage(emptyList(), pn + 1, true)
            }
            val end = data.o("cursor")?.b("is_end") ?: false
            val total4 = data.o("page").i("count")
            return ReplyPage(out, pn + 1, end || out.size < 20, total4)
        }
        val useMain = variant == 3
        val query = when (variant) {
            1 -> "&pn=$pn&ps=20&sort=1"
            2 -> "&pn=$pn&ps=20&sort=0&nohot=1"
            3 -> "&mode=3&next=0&ps=20&web_location=333.1365"
            else -> "&pn=$pn&ps=20&sort=2&nohot=1"
        }
        val endpoint = if (useMain) "https://api.bilibili.com/x/v2/reply/main" else "https://api.bilibili.com/x/v2/reply"
        val root = runCatching {
            Net.json(
                "$endpoint?type=${target.first}&oid=${target.second}$query",
                "https://t.bilibili.com/$dynamicId",
            )
        }.getOrNull()
        if (root == null) {
            lastCommentDebug = "$lastCommentDebug t${target.first}v$variant=net".trim()
            return null
        }
        if (root.l("code") != 0L) {
            lastCommentDebug = "$lastCommentDebug t${target.first}v$variant=${root.l("code")}".trim()
            return null
        }
        val data = root.o("data") ?: return null
        val array = data.a("replies") ?: run {
            lastCommentDebug = "$lastCommentDebug t${target.first}v$variant=empty".trim()
            return ReplyPage(emptyList(), pn + 1, true)
        }
        val out = ArrayList<Reply>(array.size)
        for (element in array) {
            val obj = element as? JsonObject ?: continue
            out.add(replyFrom(obj))
        }
        val page = data.o("page")
        val total = page.i("count")
        val reached = out.size < 20 || pn * 20 >= total
        return ReplyPage(out, pn + 1, reached, total)
    }

    /**
     * 动态评论的 type / oid 组合：新动态（opus）用详情里的 comment_type + comment_id_str，
     * 老动态是 type=17 + 动态 id，图文兜底 type=11；三组按优先级依次尝试。
     */
    private val dynCommentTargets = HashMap<String, List<Pair<Int, String>>>()

    /** 打开评论面板时把列表里带的评论挂载点记下来，详情接口不稳也还有它兜底 */
    private val dynCommentHints = HashMap<String, Pair<Int, String>>()

    fun rememberCommentHint(dynamicId: String, type: Int, oid: String) {
        if (dynamicId.isNotBlank() && type > 0 && oid.isNotBlank()) {
            dynCommentHints[dynamicId] = type to oid
            dynCommentTargets.remove(dynamicId)
        }
    }

    private fun dynCommentHint(dynamicId: String): Pair<Int, String>? = dynCommentHints[dynamicId]

    private suspend fun resolveDynamicCommentTargets(
        dynamicId: String,
        hint: Pair<Int, String>? = null,
    ): List<Pair<Int, String>> {
        dynCommentTargets[dynamicId]?.let { return it }
        // 详情接口现在要 wbi 签名，不带签名直接 412/-404，basic 永远解析不出来，
        // 后面就只能拿"猜"的组合去试，全 404 —— 图文评论区一直是空的根子在这儿
        val detail = runCatching {
            val q = Wbi.sign(mapOf("id" to dynamicId, "features" to "itemOpusStyle"))
            Net.json(
                "https://api.bilibili.com/x/polymer/web-dynamic/v1/detail?$q",
                "https://www.bilibili.com/opus/$dynamicId",
            )
        }.getOrNull()
        val item = detail?.o("data")?.o("item")
        val basic = item?.o("basic") ?: item?.o("modules")?.o("module_basic")
        var type = basic?.i("comment_type") ?: 0
        var oid = basic?.s("comment_id_str").orEmpty()
            .ifBlank { basic?.s("rid_str").orEmpty() }
        // basic 缺了就从 opus 的跳转链接里把 opus_id 抠出来：图文动态的评论就挂在 opus 上（type=11）
        if (type <= 0 || oid.isBlank()) {
            val jump = item?.o("modules")?.o("module_dynamic")?.o("major")?.o("opus")
                ?.s("jump_url").orEmpty()
            val opusId = Regex("""opus/(\d+)""").find(jump)?.groupValues?.get(1).orEmpty()
            if (opusId.isNotBlank()) {
                type = 11
                oid = opusId
            }
        }
        val list = ArrayList<Pair<Int, String>>()
        // 列表里带的那组（如果解析到了）最可信，排最前
        if (hint != null) list.add(hint)
        if (type > 0 && oid.isNotBlank() && list.none { it == (type to oid) }) list.add(type to oid)
        if (list.none { it == (11 to dynamicId) }) list.add(11 to dynamicId)
        if (list.none { it == (17 to dynamicId) }) list.add(17 to dynamicId)
        dynCommentTargets[dynamicId] = list
        return list
    }

    /* ---------------- 私信 ---------------- */

    private fun chatDevId(): String {
        val saved = Prefs.str("chat_dev_id")
        if (saved.isNotBlank()) return saved
        val made = java.util.UUID.randomUUID().toString().replace("-", "").uppercase().take(16)
        Prefs.put("chat_dev_id", made)
        return made
    }

    /** 系统消息正文可能是 JSON 数组，取里面每段的 text；不是这种格式就返回 null。 */
    private fun chatSystemText(raw: String): String? {
        val t = raw.trim()
        if (!t.startsWith("[")) return null
        val arr = runCatching { org.json.JSONArray(t) }.getOrNull() ?: return null
        val parts = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val line = o.optString("text").trim()
            if (line.isNotBlank()) parts.add(line)
        }
        return parts.joinToString("\n").ifBlank { null }
    }

    private fun chatMsgFrom(obj: JsonObject): ChatMessage? {
        val type = obj.i("msg_type")
        val content = obj.s("content")
        val payload = runCatching { org.json.JSONObject(content) }.getOrNull()
        val id = obj.l("msg_key").takeIf { it > 0L } ?: obj.l("msg_rid")
        val sender = obj.l("sender_uid")
        val text = payload?.optString("content").orEmpty()
        val url = payload?.optString("url").orEmpty()
        val title = payload?.optString("title").orEmpty()
        // 分享视频/专栏卡片：content 里是 {"title":..,"cover":..,"bvid":..}，以前只拼成「[视频] 标题」纯文字
        val cardCover = payload?.optString("cover").orEmpty()
        val cardBvid = payload?.optString("bvid").orEmpty()
            .ifBlank { Regex("BV[0-9A-Za-z]{10}").find(content)?.value.orEmpty() }
        val isCard = type != 2 && type != 12 && title.isNotBlank()
        // 系统提示的正文是 JSON 数组（如 [{"text":"对方主动回复或关注你前，最多发送1条消息"...}]），
        // 直接当字符串显示会露出原始 JSON，这里把 text 字段挑出来拼成一句话
        val sys = chatSystemText(text) ?: chatSystemText(content)
        val shown = when {
            sys != null -> sys
            type == 1 -> text
            type == 2 && url.isNotBlank() -> ""
            type == 7 -> "撤回了一条消息"
            type == 12 -> text.ifBlank { "[系统消息]" }
            isCard -> title
            title.isNotBlank() -> "[视频] $title"
            text.isNotBlank() -> text
            else -> "[消息]"
        }
        return ChatMessage(
            id = id,
            fromMe = sys == null && sender == Session.mid && Session.mid > 0L,
            type = if (sys != null) 12 else type,
            text = shown,
            image = if (type == 2) url else "",
            imageW = payload?.optInt("width") ?: 0,
            imageH = payload?.optInt("height") ?: 0,
            time = obj.l("timestamp"),
            cardTitle = if (isCard) title else "",
            cardCover = if (isCard) img(cardCover) else "",
            cardBvid = if (isCard) cardBvid else "",
        )
    }

    /** 跟某个 UP 主的私信历史（对方 mid）。 */
    suspend fun chatMessages(mid: Long): List<ChatMessage> {
        if (!Session.isLogin || mid <= 0L) return emptyList()
        val root = Net.json(
            "https://api.vc.bilibili.com/svr_sync/v1/svr_sync/fetch_session_msgs" +
                "?talker_id=$mid&session_type=1&size=40&build=0&mobi_app=web&sender_device_id=1",
            "https://message.bilibili.com/",
        )
        val array = root.o("data").a("messages") ?: return emptyList()
        val out = ArrayList<ChatMessage>(array.size)
        for (element in array) {
            val obj = element as? JsonObject ?: continue
            chatMsgFrom(obj)?.let { out.add(it) }
        }
        out.sortBy { it.time }
        return out
    }

    private suspend fun postPrivate(mid: Long, msgType: Int, content: String): Boolean {
        if (!Session.isLogin || mid <= 0L) return false
        val root = Net.post(
            "https://api.vc.bilibili.com/web_im/v1/web_im/send_msg",
            mapOf(
                "msg[sender_uid]" to Session.mid.toString(),
                "msg[receiver_id]" to mid.toString(),
                "msg[receiver_type]" to "1",
                "msg[msg_type]" to msgType.toString(),
                "msg[content]" to content,
                "msg[dev_id]" to chatDevId(),
                "msg[timestamp]" to (System.currentTimeMillis() / 1000).toString(),
                "csrf" to Session.csrf,
                "csrf_token" to Session.csrf,
            ),
            "https://message.bilibili.com/",
        )
        return root?.l("code") == 0L
    }

    suspend fun sendPrivateText(mid: Long, text: String): Boolean {
        if (text.isBlank()) return false
        val json = org.json.JSONObject().put("content", text).toString()
        return postPrivate(mid, 1, json)
    }

    suspend fun sendPrivateImage(mid: Long, url: String, width: Int, height: Int, size: Long): Boolean {
        if (url.isBlank()) return false
        val json = org.json.JSONObject()
            .put("url", url)
            .put("width", width)
            .put("height", height)
            .put("imageType", "jpeg")
            .put("original", 1)
            .put("size", size)
            .toString()
        return postPrivate(mid, 2, json)
    }

    /** 时间戳统一成秒：私信会话的 session_ts 是微秒，个别接口给毫秒，直接乘 1000 会算成几千万年 */
    private fun normSec(raw: Long): Long = when {
        raw > 100_000_000_000_000L -> raw / 1_000_000L
        raw > 100_000_000_000L -> raw / 1_000L
        else -> raw
    }

    /** 社区中心 / 系统通知的一条消息，已经拆成官网那套卡片要用的字段 */
    data class SysNotice(
        val id: String,
        val time: Long,
        val title: String,
        val body: String,
        val rows: List<Pair<String, String>>,
        val raw: String,
    )

    /** 系统通知会话（社区中心）里最近的消息：官方是「登录操作通知」那种卡片 */
    suspend fun sysNotices(mid: Long): List<SysNotice> {
        if (mid <= 0L || !Session.isLogin) return emptyList()
        val root = runCatching {
            Net.json(
                "https://api.vc.bilibili.com/svr_sync/v1/svr_sync/fetch_session_msgs" +
                    "?session_type=1&talker_id=$mid&size=30&build=0&mobi_app=web",
                "https://message.bilibili.com/",
            )
        }.getOrNull() ?: return emptyList()
        val arr = root.o("data").a("messages") ?: return emptyList()
        val out = ArrayList<SysNotice>(arr.size)
        for (el in arr) {
            val o = el as? JsonObject ?: continue
            val content = when (val c = el["content"]) {
                null -> ""
                is JsonPrimitive -> c.content
                else -> c.toString()
            }
            if (content.isBlank()) continue
            val notice = sysNoticeOf(content) ?: continue
            val key = when (val k = el["msg_key"]) {
                null -> ""
                is JsonPrimitive -> k.content
                else -> k.toString()
            }
            out.add(
                notice.copy(
                    id = key.ifBlank { "s${out.size}" },
                    time = normSec(el.l("timestamp")),
                ),
            )
        }
        return out
    }

    /** 把一条系统通知的 content 拆成「标题 / 正文 / 四行键值」；结构认不出来就整段当正文 */
    private fun sysNoticeOf(content: String): SysNotice? {
        val text = content.trim()
        if (text.isEmpty()) return null
        val el = runCatching { kotlinx.serialization.json.Json.parseToJsonElement(text) }.getOrNull()
        if (el !is JsonObject) {
            return SysNotice("", 0L, "通知", text.take(600), emptyList(), text)
        }
        fun strOf(o: JsonObject, key: String): String {
            val p = o[key] as? JsonPrimitive ?: return ""
            return if (p.isString) p.content else ""
        }
        var title = ""
        var body = ""
        val rows = ArrayList<Pair<String, String>>()
        fun walk(node: JsonElement, depth: Int) {
            if (depth > 5) return
            when (node) {
                is JsonObject -> {
                    val t = strOf(node, "title").ifBlank { strOf(node, "key") }
                    val v = strOf(node, "text").ifBlank { strOf(node, "value").ifBlank { strOf(node, "content") } }
                    if (t.isNotBlank() && v.isNotBlank() && t != v && v.length < 80) {
                        rows.add(t to v)
                    }
                    for ((k, sub) in node) {
                        when (k.lowercase()) {
                            "title", "key" -> {
                                val s = strOf(node, k)
                                if (k.equals("title", true) && title.isBlank() && s.isNotBlank()) title = s
                            }
                            "text", "summary", "desc" -> {
                                val s = strOf(node, k)
                                if (s.isNotBlank() && s.length > body.length) body = s
                            }
                            else -> walk(sub, depth + 1)
                        }
                    }
                }
                is JsonArray -> for (i in 0 until node.size) walk(node[i], depth + 1)
                else -> Unit
            }
        }
        walk(el, 0)
        if (title.isBlank()) title = strOf(el, "card_type").ifBlank { "通知" }
        return SysNotice("", 0L, title, body, rows.distinct().take(6), text)
    }

    /** 私信会话列表：最近聊过的人 + 最后一条消息摘要 + 未读数。 */
    suspend fun chatSessions(): List<ChatSession> {
        if (!Session.isLogin) return emptyList()
        val root = Net.json(
            "https://api.vc.bilibili.com/session_svr/v1/session_svr/get_sessions" +
                "?session_type=1&group=0&size=20&build=0&mobi_app=web",
            "https://message.bilibili.com/",
        )
        val list = root.o("data").a("session_list") ?: return emptyList()
        val rows = ArrayList<ChatSession>(list.size)
        val directInfo = HashMap<Long, Pair<String, String>>()
        for (element in list) {
            val o = element as? JsonObject ?: continue
            val mid = o.l("talker_id")
            if (mid <= 0L) continue
            // last_msg 正常是 JSON 字符串，个别版本直接给对象；两种都接住，否则整列只会显示 [消息]
            val lastEl = o["last_msg"]
            val lastRaw = when (lastEl) {
                null -> ""
                is JsonPrimitive -> lastEl.content
                else -> lastEl.toString()
            }
            val preview = chatLastPreview(lastRaw)
            // 会话自带的 account_info 是最稳的一份名字/头像，批量名片接口挂了也还有它
            val acc = o.o("account_info")
            val accName = acc.s("name")
            val accFace = acc.s("face")
            if (accName.isNotBlank() || accFace.isNotBlank()) directInfo[mid] = accName to accFace
            rows.add(
                ChatSession(
                    mid = mid,
                    preview = preview.ifBlank { "[消息]" },
                    time = normSec(o.l("session_ts")),
                    unread = o.i("unread_count"),
                    // 会话里带特别关注标记时挂个小标；接口没这个字段就当普通会话
                    special = o.i("is_special") == 1 || o.i("special") == 1 ||
                        o.i("special_follow") == 1,
                )
            )
        }
        if (rows.isEmpty()) return rows
        // 名字和头像走名片接口，一次批量拿；失败就先用 UID 顶着
        val cards = runCatching {
            val ids = rows.joinToString(",") { it.mid.toString() }
            Net.json(
                "https://api.vc.bilibili.com/account/v1/user/cards?uids=$ids&build=0&mobi_app=web",
                "https://message.bilibili.com/",
            ).a("data")
        }.getOrNull()
        val info = HashMap<Long, Pair<String, String>>(directInfo)
        if (cards != null) {
            for (element in cards) {
                val c = element as? JsonObject ?: continue
                val id = c.l("mid")
                val pair = c.s("name") to c.s("face")
                val old = info[id]
                info[id] = when {
                    old == null -> pair
                    old.first.isBlank() -> pair.first to old.second
                    old.second.isBlank() -> old.first to pair.second
                    else -> old
                }
            }
        }
        // 批量名片接口经常整个回空（要登录 + 时不时被风控），一挂全部会话就只剩「用户123456」。
        // 缺名字/头像的逐个补：这张单卡接口匿名也能拿到，结果再进缓存，下次刷新秒出
        val missing = rows.map { it.mid }.filter { mid ->
            val hit = info[mid]
            hit == null || hit.first.isBlank() || hit.second.isBlank()
        }.distinct()
        if (missing.isNotEmpty()) {
            val filled = coroutineScope {
                val out = ArrayList<Pair<Long, Pair<String, String>?>>()
                for (chunk in missing.chunked(4)) {
                    val defs = chunk.map { mid -> async { mid to userCardOf(mid) } }
                    out.addAll(defs.awaitAll())
                }
                out
            }
            for ((mid, pair) in filled) {
                if (pair == null) continue
                val old = info[mid]
                info[mid] = if (old == null || old.first.isBlank()) {
                    pair
                } else {
                    old.first to pair.second
                }
            }
        }
        return rows.map { row ->
            val (name, face) = info[row.mid] ?: ("" to "")
            row.copy(name = name.ifBlank { "用户${row.mid}" }, face = face)
        }.sortedByDescending { it.time }
    }

    /** uid → (昵称, 头像)；单卡接口匿名可用，内存里留一份，别每次刷新都重打一遍 */
    private val cardCache = HashMap<Long, Pair<String, String>>()

    private suspend fun userCardOf(mid: Long): Pair<String, String>? {
        if (mid <= 0L) return null
        cardCache[mid]?.let { if (it.first.isNotBlank()) return it }
        val card = runCatching {
            Net.json(
                "https://api.bilibili.com/x/web-interface/card?mid=$mid",
                "https://space.bilibili.com/$mid",
            ).o("data").o("card")
        }.getOrNull() ?: return null
        val name = card.s("name")
        val face = card.s("face")
        if (name.isBlank() && face.isBlank()) return null
        val pair = name to face
        cardCache[mid] = pair
        return pair
    }

    private fun chatSessionPreview(raw: String): String {
        val t = raw.trim()
        if (t.startsWith("[")) return chatSystemText(t).orEmpty()
        return t
    }

    /**
     * 私信最后一条的摘要：文本直接给正文；图片/表情/撤回/分享按类型给个占位。
     * 老写法只认 {"content":"..."} 一种，content 是纯文本或转义坏掉时就整列退成「[消息]」，
     * 这里把三种情况都兜住，聊天列表才看得到真正的最新一条。
     */
    private fun chatLastPreview(raw: String): String {
        if (raw.isBlank()) return ""
        val msg = runCatching { org.json.JSONObject(raw) }.getOrNull() ?: return ""
        val type = msg.optInt("msg_type", 1)
        val contentRaw = msg.optString("content").trim()
        val text = extractChatText(contentRaw)
        val contentObj = runCatching { org.json.JSONObject(contentRaw) }.getOrNull()
        val title = contentObj?.optString("title").orEmpty()
            .ifBlank { msg.optString("title") }
            .trim()
        val out = when {
            text.isNotBlank() -> text
            type == 2 -> "[图片]"
            type == 6 -> "[表情]"
            type == 5 || type == 7 -> "撤回了一条消息"
            title.isNotBlank() -> "[分享] $title"
            contentRaw.isNotBlank() && !contentRaw.startsWith("{") -> contentRaw
            else -> ""
        }
        return out.replace("\n", " ").replace("\r", " ").trim()
    }

    /**
     * 从 content 里掏出真正的那句话：不同版本的私信把正文塞在 content / text / msg / message，
     * 外层有时还是 JSON 字符串套一层，所以往下递归两层。
     */
    private fun extractChatText(raw: String, depth: Int = 0): String {
        if (raw.isBlank() || depth > 2) return ""
        if (!raw.startsWith("{")) return raw.trim().let { if (it == "null") "" else it }
        val o = runCatching { org.json.JSONObject(raw) }.getOrNull()
        if (o == null) {
            val m = Regex("\"content\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"").find(raw) ?: return ""
            return m.groupValues[1]
                .replace("\\n", " ")
                .replace("\\t", " ")
                .replace("\\\"", "\"")
                .trim()
        }
        for (key in listOf("content", "text", "msg", "message")) {
            val v = o.opt(key)
            val t = when (v) {
                is String -> extractChatText(v, depth + 1)
                is org.json.JSONObject -> extractChatText(v.toString(), depth + 1)
                else -> ""
            }
            if (t.isNotBlank()) return t
        }
        return ""
    }

    /* ---------------- 扫码登录 ---------------- */

    data class QrCode(val url: String = "", val key: String = "")

    suspend fun qrGenerate(): QrCode {
        val root = Net.json(
            "https://passport.bilibili.com/x/passport-login/web/qrcode/generate",
            "https://passport.bilibili.com/"
        )
        val data = root.o("data") ?: return QrCode()
        return QrCode(data.s("url"), data.s("qrcode_key"))
    }

    data class QrPollResult(val code: Int = 0, val message: String = "", val verified: Boolean = false)

    /** code: 0 成功 / 86101 未扫码 / 86090 已扫码待确认 / 86038 过期 */
    suspend fun qrPoll(key: String): QrPollResult {
        val (root, cookies, statusPair) = Net.jsonNoRedirect(
            "https://passport.bilibili.com/x/passport-login/web/qrcode/poll?qrcode_key=$key&source=main-fe-header",
            "https://passport.bilibili.com/"
        )
        val data = root.o("data")

        // 302 到 crossDomain：登录 Cookie 直接在跳转响应的 Set-Cookie / Location 里
        if (root == null) {
            if (statusPair.first in 300..399) {
                val ok = applyLogin(cookies, statusPair.second)
                return QrPollResult(if (ok) 0 else -1, "", ok)
            }
            return QrPollResult(-1, "网络请求失败，请重试")
        }
        if (data == null) return QrPollResult(-1, "登录响应异常，请重试")

        val inner = data.i("code")
        val outer = root.i("code")
        if (inner != 0) return QrPollResult(inner, data.s("message"))
        if (outer != 0) return QrPollResult(outer, data.s("message"))

        val ok = applyLogin(cookies, data.s("url"))
        return QrPollResult(0, data.s("message"), ok)
    }

    /**
     * 用 Set-Cookie 响应头 + 回调地址里的 Cookie 落盘登录态，
     * 并以 nav 接口的真实返回为准挑出服务端认可的编码形式。
     */
    private suspend fun applyLogin(headerCookies: List<String>, callbackUrl: String): Boolean {
        val raw = mutableMapOf<String, String>()
        headerCookies.forEach { h -> parseCookiePairs(h).forEach { (k, v) -> raw[k] = v } }
        parseCookiePairs(callbackUrl).forEach { (k, v) -> if (raw[k].orEmpty().isBlank()) raw[k] = v }
        if (raw["SESSDATA"].orEmpty().isBlank()) return false
        val base = Session.snapshot()
        val candidates = listOf(
            base + raw,
            base + raw.mapValues { (_, v) -> decode(v) },
        )
        for (candidate in candidates) {
            Session.restore(candidate)
            if (nav() != null) {
                return true
            }
        }
        Session.restore(base)
        return false
    }

    private fun parseCookiePairs(source: String): Map<String, String> {
        val out = mutableMapOf<String, String>()
        if (source.isBlank()) return out
        val query = if (source.contains('?')) source.substringAfter('?') else source
        query.split('&').forEach { kv ->
            val p = kv.split('=', limit = 2)
            if (p.size != 2) return@forEach
            val key = p[0].trim()
            if (key !in COOKIE_KEYS) return@forEach
            var value = p[1].substringBefore(';').trim().trim('"')
            if (key == "SESSDATA" || key == "bili_jct" || key == "DedeUserID" || key == "sid") {
                // 回调地址里 cookie 可能被整体 URL 编码过一次，这里只处理一层
                value = value.replace(" ", "+")
            }
            if (value.isNotBlank()) out[key] = value
        }
        return out
    }

    /* ---------------- 评论点赞 ---------------- */

    suspend fun likeReply(aid: Long, rpid: Long, like: Boolean): Boolean =
        likeCommentOf(1, aid.toString(), rpid, like, "https://www.bilibili.com/video/")

    /** 通用评论点赞：type 1=视频，17=动态。 */
    suspend fun likeCommentOf(
        type: Int,
        oid: String,
        rpid: Long,
        like: Boolean,
        referer: String = "https://www.bilibili.com/",
    ): Boolean {
        if (!Session.isLogin || oid.isBlank() || rpid <= 0L) return false
        val root = Net.post(
            "https://api.bilibili.com/x/v2/reply/action",
            mapOf(
                "oid" to oid,
                "type" to type.toString(),
                "rpid" to rpid.toString(),
                "action" to if (like) "1" else "0",
                "csrf" to Session.csrf,
            ),
            referer,
        )
        return root?.l("code") == 0L
    }

    /* ---------------- 发弹幕 ---------------- */

    suspend fun sendDanmaku(
        bvid: String,
        cid: Long,
        msg: String,
        progressMs: Long,
    ): Pair<Boolean, String> {
        if (!Session.isLogin) return false to "请先登录后再发弹幕"
        if (cid <= 0L) return false to "视频信息还没加载好"
        if (msg.isBlank()) return false to "弹幕内容不能为空"
        val root = Net.post(
            "https://api.bilibili.com/x/v2/dm/post",
            mapOf(
                "type" to "1",
                "oid" to cid.toString(),
                "msg" to msg,
                "bvid" to bvid,
                "progress" to progressMs.coerceAtLeast(0L).toString(),
                "mode" to "1",
                "fontsize" to "25",
                "color" to "16777215",
                "pool" to "0",
                "csrf" to Session.csrf,
            ),
            "https://www.bilibili.com/video/$bvid/",
        )
        val code = root?.l("code") ?: -1L
        val message = root.s("message").ifBlank { if (code == 0L) "ok" else "发送失败（$code）" }
        return (code == 0L) to message
    }

    /* ---------------- 云端播放进度 ---------------- */

    /** 把当前进度上报到服务端，换设备登录也能接着看。 */
    suspend fun reportProgress(aid: Long, cid: Long, seconds: Long): Boolean {
        if (!Session.isLogin || aid <= 0L || cid <= 0L || seconds <= 0L) return false
        val root = Net.post(
            "https://api.bilibili.com/x/v2/history/report",
            mapOf(
                "aid" to aid.toString(),
                "cid" to cid.toString(),
                "progress" to seconds.toString(),
                "type" to "3",
                "sub_type" to "0",
                "platform" to "web",
                "csrf" to Session.csrf,
            ),
        )
        return root?.l("code") == 0L
    }

    /* ---------------- 消息中心 ---------------- */

    data class MsgPage(
        val items: List<MsgItem> = emptyList(),
        val id: Long = 0L,
        val end: Boolean = true,
        /** 「收到的赞」翻页要同时带 id 和 like_time，官方网页是这么翻的 */
        val likeTime: Long = 0L,
    )

    private fun msgTime(obj: JsonObject): Long {
        obj.l("timestamp").takeIf { it > 0L }?.let { return it }
        obj.l("at_time").takeIf { it > 0L }?.let { return it }
        obj.l("like_time").takeIf { it > 0L }?.let { return it }
        val text = obj.s("time")
        if (text.isNotBlank()) {
            val formats = listOf("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm", "yyyy-MM-dd")
            formats.forEach { pattern ->
                runCatching {
                    val date = java.text.SimpleDateFormat(pattern, java.util.Locale.US)
                        .parse(text.replace('T', ' ').substringBefore('.'))
                    if (date != null) return date.time / 1000
                }
            }
        }
        return 0L
    }

    private fun msgFrom(obj: JsonObject, kind: String): MsgItem {
        // 「收到的赞」是 users 数组（可能多人一起赞），回复/at 是单个 user
        val users = obj.a("users")
        val user = obj.o("user") ?: (users?.firstOrNull() as? JsonObject)
        val item = obj.o("item")
        // 有的版本把 reply 塞在 item 里，两处都看一眼
        val reply = obj.o("reply") ?: item.o("reply")
        val uri = item.s("uri")
        val bvid = Regex("BV[0-9A-Za-z]{10}").find(uri)?.value.orEmpty()
        // 要定位的那条评论：uri 里的 #reply123 / comment_root_id，再退到 item.source_id / reply.rpid
        val rpid = Regex("#reply(\\d+)").find(uri)?.groupValues?.get(1)?.toLongOrNull()
            ?: Regex("reply_id=(\\d+)").find(uri)?.groupValues?.get(1)?.toLongOrNull()
            ?: item.l("source_id").takeIf { it > 0L }
            ?: reply.l("rpid").takeIf { it > 0L }
            ?: reply.l("id").takeIf { it > 0L }
            ?: 0L
        // 一楼：uri 的 comment_root_id，退到 item.root_id / reply.root；根楼自己也算一楼
        val rootId = Regex("comment_root_id=(\\d+)").find(uri)?.groupValues?.get(1)?.toLongOrNull()
            ?: item.l("root_id").takeIf { it > 0L }
            ?: reply.l("root").takeIf { it > 0L }
            ?: reply.l("root_id").takeIf { it > 0L }
            ?: 0L
        val cover = item.s("cover").ifBlank { item.s("image") }
            .ifBlank { item.a("covers")?.firstOrNull().raw() }
        val content = when {
            reply.s("content").isNotBlank() -> reply.s("content")
            item.s("source_content").isNotBlank() -> item.s("source_content")
            item.s("target_reply_content").isNotBlank() -> item.s("target_reply_content")
            else -> ""
        }
        return MsgItem(
            id = obj.l("id"),
            uname = user.s("nickname"),
            avatar = img(user.s("avatar")),
            mid = user.l("mid"),
            title = item.s("title"),
            content = content,
            time = msgTime(obj),
            bvid = bvid,
            uri = uri,
            counts = obj.l("counts").takeIf { it > 0L } ?: (users?.size?.toLong() ?: 0L),
            cover = img(cover),
            rpid = rpid,
            rootId = rootId,
        )
    }

    /** kind: reply 回复我的 / at 提到我的 / like 收到的赞 */
    /** 官方「收到的赞」一页最多 20 条，翻页要同时带 id 和 like_time */
    private suspend fun likeFeed(id: Long, likeTime: Long): MsgPage {
        val tail = buildString {
            if (id > 0L) append("&id=$id")
            if (likeTime > 0L) append("&like_time=$likeTime")
        }
        val url = "https://api.bilibili.com/x/msgfeed/like?platform=web&build=0&mobi_app=web$tail"
        val root = runCatching { Net.json(url, REFERER) }.getOrNull()
        if (root == null) {
            com.lihuan.bili.data.DebugLog.log("MSGFEED", "like 无响应")
            return MsgPage()
        }
        val data = root.o("data")
        if (root.l("code") != 0L || data == null) {
            com.lihuan.bili.data.DebugLog.log("MSGFEED", "like code=${root.l("code")} data=${data != null}")
            return MsgPage()
        }
        // 结构和回复那一路不一样：data.latest.items 是没看过的新赞，data.total.items 是全部赞，
        // 分页光标在 data.total.cursor（id + time + is_end）。以前只认 data.items，所以 code=0 却整页空。
        val latest = data.o("latest").a("items") ?: emptyList()
        val total = data.o("total")
        val rest = total.a("items") ?: emptyList()
        val cursor = total.o("cursor")
        com.lihuan.bili.data.DebugLog.log(
            "MSGFEED",
            "like code=0 latest=${latest.size} total=${rest.size} end=${cursor.b("is_end")}",
        )
        val out = ArrayList<MsgItem>(latest.size + rest.size)
        val seen = HashSet<Long>()
        var fake = 0L
        for (group in listOf(latest, rest)) {
            for (element in group) {
                val obj = element as? JsonObject ?: continue
                val one = runCatching { msgFrom(obj, "like") }.getOrNull() ?: continue
                if (!seen.add(one.id)) continue
                if (one.id <= 0L) {
                    fake -= 1
                    out.add(one.copy(id = fake))
                } else {
                    out.add(one)
                }
            }
        }
        return MsgPage(
            items = out,
            id = cursor.l("id"),
            end = cursor.b("is_end") || out.isEmpty(),
            likeTime = cursor.l("time"),
        )
    }

    /** kind: reply 回复我的 / at 提到我的 / like 收到的赞 */
    suspend fun msgFeed(kind: String, id: Long = 0L, likeTime: Long = 0L): MsgPage {
        if (!Session.isLogin) return MsgPage()
        if (kind == "like") return likeFeed(id, likeTime)
        val path = when (kind) {
            "at" -> "at"
            else -> "reply"
        }
        // 首屏不带 id：老写法固定带 id=0，服务端当成「第 0 条之后」直接给空列表
        val tail = if (id > 0L) "&id=$id" else ""
        val base = "https://api.bilibili.com/x/msgfeed/$path?platform=web&mobi_app=web&build=0$tail"
        val root = runCatching { Net.json(base, REFERER) }.getOrNull()
        if (root == null) {
            com.lihuan.bili.data.DebugLog.log("MSGFEED", "$path 无响应")
            return MsgPage()
        }
        val code = root.l("code")
        val data = root.o("data")
        val array = data.a("items")
        com.lihuan.bili.data.DebugLog.log("MSGFEED", "$path code=$code items=${array?.size ?: -1}")
        if (code != 0L || data == null || array == null) return MsgPage()
        val out = ArrayList<MsgItem>(array.size)
        for ((index, element) in array.withIndex()) {
            val obj = element as? JsonObject ?: continue
            // 单条解析炸了别把整页拖空
            val one = runCatching { msgFrom(obj, path) }.getOrNull() ?: continue
            out.add(if (one.id > 0L) one else one.copy(id = -(index + 1).toLong()))
        }
        val cursor = data.o("cursor")
        return MsgPage(items = out, id = cursor.l("id"), end = cursor.b("is_end"))
    }

    suspend fun msgUnread(): MsgUnread {
        if (!Session.isLogin) return MsgUnread()
        val data = Net.json("https://api.bilibili.com/x/msgfeed/unread?platform=web", REFERER).o("data")
            ?: return MsgUnread()
        return MsgUnread(
            reply = data.i("reply"),
            at = data.i("at"),
            like = data.i("like"),
            sys = data.i("sys_msg"),
        )
    }

    /* ---------------- 关注 / 粉丝列表 ---------------- */

    /** kind: following 关注 / fans 粉丝。返回列表与总数。 */
    /** 关注分组列表（特别关注 / 自定义分组 / 未分组）。 */
    suspend fun relationTags(mid: Long): List<RelationTag> {
        if (!Session.isLogin || mid <= 0L) return emptyList()
        val root = Net.json(
            "https://api.bilibili.com/x/relation/tags",
            "https://space.bilibili.com/$mid/relation/follow",
        )
        val dataObj = root.o("data")
        val list = dataObj?.a("list") ?: dataObj?.a("tags") ?: root.a("data") ?: return emptyList()
        val out = ArrayList<RelationTag>()
        for (element in list) {
            val obj = element as? JsonObject ?: continue
            out.add(
                RelationTag(
                    tagId = obj.l("tagid"),
                    name = obj.s("name"),
                    count = obj.l("count"),
                )
            )
        }
        return out
    }

    suspend fun relations(
        mid: Long,
        kind: String,
        pn: Int,
        tagId: Long = -1L,
    ): Pair<List<RelationUser>, Long> {
        if (!Session.isLogin || mid <= 0L) return emptyList<RelationUser>() to 0L
        val root = if (kind == "fans") {
            Net.json(
                "https://api.bilibili.com/x/relation/followers?vmid=$mid&pn=$pn&ps=20&order=desc" +
                    "&order_type=attention&jsonp=jsonp",
                "https://space.bilibili.com/$mid/relation/fans",
            )
        } else if (tagId != -1L) {
            Net.json(
                "https://api.bilibili.com/x/relation/tag?tagid=$tagId&vmid=$mid&pn=$pn&ps=20" +
                    "&order_type=attention",
                "https://space.bilibili.com/$mid/relation/follow",
            )
        } else {
            Net.json(
                "https://api.bilibili.com/x/relation/followings?vmid=$mid&pn=$pn&ps=20&order=desc" +
                    "&order_type=attention&jsonp=jsonp",
                "https://space.bilibili.com/$mid/relation/follow",
            )
        }
        val data = root.o("data")
        val total = data?.l("total") ?: 0L
        // 分组用户接口的 data 直接是数组；关注/粉丝接口 data 为对象、内含 list
        val array = data?.a("list") ?: root.a("data") ?: return emptyList<RelationUser>() to total
        val out = ArrayList<RelationUser>(array.size)
        for (element in array) {
            val obj = element as? JsonObject ?: continue
            val id = obj.l("mid")
            if (id <= 0L) continue
            out.add(
                RelationUser(
                    mid = id,
                    name = obj.s("uname"),
                    face = img(obj.s("face")),
                    sign = obj.s("sign"),
                    fans = obj.l("fans"),
                )
            )
        }
        return out to total
    }

    /** 新增粉丝：粉丝列表按关注时间倒序，带上关注时间与是否已互关。 */
    suspend fun newFans(pn: Int = 1): Pair<List<FanItem>, Long> {
        if (!Session.isLogin || Session.mid <= 0L) return emptyList<FanItem>() to 0L
        val root = Net.json(
            "https://api.bilibili.com/x/relation/followers?vmid=${Session.mid}" +
                "&pn=$pn&ps=30&order=desc&jsonp=jsonp",
            "https://space.bilibili.com/${Session.mid}/relation/fans",
        )
        val data = root.o("data") ?: return emptyList<FanItem>() to 0L
        val total = data.l("total")
        val array = data.a("list") ?: return emptyList<FanItem>() to total
        val out = ArrayList<FanItem>(array.size)
        for (element in array) {
            val obj = element as? JsonObject ?: continue
            val id = obj.l("mid")
            if (id <= 0L) continue
            val attr = obj.i("attribute")
            out.add(
                FanItem(
                    mid = id,
                    name = obj.s("uname").ifBlank { "用户$id" },
                    face = img(obj.s("face")),
                    time = normSec(obj.l("mtime")),
                    mutual = attr == 2 || attr == 6,
                )
            )
        }
        return out to total
    }
    data class ShortItem(
        val aid: Long,
        val cid: Long,
        val bvid: String,
        val title: String,
        val cover: String,
        val upName: String,
        val duration: Int,
        val plays: String,
        val danmaku: String,
        val url: String,
        val face: String = "",
        val like: Long = 0L,
        val replyCount: Long = 0L,
        val dmCount: Long = 0L,
        val favCount: Long = 0L,
        val shareCount: Long = 0L,
        val pubDate: Long = 0L,
    )

    private fun decode(value: String): String =
        runCatching { java.net.URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)

    private val COOKIE_KEYS = setOf(
        "SESSDATA", "bili_jct", "DedeUserID", "DedeUserID__ckMd5", "sid", "buvid3", "buvid4",
    )
}
/**
 * 首页推荐的时间闸门：只放「最近 N 天」内发布的视频（N 由设置给，0 表示不过滤）。
 * App 推荐流本身不带发布时间，就按 bvid 问一次 view 接口补 pubdate（并发 6 个，结果有缓存）；
 * 问不到发布时间的条目直接丢掉——宁可少一条，也不让超期的老视频混进来。
 */
private object Recent {
    private const val DAY_SEC = 24L * 60 * 60
    private val stamps = java.util.concurrent.ConcurrentHashMap<String, Long>()

    fun note(bvid: String, ts: Long) {
        if (bvid.isBlank() || ts <= 0L) return
        if (stamps.size > 800) stamps.clear()
        stamps[bvid] = ts
    }

    private suspend fun pubOf(bvid: String): Long {
        if (bvid.isBlank()) return 0L
        stamps[bvid]?.let { return it }
        val ts = runCatching {
            val d = Net.json("https://api.bilibili.com/x/web-interface/view?bvid=$bvid", "https://www.bilibili.com/").o("data")
            d.l("pubdate").takeIf { it > 0L } ?: d.l("ctime")
        }.getOrDefault(0L)
        if (ts > 0L) {
            if (stamps.size > 800) stamps.clear()
            stamps[bvid] = ts
        }
        return ts
    }

    suspend fun recent(list: List<VideoItem>, days: Int): List<VideoItem> {
        if (list.isEmpty()) return list
        val window = days.coerceIn(1, 3650) * DAY_SEC
        val cutoff = System.currentTimeMillis() / 1000L - window
        val known = HashMap<String, Long>()
        val missing = list.filter { it.pubDate <= 0L && it.bvid.isNotBlank() }.map { it.bvid }.distinct()
        missing.chunked(6).forEach { chunk ->
            coroutineScope { chunk.map { bv -> async { bv to pubOf(bv) } }.awaitAll() }
                .forEach { (bv, ts) -> if (ts > 0L) known[bv] = ts }
        }
        val kept = list.filter { item ->
            val ts = if (item.pubDate > 0L) item.pubDate else (known[item.bvid] ?: 0L)
            ts >= cutoff
        }
        // 整批都超出这个天数（或都问不到时间）：兜底返回原样，免得首页直接空屏
        return if (kept.isEmpty()) list else kept
    }
}
