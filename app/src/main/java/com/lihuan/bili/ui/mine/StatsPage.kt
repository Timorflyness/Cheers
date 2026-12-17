package com.lihuan.bili.ui.mine

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lihuan.bili.data.WatchStats
import com.lihuan.bili.ui.components.PageScaffold
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText

/** 秒 -> "3 小时 12 分" / "48 分钟" / "不足 1 分钟" */
private fun hm(sec: Long): String {
    if (sec < 60L) return if (sec <= 0L) "0 分钟" else "不足 1 分钟"
    val h = sec / 3600
    val m = (sec % 3600) / 60
    return when {
        h <= 0L -> "$m 分钟"
        m <= 0L -> "$h 小时"
        else -> "$h 小时 $m 分"
    }
}

private fun shortHm(sec: Long): String {
    if (sec < 60L) return "0m"
    val h = sec / 3600
    val m = (sec % 3600) / 60
    return if (h > 0) "${h}h${if (m > 0) "${m}m" else ""}" else "${m}m"
}

@Composable
fun StatsPage(onBack: () -> Unit) {
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        runCatching { WatchStats.backfillFromHistory() }
        tick += 1
    }
    val days = remember(tick) { WatchStats.recentDays(14) }
    val hours = remember(tick) { WatchStats.hourHistogram() }
    val ups = remember(tick) { WatchStats.topUps(8) }
    val today = remember(tick) { WatchStats.today() }
    val week = remember(tick) { WatchStats.week() }
    val total = remember(tick) { WatchStats.total() }
    val streak = remember(tick) { WatchStats.streak() }
    val activeDays = remember(tick) { WatchStats.activeDays() }
    val avg = remember(tick) { WatchStats.dayAverage(14) }
    val prevWeek = remember(tick) { WatchStats.prevWeek() }
    val heat = remember(tick) { WatchStats.heatmap() }
    val modes = remember(tick) { WatchStats.modeSeconds() }
    val nets = remember(tick) { WatchStats.netSeconds() }
    val qnList = remember(tick) { WatchStats.qnSeconds() }
    val startsN = remember(tick) { WatchStats.startCount() }
    val completesN = remember(tick) { WatchStats.completeCount() }
    val topVideos = remember(tick) { WatchStats.topVideos(6) }
    val traffic = remember(tick) { WatchStats.estimatedBytes() }

    PageScaffold(title = "观看数据", onBack = onBack) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 14.dp,
                end = 14.dp,
                top = padding.calculateTopPadding() + 6.dp,
                bottom = padding.calculateBottomPadding() + 28.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 今日 + 关键指标
            item {
                StatCard {
                    BasicText("今天看了", style = AppText.normal(12.5f).copy(color = AppColors.secondary))
                    Spacer(Modifier.height(6.dp))
                    BasicText(
                        hm(today),
                        style = AppText.normal(30f).copy(color = AppColors.primary),
                    )
                    Spacer(Modifier.height(8.dp))
                    val delta = when {
                        prevWeek <= 0L && week <= 0L -> "上周还没有记录"
                        prevWeek <= 0L -> "上周没有记录"
                        else -> {
                            val pct = ((week - prevWeek) * 100.0 / prevWeek).toInt()
                            if (pct >= 0) "较上周 +$pct%" else "较上周 $pct%"
                        }
                    }
                    BasicText(
                        delta,
                        style = AppText.normal(11.5f).copy(
                            color = if (week >= prevWeek) AppColors.accent else AppColors.secondary,
                        ),
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth()) {
                        MiniStat("本周", shortHm(week), Modifier.weight(1f))
                        MiniStat("近 14 天日均", shortHm(avg), Modifier.weight(1f))
                        MiniStat("连续观看", if (streak > 0) "${streak} 天" else "0 天", Modifier.weight(1f))
                    }
                }
            }

            // 近 14 天柱状图
            item {
                StatCard {
                    SectionTitle("近 14 天", "最高 ${shortHm(days.maxOfOrNull { it.second } ?: 0L)}")
                    Spacer(Modifier.height(14.dp))
                    val accent = AppColors.accent
                    val accentSoft = accent.copy(alpha = 0.28f)
                    val gridColor = AppColors.divider
                    val maxV = (days.maxOfOrNull { it.second } ?: 0L).coerceAtLeast(60L)
                    Canvas(Modifier.fillMaxWidth().height(132.dp)) {
                        val n = days.size
                        val gap = size.width * 0.018f
                        val barW = (size.width - gap * (n - 1)) / n
                        // 三条参考线
                        repeat(3) { i ->
                            val y = size.height * (1f - (i + 1) / 3f)
                            drawLine(
                                color = gridColor,
                                start = Offset(0f, y),
                                end = Offset(size.width, y),
                                strokeWidth = 1f,
                            )
                        }
                        days.forEachIndexed { i, pair ->
                            val frac = (pair.second.toFloat() / maxV).coerceIn(0f, 1f)
                            val h = (size.height * frac).coerceAtLeast(if (pair.second > 0) 3f else 0f)
                            val x = i * (barW + gap)
                            val isToday = i == n - 1
                            drawRoundRect(
                                brush = Brush.verticalGradient(
                                    listOf(if (isToday) accent else accentSoft, if (isToday) accent.copy(alpha = 0.55f) else accentSoft.copy(alpha = 0.45f)),
                                ),
                                topLeft = Offset(x, size.height - h),
                                size = Size(barW, h),
                                cornerRadius = CornerRadius(barW / 2f, barW / 2f),
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth()) {
                        days.forEachIndexed { i, pair ->
                            val label = when (i) {
                                days.size - 1 -> "今天"
                                0 -> "14天前"
                                else -> pair.first.substringAfter('-').substringAfter('-').toInt().toString()
                            }
                            BasicText(
                                label,
                                modifier = Modifier.weight(1f),
                                style = AppText.normal(9.5f).copy(
                                    color = if (i == days.size - 1) AppColors.accent else AppColors.secondary,
                                ),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            // 时段分布
            item {
                StatCard {
                    val peakHour = hours.indices.maxByOrNull { hours[it] } ?: 0
                    SectionTitle("常看的时段", "集中在 ${peakHour.toString().padStart(2, '0')}:00 前后")
                    Spacer(Modifier.height(14.dp))
                    val accent = AppColors.accent
                    val idle = AppColors.secondary.copy(alpha = 0.22f)
                    val maxH = (hours.maxOrNull() ?: 0L).coerceAtLeast(1L)
                    Canvas(Modifier.fillMaxWidth().height(84.dp)) {
                        val n = 24
                        val gap = size.width * 0.006f
                        val barW = (size.width - gap * (n - 1)) / n
                        hours.forEachIndexed { i, v ->
                            val frac = (v.toFloat() / maxH).coerceIn(0f, 1f)
                            val h = (size.height * frac).coerceAtLeast(if (v > 0) 2f else 1.5f)
                            val x = i * (barW + gap)
                            drawRoundRect(
                                color = if (i == peakHour) accent else idle,
                                topLeft = Offset(x, size.height - h),
                                size = Size(barW, h),
                                cornerRadius = CornerRadius(barW / 2f, barW / 2f),
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        listOf("0", "6", "12", "18", "23").forEach {
                            BasicText("${it}时", style = AppText.normal(9.5f).copy(color = AppColors.secondary))
                        }
                    }
                }
            }

            // 一周 × 24 小时热力图
            item {
                StatCard {
                    SectionTitle("一周节奏", "深色 = 看得更多")
                    Spacer(Modifier.height(12.dp))
                    val accent = AppColors.accent
                    val maxCell = (heat.maxOrNull() ?: 0L).coerceAtLeast(1L)
                    Row(Modifier.fillMaxWidth()) {
                        Column(Modifier.width(22.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            listOf("一", "二", "三", "四", "五", "六", "日").forEach {
                                Box(Modifier.height(14.dp), contentAlignment = Alignment.Center) {
                                    BasicText(it, style = AppText.normal(9f).copy(color = AppColors.secondary))
                                }
                            }
                        }
                        Canvas(Modifier.weight(1f).height((7 * 14 + 6 * 3).dp)) {
                            val cellH = 14.dp.toPx()
                            val gapY = 3.dp.toPx()
                            val gapX = 2.dp.toPx()
                            val cellW = (size.width - gapX * 23) / 24
                            for (row in 0 until 7) {
                                for (col in 0 until 24) {
                                    val v = heat[row * 24 + col]
                                    val a = if (v <= 0L) 0.06f else (0.18f + 0.82f * (v.toFloat() / maxCell))
                                    drawRoundRect(
                                        color = accent.copy(alpha = a),
                                        topLeft = Offset(col * (cellW + gapX), row * (cellH + gapY)),
                                        size = Size(cellW, cellH),
                                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        listOf("0", "6", "12", "18", "23").forEach {
                            BasicText("${it}时", style = AppText.normal(9f).copy(color = AppColors.secondary))
                        }
                    }
                }
            }

            // UP 榜
            item {
                StatCard {
                    SectionTitle("看得最多的 UP", if (ups.isEmpty()) "还没有数据" else "Top ${ups.size}")
                    Spacer(Modifier.height(10.dp))
                    if (ups.isEmpty()) {
                        BasicText(
                            "多看几条视频，这里就会长出你自己的榜单",
                            style = AppText.normal(12f).copy(color = AppColors.secondary),
                        )
                    } else {
                        val maxUp = ups.first().second.coerceAtLeast(1L)
                        ups.forEachIndexed { index, pair ->
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    Modifier.size(22.dp).clip(CircleShape)
                                        .background(AppColors.accent.copy(alpha = if (index == 0) 0.9f else 0.5f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    BasicText(
                                        "${index + 1}",
                                        style = AppText.normal(11f).copy(color = Color.White),
                                    )
                                }
                                Spacer(Modifier.width(9.dp))
                                Column(Modifier.weight(1f)) {
                                    BasicText(
                                        pair.first,
                                        style = AppText.normal(13f).copy(color = AppColors.primary),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.height(5.dp))
                                    Box(
                                        Modifier.fillMaxWidth().height(4.dp)
                                            .clip(RoundedCornerShape(50))
                                            .background(AppColors.secondary.copy(alpha = 0.15f)),
                                    ) {
                                        Box(
                                            Modifier
                                                .fillMaxWidth((pair.second.toFloat() / maxUp).coerceIn(0.06f, 1f))
                                                .height(4.dp)
                                                .clip(RoundedCornerShape(50))
                                                .background(AppColors.accent.copy(alpha = 0.85f)),
                                        )
                                    }
                                }
                                Spacer(Modifier.width(10.dp))
                                BasicText(
                                    shortHm(pair.second),
                                    style = AppText.normal(11.5f).copy(color = AppColors.secondary),
                                )
                            }
                        }
                    }
                }
            }

            // 观看方式 / 网络
            item {
                StatCard {
                    SectionTitle("在哪看、用什么网", "")
                    Spacer(Modifier.height(12.dp))
                    val land = modes["landscape"] ?: 0L
                    val port = modes["portrait"] ?: 0L
                    val wifi = nets["wifi"] ?: 0L
                    val cell = nets["cell"] ?: 0L
                    val modeMax = maxOf(land, port, 1L)
                    BarRow("横屏详情页", shortHm(land), (land.toFloat() / modeMax).coerceIn(0f, 1f))
                    BarRow("竖屏刷视频", shortHm(port), (port.toFloat() / modeMax).coerceIn(0f, 1f))
                    Spacer(Modifier.height(10.dp))
                    val netMax = maxOf(wifi, cell, 1L)
                    BarRow("Wi‑Fi", shortHm(wifi), (wifi.toFloat() / netMax).coerceIn(0f, 1f))
                    BarRow("移动网络", shortHm(cell), (cell.toFloat() / netMax).coerceIn(0f, 1f))
                    Spacer(Modifier.height(10.dp))
                    BasicText(
                        "按清晰度估算流量：约 ${bytesText(traffic)}" +
                            (if (cell > 0L) "，其中移动网络 ${shortHm(cell)}" else ""),
                        style = AppText.normal(11f).copy(color = AppColors.secondary),
                    )
                }
            }

            // 清晰度
            if (qnList.isNotEmpty()) {
                item {
                    StatCard {
                        SectionTitle("清晰度偏好", "按观看时长")
                        Spacer(Modifier.height(10.dp))
                        val top = qnList.first().second.coerceAtLeast(1L)
                        qnList.take(5).forEach { pair ->
                            BarRow(
                                qnName(pair.first),
                                shortHm(pair.second),
                                (pair.second.toFloat() / top).coerceIn(0.02f, 1f),
                            )
                        }
                    }
                }
            }

            // 完播率
            item {
                StatCard {
                    SectionTitle("看完多少", "")
                    Spacer(Modifier.height(12.dp))
                    val rate = if (startsN <= 0) 0 else (completesN * 100 / startsN)
                    Row(Modifier.fillMaxWidth()) {
                        MiniStat("起播", "${startsN} 条", Modifier.weight(1f))
                        MiniStat("看完", "${completesN} 条", Modifier.weight(1f))
                        MiniStat("完播率", if (startsN > 0) "$rate%" else "—", Modifier.weight(1f))
                        MiniStat(
                            "平均每条",
                            if (startsN > 0) shortHm(total / startsN) else "—",
                            Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Box(
                        Modifier.fillMaxWidth().height(6.dp)
                            .clip(RoundedCornerShape(50))
                            .background(AppColors.secondary.copy(alpha = 0.15f)),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth((rate / 100f).coerceIn(0f, 1f).takeIf { it > 0f } ?: 0.001f)
                                .height(6.dp)
                                .clip(RoundedCornerShape(50))
                                .background(AppColors.accent),
                        )
                    }
                }
            }

            // 最投入的视频
            if (topVideos.isNotEmpty()) {
                item {
                    StatCard {
                        SectionTitle("花时间最多的视频", "Top ${topVideos.size}")
                        Spacer(Modifier.height(6.dp))
                        val topSec = topVideos.first().third.coerceAtLeast(1L)
                        topVideos.forEachIndexed { index, v ->
                            Column(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    BasicText(
                                        "${index + 1}",
                                        modifier = Modifier.width(18.dp),
                                        style = AppText.normal(11f).copy(color = AppColors.secondary),
                                    )
                                    BasicText(
                                        v.second,
                                        modifier = Modifier.weight(1f),
                                        style = AppText.normal(12.5f).copy(color = AppColors.primary),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    BasicText(
                                        shortHm(v.third),
                                        style = AppText.normal(11f).copy(color = AppColors.secondary),
                                    )
                                }
                                Spacer(Modifier.height(5.dp))
                                Box(
                                    Modifier.fillMaxWidth().height(3.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(AppColors.secondary.copy(alpha = 0.12f)),
                                ) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth((v.third.toFloat() / topSec).coerceIn(0.05f, 1f))
                                            .height(3.dp)
                                            .clip(RoundedCornerShape(50))
                                            .background(AppColors.accent.copy(alpha = 0.8f)),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 累计
            item {
                StatCard {
                    SectionTitle("累计", "")
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth()) {
                        MiniStat("总观看", shortHm(total), Modifier.weight(1f))
                        MiniStat("有效天数", "${activeDays} 天", Modifier.weight(1f))
                        MiniStat(
                            "单日最高",
                            shortHm(days.maxOfOrNull { it.second } ?: 0L),
                            Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    BasicText(
                        "只统计这台手机上真的在播的时间：暂停、退到后台、切走都不计；" +
                            "第一次打开会用云端观看历史补一段以前的数据。",
                        style = AppText.normal(10.5f).copy(color = AppColors.secondary),
                    )
                }
            }
        }
    }
}

@Composable
private fun StatCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(AppColors.card)
            .padding(16.dp),
    ) {
        content()
    }
}


/** 6.4 GB / 860 MB */
private fun bytesText(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val gb = bytes / 1024.0 / 1024.0 / 1024.0
    return if (gb >= 1.0) String.format("%.1f GB", gb) else "${(bytes / 1024.0 / 1024.0).toInt()} MB"
}

private fun qnName(qn: Int): String = when {
    qn >= 120 -> "8K"
    qn >= 116 -> "4K"
    qn >= 112 -> "1080P 高码率"
    qn >= 80 -> "1080P"
    qn >= 74 -> "720P 60帧"
    qn >= 64 -> "720P"
    qn >= 32 -> "480P"
    else -> "360P"
}

@Composable
private fun BarRow(label: String, value: String, fraction: Float) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            label,
            modifier = Modifier.width(92.dp),
            style = AppText.normal(11.5f).copy(color = AppColors.secondary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Box(
            Modifier.weight(1f).height(6.dp)
                .clip(RoundedCornerShape(50))
                .background(AppColors.secondary.copy(alpha = 0.12f)),
        ) {
            Box(
                Modifier.fillMaxWidth(fraction.coerceIn(0.02f, 1f)).height(6.dp)
                    .clip(RoundedCornerShape(50))
                    .background(AppColors.accent.copy(alpha = 0.85f)),
            )
        }
        Spacer(Modifier.width(8.dp))
        BasicText(value, style = AppText.normal(11f).copy(color = AppColors.secondary))
    }
}

@Composable
private fun SectionTitle(title: String, trailing: String) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        BasicText(title, style = AppText.normal(15f).copy(color = AppColors.primary))
        if (trailing.isNotBlank()) {
            BasicText(trailing, style = AppText.normal(10.5f).copy(color = AppColors.secondary))
        }
    }
}

@Composable
private fun MiniStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        BasicText(value, style = AppText.normal(16f).copy(color = AppColors.primary))
        Spacer(Modifier.height(3.dp))
        BasicText(label, style = AppText.normal(10f).copy(color = AppColors.secondary))
    }
}
