package com.lihuan.bili.data

/**
 * 评论区位置记忆（22.67）：
 * 看到第 N 条退出再进来，直接落回那一屏，而不是从第一条重新开始。
 * key 用「bvid/排序」，内存里存最近几条视频，进程活着就一直有效。
 */
object CommentScroll {
    private const val KEEP = 24

    private val map = object : LinkedHashMap<String, Pair<Int, Int>>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Int, Int>>?): Boolean =
            size > KEEP
    }

    fun get(key: String): Pair<Int, Int>? = synchronized(map) { map[key] }

    fun put(key: String, index: Int, offset: Int) {
        if (key.isBlank()) return
        synchronized(map) { map[key] = index to offset }
    }
}
