package com.lihuan.bili.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 给屏幕上那只小家伙用的「现在在干嘛」（22.86）。
 * 只有真的在播片时才成立，它靠这个决定要不要抱爆米花桶看片。
 */
object PetSignal {
    var playing by mutableStateOf(false)

    /** 刚按了暂停（15 秒内）：它会歪着头看你，像是在等你说继续 */
    var paused by mutableStateOf(false)

    /** 上一次真的在播的时刻，用来判断「暂停」而不是「根本没在放」 */
    var lastPlayAt: Long = 0L

    fun update(playingNow: Boolean, wantsPlayNow: Boolean, now: Long = System.currentTimeMillis()) {
        playing = playingNow
        if (playingNow) lastPlayAt = now
        paused = !playingNow && wantsPlayNow && now - lastPlayAt in 0..15_000L
    }
}
