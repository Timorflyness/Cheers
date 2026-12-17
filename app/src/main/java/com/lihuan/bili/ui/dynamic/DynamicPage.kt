package com.lihuan.bili.ui.dynamic

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.DynamicFeed
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lihuan.bili.data.BiliApi
import com.lihuan.bili.data.DynamicEntry
import com.lihuan.bili.data.FrequentUps
import com.lihuan.bili.data.Reply
import com.lihuan.bili.data.Session
import com.lihuan.bili.ui.components.AppIcon
import com.lihuan.bili.ui.components.FeedImage
import com.lihuan.bili.ui.components.Haptics
import com.lihuan.bili.ui.components.RefreshBox
import com.lihuan.bili.ui.components.formatCount
import com.lihuan.bili.ui.components.formatDate
import com.lihuan.bili.ui.components.formatDateTime
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import com.lihuan.bili.ui.video.CommentPictures
import com.lihuan.bili.ui.video.CommentText
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * ★ 25.37：本机点赞表放进程级。
 *
 * 25.36 把它放在组合里用 remember 存，页面重建就清空，于是「点了、刷新、又没了」。
 * 动态列表接口的 liked/计数本身有几秒延迟，靠服务端即时回显不可靠，
 * 所以以这张表为准，直到服务端也认账为止。
 */
internal object DyLikeStore {
    val mine = androidx.compose.runtime.mutableStateMapOf<String, Boolean>()
}

/**
 * 把本机刚点过的赞盖到服务端返回的条目上。
 */
private fun applyMyLike(
    e: com.lihuan.bili.data.DynamicEntry,
    myLikes: androidx.compose.runtime.snapshots.SnapshotStateMap<String, Boolean>,
): com.lihuan.bili.data.DynamicEntry {
    val mine = myLikes[e.id] ?: return e
    if (e.liked == mine) {
        myLikes.remove(e.id)
        return e
    }
    val delta = if (mine) 1L else -1L
    return e.copy(liked = mine, likes = (e.likes + delta).coerceAtLeast(0))
}

/**
 * 动态（图文）分区：沿用 18.x 的信息结构——头像/昵称/发布时间、正文话题与链接、
 * 图片宫格、稿件卡、转发块、点赞与评论数，只把外观换成统一的卡片。
 */
