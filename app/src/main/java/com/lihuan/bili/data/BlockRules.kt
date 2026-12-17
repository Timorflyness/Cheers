package com.lihuan.bili.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/**
 * 自定义屏蔽：关键词 / 精准词 / 多词同时命中 / 正则，可选作用范围。
 *
 * 规则一行一条，写法：
 *  - `词`            包含即命中（不区分大小写）
 *  - `=词`           精准：整段文字完全等于这个词才算命中
 *  - `词1+词2`       同时包含：两个词都出现在同一段文字里才命中
 *  - `regex:正则`    正则（老的 `/正则/` 写法照样认）
 *  - `#t|词` `#tc|词` `#d|词` 开头的范围前缀：t=视频标题、c=评论正文、d=弹幕内容；
 *    不写前缀等于三个范围都管（老规则迁移过来行为不变）
 *
 * 和弹幕屏蔽词分开管：这里管的是「这条内容要不要出现」，
 * 收藏、历史、自己点进去的页面不受影响——那些是你主动找的内容，不能凭空消失。
 */
object BlockRules {
    /** 作用范围位掩码 */
    const val SCOPE_TITLE = 1
    const val SCOPE_COMMENT = 2
    const val SCOPE_DANMAKU = 4
    const val SCOPE_ALL = SCOPE_TITLE or SCOPE_COMMENT or SCOPE_DANMAKU

    private const val KEY_WORDS = "block_words"

    /** 规则改过就给个新号：界面拿它当 remember 的 key，改完立刻重算，不用重启 */
    var version by mutableIntStateOf(0)
        private set

    private var cachedRaw: String? = null
    private var cachedRules: List<Rule> = emptyList()

    private const val KIND_CONTAINS = 0
    private const val KIND_EXACT = 1
    private const val KIND_ALL = 2
    private const val KIND_REGEX = 3

    private data class Rule(
        val raw: String,
        val scopes: Int,
        val kind: Int,
        val word: String,
        val parts: List<String>,
        val regex: Regex?,
    )

    fun rawWords(): String = Prefs.str(KEY_WORDS)

    fun setWords(text: String) {
        Prefs.put(KEY_WORDS, text.trim())
        cachedRaw = null
        cachedRules = emptyList()
        version++
    }

    /** 追加若干条新规则，已经存在的原样跳过；返回真正加进去的条数 */
    fun addRules(lines: List<String>): Int {
        val old = rawWords().split('\n').map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
        var added = 0
        lines.map { it.trim() }.filter { it.isNotEmpty() }.forEach { line ->
            if (old.none { it.equals(line, ignoreCase = true) }) {
                old += line
                added++
            }
        }
        if (added > 0) setWords(old.joinToString("\n"))
        return added
    }

    fun wordCount(): Int = parsed().size

    /** 范围前缀：`#tc|` 这种，返回 (范围掩码, 去掉前缀后的正文) */
    private fun splitScope(line0: String): Pair<Int, String> {
        if (!line0.startsWith("#")) return SCOPE_ALL to line0
        val bar = line0.indexOf('|')
        if (bar < 2 || bar > 4) return SCOPE_ALL to line0
        val mask = line0.substring(1, bar).lowercase()
        var scopes = 0
        if ('t' in mask) scopes = scopes or SCOPE_TITLE
        if ('c' in mask) scopes = scopes or SCOPE_COMMENT
        if ('d' in mask) scopes = scopes or SCOPE_DANMAKU
        if (scopes == 0) return SCOPE_ALL to line0
        return scopes to line0.substring(bar + 1).trim()
    }

