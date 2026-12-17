package com.lihuan.bili.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.ui.geometry.Rect

/**
 * 展开/收回共用一条曲线。按官方录屏逐帧量过：起手快、尾段持续在收，
 * 全程大约 0.45s 都有位移，不是前 1/3 就走完再停住。
 * 旧曲线 (0.35, 0.55) 前 25% 时间就吃掉 46% 位移，所以看着"嗖"一下就结束了。
 */
val OpenEasing = CubicBezierEasing(0.32f, 0.24f, 0.24f, 1f)
/** 收回（尤其是横屏退回右下角圆球）比展开再慢一点，收得从容些 */
val CloseEasing = CubicBezierEasing(0.30f, 0.20f, 0.22f, 1f)

/** 展开 560ms、收回 500ms：官方量化下来就是"起手快、尾巴长"，两边都别再往上调；防误触交给返回闸门 */
const val OpenDuration = 560
const val CloseDuration = 500

/**
 * 记录「从哪里打开」，用于容器变换动画：进入时从卡片位置展开，返回时收回到卡片位置。
 */
object NavGeo {
    var rect: Rect = Rect.Zero
        private set
    var cover: String = ""
        private set
    var valid: Boolean = false
        private set

    fun remember(bounds: Rect, coverUrl: String = "") {
        if (bounds.width <= 0f || bounds.height <= 0f) return
        rect = bounds
        cover = coverUrl
        valid = true
    }

    fun clear() {
        valid = false
        cover = ""
    }
}

/**
 * 最近一次「返回上一页」的时刻（SystemClock.elapsedRealtime）。
 * 页面重建时用它区分「用户主动进来」和「从下一层退回来」：
 * 退回来的时候不许再自动弹键盘、不许重新自动聚焦。
 */
object NavClock {
    var lastPopAt: Long = 0L

    fun markPop() {
        lastPopAt = android.os.SystemClock.elapsedRealtime()
    }

    fun justPoppedBack(windowMs: Long = 1_500L): Boolean =
        lastPopAt > 0L && android.os.SystemClock.elapsedRealtime() - lastPopAt < windowMs
}



