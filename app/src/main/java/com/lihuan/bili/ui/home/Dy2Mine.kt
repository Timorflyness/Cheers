package com.lihuan.bili.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.lihuan.bili.data.DouyinApi
import com.lihuan.bili.data.Dy2Api
import com.lihuan.bili.data.Dy2MineApi
import com.lihuan.bili.data.Dy2Prefs
import com.lihuan.bili.data.DyCache
import org.json.JSONObject
import com.lihuan.bili.ui.components.AppIcon
import com.lihuan.bili.ui.components.Chip
import com.lihuan.bili.ui.components.PageScaffold
import com.lihuan.bili.ui.components.RotatingLoader
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import com.lihuan.bili.ui.theme.DyColors
import kotlinx.coroutines.launch

/** 每个分区自己的一份状态（列表 / 游标 / 是否加载过） */
private class MineTabState(val kind: Dy2MineApi.Kind) {
    var items by mutableStateOf<List<DouyinApi.Post>>(emptyList())
    var anchor by mutableStateOf(Dy2MineApi.Anchor())
    var hasMore by mutableStateOf(true)
    var busy by mutableStateOf(false)
    var loaded by mutableStateOf(false)
    var note by mutableStateOf("")
}

/** 进程内保留三个分区：退出再进秒开，不必每次重新拉 */
private object MineTabStore {
    private val map = LinkedHashMap<Dy2MineApi.Kind, MineTabState>()
    var lastTab by mutableIntStateOf(0)

    /** 已经建过的分区就拿出来，没建过返回 null（不顺手去读缓存） */
    fun peek(kind: Dy2MineApi.Kind): MineTabState? = map[kind]

    fun state(kind: Dy2MineApi.Kind): MineTabState = map.getOrPut(kind) {
        MineTabState(kind).apply {
            val cached = runCatching { DyCache.posts(kind.cacheKey, DyCache.TTL_MINE) }.getOrNull()
            if (!cached.isNullOrEmpty()) items = cached
            val n = cached?.size ?: 0
            // ★ 25.63.15：恢复落盘游标前先做体检。
            //   收藏的合法指针是秒级时间戳（1.7e9）、点赞是偏移量、作品是毫秒时间戳。
            //   只有明显的毫秒级脏值（≥1e12，老版本错存过）才拦下来重扫，别把合法指针误杀。
            anchor = Dy2MineApi.savedAnchor(kind)?.let { saved ->
                when {
                    kind != Dy2MineApi.Kind.POST && saved.cursor >= 1_000_000_000_000L -> {
                        Dy2MineApi.clearAnchor(kind)
                        Dy2MineApi.Anchor(cursor = n.toLong())
                    }
                    // 库里一条都没有还带着偏移型大游标：直接从 0 重扫，别接着错位翻
                    n == 0 && saved.cursor > 0L && saved.cursor < 1_000_000_000L &&
                        kind != Dy2MineApi.Kind.POST -> {
                        Dy2MineApi.clearAnchor(kind)
                        Dy2MineApi.Anchor()
                    }
                    else -> saved
                }
            } ?: Dy2MineApi.Anchor(cursor = n.toLong())
        }
    }

    /** 退出登录后清空内存里的三个分区，下次进「我的」按新账号重新拉 */
    fun reset() {
        map.clear()
        lastTab = 0
    }
}

/**
 * 退出抖音登录时，把抖新「我的」留在本机的账号数据一次清干净：
 * 收藏 / 点赞 / 作品的列表缓存、翻页游标、刚点赞的置顶、资料头、搜索结果备忘录。
 * （搜索历史属于本机输入习惯，不在账号数据范围内，保留。）
 */
internal fun dy2ClearLocalAccount(context: android.content.Context) {
    runCatching {
        Dy2MineApi.Kind.values().forEach { k ->
            DyCache.remove(k.cacheKey)
            Dy2MineApi.clearAnchor(k)
        }
        Dy2Prefs.setMeJson(context, "")
        Dy2Api.clearMeCache()
        Dy2SearchMemo.clearResult()
        MineTabStore.reset()
    }
}

