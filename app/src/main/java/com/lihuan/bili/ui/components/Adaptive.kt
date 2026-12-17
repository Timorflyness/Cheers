package com.lihuan.bili.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp

/**
 * 平板/折叠屏适配的唯一判定入口：全部按「当前窗口宽度」算，
 * 不认机型、不认 sw600dp 资源，所以分屏、自由窗口、折叠屏展开都能跟着变。
 */
object Adaptive {
    /** 窗口宽度达到这个值就换成侧边导航栏 */
    const val SideNavBreakpointDp = 600f
    val SideNavWidth = 76.dp

    @Composable
    fun windowWidthDp(): Float {
        val widthPx = LocalWindowInfo.current.containerSize.width
        return with(LocalDensity.current) { widthPx.toDp().value }
    }

    /** 内容区宽度：用了侧栏就把侧栏那一条扣掉 */
    @Composable
    fun contentWidthDp(): Float {
        val w = windowWidthDp()
        return if (w >= SideNavBreakpointDp) w - SideNavWidth.value else w
    }

    /**
     * 全站列表页（首页、热门、搜索、历史、收藏、稍后再看、合集、UP 空间）统一的列数。
     * 设置里直接选单列 / 双列 / 三列，全站跟着变；不再按屏宽自动跳档，
     * 否则平板上一选双列就被自动改成三列，用户选的东西没生效。
     */
    @Composable
    fun listColumns(): Int = com.lihuan.bili.data.Settings.feedColumns.coerceIn(1, 3)

    /** 直播卡片跟列表同一个列数（最多三列，再宽就太碎） */
    @Composable
    fun liveColumns(): Int = com.lihuan.bili.data.Settings.feedColumns.coerceIn(1, 3)
}
