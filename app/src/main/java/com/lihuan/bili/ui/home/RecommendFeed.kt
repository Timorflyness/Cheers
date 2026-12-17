package com.lihuan.bili.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Refresh
import com.lihuan.bili.data.LastWatch
import com.lihuan.bili.ui.NavGeo
import com.itos.coui.layout.CouiPageDefaults
import com.lihuan.bili.ui.components.AppIcon
import com.lihuan.bili.ui.components.FeedImage
import com.lihuan.bili.ui.components.DurationBadge
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.imageLoader
import coil.request.ImageRequest
import com.lihuan.bili.data.BiliApi
import com.lihuan.bili.data.Settings
import com.lihuan.bili.data.VideoItem
import com.lihuan.bili.ui.components.CouiFeedCard
import com.lihuan.bili.ui.components.FeedGridSkeleton
import com.lihuan.bili.ui.components.Haptics
import com.lihuan.bili.ui.components.HintBox
import com.lihuan.bili.ui.components.LargeVideoCard
import com.lihuan.bili.ui.components.LoadingRow
import com.lihuan.bili.ui.components.VideoLongPressSheet
import com.lihuan.bili.ui.components.RefreshBox
import com.lihuan.bili.ui.components.SmallVideoCard
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import com.lihuan.bili.data.CoverAspect
import com.lihuan.bili.ui.components.forceScrollToTop

/** 首页一批多少条：双列三行正好一屏，首屏和往下续拉都按这个数 */
private const val FEED_BATCH = 10

/** 两条推荐是不是同一个视频：有 bvid 按 bvid，没有就按 aid */
private fun sameItem(a: VideoItem, b: VideoItem): Boolean {
    if (a.bvid.isNotBlank() && b.bvid.isNotBlank()) return a.bvid == b.bvid
    return a.aid > 0L && a.aid == b.aid
}

private data class FeedSnapshot(
    val items: List<VideoItem>,
    val page: Int,
    val loading: Boolean,
    val refreshing: Boolean,
    val ended: Boolean,
    val failed: Boolean,
)

/** 首页推荐列表常驻缓存：切 tab、进视频再返回都不重新拉一遍，封面也不用重新下载。 */
object RecommendCache {
    val items = mutableStateOf<List<VideoItem>>(emptyList())
    val page = mutableIntStateOf(1)
    val ended = mutableStateOf(false)
    val loaded = mutableStateOf(false)
    val scrollIndex = mutableIntStateOf(0)
    val scrollOffset = mutableIntStateOf(0)
    /** 这批数据是用哪个推荐源拉的：设置里换了源，回首页要自动重来一遍 */
    val sourceAtLoad = mutableIntStateOf(-1)
    /** 这批数据是按「只留多少天内」的哪个值拉的：null = 还没拉过 */
    val recentAtLoad = mutableStateOf<Int?>(null)
}

