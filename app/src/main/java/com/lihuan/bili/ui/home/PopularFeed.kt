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
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import com.lihuan.bili.data.BiliApi
import com.lihuan.bili.data.VideoItem
import com.lihuan.bili.ui.NavGeo
import com.lihuan.bili.ui.components.CouiFeedCard
import com.lihuan.bili.ui.components.LargeVideoCard
import com.lihuan.bili.ui.components.SmallVideoCard
import com.lihuan.bili.ui.components.DurationBadge
import com.lihuan.bili.ui.components.FeedImage
import com.lihuan.bili.ui.components.FollowTag
import com.lihuan.bili.ui.components.HintBox
import com.lihuan.bili.ui.components.LoadingRow
import com.lihuan.bili.ui.components.RefreshBox
import com.lihuan.bili.ui.components.formatCount
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import kotlinx.coroutines.launch
import com.lihuan.bili.ui.components.forceScrollToTop

/** 热门列表常驻缓存，理由同首页推荐：切 tab 回来不重新拉取。 */
private object PopularCache {
    val items = mutableStateOf<List<VideoItem>>(emptyList())
    val page = mutableIntStateOf(1)
    val ended = mutableStateOf(false)
    val loaded = mutableStateOf(false)
    val listIndex = mutableIntStateOf(0)
}