    private fun parseLine(line0: String): Rule? {
        var line = line0.trim()
        if (line.isEmpty()) return null
        val (scopes, body) = splitScope(line)
        line = body
        if (line.isEmpty()) return null
        // 正则：新写法 regex:xxx，老写法 /xxx/
        if (line.startsWith("regex:", ignoreCase = true) && line.length > 6) {
            val bodyRe = line.substring(6).trim()
            val re = runCatching { Regex(bodyRe, RegexOption.IGNORE_CASE) }.getOrNull()
            if (re != null) return Rule(line0, scopes, KIND_REGEX, bodyRe, emptyList(), re)
        }
        if (line.length > 2 && line.startsWith("/") && line.endsWith("/")) {
            val bodyRe = line.substring(1, line.length - 1)
            val re = runCatching { Regex(bodyRe, RegexOption.IGNORE_CASE) }.getOrNull()
            return Rule(line0, scopes, KIND_REGEX, bodyRe, emptyList(), re)
        }
        if (line.startsWith("=")) {
            val w = line.substring(1).trim()
            if (w.isEmpty()) return null
            return Rule(line0, scopes, KIND_EXACT, w, emptyList(), null)
        }
        if (line.contains("+")) {
            val parts = line.split("+").map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.size > 1) return Rule(line0, scopes, KIND_ALL, line, parts, null)
        }
        return Rule(line0, scopes, KIND_CONTAINS, line, emptyList(), null)
    }

    private fun parsed(): List<Rule> {
        val raw = Prefs.str(KEY_WORDS)
        synchronized(this) {
            if (raw == cachedRaw) return cachedRules
            val rules = raw.split('\n')
                .map { parseLine(it) }
                .filterNotNull()
            cachedRaw = raw
            cachedRules = rules
            return rules
        }
    }

    private fun hit(rule: Rule, text: String): Boolean = when (rule.kind) {
        KIND_REGEX -> runCatching { rule.regex?.containsMatchIn(text) == true }.getOrDefault(false)
        KIND_EXACT -> text.trim().equals(rule.word, ignoreCase = true)
        KIND_ALL -> rule.parts.all { text.contains(it, ignoreCase = true) }
        else -> text.contains(rule.word, ignoreCase = true)
    }

    /** 这段文字在指定范围里是否命中屏蔽规则 */
    fun matches(text: String, scope: Int = SCOPE_TITLE): Boolean {
        if (text.isBlank()) return false
        for (rule in parsed()) {
            if (rule.scopes and scope == 0) continue
            if (hit(rule, text)) return true
        }
        return false
    }

    /** 命中标题、UP 名或拉黑名单。 */
    fun blocked(title: String, upName: String, upMid: Long, bvid: String, aid: Long): Boolean {
        if (upMid > 0L && upMid in FeedHide.upIds()) return true
        val key = when {
            bvid.isNotBlank() -> bvid
            aid > 0L -> "a$aid"
            else -> ""
        }
        if (key.isNotEmpty() && key in FeedHide.videoKeys()) return true
        if (parsed().isEmpty()) return false
        return matches(title, SCOPE_TITLE) || matches(upName, SCOPE_TITLE)
    }

    fun blocked(item: VideoItem): Boolean =
        blocked(item.title, item.upName, item.upMid, item.bvid, item.aid)

    /**
     * 列表级过滤：名字和视频 key 只取一次，别每条视频都去读一遍本地存储。
     */
    fun filter(items: List<VideoItem>): List<VideoItem> {
        val rules = parsed()
        val ups = FeedHide.upIds()
        val videos = FeedHide.videoKeys()
        if (rules.isEmpty() && ups.isEmpty() && videos.isEmpty()) return items
        return items.filterNot { item ->
            (item.upMid > 0L && item.upMid in ups) ||
                (item.bvid.isNotBlank() && item.bvid in videos) ||
                (item.aid > 0L && "a${item.aid}" in videos) ||
                hitAny(rules, item.title, SCOPE_TITLE) ||
                hitAny(rules, item.upName, SCOPE_TITLE)
        }
    }

    private fun hitAny(rules: List<Rule>, text: String, scope: Int): Boolean {
        if (text.isBlank()) return false
        for (rule in rules) {
            if (rule.scopes and scope == 0) continue
            if (hit(rule, text)) return true
        }
        return false
    }
}