@Composable
fun RecommendFeed(
    padding: PaddingValues,
    homeReset: Int = 0,
    onOpenVideo: (String, String) -> Unit,
    onOpenPortrait: (com.lihuan.bili.data.VideoItem) -> Unit = {},
    /** 点卡片底部的 UP 主名字：直接进 TA 的个人空间 */
    onOpenUser: (Long, String, String) -> Unit = { _, _, _ -> },
) {
    // 手机 2 列，小平板 3 列，大平板 4 列；单列模式仍尊重用户的设置
    val columns = com.lihuan.bili.ui.components.Adaptive.listColumns()
    var loading by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = RecommendCache.scrollIndex.intValue,
        initialFirstVisibleItemScrollOffset = RecommendCache.scrollOffset.intValue,
    )
    val items = RecommendCache.items.value
    var sheetItem by remember { mutableStateOf<VideoItem?>(null) }
    // 精细屏蔽面板：从「更多操作」最下面那行进来的那条视频
    var fineItem by remember { mutableStateOf<VideoItem?>(null) }
    // 「不感兴趣」点错能反悔：底部浮一条消息，4 秒内点它就回滚
    var undoMsg by remember { mutableStateOf("") }
    var undoRestore by remember { mutableStateOf<(() -> Unit)?>(null) }

    // 提前把即将滑到的封面解码好：官方上下滑时封面永远"已经在那"，不会先露一块白
    val context = androidx.compose.ui.platform.LocalContext.current
    val firstVisible by remember { derivedStateOf { gridState.firstVisibleItemIndex } }
    // 冷启动进来别自己开播：以前一打开首页，第一条封面就静音动起来，
    // 那条常常就是刚才没看完的那个 —— 看着像「凭什么自己放了」。
    // 现在要等用户真的滑过一下，回到顶部才给他预览
    var userMoved by remember { mutableStateOf(false) }
    LaunchedEffect(firstVisible) {
        if (firstVisible != 0 || gridState.firstVisibleItemScrollOffset > 0) userMoved = true
    }
    LaunchedEffect(items.size, columns) {
        if (!com.lihuan.bili.data.Net.isUnmetered(context)) return@LaunchedEffect
        // 一进来就把首屏封面排队下下来，别等滑到才现拉；只预热两屏，别一次排几十张
        if (items.isNotEmpty()) {
            val loader = context.imageLoader
            items.take((columns * 4).coerceAtMost(16)).forEach { item ->
                if (item.cover.isNotBlank()) {
                    loader.enqueue(
                        ImageRequest.Builder(context)
                            .data(com.lihuan.bili.ui.components.ImgUrl.thumb(item.cover))
                            .memoryCacheKey(item.cover)
                            .build(),
                    )
                }
            }
        }
    }

    // 可见的几条提前把详情和片源解析好：点进去 playurl 已经在缓存里，
    // 播放器 prepare 一下就出画面，不会先黑一段。滑到哪里预热到哪里，同一条 5 分钟内只预热一次
    val warmedAt = remember { HashMap<String, Long>() }
    LaunchedEffect(firstVisible, items.size) {
        val now = System.currentTimeMillis()
        items.drop(firstVisible).take(4).forEach { item ->
            val bv = item.bvid
            if (bv.isBlank()) return@forEach
            if (now - (warmedAt[bv] ?: 0L) > 5 * 60_000L) {
                warmedAt[bv] = now
                runCatching { BiliApi.prefetchVideo(bv) }
            }
        }
    }

    LaunchedEffect(firstVisible, items.size, columns) {
        if (!com.lihuan.bili.data.Net.isUnmetered(context)) return@LaunchedEffect
        val loader = context.imageLoader
        items.drop(firstVisible + columns * 4).take(columns * 3).forEach { item ->
            if (item.cover.isNotBlank()) {
                loader.enqueue(
                    ImageRequest.Builder(context)
                        .data(com.lihuan.bili.ui.components.ImgUrl.thumb(item.cover))
                        .memoryCacheKey(item.cover)
                        .build(),
                )
            }
        }
    }


    DisposableEffect(Unit) {
        onDispose {
            RecommendCache.scrollIndex.intValue = gridState.firstVisibleItemIndex
            RecommendCache.scrollOffset.intValue = gridState.firstVisibleItemScrollOffset
        }
    }

    // 推荐流给的是横裁封面、接口也没带 dimension，只能自己判：封面图头 + 详情接口
    // 统一走 CoverAspect.resolve（在途去重、失败 10 分钟负缓存、全局最多 3 条在途），
    // 以前这里对每条都直接补 view 请求，刷新几次就打出几百条，风控一来全失败、下次再全查
    fun enrichPortrait(page: List<VideoItem>) {
        val todo = page.filter {
            it.bvid.isNotBlank() && it.cover.isNotBlank() &&
                !it.portrait && CoverAspect.knownReal(it.bvid) == null
        }
        if (todo.isEmpty()) return
        scope.launch {
            todo.chunked(3).forEach { chunk ->
                val vertical = chunk.map { item ->
                    async {
                        val p = CoverAspect.resolve(item.bvid, item.cover)
                        if (p == true) item.bvid else null
                    }
                }.awaitAll().filterNotNull().toSet()
                if (vertical.isNotEmpty()) {
                    RecommendCache.items.value = RecommendCache.items.value.map {
                        if (it.bvid in vertical) it.copy(portrait = true) else it
                    }
                }
                // 批与批之间歇一口气，别把接口打出风控
                kotlinx.coroutines.delay(150)
            }
        }
    }

    /** 每次下拉刷新递增：接口带着它才会吐新的一批，否则回同一屏 */
    var refreshSeq by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    /** 刷新撞上正在加载时先记下来，等这次加载完立刻补一次，而不是把刷新丢掉 */
    var pendingRefresh by remember { mutableStateOf(false) }
    /** 刷新后「刚刚看到这里」那条分隔线插在第几个卡片之前；-1 = 不显示 */
    var refreshMark by remember { mutableIntStateOf(-1) }
    /** 刷新前的那一屏：右上角「撤销刷新」点一下原样还回来（其他视频软件都有这个） */
    var undoList by remember { mutableStateOf<List<VideoItem>>(emptyList()) }
    var undoPage by remember { mutableIntStateOf(1) }
    var undoShown by remember { mutableStateOf(false) }
    var undoToken by remember { mutableIntStateOf(0) }

    fun load(reset: Boolean) {
        if (reset) {
            // 以前这里第一行就是 if (loading) return：进首页那几秒里下拉，
            // 刷新被静默吞掉，用户看到的转圈完还是原来那一条
            refreshing = true
            if (loading) {
                pendingRefresh = true
                return
            }
        } else if (loading) {
            return
        }
        loading = true
        val requestPage = if (reset) 1 else RecommendCache.page.intValue
        val brush = if (reset) {
            refreshSeq += 1
            refreshSeq
        } else 0
        val oldFirst = RecommendCache.items.value.firstOrNull()?.bvid.orEmpty()
        // 刷新前的整屏都留着：新的一批插在上面，旧的接在后面，中间画「刚刚看到这里」
        val oldList = RecommendCache.items.value
        if (reset) {
            // 记下刷新前的整屏，右上角的「撤销刷新」靠它还回去
            if (oldList.isNotEmpty()) {
                undoList = oldList
                undoPage = RecommendCache.page.intValue
            }
            com.lihuan.bili.data.DebugLog.player(
                "推荐", "下拉刷新 brush=$brush 旧首条=$oldFirst 现有=${RecommendCache.items.value.size}",
            )
        }
        scope.launch {
            var raw = runCatching { BiliApi.recommend(requestPage, Settings.feedSource, brush) }
                .getOrDefault(emptyList())
            // 换批没换掉第一张，就再要一批：宁可多一次请求，也别让用户拉完还是同一条
            if (reset && raw.isNotEmpty() && raw.first().bvid.isNotBlank() &&
                raw.first().bvid == RecommendCache.items.value.firstOrNull()?.bvid
            ) {
                refreshSeq += 1
                val again = runCatching {
                    BiliApi.recommend(1, Settings.feedSource, refreshSeq)
                }.getOrDefault(emptyList())
                if (again.isNotEmpty() && again.first().bvid != raw.first().bvid) raw = again
            }
            // 被「不感兴趣 / 屏蔽 UP」命中的直接从这一页摘掉
            val result = com.lihuan.bili.data.FeedHide.filter(raw)
            if (raw.isEmpty()) {
                if (reset) failed = true else RecommendCache.ended.value = true
            } else {
                if (result.isNotEmpty()) {
                    if (reset && oldList.isNotEmpty()) {
                        // 官方那种「刚刚看到这里」：新内容在上、旧内容在下，分隔线落在新旧交界处
                        val fresh = result.filter { n -> oldList.none { old -> sameItem(old, n) } }
                            .take(FEED_BATCH)
                        if (fresh.isEmpty()) {
                            // 一条新的都没换出来，就维持原样，不画分隔线
                            refreshMark = -1
                        } else {
                            RecommendCache.items.value = (fresh + oldList)
                                .distinctBy { if (it.bvid.isNotBlank()) it.bvid else it.aid.toString() }
                                .take(240)
                            refreshMark = fresh.size
                        }
                    } else if (reset) {
                        // 首屏只铺一批：双列 5 行正好一屏，10 个，不一次塞十几条
                        RecommendCache.items.value = result.distinctBy {
                            if (it.bvid.isNotBlank()) it.bvid else it.aid.toString()
                        }.take(FEED_BATCH)
                        refreshMark = -1
                    } else {
                        // 往下滑每次再补一批，仍然一批 10 个
                        val add = result.filter { n -> items.none { old -> sameItem(old, n) } }
                            .take(FEED_BATCH)
                        RecommendCache.items.value = (RecommendCache.items.value + add).distinctBy {
                            if (it.bvid.isNotBlank()) it.bvid else it.aid.toString()
                        }
                    }
                    enrichPortrait(result)
                    // 头几条顺手把片源也解析好：点进去直接出画面，不用先封面再转圈。
                    // 只做第一页，翻页时不再额外请求
                    // ★ 25.49.33：抖音在播时先不预取片源。
                    // 25.49.32 的日志里进抖音的头 20 秒，B 站这边同时打了 20 次 view / 12 次 playurl，
                    // 抖音那条正在播的被挤到三次零字节。这儿本来就是「空闲顺手做」的事，
                    // 等离开抖音再干（下一次 load() 会补上）
                    if (requestPage <= 1 && !com.lihuan.bili.ui.home.DyActive.on) {
                        scope.launch {
                            result.take(4).forEach { item ->
                                if (item.bvid.isNotBlank()) {
                                    runCatching { BiliApi.prefetchVideo(item.bvid) }
                                }
                            }
                        }
                    }
                    failed = false
                    RecommendCache.ended.value = false
                    // 刷出了新内容：设置里「撤销刷新」开着才弹，点一下回到刷新前那一屏
                    if (reset && Settings.undoRefresh && undoList.isNotEmpty()) {
                        undoShown = true
                        undoToken++
                    }
                }
                // 整页都被屏蔽了也要往前翻，否则会一直卡在同一页
                RecommendCache.page.intValue = requestPage + 1
            }
            if (reset) {
                com.lihuan.bili.data.DebugLog.player(
                    "推荐",
                    "刷新完成 首条=${result.firstOrNull()?.bvid.orEmpty()} 旧=$oldFirst " +
                        "条数=${result.size} 顶掉旧首条=${result.firstOrNull()?.bvid.orEmpty() != oldFirst}",
                )
            }
            RecommendCache.loaded.value = true
            RecommendCache.sourceAtLoad.intValue = Settings.feedSource
            RecommendCache.recentAtLoad.value = Settings.recentDays
            loading = false
            refreshing = false
            if (pendingRefresh) {
                pendingRefresh = false
                load(true)
            }
        }
    }

    LaunchedEffect(Unit) {
        // 设置里换过推荐源（网页端 / App 端）：回来就整屏重拉，不然看到的还是上一套内容
        if (RecommendCache.sourceAtLoad.intValue != Settings.feedSource) {
            RecommendCache.items.value = emptyList()
            RecommendCache.page.intValue = 1
            RecommendCache.ended.value = false
            RecommendCache.loaded.value = false
            gridState.scrollToItem(0)
            load(true)
        } else if (RecommendCache.items.value.isEmpty() && !RecommendCache.loaded.value) {
            load(true)
        }
    }

    // 切换了推荐数据来源（或改了「只留多少天内」的天数）才直接重来一遍。
    // 这里以前只判 RecommendCache.loaded：pager 把推荐页回收之后，从动态/直播分区点回「推荐」，
    // 这一段 LaunchedEffect 会跟着重组再跑一次，于是整屏清空 + 重新拉 —— 就是"点到首页分区还是刷新"。
    // 现在改成和上一次真正加载时的设置比：没变就什么都不做，列表和滚动位置原样还在。
    LaunchedEffect(Settings.feedSource, Settings.recentDays) {
        if (!RecommendCache.loaded.value) return@LaunchedEffect
        if (RecommendCache.sourceAtLoad.intValue == Settings.feedSource &&
            RecommendCache.recentAtLoad.value == Settings.recentDays
        ) return@LaunchedEffect
        RecommendCache.items.value = emptyList()
        RecommendCache.page.intValue = 1
        RecommendCache.ended.value = false
        RecommendCache.loaded.value = false
        gridState.scrollToItem(0)
        load(true)
    }

    val needMore by remember {
        derivedStateOf {
            val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            val total = gridState.layoutInfo.totalItemsCount
            val atBottom = total > 0 && last >= total - 2
            // 首屏就那 10 个：别一进来就把整页铺满后又自动续拉，
            // 得等用户真的往下滑了一段（首行已不可见）才补下一批
            atBottom && (total > FEED_BATCH || gridState.firstVisibleItemIndex > 0)
        }
    }
    LaunchedEffect(needMore, items.size) {
        if (needMore && !loading && !RecommendCache.ended.value && items.isNotEmpty()) load(false)
    }

    sheetItem?.let { picked ->
        VideoLongPressSheet(
            upName = picked.upName,
            onAddWatchLater = {
                if (picked.aid > 0) scope.launch { runCatching { BiliApi.addWatchLater(picked.aid) } }
            },
            onCopyLink = {
                val url = if (picked.bvid.isNotBlank()) {
                    "https://www.bilibili.com/video/${picked.bvid}"
                } else {
                    "https://www.bilibili.com/video/av${picked.aid}"
                }
                val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                    as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("视频链接", url))
                android.widget.Toast.makeText(context, "链接已复制", android.widget.Toast.LENGTH_SHORT).show()
            },
            onPick = { key ->
                // 动手之前把这一屏拍个快照：拦错了 4 秒内点「撤销」能原样还回来
                val snapshot = RecommendCache.items.value
                val hide = com.lihuan.bili.data.FeedHide
                if (key == "up") {
                    if (picked.upMid > 0L) {
                        hide.hideUp(picked.upMid)
                        RecommendCache.items.value = snapshot.filterNot { it.upMid == picked.upMid }
                        undoMsg = "已减少「${picked.upName.ifBlank { "该 UP 主" }}」的推荐"
                        undoRestore = {
                            hide.unhideUp(picked.upMid)
                            RecommendCache.items.value = snapshot
                        }
                    } else {
                        // 拿不到 mid 时退化成只屏蔽这条，至少立即可见
                        hide.hideVideo(picked.bvid, picked.aid)
                        RecommendCache.items.value = snapshot.filterNot { it === picked }
                        undoMsg = "已减少此类内容推荐"
                        undoRestore = {
                            hide.unhideVideo(picked.bvid, picked.aid)
                            RecommendCache.items.value = snapshot
                        }
                    }
                } else if (key == "channel" || key == "tooMany" || key == "again" ||
                    key == "gross" || key == "sexy" || key == "cover" || key == "clickbait"
                ) {
                    hide.hideVideo(picked.bvid, picked.aid)
                    RecommendCache.items.value = snapshot.filterNot {
                        it === picked || (it.bvid.isNotBlank() && it.bvid == picked.bvid)
                    }
                    undoMsg = "已减少此类内容推荐"
                    undoRestore = {
                        hide.unhideVideo(picked.bvid, picked.aid)
                        RecommendCache.items.value = snapshot
                    }
                } else {
                    // 「这个内容」：只压掉这一条
                    hide.hideVideo(picked.bvid, picked.aid)
                    RecommendCache.items.value = snapshot.filterNot { it === picked }
                    undoMsg = "已隐藏这条视频"
                    undoRestore = {
                        hide.unhideVideo(picked.bvid, picked.aid)
                        RecommendCache.items.value = snapshot
                    }
                }
                Haptics.tick()
                sheetItem = null
            },
            onFineBlock = {
                fineItem = picked
                sheetItem = null
            },
            onDismiss = { sheetItem = null },
        )
    }

    fineItem?.let { picked ->
        com.lihuan.bili.ui.components.FineBlockSheet(
            title = picked.title,
            upName = picked.upName,
            upMid = picked.upMid,
            onDismiss = { fineItem = null },
            onApplied = { added ->
                // 规则的落点是本地屏蔽词表：改完首页立刻重算，不用重启
                com.lihuan.bili.data.FeedHide.hideVideo(picked.bvid, picked.aid)
                RecommendCache.items.value = com.lihuan.bili.data.BlockRules.filter(
                    RecommendCache.items.value.filterNot {
                        it === picked || (it.bvid.isNotBlank() && it.bvid == picked.bvid)
                    },
                )
                android.widget.Toast.makeText(
                    context,
                    if (added > 0) "已生效，新增 $added 条屏蔽词" else "已生效",
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
            },
        )
    }

    // 「不感兴趣」点完浮出来的撤销条：4 秒内不点就自己消失，不长期挡内容
    LaunchedEffect(undoRestore) {
        if (undoRestore == null) return@LaunchedEffect
        kotlinx.coroutines.delay(4000)
        undoRestore = null
    }

    // 进首页先对齐一次站内观看历史，「继续观看」只留最新没看完的那条
    LaunchedEffect(Unit) { LastWatch.refreshFromHistory() }

    // 双击底栏「首页」= 回到第一行并重新拉一遍（不是只滚回去）
    LaunchedEffect(homeReset) {
        if (homeReset > 0) {
            gridState.forceScrollToTop()
            load(true)
        }
    }

    // 「撤销刷新」只活 3.5 秒（官方那种一闪而过的小弹窗），不长期挂在内容上挡东西
    LaunchedEffect(undoToken) {
        if (undoToken > 0) {
            kotlinx.coroutines.delay(3_500)
            undoShown = false
        }
    }

    // 点一条：竖屏的进竖屏 feed，其余进详情页；只有 aid 的先补 bvid。
    // 骰子（随机来一条）和卡片点击共用这一份判定
    fun openOne(item: VideoItem) {
        if ((item.portrait ||
                com.lihuan.bili.data.CoverAspect.knownReal(item.bvid) == true ||
                com.lihuan.bili.data.CoverAspect.known(item.bvid) == true) &&
            item.bvid.isNotBlank()
        ) {
            onOpenPortrait(item)
        } else if (item.bvid.isNotBlank()) {
            onOpenVideo(item.bvid, item.title)
        } else {
            scope.launch {
                val bvid = runCatching { BiliApi.bvidOfAid(item.aid) }.getOrDefault("")
                if (bvid.isNotBlank()) onOpenVideo(bvid, item.title)
            }
        }
    }

    // 顶栏骰子注册到「推荐」分区：从当前已加载的这批里随机抽一条
    val latestOpen = androidx.compose.runtime.rememberUpdatedState<(VideoItem) -> Unit> { openOne(it) }
    androidx.compose.runtime.DisposableEffect(Unit) {
        HomeRandom.register("推荐") {
            val pool = RecommendCache.items.value.filter { it.bvid.isNotBlank() || it.aid > 0L }
            val pick = pool.randomOrNull()
            if (pick == null) {
                false
            } else {
                latestOpen.value(pick)
                true
            }
        }
        // 盲盒三连要自己从这批里挑三张，只交出池子，不在这里直接打开
        HomeRandom.registerPool("推荐") {
            RecommendCache.items.value.filter { it.bvid.isNotBlank() || it.aid > 0L }
        }
        onDispose { HomeRandom.unregister("推荐") }
    }

    RefreshBox(
        refreshing = refreshing,
        onRefresh = { load(true) },
        modifier = Modifier.fillMaxSize(),
        // 指示器从标题栏下沿滑出来，别被顶部标题挡住
        indicatorTopPadding = padding.calculateTopPadding(),
    ) {
        Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = gridState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = if (Settings.cardStyle) 8.dp else 10.dp,
                end = if (Settings.cardStyle) 8.dp else 10.dp,
                top = padding.calculateTopPadding() + 4.dp,
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
            // 有卡片时 4dp 刚好；关掉卡片式后画面本来就更满，列间留 4dp、
            // 行间留 10dp，标题和下一排封面之间才有口气，不至于挤成一坨
            verticalArrangement = Arrangement.spacedBy(if (Settings.cardStyle) 6.dp else 14.dp),
            horizontalArrangement = Arrangement.spacedBy(if (Settings.cardStyle) 6.dp else 8.dp),
        ) {
            // 最近几条没看完的：横着滑能看到后面几条；看完的、今天点了 × 的自动不出现
            val resumeList = if (Settings.continueWatch) LastWatch.visible else emptyList()
            if (resumeList.isNotEmpty()) {
                item(
                    key = "resume_strip",
                    span = { GridItemSpan(maxLineSpan) },
                ) {
                    ContinueWatchStrip(
                        entries = resumeList,
                        onOpen = { e, fromStart ->
                            // 带上「看到第几秒、哪一 P」：多P合集看到 P5，点继续观看就回到 P5 那个位置
                            com.lihuan.bili.AppController.resumeBvid = e.bvid
                            com.lihuan.bili.AppController.resumeMs =
                                if (fromStart) 0L else e.positionMs
                            com.lihuan.bili.AppController.resumeCid =
                                if (fromStart) 0L else e.cid
                            // 从头播：视频页要连本地/云端历史一起忽略，否则种子一算又跳回上次位置
                            com.lihuan.bili.AppController.resumeFromStart = fromStart
                            onOpenVideo(e.bvid, e.title)
                        },
                        // × = 今天先别推这条，明天它自己回来
                        onHide = { bvid -> LastWatch.hideToday(bvid) },
                    )
                }
            }
            for (index in items.indices) {
                // 官方那种「刚刚看到这里」：刷新后在新旧内容交界处铺一整行
                if (index == refreshMark) {
                    item(key = "refresh_mark", span = { GridItemSpan(maxLineSpan) }) {
                        RefreshMarkRow(onClick = {
                            refreshMark = -1
                            scope.launch { gridState.animateScrollToItem(0) }
                            load(true)
                        })
                    }
                }
                val item = items[index]
                item(
                    key = item.bvid.ifBlank { item.aid.toString() } + index,
                    contentType = if (columns == 1) "large" else "small",
                ) {
                    val open = { openOne(item) }
                    // 单/双/三列切换、刷新插入时卡片平滑挪位，和追更页共用同一套动画
                    val cardModifier = Modifier.animateItem()
                    // 点卡片底部的 UP 名直接进他的空间（官方同款）
                    val openUp: (() -> Unit)? = if (item.upMid > 0L) {
                        { onOpenUser(item.upMid, item.upName, item.upFace) }
                    } else {
                        null
                    }
                    // 首条封面静音自动播放：只在停在顶部（第一条真在屏幕上）时开，
                    // 往下滑走就停，回来再起；设置里关掉封面自动播放就只留静封面
                    val previewNow = index == 0 && firstVisible <= 0 && userMoved &&
                        com.lihuan.bili.data.Settings.feedAutoPlayHome &&
                        // 冷启动、用户还没碰过屏幕：封面也不要自己动起来
                        com.lihuan.bili.ui.home.DyAutoGate.armed
                    val coverOverlay: (@Composable () -> Unit)? = if (index == 0) {
                        { AutoPreview(item, previewNow) }
                    } else {
                        null
                    }
                    if (columns == 1) {
                        CouiFeedCard(cardModifier, contentPadding = 0.dp, surface = true, radius = 12.dp) {
                            LargeVideoCard(
                                item, { open() }, { sheetItem = item },
                                onOpenUser = openUp, inset = 8.dp, coverOverlay = coverOverlay,
                            )
                        }
                    } else {
                        CouiFeedCard(cardModifier, contentPadding = 0.dp, surface = true, radius = 12.dp) {
                            SmallVideoCard(
                                item, { open() }, { sheetItem = item },
                                onOpenUser = openUp, inset = 8.dp, coverOverlay = coverOverlay,
                            )
                        }
                    }
                }
            }
            if (refreshMark >= items.size && items.isNotEmpty()) {
                item(key = "refresh_mark_end", span = { GridItemSpan(maxLineSpan) }) {
                    RefreshMarkRow(onClick = { refreshMark = -1; load(true) })
                }
            }
            if (items.isEmpty() && loading) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    FeedGridSkeleton(columns = columns)
                }
            }

            if (items.isEmpty() && !loading) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    HintBox(
                        if (failed) "推荐加载失败，检查网络后重试" else "暂时没有内容",
                        "重新加载",
                    ) { load(true) }
                }
            }

            if (loading && items.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { LoadingRow() }
            }

            if (RecommendCache.ended.value && items.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    BasicText(
                        "已经到底啦",
                        modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp),
                        style = AppText.normal(12f)
                            .copy(color = AppColors.secondary, textAlign = androidx.compose.ui.text.style.TextAlign.Center),
                    )
                }
            }
        }
        // 「撤销刷新」小弹窗：浮在内容上方，3.5 秒自己消失，点整块回上一次、点 × 关掉
        androidx.compose.animation.AnimatedVisibility(
            visible = undoShown,
            enter = androidx.compose.animation.fadeIn() +
                androidx.compose.animation.scaleIn(initialScale = 0.88f),
            exit = androidx.compose.animation.fadeOut() +
                androidx.compose.animation.scaleOut(targetScale = 0.9f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 14.dp, bottom = padding.calculateBottomPadding() + 220.dp),
        ) {
            UndoRefreshToast(
                onUndo = {
                    Haptics.tick()
                    if (undoList.isNotEmpty()) {
                        RecommendCache.items.value = undoList
                        RecommendCache.page.intValue = undoPage
                        RecommendCache.ended.value = false
                        RecommendCache.loaded.value = true
                        refreshMark = -1
                    }
                    undoShown = false
                    scope.launch { gridState.forceScrollToTop() }
                },
                onDismiss = { undoShown = false },
            )
        }
        // 「不感兴趣」的撤销条：拦错了把这一屏原样还回来
        androidx.compose.animation.AnimatedVisibility(
            visible = undoRestore != null && undoMsg.isNotBlank(),
            enter = androidx.compose.animation.fadeIn() +
                androidx.compose.animation.slideInVertically(initialOffsetY = { it / 3 }),
            exit = androidx.compose.animation.fadeOut() +
                androidx.compose.animation.slideOutVertically(targetOffsetY = { it / 3 }),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = padding.calculateBottomPadding() + 18.dp),
        ) {
            UndoHideToast(
                msg = undoMsg,
                onUndo = {
                    Haptics.tick()
                    val action = undoRestore
                    undoRestore = null
                    action?.invoke()
                },
                onDismiss = { undoRestore = null },
            )
        }
    }
}
}

