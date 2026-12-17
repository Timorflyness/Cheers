package com.lihuan.bili.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText

/** 弹窗/分区里的小标签：跟首页分区栏同一个样子——灰底实心胶囊，选中是强调色实底白字 */
@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    val accent = AppColors.accent
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(
                if (selected) accent else AppColors.primary.copy(alpha = 0.06f),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            text,
            style = AppText.normal(12.5f).copy(
                color = if (selected) androidx.compose.ui.graphics.Color.White else AppColors.primary,
                fontWeight = AppText.weight(if (selected) FontWeight.Medium else FontWeight.Normal),
            ),
        )
    }
}
