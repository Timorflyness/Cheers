package com.lihuan.douyin.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * 抖音 web 接口客户端（Kotlin 版，对应 douyin_mcp 的 `DouYinApiClient`）。
 *
 * 只依赖 [DouyinHttp]（签名 + 连接池 + 自愈）和 org.json，不含任何 UI 依赖，
 * 可以直接放进任何 Android 工程。
 */
class DouyinClient(
    private val http: DouyinHttp,
    /** tab/feed 内部页窗口：实测一页回 2 条、max_cursor 恒为 0，游标必须按 20 走 */
    val pageStep: Int = 20,
) : PageSource {

    // ------------------------------------------------------------ 推荐流

    override suspend fun page(cursor: Int, count: Int, refreshIndex: Int): FeedPage {
        val json = http.getJson(
            "/aweme/v1/web/tab/feed/",
            linkedMapOf(
                "count" to count.toString(),
                "cursor" to cursor.toString(),
                "refresh_index" to refreshIndex.toString(),
                "video_type_select" to "0",
            ),
        )
        val items = parseAwemes(json.optJSONArray("aweme_list"))
        val mc = json.optInt("max_cursor", 0)
        // ★ 游标只进不退：max_cursor 恒为 0，比当前游标大才采信
        val next = if (mc > cursor) mc else cursor + pageStep
        return FeedPage(
            items = items,
            nextCursor = next,
            hasMore = json.optInt("has_more", 0) == 1,
            refreshIndex = refreshIndex,
        )
    }

    // ------------------------------------------------------------ 评论

    suspend fun comments(awemeId: String, cursor: Int = 0, count: Int = 20): CommentsPage {
        val json = http.getJson(
            "/aweme/v1/web/comment/list/",
            linkedMapOf(
                "aweme_id" to awemeId,
                "cursor" to cursor.toString(),
                "count" to count.toString(),
                "item_type" to "0",
            ),
            referer = "${DouyinHttp.BASE}/video/$awemeId",
        )
        return CommentsPage(
            items = parseComments(json.optJSONArray("comments")),
            cursor = json.optInt("cursor", cursor + count),
            hasMore = json.optInt("has_more", 0) == 1,
            total = json.optInt("total", 0),
        )
    }

    /** 楼中楼：直接走 `comment/list/reply/`，别再靠 DOM 点开面板 */
    suspend fun subComments(commentId: String, cursor: Int = 0, count: Int = 20): CommentsPage {
        val json = http.getJson(
            "/aweme/v1/web/comment/list/reply/",
            linkedMapOf(
                "comment_id" to commentId,
                "cursor" to cursor.toString(),
                "count" to count.toString(),
                "item_type" to "0",
            ),
        )
        return CommentsPage(
            items = parseComments(json.optJSONArray("comments")),
            cursor = json.optInt("cursor", cursor + count),
            hasMore = json.optInt("has_more", 0) == 1,
            total = json.optInt("total", 0),
        )
    }

    // ------------------------------------------------------------ 搜索

    suspend fun search(keyword: String, offset: Int = 0, count: Int = 10): List<Aweme> {
        val json = http.getJson(
            "/aweme/v1/web/general/search/single/",
            linkedMapOf(
                "keyword" to keyword,
                "offset" to offset.toString(),
                "count" to count.toString(),
                "search_channel" to "aweme_general",
                "sort_type" to "0",
                "publish_time" to "0",
                "enable_history" to "1",
                "search_source" to "tab_search",
                "query_correct_type" to "1",
                "is_filter_search" to "0",
                "need_filter_settings" to "1",
                "list_type" to "multi",
            ),
            referer = "${DouyinHttp.BASE}/search/${java.net.URLEncoder.encode(keyword, "UTF-8")}",
        )
        val arr = json.optJSONArray("data") ?: return emptyList()
        val out = ArrayList<Aweme>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val inner = o.optJSONObject("aweme_info") ?: continue
            parseAweme(inner)?.let { out.add(it) }
        }
        return out
    }

    // ------------------------------------------------------------ 详情 / 用户

    suspend fun videoDetail(awemeId: String): Aweme? {
        val json = http.getJson(
            "/aweme/v1/web/aweme/detail/",
            linkedMapOf("aweme_id" to awemeId),
            referer = "${DouyinHttp.BASE}/video/$awemeId",
        )
        return json.optJSONObject("aweme_detail")?.let { parseAweme(it) }
    }

    suspend fun userProfile(secUserId: String): UserProfile? {
        val json = http.getJson(
            "/aweme/v1/web/user/profile/other/",
            linkedMapOf(
                "sec_user_id" to secUserId,
                "publish_video_strategy_type" to "2",
                "personal_center_strategy" to "1",
            ),
            referer = "${DouyinHttp.BASE}/user/$secUserId",
        )
        val u = json.optJSONObject("user") ?: return null
        return UserProfile(
            secUid = secUserId,
            nickname = u.optString("nickname"),
            avatar = firstUrl(u.optJSONObject("avatar_thumb")),
            signature = u.optString("signature"),
            follower = u.optInt("follower_count", 0),
            following = u.optInt("following_count", 0),
            totalFavorited = u.optInt("total_favorited", 0),
            awemeCount = u.optInt("aweme_count", 0),
        )
    }

    // ------------------------------------------------------------ 解析

    private fun parseAwemes(arr: JSONArray?): List<Aweme> {
        if (arr == null) return emptyList()
        val out = ArrayList<Aweme>(arr.length())
        for (i in 0 until arr.length()) {
            arr.optJSONObject(i)?.let { parseAweme(it)?.let { a -> out.add(a) } }
        }
        return out
    }

    private fun parseAweme(o: JSONObject): Aweme? {
        val id = o.optString("aweme_id").ifBlank { o.optString("awemeId") }
        if (id.isBlank()) return null
        val author = o.optJSONObject("author") ?: JSONObject()
        val video = o.optJSONObject("video") ?: JSONObject()
        val stats = o.optJSONObject("statistics") ?: JSONObject()

        // 播放地址：play_addr / play_addr_h264 / download_addr + 档位表里的转发口
        val urls = LinkedHashSet<String>()
        listOf("play_addr", "play_addr_h264", "download_addr").forEach { key ->
            val a = video.optJSONObject(key) ?: return@forEach
            val list = a.optJSONArray("url_list") ?: return@forEach
            for (i in 0 until list.length()) {
                list.optString(i).takeIf { it.startsWith("http") }?.let { urls.add(it) }
            }
        }
        video.optJSONArray("bit_rate")?.let { br ->
            for (i in 0 until br.length()) {
                val uri = br.optJSONObject(i)?.optJSONObject("play_addr")?.optString("uri").orEmpty()
                if (uri.isNotBlank()) {
                    urls.add(
                        "${DouyinHttp.BASE}/aweme/v1/play/?video_id=$uri&ratio=720p&line=0",
                    )
                }
            }
        }

        return Aweme(
            id = id,
            desc = o.optString("desc"),
            authorName = author.optString("nickname"),
            authorAvatar = firstUrl(author.optJSONObject("avatar_thumb")),
            authorSecUid = author.optString("sec_uid"),
            cover = firstUrl(video.optJSONObject("cover")),
            playUrls = urls.map { it.replace("/playwm/", "/play/") }.distinct(),
            durationMs = video.optLong("duration", 0L),
            digg = stats.optInt("digg_count", 0),
            comment = stats.optInt("comment_count", 0),
            share = stats.optInt("share_count", 0),
            createTime = o.optLong("create_time", 0L),
        )
    }

    private fun parseComments(arr: JSONArray?): List<Comment> {
        if (arr == null) return emptyList()
        val out = ArrayList<Comment>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val user = o.optJSONObject("user") ?: JSONObject()
            out.add(
                Comment(
                    id = o.optString("cid").ifBlank { o.optString("comment_id") },
                    text = o.optString("text"),
                    userName = user.optString("nickname"),
                    avatar = firstUrl(user.optJSONObject("avatar_thumb")),
                    digg = o.optInt("digg_count", 0),
                    replyTotal = o.optInt("reply_comment_total", 0),
                    createTime = o.optLong("create_time", 0L),
                ),
            )
        }
        return out
    }

    private fun firstUrl(o: JSONObject?): String {
        val list = o?.optJSONArray("url_list") ?: return ""
        return if (list.length() > 0) list.optString(0) else ""
    }
}

data class CommentsPage(
    val items: List<Comment>,
    val cursor: Int,
    val hasMore: Boolean,
    val total: Int = 0,
)

data class UserProfile(
    val secUid: String,
    val nickname: String,
    val avatar: String,
    val signature: String,
    val follower: Int,
    val following: Int,
    val totalFavorited: Int,
    val awemeCount: Int,
)
