package com.lihuan.bili.data

/**
 * 精华雷达：把整片弹幕按时间分桶，画成一条"观众心跳"曲线，
 * 再用滑动窗口找出全片弹幕最密的一段，当作这个视频的精华区间。
 *
 * 弹幕密 ≈ 大家在同一个地方有反应（笑点、爆点、关键结论、名场面），
 * 比官方的"高能进度条"更细，而且不需要任何服务端接口，纯本地算。
 */
object Highlight {
    /** 曲线固定 96 根柱，足够铺满一条进度条又不至于糊成一团。 */
    const val BUCKETS = 96

    data class Peak(val startMs: Long, val endMs: Long, val share: Float)

    data class Result(
        val durationMs: Long,
        val heat: List<Float>,
        val peak: Peak?,
        val danmakuCount: Int,
    )

    private val cache = object : LinkedHashMap<String, Result?>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Result?>?): Boolean =
            size > 24
    }

    fun cached(bvid: String, durationMs: Long): Result? {
        val key = "$bvid/$durationMs"
        synchronized(cache) {
            if (cache.containsKey(key)) return cache[key]
        }
        return null
    }

    fun remember(bvid: String, durationMs: Long, result: Result?) {
        val key = "$bvid/$durationMs"
        synchronized(cache) { cache[key] = result }
    }

    fun analyze(items: List<DanmakuItem>, durationMs: Long): Result? {
        // 三分钟以内基本是短视频，没有"精华"可言；弹幕太少算出来也是噪声
        if (durationMs < 180_000L || items.size < 40) return null

        val buckets = IntArray(BUCKETS)
        var counted = 0
        for (item in items) {
            // 7/8 是高级弹幕和代码弹幕，位置和普通弹幕不是一回事，不参与统计
            if (item.mode == 7 || item.mode == 8) continue
            if (item.timeMs <= 0L || item.timeMs >= durationMs) continue
            val index = (item.timeMs * BUCKETS / durationMs).toInt()
            if (index in 0 until BUCKETS) {
                buckets[index]++
                counted++
            }
        }
        if (counted < 40) return null

        // 左右各借三成，避免一条密集弹幕刚好被切在两个桶里显得没热
        val smooth = FloatArray(BUCKETS)
        for (i in 0 until BUCKETS) {
            var value = buckets[i].toFloat()
            if (i > 0) value += buckets[i - 1] * 0.35f
            if (i < BUCKETS - 1) value += buckets[i + 1] * 0.35f
            smooth[i] = value
        }
        val maxValue = smooth.maxOrNull() ?: 0f
        if (maxValue <= 0f) return null

        val bucketMs = durationMs.toDouble() / BUCKETS
        // 精华区间取片长的 15%，夹在 60–120 秒之间：太短截不到完整段落，太长就不叫精华了
        val windowSec = (durationMs / 1000.0 * 0.15).coerceIn(60.0, 120.0)
        val window = (windowSec * 1000.0 / bucketMs).toInt().coerceIn(2, BUCKETS)

        var sum = 0f
        var bestSum = 0f
        var bestStart = 0
        for (i in 0 until BUCKETS) {
            sum += smooth[i]
            if (i >= window) sum -= smooth[i - window]
            if (i >= window - 1 && sum > bestSum) {
                bestSum = sum
                bestStart = i - window + 1
            }
        }
        val total = smooth.sum()
        val share = if (total > 0f) bestSum / total else 0f

        val startMs = (bestStart * bucketMs).toLong()
        val endMs = ((bestStart + window) * bucketMs).toLong().coerceAtMost(durationMs)
        // 开头十秒之内不算精华：那本来就是一进来就看的地方
        val peak = if (share >= 0.24f && startMs > 10_000L) Peak(startMs, endMs, share) else null

        return Result(
            durationMs = durationMs,
            heat = smooth.map { (it / maxValue).coerceIn(0f, 1f) },
            peak = peak,
            danmakuCount = counted,
        )
    }
}
