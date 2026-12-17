package com.lihuan.bili.data

import android.content.Context
import dev.openhongguo.ClientOptions
import dev.openhongguo.DiscoverOptions
import dev.openhongguo.ErrorCode
import dev.openhongguo.OpenhongguoClient
import dev.openhongguo.OpenhongguoException
import dev.openhongguo.PlaybackResult
import dev.openhongguo.SearchOptions
import dev.openhongguo.ShortRankQuery
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException

/**
 * 「AI剧」分区的数据源（22.92 起）：只调红果短剧（Hongguo）的接口。
 *
 * 红果自己的榜单里就分好了「AI剧」这一栏（content = ai_playlet），所以不用再拿 B 站
 * 关键词去猜哪条是 AI 短剧——这里拿到的就是红果认定的 AI 剧，带官方海报、集数和热度。
 * 22.95 补了全局热搜（hotSearch，和红果 App 的热搜榜同一份数据）和搜索。
 */
object HongguoAi {
    const val AI = "ai_playlet"
    private const val CONTENT = AI
    /** 漫剧：红果 App 里和 AI剧 并排的另一个分区，榜单结构一样 */
    const val COMIC = "comic_series_rank"
    private const val TIMEOUT = 20_000L

    enum class Kind { RANK, HOT, BOOK, TOPIC, REC, FAV, HIST, SUBED, SUBOK }

    data class Board(
        val id: String,
        val name: String,
        val kind: Kind = Kind.RANK,
        val content: String = CONTENT,
    )

    data class Drama(
        val seriesId: String,
        val title: String,
        val cover: String,
        val episodeCount: Int,
        val score: String,
        val rank: Int,
        val heat: Long = 0L,
        val createdAt: String = "",
        val relevant: Boolean = false,
        val seasonIndex: Int = 0,
    )

    data class Detail(
        val title: String,
        val desc: String,
        val cover: String,
        val episodes: Int,
        val lines: List<String>,
        val heat: Long,
    )

    data class Topic(val title: String, val query: String, val heat: String)

    /** 同一部剧的其它季，详情里并成一行「系列剧」可以直接切 */
    data class Season(
        val seriesId: String,
        val title: String,
        val cover: String,
        val episodeCount: Int,
        val index: Int,
    )

    /** 和红果 App 一致：红果剧 / 红果漫剧 下面都只有四个榜：推荐 / 热播 / 新剧 / 预约 */
    private val ORDER = listOf("推荐", "热播", "新剧", "预约")

    /** 预约榜的兜底 id（服务端没给时用） */
    private fun subIdOf(content: String) =
        if (content == COMIC) "comic_series_subscribe" else "ai_playlet_subscribe"

    /** 红果剧（AI 剧）断网兜底：四个榜 */
    val defaultPlayletBoards = listOf(
        Board("ai_playlet_hot_sc", "推荐榜", Kind.RANK, AI),
        Board("ai_playlet_hot_play", "热播榜", Kind.RANK, AI),
        Board("ai_playlet_new_rank", "新剧榜", Kind.RANK, AI),
        Board(subIdOf(AI), "预约榜", Kind.RANK, AI),
        Board("hg_subed", "已预约", Kind.SUBED),
        Board("hg_subok", "预约已上新", Kind.SUBOK),
        Board("hg_fav", "收藏", Kind.FAV),
        Board("hg_hist", "历史", Kind.HIST),
    )

    /** 红果漫剧断网兜底：同样四个榜 */
    val defaultComicBoards = listOf(
        Board("comic_series_hot_rank", "推荐榜", Kind.RANK, COMIC),
        Board("comic_series_hot_play", "热播榜", Kind.RANK, COMIC),
        Board("comic_series_new_rank", "新剧榜", Kind.RANK, COMIC),
        Board(subIdOf(COMIC), "预约榜", Kind.RANK, COMIC),
        Board("hg_subed", "已预约", Kind.SUBED),
        Board("hg_subok", "预约已上新", Kind.SUBOK),
        Board("hg_fav", "收藏", Kind.FAV),
        Board("hg_hist", "历史", Kind.HIST),
    )

    /**
     * ★ 25.63.84：已预约 / 预约已上新 / 收藏 / 历史 —— 四个本机榜，
     * **红果剧和红果漫剧共用**（数据来自本机 HongguoLocal，与 content 无关）。
     */
    private val localBoards = listOf(
        Board("hg_subed", "已预约", Kind.SUBED),
        Board("hg_subok", "预约已上新", Kind.SUBOK),
        Board("hg_fav", "收藏", Kind.FAV),
        Board("hg_hist", "历史", Kind.HIST),
    )

