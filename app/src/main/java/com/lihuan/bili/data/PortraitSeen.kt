package com.lihuan.bili.data

/**
 * 竖屏流看过的 bvid（跨会话记忆，最多 400 条）。
 * 补页时优先挑没看过的，避免退出再进来又是同样那几条打头。
 * 只做「优先」不做「硬过滤」：池子小的时候宁可重复也不能让用户滑不动。
 */
object PortraitSeen {
    private const val KEY = "portrait_seen"
    private const val CAP = 400

    private var cache: LinkedHashSet<String>? = null

    private fun set(): LinkedHashSet<String> {
        cache?.let { return it }
        val loaded = LinkedHashSet(
            Prefs.str(KEY).split(',').filter { it.isNotBlank() }
        )
        cache = loaded
        return loaded
    }

    fun contains(bvid: String): Boolean = bvid.isNotBlank() && bvid in set()

    fun mark(bvid: String) {
        if (bvid.isBlank()) return
        synchronized(this) {
            val s = set()
            s.remove(bvid)
            s.add(bvid)
            while (s.size > CAP) {
                val first = s.iterator().next()
                s.remove(first)
            }
            Prefs.put(KEY, s.joinToString(","))
        }
    }

    /** 一次记一批：竖屏 feed 补进列表的所有条目都要算"看过"，
     *  不然下次进竖屏/换一条视频进竖屏，补回来的还是同一批，滑来滑去都是重复 */
    fun markAll(bvids: Collection<String>) {
        if (bvids.isEmpty()) return
        synchronized(this) {
            val s = set()
            bvids.forEach { if (it.isNotBlank()) { s.remove(it); s.add(it) } }
            while (s.size > CAP) s.remove(s.iterator().next())
            Prefs.put(KEY, s.joinToString(","))
        }
    }

    fun snapshot(): Set<String> = synchronized(this) { set().toSet() }
}
