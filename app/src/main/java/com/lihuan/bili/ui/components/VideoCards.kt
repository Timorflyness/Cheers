package com.lihuan.bili.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lihuan.bili.data.FollowStore
import com.lihuan.bili.data.VideoItem
import com.lihuan.bili.ui.NavGeo
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.text.CouiTextKind
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Visibility

/**
 * COUI 信息流卡片：用 COUI 的连续圆角和卡片底色包住整条内容。
 * 推荐 / 热门是网格，不能直接用带 16dp 外边距的 Group，否则双列中间会空出一条大缝，
 * 所以这里只取 COUI 的形状与配色 token，由网格自己控制间距。
 */
@Composable
fun CouiFeedCard(
    modifier: Modifier = Modifier,
    contentPadding: Dp = 8.dp,
    /** 要不要白卡底色。信息流保留卡片感，但内边距与圆角收小 */
    surface: Boolean = true,
    /** 卡片圆角；0 表示用 COUI 默认连续圆角 */
    radius: Dp = 0.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val base = modifier.fillMaxWidth()
    // 设置里关掉「卡片式风格」：白底、圆角、内边距一起拿掉，封面直接贴到格子边
    val useCard = surface && com.lihuan.bili.data.Settings.cardStyle
    Column(
        if (useCard) {
            base
                .clip(if (radius > 0.dp) RoundedCornerShape(radius) else CouiPageDefaults.shape)
                .background(AppColors.card)
                .padding(contentPadding)
        } else {
            base
        },
        content = content,
    )
}

/** 发布日期标签：官方那种 2026.12.5（月日不补零）。0 或异常返回空串。 */
fun pubDateLabel(ts: Long): String {
    if (ts <= 0L) return ""
    val cal = java.util.Calendar.getInstance().apply { timeInMillis = ts * 1000L }
    val y = cal.get(java.util.Calendar.YEAR)
    if (y < 2000 || y > 2100) return ""
    return "$y.${cal.get(java.util.Calendar.MONTH) + 1}.${cal.get(java.util.Calendar.DAY_OF_MONTH)}"
}

/** 单列大图卡片：接近官方首页的横向大卡。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LargeVideoCard(
    item: VideoItem,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)? = null,
    rank: Int = 0,
    /** 卡片底部 UP 名后面那一段（追更页用来写发布时刻） */
    timeText: String = "",
    /** 点右下角 UP 名直接进他的空间；null 就还是只当普通文字 */
    onOpenUser: (() -> Unit)? = null,
    /** 文字区左右内缩：卡片模式下封面顶到卡边，字还要留白 */
    inset: Dp = 0.dp,
    /** 封面上盖的额外内容（首页首条静音自动播放用）：画在封面之上、角标之下 */
    coverOverlay: (@Composable () -> Unit)? = null,
) {
    var bounds by remember { mutableStateOf(Rect.Zero) }
    // 竖屏判定统一交给列表页批量补齐（封面图头 + 详情接口兜底），卡片只读结论：
    // 每张卡自己再去查一次，就是之前每 16 秒几百条 view 请求的来源
    com.lihuan.bili.data.CoverAspect.rev
    val portrait = item.portrait ||
        com.lihuan.bili.data.CoverAspect.knownReal(item.bvid) == true
    // 封面上、下四个角都圆：以前贴卡边时只圆上面两角，下面两角是直角，
    // 和卡片本身的圆角撞在一起看着是「一张图被硬切了一刀」
    val coverShape = RoundedCornerShape(12.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = {
                    NavGeo.remember(bounds, item.cover)
                    onClick()
                },
                onLongClick = { onLongPress?.invoke() },
            )
            .padding(bottom = if (inset > 0.dp) 8.dp else 6.dp),
    ) {
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(coverShape)
                .onGloballyPositioned { bounds = it.boundsInWindow() },
        ) {
            FeedImage(item.cover, Modifier.fillMaxSize(), coverShape)
            coverOverlay?.invoke()
            Box(Modifier.align(Alignment.TopStart)) { RankBadge(rank) }
            // 播放、弹幕、时长三个数排一行两端对齐：宽卡也不会互相顶到
            Row(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CoverStats(item.views, item.danmaku)
                Spacer(Modifier.weight(1f))
                DurationBadge(item.durationSec)
            }
        }
        Spacer(Modifier.height(9.dp))
        BasicText(
            item.title,
            style = AppText.title(15.5f).copy(color = AppColors.primary, fontWeight = AppText.weight(FontWeight.SemiBold)),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = inset),
        )
        Spacer(Modifier.height(7.dp))
        Row(
            Modifier.padding(horizontal = inset),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (portrait) {
                PortraitTag()
                Spacer(Modifier.width(6.dp))
            }
            if (item.badgeText.isNotBlank()) {
                AiTag(item.badgeText)
                Spacer(Modifier.width(6.dp))
            }
            FollowTag(item.upMid, item.followed)
            BasicText(
                item.upName,
                style = AppText.normal(12f).copy(color = AppColors.secondary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                // 有时间就跟在名字后面紧挨着，没时间才铺满剩余宽度
                modifier = (if (timeText.isBlank()) Modifier.weight(1f, fill = false) else Modifier)
                    .then(if (onOpenUser != null) Modifier.clickable { onOpenUser() } else Modifier),
            )
            if (timeText.isNotBlank()) {
                Spacer(Modifier.width(6.dp))
                BasicText(
                    timeText,
                    style = AppText.numbers(11f).copy(color = AppColors.secondary),
                )
            } else {
                // UP 名后面跟发布日期：官方那种 2026.12.5
                val date = pubDateLabel(item.pubDate)
                if (date.isNotBlank()) {
                    Spacer(Modifier.width(6.dp))
                    BasicText(
                        date,
                        style = AppText.numbers(11f).copy(color = AppColors.secondary),
                    )
                }
            }
        }
    }
}

