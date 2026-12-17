package com.lihuan.bili.ui.home

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import com.lihuan.bili.R
import com.lihuan.bili.data.HongguoAi
import com.lihuan.bili.data.HongguoLocal
import com.lihuan.bili.data.PayGate
import com.lihuan.bili.data.Session
import com.lihuan.bili.data.Settings
import com.lihuan.bili.ui.components.Adaptive
import com.lihuan.bili.ui.components.Chip
import com.lihuan.bili.ui.components.FeedImage
import com.lihuan.bili.ui.components.HintBox
import com.lihuan.bili.ui.components.RefreshBox
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 首页「AI剧」分区（22.95）：内容全部来自红果短剧。
 *
 * 榜单分两种：推荐/热播/新剧/必看 是红果「AI剧」自己的榜；热搜/话题/预约 直接取红果
 * 全局热搜（hotSearch），跟红果 App 里的热搜榜是同一份数据。另外这里能把红果全库搜一遍。
 */
@Composable
fun AiDramaFeed(
    padding: PaddingValues,
    homeReset: Int = 0,
    onOpenVideo: (String, String) -> Unit = { _, _ -> },
    onOpenUser: (Long, String, String) -> Unit = { _, _, _ -> },
    /** 试用窗点「返回」时走这条：关掉分区浮层，回用户原来那一屏 B 站 */
    onLeave: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // 付费门槛：进分区先拉云端解锁名单，名单里没这个 uid 就只看二维码
    var payStamp by remember { mutableStateOf(0) }
    // ★ 25.08：点了「试用」之后要立刻重算一次门口三态，不用等下次进分区
    var trialStamp by remember { mutableStateOf(0) }
    var verifying by remember { mutableStateOf(false) }
    // 首页「回顶」计数器：只处理递增，别让"第一次进入/重新组合"也当成一次回顶，
    // 那样每切回 AI 分区都会整表重拉一遍（转圈、卡、还费流量）
    var handledReset by remember { mutableStateOf(homeReset) }
    // ★ 25.14：这一趟名单刷完没有 —— 没刷完不下结论，别先弹试用窗把人吓一跳
    var gateReady by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.withTimeoutOrNull(4_000) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                PayGate.refreshRemoteThrottled(context)
                PayGate.settleTrial(context)
            }
        }
        gateReady = true
        payStamp++
    }
    // 门口三态：OPEN 直接进 / ASK_TRIAL 弹试用说明 / PAYWALL 捐赠墙。
    // 已捐赠、白名单、管理员压根不会走到试用这一支
    val gate = remember(payStamp, trialStamp, Session.stateVersion) { PayGate.gate(context) }
    // 名单还在路上、本地这份又不认这个人：先显示一行提示，等刷新落地再判
    if (!gateReady && gate != PayGate.Gate.OPEN) {
        androidx.compose.foundation.layout.Box(
            Modifier.fillMaxSize().padding(padding),
            contentAlignment = androidx.compose.ui.Alignment.Center,
        ) {
            androidx.compose.foundation.text.BasicText(
                "正在核对解锁名单…",
                style = androidx.compose.ui.text.TextStyle(
                    color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.7f),
                    fontSize = 14.sp,
                ),
            )
        }
        return
    }
    when (gate) {
        PayGate.Gate.ASK_TRIAL -> {
            TrialDialog(
                onBack = onLeave,
                onStart = {
                    PayGate.startTrial(context)
                    trialStamp++
                    Toast.makeText(
                        context,
                        "试用已开始，${PayGate.trialText()}内可以随便进",
                        Toast.LENGTH_SHORT,
                    ).show()
                },
            )
            return
        }
        PayGate.Gate.PAYWALL -> {
            PayWall(
                padding = padding,
                verifying = verifying,
                trialEnded = remember(payStamp, trialStamp) { PayGate.trialEnded(context) },
                onVerify = {
                    if (!verifying) {
                        scope.launch {
                            verifying = true
                            val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                PayGate.refreshRemote(context)
                            }
                            verifying = false
                            payStamp++
                            if (!ok) {
                                Toast.makeText(context, "名单暂时拉不到，检查网络再试", Toast.LENGTH_SHORT).show()
                            } else if (PayGate.needPay(context)) {
                                // ★ 25.09：照实说 —— 没拉到名单的人以前只被告知「退出重进」，
                                // 其实问题在 uid 没进文件，退多少次都没用
                                Toast.makeText(
                                    context,
                                    "名单里还没有 uid ${Session.mid}，GitHub 上的号码对不对？",
                                    Toast.LENGTH_LONG,
                                ).show()
                            }
                        }
                    }
                },
            )
            return
        }
        else -> {}
    }
    // 试用快到期：★ 25.15 起两天里只在最后半小时提一次（用户嫌每次进分区都弹）
    LaunchedEffect(Unit) {
        if (PayGate.trialWarnDue(context)) {
            PayGate.markTrialWarned(context)
            Toast.makeText(
                context,
                "试用还剩 ${PayGate.leftText(PayGate.trialLeft(context))}，到期后要解锁才能进",
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    // AI 剧封面本来就大，固定至少三列：一屏能多看几部，别跟着全站双列设置走
    val columns = maxOf(Adaptive.listColumns(), 3)
    // ★ 25.63.83：AI剧 下面分两个大分区 —— 红果剧 / 红果漫剧，各自的四个小分区都一样
    //   （推荐榜 / 热播榜 / 新剧榜 / 预约榜），数据都取自红果同一套榜单接口，只是 content 不同。
    var content by remember { mutableStateOf(HongguoAi.COMIC) }
    // 进来先用上次的榜单和列表铺界面，网络在背后补，不再每次切页都白屏等一遍
    val startBoard = AiFeedCache.board?.takeIf { it.content == content }
        ?: AiFeedCache.boards?.firstOrNull { it.content == content }
        ?: HongguoAi.defaultsOf(content).first()
    val gridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = AiFeedCache.scroll(startBoard.id),
    )

    var boards by remember {
        mutableStateOf(
            AiFeedCache.boards?.takeIf { b -> b.isNotEmpty() && b.first().content == startBoard.content }
                ?: HongguoAi.defaultsOf(startBoard.content)
        )
    }
    var board by remember { mutableStateOf(startBoard) }
    var list by remember { mutableStateOf(AiFeedCache.items(startBoard.id) ?: emptyList()) }
    var cursor by remember { mutableStateOf(AiFeedCache.cursor(startBoard.id)) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var loadedOnce by remember { mutableStateOf(AiFeedCache.items(startBoard.id) != null) }
    var detail by remember { mutableStateOf<HongguoAi.Drama?>(null) }
    // 要删的那一条（已预约 / 预约已上新 / 收藏 / 历史 四个本地分区才有）
    var askDelete by remember { mutableStateOf<HongguoAi.Drama?>(null) }
    // ★ 25.63.66：四个本地分区（已预约 / 预约已上新 / 收藏 / 历史）支持多选，一次删多条
    var selectMode by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<Set<String>>(emptySet()) }
    var askDeleteMany by remember { mutableStateOf(false) }
    var recFeed by remember { mutableStateOf(false) }
    var topics by remember { mutableStateOf(AiFeedCache.topics(startBoard.id)) }

    var keyword by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<HongguoAi.Drama>>(emptyList()) }
    var searchCursor by remember { mutableStateOf<String?>(null) }
    var searching by remember { mutableStateOf(false) }
    var searchDone by remember { mutableStateOf(false) }
    var searchFailed by remember { mutableStateOf(false) }

    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var favIds by remember { mutableStateOf(HongguoLocal.favorites(context).map { it.seriesId }.toSet()) }

    // 输入联想：打一个字就弹红果候选词，点一下直接搜
    LaunchedEffect(keyword) {
        val k = keyword.trim()
        if (k.isEmpty() || k == query) {
            suggestions = emptyList()
            return@LaunchedEffect
        }
        delay(150)
        suggestions = HongguoAi.suggest(context, k)
    }

    // 「已预约 / 预约已上新」：只看本机预约过的那几季，集数 0 = 还没上线，>0 = 已上新
    // ★ 25.49.25：上线就**立刻落盘**（HongguoLocal.markOnline），并把本地记住的集数也算数 ——
    // 以前只认这一趟接口回的集数，网络一抖回 0 集，用户明明预约的剧都播了，
    // 还一直挂在「预约中」，「预约已上新」永远是空的
    suspend fun fetchSubscribed(online: Boolean): Pair<List<HongguoAi.Drama>, String?> {
        val subs = HongguoLocal.subscriptions(context)
        if (subs.isEmpty()) return emptyList<HongguoAi.Drama>() to null
        val counts = HongguoAi.onlineEpisodes(context, subs.map { it.seriesId })
        // ★ 25.63.85：本机看过这一季的任意一集 —— 这才是「真的上线了」的铁证
        val seen = runCatching { HongguoLocal.history(context).map { it.seriesId }.toSet() }
            .getOrDefault(emptySet())
        val out = subs.mapNotNull { d ->
            val n = counts[d.seriesId] ?: 0
            // ★ 25.63.85 修「预约中的剧自己跑到『预约已上新』」：
            //   旧判定是 maxOf(接口集数, 本地记的集数) > 0 就算已上新。可红果对**还没开播的季**
            //   照样给整季总集数（截图里那几部就是 144/145/151 集），于是刚预约完就被挪到
            //   「预约已上新」，而详情卡还写着「已预约 · 发布时间暂无」，自相矛盾。
            //   现在只认两种硬信号：
            //     ① 剧集说明里写过上线/开播日期，且这个日期已经过了；
            //     ② 本机真的看过这一季的某一集（历史里有它）。
            //   都不满足 = 还在预约中，老老实实留在「已预约」。
            val released = (n > 0 && releaseAtPassed(d)) || d.seriesId in seen
            if (released && n > 0) runCatching { HongguoLocal.markOnline(context, d.seriesId, n) }
            if (released != online) return@mapNotNull null
            val head = seasonLabel(d.title).ifBlank { d.title }
            d.copy(
                episodeCount = if (released) maxOf(n, d.episodeCount) else d.episodeCount,
                score = if (online) "$head · 已上新 · 全 ${maxOf(n, d.episodeCount)} 集"
                else "$head · 预约中 · 发布时间 ${releaseTimeText(d)}",
            )
        }
        return out to null
    }

    suspend fun fetchBoard(target: HongguoAi.Board, reset: Boolean, silent: Boolean = false) {
        if (loading && !reset && !silent) return
        if (!silent) {
            loading = true
            failed = false
        }
        val result = runCatching {
            when (target.kind) {
                HongguoAi.Kind.HOT -> HongguoAi.hotList(context) to null
                HongguoAi.Kind.BOOK -> HongguoAi.bookingList(context) to null
                HongguoAi.Kind.REC -> HongguoAi.randomPicks(context) to null
                HongguoAi.Kind.FAV -> HongguoLocal.favorites(context) to null
                HongguoAi.Kind.HIST -> HongguoLocal.history(context) to null
                HongguoAi.Kind.TOPIC -> {
                    topics = HongguoAi.topics(context)
                    emptyList<HongguoAi.Drama>() to null
                }
                HongguoAi.Kind.SUBED -> fetchSubscribed(false)
                HongguoAi.Kind.SUBOK -> fetchSubscribed(true)
                HongguoAi.Kind.RANK -> HongguoAi.page(
                    context,
                    target.id,
                    if (reset) null else cursor,
                    target.content,
                )
            }
        }
        result.onSuccess { pair ->
            // 切榜期间旧请求晚回来：内容已经不是当前榜的了，直接扔掉，别把列表刷回去
            if (target.id != board.id) return@onSuccess
            val items = pair.first
            if (target.kind == HongguoAi.Kind.TOPIC) AiFeedCache.putTopics(target.id, topics)
            val same = reset && list.size == items.size &&
                list.map { it.seriesId } == items.map { it.seriesId }
            list = if (same) list else if (reset) items else {
                val known = list.map { it.seriesId }.toSet()
                list + items.filter { it.seriesId !in known }
            }
            cursor = pair.second
            loadedOnce = true
            AiFeedCache.put(target.id, list, pair.second)
        }.onFailure {
            if (target.id != board.id) return@onFailure
            failed = true
            if (reset) list = emptyList()
        }
        if (!silent) loading = false
    }

    suspend fun doSearch(reset: Boolean) {
        val q = query.trim()
        if (q.isBlank()) return
        if (searching && !reset) return
        searching = true
        searchFailed = false
        var nextCursor: String? = null
        val result = runCatching { HongguoAi.search(context, q, if (reset) null else searchCursor) }
        result.onSuccess { pair ->
            results = if (reset) pair.first else {
                val known = results.map { it.seriesId }.toSet()
                (results + pair.first.filter { it.seriesId !in known }).sortedWith(
                    compareByDescending<HongguoAi.Drama> { it.createdAt }
                        .thenByDescending { it.seasonIndex },
                )
            }
            searchCursor = pair.second
            nextCursor = pair.second
            searchDone = true
        }.onFailure {
            searchFailed = true
            if (reset) results = emptyList()
        }
        searching = false
        // 第一页只有两三条，别让用户自己滑：后台再续一页，续完就停
        if (reset && nextCursor != null) {
            scope.launch { doSearch(false) }
        }
    }

    fun submitSearch() {
        val q = keyword.trim()
        if (q.isBlank()) {
            keyword = ""
            query = ""
            results = emptyList()
            searchCursor = null
            searchDone = false
            return
        }
        query = q
        searchCursor = null
        searchDone = false
        // 搜过的词先把上次那页铺上去，网络结果回来再替换，点搜索不再先空一下
        results = HongguoAi.cachedSearch(q) ?: emptyList()
        scope.launch {
            runCatching { gridState.scrollToItem(0) }
            doSearch(true)
        }
    }

    LaunchedEffect(Unit) {
        // 切回 AI剧 时：有缓存就直接铺界面，最多隔几分钟静默补一次数据，不再整页重拉
        // ★ 25.49.25：「已预约 / 预约已上新」这两个榜**不吃缓存** —— 预约的剧什么时候上线
        // 跟 10 分钟缓存没关系，用户进来看见还挂着「预约中」就是错的
        if (loadedOnce) {
            val statusBoard = board.kind == HongguoAi.Kind.SUBED || board.kind == HongguoAi.Kind.SUBOK
            if (statusBoard || AiFeedCache.age(board.id) > 10 * 60_000L) {
                fetchBoard(board, true, silent = true)
            }
            return@LaunchedEffect
        }
        // 榜单列表也是缓存：有了就不再请求红果的榜单接口，芯片和内容都能立刻出来
        // ★ 25.63.83：缓存要跟当前大分区同源，别拿漫剧的四榜去铺红果剧
        val cachedBoards = AiFeedCache.boards?.takeIf { it.isNotEmpty() && it.first().content == content }
        if (cachedBoards != null && cachedBoards.isNotEmpty()) {
            boards = cachedBoards
            val first = board.takeIf { b -> cachedBoards.any { it.id == b.id } } ?: cachedBoards.first()
            board = first
            // 这个榜的剧集缓存还在：直接把缓存铺上，不发请求；只对超过 10 分钟的静默补一次
            if (AiFeedCache.items(first.id) == null) {
                fetchBoard(first, true)
            } else if (AiFeedCache.age(first.id) > 10 * 60_000L) {
                delay(1200)
                if (board.id == first.id) fetchBoard(first, true, silent = true)
            }
            return@LaunchedEffect
        }
        val remote = HongguoAi.boards(context, content)
        if (remote.isNotEmpty()) {
            boards = remote
            AiFeedCache.boards = remote
        }
        val first = board.takeIf { b -> remote.any { it.id == b.id } }
            ?: boards.firstOrNull { it.kind == HongguoAi.Kind.RANK && it.name.contains("推荐") }
            ?: boards.first()
        board = first
        fetchBoard(first, true)
        // 推荐就是短视频：第一次进 AI剧 直接把竖屏推荐流拉起来
        if (first.kind == HongguoAi.Kind.REC && list.isNotEmpty()) recFeed = true
    }

    // 记住当前在哪个榜、滑到第几行，下次进来原位接上
    LaunchedEffect(boards, board, gridState) {
        AiFeedCache.boards = boards
        AiFeedCache.board = board
        snapshotFlow { gridState.firstVisibleItemIndex }
            .collect { AiFeedCache.putScroll(board.id, it) }
    }

    LaunchedEffect(homeReset) {
        // 只在底栏「首页」被真的再点一次时回顶重拉；初次组合、从别的 tab 滑回来都不动
        if (homeReset == handledReset) return@LaunchedEffect
        handledReset = homeReset
        gridState.scrollToItem(0)
        if (query.isBlank()) fetchBoard(board, true) else doSearch(true)
    }

    val listSize by rememberUpdatedState(if (query.isBlank()) list.size else results.size)
    LaunchedEffect(gridState, cursor, board, query, searchCursor) {
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last ->
                if (last >= listSize - 2) {
                    if (query.isBlank()) {
                        if (cursor != null && !loading) fetchBoard(board, false)
                    } else {
                        if (searchCursor != null && !searching) doSearch(false)
                    }
                }
            }
    }

    RefreshBox(
        refreshing = loading && loadedOnce,
        onRefresh = {
            scope.launch { if (query.isBlank()) fetchBoard(board, true) else doSearch(true) }
        },
        modifier = Modifier.fillMaxSize(),
        indicatorTopPadding = padding.calculateTopPadding(),
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = gridState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = if (Settings.cardStyle) 8.dp else 10.dp,
                end = if (Settings.cardStyle) 8.dp else 10.dp,
                top = padding.calculateTopPadding() + 6.dp,
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalArrangement = Arrangement.spacedBy(if (Settings.cardStyle) 6.dp else 8.dp),
        ) {
            item(key = "head", span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth().padding(bottom = 2.dp)) {
                    // ★ 25.63.83：切大分区（红果剧 / 红果漫剧）。两个分区的四个小分区一模一样，
                    //   只是给红果接口的 content 不同，所以切过去先铺本地兜底四榜，再把服务端榜单补上。
                    fun pickContent(c: String) {
                        if (c == content) return
                        content = c
                        selectMode = false
                        picked = emptySet()
                        recFeed = false
                        keyword = ""
                        query = ""
                        results = emptyList()
                        failed = false
                        val fallback = HongguoAi.defaultsOf(c)
                        boards = fallback
                        val b0 = fallback.first()
                        board = b0
                        val cachedList = AiFeedCache.items(b0.id)
                        list = cachedList ?: emptyList()
                        cursor = AiFeedCache.cursor(b0.id)
                        loadedOnce = cachedList != null
                        gridState.requestScrollToItem(AiFeedCache.scroll(b0.id))
                        scope.launch {
                            val remote = HongguoAi.boards(context, c)
                            if (content != c) return@launch
                            if (remote.isNotEmpty()) {
                                boards = remote
                                AiFeedCache.boards = remote
                            }
                            val first = boards.firstOrNull { it.name.contains("推荐") } ?: boards.first()
                            board = first
                            val cl = AiFeedCache.items(first.id)
                            list = cl ?: emptyList()
                            cursor = AiFeedCache.cursor(first.id)
                            loadedOnce = cl != null
                            if (cl == null) fetchBoard(first, true)
                        }
                    }
                    // 顶部标题：跟首页那头一个风格（大标题 + 一行胶囊），
                    // 不再是一进来就一排白底边框的榜（那样跟首页完全两个样）
                    Row(
                        Modifier.fillMaxWidth().padding(start = 4.dp, top = 10.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicText(
                            "AI剧",
                            style = AppText.title(26f).copy(
                                color = AppColors.primary,
                                fontWeight = FontWeight.Bold,
                            ),
                        )
                        Spacer(Modifier.width(8.dp))
                        BasicText(
                            "🎬",
                            style = AppText.normal(18f),
                        )
                        Spacer(Modifier.weight(1f))
                        // 两个大分区切换
                        listOf(HongguoAi.AI to "红果剧", HongguoAi.COMIC to "红果漫剧").forEach { (c, name) ->
                            val on = content == c
                            BasicText(
                                name,
                                style = AppText.normal(12f, FontWeight.SemiBold)
                                    .copy(color = if (on) Color.White else AppColors.secondary),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (on) AppColors.primary else AppColors.card)
                                    .clickable { pickContent(c) }
                                    .padding(horizontal = 13.dp, vertical = 6.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                    }
                    // 榜单放最上面（用户要求：把下面那排「推荐榜/热播榜/新剧榜…」挪到页面顶部，
                    // 搜索框放到它们下面）
                    // 切分区：点胶囊、左右滑都用这一份逻辑（滑一下就是换榜）
                    fun pickBoard(b: HongguoAi.Board) {
                        // 换榜就退出多选，避免选中集串到另一个分区
                        if (b.id != board.id) {
                            selectMode = false
                            picked = emptySet()
                        }
                        if (b.kind == HongguoAi.Kind.REC) {
                            board = b
                            if (list.isEmpty()) {
                                scope.launch {
                                    fetchBoard(b, true)
                                    recFeed = true
                                }
                            } else {
                                recFeed = true
                            }
                        } else if (board.id != b.id) {
                            board = b
                            val cached = AiFeedCache.items(b.id)
                            list = cached ?: emptyList()
                            cursor = AiFeedCache.cursor(b.id)
                            loadedOnce = cached != null
                            topics = AiFeedCache.topics(b.id)
                            gridState.requestScrollToItem(AiFeedCache.scroll(b.id))
                            if (cached == null) {
                                scope.launch { fetchBoard(b, true) }
                            } else if (
                                b.kind == HongguoAi.Kind.SUBED || b.kind == HongguoAi.Kind.SUBOK ||
                                AiFeedCache.age(b.id) > 10 * 60_000L
                            ) {
                                // ★ 25.49.25：预约状态的两个榜每次切过来都重新问一遍，
                                // 不然「已经上线了还挂在预约中」这种错会一直贴着屏
                                scope.launch {
                                    delay(if (b.kind == HongguoAi.Kind.SUBED || b.kind == HongguoAi.Kind.SUBOK) 0 else 1000)
                                    if (board.id == b.id) fetchBoard(b, true, silent = true)
                                }
                            }
                        }
                    }
                    // 两行胶囊（用户说两行更好看）：全部露出、不再被屏幕裁掉；
                    // 在这一排上左右滑 = 上一个 / 下一个分区
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, start = 2.dp, end = 2.dp)
                            .pointerInput(boards.size) {
                                var acc = 0f
                                detectHorizontalDragGestures(
                                    onDragStart = { acc = 0f },
                                    onDragEnd = {
                                        val n = boards.size
                                        val i = boards.indexOfFirst { it.id == board.id }
                                        if (n > 1 && i >= 0 && kotlin.math.abs(acc) >= 48f) {
                                            val step = if (acc < 0f) 1 else -1
                                            pickBoard(boards[(i + step + n) % n])
                                        }
                                    },
                                ) { _, dx -> acc += dx }
                            },
                    ) {
                        boards.forEach { b ->
                            Chip(b.name, board.id == b.id) { pickBoard(b) }
                        }
                    }
                    // ★ 25.63.66：已预约 / 预约已上新 / 收藏 / 历史 四个本地分区支持多选，一次删多条
                    if (query.isBlank() && (
                            board.kind == HongguoAi.Kind.SUBED || board.kind == HongguoAi.Kind.SUBOK ||
                                board.kind == HongguoAi.Kind.FAV || board.kind == HongguoAi.Kind.HIST
                            )) {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 8.dp, start = 2.dp, end = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (!selectMode) {
                                BasicText(
                                    "多选删除",
                                    style = AppText.normal(11.5f, FontWeight.Medium)
                                        .copy(color = AppColors.primary),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(AppColors.card)
                                        .clickable {
                                            selectMode = true
                                            picked = emptySet()
                                        }
                                        .padding(horizontal = 14.dp, vertical = 7.dp),
                                )
                            } else {
                                BasicText(
                                    "全选",
                                    style = AppText.normal(11.5f, FontWeight.Medium)
                                        .copy(color = AppColors.primary),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(AppColors.card)
                                        .clickable {
                                            val ids = list.map { it.seriesId }.toSet()
                                            picked = if (picked.size == ids.size) emptySet() else ids
                                        }
                                        .padding(horizontal = 12.dp, vertical = 7.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                BasicText(
                                    "删除 ${picked.size}",
                                    style = AppText.normal(11.5f, FontWeight.SemiBold)
                                        .copy(color = if (picked.isEmpty()) AppColors.secondary else Color.White),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(
                                            if (picked.isEmpty()) AppColors.card else Color(0xFFFF5C8A),
                                        )
                                        .clickable(enabled = picked.isNotEmpty()) { askDeleteMany = true }
                                        .padding(horizontal = 14.dp, vertical = 7.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                BasicText(
                                    "取消",
                                    style = AppText.normal(11.5f).copy(color = AppColors.secondary),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(AppColors.card)
                                        .clickable {
                                            selectMode = false
                                            picked = emptySet()
                                        }
                                        .padding(horizontal = 12.dp, vertical = 7.dp),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(50))
                            .background(AppColors.card)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicText(
                            "🔍",
                            style = AppText.normal(11.5f),
                        )
                        Spacer(Modifier.width(7.dp))
                        Box(Modifier.weight(1f)) {
                            if (keyword.isBlank()) {
                                BasicText(
                                    if (query.isBlank()) "搜红果剧名 / 演员 / 分类" else query,
                                    style = AppText.normal(12.5f)
                                        .copy(color = AppColors.secondary.copy(alpha = 0.7f)),
                                )
                            }
                            BasicTextField(
                                value = keyword,
                                onValueChange = { keyword = it },
                                singleLine = true,
                                textStyle = AppText.normal(12.5f).copy(color = AppColors.primary),
                                cursorBrush = SolidColor(AppColors.accent),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { submitSearch() }),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (keyword.isNotBlank() || query.isNotBlank()) {
                            BasicText(
                                "✕",
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable {
                                        keyword = ""
                                        query = ""
                                        results = emptyList()
                                        searchCursor = null
                                        searchDone = false
                                    }
                                    .padding(horizontal = 6.dp),
                                style = TextStyle(color = AppColors.secondary, fontSize = 13.sp),
                            )
                        }
                    }

                    if (keyword.isNotBlank() && keyword.trim() != query && suggestions.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        ) {
                            suggestions.take(8).forEach { s ->
                                Chip(s, false) {
                                    keyword = s
                                    submitSearch()
                                    suggestions = emptyList()
                                }
                            }
                        }
                    }

                    if (query.isBlank()) {
                        if (board.kind == HongguoAi.Kind.TOPIC && topics.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            ) {
                                topics.forEach { t ->
                                    Chip(t.title, false) {
                                        keyword = t.query
                                        submitSearch()
                                    }
                                }
                            }
                        }
                        BasicText(
                            "数据来自红果漫剧。预约榜里点开还没上线的季可以预约，预约中的在「已预约」，上线后自动挪到「预约已上新」",
                            style = AppText.normal(11f).copy(color = AppColors.secondary.copy(alpha = 0.75f)),
                            modifier = Modifier.padding(top = 8.dp, start = 2.dp, end = 2.dp),
                        )
                    } else {
                        BasicText(
                            "在红果全库搜「$query」，结果按热度排，点剧集可以直接在应用内看",
                            style = AppText.normal(11f).copy(color = AppColors.secondary.copy(alpha = 0.75f)),
                            modifier = Modifier.padding(top = 8.dp, start = 2.dp, end = 2.dp),
                        )
                    }
                }
            }

            val shown = if (query.isBlank()) list else results
            if (query.isBlank() && board.kind == HongguoAi.Kind.REC && shown.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp, bottom = 8.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFF1E1E22))
                            .clickable { recFeed = true }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BasicText(
                                "▶",
                                style = AppText.normal(15f).copy(color = Color(0xFFFF5C8A)),
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                BasicText(
                                    "短视频推荐",
                                    style = AppText.title(13.5f).copy(color = Color.White),
                                )
                                BasicText(
                                    "上下滑随机刷剧，自动连播下一集",
                                    style = AppText.normal(11f).copy(color = Color(0xCCFFFFFF)),
                                )
                            }
                            BasicText(
                                "进入 ›",
                                style = AppText.normal(12f).copy(color = Color(0xCCFFFFFF)),
                            )
                        }
                    }
                }
            }
            // 推荐不再摆封面网格，直接进竖屏短视频流
            if (!(query.isBlank() && board.kind == HongguoAi.Kind.REC)) {
                // 只有这四个「本地记的」分区能删：已预约 / 预约已上新 / 收藏 / 历史
                val deletable = query.isBlank() && (
                    board.kind == HongguoAi.Kind.SUBED || board.kind == HongguoAi.Kind.SUBOK ||
                        board.kind == HongguoAi.Kind.FAV || board.kind == HongguoAi.Kind.HIST
                    )
                items(
                    shown,
                    key = { (if (query.isBlank()) "b:" else "s:") + it.seriesId },
                    // 同一槽位复用同一套卡片组合：切榜/滚动时少重建一大批节点
                    contentType = { "drama" },
                ) { d ->
                    DramaCard(
                        d = d,
                        fav = d.seriesId in favIds,
                        onFav = {
                            val added = HongguoLocal.toggleFavorite(context, d)
                            favIds = HongguoLocal.favorites(context).map { it.seriesId }.toSet()
                            if (board.kind == HongguoAi.Kind.FAV) {
                                list = HongguoLocal.favorites(context)
                            }
                            Toast.makeText(context, if (added) "已收藏" else "已取消收藏", Toast.LENGTH_SHORT).show()
                        },
                        onClick = {
                            if (selectMode) {
                                picked = if (d.seriesId in picked) picked - d.seriesId
                                else picked + d.seriesId
                            } else {
                                detail = d
                            }
                        },
                        onDelete = if (deletable && !selectMode) ({ askDelete = d }) else null,
                        selecting = selectMode,
                        selected = d.seriesId in picked,
                    )
                }
            }

            if (query.isBlank() && board.kind == HongguoAi.Kind.TOPIC && topics.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(
                        Modifier.fillMaxWidth().padding(top = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        BasicText(
                            "点上面的任意话题，直接用它在红果里搜剧",
                            style = AppText.normal(12f).copy(color = AppColors.secondary),
                        )
                    }
                }
            } else if (shown.isEmpty() && (if (query.isBlank()) loading else searching)) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(
                        Modifier.fillMaxWidth().padding(top = 48.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        BasicText(
                            if (query.isBlank()) "正在从红果拉「${board.name}」…" else "正在红果全库搜「$query」…",
                            style = AppText.normal(12.5f).copy(color = AppColors.secondary),
                        )
                    }
                }
            } else if (shown.isEmpty() && (if (query.isBlank()) loadedOnce else searchDone)) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    HintBox(
                        if (query.isBlank()) {
                            when {
                                failed -> "红果这次没返回内容，可能是网络问题，点一下重试"
                                board.kind == HongguoAi.Kind.FAV -> "还没有收藏，点封面右上角的♡就能收藏"
                                board.kind == HongguoAi.Kind.HIST -> "还没有观看记录，随便点一部开看就会记在这里"
                                board.kind == HongguoAi.Kind.SUBED -> "还没有预约的季，去「预约榜」点开 0 集的季，按预约就会出现在这里"
                                board.kind == HongguoAi.Kind.SUBOK -> "预约的季还没上新，上线后会自动从「已预约」挪到这里"
                                else -> "「${board.name}」暂时没有内容，换个榜看看"
                            }
                        } else if (searchFailed) {
                            "搜索没成功，检查下网络再试一次"
                        } else {
                            "红果里没搜到「$query」，换个关键词（剧名、演员、分类都行）"
                        },
                        "重新来一次",
                    ) {
                        scope.launch { if (query.isBlank()) fetchBoard(board, true) else doSearch(true) }
                    }
                }
            }

            // 推荐是短视频流，没有列表页，不显示「共 N 部 / 已经到底」这类尾巴
        }
    }

    if (recFeed) {
        HongguoRecommendOverlay(
            dramas = list.shuffled(),
            startIndex = 0,
            onClose = { recFeed = false },
            onDetail = { d ->
                recFeed = false
                detail = d
            },
        )
    }

    detail?.let { d ->
        DramaDetailDialog(d, onDismiss = { detail = null })
    }

    // 删除确认：只在四个本地分区出现，删完直接把列表和缓存一起改掉
    askDelete?.let { d ->
        val kind = board.kind
        ConfirmDeleteDialog(
            title = "删除「${d.title.take(22)}」",
            body = when (kind) {
                HongguoAi.Kind.FAV -> "从「收藏」里删掉这部剧？观看记录不受影响。"
                HongguoAi.Kind.HIST -> "从「历史」里删掉这条记录？再点开这部剧还会记回来。"
                else -> "取消这部剧的预约？「已预约」和「预约已上新」都不会再出现它。"
            },
            onOk = {
                when (kind) {
                    HongguoAi.Kind.FAV -> {
                        HongguoLocal.removeFavorite(context, d.seriesId)
                        favIds = HongguoLocal.favorites(context).map { it.seriesId }.toSet()
                        list = HongguoLocal.favorites(context)
                    }
                    HongguoAi.Kind.HIST -> {
                        HongguoLocal.removeHistory(context, d.seriesId)
                        list = HongguoLocal.history(context)
                    }
                    else -> {
                        HongguoLocal.removeSubscription(context, d.seriesId)
                        list = list.filterNot { it.seriesId == d.seriesId }
                    }
                }
                AiFeedCache.put(board.id, list, cursor)
                askDelete = null
                Toast.makeText(context, "已删除", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { askDelete = null },
        )
    }

    // 多选后的批量删除：一口气把选中的都删掉，列表和缓存同步
    if (askDeleteMany) {
        val kind = board.kind
        val n = picked.size
        ConfirmDeleteDialog(
            title = "删除选中的 $n 项",
            body = when (kind) {
                HongguoAi.Kind.FAV -> "从「收藏」里删掉这 $n 部剧？观看记录不受影响。"
                HongguoAi.Kind.HIST -> "从「历史」里删掉这 $n 条记录？再点开这部剧还会记回来。"
                else -> "取消这 $n 部剧的预约？「已预约」和「预约已上新」都不会再出现它们。"
            },
            onOk = {
                val ids = picked
                when (kind) {
                    HongguoAi.Kind.FAV -> {
                        ids.forEach { runCatching { HongguoLocal.removeFavorite(context, it) } }
                        favIds = HongguoLocal.favorites(context).map { it.seriesId }.toSet()
                        list = HongguoLocal.favorites(context)
                    }
                    HongguoAi.Kind.HIST -> {
                        ids.forEach { runCatching { HongguoLocal.removeHistory(context, it) } }
                        list = HongguoLocal.history(context)
                    }
                    else -> {
                        ids.forEach { runCatching { HongguoLocal.removeSubscription(context, it) } }
                        list = list.filterNot { it.seriesId in ids }
                    }
                }
                AiFeedCache.put(board.id, list, cursor)
                picked = emptySet()
                selectMode = false
                askDeleteMany = false
                Toast.makeText(context, "已删除 ${ids.size} 项", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { askDeleteMany = false },
        )
    }
}

/** 删一条本地记录前的确认框（跟整站深色风格一致，不用系统 AlertDialog） */
@Composable
private fun ConfirmDeleteDialog(
    title: String,
    body: String,
    onOk: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = true)) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(AppColors.card)
                .padding(18.dp),
        ) {
            BasicText(
                title,
                style = AppText.title(15f).copy(color = AppColors.primary),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            BasicText(
                body,
                style = AppText.normal(12.5f).copy(color = AppColors.secondary),
                modifier = Modifier.padding(top = 8.dp),
            )
            Row(
                Modifier.fillMaxWidth().padding(top = 16.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    "取消",
                    style = AppText.normal(13f).copy(color = AppColors.secondary),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                )
                Spacer(Modifier.width(8.dp))
                BasicText(
                    "删除",
                    style = AppText.normal(13f, FontWeight.SemiBold).copy(color = Color.White),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xFFFF5C8A))
                        .clickable(onClick = onOk)
                        .padding(horizontal = 16.dp, vertical = 7.dp),
                )
            }
        }
    }
}

