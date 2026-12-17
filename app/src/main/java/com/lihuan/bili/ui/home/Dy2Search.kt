package com.lihuan.bili.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.activity.compose.BackHandler
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.lihuan.bili.data.DouyinApi
import com.lihuan.bili.data.Dy2Api
import com.lihuan.bili.data.Dy2SearchHist
import com.lihuan.bili.ui.components.AppIcon
import com.lihuan.bili.ui.components.Chip
import com.lihuan.bili.ui.components.RotatingLoader
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import com.lihuan.bili.ui.theme.DyColors
import com.lihuan.bili.ui.theme.dyInk
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 搜索页的现场：点进搜索结果里的视频去播放时搜索页会离开组合，
 * 这里把搜索词/结果列表/筛选/滚动位置留下，返回时原样恢复上一级（不是掉回推荐流）。
 */
internal object Dy2SearchMemo {
    var q = ""
    var submitted = ""
    var sort = 0
    var list: List<DouyinApi.Post> = emptyList()
    var userCard: Dy2Api.SearchUser? = null
    var offset = 0
    var hasMore = false
    var note = ""
    var gridIndex = 0
    var gridOffset = 0

    fun clearResult() {
        list = emptyList()
        userCard = null
        offset = 0
        hasMore = false
        note = ""
        gridIndex = 0
        gridOffset = 0
    }
}

/**
 * 抖新里的搜索页：热搜榜 + 搜索历史 + 联想词 + 结果（综合 / 最新）。
 *
 * 交互按官方来：还没输入就看热搜和历史，一输入就出联想，点任意一条立刻搜，
 * 结果按三列铺，点开就从这条开始刷。
 */
