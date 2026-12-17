package com.lihuan.bili.data

import android.webkit.WebView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * 「我的」三个分区（收藏 / 点赞 / 作品）的全新独立取数层。
 *
 * 设计原则：
 *  1. 每个分区自己维护一套游标（cursor / max_cursor 分开记，原样回传，不再猜/限制数值）；
 *  2. 一次要「接着给多少条」就往后翻到够为止，遇到重复页也会继续推进游标，不会一撞重复就判到底；
 *  3. 接口完全失效时的首次加载才退回官方主页作品墙兜底，平时全部走接口，速度快。
 */
object Dy2MineApi {

    enum class Kind(val label: String, val cacheKey: String) {
        COLLECT("收藏", "dy2:mine3:collect"),
        LIKE("点赞", "dy2:mine3:like"),
        POST("作品", "dy2:mine3:post"),
    }

    /** 一个分区的翻页位置：cursor 与 max_cursor 分开存，哪个被服务端推进就用哪个 */
    data class Anchor(
        val cursor: Long = 0L,
        val maxCursor: Long = 0L,
        val page: Int = 0,
    )

    data class Result(
        val items: List<DouyinApi.Post>,
        val added: Int,
        val anchor: Anchor,
        val hasMore: Boolean,
        val note: String = "",
    )

    private data class RawPage(
        val items: List<DouyinApi.Post>,
        val rawCount: Int,
        val nextCursor: Long,
        val nextMaxCursor: Long,
        val hasMore: Boolean,
        val ok: Boolean,
        val note: String = "",
        /** 命中 Argus / Uifid 设备风控：确定性拦截，短时间内别再换通道/翻页/热身 */
        val blocked: Boolean = false,
    )

    private var secCache: String = ""

    /** 每个分区上一次走官方作品墙兜底的时间（一分钟内不重复兜，省导航开销） */
    private val domCoolAt = HashMap<Kind, Long>()

    /**
     * ★ 25.63.49：Argus 安全插件拦截（403 Signature Not Found / Uifid Not Found）是
     * 确定性的设备风控，不是参数或游标问题。命中后按分区冷却 30 秒，期间不再
     * xhrPost/xhrGet/fetch 三连、不再热身导航、不再 DOM 滚墙 —— 旧逻辑会在十几秒内
     * 对三个分区刷几十次 403，UI 一直 busy 转圈，还白白耗流量。
     */
    private val blockedUntil = HashMap<Kind, Long>()

    /** 命中一次 Argus 后的自动冷却时长；用户手动刷新可立即解除 */
    private const val BLOCK_COOL_MS = 30_000L

    /** 手动刷新时调用，立刻解除该分区的风控冷却 */
    fun clearBlock(kind: Kind) {
        blockedUntil.remove(kind)
    }

    private fun isBlockedText(t: String?): Boolean {
        if (t.isNullOrBlank()) return false
        return t.contains("ArgusSecurityPlugin", ignoreCase = true) ||
            t.contains("Uifid Not Found", ignoreCase = true) ||
            t.contains("Signature Not Found", ignoreCase = true)
    }

    /** 记住自己的 sec_uid（点赞 / 作品接口必须带） */
    private suspend fun selfSec(w: WebView): String {
        if (secCache.isNotBlank()) return secCache
        val fromApi = runCatching { Dy2Api.me()?.secUid.orEmpty() }.getOrDefault("")
        if (fromApi.isNotBlank()) {
            secCache = fromApi
            return fromApi
        }
        val forced = runCatching { Dy2Api.me(force = true)?.secUid.orEmpty() }.getOrDefault("")
        if (forced.isNotBlank()) {
            secCache = forced
            return forced
        }
        // 走页面 XHR 问一次资料（老接口验证过这条路通）
        val viaXhr = runCatching {
            val p = Dy2Api.newBaseParams().toMutableMap()
            val t = DouyinSign.msToken(w)
            if (t.isNotBlank()) p["msToken"] = t
            val text = DouyinSign.xhr(w, "/aweme/v1/web/user/profile/self/", p, 8_000)
            runCatching { JSONObject(text ?: "") }.getOrNull()
                ?.optJSONObject("user")?.optString("sec_uid").orEmpty()
        }.getOrDefault("")
        if (viaXhr.isNotBlank()) {
            secCache = viaXhr
            return viaXhr
        }
        // 从页面 HTML / localStorage 里兜底抠一次
        val raw = runCatching {
            DouyinSign.unquote(
                DouyinSign.eval(
                    w,
                    "(function(){try{var h=document.documentElement.innerHTML;" +
                        "var m=h.match(/sec_uid[^A-Za-z0-9_-]{1,8}(MS4wLjABAAAA[^\"'\\\\s]{20,})/);" +
                        "if(m)return m[1];var s=localStorage.getItem('userInfo')||'';" +
                        "if(s){var j=JSON.parse(s);if(j&&j.sec_uid)return j.sec_uid}" +
                        "return ''}catch(e){return ''}})()",
                ),
            )
        }.getOrDefault("")
        val clean = raw.trim().trim('"').replace("\\", "")
        if (clean.isNotBlank()) secCache = clean
        return clean
    }

