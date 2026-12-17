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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.lihuan.bili.data.BiliApi
import com.lihuan.bili.data.LiveArea
import com.lihuan.bili.data.LiveFollow
import com.lihuan.bili.data.LiveRoom
import com.lihuan.bili.ui.NavGeo
import com.lihuan.bili.ui.components.AppIcon
import com.lihuan.bili.ui.components.FeedImage
import com.lihuan.bili.ui.components.HintBox
import com.lihuan.bili.ui.components.LoadingRow
import com.lihuan.bili.ui.components.RefreshBox
import com.lihuan.bili.ui.components.formatCount
import com.lihuan.bili.ui.components.forceScrollToTop
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import kotlinx.coroutines.launch

/** 一个分区的列表缓存：切到别的分区再切回来，不重新请求、也不丢滚动位置。 */
internal class LiveTabState {
    val rooms = mutableStateOf<List<LiveRoom>>(emptyList())
    val page = mutableIntStateOf(1)
    val ended = mutableStateOf(false)
    val failed = mutableStateOf(false)
    val index = mutableIntStateOf(0)
}

/** 直播页常驻缓存：推荐/各分区各自一份，加上关注开播和分区名。 */
internal object LiveCache {
    private val tabs = HashMap<Int, LiveTabState>()
    fun tab(id: Int): LiveTabState = tabs.getOrPut(id) { LiveTabState() }

    /** 0 = 推荐（官方首页推荐流），其余是 parent_area_id */
    val selected = mutableIntStateOf(0)
    val areas = mutableStateOf<List<LiveArea>>(emptyList())
    val follows = mutableStateOf<List<LiveFollow>>(emptyList())
    val followsTried = mutableStateOf(false)

    /** 「全部标签」页点回来的：0 = 推荐，-1 = 二级分区（用 subAreaId 拉流） */
    val subAreaId = mutableIntStateOf(0)
}

