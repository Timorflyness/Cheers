package com.lihuan.bili.data

import android.content.Context

/**
 * ★ 25.63.78：抖新的「不感兴趣」。
 *
 * 抖音推荐是按「账号 + 兴趣标签」喂的，我们自己维护一份本机黑名单：
 *   - uids：作者 sec_uid（同一个 UP 主不再推）
 *   - ids ：那一条视频本身
 *   - words：从标题/话题里抽出来的「类似」判定词（同题材不再推）
 *
 * 命中任意一条就不往推荐流里塞。列表是纯本机的，退出 App 也记得，
 * 用户想恢复就在同一面板点「恢复不感兴趣设置」清空。
 */
object Dy2Dislike {
    private const val SP = "dy2_dislike"
    private const val K_UID = "uids"
    private const val K_ID = "ids"
    private const val K_WORD = "words"
    private const val K_ON = "on"

    /** 作者名兜底前缀：接口偶尔不给 sec_uid，就按名字挡 */
    private const val NAME = "n:"

    private const val MAX_UID = 400
    private const val MAX_ID = 600
    private const val MAX_WORD = 300

    private fun sp(c: Context) = c.getSharedPreferences(SP, Context.MODE_PRIVATE)

    fun on(c: Context): Boolean = sp(c).getBoolean(K_ON, true)

    fun setOn(c: Context, v: Boolean) {
        sp(c).edit().putBoolean(K_ON, v).apply()
    }

    fun uids(c: Context): Set<String> = sp(c).getStringSet(K_UID, emptySet()).orEmpty()

    fun ids(c: Context): Set<String> = sp(c).getStringSet(K_ID, emptySet()).orEmpty()

    fun words(c: Context): Set<String> = sp(c).getStringSet(K_WORD, emptySet()).orEmpty()

    fun total(c: Context): Int = uids(c).size + ids(c).size

    fun clear(c: Context) {
        sp(c).edit().clear().apply()
    }

    /** 从标题里抽「类似」判定词：话题标签 + 4 字以上的连续中文片段（最多 5 个） */
    fun wordsOf(title: String): List<String> {
        if (title.isBlank()) return emptyList()
        val out = ArrayList<String>()
        // 话题：#xxx
        Regex("#([^#\\s\\[\\]【】]{3,14})").findAll(title).forEach {
            val w = it.groupValues[1].trim()
            if (w.length >= 3 && out.size < 2) out.add(w)
        }
        // 标题正文：按标点/空格切开，只留 4~14 个字的片段，太短太泛（「这个」「什么」）不算
        val body = title.replace(Regex("#[^#\\s\\[\\]【】]+"), " ")
        val chunks = body
            .split(Regex("[\\s，,。.、！!？?：:；;（）()\\[\\]【】「」《》\\-—_/\\\\|~·…\"“”‘’]+"))
            .map { it.trim() }
            .filter { it.length in 4..14 }
            .filterNot { w ->
                listOf("什么", "为什么", "怎么", "这个", "那个", "我们", "你们", "他们", "自己", "现在")
                    .any { w.startsWith(it) }
            }
        for (w in chunks) {
            if (out.size >= 5) break
            if (out.none { it == w }) out.add(w)
        }
        return out
    }

    /** 这一条要不要挡掉 */
    fun hit(c: Context, p: DouyinApi.Post): Boolean {
        if (!on(c)) return false
        if (p.id.isNotBlank() && sp(c).getStringSet(K_ID, emptySet()).orEmpty().contains(p.id)) return true
        val us = sp(c).getStringSet(K_UID, emptySet()).orEmpty()
        if (p.secUid.isNotBlank() && us.contains(p.secUid)) return true
        if (p.author.isNotBlank() && us.contains(NAME + p.author)) return true
        val ws = sp(c).getStringSet(K_WORD, emptySet()).orEmpty()
        if (ws.isEmpty() || p.title.isBlank()) return false
        return ws.any { w -> w.length >= 3 && p.title.contains(w) }
    }

    /** 过滤整批：拉回来先过一遍，别让挡掉的条目进页面（进过再删会跳帧） */
    fun apply(c: Context, list: List<DouyinApi.Post>): List<DouyinApi.Post> {
        if (list.isEmpty() || !on(c)) return list
        val us = uids(c)
        val vid = ids(c)
        val ws = words(c)
        if (us.isEmpty() && vid.isEmpty() && ws.isEmpty()) return list
        return list.filterNot { p ->
            (p.id.isNotBlank() && vid.contains(p.id)) ||
                (p.secUid.isNotBlank() && us.contains(p.secUid)) ||
                (p.author.isNotBlank() && us.contains(NAME + p.author)) ||
                (ws.isNotEmpty() && p.title.isNotBlank() &&
                    ws.any { it.length >= 3 && p.title.contains(it) })
        }
    }

    /**
     * 记一条「不感兴趣」：作者 + 这一条 + 标题里的类似词。
     * 只写本机，不上报抖音 —— 我们的写接口签名过不了，硬发只会被风控。
     */
    fun add(c: Context, p: DouyinApi.Post) {
        val e = sp(c).edit()
        if (p.secUid.isNotBlank() || p.author.isNotBlank()) {
            val cur = uids(c).toMutableSet()
            if (p.secUid.isNotBlank()) cur.add(p.secUid)
            if (p.secUid.isBlank() && p.author.isNotBlank()) cur.add(NAME + p.author)
            val keep = if (cur.size <= MAX_UID) cur else cur.toList().takeLast(MAX_UID).toSet()
            e.putStringSet(K_UID, keep)
        }
        if (p.id.isNotBlank()) {
            val cur = ids(c).toMutableSet()
            cur.add(p.id)
            val keep = if (cur.size <= MAX_ID) cur else cur.toList().takeLast(MAX_ID).toSet()
            e.putStringSet(K_ID, keep)
        }
        val ws = wordsOf(p.title)
        if (ws.isNotEmpty()) {
            val cur = words(c).toMutableSet()
            cur.addAll(ws)
            val keep = if (cur.size <= MAX_WORD) cur else cur.toList().takeLast(MAX_WORD).toSet()
            e.putStringSet(K_WORD, keep)
        }
        e.apply()
        DebugLog.log(
            "DYAPI",
            "不感兴趣 记录 author=${p.author} secUid=${p.secUid.take(8)} id=${p.id} 词=${ws.joinToString("|")}",
        )
    }
}
