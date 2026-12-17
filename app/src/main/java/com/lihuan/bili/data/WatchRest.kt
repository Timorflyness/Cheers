package com.lihuan.bili.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 连续观看提醒：一路看满 45 分钟就弹一张「起来走两步」的小卡片。
 *
 * 只统计真的在播的时间：暂停、看列表、退到后台都不算；
 * 中途停够 10 分钟当作已经休息过，计时从零重新开始。
 */
object WatchRest {
    /** 连续看满多久提醒一次 */
    const val LIMIT_MS = 45 * 60 * 1000L
    /** 中途停这么久就当休息过，清零 */
    private const val IDLE_RESET_MS = 10 * 60 * 1000L
    /** 点「再给我 10 分钟」后多久再提 */
    private const val SNOOZE_MS = 10 * 60 * 1000L

    /** 该弹卡了（AppRoot 监听这个） */
    var wanted by mutableStateOf(false)
        private set
    /** 已经连续看了多少毫秒，卡片上要显示 */
    var watchedMs by mutableLongStateOf(0L)
        private set

    private var accumMs = 0L
    private var lastPlayingAt = 0L

    /** 每 5 秒喂一次：playing = 现在到底在不在播 */
    fun tick(playing: Boolean, now: Long = System.currentTimeMillis()) {
        if (!Settings.restReminder) {
            accumMs = 0L
            lastPlayingAt = 0L
            watchedMs = 0L
            return
        }
        if (playing) {
            if (lastPlayingAt != 0L) {
                val gap = now - lastPlayingAt
                if (gap in 0..IDLE_RESET_MS) accumMs += gap else accumMs = 0L
            }
            lastPlayingAt = now
            watchedMs = accumMs
            if (!wanted && accumMs >= LIMIT_MS) wanted = true
        } else if (lastPlayingAt != 0L && now - lastPlayingAt > IDLE_RESET_MS) {
            // 停了很久：算休息过，重新计时
            accumMs = 0L
            lastPlayingAt = 0L
            watchedMs = 0L
        }
    }

    /** 起身活动了：清零，重新算一轮 */
    fun acknowledge() {
        wanted = false
        accumMs = 0L
        lastPlayingAt = 0L
        watchedMs = 0L
    }

    /** 再看 10 分钟就提醒 */
    fun snooze() {
        wanted = false
        val now = System.currentTimeMillis()
        accumMs = LIMIT_MS - SNOOZE_MS
        lastPlayingAt = now
        watchedMs = accumMs
    }

    /** 一键关掉这个提醒（写进设置，设置页里能再打开） */
    fun disable() {
        wanted = false
        accumMs = 0L
        lastPlayingAt = 0L
        watchedMs = 0L
        Settings.restReminder = false
        Settings.persistAll()
    }

    /** 卡片上显示：已经连续看了多少分钟 */
    fun minutesText(): String = ((watchedMs / 60_000L).coerceAtLeast(LIMIT_MS / 60_000L)).toString()
}
