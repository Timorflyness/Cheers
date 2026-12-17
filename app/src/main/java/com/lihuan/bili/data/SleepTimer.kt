package com.lihuan.bili.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue

/**
 * 全局睡眠定时：设置页里开启，到点暂停播放。
 * 不挂在播放页上，退出播放页也不会丢；前台播放服务也会盯着这个时间。
 */
object SleepTimer {
    var at by mutableLongStateOf(Prefs.long("sleep_at", 0L))
        private set

    fun set(minutes: Int) {
        at = System.currentTimeMillis() + minutes * 60_000L
        Prefs.put("sleep_at", at)
    }

    fun cancel() {
        at = 0L
        Prefs.put("sleep_at", 0L)
    }

    /** 剩余秒数，没开就是 0。 */
    fun leftSeconds(): Int = ((at - System.currentTimeMillis()) / 1000L).toInt().coerceAtLeast(0)

    fun summary(): String {
        if (at <= 0L) return "未开启"
        val left = leftSeconds()
        return if (left <= 0) "即将暂停" else "${left / 60 + 1} 分钟后暂停"
    }

    /** 到点就暂停并清掉定时。 */
    fun check(): Boolean {
        if (at > 0L && System.currentTimeMillis() >= at) {
            cancel()
            return true
        }
        return false
    }
}
