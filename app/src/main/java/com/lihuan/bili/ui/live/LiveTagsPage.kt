package com.lihuan.bili.ui.live

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lihuan.bili.data.BiliApi
import com.lihuan.bili.data.LiveAreaGroup
import com.lihuan.bili.data.LiveSubArea
import com.lihuan.bili.data.Prefs
import com.lihuan.bili.ui.components.FeedImage
import com.lihuan.bili.ui.components.HintBox
import com.lihuan.bili.ui.components.LoadingRow
import com.lihuan.bili.ui.components.PageScaffold
import com.lihuan.bili.ui.home.LiveCache
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText

/** 最近点过的二级分区（只存 id，名字和图标从分区树里现查）。 */
internal fun liveRecentAreaIds(): List<Int> =
    Prefs.str("live_recent_area_ids").split(",")
        .mapNotNull { it.trim().toIntOrNull() }
        .filter { it > 0 }
        .distinct()
        .take(10)

internal fun liveRememberArea(id: Int) {
    if (id <= 0) return
    val list = (listOf(id) + liveRecentAreaIds()).distinct().take(10)
    Prefs.put("live_recent_area_ids", list.joinToString(","))
}

/**
 * 「全部标签」页：照着官方直播页那一屏做的。
 * 我的常用标签 → 一级分区 tab → 二级分区图标网格；点任意图标回直播页并切到那个分区。
 */
@Composable
fun LiveTagsPage(
    onBack: () -> Unit,
) {
    var groups by remember { mutableStateOf<List<LiveAreaGroup>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    // 0 = 推荐（把各分区的热门标签混在一起）
    var parent by remember { mutableIntStateOf(LiveCache.selected.intValue) }
    var editing by remember { mutableStateOf(false) }
    var recentTmp by remember { mutableIntStateOf(0) }

    LaunchedEffect(recentTmp) {
        if (groups.isEmpty()) loading = true
        groups = runCatching { BiliApi.liveAreaTree() }.getOrDefault(groups)
        failed = groups.isEmpty()
        loading = false
    }

    val allSubs = remember(groups) { groups.flatMap { it.subs } }
    val recent = remember(groups, recentTmp) {
        liveRecentAreaIds().mapNotNull { id -> allSubs.find { it.id == id } }
    }
    val shown: List<LiveSubArea> = remember(groups, parent) {
        if (parent == 0) {
            // 推荐：每个一级分区取前两个，混成官方那种「热门标签」墙
            groups.flatMap { g -> g.subs.take(2) }.distinctBy { it.id }
        } else {
            groups.find { it.id == parent }?.subs.orEmpty()
        }
    }

    PageScaffold(
        title = "全部标签",
        onBack = onBack,
        actions = {
            if (recent.isNotEmpty()) {
                BasicText(
                    if (editing) "完成" else "编辑",
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { editing = !editing }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    style = AppText.normal(12f).copy(
                        color = if (editing) AppColors.accent else AppColors.secondary,
                    ),
                )
            }
        },
    ) { inset ->
        Box(Modifier.fillMaxSize()) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(4),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 10.dp,
                    end = 10.dp,
                    top = inset.calculateTopPadding() + 6.dp,
                    bottom = inset.calculateBottomPadding() + 26.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                // ① 我的常用标签
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BasicText(
                                "我的常用标签",
                                style = AppText.title(15f).copy(color = AppColors.primary),
                            )
                            Spacer(Modifier.width(8.dp))
                            BasicText(
                                "点击进入标签",
                                style = AppText.normal(11f).copy(color = AppColors.secondary),
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        if (recent.isEmpty()) {
                            BasicText(
                                "看过的分区会出现在这里",
                                style = AppText.normal(11f).copy(color = AppColors.secondary),
                            )
                        } else {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(recent.size, key = { i -> "rc" + recent[i].id }) { i ->
                                    val area = recent[i]
                                    Column(
                                        Modifier.width(52.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                    ) {
                                        Box(Modifier.size(46.dp)) {
                                            AreaIcon(area, 46)
                                            if (editing) {
                                                Box(
                                                    Modifier
                                                        .align(Alignment.TopEnd)
                                                        .size(16.dp)
                                                        .clip(RoundedCornerShape(50))
                                                        .background(Color(0x99000000))
                                                        .clickable {
                                                            // 编辑态：点叉把这个标签从常用里删掉
                                                            val left = liveRecentAreaIds() - area.id
                                                            Prefs.put(
                                                                "live_recent_area_ids",
                                                                left.joinToString(","),
                                                            )
                                                            recentTmp++
                                                        },
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    BasicText(
                                                        "✕",
                                                        style = AppText.numbers(9f).copy(color = Color.White),
                                                    )
                                                }
                                            }
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        BasicText(
                                            area.name,
                                            style = AppText.normal(9.5f).copy(
                                                color = AppColors.secondary,
                                                textAlign = TextAlign.Center,
                                            ),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(0.5.dp)
                                .background(AppColors.divider),
                        )
                    }
                }

                // ② 一级分区 tab
                item(span = { GridItemSpan(maxLineSpan) }) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        val tabs = buildList {
                            add(LiveAreaGroup(0, "推荐"))
                            addAll(groups)
                        }
                        items(tabs.size, key = { i -> "pt" + tabs[i].id }) { i ->
                            val tab = tabs[i]
                            val on = tab.id == parent
                            Column(
                                Modifier.clickable { parent = tab.id }.padding(vertical = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                BasicText(
                                    tab.name,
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
                }

                // ③ 二级分区图标墙
                items(shown.size, key = { i -> "sg" + shown[i].id }) { i ->
                    val area = shown[i]
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                // 回直播页：切到这个二级分区，顺手记进常用
                                LiveCache.selected.intValue = area.parentId
                                LiveCache.subAreaId.intValue = area.id
                                liveRememberArea(area.id)
                                onBack()
                            }
                            .padding(vertical = 3.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        AreaIcon(area, 56)
                        Spacer(Modifier.height(6.dp))
                        BasicText(
                            area.name,
                            style = AppText.normal(11f).copy(
                                color = AppColors.primary,
                                textAlign = TextAlign.Center,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (loading && shown.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) { LoadingRow() }
                }
                if (!loading && shown.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        HintBox(if (failed) "标签加载失败，请稍后再试" else "这个分区暂时没有标签", "重试") {
                            recentTmp++
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AreaIcon(area: LiveSubArea, size: Int) {
    if (area.pic.isBlank()) {
        Box(
            Modifier
                .size(size.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(AppColors.accent.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(
                area.name.take(1),
                style = AppText.title(15f).copy(color = AppColors.accent),
            )
        }
    } else {
        FeedImage(
            url = area.pic,
            modifier = Modifier.size(size.dp),
            shape = RoundedCornerShape(10.dp),
        )
    }
}
