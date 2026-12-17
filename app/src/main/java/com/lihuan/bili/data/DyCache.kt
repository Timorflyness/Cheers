package com.lihuan.bili.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 抖音各入口的本机缓存：评论、楼中楼、UP 空间作品、搜索到的人。
 *
 * 要的效果是「第一次可以慢，第二次进来立刻就有」：
 *  - 命中缓存 → 直接把上次那批摆上屏，一次网络都不发；
 *  - 缓存过期或没有 → 才走接口，拿到就立刻存盘。
 *
 * 存的是文件（cacheDir/dycache），不是 SharedPreferences —— 一条视频的评论能有几百条，
 * 塞进 prefs 会把整个配置文件撑大、每次读写都卡。文件按 key 的 md5 命名，超过 120 个
 * 就按最旧的删，磁盘占用有上限。
 */
object DyCache {

    /** 各类内容的保鲜期：过了这个时间才允许重新问接口 */
    const val TTL_COMMENTS = 6 * 60 * 60 * 1000L
    const val TTL_REPLIES = 12 * 60 * 60 * 1000L
    const val TTL_SPACE = 12 * 60 * 60 * 1000L
    const val TTL_USERS = 24 * 60 * 60 * 1000L

    /**
     * 「我的」收藏 / 点赞 / 作品是账号自己的列表快照，风控（Argus 403）或断网时
     * 必须能长期兜底展示，不能 12 小时就过期成空屏。退出登录会主动清 key。
     */
    const val TTL_MINE = 30L * 24 * 60 * 60 * 1000L

    private const val MAX_FILES = 120

    private class Entry(val at: Long, val body: String)

    private val mem = java.util.concurrent.ConcurrentHashMap<String, Entry>()

    private fun dir(): File? {
        val ctx = runCatching { com.lihuan.bili.player.PlayerHolder.appContext }.getOrNull() ?: return null
        return runCatching {
            File(ctx.cacheDir, "dycache").also { if (!it.exists()) it.mkdirs() }
        }.getOrNull()
    }

    private fun fileOf(key: String): File? {
        val d = dir() ?: return null
        val md = java.security.MessageDigest.getInstance("MD5").digest(key.toByteArray())
        val hex = md.joinToString("") { "%02x".format(it) }
        return File(d, "$hex.json")
    }

    private fun read(key: String, ttl: Long): String? {
        mem[key]?.let { if (System.currentTimeMillis() - it.at <= ttl) return it.body }
        val f = fileOf(key) ?: return null
        val raw = runCatching { if (f.exists()) f.readText() else null }.getOrNull() ?: return null
        val o = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val at = o.optLong("at")
        val body = o.optString("b")
        if (body.isBlank()) return null
        mem[key] = Entry(at, body)
        // 过期的也先给出去（让界面立刻有东西），调用方自己看 fresh 决定要不要再刷
        return body
    }

    /** 这份缓存还在保鲜期内吗（在期内就一次网络都不用发） */
    fun fresh(key: String, ttl: Long): Boolean {
        val e = mem[key] ?: run {
            val f = fileOf(key) ?: return false
            val raw = runCatching { if (f.exists()) f.readText() else null }.getOrNull() ?: return false
            val o = runCatching { JSONObject(raw) }.getOrNull() ?: return false
            Entry(o.optLong("at"), o.optString("b")).also { mem[key] = it }
        }
        return e.body.isNotBlank() && System.currentTimeMillis() - e.at <= ttl
    }

    private fun write(key: String, body: String) {
        if (body.isBlank()) return
        val at = System.currentTimeMillis()
        mem[key] = Entry(at, body)
        val f = fileOf(key) ?: return
        runCatching {
            f.writeText(JSONObject().put("at", at).put("b", body).toString())
            val d = f.parentFile ?: return@runCatching
            val all = d.listFiles()?.sortedBy { it.lastModified() } ?: return@runCatching
            if (all.size > MAX_FILES) all.take(all.size - MAX_FILES).forEach { it.delete() }
        }
        DebugLog.log("DYCACHE", "存盘 $key 字节=${body.length}")
    }

    // ---------------- Post ----------------

    private fun postJson(p: DouyinApi.Post): JSONObject = JSONObject().apply {
        put("id", p.id); put("t", p.title); put("c", p.cover); put("p", p.play)
        put("pl", JSONArray(p.playList))
        put("a", p.author); put("av", p.authorAvatar)
        p.followed?.let { put("f", it) }
        put("l", p.likes); put("cm", p.comments); put("co", p.collects)
        put("s", p.secUid); put("fw", p.followers); put("fg", p.following); put("n", p.awemeCount)
        // ★ 发布时间必须一起存盘：否则「我的」列表缓存读回来 createTime=0，日期就没了
        put("ct", p.createTime)
        // ★ 25.63.24：清晰度档位 + 宽高也必须存盘。
        //   以前缓存里没有这两样，进分区先铺出来的那批「缓存片」qualities 全空 →
        //   更多面板里永远只有「自动」。存下来后缓存片也能切 1080p / 720p。
        if (p.qualities.isNotEmpty()) {
            put("q", JSONArray().apply {
                p.qualities.forEach { (name, url) -> put(JSONArray().put(name).put(url)) }
            })
        }
        put("w", p.width); put("h", p.height)
        put("dur", p.durationMs)
        put("al", p.authorLikes); put("ip", p.ip)
    }

