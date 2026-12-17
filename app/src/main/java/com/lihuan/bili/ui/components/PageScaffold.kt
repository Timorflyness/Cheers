package com.lihuan.bili.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import com.itos.coui.layout.Scaffold
import com.itos.coui.topappbar.TopAppBar

/** 二级页统一骨架：COUI Scaffold + 液态玻璃顶栏。 */
@Composable
fun PageScaffold(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
    containerColor: androidx.compose.ui.graphics.Color = AppColors.page,
    titleContent: (@Composable () -> Unit)? = null,
    // 整屏浮层（外层已经消费掉 insets）里用：把状态栏高度补在顶栏上，别压着时钟
    topInset: androidx.compose.ui.unit.Dp = 0.dp,
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = containerColor,
        topBar = {
            androidx.compose.foundation.layout.Column(
                Modifier.padding(top = topInset),
            ) {
                TopAppBar(
                    title = {
                        if (titleContent != null) {
                            titleContent()
                        } else {
                            BasicText(
                                title,
                                style = AppText.title(17f).copy(color = AppColors.primary, fontWeight = AppText.weight(FontWeight.Medium)),
                            )
                        }
                    },
                    navigationIcon = {
                        Box(
                            Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onBack),
                            contentAlignment = Alignment.Center,
                        ) {
                            AppIcon(Icons.Rounded.ArrowBack, AppColors.primary, 20.dp)
                        }
                    },
                    actions = actions,
                )
            }
        },
    ) { padding ->
        content(padding)
    }
}