    private suspend fun buildParams(w: WebView): LinkedHashMap<String, String> {
        val p = Dy2Api.newBaseParams()
        runCatching {
            val ms = DouyinSign.msToken(w)
            if (ms.isNotBlank()) p["msToken"] = ms
            val fp = DouyinSign.verifyFp(w)
            if (fp.isNotBlank()) {
                p["verifyFp"] = fp
                p["fp"] = fp
            }
            val wid = DouyinSign.webId(w)
            if (wid.isNotBlank()) p["webid"] = wid
            val uf = DouyinSign.uifid(w)
            if (uf.isNotBlank()) p["uifid"] = uf
        }
        return p
    }

    /** 拉一页原始数据 */
    private suspend fun fetchPage(kind: Kind, anchor: Anchor, count: Int): RawPage {
        val w = Dy2Api.web
            ?: return RawPage(emptyList(), 0, anchor.cursor, anchor.maxCursor, false, false, "取数页没起来")
        val cur = anchor.cursor.coerceAtLeast(0L)
        // ★ 25.63.15：指针参数按接口各叫各的名字 ——
        //   收藏 listcollection 吃 cursor；点赞 favorite/list 只吃 max_cursor，
        //   多塞一个 cursor 它直接回「参数不合法」（日志实证），favorite/ 则永远回空列表。
        //   指针本身统一记在 anchor.cursor 里（服务端给什么就回什么，见 parsePage）。
        val ms = runCatching { DouyinSign.msToken(w) }.getOrDefault("")
        val fp = runCatching { DouyinSign.verifyFp(w) }.getOrDefault("")
        val sec = if (kind == Kind.COLLECT) "" else selfSec(w)
        if (kind != Kind.COLLECT && sec.isBlank()) {
            return RawPage(emptyList(), 0, cur, cur, false, false, "没取到账号信息")
        }
        // ★ 25.63.29：作品走「UP 空间」那条已经验证能通的 userPosts（参数集更干净：
        //   不带 uifid/webid/fp，带 locate_query/show_live_replay_strategy，版本号 29.1.0）。
        //   日志实证：Dy2MineApi 拼的 aweme/post 参数集会被 Argus 判「Sign Invalid」403，
        //   而 userPosts 在 UP 空间里一直有数据；自己的作品同样按 sec_uid 拉。
        if (kind == Kind.POST) {
            val flow = runCatching { Dy2Api.userPosts(sec, cur, count.coerceAtLeast(12)) }.getOrNull()
            if (flow != null && flow.list.isNotEmpty()) {
                val next = if (flow.cursor > cur) flow.cursor else cur + flow.list.size
                DebugLog.log("MINE", "作品 userPosts 解析=${flow.list.size} cursor=$cur->$next more=${flow.hasMore}")
                return RawPage(
                    items = flow.list,
                    rawCount = flow.list.size,
                    nextCursor = next,
                    nextMaxCursor = next,
                    hasMore = flow.hasMore,
                    ok = true,
                    note = "",
                )
            }
            DebugLog.log("MINE", "作品 userPosts 空手（cursor=$cur），继续旧通道")
        }

        val paths: List<String> = when (kind) {
            Kind.COLLECT -> listOf(
                "/aweme/v1/web/aweme/listcollection/",
                "/aweme/v1/web/collect/list/",
            )
            Kind.LIKE -> listOf(
                // ★ 25.63.19：curl 实证 favorite/list 参数校验能过（回 status=8 未登录），
                //   排第一；aweme/favorite/list 被 Argus 拦（Signature Not Found）排后面
                "/aweme/v1/web/favorite/list/",
                "/aweme/v1/web/aweme/favorite/list/",
                "/aweme/v1/web/aweme/favorite/",
            )
            Kind.POST -> listOf("/aweme/v1/web/aweme/post/")
        }

        val ptrName = if (kind == Kind.COLLECT) "cursor" else "max_cursor"
        // ★ 25.63.19：点赞接口的参数要「干净」。curl 实证：favorite/list 只带
        //   基础参数 + count + max_cursor（+ sec_user_id）就能过参数校验
        //   （未登录时回 status=8「用户未登录」）；App 以前把 uifid/webid/fp 全塞进去，
        //   服务端反而回 status=5「参数不合法」。所以点赞只带必要项。
        val clean = kind == Kind.LIKE
        // 老版本验证过的表单体：只带必要参数，POST 时 query 留空（塞满 query 反而会被网关拦）
        val rawBody = buildString {
            append("count=").append(count)
            append('&').append(ptrName).append('=').append(cur)
            if (ms.isNotBlank()) append("&msToken=").append(ms)
            if (!clean && fp.isNotBlank()) {
                append("&verifyFp=").append(fp)
                append("&fp=").append(fp)
            }
            if (sec.isNotBlank()) append("&sec_user_id=").append(sec)
        }
        val query = Dy2Api.newBaseParams().apply {
            put("count", count.toString())
            put(ptrName, cur.toString())
            if (ms.isNotBlank()) put("msToken", ms)
            if (!clean && fp.isNotBlank()) { put("verifyFp", fp); put("fp", fp) }
            if (sec.isNotBlank()) put("sec_user_id", sec)
            if (!clean) {
                runCatching { DouyinSign.uifid(w) }.getOrNull()?.takeIf { it.isNotBlank() }?.let {
                    put("uifid", it)
                }
                runCatching { DouyinSign.webId(w) }.getOrNull()?.takeIf { it.isNotBlank() }?.let {
                    put("webid", it)
                }
            }
            if (kind == Kind.POST) {
                put("from_user_page", "1")
                put("publish_video_strategy_type", "2")
            }
        }

        var lastNote = ""
        suspend fun accept(text: String?, how: String, path: String): RawPage? {
            if (text.isNullOrBlank()) {
                lastNote = "接口没返回"
                return null
            }
            // 风控拦截：立刻熔断本分区本轮所有剩余通道/路径，交给 loadMore 走冷却，
            // 不再把 xhrPost/xhrGet/fetch × 多个 path 全打一遍。
            if (isBlockedText(text)) {
                blockedUntil[kind] =
                    android.os.SystemClock.elapsedRealtime() + BLOCK_COOL_MS
                lastNote = "抖音安全验证拦截，已显示本机缓存"
                DebugLog.log(
                    "MINE",
                    "${kind.label} 命中 Argus 风控，熔断 ${BLOCK_COOL_MS / 1000}s " +
                        "$path via $how ${text.take(48).replace("\n", " ")}",
                )
                return RawPage(
                    items = emptyList(),
                    rawCount = 0,
                    nextCursor = cur,
                    nextMaxCursor = cur,
                    hasMore = false,
                    ok = false,
                    note = lastNote,
                    blocked = true,
                )
            }
            val page = parsePage(text, anchor, kind)
            if (page.ok) {
                DebugLog.log("MINE", "${kind.label} $path via $how 解析=${page.items.size}")
                return page
            }
            lastNote = page.note.ifBlank { "解析失败" }
            DebugLog.log("MINE", "${kind.label} $path via $how 失败 ${lastNote} 头=${text.take(60).replace("\n", " ")}")
            return null
        }

        for (path in paths) {
            // ① 页面 XHR POST（收藏：body 表单最稳；点赞 favorite/list 只认 query，
            //    body 里带参数它读不到 → 回「用户未登录」，所以参数放进 URL）
            if (kind != Kind.POST) {
                val t = if (kind == Kind.LIKE) {
                    // ★ 25.63.18：点赞必须带 a_bogus 签名（日志实证：不签就回
                    //   「Signature Not Found」）。参数同时放 URL 和表单体 —— favorite/list
                    //   只读 URL 参数，签名 SDK 按表单体算，两头都顾上。
                    runCatching {
                        DouyinSign.xhrPost(w, path, query, rawBody, 9_000, signBody = true)
                    }.getOrNull()
                } else {
                    runCatching { DouyinSign.xhrPost(w, path, emptyMap(), rawBody, 9_000) }.getOrNull()
                }
                accept(t, "xhrPost", path)?.let { return it }
            }
            // ② 页面 XHR GET（query 带全参数）
            val g = runCatching { DouyinSign.xhr(w, path, query, 9_000) }.getOrNull()
            val gp = accept(g, "xhrGet", path)
            if (gp != null) return gp
            // ③ 签名 fetchText 通道（GET/POST 各一次）
            val f = Dy2Api.newFetch(
                path,
                query,
                if (kind == Kind.POST) "GET" else "POST",
                if (kind == Kind.POST) "" else rawBody,
                12_000,
                "我的${kind.label}",
            )
            val fp2 = accept(f, "fetch", path)
            if (fp2 != null) return fp2
        }
        return RawPage(
            items = emptyList(),
            rawCount = 0,
            nextCursor = cur,
            nextMaxCursor = cur,
            hasMore = false,
            ok = false,
            note = lastNote.ifBlank { "没取到" },
        )
    }