@Composable
fun DynamicPage(
    padding: PaddingValues,
    reset: Int,
    /** 底栏关掉时，顶部补一个搜索入口（原来搜索只在底栏里） */
    onOpenSearch: (() -> Unit)? = null,
    /** 嵌进首页的分区里：标题栏交给首页顶部，这里不再重复画「动态」 */
    embedded: Boolean = false,
    onOpenVideo: (String, String) -> Unit,
    onOpenPortrait: (com.lihuan.bili.data.VideoItem) -> Unit = {},
    onOpenUser: (Long, String, String) -> Unit,
    onOpenLive: (Long, String) -> Unit = { _, _ -> },
    /** 右上角「N人直播中 · 更多」：进关注的直播列表 */
    onOpenLiveFollows: (() -> Unit)? = null,
    /** 动态里的专栏/外链：用内置网页打开，别甩给 B 站 App */
    onOpenWeb: (String, String) -> Unit = { _, _ -> },
    /** 点整张动态卡：进动态详情（完整正文 + 配图 + 评论） */
    onOpenDynamic: (DynamicEntry) -> Unit = {},
    /** 正文里点 #话题# → 按这个关键词搜（和视频简介下的标签同一个落点） */
    onOpenTag: ((String) -> Unit)? = null,
    /**
     * 这一页现在是不是真的露在屏幕上。三个分区是「平移」切换的，动态页在没被打开时
     * 也一直留在组合里：以前它照样判定「停留 700ms」，于是一进 App 就自己播了一条
     * 动态里的视频（用户说的「每次进软件都自动播放一条」就是它）。
     */
    visible: Boolean = true,
) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val items = remember { mutableStateListOf<DynamicEntry>() }
    /**
     * 本机刚点过的赞（动态 id → 是否已赞）。
     *
     * ★ 25.37：改放进程级 [DyLikeStore]，不再用 remember。
     * 25.36 存在组合里，页面一旦重建（切分区、被系统回收）整张表就没了，
     * 刷回来自然又是「没赞」。现在谁读列表都以这张表为准。
     */
    val myLikes = DyLikeStore.mine
    var offset by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var loadFailed by remember { mutableStateOf(false) }
    var ended by remember { mutableStateOf(false) }
    // 这一轮没补上新条目（风控/抖动）时稍后再试的计数器：让补页 effect 重新跑一次
    var retryTick by remember { mutableIntStateOf(0) }
    var retryStreak by remember { mutableIntStateOf(0) }
    // 下拉刷新进行中：顶部指示器跟着这个转
    var refreshing by remember { mutableStateOf(false) }
    // 关注列表里此刻正在直播的，摆在这一页最上面
    // 冷启动先摆上次的直播列表，接口回来再替换：这块以前一进页面是空的，
    // 碰上接口慢或抖一下，用户看到的就是「功能又没了」
    var liveNow by remember { mutableStateOf(com.lihuan.bili.data.LiveCache.load()) }
    val listState = rememberLazyListState()

    // 当前打开评论面板的那条动态；空表示面板收起
    var commentEntry by remember { mutableStateOf<DynamicEntry?>(null) }

    // 分享面板：当前要转发 / 分享出去的那条动态
    // 停留自动播放：当前拿到预览权的那条动态（空 = 谁都不放，滑动时立即清掉）
    var previewId by remember { mutableStateOf("") }

    // 滑完停住 700ms，屏幕上第一张完整露出的视频卡开始静音播放；一开始滑就停，跟官方一致。
    // 以前动态里的视频卡只有一张死封面，停在页面上什么都不会动
    LaunchedEffect(listState, items.size, visible, com.lihuan.bili.data.Settings.feedAutoPlayDynamic) {
        if (!visible || !com.lihuan.bili.data.Settings.feedAutoPlayDynamic) {
            previewId = ""
            return@LaunchedEffect
        }
        snapshotFlow {
            val info = listState.layoutInfo
            val key = info.visibleItemsInfo.firstOrNull { v ->
                v.size > 0 &&
                    v.offset >= info.viewportStartOffset + 6 &&
                    v.offset + v.size <= info.viewportEndOffset - 6 &&
                    // 只挑真的带视频的那张卡：纯文字卡拿不到播放权
                    items.firstOrNull { it.id == (v.key as? String) }?.video != null
            }?.key as? String ?: ""
            listState.isScrollInProgress to key
        }
            .distinctUntilChanged()
            .collectLatest { (scrolling, key) ->
                previewId = ""
                if (scrolling || key.isBlank()) return@collectLatest
                delay(700)
                previewId = key
            }
    }

    // 关注动态刷到底就到底：不再往列表里塞推荐视频，
    // 否则会冒出没关注的 UP 主（用户明确不要）
    var followEnd by remember { mutableStateOf(false) }
    // 关注流的第几段：全部 → 视频 → 番剧 → 专栏。
    // type 只有官方文档这四个值（all/video/pgc/article），以前写的 forward/draw
    // 服务端不认，等于同一段又打一遍，翻两下当然就没了
    val feedTypes = remember { listOf("all", "video", "pgc", "article") }
    var feedPhase by remember { mutableIntStateOf(0) }

    // 关注流四段都到底之后，改成「按人往回翻」：拿关注的每个 UP 自己的内容接着往下填。
    // 两条线并用：
    //   ① feed/space —— 他空间里的动态（官方 App 的动态流也是这条线）
    //   ② arc/search —— 他的投稿。官方动态流里「投稿视频」本来就占一大半，
    //      空间动态被风控回空时，靠这条也能源源不断往下给内容
    // 只靠 feed/all 的游标，服务端只肯给最近一小截，再要就回空，所以以前永远只有今天。
    val historyCursor = remember { HashMap<Long, String>() }
    val historyVideoPage = remember { HashMap<Long, Int>() }
    val historyNames = remember { HashMap<Long, Pair<String, String>>() }
    var historyAuthors by remember { mutableStateOf<List<Long>>(emptyList()) }
    var historyIndex by remember { mutableIntStateOf(0) }
    var historyDead by remember { mutableStateOf(false) }
    // 连着几圈一个 UP 都没翻出新东西：一圈失败大概率是风控，多给两圈机会再收工
    var historyEmptyPasses by remember { mutableIntStateOf(0) }
    // 歇一会儿再补（风控/确实翻不出新内容时用，避免每 400ms 打一轮接口）
    var pauseUntil by remember { androidx.compose.runtime.mutableLongStateOf(0L) }

    // 翻历史时用的 UP 名单：先列表里出现过的作者，再补齐整份关注列表（最多 5 页 / 100 个）。
    // 只补第一页 20 个的话，关注多的人有一大半 UP 永远轮不到，看着就是「很多人的动态没上来」
    suspend fun historyAuthorList(): List<Long> {
        if (historyAuthors.isNotEmpty()) return historyAuthors
        val mids = LinkedHashSet<Long>()
        for (e in items) {
            if (e.authorMid > 0L) {
                mids.add(e.authorMid)
                if (e.authorName.isNotBlank()) historyNames[e.authorMid] = e.authorName to e.authorFace
            }
        }
        for (pn in 1..8) {
            val users = runCatching {
                kotlinx.coroutines.withTimeout(8_000) {
                    BiliApi.relations(com.lihuan.bili.data.Session.mid, "following", pn)
                }.first
            }.getOrDefault(emptyList())
            if (users.isEmpty()) break
            for (u in users) {
                if (u.mid > 0L) {
                    mids.add(u.mid)
                    if (u.name.isNotBlank()) historyNames[u.mid] = u.name to u.face
                }
            }
            if (users.size < 20) break
            delay(120)
        }
        historyAuthors = mids.toList()
        return historyAuthors
    }

    /** 把一条投稿包成动态卡：官方动态流里 UP 的投稿就是一张视频动态 */
    fun videoEntry(mid: Long, v: com.lihuan.bili.data.VideoItem): DynamicEntry? {
        if (v.bvid.isBlank()) return null
        val meta = historyNames[mid]
        return DynamicEntry(
            id = "up$mid-${v.bvid}",
            type = "DYNAMIC_TYPE_AV",
            authorName = v.upName.ifBlank { meta?.first.orEmpty() },
            authorFace = v.upFace.ifBlank { meta?.second.orEmpty() },
            authorMid = mid,
            time = v.pubDate,
            video = v,
            commentType = 1,
            commentOid = v.aid.toString(),
        )
    }

    /** 往历史方向补一页：逐个 UP 翻他自己的动态和投稿，返回是否补到了新东西 */
    suspend fun loadHistory(): Boolean {
        if (historyDead) return false
        val all = runCatching { historyAuthorList() }.getOrDefault(emptyList<Long>())
        if (all.isEmpty()) {
            historyDead = true
            return false
        }
        if (historyIndex >= all.size) historyIndex = 0
        val batch = ArrayList<Long>(10)
        var cursor = historyIndex
        while (batch.size < 10 && cursor < all.size) {
            batch.add(all[cursor])
            cursor++
        }
        if (batch.isEmpty()) {
            historyDead = true
            return false
        }
        historyIndex = cursor
        var added = 0
        for ((i, mid) in batch.withIndex()) {
            val (name, _) = historyNames[mid] ?: ("" to "")
            // ① 他空间里的动态
            val cur = historyCursor[mid] ?: ""
            // 取不到就跳过这个人，别把整轮判死：风控常常只挂个别请求
            val page = runCatching {
                kotlinx.coroutines.withTimeout(8_000) { BiliApi.spaceDynamics(mid, cur) }
            }.getOrNull()
            if (page != null) {
                val (list, next) = page
                if (next.isNotBlank()) historyCursor[mid] = next
                val fresh = list.filter { it.id.isNotBlank() && items.none { old -> old.id == it.id } }
                if (fresh.isNotEmpty()) {
                    items.addAll(fresh.map { applyMyLike(it, myLikes) }.sortedByDescending { it.time })
                    added += fresh.size
                }
            }
            // ② 他的投稿：动态接口被风控时，这一路保证还能往下滑出新内容
            //    每人按发布时间往回翻，翻得越深日期越老（官方也是这么一直往下给）
            val pn = (historyVideoPage[mid] ?: 0) + 1
            if (pn <= 40) {
                val vids = runCatching {
                    kotlinx.coroutines.withTimeout(8_000) { BiliApi.userVideos(mid, name, pn, "pubdate") }
                }.getOrNull().orEmpty().take(20)
                if (vids.isNotEmpty()) {
                    historyVideoPage[mid] = pn
                    val fresh = vids.mapNotNull { videoEntry(mid, it) }
                        .filter { e -> items.none { old -> old.id == e.id } }
                    if (fresh.isNotEmpty()) {
                        items.addAll(fresh.map { applyMyLike(it, myLikes) })
                        added += fresh.size
                    }
                }
            }
            if (i % 4 == 3) delay(160)
        }
        if (added == 0 && historyIndex >= all.size) historyIndex = 0
        return added > 0
    }

    suspend fun load(refresh: Boolean) {
        if (loading) return
        // 冷却中（上一轮确实翻不出新内容）：补给协程每 400ms 来敲一次，这里直接走开，
        // 到点后下一次敲就会接着往下补
        if (!refresh && android.os.SystemClock.elapsedRealtime() < pauseUntil) return
        loading = true
        loadFailed = false
        // 刷新失败时别把已经看到的内容清空：先留一份，拉不到就还回去
        var backup: List<DynamicEntry> = emptyList()
        if (refresh || items.isEmpty()) {
            backup = if (refresh) items.toList() else emptyList()
            items.clear()
            offset = ""
            ended = false
            followEnd = false
            feedPhase = 0
            retryStreak = 0
            // 刷新 = 从头来：往回翻的游标和名单一起清掉
            historyCursor.clear()
            historyVideoPage.clear()
            historyNames.clear()
            historyAuthors = emptyList()
            historyIndex = 0
            historyDead = false
            historyEmptyPasses = 0
            pauseUntil = 0L
        }
        // 已经真的到底了：常驻补给协程还会每 400ms 来敲一次，直接挡掉
        if (ended && !refresh) {
            loading = false
            return
        }
        // 这一段（全部/视频/番剧/专栏）服务端明确说没有了：不许在这里原地返回。
        // 以前补给协程带 !followEnd 判断 + 这里 return，只要有一次 has_more=false，
        // 列表就彻底焊死，看起来就是「只有几条」。现在必须往前推：先换段，四段走完补历史
        if (followEnd && !refresh) {
            followEnd = false
            retryStreak = 0
            if (feedPhase < feedTypes.lastIndex) {
                feedPhase++
                offset = ""
            } else {
                loading = true
                val got = runCatching { loadHistory() }.getOrDefault(false)
                loading = false
                if (got) {
                    historyEmptyPasses = 0
                    pauseUntil = 0L
                    return
                }
                historyEmptyPasses++
                pauseUntil = android.os.SystemClock.elapsedRealtime() +
                    if (historyEmptyPasses >= 3) 20_000L else 5_000L
                return
            }
        }
        var ok = false
        // 一页拿到的可能只有两三条（服务端按热度截断/风控降级），要接着用新游标补，
        // 补到十几条或者服务端明确说没有了为止——以前一页就收工，所以划两下就"没有更多了"
        val first = items.isEmpty()
        val before = items.size
        val target = if (first) 36 else 20
        // 一次翻页别连发太多请求：连着打四轮会被风控，返回的码一错整页就"失败"
        val maxRounds = if (first) 6 else 3
        var rounds = 0
        var stopRound = false
        var endedThisRound = false
        try {
            while (rounds < maxRounds && !ended && !followEnd && !stopRound && items.size < target) {
                rounds++
                if (rounds > 1) delay(400)
                val askOffset = offset
                var got = false
                // 分页接口偶尔就是慢（限流/线路抖动），一次没回来就静默再试一次，
                // 不能让用户滑到底看到「加载失败」再去点一下
                // 翻页只打一次：一轮里再叠重试，请求量翻倍，风控一上来就整页失败
                repeat(if (first && rounds == 1) 2 else 1) { attempt ->
                    if (!got) {
                        runCatching {
                            // 单次 8 秒拿不到就当这次没成：宁可早点重试，也别让人干等
                            kotlinx.coroutines.withTimeout(8_000) {
                // 当前这一段的类型（全部 / 视频 / 转发 / 图文）：每次请求都现取，
                                // 别用 composable 里缓存的旧值
                                BiliApi.dynamics(1, askOffset, feedTypes[feedPhase.coerceIn(0, feedTypes.lastIndex)])
                            }
                        }.onSuccess { pageRes ->
                            // null = 这一轮请求没成（风控/超时），不是「到底了」：
                            // 以前这里被当成 has_more=false，整页直接置 ended，划几条就没了
                            if (pageRes == null) return@onSuccess
                            val (list, next, hasMore) = pageRes
                            got = true
                            ok = true
                            val fresh = list.filter { it.id.isNotBlank() && items.none { old -> old.id == it.id } }
                            if (fresh.isNotEmpty()) {
                                val g = fresh.first()
                                com.lihuan.bili.data.DebugLog.log(
                                    "BILI",
                                    "列表回来 ${fresh.size} 条 首条=${g.id} liked=${g.liked} 赞=${g.likes} 表里=${myLikes.size}",
                                )
                            }
                            items.addAll(fresh.map { applyMyLike(it, myLikes) })
                            // 游标没前进 = 这一轮别再拿同一个 offset 打转。
                            // 注意：这页空但游标前进了，说明服务端只是这一屏没内容，
                            // 不是这一类型到底了，继续往下翻（以前一空就判到底）
                            val stuck = next.isBlank() || next == askOffset
                            if (next.isNotBlank() && next != askOffset) {
                                offset = next
                            }
                            // 只有「服务端明确说 has_more=false 且没游标」才算这一类型真的到底
                            if (!hasMore && next.isBlank()) {
                                followEnd = true
                                endedThisRound = true
                            }
                            if (stuck) stopRound = true
                        }
                        if (!got && attempt == 0) delay(400)
                    }
                }
                if (!got) break
            }
        } finally {
            // 协程被取消/请求异常时也必须把 loading 收回来，否则底部永远停在「加载中…」
            loading = false
        }
        // 翻页失败不打扰用户：列表里已经有内容，底部就该是安静的空白，
        // 下次继续滑还会再试。只有首屏一条都没拿到才记失败
        if (!ok && items.isEmpty()) loadFailed = true
        // 刷新一条都没拿到：把原来的列表还回去，别让页面空着
        if (refresh && items.isEmpty() && backup.isNotEmpty()) {
            items.addAll(backup.map { applyMyLike(it, myLikes) })
            loadFailed = false
        }
        // 这一轮补上了新条目：继续滑还会再补，收工
        if (items.size > before) {
            retryStreak = 0
            historyEmptyPasses = 0
            // 这一轮只补到零星几条（官方流被限流时常见）：顺手从各 UP 历史里再捞一页，
            // 一屏的量一次给足，别让人滑两下又到底
            if (items.size - before <= 6) {
                runCatching { loadHistory() }
            }
            return
        }
        if (items.isEmpty()) return
        // 请求本身失败（超时/风控）：绝不判到底，留给常驻补给协程接着试
        if (!ok) {
            retryStreak++
            delay(700)
            return
        }
        // 接口是通的但没给新条目：多试两轮再换段，避免一抖就跳段；
        // 服务端已经明说这一段没有了（followEnd）就不用再等两轮
        retryStreak++
        if (!followEnd && retryStreak < 3) {
            delay(600)
            return
        }
        retryStreak = 0
        // 这一段类型（全部/视频/番剧/专栏）翻不动了：换下一段接着给
        if (feedPhase < feedTypes.lastIndex) {
            feedPhase++
            offset = ""
            followEnd = false
            delay(160)
            load(false)
            return
        }
        // 四段都翻完了：打上 followEnd，交给 load() 开头那一段统一走「各 UP 历史 + 冷却重试」，
        // 只留一个补历史的入口，免得两处逻辑各写一遍、互相打架
        followEnd = true
    }

    // 正在直播：接口偶尔抽风回空（关注列表被限流时也会），空就再试一次，
    // 之前只拉一次，抖一下这一整页就永远没有直播条了
    // 正在直播：接口偶尔抽风回空（关注列表被限流时也会），空就再试，
    // 之后每分钟刷一次（谁开播谁下播本来就一直在变）。之前只拉一次，
    // 启动那一刻 Cookie 还没落盘就会一直空着，看起来像"这功能根本没做"
    LaunchedEffect(reset, com.lihuan.bili.data.Session.stateVersion, items.isNotEmpty()) {
        while (true) {
            if (!com.lihuan.bili.data.Session.isLogin) {
                liveNow = emptyList()
                kotlinx.coroutines.delay(10_000)
                continue
            }
            // 动态流里的作者一定是自己关注的人，顺手当 uid 池用：
            // 关注列表接口被限流时，这一块也不至于整块空掉
            val authorUids = items.mapNotNull { it.authorMid.takeIf { m -> m > 0L } }.distinct()
            val got = runCatching { BiliApi.liveFollowingRooms(30, authorUids) }
                .getOrDefault(emptyList())
            if (got.isNotEmpty()) {
                liveNow = got
                com.lihuan.bili.data.LiveCache.save(got)
                com.lihuan.bili.data.DebugLog.player(
                    "动态",
                    "正在直播 ${got.size} 条 热门=${got.firstOrNull()?.hot == true}",
                )
                kotlinx.coroutines.delay(60_000)
            } else {
                // 拉空时不要清掉已经在显示的直播块（以前直接赋空，抖一下这页就没了）；
                // 也不拿「推荐直播」来凑数——那一块只许出现自己关注的人
                kotlinx.coroutines.delay(8_000)
            }
        }
    }

    // 常驻的补给协程：只要滑到接近底部就补一轮（关注动态 → 推荐 → 热门），
    // 靠状态 key 驱动的那套在请求失败/列表变长时会漏触发，用户看到的就是"划几条就到底"。
    // 这里改成每 400ms 自己看一眼滚动位置，永远有人接着补，页面不会停住
    LaunchedEffect(reset) {
        if (items.isEmpty() || reset > 0) {
            if (reset > 0) listState.scrollToItem(0)
            load(items.isEmpty())
        }
        while (true) {
            kotlinx.coroutines.delay(400)
            if (loading) continue
            if (items.isEmpty()) continue
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            // 提前 5 条就开始补。这里绝对不能再带 !followEnd：
            // 服务端说这一段没有了以后，还得靠这里接着换段 / 补各 UP 的历史
            if (last >= items.size - 5) {
                load(false)
            }
        }
    }

    Box(Modifier.fillMaxSize().background(AppColors.page)) {
        Column(Modifier.fillMaxSize()) {
            // 外层 Scaffold 的 inset 已经被 consumeWindowInsets 吃掉，这里的 statusBarsPadding 拿不到值，
            // 标题会被画到状态栏底下、和时钟图标叠在一起；直接用上层传下来的 padding 让开状态栏
            if (!embedded) Row(
                Modifier
                    .fillMaxWidth()
                    .padding(
                        start = 18.dp,
                        end = 12.dp,
                        top = padding.calculateTopPadding() + 6.dp,
                        bottom = 10.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    "动态",
                    style = AppText.title(23f).copy(color = AppColors.primary),
                )
                Spacer(Modifier.weight(1f))
                if (onOpenSearch != null) {
                    Box(
                        Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .clickable {
                                Haptics.tick()
                                onOpenSearch()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        AppIcon(Icons.Rounded.Search, AppColors.primary, 18.dp)
                    }
                    Spacer(Modifier.width(4.dp))
                }
                // 刷新只保留下拉手势：标题栏那个常驻的刷新符号已经去掉，不再一直杵在右上角
            }

            if (items.isEmpty() && !loading) {
                Box(
                    Modifier.fillMaxWidth().padding(top = 80.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        if (ended) "登录后才有动态，先去「我的」里登录" else "正在加载动态…",
                        style = AppText.normal(13f).copy(color = AppColors.secondary),
                    )
                }
            }

            // 关注的直播：接口拿到的 + 动态流里带的「XX 直播了」卡片，两路并起来更不容易空
            val liveAll = remember(liveNow, items.size) {
                val fromDynamic = items.mapNotNull { entry ->
                    if (!entry.liveOn || entry.liveRoomId <= 0L) null
                    else com.lihuan.bili.data.LiveFollow(
                        mid = entry.authorMid,
                        uname = entry.authorName,
                        face = entry.authorFace,
                        roomId = entry.liveRoomId,
                        title = entry.liveTitle,
                        cover = entry.liveCover,
                        online = entry.liveOnline,
                        live = true,
                    )
                }
                // 顺序跟官方那条一样：接口返回的顺序（按开播时间），别再按人气重排
                (liveNow + fromDynamic)
                    .distinctBy { it.roomId }
                    .take(12)
            }
            // 直播地址先拉好：点卡片进直播间不用再等一次 playurl
            val liveRoomKey = remember(liveAll) { liveAll.take(3).joinToString(",") { it.roomId.toString() } }
            androidx.compose.runtime.LaunchedEffect(liveRoomKey) {
                if (liveRoomKey.isBlank()) return@LaunchedEffect
                liveAll.take(3).forEach { runCatching { BiliApi.prefetchLive(it.roomId) } }
            }
            // 最常访问：本地记录变了、动态补了新页、直播状态更新时要重算
            val visited = remember(FrequentUps.version, items.size, liveAll) { visitedUps(items) }

            // 下拉刷新：和首页/搜索同一套，松手才刷，刷新失败不清空现有内容
            RefreshBox(
                refreshing = refreshing,
                onRefresh = {
                    if (!refreshing) {
                        refreshing = true
                        Haptics.tick()
                        scope.launch {
                            // 正在自动补页时刷新会被 loading 挡掉，等它收尾再刷，
                            // 否则指示器一闪就停，像压根没刷
                            var waited = 0
                            while (loading && waited < 30) {
                                kotlinx.coroutines.delay(100)
                                waited++
                            }
                            runCatching { listState.animateScrollToItem(0) }
                            // 刷新一定要收尾：load 抛异常、或者请求卡住不返回，都不能让圈一直转。
                            // 6 秒还没回来就当它超时，指示器立刻收掉（数据晚到会自己进列表）
                            try {
                                kotlinx.coroutines.withTimeoutOrNull(6_000L) { load(true) }
                            } finally {
                                refreshing = false
                            }
                        }
                    }
                },
                // 有自带标题栏时指示器落在标题下面（不然圈压在「动态」上）；
                // 嵌进首页分区时得让开状态栏
                indicatorTopPadding = if (embedded) padding.calculateTopPadding() + 2.dp
                else padding.calculateTopPadding() + 42.dp,
            ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 12.dp,
                    end = 12.dp,
                    // 嵌进首页分区时没有自带标题栏，状态栏高度得自己让出来
                    top = if (embedded) padding.calculateTopPadding() + 2.dp else 2.dp,
                    bottom = padding.calculateBottomPadding() + 16.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (visited.isNotEmpty()) {
                    item(key = "visit-block") {
                        VisitBlock(
                            visited = visited,
                            live = liveAll,
                            onOpenUser = onOpenUser,
                            onOpenLive = onOpenLive,
                            onMoreLive = onOpenLiveFollows,
                        )
                    }
                }
                if (liveAll.isNotEmpty()) {
                    item(key = "live-strip") {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(20.dp))
                                .background(AppColors.card)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            BasicText(
                                "关注的 UP 正在直播",
                                style = AppText.title(12.5f).copy(color = AppColors.secondary),
                            )
                            Spacer(Modifier.height(8.dp))
                            LiveStrip(liveAll, onOpenLive)
                        }
                    }
                }
                items(items, key = { it.id }) { entry ->
                    DynamicCard(
                        entry = entry,
                        onOpenVideo = onOpenVideo,
                        onOpenPortrait = onOpenPortrait,
                        onOpenUser = onOpenUser,
                        onOpenLive = onOpenLive,
                        onLike = { liked ->
                            // ★ 25.34：先记一笔「点击确实进来了」，不然日志里啥都没有，
                            // 分不清是按钮没点到还是请求失败了。
                            com.lihuan.bili.data.DebugLog.log(
                                "BILI",
                                "点赞入口 id=${entry.id} 目标=${if (liked) "赞" else "取消"}",
                            )
                            scope.launch {
                                // ★ 25.31：点赞成没成以服务器返回为准，失败要说出来，
                                // 不再出现「红心亮了、一刷新又没了」这种假象
                                val (ok, why) = BiliApi.likeDynamicEx(entry.id, liked)
                                if (ok) {
                                    myLikes[entry.id] = liked
                                    val i = items.indexOfFirst { it.id == entry.id }
                                    if (i >= 0) {
                                        items[i] = items[i].copy(
                                            liked = liked,
                                            likes = (items[i].likes + if (liked) 1 else -1).coerceAtLeast(0),
                                        )
                                    }
                                    // ★ 25.37：把「请求成功」和「界面真的变了」分开记，
                                    // 一眼能看出是接口没成、还是列表没刷新把状态盖回去了
                                    com.lihuan.bili.data.DebugLog.log(
                                        "BILI",
                                        "点赞已落 ${entry.id} liked=$liked 显示赞=${if (i >= 0) items[i].likes else -1} 表里=${myLikes.size} 条",
                                    )
                                } else {
                                    runCatching {
                                        android.widget.Toast.makeText(
                                            ctx,
                                            if (liked) "点赞没成功：$why" else "取消点赞没成功：$why",
                                            android.widget.Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                }
                            }
                        },
                        onOpenComment = { commentEntry = it },
                        onOpenWeb = onOpenWeb,
                        onOpenDynamic = onOpenDynamic,
                        onOpenTag = onOpenTag,
                        previewing = visible && previewId == entry.id,
                        onShare = { DynamicShare.open(it) },
                    )
                }
                item {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 14.dp)
                            .then(
                                if (loadFailed) Modifier.clickable {
                                    Haptics.tick()
                                    scope.launch { load(false) }
                                } else Modifier
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            when {
                                // 只有首屏才显示这四个字；翻页时留白，
                                // 否则每次重试都在「加载中…」和空白之间闪
                                loading && items.isEmpty() -> "加载中…"
                                loading -> ""
                                loadFailed -> ""
                                ended -> "没有更多了"
                                else -> ""
                            },
                            style = AppText.normal(12f).copy(color = AppColors.secondary),
                        )
                    }
                }
            }
            }
        }

        commentEntry?.let { entry ->
            DynamicCommentSheet(
                entry = entry,
                onBack = { commentEntry = null },
            )
        }
    }
}

