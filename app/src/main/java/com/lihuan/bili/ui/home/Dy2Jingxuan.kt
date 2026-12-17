package com.lihuan.bili.ui.home

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import coil.compose.AsyncImage
import com.lihuan.bili.data.DouyinApi
import com.lihuan.bili.data.Dy2Api
import com.lihuan.bili.data.Dy2Dislike
import com.lihuan.bili.data.DebugLog
import com.lihuan.bili.ui.components.AppIcon
import com.lihuan.bili.ui.components.RefreshBox
import com.lihuan.bili.ui.components.RotatingLoader
import com.lihuan.bili.ui.theme.AppText
import com.lihuan.bili.ui.theme.DyColors
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * ★ 25.63.101：精选列表缓存。
 * 点进视频播放再返回时不重新请求第一页，列表内容与滚动位置原样保留；
 * 只有首次进入、手动点刷新或下拉刷新时才重新取第一批。
 */
private object JxStore {
    var items by mutableStateOf<List<DouyinApi.Post>>(emptyList())
    var nextPage by mutableIntStateOf(2)
    var hasMore by mutableStateOf(true)
    var loading by mutableStateOf(false)
    var loadingMore by mutableStateOf(false)
    var note by mutableStateOf("")
    var loadedOnce by mutableStateOf(false)
    var enrichDone by mutableStateOf(false)
    val grid = LazyGridState()
}

/**
 * ★ 25.63.102：精选「按账号兴趣」重排。
 *
 * 网页 module/feed 返回的是一份通用精选池（谁看都差不多），跟登录账号的点赞/收藏无关。
 * 这里拿本机缓存的「我的点赞 / 我的收藏」当兴趣画像：
 *   - 作者（sec_uid / 昵称）→ 同作者加权；
 *   - 标题里拆出的话题/关键词 → 命中关键词加权；
 * 再按得分稳定排序，让账号爱看的那类内容排到前面，同时过一遍「不感兴趣」黑名单。
 * 另在后台顺带拿 1~2 个点赞作者的最近作品 + 1 条兴趣关键词搜索，作为账号专属候选补进池子。
 */
private object JxRank {
    @Volatile private var uids: Set<String> = emptySet()
    @Volatile private var words: List<String> = emptyList()
    @Volatile private var built: Boolean = false

    fun hasProfile(): Boolean = uids.isNotEmpty() || words.isNotEmpty()

    fun refreshFromCache() {
        val src = ArrayList<DouyinApi.Post>()
        Dy2Api.cachedMy(Dy2Api.Tab.LIKE)?.let { src.addAll(it) }
        Dy2Api.cachedMy(Dy2Api.Tab.COLLECT)?.let { src.addAll(it) }
        build(src)
    }

    private fun build(src: List<DouyinApi.Post>) {
        if (src.isEmpty()) return
        val u = HashSet<String>()
        val w = ArrayList<String>()
        val seen = HashSet<String>()
        for (p in src.take(80)) {
            if (p.secUid.isNotBlank()) u.add(p.secUid)
            if (p.author.isNotBlank()) u.add("n:" + p.author)
            for (k in Dy2Dislike.wordsOf(p.title)) {
                if (k.length >= 3 && seen.add(k)) w.add(k)
            }
        }
        // 词太多会互相稀释，最多留 60 个
        uids = u
        words = w.take(60)
        built = true
    }

    /** 本机缓存里没有画像（没打开过「我的」）时，静默拉一页点赞/收藏补画像，最多等 5 秒 */
    suspend fun ensureProfile() {
        refreshFromCache()
        if (hasProfile() || !Dy2Api.loggedIn()) return
        val like = runCatching { withTimeoutOrNull(5_000) { Dy2Api.myList(Dy2Api.Tab.LIKE, 20) } }.getOrNull()
        if (like == null || like.list.isEmpty()) {
            runCatching { withTimeoutOrNull(5_000) { Dy2Api.myList(Dy2Api.Tab.COLLECT, 20) } }
        }
        refreshFromCache()
        if (hasProfile()) DebugLog.log("DY2", "精选画像 作者=${uids.size} 词=${words.size}")
    }

