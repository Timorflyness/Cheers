package com.lihuan.bili.ui.messages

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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lihuan.bili.data.BiliApi
import com.lihuan.bili.ui.components.AppIcon
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText

/**
 * 系统通知会话的详情页（「社区中心」那一条）。
 * 版式照官方：粉底标题栏 + 白卡通知 + 灰色时间戳分隔，每张卡是标题 / 说明 / 几行键值 / 查看详情。
 */
@Composable
fun SysNotifyPage(
    mid: Long,
    title: String,
    onBack: () -> Unit,
    fallback: String = "",
) {
    var notices by remember(mid) { mutableStateOf<List<BiliApi.SysNotice>>(emptyList()) }
    var loading by remember(mid) { mutableStateOf(true) }
    var failed by remember(mid) { mutableStateOf(false) }

    LaunchedEffect(mid) {
        loading = true
        failed = false
        val list = runCatching { BiliApi.sysNotices(mid) }.getOrDefault(emptyList())
        notices = list
        loading = false
        failed = list.isEmpty()
        // 消息接口拉空时，至少把会话列表里那条摘要做成一张卡，别点进去是一片空白
        if (list.isEmpty() && fallback.isNotBlank()) {
            notices = listOf(
                BiliApi.SysNotice("s0", 0L, "系统通知", fallback, emptyList(), fallback),
            )
            failed = false
        }
    }

    Column(Modifier.fillMaxSize().background(AppColors.page)) {
        // 粉底标题栏：官方这里整条是品牌粉，返回箭头和标题都是白的
        Row(
            Modifier
                .fillMaxWidth()
                .background(AppColors.accent)
                .statusBarsPadding()
                .height(54.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) { AppIcon(Icons.Rounded.ArrowBack, Color.White, 21.dp) }
            Spacer(Modifier.width(4.dp))
            BasicText(
                title.ifBlank { "社区中心" },
                style = AppText.title(18f).copy(
                    color = Color.White,
                    fontWeight = AppText.weight(FontWeight.SemiBold),
                ),
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
        }

        when {
            loading && notices.isEmpty() -> Box(
                Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                BasicText("加载中…", style = AppText.normal(13f).copy(color = AppColors.secondary))
            }

            notices.isEmpty() -> Box(
                Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    if (failed) "没拉到通知，返回重进试试" else "还没有通知",
                    style = AppText.normal(13f).copy(color = AppColors.secondary),
                )
            }

            else -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(notices, key = { it.id }) { n ->
                    NoticeCard(n)
                }
            }
        }
    }
}

@Composable
private fun NoticeCard(n: BiliApi.SysNotice) {
    var expanded by remember(n.id) { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(AppColors.card),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 14.dp)) {
            if (n.time > 0L) {
                BasicText(
                    noticeTime(n.time),
                    style = AppText.numbers(12.5f).copy(color = AppColors.secondary),
                )
                Spacer(Modifier.height(8.dp))
            }
            BasicText(
                n.title,
                style = AppText.title(17f).copy(
                    color = AppColors.primary,
                    fontWeight = AppText.weight(FontWeight.Bold),
                ),
            )
            if (n.body.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                BasicText(
                    if (expanded) n.body else n.body.take(64) + if (n.body.length > 64) "…" else "",
                    style = AppText.normal(14f).copy(color = AppColors.primary),
                )
            }
            if (n.rows.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                n.rows.forEach { (k, v) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                        BasicText(
                            k,
                            style = AppText.normal(13.5f).copy(color = AppColors.secondary),
                            modifier = Modifier.width(88.dp),
                        )
                        BasicText(
                            v,
                            style = AppText.title(14.5f).copy(
                                color = AppColors.primary,
                                fontWeight = AppText.weight(FontWeight.Medium),
                            ),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(0.6.dp).background(AppColors.secondary.copy(alpha = 0.12f)))
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                "查看详情",
                style = AppText.normal(13.5f).copy(color = AppColors.primary),
                modifier = Modifier.weight(1f),
            )
            AppIcon(
                Icons.Rounded.KeyboardArrowRight,
                AppColors.secondary.copy(alpha = 0.6f),
                18.dp,
            )
        }
    }
}

/** 官方那行灰色时间：2026-12-3 22:24 */
private fun noticeTime(ts: Long): String {
    if (ts <= 0L) return ""
    val cal = java.util.Calendar.getInstance().apply {
        timeInMillis = if (ts < 10_000_000_000L) ts * 1000L else ts
    }
    val y = cal.get(java.util.Calendar.YEAR)
    val mo = cal.get(java.util.Calendar.MONTH) + 1
    val d = cal.get(java.util.Calendar.DAY_OF_MONTH)
    val h = cal.get(java.util.Calendar.HOUR_OF_DAY)
    val mi = cal.get(java.util.Calendar.MINUTE)
    return String.format(java.util.Locale.CHINA, "%d-%d-%d %02d:%02d", y, mo, d, h, mi)
}