    private fun postOf(o: JSONObject): DouyinApi.Post = DouyinApi.Post(
        id = o.optString("id"),
        title = o.optString("t"),
        cover = o.optString("c"),
        play = o.optString("p"),
        playList = o.optJSONArray("pl")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList(),
        author = o.optString("a"),
        authorAvatar = o.optString("av"),
        followed = if (o.has("f")) o.optBoolean("f") else null,
        likes = o.optString("l"),
        comments = o.optString("cm"),
        collects = o.optString("co"),
        secUid = o.optString("s"),
        followers = o.optString("fw"),
        following = o.optString("fg"),
        awemeCount = o.optString("n"),
        createTime = o.optLong("ct", 0L),
        qualities = o.optJSONArray("q")?.let { a ->
            (0 until a.length()).mapNotNull { i ->
                val pair = a.optJSONArray(i) ?: return@mapNotNull null
                val n = pair.optString(0); val u = pair.optString(1)
                if (n.isBlank() || u.isBlank()) null else n to u
            }
        } ?: emptyList(),
        width = o.optInt("w", 0),
        durationMs = o.optLong("dur", 0L),
        height = o.optInt("h", 0),
        authorLikes = o.optString("al"),
        ip = o.optString("ip"),
    )

    fun posts(key: String, ttl: Long = TTL_SPACE): List<DouyinApi.Post>? {
        val raw = read(key, Long.MAX_VALUE) ?: return null
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return null
        val out = (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let { runCatching { postOf(it) }.getOrNull() }
        }
        return out.ifEmpty { null }
    }

    fun putPosts(key: String, list: List<DouyinApi.Post>) {
        if (list.isEmpty()) return
        write(key, JSONArray().apply { list.take(300).forEach { put(postJson(it)) } }.toString())
    }

    /** 退出登录时删掉某一份本机缓存（内存索引 + 磁盘文件一起删） */
    fun remove(key: String) {
        mem.remove(key)
        runCatching { fileOf(key)?.takeIf { it.exists() }?.delete() }
    }

    // ---------------- Comment ----------------

    private fun commentJson(c: DouyinApi.Comment): JSONObject = JSONObject().apply {
        put("id", c.id); put("u", c.user); put("av", c.avatar); put("tx", c.text); put("l", c.likes)
        put("im", c.image); put("iw", c.imgW); put("ih", c.imgH)
        put("rc", c.replyCount); put("ca", c.createdAt); put("rt", c.replyTo)
        if (c.emotes.isNotEmpty()) {
            put("em", JSONArray().apply {
                c.emotes.forEach {
                    put(JSONObject().put("s", it.start).put("e", it.end).put("n", it.name).put("u", it.url))
                }
            })
        }
        if (c.replies.isNotEmpty()) {
            put("rp", JSONArray().apply { c.replies.forEach { put(commentJson(it)) } })
        }
    }

    private fun commentOf(o: JSONObject): DouyinApi.Comment = DouyinApi.Comment(
        id = o.optString("id"),
        user = o.optString("u"),
        avatar = o.optString("av"),
        text = o.optString("tx"),
        likes = o.optString("l"),
        image = o.optString("im"),
        imgW = o.optInt("iw"),
        imgH = o.optInt("ih"),
        emotes = o.optJSONArray("em")?.let { a ->
            (0 until a.length()).mapNotNull { i ->
                a.optJSONObject(i)?.let {
                    DouyinApi.Emote(it.optInt("s"), it.optInt("e"), it.optString("n"), it.optString("u"))
                }
            }
        } ?: emptyList(),
        replyCount = o.optInt("rc"),
        replies = o.optJSONArray("rp")?.let { a ->
            (0 until a.length()).mapNotNull { i ->
                a.optJSONObject(i)?.let { runCatching { commentOf(it) }.getOrNull() }
            }
        } ?: emptyList(),
        createdAt = o.optLong("ca"),
        replyTo = o.optString("rt"),
    )

    class Comments(
        val list: List<DouyinApi.Comment>,
        val cursor: Int,
        val hasMore: Boolean,
    )