    fun rank(list: List<DouyinApi.Post>): List<DouyinApi.Post> {
        if (list.size <= 1 || (!hasProfile())) return list
        val us = uids
        val ws = words
        val scored = list.map { p ->
            var s = 0
            if (p.secUid.isNotBlank() && us.contains(p.secUid)) s += 8
            else if (p.author.isNotBlank() && us.contains("n:" + p.author)) s += 8
            if (ws.isNotEmpty() && p.title.isNotBlank()) {
                for (w in ws) if (p.title.contains(w)) s += 2
            }
            p to s
        }
        if (scored.none { it.second > 0 }) return list
        // sortedByDescending 是稳定排序，同分保持接口原顺序
        return scored.sortedByDescending { it.second }.map { it.first }
    }

    /**
     * 账号专属候选：点赞/收藏过的作者最近作品（最多 2 位）+ 一条兴趣关键词搜索。
     * 都要过登录态与「不感兴趣」；单个请求超时就跳过，不拖慢页面。
     */
    suspend fun interestPosts(ctx: Context): List<DouyinApi.Post> {
        val src = ArrayList<DouyinApi.Post>()
        Dy2Api.cachedMy(Dy2Api.Tab.LIKE)?.let { src.addAll(it) }
        Dy2Api.cachedMy(Dy2Api.Tab.COLLECT)?.let { src.addAll(it) }
        if (src.isEmpty()) return emptyList()
        val seenIds = src.map { it.id }.toHashSet()
        val out = LinkedHashMap<String, DouyinApi.Post>()
        val authors = src.map { it.secUid }.filter { it.isNotBlank() }.distinct().take(2)
        for (uid in authors) {
            val f = runCatching {
                withTimeoutOrNull(4_500) { Dy2Api.userPosts(uid, 0, 6) }
            }.getOrNull()
            f?.list.orEmpty().forEach {
                if (it.id.isNotBlank() && it.id !in seenIds && out.size < 12) out.putIfAbsent(it.id, it)
            }
        }
        val kw = words.firstOrNull { it.length in 4..10 } ?: words.firstOrNull { it.length >= 3 }
        if (!kw.isNullOrBlank() && out.size < 16) {
            val f = runCatching {
                withTimeoutOrNull(6_500) { Dy2Api.search(kw, 0, 0, 8) }
            }.getOrNull()
            f?.list.orEmpty().forEach {
                if (it.id.isNotBlank() && it.id !in seenIds && out.size < 20) out.putIfAbsent(it.id, it)
            }
            if (out.isNotEmpty()) DebugLog.log("DY2", "精选兴趣补充 词=$kw 共=${out.size}条")
        }
        return Dy2Dislike.apply(ctx, out.values.toList())
    }
}

/**
 * ★ 25.63.102：抖音「精选」分区（从抖新「更多」面板进）。
 * 版式对齐官方精选页：顶部一条 1.7:1 大卡（通栏大图 + 标题 + 作者），
 * 下面两列 4:3 横图卡片，标题两行 + 作者小头像；信息密度接近官方，不再是一屏两条巨卡。
 * 数据过黑名单并按账号兴趣重排，另补账号专属候选。
 */
