package com.lihuan.bili.ui.video

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.lihuan.bili.data.SheetAnchor
import com.lihuan.bili.data.WatchStats
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import java.util.Locale

/**
 * 数据管家（22.78）：
 * 进度条上那只陪看形象，单击吐一句「今天真播了多久」，长按弹出完整数据面板。
 * 只认 WatchStats 里「真的在播」的秒数——暂停、拖动、缓冲都不算；不收缓存占用（那个没意义）。
 */

/** 秒 ->「1 小时 12 分」/「48 分钟」/「不足 1 分钟」 */
internal fun petHm(sec: Long): String {
    if (sec <= 0L) return "0 分钟"
    if (sec < 60L) return "不足 1 分钟"
    val h = sec / 3600
    val m = (sec % 3600) / 60
    return when {
        h <= 0L -> "$m 分钟"
        m <= 0L -> "$h 小时"
        else -> "$h 小时 $m 分"
    }
}

private fun petBytes(bytes: Long): String {
    if (bytes <= 0L) return "—"
    val gb = bytes / 1_073_741_824.0
    val mb = bytes / 1_048_576.0
    return if (gb >= 1.0) String.format(Locale.CHINA, "%.1f GB", gb) else "${mb.toInt()} MB"
}

private fun petQn(qn: Int): String = when {
    qn >= 120 -> "4K"
    qn >= 116 -> "1080P60"
    qn >= 112 -> "1080P+"
    qn >= 80 -> "1080P"
    qn >= 74 -> "720P60"
    qn >= 64 -> "720P"
    qn >= 32 -> "480P"
    else -> "360P"
}

private fun petPct(part: Long, total: Long): Int {
    if (total <= 0L) return 0
    return ((part * 100.0) / total).toInt()
}

internal class DuckData(
    val today: Long,
    val week: Long,
    val prevWeek: Long,
    val total: Long,
    val activeDays: Int,
    val streak: Int,
    val avg: Long,
    val days14: List<Pair<String, Long>>,
    val hours: LongArray,
    val ups: List<Pair<String, Long>>,
    val modes: Map<String, Long>,
    val nets: Map<String, Long>,
    val qns: List<Pair<Int, Long>>,
    val starts: Int,
    val completes: Int,
    val traffic: Long,
)

/** 一次性把面板要用的数全取出来；WatchStats 内部是内存缓存，读一遍很便宜。 */
internal fun readDuckData(): DuckData = DuckData(
    today = WatchStats.today(),
    week = WatchStats.week(),
    prevWeek = WatchStats.prevWeek(),
    total = WatchStats.total(),
    activeDays = WatchStats.activeDays(),
    streak = WatchStats.streak(),
    avg = WatchStats.dayAverage(14),
    days14 = WatchStats.recentDays(14),
    hours = WatchStats.hourHistogram(),
    ups = WatchStats.topUps(6),
    modes = WatchStats.modeSeconds(),
    nets = WatchStats.netSeconds(),
    qns = WatchStats.qnSeconds(),
    starts = WatchStats.startCount(),
    completes = WatchStats.completeCount(),
    traffic = WatchStats.estimatedBytes(),
)

/** 面板顶上那句「专家评语」：只在有数据时下结论，不硬夸。 */
internal fun duckVerdict(d: DuckData): String {
    if (d.today <= 0L) return "今天还没开始看，我先在进度条上待着"
    val base = if (d.avg > 0L) d.avg else (d.week / 7).coerceAtLeast(1L)
    val pct = ((d.today - base) * 100 / base).toInt()
    val trend = when {
        pct >= 25 -> "比平时多 $pct%"
        pct <= -25 -> "比平时少 ${-pct}%"
        else -> "差不多是平时的量"
    }
    return "今天观看了 ${petHm(d.today)}，$trend"
}

/** 鸭子头顶那句气泡；只放一行，别写成小作文。 */
internal fun duckTipText(d: DuckData): String =
    if (d.today <= 0L) "今天还没开始看" else "今天观看了 ${petHm(d.today)}"

/**
 * 聊天气泡（22.79）：白底、圆角、底下一个指回鸭子的小尾巴。
 * tailCenterPx 是尾巴在气泡内的横向位置（px，相对左边缘）——鸭子贴边时气泡会往里让，
 * 尾巴得跟着挪，不然会指到空气里。
 */