/** 资料头落盘 / 恢复：接口偶尔只回粉丝数不回昵称，用上次完整资料兜底，避免误显示「未登录」 */
private fun meToJson(m: Dy2Api.Me): String = JSONObject().apply {
    put("secUid", m.secUid)
    put("name", m.name)
    put("avatar", m.avatar)
    put("fans", m.fans)
    put("following", m.following)
    put("works", m.works)
    put("liked", m.liked)
}.toString()

private fun meFromJson(raw: String): Dy2Api.Me? = runCatching {
    if (raw.isBlank()) return null
    val o = JSONObject(raw)
    val name = o.optString("name")
    if (name.isBlank()) null else Dy2Api.Me(
        secUid = o.optString("secUid"),
        name = name,
        avatar = o.optString("avatar"),
        fans = o.optString("fans"),
        following = o.optString("following"),
        works = o.optString("works"),
        liked = o.optString("liked"),
    )
}.getOrNull()

/**
 * ★ 25.63.20：刷视频时刚点赞 / 刚收藏的那条，**立刻**排到「我的 → 点赞 / 收藏」第一位。
 *   以前这两个分区只在「进过之后」才留在内存里，而且只认接口翻回来的顺序 ——
 *   刚点赞的那条要等下次整页重拉才可能出现，看起来就是「我赞过的没进我的页」。
 *   现在同步成功的那一下就直接插到队首并落盘；取消点赞 / 取消收藏就把它摘掉。
 */
internal object Dy2MinePins {
    fun pin(kind: Dy2MineApi.Kind, p: DouyinApi.Post) {
        if (kind == Dy2MineApi.Kind.POST || p.id.isBlank()) return
        val st = MineTabStore.state(kind)
        st.items = listOf(p) + st.items.filter { it.id != p.id }
        runCatching { DyCache.putPosts(kind.cacheKey, st.items) }
    }

    fun unpin(kind: Dy2MineApi.Kind, id: String) {
        if (kind == Dy2MineApi.Kind.POST || id.isBlank()) return
        val st = MineTabStore.peek(kind) ?: return
        if (st.items.none { it.id == id }) return
        st.items = st.items.filter { it.id != id }
        runCatching { DyCache.putPosts(kind.cacheKey, st.items) }
    }
}

/**
 * 抖新「我的」页：收藏 / 点赞 / 作品三个分区完全重做。
 * - 数据层：Dy2MineApi 独立分页，每个分区一套游标，滚到底自动续；
 * - 交互：顶部 chip 与左右滑动双向同步，每页独立网格滚动位置；
 * - 搜索框只过滤当前分区已有内容，不发额外请求。
 */