@Composable
internal fun Dy2JingxuanPage(
    onClose: () -> Unit,
    onPick: (List<DouyinApi.Post>, Int) -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val topInset = androidx.compose.foundation.layout.WindowInsets.statusBars
        .asPaddingValues().calculateTopPadding()
    val navBottom = androidx.compose.foundation.layout.WindowInsets.navigationBars
        .asPaddingValues().calculateBottomPadding()
    val grid = JxStore.grid
    var refreshKey by remember { mutableIntStateOf(0) }

    BackHandler(enabled = true) { onClose() }

    // 白底页面：状态栏/导航栏图标切深色，离开恢复浅色（抖新播放页是黑底白图标）
    val view = LocalView.current
    val activity = remember(ctx) { unwrapJxActivity(ctx) }
    val jxDark = com.lihuan.bili.ui.theme.AppColors.isDark
    DisposableEffect(activity, view) {
        val c = activity?.window?.let { WindowCompat.getInsetsController(it, view) }
        c?.isAppearanceLightStatusBars = !jxDark
        c?.isAppearanceLightNavigationBars = !jxDark
        onDispose {
            c?.isAppearanceLightStatusBars = false
            c?.isAppearanceLightNavigationBars = false
        }
    }

    LaunchedEffect(refreshKey) {
        // ★ 25.63.101：从播放页返回时 refreshKey 仍是 0 且已加载过 —— 直接保持原列表与滚动位置
        if (refreshKey == 0 && JxStore.loadedOnce) return@LaunchedEffect
        if (JxStore.loading || JxStore.loadingMore) return@LaunchedEffect
        JxStore.loading = true
        JxStore.note = ""
        JxRank.refreshFromCache()
        val f = runCatching { Dy2Api.jingxuan(refreshIndex = 1, pullType = 0) }.getOrNull()
        if (f == null) {
            JxStore.loadedOnce = false
            JxStore.note = Dy2Api.lastNote.ifBlank { "没取到精选内容" }
            if (JxStore.items.isEmpty()) JxStore.hasMore = false
        } else {
            val clean = Dy2Dislike.apply(ctx, f.list.distinctBy { it.id })
            JxStore.items = JxRank.rank(clean)
            JxStore.nextPage = 2
            JxStore.hasMore = f.hasMore && JxStore.items.isNotEmpty()
            JxStore.loadedOnce = true
            JxStore.enrichDone = false
            if (JxStore.items.isEmpty()) {
                JxStore.note = Dy2Api.lastNote.ifBlank { "精选暂时没有内容" }
                JxStore.hasMore = false
            }
        }
        JxStore.loading = false
    }

    // 后台补画像 + 账号专属候选，不卡首屏；离开页面会取消，回来时 enrichDone 仍为 false 会接着补
    LaunchedEffect(JxStore.loadedOnce, JxStore.enrichDone, refreshKey, JxStore.loading) {
        if (!JxStore.loadedOnce || JxStore.enrichDone || JxStore.loading) return@LaunchedEffect
        runCatching { JxRank.ensureProfile() }
        val extra = runCatching { JxRank.interestPosts(ctx) }.getOrNull().orEmpty()
        val atTop = grid.firstVisibleItemIndex == 0 && grid.firstVisibleItemScrollOffset == 0
        if (extra.isNotEmpty() || JxRank.hasProfile()) {
            if (atTop) {
                val combined = (extra + JxStore.items).distinctBy { it.id }
                val ranked = JxRank.rank(Dy2Dislike.apply(ctx, combined))
                if (ranked.isNotEmpty()) JxStore.items = ranked
            } else if (extra.isNotEmpty()) {
                val old = JxStore.items.map { it.id }.toSet()
                val add = extra.filter { it.id !in old }
                if (add.isNotEmpty()) JxStore.items = JxStore.items + add
            }
        }
        JxStore.enrichDone = true
    }

    fun loadMore() {
        if (JxStore.loading || JxStore.loadingMore || !JxStore.hasMore) return
        val pg = JxStore.nextPage
        JxStore.loadingMore = true
        scope.launch {
            val f = runCatching { Dy2Api.jingxuan(refreshIndex = pg, pullType = 2) }.getOrNull()
            if (f == null) {
                JxStore.note = Dy2Api.lastNote.ifBlank { "没取到更多精选" }
                JxStore.hasMore = false
            } else {
                val old = JxStore.items.map { it.id }.toHashSet()
                val add = JxRank.rank(
                    Dy2Dislike.apply(ctx, f.list.filter { old.add(it.id) }),
                )
                JxStore.items = JxStore.items + add
                JxStore.nextPage = pg + 1
                if (add.isEmpty() || !f.hasMore) JxStore.hasMore = false
            }
            JxStore.loadingMore = false
        }
    }

    LaunchedEffect(JxStore.items.size, JxStore.hasMore, JxStore.loading, JxStore.loadingMore) {
        if (JxStore.loading || JxStore.loadingMore || !JxStore.hasMore || JxStore.items.isEmpty()) return@LaunchedEffect
        snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .collect { last ->
                if (last >= JxStore.items.size - 7) loadMore()
            }
    }

    Box(Modifier.fillMaxSize().background(DyColors.page)) {
        Column(Modifier.fillMaxSize().padding(top = topInset)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(36.dp).clip(CircleShape).background(DyColors.field).clickable { onClose() },
                    contentAlignment = Alignment.Center,
                ) { AppIcon(Icons.AutoMirrored.Rounded.ArrowBack, DyColors.t1, 20.dp) }
                Spacer(Modifier.width(10.dp))
                BasicText(
                    "精选",
                    style = AppText.normal(17f, FontWeight.Bold).copy(color = DyColors.t1),
                )
                Spacer(Modifier.weight(1f))
                if (JxStore.loading && JxStore.items.isNotEmpty()) {
                    RotatingLoader(size = 16.dp, color = DyColors.t2)
                    Spacer(Modifier.width(10.dp))
                }
                Box(
                    Modifier.size(36.dp).clip(CircleShape).background(DyColors.field).clickable {
                        if (!JxStore.loading) refreshKey++
                    },
                    contentAlignment = Alignment.Center,
                ) { AppIcon(Icons.Rounded.Refresh, DyColors.t1, 18.dp) }
            }

            when {
                JxStore.items.isEmpty() && JxStore.loading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            RotatingLoader(size = 22.dp, color = DyColors.t2)
                            Spacer(Modifier.height(10.dp))
                            BasicText(
                                "正在加载精选…",
                                style = AppText.normal(12.5f, FontWeight.Normal).copy(color = DyColors.t2),
                            )
                        }
                    }
                }
                JxStore.items.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            BasicText(
                                JxStore.note.ifBlank { "精选暂时没有内容" },
                                style = AppText.normal(12.5f, FontWeight.Normal).copy(color = DyColors.t2),
                                modifier = Modifier.padding(horizontal = 30.dp),
                            )
                            Spacer(Modifier.height(10.dp))
                            BasicText(
                                "点右上角刷新重试",
                                style = AppText.normal(12f, FontWeight.Medium).copy(color = DyColors.link),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(DyColors.field)
                                    .clickable { refreshKey++ }
                                    .padding(horizontal = 14.dp, vertical = 7.dp),
                            )
                        }
                    }
                }
                else -> {
                    RefreshBox(
                        refreshing = JxStore.loading,
                        onRefresh = { if (!JxStore.loading) refreshKey++ },
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        val hero = JxStore.items.first()
                        val rest = JxStore.items.drop(1)
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            state = grid,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 5.dp, end = 5.dp, bottom = navBottom + 18.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(19.dp),
                        ) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "hero_${hero.id}") {
                                JxHeroCard(hero) { onPick(JxStore.items, 0) }
                            }
                            itemsIndexed(rest, key = { _, p -> p.id }) { idx, p ->
                                JxVideoCard(p) { onPick(JxStore.items, idx + 1) }
                            }
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Box(
                                    Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    when {
                                        JxStore.loadingMore -> Row(verticalAlignment = Alignment.CenterVertically) {
                                            RotatingLoader(size = 14.dp, color = DyColors.t2)
                                            Spacer(Modifier.width(8.dp))
                                            BasicText(
                                                "正在加载更多精选…",
                                                style = AppText.normal(11.5f, FontWeight.Normal).copy(color = DyColors.t2),
                                            )
                                        }
                                        !JxStore.hasMore -> BasicText(
                                            "没有更多精选了",
                                            style = AppText.normal(11.5f, FontWeight.Normal).copy(color = DyColors.t3),
                                        )
                                        else -> BasicText(
                                            "继续上滑加载更多",
                                            style = AppText.normal(11.5f, FontWeight.Normal).copy(color = DyColors.t3),
                                        )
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

/** 卡片底部渐变 + 点赞数（左下）+ 时长（右下），官方精选卡片的共同角标 */
@Composable
private fun BoxScope.JxThumbBadges(p: DouyinApi.Post, big: Boolean) {
    val likeSize = if (big) 15.dp else 12.dp
    val likeText = if (big) 13f else 11f
    val dur = fmtJxDur(p.durationMs)
    Row(
        Modifier
            .align(Alignment.BottomStart)
            .fillMaxWidth()
            .padding(horizontal = if (big) 10.dp else 6.dp, vertical = if (big) 8.dp else 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(
            vector = Icons.Rounded.FavoriteBorder,
            tint = Color.White,
            size = likeSize,
        )
        Spacer(Modifier.width(3.dp))
        BasicText(
            fmtWan(p.likes),
            style = AppText.normal(likeText, FontWeight.Medium).copy(color = Color.White),
            maxLines = 1,
        )
        if (dur.isNotBlank()) {
            Spacer(Modifier.weight(1f))
            BasicText(
                dur,
                style = AppText.normal(likeText, FontWeight.Medium).copy(color = Color.White),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun JxAuthorRow(p: DouyinApi.Post, avatarSize: Int, textSize: Float) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (p.authorAvatar.isNotBlank()) {
            AsyncImage(
                model = coil.request.ImageRequest.Builder(LocalContext.current)
                    .data(p.authorAvatar)
                    .size(avatarSize * 4, avatarSize * 4)
                    .crossfade(false)
                    .build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(avatarSize.dp)
                    .clip(CircleShape)
                    .background(DyColors.field),
            )
            Spacer(Modifier.width(5.dp))
        }
        BasicText(
            p.author.ifBlank { "抖音用户" },
            style = AppText.normal(textSize, FontWeight.Normal).copy(color = DyColors.t2),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 官方精选页顶部大卡：通栏 1.7:1 大图 + 底部点赞/时长 + 下方粗体标题 + 作者行 */
@Composable
private fun JxHeroCard(p: DouyinApi.Post, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1440f / 848f)
                .background(DyColors.field),
        ) {
            if (p.cover.isNotBlank()) {
                AsyncImage(
                    model = coil.request.ImageRequest.Builder(LocalContext.current)
                        .data(p.cover)
                        .size(1080, 636)
                        .crossfade(false)
                        .build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(58.dp)
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                1f to Color(0x66000000),
                            ),
                        ),
                )
            }
            JxThumbBadges(p, big = true)
        }
        Spacer(Modifier.height(10.dp))
        BasicText(
            p.title.ifBlank { "精选视频" },
            style = AppText.normal(16.5f, FontWeight.Bold).copy(
                color = DyColors.t1,
                lineHeight = 22.5.sp,
            ),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 3.dp),
        )
        Spacer(Modifier.height(8.dp))
        Box(Modifier.padding(horizontal = 3.dp)) {
            JxAuthorRow(p, avatarSize = 22, textSize = 12.5f)
        }
        Spacer(Modifier.height(4.dp))
    }
}

/** 两列网格小卡：4:3 横图（和官方一致）+ 两行标题 + 作者小头像 */
@Composable
private fun JxVideoCard(p: DouyinApi.Post, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(4f / 3f)
                .clip(RoundedCornerShape(4.dp))
                .background(DyColors.field),
        ) {
            if (p.cover.isNotBlank()) {
                AsyncImage(
                    model = coil.request.ImageRequest.Builder(LocalContext.current)
                        .data(p.cover)
                        .size(560, 420)
                        .crossfade(false)
                        .build(),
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
                                1f to Color(0x80000000),
                            ),
                        ),
                )
            }
            JxThumbBadges(p, big = false)
        }
        Spacer(Modifier.height(7.dp))
        BasicText(
            p.title.ifBlank { "精选视频" },
            style = AppText.normal(13.5f, FontWeight.Medium).copy(
                color = DyColors.t1,
                lineHeight = 18.5.sp,
            ),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 3.dp),
        )
        Spacer(Modifier.height(7.dp))
        Box(Modifier.padding(horizontal = 3.dp)) {
            JxAuthorRow(p, avatarSize = 17, textSize = 11.5f)
        }
    }
}

private fun fmtJxDur(ms: Long): String {
    if (ms < 1_000L) return ""
    val s = ms / 1000L
    val h = s / 3600L
    val m = (s % 3600L) / 60L
    val sec = s % 60L
    return if (h > 0) String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, sec)
    else String.format(java.util.Locale.US, "%d:%02d", m, sec)
}

private fun unwrapJxActivity(ctx: Context): android.app.Activity? {
    var c: Context? = ctx
    while (c != null) {
        if (c is android.app.Activity) return c
        c = (c as? ContextWrapper)?.baseContext
    }
    return null
}