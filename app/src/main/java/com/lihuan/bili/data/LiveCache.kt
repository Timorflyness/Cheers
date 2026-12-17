package com.lihuan.bili.data

/**
 * 上次拿到的「关注的 UP 正在直播」列表，落盘一份。
 *
 * 动态页顶部这块每次冷启动都要等接口，接口一抖就整块消失，用户看起来像
 * 「功能又被删了」。这里把上次的结果存下来，进页面先摆上，接口回来了再替换。
 */
object LiveCache {
    // v2：只存「自己关注的人」，3 小时内都算数（接口抽风时先拿它顶上）。
    // v1 里混进过全站推荐的房间（hot=true），换 key 让旧数据自然作废
    private const val KEY = "live_cache_v2"
    private const val MAX_AGE_MS = 3 * 60 * 60 * 1000L
    private const val MAX = 12

    fun load(): List<LiveFollow> {
        val raw = runCatching { Prefs.str(KEY) }.getOrDefault("")
        if (raw.isBlank()) return emptyList()
        val lines = raw.split('\n')
        val savedAt = lines.firstOrNull()?.removePrefix("TS\t")?.toLongOrNull() ?: 0L
        if (savedAt <= 0L || System.currentTimeMillis() - savedAt > MAX_AGE_MS) return emptyList()
        val out = ArrayList<LiveFollow>()
        for (line in lines.drop(1)) {
            if (line.isBlank()) continue
            val f = line.split('\t')
            if (f.size < 7) continue
            val roomId = f[3].toLongOrNull() ?: continue
            if (roomId <= 0L) continue
            // 兜底推荐的条目一律不要：这块只许出现关注的 UP
            if (f.getOrNull(7) == "1") continue
            out.add(
                LiveFollow(
                    mid = f[0].toLongOrNull() ?: 0L,
                    uname = f[1],
                    face = f[2],
                    roomId = roomId,
                    title = f[4],
                    cover = f[5],
                    online = f[6].toLongOrNull() ?: 0L,
                    live = true,
                    hot = f.getOrNull(7) == "1",
                )
            )
            if (out.size >= MAX) break
        }
        return out
    }

    fun save(list: List<LiveFollow>) {
        if (list.isEmpty()) return
        val rows = list.filter { !it.hot }.take(MAX)
        if (rows.isEmpty()) return
        val text = "TS\t" + System.currentTimeMillis() + "\n" + rows.joinToString("\n") { v ->
            listOf(
                v.mid.toString(),
                v.uname.replace('\t', ' ').replace('\n', ' '),
                v.face,
                v.roomId.toString(),
                v.title.replace('\t', ' ').replace('\n', ' '),
                v.cover,
                v.online.toString(),
                if (v.hot) "1" else "0",
            ).joinToString("\t")
        }
        runCatching { Prefs.put(KEY, text) }
    }
}