@Composable
internal fun Dy2Mine(
    onClose: () -> Unit,
    onPlay: (List<DouyinApi.Post>, Int) -> Unit,
    onLogin: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val kinds = remember { Dy2MineApi.Kind.values().toList() }
    val states = remember { kinds.map { MineTabStore.state(it) } }

    // 本地残留 uid_tt/sid_tt 不等于服务端仍认登录；authDead 来自明确的 status_code=8。
    val accountAlive = Dy2Api.loggedIn() && !Dy2Api.authDead

    // 先用上次落盘的资料把头撑起来，避免接口慢 / 昵称解析空时闪一下「未登录」
    var me by remember {
        mutableStateOf(
            runCatching {
                // 已退出（cookie 清空）或服务端已判失效时，不恢复上一个号的资料头
                if (Dy2Api.loggedIn() && !Dy2Api.authDead) meFromJson(Dy2Prefs.meJson(ctx)) else null
            }.getOrNull(),
        )
    }
    var meTried by remember { mutableStateOf(false) }
    var tab by remember { mutableIntStateOf(MineTabStore.lastTab.coerceIn(0, 2)) }
    var query by remember { mutableStateOf("") }

    var msgOpen by remember { mutableStateOf(false) }
    var chatFor by remember { mutableStateOf<DouyinApi.DyChat?>(null) }
    var noticeOpen by remember { mutableStateOf(false) }

    BackHandler(enabled = msgOpen && chatFor == null && !noticeOpen) {
        msgOpen = false
    }

    fun load(st: MineTabState, fresh: Boolean) {
        if (st.busy) return
        // 手动刷新 / 右上角刷新：绕过 Argus 熔断冷却，允许立刻再试一次
        if (fresh) Dy2MineApi.clearBlock(st.kind)
        st.busy = true
        scope.launch {
            val existing = if (fresh) emptyList() else st.items
            val start = if (fresh) Dy2MineApi.Anchor() else st.anchor
            var res = Dy2MineApi.loadMore(
                kind = st.kind,
                existing = existing,
                start = start,
                want = if (fresh) 60 else 40,
            )
            // 用缓存条数当偏移续翻没拿到任何东西：改从 0 再试一次
            if (!fresh && res.added == 0 && start.cursor > 0L && st.items.isNotEmpty()) {
                val retry = Dy2MineApi.loadMore(st.kind, st.items, Dy2MineApi.Anchor(), 40)
                if (retry.items.isNotEmpty()) res = retry
            }
            if (res.items.isNotEmpty()) {
                st.items = res.items
                st.anchor = res.anchor
                st.hasMore = res.hasMore
                st.note = ""
                runCatching { DyCache.putPosts(st.kind.cacheKey, res.items) }
            } else {
                st.note = res.note.ifBlank { "没取到" }
                if (st.items.isEmpty()) st.hasMore = false
            }
            st.loaded = true
            st.busy = false
        }
    }

    LaunchedEffect(accountAlive) {
        if (!accountAlive) {
            me = null
            meTried = false
            query = ""
            // MineTabStore.reset() 清的是单例 map；当前页面已经持有的 state 也要立刻清空，
            // 否则登录窗还盖在上面时，旧网格仍留在组合里。
            states.forEach { st ->
                st.items = emptyList()
                st.anchor = Dy2MineApi.Anchor()
                st.hasMore = true
                st.busy = false
                st.loaded = false
                st.note = ""
            }
            return@LaunchedEffect
        }
        me = runCatching { Dy2Api.me() }.getOrNull()
        meTried = true
        val st = states[tab]
        if (!st.loaded && !st.busy) load(st, false)
    }

    // 每次拿到完整昵称就落盘，接口偶发抠空时下次还有旧资料兜底
    LaunchedEffect(me, accountAlive) {
        val m = me
        if (accountAlive && m != null && m.name.isNotBlank()) {
            runCatching { Dy2Prefs.setMeJson(ctx, meToJson(m)) }
        }
    }

    val pagerState = rememberPagerState(initialPage = tab, pageCount = { 3 })
    val grids = remember { List(3) { LazyGridState() } }

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }.collect { i ->
            if (tab != i) {
                tab = i
                MineTabStore.lastTab = i
                val st = states[i]
                if (!st.loaded && !st.busy) load(st, false)
            }
        }
    }

    // ★ 25.63.65：右上角「消息」「刷新」两个按钮按用户要求都删掉。
    //   刷新收敛成两个入口：标题「我的」旁边的小刷新图标 + 整页下拉刷新。
    val pullY = remember { mutableStateOf(0f) }
    var refreshTick by remember { mutableIntStateOf(0) }
    val pullPx = with(LocalDensity.current) { 48.dp.toPx() }
    LaunchedEffect(refreshTick) {
        if (refreshTick == 0) return@LaunchedEffect
        pullY.value = 0f
        if (!accountAlive) {
            onLogin()
            return@LaunchedEffect
        }
        scope.launch { me = runCatching { Dy2Api.me(force = true) }.getOrNull() }
        load(states[tab], true)
    }

    // 手势闭包只捕获一次，tab 变化后用这个读最新值
    val tabNow by rememberUpdatedState(tab)

    Box(
        Modifier
            .fillMaxSize()
            // ★ 25.63.67：下拉刷新改在 Initial 阶段先于列表拿手势。
            //   以前放 Main 阶段、等子级「不消费」，可 LazyGrid 滚到顶也会用 overscroll
            //   把下拉吃掉，父级永远收不到 —— 就是「下拉刷新不了」的真正原因。
            .pointerInput(Unit) {
                val slop = 6.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(
                        requireUnconsumed = false,
                        pass = PointerEventPass.Initial,
                    )
                    var baseY = down.position.y
                    var pulling = false
                    var acc = 0f
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        val dy = change.position.y - baseY
                        baseY = change.position.y
                        if (!change.pressed) break
                        val netY = change.position.y - down.position.y
                        val netX = change.position.x - down.position.x
                        if (!pulling) {
                            val g = grids[tabNow]
                            val atTop = g.firstVisibleItemIndex == 0 &&
                                g.firstVisibleItemScrollOffset == 0
                            if (atTop && netY > slop && netY > kotlin.math.abs(netX)) {
                                pulling = true
                            } else if (netY < -slop || kotlin.math.abs(netX) > slop * 3) {
                                // 往上滚或横向滑（切收藏/点赞/作品）：立刻交回列表
                                break
                            }
                        }
                        if (pulling) {
                            acc = (acc + dy).coerceIn(0f, pullPx * 2.4f)
                            pullY.value = acc
                            change.consume()
                        }
                    }
                    if (pulling) {
                        if (acc >= pullPx) refreshTick += 1
                        pullY.value = 0f
                    }
                }
            },
    ) {
        PageScaffold(
            title = "我的",
            onBack = onClose,
            topInset = dyStatusTop(),
            // 标题「我的」右侧跟一个小刷新图标（原来右上角那个 ↻ 挪到这里），点一下重拉资料和当前分区
            titleContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText(
                        "我的",
                        style = AppText.title(17f).copy(
                            color = AppColors.primary,
                            fontWeight = AppText.weight(FontWeight.Medium),
                        ),
                    )
                    Spacer(Modifier.width(6.dp))
                    Box(
                        Modifier.size(28.dp).clip(CircleShape).clickable {
                            if (!accountAlive) {
                                onLogin()
                                return@clickable
                            }
                            scope.launch {
                                me = runCatching { Dy2Api.me(force = true) }.getOrNull()
                            }
                            load(states[tab], true)
                        },
                        contentAlignment = Alignment.Center,
                    ) { AppIcon(Icons.Rounded.Refresh, AppColors.primary, 15.dp) }
                }
            },
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                // 下拉时最上方出现一个刷新符号，跟着手指往上转；拉过 48dp 变实心，松手就刷
                val py = pullY.value
                if (py > 0f) {
                    val frac = (py / pullPx).coerceIn(0f, 1.2f)
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(with(LocalDensity.current) { py.toDp() } / 2f),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(if (frac >= 1f) AppColors.accent else DyColors.field)
                                .rotate(frac * 220f),
                            contentAlignment = Alignment.Center,
                        ) {
                            AppIcon(
                                Icons.Rounded.Refresh,
                                if (frac >= 1f) Color.White else AppColors.primary,
                                15.dp,
                            )
                        }
                    }
                }
                // ── 资料头 ──────────────────────────────────────────────
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(54.dp).clip(CircleShape).background(DyColors.field),
                        contentAlignment = Alignment.Center,
                    ) {
                        val av = if (accountAlive) me?.avatar.orEmpty() else ""
                        if (av.isNotBlank()) {
                            AsyncImage(
                                model = av,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        BasicText(
                            // 本地 cookie 还在但服务端已回 status_code=8 时，按失效处理，
                            // 不再用残留 DOM/上次缓存把标题撑成已登录账号。
                            text = when {
                                !accountAlive && Dy2Api.authDead -> "登录已失效"
                                !accountAlive -> "未登录"
                                else -> me?.name?.takeIf { it.isNotBlank() }
                                    ?: if (meTried) "抖音账号" else "正在取资料…"
                            },
                            style = AppText.title(16.5f).copy(color = DyColors.t1),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(4.dp))
                        val meNow = me
                        BasicText(
                            text = when {
                                Dy2Api.authDead -> Dy2Api.authDeadMsg.ifBlank { "请重新登录抖音" }
                                !accountAlive -> "登录后这里是你自己的号"
                                meNow != null -> "粉丝 ${meNow.fans} · 关注 ${meNow.following} · 作品 ${meNow.works} · 获赞 ${meNow.liked}"
                                !meTried -> "登录后这里是你自己的号"
                                else -> "资料没取到，下拉或点标题旁刷新"
                            },
                            style = AppText.normal(11.5f, FontWeight.Normal).copy(color = DyColors.t2),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (accountAlive) {
                // ── 搜索过滤框 ──────────────────────────────────────────
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(DyColors.field)
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppIcon(Icons.Rounded.Search, DyColors.t3, 17.dp)
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) {
                            BasicText(
                                "搜索我的视频 / 作者",
                                style = AppText.normal(13f, FontWeight.Normal).copy(color = DyColors.t4),
                            )
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = AppText.normal(13f).copy(color = DyColors.t1),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                // ── 分区 chip ───────────────────────────────────────────
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    kinds.forEachIndexed { i, kind ->
                        Chip(kind.label, tab == i) {
                            if (tab != i) {
                                tab = i
                                MineTabStore.lastTab = i
                                val st = states[i]
                                if (!st.loaded && !st.busy) load(st, false)
                                scope.launch { pagerState.animateScrollToPage(i) }
                            }
                        }
                    }
                }

                // ── 三个可左右滑动的分区 ────────────────────────────────
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    beyondViewportPageCount = 1,
                ) { idx ->
                    val state = states[idx]
                    val grid = grids[idx]
                    val filtered = remember(state.items, query) {
                        val cur = state.items
                        if (query.isBlank()) cur else cur.filter {
                            it.title.contains(query, true) || it.author.contains(query, true)
                        }
                    }

                    LaunchedEffect(grid, idx) {
                        snapshotFlow {
                            val last = grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                            val n = filtered.size
                            last to n
                        }.collect { (last, n) ->
                            if (n > 0 && last >= n - 8 && state.hasMore && !state.busy) {
                                load(state, false)
                            }
                        }
                    }

                    Box(Modifier.fillMaxSize()) {
                        when {
                            state.items.isEmpty() && state.busy -> {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    RotatingLoader()
                                }
                            }
                            state.items.isEmpty() -> {
                                // 风控 / 网络失败且本机没缓存时，不再干转圈：给出原因，点一下就重试
                                Box(
                                    Modifier
                                        .fillMaxSize()
                                        .clickable { load(state, true) }
                                        .padding(24.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    val blank = when (idx) {
                                        0 -> "还没有收藏的视频"
                                        1 -> "还没有点赞的视频"
                                        else -> "还没发过作品"
                                    }
                                    val msg = state.note.ifBlank { blank }
                                    BasicText(
                                        if (state.note.isNotBlank()) "$msg\n（点击重试）" else msg,
                                        style = AppText.normal(13f, FontWeight.Normal)
                                            .copy(color = DyColors.t3),
                                    )
                                }
                            }
                            else -> {
                                LazyVerticalGrid(
                                    state = grid,
                                    columns = GridCells.Adaptive(minSize = 104.dp),
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(2.dp),
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    items(filtered.size) { i ->
                                        val p = filtered[i]
                                        MineGridCard(p) { onPlay(filtered, i) }
                                    }
                                    if (state.busy) {
                                        item(span = { GridItemSpan(maxLineSpan) }) {
                                            Box(
                                                Modifier.fillMaxWidth().padding(vertical = 14.dp),
                                                contentAlignment = Alignment.Center,
                                            ) { RotatingLoader(size = 16.dp) }
                                        }
                                    } else if (!state.hasMore && state.note.isBlank()) {
                                        item(span = { GridItemSpan(maxLineSpan) }) {
                                            Box(
                                                Modifier.fillMaxWidth().padding(vertical = 14.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                BasicText(
                                                    "没有更多了",
                                                    style = AppText.normal(11.5f, FontWeight.Normal)
                                                        .copy(color = DyColors.t4),
                                                )
                                            }
                                        }
                                    } else if (state.note.isNotBlank()) {
                                        item(span = { GridItemSpan(maxLineSpan) }) {
                                            Box(
                                                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                BasicText(
                                                    state.note,
                                                    style = AppText.normal(11.5f, FontWeight.Normal)
                                                        .copy(color = DyColors.t3),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                } else {
                    Dy2MineLoginRequired(authDead = Dy2Api.authDead, onLogin = onLogin)
                }
            }
        }

        // ── 消息页覆盖层 ────────────────────────────────────────────────
        if (msgOpen) {
            PageScaffold(
                title = "消息",
                onBack = { msgOpen = false },
                topInset = dyStatusTop(),
            ) { mpad ->
                Box(Modifier.fillMaxSize().padding(mpad)) {
                    DyMsgPage(
                        web = com.lihuan.bili.data.DouyinSign.pubWeb,
                        loggedIn = Dy2Api.loggedIn(),
                        meAvatar = me?.avatar.orEmpty(),
                        meName = me?.name.orEmpty(),
                        onPlay = { p ->
                            msgOpen = false
                            onPlay(listOf(p), 0)
                        },
                        onOpenChat = { c -> chatFor = c },
                        onOpenNotice = { noticeOpen = true },
                    )
                }
            }
        }
        chatFor?.let { c ->
            DyChatDetail(
                web = com.lihuan.bili.data.DouyinSign.pubWeb,
                chat = c,
                onBack = { chatFor = null },
            )
        }
        if (noticeOpen) {
            DyNoticePage(
                web = com.lihuan.bili.data.DouyinSign.pubWeb,
                meAvatar = me?.avatar.orEmpty(),
                onBack = { noticeOpen = false },
            )
        }
    }
}

@Composable
private fun Dy2MineLoginRequired(authDead: Boolean, onLogin: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        BasicText(
            if (authDead) "登录状态已失效" else "登录后查看我的内容",
            style = AppText.title(17f).copy(color = DyColors.t1),
        )
        Spacer(Modifier.height(8.dp))
        BasicText(
            if (authDead) {
                (Dy2Api.authDeadMsg.ifBlank { "抖音要求重新验证登录" }) + "\n本机收藏、点赞和作品缓存已暂时隐藏"
            } else {
                "收藏、点赞、作品会在这里显示"
            },
            style = AppText.normal(12.5f, FontWeight.Normal).copy(color = DyColors.t3),
        )
        Spacer(Modifier.height(18.dp))
        Box(
            Modifier
                .clip(RoundedCornerShape(20.dp))
                .background(AppColors.accent)
                .clickable(onClick = onLogin)
                .padding(horizontal = 26.dp, vertical = 10.dp),
        ) {
            BasicText(
                if (authDead) "重新登录抖音" else "登录抖音",
                style = AppText.normal(14f, FontWeight.Medium).copy(color = Color.White),
            )
        }
    }
}

/** 网格卡片：3:4 封面 + 底部渐变信息条（点赞 / 发布时间） */
@Composable
private fun MineGridCard(p: DouyinApi.Post, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(3f / 4f)
            .clip(RoundedCornerShape(3.dp))
            .background(DyColors.field)
            .clickable(onClick = onClick),
    ) {
        if (p.cover.isNotBlank()) {
            AsyncImage(
                model = p.cover,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(42.dp)
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            1f to Color(0x99000000),
                        ),
                    ),
            )
        }
        Row(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                "赞 " + fmtWan(p.likes),
                style = AppText.normal(9.5f, FontWeight.Normal).copy(color = Color.White),
                maxLines = 1,
            )
            Spacer(Modifier.weight(1f))
            p.createTime.takeIf { it > 0 }?.let { t ->
                BasicText(
                    fmtDate(t),
                    style = AppText.normal(9f, FontWeight.Normal).copy(color = Color(0xCCFFFFFF)),
                    maxLines = 1,
                )
            }
        }
    }
}

internal fun fmtWan(s: String): String {
    val n = s.toLongOrNull() ?: return s.ifBlank { "0" }
    return when {
        n >= 100_000_000 -> String.format(java.util.Locale.US, "%.1f亿", n / 100_000_000.0)
        n >= 10_000 -> String.format(java.util.Locale.US, "%.1f万", n / 10_000.0)
        else -> n.toString()
    }
}

/** 状态栏真实高度（外层消费过 insets 时 statusBarsPadding 会变 0） */
@Composable
internal fun dyStatusTop(): androidx.compose.ui.unit.Dp {
    val view = androidx.compose.ui.platform.LocalView.current
    val d = androidx.compose.ui.platform.LocalDensity.current
    val px = runCatching {
        view.rootWindowInsets?.getInsets(android.view.WindowInsets.Type.statusBars())?.top ?: 0
    }.getOrDefault(0)
    return with(d) { px.toDp() }
}
