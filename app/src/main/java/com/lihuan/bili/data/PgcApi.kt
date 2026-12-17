package com.lihuan.bili.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** 番剧 / 影视（PGC）的一季作品。首页「番剧」「影视」分区和搜索里的剧集卡都用它。 */
data class PgcSeason(
    val seasonId: Long = 0L,
    val title: String = "",
    val cover: String = "",
    /** 大会员 / 独家 / 出品 这类角标 */
    val badge: String = "",
    /** 「全8话」「2022年6月30日上映」这类进度文案 */
    val indexShow: String = "",
    /** 9.7；没有评分时是空串 */
    val score: String = "",
    /** 1 番剧 2 电影 3 纪录片 4 国创 5 电视剧 */
    val seasonType: Int = 0,
    val seasonTypeName: String = "",
    val styles: String = "",
    val desc: String = "",
    /** 排行榜名次（1 起），0 表示不是榜单数据 */
    val rank: Int = 0,
    /** 播放量文案，如「22.4亿」 */
    val viewsText: String = "",
    /** 总集数，详情接口才有；0 表示未知 */
    val total: Int = 0,
)

data class PgcEpisode(
    val epId: Long = 0L,
    val bvid: String = "",
    val cid: Long = 0L,
    val aid: Long = 0L,
    val title: String = "",
    val longTitle: String = "",
    val cover: String = "",
    val badge: String = "",
    /** 单集时长（秒），接口给的是毫秒 */
    val durationSec: Int = 0,
    val pubDate: Long = 0L,
)

/** 一页分区数据：hasMore 由各类型接口是否还返回满页决定，避免单类型 tab 被误判到底。 */
data class PgcPage(
    val items: List<PgcSeason> = emptyList(),
    val hasMore: Boolean = false,
)
data class PgcDetail(
    val season: PgcSeason = PgcSeason(),
    val episodes: List<PgcEpisode> = emptyList(),
    val desc: String = "",
    val score: String = "",
    val total: Int = 0,
    /** 同一部作品的其他季（「第1季…第6季」「TV版/剧场版」），详情页用来切季 */
    val seasons: List<PgcSeason> = emptyList(),
)

/**
 * 记住「这一集的 bvid 对应哪个 ep_id」。
 * 番剧/影视的取流要走 pgc/player/web/playurl，普通 x/player/playurl 拿不到大会员片源，
 * 播放页只认 bvid，所以进了播放页再从这里把 ep_id 捞回来。
 */
object PgcCtx {
    private val eps = LinkedHashMap<String, Long>()
    private val seasons = LinkedHashMap<String, Long>()

    fun put(bvid: String, epId: Long, seasonId: Long = 0L) {
        if (bvid.isBlank() || epId <= 0L) return
        eps[bvid] = epId
        if (seasonId > 0L) seasons[bvid] = seasonId
        while (eps.size > 60) {
            val first = eps.keys.firstOrNull() ?: break
            eps.remove(first)
        }
        while (seasons.size > 120) {
            val first = seasons.keys.firstOrNull() ?: break
            seasons.remove(first)
        }
    }

    fun epOf(bvid: String): Long = eps[bvid] ?: 0L

    fun seasonOf(bvid: String): Long = seasons[bvid] ?: 0L
}

object PgcApi {
    private const val REF = "https://www.bilibili.com/"

    private fun JsonElement?.text(key: String): String = this.s(key).trim()

    private fun JsonElement?.arrText(key: String): String =
        (this.a(key) as? JsonArray)?.joinToString("/") { (it as? JsonPrimitive)?.content.orEmpty() }
            ?.trim().orEmpty()

    private fun parseSeason(o: JsonObject): PgcSeason {
        val badges = o.a("badges")
        val badge = o.text("badge").ifBlank {
            (badges?.firstOrNull() as? JsonObject)?.text("text").orEmpty()
        }
        val score = o.text("score").ifBlank { o.o("media_score")?.text("score").orEmpty() }
        return PgcSeason(
            seasonId = o.l("season_id").takeIf { it > 0 } ?: o.l("pgc_season_id"),
            title = o.text("title").replace(Regex("<[^>]+>"), ""),
            cover = o.text("cover").replace("http://", "https://"),
            badge = badge,
            indexShow = o.text("index_show"),
            score = score,
            seasonType = o.i("season_type"),
            seasonTypeName = o.text("season_type_name"),
            styles = o.arrText("styles"),
            desc = o.text("desc"),
        )
    }