@Composable
private fun DramaCard(
    d: HongguoAi.Drama,
    fav: Boolean,
    onFav: () -> Unit,
    onClick: () -> Unit,
    /** 非空 = 这张卡所在的分区能删（已预约 / 预约已上新 / 收藏 / 历史） */
    onDelete: (() -> Unit)? = null,
    /** 多选模式：点卡片是选中/取消，卡片右上角给一个勾选圈 */
    selecting: Boolean = false,
    selected: Boolean = false,
) {
    // 卡片一露头就在后台把详情/分集/季拉好，点开时卡片直接满数据铺出来
    val ctx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(d.seriesId) {
        runCatching { HongguoAi.warmSeries(ctx, d.seriesId) }
    }
    Column(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(bottom = 2.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f)) {
            FeedImage(
                d.cover,
                Modifier.fillMaxSize(),
                shape = RoundedCornerShape(12.dp),
            )
            if (d.rank in 1..99) {
                BasicText(
                    text = d.rank.toString(),
                    style = AppText.normal(11f, FontWeight.SemiBold).copy(color = Color.White),
                    modifier = Modifier
                        .padding(6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (d.rank <= 3) Color(0xFFFF5C8A) else Color(0x66000000))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }
            if (d.episodeCount > 0) {
                BasicText(
                    text = "${d.episodeCount}集",
                    style = AppText.normal(10.5f).copy(color = Color.White),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color(0x99000000))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            if (onDelete != null && !selecting) {
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color(0x99000000))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onDelete,
                        )
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    BasicText(
                        text = "删除",
                        style = AppText.normal(10.5f).copy(color = Color.White),
                    )
                }
            }
            if (selecting) {
                // 多选：右上角勾选圈，选中变实心
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(if (selected) Color(0xFFFF5C8A) else Color(0x66000000)),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        text = if (selected) "✓" else "",
                        style = AppText.normal(12f, FontWeight.SemiBold).copy(color = Color.White),
                    )
                }
            } else {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(CircleShape)
                        .background(Color(0x66000000))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onFav,
                        )
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                ) {
                    BasicText(
                        text = if (fav) "♥" else "♡",
                        style = AppText.normal(13f, FontWeight.SemiBold)
                            .copy(color = if (fav) Color(0xFFFF5C8A) else Color.White),
                    )
                }
            }
        }
        BasicText(
            text = d.title,
            style = AppText.title(12f).copy(color = AppColors.primary),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 5.dp, start = 2.dp, end = 2.dp),
        )
        if (d.score.isNotBlank()) {
            BasicText(
                text = d.score,
                style = AppText.normal(10.5f).copy(color = AppColors.secondary),
                maxLines = 1,
                modifier = Modifier.padding(top = 2.dp, start = 2.dp, bottom = 2.dp),
            )
        }
    }
}