@Composable
internal fun Dy2SearchPage(
    onClose: () -> Unit,
    onLogin: () -> Unit,
    onPlay: (List<DouyinApi.Post>, Int) -> Unit,
    /** ★ 25.63.19：点搜索结果里的用户卡（头像/昵称）进他的个人空间 */
    onOpenUser: (DouyinApi.Post) -> Unit = {},
    /** ★ 25.63.40：从视频文案的 #话题 点进来时直接搜这个词 */
    seedQuery: String = "",
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    // ★ 25.63.41：搜索页自己接管系统返回 —— 手势/返回键先关搜索页，绝不能穿过去退分区。
    //   以前只靠 Dy2Feed 那一个分层 BackHandler，一旦它因为别的原因没生效（或被外层抢先），
    //   一次手势返回就直接掉回推荐流首页，搜索页还盖在上面没关。现在这一层由搜索页自己注册，
    //   组合最靠后 → OnBackPressedDispatcher 里优先级最高，一定是「先关搜索，再谈退分区」。
    BackHandler(enabled = true) { onClose() }

    // 搜索页是白底，状态栏图标必须切成深色（否则白图标压白底，时间都看不见）；
    // 退出时再切回浅色，因为在播放页是黑底白图标。
    val view = LocalView.current
    val activity = remember(ctx) { ctx.findActivity() }
    DisposableEffect(activity, view) {
        val c = activity?.window?.let { WindowCompat.getInsetsController(it, view) }
        c?.isAppearanceLightStatusBars = true
        onDispose { c?.isAppearanceLightStatusBars = false }
    }

    // ★ 25.63.11：首次组合从 memo 恢复（从搜索结果点进视频返回时）
    var q by remember { mutableStateOf(Dy2SearchMemo.q) }
    var submitted by remember { mutableStateOf(Dy2SearchMemo.submitted) }
    var sort by remember { mutableIntStateOf(Dy2SearchMemo.sort) }

    var hot by remember { mutableStateOf<List<Dy2Api.HotWord>>(emptyList()) }
    var sug by remember { mutableStateOf<List<String>>(emptyList()) }
    var hist by remember { mutableStateOf(Dy2SearchHist.list(ctx)) }

    var list by remember { mutableStateOf(Dy2SearchMemo.list) }
    var loading by remember { mutableStateOf(false) }
    var hasMore by remember { mutableStateOf(Dy2SearchMemo.hasMore) }
    var note by remember { mutableStateOf(Dy2SearchMemo.note) }
    // ★ 搜索翻页游标：用服务端返回的 next（而不是过滤后的 list.size）往下取。
    //   以前拿 list.size 当 offset，去重后条数变少，offset 就走不动，一直重复取同一批 →
    //   用户看到「搜索结果只有几条」。独立游标只增不减，才能一直往下滑一直有。
    var searchOffset by remember { mutableIntStateOf(Dy2SearchMemo.offset) }
    // ★ 第一行用户信息卡：搜人名时顶部展示头像/昵称/粉丝/作品/签名，参考官方搜索
    var userCard by remember { mutableStateOf(Dy2SearchMemo.userCard) }
    // 结果网格：恢复上次滚动位置（从视频返回时还停在原来那一屏）
    val grid = rememberLazyGridState(
        initialFirstVisibleItemIndex = Dy2SearchMemo.gridIndex,
        initialFirstVisibleItemScrollOffset = Dy2SearchMemo.gridOffset,
    )

    // 状态变化随时写回 memo，离开组合也不会丢现场
    LaunchedEffect(q, submitted, sort, list, userCard, searchOffset, hasMore, note) {
        Dy2SearchMemo.q = q
        Dy2SearchMemo.submitted = submitted
        Dy2SearchMemo.sort = sort
        Dy2SearchMemo.list = list
        Dy2SearchMemo.userCard = userCard
        Dy2SearchMemo.offset = searchOffset
        Dy2SearchMemo.hasMore = hasMore
        Dy2SearchMemo.note = note
    }
    LaunchedEffect(grid) {
        snapshotFlow { grid.firstVisibleItemIndex to grid.firstVisibleItemScrollOffset }
            .collect { (i, o) ->
                Dy2SearchMemo.gridIndex = i
                Dy2SearchMemo.gridOffset = o
            }
    }

    // 热搜：进页面取一次
    LaunchedEffect(Unit) {
        hot = runCatching { Dy2Api.hotSearch() }.getOrDefault(emptyList())
    }

    // 联想词：停手 250ms 再发，打字的时候不折腾网络
    LaunchedEffect(q, submitted) {
        if (submitted.isNotBlank() || q.isBlank()) {
            sug = emptyList()
            return@LaunchedEffect
        }
        delay(250)
        sug = runCatching { Dy2Api.suggest(q) }.getOrDefault(emptyList())
    }

    // ★ 用 state 记住「连续空页次数」，否则每次重组都被重置成 0，永远停不下来
    var emptyRuns by remember { mutableIntStateOf(0) }
    fun runSearch(word: String, newSort: Int = sort) {
        val w = word.trim()
        if (w.isBlank()) return
        submitted = w
        q = w
        sort = newSort
        emptyRuns = 0
        searchOffset = 0
        Dy2SearchHist.push(ctx, w)
        hist = Dy2SearchHist.list(ctx)
        loading = true
        note = ""
        list = emptyList()
        userCard = null
        Dy2SearchMemo.gridIndex = 0
        Dy2SearchMemo.gridOffset = 0
        scope.launch { runCatching { grid.scrollToItem(0) } }
        // 并行搜一个匹配用户，回来就挂在第一行（不挡视频结果）
        scope.launch {
            val u = runCatching { Dy2Api.searchUser(w) }.getOrNull()
            if (submitted == w) userCard = u
        }
        scope.launch {
            val f = runCatching { Dy2Api.search(w, newSort, 0) }.getOrNull()
            if (f == null) {
                note = if (Dy2Api.searchNeedLogin) "抖音网页搜索要登录才能搜（点下面登录）" else "没搜到（${Dy2Api.lastNote.take(50)}）"
                hasMore = false
            } else {
                list = f.list
                searchOffset = f.cursor.toInt()
                // 有数据就允许继续往下翻；服务端 has_more 缺字段也不至于只剩几条
                hasMore = f.hasMore || f.list.isNotEmpty()
                if (f.list.isEmpty()) note = "换个词试试"
            }
            loading = false
        }
    }

    // ★ 25.63.40：带话题词进来，第一帧就开始搜
    LaunchedEffect(seedQuery) {
        if (seedQuery.isNotBlank() && submitted != seedQuery) runSearch(seedQuery)
    }

    fun loadMore() {
        if (loading || !hasMore || submitted.isBlank()) return
        loading = true
        scope.launch {
            // ★ offset 用独立游标（服务端 next），不去重用过滤后的 list.size，
            //   否则去重后条数变少会卡在同一批，搜索结果永远只有几条。
            val f = runCatching { Dy2Api.search(submitted, sort, searchOffset) }.getOrNull()
            if (f != null) {
                val old = list.map { it.id }.toSet()
                val add = f.list.filter { it.id !in old }
                list = list + add
                // 游标只往大走，即便这一批全是重复也继续往后取，不会原地打转
                searchOffset = maxOf(searchOffset, f.cursor.toInt())
                // 连续两次只拿回重复/空，才真的停，防止无意义地一直请求
                emptyRuns = if (add.isEmpty()) emptyRuns + 1 else 0
                hasMore = (f.hasMore || f.list.isNotEmpty()) && emptyRuns < 2
            } else hasMore = false
            loading = false
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(DyColors.page)
            .padding(top = topInset),
    ) {
        // 顶栏：返回 + 输入框 + 搜索
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(36.dp).clip(CircleShape).clickable { onClose() },
                contentAlignment = Alignment.Center,
            ) { AppIcon(Icons.AutoMirrored.Rounded.ArrowBack, DyColors.t1, 20.dp) }
            Spacer(Modifier.width(4.dp))
            Row(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(18.dp))
                    .background(DyColors.field)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(Icons.Rounded.Search, DyColors.t3, 17.dp)
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f)) {
                    if (q.isEmpty()) {
                        BasicText(
                            "搜视频 / 用户 / 话题",
                            style = AppText.normal(13f, FontWeight.Normal).copy(color = DyColors.t4),
                        )
                    }
                    BasicTextField(
                        value = q,
                        onValueChange = {
                            q = it
                            if (it.isBlank()) submitted = ""
                        },
                        singleLine = true,
                        textStyle = AppText.normal(13.5f).copy(color = DyColors.t1),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (q.isNotEmpty()) {
                    Box(
                        Modifier.size(20.dp).clip(CircleShape).clickable {
                            q = ""
                            submitted = ""
                            list = emptyList()
                            userCard = null
                            searchOffset = 0
                            hasMore = false
                            note = ""
                            Dy2SearchMemo.clearResult()
                        },
                        contentAlignment = Alignment.Center,
                    ) { AppIcon(Icons.Rounded.Close, DyColors.t4, 14.dp) }
                }
            }
            Spacer(Modifier.width(8.dp))
            BasicText(
                "搜索",
                style = AppText.normal(13.5f, FontWeight.Medium)
                    .copy(color = if (q.isBlank()) DyColors.t4 else AppColors.accent),
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = q.isNotBlank()) { runSearch(q) }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }

        when {
            // ① 已经搜了：结果
            submitted.isNotBlank() -> {
                // 频道：官方是「文字 + 选中下面一条小横线」，不是药丸
                Row(
                    Modifier.fillMaxWidth().padding(start = 6.dp, end = 14.dp, top = 2.dp, bottom = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Dy2Tab("综合", sort == 0) { if (sort != 0) runSearch(submitted, 0) }
                    Dy2Tab("最新", sort == 2) { if (sort != 2) runSearch(submitted, 2) }
                }
                if (note.isNotBlank() && list.isEmpty() && !loading) {
                    BasicText(
                        note,
                        style = AppText.normal(12f, FontWeight.Normal).copy(color = DyColors.t3),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                // 网页版搜索对游客一律回 2483「请先登录」，所以这里直接给个登录口，
                // 不用让用户自己猜为什么搜不出来
                if (Dy2Api.searchNeedLogin && list.isEmpty() && !loading) {
                    BasicText(
                        "登录抖音",
                        style = AppText.normal(13f).copy(color = Color.White),
                        modifier = Modifier
                            .padding(horizontal = 16.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color(0xFFFE2C55))
                            .clickable { onLogin() }
                            .padding(horizontal = 18.dp, vertical = 8.dp),
                    )
                }
                // ★ 真正监听滚动：以前 LaunchedEffect 只在 list.size 变化时跑一次，
                //   滑到底根本不会再触发 loadMore → 搜出来只有几条就「到底」。
                //   现在用 snapshotFlow 一直盯着最后可见项，滑近底部就补下一页。
                LaunchedEffect(grid) {
                    snapshotFlow {
                        val last = grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                        last to list.size
                    }.collect { (last, n) ->
                        if (n > 0 && last >= n - 6 && hasMore && !loading) loadMore()
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (list.isEmpty() && loading) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { RotatingLoader() }
                    } else {
                        // 双列卡片，和官方搜索结果页一个样子：
                        // 封面 3:4 圆角、左下角压点赞数，封面下面两行标题 + 作者
                        LazyVerticalGrid(
                            state = grid,
                            columns = GridCells.Fixed(2),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                                start = 8.dp,
                                end = 8.dp,
                                top = 6.dp,
                                bottom = 12.dp,
                            ),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            val uc = userCard
                            if (uc != null) {
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    SearchUserCard(
                                        u = uc,
                                        works = list.filter { it.author == uc.name },
                                        onPlay = onPlay,
                                        onOpenUser = {
                                            if (uc.secUid.isNotBlank()) {
                                                onOpenUser(
                                                    DouyinApi.Post(
                                                        id = "",
                                                        title = "",
                                                        cover = "",
                                                        play = "",
                                                        author = uc.name,
                                                        authorAvatar = uc.avatar,
                                                        likes = "",
                                                        comments = "",
                                                        secUid = uc.secUid,
                                                    ),
                                                )
                                            }
                                        },
                                    )
                                }
                            }
                            items(list.size) { i ->
                                val p = list[i]
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { onPlay(list, i) },
                                ) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(3f / 4f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(DyColors.field),
                                    ) {
                                        if (p.cover.isNotBlank()) {
                                            AsyncImage(
                                                model = p.cover,
                                                contentDescription = null,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        }
                                    }
                                    BasicText(
                                        p.title.ifBlank { " " },
                                        style = AppText.normal(13f, FontWeight.Normal)
                                            .copy(color = DyColors.t1),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = 5.dp, start = 1.dp, end = 1.dp),
                                    )
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(top = 3.dp, bottom = 2.dp, start = 1.dp, end = 1.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        if (p.author.isNotBlank()) {
                                            AppIcon(Icons.Rounded.Person, DyColors.t3, 11.dp)
                                            Spacer(Modifier.width(3.dp))
                                            BasicText(
                                                p.author,
                                                style = AppText.normal(11f, FontWeight.Normal)
                                                    .copy(color = DyColors.t3),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false),
                                            )
                                        }
                                        // ★ 搜索结果带发布时间（和视频流一致：x天前 / 具体日期）
                                        if (p.createTime > 0L) {
                                            Spacer(Modifier.width(4.dp))
                                            BasicText(
                                                fmtDate(p.createTime),
                                                style = AppText.normal(10f, FontWeight.Normal)
                                                    .copy(color = DyColors.t4),
                                                maxLines = 1,
                                            )
                                        }
                                        Spacer(Modifier.weight(1f))
                                        if (p.likes.isNotBlank()) {
                                            AppIcon(Icons.Rounded.FavoriteBorder, DyColors.t4, 11.dp)
                                            Spacer(Modifier.width(3.dp))
                                            BasicText(
                                                p.likes,
                                                style = AppText.normal(10.5f, FontWeight.Normal)
                                                    .copy(color = DyColors.t4),
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                            if (loading && list.isNotEmpty()) {
                                item {
                                    Box(
                                        Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                        contentAlignment = Alignment.Center,
                                    ) { RotatingLoader(size = 16.dp) }
                                }
                            }
                        }
                    }
                }
            }

            // ② 正在输入：联想词
            q.isNotBlank() -> {
                val lstate = rememberLazyListState()
                LazyColumn(state = lstate, modifier = Modifier.weight(1f).fillMaxWidth()) {
                    items(sug.size) { i ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { runSearch(sug[i]) }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AppIcon(Icons.Rounded.Search, DyColors.t4, 15.dp)
                            Spacer(Modifier.width(10.dp))
                            BasicText(
                                sug[i],
                                style = AppText.normal(13.5f).copy(color = DyColors.t1),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (sug.isEmpty()) {
                        item {
                            BasicText(
                                "按「搜索」找「$q」",
                                style = AppText.normal(12.5f, FontWeight.Normal).copy(color = DyColors.t3),
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                }
            }

            // ③ 空态：历史 + 热搜
            else -> {
                LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    if (hist.isNotEmpty()) {
                        item {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                BasicText(
                                    "搜索历史",
                                    style = AppText.title(13.5f).copy(color = DyColors.t1),
                                )
                                Spacer(Modifier.weight(1f))
                                BasicText(
                                    "清空",
                                    style = AppText.normal(11.5f, FontWeight.Normal).copy(color = DyColors.t3),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            Dy2SearchHist.clear(ctx)
                                            hist = emptyList()
                                        }
                                        .padding(horizontal = 6.dp, vertical = 4.dp),
                                )
                            }
                        }
                        items(hist.size) { i ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { runSearch(hist[i]) }
                                    .padding(horizontal = 16.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AppIcon(Icons.Rounded.History, DyColors.t4, 15.dp)
                                Spacer(Modifier.width(10.dp))
                                BasicText(
                                    hist[i],
                                    style = AppText.normal(13f).copy(color = DyColors.t1),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    item {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BasicText("抖音热搜", style = AppText.title(14f).copy(color = DyColors.t1))
                        }
                    }
                    if (hot.isEmpty()) {
                        item {
                            Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                                RotatingLoader(size = 16.dp)
                            }
                        }
                    }
                    items(hot.size) { i ->
                        val h = hot[i]
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { runSearch(h.word) }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BasicText(
                                (i + 1).toString(),
                                style = AppText.numbers(12.5f).copy(
                                    color = if (i < 3) AppColors.accent else DyColors.t4,
                                ),
                                modifier = Modifier.width(22.dp),
                            )
                            BasicText(
                                h.word,
                                style = AppText.normal(13.5f).copy(color = DyColors.t1),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (h.hot.isNotBlank()) {
                                Spacer(Modifier.width(8.dp))
                                BasicText(
                                    h.hot,
                                    style = AppText.normal(11f, FontWeight.Normal).copy(color = DyColors.t3),
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(navBottom))
    }
}

private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c != null) {
        if (c is Activity) return c
        if (c !is ContextWrapper) return null
        c = c.baseContext
    }
    return null
}
/** 搜索人名时第一行的用户信息卡（参考官方：头像、昵称、粉丝/作品数、签名、关注按钮、作品缩略图） */
@Composable
private fun SearchUserCard(
    u: Dy2Api.SearchUser,
    works: List<DouyinApi.Post>,
    onPlay: (List<DouyinApi.Post>, Int) -> Unit,
    onOpenUser: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var followed by remember(u.secUid) { mutableStateOf(DyFollow.state(u.secUid) == true) }
    var busy by remember { mutableStateOf(false) }
    // ★ 25.63.19：作品墙改成横向滑动。搜索结果里同作者的视频通常只有两三条，
    //   进卡时后台拉一次他的作品墙（和进空间同一条接口），凑够一排能滑的。
    var wall by remember(u.secUid) { mutableStateOf(works) }
    LaunchedEffect(u.secUid) {
        if (u.secUid.isBlank()) return@LaunchedEffect
        val more = runCatching { Dy2Api.userPosts(u.secUid, 0L) }.getOrNull()?.list.orEmpty()
        if (more.isNotEmpty()) {
            val seen = HashSet<String>()
            wall = (works + more).filter { it.id.isNotBlank() && seen.add(it.id) }
        }
    }
    // ★ 25.63.24：搜索卡同样核对一次关注状态，不留「关注过却显示未关注」
    LaunchedEffect(u.secUid) {
        if (u.secUid.isBlank()) return@LaunchedEffect
        val st = runCatching { Dy2Api.followState(u.secUid) }.getOrNull() ?: return@LaunchedEffect
        followed = st
        DyFollow.remember(u.secUid, st)
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(DyColors.field)
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(DyColors.page)
                    .clickable(enabled = u.secUid.isNotBlank()) { onOpenUser() },
                contentAlignment = Alignment.Center,
            ) {
                if (u.avatar.isNotBlank()) {
                    AsyncImage(
                        model = u.avatar,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    AppIcon(Icons.Rounded.Person, DyColors.t3, 26.dp)
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(
                Modifier
                    .weight(1f)
                    .clickable(enabled = u.secUid.isNotBlank()) { onOpenUser() },
            ) {
                BasicText(
                    u.name,
                    style = AppText.title(15.5f).copy(color = Color(0xFFFE2C55)),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                BasicText(
                    buildString {
                        if (u.fans.isNotBlank()) append("${u.fans} 粉丝")
                        if (u.works.isNotBlank()) {
                            if (isNotEmpty()) append(" · ")
                            append("${u.works} 个视频")
                        }
                    },
                    style = AppText.normal(11.5f, FontWeight.Normal).copy(color = DyColors.t2),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (u.signature.isNotBlank()) {
                    Spacer(Modifier.height(3.dp))
                    BasicText(
                        u.signature.replace("\n", " "),
                        style = AppText.normal(11.5f, FontWeight.Normal).copy(color = DyColors.t3),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            BasicText(
                when {
                    busy -> "…"
                    followed -> "已关注"
                    else -> "关注"
                },
                style = AppText.normal(12.5f, FontWeight.Medium).copy(
                    color = if (followed) DyColors.t2 else Color.White,
                ),
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (followed) Color(0x14000000) else Color(0xFFFE2C55))
                    .clickable(enabled = !busy && u.secUid.isNotBlank()) {
                        val want = !followed
                        busy = true
                        scope.launch {
                            val ok = runCatching { Dy2Api.follow(u.secUid, want) }.getOrDefault(false)
                            if (ok) {
                                followed = want
                                DyFollow.remember(u.secUid, want)
                            }
                            busy = false
                        }
                    }
                    .padding(horizontal = 14.dp, vertical = 7.dp),
            )
        }
        if (wall.isNotEmpty()) {
            Spacer(Modifier.height(9.dp))
            // ★ 25.63.19：作品墙横向滑动（固定宽卡片），不再是死板的三等分
            androidx.compose.foundation.lazy.LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(wall.size) { i ->
                    val p = wall[i]
                    Box(
                        Modifier
                            .width(116.dp)
                            .aspectRatio(4f / 3f)
                            .clip(RoundedCornerShape(7.dp))
                            .background(DyColors.page)
                            .clickable { onPlay(wall, i) },
                    ) {
                        if (p.cover.isNotBlank()) {
                            AsyncImage(
                                model = p.cover,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 搜索结果页顶部的频道项：文字 + 选中时下面一条粉色小横线（官方那套） */
@Composable
private fun Dy2Tab(text: String, selected: Boolean, onClick: () -> Unit) {
    Column(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BasicText(
            text,
            style = AppText.normal(if (selected) 15f else 14f, if (selected) FontWeight.SemiBold else FontWeight.Normal)
                .copy(color = if (selected) DyColors.t1 else DyColors.t2),
        )
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier
                .size(width = 16.dp, height = 2.5.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(if (selected) AppColors.accent else Color.Transparent),
        )
    }
}