    /** 兼容旧引用 */
    val defaultBoards = defaultPlayletBoards

    /** 两个大分区各自的兜底四榜 */
    fun defaultsOf(content: String) = if (content == COMIC) defaultComicBoards else defaultPlayletBoards

    private val fallbackRanks = defaultPlayletBoards

    private val fallbackComicRanks = defaultComicBoards

    /** 红果热搜里这几块直接拿来当榜单，和 App 上的热搜页是同一份数据 */
    private val hotBoards = listOf(
        Board("hg_fav", "收藏", Kind.FAV),
        Board("hg_hist", "历史", Kind.HIST),
    )

    private const val DEFAULT_PROFILE = "anonymous.json"

    @Volatile
    private var client: OpenhongguoClient? = null
    @Volatile
    private var profileName: String = DEFAULT_PROFILE
    private var profileGen = 0
    private val clientLock = Any()
    private val resetLock = Mutex()

    private fun profileDir(ctx: Context): File =
        File(ctx.applicationContext.noBackupFilesDir, "openhongguo").also {
            runCatching { if (!it.exists()) it.mkdirs() }
        }

    private fun clientOptions(): ClientOptions = ClientOptions(
        // 服务端每台匿名设备通常只放行一次播放模型，耗掉后 SDK 需自动换新设备重试；签名 flags 已在本地 AAR 修复
        deviceResets = 3,
        logger = { m -> runCatching { DebugLog.log("HG", m.take(240)) } },
    )

    /**
     * 覆盖安装新版本后，旧的匿名设备档案会被红果服务端判成不可用；
     * 这里在第一次使用红果前把旧档案整个清掉、换新档案名，等效于卸载重装后重新注册匿名设备。
     * 只动 noBackupFilesDir/openhongguo，不碰 B 站登录、设置、红果收藏/历史。
     */
    private fun ensureProfileFreshOnUpdate(ctx: Context) {
        runCatching {
            val app = ctx.applicationContext
            val sp = app.getSharedPreferences("hg_device_gen", Context.MODE_PRIVATE)
            val code = app.packageManager.getPackageInfo(app.packageName, 0).longVersionCode
            val last = sp.getLong("ver", 0L)
            if (last != code) {
                val dir = profileDir(app)
                var removed = 0
                dir.listFiles()?.forEach { f ->
                    runCatching { if (f.isDirectory) f.deleteRecursively() else f.delete() }
                    removed++
                }
                profileGen++
                profileName = "anonymous_v${code}_${System.currentTimeMillis()}_$profileGen.json"
                sp.edit().putLong("ver", code).commit()
                DebugLog.log("HG", "版本变化 $last→$code 清空旧匿名档案 删=$removed 新档案=$profileName")
            }
        }
    }

    private fun clientOf(ctx: Context): OpenhongguoClient =
        client ?: synchronized(clientLock) {
            client ?: run {
                ensureProfileFreshOnUpdate(ctx)
                OpenhongguoClient.create(
                    File(profileDir(ctx), profileName),
                    clientOptions(),
                ).also { client = it }
            }
        }

    private fun errDesc(t: Throwable?): String {
        val code = (t as? OpenhongguoException)?.code?.name ?: "-"
        return "code=$code msg=${t?.message?.take(160)}"
    }

    /** 判断是不是匿名设备身份失效（覆盖安装后旧匿名档案被服务端判空 / 拒绝） */
    private fun isDeviceIdentityError(t: Throwable?): Boolean {
        var cur = t
        var depth = 0
        while (cur != null && depth < 5) {
            if (cur is OpenhongguoException) {
                when (cur.code) {
                    ErrorCode.ANONYMOUS_LIMITED,
                    ErrorCode.DEVICE_REJECTED,
                    ErrorCode.SIGNATURE_REJECTED,
                    ErrorCode.CHALLENGE_REQUIRED,
                    ErrorCode.AUTHENTICATION_REQUIRED -> return true
                    else -> {}
                }
            }
            val msg = cur.message.orEmpty().lowercase()
            if (msg.contains("anonymous response was empty") ||
                msg.contains("anonymous") ||
                msg.contains("device_rejected") ||
                msg.contains("device rejected") ||
                msg.contains("challenge_required")
            ) return true
            cur = cur.cause
            depth++
        }
        return false
    }

