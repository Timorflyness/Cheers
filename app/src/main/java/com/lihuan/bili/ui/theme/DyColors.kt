package com.lihuan.bili.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * ★ 24.71：抖音分区里「面板 / 页面」的配色。
 *
 * 视频本身永远是全屏黑底（这个不能改，抖音也一样），但评论区、我的、搜索、个人主页
 * 这些属于「App 界面」：浅色模式下应当是白底深字，跟 B 站其余分区一致。
 * 以前这些地方的颜色全写死成 0xF21A1A1C / 0xFF0B0B0D 这类深色常量，
 * 于是不管设置里怎么选，整个抖音分区都是纯黑一片。
 *
 * 每个 token 在深色模式下的取值就是原来那个字面量本身 —— 深色模式下看到的
 * 和以前一模一样，只有浅色模式才是新的一套。
 */
internal object DyColors {
    /** 浮层面板底色（评论区那种盖在视频上的圆角板） */
    val bg: Color @Composable get() = if (AppColors.isDark) Color(0xF21A1A1C) else Color(0xFFFFFFFF)

    /** 整页浮层的底色（我的 / 搜索 / 账号弹窗） */
    val page: Color @Composable get() = if (AppColors.isDark) Color(0xFF111214) else Color(0xFFFFFFFF)

    /** 输入框 / 标签 / 占位块 / 淡底 */
    val field: Color @Composable get() = if (AppColors.isDark) Color(0xFF25272E) else Color(0xFFF2F3F5)

    /** 主文字 */
    val t1: Color @Composable get() = if (AppColors.isDark) Color(0xE6FFFFFF) else Color(0xE6000000)

    /** 次文字（作者名、粉丝数这种） */
    val t2: Color @Composable get() = if (AppColors.isDark) Color(0xFF9A9CA5) else Color(0x8A000000)

    /** 说明文字（「清空」「共几条」这种） */
    val t3: Color @Composable get() = if (AppColors.isDark) Color(0xFF75777F) else Color(0x73000000)

    /** 更淡的辅助文字 / 图标 */
    val t4: Color @Composable get() = if (AppColors.isDark) Color(0xFF5C5F68) else Color(0x4D000000)

    /** 图标 */
    val icon: Color @Composable get() = if (AppColors.isDark) Color(0xCCFFFFFF) else Color(0x99000000)

    /** 链接 / 可点的蓝色 */
    val link: Color @Composable get() = if (AppColors.isDark) Color(0xFF8FB4FF) else Color(0xFF2F6BFF)
}

/**
 * 面板上的「文字 / 淡底」：深色模式是白色按 alpha 铺，浅色模式换成黑色同 alpha。
 * 评论区那种半透明浮层用它，一行同时照顾两种模式（深色下的结果和原来逐位相同）。
 */
@Composable
internal fun dyInk(alpha: Float): Color =
    if (AppColors.isDark) Color(0xFFFFFFFF).copy(alpha = alpha) else Color(0xFF000000).copy(alpha = alpha)