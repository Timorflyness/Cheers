package com.lihuan.bili.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import com.lihuan.bili.data.Settings

/**
 * 播放页专用字号：全局字号 × 播放页字号。
 *
 * 用 Settings 里的绝对倍率重算，而不是在当前密度上再乘一次 —— 评论区「共 N 条回复」
 * 的楼中楼是 Dialog 独立窗口，CompositionLocal 能不能继承到外层值取决于窗口实现，
 * 用绝对值算，两种情况下结果一致，不会出现「详情页字号变了、楼中楼没变」或重复放大。
 */
@Composable
fun DetailFontScale(content: @Composable () -> Unit) {
    val base = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(
            base.density,
            Settings.fontScale * Settings.detailFontScale,
        ),
        content = content,
    )
}
