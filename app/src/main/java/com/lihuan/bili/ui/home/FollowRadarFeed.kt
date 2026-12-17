package com.lihuan.bili.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lihuan.bili.data.BiliApi
import com.lihuan.bili.data.DynamicEntry
import com.lihuan.bili.data.Session
import com.lihuan.bili.ui.components.Adaptive
import com.lihuan.bili.ui.components.CouiFeedCard
import com.lihuan.bili.ui.components.FeedGridSkeleton
import com.lihuan.bili.ui.components.HintBox
import com.lihuan.bili.ui.components.LargeVideoCard
import com.lihuan.bili.ui.components.LoadingRow
import com.lihuan.bili.ui.components.RefreshBox
import com.lihuan.bili.ui.components.SmallVideoCard
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/**
 * 追更雷达：把关注 UP 主的投稿按「天」分组，单列/双列跟首页同一个总开关
 * （Settings.dualColumn → Adaptive.listColumns()），卡片也用首页那两套，
 * 双列宽度、间距、圆角完全对齐，切列数时靠 animateItem 做重排动画。
 */
private object RadarCache {
    val items = mutableStateOf<List<DynamicEntry>>(emptyList())
    var offset = ""
    var ended = false
    var loaded = false
    var ver = -1
    val listIndex = mutableIntStateOf(0)
}

private fun tsOf(e: DynamicEntry): Long = if (e.time > 0) e.time else (e.video?.pubDate ?: 0L)

private fun dayKeyOf(sec: Long): String {
    val c = java.util.Calendar.getInstance().apply { timeInMillis = sec * 1000L }
    return "%04d-%02d-%02d".format(
        c.get(java.util.Calendar.YEAR),
        c.get(java.util.Calendar.MONTH) + 1,
        c.get(java.util.Calendar.DAY_OF_MONTH),
    )
}

private fun dayKeyShift(sec: Long, delta: Int): String {
    val c = java.util.Calendar.getInstance().apply { timeInMillis = sec * 1000L }
    c.add(java.util.Calendar.DAY_OF_MONTH, delta)
    return "%04d-%02d-%02d".format(
        c.get(java.util.Calendar.YEAR),
        c.get(java.util.Calendar.MONTH) + 1,
        c.get(java.util.Calendar.DAY_OF_MONTH),
    )
}

private val WEEK_CN = arrayOf("周日", "周一", "周二", "周三", "周四", "周五", "周六")

private fun weekdayOf(sec: Long): String {
    val c = java.util.Calendar.getInstance().apply { timeInMillis = sec * 1000L }
    return WEEK_CN[c.get(java.util.Calendar.DAY_OF_WEEK) - 1]
}

private fun hhmmOf(sec: Long): String {
    val c = java.util.Calendar.getInstance().apply { timeInMillis = sec * 1000L }
    return "%02d:%02d".format(c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE))
}

/** 「今天 12月3日」「昨天 12月2日」「12月1日」，跨年才带年份。 */
private fun dayTitleOf(sec: Long): String {
    val now = System.currentTimeMillis() / 1000L
    val today = dayKeyOf(now)
    val key = dayKeyOf(sec)
    val c = java.util.Calendar.getInstance().apply { timeInMillis = sec * 1000L }
    val md = "%d月%d日".format(
        c.get(java.util.Calendar.MONTH) + 1,
        c.get(java.util.Calendar.DAY_OF_MONTH),
    )
    return when {
        key == today -> "今天 $md"
        key == dayKeyShift(now, -1) -> "昨天 $md"
        c.get(java.util.Calendar.YEAR) == java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) -> md
        else -> "%d年%s".format(c.get(java.util.Calendar.YEAR), md)
    }
}

private sealed interface RadarRow {
    data class Day(
        val key: String,
        val title: String,
        val weekday: String,
        val count: Int,
        val ups: Int,
        val today: Boolean,
    ) : RadarRow

    data class Vid(val entry: DynamicEntry) : RadarRow
}

private fun buildRows(items: List<DynamicEntry>): List<RadarRow> {
    val sorted = items
        .filter { !it.video?.bvid.isNullOrBlank() }
        .sortedByDescending { tsOf(it) }
    val groups = LinkedHashMap<String, MutableList<DynamicEntry>>()
    for (e in sorted) groups.getOrPut(dayKeyOf(tsOf(e))) { ArrayList() }.add(e)
    val out = ArrayList<RadarRow>(sorted.size + groups.size)
    val now = System.currentTimeMillis() / 1000L
    val todayKey = dayKeyOf(now)
    if (groups[todayKey] == null) {
        // 今天一条都没有也要把日期头立在这儿：一眼能看到「今天 12月3日 还没更新」
        out.add(RadarRow.Day(todayKey, dayTitleOf(now), weekdayOf(now), 0, 0, true))
    }
    for ((key, list) in groups) {
        val first = list.first()
        out.add(
            RadarRow.Day(
                key = key,
                title = dayTitleOf(tsOf(first)),
                weekday = weekdayOf(tsOf(first)),
                count = list.size,
                ups = list.map { it.authorMid }.distinct().size,
                today = key == todayKey,
            )
        )
        for (e in list) out.add(RadarRow.Vid(e))
    }
    return out
}