/** 名次角标：热门分区复用推荐卡片，只在封面左上角多贴一个名次，两栏才对得齐 */
@Composable
private fun RankBadge(rank: Int) {
    if (rank <= 0) return
    Box(
        Modifier
            .padding(6.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (rank <= 3) AppColors.accent.copy(alpha = 0.92f) else Color(0x99000000))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        BasicText(
            rank.toString(),
            style = AppText.numbers(11f).copy(color = Color.White, fontWeight = AppText.weight(FontWeight.SemiBold)),
        )
    }
}

/** 竖屏视频的小红标（官方同款） */
@Composable
fun PortraitTag() {
    Box(
        Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color(0x1AFF6699))
            .padding(horizontal = 4.dp, vertical = 1.dp),
    ) {
        BasicText(
            "竖屏",
            style = AppText.normal(10f).copy(color = Color(0xFFFF6699)),
        )
    }
}

/** 双列卡片。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SmallVideoCard(
    item: VideoItem,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)? = null,
    rank: Int = 0,
    /** 观看进度（0..1）：历史 / 稍后再看这类页面把看过多少画在封面底边 */
    progress: Float = 0f,
    /** 多选模式：右上角挂勾选圈 */
    selectable: Boolean = false,
    checked: Boolean = false,
    /** 第二行副标题，留空则显示 UP 名（历史页用来写「看到 12:34」） */
    subtitle: String? = null,
    /** 点 UP 名直接进他的空间；null 就还是只当普通文字 */
    onOpenUser: (() -> Unit)? = null,
    /** 文字区左右内缩：卡片模式下封面顶到卡边，字还要留白 */
    inset: Dp = 0.dp,
    /** 封面上盖的额外内容（首页首条静音自动播放用）：画在封面之上、角标之下 */
    coverOverlay: (@Composable () -> Unit)? = null,
) {
    var bounds by remember { mutableStateOf(Rect.Zero) }
    com.lihuan.bili.data.CoverAspect.rev
    val portrait = item.portrait ||
        com.lihuan.bili.data.CoverAspect.knownReal(item.bvid) == true
    // 同上：无论贴不贴卡边，封面四个角都圆
    val coverShape = RoundedCornerShape(10.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = {
                    NavGeo.remember(bounds, item.cover)
                    onClick()
                },
                onLongClick = { onLongPress?.invoke() },
            )
            .padding(bottom = if (inset > 0.dp) 8.dp else 2.dp),
    ) {
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(coverShape)
                .onGloballyPositioned { bounds = it.boundsInWindow() },
        ) {
            // 双列卡 ~170dp 放得下三个数；三列 / 搜索卡只有 100dp 出头，只留两个数
            val dense = maxWidth < 140.dp
            FeedImage(item.cover, Modifier.fillMaxSize(), coverShape)
            coverOverlay?.invoke()
            Box(Modifier.align(Alignment.TopStart)) { RankBadge(rank) }
            if (dense) {
                // 三列：时长挪到右上角，底部只留播放 / 弹幕两个数，不会再把「3:14」挤成竖排
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = if (selectable) 30.dp else 4.dp, top = 4.dp),
                ) {
                    DurationBadge(item.durationSec, fontSize = 9f)
                }
                Box(Modifier.align(Alignment.BottomStart).padding(start = 5.dp, end = 5.dp, top = 5.dp, bottom = 2.dp)) {
                    CoverStats(item.views, item.danmaku, dense = true)
                }
            } else {
                Row(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CoverStats(item.views, item.danmaku)
                    Spacer(Modifier.weight(1f))
                    DurationBadge(item.durationSec)
                }
            }
            if (progress > 0f) {
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth(progress.coerceIn(0f, 1f))
                        .height(2.5.dp)
                        .background(AppColors.accent),
                )
            }
            if (selectable) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(if (checked) AppColors.accent else Color(0x66000000)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (checked) AppIcon(Icons.Rounded.Check, Color.White, 12.dp)
                }
            }
        }
        Spacer(Modifier.height(7.dp))
        BasicText(
            item.title,
            style = AppText.title(14.5f).copy(color = AppColors.primary, fontWeight = AppText.weight(FontWeight.SemiBold)),
            // 固定占两行：短标题也留出第二行的位置，双列时 UP 名字和卡片底边才能对齐
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = inset),
        )
        Spacer(Modifier.height(5.dp))
        Row(
            Modifier.padding(horizontal = inset),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (portrait) {
                PortraitTag()
                Spacer(Modifier.width(5.dp))
            }
            if (item.badgeText.isNotBlank()) {
                AiTag(item.badgeText)
                Spacer(Modifier.width(5.dp))
            }
            if (subtitle != null) {
                BasicText(
                    subtitle,
                    style = AppText.numbers(11f).copy(color = AppColors.secondary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            } else {
                FollowTag(item.upMid, item.followed)
                BasicText(
                    item.upName,
                    style = AppText.normal(11f).copy(color = AppColors.secondary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .then(if (onOpenUser != null) Modifier.clickable { onOpenUser() } else Modifier),
                )
                // UP 名后面跟发布日期：官方那种 2026.12.5
                val date = pubDateLabel(item.pubDate)
                if (date.isNotBlank()) {
                    Spacer(Modifier.width(5.dp))
                    BasicText(
                        date,
                        style = AppText.numbers(10f).copy(color = AppColors.secondary),
                    )
                }
            }
        }
    }
}

/** AI 生成 / 合成内容的小角标（官方同款，灰蓝底蓝字）。 */
@Composable
fun AiTag(text: String) {
    Box(
        Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color(0x1A00AEEC))
            .padding(horizontal = 4.dp, vertical = 1.dp),
    ) {
        BasicText(
            text,
            style = AppText.normal(10f).copy(color = Color(0xFF00AEEC)),
        )
    }
}