    private suspend fun parsePage(body: String, anchor: Anchor, kind: Kind): RawPage {
        val o = runCatching { JSONObject(body) }.getOrNull()
            ?: return RawPage(emptyList(), 0, anchor.cursor, anchor.maxCursor, false, false, "返回不是 JSON")
        val arr: JSONArray? = o.optJSONArray("aweme_list")
            ?: o.optJSONArray("aweme_details")
            ?: (o.opt("data") as? JSONArray)
        if (arr == null) {
            val code = o.opt("status_code")?.toString().orEmpty()
            val msg = o.optString("status_msg").take(24)
            return RawPage(
                emptyList(), 0, anchor.cursor, anchor.maxCursor, false, false,
                "没列表(status=$code $msg)".trim(),
            )
        }
        val items = withContext(Dispatchers.Default) {
            runCatching { DouyinApi.parseList(arr, keepNoPlay = true) }.getOrDefault(emptyList())
        }
        // ★ 空页别再按「1 条」算步进：以前空页 rawCount 兜成 1，
        //   游标每次只挪一格，撞上空页段就是一格格地爬，看着像「翻不动、不全」。
        val rawCount = arr.length()
        val rc = o.optLong("cursor", -1L)
        val rm = o.optLong("max_cursor", -1L)
        var nextC = anchor.cursor
        var nextM = anchor.maxCursor
        if (kind != Kind.POST) {
            // ★ 25.63.15：服务端给的指针原样回传（收藏的 cursor 是时间戳 1.7e9，
            //   点赞 favorite/list 的 max_cursor 是偏移量）。
            //   25.63.13 的「合理性」校验把收藏的时间戳指针当异常拒了，自己按偏移步进 ——
            //   服务端拿到错位指针就回 null 列表，收藏永远停在第一页那几条。
            //   现在只防「指针原地不动」的死循环：不动就按本页条数步进。
            val nextOff = when {
                rc > 0L && rc != anchor.cursor -> rc
                rm > 0L && rm != anchor.cursor -> rm
                else -> anchor.cursor + maxOf(rawCount.toLong(), 10L)
            }
            nextC = nextOff
            nextM = nextOff
        } else {
            val movedC = rc > 0 && rc > anchor.cursor
            val movedM = rm > 0 && rm > anchor.maxCursor
            when {
                movedC && movedM -> {
                    nextC = rc
                    nextM = rm
                }
                movedC -> {
                    nextC = rc
                    if (anchor.maxCursor == 0L || rm <= 0L) nextM = rc
                }
                movedM -> {
                    nextM = rm
                    if (anchor.cursor > 0L && rc > 0L) nextC = rc
                }
                else -> {
                    nextC = anchor.cursor + maxOf(rawCount, 10)
                    nextM = if (anchor.maxCursor > 0L) anchor.maxCursor + rawCount else nextC
                }
            }
        }
        val hasMoreFlag = if (o.has("has_more")) o.optInt("has_more", 0) != 0 else items.isNotEmpty()
        DebugLog.log(
            "MINE",
            "${kind.label} cursor=${anchor.cursor}/${anchor.maxCursor} -> $nextC/$nextM " +
                "raw=$rawCount 解析=${items.size} rc=$rc rm=$rm more=$hasMoreFlag",
        )
        return RawPage(
            items = items,
            rawCount = rawCount,
            nextCursor = nextC,
            nextMaxCursor = nextM,
            hasMore = hasMoreFlag,
            ok = true,
            note = "",
        )
    }

