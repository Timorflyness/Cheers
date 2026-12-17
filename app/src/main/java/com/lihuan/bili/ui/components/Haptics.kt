package com.lihuan.bili.ui.components

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import java.lang.ref.WeakReference

/**
 * 全局轻量触感反馈。Compose 各页面直接调用，不用一层层传 View。
 * 只做短促的确认类反馈，滑动过程不逐帧震，避免耗电和手麻。
 */
object Haptics {
    private var ref: WeakReference<View>? = null

    fun attach(view: View) {
        ref = WeakReference(view)
    }

    /** 普通点击，很轻。 */
    fun tap() = perform(HapticFeedbackConstants.VIRTUAL_KEY)

    /** 切换类操作（切分区、切排序、开关）。 */
    fun tick() = perform(HapticFeedbackConstants.CLOCK_TICK)

    /** 完成一个明确动作：点赞、投币、收藏、关注、发送成功。 */
    fun confirm() = perform(
        if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM
        else HapticFeedbackConstants.LONG_PRESS
    )

    /** 长按起步。 */
    fun longPress() = perform(HapticFeedbackConstants.LONG_PRESS)

    /** 到达边界：列表到底、进度拖到头。 */
    fun edge() = perform(
        if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.GESTURE_END
        else HapticFeedbackConstants.CLOCK_TICK
    )

    private fun perform(constant: Int) {
        val view = ref?.get() ?: return
        runCatching { view.performHapticFeedback(constant) }
    }
}
