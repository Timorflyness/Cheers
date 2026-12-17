package com.lihuan.bili.data

/**
 * 剪贴板去重：同一条链接只自动跳一次，重启 App 也不重复跳。
 *
 * 23.40 只把「上一次处理过的文本」记在内存里 —— 每次冷启动都是新进程，
 * 剪贴板里那条链接照样把视频再弹一遍（用户原话：没必要每次进软件都再播放一遍）。
 * 现在这条指纹落进 Prefs，跨进程也认得出：同一条内容只跳一次，复制了新的才会再跳。
 */
object ClipGate {
    private const val KEY = "clip_last"

    /** 只记长度 + 哈希，别把整段分享文案塞进 Prefs */
    private fun mark(text: String): String {
        val t = text.trim()
        return t.length.toString() + ":" + t.hashCode().toString()
    }

    fun seen(text: String): Boolean {
        val now = mark(text)
        val old = runCatching { Prefs.str(KEY, "") }.getOrDefault("")
        if (old == now) return true
        runCatching { Prefs.put(KEY, now) }
        return false
    }
}