/** 刷新后浮出来的小弹窗：白色胶囊 + 一点投影，点一下就回到刷新前那一屏 */
@Composable
private fun UndoRefreshToast(onUndo: () -> Unit, onDismiss: () -> Unit) {
    Row(
        Modifier
            .shadow(10.dp, RoundedCornerShape(50))
            .clip(RoundedCornerShape(50))
            .background(if (AppColors.isDark) Color(0xF2242426) else Color(0xFFFFFFFF))
            .clickable { onUndo() }
            .padding(start = 14.dp, end = 5.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(Icons.Rounded.Refresh, AppColors.accent, 14.dp)
        Spacer(Modifier.width(6.dp))
        BasicText(
            "撤销刷新",
            style = AppText.normal(12.5f).copy(
                color = AppColors.primary,
                fontWeight = AppText.weight(FontWeight.Medium),
            ),
        )
        Spacer(Modifier.width(6.dp))
        Box(
            Modifier
                .size(24.dp)
                .clip(CircleShape)
                .clickable {
                    Haptics.tick()
                    onDismiss()
                },
            contentAlignment = Alignment.Center,
        ) {
            AppIcon(Icons.Rounded.Close, AppColors.secondary, 13.dp)
        }
    }
}

/** 「不感兴趣」点完之后浮在底部的撤销条：左边灰字说干了啥，右边强调色「撤销」 */
@Composable
private fun UndoHideToast(msg: String, onUndo: () -> Unit, onDismiss: () -> Unit) {
    Row(
        Modifier
            .shadow(12.dp, RoundedCornerShape(50))
            .clip(RoundedCornerShape(50))
            .background(if (AppColors.isDark) Color(0xF2262628) else Color(0xFFFFFFFF))
            .padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            msg,
            style = AppText.normal(12.5f).copy(color = AppColors.secondary),
        )
        Box(
            Modifier
                .clip(RoundedCornerShape(50))
                .clickable { onUndo() }
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            BasicText(
                "撤销",
                style = AppText.normal(12.5f).copy(
                    color = AppColors.accent,
                    fontWeight = AppText.weight(FontWeight.Medium),
                ),
            )
        }
        Box(
            Modifier
                .size(26.dp)
                .clip(CircleShape)
                .clickable { onDismiss() },
            contentAlignment = Alignment.Center,
        ) {
            AppIcon(Icons.Rounded.Close, AppColors.secondary.copy(alpha = 0.7f), 13.dp)
        }
    }
}