    /** 首页分区：一次翻一页，影视那种多个类型就各拉一页拼起来。 */
    suspend fun index(types: List<Int>, page: Int, pageSize: Int = 20): PgcPage {
        val out = ArrayList<PgcSeason>()
        var hasMore = false
        for (t in types) {
            val url = "https://api.bilibili.com/pgc/season/index/result?season_type=$t&page=$page" +
                "&pagesize=$pageSize&st=1&sort=0&type=1"
            val root = runCatching { Net.json(url, REF) }.getOrNull() ?: continue
            if (root.l("code") != 0L) continue
            val list = root.o("data").a("list") ?: continue
            // 只要有一个类型这一页还是满的，就说明后面还有；不能按「总数小于阈值」判到底，
            // 否则电影/电视剧这种单类型 tab 第一页就 12 条，会被误判成到底
            if (list.size >= pageSize) hasMore = true
            list.forEach { el ->
                val o = el as? JsonObject ?: return@forEach
                val season = parseSeason(o)
                if (season.seasonId > 0L && season.cover.isNotBlank()) out.add(season)
            }
        }
        return PgcPage(out, hasMore)
    }

    /** 搜索：番剧 + 影视两条 search_type 一起拉，失败一条不影响另一条。 */
    suspend fun search(keyword: String, page: Int = 1): List<PgcSeason> {
        if (keyword.isBlank()) return emptyList()
        val out = ArrayList<PgcSeason>()
        val referer = "https://search.bilibili.com/all?keyword=" +
            java.net.URLEncoder.encode(keyword, "UTF-8")
        for (type in listOf("media_bangumi", "media_ft")) {
            val params = LinkedHashMap<String, String>()
            params["search_type"] = type
            params["keyword"] = keyword
            params["page"] = page.toString()
            params["page_size"] = "20"
            val query = runCatching { Wbi.sign(params) }.getOrNull().orEmpty()
            val wbi = if (query.isNotBlank()) {
                runCatching {
                    Net.json("https://api.bilibili.com/x/web-interface/wbi/search/type?$query", referer)
                }.getOrNull()
            } else null
            val root = if (wbi != null && wbi.l("code") == 0L) wbi else {
                runCatching {
                    Net.json(
                        "https://api.bilibili.com/x/web-interface/search/type?search_type=$type" +
                            "&keyword=${java.net.URLEncoder.encode(keyword, "UTF-8")}&page=$page&page_size=20",
                        referer,
                    )
                }.getOrNull()
            }
            if (root == null || root.l("code") != 0L) continue
            root.o("data").a("result")?.forEach { el ->
                val o = el as? JsonObject ?: return@forEach
                val season = parseSeason(o)
                if (season.seasonId > 0L && season.cover.isNotBlank()) out.add(season)
            }
        }
        return out
    }

    /** 一季的完整信息 + 全部正片剧集（每集都带 bvid/cid，可以直接进播放页）。 */
    suspend fun detail(seasonId: Long): PgcDetail? {
        val root = runCatching {
            Net.json(
                "https://api.bilibili.com/pgc/view/web/season?season_id=$seasonId",
                "https://www.bilibili.com/bangumi/play/ss$seasonId",
            )
        }.getOrNull() ?: return null
        if (root.l("code") != 0L) return null
        return parseDetail(root, seasonId)
    }

    /** 播放页只拿得到 ep_id：按 ep 反查整季，用来做「选集」和自动下一集。 */
    suspend fun detailByEp(epId: Long): PgcDetail? {
        if (epId <= 0L) return null
        val root = runCatching {
            Net.json(
                "https://api.bilibili.com/pgc/view/web/season?ep_id=$epId",
                "https://www.bilibili.com/bangumi/play/ep$epId",
            )
        }.getOrNull() ?: return null
        if (root.l("code") != 0L) return null
        return parseDetail(root, 0L)
    }

