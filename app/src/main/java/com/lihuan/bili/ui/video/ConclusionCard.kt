package com.lihuan.bili.ui.video

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.BasicText
import com.lihuan.bili.data.BiliApi
import com.lihuan.bili.data.Session
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import kotlinx.coroutines.launch

private fun mmss(sec: Long): String {
    val s = sec.coerceAtLeast(0L)
    val m = s / 60
    val r = s % 60
    return if (m >= 60) {
        "%d:%02d:%02d".format(m / 60, m % 60, r)
    } else {
        "%d:%02d".format(m, r)
    }
}

/**
 * 简介里的「AI 总结」：用官方 view/conclusion 接口出摘要 + 分段，
 * 分段点一下直接把播放进度跳过去。没登录或视频没总结时只提示，不占地方。
 */
@Composable
fun ConclusionCard(
    bvid: String,
    cid: Long,
    upMid: Long,
    onSeekTo: (Long) -> Unit,
) {
    if (bvid.isBlank() || cid <= 0L) return
    var state by remember(bvid, cid) { mutableIntStateOf(0) } // 0 未请求 1 加载 2 有结果 3 没有
    var result by remember(bvid, cid) {
        mutableStateOf<BiliApi.Conclusion?>(BiliApi.videoConclusionCached(bvid, cid))
    }
    var expanded by remember(bvid, cid) { mutableStateOf(false) }
    // ★ 25.63.71：state=3 也可能是「这次没取到」（网络/风控/还没生成），不再当成永久结论
    var retryable by remember(bvid, cid) { mutableStateOf(false) }
    // ★ 25.63.74：官方那份拿不到时，用这条视频自己的字幕整理一份（标注来源，不冒充官方）
    var fromSubtitle by remember(bvid, cid) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun load(force: Boolean = false) {
        if (state == 1) return
        if (!Session.isLogin) {
            state = 3
            return
        }
        state = 1
        scope.launch {
            var r = runCatching { BiliApi.videoConclusion(bvid, cid, upMid, force) }.getOrNull()
            var viaSub = false
            if (r == null) {
                r = runCatching { BiliApi.conclusionFromSubtitle(bvid, cid) }.getOrNull()
                viaSub = r != null
            }
            result = r
            fromSubtitle = viaSub
            state = if (r == null) 3 else 2
            retryable = r == null && BiliApi.conclusionNote.isNotBlank()
            if (r != null) expanded = true
        }
    }

    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(top = 10.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(AppColors.card)
            .clickable { if (state == 2) expanded = !expanded else load(force = state == 3) }
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(20.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(AppColors.accent.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        "AI",
                        style = AppText.numbers(10f).copy(color = AppColors.accent, fontWeight = AppText.weight(FontWeight.Bold)),
                    )
                }
                Spacer(Modifier.width(8.dp))
                BasicText(
                    "AI 总结",
                    style = AppText.title(12.5f).copy(color = AppColors.primary, fontWeight = AppText.weight(FontWeight.SemiBold)),
                )
                Spacer(Modifier.width(8.dp))
                BasicText(
                    when (state) {
                        1 -> "正在生成…"
                        2 -> when {
                            fromSubtitle -> if (expanded) "字幕整理 · 点收缩起" else "字幕整理 · 点开看要点"
                            expanded -> "点收缩起"
                            else -> "点开看要点"
                        }
                        3 -> when {
                            !Session.isLogin -> "登录后可用"
                            retryable -> BiliApi.conclusionNote.ifBlank { "没取到，点这里重试" }
                            else -> "这条还没有 AI 总结"
                        }
                        else -> "一键看懂这期视频"
                    },
                    modifier = Modifier.weight(1f),
                    style = AppText.normal(11f).copy(color = AppColors.secondary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                BasicText(
                    when (state) {
                        1 -> ""
                        2 -> if (expanded) "收起" else "展开"
                        3 -> if (!Session.isLogin) "生成" else if (retryable) "重试" else "生成"
                        else -> "生成"
                    },
                    style = AppText.normal(12f).copy(color = AppColors.accent),
                )
            }
            val r = result
            if (state == 2 && r != null && expanded) {
                Spacer(Modifier.height(8.dp))
                if (r.summary.isNotBlank()) {
                    BasicText(
                        r.summary,
                        style = AppText.normal(12f).copy(color = AppColors.primary),
                        maxLines = 12,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                r.parts.forEach { part ->
                    if (part.title.isNotBlank()) {
                        Spacer(Modifier.height(9.dp))
                        BasicText(
                            part.title,
                            style = AppText.title(11.5f).copy(
                                color = AppColors.primary,
                                fontWeight = AppText.weight(FontWeight.SemiBold),
                            ),
                        )
                    }
                    part.points.forEach { point ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onSeekTo(point.atSec * 1000L) }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            BasicText(
                                mmss(point.atSec),
                                modifier = Modifier.width(46.dp),
                                style = AppText.numbers(11f).copy(color = AppColors.accent),
                            )
                            BasicText(
                                point.text,
                                modifier = Modifier.weight(1f),
                                style = AppText.normal(11.5f).copy(color = AppColors.secondary),
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