/** 首页顶部「继续观看」：最近几条没看完的横着排，滑一下能翻到后面几条。 */@Composable
private fun ContinueWatchStrip(
    entries: List<LastWatch.Entry>,
    onOpen: (LastWatch.Entry, Boolean) -> Unit,
    onHide: (String) -> Unit,
) {
    // 离屏/换分区时把禁区清掉，否则这条会拿旧坐标一直挡着侧边栏手势
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { HomeGestureZone.watchStripBottom = 0f }
    }
    // 误点 × 的后悔药：藏掉之后下面冒一条「已隐藏 · 撤销」，8 秒内点一下原样回来
    var lastHidden by remember { mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(lastHidden) {
        if (lastHidden != null) {
            kotlinx.coroutines.delay(8000)
            lastHidden = null
        }
    }
    Column(Modifier.fillMaxWidth()) {
        androidx.compose.foundation.lazy.LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                // 记下这一条在屏幕上的下沿：MainShell 的「右滑开我的页」要躲开它
                .onGloballyPositioned { HomeGestureZone.watchStripBottom = it.boundsInWindow().bottom },
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(entries, key = { it.bvid }) { e ->
                ContinueWatchCard(
                    entry = e,
                    onOpen = { fromStart -> onOpen(e, fromStart) },
                    onHide = {
                        onHide(e.bvid)
                        lastHidden = e.bvid
                    },
                )
            }
        }
        val undoBvid = lastHidden
        if (undoBvid != null) {
            Row(
                Modifier
                    .padding(top = 6.dp)
                    .clip(RoundedCornerShape(50))
                    .background(AppColors.card)
                    .clickable {
                        com.lihuan.bili.ui.components.Haptics.tick()
                        LastWatch.unhide(undoBvid)
                        lastHidden = null
                    }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    "已隐藏这条",
                    style = AppText.normal(10.5f).copy(color = AppColors.secondary),
                )
                Spacer(Modifier.width(8.dp))
                BasicText(
                    "撤销",
                    style = AppText.normal(10.5f).copy(
                        color = AppColors.accent,
                        fontWeight = AppText.weight(FontWeight.Medium),
                    ),
                )
            }
        }
    }
}