    private fun parseDetail(root: kotlinx.serialization.json.JsonElement, seasonIdFallback: Long): PgcDetail? {
        val r = root.o("result") ?: return null
        val eps = ArrayList<PgcEpisode>()
        r.a("episodes")?.forEach { el ->
            val o = el as? JsonObject ?: return@forEach
            val epId = o.l("ep_id").takeIf { it > 0 } ?: o.l("id")
            val bvid = o.text("bvid")
            if (epId <= 0L || bvid.isBlank()) return@forEach
            eps.add(
                PgcEpisode(
                    epId = epId,
                    bvid = bvid,
                    cid = o.l("cid"),
                    aid = o.l("aid"),
                    title = o.text("title"),
                    longTitle = o.text("long_title"),
                    cover = o.text("cover").replace("http://", "https://"),
                    badge = o.text("badge"),
                    durationSec = (o.l("duration") / 1000L).toInt(),
                    pubDate = o.l("pub_time"),
                )
            )
        }
        val seasonId = r.l("season_id").takeIf { it > 0 } ?: seasonIdFallback
        val season = PgcSeason(
            seasonId = seasonId,
            title = r.text("title"),
            cover = r.text("cover").replace("http://", "https://"),
            badge = r.text("badge"),
            indexShow = r.o("new_ep")?.text("index_show").orEmpty(),
            score = r.o("rating")?.text("score").orEmpty(),
            seasonType = r.i("season_type"),
            styles = r.arrText("styles"),
            desc = r.text("evaluate"),
        )
        val subSeasons = ArrayList<PgcSeason>()
        r.a("seasons")?.forEach { el ->
            val o = el as? JsonObject ?: return@forEach
            val sid = o.l("season_id")
            if (sid <= 0L || sid == seasonId) return@forEach
            subSeasons.add(
                PgcSeason(
                    seasonId = sid,
                    title = o.text("season_title"),
                    cover = o.text("cover").replace("http://", "https://"),
                    badge = o.o("badge_info")?.text("text").orEmpty().ifBlank { o.text("badge") },
                    indexShow = o.o("new_ep")?.text("index_show").orEmpty(),
                    seasonType = o.i("season_type"),
                )
            )
        }
        val allSeasons = ArrayList<PgcSeason>()
        allSeasons.add(season)
        allSeasons.addAll(subSeasons)
        return PgcDetail(
            season = season,
            episodes = eps,
            desc = r.text("evaluate"),
            score = r.o("rating")?.text("score").orEmpty(),
            total = r.l("total").toInt(),
            seasons = allSeasons,
        )
    }

    /** 番剧 / 影视排行榜：season_type 1 番剧、2 电影，day 3 三日榜、7 一周榜。 */
    suspend fun rank(seasonType: Int, day: Int = 3): List<PgcSeason> {
        val url = "https://api.bilibili.com/pgc/web/rank/list?season_type=$seasonType&day=$day"
        val root = runCatching { Net.json(url, REF) }.getOrNull() ?: return emptyList()
        if (root.l("code") != 0L) return emptyList()
        val out = ArrayList<PgcSeason>()
        root.o("result").a("list")?.forEach { el ->
            val o = el as? JsonObject ?: return@forEach
            val season = PgcSeason(
                seasonId = o.l("season_id"),
                title = o.text("title"),
                cover = o.text("cover").replace("http://", "https://"),
                badge = o.text("badge"),
                indexShow = o.o("new_ep")?.text("index_show").orEmpty(),
                score = o.text("rating"),
                seasonType = seasonType,
                rank = o.i("rank"),
                viewsText = o.o("icon_font").text("text"),
            )
            if (season.seasonId > 0L && season.cover.isNotBlank()) out.add(season)
        }
        return out
    }

    /** 榜单条目只有标题封面评分，简介 / 题材标签要按 season_id 再补一次详情。 */
    suspend fun seasonInfo(seasonId: Long): PgcDetail? = detail(seasonId)

    /**
     * 收藏 / 取消收藏一季番剧影视。
     * 走和视频同一个 fav/resource/deal，只是 type=12（PGC）、rid 用 season_id。
     */
    suspend fun setSeasonFav(seasonId: Long, add: Boolean): Boolean {
        if (!Session.isLogin || seasonId <= 0L) return false
        val folderId = BiliApi.favFolders().firstOrNull()?.id ?: return false
        val root = Net.post(
            "https://api.bilibili.com/x/v3/fav/resource/deal",
            mapOf(
                "rid" to seasonId.toString(),
                "type" to "12",
                "add_media_ids" to if (add) folderId.toString() else "",
                "del_media_ids" to if (add) "" else folderId.toString(),
                "csrf" to Session.csrf,
            ),
        )
        return root.i("code") == 0
    }
}
