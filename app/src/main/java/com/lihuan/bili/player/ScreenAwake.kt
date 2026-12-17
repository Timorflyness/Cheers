package com.lihuan.bili.player

import android.content.Context
import android.os.PowerManager

/**
 * 看视频时不熄屏。
 *
 * 只挂窗口的 FLAG_KEEP_SCREEN_ON 不够用：AI 播放页、评论窗这些是独立 Dialog 窗口，
 * 盖在 Activity 之上以后，Activity 那扇窗的常亮标记系统就不认了，看一会儿照样锁屏。
 * 这里再叠一层屏幕常亮 WakeLock，谁在看视频谁来 acquire，看完 release，计数归零才真正放掉。
 */
object ScreenAwake {

    private const val TAG = "Cheers:screenOn"
    private const val TIMEOUT_MS = 6 * 60 * 60 * 1000L // 兜底 6 小时，防止异常没释放

    private var refs = 0
    private var lock: PowerManager.WakeLock? = null

    @Synchronized
    fun acquire(ctx: Context) {
        refs++
        if (lock?.isHeld == true) return
        runCatching {
            val pm = ctx.applicationContext
                .getSystemService(Context.POWER_SERVICE) as PowerManager
            val l = lock ?: pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK,
                TAG,
            ).apply { setReferenceCounted(false) }.also { lock = it }
            l.acquire(TIMEOUT_MS)
        }
    }

    @Synchronized
    fun release() {
        if (refs > 0) refs--
        if (refs > 0) return
        runCatching {
            val l = lock ?: return
            if (l.isHeld) l.release()
        }
    }

    /** 页面直接退出时兜底清干净 */
    @Synchronized
    fun releaseAll() {
        refs = 0
        runCatching {
            val l = lock ?: return
            if (l.isHeld) l.release()
        }
    }
}
