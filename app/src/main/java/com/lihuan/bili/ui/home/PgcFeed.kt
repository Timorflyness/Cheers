package com.lihuan.bili.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lihuan.bili.data.PgcApi
import com.lihuan.bili.data.PgcSeason
import com.lihuan.bili.ui.components.Adaptive
import com.lihuan.bili.ui.components.forceScrollToTop
import com.lihuan.bili.ui.components.CouiFeedCard
import com.lihuan.bili.ui.components.FeedGridSkeleton
import com.lihuan.bili.ui.components.FeedImage
import com.lihuan.bili.ui.components.HintBox
import com.lihuan.bili.ui.components.RefreshBox
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import kotlinx.coroutines.launch

/** 首页「番剧 / 影视」两页各自的缓存：切分区回来不重新拉，滚动位置也记住。 */
private class PgcFeedCache {
    val items = mutableStateOf<List<PgcSeason>>(emptyList())
    val page = mutableIntStateOf(1)
    val ended = mutableStateOf(false)
    val loaded = mutableStateOf(false)
    val listIndex = mutableIntStateOf(0)
}

private val pgcCaches = HashMap<String, PgcFeedCache>()
private fun cacheFor(key: String) = pgcCaches.getOrPut(key) { PgcFeedCache() }

/** 按「分区 + 二级分类」各存一份：番剧/国创、影视的 电影/电视剧/纪录片 互不干扰 */