@Composable
internal fun DuckTipBubble(
    text: String,
    modifier: Modifier = Modifier,
    tailCenterPx: Float? = null,
) {
    // 气泡淡出那一下 text 已经是 null -> 空串，宽度只剩内边距，画尾巴会算出空区间直接崩
    if (text.isBlank()) return
    val ink = Color(0xFF17191E)
    val paper = Color(0xF7FAFAFC)
    Box(
        modifier
            .drawBehind {
                val tailH = 6.dp.toPx()
                val radius = 13.dp.toPx()
                val bodyH = size.height - tailH
                if (bodyH <= 0f || size.width <= 0f) return@drawBehind
                val corner = androidx.compose.ui.geometry.CornerRadius(radius, radius)
                // 底下压一层很淡的影子，白气泡压在视频上才有立体感
                drawRoundRect(
                    color = Color(0x33000000),
                    topLeft = androidx.compose.ui.geometry.Offset(0f, 2.dp.toPx()),
                    size = androidx.compose.ui.geometry.Size(size.width, bodyH),
                    cornerRadius = corner,
                )
                drawRoundRect(
                    color = paper,
                    size = androidx.compose.ui.geometry.Size(size.width, bodyH),
                    cornerRadius = corner,
                )
                val minCx = radius + 2.dp.toPx()
                val maxCx = (size.width - radius - 2.dp.toPx()).coerceAtLeast(minCx)
                val cx = (tailCenterPx ?: (size.width / 2f)).coerceIn(minCx, maxCx)
                val tail = androidx.compose.ui.graphics.Path().apply {
                    moveTo(cx - 5.dp.toPx(), bodyH - 1f)
                    lineTo(cx, size.height)
                    lineTo(cx + 5.dp.toPx(), bodyH - 1f)
                    close()
                }
                drawPath(tail, paper)
            }
            .padding(start = 11.dp, end = 11.dp, top = 8.dp, bottom = 12.dp),
    ) {
        BasicText(
            text,
            style = AppText.normal(11.5f).copy(color = ink),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 数据卡片（22.79）：顶边钉在视频画面下沿（SheetAnchor），上面视频照常亮着看。
 * 弹窗必须整屏 + 忽略系统栏：不然各家机型按安全区一算，卡片就比视频低一截、看着没对齐。
 */
@Composable
internal fun DuckReportDialog(
    skin: String,
    data: DuckData,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            window?.setDimAmount(0f)
            window?.setBackgroundDrawable(
                android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)
            )
            window?.let { w ->
                w.setDecorFitsSystemWindows(false)
                val lp = w.attributes
                lp.width = android.view.WindowManager.LayoutParams.MATCH_PARENT
                lp.height = android.view.WindowManager.LayoutParams.MATCH_PARENT
                if (android.os.Build.VERSION.SDK_INT >= 28) {
                    lp.layoutInDisplayCutoutMode =
                        android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
                w.attributes = lp
                w.setLayout(
                    android.view.WindowManager.LayoutParams.MATCH_PARENT,
                    android.view.WindowManager.LayoutParams.MATCH_PARENT,
                )
            }
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val screenHpx = LocalContext.current.resources.displayMetrics.heightPixels.toFloat()
            val densityNow = LocalDensity.current
            val anchorPx = SheetAnchor.videoBottom
            val landscape = LocalContext.current.resources.displayMetrics
                .let { it.widthPixels > it.heightPixels }
            // 竖屏贴着视频下沿；横屏/全屏整屏都是画面，没有下沿可贴，退回 68% 屏高
            val rawTopPx = if (!landscape && anchorPx > 0f && anchorPx < screenHpx * 0.78f) {
                anchorPx
            } else {
                screenHpx * 0.32f
            }
            val cardH = with(densityNow) { (screenHpx - rawTopPx).toDp() }
            Box(Modifier.fillMaxSize()) {
                // 点上面那截视频区就关掉；不放暗色遮罩，视频照常亮着
                Box(
                    Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onDismiss() },
                )
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(cardH)
                        .shadow(18.dp, RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                        .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                        .background(AppColors.card)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {},
                ) {
                Box(
                    Modifier
                        .padding(top = 8.dp)
                        .align(Alignment.CenterHorizontally)
                        .width(36.dp)
                        .height(3.5.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(AppColors.secondary.copy(alpha = 0.35f)),
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 10.dp, top = 12.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(AppColors.accent.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        PetPreview(skin, 30.dp)
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        BasicText(
                            "数据管家",
                            style = AppText.title(16.5f).copy(color = AppColors.primary),
                        )
                        BasicText(
                            "只算真的在播的时间，只记在这台手机上",
                            style = AppText.normal(10.5f).copy(color = AppColors.secondary),
                        )
                    }
                    Box(
                        Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { onDismiss() },
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            "✕",
                            style = AppText.normal(13f).copy(color = AppColors.secondary),
                        )
                    }
                }

                Column(
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(start = 14.dp, end = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    PanelCard {
                        BasicText(
                            "今天有效观看",
                            style = AppText.normal(11.5f).copy(color = AppColors.secondary),
                        )
                        Spacer(Modifier.height(5.dp))
                        BasicText(
                            petHm(data.today),
                            style = AppText.numbers(30f).copy(color = AppColors.primary),
                        )
                        Spacer(Modifier.height(6.dp))
                        BasicText(
                            duckVerdict(data),
                            style = AppText.normal(11f).copy(color = AppColors.secondary),
                        )
                        Spacer(Modifier.height(14.dp))
                        Row(Modifier.fillMaxWidth()) {
                            MiniCell("本周", petHm(data.week), Modifier.weight(1f))
                            MiniCell("近 14 天日均", petHm(data.avg), Modifier.weight(1f))
                            MiniCell("连看", if (data.streak > 0) "${data.streak} 天" else "0 天", Modifier.weight(1f))
                        }
                    }

                    PanelCard {
                        PanelTitle("最近 14 天", petHm(data.days14.sumOf { it.second }) + " 合计")
                        Spacer(Modifier.height(10.dp))
                        val bars = data.days14.map { it.second }
                        BarChart(bars, Modifier.fillMaxWidth().height(56.dp))
                        Spacer(Modifier.height(5.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            BasicText("14 天前", style = AppText.numbers(9.5f).copy(color = AppColors.secondary.copy(alpha = 0.7f)))
                            BasicText("今天", style = AppText.numbers(9.5f).copy(color = AppColors.secondary.copy(alpha = 0.7f)))
                        }
                    }

                    PanelCard {
                        val peak = data.hours.indices.maxByOrNull { data.hours[it] } ?: 0
                        val peakSec = data.hours.getOrElse(peak) { 0L }
                        PanelTitle("什么时候在看", if (peakSec > 0L) "峰值 $peak 点" else "还没有记录")
                        Spacer(Modifier.height(10.dp))
                        BarChart(data.hours.toList(), Modifier.fillMaxWidth().height(44.dp), thin = true)
                        Spacer(Modifier.height(5.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            BasicText("0 点", style = AppText.numbers(9.5f).copy(color = AppColors.secondary.copy(alpha = 0.7f)))
                            BasicText("6 点", style = AppText.numbers(9.5f).copy(color = AppColors.secondary.copy(alpha = 0.7f)))
                            BasicText("12 点", style = AppText.numbers(9.5f).copy(color = AppColors.secondary.copy(alpha = 0.7f)))
                            BasicText("18 点", style = AppText.numbers(9.5f).copy(color = AppColors.secondary.copy(alpha = 0.7f)))
                            BasicText("23 点", style = AppText.numbers(9.5f).copy(color = AppColors.secondary.copy(alpha = 0.7f)))
                        }
                    }

                    PanelCard {
                        PanelTitle("常看 UP", "前 ${data.ups.size} 位")
                        Spacer(Modifier.height(6.dp))
                        if (data.ups.isEmpty()) {
                            BasicText("还没攒下记录", style = AppText.normal(11f).copy(color = AppColors.secondary))
                        } else {
                            val maxSec = data.ups.first().second.coerceAtLeast(1L)
                            data.ups.forEach { (name, sec) ->
                                RankBar(name, sec, maxSec)
                            }
                        }
                    }

                    PanelCard {
                        PanelTitle("观看习惯", "累计 ${petHm(data.total)}")
                        Spacer(Modifier.height(8.dp))
                        val totalMode = data.modes.values.sum()
                        val totalNet = data.nets.values.sum()
                        HabitRow(
                            "横屏 / 竖屏",
                            "${petPct(data.modes["landscape"] ?: 0L, totalMode)}% / ${petPct(data.modes["portrait"] ?: 0L, totalMode)}%",
                        )
                        HabitRow(
                            "网络",
                            "Wi-Fi ${petPct(data.nets["wifi"] ?: 0L, totalNet)}% · 流量 ${petPct(data.nets["cell"] ?: 0L, totalNet)}%",
                        )
                        HabitRow(
                            "常用清晰度",
                            data.qns.take(2).joinToString(" · ") { petQn(it.first) }.ifBlank { "—" },
                        )
                        HabitRow(
                            "完播率",
                            if (data.starts > 0) "${data.starts} 条开播 / ${data.completes} 条看完 · ${petPct(data.completes.toLong(), data.starts.toLong())}%" else "—",
                        )
                        HabitRow(
                            "累计流量",
                            "约 ${petBytes(data.traffic)}（按清晰度估算）",
                        )
                        HabitRow(
                            "活跃",
                            "${data.activeDays} 天有记录 · 连续 ${data.streak} 天",
                        )
                    }

                    Spacer(Modifier.height(2.dp))
                    BasicText(
                        "全部数据只存在本机，不上传；拖动进度条、暂停、缓冲都不计入。",
                        style = AppText.normal(10f).copy(color = AppColors.secondary.copy(alpha = 0.6f)),
                    )
                    Spacer(Modifier.height(22.dp))
                }
            }
        }
    }
}
}

@Composable
private fun PanelCard(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(AppColors.page.copy(alpha = if (AppColors.isDark) 0.55f else 0.5f))
            .padding(horizontal = 14.dp, vertical = 13.dp),
        content = content,
    )
}

@Composable
private fun PanelTitle(title: String, hint: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        BasicText(title, style = AppText.title(13f).copy(color = AppColors.primary))
        Spacer(Modifier.width(8.dp))
        BasicText(
            hint,
            style = AppText.numbers(10f).copy(color = AppColors.secondary.copy(alpha = 0.75f)),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun MiniCell(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        BasicText(label, style = AppText.normal(10f).copy(color = AppColors.secondary))
        Spacer(Modifier.height(3.dp))
        BasicText(value, style = AppText.numbers(12.5f).copy(color = AppColors.primary))
    }
}

@Composable
private fun HabitRow(label: String, value: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            label,
            modifier = Modifier.widthIn(min = 76.dp),
            style = AppText.normal(11f).copy(color = AppColors.secondary),
            maxLines = 1,
        )
        Spacer(Modifier.width(8.dp))
        BasicText(
            value,
            modifier = Modifier.weight(1f),
            style = AppText.numbers(11f).copy(color = AppColors.primary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun RankBar(name: String, sec: Long, maxSec: Long) {
    Column(Modifier.padding(vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BasicText(
                name.ifBlank { "未知 UP" },
                modifier = Modifier.weight(1f),
                style = AppText.normal(11.5f).copy(color = AppColors.primary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(8.dp))
            BasicText(petHm(sec), style = AppText.numbers(10.5f).copy(color = AppColors.secondary))
        }
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(AppColors.divider.copy(alpha = 0.3f)),
        ) {
            Box(
                Modifier
                    .fillMaxWidth((sec.toFloat() / maxSec).coerceIn(0.03f, 1f))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(2.dp))
                    .background(AppColors.accent.copy(alpha = 0.8f)),
            )
        }
    }
}

/** 一组小柱子：14 天 / 24 小时都用它，空值画一条淡底的贴地柱。 */
@Composable
private fun BarChart(values: List<Long>, modifier: Modifier = Modifier, thin: Boolean = false) {
    val accent = AppColors.accent
    val dim = AppColors.secondary
    val max = values.maxOrNull()?.coerceAtLeast(1L) ?: 1L
    Row(
        modifier,
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(if (thin) 2.dp else 3.dp),
    ) {
        values.forEach { v ->
            val frac = (v.toFloat() / max).coerceIn(0f, 1f)
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(if (v <= 0L) 0.02f else frac.coerceAtLeast(0.07f))
                        .clip(RoundedCornerShape(if (thin) 1.5.dp else 3.dp))
                        .background(if (v > 0L) accent.copy(alpha = 0.85f) else dim.copy(alpha = 0.16f)),
                )
            }
        }
    }
}
