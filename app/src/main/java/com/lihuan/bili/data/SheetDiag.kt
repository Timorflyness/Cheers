package com.lihuan.bili.data

/**
 * 竖屏详情页里视频画面在窗口中的下沿（px）。
 *
 * 楼中楼弹层以前按"屏幕高度的 68%"定顶边，视频区是 16:9 跟着屏宽走，两个比例各算各的，
 * 屏比一换（19.5:9 / 20:9 / 21:9）中间就会漏出一条缝或者压住 UP 主那一行，看着就是没对齐。
 * 现在改成直接贴着视频下沿长上来，所有机型都压在同一条线上。
 */
object SheetAnchor {
    @Volatile
    var videoBottom: Float = -1f
}