@Composable
fun LiveRecommendFeed(
    padding: PaddingValues,
    homeReset: Int = 0,
    onOpenLive: (Long, String) -> Unit,
    onOpenLiveFollows: () -> Unit = {},
    onOpenAllAreas: () -> Unit = {},
) {
    val areas = LiveCache.areas.value
    val follows = LiveCache.follows.value
    val selected = LiveCache.selected.intValue
    val subArea = LiveCache.subAreaId.intValue
    // 选了二级分区就单开一份缓存，切回一级分区列表还在原处
    val tabKey = if (subArea > 0) -subArea else selected
    val tab = LiveCache.tab(tabKey)
    val rooms = tab.rooms.value
    val ended = tab.ended.value
    val failed = tab.failed.value
    // 推荐页（只在推荐页）把「我关注的主播正在直播」也混进列表：官方推荐流就是这么混的，
    // 隔两条插一条关注在播，置顶先来一条关注。切到具体分区就是纯分区内容，不掺关注。
    // 关注在播的房间号：卡片上给 UP 名字前面打「已关注」
    val followedIds = remember(follows) {
        follows.filter { it.roomId > 0L && !it.hot }.map { it.roomId }.toSet()
    }
    val cards: List<LiveRoom> = remember(rooms, follows, selected, subArea) {
        if (selected != 0 || subArea != 0 || follows.isEmpty()) {
            rooms
        } else {
            val seen = HashSet<Long>()
            val mine = ArrayList<LiveRoom>()
            follows.forEach { f ->
                if (f.roomId > 0L && !f.hot && seen.add(f.roomId)) {
                    mine.add(
                        LiveRoom(
                            roomId = f.roomId,
                            title = f.title.ifBlank { f.uname },
                            cover = f.cover,
                            uname = f.uname,
                            face = f.face,
                            online = f.online,
                            area = "",
                        )
                    )
                }
            }
            if (mine.isEmpty()) {
                rooms
            } else {
                val out = ArrayList<LiveRoom>(rooms.size + mine.size)
                var mi = 0
                rooms.forEachIndexed { i, r ->
                    if (i % 2 == 0 && mi < mine.size) out.add(mine[mi++])
                    if (seen.add(r.roomId)) out.add(r)
                }
                while (mi < mine.size) out.add(mine[mi++])
                out
            }
        }
    }
    var loading by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // 每个分区各自记自己的滚动位置：切回来还在原处
    val gridState = remember(tabKey) {
        androidx.compose.foundation.lazy.grid.LazyGridState(tab.index.intValue, 0)
    }

    DisposableEffect(tabKey) {
        onDispose { tab.index.intValue = gridState.firstVisibleItemIndex }
    }

    fun load(reset: Boolean) {
        if (loading) return
        loading = true
        if (reset) refreshing = true
        val requestPage = if (reset) 1 else tab.page.intValue
        scope.launch {
            val result = runCatching {
                when {
                    selected == 0 -> BiliApi.liveRecommend(requestPage)
                    // 全部标签页点的是二级分区：按那个 area_id 拉
                    subArea > 0 -> BiliApi.liveByArea(selected, requestPage, subArea)
                    else -> BiliApi.liveByArea(selected, requestPage)
                }
            }.getOrDefault(emptyList())
            if (result.isEmpty()) {
                if (reset) tab.failed.value = true else tab.ended.value = true
            } else {
                tab.rooms.value = if (reset) result else (tab.rooms.value + result).distinctBy { it.roomId }
                tab.page.intValue = requestPage + 1
                tab.failed.value = false
                tab.ended.value = false
            }
            loading = false
            refreshing = false
        }
    }

    // 关注在播：接口拿不到（没登录 / 抖动）就用上次落盘的那份顶一下，别让这块整片消失
    suspend fun refreshFollows() {
        val got = runCatching { BiliApi.liveFollowingRooms(60) }.getOrDefault(emptyList())
        LiveCache.follows.value = if (got.isNotEmpty()) {
            runCatching { com.lihuan.bili.data.LiveCache.save(got) }
            got
        } else {
            com.lihuan.bili.data.LiveCache.load().ifEmpty { LiveCache.follows.value }
        }
    }

    // 分区名和「关注在播」各拉一次，之后靠下拉刷新
    LaunchedEffect(Unit) {
        if (LiveCache.areas.value.isEmpty()) {
            LiveCache.areas.value = runCatching { BiliApi.liveAreas() }.getOrDefault(emptyList())
        }
        if (!LiveCache.followsTried.value) {
            LiveCache.followsTried.value = true
            refreshFollows()
        }
    }

    LaunchedEffect(tabKey) { if (tab.rooms.value.isEmpty() && !loading) load(true) }

    // 直播地址提前拉：卡还没点，playurl 已经在路上，进直播间少等一个来回
    val firstVisible by remember { derivedStateOf { gridState.firstVisibleItemIndex } }
    LaunchedEffect(firstVisible, cards.size, tabKey) {
        cards.drop(firstVisible).take(4).forEach { room ->
            runCatching { BiliApi.prefetchLive(room.roomId) }
        }
    }

    val needMore by remember {
        derivedStateOf {
            val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            last >= gridState.layoutInfo.totalItemsCount - 4 && gridState.layoutInfo.totalItemsCount > 2
        }
    }
    LaunchedEffect(needMore, rooms.size, selected) {
        if (needMore && !loading && !ended && rooms.isNotEmpty()) load(false)
    }

    Box(Modifier.fillMaxSize()) {
        // 双击底栏「首页」= 回到第一行并重新拉一遍（不是只滚回去）
        LaunchedEffect(homeReset) {
            if (homeReset > 0) {
                gridState.forceScrollToTop()
                refreshFollows()
                load(true)
            }
        }

        RefreshBox(
            refreshing = refreshing,
            onRefresh = {
                scope.launch { refreshFollows() }
                load(true)
            },
            modifier = Modifier.fillMaxSize(),
            // 指示器从标题栏下沿滑出来，别被顶部标题挡住
            indicatorTopPadding = padding.calculateTopPadding(),
        ) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(com.lihuan.bili.ui.components.Adaptive.liveColumns()),
                state = gridState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 12.dp,
                    end = 12.dp,
                    top = padding.calculateTopPadding() + 4.dp,
                    bottom = padding.calculateBottomPadding() + 24.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(if (com.lihuan.bili.data.Settings.cardStyle) 8.dp else 12.dp),
                horizontalArrangement = Arrangement.spacedBy(if (com.lihuan.bili.data.Settings.cardStyle) 8.dp else 8.dp),
            ) {
                // ① 我关注的主播正在直播（没登录/没人开播就整块不出现）
                if (follows.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        FollowLiveStrip(
                            follows = follows,
                            onOpen = onOpenLive,
                            onAll = onOpenLiveFollows,
                        )
                    }
                }
                // ② 直播分区：推荐 / 网游 / 手游 / 虚拟主播 …
                item(span = { GridItemSpan(maxLineSpan) }) {
                    AreaTabRow(
                        areas = areas,
                        selected = selected,
                        onSelect = {
                            LiveCache.subAreaId.intValue = 0
                            if (it != selected) LiveCache.selected.intValue = it
                        },
                        onAllAreas = { onOpenAllAreas() },
                    )
                }
                items(cards.size, key = { i -> "live_" + tabKey + "_" + cards[i].roomId + "_" + i }) { i ->
                    val room = cards[i]
                    LiveCard(room, followed = room.roomId in followedIds) { onOpenLive(room.roomId, room.title) }
                }
                if (cards.isEmpty() && !loading) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        HintBox(if (failed) "直播加载失败，请稍后再试" else "这个分区暂时没人开播", "重新加载") {
                            load(true)
                        }
                    }
                }
                if (loading && rooms.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) { LoadingRow() }
                }
                if (ended && rooms.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        BasicText(
                            "已经到底啦",
                            modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp),
                            style = AppText.normal(12f)
                                .copy(color = AppColors.secondary, textAlign = TextAlign.Center),
                        )
                    }
                }
            }
        }
    }
}