    /**
     * 清掉红果匿名设备档案并重建客户端。
     * 只动 noBackupFilesDir/openhongguo 下的红果匿名档案，不碰 SharedPreferences、Cookie、缓存。
     * 重置时换一个全新的档案文件名，避免原生层按旧路径复用已失效的匿名身份。
     */
    private suspend fun resetDeviceProfile(ctx: Context) = resetLock.withLock {
        val old = synchronized(clientLock) {
            val c = client
            client = null
            c
        }
        // 先让旧客户端自己清一次，再兜底清目录；任何一步失败都不影响重建
        val r1 = runCatching { withTimeoutOrNull(3_000) { old?.resetDevice(); "ok" } }.getOrElse { "err:${it.message?.take(60)}" }
        var left = -1
        runCatching {
            val dir = profileDir(ctx)
            dir.listFiles()?.forEach { f ->
                runCatching { if (f.isDirectory) f.deleteRecursively() else f.delete() }
            }
            left = dir.listFiles()?.size ?: 0
        }
        val next = synchronized(clientLock) {
            profileGen++
            profileName = "anonymous_r${System.currentTimeMillis()}_$profileGen.json"
            profileName
        }
        DebugLog.log("HG", "重置匿名设备 reset=$r1 目录残留=$left 新档案=$next")
    }

    /**
     * 拉某个大分区下的四个榜。红果剧（content = ai_playlet）和红果漫剧（comic_series_rank）
     * 结构完全一样：推荐榜 / 热播榜 / 新剧榜 / 预约榜。
     */
    suspend fun boards(ctx: Context, content: String = CONTENT): List<Board> = withContext(Dispatchers.IO) {
        val raw = runCatching {
            withTimeout(TIMEOUT) {
                clientOf(ctx).shortRank(ShortRankQuery(content = content))
                    .contents?.firstOrNull { it.id == content }?.boards.orEmpty()
            }
        }.getOrNull().orEmpty()

        val mapped = raw.mapNotNull { b ->
            val id = b.id.orEmpty()
            if (id.isBlank()) null
            else Board(id, b.name.orEmpty().ifBlank { id }, Kind.RANK, content)
        }
        fun pick(kw: String) = mapped.firstOrNull { it.name.contains(kw) }
        val fb = if (content == COMIC) fallbackComicRanks else fallbackRanks
        val ranks = ORDER.mapIndexed { i, kw ->
            pick(kw) ?: fb.getOrNull(i)
        }.filterNotNull().distinctBy { it.name }
        // 四个本机榜跟在后面，红果剧/红果漫剧共用同一份
        (ranks.ifEmpty { fb.filter { it.kind == Kind.RANK } }) + localBoards
    }

    /** 一页榜单（红果每页 10~12 部），返回本页剧集与下一页游标；游标为 null 表示到底了。 */
    suspend fun page(
        ctx: Context,
        boardId: String,
        cursor: String?,
        content: String = CONTENT,
    ): Pair<List<Drama>, String?> =
        withContext(Dispatchers.IO) {
            withTimeout(TIMEOUT) {
                val r = clientOf(ctx).shortRank(
                    ShortRankQuery(content = content, board = boardId, cursor = cursor.orEmpty())
                )
                val items = r.items.orEmpty()
                    .filter { it.seriesId.isNotBlank() && it.title.isNotBlank() }
                    .map {
                        Drama(
                            seriesId = it.seriesId,
                            title = it.title,
                            cover = it.coverUrl.orEmpty(),
                            episodeCount = it.episodeCount,
                            score = it.score.orEmpty(),
                            rank = it.position,
                        )
                    }
                items to r.cursor?.takeIf { it.isNotBlank() }
            }
        }

    // ---- 红果全局热搜（App 上的热搜榜 / 话题榜 / 预约榜）----

    private class HotData(
        val hot: List<Drama>,
        val topics: List<Topic>,
        val booking: List<Drama>,
        val guesses: List<String>,
    )

    @Volatile
    private var hotData: HotData? = null

    @Volatile
    private var hotAt: Long = 0L

    // 同一个词搜第二次、或点回来重搜时直接出结果，不再走网络
    private data class SearchHit(val list: List<Drama>, val cursor: String?, val at: Long)
    private val searchCache = LinkedHashMap<String, SearchHit>()
    // 详情页的三份数据也缓存：卡片在列表里一露头就先预热，点开时直接命中，不用等接口
    private val detailUiCache = LinkedHashMap<String, Pair<Long, Detail?>>()
    private val epsUiCache = LinkedHashMap<String, Pair<Long, List<Episode>>>()
    private val seasonsUiCache = LinkedHashMap<String, Pair<Long, List<Season>>>()
    private val warming = java.util.Collections.synchronizedSet(java.util.HashSet<String>())
    // 列表一屏能出十几张卡，预热最多同时跑两路，别把红果接口怼炸
    private val warmSlots = Semaphore(2)
    // 联想词也缓存：同一个字重复打不用每次等接口
    private val suggestCache = LinkedHashMap<String, Pair<List<String>, Long>>()

