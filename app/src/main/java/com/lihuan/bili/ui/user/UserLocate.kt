package com.lihuan.bili.ui.user

/**
 * 「刚才看的那条」：从视频页点 UP 头像进空间时记一下现场，
 * 空间页就能在「动态」旁边给一个一键定位，不用在上千条投稿里翻。
 */
object UserLocate {
    var mid: Long = 0L
        private set
    var bvid: String = ""
        private set
    var title: String = ""
        private set

    fun pin(mid: Long, bvid: String, title: String) {
        if (mid <= 0L || bvid.isBlank()) return
        this.mid = mid
        this.bvid = bvid
        this.title = title.ifBlank { "刚才那条" }
    }

    fun clear() {
        mid = 0L
        bvid = ""
        title = ""
    }
}
