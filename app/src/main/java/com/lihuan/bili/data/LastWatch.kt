package com.lihuan.bili.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/**
 * 首页「继续观看」：最近几条没看完的视频。
 * 优先用站内观看历史里「看到一半」的记录，本地退出播放页时也会写一条；
 * 看完（进度 > 95%）、超过 7 天、或者被「今天别推这条」藏起来的不出现。
 */
object LastWatch {
    data class Entry(
        val bvid: String = "",
        val title: String = "",
        val cover: String = "",
        val upName: String = "",
        val positionMs: Long = 0L,
        val durationMs: Long = 0L,
        val time: Long = 0L,
        /** 多P视频：看的是哪一 P（观看历史里带的 cid），续播要靠它定位 */
        val cid: Long = 0L,
        /** 多P合集的第几 P（从 1 起）；0 = 不知道 / 单 P */
        val page: Int = 0,
    )

    /** 首页最多铺几条：横着滑能翻到后面几条 */
    private const val KEEP = 5

    /** 「今天别推这条」藏多久 */
    private const val HIDE_MS = 24L * 3600 * 1000

    /** 全部记录（含被藏起来的），顺序 = 最近看的在前 */
    var list by mutableStateOf<List<Entry>>(emptyList())
        private set

    /** bvid -> 藏到什么时候（毫秒时间戳） */
    var hidden by mutableStateOf<Map<String, Long>>(emptyMap())
        private set

    /** 老调用点只看最前面这一条 */
    val entry: Entry? get() = list.firstOrNull { !isHidden(it.bvid) }

    /** 首页那块真正要铺的：去掉「今天别推这条」的 */
    val visible: List<Entry> get() = list.filter { !isHidden(it.bvid) }

    fun isHidden(bvid: String): Boolean {
        val until = hidden[bvid] ?: return false
        return until > System.currentTimeMillis()
    }

    /** 点 ×：这条今天先别推，明天自己回来，后面那几条顶上来 */
    fun hideToday(bvid: String) {
        if (bvid.isBlank()) return
        hidden = hidden + (bvid to System.currentTimeMillis() + HIDE_MS)
        persistHidden()
    }

    /** 误点了 × 想要回来：撤销当天的隐藏，卡片立刻回原位 */
    fun unhide(bvid: String) {
        if (bvid.isBlank()) return
        if (hidden.containsKey(bvid)) {
            hidden = hidden - bvid
            persistHidden()
        }
    }

    fun load() {
        hidden = readHidden()
        list = runCatching {
            val raw = Prefs.str("last_watch_list", "")
            val out = ArrayList<Entry>(KEEP)
            if (raw.isNotBlank()) {
                val array = org.json.JSONArray(raw)
                for (i in 0 until array.length()) {
                    val o = array.optJSONObject(i) ?: continue
                    val e = readEntry(o)
                    if (e.bvid.isNotBlank()) out.add(e)
                }
            } else {
                // 老版本只存了一条，直接迁过来
                val one = Prefs.str("last_watch", "")
                if (one.isNotBlank()) {
                    runCatching { readEntry(JSONObject(one)) }.getOrNull()?.let { out.add(it) }
                }
            }
            out.take(KEEP)
        }.getOrDefault(emptyList())
    }

    private fun readEntry(o: JSONObject) = Entry(
        bvid = o.optString("bvid"),
        title = o.optString("title"),
        cover = o.optString("cover"),
        upName = o.optString("upName"),
        positionMs = o.optLong("positionMs"),
        durationMs = o.optLong("durationMs"),
        time = o.optLong("time"),
        cid = o.optLong("cid"),
        page = o.optInt("page"),
    )

    fun save(
        bvid: String,
        title: String,
        cover: String,
        upName: String,
        positionMs: Long,
        durationMs: Long,
        cid: Long = 0L,
        page: Int = 0,
    ) {
        if (bvid.isBlank() || positionMs < 5000L || durationMs <= 0L) return
        val item = Entry(
            bvid = bvid,
            title = title,
            cover = cover,
            upName = upName,
            positionMs = positionMs,
            durationMs = durationMs,
            time = System.currentTimeMillis(),
            cid = cid,
            page = page,
        )
        if (!usable(item)) {
            // 这一条已经看完了：从列表里摘掉，别让它继续占着位置
            if (list.any { it.bvid == bvid }) {
                list = list.filter { it.bvid != bvid }
                persistList()
            }
            return
        }
        list = (listOf(item) + list.filter { it.bvid != bvid }).take(KEEP)
        persistList()
    }

