package com.lihuan.bili.ui.search

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import com.lihuan.bili.ui.NavGeo
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lihuan.bili.data.PgcSeason
import com.lihuan.bili.ui.home.PgcCard
import com.lihuan.bili.data.BiliApi
import com.lihuan.bili.data.Prefs
import com.lihuan.bili.data.Settings
import com.lihuan.bili.data.FollowStore
import com.lihuan.bili.data.SearchUser
import com.lihuan.bili.data.VideoItem
import com.lihuan.bili.ui.components.AppIcon
import com.lihuan.bili.ui.components.DurationBadge
import com.lihuan.bili.ui.components.FeedImage
import com.lihuan.bili.ui.components.HintBox
import com.lihuan.bili.ui.components.LoadingRow
import com.lihuan.bili.ui.components.SearchSkeleton
import com.lihuan.bili.ui.components.formatCount
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import com.itos.coui.layout.Group
import com.itos.coui.chip.ChipTabRow
import com.itos.coui.chip.CouiChipTabItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TAB_ALL = 0
private const val TAB_USER = 1
private const val TAB_VIDEO = 2

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchPage(
    onBack: () -> Unit,
    onOpenVideo: (String, String) -> Unit,
    onOpenUser: (SearchUser) -> Unit = {},
    onOpenPgc: (Long, String) -> Unit = { _, _ -> },
    initialQuery: String = "",
    // 搜索页在进视频/空间/文章时会留在下面不销毁。人在上层时它必须交出返回键，
    // 否则上层页面按返回会被这里抢走，一次手势退好几层（"从空间返回直接掉到首页"就是这么来的）
    backActive: Boolean = true,
) {
    // 搜索页自己分两层：搜索框（历史/热搜/发现）→ 搜索结果。
    // 以前两屏共用一个 BackHandler，从结果页按返回会直接把整个搜索页弹掉、
    // 一下落到下面的动态页。现在结果这一层先退，再退才是离开搜索页。
    var resultOpen by remember { mutableStateOf(initialQuery.isNotBlank()) }
    var query by remember { mutableStateOf(initialQuery) }
    var submitted by remember { mutableStateOf("") }
    var videos by remember { mutableStateOf<List<VideoItem>>(emptyList()) }
    var users by remember { mutableStateOf<List<SearchUser>>(emptyList()) }
    var media by remember { mutableStateOf<List<PgcSeason>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var hot by remember { mutableStateOf<List<Pair<String, Long>>>(emptyList()) }
    // 官方落地页那三段：热搜 / 搜索历史 / 搜索发现
    var history by remember { mutableStateOf(readSearchHistory()) }
    var discover by remember { mutableStateOf<List<String>>(emptyList()) }
    var hotAll by remember { mutableStateOf(false) }
    var tab by remember { mutableStateOf(TAB_ALL) }
    var preview by remember { mutableStateOf<List<VideoItem>>(emptyList()) }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var page by remember { mutableIntStateOf(1) }
    var end by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    // 相关视频的排序 / 时长：order 走官方接口（click=按热度，pubdate=按日期）
    var sortOrder by remember { mutableStateOf("totalrank") }
    // 时长筛选：0 全部、1 十分钟内、2 十到三十分钟、3 三十到六十分钟、4 一小时以上
    var durBucket by remember { mutableIntStateOf(0) }
    var durOpen by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    // 搜索结果跟随设置里的「双列布局」：关掉就单列大行，开着按屏幕宽度 2~4 列
    // 结果页右上角那颗小图标可以在本页临时切单列 / 双列，不动全局设置
    var colsOverride by remember { mutableIntStateOf(0) }
    val columns = if (colsOverride > 0) colsOverride else com.lihuan.bili.ui.components.Adaptive.listColumns()
    val flipColumns: () -> Unit = { colsOverride = if (columns > 1) 1 else 2 }
    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val chipBackdrop = com.itos.coui.backdrop.rememberCouiBackdrop()

    BackHandler(enabled = backActive) {
        if (resultOpen) {
            // 先退回搜索框这一层：清掉结果、关键词留在输入框里，键盘重新顶出来
            resultOpen = false
            submitted = ""
            videos = emptyList()
            users = emptyList()
            media = emptyList()
            preview = emptyList()
            error = ""
            end = false
            loadingMore = false
            scope.launch {
                runCatching { listState.scrollToItem(0) }
                runCatching { gridState.scrollToItem(0) }
            }
            keyboard?.show()
            runCatching { focus.requestFocus() }
        } else {
            onBack()
        }
    }

    // 进搜索页就把键盘顶出来：先等首帧完成焦点申请，再显式调起输入法（部分机型 focus 不会自动弹）。
    // 但从空间页/视频等下一层「返回」回来时不算：那时页面会被重建，以前一退回来就必弹键盘
    LaunchedEffect(Unit) {
        // 进入搜索页先清掉上一条卡片残留的共用几何，避免点进视频时从错误矩形拉伸
        NavGeo.clear()
        val poppedBack = com.lihuan.bili.ui.NavClock.justPoppedBack()
        if (initialQuery.isBlank() && !poppedBack) {
            runCatching { focus.requestFocus() }
            delay(120)
            runCatching { focus.requestFocus() }
            keyboard?.show()
        }
        if (poppedBack) runCatching { focusManager.clearFocus(true) }
        hot = runCatching { BiliApi.hotSearch(20) }.getOrDefault(emptyList())
        discover = nextDiscover(hot)
    }

    // 边打字边给搜索建议，停手 260ms 才发请求，避免把接口打成筛子
    LaunchedEffect(query, submitted) {
        val term = query.trim()
        if (term.isBlank() || term == submitted) {
            suggestions = emptyList()
        } else {
            delay(260)
            suggestions = runCatching { BiliApi.searchSuggest(term) }.getOrDefault(emptyList())
        }
    }

    // 切排序 / 时长：从第一页重新拉，列表回到顶部
    fun applyFilter(order: String, dur: Int) {
        if (sortOrder == order && durBucket == dur) return
        sortOrder = order
        durBucket = dur
        val keyword = submitted
        if (keyword.isBlank()) return
        page = 1
        end = false
        loadingMore = false
        scope.launch {
            val result = runCatching { BiliApi.search(keyword, 1, order, dur) }
                .getOrDefault(BiliApi.SearchResult())
            videos = result.videos
            // 到底没到底看服务端给的总页数，别用「这页不满 20 条」猜：
            // 有些词的首页只回几条，猜错就再也不会往后翻，用户只能看到一屏
            end = result.videos.isEmpty() || (result.pages > 0 && result.pages <= 1)
            error = if (result.videos.isEmpty()) result.error.ifBlank { "没有找到「$keyword」相关的内容" } else ""
            runCatching { listState.scrollToItem(0) }
            runCatching { gridState.scrollToItem(0) }
        }
    }

    fun runSearch(text: String, asLayer: Boolean = true) {
        val keyword = text.trim()
        if (keyword.isEmpty() || loading) return
        resultOpen = asLayer && keyword.isNotBlank()
        query = keyword
        submitted = keyword
        // 无痕模式下不往本地写历史，这次搜的词一关页面就没了
        if (!Settings.searchIncognito) {
            pushSearchHistory(keyword)
            history = readSearchHistory()
        }
        keyboard?.hide()
        // 直接搜 BV 号：不走向搜索接口，直接进那个视频页（页面本身不算多出一层结果）
        val bvid = Regex("BV[0-9A-Za-z]{10}").find(keyword)?.value
        if (bvid != null) {
            resultOpen = false
            onOpenVideo(bvid, "")
            return
        }
        tab = TAB_ALL
        preview = emptyList()
        page = 1
        end = false
        scope.launch {
            loading = true
            error = ""
            var result = runCatching { BiliApi.search(keyword, 1, sortOrder, durBucket) }
                .getOrElse { BiliApi.SearchResult(error = it.message.orEmpty()) }
            // 首屏不满就顺手把第二页也拉进来：有些关键词第一页只回五六条，
            // 用户一进来就看到「已经到底了」，跟官方差得远
            if (result.videos.size in 1..11 && (result.pages == 0 || result.pages > 1)) {
                val second = runCatching { BiliApi.search(keyword, 2, sortOrder, durBucket) }
                    .getOrDefault(BiliApi.SearchResult())
                if (second.videos.isNotEmpty() || second.users.isNotEmpty()) {
                    result = result.copy(
                        videos = (result.videos + second.videos).distinctBy { it.bvid },
                        users = (result.users + second.users).distinctBy { it.mid },
                        pages = if (second.pages > 0) second.pages else result.pages,
                    )
                    page = 2
                }
            }
            videos = result.videos
            users = result.users
            // 番剧 / 影视单独搜一遍：搜「鬼灭」时视频区可能全是二创，正片得单独拿到
            media = runCatching { com.lihuan.bili.data.PgcApi.search(keyword) }.getOrDefault(emptyList())
            end = result.videos.isEmpty() || (result.pages > 0 && result.pages <= page)
            error = if (result.videos.isEmpty() && result.users.isEmpty() && media.isEmpty()) {
                result.error.ifBlank { "没有找到「$keyword」相关的内容" }
            } else {
                ""
            }
            loading = false
            runCatching { listState.scrollToItem(0) }
            runCatching { gridState.scrollToItem(0) }
        }
    }

    val loadMore: () -> Unit = {
        if (!loadingMore && !loading && !end && submitted.isNotEmpty()) {
            loadingMore = true
            scope.launch {
                var next = page
                var got = 0
                var streak = 0
                // 一页可能整页都是「首页那批」的重排，单翻一页看着像没加载；
                // 一口气往后翻最多 4 页，翻出新条目就停，真到底才收工
                while (streak < 4) {
                    next += 1
                    val result = runCatching {
                        BiliApi.search(submitted, next, sortOrder, durBucket)
                    }.getOrDefault(BiliApi.SearchResult())
                    val addVideos = result.videos.filter { v -> videos.none { it.bvid == v.bvid } }
                    val addUsers = result.users.filter { u -> users.none { it.mid == u.mid } }
                    if (addVideos.isNotEmpty()) videos = videos + addVideos
                    if (addUsers.isNotEmpty()) users = users + addUsers
                    page = next
                    got += addVideos.size
                    if (result.pages > 0 && next >= result.pages) {
                        end = true
                        break
                    }
                    if (result.videos.isEmpty() && result.users.isEmpty()) {
                        end = true
                        break
                    }
                    if (got > 0) break
                    streak += 1
                }
                // 连翻四页全是重复：当作到底，别让用户一直看到同一屏
                if (got == 0 && !end) end = true
                loadingMore = false
            }
        }
    }

    // 滑到底自动续页；手动「加载更多」只作为兜底
    val nearBottom by remember {
        androidx.compose.runtime.derivedStateOf {
            val info = gridState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            info.totalItemsCount > 0 && last >= info.totalItemsCount - 3
        }
    }
    LaunchedEffect(nearBottom, loadingMore, loading, end, videos.size) {
        if (nearBottom && !loadingMore && !loading && !end && submitted.isNotBlank()) loadMore()
    }

    // 从动态里点话题标签进来，直接带着关键词搜一次（这一屏不留「空的搜索框」中间层）
    LaunchedEffect(initialQuery) {
        if (initialQuery.isNotBlank() && submitted != initialQuery) runSearch(initialQuery, asLayer = false)
    }

    // 综合页那张 UP 主卡要带 TA 的三个最新投稿
    val topUser = users.firstOrNull()
    LaunchedEffect(submitted, topUser?.mid) {
        val user = topUser ?: return@LaunchedEffect
        FollowStore.ensure(listOf(user.mid))
        preview = runCatching { BiliApi.userVideos(user.mid, user.name, 1).take(3) }
            .getOrDefault(emptyList())
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(AppColors.page)
            // 整页要自己吃掉空白处的点击：不加这层的话，点顶栏右边那片空地和状态栏，
            // 事件会漏到下面那层首页标题栏上，正好砸在骰子上——搜索页会莫名弹出盲盒
            .pointerInput(Unit) {
                detectTapGestures(onTap = {
                    keyboard?.hide()
                    focusManager.clearFocus()
                })
            }
            .imePadding(),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 6.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(50))
                    .clickable { onBack() },
                contentAlignment = Alignment.Center,
            ) {
                AppIcon(Icons.Rounded.ArrowBack, AppColors.primary, 20.dp)
            }
            Row(
                Modifier
                    .weight(1f)
                    .height(36.dp)
                    .clip(RoundedCornerShape(50))
                    .background(AppColors.card)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(Icons.Rounded.Search, AppColors.secondary, 16.dp)
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        BasicText(
                            if (Settings.searchIncognito) "无痕搜索，不留记录" else "搜索视频、UP主",
                            style = AppText.normal(13f).copy(color = AppColors.secondary),
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                        singleLine = true,
                        textStyle = AppText.normal(13f).copy(color = AppColors.primary),
                        cursorBrush = SolidColor(AppColors.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { runSearch(query) }),
                    )
                }
                // 无痕开关：亮着就不写搜索历史（热搜 / 搜索发现不受影响）
                val incognito = Settings.searchIncognito
                Box(
                    Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(if (incognito) AppColors.accent.copy(alpha = 0.14f) else Color.Transparent)
                        .clickable {
                            Settings.searchIncognito = !incognito
                            Settings.persistAll()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    AppIcon(
                        if (incognito) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        if (incognito) AppColors.accent else AppColors.secondary,
                        15.dp,
                    )
                }
            }
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(AppColors.accent)
                    .clickable { runSearch(query) }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                BasicText("搜索", style = AppText.normal(12.5f).copy(color = Color.White))
            }
        }

        // 搜索页的 tab：综合 / 用户 / 视频（COUI 胶囊标签，和首页一致）
        if (submitted.isNotEmpty() && !loading && error.isBlank()) {
            ChipTabRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp),
                items = listOf(
                    CouiChipTabItem(TAB_ALL, "综合"),
                    CouiChipTabItem(TAB_USER, "用户"),
                    CouiChipTabItem(TAB_VIDEO, "视频"),
                ),
                selectedKey = tab,
                onSelectedKeyChange = { tab = (it as? Int) ?: tab },
                backdrop = chipBackdrop,
            )
        }

        when {
            loading -> androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth()) {
                SearchSkeleton()
            }

            submitted.isEmpty() -> {
                if (query.isNotBlank() && query.trim() != submitted && suggestions.isNotEmpty()) {
                    LazyColumn(Modifier.fillMaxSize(), state = listState) {
                        item {
                            BasicText(
                                "搜索建议",
                                modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 4.dp),
                                style = AppText.normal(11.5f).copy(color = AppColors.secondary),
                            )
                        }
                        items(suggestions, key = { "s" + it }) { word ->
                            SuggestRow(word) { runSearch(word) }
                        }
                    }
                } else LazyColumn(Modifier.fillMaxSize(), state = listState) {
                item {
                    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                        Group {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    BasicText(
                                        "bilibili 热搜",
                                        style = AppText.title(15f).copy(
                                            color = AppColors.primary,
                                            fontWeight = AppText.weight(FontWeight.SemiBold),
                                        ),
                                    )
                                    Spacer(Modifier.weight(1f))
                                    Row(
                                        Modifier
                                            .clip(RoundedCornerShape(50))
                                            .clickable { hotAll = !hotAll }
                                            .padding(start = 8.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        BasicText(
                                            if (hotAll) "收起" else "完整榜单",
                                            style = AppText.normal(11.5f).copy(color = AppColors.secondary),
                                        )
                                        AppIcon(Icons.Rounded.KeyboardArrowRight, AppColors.secondary, 13.dp)
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                val shownHot = if (hotAll) hot.take(20) else hot.take(10)
                                Row(Modifier.fillMaxWidth()) {
                                    Column(Modifier.weight(1f)) {
                                        shownHot.filterIndexed { index, _ -> index % 2 == 0 }
                                            .forEachIndexed { i, entry ->
                                                HotRowItem(i * 2 + 1, entry.first) { runSearch(entry.first) }
                                            }
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Column(Modifier.weight(1f)) {
                                        shownHot.filterIndexed { index, _ -> index % 2 == 1 }
                                            .forEachIndexed { i, entry ->
                                                HotRowItem(i * 2 + 2, entry.first) { runSearch(entry.first) }
                                            }
                                    }
                                }
                            }
                        }
                    }
                }
                if (hot.isEmpty()) item { LoadingRow("正在加载热搜…") }

                // 无痕只挡「搜索历史」这一段，热搜和搜索发现照常显示
                if (history.isNotEmpty() && !Settings.searchIncognito) {
                    item {
                        Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                            Group {
                                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        BasicText(
                                            "搜索历史",
                                            style = AppText.title(15f).copy(
                                                color = AppColors.primary,
                                                fontWeight = AppText.weight(FontWeight.SemiBold),
                                            ),
                                        )
                                        Spacer(Modifier.weight(1f))
                                        Box(
                                            Modifier
                                                .size(28.dp)
                                                .clip(CircleShape)
                                                .clickable { clearSearchHistory(); history = emptyList() },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            AppIcon(Icons.Rounded.Delete, AppColors.secondary, 15.dp)
                                        }
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    FlowRow(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        history.forEach { keyword ->
                                            SearchPill(
                                                keyword,
                                                onClick = { runSearch(keyword) },
                                                onLongClick = {
                                                    removeSearchHistory(keyword)
                                                    history = readSearchHistory()
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                        Group {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    BasicText(
                                        "搜索发现",
                                        style = AppText.title(15f).copy(
                                            color = AppColors.primary,
                                            fontWeight = AppText.weight(FontWeight.SemiBold),
                                        ),
                                    )
                                    Spacer(Modifier.weight(1f))
                                    Box(
                                        Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .clickable { discover = nextDiscover(hot) },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        AppIcon(Icons.Rounded.Refresh, AppColors.secondary, 15.dp)
                                    }
                                    Box(
                                        Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .clickable { discover = emptyList() },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        AppIcon(Icons.Rounded.VisibilityOff, AppColors.secondary, 15.dp)
                                    }
                                }
                                if (discover.isNotEmpty()) {
                                    Spacer(Modifier.height(6.dp))
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Column(
                                            Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            discover.filterIndexed { index, _ -> index % 2 == 0 }
                                                .forEach { keyword ->
                                                    SearchPill(keyword, Modifier.fillMaxWidth(), onClick = {
                                                        runSearch(keyword)
                                                    })
                                                }
                                        }
                                        Column(
                                            Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            discover.filterIndexed { index, _ -> index % 2 == 1 }
                                                .forEach { keyword ->
                                                    SearchPill(keyword, Modifier.fillMaxWidth(), onClick = {
                                                        runSearch(keyword)
                                                    })
                                                }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item { Spacer(Modifier.height(28.dp)) }
            }
            }

            error.isNotBlank() -> HintBox(error)

            else -> LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                modifier = Modifier.fillMaxSize(),
                state = gridState,
                contentPadding = PaddingValues(horizontal = if (columns <= 1) 0.dp else 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(if (columns <= 1) 0.dp else 6.dp),
            ) {
                if (tab == TAB_ALL) {
                    val user = topUser
                    if (user != null) {
                        item(span = { GridItemSpan(maxLineSpan) }) { SearchUserCard(user, preview, submitted, onOpenUser, onOpenVideo) }
                    }
                    if (media.isNotEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            BasicText(
                                "番剧 · 影视",
                                modifier = Modifier.padding(start = 4.dp, top = 6.dp, bottom = 2.dp),
                                style = AppText.title(13.5f).copy(
                                    color = AppColors.primary,
                                    fontWeight = AppText.weight(FontWeight.SemiBold),
                                ),
                            )
                        }
                        items(media.size, key = { "m" + media[it].seasonId }) { i ->
                            val season = media[i]
                            PgcCard(season = season, columns = columns) {
                                onOpenPgc(season.seasonId, season.title)
                            }
                        }
                    }
                    if (videos.isNotEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            SortHeader(
                                title = "相关视频",
                                order = sortOrder,
                                dur = durBucket,
                                durOpen = durOpen,
                                onToggleDur = { durOpen = !durOpen },
                                onPick = { o, d -> durOpen = false; applyFilter(o, d) },
                                columns = columns,
                                onToggleColumns = flipColumns,
                            )
                        }
                        if (durOpen) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                DurationRow(durBucket) { d ->
                                    durOpen = false
                                    applyFilter(sortOrder, d)
                                }
                            }
                        }
                        items(videos.size, key = { "v" + videos[it].bvid }) { i ->
                            val item = videos[i]
                            SearchVideoCell(item, submitted, columns) { onOpenVideo(item.bvid, item.title) }
                        }
                    }
                    if (user == null && videos.isEmpty() && media.isEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) { HintBox("没有找到「$submitted」相关的内容") }
                    }
                } else if (tab == TAB_USER) {
                    if (users.isEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) { HintBox("没有找到相关的 UP 主") }
                    }
                    items(users.size, key = { "u" + users[it].mid }) { i -> SearchUserRow(users[i], onOpenUser) }
                } else {
                    if (videos.isEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) { HintBox("没有找到相关的视频") }
                    } else {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            SortHeader(
                                title = null,
                                order = sortOrder,
                                dur = durBucket,
                                durOpen = durOpen,
                                onToggleDur = { durOpen = !durOpen },
                                onPick = { o, d -> durOpen = false; applyFilter(o, d) },
                                columns = columns,
                                onToggleColumns = flipColumns,
                            )
                        }
                        if (durOpen) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                DurationRow(durBucket) { d ->
                                    durOpen = false
                                    applyFilter(sortOrder, d)
                                }
                            }
                        }
                    }
                    items(videos.size, key = { "v" + videos[it].bvid }) { i ->
                        val item = videos[i]
                        SearchVideoCell(item, submitted, columns) { onOpenVideo(item.bvid, item.title) }
                    }
                }
                if (videos.isNotEmpty() || users.isNotEmpty() || media.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        // 只保留加载瞬间的提示，不摆「加载更多」按钮和「已经到底了」
                        if (loadingMore) LoadingRow("加载中…")
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) { Spacer(Modifier.height(28.dp)) }
            }
        }
    }
}