/** 剧集详情：海报 + 简介 + 选集，点集号当场下载解密并播放。 */
@Composable
private fun DramaDetailDialog(drama: HongguoAi.Drama, onDismiss: () -> Unit) {
    val context = LocalContext.current

    var info by remember { mutableStateOf<HongguoAi.Detail?>(null) }
    var episodes by remember { mutableStateOf<List<HongguoAi.Episode>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var playingIndex by remember { mutableStateOf<Int?>(null) }
    var seriesId by remember { mutableStateOf(drama.seriesId) }
    var seasons by remember { mutableStateOf(listOf<HongguoAi.Season>()) }
    var resumeIdx by remember { mutableStateOf(-1) }
    var resumeNum by remember { mutableStateOf(0) }
    var favored by remember { mutableStateOf(HongguoLocal.isFavorite(context, drama.seriesId)) }
    var subscribed by remember { mutableStateOf(HongguoLocal.isSubscribed(context, drama.seriesId)) }
    var subAt by remember { mutableStateOf(HongguoLocal.subscribedAt(context, drama.seriesId)) }

    LaunchedEffect(seriesId) {
        playingIndex = null
        loading = true
        favored = HongguoLocal.isFavorite(context, seriesId)
        subscribed = HongguoLocal.isSubscribed(context, seriesId)
        subAt = HongguoLocal.subscribedAt(context, seriesId)
        resumeIdx = HongguoLocal.progressIndex(context, seriesId)
        resumeNum = HongguoLocal.progressNumber(context, seriesId)
        // 详情、分集、系列三份数据一起发，等全齐了一次性铺上去，卡片不要一块一块往外蹦
        val detailJob = async { runCatching { HongguoAi.detail(context, seriesId) }.getOrNull() }
        val epsJob = async { runCatching { HongguoAi.episodes(context, seriesId) }.getOrDefault(emptyList()) }
        val seasonsJob = if (seasons.isEmpty()) {
            async { runCatching { HongguoAi.seasons(context, drama.seriesId) }.getOrDefault(emptyList()) }
        } else null
        val d = detailJob.await()
        val e = epsJob.await()
        if (e.isNotEmpty() && resumeIdx !in e.indices) {
            val byNum = e.indexOfFirst { it.number == resumeNum }
            resumeIdx = if (byNum >= 0) byNum else -1
        }
        val s = seasonsJob?.await()
        info = d
        episodes = e
        if (!s.isNullOrEmpty()) seasons = s
        loading = false
    }

    fun play(ep: HongguoAi.Episode) {
        val i = episodes.indexOf(ep)
        if (i >= 0) playingIndex = i
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = true),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0x88000000))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
            contentAlignment = Alignment.Center,
        ) {
            // 数据没齐之前什么都不画，齐了直接出整张卡；不闪「加载中」，也不一块块往外蹦
            if (!(loading && info == null)) {
            Column(
                Modifier
                    .fillMaxWidth(0.90f)
                    .clip(RoundedCornerShape(18.dp))
                    .background(AppColors.card)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
                    .navigationBarsPadding()
                    .padding(16.dp),
            ) {
                Row(Modifier.fillMaxWidth()) {
                    FeedImage(
                        (info?.cover ?: drama.cover),
                        Modifier.width(92.dp).height(122.dp),
                        shape = RoundedCornerShape(12.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        BasicText(
                            text = info?.title?.takeIf { it.isNotBlank() } ?: drama.title,
                            style = AppText.title(15.5f).copy(color = AppColors.primary, fontWeight = FontWeight.SemiBold),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(6.dp))
                        val ep = info?.episodes?.takeIf { it > 0 } ?: drama.episodeCount
                        val meta = buildString {
                            if (drama.score.isNotBlank()) append(drama.score)
                            if (seasons.size > 1) {
                                if (isNotEmpty()) append(" · ")
                                append("共 ").append(seasons.size).append(" 季")
                            }
                            if (ep > 0) {
                                if (isNotEmpty()) append(" · ")
                                append("全 ").append(ep).append(" 集")
                            }
                        }
                        if (meta.isNotBlank()) {
                            BasicText(meta, style = AppText.normal(12f).copy(color = AppColors.secondary))
                        }
                        val heat = info?.heat ?: 0L
                        if (heat > 0) {
                            Spacer(Modifier.height(4.dp))
                            BasicText(
                                "红果热度 ${heat / 10000} 万",
                                style = AppText.normal(11.5f).copy(color = AppColors.accent),
                            )
                        }
                        if (!info?.lines.isNullOrEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            BasicText(
                                info!!.lines.joinToString(" · "),
                                style = AppText.normal(11.5f).copy(color = AppColors.secondary),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    // 卡片右上角的收藏
                    Box(
                        Modifier
                            .padding(start = 8.dp)
                            .clip(RoundedCornerShape(50))
                            .background(
                                if (favored) AppColors.accent.copy(alpha = 0.12f)
                                else AppColors.primary.copy(alpha = 0.05f),
                            )
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) {
                                val card = drama.copy(
                                    seriesId = seriesId,
                                    title = info?.title?.takeIf { it.isNotBlank() } ?: drama.title,
                                    cover = info?.cover?.takeIf { it.isNotBlank() } ?: drama.cover,
                                    episodeCount = info?.episodes?.takeIf { it > 0 } ?: drama.episodeCount,
                                )
                                favored = HongguoLocal.toggleFavorite(context, card)
                                Toast.makeText(
                                    context,
                                    if (favored) "已收藏" else "已取消收藏",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            if (favored) "已收藏" else "收藏",
                            style = AppText.normal(12f).copy(
                                color = if (favored) AppColors.accent else AppColors.secondary,
                            ),
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                if (resumeIdx in episodes.indices) {
                    val ep = episodes[resumeIdx]
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(50))
                            .background(AppColors.accent)
                            .clickable { play(ep) }
                            .padding(vertical = 11.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            "继续观看 · 第 ${ep.number} 集",
                            style = AppText.normal(14f, FontWeight.Medium).copy(color = Color.White),
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                }
                if (seasons.size > 1) {
                    BasicText("系列剧", style = AppText.title(13f).copy(color = AppColors.primary))
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        seasons.forEach { s ->
                            val on = s.seriesId == seriesId
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        if (on) AppColors.accent.copy(alpha = 0.14f)
                                        else AppColors.primary.copy(alpha = 0.05f),
                                    )
                                    .clickable(enabled = !on) { seriesId = s.seriesId }
                                    .padding(horizontal = 14.dp, vertical = 7.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                BasicText(
                                    if (s.episodeCount > 0) "第${s.index}季" else "第${s.index}季 · 可预约",
                                    style = AppText.normal(12.5f).copy(
                                        color = if (on) AppColors.accent else AppColors.secondary,
                                    ),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
                // 还没上线（0 集）：给个预约入口，记下预约时间，上新后自动进「预约已上新」
                if (!loading && episodes.isEmpty()) {
                    val expected = drama.score
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(50))
                            .background(if (subscribed) AppColors.accent.copy(alpha = 0.14f) else AppColors.accent)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) {
                                val card = drama.copy(
                                    seriesId = seriesId,
                                    title = info?.title?.takeIf { it.isNotBlank() } ?: drama.title,
                                    cover = info?.cover?.takeIf { it.isNotBlank() } ?: drama.cover,
                                )
                                subscribed = HongguoLocal.toggleSubscribe(context, card)
                                subAt = HongguoLocal.subscribedAt(context, seriesId)
                                Toast.makeText(
                                    context,
                                    if (subscribed) {
                                        "已预约 · 发布时间 ${releaseTimeText(card)}，上新会出现在「预约已上新」"
                                    } else "已取消预约",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                            .padding(vertical = 11.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            if (subscribed) "已预约 · 发布时间 ${releaseTimeText(drama)}" else "预约${if (expected.isNotBlank()) " · $expected" else ""}",
                            style = AppText.normal(14f, FontWeight.Medium).copy(
                                color = if (subscribed) AppColors.accent else Color.White,
                            ),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    BasicText(
                        "预约只存在本机：红果的官方预约要登录账号，这边没有账号接口，提交不了。这一季开播后会自动出现在「预约已上新」",
                        style = AppText.normal(11f).copy(color = AppColors.secondary),
                        modifier = Modifier.padding(horizontal = 2.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                }
                BasicText("选集", style = AppText.title(13f).copy(color = AppColors.primary))
                Spacer(Modifier.height(8.dp))
                // 几百集不能一路横滑：先按集数分区（1-50、51-100…），下面只列这一段
                val ranges = episodeRanges(episodes)
                var rangeIdx by remember(episodes) { mutableIntStateOf(0) }
                LaunchedEffect(episodes, resumeIdx) {
                    if (ranges.isNotEmpty() && resumeIdx >= 0) {
                        rangeIdx = ranges.indexOfLast { resumeIdx >= it.fromIndex }.coerceAtLeast(0)
                    }
                }
                if (ranges.size > 1) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(vertical = 2.dp),
                    ) {
                        itemsIndexed(ranges) { i, r ->
                            val on = i == rangeIdx
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        if (on) AppColors.accent
                                        else AppColors.primary.copy(alpha = 0.07f)
                                    )
                                    .clickable { rangeIdx = i }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                BasicText(
                                    r.label,
                                    style = AppText.normal(12f).copy(
                                        color = if (on) Color.White else AppColors.secondary,
                                    ),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                val from = ranges.getOrNull(rangeIdx)?.fromIndex ?: 0
                val to = ranges.getOrNull(rangeIdx)?.toIndex ?: (episodes.size - 1)
                val shown = episodes.subList(from.coerceIn(0, episodes.size), (to + 1).coerceIn(0, episodes.size))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 2.dp),
                ) {
                    items(shown, key = { it.id }) { ep ->
                        val disabled = !ep.playable
                        Box(
                            Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (disabled) AppColors.primary.copy(alpha = 0.04f)
                                    else AppColors.accent.copy(alpha = 0.10f),
                                )
                                .clickable(enabled = !disabled) { play(ep) },
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText(
                                text = ep.number.toString(),
                                style = AppText.normal(13f).copy(
                                    color = if (disabled) AppColors.secondary.copy(alpha = 0.45f) else AppColors.accent,
                                ),
                            )
                        }
                    }
                    if (shown.isEmpty()) {
                        item {
                            BasicText(
                                if (loading) "读取分集…" else "这一季没拿到分集列表",
                                style = AppText.normal(12f).copy(color = AppColors.secondary),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                BasicText("剧情简介", style = AppText.title(13f).copy(color = AppColors.primary))
                Spacer(Modifier.height(6.dp))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 160.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    BasicText(
                        text = when {
                            loading -> "读取简介…"
                            info?.desc.isNullOrBlank() -> "红果没给这部剧的简介"
                            else -> info!!.desc
                        },
                        style = AppText.normal(12.5f).copy(color = AppColors.secondary),
                    )
                }

                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(50))
                            .background(AppColors.primary.copy(alpha = 0.07f))
                            .clickable {
                                if (!openHongguo(context)) {
                                    Toast.makeText(context, "手机上没装红果", Toast.LENGTH_SHORT).show()
                                }
                            }
                            .padding(vertical = 11.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            "去红果 App",
                            style = AppText.normal(13.5f).copy(color = AppColors.secondary),
                        )
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(50))
                            .background(AppColors.accent.copy(alpha = 0.12f))
                            .clickable(onClick = onDismiss)
                            .padding(vertical = 11.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            "关闭",
                            style = AppText.normal(14f, FontWeight.Medium).copy(color = AppColors.accent),
                        )
                    }
                }
            }
            }
        }
    }

    val playIdx = playingIndex
    if (playIdx != null) {
        // 看了就进观看历史
        LaunchedEffect(playIdx) {
            HongguoLocal.recordHistory(
                context,
                drama.copy(cover = info?.cover?.takeIf { it.isNotBlank() } ?: drama.cover),
            )
        }
        HongguoPlayerOverlay(
            dramaTitle = info?.title?.takeIf { it.isNotBlank() } ?: drama.title,
            cover = info?.cover ?: drama.cover,
            episodes = episodes,
            startIndex = playIdx,
            seriesId = seriesId,
            onClose = { playingIndex = null },
        )
    }
}

/**
 * ★ 25.08：抖新 / AI剧 的「免费试用」说明窗。
 *
 * 返回 → 只关窗，回用户原来那一屏，B 站其他分区一个都不受影响；
 * 试用 → 记下时间，之后试用期内不再弹；到期不弹窗，直接落回 [PayWall]。
 */
@Composable
internal fun TrialDialog(onBack: () -> Unit, onStart: () -> Unit) {
    val span = PayGate.trialText()
    Dialog(
        onDismissRequest = onBack,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 32.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(AppColors.card)
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BasicText(
                "抖新 · AI剧 免费试用",
                style = AppText.title(17f).copy(
                    color = AppColors.primary,
                    fontWeight = FontWeight.SemiBold,
                ),
            )
            Spacer(Modifier.height(14.dp))
            BasicText(
                "这两个分区是走第三方接口的：签名、取流、封面全靠这台手机现换，比 B 站自己的接口费 token 得多，我也知道收费很反感，但是扛不住啊。",
                style = AppText.normal(12.5f).copy(color = AppColors.secondary, lineHeight = 19.sp),
            )
            Spacer(Modifier.height(10.dp))
            BasicText(
                "现在先开放 $span 免费试用，大家先玩起来。用着觉得还行、想长期用，可以联系群主小额捐赠支持一下；不方便的也别有压力。",
                style = AppText.normal(12.5f).copy(color = AppColors.secondary, lineHeight = 19.sp),
            )
            Spacer(Modifier.height(20.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(11.dp),
            ) {
                // 返回：只关窗。不记任何状态，下次点进来照弹
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(50))
                        .background(AppColors.secondary.copy(alpha = 0.12f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            com.lihuan.bili.ui.components.Haptics.tick()
                            onBack()
                        }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        "返回",
                        style = AppText.normal(14f, FontWeight.Medium).copy(color = AppColors.primary),
                    )
                }
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(50))
                        .background(AppColors.accent)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            com.lihuan.bili.ui.components.Haptics.tick()
                            onStart()
                        }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        "免费试用",
                        style = AppText.normal(14f, FontWeight.Medium).copy(color = Color.White),
                    )
                }
            }
        }
    }
}

/**
 * 付费墙：二维码 + 说明 + 「我已完成打赏 · 验证解锁」。
 * 点按钮不会直接解锁，只会重新拉云端 uid 名单；名单里有这个 uid 才放行。
 *
 * 抖音分区现在直接调这一份（以前那边自己抄了一份，文案和间距都不一样，
 * 两个分区进门看到的页面不一样），所以这里改成 internal。
 */
@Composable
internal fun PayWall(
    padding: PaddingValues,
    verifying: Boolean,
    trialEnded: Boolean = false,
    onVerify: () -> Unit,
) {
    val context = LocalContext.current
    val qr = PayGate.qr(context)
    val mid = Session.mid
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.page)
            .verticalScroll(rememberScrollState())
            .padding(
                start = 22.dp,
                end = 22.dp,
                top = padding.calculateTopPadding() + 26.dp,
                bottom = padding.calculateBottomPadding() + 26.dp,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BasicText(
            "抖新 · AI剧",
            style = AppText.title(20f).copy(color = AppColors.primary, fontWeight = FontWeight.SemiBold),
        )
        // ★ 25.08：试用过又到期了，得有个交代 —— 否则用户只会觉得「昨天还能看，今天突然要钱」
        if (trialEnded) {
            Spacer(Modifier.height(6.dp))
            BasicText(
                "免费试用已结束",
                style = AppText.normal(11.5f).copy(color = AppColors.accent),
            )
        }
        Spacer(Modifier.height(10.dp))
        BasicText(
            "这两个分区是一起做的：接口、签名、播放全是我自己掏的钱，最近花得实在有点狠。捐赠一次（不少于 6 元）就能同时解锁「抖新」和「AI剧」两个分区，希望大家理解；不方便的也别有压力。",
            style = AppText.normal(12.5f).copy(color = AppColors.secondary, lineHeight = 19.sp),
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Spacer(Modifier.height(18.dp))

        Box(
            Modifier
                .size(240.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White),
            contentAlignment = Alignment.Center,
        ) {
            if (qr.isBlank()) {
                Image(
                    painter = painterResource(R.drawable.pay_qr),
                    contentDescription = "打赏二维码",
                    modifier = Modifier.fillMaxSize().padding(8.dp),
                    contentScale = ContentScale.Fit,
                )
            } else {
                FeedImage(
                    qr,
                    Modifier.fillMaxSize().padding(10.dp),
                    shape = RoundedCornerShape(10.dp),
                    contentScale = ContentScale.Fit,
                    showShimmer = false,
                    placeholder = Color.White,
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        BasicText(
            if (mid > 0) "当前账号 uid $mid（长按可复制）" else "还没登录 B 站账号：先登录，才能核对打赏记录",
            style = AppText.normal(11f).copy(color = AppColors.secondary.copy(alpha = 0.75f)),
            modifier = Modifier.pointerInput(mid) {
                detectTapGestures(onLongPress = {
                    if (mid > 0) {
                        runCatching {
                            val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                                as android.content.ClipboardManager
                            cm.setPrimaryClip(android.content.ClipData.newPlainText("uid", mid.toString()))
                            Toast.makeText(context, "已复制 uid $mid", Toast.LENGTH_SHORT).show()
                        }
                    }
                })
            },
        )
        Spacer(Modifier.height(10.dp))

        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(50))
                .background(AppColors.accent)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {
                    com.lihuan.bili.ui.components.Haptics.tick()
                    onVerify()
                }
                .padding(vertical = 13.dp),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(
                if (verifying) "正在核对名单…" else "我已捐赠",
                style = AppText.normal(15f, FontWeight.Medium).copy(color = Color.White),
            )
        }
        Spacer(Modifier.height(10.dp))
        BasicText(
            "捐完把上面这个 uid 发给群主，群主确认到账后会把这个 uid 加进解锁名单；过 1 分钟退出软件重进，AI剧 和 抖新 两个分区就都开了。名单在云端，换手机、更新版本都有效。",
            style = AppText.normal(11f).copy(color = AppColors.secondary, lineHeight = 17.sp),
            modifier = Modifier.padding(horizontal = 6.dp),
        )
    }
}

/**
 * AI剧分区的内存缓存：切到别的底栏页面再回来时，榜单、列表和滑动位置都还在，
 * 不用每次都重新拉红果接口、重下封面，也不会白屏转圈。
 */
private object AiFeedCache {
    private class Entry(
        var items: List<HongguoAi.Drama>,
        var cursor: String?,
        var at: Long,
        var scroll: Int = 0,
    )

    var boards: List<HongguoAi.Board>? = null
    var board: HongguoAi.Board? = null

    private val entries = HashMap<String, Entry>()

    fun items(id: String): List<HongguoAi.Drama>? = entries[id]?.items

    fun cursor(id: String): String? = entries[id]?.cursor

    fun age(id: String): Long =
        entries[id]?.let { System.currentTimeMillis() - it.at } ?: Long.MAX_VALUE

    fun put(id: String, items: List<HongguoAi.Drama>, cursor: String?) {
        val e = entries[id] ?: Entry(items, cursor, System.currentTimeMillis())
        e.items = items
        e.cursor = cursor
        e.at = System.currentTimeMillis()
        entries[id] = e
    }

    fun scroll(id: String): Int = entries[id]?.scroll ?: 0

    fun putScroll(id: String, index: Int) {
        entries[id]?.scroll = index
    }

    // 话题榜的标签也跟着缓存，切回来不用再拉一遍
    private val topicMap = HashMap<String, List<HongguoAi.Topic>>()

    fun topics(id: String): List<HongguoAi.Topic> = topicMap[id] ?: emptyList()

    fun putTopics(id: String, list: List<HongguoAi.Topic>) {
        if (list.isNotEmpty()) topicMap[id] = list
    }
}

/** 预约时间按本地时区显示成「12月8日 18:20」 */
private fun subTimeText(at: Long): String {    if (at <= 0L) return ""
    return runCatching {
        java.text.SimpleDateFormat("M月d日 HH:mm", java.util.Locale.CHINA).format(java.util.Date(at))
    }.getOrDefault("")
}

/** 这部季的发布时间：只认接口里带「上线/发布/定档/开播」的日期，没有就写「暂无」 */
private fun releaseTimeText(d: com.lihuan.bili.data.HongguoAi.Drama): String {
    val hit = Regex("(?:上线|发布|定档|开播)[^0-9]{0,3}(\\d{1,2}月\\d{1,2}日)")
        .find(d.score)?.groupValues?.getOrNull(1)
    return hit ?: "暂无"
}

/** 从剧名里抠出「第十六季 / 第16季」，预约卡片上标出来是哪一季 */
private fun seasonLabel(title: String): String =
    Regex("第[0-9一二三四五六七八九十百零〇]+季").find(title)?.value.orEmpty()

private fun openHongguo(ctx: android.content.Context): Boolean {
    for (pkg in listOf("com.phoenix.read", "com.dragon.read")) {
        val intent = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: continue
        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { ctx.startActivity(intent) }.isSuccess) return true
    }
    return false
}





/**
 * ★ 25.63.85：剧集说明里的「X月X日上线/开播/定档」是否已经过去。
 * 抠不到日期一律当「还没上线」——宁可留在预约中，也不要把预约中的剧提前挪到「预约已上新」。
 */
private fun releaseAtPassed(d: com.lihuan.bili.data.HongguoAi.Drama): Boolean {
    val m = Regex("""(\d{1,2})月(\d{1,2})日""").find(d.score) ?: return false
    val mon = m.groupValues[1].toIntOrNull() ?: return false
    val day = m.groupValues[2].toIntOrNull() ?: return false
    if (mon !in 1..12 || day !in 1..31) return false
    val now = System.currentTimeMillis()
    val cal = java.util.Calendar.getInstance()
    cal.timeInMillis = now
    cal.set(java.util.Calendar.MONTH, mon - 1)
    cal.set(java.util.Calendar.DAY_OF_MONTH, day)
    cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
    cal.set(java.util.Calendar.MINUTE, 0)
    cal.set(java.util.Calendar.SECOND, 0)
    var at = cal.timeInMillis
    if (at - now > 180L * 24 * 3600 * 1000) {
        at -= 365L * 24 * 3600 * 1000
    }
    return now >= at
}