/** 拉一页（内部会按需要连续补几页），返回「新增条数」与「这一轮请求是否成功」。 */
private suspend fun fetchMore(want: Int): Pair<Int, Boolean> {
    var added = 0
    var ok = false
    var rounds = 0
    while (added < want && !RadarCache.ended && rounds < 4) {
        rounds++
        val ask = RadarCache.offset
        var res = runCatching {
            withTimeout(9_000) { BiliApi.dynamics(1, ask, "video") }
        }.getOrNull() ?: break
        ok = true
        // 「关注-视频」这条流偶尔被风控降级成空页：首屏空就退一步拉综合关注流，再从里面筛视频
        if (rounds == 1 && ask.isBlank() && res.first.isEmpty()) {
            runCatching { withTimeout(9_000) { BiliApi.dynamics(1, ask, "all") } }.getOrNull()?.let { alt ->
                if (alt.first.isNotEmpty()) res = alt
            }
        }
        val fresh = ArrayList<DynamicEntry>()
        for (e in res.first) {
            if (e.video?.bvid.isNullOrBlank()) continue
            if (RadarCache.items.value.any { it.id == e.id }) continue
            fresh.add(e)
        }
        if (fresh.isNotEmpty()) {
            RadarCache.items.value = RadarCache.items.value + fresh
            added += fresh.size
        }
        val next = res.second
        // 游标不动 = 再拿同一个 offset 打转，直接收手
        if (next.isBlank() || next == ask) {
            RadarCache.ended = true
            break
        }
        RadarCache.offset = next
        if (!res.third) {
            RadarCache.ended = true
            break
        }
        if (fresh.isEmpty()) delay(250)
    }
    return added to ok
}

