package com.lihuan.bili.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * CDN 线路。B 站把同一条流给出多份地址（baseUrl + backupUrl），按 host 前缀区分线路。
 * 官方客户端也是这么切的；这里让用户手动钉死一条，抖音/B 站各有各的快慢，自己试最快的那条。
 */
object Cdn {

    data class Line(val key: String, val label: String)

    val lines = listOf(
        Line("", "自动（接口默认）"),
        Line("upos-sz-mirrorcos", "腾讯云 COS"),
        Line("upos-sz-mirrorali", "阿里云 OSS"),
        Line("upos-sz-mirrorhw", "华为云 OBS"),
        Line("upos-sz-mirrorbd", "百度云 BOS"),
        Line("upos-sz-mirror08c", "UPOS 08C"),
        Line("akam", "Akamai"),
        Line("cn-", "国内 B 站自建"),
        Line("ov-", "海外 B 站自建"),
    )

    var key by mutableStateOf("")
        private set

    fun load() {
        key = Prefs.str("cdn_line", "")
    }

    fun put(newKey: String) {
        key = newKey
        Prefs.put("cdn_line", newKey)
    }

    fun label(): String =
        lines.firstOrNull { it.key == key }?.label ?: "自动（接口默认）"

    /**
     * 不能用的线路：接口里混着 B 站自家的 P2P/PCDN 节点（mcdn.bilivideo.cn:8082 这类），
     * 这些地址只在官方客户端的 P2P 通道里有意义，普通 HTTP 连上去直接 ConnectException。
     * 官方客户端会把这些过滤掉直接走 upos 云厂商，这里照做——之前"视频加载失败"基本都是它。
     */
    /**
     * 第三方 PCDN 节点（edge.mountaintoys.cn:4483 这类）也拉黑：实测能连、能读几 MB，
     * 然后中途一个字节都不再给，画面就卡在缓冲上（19.90 日志 00:19:09 正是如此）。
     * 官方客户端有自己的 P2P 调度，我们没有，宁可走云厂商镜像。
     */
    private val deadMarks = listOf("mcdn.bilivideo", "-p2p", ":8082", "szbdyd", "mountaintoys", ":4483")

    private fun tier(url: String): Int = when {
        url.contains("mcdn.bilivideo", true) || url.contains(":8082") -> 3
        url.contains("upos-sz-mirror", true) || url.contains("akam", true) -> 0
        url.contains("cn-", true) || url.contains("bilivideo.com", true) -> 1
        else -> 1
    }

    fun isDead(url: String): Boolean = deadMarks.any { url.contains(it, ignoreCase = true) }

    /**
     * 把一条流的全部地址排成一个可依次重试的列表：先剔掉连不上的节点，
     * 用户钉了线路就把命中的排最前，其余留作后备（播放中某条线路挂了自动换下一条）。
     */
    fun rank(urls: List<String>): List<String> {
        val only = urls.filter { it.isNotBlank() }.distinct()
        val usable = only.filter { !isDead(it) }.ifEmpty { only }
        // 近期实测极慢的节点（读几 KB 就卡住那种）排到最后，别每次都先撞一遍
        val now = System.currentTimeMillis()
        val healthy = usable.filter { !isSlow(it, now) }.sortedBy { tier(it) }
        val slow = usable.filter { isSlow(it, now) }
        // 实测顺手的节点顶到最前（哪怕它是 cn- 自建、不是云厂商）
        val fast = healthy.filter { isFast(it) }
        val rest = healthy.filter { !isFast(it) }
        val ordered = fast + rest + slow
        if (key.isBlank()) return ordered
        return ordered.filter { it.contains(key, ignoreCase = true) } +
            ordered.filter { !it.contains(key, ignoreCase = true) }
    }

    /* ---------- 运行时"学坏线路"：谁卡过一次，短时间别再排前面 ---------- */

    private val slowUntil = java.util.Collections.synchronizedMap(HashMap<String, Long>())