@Composable
private fun SuggestRow(text: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(Icons.Rounded.Search, AppColors.secondary, 15.dp)
        Spacer(Modifier.width(10.dp))
        BasicText(
            text,
            style = AppText.normal(13.5f).copy(color = AppColors.primary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 搜索排序那一行：标题 + 按时长 / 按热度 / 按日期，选中的那颗变粉。 */
@Composable
private fun SortHeader(
    title: String?,
    order: String,
    dur: Int,
    durOpen: Boolean,
    onToggleDur: () -> Unit,
    onPick: (String, Int) -> Unit,
    columns: Int = 2,
    onToggleColumns: () -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 9.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (title != null) {
            BasicText(title, style = AppText.title(13.5f).copy(color = AppColors.primary))
        }
        Spacer(Modifier.width(10.dp))
        Row(
            Modifier
                .weight(1f)
                .horizontalScroll(androidx.compose.foundation.rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SortChip("综合", order == "totalrank") { onPick("totalrank", dur) }
            SortChip("最多播放", order == "click") {
                onPick(if (order == "click") "totalrank" else "click", dur)
            }
            SortChip("最新发布", order == "pubdate") {
                onPick(if (order == "pubdate") "totalrank" else "pubdate", dur)
            }
            SortChip("最多收藏", order == "stow") {
                onPick(if (order == "stow") "totalrank" else "stow", dur)
            }
            SortChip(durationLabel(dur), dur > 0 || durOpen) { onToggleDur() }
        }
        // 单列 / 双列切换：现在是双列就画三条横杠（提示切单列），单列就画 2×2 方块
        Box(
            Modifier
                .padding(start = 6.dp)
                .size(30.dp)
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(9.dp))
                .clickable(
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                    indication = null,
                ) { onToggleColumns() },
            contentAlignment = Alignment.Center,
        ) {
            GridToggleIcon(multi = columns > 1)
        }
    }
}

/** 时长筛选展开的那一排；再点一次当前档位就回到全部。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DurationRow(cur: Int, onPick: (Int) -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        listOf(0, 1, 2, 3, 4).forEach { d ->
            SortChip(durationLabel(d).let { if (d == 0) "全部时长" else it }, cur == d) {
                onPick(if (cur == d) 0 else d)
            }
        }
    }
}

/** 单列 / 双列那颗小图标：双列画两行方块，单列画三条横杠，都是主题粉。 */
@Composable
private fun GridToggleIcon(multi: Boolean) {
    val tint = AppColors.accent
    androidx.compose.foundation.Canvas(Modifier.size(16.dp)) {
        val w = size.width
        val h = size.height
        val gap = w * 0.16f
        if (multi) {
            val barH = (h - gap * 2f) / 3f
            repeat(3) { i ->
                drawRect(
                    color = tint,
                    topLeft = androidx.compose.ui.geometry.Offset(0f, i * (barH + gap)),
                    size = androidx.compose.ui.geometry.Size(w, barH),
                )
            }
        } else {
            val cellW = (w - gap) / 2f
            val cellH = (h - gap) / 2f
            for (r in 0..1) for (c in 0..1) {
                drawRect(
                    color = tint,
                    topLeft = androidx.compose.ui.geometry.Offset(c * (cellW + gap), r * (cellH + gap)),
                    size = androidx.compose.ui.geometry.Size(cellW, cellH),
                )
            }
        }
    }
}

private fun durationLabel(d: Int): String = when (d) {
    1 -> "10分内"
    2 -> "10-30分"
    3 -> "30-60分"
    4 -> "60分以上"
    else -> "按时长"
}

@Composable
private fun SortChip(label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (active) AppColors.accent else AppColors.card)
            .clickable { onClick() }
            .padding(horizontal = 9.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            label,
            style = AppText.normal(11.5f).copy(color = if (active) Color.White else AppColors.secondary),
        )
    }
}

