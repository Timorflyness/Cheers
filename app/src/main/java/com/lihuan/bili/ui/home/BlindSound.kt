package com.lihuan.bili.ui.home

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import com.lihuan.bili.R

/**
 * 盲盒那一下「叮」。
 *
 * SoundPool 只建一只、只载一个很短的 wav（27KB），第一次用到才初始化；
 * 走「提示音」通道，跟着系统的媒体音量走，静音模式下不会硬吵。
 */
object BlindSound {
    private var pool: SoundPool? = null
    private var soundId = 0
    private var loaded = false

    private fun ensure(context: Context) {
        if (pool != null) return
        synchronized(this) {
            if (pool != null) return
            val p = SoundPool.Builder()
                .setMaxStreams(2)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .build()
            p.setOnLoadCompleteListener { _, _, status -> loaded = status == 0 }
            soundId = p.load(context.applicationContext, R.raw.blind_ding, 1)
            pool = p
        }
    }

    /**
     * 甩出三张卡时放一声；盲盒卡「开箱」时用稍快一点的速率，听着像第二下点击。
     */
    fun play(context: Context, rate: Float = 1f) {
        if (!com.lihuan.bili.data.Settings.blindSoundOn) return
        runCatching {
            ensure(context)
            val p = pool ?: return
            if (!loaded) return
            p.play(soundId, 0.8f, 0.8f, 1, 0, rate.coerceIn(0.6f, 1.6f))
        }
    }
}