/** 「我的关注 26人正在直播」+ 一排圆形头像，官方直播页头部那一条。 */
@Composable
private fun FollowLiveStrip(
    follows: List<LiveFollow>,
    onOpen: (Long, String) -> Unit,
    onAll: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText(
                "我的关注",
                style = AppText.title(14.5f).copy(color = AppColors.primary),
            )
            Spacer(Modifier.width(6.dp))
            BasicText(
                follows.size.toString() + "人正在直播",
                style = AppText.numbers(11.5f).copy(color = AppColors.accent),
            )
            Spacer(Modifier.width(4.dp))
            // 官方这里是一个粉色小「声波」图标，表示正在直播
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(1.5.dp),
            ) {
                listOf(5.dp, 9.dp, 12.dp, 8.dp, 4.dp).forEach { h ->
                    Box(
                        Modifier
                            .width(1.6.dp)
                            .height(h)
                            .clip(RoundedCornerShape(50))
                            .background(AppColors.accent),
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Row(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable { onAll() }
                    .padding(start = 6.dp, end = 2.dp, top = 3.dp, bottom = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText("全部", style = AppText.normal(11.5f).copy(color = AppColors.secondary))
                AppIcon(Icons.Rounded.KeyboardArrowRight, AppColors.secondary, 14.dp)
            }
        }
        Spacer(Modifier.height(8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(follows.size, key = { i -> "lf" + follows[i].roomId + "_" + i }) { i ->
                val f = follows[i]
                Column(
                    Modifier
                        .width(58.dp)
                        .clickable(enabled = f.roomId > 0L) {
                            onOpen(f.roomId, f.title.ifBlank { f.uname })
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.size(56.dp)) {
                        FeedImage(f.face, Modifier.fillMaxSize(), CircleShape)
                        // 底部直播角标
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .clip(RoundedCornerShape(4.dp))
                                .background(AppColors.accent)
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                        ) {
                            BasicText(
                                "直播",
                                style = AppText.numbers(8f).copy(color = Color.White),
                            )
                        }
                    }
                    Spacer(Modifier.height(5.dp))
                    BasicText(
                        f.uname,
                        style = AppText.normal(10f).copy(color = AppColors.secondary, textAlign = TextAlign.Center),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** 分区 tab：推荐 / 各 parent 分区，右侧四宫格进「全部分区」。 */
@Composable
private fun AreaTabRow(
    areas: List<LiveArea>,
    selected: Int,
    onSelect: (Int) -> Unit,
    onAllAreas: () -> Unit,
) {
    val tabs = remember(areas) {
        buildList {
            add(LiveArea(0, "推荐"))
            addAll(areas)
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        LazyRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(15.dp),
        ) {
            items(tabs.size, key = { i -> "area" + tabs[i].id }) { i ->
                val area = tabs[i]
                val on = area.id == selected
                Column(
                    Modifier
                        .clickable { onSelect(area.id) }
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    BasicText(
                        area.name,
                        style = AppText.title(if (on) 14.5f else 13.5f).copy(
                            color = if (on) AppColors.primary else AppColors.secondary,
                        ),
                    )
                    Spacer(Modifier.height(3.dp))
                    Box(
                        Modifier
                            .width(if (on) 18.dp else 0.dp)
                            .height(3.dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (on) AppColors.accent else Color.Transparent),
                    )
                }
            }
        }
        Box(
            Modifier
                .padding(start = 6.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable { onAllAreas() }
                .padding(4.dp),
        ) {
            AppIcon(Icons.Rounded.GridView, AppColors.secondary, 21.dp)
        }
    }
}

@Composable
private fun LiveCard(room: LiveRoom, followed: Boolean = false, onClick: () -> Unit) {
    var bounds by remember { mutableStateOf(Rect.Zero) }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable {
                NavGeo.remember(bounds, room.cover)
                onClick()
            },
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9.6f)
                // 整块封面自己裁一次圆角：底部那层暗角渐变是铺满整个框的，
                // 不裁就会把下面两个圆角一起涂成直角色块（浅色封面上看着像被切了一刀）
                .clip(RoundedCornerShape(10.dp))
                .onGloballyPositioned { bounds = it.boundsInWindow() },
        ) {
            FeedImage(room.cover, Modifier.fillMaxSize(), RoundedCornerShape(10.dp))
            // 底部压一层暗角，观看数和分区名压在画面上也看得清
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0x00000000), Color(0x00000000), Color(0x66000000)),
                        ),
                    ),
            )
            Row(
                Modifier.align(Alignment.BottomStart).padding(start = 6.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(Icons.Rounded.Visibility, Color(0xF2FFFFFF), 12.dp)
                Spacer(Modifier.width(3.dp))
                BasicText(
                    formatCount(room.online),
                    style = AppText.numbers(10f).copy(color = Color(0xF2FFFFFF)),
                )
            }
            if (room.area.isNotBlank()) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 6.dp, bottom = 5.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0x59000000))
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                ) {
                    BasicText(room.area, style = AppText.numbers(9f).copy(color = Color.White))
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        BasicText(
            room.title,
            style = AppText.title(13f).copy(color = AppColors.primary),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            FeedImage(room.face, Modifier.size(17.dp), CircleShape)
            Spacer(Modifier.width(5.dp))
            // 这是我关注的主播在播：名字前面挂一个「已关注」
            if (followed) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(3.dp))
                        .background(AppColors.accent.copy(alpha = 0.14f))
                        .padding(horizontal = 3.dp, vertical = 1.dp),
                ) {
                    BasicText("已关注", style = AppText.numbers(8.5f).copy(color = AppColors.accent))
                }
                Spacer(Modifier.width(4.dp))
            }
            BasicText(
                room.uname,
                modifier = Modifier.weight(1f),
                style = AppText.normal(10.5f).copy(color = AppColors.secondary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            AppIcon(Icons.Rounded.MoreVert, AppColors.secondary, 14.dp)
        }
    }
}