@Composable
fun FollowRadarFeed(
    padding: PaddingValues,
    homeReset: Int = 0,
    onOpenVideo: (String, String) -> Unit,
    onOpenUser: (Long, String, String) -> Unit = { _, _, _ -> },
    onOpenLogin: () -> Unit = {},
) {
    val items = RadarCache.items.value
    var loading by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val columns = Adaptive.listColumns()
    val gridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = RadarCache.listIndex.intValue,
    )
    val rows = remember(items) { buildRows(items) }

    fun load(reset: Boolean) {
        if (loading) return
        loading = true
        if (reset) {
            refreshing = true
            failed = false
            RadarCache.items.value = emptyList()
            RadarCache.offset = ""
            RadarCache.ended = false
        }
        scope.launch {
            val ok = runCatching { fetchMore(if (reset) 24 else 12) }
                .getOrDefault(0 to false)
                .second
            failed = !ok && RadarCache.items.value.isEmpty()
            RadarCache.loaded = true
            loading = false
            refreshing = false
        }
    }

    LaunchedEffect(Session.stateVersion) {
        // 登录/退出后关注关系变了，缓存跟着作废；从别的分区滑回来则直接用缓存
        if (!RadarCache.loaded || RadarCache.ver != Session.stateVersion) load(true)
        RadarCache.ver = Session.stateVersion
    }


    DisposableEffect(Unit) {
        onDispose { RadarCache.listIndex.intValue = gridState.firstVisibleItemIndex }
    }

    val needMore by remember {
        derivedStateOf {
            val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            last >= gridState.layoutInfo.totalItemsCount - 4 && gridState.layoutInfo.totalItemsCount > 3
        }
    }
    LaunchedEffect(needMore, rows.size) {
        if (needMore && !loading && !RadarCache.ended && items.isNotEmpty()) load(false)
    }

    Column(Modifier.fillMaxSize()) {
        // 双击底栏「首页」= 回到第一行并重新拉一遍（不是只滚回去）
    LaunchedEffect(homeReset) {
        if (homeReset > 0) {
            gridState.scrollToItem(0)
            load(true)
        }
    }

    RefreshBox(
            refreshing = refreshing,
            onRefresh = { if (Session.isLogin) load(true) },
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
                    top = padding.calculateTopPadding() + 2.dp,
                    bottom = padding.calculateBottomPadding() + 24.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(if (com.lihuan.bili.data.Settings.cardStyle) 6.dp else 14.dp),
                horizontalArrangement = Arrangement.spacedBy(if (com.lihuan.bili.data.Settings.cardStyle) 6.dp else 8.dp),
            ) {
                items(
                    count = rows.size,
                    key = { i ->
                        when (val r = rows[i]) {
                            is RadarRow.Day -> "d_" + r.key
                            is RadarRow.Vid -> "v_" + r.entry.id
                        }
                    },
                    span = { i ->
                        if (rows[i] is RadarRow.Day) GridItemSpan(maxLineSpan) else GridItemSpan(1)
                    },
                    contentType = { i -> if (rows[i] is RadarRow.Day) "day" else "video" },
                ) { i ->
                    val r = rows[i]
                    if (r is RadarRow.Day) {
                        DayHeader(r)
                    } else if (r is RadarRow.Vid) {
                        // 位移动画必须在 item 作用域里取：切列数时卡片滑到新位置
                        val cardModifier = Modifier.animateItem()
                        RadarCard(
                            row = r,
                            columns = columns,
                            cardModifier = cardModifier,
                            onOpenVideo = onOpenVideo,
                            onOpenUser = onOpenUser,
                        )
                    }
                }

                if (items.isEmpty() && loading) {
                    item(key = "skeleton", span = { GridItemSpan(maxLineSpan) }) {
                        FeedGridSkeleton(columns = columns)
                    }
                }

                if (items.isEmpty() && !loading) {
                    item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                        if (!Session.isLogin) {
                            HintBox(
                                "登录后这里会按天列出你关注的 UP 主更新",
                                "去登录",
                                onOpenLogin,
                            )
                        } else {
                            HintBox(
                                if (failed) "追更列表加载失败，请稍后再试" else "最近还没有关注的 UP 主更新",
                                if (failed) "重新加载" else null,
                                if (failed) ({ load(true) }) else null,
                            )
                        }
                    }
                }

                if (loading && items.isNotEmpty()) {
                    item(key = "loading", span = { GridItemSpan(maxLineSpan) }) { LoadingRow() }
                }

                if (RadarCache.ended && items.isNotEmpty()) {
                    item(key = "end", span = { GridItemSpan(maxLineSpan) }) {
                        BasicText(
                            "已经到底啦 · 再往下就是更早的更新",
                            modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                            style = AppText.normal(12f).copy(
                                color = AppColors.secondary,
                                textAlign = TextAlign.Center,
                            ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DayHeader(row: RadarRow.Day) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 14.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(width = 3.dp, height = 15.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(
                    if (row.today) AppColors.accent else AppColors.secondary.copy(alpha = 0.35f)
                )
        )
        Spacer(Modifier.width(8.dp))
        BasicText(
            row.title,
            style = AppText.title(15.5f).copy(
                color = if (row.today) AppColors.accent else AppColors.primary,
                fontWeight = AppText.weight(FontWeight.SemiBold),
            ),
        )
        Spacer(Modifier.width(6.dp))
        BasicText(
            row.weekday,
            style = AppText.normal(11f).copy(color = AppColors.secondary),
        )
        Spacer(Modifier.weight(1f))
        BasicText(
            if (row.count == 0) "今天还没有更新" else "${row.ups} 位 UP · ${row.count} 条",
            style = AppText.numbers(11f).copy(color = AppColors.secondary),
        )
    }
}

@Composable
private fun RadarCard(
    cardModifier: Modifier = Modifier,
    row: RadarRow.Vid,
    columns: Int,
    onOpenVideo: (String, String) -> Unit,
    onOpenUser: (Long, String, String) -> Unit,
) {
    val entry = row.entry
    val v = entry.video ?: return
    val card = v.copy(followed = true)
    val open = { onOpenVideo(card.bvid, card.title) }

    val name = entry.authorName.ifBlank { card.upName }
    val time = hhmmOf(tsOf(entry))

    CouiFeedCard(
        // 切单列/双列时卡片位置做位移动画，和首页一样是卡片滑到新位置，不是硬跳
        modifier = cardModifier,
        contentPadding = 0.dp, surface = true, radius = 12.dp,
    ) {
        if (columns == 1) {
            LargeVideoCard(
                item = card,
                onClick = open,
                timeText = time,
                inset = 8.dp,
            )
        } else {
            SmallVideoCard(
                item = card,
                onClick = open,
                // 双列副标题写「UP 名 时分」，时间跟在名字后面
                subtitle = if (time.isBlank()) name else "$name  $time",
                inset = 8.dp,
            )
        }
    }
}








