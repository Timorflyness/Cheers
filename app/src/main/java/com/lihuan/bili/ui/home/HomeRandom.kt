package com.lihuan.bili.ui.home

/**
 * 顶栏骰子：「随机来一条」。
 * 每个首页分区自己注册怎么从已加载的内容里抽一条，抽到返回 true。
 * 没注册的分区（番剧 / 直播 / 追更）自动退回到「推荐」那一份。
 */
object HomeRandom {
    private val picks = HashMap<String, () -> Boolean>()
    /** 只交出「当前分区已经加载出来的这一批」，抽什么由调用方自己决定（盲盒三连要用） */
    private val pools = HashMap<String, () -> List<com.lihuan.bili.data.VideoItem>>()

    @Volatile
    private var section: String = "推荐"

    fun register(section: String, pick: () -> Boolean) {
        synchronized(picks) { picks[section] = pick }
    }

    fun unregister(section: String) {
        synchronized(picks) { picks.remove(section) }
        synchronized(pools) { pools.remove(section) }
    }

    fun registerPool(section: String, pool: () -> List<com.lihuan.bili.data.VideoItem>) {
        synchronized(pools) { pools[section] = pool }
    }

    /** 当前分区已经加载的那批视频；分区没注册就退回「推荐」 */
    fun pool(): List<com.lihuan.bili.data.VideoItem> {
        val fn = synchronized(pools) { pools[section] ?: pools["推荐"] } ?: return emptyList()
        return runCatching { fn() }.getOrDefault(emptyList())
    }

    fun setSection(name: String) {
        section = name
    }

    /** 抽中返回 true；当前分区一条都还没加载出来时返回 false */
    fun pick(): Boolean {
        val fn = synchronized(picks) { picks[section] ?: picks["推荐"] } ?: return false
        return runCatching { fn() }.getOrDefault(false)
    }
}