    fun comments(key: String): Comments? {
        val raw = read(key, Long.MAX_VALUE) ?: return null
        val o = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val arr = o.optJSONArray("l") ?: return null
        val list = (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let { runCatching { commentOf(it) }.getOrNull() }
        }
        if (list.isEmpty()) return null
        return Comments(list, o.optInt("c"), o.optBoolean("m"))
    }

    fun putComments(key: String, list: List<DouyinApi.Comment>, cursor: Int, hasMore: Boolean) {
        if (list.isEmpty()) return
        val o = JSONObject().put("c", cursor).put("m", hasMore)
            .put("l", JSONArray().apply { list.take(400).forEach { put(commentJson(it)) } })
        write(key, o.toString())
    }

    /** 单条评论的楼中楼 */
    fun replies(key: String): List<DouyinApi.Comment>? {
        val raw = read(key, Long.MAX_VALUE) ?: return null
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return null
        val out = (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let { runCatching { commentOf(it) }.getOrNull() }
        }
        return out.ifEmpty { null }
    }

    fun putReplies(key: String, list: List<DouyinApi.Comment>) {
        if (list.isEmpty()) return
        write(key, JSONArray().apply { list.forEach { put(commentJson(it)) } }.toString())
    }

    // ---------------- DyUser ----------------

    fun users(key: String): List<DouyinApi.DyUser>? {
        val raw = read(key, Long.MAX_VALUE) ?: return null
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return null
        val out = (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let {
                DouyinApi.DyUser(
                    name = it.optString("n"),
                    avatar = it.optString("a"),
                    fans = it.optString("f"),
                    douyinId = it.optString("d"),
                    secUid = it.optString("s"),
                )
            }
        }.filter { it.secUid.isNotBlank() }
        return out.ifEmpty { null }
    }

    fun putUsers(key: String, list: List<DouyinApi.DyUser>) {
        if (list.isEmpty()) return
        write(
            key,
            JSONArray().apply {
                list.forEach {
                    put(
                        JSONObject().put("n", it.name).put("a", it.avatar).put("f", it.fans)
                            .put("d", it.douyinId).put("s", it.secUid)
                    )
                }
            }.toString()
        )
    }

    // ---------------- key 约定 ----------------

    /**
     * ★ 25.63.29：本机「我刚发的评论」暂存。
     * 抖音服务端 comment/list 偶尔滞后（官方 App 里能查到，但网页接口第一页还没它），
     * 以前重开评论区只按服务端列表覆盖，自己刚发的那条就“消失”了。
     * 发成功后本地记一份（cid + 正文 + 时间），打开评论区时和服务端列表合并显示；
     * 一旦服务端列表里出现了同一个 cid，就自动摘掉这条暂存。
     */
    private fun kMine(awemeId: String) = "mycm:$awemeId"

    fun myComments(awemeId: String): List<Pair<String, DouyinApi.Comment>> {
        val raw = read(kMine(awemeId), Long.MAX_VALUE) ?: return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = ArrayList<Pair<String, DouyinApi.Comment>>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val c = o.optJSONObject("c")?.let { runCatching { commentOf(it) }.getOrNull() } ?: continue
            out.add(o.optString("p") to c)
        }
        return out
    }

    fun putMyComment(awemeId: String, parentCid: String, c: DouyinApi.Comment) {
        if (awemeId.isBlank() || c.id.isBlank()) return
        val cur = myComments(awemeId).filter { it.second.id != c.id }.toMutableList()
        cur.add(0, parentCid to c)
        write(
            kMine(awemeId),
            JSONArray().apply {
                cur.take(30).forEach { (p, cm) ->
                    put(JSONObject().put("p", p).put("c", commentJson(cm)))
                }
            }.toString(),
        )
    }

    fun removeMyComment(awemeId: String, cid: String) {
        if (cid.isBlank()) return
        val cur = myComments(awemeId)
        if (cur.none { it.second.id == cid }) return
        val left = cur.filter { it.second.id != cid }
        if (left.isEmpty()) {
            runCatching { fileOf(kMine(awemeId))?.delete() }
            mem.remove(kMine(awemeId))
            return
        }
        write(
            kMine(awemeId),
            JSONArray().apply {
                left.forEach { (p, cm) ->
                    put(JSONObject().put("p", p).put("c", commentJson(cm)))
                }
            }.toString(),
        )
    }

    fun kComments(awemeId: String, sort: Int) = "cm:${awemeId}:$sort"
    // 24.46：前缀从 rp: 换成 rp2:。旧缓存里存的是「只有 3 条」的那一版，
    // 且 TTL 12 小时 —— 不换名的话，用户升上来还是只看得到 3 条，会以为没修
    fun kReplies(awemeId: String, commentId: String) = "rp2:$awemeId:$commentId"
    fun kSpace(secUid: String) = "sp:$secUid"
    fun kUsers(keyword: String) = "us:${keyword.trim()}"
}