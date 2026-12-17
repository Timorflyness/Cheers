package com.lihuan.bili.data

/**
 * 收藏状态的本地账本。
 *
 * 服务端两个接口都不靠谱：`/x/v2/fav/video/favoured` 的 data 结构经常对不上
 * （解析出来永远 false），`/v3/fav/resource/ids` 也会偶发失败。
 * 结果就是「刚收藏标红了，退出重进又白回去」。
 *
 * 这里把点过的结果落盘：进页面先读本地，立刻是红的；再异步问一次服务端校正。
 */
object FavStore {
    private const val KEY = "fav_videos"
    private const val MAX = 400

    private val cache = HashMap<Long, Boolean>()
    private var loaded = false

    private fun ensure() {
        if (loaded) return
        loaded = true
        runCatching {
            Prefs.str(KEY).lineSequence().forEach { line ->
                val idx = line.indexOf(':')
                if (idx <= 0) return@forEach
                val aid = line.substring(0, idx).toLongOrNull() ?: return@forEach
                cache[aid] = line.substring(idx + 1).trim() == "1"
            }
        }
    }

    private fun persist() {
        val list = cache.entries.toList().takeLast(MAX)
        Prefs.put(KEY, list.joinToString("\n") { "${it.key}:${if (it.value) 1 else 0}" })
    }

    fun get(aid: Long): Boolean? {
        if (aid <= 0L) return null
        ensure()
        return cache[aid]
    }

    fun put(aid: Long, fav: Boolean) {
        if (aid <= 0L) return
        ensure()
        cache[aid] = fav
        persist()
    }

    /**
     * 向服务端确认一次：
     * 1. 先看「这个视频在哪些收藏夹里」——接口正常返回（哪怕是空列表）就以它为准；
     * 2. 接口失败再退到 favoured 字段；
     * 3. 两个都拿不到就返回 null，绝不动本地结论。
     */
    suspend fun refresh(aid: Long): Boolean? {
        if (aid <= 0L || !Session.isLogin) return null
        val remote: Boolean? =
            runCatching { BiliApi.favFolderIds(aid) }.getOrNull()?.let { it.isNotEmpty() }
                ?: runCatching { BiliApi.isFavoured(aid) }.getOrNull()
        if (remote == null) return null
        // 关键：只信「已收藏」。服务端说没收藏、但本地刚记过收藏成功，就保持红色
        // （这两个接口对部分视频会返回空列表/解析成 false，一覆盖就掉色）
        val local = get(aid)
        if (!remote && local == true) return true
        put(aid, remote)
        return remote
    }
}