    /** 上次搜过的第一页：点搜索时先把它铺上去，网络结果回来再替换，不用干等白屏 */
    fun cachedSearch(keyword: String): List<Drama>? =
        searchCache[keyword.trim() + "|"]
            ?.takeIf { System.currentTimeMillis() - it.at < 300_000L }
            ?.list
    private val detailCache = LinkedHashMap<String, dev.openhongguo.Series>()

    private suspend fun hotOf(ctx: Context): HotData? = withContext(Dispatchers.IO) {
        val cached = hotData
        if (cached != null && System.currentTimeMillis() - hotAt < 600_000L) return@withContext cached
        val fresh = runCatching {
            withTimeout(TIMEOUT) {
                val r = clientOf(ctx).hotSearch()
                fun List<dev.openhongguo.HotItem>.toDramas(): List<Drama> = filter {
                    it.seriesId.orEmpty().isNotBlank() && it.title.orEmpty().isNotBlank()
                }.mapIndexed { i, it ->
                    Drama(
                        seriesId = it.seriesId.orEmpty(),
                        title = it.title.orEmpty(),
                        cover = it.coverUrl.orEmpty(),
                        episodeCount = it.episodeCount,
                        score = listOf(it.heat.orEmpty(), it.tag.orEmpty()).filter { s -> s.isNotBlank() }
                            .joinToString(" · "),
                        rank = if (it.position > 0) it.position else i + 1,
                    )
                }

                val boards = r.boards.orEmpty()
                val hot = boards.firstOrNull { it.name?.contains("热搜") == true }?.items.orEmpty().toDramas()
                val booking = boards.firstOrNull { it.name?.contains("预约") == true }?.items.orEmpty().toDramas()
                val topics = boards.firstOrNull { it.name?.contains("话题") == true }?.topics.orEmpty()
                    .map {
                        Topic(
                            title = it.title.orEmpty(),
                            query = it.query.orEmpty().ifBlank { it.title.orEmpty() },
                            heat = it.heat.orEmpty(),
                        )
                    }
                val guesses = r.guesses.orEmpty().mapNotNull { it.title?.takeIf { t -> t.isNotBlank() } }
                HotData(hot, topics, booking, guesses)
            }
        }.getOrNull()
        if (fresh != null) {
            hotData = fresh
            hotAt = System.currentTimeMillis()
        }
        fresh ?: cached
    }

    suspend fun hotList(ctx: Context): List<Drama> = hotOf(ctx)?.hot.orEmpty()

    suspend fun bookingList(ctx: Context): List<Drama> = hotOf(ctx)?.booking.orEmpty()

    suspend fun topics(ctx: Context): List<Topic> = hotOf(ctx)?.topics.orEmpty()

    suspend fun trendingWords(ctx: Context): List<String> = hotOf(ctx)?.guesses.orEmpty()

    // ---- 搜索（搜的是红果全库，不只是 AI 剧）----

