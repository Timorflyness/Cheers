package com.lihuan.bili.ui.pgc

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lihuan.bili.data.PgcApi
import com.lihuan.bili.data.PgcDetail
import com.lihuan.bili.data.PgcSeason
import com.lihuan.bili.data.Session

import com.lihuan.bili.ui.components.AppIcon
import com.lihuan.bili.ui.components.FeedImage
import com.lihuan.bili.ui.components.HintBox
import com.lihuan.bili.ui.components.LoadingRow
import com.lihuan.bili.ui.components.PageScaffold
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import kotlinx.coroutines.launch

/**
 * 番剧 / 影视 排行榜：顶部渐变头图 + 分类榜切换，条目是「名次 + 竖封面 + 评分 + 题材 + 简介 + 看至第几集 + 收藏」，
 * 对齐官方「热门榜单」那种信息量，但排版按我们自己的卡片风格来。
 */
private val RANK_TABS_BANGUMI = listOf("番剧榜" to 1, "国创榜" to 4)
private val RANK_TABS_CINEMA = listOf("电影榜" to 2, "电视剧榜" to 5, "纪录片榜" to 3)

@Composable
fun PgcRankPage(
    kind: String,
    onBack: () -> Unit,
    onOpenSeason: (Long, String) -> Unit,
) {
    val isBangumi = kind == "番剧"
    val tabs = if (isBangumi) RANK_TABS_BANGUMI else RANK_TABS_CINEMA
    var tabIndex by remember(kind) { mutableIntStateOf(0) }
    val seasonType = tabs[tabIndex].second

    var items by remember { mutableStateOf<List<PgcSeason>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var infos by remember { mutableStateOf<Map<Long, PgcDetail>>(emptyMap()) }
    var faved by remember { mutableStateOf<Set<Long>>(emptySet()) }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    androidx.activity.compose.BackHandler { onBack() }

    LaunchedEffect(seasonType) {
        loading = true
        failed = false
        items = runCatching { PgcApi.rank(seasonType, 3) }.getOrNull().orEmpty()
        failed = items.isEmpty()
        loading = false
    }

    // 榜单接口只有标题/封面/评分，简介和题材标签要按 season_id 逐条补。
    // 以前只补前 14 条而且是串行请求：一屏之后滑到第 18 名起就永远没有简介了。
    // 现在每行滚到可见时才补自己那一条，互不阻塞，滑到哪儿补到哪儿。
    suspend fun fillInfo(seasonId: Long) {
        if (infos.containsKey(seasonId)) return
        val d = runCatching { PgcApi.seasonInfo(seasonId) }.getOrNull() ?: return
        infos = infos + (seasonId to d)
    }

    PageScaffold(
        title = if (isBangumi) "番剧排行榜" else "影视排行榜",
        onBack = onBack,
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding()),
        ) {
            // 头图：官方那种「热门榜单」大字 + 一行说明
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .height(88.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(
                                AppColors.accent.copy(alpha = 0.92f),
                                AppColors.accent.copy(alpha = 0.30f),
                            )
                        )
                    ),
            ) {
                Column(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 18.dp, bottom = 14.dp),
                ) {
                    BasicText(
                        "热门榜单",
                        style = AppText.title(25f).copy(
                            color = Color.White,
                            fontWeight = AppText.weight(FontWeight.Bold),
                        ),
                    )
                    Spacer(Modifier.height(3.dp))
                    BasicText(
                        "根据内容热度排名，每小时更新一次",
                        style = AppText.normal(11.5f).copy(color = Color.White.copy(alpha = 0.86f)),
                    )
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                tabs.forEachIndexed { i, tab ->
                    if (i > 0) Spacer(Modifier.width(8.dp))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(
                                if (i == tabIndex) AppColors.accent.copy(alpha = 0.14f) else AppColors.card
                            )
                            .clickable { if (i != tabIndex) tabIndex = i }
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                    ) {
                        BasicText(
                            tab.first,
                            style = AppText.normal(13f).copy(
                                color = if (i == tabIndex) AppColors.accent else AppColors.secondary,
                            ),
                        )
                    }
                }
            }

            when {
                loading && items.isEmpty() -> Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) { LoadingRow("正在加载…") }

                failed -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    HintBox("排行榜加载失败，稍后再试")
                }

                else -> LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 6.dp,
                        bottom = padding.calculateBottomPadding() + 28.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(items.size, key = { "rank" + items[it].seasonId }) { i ->
                        val season = items[i]
                        // 这一行进入可见范围才去补详情：并发、按需，不会一屏之后就没简介
                        LaunchedEffect(season.seasonId) { fillInfo(season.seasonId) }
                        val info = infos[season.seasonId]
                        RankRow(
                            rank = season.rank.takeIf { it > 0 } ?: (i + 1),
                            season = season,
                            info = info,
                            faved = faved.contains(season.seasonId),
                            modifier = Modifier.animateItem(),
                            onClick = { onOpenSeason(season.seasonId, season.title) },
                            onFav = {
                                if (!Session.isLogin) {
                                    android.widget.Toast.makeText(
                                        ctx, "请先登录后再收藏", android.widget.Toast.LENGTH_SHORT
                                    ).show()
                                } else {
                                    scope.launch {
                                        val add = !faved.contains(season.seasonId)
                                        val ok = runCatching {
                                            PgcApi.setSeasonFav(season.seasonId, add)
                                        }.getOrDefault(false)
                                        if (ok) {
                                            faved = if (add) faved + season.seasonId
                                            else faved - season.seasonId
                                            android.widget.Toast.makeText(
                                                ctx,
                                                if (add) "已收藏" else "已取消收藏",
                                                android.widget.Toast.LENGTH_SHORT,
                                            ).show()
                                        } else {
                                            android.widget.Toast.makeText(
                                                ctx, "收藏失败，稍后再试", android.widget.Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RankRow(
    rank: Int,
    season: PgcSeason,
    info: PgcDetail?,
    faved: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onFav: () -> Unit,
) {
    val score = season.score.trim().ifBlank { info?.score.orEmpty().trim() }
    val scoreText = if (score.isBlank()) "" else if (score.endsWith("分")) score else score + "分"
    val tags = info?.season?.styles.orEmpty().ifBlank { season.styles }
        .split("/").map { it.trim() }.filter { it.isNotBlank() }.take(3).joinToString("·")
    val desc = info?.desc.orEmpty().ifBlank { season.desc }
    val total = info?.episodes?.size ?: season.total

    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 2.dp),
    ) {
        Box(
            Modifier
                .size(width = 92.dp, height = 124.dp)
                .clip(RoundedCornerShape(12.dp)),
        ) {
            FeedImage(season.cover, Modifier.fillMaxSize(), RoundedCornerShape(12.dp))
            // 名次角：前三名金银铜，其余灰
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .clip(RoundedCornerShape(bottomEnd = 10.dp))
                    .background(
                        when (rank) {
                            1 -> Color(0xFFF0B33C)
                            2 -> Color(0xFFA9B2BC)
                            3 -> Color(0xFFCE9A69)
                            else -> Color(0x99000000)
                        }
                    )
                    .padding(horizontal = 7.dp, vertical = 3.dp),
            ) {
                BasicText(
                    rank.toString(),
                    style = AppText.numbers(13f).copy(
                        color = Color.White,
                        fontWeight = AppText.weight(FontWeight.Bold),
                    ),
                )
            }
            if (season.badge.isNotBlank()) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(5.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xAA000000))
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                ) {
                    BasicText(
                        season.badge,
                        style = AppText.numbers(9.5f).copy(color = Color.White),
                    )
                }
            }
        }

        Spacer(Modifier.width(12.dp))

        Column(Modifier.weight(1f)) {
            BasicText(
                season.title,
                style = AppText.title(16f).copy(
                    color = AppColors.primary,
                    fontWeight = AppText.weight(FontWeight.SemiBold),
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (scoreText.isNotBlank()) {
                    BasicText(
                        scoreText,
                        style = AppText.numbers(13.5f).copy(color = Color(0xFFE8963C)),
                    )
                    Spacer(Modifier.width(8.dp))
                }
                if (tags.isNotBlank()) {
                    BasicText(
                        tags,
                        style = AppText.normal(11.5f).copy(color = AppColors.secondary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (desc.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                BasicText(
                    desc,
                    style = AppText.normal(12f).copy(color = AppColors.secondary.copy(alpha = 0.85f)),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(AppColors.card)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppIcon(Icons.Rounded.PlayArrow, AppColors.accent, 13.dp)
                    Spacer(Modifier.width(2.dp))
                    BasicText(
                        if (total > 0) "看至第" + total + "集" else "立即观看",
                        style = AppText.normal(11.5f).copy(color = AppColors.primary),
                    )
                }
                Spacer(Modifier.width(8.dp))
                if (season.viewsText.isNotBlank()) {
                    BasicText(
                        season.viewsText,
                        style = AppText.normal(11f).copy(color = AppColors.secondary.copy(alpha = 0.7f)),
                    )
                }
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onFav)
                        .padding(6.dp),
                ) {
                    AppIcon(
                        if (faved) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        if (faved) AppColors.accent else AppColors.secondary,
                        19.dp,
                    )
                }
            }
        }
    }
}
