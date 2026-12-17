package com.lihuan.bili.ui.home

import com.lihuan.bili.data.BiliApi
import com.lihuan.bili.data.Session
import com.lihuan.bili.data.VideoItem

/**
 * 考古：从自己的观看历史往深处翻，掏一条很久以前看过的视频出来。
 *
 * 历史接口只能一段一段往更早翻，所以游标记在内存里：第一次翻几页，
 * 每点一次「换一条」就接着往后翻一段，越挖越深；池子里攒够「够老」的
 * 条目就先从池子里随机发，不再重复请求。
 */
object Excavation {
    /** 至少这么久以前看的，才算挖到了点东西 */
    private const val OLD_SEC = 60L * 24 * 3600
    /** 一次最多翻几页：30 条/页，翻太多接口会限流，也白等 */
    private const val MAX_PAGES = 6
    /** 池子里攒到这么多就够了，先发出去 */
    private const val POOL_TARGET = 6

    private var started = false
    private var max = 0L
    private var viewAt = 0L
    private var ended = false
    private var pagesDone = 0
    /** 上一次挖的时候「时长上限」是哪一档：用户改了设置就把池子清掉，别混着发 */
    private var lastCapMin = -1

    private val pool = ArrayList<VideoItem>()
    private val poolKeys = HashSet<String>()
    private val sentKeys = HashSet<String>()
    /** 手上翻到过的最老的几条：历史不够深时用它们兜底，也算「挖到点东西了」 */
    private val deepest = LinkedHashMap<String, VideoItem>()

    private fun keyOf(item: VideoItem): String =
        item.bvid.ifBlank { item.aid.toString() }

    /** 退出登录 / 换账号：游标和池子全部清掉 */
    fun reset() {
        started = false
        max = 0L
        viewAt = 0L
        ended = false
        pagesDone = 0
        lastCapMin = -1
        pool.clear()
        poolKeys.clear()
        sentKeys.clear()
        deepest.clear()
    }

    /** 设置里选了「只看 30 分钟以内」这类：超长的直接跳过；时长没给的条目别误伤 */
    private fun capOk(item: VideoItem): Boolean {
        val cap = com.lihuan.bili.data.Settings.excavateMaxMin
        if (cap <= 0) return true
        val d = item.durationSec
        return d <= 0 || d <= cap * 60
    }

    /** 已经挖到多久以前（秒级时间戳）；0 表示还没翻 */
    var dugTo: Long = 0L
        private set

    /** 挖一条。返回 null 表示没登录、或者历史里已经没东西可挖了。 */
    suspend fun dig(): VideoItem? {
        if (!Session.isLogin) return null
        val cap = com.lihuan.bili.data.Settings.excavateMaxMin
        if (cap != lastCapMin) {
            // 换了时长档位：池子里剩的那些不一定合新口径，清掉重挖，游标不动接着往深处走
            lastCapMin = cap
            pool.clear()
            poolKeys.clear()
            ended = false
        }
        started = true
        if (pool.isEmpty() && !ended) fill()
        while (pool.isNotEmpty()) {
            val pick = pool.removeAt((0 until pool.size).random())
            val key = keyOf(pick)
            poolKeys.remove(key)
            if (!capOk(pick)) continue
            if (!sentKeys.add(key)) continue
            return pick
        }
        // 池子空了：从翻到过的最老那几条里挑一条没发过的
        for (item in deepest.values.sortedBy { it.pubDate }) {
            val key = keyOf(item)
            if (!capOk(item)) continue
            if (sentKeys.add(key)) return item
        }
        return null
    }

    private suspend fun fill() {
        val nowSec = System.currentTimeMillis() / 1000
        val cutoff = nowSec - OLD_SEC
        var pages = 0
        while (pages < MAX_PAGES && pool.size < POOL_TARGET && !ended) {
            val page = runCatching { BiliApi.historyPage(max, viewAt) }.getOrNull()
                ?: run { ended = true; break }
            if (page.items.isEmpty()) {
                ended = true
                break
            }
            for (item in page.items) {
                if (item.bvid.isBlank() && item.aid <= 0L) continue
                val key = keyOf(item)
                if (item.pubDate > 0L) {
                    val oldest = deepest.entries.minByOrNull { it.value.pubDate }?.value?.pubDate
                    if (deepest.size < 20 || (oldest != null && item.pubDate < oldest)) {
                        deepest[key] = item
                        if (deepest.size > 20) {
                            val drop = deepest.entries.minByOrNull { it.value.pubDate }
                            if (drop != null && drop.key != key) deepest.remove(drop.key)
                        }
                    }
                    if (item.pubDate < dugTo || dugTo == 0L) dugTo = item.pubDate
                }
                if (item.pubDate in 1..cutoff && capOk(item) && poolKeys.add(key)) pool.add(item)
            }
            pagesDone += 1
            // 游标不动了 = 翻到底
            if (page.nextMax <= 0L || (page.nextMax == max && page.nextViewAt == viewAt)) {
                ended = true
                break
            }
            max = page.nextMax
            viewAt = page.nextViewAt
            pages += 1
        }
        if (pages == 0 && pool.isEmpty()) ended = true
    }
}
