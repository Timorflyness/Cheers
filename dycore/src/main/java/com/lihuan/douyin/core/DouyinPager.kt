package com.lihuan.douyin.core

/**
 * 有状态的推荐流分页器：游标前进 + 换批 + 去重。
 *
 * 对应 douyin_mcp 的 `FeedPager`（Python 版实测结论一致）：
 *
 * 1. **游标只进不退**：`max_cursor` 恒为 0，比当前游标大才采信，否则按内部页窗口 +20；
 * 2. **一页新货 ≤1 条就换批**：`refreshIndex` 在 0→1→2 之间轮换，实测同一 cursor
 *    换档位回来的是完全不重合的一批；
 * 3. **记住已交付的 id**（默认最近 6000 条），`next()` 只回没给过你的。
 *
 * ```
 * val pager = DouyinPager(client)
 * val r1 = pager.next(10)   // 只回没给过你的
 * val r2 = pager.next(10)   // 接着来，不会重复
 * val r3 = pager.next(10, newBatch = true)  // 这些都看过了，换一批
 * ```
 */
class DouyinPager(
    private val source: PageSource,
    /** 页窗口步长，默认 20（实测值，别改小） */
    private val pageStep: Int = 20,
    /** 去重窗口，默认最近 6000 个 id */
    private val seenLimit: Int = 6000,
) {

    data class Stats(
        var pages: Int = 0,
        var items: Int = 0,
        var fresh: Int = 0,
        var batches: Int = 0,
    )

    data class NextResult(
        val items: List<Aweme>,
        val cursor: Int,
        val refreshIndex: Int,
        val hasMore: Boolean,
        val stats: Stats,
    )

    var cursor: Int = 0
        private set

    var refreshIndex: Int = 0
        private set

    val stats = Stats()

    /** 已交付过的 id，按插入顺序淘汰最老的 */
    private val seen = LinkedHashMap<String, Unit>()

    fun markSeen(ids: Collection<String>) {
        ids.forEach { id ->
            if (id.isBlank()) return@forEach
            seen[id] = Unit
            // LinkedHashMap 不支持 move-to-end，删了再插一遍
            seen.remove(id)
            seen[id] = Unit
        }
        while (seen.size > seenLimit) {
            val oldest = seen.keys.firstOrNull() ?: break
            seen.remove(oldest)
        }
    }

    fun seenRecently(id: String): Boolean = seen.containsKey(id)

    /** 主动换一批：游标归零 + 换 refresh_index（对应用户「这些都看过了」） */
    fun newBatch() {
        cursor = 0
        refreshIndex = (refreshIndex + 1) % 3
        stats.batches += 1
    }

    fun reset() {
        cursor = 0
        refreshIndex = 0
        seen.clear()
    }

    /**
     * 取 [n] 条没交付过的视频。
     *
     * @param n 想要几条
     * @param maxRounds 最多翻几页（一页实测 1.5~2.5 秒，别一次翻太多，默认 3）
     */
    suspend fun next(n: Int = 10, maxRounds: Int = 3): NextResult {
        val out = ArrayList<Aweme>(n)
        var hasMore = true
        var rounds = 0
        while (out.size < n && rounds < maxRounds && hasMore) {
            val page = source.page(cursor, PAGE_COUNT, refreshIndex)
            rounds++
            stats.pages++
            stats.items += page.items.size

            cursor = if (page.nextCursor > cursor) page.nextCursor else cursor + pageStep
            hasMore = page.hasMore

            val fresh = page.items.filter { it.id.isNotBlank() && !seenRecently(it.id) }
            val take = fresh.take((n - out.size).coerceAtLeast(0))
            markSeen(take.map { it.id })
            out.addAll(take)
            stats.fresh += fresh.size

            // ★ 一页只给出 0~1 条新货 → 下一包换批（实测换档位就是另外一整批）
            if (fresh.size <= 1) {
                refreshIndex = (refreshIndex + 1) % 3
                stats.batches++
            }
        }
        return NextResult(out, cursor, refreshIndex, hasMore, stats)
    }

    /** 主动换一批（等价于 [newBatch] 然后 [next]） */
    suspend fun nextNewBatch(n: Int = 10, maxRounds: Int = 3): NextResult {
        newBatch()
        return next(n, maxRounds)
    }

    private companion object {
        /** 一页要多少：实测 count=10/20/30 都只回 2 条，取 20 让服务端自己决定 */
        const val PAGE_COUNT = 20
    }
}
