package com.lihuan.bili.ui.pgc

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lihuan.bili.data.BiliApi
import com.lihuan.bili.data.PgcCtx
import com.lihuan.bili.data.PgcApi
import com.lihuan.bili.data.PgcDetail
import com.lihuan.bili.ui.NavGeo
import com.lihuan.bili.data.PgcEpisode
import com.lihuan.bili.data.VideoItem
import com.lihuan.bili.ui.components.FeedImage
import com.lihuan.bili.ui.components.HintBox
import com.lihuan.bili.ui.components.LoadingRow
import com.lihuan.bili.ui.components.PageScaffold
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import java.util.Locale

/**
 * 番剧 / 影视 的详情：封面 + 评分 + 简介 + 多季切换 + 剧集卡 + 相关推荐。
 *
 * 多季（「第1季 / 第2季 / 第3季」「TV版 / 剧场版」）来自 season 接口的 seasons 字段，
 * 点一下就在本页换一季，不跳走；剧集按官方样式做成 16:9 卡（封面 + 会员角标 + 集数）。
 */
@Composable
fun PgcDetailPage(
    seasonId: Long,
    title: String,
    onBack: () -> Unit,
    onOpenEpisode: (bvid: String, title: String, epId: Long) -> Unit,
    onOpenVideo: (bvid: String, title: String) -> Unit = { _, _ -> },
    // 选集页会留在播放页底下不销毁；人在播放页时它不能抢返回键
    backActive: Boolean = true,
) {
    var currentId by remember(seasonId) { mutableLongStateOf(seasonId) }
    var detail by remember { mutableStateOf<PgcDetail?>(null) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var descOpen by remember { mutableStateOf(false) }
    var related by remember { mutableStateOf<List<VideoItem>>(emptyList()) }

    BackHandler(enabled = backActive) { onBack() }

    LaunchedEffect(currentId) {
        if (currentId <= 0L) {
            failed = true
            loading = false
            return@LaunchedEffect
        }
        loading = true
        failed = false
        descOpen = false
        related = emptyList()
        detail = runCatching { PgcApi.detail(currentId) }.getOrNull()
        loading = false
        failed = detail == null || detail?.episodes.isNullOrEmpty()
        val seed = detail?.episodes?.firstOrNull()?.bvid.orEmpty()
        if (seed.isNotBlank()) {
            val rel = runCatching { BiliApi.related(seed) }.getOrDefault(emptyList())
                .filter { it.bvid.isNotBlank() && it.bvid != seed }
            related = if (rel.isNotEmpty()) rel.take(6) else {
                // 番剧/影视的 bvid 在 archive/related 里查不到（接口对 PGC 直接回空），
                // 按作品名搜一批相关视频，官方「相关推荐」也是这个意思
                val kw = detail?.season?.title.orEmpty().ifBlank { title }
                runCatching { BiliApi.searchVideos(kw) }.getOrDefault(emptyList())
                    .filter { it.bvid.isNotBlank() }
                    .take(6)
            }
        }
    }

    val info = detail

    PageScaffold(title = info?.season?.title?.ifBlank { title } ?: title, onBack = onBack) { padding ->
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                LoadingRow("正在加载…")
            }

            info == null || info.episodes.isEmpty() -> Box(
                Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) { HintBox("这部作品暂时打不开，稍后再试") }

            else -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = padding.calculateTopPadding() + 8.dp,
                    bottom = padding.calculateBottomPadding() + 28.dp,
                ),
            ) {
                item {
                    Row(Modifier.fillMaxWidth()) {
                        Box(
                            Modifier
                                .width(104.dp)
                                .aspectRatio(3f / 4f)
                                .clip(RoundedCornerShape(12.dp)),
                        ) {
                            FeedImage(
                                info.season.cover,
                                Modifier.fillMaxSize(),
                                RoundedCornerShape(12.dp),
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            BasicText(
                                info.season.title,
                                style = AppText.title(17f).copy(
                                    color = AppColors.primary,
                                    fontWeight = AppText.weight(FontWeight.SemiBold),
                                ),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                val score = info.score.ifBlank { info.season.score }
                                if (score.isNotBlank()) {
                                    BasicText(
                                        "${score}分",
                                        style = AppText.numbers(13f).copy(
                                            color = AppColors.accent,
                                            fontWeight = AppText.weight(FontWeight.SemiBold),
                                        ),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                }
                                if (info.season.badge.isNotBlank()) {
                                    Box(
                                        Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(AppColors.accent.copy(alpha = 0.14f))
                                            .padding(horizontal = 5.dp, vertical = 1.dp),
                                    ) {
                                        BasicText(
                                            info.season.badge,
                                            style = AppText.numbers(9.5f)
                                                .copy(color = AppColors.accent),
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                }
                                BasicText(
                                    info.season.indexShow.ifBlank { "共${info.episodes.size}话" },
                                    style = AppText.normal(11.5f).copy(color = AppColors.secondary),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            val styles = info.season.styles.replace("/", " · ")
                            if (styles.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                BasicText(
                                    styles,
                                    style = AppText.normal(11.5f).copy(color = AppColors.secondary),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            BasicText(
                                "已观看 ${info.total.coerceAtLeast(info.episodes.size)} 话",
                                style = AppText.normal(11.5f).copy(color = AppColors.secondary),
                            )
                        }
                    }
                }

                val desc = info.desc.ifBlank { info.season.desc }
                if (desc.isNotBlank()) {
                    item {
                        Spacer(Modifier.height(14.dp))
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(AppColors.card)
                                .clickable { descOpen = !descOpen }
                                .padding(12.dp),
                        ) {
                            BasicText(
                                desc,
                                style = AppText.normal(12.5f).copy(color = AppColors.secondary),
                                maxLines = if (descOpen) Int.MAX_VALUE else 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!descOpen) {
                                Spacer(Modifier.height(4.dp))
                                BasicText(
                                    "展开简介",
                                    style = AppText.normal(11f).copy(color = AppColors.accent),
                                )
                            }
                        }
                    }
                }

                // 多季切换：同一部作品的第1季 / 第2季 / TV版 / 剧场版，都在这一页里选
                if (info.seasons.size > 1) {
                    item {
                        Spacer(Modifier.height(16.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                            items(info.seasons.size) { index ->
                                val s = info.seasons[index]
                                val selected = s.seasonId == currentId
                                Column(
                                    Modifier.clickable {
                                        if (!selected) currentId = s.seasonId
                                    },
                                ) {
                                    BasicText(
                                        s.title.ifBlank { "第${index + 1}季" },
                                        style = AppText.normal(13.5f).copy(
                                            color = if (selected) AppColors.accent else AppColors.primary,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        ),
                                    )
                                    Spacer(Modifier.height(5.dp))
                                    Box(
                                        Modifier
                                            .width(26.dp)
                                            .height(2.5f.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(
                                                if (selected) AppColors.accent else Color.Transparent,
                                            ),
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    Spacer(Modifier.height(18.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BasicText(
                            "选集",
                            style = AppText.title(14f).copy(
                                color = AppColors.primary,
                                fontWeight = AppText.weight(FontWeight.SemiBold),
                            ),
                        )
                        Spacer(Modifier.width(10.dp))
                        BasicText(
                            info.season.indexShow.ifBlank { "共${info.episodes.size}话" },
                            style = AppText.normal(11.5f).copy(color = AppColors.secondary),
                        )
                        Spacer(Modifier.weight(1f))
                        BasicText(
                            "全${info.episodes.size}集",
                            style = AppText.normal(11.5f).copy(color = AppColors.secondary),
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                }

                item {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        var base = 0
                        info.episodes.chunked(3).forEach { rowEps ->
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                rowEps.forEachIndexed { i, ep ->
                                    EpisodeCard(
                                        ep = ep,
                                        index = base + i,
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        PgcCtx.put(ep.bvid, ep.epId, info.season.seasonId)
                                        onOpenEpisode(ep.bvid, episodeTitle(info, ep), ep.epId)
                                    }
                                }
                                repeat(3 - rowEps.size) { Spacer(Modifier.weight(1f)) }
                            }
                            base += rowEps.size
                        }
                    }
                }

                if (related.isNotEmpty()) {
                    item {
                        Spacer(Modifier.height(24.dp))
                        BasicText(
                            "相关推荐",
                            style = AppText.title(14f).copy(
                                color = AppColors.primary,
                                fontWeight = AppText.weight(FontWeight.SemiBold),
                            ),
                        )
                        Spacer(Modifier.height(10.dp))
                    }
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            related.chunked(2).forEach { rowVideos ->
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    rowVideos.forEach { video ->
                                        RelatedVideoCard(video, Modifier.weight(1f)) {
                                            onOpenVideo(video.bvid, video.title)
                                        }
                                    }
                                    repeat(2 - rowVideos.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 剧集卡：16:9 封面 + 会员角标 + 左下集数，下面一行标题，和官方选集一致。 */
@Composable
private fun EpisodeCard(
    ep: PgcEpisode,
    index: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var bounds by remember { mutableStateOf(Rect.Zero) }
    Column(
        modifier.clickable {
            NavGeo.remember(bounds, ep.cover)
            onClick()
        },
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(8.dp))
                .background(AppColors.card)
                .onGloballyPositioned { bounds = it.boundsInWindow() },
        ) {
            val cover = ep.cover
            if (cover.isNotBlank()) {
                FeedImage(cover, Modifier.fillMaxSize(), RoundedCornerShape(8.dp))
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.42f)),
                        ),
                    ),
            )
            val badge = ep.badge
            if (badge.contains("会员")) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(AppColors.accent)
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                ) {
                    BasicText(
                        "会员",
                        style = AppText.numbers(9f).copy(color = Color.White),
                    )
                }
            }
            BasicText(
                "第${ep.title.ifBlank { (index + 1).toString() }}集",
                style = AppText.numbers(10.5f).copy(color = Color.White),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 6.dp, bottom = 5.dp),
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(5.dp))
        BasicText(
            ep.longTitle.ifBlank { ep.title },
            style = AppText.normal(11.5f).copy(color = AppColors.primary),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 相关推荐卡：16:9 封面 + 时长 + 标题 + UP 主，和信息流里的视频卡同款排法。 */
@Composable
private fun RelatedVideoCard(
    video: VideoItem,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    // 和首页视频卡一样记下封面矩形：点进播放页后，返回才能从小球/卡片位置展开收回
    var bounds by remember { mutableStateOf(Rect.Zero) }
    Column(
        modifier.clickable {
            NavGeo.remember(bounds, video.cover)
            onClick()
        },
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(8.dp))
                .background(AppColors.card)
                .onGloballyPositioned { bounds = it.boundsInWindow() },
        ) {
            FeedImage(video.cover, Modifier.fillMaxSize(), RoundedCornerShape(8.dp))
            if (video.durationSec > 0) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(5.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                ) {
                    BasicText(
                        clockText(video.durationSec),
                        style = AppText.numbers(9.5f).copy(color = Color.White),
                    )
                }
            }
        }
        Spacer(Modifier.height(5.dp))
        BasicText(
            video.title,
            style = AppText.normal(12f).copy(color = AppColors.primary),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(3.dp))
        BasicText(
            buildString {
                if (video.upName.isNotBlank()) append(video.upName)
                if (video.views > 0) {
                    if (isNotEmpty()) append(" · ")
                    append(viewsText(video.views))
                }
            },
            style = AppText.normal(10.5f).copy(color = AppColors.secondary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun clockText(sec: Int): String {
    val h = sec / 3600
    val m = (sec % 3600) / 60
    val s = sec % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%02d:%02d", m, s)
}

private fun viewsText(n: Long): String = when {
    n >= 100000000L -> String.format(Locale.US, "%.1f亿", n / 100000000.0)
    n >= 10000L -> String.format(Locale.US, "%.1f万", n / 10000.0)
    else -> n.toString()
}

private fun episodeTitle(detail: PgcDetail, ep: PgcEpisode): String {
    val season = detail.season.title
    val head = ep.title.ifBlank { "" }
    val tail = ep.longTitle
    return buildString {
        if (season.isNotBlank()) append("《").append(season).append("》")
        if (head.isNotBlank()) append(head)
        if (tail.isNotBlank()) {
            if (head.isNotBlank()) append(" ")
            append(tail)
        }
    }.ifBlank { "《$season》" }
}
