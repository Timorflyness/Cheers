package com.lihuan.bili.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Info
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lihuan.bili.ui.components.AppIcon
import com.lihuan.bili.ui.theme.AppText

/** 提示的三种情绪：成了 / 没成 / 只是说一声 */
internal enum class Dy2TipKind { GOOD, WARN, INFO }

/** 只看文案就能分出情绪：「已点赞」「已关注 xx」是成了；带「没 / 失败 / 要登录」的是没成 */
internal fun dy2TipKind(text: String): Dy2TipKind {
    val bad = text.contains("没") || text.contains("失败") || text.contains("出错") ||
        text.contains("要登录") || text.contains("未登录") || text.contains("不合法")
    return when {
        bad -> Dy2TipKind.WARN
        // 「已…」开头基本就是操作成功的回执：已点赞 / 已收藏 / 已关注 xx / 已发布
        text.startsWith("已") -> Dy2TipKind.GOOD
        else -> Dy2TipKind.INFO
    }
}

/**
 * 抖新分区统一的彩色提示条（点赞 / 收藏 / 关注 / 发评论的回执都走它）。
 * - 成了：抖音红 → 橙粉渐变 + 对勾
 * - 没成：琥珀 → 正红渐变 + 感叹号，一眼看出要重试
 * - 普通通知：深墨色 + i
 */
@Composable
internal fun Dy2TipPill(
    text: String,
    modifier: Modifier = Modifier,
) {
    val kind = dy2TipKind(text)
    val brush = when (kind) {
        Dy2TipKind.GOOD -> Brush.linearGradient(listOf(Color(0xFFFE2C55), Color(0xFFFF7A45)))
        Dy2TipKind.WARN -> Brush.linearGradient(listOf(Color(0xFFFF9500), Color(0xFFFF3B30)))
        Dy2TipKind.INFO -> Brush.linearGradient(listOf(Color(0xF22B2B33), Color(0xF21C1C22)))
    }
    val icon: ImageVector = when (kind) {
        Dy2TipKind.GOOD -> Icons.Rounded.CheckCircle
        Dy2TipKind.WARN -> Icons.Rounded.Error
        Dy2TipKind.INFO -> Icons.Rounded.Info
    }
    Row(
        modifier
            .shadow(10.dp, RoundedCornerShape(50), clip = false)
            .clip(RoundedCornerShape(50))
            .background(brush)
            .padding(horizontal = 15.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        AppIcon(icon, Color.White, 15.dp)
        BasicText(
            text,
            style = AppText.normal(12.5f, FontWeight.SemiBold).copy(color = Color.White),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