    /** @return 本页结果 + 下一页游标（搜索是一把出完整结果，这里恒为 null） */
    suspend fun search(ctx: Context, keyword: String, cursor: String?): Pair<List<Drama>, String?> =
        withContext(Dispatchers.IO) {
            withTimeout(TIMEOUT) {
                coroutineScope {
                    val client = clientOf(ctx)
                    val kw = keyword.trim()
                    val key = norm(kw)
                    val cacheKey = kw + "|" + cursor.orEmpty()
                    searchCache[cacheKey]?.takeIf { System.currentTimeMillis() - it.at < 300_000L }
                        ?.let { return@coroutineScope it.list to it.cursor }
                    // 一次请求只拿一页：第一页几十条时先让用户看到结果，后面的页 UI 自己续，
                    // 别在函数里串行等三四次网络
                    val page = runCatching {
                        client.search(kw, SearchOptions(cursor = cursor, pageSize = 20))
                    }.getOrNull() ?: return@coroutineScope emptyList<Drama>() to null
                    val items = page.items.orEmpty()
                        .filter { it.id.isNotBlank() && it.title.orEmpty().isNotBlank() }
                        .distinctBy { it.id }
                    if (items.isEmpty()) return@coroutineScope emptyList<Drama>() to null

                    // 补封面/集数/热度，和 seasons 同时发；seasons 只在第一页取，补齐全季。
                    // seasons 是「锦上添花」，最多等 2.5 秒，慢了就先出搜索结果，别拖住第一页
                    val anchor = items.firstOrNull { norm(it.title.orEmpty()).contains(key) }
                    val seasonsAsync = if (cursor == null && anchor != null) {
                        async {
                            withTimeoutOrNull(2_500) {
                                runCatching { client.seasons(anchor.id) }.getOrNull()?.seasons.orEmpty()
                            }.orEmpty()
                        }
                    } else null
                    val details = async {
                        val missing = items.map { it.id }.filter { it !in detailCache }
                        if (missing.isNotEmpty()) {
                            runCatching { client.getSeriesBatch(missing) }.getOrDefault(emptyList()).forEach { d ->
                                d.series?.let { s -> if (s.id.isNotBlank()) detailCache[s.id] = s }
                            }
                        }
                    }

                    details.await()
                    val meta = items.mapNotNull { s -> detailCache[s.id] }
                        .filter { it.id.isNotBlank() }
                        .associateBy { it.id }

                    val dramas = items.mapNotNull { s ->
                        val m = meta[s.id] ?: return@mapNotNull null // 活动/预约页拿不到详情，直接丢掉
                        val cover = m.coverUrl.orEmpty()
                        if (cover.isBlank() || m.episodeCount <= 0) return@mapNotNull null
                        val title = m.title.orEmpty().ifBlank { s.title.orEmpty() }
                        Drama(
                            seriesId = s.id,
                            title = title,
                            cover = cover,
                            episodeCount = m.episodeCount,
                            score = heatText(m.heat),
                            rank = 0,
                            heat = m.heat,
                            createdAt = m.createdAt.orEmpty(),
                            relevant = norm(title).contains(key),
                            seasonIndex = m.seasonIndex,
                        )
                    }
                    val hits = dramas.filter { it.relevant }
                    val shown = ArrayList(if (hits.isNotEmpty()) hits else dramas)
                    val anchorCreated = dramas.firstOrNull { it.seriesId == anchor?.id }?.createdAt.orEmpty()

                    // 搜索只给几季，seasons 能拿到整部剧所有季，补全后按上架时间、季数从新到旧
                    seasonsAsync?.await().orEmpty().forEach { s ->
                        val title = s.title.orEmpty()
                        if (s.seriesId.isBlank() || s.seriesId in shown.map { it.seriesId }) return@forEach
                        if (title.isBlank() || s.coverUrl.orEmpty().isBlank() || s.episodeCount <= 0) return@forEach
                        shown.add(
                            Drama(
                                seriesId = s.seriesId,
                                title = title,
                                cover = s.coverUrl.orEmpty(),
                                episodeCount = s.episodeCount,
                                score = "第${s.index}季",
                                rank = 0,
                                createdAt = anchorCreated,
                                seasonIndex = s.index,
                                relevant = true,
                            ),
                        )
                    }

                    val out = shown.sortedWith(
                        compareByDescending<Drama> { it.relevant }
                            .thenByDescending { it.createdAt }
                            .thenByDescending { it.seasonIndex }
                            .thenByDescending { it.heat },
                    ) to page.cursor
                    if (searchCache.size > 12) searchCache.clear()
                    searchCache[cacheKey] = SearchHit(out.first, out.second, System.currentTimeMillis())
                    out
                }
            }
        }

    /** 输入框联想：打一个字就能拿红果的候选词 */
    suspend fun suggest(ctx: Context, text: String): List<String> = withContext(Dispatchers.IO) {
        val k = text.trim()
        // 同一个词（同一个字打第二遍很常见）直接给上次的候选，不再等网络
        suggestCache[k]?.takeIf { System.currentTimeMillis() - it.second < 600_000L }
            ?.let { return@withContext it.first }
        val out = runCatching {
            withTimeout(6_000) {
                clientOf(ctx).suggest(k).mapNotNull { it.text?.takeIf { t -> t.isNotBlank() } }.take(10)
            }
        }.getOrDefault(emptyList())
        if (out.isNotEmpty()) {
            if (suggestCache.size > 24) suggestCache.clear()
            suggestCache[k] = out to System.currentTimeMillis()
        }
        out
    }