/**
 * 动态分享面板的全局状态：面板必须画在 App 最外层，否则会被外壳底栏压住
 * （之前「取消」被底栏盖住，点都点不到）。
 */
/** 正文富文本里 @ 到的人：名字 → mid，评论/纯文本渲染时拿它把 @ 变成可点的空间入口。 */
fun com.lihuan.bili.data.DynamicEntry.atMids(): Map<String, Long> {
    val out = LinkedHashMap<String, Long>()
    richText.forEach { n ->
        if (n.type.uppercase().contains("AT") && !n.type.uppercase().contains("LOTTERY")) {
            val mid = Regex("""space/(\d{3,})|space\.bilibili\.com/(\d{3,})|mid=(\d{3,})""")
                .find(n.jumpUrl)
                ?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }
                ?.toLongOrNull()
            val name = n.text.trimStart('@').trim()
            if (mid != null && mid > 0L && name.isNotBlank()) out[name] = mid
        }
    }
    return out
}

object DynamicShare {    var entry by mutableStateOf<DynamicEntry?>(null)
        private set

    fun open(item: DynamicEntry) { entry = item }

    fun close() { entry = null }
}

@Composable
private fun DynamicCard(
    entry: DynamicEntry,
    onOpenVideo: (String, String) -> Unit,
    onOpenPortrait: (com.lihuan.bili.data.VideoItem) -> Unit,
    onOpenUser: (Long, String, String) -> Unit,
    onOpenLive: (Long, String) -> Unit,
    onLike: (Boolean) -> Unit,
    onOpenComment: (DynamicEntry) -> Unit,
    onOpenWeb: (String, String) -> Unit = { _, _ -> },
    onOpenDynamic: (DynamicEntry) -> Unit = {},
    /** 正文里点 #话题#：按关键词搜 */
    onOpenTag: ((String) -> Unit)? = null,
    /** 这张卡此刻是不是拿到自动播放权（停留够久、且完整露在屏幕里） */
    previewing: Boolean = false,
    onShare: (DynamicEntry) -> Unit = {},
) {
    val context = LocalContext.current
    // 单图真实比例：接口带宽高就用接口的，没带就等图解码出来按真实尺寸定
    var decodedAspect by remember(entry.id) { mutableFloatStateOf(0f) }
    // 正文里的 http 链接：点一下先弹菜单，让用户自己选「应用内看 / 复制 / 用浏览器」
    var linkMenu by remember(entry.id) { mutableStateOf<Pair<String, String>?>(null) }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(AppColors.card)
            // 整张卡可点：官方点任意一处都进动态详情；专栏/图文则直接落在文章页。
            // 但带多张图的图文不能进文章页——那边只有一张封面，剩下的图会看不到
            .clickable {
                Haptics.tick()
                if (entry.articleUrl.isNotBlank() && entry.images.size <= 1) {
                    onOpenWeb(entry.articleUrl, entry.articleTitle.ifBlank { "文章" })
                } else {
                    onOpenDynamic(entry)
                }
            }
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 点头像直接进 UP 主空间（右上角那个「主页」按钮已经去掉）
            FeedImage(
                entry.authorFace,
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .clickable {
                        Haptics.tick()
                        onOpenUser(entry.authorMid, entry.authorName, entry.authorFace)
                    },
                shape = CircleShape,
            )
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                BasicText(
                    entry.authorName.ifBlank { "UP 主" },
                    style = AppText.title(14f).copy(color = AppColors.primary),
                    maxLines = 1,
                )
                Spacer(Modifier.height(2.dp))
                BasicText(
                    // ★ 25.13：动态发布时间要带时分秒（用户圈的正是这里，只有日期不够用）
                    formatDateTime(entry.time),
                    style = AppText.normal(11f).copy(color = AppColors.secondary),
                )
            }
        }

        if (entry.text.isNotBlank() || entry.richText.isNotEmpty()) {
            Spacer(Modifier.height(9.dp))
            DynamicText(
                entry = entry,
                onLink = { url, label ->
                    val bv = Regex("BV[0-9A-Za-z]{10}").find(url)?.value
                    // @用户：bilibili://space/123 / space.bilibili.com/123 / mid=123
                    val mid = Regex(
                        "(?:space/|space\\.bilibili\\.com/|mid=)(\\d{3,})",
                    ).find(url)?.groupValues?.getOrNull(1)?.toLongOrNull()
                    // 话题：bilibili://search?keyword=xxx 或 search.bilibili.com/...?keyword=
                    val keyword = url.substringAfter("keyword=", "")
                        .substringBefore("&")
                        .let { if (it.isBlank()) "" else runCatching {
                            java.net.URLDecoder.decode(it, "UTF-8")
                        }.getOrDefault(it) }
                    when {
                        bv != null -> onOpenVideo(bv, "")
                        mid != null && mid > 0L -> onOpenUser(
                            mid,
                            label.trim().trimStart('@').trim(),
                            "",
                        )
                        keyword.isNotBlank() -> onOpenTag?.invoke(
                            keyword.trim().trim('#').trim(),
                        )
                        url.startsWith("http") -> linkMenu = url to label
                        // 剩下带 bilibili:// 的（@人、空间、话题）：交给全站链接出口统一处理
                        else -> com.lihuan.bili.ui.components.LinkOpener.open(url)
                    }
                },
            )
        }

        // 点正文链接弹出的选择菜单：复制、用外部浏览器打开，或者继续在应用内看
        linkMenu?.let { pair ->
            val url = pair.first
            val shown = pair.second.ifBlank { url }
            androidx.compose.ui.window.Dialog(onDismissRequest = { linkMenu = null }) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(AppColors.card)
                        .padding(vertical = 6.dp),
                ) {
                    BasicText(
                        "链接",
                        style = AppText.normal(12f).copy(color = AppColors.secondary),
                        modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 6.dp),
                    )
                    BasicText(
                        shown,
                        style = AppText.normal(13f).copy(color = AppColors.secondary),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 8.dp),
                    )
                    listOf<Pair<String, () -> Unit>>(
                        "在应用内打开" to { linkMenu = null; onOpenWeb(url, shown) },
                        "复制链接" to {
                            linkMenu = null
                            com.lihuan.bili.ui.components.copyToClipboard(context, url)
                        },
                        "用浏览器打开" to {
                            linkMenu = null
                            openInBrowser(context, url)
                        },
                    ).forEach { (text, action) ->
                        BasicText(
                            text,
                            style = AppText.normal(15f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    Haptics.tick()
                                    action()
                                }
                                .padding(horizontal = 18.dp, vertical = 13.dp),
                        )
                    }
                }
            }
        }

        if (entry.images.isNotEmpty()) {
            Spacer(Modifier.height(9.dp))
            val single = entry.images.size == 1
            // 单图以前也被塞进 1:1 的格子里裁，横图会被切成一条竖着的放大局部；
            // 官方是整张铺满宽度，按接口给的真实宽高走
            val singleAspect = when {
                entry.imageW > 0 && entry.imageH > 0 ->
                    (entry.imageW.toFloat() / entry.imageH).coerceIn(0.62f, 2.2f)
                // 接口没带宽高：等图解码出来按真实尺寸定（下面 onSize 回填）
                decodedAspect > 0f -> decodedAspect.coerceIn(0.62f, 2.2f)
                else -> 4f / 3f
            }
            val cols = when (entry.images.size) {
                1 -> 1
                2, 4 -> 2
                else -> 3
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                var rowIdx = 0
                entry.images.chunked(cols).forEach { rowItems ->
                    val base = rowIdx * cols
                    rowIdx++
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        rowItems.forEachIndexed { i, url ->
                            Box(
                                Modifier
                                    .weight(1f)
                                    .then(
                                        if (single) Modifier.aspectRatio(singleAspect)
                                        else Modifier.aspectRatio(1f)
                                    )
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        Haptics.tick()
                                        com.lihuan.bili.ui.components.ImageViewer.open(entry.images, base + i)
                                    },
                            ) {
                                FeedImage(
                                    url,
                                    modifier = Modifier.fillMaxSize(),
                                    shape = RoundedCornerShape(10.dp),
                                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                    sharp = true,
                                    onSize = if (single) { w, h ->
                                        if (decodedAspect <= 0f) decodedAspect = w.toFloat() / h
                                    } else null,
                                )
                            }
                        }
                        repeat(cols - rowItems.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // 专栏/图文：以前整段只有文字，点哪都没反应；现在给一张能点开的文章卡
        if (entry.articleId > 0L || entry.type == "DYNAMIC_TYPE_ARTICLE") {
            Spacer(Modifier.height(9.dp))
            val cover = entry.articleCovers.firstOrNull()
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (AppColors.isDark) Color(0xFF2A2A2C) else Color(0xFFF4F5F7))
                    .clickable {
                        Haptics.tick()
                        val url = if (entry.articleId > 0L) {
                            "https://www.bilibili.com/read/cv${entry.articleId}"
                        } else {
                            "https://t.bilibili.com/${entry.id}"
                        }
                        onOpenWeb(url, entry.articleTitle.ifBlank { "专栏" })
                    }
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!cover.isNullOrBlank()) {
                    FeedImage(
                        cover,
                        modifier = Modifier.width(84.dp).aspectRatio(0.8f),
                        shape = RoundedCornerShape(8.dp),
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    )
                    Spacer(Modifier.width(9.dp))
                }
                Column(Modifier.weight(1f)) {
                    BasicText(
                        entry.articleTitle.ifBlank { "专栏文章" },
                        style = AppText.title(13f).copy(color = AppColors.primary),
                        maxLines = 2,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                    if (entry.articleDesc.isNotBlank()) {
                        Spacer(Modifier.height(3.dp))
                        BasicText(
                            entry.articleDesc,
                            style = AppText.normal(11f).copy(color = AppColors.secondary),
                            maxLines = 2,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    BasicText(
                        "专栏 · 点击阅读",
                        style = AppText.normal(11f).copy(color = AppColors.accent),
                    )
                }
            }
        }

        entry.video?.let { video ->
            Spacer(Modifier.height(9.dp))
            val cardBv = video.bvid.ifBlank {
                entry.richText.firstNotNullOfOrNull {
                    Regex("BV[0-9A-Za-z]{10}").find(it.jumpUrl)?.value
                } ?: ""
            }
            // 记下这张视频卡在窗口里的位置：点开时从卡片位置展开到全屏，和首页/搜索那套一致
            var vidBounds by remember(entry.id) { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (AppColors.isDark) Color(0xFF2A2A2C) else Color(0xFFF4F5F7)
                    )
                    .onGloballyPositioned { vidBounds = it.boundsInWindow() }
                    .clickable {
                        Haptics.tick()
                        when {
                            cardBv.isNotBlank() -> {
                                com.lihuan.bili.ui.NavGeo.remember(vidBounds, video.cover)
                                if (video.portrait) onOpenPortrait(video.copy(bvid = cardBv))
                                else onOpenVideo(cardBv, video.title)
                            }
                            else -> onOpenWeb("https://t.bilibili.com/${entry.id}", video.title)
                        }
                    }
                    .padding(7.dp),
            ) {
                Box(
                    Modifier
                        .width(120.dp)
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(8.dp)),
                ) {
                    FeedImage(
                        video.cover,
                        modifier = Modifier.fillMaxSize(),
                        shape = RoundedCornerShape(8.dp),
                    )
                    // 停留够久就把封面换成静音预览：官方动态里的视频也是停在那就自己放
                    if (previewing && cardBv.isNotBlank()) {
                        DynamicVideoPreview(
                            bvid = cardBv,
                            cid = video.cid,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                Spacer(Modifier.width(9.dp))
                Column(Modifier.weight(1f)) {
                    BasicText(
                        video.title,
                        style = AppText.title(13f).copy(color = AppColors.primary),
                        maxLines = 2,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    BasicText(
                        "${video.upName} · ${formatCount(video.views)} 播放",
                        style = AppText.normal(11f).copy(color = AppColors.secondary),
                        maxLines = 1,
                    )
                }
            }
        }

        // 「分享视频」这类动态：视频链接只在富文本里、没有 major.archive，也要给一张能点的卡
        if (entry.video == null) {
            val bvNode = entry.richText.firstOrNull {
                Regex("BV[0-9A-Za-z]{10}").containsMatchIn(it.jumpUrl)
            }
            val bv = bvNode?.let { Regex("BV[0-9A-Za-z]{10}").find(it.jumpUrl)?.value }
            if (bv != null) {
                Spacer(Modifier.height(9.dp))
                var bvBounds by remember(entry.id, bv) {
                    mutableStateOf(androidx.compose.ui.geometry.Rect.Zero)
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (AppColors.isDark) Color(0xFF2A2A2C) else Color(0xFFF4F5F7))
                        .onGloballyPositioned { bvBounds = it.boundsInWindow() }
                        .clickable {
                            Haptics.tick()
                            com.lihuan.bili.ui.NavGeo.remember(bvBounds)
                            onOpenVideo(bv, bvNode.text)
                        }
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        "▶ 视频",
                        style = AppText.title(12.5f).copy(color = AppColors.accent),
                    )
                    Spacer(Modifier.width(8.dp))
                    BasicText(
                        bvNode.text.ifBlank { bv },
                        style = AppText.title(13f).copy(color = AppColors.primary),
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
            }
        }

        if (entry.liveOn && entry.liveRoomId > 0L) {
            Spacer(Modifier.height(9.dp))
            // 记住这张直播卡的矩形：直播间从卡片位置展开，退出时收回右下角小球，
            // 和视频页用的是同一套容器变换（以前不记，进直播是一下整屏黑，退回也是硬切）
            var liveBounds by remember {
                mutableStateOf(androidx.compose.ui.geometry.Rect.Zero)
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (AppColors.isDark) Color(0xFF2A2A2C) else Color(0xFFF4F5F7)
                    )
                    .onGloballyPositioned { liveBounds = it.boundsInWindow() }
                    .clickable {
                        com.lihuan.bili.ui.NavGeo.remember(liveBounds, entry.liveCover)
                        onOpenLive(entry.liveRoomId, entry.liveTitle)
                    }
                    .padding(7.dp),
            ) {
                FeedImage(
                    entry.liveCover,
                    modifier = Modifier.width(120.dp).aspectRatio(16f / 9f),
                    shape = RoundedCornerShape(8.dp),
                )
                Spacer(Modifier.width(9.dp))
                Column(Modifier.weight(1f)) {
                    BasicText(
                        entry.liveTitle.ifBlank { "正在直播" },
                        style = AppText.title(13f).copy(color = AppColors.primary),
                        maxLines = 2,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    BasicText(
                        "${entry.authorName} · ${formatCount(entry.liveOnline)} 人气",
                        style = AppText.normal(11f).copy(color = AppColors.secondary),
                        maxLines = 1,
                    )
                }
            }
        }

        val fwImages = entry.forwardImages
        val fwVideo = entry.forwardVideo
        if (entry.forwardText.isNotBlank() || fwImages.isNotEmpty() || fwVideo != null) {
            // 转发里那张视频卡的位置：点开也从卡片长到全屏
            var fwBounds by remember(entry.id) { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
            // 转发整块都能点：落到原作者那条动态，不是转发者自己这条
            val fwOpen: () -> Unit = {
                Haptics.tick()
                val bv = (fwVideo?.bvid ?: "").ifBlank { entry.forwardBv }
                // 原动态我们手上已经有作者、正文、图、视频，直接在 App 内开详情页，
                // 别再甩给 WebView（t.bilibili / opus 那种地址在 WebView 里经常是一片空白，
                // 看着就像「点进去内容不存在」）
                val fwEntry = entry.copy(
                    id = entry.forwardId.ifBlank { entry.id },
                    text = entry.forwardText,
                    richText = emptyList(),
                    images = entry.forwardImages,
                    video = entry.forwardVideo,
                    articleTitle = entry.forwardTitle,
                    articleCovers = emptyList(),
                    articleDesc = "",
                    authorName = entry.forwardAuthor.ifBlank { entry.authorName },
                    authorFace = entry.forwardAuthorFace,
                    authorMid = entry.forwardAuthorMid,
                    forwardText = "",
                    forwardImages = emptyList(),
                    forwardVideo = null,
                    forwardBv = "",
                    forwardId = "",
                    forwardUrl = "",
                    forwardArticleId = 0L,
                    forwardTitle = "",
                    forwardAuthor = "",
                )
                when {
                    fwVideo != null && bv.isNotBlank() && !fwVideo.portrait -> {
                        com.lihuan.bili.ui.NavGeo.remember(fwBounds, fwVideo.cover)
                        onOpenVideo(bv, fwVideo.title)
                    }
                    fwVideo != null && bv.isNotBlank() -> {
                        com.lihuan.bili.ui.NavGeo.remember(fwBounds, fwVideo.cover)
                        onOpenPortrait(fwVideo.copy(bvid = bv))
                    }
                    fwVideo != null && fwVideo.aid > 0L ->
                        onOpenWeb("https://www.bilibili.com/video/av${fwVideo.aid}", fwVideo.title)
                    entry.forwardArticleId > 0L ->
                        onOpenWeb(
                            "https://www.bilibili.com/read/cv${entry.forwardArticleId}",
                            entry.forwardTitle.ifBlank { entry.forwardText.take(24) },
                        )
                    entry.forwardText.isNotBlank() || entry.forwardImages.isNotEmpty() ->
                        onOpenDynamic(fwEntry)
                    entry.forwardUrl.isNotBlank() ->
                        onOpenWeb(
                            entry.forwardUrl,
                            entry.forwardTitle.ifBlank { entry.forwardText.take(24) },
                        )
                    entry.forwardId.isNotBlank() ->
                        onOpenDynamic(fwEntry)
                    else -> onOpenDynamic(entry)
                }
            }
            Spacer(Modifier.height(9.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (AppColors.isDark) Color(0xFF232325) else Color(0xFFF7F7F9)
                    )
                    .clickable { fwOpen() }
                    .padding(10.dp),
            ) {
                BasicText(
                    "@${entry.forwardAuthor.ifBlank { "原作者" }}",
                    style = AppText.normal(12f).copy(color = AppColors.accent),
                    maxLines = 1,
                    // @原作者 名字本身也能点：有 mid 直接进空间，没有就按名字搜一次
                    modifier = Modifier.clickable {
                        Haptics.tick()
                        val who = entry.forwardAuthor
                        if (entry.forwardAuthorMid > 0L) {
                            onOpenUser(entry.forwardAuthorMid, who, entry.forwardAuthorFace)
                        } else if (who.isNotBlank()) {
                            val enc = runCatching {
                                java.net.URLEncoder.encode(who, "UTF-8")
                            }.getOrDefault(who)
                            com.lihuan.bili.ui.components.LinkOpener.open("bilibili://user?name=$enc")
                        }
                    },
                )
                if (entry.forwardText.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    // 转发正文里的 @人 / #话题# 也要能点：用评论那套富文本，纯文本也会自动识别
                    com.lihuan.bili.ui.video.CommentText(
                        text = entry.forwardText,
                        style = AppText.normal(13f).copy(color = AppColors.secondary),
                        maxLines = 4,
                    )
                }
                if (fwImages.isNotEmpty()) {
                    Spacer(Modifier.height(7.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        var fr = 0
                        fwImages.chunked(3).forEach { rowItems ->
                            val base = fr * 3
                            fr++
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                rowItems.forEachIndexed { i, url ->
                                    Box(
                                        Modifier
                                            .weight(1f)
                                            .aspectRatio(1f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable {
                                                Haptics.tick()
                                                com.lihuan.bili.ui.components.ImageViewer.open(fwImages, base + i)
                                            },
                                    ) {
                                        FeedImage(
                                            url,
                                            modifier = Modifier.fillMaxSize(),
                                            shape = RoundedCornerShape(8.dp),
                                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                            sharp = true,
                                        )
                                    }
                                }
                                repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
                if (fwVideo != null) {
                    Spacer(Modifier.height(7.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (AppColors.isDark) Color(0xFF2E2E30) else Color(0xFFFFFFFF))
                            .onGloballyPositioned { fwBounds = it.boundsInWindow() }
                            .clickable { fwOpen() }
                            .padding(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FeedImage(
                            fwVideo.cover,
                            modifier = Modifier.width(96.dp).aspectRatio(16f / 9f),
                            shape = RoundedCornerShape(7.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            BasicText(
                                fwVideo.title.ifBlank { "视频" },
                                style = AppText.title(12.5f).copy(color = AppColors.primary),
                                maxLines = 2,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(3.dp))
                            BasicText(
                                "${fwVideo.upName} · ${formatCount(fwVideo.views)} 播放",
                                style = AppText.normal(11f).copy(color = AppColors.secondary),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

        // 关注动态刷到底后续进来的推荐视频卡：这类条目没有动态 id，点赞/评论都不是它的，
        // 不摆这一行，免得出现「0 赞 0 评」看着像坏数据
        if (!entry.id.startsWith("rcmd_")) {
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable {
                            Haptics.tick()
                            onLike(!entry.liked)
                        }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppIcon(
                        if (entry.liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        if (entry.liked) AppColors.accent else AppColors.secondary,
                        17.dp,
                    )
                    // 0 就不摆数字（官方也是这样），只剩图标，不然一排「0 0」很像坏数据
                    if (entry.likes > 0L) {
                        Spacer(Modifier.width(4.dp))
                        BasicText(
                            formatCount(entry.likes),
                            style = AppText.normal(12f).copy(
                                color = if (entry.liked) AppColors.accent else AppColors.secondary,
                            ),
                        )
                    }
                }
                Spacer(Modifier.width(16.dp))
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable {
                            Haptics.tick()
                            onOpenComment(entry)
                        }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppIcon(Icons.Rounded.ChatBubbleOutline, AppColors.secondary, 16.dp)
                    // 评论数永远显示，0 也写出来：官方没有评论就摆个「0」，
                    // 以前 0 直接省掉，看着像数字没加载出来
                    Spacer(Modifier.width(4.dp))
                    BasicText(
                        formatCount(entry.comments),
                        style = AppText.normal(12f).copy(color = AppColors.secondary),
                    )
                }
                Spacer(Modifier.width(16.dp))
                // 分享：点开可以带评论转发到自己的动态，也能分享到 QQ / 微信 / 朋友圈
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable {
                            Haptics.tick()
                            onShare(entry)
                        }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppIcon(Icons.Rounded.Share, AppColors.secondary, 16.dp)
                    Spacer(Modifier.width(4.dp))
                    BasicText(
                        "分享",
                        style = AppText.normal(12f).copy(color = AppColors.secondary),
                    )
                }
            }
        }
    }
}

/** 动态评论：在当前图文页内弹出底部评论卡（同视频「更多回复」弹窗），不新开整页。 */
@Composable
fun DynamicCommentSheet(
    entry: DynamicEntry,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var list by remember(entry.id) { mutableStateOf<List<Reply>>(emptyList()) }
    var loading by remember(entry.id) { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var end by remember(entry.id) { mutableStateOf(false) }
    var nextPage by remember(entry.id) { mutableIntStateOf(1) }
    var draft by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    // 服务端给的真实评论总数：动态卡上的 stat.comment 经常和实际能拉到的条数对不上
    // （图文动态尤其明显，卡上显示 1、点开却有 4 条），以评论接口返回的 count 为准
    var total by remember(entry.id) { mutableIntStateOf(-1) }
    val listState = rememberLazyListState()

    // 视频分享类动态：评论挂在视频稿件上，走视频评论接口；图文/纯文字动态才走动态评论接口
    val aid = entry.video?.aid ?: 0L

    // 列表里就带着 comment_type / comment_id_str，先记下来给接口用，
    // 免得详情接口一抖就退回"猜"的组合，评论永远拉空
    LaunchedEffect(entry.id) {
        if (aid <= 0L && entry.commentType > 0 && entry.commentOid.isNotBlank()) {
            BiliApi.rememberCommentHint(entry.id, entry.commentType, entry.commentOid)
        }
    }

    suspend fun fetchPage(page: Int): BiliApi.ReplyPage =
        if (aid > 0L) BiliApi.replies(aid, 2, page)
        else BiliApi.dynamicComments(entry.id, page)

    fun loadFirst() {
        scope.launch {
            loading = true
            val page = runCatching { fetchPage(if (aid > 0L) 0 else 1) }
                .getOrDefault(BiliApi.ReplyPage())
            loading = false
            list = page.items
            nextPage = page.next
            end = page.end || page.items.isEmpty()
            if (page.total >= 0) total = page.total
        }
    }

    fun loadMore() {
        if (loadingMore || end) return
        scope.launch {
            loadingMore = true
            val page = runCatching { fetchPage(nextPage) }
                .getOrDefault(BiliApi.ReplyPage())
            loadingMore = false
            list = list + page.items.filter { r -> list.none { it.rpid == r.rpid } }
            nextPage = page.next
            end = page.end || page.items.isEmpty()
            if (page.total >= 0) total = page.total
        }
    }

    LaunchedEffect(entry.id) { loadFirst() }

    val shouldLoadMore by remember {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            list.isNotEmpty() && last >= list.size - 2
        }
    }
    LaunchedEffect(shouldLoadMore) { if (shouldLoadMore) loadMore() }

    fun send() {
        val body = draft.trim()
        if (body.isEmpty() || sending) return
        if (!Session.isLogin) {
            error = "请先登录后再评论"
            return
        }
        sending = true
        error = ""
        scope.launch {
            val res = if (aid > 0L) {
                BiliApi.postReply(aid, body, 0L, 0L, emptyList())
            } else {
                BiliApi.postDynamicReply(entry.id, body, 0L, 0L)
            }
            val (ok, msg) = res
            sending = false
            if (ok) {
                draft = ""
                loadFirst()
            } else {
                error = msg.ifBlank { "发送失败，请稍后再试" }
            }
        }
    }

    androidx.compose.ui.window.Dialog(
        onDismissRequest = onBack,
        properties = androidx.compose.ui.window.DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val window = (androidx.compose.ui.platform.LocalView.current.parent
            as? androidx.compose.ui.window.DialogWindowProvider)?.window
        androidx.compose.runtime.SideEffect {
            window?.setDimAmount(0.45f)
            window?.setBackgroundDrawable(
                android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)
            )
        }
        BackHandler { onBack() }

        BoxWithConstraints(Modifier.fillMaxSize()) {
            val sheetH = maxHeight * 0.74f
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 14.dp, bottom = 24.dp)
                    .height(sheetH)
                    .shadow(22.dp, RoundedCornerShape(22.dp))
                    .clip(RoundedCornerShape(22.dp))
                    .background(AppColors.page),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 10.dp, top = 12.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        // 标题的数和卡片外面那个数必须是同一个：卡片用评论接口给的 13（含楼中楼），
                        // 面板里的 page.total 只数根评论（11），以前各写各的，看着就像丢了两条
                        "评论 · ${
                            formatCount(
                                maxOf(
                                    if (total >= 0) total else 0,
                                    entry.comments.toInt(),
                                    list.size,
                                ).toLong()
                            )
                        }",
                        style = AppText.title(15f).copy(color = AppColors.primary),
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.weight(1f))
                    BasicText(
                        "关闭",
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable(onClick = onBack)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        style = AppText.normal(13f).copy(color = AppColors.secondary),
                    )
                }
                Box(Modifier.fillMaxWidth().height(0.5.dp).background(AppColors.primary.copy(alpha = 0.08f)))

                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(list) { reply ->
                        DynamicCommentRow(reply)
                    }
                    item {
                        Box(Modifier.fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
                            BasicText(
                                if (list.isEmpty() && end) "还没有评论" else if (loading || loadingMore) "加载中…" else "",
                                style = AppText.normal(12f).copy(color = AppColors.secondary),
                            )
                        }
                    }
                }

                if (error.isNotEmpty()) {
                    BasicText(
                        error,
                        style = AppText.normal(11.5f).copy(color = AppColors.accent),
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }

                Row(
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(AppColors.card)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        if (draft.isEmpty()) {
                            BasicText(
                                "说点什么…",
                                style = AppText.normal(13f).copy(color = AppColors.secondary),
                            )
                        }
                        BasicTextField(
                            value = draft,
                            onValueChange = { draft = it; if (error.isNotEmpty()) error = "" },
                            modifier = Modifier.fillMaxWidth(),
                            textStyle = AppText.normal(13.5f).copy(color = AppColors.primary),
                        )
                    }
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(AppColors.accent.copy(alpha = if (sending) 0.35f else 1f))
                            .clickable(enabled = !sending) { send() }
                            .padding(horizontal = 16.dp, vertical = 9.dp),
                    ) {
                        AppIcon(Icons.Rounded.Send, Color.White, 18.dp)
                    }
                }
            }
            com.lihuan.bili.ui.components.ImageViewerHost()
        }
    }
}

@Composable
private fun DynamicCommentRow(reply: Reply) {
    if (com.lihuan.bili.data.AiCommentFilter.shouldHide(reply)) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            FeedImage(reply.avatar, Modifier.size(34.dp), CircleShape)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText(
                        reply.uname,
                        style = AppText.title(13f).copy(color = AppColors.secondary),
                    )
                    if (com.lihuan.bili.data.AiCommentFilter.shouldBadge(reply)) {
                        Spacer(Modifier.width(4.dp))
                        com.lihuan.bili.ui.video.AiBadge()
                    }
                }
                Spacer(Modifier.height(2.dp))
                BasicText(
                    formatDate(reply.time),
                    style = AppText.numbers(10.5f).copy(color = AppColors.secondary.copy(alpha = 0.8f)),
                )
                Spacer(Modifier.height(7.dp))
                CommentText(
                    text = reply.message,
                    emotes = reply.emotes,
                    atMids = reply.atMids,
                    style = AppText.normal(13.5f).copy(color = AppColors.primary),
                )
                if (reply.pictures.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    CommentPictures(reply.pictures)
                }
                Spacer(Modifier.height(5.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.weight(1f))
                    AppIcon(Icons.Rounded.FavoriteBorder, AppColors.secondary, 15.dp)
                    Spacer(Modifier.width(4.dp))
                    BasicText(
                        formatCount(reply.like),
                        style = AppText.numbers(11.5f).copy(color = AppColors.secondary),
                    )
                }
            }
        }

        if (reply.subReplies.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(AppColors.primary.copy(alpha = 0.05f))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                reply.subReplies.forEach { child ->
                    if (com.lihuan.bili.data.AiCommentFilter.shouldHide(child)) return@forEach
                    Row(verticalAlignment = Alignment.Top) {
                        FeedImage(child.avatar, Modifier.size(26.dp), CircleShape)
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                BasicText(
                                    child.uname,
                                    style = AppText.title(12f).copy(color = AppColors.secondary),
                                )
                                if (com.lihuan.bili.data.AiCommentFilter.shouldBadge(child)) {
                                    Spacer(Modifier.width(4.dp))
                                    com.lihuan.bili.ui.video.AiBadge()
                                }
                            }
                            Spacer(Modifier.height(2.dp))
                            CommentText(
                                text = child.message,
                                emotes = child.emotes,
                                atMids = child.atMids,
                                style = AppText.normal(12.5f).copy(color = AppColors.primary),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 正文：话题染粉、链接与 @ 染蓝，点了能打开；表情节点画成表情图，纯文本走普通段落。 */
@Composable
private fun DynamicText(entry: DynamicEntry, onLink: (String, String) -> Unit) {
    val inlineMap = remember(entry.id, entry.richText) {
        LinkedHashMap<String, androidx.compose.foundation.text.InlineTextContent>()
    }
    val annotated = remember(entry.id, entry.text, entry.richText) {
        inlineMap.clear()
        buildAnnotatedString {
            if (entry.richText.isNotEmpty()) {
                entry.richText.forEach { node ->
                    // 表情：接口给的是 [腾讯招聘_惊呆] 这种占位文字 + 一张图，画图才是动态本来的样子
                    if (node.emojiUrl.isNotBlank()) {
                        val key = "dyn_emoji_${inlineMap.size}"
                        appendInlineContent(key, node.text)
                        inlineMap[key] = androidx.compose.foundation.text.InlineTextContent(
                            placeholder = androidx.compose.ui.text.Placeholder(
                                18.sp,
                                18.sp,
                                androidx.compose.ui.text.PlaceholderVerticalAlign.TextCenter,
                            ),
                        ) { _ ->
                            coil.compose.AsyncImage(
                                model = node.emojiUrl,
                                contentDescription = node.text,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                            )
                        }
                        return@forEach
                    }
                    val type = node.type.uppercase()
                    val color = when {
                        type.contains("TOPIC") -> Color(0xFFFB7299)
                        type.contains("WEB") || type.contains("BV") || type.contains("AV") -> Color(0xFF00AEEC)
                        type.contains("AT") -> Color(0xFF00AEEC)
                        type.contains("LOTTERY") -> Color(0xFFFB7299)
                        else -> null
                    }
                    // 接口没给 jump_url 的 @ / 话题也要能点：自己拼一条站内意图链接，
                    // @人 交给 LinkOpener 按名字搜 mid，话题按文字直接搜
                    val isAt = type.contains("AT") && !type.contains("LOTTERY")
                    val isTopic = type.contains("TOPIC")
                    fun enc(s: String) =
                        runCatching { java.net.URLEncoder.encode(s, "UTF-8") }.getOrDefault(s)
                    val jump = node.jumpUrl.ifBlank {
                        when {
                            isAt -> "bilibili://user?name=" + enc(node.text.trimStart('@').trim())
                            isTopic -> "bilibili://search?keyword=" + enc(node.text.trim('#').trim())
                            else -> ""
                        }
                    }
                    if (color != null && jump.isNotBlank()) {
                        withLink(
                            LinkAnnotation.Clickable(
                                tag = jump,
                                styles = TextLinkStyles(style = SpanStyle(color = color)),
                                linkInteractionListener = { onLink(jump, node.text) },
                            ),
                        ) { append(node.text) }
                    } else if (color != null) {
                        pushStyle(SpanStyle(color = color))
                        append(node.text)
                        pop()
                    } else {
                        append(node.text)
                    }
                }
            } else {
                // 富文本节点缺了（转发、老动态常见）：纯文本里的 @人 / #话题# 自己扫一遍，
                // 不然这两类在正文里就是死字，点了没反应
                val re = Regex("""(@[^\s@:：，。、]{1,20})|(#([^#\n]{1,30})#)""")
                var last = 0
                for (m in re.findAll(entry.text)) {
                    if (m.range.first > last) append(entry.text.substring(last, m.range.first))
                    val v = m.value
                    runCatching { java.net.URLEncoder.encode(v.trimStart('@').trim('#'), "UTF-8") }
                        .getOrNull()?.let { enc ->
                            if (v.startsWith("@")) {
                                val jump = "bilibili://user?name=$enc"
                                withLink(
                                    LinkAnnotation.Clickable(
                                        tag = jump,
                                        styles = TextLinkStyles(style = SpanStyle(color = Color(0xFF00AEEC))),
                                        linkInteractionListener = { onLink(jump, v) },
                                    ),
                                ) { append(v) }
                            } else {
                                val jump = "bilibili://search?keyword=$enc"
                                withLink(
                                    LinkAnnotation.Clickable(
                                        tag = jump,
                                        styles = TextLinkStyles(style = SpanStyle(color = Color(0xFFFB7299))),
                                        linkInteractionListener = { onLink(jump, v) },
                                    ),
                                ) { append(v) }
                            }
                        }
                    last = m.range.last + 1
                }
                if (last < entry.text.length) append(entry.text.substring(last))
            }
        }
    }
    BasicText(
        annotated,
        style = AppText.normal(14f).copy(color = AppColors.primary, lineHeight = 21.sp),
        maxLines = 10,
        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        inlineContent = inlineMap,
    )
}

/** 最常访问：本地记的常看 UP，不够 5 个就先用动态流里出现的人顶着，别让这一栏空着。 */
private fun visitedUps(items: List<DynamicEntry>): List<FrequentUps.Up> {
    val out = ArrayList<FrequentUps.Up>(5)
    FrequentUps.top(5).forEach { up -> if (up.mid > 0L) out.add(up) }
    if (out.size < 5) {
        for (entry in items) {
            if (out.size >= 5) break
            val mid = entry.authorMid
            if (mid <= 0L || out.any { it.mid == mid }) continue
            out.add(FrequentUps.Up(mid = mid, name = entry.authorName, face = entry.authorFace))
        }
    }
    return out
}

/**
 * 动态页最上面的「最常访问」：跟官方一样一排头像，正在直播的人外面套一圈主题色、右下角亮个点。
 * 右上角「N人直播中 · 更多」进关注的直播列表；点头像直播中直接进直播间，否则进 UP 空间。
 */
@Composable
private fun VisitBlock(
    visited: List<FrequentUps.Up>,
    live: List<com.lihuan.bili.data.LiveFollow>,
    onOpenUser: (Long, String, String) -> Unit,
    onOpenLive: (Long, String) -> Unit,
    onMoreLive: (() -> Unit)?,
) {
    val accent = AppColors.accent
    val liveRooms = remember(live) { live.associateBy { it.mid } }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(AppColors.card)
            .padding(horizontal = 12.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText(
                "最常访问",
                style = AppText.title(15.5f).copy(color = AppColors.primary),
            )
            Spacer(Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        // 一屏正好 5 个：等分宽度，长名字换行也不会把第 5 个挤到屏幕外
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            visited.take(5).forEach { up ->
                val room = liveRooms[up.mid]
                // 头像的矩形也记一笔：点直播中的头像进直播间，要从这颗头像展开
                var faceBounds by remember {
                    mutableStateOf(androidx.compose.ui.geometry.Rect.Zero)
                }
                Column(
                    Modifier
                        .weight(1f)
                        .onGloballyPositioned { faceBounds = it.boundsInWindow() }
                        .clickable {
                            Haptics.tick()
                            if (room != null) {
                                com.lihuan.bili.ui.NavGeo.remember(faceBounds, up.face)
                                onOpenLive(room.roomId, room.title)
                            } else {
                                onOpenUser(up.mid, up.name, up.face)
                            }
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box {
                        FeedImage(
                            up.face,
                            Modifier
                                .size(50.dp)
                                .clip(CircleShape)
                                .then(
                                    if (room != null) Modifier.border(2.dp, accent, CircleShape)
                                    else Modifier,
                                ),
                            CircleShape,
                        )
                        if (room != null) {
                            Box(
                                Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(13.dp)
                                    .clip(CircleShape)
                                    .background(accent)
                                    .border(1.5.dp, Color.White, CircleShape),
                            )
                        }
                    }
                    Spacer(Modifier.height(5.dp))
                    BasicText(
                        up.name.ifBlank { "UP 主" },
                        style = AppText.normal(10.5f).copy(
                            color = AppColors.primary,
                            textAlign = TextAlign.Center,
                        ),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            // 不足 5 个时占位，别让剩下的头像被拉宽
            repeat((5 - visited.take(5).size).coerceAtLeast(0)) {
                Spacer(Modifier.weight(1f))
            }
        }
    }
}

/**
 * 动态页最上面那条「正在直播」：头像 + 名字，点一下直接进直播间。
 * 只显示此刻真的在播的，一个都没有就整条不画。
 */
@Composable
private fun LiveStrip(
    list: List<com.lihuan.bili.data.LiveFollow>,
    onOpenLive: (Long, String) -> Unit,
) {
    // 这一排的来源有三路（批量查 uids / 动态流里的直播卡 / 上次落盘的缓存），
    // 后两路可能只有房间号和 uid，没有头像没有昵称，画出来就是几个空灰圈。
    // 先把能补的补上：按 uid 问一次公开的直播主信息，拿到昵称和头像。
    val brief = remember { androidx.compose.runtime.mutableStateMapOf<Long, Pair<String, String>>() }
    val shown = remember(list) { list.filter { it.face.isNotBlank() || it.mid > 0L } }
    LaunchedEffect(list) {
        shown.forEach { up ->
            if (up.mid > 0L && (up.face.isBlank() || up.uname.isBlank()) && brief[up.mid] == null) {
                com.lihuan.bili.data.BiliApi.liveUserBrief(up.mid)?.let { brief[up.mid] = it }
            }
        }
    }
    Column {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(shown, key = { "live" + it.roomId }) { up ->
                val fix = brief[up.mid]
                val face = up.face.ifBlank { fix?.second.orEmpty() }
                val name = up.uname.ifBlank { fix?.first.orEmpty() }
                var liveFaceBounds by remember {
                    mutableStateOf(androidx.compose.ui.geometry.Rect.Zero)
                }
                Column(
                    Modifier
                        .width(66.dp)
                        .onGloballyPositioned { liveFaceBounds = it.boundsInWindow() }
                        .clickable {
                            Haptics.tick()
                            com.lihuan.bili.ui.NavGeo.remember(liveFaceBounds, face)
                            onOpenLive(up.roomId, up.title)
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box {
                        // 头像底下垫一层「名字首字」：图没下来/下不下来时也不是一块空灰，
                        // 所以 FeedImage 的占位色这里要透明，让底下的首字透出来
                        Box(
                            Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFF7DEE3))
                                .border(2.dp, Color(0xFFFF3B30), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText(
                                name.take(1).ifBlank { "直" },
                                style = AppText.title(19f).copy(color = Color(0xFFFF3B30)),
                            )
                        }
                        FeedImage(
                            face,
                            Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .border(2.dp, Color(0xFFFF3B30), CircleShape),
                            CircleShape,
                            placeholder = Color.Transparent,
                        )
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .clip(RoundedCornerShape(50))
                                .background(Color(0xFFFF3B30))
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        ) {
                            BasicText(
                                "直播中",
                                style = AppText.normal(7.5f).copy(color = Color.White),
                            )
                        }
                    }
                    Spacer(Modifier.height(5.dp))
                    BasicText(
                        name.ifBlank { "UP 主" },
                        style = AppText.normal(10.5f).copy(color = AppColors.primary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * 动态卡里的静音预览：只为「停一会儿就自己动」这件事。
 * 音量固定 0，拉流失败就什么也不做，封面继续留着，不会冒出黑块或两路声音。
 */
@Composable
private fun DynamicVideoPreview(bvid: String, cid: Long, modifier: Modifier = Modifier) {
    val holder = remember(bvid) {
        com.lihuan.bili.player.PlayerHolder.slotPlayer(lean = false)
    }
    DisposableEffect(bvid) {
        onDispose {
            runCatching { holder.pause() }
            runCatching { holder.release() }
        }
    }
    AndroidView(
        factory = { ctx ->
            (android.view.LayoutInflater.from(ctx)
                .inflate(com.lihuan.bili.R.layout.player_view, null) as androidx.media3.ui.PlayerView).apply {
                useController = false
                // 遮挡层透明：首帧还没出来时露出下面的封面，不会先黑一下
                setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                player = holder
            }
        },
        modifier = modifier,
    )
    LaunchedEffect(bvid, cid) {
        val realCid = if (cid > 0L) cid else {
            runCatching { BiliApi.videoDetail(bvid)?.cid ?: 0L }.getOrDefault(0L)
        }
        if (realCid <= 0L) return@LaunchedEffect
        // 预览只要最省的一档：不用 1080P，跑起来不卡就行
        val src = runCatching { BiliApi.playSource(bvid, realCid, 32) }.getOrNull()
            ?: return@LaunchedEffect
        if (src.qualities.isEmpty()) return@LaunchedEffect
        val qn = src.qualities.minByOrNull { it.qn }?.qn ?: return@LaunchedEffect
        runCatching {
            holder.volume = 0f
            holder.repeatMode = androidx.media3.common.Player.REPEAT_MODE_ONE
            holder.setMediaSource(
                com.lihuan.bili.player.PlayerHolder.slotSource(src, qn, "", "", "", bvid)
            )
            holder.prepare()
            holder.playWhenReady = true
        }
    }
}

/**
 * 分享面板：上半截是「带一句评论转发到自己的动态」，下半截是分享到 QQ / 微信 / 朋友圈。
 * 版式照官方那张转发面板，配色还用 App 自己的。
 */
@Composable
fun DynamicShareSheet(
    entry: DynamicEntry,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember(entry.id) { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    BackHandler(enabled = true) { onDismiss() }

    val link = when {
        entry.video != null && entry.video.bvid.isNotBlank() ->
            "https://www.bilibili.com/video/${entry.video.bvid}"
        entry.articleUrl.isNotBlank() -> entry.articleUrl
        entry.id.isNotBlank() -> "https://t.bilibili.com/${entry.id}"
        else -> ""
    }
    val shareText = buildString {
        val body = entry.text.ifBlank { entry.video?.title.orEmpty() }
        if (body.isNotBlank()) append(body.take(70)).append('\n')
        if (link.isNotBlank()) append(link)
    }

    fun toast(msg: String) {
        android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
    }

    // 视频动态也能出「分享图」：和视频详情页同一个面板。
    // 转发来的视频动态自己不带 video，得往 forwardVideo 里找，否则分享面板里连「分享图」入口都没有
    val video = entry.video ?: entry.forwardVideo
    // 转发动态的 bvid 有时只在 forwardBv / 正文节点里，按顺序兜一遍
    val videoBv = video?.bvid.orEmpty().ifBlank {
        entry.forwardBv.ifBlank {
            Regex("BV[0-9A-Za-z]{10}").find(
                entry.richText.joinToString(" ") { it.jumpUrl } + " " + entry.forwardUrl,
            )?.value.orEmpty()
        }
    }
    // 能拿去当封面的图：视频封面 + 本条图文 + 转发图文 + 专栏封面。
    // 分享图到底用哪张，面板里让用户自己点，官方也是可选封面的
    val covers = remember(entry.id) {
        buildList {
            video?.cover?.takeIf { it.isNotBlank() }?.let { add(it) }
            addAll(entry.images)
            addAll(entry.forwardImages)
            addAll(entry.articleCovers)
        }.distinct()
    }
    var coverPick by remember(entry.id) { mutableIntStateOf(0) }
    val thumb = covers.getOrNull(coverPick).orEmpty()
    val hasVideo = videoBv.isNotBlank()
    val canCard = hasVideo || covers.isNotEmpty() || entry.text.isNotBlank()
    var cardBusy by remember(entry.id) { mutableStateOf(false) }
    var cardFile by remember(entry.id) { mutableStateOf<java.io.File?>(null) }
    var cardBvid by remember(entry.id) { mutableStateOf("") }
    var cardLink by remember(entry.id) { mutableStateOf("") }

    fun buildCard() {
        if (cardBusy || !canCard) return
        Haptics.tick()
        cardBusy = true
        toast("正在生成分享图…")
        val dynUrl = if (entry.id.isNotBlank()) "https://t.bilibili.com/${entry.id}" else link
        scope.launch {
            val f = runCatching {
                if (hasVideo) {
                    com.lihuan.bili.ui.video.ShareCard.build(
                        context = context,
                        bvid = videoBv,
                        title = video?.title?.ifBlank { entry.text } ?: entry.text,
                        cover = thumb.ifBlank { video?.cover.orEmpty() },
                        upName = video?.upName?.ifBlank { entry.authorName } ?: entry.authorName,
                        views = video?.views ?: 0L,
                        danmaku = video?.danmaku ?: 0L,
                        durationSec = (video?.durationSec ?: 0).toLong(),
                        pubDate = video?.pubDate ?: entry.time,
                        linkUrl = "https://www.bilibili.com/video/$videoBv",
                    )
                } else {
                    // 图文动态：同一张卡，只是二维码指向动态、数据行改成「动态 · 作者」
                    com.lihuan.bili.ui.video.ShareCard.build(
                        context = context,
                        bvid = "",
                        title = entry.text.ifBlank { entry.articleTitle }.ifBlank { "这条动态" },
                        cover = thumb,
                        upName = entry.authorName,
                        views = 0L,
                        danmaku = 0L,
                        durationSec = 0L,
                        pubDate = entry.time,
                        linkUrl = dynUrl,
                        footerTip = "扫码看这条动态",
                        statsText = "动态 · ${entry.authorName.ifBlank { "UP 主" }}",
                        fileKey = "dyn-${entry.id.ifBlank { "x" }}",
                    )
                }
            }.getOrNull()
            cardBusy = false
            if (f != null) {
                cardBvid = videoBv
                cardLink = if (hasVideo) "https://www.bilibili.com/video/$videoBv" else dynUrl
                cardFile = f
            } else {
                toast("分享图生成失败")
            }
        }
    }

    // 定向到某个 App 的纯文本分享：没装就退回系统分享面板，绝不能点了没反应
    fun shareTo(pkg: String, label: String) {
        val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(android.content.Intent.EXTRA_TEXT, shareText)
        }
        val targeted = android.content.Intent(send).setPackage(pkg)
        val ok = runCatching { context.startActivity(targeted); true }.getOrDefault(false)
        if (!ok) {
            toast("没装$label，改用系统分享")
            runCatching { context.startActivity(android.content.Intent.createChooser(send, "分享到")) }
        }
        onDismiss()
    }

    // 朋友圈没有开放的单向 Intent，只能把文案放剪贴板再把微信拉起来
    fun shareToMoments() {
        runCatching {
            val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("分享", shareText))
        }
        val launch = context.packageManager.getLaunchIntentForPackage("com.tencent.mm")
        val ok = launch != null && runCatching {
            context.startActivity(launch)
            true
        }.getOrDefault(false)
        toast(if (ok) "内容已复制，去朋友圈长按粘贴" else "内容已复制，去朋友圈粘贴")
        onDismiss()
    }

    fun doRepost() {
        if (sending) return
        if (!Session.isLogin) {
            toast("先登录再转发")
            return
        }
        sending = true
        scope.launch {
            val (ok, msg) = BiliApi.repostDynamic(entry.id, text)
            sending = false
            if (ok) {
                Haptics.tick()
                toast("已转发，可在「我的动态」看到")
                onDismiss()
            } else {
                toast(msg.ifBlank { "转发失败" })
            }
        }
    }

    val dim = if (AppColors.isDark) Color(0xFF26262A) else Color(0xFFF4F5F7)

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.34f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { onDismiss() },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                .background(AppColors.card)
                .imePadding()
                .navigationBarsPadding()
                // 面板本身吞掉点击，点空白不会把面板关掉
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {}
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText("分享", style = AppText.title(17f).copy(color = AppColors.primary))
                Spacer(Modifier.weight(1f))
                if (canCard) {
                    BasicText(
                        if (cardBusy) "生成中…" else "分享图",
                        style = AppText.normal(12.5f).copy(color = AppColors.accent),
                        modifier = Modifier
                            .clickable { buildCard() }
                            .padding(end = 14.dp),
                    )
                }
                BasicText(
                    "复制链接",
                    style = AppText.normal(12.5f).copy(color = AppColors.accent),
                    modifier = Modifier.clickable {
                        Haptics.tick()
                        runCatching {
                            val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                                as android.content.ClipboardManager
                            cm.setPrimaryClip(android.content.ClipData.newPlainText("链接", link))
                        }
                        toast("链接已复制")
                    },
                )
            }
            Spacer(Modifier.height(12.dp))

            // 被转发的原动态：让人确认自己转的是哪一条
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(dim)
                    .padding(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // 封面缩略：视频用封面，图文用第一张图。以前这块只有文字，
                    // 转的是哪条得靠标题猜，看不到封面
                    if (thumb.isNotBlank()) {
                        FeedImage(
                            thumb,
                            modifier = Modifier
                                .width(62.dp)
                                .aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(7.dp)),
                            shape = RoundedCornerShape(7.dp),
                        )
                        Spacer(Modifier.width(9.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        BasicText(
                            "@${entry.authorName.ifBlank { "UP 主" }}",
                            style = AppText.normal(12f).copy(color = AppColors.accent),
                        )
                        Spacer(Modifier.height(3.dp))
                        BasicText(
                            entry.text.ifBlank { video?.title.orEmpty() }.ifBlank { "这条动态" },
                            style = AppText.normal(12.5f).copy(color = AppColors.primary),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // 分享图用哪张封面：把这条动态里的图都摆出来，点一下换一张（官方也是可选封面）
            if (covers.size > 1) {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        "封面",
                        style = AppText.normal(12.5f).copy(color = AppColors.secondary),
                    )
                    Spacer(Modifier.width(10.dp))
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        items(covers.size) { idx ->
                            val picked = idx == coverPick
                            Box(
                                Modifier
                                    .size(width = 54.dp, height = 42.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .then(
                                        if (picked) Modifier
                                            .border(2.dp, AppColors.accent, RoundedCornerShape(7.dp))
                                        else Modifier
                                    )
                                    .clickable {
                                        Haptics.tick()
                                        coverPick = idx
                                    },
                            ) {
                                FeedImage(covers[idx], Modifier.fillMaxSize(), RoundedCornerShape(7.dp))
                            }
                        }
                    }
                }
            }

            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(dim)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                BasicTextField(
                    value = text,
                    onValueChange = { text = it.take(80) },
                    textStyle = AppText.normal(13f).copy(color = AppColors.primary),
                    cursorBrush = SolidColor(AppColors.accent),
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                    decorationBox = { inner ->
                        Box {
                            if (text.isEmpty()) {
                                BasicText(
                                    "说点什么…（可选）",
                                    style = AppText.normal(13f).copy(color = AppColors.secondary),
                                )
                            }
                            inner()
                        }
                    },
                )
            }

            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth()) {
                ShareChannel("Q", "QQ", Color(0xFF12B7F5)) { shareTo("com.tencent.mobileqq", "QQ") }
                ShareChannel("空", "QQ空间", Color(0xFFF5B800)) { shareTo("com.qzone", "QQ空间") }
                ShareChannel("微", "微信", Color(0xFF07C160)) { shareTo("com.tencent.mm", "微信") }
                ShareChannel("圈", "朋友圈", Color(0xFF3E9BE9)) { shareToMoments() }
            }

            Spacer(Modifier.height(14.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(RoundedCornerShape(50))
                    .background(if (sending) AppColors.accent.copy(alpha = 0.55f) else AppColors.accent)
                    .clickable { doRepost() },
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    if (sending) "转发中…" else "立即转发到我的动态",
                    style = AppText.title(14f).copy(color = Color.White),
                )
            }
            Spacer(Modifier.height(6.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .clip(RoundedCornerShape(50))
                    .clickable { onDismiss() },
                contentAlignment = Alignment.Center,
            ) {
                BasicText("取消", style = AppText.normal(13.5f).copy(color = AppColors.secondary))
            }
        }
    }

    cardFile?.let { f ->
        com.lihuan.bili.ui.video.ShareCardPreview(
            file = f,
            bvid = cardBvid,
            title = entry.text.ifBlank { video?.title.orEmpty() }.ifBlank { entry.articleTitle },
            upName = entry.authorName.ifBlank { video?.upName.orEmpty() },
            onDismiss = {
                cardFile = null
                onDismiss()
            },
            linkUrl = cardLink,
        )
    }
}

/** 分享渠道那一个圆图标：没有品牌图，就用品牌色 + 一个字，一眼能认出是哪个 App。 */
@Composable
private fun RowScope.ShareChannel(
    glyph: String,
    label: String,
    color: Color,
    onClick: () -> Unit,
) {
    Column(
        Modifier
            .weight(1f)
            .clip(RoundedCornerShape(12.dp))
            .clickable {
                Haptics.tick()
                onClick()
            }
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(color),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(glyph, style = AppText.title(16f).copy(color = Color.White))
        }
        Spacer(Modifier.height(6.dp))
        BasicText(label, style = AppText.normal(11.5f).copy(color = AppColors.secondary))
    }
}

/**
 * 用系统浏览器打开链接。
 * 本 App 没注册 http 的 VIEW intent，所以这里不会被自己接走，一定落到用户默认浏览器。
 * 极端情况下没装浏览器（或 intent 被拦）就提示一句，别让点击像没反应。
 */
private fun openInBrowser(context: android.content.Context, url: String) {
    val clean = url.trim()
    if (clean.isEmpty()) return
    val intent = android.content.Intent(
        android.content.Intent.ACTION_VIEW,
        android.net.Uri.parse(clean),
    ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }.onFailure {
        android.widget.Toast.makeText(context, "没找到可用的浏览器", android.widget.Toast.LENGTH_SHORT).show()
    }
}