@Composable
private fun ContinueWatchCard(
    entry: LastWatch.Entry,
    /** true = 从头播；false = 接着上次的进度播 */
    onOpen: (Boolean) -> Unit,
    onHide: () -> Unit,
) {
    var bounds by remember { mutableStateOf(Rect.Zero) }
    // 长按弹两层小菜单：继续 / 从头；点卡片本身是继续
    var menu by remember { mutableStateOf(false) }
    val fraction = (entry.positionMs.toFloat() / entry.durationMs.coerceAtLeast(1L))
        .coerceIn(0f, 1f)
    // 这张卡的字号自己算：密度里的 fontScale 先归 1，再按设置里的倍率乘到字号上，
    // 保证「字号」滑条一动这里就跟着变，也不会被外层密度重复放大/漏掉
    val fs = com.lihuan.bili.data.Settings.fontScale
    val baseDensity = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalDensity provides
            androidx.compose.ui.unit.Density(baseDensity.density, 1f),
    ) {
        Box {
            Row(
                Modifier
                    .width(304.dp)
                    .then(
                        if (Settings.cardStyle) {
                            Modifier.clip(CouiPageDefaults.shape).background(AppColors.card)
                        } else {
                            Modifier
                        },
                    )
                    .pointerInput(entry.bvid) {
                        detectTapGestures(
                            onTap = {
                                NavGeo.remember(bounds, entry.cover)
                                onOpen(false)
                            },
                            onLongPress = {
                                com.lihuan.bili.ui.components.Haptics.tick()
                                menu = true
                            },
                        )
                    }
                    .padding(if (Settings.cardStyle) 8.dp else 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(width = 122.dp, height = 70.dp)
                        // 必须裁一下：进度条是从底边整条铺过去的，不裁就顶出圆角、露在封面外面
                        .clip(RoundedCornerShape(9.dp))
                        .onGloballyPositioned { bounds = it.boundsInWindow() },
                ) {
                    FeedImage(entry.cover, Modifier.fillMaxSize(), RoundedCornerShape(9.dp))
                    // 进度：整条半透明白轨道打底，再盖已看的粉条。
                    // 轨道以前是深色（0x4D000000），压在暗封面上几乎看不见，等于没进度条
                    Box(
                        Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .height(4.dp)
                            .background(Color(0x5CFFFFFF)),
                    )
                    Box(
                        Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth(fraction.coerceAtLeast(0.03f))
                            .height(4.dp)
                            .background(AppColors.accent),
                    )
                    // ×：这条今天先别推，明天自己回来
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp)
                            .size(19.dp)
                            .clip(CircleShape)
                            .background(Color(0x59000000))
                            .clickable(onClick = onHide),
                        contentAlignment = Alignment.Center,
                    ) {
                        AppIcon(Icons.Rounded.Close, Color.White, 11.dp)
                    }
                    Box(Modifier.align(Alignment.BottomEnd).padding(start = 5.dp, end = 5.dp, bottom = 5.dp)) {
                        DurationBadge((entry.durationMs / 1000).toInt(), fontSize = 9.5f)
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    BasicText(
                        entry.title.ifBlank { entry.bvid },
                        style = AppText.title(13f * fs).copy(color = AppColors.primary),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    BasicText(
                        entry.upName.ifBlank { " " },
                        style = AppText.normal(10.5f * fs).copy(color = AppColors.secondary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(5.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BasicText(
                            buildString {
                                // 多P合集：带上第几 P，比单纯剩多少有用
                                if (entry.page > 1) append("P${entry.page} · ")
                                append("还剩 ${homeMmss(entry.durationMs - entry.positionMs)}")
                            },
                            style = AppText.numbers(10f * fs)
                                .copy(color = AppColors.accent.copy(alpha = 0.85f)),
                            maxLines = 1,
                        )
                        Spacer(Modifier.weight(1f))
                        // 继续播：一下就到断点，不用先进详情页再定位
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(AppColors.accent)
                                .clickable {
                                    NavGeo.remember(bounds, entry.cover)
                                    onOpen(false)
                                }
                                .padding(horizontal = 9.dp, vertical = 3.5.dp),
                        ) {
                            BasicText(
                                "继续播",
                                style = AppText.normal(10f * fs).copy(
                                    color = Color.White,
                                    fontWeight = AppText.weight(FontWeight.Medium),
                                ),
                            )
                        }
                    }
                }
            }
            // 长按出的小菜单：继续 / 从头
            if (menu) {
                androidx.compose.ui.window.Popup(
                    alignment = Alignment.Center,
                    onDismissRequest = { menu = false },
                ) {
                    Column(
                        Modifier
                            .width(178.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(AppColors.card)
                            .padding(vertical = 4.dp),
                    ) {
                        BasicText(
                            "从 ${homeMmss(entry.positionMs)} 继续",
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    menu = false
                                    NavGeo.remember(bounds, entry.cover)
                                    onOpen(false)
                                }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            style = AppText.normal(12.5f * fs).copy(color = AppColors.primary),
                        )
                        BasicText(
                            "从头播放",
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    menu = false
                                    NavGeo.remember(bounds, entry.cover)
                                    onOpen(true)
                                }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            style = AppText.normal(12.5f * fs).copy(color = AppColors.secondary),
                        )
                    }
                }
            }
        }
    }
}

private fun homeMmss(ms: Long): String {
    val total = (ms / 1000L).coerceAtLeast(0L)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}









/** 刷新后的分隔线：官方那行「刚刚看到这里，点击刷新」 */
@Composable
private fun RefreshMarkRow(onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            "刚刚看到这里，点击刷新",
            style = AppText.normal(13f).copy(color = Color(0xFFFF6699)),
        )
        Spacer(Modifier.width(6.dp))
        AppIcon(Icons.Rounded.Refresh, Color(0xFFFF6699), 15.dp)
    }
}

/**
 * 首页顶部「继续观看」那一条在屏幕上的下沿（window 坐标 px）。
 * MainShell 的「向右滑出我的页」手势要躲开这一段：横向滑卡片时不能顺带把侧边栏拉出来。
 * 这条不在屏幕上（切到别的分区 / 已经滚走）时是 0，等于完全不挡。
 */
object HomeGestureZone {
    @Volatile
    var watchStripBottom: Float = 0f
}