    /** 上次实测跑得很顺的节点，下次优先（10 分钟内有效） */
    private var fastHost = ""
    private var fastAt = 0L

    fun markFast(url: String) {
        val host = hostKey(url)
        if (host.isBlank()) return
        fastHost = host
        fastAt = System.currentTimeMillis()
    }

    private fun isFast(url: String): Boolean =
        fastHost.isNotBlank() && System.currentTimeMillis() - fastAt < 10L * 60 * 1000 &&
            hostKey(url) == fastHost

    private fun hostKey(url: String): String =
        runCatching { android.net.Uri.parse(url).host.orEmpty() }.getOrNull().orEmpty()

    private fun isSlow(url: String, now: Long): Boolean {
        val host = hostKey(url)
        if (host.isBlank()) return false
        val until = slowUntil[host] ?: return false
        return until > now
    }

    /** 起播n 秒只下到几 KB 这种节点，10 分钟内不再优先 */
    fun markSlow(url: String, ms: Long = 10L * 60 * 1000) {
        val host = hostKey(url)
        if (host.isBlank()) return
        slowUntil[host] = System.currentTimeMillis() + ms
        DebugLog.player("线路", "标记慢节点 $host（本次几乎没下到数据）")
    }

    /** 从同一条流的多个地址里挑出命中所选线路的那一条；没命中就退回第一个。 */
    fun pick(urls: List<String>): String = rank(urls).firstOrNull().orEmpty()

    /**
     * 起播前实测一把线路：几条候选同时发一个 1KB 的 Range 请求，谁先吐数据就用谁。
     *
     * 这一步解决的就是"点进去黑着不动"：接口给的第一条经常能握手却一个字节都不给，
     * 等 ExoPlayer 自己超时要 6 秒；这里 1 秒内就能定下真能用的那条，
     * 顺便把不出数据的节点记成慢节点，后面排序自然绕开。
     * 每条候选只读 1KB，不额外吃流量。
     */
    suspend fun probe(urls: List<String>, budgetMs: Long = 1100L): String? =
        withContext(Dispatchers.IO) {
            val cands = rank(urls).filter { it.isNotBlank() }.distinct().take(4)
            if (cands.isEmpty()) return@withContext null
            if (cands.size == 1) return@withContext cands.first()
            // 排在最前的那条 10 分钟内实测跑得很顺：不用再探，直接起播，省掉这次往返
            if (isFast(cands.first())) return@withContext cands.first()
            val winner = withTimeoutOrNull(budgetMs) {
                coroutineScope {
                    val jobs = cands.map { url ->
                        async {
                            val t0 = System.currentTimeMillis()
                            val ok = runCatching {
                                val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
                                try {
                                    c.connectTimeout = 700
                                    c.readTimeout = 900
                                    c.instanceFollowRedirects = true
                                    c.setRequestProperty("User-Agent", com.lihuan.bili.player.PlayerHolder.UA)
                                    c.setRequestProperty("Referer", "https://www.bilibili.com/")
                                    c.setRequestProperty("Range", "bytes=0-1023")
                                    c.connect()
                                    val buf = ByteArray(512)
                                    c.inputStream.read(buf) > 0
                                } finally {
                                    runCatching { c.disconnect() }
                                }
                            }.getOrDefault(false)
                            val cost = System.currentTimeMillis() - t0
                            if (ok) {
                                markFast(url)
                                DebugLog.player("线路", "探测通过 ${hostKey(url)} ${cost}ms")
                                url
                            } else {
                                markSlow(url, 30L * 60 * 1000)
                                null
                            }
                        }
                    }
                    // 谁先成功就用谁
                    var best: String? = null
                    for (j in jobs) {
                        val r = j.await()
                        if (r != null && best == null) {
                            best = r
                            // 有一个通了就不再等其它的（其余请求随作用域取消）
                            jobs.forEach { if (it !== j) runCatching { it.cancel() } }
                        }
                    }
                    best
                }
            }
            winner
        }
}