/** 官方综合页顶部那张 UP 主卡：资料 + 已关注 + 三个投稿预览 + 查看全部。 */
@Composable
private fun SearchUserCard(
    user: SearchUser,
    preview: List<VideoItem>,
    keyword: String,
    onOpenUser: (SearchUser) -> Unit,
    onOpenVideo: (String, String) -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(AppColors.card)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FeedImage(
                user.face,
                Modifier.size(54.dp).clip(CircleShape).clickable { onOpenUser(user) },
                CircleShape,
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                BasicText(
                    highlighted(user.name, keyword),
                    modifier = Modifier.clickable { onOpenUser(user) },
                    style = AppText.title(14.5f).copy(
                        color = AppColors.primary,
                        fontWeight = AppText.weight(FontWeight.SemiBold),
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                BasicText(
                    buildString {
                        append("${formatCount(user.fans)} 粉丝")
                        if (user.videos > 0) append("  ·  ${formatCount(user.videos)} 个视频")
                    },
                    style = AppText.numbers(11.5f).copy(color = AppColors.secondary),
                )
                if (user.sign.isNotBlank()) {
                    BasicText(
                        user.sign,
                        style = AppText.normal(11f).copy(color = AppColors.secondary.copy(alpha = 0.8f)),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable { onOpenUser(user) }
                    .background(AppColors.secondary.copy(alpha = 0.14f))
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            ) {
                BasicText(
                    if (FollowStore.isFollowing(user.mid)) "已关注" else "关注",
                    style = AppText.title(11.5f).copy(
                        color = AppColors.secondary,
                        fontWeight = AppText.weight(FontWeight.Medium),
                    ),
                )
            }
        }
        if (preview.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                preview.forEach { item ->
                    var bounds by remember { mutableStateOf(Rect.Zero) }
                    Column(
                        Modifier.weight(1f).clickable { NavGeo.remember(bounds, item.cover); onOpenVideo(item.bvid, item.title) },
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(Modifier.fillMaxWidth().height(62.dp).onGloballyPositioned { bounds = it.boundsInWindow() }) {
                            FeedImage(item.cover, Modifier.fillMaxSize(), RoundedCornerShape(8.dp))
                            Box(Modifier.align(Alignment.BottomStart).padding(4.dp)) {
                                DurationBadge(item.durationSec)
                            }
                        }
                        BasicText(
                            item.title,
                            style = AppText.normal(10.5f).copy(color = AppColors.secondary),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable { onOpenUser(user) }
                .padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                "查看全部" + if (user.videos > 0) "${formatCount(user.videos)}个视频" else "视频",
                style = AppText.title(12f).copy(color = AppColors.primary),
            )
            AppIcon(Icons.Rounded.KeyboardArrowRight, AppColors.secondary, 14.dp)
        }
    }
}

@Composable
private fun SearchUserRow(user: SearchUser, onOpenUser: (SearchUser) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(AppColors.card)
            .clickable { onOpenUser(user) }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FeedImage(user.face, Modifier.size(46.dp), CircleShape)
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            BasicText(
                user.name,
                style = AppText.title(13.5f).copy(color = AppColors.primary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            BasicText(
                "${formatCount(user.fans)} 粉丝  ·  ${formatCount(user.videos)} 投稿" +
                    if (user.sign.isNotBlank()) "  ·  ${user.sign}" else "",
                style = AppText.numbers(11f).copy(color = AppColors.secondary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 搜索结果的一条：单列是横向大行（标题关键词标粉），双列换成封面网格卡。 */
@Composable
private fun SearchVideoCell(
    item: VideoItem,
    keyword: String,
    columns: Int,
    onClick: () -> Unit,
) {
    if (columns <= 1) {
        SearchVideoRow(item, keyword, onClick)
    } else {
        com.lihuan.bili.ui.components.SmallVideoCard(
            item = item,
            onClick = onClick,
            // 封面左下角已经有播放量了，这里别再重复：名后跟发布时间（2026.12.6），
            // 走卡片默认那套「已关注标 + UP 名 + 日期」
            subtitle = null,
        )
    }
}

/** 视频结果行：标题里命中关键词的部分标成粉色（官方就是这么标的）。 */
@Composable
private fun SearchVideoRow(item: VideoItem, keyword: String, onClick: () -> Unit) {
    var bounds by remember { mutableStateOf(Rect.Zero) }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(AppColors.card)
            .clickable { NavGeo.remember(bounds, item.cover); onClick() }
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width = 132.dp, height = 79.dp).onGloballyPositioned { bounds = it.boundsInWindow() }) {
            FeedImage(item.cover, Modifier.fillMaxSize(), RoundedCornerShape(10.dp))
            Box(Modifier.align(Alignment.BottomEnd).padding(4.dp)) { DurationBadge(item.durationSec) }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            BasicText(
                highlighted(item.title, keyword),
                style = AppText.title(13f).copy(color = AppColors.primary),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            // UP 名单独一行，播放量和日期放第二行：三个挤一行末尾会被截断，
            // 连年份都看不见（列表宽度就这么点）
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (item.upName.isNotBlank()) {
                    BasicText(
                        item.upName,
                        style = AppText.numbers(11f).copy(color = AppColors.secondary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicText(
                    buildString {
                        append("${formatCount(item.views)} 播放")
                        if (item.pubDate > 0) append("  ·  ${dayLabel(item.pubDate)}")
                    },
                    style = AppText.numbers(11f).copy(color = AppColors.secondary.copy(alpha = 0.85f)),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 把标题里出现关键词的片段染成粉色（大小写不敏感，支持多处命中）。 */
@Composable
private fun highlighted(text: String, keyword: String): AnnotatedString {
    if (keyword.isBlank() || text.isBlank()) return AnnotatedString(text)
    val accent = SpanStyle(color = AppColors.accent)
    return buildAnnotatedString {
        var index = 0
        val lowerKeyword = keyword.lowercase()
        val lowerText = text.lowercase()
        while (index < text.length) {
            val hit = lowerText.indexOf(lowerKeyword, index)
            if (hit < 0) {
                append(text.substring(index))
                break
            }
            if (hit > index) append(text.substring(index, hit))
            withStyle(accent) { append(text.substring(hit, hit + keyword.length)) }
            index = hit + keyword.length
        }
    }
}

private fun dayLabel(timestamp: Long): String {
    if (timestamp <= 0L) return ""
    val zone = java.time.ZoneId.systemDefault()
    val date = java.time.Instant.ofEpochSecond(timestamp).atZone(zone).toLocalDate()
    // 统一成官方那种 2026-12-06，不再出现「有的带年份、有的不带」
    return "%04d-%02d-%02d".format(date.year, date.monthValue, date.dayOfMonth)
}

private const val HISTORY_KEY = "search_history"

private fun readSearchHistory(): List<String> =
    Prefs.str(HISTORY_KEY).split('\n').map { it.trim() }.filter { it.isNotEmpty() }

private fun pushSearchHistory(keyword: String) {
    val list = listOf(keyword) + readSearchHistory().filterNot { it == keyword }
    Prefs.put(HISTORY_KEY, list.take(12).joinToString("\n"))
}

private fun clearSearchHistory() {
    Prefs.put(HISTORY_KEY, "")
}

/** 长按某条历史删掉它，其余顺序不动 */
private fun removeSearchHistory(keyword: String) {
    Prefs.put(HISTORY_KEY, readSearchHistory().filterNot { it == keyword }.joinToString("\n"))
}

private fun nextDiscover(hot: List<Pair<String, Long>>): List<String> {
    if (hot.isEmpty()) return emptyList()
    val pool = hot.map { it.first }.distinct()
    return pool.shuffled().take(10)
}

@Composable
private fun HotRowItem(rank: Int, text: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(start = 2.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            rank.toString(),
            style = AppText.numbers(12f).copy(
                color = if (rank <= 3) AppColors.accent else AppColors.secondary.copy(alpha = 0.6f),
                fontWeight = if (rank <= 3) FontWeight.SemiBold else FontWeight.Normal,
            ),
            modifier = Modifier.width(18.dp),
        )
        BasicText(
            text,
            style = AppText.normal(13f).copy(color = AppColors.primary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** COUI 风格的胶囊：浅灰底 + 全圆角，替代原来那块实心白卡。给了 onLongClick 就长按触发 */
@Composable
private fun SearchPill(
    text: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val gesture = if (onLongClick == null) {
        Modifier.clickable(onClick = onClick)
    } else {
        Modifier.pointerInput(text) {
            detectTapGestures(
                onTap = { onClick() },
                onLongPress = {
                    com.lihuan.bili.ui.components.Haptics.tap()
                    onLongClick()
                },
            )
        }
    }
    Box(
        modifier
            .clip(RoundedCornerShape(50))
            .background(AppColors.secondary.copy(alpha = 0.10f))
            .then(gesture)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        BasicText(
            text,
            style = AppText.normal(12.5f).copy(color = AppColors.primary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}