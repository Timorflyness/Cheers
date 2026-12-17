package com.lihuan.bili.ui.mine

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lihuan.bili.data.BiliApi
import com.lihuan.bili.data.DownloadStore
import com.lihuan.bili.ui.components.AppIcon
import com.lihuan.bili.ui.components.FeedImage
import com.lihuan.bili.ui.components.HintBox
import com.lihuan.bili.ui.components.PageScaffold
import com.lihuan.bili.ui.components.CouiConfirmDialog
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText

@Composable
fun DownloadsPage(
    onBack: () -> Unit,
    onOpenVideo: (String, Long) -> Unit,
) {
    var confirmClear by remember { mutableStateOf(false) }
    // 单条删除也要二次确认：缓存是本地文件，误点一下就得重下
    var pendingDelete by remember { mutableStateOf<com.lihuan.bili.data.CachedVideo?>(null) }
    val items = DownloadStore.items
    val active = DownloadStore.progress

    PageScaffold(
        title = "离线缓存",
        onBack = onBack,
        actions = {
            if (items.isNotEmpty()) {
                BasicText(
                    "清空",
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { confirmClear = true }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    style = AppText.normal(12.5f).copy(color = AppColors.secondary),
                )
            }
        },
    ) { padding ->
        val columns = com.lihuan.bili.ui.components.Adaptive.listColumns()
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 14.dp,
                end = 14.dp,
                top = padding.calculateTopPadding() + 6.dp,
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (active.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    BasicText(
                        "正在缓存 · ${active.size}",
                        modifier = Modifier.padding(start = 4.dp, top = 6.dp, bottom = 2.dp),
                        style = AppText.title(12.5f).copy(color = AppColors.primary),
                    )
                }
                items(active.keys.toList(), key = { "p" + it }, span = { GridItemSpan(maxLineSpan) }) { bvid ->
                    val p = active[bvid] ?: 0f
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(AppColors.card)
                            .padding(12.dp),
                    ) {
                        BasicText(
                            DownloadStore.activeTitles[bvid].orEmpty().ifBlank { bvid },
                            style = AppText.title(13f).copy(color = AppColors.primary),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(8.dp))
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(50))
                                .background(AppColors.primary.copy(alpha = 0.08f)),
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth(p.coerceIn(0f, 1f))
                                    .height(3.dp)
                                    .background(AppColors.accent),
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        BasicText(
                            "${(p * 100).toInt()}%",
                            style = AppText.numbers(10.5f).copy(color = AppColors.secondary),
                        )
                    }
                }
            }

            items(items.size, key = { "c" + items[it].bvid + items[it].cid }) { index ->
                val item = items[index]
                if (columns > 1) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onOpenVideo(item.bvid, item.cid) },
                    ) {
                        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                            FeedImage(item.cover, Modifier.fillMaxSize(), RoundedCornerShape(14.dp))
                            Box(
                                Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(6.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(androidx.compose.ui.graphics.Color(0x99000000))
                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                            ) {
                                BasicText(
                                    "已缓存",
                                    style = AppText.numbers(9.5f).copy(color = androidx.compose.ui.graphics.Color.White),
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        BasicText(
                            item.title,
                            style = AppText.title(13f).copy(color = AppColors.primary),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BasicText(
                                "${BiliApi.qnLabel(item.qn)} · ${mb(item.size)}",
                                style = AppText.numbers(10.5f).copy(color = AppColors.secondary),
                                modifier = Modifier.weight(1f),
                            )
                            Box(
                                Modifier
                                    .size(28.dp)
                                    .clip(RoundedCornerShape(50))
                                    .clickable { pendingDelete = item },
                                contentAlignment = Alignment.Center,
                            ) {
                                AppIcon(Icons.Rounded.Delete, AppColors.secondary, 15.dp)
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                } else Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onOpenVideo(item.bvid, item.cid) }
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(width = 118.dp, height = 70.dp)) {
                        FeedImage(item.cover, Modifier.fillMaxSize(), RoundedCornerShape(10.dp))
                        Box(
                            Modifier
                                .align(Alignment.BottomStart)
                                .padding(4.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(androidx.compose.ui.graphics.Color(0x99000000))
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                        ) {
                            BasicText(
                                "已缓存",
                                style = AppText.numbers(9.5f).copy(color = androidx.compose.ui.graphics.Color.White),
                            )
                        }
                    }
                    Spacer(Modifier.size(11.dp))
                    Column(Modifier.weight(1f)) {
                        BasicText(
                            item.title,
                            style = AppText.title(13f).copy(color = AppColors.primary),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(5.dp))
                        BasicText(
                            "${BiliApi.qnLabel(item.qn)} · ${mb(item.size)}",
                            style = AppText.numbers(10.5f).copy(color = AppColors.secondary),
                        )
                    }
                    Box(
                        Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(50))
                            .clickable { pendingDelete = item },
                        contentAlignment = Alignment.Center,
                    ) {
                        AppIcon(Icons.Rounded.Delete, AppColors.secondary, 17.dp)
                    }
                }
            }

            if (items.isEmpty() && active.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { HintBox("还没有缓存，去视频页右上角三点菜单点「下载」", null, null) }
            }
        }
    }

    if (confirmClear) {
        CouiConfirmDialog(
            title = "清空全部缓存？",
            message = "会删除已下载的视频文件",
            confirmText = "清空",
            onConfirm = { DownloadStore.clearAll() },
            onDismiss = { confirmClear = false },
        )
    }

    pendingDelete?.let { target ->
        CouiConfirmDialog(
            title = "删除这个缓存？",
            message = "「${target.title}」的视频文件会从本机删掉，想再看要重新下载。",
            confirmText = "删除",
            onConfirm = {
                DownloadStore.delete(target)
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null },
        )
    }
}

private fun mb(size: Long): String {
    val m = size / 1024.0 / 1024.0
    return if (m >= 1024) "%.1fG".format(m / 1024) else "%.0fM".format(m)
}



