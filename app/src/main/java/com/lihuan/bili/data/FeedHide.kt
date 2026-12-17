package com.lihuan.bili.data

/**
 * 首页「不感兴趣 / 屏蔽这个 UP」的本地名单。
 * 只影响本机推荐流：命中的视频从列表里摘掉，之后翻页也不会再塞回来。
 */
object FeedHide {
    private const val KEY_UPS = "hide_ups"
    private const val KEY_VIDEOS = "hide_videos"

    private fun split(key: String): List<String> =
        Prefs.str(key).split(',').map { it.trim() }.filter { it.isNotEmpty() }

    fun upIds(): Set<Long> = split(KEY_UPS).mapNotNull { it.toLongOrNull() }.toSet()

    fun videoKeys(): Set<String> = split(KEY_VIDEOS).toSet()

    private fun save(key: String, values: List<String>) {
        Prefs.put(key, values.takeLast(300).joinToString(","))
    }

    fun hideUp(mid: Long) {
        if (mid <= 0L) return
        save(KEY_UPS, (split(KEY_UPS) + mid.toString()).distinct())
    }

    fun unhideUp(mid: Long) {
        if (mid <= 0L) return
        save(KEY_UPS, split(KEY_UPS).filterNot { it == mid.toString() })
    }

    /** 撤销「不感兴趣」：把这条从屏蔽名单里摘掉（点错了 5 秒内能反悔） */
    fun unhideVideo(bvid: String, aid: Long) {
        val key = when {
            bvid.isNotBlank() -> bvid
            aid > 0L -> "a$aid"
            else -> return
        }
        save(KEY_VIDEOS, split(KEY_VIDEOS).filterNot { it == key })
    }

    /** 撤销用：这条是不是刚被我们屏蔽掉的 */
    fun isVideoHidden(bvid: String, aid: Long): Boolean {
        val key = when {
            bvid.isNotBlank() -> bvid
            aid > 0L -> "a$aid"
            else -> return false
        }
        return key in videoKeys()
    }

    fun hideVideo(bvid: String, aid: Long) {
        val key = when {
            bvid.isNotBlank() -> bvid
            aid > 0L -> "a$aid"
            else -> return
        }
        save(KEY_VIDEOS, (split(KEY_VIDEOS) + key).distinct())
    }

    fun isHidden(item: VideoItem): Boolean {
        if (item.upMid > 0L && item.upMid in upIds()) return true
        val key = if (item.bvid.isNotBlank()) item.bvid else if (item.aid > 0L) "a${item.aid}" else ""
        return key.isNotEmpty() && key in videoKeys()
    }

    fun filter(items: List<VideoItem>): List<VideoItem> = items.filterNot { isHidden(it) }
}