    /**
     * 红果官方 discover 推荐流的一页：返回这一页的剧和下一页游标。
     * 同一个游标会话里翻页不会重复，短视频流靠它「一直划一直有」。
     */
    suspend fun discoverPage(ctx: Context, cursor: String?): Pair<List<Drama>, String?> =
        withContext(Dispatchers.IO) {
            runCatching {
                withTimeout(TIMEOUT) {
                    coroutineScope {
                        val client = clientOf(ctx)
                        val p = runCatching { client.discover(DiscoverOptions(cursor = cursor)) }.getOrNull()
                            ?: return@coroutineScope emptyList<Drama>() to null
                        val items = p.items.orEmpty()
                            .filter { it.id.isNotBlank() && it.title.orEmpty().isNotBlank() }
                            .distinctBy { it.id }
                        if (items.isEmpty()) return@coroutineScope emptyList<Drama>() to p.cursor

                        val details = async {
                            val missing = items.map { it.id }.filter { it !in detailCache }
                            if (missing.isNotEmpty()) {
                                runCatching { client.getSeriesBatch(missing) }.getOrDefault(emptyList()).forEach { d ->
                                    d.series?.let { s -> if (s.id.isNotBlank()) detailCache[s.id] = s }
                                }
                            }
                        }
                        details.await()

                        val dramas = items.mapNotNull { s ->
                            val m = detailCache[s.id]
                            val cover = (m?.coverUrl ?: s.coverUrl).orEmpty()
                            val eps = if ((m?.episodeCount ?: 0) > 0) m!!.episodeCount else s.episodeCount
                            if (cover.isBlank() || eps <= 0) return@mapNotNull null
                            Drama(
                                seriesId = s.id,
                                title = (m?.title ?: s.title).orEmpty(),
                                cover = cover,
                                episodeCount = eps,
                                score = heatText(m?.heat ?: 0L),
                                rank = 0,
                                heat = m?.heat ?: 0L,
                                createdAt = m?.createdAt.orEmpty(),
                                seasonIndex = m?.seasonIndex ?: 0,
                            )
                        }
                        dramas to p.cursor
                    }
                }
            }.getOrDefault(emptyList<Drama>() to null)
        }

    /**
     * 随机推荐：从「AI剧热播榜 + 必看榜 + discover」凑一个大池子，按剧名去重后打散，
     * 每次刷都是随机顺序，不是排行榜顺序，也不会反复只出那几部。
     */
    suspend fun randomPicks(
        ctx: Context,
        exclude: Set<String> = emptySet(),
        excludeKeys: Set<String> = emptySet(),
        want: Int = 20,
    ): List<Drama> = withContext(Dispatchers.IO) {
        runCatching {
            val pool = LinkedHashMap<String, Drama>()
            fun addAll(list: List<Drama>) {
                list.forEach { d ->
                    if (d.seriesId.isBlank() || d.cover.isBlank()) return@forEach
                    if (d.seriesId in exclude) return@forEach
                    val k = titleKey(d.title)
                    if (k in excludeKeys || k in pool) return@forEach
                    pool[k] = d
                }
            }
            // 榜单当素材池：AI剧热播榜 / 必看榜各翻几页
            for (boardId in listOf("ai_playlet_hot_play", "ai_playlet_must_watch")) {
                var cur: String? = null
                var rounds = 0
                while (rounds < 3) {
                    val (list, next) = runCatching { page(ctx, boardId, cur) }
                        .getOrDefault(emptyList<Drama>() to null)
                    addAll(list)
                    if (next == null || next == cur) break
                    cur = next
                    rounds++
                }
            }
            // discover 再补几页
            var dc: String? = null
            var rounds = 0
            while (rounds < 3) {
                val (list, next) = discoverPage(ctx, dc)
                addAll(list)
                if (next == null || next == dc) break
                dc = next
                rounds++
            }
            pool.values.shuffled().take(want)
        }.getOrDefault(emptyList())
    }

    /**
     * 短视频推荐流的一页：按红果「热播榜」的榜单顺序一页一页往下走（不是算法流），
     * 榜单一页 10 部、翻完自动换下一个热播榜，游标编码成「榜序号|榜内游标」。
     * 只有全部榜都翻到底才回落到 discover 兜底。
     */
    suspend fun feedPage(ctx: Context, cursor: String?): Pair<List<Drama>, String?> =
        withContext(Dispatchers.IO) {
            val boards = rankBoards(ctx)
            var idx = 0
            var inner: String? = null
            cursor?.split("|", limit = 2)?.let { p ->
                idx = p.getOrNull(0)?.toIntOrNull() ?: 0
                inner = p.getOrNull(1)?.takeIf { it.isNotBlank() }
            }
            var rounds = 0
            while (idx < boards.size && rounds < 4) {
                val (list, next) = runCatching { page(ctx, boards[idx].id, inner) }
                    .getOrDefault(emptyList<Drama>() to null)
                if (list.isNotEmpty()) {
                    val out = if (next.isNullOrBlank()) "${idx + 1}|" else "$idx|$next"
                    return@withContext list to out
                }
                idx++
                inner = null
                rounds++
            }
            discoverPage(ctx, null)
        }

    @Volatile
    private var rankBoardsCache: List<Board>? = null

    @Volatile
    private var rankBoardsAt: Long = 0L

