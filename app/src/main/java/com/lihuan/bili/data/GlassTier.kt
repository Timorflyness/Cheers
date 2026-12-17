package com.lihuan.bili.data

import android.app.ActivityManager
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 液态玻璃分级：Backdrop 每帧都要抓取背景做模糊，低端机上很吃 GPU。
 * 内存小 / 核心少的机器自动退化成半透明色块，滑动和转场先保住流畅度。
 */
object GlassTier {
    var weak by mutableStateOf(false)
        private set

    fun detect(ctx: Context) {
        runCatching {
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val cores = Runtime.getRuntime().availableProcessors()
            val memClass = am.memoryClass
            weak = am.isLowRamDevice || memClass <= 192 || (cores <= 4 && memClass < 384)
        }
    }
}