    /**
     * 从站内观看历史刷新：一次把最近几条「看到一半」的都拿回来，
     * 本地进度更新的那份优先（服务端的可能还停在几秒前）。
     */
    suspend fun refreshFromHistory() {
        if (!Session.isLogin) return
        val hist = runCatching { BiliApi.history() }.getOrDefault(emptyList())
        val now = System.currentTimeMillis()
        val candidates = hist.asSequence()
            .filter { v ->
                if (v.bvid.isBlank() || v.durationSec <= 0 || v.pubDate <= 0L) return@filter false
                val age = now - v.pubDate * 1000
                if (age !in 0..(7L * 24 * 3600 * 1000)) return@filter false
                val total = v.durationSec.toLong() * 1000L
                // 看了 5 秒以上、又没到 95%，才算「没看完」（views 是秒，不是毫秒）
                v.views > 5L && v.views * 1000L < total * 95 / 100
            }
            .map { v ->
                Entry(
                    bvid = v.bvid,
                    title = v.title,
                    cover = v.cover,
                    upName = v.upName,
                    positionMs = v.views * 1000L,
                    durationMs = v.durationSec.toLong() * 1000L,
                    time = v.pubDate * 1000,
                    cid = v.cid,
                    page = v.page,
                )
            }
            .filter { usable(it) }
            .toList()
        if (candidates.isEmpty()) return

        val local = list
        val out = ArrayList<Entry>(KEEP)
        for (c in candidates) {
            if (out.size >= KEEP) break
            val l = local.firstOrNull { it.bvid == c.bvid }
            out.add(
                if (l == null) {
                    c
                } else {
                    // 同一条视频：本地的进度是刚刚在 App 里看到的，比历史接口的准
                    l.copy(
                        title = l.title.ifBlank { c.title },
                        cover = l.cover.ifBlank { c.cover },
                        upName = l.upName.ifBlank { c.upName },
                        cid = l.cid.takeIf { it > 0L } ?: c.cid,
                        page = l.page.takeIf { it > 0 } ?: c.page,
                    )
                }
            )
        }
        // 会话里刚看过、历史接口还没同步到的，接在后面
        for (l in local) {
            if (out.size >= KEEP) break
            if (out.none { it.bvid == l.bvid } && usable(l)) out.add(l)
        }
        if (out == list) return
        list = out
        persistList()
    }

    private fun persistList() {
        runCatching {
            val array = JSONArray()
            for (e in list) {
                array.put(
                    JSONObject().apply {
                        put("bvid", e.bvid)
                        put("title", e.title)
                        put("cover", e.cover)
                        put("upName", e.upName)
                        put("positionMs", e.positionMs)
                        put("durationMs", e.durationMs)
                        put("time", e.time)
                        put("cid", e.cid)
                        put("page", e.page)
                    }
                )
            }
            Prefs.put("last_watch_list", array.toString())
            // 老字段一起维护，降级回旧版本还能用
            Prefs.put("last_watch", list.firstOrNull()?.let { e ->
                JSONObject().apply {
                    put("bvid", e.bvid)
                    put("title", e.title)
                    put("cover", e.cover)
                    put("upName", e.upName)
                    put("positionMs", e.positionMs)
                    put("durationMs", e.durationMs)
                    put("time", e.time)
                    put("cid", e.cid)
                }.toString()
            } ?: "")
        }
    }

    private fun persistHidden() {
        runCatching {
            val o = JSONObject()
            val now = System.currentTimeMillis()
            for ((k, v) in hidden) if (v > now) o.put(k, v)
            Prefs.put("watch_hidden", o.toString())
        }
    }

    private fun readHidden(): Map<String, Long> = runCatching {
        val s = Prefs.str("watch_hidden", "")
        if (s.isBlank()) return@runCatching emptyMap<String, Long>()
        val o = JSONObject(s)
        val now = System.currentTimeMillis()
        val out = HashMap<String, Long>()
        val keys = o.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val t = o.optLong(k, 0L)
            if (t > now) out[k] = t
        }
        out
    }.getOrDefault(emptyMap())

    fun clear() {
        list = emptyList()
        persistList()
    }

    private fun usable(item: Entry): Boolean {
        if (item.durationMs <= 0L) return false
        if (item.positionMs <= 5000L) return false
        // 看到 95% 以上就当看完了，不再冒「继续观看」
        if (item.positionMs >= item.durationMs * 0.95) return false
        val age = System.currentTimeMillis() - item.time
        return age in 0..(7L * 24 * 3600 * 1000)
    }
}