    /** 只取服务端给的「热播榜」这类真排行榜，抖音式的算法流不作为主内容源 */
    private suspend fun rankBoards(ctx: Context): List<Board> {
        val c = rankBoardsCache
        if (c != null && System.currentTimeMillis() - rankBoardsAt < 600_000L) return c
        val fresh = boards(ctx).filter { it.kind == Kind.RANK }.ifEmpty {
            defaultBoards.filter { it.kind == Kind.RANK }
        }
        rankBoardsCache = fresh
        rankBoardsAt = System.currentTimeMillis()
        return fresh
    }

    /**
     * 短视频流里判断「是不是同一部剧」用的键：去掉「第十五季」这类季标，
     * 同一部剧的不同季只出现一次，进去以后整季连着播，不会一季一季刷屏。
     */
    fun titleKey(title: String): String = norm(
        title.replace(Regex("第[0-9零一二三四五六七八九十百]+季"), "")
            .replace(Regex("第[0-9零一二三四五六七八九十百]+部"), "")
            .replace(Regex("Season\\s*[0-9]+", RegexOption.IGNORE_CASE), "")
            .trim(),
    )

    private fun norm(s: String): String = s
        .replace(" ", "")
        .replace("：", "")
        .replace(":", "")
        .replace("·", "")
        .replace("　", "")
        .lowercase()

    private fun heatText(heat: Long): String = when {
        heat <= 0L -> ""
        heat >= 100_000_000L -> String.format("%.1f亿热度", heat / 100_000_000.0)
        heat >= 10_000L -> "${heat / 10_000}万热度"
        else -> "$heat 热度"
    }

    /** 详情：简介、集数、热度、以及详情页那几行标签（分类 / 演员等）。 */
    suspend fun detail(ctx: Context, seriesId: String): Detail? {
        val hit = detailUiCache[seriesId]
        if (hit != null && System.currentTimeMillis() - hit.first < 300_000L) return hit.second
        val d = withContext(Dispatchers.IO) {
        runCatching {
            withTimeout(TIMEOUT) {
                val s = clientOf(ctx).getSeries(seriesId)
                val lines = buildList {
                    s.subtitles.orEmpty().filter { it.isNotBlank() }.take(2).forEach { add(it) }
                    s.rows.orEmpty().mapNotNull { it.text?.takeIf { t -> t.isNotBlank() } }.take(3).forEach { add(it) }
                }
                Detail(
                    title = s.title.orEmpty(),
                    desc = s.description.orEmpty(),
                    cover = s.coverUrl.orEmpty(),
                    episodes = s.episodeCount,
                    lines = lines,
                    heat = s.heat,
                )
            }
        }.getOrNull()
        }
        if (d != null) {
            detailUiCache[seriesId] = System.currentTimeMillis() to d
            if (detailUiCache.size > 24) detailUiCache.remove(detailUiCache.keys.first())
        }
        return d
    }

    data class Episode(val id: String, val number: Int, val title: String, val playable: Boolean)

    data class PlayInfo(
        val url: String,
        val keyHex: String?,
        val definition: String,
        val protected: Boolean,
        val height: Int = 0,
        val heights: List<Int> = emptyList(),
    )

    /** 分集列表：按集数排好，跳着看也行。 */
    suspend fun episodes(ctx: Context, seriesId: String): List<Episode> {
        val hit = epsUiCache[seriesId]
        if (hit != null && System.currentTimeMillis() - hit.first < 300_000L) return hit.second
        val list = withContext(Dispatchers.IO) {
            withTimeout(TIMEOUT) {
                clientOf(ctx).listEpisodes(seriesId).items.orEmpty()
                    .map { Episode(it.id, it.number, it.title.orEmpty(), it.playable) }
                    .filter { it.id.isNotBlank() }
                    .sortedBy { it.number }
            }
        }
        epsUiCache[seriesId] = System.currentTimeMillis() to list
        if (epsUiCache.size > 24) epsUiCache.remove(epsUiCache.keys.first())
        return list
    }

    /** 这部剧的所有季（红果把每季当独立 series，这里拉回来并成一行） */
    suspend fun seasons(ctx: Context, seriesId: String): List<Season> {
        val hit = seasonsUiCache[seriesId]
        if (hit != null && System.currentTimeMillis() - hit.first < 300_000L) return hit.second
        val list = withContext(Dispatchers.IO) {
        runCatching {
            withTimeout(TIMEOUT) {
                clientOf(ctx).seasons(seriesId).seasons.orEmpty()
                    .mapNotNull { s ->
                        // 0 集的季（还在预约、没上线）也要留着，详情里才好点进去预约
                        if (s.seriesId.isBlank()) null
                        else Season(
                            seriesId = s.seriesId,
                            title = s.title.orEmpty(),
                            cover = s.coverUrl.orEmpty(),
                            episodeCount = s.episodeCount,
                            index = s.index,
                        )
                    }
                    .distinctBy { it.seriesId }
                    .sortedBy { it.index }
            }
        }.getOrDefault(emptyList())
        }
        seasonsUiCache[seriesId] = System.currentTimeMillis() to list
        if (seasonsUiCache.size > 24) seasonsUiCache.remove(seasonsUiCache.keys.first())
        return list
    }

