package com.lihuan.bili.ui.home

import com.lihuan.bili.data.DouyinApi

/**
 * ★ 24.61：抖音那几个「拉一次就够」的列表，一律在**进程内存**里留一份。
 *
 * 用户的原话是「只要全部加载一次，后面就不要重新加载了，存在内存里面，所有页面都是这样，
 * 包括 UP 主的个人空间，因为重新加载太慢了」。以前这些状态都放在 `remember{}` 里：
 * 一关弹层就没了，重新打开等于从零再拉一遍（桌面页滚屏一次十几秒）；
 * 磁盘那层缓存虽然也在，但只存列表、不存「已到底」标记，于是每次还要试探着再请求一次。
 *
 * 这里把「列表 + 游标 + 是否到底 + 是否已加载完 + 失败次数」整套存下来，
 * 关掉再进来直接照抄，一个请求都不发；只有用户点右上角「刷新」才重来。
 */
internal object DyMemo {

    /** 「我的抖音」一个分区的一整份状态 */
    class Mine(
        var list: List<DouyinApi.Post> = emptyList(),
        var cursor: Int = 0,
        var hasMore: Boolean = false,
        var done: Boolean = false,
        var tries: Int = 0,
        var local: Boolean = false,
        var err: String? = null,
    )

    private val mine = HashMap<DouyinApi.MyKind, Mine>()

    fun mine(k: DouyinApi.MyKind): Mine? = mine[k]

    fun putMine(k: DouyinApi.MyKind, m: Mine) {
        mine[k] = m
    }

    /** 刚收藏 / 点赞的那条插到最前（跟磁盘缓存一起动，免得内存里还少一条） */
    fun pin(k: DouyinApi.MyKind, p: DouyinApi.Post) {
        val m = mine[k] ?: return
        m.list = (listOf(p) + m.list.filter { it.id != p.id }).take(200)
    }

    fun unpin(k: DouyinApi.MyKind, id: String) {
        val m = mine[k] ?: return
        m.list = m.list.filter { it.id != id }
    }

    // ---- UP 主空间 ----
    private val space = HashMap<String, List<DouyinApi.Post>>()

    fun space(secUid: String): List<DouyinApi.Post>? = space[secUid]

    fun putSpace(secUid: String, list: List<DouyinApi.Post>) {
        if (secUid.isBlank() || list.isEmpty()) return
        space[secUid] = list.take(400)
    }
}