    private fun Anchor.step(n: Int): Anchor {
        val c = cursor + n
        val m = if (maxCursor > 0L) maxCursor + n else c
        return Anchor(c, m, page + 1)
    }

    /**
     * 往后取数据：以 [existing] 为底，至少再补 [want] 条新内容（遇到重复/空页会继续推进游标）。
     * 返回合并后的完整列表和新的翻页位置。
     */
    suspend fun loadMore(
        kind: Kind,
        existing: List<DouyinApi.Post>,
        start: Anchor,
        want: Int = 40,
    ): Result {
        val acc = LinkedHashMap<String, DouyinApi.Post>()
        existing.forEach { if (it.id.isNotBlank()) acc[it.id] = it }
        val before = acc.size
        val target = before + want
        var anchor = start
        var hasMore = true
        var note = ""
        var rounds = 0
        var dupStreak = 0
        var emptyStreak = 0
        var failStreak = 0
        var warmDone = false
        var lastPageOk = false

        while (rounds < 40 && acc.size < target && hasMore) {
            // 冷却中：一个请求都不再发，直接把已有缓存（existing 已在 acc 里）交回 UI
            if ((blockedUntil[kind] ?: 0L) > android.os.SystemClock.elapsedRealtime()) {
                note = "抖音安全验证拦截，正在显示本机缓存，可点右上角刷新重试"
                hasMore = false
                break
            }
            val page = fetchPage(kind, anchor, 20)
            rounds++
            if (!page.ok) {
                note = page.note
                // Argus 风控：不重试、不热身、不挪游标，立刻结束本轮，交给冷却
                if (page.blocked) {
                    hasMore = false
                    break
                }
                // ★ 25.63.16：同一个指针原地重试，别一失败就换指针/收场。
                //   日志实证：收藏接口偶发回空包（aweme_list:null，245 字节），
                //   过一两秒同一个请求就能出 9 条 —— 25.63.15 里连败两次直接 break，
                //   第一屏 9 条后面明明能翻页却停在半截，就是这条短路造成的。
                failStreak++
                if (failStreak < 3) {
                    kotlinx.coroutines.delay(1200)
                    continue
                }
                failStreak = 0
                emptyStreak++
                if (emptyStreak >= 3) break
                // ★ 25.63.17：软拦热身。服务端对新会话的接口调用先回空包（aweme_list:null），
                //   日志实证：让 WebView 以真实用户姿态逛一次官方「我的」页之后，接口立刻放行
                //   —— 上一版 DOM 兜底导航过去后，紧接着的接口调用页页 9 条连翻 6 页。
                //   所以连败一轮就直接热身，不用再等 DOM 兜底白滚 10 屏。
                if (!warmDone) {
                    warmDone = true
                    val ww = Dy2Api.web
                    if (ww != null) {
                        DebugLog.log("MINE", "${kind.label} 接口疑似被软拦，热身导航官方我的页")
                        runCatching {
                            DouyinSign.navigate(ww, "https://www.douyin.com/user/self", 12_000)
                        }
                        kotlinx.coroutines.delay(2_500)
                    }
                }
                // 连续三轮都不行才挪指针试别的位置
                anchor = if (anchor.cursor == 0L && anchor.maxCursor == 0L) {
                    anchor.step(20)
                } else {
                    anchor.copy(cursor = anchor.cursor + 20)
                }
                continue
            }
            failStreak = 0
            lastPageOk = true
            if (page.items.isEmpty()) {
                emptyStreak++
                if (emptyStreak >= 2) {
                    hasMore = false
                    break
                }
                anchor = anchor.step(20)
                continue
            }
            emptyStreak = 0
            var fresh = 0
            page.items.forEach { p ->
                if (p.id.isNotBlank() && acc.putIfAbsent(p.id, p) == null) fresh++
            }
            anchor = Anchor(page.nextCursor, page.nextMaxCursor, anchor.page + 1)
            if (fresh == 0) {
                dupStreak++
                if (dupStreak >= 4) {
                    hasMore = false
                    break
                }
            } else {
                dupStreak = 0
            }
            // 服务端明确说没有更多，且本页也没带来新内容，就可以停了
            if (!page.hasMore && fresh == 0) {
                hasMore = false
                break
            }
        }

        // 接口拿不满就退回官方「我的」作品墙兜底 —— 老版本这套 DOM 滚墙一直能拿到完整列表。
        // ★ 25.63.14 放宽触发：以前只有「一条都没拿到」才走，结果接口回了一页就
        //   撞重复停摆时（收藏只显示几条 / 点赞不全）用户还是拿着半截列表。
        //   现在只要明显少于该有的量（< want），就补一次官方墙，凑完整为止。
        //   一分钟内同一分区只兜一次底，别把导航开销当饭吃。
        val addedNow = acc.size - before
        val domOk = (domCoolAt[kind] ?: 0L) < android.os.SystemClock.elapsedRealtime() - 60_000L
        // 风控冷却中不再导航官方作品墙：那只会再吃一次 Argus 和整页流量
        val blocked = (blockedUntil[kind] ?: 0L) > android.os.SystemClock.elapsedRealtime()
        val needDom = !blocked && domOk && rounds > 0 && (
            acc.isEmpty() ||
                (addedNow == 0 && note.isNotBlank()) ||
                (acc.size < want && !hasMore)
            )
        if (needDom) {
            domCoolAt[kind] = android.os.SystemClock.elapsedRealtime()
            val w = Dy2Api.web
            if (w != null) {
                val kindName = when (kind) {
                    Kind.COLLECT -> DouyinApi.MyKind.COLLECT
                    Kind.LIKE -> DouyinApi.MyKind.LIKE
                    Kind.POST -> DouyinApi.MyKind.POST
                }
                // ★ 25.63.15：目标量提到 +300（上限 600）。以前按 want(40/60) 封顶，
                //   接口废掉全靠官方墙补时，滚到 want 就停 —— 点赞 98 条就是这么来的。
                val domWant = (acc.size + 300).coerceAtMost(600)
                val dom = runCatching {
                    DouyinApi.myListDom(w, kindName, domWant) { grow ->
                        if (grow.isNotEmpty()) {
                            grow.forEach { if (it.id.isNotBlank()) acc.putIfAbsent(it.id, it) }
                        }
                    }
                }.getOrDefault(emptyList())
                if (dom.isNotEmpty()) {
                    val old = acc.size
                    dom.forEach { if (it.id.isNotBlank()) acc.putIfAbsent(it.id, it) }
                    hasMore = false
                    note = ""
                    DebugLog.log("MINE", "${kind.label} 接口不足，官方作品墙兜底 $old -> ${acc.size} 条")
                }
                runCatching { Dy2Api.backToFeed() }
            }
        }

        val added = acc.size - before
        if (acc.isNotEmpty() && note.isNotBlank() && added > 0) note = ""
        DebugLog.log(
            "MINE",
            "${kind.label} 本轮 +$added 总=${acc.size} rounds=$rounds more=$hasMore note=$note",
        )
        saveAnchor(kind, anchor, hasMore)
        return Result(
            items = acc.values.toList(),
            added = added,
            anchor = anchor,
            hasMore = hasMore,
            note = note,
        )
    }