    /**
     * 列表里的卡片一露头就先把这部剧的详情/分集/季拉进缓存，
     * 点开直接命中，不用对着空白等接口。同一部剧只热一次。
     */
    suspend fun warmSeries(ctx: Context, seriesId: String) {
        if (seriesId.isBlank()) return
        if (!warming.add(seriesId)) return
        warmSlots.withPermit {
            runCatching {
                if (detailUiCache[seriesId] == null) detail(ctx, seriesId)
                if (epsUiCache[seriesId] == null) episodes(ctx, seriesId)
                if (seasonsUiCache[seriesId] == null) seasons(ctx, seriesId)
            }
        }
    }

    /** 批量查每部剧现在有多少集；0 集就是还在预约、没上线，给「预约已上新」用 */
    suspend fun onlineEpisodes(ctx: Context, ids: List<String>): Map<String, Int> =
        withContext(Dispatchers.IO) {
            val out = HashMap<String, Int>()
            ids.filter { it.isNotBlank() }.distinct().take(24).forEach { id ->
                val n = runCatching {
                    withTimeout(12_000) { clientOf(ctx).getSeries(id).episodeCount }
                }.getOrDefault(0)
                out[id] = n
            }
            out
        }

    /** 换完匿名档案后重取一次；成功/失败都落日志 */
    private suspend fun reResolve(ctx: Context, episodeId: String): PlaybackResult {
        return try {
            val r = withTimeout(25_000) { clientOf(ctx).resolvePlayback(episodeId) }
            DebugLog.log("HG", "重置后重取成功 ep=$episodeId")
            r
        } catch (e: TimeoutCancellationException) {
            DebugLog.log("HG", "重置后仍超时 ep=$episodeId")
            throw IOException("红果取流超时，已重置设备身份重试仍超时，请稍后再试", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DebugLog.log("HG", "重置后仍失败 ep=$episodeId ${errDesc(e)}")
            throw IOException(
                if (isDeviceIdentityError(e)) "红果服务端拒绝了匿名播放请求，已重置设备身份仍失败，请稍后再试"
                else (e.message ?: "这一集没播起来"),
                e,
            )
        }
    }

    /** 拿一集的播放模型：默认 1080p，没有就退到现有最高档；[preferHeight] 用来指定某一档（解码失败降档重试）。 */
    suspend fun playInfo(ctx: Context, episodeId: String, preferHeight: Int? = null): PlayInfo =
        withContext(Dispatchers.IO) {
            // 注意：超时不能包住整个“失败→重置→重取”，否则 withTimeout 抛的 TimeoutCancellationException
            // 会被当成普通协程取消直接甩出去，重置分支永远走不到。这里把每次取流各自计时。
            val result: PlaybackResult = try {
                withTimeout(15_000) { clientOf(ctx).resolvePlayback(episodeId) }
            } catch (e: TimeoutCancellationException) {
                DebugLog.log("HG", "取流超时 ep=$episodeId 15s，重置身份后重取")
                resetDeviceProfile(ctx)
                reResolve(ctx, episodeId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DebugLog.log("HG", "取流失败 ep=$episodeId ${errDesc(e)}")
                if (!isDeviceIdentityError(e)) throw e
                // 旧匿名设备档案被服务端判空：清档案换全新身份重建客户端，再试一次
                resetDeviceProfile(ctx)
                reResolve(ctx, episodeId)
            }
            val playback = result.playback ?: throw IOException("红果没给这一集的播放信息")
            val streams = playback.streams.orEmpty()
                .filter { it.url.orEmpty().isNotBlank() && it.height > 0 }
            val url = (preferHeight?.let { h -> streams.firstOrNull { it.height == h } })
                ?: streams.filter { it.height in 1000..1080 }.maxByOrNull { it.bitrate }
                ?: streams.filter { it.height <= 1080 }.maxByOrNull { it.height }
                ?: streams.maxByOrNull { it.height }
                ?: throw IOException("红果没给这一集的播放地址")
            PlayInfo(
                url = url.url.orEmpty(),
                keyHex = result.contentKey?.key?.takeIf { it.isNotBlank() },
                definition = url.definition.orEmpty(),
                protected = playback.protected,
                height = url.height,
                heights = streams.map { it.height }.distinct().sortedDescending(),
            )
        }
}