@Composable
fun PopularFeed(padding: PaddingValues, homeReset: Int = 0, onOpenVideo: (String, String) -> Unit) {
    var loading by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val columns = com.lihuan.bili.ui.components.Adaptive.listColumns()
    val gridState = rememberLazyGridState(initialFirstVisibleItemIndex = PopularCache.listIndex.intValue)
    val chipBackdrop = com.itos.coui.backdrop.rememberCouiBackdrop()
    val items = PopularCache.items.value
    val ended = PopularCache.ended.value

    // 排行榜：和热门共用一个列表，切换分区时整页换数据
    var rankMode by remember { mutableStateOf(false) }
    var rankRid by remember { mutableIntStateOf(0) }
    var rankItems by remember { mutableStateOf<List<VideoItem>>(emptyList()) }
    var rankLoading by remember { mutableStateOf(false) }
    LaunchedEffect(rankMode, rankRid) {
        if (!rankMode) return@LaunchedEffect
        rankLoading = true
        rankItems = runCatching { BiliApi.ranking(rankRid) }.getOrDefault(emptyList())
        rankLoading = false
    }
    val shown = if (rankMode) rankItems else items


    DisposableEffect(Unit) {
        onDispose { PopularCache.listIndex.intValue = gridState.firstVisibleItemIndex }
    }

    // 顶栏骰子注册到「热门」分区：热门 / 排行榜两种视图都从当前这一屏里抽
    val latestShown = androidx.compose.runtime.rememberUpdatedState(shown)
    androidx.compose.runtime.DisposableEffect(Unit) {
        HomeRandom.register("热门") {
            val pick = latestShown.value.filter { it.bvid.isNotBlank() }.randomOrNull()
            if (pick == null) {
                false
            } else {
                onOpenVideo(pick.bvid, pick.title)
                true
            }
        }
        HomeRandom.registerPool("热门") { latestShown.value.filter { it.bvid.isNotBlank() } }
        onDispose { HomeRandom.unregister("热门") }
    }

    fun load(reset: Boolean) {
        if (loading) return
        loading = true
        if (reset) refreshing = true
        val requestPage = if (reset) 1 else PopularCache.page.intValue
        scope.launch {
            val result = runCatching { BiliApi.popular(requestPage) }.getOrDefault(emptyList())
            if (result.isEmpty()) {
                if (reset) failed = true else PopularCache.ended.value = true
            } else {
                PopularCache.items.value = if (reset) result else PopularCache.items.value + result
                PopularCache.page.intValue = requestPage + 1
                failed = false
            }
            PopularCache.loaded.value = true
            loading = false
            refreshing = false
        }
    }

    LaunchedEffect(Unit) {
        if (!PopularCache.loaded.value) load(true)
    }

    val needMore by remember {
        androidx.compose.runtime.derivedStateOf {
            val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            last >= gridState.layoutInfo.totalItemsCount - 4 && gridState.layoutInfo.totalItemsCount > 2
        }
    }
    LaunchedEffect(needMore, items.size) {
        if (needMore && !loading && !ended && items.isNotEmpty() && !rankMode) load(false)
    }

    Column(Modifier.fillMaxSize()) {
        // 双击底栏「首页」= 回到第一行并重新拉一遍（不是只滚回去）
    LaunchedEffect(homeReset) {
        if (homeReset > 0) {
            gridState.forceScrollToTop()
            load(true)
        }
    }

    RefreshBox(
        refreshing = refreshing,
        onRefresh = { load(true) },
        modifier = Modifier.fillMaxSize(),
        // 指示器从标题栏下沿滑出来，别被顶部标题挡住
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
                item(key = "mode", span = { GridItemSpan(maxLineSpan) }) {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RankChip("综合热门", !rankMode) {
                            rankMode = false
                            scope.launch { gridState.scrollToItem(0) }
                        }
                        Spacer(Modifier.size(8.dp))
                        RankChip("排行榜", rankMode) {
                            rankMode = true
                            scope.launch { gridState.scrollToItem(0) }
                        }
                    }
                }
                if (rankMode) {
                    item(key = "regions", span = { GridItemSpan(maxLineSpan) }) {
                        com.itos.coui.chip.ChipTabRow(
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            items = RANK_REGIONS.map { (id, label) ->
                                com.itos.coui.chip.CouiChipTabItem(id, label)
                            },
                            selectedKey = rankRid,
                            onSelectedKeyChange = { key ->
                                rankRid = (key as? Int) ?: rankRid
                            },
                            backdrop = chipBackdrop,
                        )
                    }
                }
                items(
                    count = shown.size,
                    key = { index -> "p" + shown[index].bvid + index },
                    contentType = { "popular" },
                ) { index ->
                    val item = shown[index]
                    // 热门和推荐必须是同一套卡片：同样的外框、同样的标题两行、同样的行高，
                    // 否则两栏往下滚就对不齐。热门只是多一个名次角标。
                    val open = { onOpenVideo(item.bvid, item.title) }
                    // 和首页推荐/追更同一套位移动画：切列数、刷新插入都平滑挪位
                    val cardModifier = Modifier.animateItem()
                    if (columns == 1) {
                        CouiFeedCard(cardModifier, contentPadding = 0.dp, surface = true, radius = 12.dp) { LargeVideoCard(item, open, rank = index + 1, inset = 8.dp) }
                    } else {
                        CouiFeedCard(cardModifier, contentPadding = 0.dp, surface = true, radius = 12.dp) {
                            SmallVideoCard(item, open, rank = index + 1, inset = 8.dp)
                        }
                    }
                }

                if (shown.isEmpty() && !loading && !rankLoading) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        HintBox(
                            if (rankMode) "排行榜加载失败，请稍后再试"
                            else if (failed) "热门加载失败，请稍后再试" else "暂时没有内容",
                            "重新加载",
                        ) {
                            if (rankMode) {
                                scope.launch {
                                    rankLoading = true
                                    rankItems = runCatching { BiliApi.ranking(rankRid) }.getOrDefault(emptyList())
                                    rankLoading = false
                                }
                            } else {
                                load(true)
                            }
                        }
                    }
                }
                if (shown.isNotEmpty() && (loading || rankLoading)) {
                    item(span = { GridItemSpan(maxLineSpan) }) { LoadingRow() }
                }
                if (!rankMode && ended && items.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        BasicText(
                            "已经到底啦",
                            modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp),
                            style = AppText.normal(12f).copy(color = AppColors.secondary, textAlign = TextAlign.Center),
                        )
                    }
                }
            }
        }
    }
}

/** 排行榜分区：rid 0=全站，其余沿用官方分区 id。 */
private val RANK_REGIONS = listOf(
    0 to "全站",
    1 to "动画",
    3 to "音乐",
    4 to "游戏",
    36 to "知识",
    160 to "生活",
    181 to "影视",
)

@Composable
private fun RankChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) AppColors.accent else AppColors.card)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        BasicText(
            text,
            style = AppText.normal(12f).copy(color = if (selected) Color.White else AppColors.secondary),
        )
    }
}