    // ── 游标落盘：进程重启后从上次停下的位置继续，不再靠「缓存条数」猜偏移 ──
    private fun prefs() = runCatching {
        com.lihuan.bili.player.PlayerHolder.appContext
            .getSharedPreferences("dy2_mine_anchor", android.content.Context.MODE_PRIVATE)
    }.getOrNull()

    fun savedAnchor(kind: Kind): Anchor? = runCatching {
        val sp = prefs() ?: return null
        val raw = sp.getString(kind.name, "") ?: return null
        if (raw.isBlank()) return null
        val a = raw.split(",")
        Anchor(
            cursor = a.getOrNull(0)?.toLongOrNull() ?: 0L,
            maxCursor = a.getOrNull(1)?.toLongOrNull() ?: 0L,
            page = a.getOrNull(2)?.toIntOrNull() ?: 0,
        )
    }.getOrNull()

    private fun saveAnchor(kind: Kind, anchor: Anchor, hasMore: Boolean) {
        runCatching {
            prefs()?.edit()?.putString(
                kind.name,
                "${anchor.cursor},${anchor.maxCursor},${anchor.page},${if (hasMore) 1 else 0}",
            )?.apply()
        }
    }

    fun clearAnchor(kind: Kind) {
        runCatching { prefs()?.edit()?.remove(kind.name)?.apply() }
    }

    fun forgetSec() {
        secCache = ""
    }
}