/** 已关注的 UP 主，名字前面挂一个标红的「已关注」，官方是这么标的。 */
@Composable
fun FollowTag(upMid: Long, knownFollowing: Boolean = false) {
    if (upMid <= 0L) return
    LaunchedEffect(upMid, knownFollowing) {
        // 首页推荐接口直接给了 is_followed 的，先把标点亮，再去补精确状态
        if (knownFollowing) FollowStore.applyRemote(upMid, true)
        FollowStore.ensure(listOf(upMid))
    }
    if (!knownFollowing && !FollowStore.isFollowing(upMid)) return
    Row(
        Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(AppColors.accent.copy(alpha = 0.12f))
            .padding(horizontal = 4.dp, vertical = 1.dp),
    ) {
        BasicText(
            "已关注",
            style = AppText.numbers(9.5f).copy(color = AppColors.accent, fontWeight = AppText.weight(FontWeight.Medium)),
        )
    }
    Spacer(Modifier.size(4.dp))
}

@Composable
fun MetaPill(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Row(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0x99000000))
            .padding(horizontal = 5.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        androidx.compose.foundation.Image(
            imageVector = icon,
            contentDescription = null,
            colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color.White),
            modifier = Modifier.size(11.dp),
        )
        BasicText(text, style = AppText.numbers(10.5f).copy(color = Color.White))
    }
}

/**
 * 封面左下角的播放 / 弹幕合体角标。
 * 两个数放进同一个黑胶囊、中间一条细分隔线：比两个胶囊并排更干净，
 * 卡片再窄也不会把数字挤出封面；[dense] 给三列、搜索这种小卡用，整体缩一档。
 */
@Composable
fun CoverStats(views: Long, danmaku: Long, dense: Boolean = false) {
    val fs = if (dense) 9f else 10f
    val icon = if (dense) 9.5.dp else 10.5.dp
    val gap = if (dense) 2.dp else 2.5.dp
    Row(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0x99000000))
            .padding(horizontal = if (dense) 4.dp else 5.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.foundation.Image(
            imageVector = Icons.Rounded.Visibility,
            contentDescription = null,
            colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color.White),
            modifier = Modifier.size(icon),
        )
        Spacer(Modifier.width(gap))
        BasicText(formatCount(views), style = AppText.numbers(fs).copy(color = Color.White))
        if (danmaku > 0L) {
            Spacer(Modifier.width(if (dense) 3.dp else 4.dp))
            // 极细竖线当分隔：比「·」稳，也不会跟数字基线打架
            Box(
                Modifier
                    .width(1.dp)
                    .height(if (dense) 7.dp else 8.dp)
                    .background(Color(0x4DFFFFFF)),
            )
            Spacer(Modifier.width(if (dense) 3.dp else 4.dp))
            androidx.compose.foundation.Image(
                imageVector = Icons.Rounded.ChatBubble,
                contentDescription = null,
                colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color(0xE6FFFFFF)),
                modifier = Modifier.size(icon * 0.92f),
            )
            Spacer(Modifier.width(gap))
            BasicText(formatCount(danmaku), style = AppText.numbers(fs).copy(color = Color.White))
        }
    }
}