@Composable
fun PgcFeed(
    kind: String,
    padding: PaddingValues,
    homeReset: Int = 0,
    onOpenPgc: (Long, String) -> Unit = { _, _ -> },
    /** 打开排行榜：番剧 / 影视 */
    onOpenRank: (String) -> Unit = {},
) {
    val isBangumi = kind == "番剧"
    val tabs: List<Pair<String, List<Int>>> = if (isBangumi) {
        listOf("番剧" to listOf(1), "国创" to listOf(4))
    } else {
        listOf("全部" to listOf(2, 3, 5), "电影" to listOf(2), "电视剧" to listOf(5), "纪录片" to listOf(3))
    }
    var tabIndex by remember { mutableIntStateOf(0) }
    val cacheKey = kind + "#" + tabIndex
    val cache = cacheFor(cacheKey)
    val types = tabs[tabIndex].second
    var loading by remember(cacheKey) { mutableStateOf(false) }
    var refreshing by remember(cacheKey) { mutableStateOf(false) }
    var failed by remember(cacheKey) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val columns = Adaptive.listColumns()
    val gridState = androidx.compose.runtime.key(cacheKey) { rememberLazyGridState(initialFirstVisibleItemIndex = cache.listIndex.intValue) }
    val items = cache.items.value

    DisposableEffect(Unit) {
        onDispose { cache.listIndex.intValue = gridState.firstVisibleItemIndex }
    }

    fun load(reset: Boolean) {
        if (loading) return
        loading = true
        if (reset) refreshing = true
        val requestPage = if (reset) 1 else cache.page.intValue
        scope.launch {
            if (reset) cache.ended.value = false
            // 首屏一次补满两页：单类型 tab 一页 30 条，进分区就有 60 条，
            // 不会再出现「十几条就到底」；下拉时照旧一页一页续
            val maxPages = if (reset && types.size == 1) 2 else 1
            val collected = ArrayList<PgcSeason>()
            var pageNo = requestPage
            var more = false
            var done = 0
            while (done < maxPages) {
                val pd = runCatching { PgcApi.index(types, pageNo, 30) }.getOrNull()
                if (pd == null || pd.items.isEmpty()) {
                    more = false
                    break
                }
                collected.addAll(pd.items)
                more = pd.hasMore
                pageNo++
                done++
                if (!more) break
            }
            val result: List<PgcSeason> = collected
            if (result.isEmpty()) {
                if (reset) failed = true else cache.ended.value = true
            } else {
                val fresh = result.filter { s -> cache.items.value.none { it.seasonId == s.seasonId } }
                if (fresh.isEmpty()) {
                    if (reset) {
                        cache.items.value = result
                        cache.page.intValue = pageNo
                    }
                    if (!more) cache.ended.value = true
                } else {
                    cache.items.value = if (reset) fresh else cache.items.value + fresh
                    cache.page.intValue = pageNo
                    // 这一页明显不满（各类型都到底了），就别再往下翻
                    if (!more) cache.ended.value = true
                }
                failed = false
            }
            cache.loaded.value = true
            loading = false
            refreshing = false
        }
    }

    LaunchedEffect(cacheKey) {
        if (!cache.loaded.value) load(true)
    }

    val needMore by remember {
        androidx.compose.runtime.derivedStateOf {
            val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            last >= gridState.layoutInfo.totalItemsCount - 4 && gridState.layoutInfo.totalItemsCount > 2
        }
    }
    LaunchedEffect(needMore, items.size) {
        if (needMore && !loading && !cache.ended.value && items.isNotEmpty()) load(false)
    }

    // 双击底栏「首页」= 回到第一行并重新拉一遍（不是只滚回去）
    LaunchedEffect(homeReset) {
        if (homeReset > 0) {
            gridState.forceScrollToTop()
            load(true)
        }
    }

    when {
        items.isEmpty() && loading -> FeedGridSkeleton(columns)
        items.isEmpty() && failed -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            HintBox("番剧 / 影视列表加载失败，下拉再试一次")
        }
        else -> RefreshBox(
            refreshing = refreshing,
            onRefresh = { load(true) },
            modifier = Modifier.fillMaxSize(),
            indicatorTopPadding = padding.calculateTopPadding(),
        ) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                state = gridState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                start = if (com.lihuan.bili.data.Settings.cardStyle) 8.dp else 10.dp,
                end = if (com.lihuan.bili.data.Settings.cardStyle) 8.dp else 10.dp,
                    top = padding.calculateTopPadding() + 6.dp,
                    bottom = padding.calculateBottomPadding() + 24.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(if (com.lihuan.bili.data.Settings.cardStyle) 6.dp else 14.dp),
                horizontalArrangement = Arrangement.spacedBy(if (com.lihuan.bili.data.Settings.cardStyle) 6.dp else 8.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        tabs.forEachIndexed { i, tab ->
                            if (i > 0) Spacer(Modifier.width(8.dp))
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        if (i == tabIndex) AppColors.accent.copy(alpha = 0.14f)
                                        else AppColors.card
                                    )
                                    .clickable {
                                        if (i != tabIndex) {
                                            tabIndex = i
                                            failed = false
                                        }
                                    }
                                    .padding(horizontal = 13.dp, vertical = 6.dp),
                            ) {
                                BasicText(
                                    tab.first,
                                    style = AppText.normal(12.5f).copy(
                                        color = if (i == tabIndex) AppColors.accent else AppColors.secondary,
                                    ),
                                )
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { onOpenRank(kind) }
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                        ) {
                            BasicText(
                                "热门榜单 ›",
                                style = AppText.normal(12f).copy(color = AppColors.secondary),
                            )
                        }
                    }
                }
                items(items.size, key = { "pgc" + items[it].seasonId }) { i ->
                    val season = items[i]
                    // 和首页推荐/热门一样：切单列/双列时卡片滑到新位置，不是硬跳
                    val cardModifier = Modifier.animateItem()
                    PgcCard(
                        season = season,
                        columns = columns,
                        modifier = cardModifier,
                    ) { onOpenPgc(season.seasonId, season.title) }
                }
                if (cache.ended.value && items.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(
                            Modifier.fillMaxWidth().padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText(
                                "已经到底了",
                                style = AppText.normal(11f).copy(color = AppColors.secondary),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PgcCard(
    season: PgcSeason,
    columns: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val radius = if (columns == 1) 12.dp else 8.dp
    // 卡片模式封面顶到卡边：只圆上面两角，跟卡片圆角对齐
    val coverShape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)
    CouiFeedCard(
        modifier = modifier,
        contentPadding = 0.dp, surface = true, radius = 12.dp,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(bottom = 8.dp),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(coverShape),
            ) {
                FeedImage(season.cover, Modifier.fillMaxSize(), coverShape)
                if (season.badge.isNotBlank()) {
                    // 大会员 / 独家：和官方一样贴在封面左上角
                    Box(
                        Modifier
                            .align(Alignment.TopStart)
                            .padding(if (columns == 1) 8.dp else 6.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(AppColors.accent.copy(alpha = 0.92f))
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                    ) {
                        BasicText(
                            season.badge,
                            style = AppText.numbers(10f).copy(color = Color.White),
                        )
                    }
                }
                if (season.score.isNotBlank()) {
                    Box(
                        Modifier
                            .align(Alignment.BottomEnd)
                            .padding(if (columns == 1) 8.dp else 6.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(Color(0x99000000))
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                    ) {
                        BasicText(
                            "${season.score}分",
                            style = AppText.numbers(10f).copy(color = Color.White),
                        )
                    }
                }
            }
            Spacer(Modifier.height(if (columns == 1) 9.dp else 7.dp))
            BasicText(
                season.title,
                style = AppText.title(if (columns == 1) 15.5f else 13.5f)
                    .copy(color = AppColors.primary),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
            Spacer(Modifier.height(if (columns == 1) 8.dp else 7.dp))
            Row(
                Modifier.padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    season.indexShow.ifBlank { season.seasonTypeName },
                    style = AppText.normal(if (columns == 1) 12f else 11f)
                        .copy(color = AppColors.secondary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                val styleTag = season.styles.substringBefore("/").trim()
                if (styleTag.isNotBlank()) {
                    Spacer(Modifier.width(6.dp))
                    BasicText(
                        styleTag,
                        style = AppText.normal(if (columns == 1) 11.5f else 10.5f)
                            .copy(color = AppColors.secondary.copy(alpha = 0.7f)),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}








