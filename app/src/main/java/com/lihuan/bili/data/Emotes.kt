package com.lihuan.bili.data

import kotlinx.serialization.json.JsonObject

/**
 * B 站表情包 → 图片地址。
 * 直播留言里用户发的表情在接口里是「[笑]」这种纯文本，不查表就只剩方括号里的字，
 * 所以这里把官方表情包（评论区那套 + 直播间对应房间那套）拉下来做映射。
 * 只缓存在内存里，一小时刷一次；拉不到就把文本原样显示，不影响别的。
 */
object Emotes {
    private val map = HashMap<String, String>()
    /** 表情面板按接口给的顺序存一份（text 带方括号 + 图），私信表情键盘直接用 */
    private var panelList: List<Pair<String, String>> = emptyList()
    @Volatile private var stamp = 0L
    /** 评论区那套表情上次拉取的时间 */
    @Volatile private var commonAt = 0L
    /** 每个直播间自己的表情包上次拉取的时间：换房间必须重拉，否则新房间的表情一直是「[xx]」 */
    private val roomAt = HashMap<Long, Long>()
    @Volatile private var running = false

    /**
     * 映射表版本号：界面读一下它，表里新登记了表情（弹幕里现捡的图）就能立刻重排，
     * 之前已经按纯文字画出来的留言不用等新消息才变成图。
     */
    val version = androidx.compose.runtime.mutableIntStateOf(0)

    private fun bump() = version.intValue++

    fun panel(): List<Pair<String, String>> = synchronized(this) { panelList }

    /** 去掉方括号、统一小写，方便用文本里的 token 直接查 */
    private fun key(raw: String): String =
        raw.trim().removePrefix("[").removeSuffix("]").trim().lowercase()

    fun urlOf(token: String): String? {
        if (token.isBlank()) return null
        val k = key(token)
        if (k.isEmpty()) return null
        synchronized(this) { map[k]?.let { if (it.isNotBlank()) return it } }
        return null
    }

    /**
     * 弹幕里自带的「这条消息用了哪个表情」：DANMU_MSG 的 info[0][13] 里就有图片地址。
     * 表情包接口没登录拉不到、或主播自定义表情接口没权限时，靠这条把 [喝彩] 这类直接补上，
     * 不然留言区只能看到一串方括号文字。
     */
    fun remember(token: String, url: String) {
        val k = key(token)
        if (k.isEmpty() || url.isBlank()) return
        val added = synchronized(this) { map.putIfAbsent(k, https(url)) == null }
        if (added) bump()
    }

    suspend fun ensure(roomId: Long = 0L) {
        val now = System.currentTimeMillis()
        val needCommon = panelList.isEmpty() || now - commonAt > 3600_000L
        // 换到另一个直播间：哪怕评论区表情还在缓存期，这个房间的专属表情也得单独拉一次
        val needRoom = roomId > 0L && !(now - (roomAt[roomId] ?: 0L) < 3600_000L)
        if (!needCommon && !needRoom) return
        if (running) return
        running = true
        try {
            // 1) 评论区表情面板（含小黄脸、tv 系列）
            if (needCommon) {
                runCatching {
                    val root = Net.json(
                        "https://api.bilibili.com/x/emote/user/panel/web?business=reply",
                        "https://www.bilibili.com/",
                    )
                    val collected = ArrayList<Pair<String, String>>()
                    root.o("data").a("packages")?.forEach { element ->
                        val pkg = element as? JsonObject ?: return@forEach
                        pkg.a("emote")?.forEach { e ->
                            val emote = e as? JsonObject ?: return@forEach
                            val name = key(emote.s("text"))
                            val url = emote.s("url").ifBlank { emote.s("gif_url") }
                            if (name.isNotEmpty() && url.isNotBlank()) {
                                synchronized(this) { map.putIfAbsent(name, https(url)) }
                                val text = emote.s("text").ifBlank { "[$name]" }
                                collected.add(text to https(url))
                            }
                        }
                    }
                    if (collected.isNotEmpty()) {
                        synchronized(this) { panelList = collected.distinctBy { it.first } }
                    }
                    commonAt = System.currentTimeMillis()
                }
            }
            // 2) 当前直播间的表情包（主播自定义那套，名字和评论区的会撞，撞了以评论区的为准）
            if (roomId > 0L) {
                runCatching {
                    val root = Net.json(
                        "https://api.live.bilibili.com/xlive/web-ucenter/v2/emoticon/GetEmoticons" +
                            "?platform=pc&room_id=$roomId",
                        "https://live.bilibili.com/$roomId",
                    )
                    root.o("data").a("data")?.forEach { element ->
                        val emote = element as? JsonObject ?: return@forEach
                        val url = emote.s("url").ifBlank { emote.s("gif_url") }
                        val names = listOf(emote.s("emoji"), emote.s("descript"), emote.s("emoticon_unique"))
                        if (url.isBlank()) return@forEach
                        names.forEach { raw ->
                            val name = key(raw)
                            if (name.isNotEmpty()) {
                                synchronized(this) { map.putIfAbsent(name, https(url)) }
                            }
                        }
                    }
                    roomAt[roomId] = System.currentTimeMillis()
                }
            }
            stamp = System.currentTimeMillis()
        } finally {
            running = false
            bump()
        }
    }

    /** 接口给的常是 //i0.hdslb.com/... 或 http://，统一补成 https */
    private fun https(url: String): String = when {
        url.startsWith("//") -> "https:$url"
        url.startsWith("http://") -> "https://" + url.removePrefix("http://")
        else -> url
    }
}
