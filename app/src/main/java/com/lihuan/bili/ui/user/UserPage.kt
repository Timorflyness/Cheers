package com.lihuan.bili.ui.user

import androidx.activity.compose.BackHandler
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.Icons
import com.lihuan.bili.data.Prefs
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import com.lihuan.bili.data.BiliApi
import com.lihuan.bili.data.DynamicEntry
import com.lihuan.bili.data.FollowStore
import com.lihuan.bili.data.SearchUser
import com.lihuan.bili.data.Session
import com.lihuan.bili.data.VideoItem
import com.lihuan.bili.ui.components.DurationBadge
import com.lihuan.bili.ui.components.AppIcon
import com.lihuan.bili.ui.components.FeedImage
import com.lihuan.bili.ui.components.HintBox
import com.lihuan.bili.ui.components.LoadingRow
import com.lihuan.bili.ui.components.FeedSkeleton
import com.lihuan.bili.ui.components.PageScaffold
import com.lihuan.bili.ui.components.formatCount
import com.lihuan.bili.ui.components.formatDate
import com.lihuan.bili.ui.dynamic.atMids
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import kotlinx.coroutines.launch

/**
 * UP 主空间：头部资料（粉丝/投稿/签名 + 关注按钮）、投稿列表、动态列表。
 * 粉丝数与签名拿不到时留空，不编数字。
 */
@Composable
fun UserPage(
    user: SearchUser,
    onBack: () -> Unit,
    onOpenVideo: (String, String) -> Unit,
    onOpenWeb: (String, String) -> Unit = { _, _ -> },
    onOpenDynamic: (DynamicEntry) -> Unit = {},
    // 空间页会留在视频/文章/动态详情底下不销毁。人不在这一层时不能抢返回键
    backActive: Boolean = true,
) {
    var tab by remember { mutableStateOf(0) }
    var fans by remember { mutableStateOf(user.fans) }
    var videos by remember { mutableStateOf(user.videos) }
    var sign by remember { mutableStateOf(user.sign) }
    var face by remember { mutableStateOf(user.face) }
    var name by remember { mutableStateOf(user.name) }
    // IP 属地：空间接口的 ip_location，拿不到就整段不显示
    var ipLocation by remember(user.mid) { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val imeKeyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val imeFocus = androidx.compose.ui.platform.LocalFocusManager.current

    // 退出空间页时把输入法和焦点一起收掉：否则返回上一层后键盘会莫名其妙再弹出来
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            runCatching {
                imeFocus.clearFocus(true)
                imeKeyboard?.hide()
            }
        }
    }

    // 关注状态一律以服务端的 x/relation 为准（attribute 2/6 = 已关注），
    // 本地缓存只在服务端还没答上来之前先顶一下
    var serverFollowing by remember(user.mid) { mutableStateOf<Boolean?>(null) }
    val following = serverFollowing ?: FollowStore.isFollowing(user.mid)
    val accent = AppColors.accent

    // 从视频页进来时只有 mid / 名称 / 头像，粉丝数、投稿数在这里补
    LaunchedEffect(user.mid) {
        if (user.mid <= 0L) return@LaunchedEffect
        serverFollowing = runCatching { BiliApi.followingOf(user.mid) }.getOrNull()
        FollowStore.ensure(listOf(user.mid))
        ipLocation = runCatching { BiliApi.userIpLocation(user.mid) }.getOrDefault("")
        runCatching {
            val card = BiliApi.userCard(user.mid)
            if (card != null) {
                if (card.fans > 0) fans = card.fans
                if (card.archives > 0) videos = card.archives
                if (sign.isBlank()) sign = card.sign
                if (face.isBlank()) face = card.face
                if (name.isBlank()) name = card.name
            } else {
                val (follower, _) = BiliApi.userStat(user.mid)
                if (follower > 0) fans = follower
            }
        }
    }

    var items by remember { mutableStateOf<List<VideoItem>>(emptyList()) }
    var page by remember { mutableStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var ended by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var sortMode by remember { mutableStateOf(0) }   // 0 最新发布 / 1 最多播放 / 2 时长最长
    // 从视频页点 UP 头像进来的：记着刚才看的是哪条，「动态」旁边给一键定位（22.76）
    val pinnedBvid = remember(user.mid) {
        if (UserLocate.mid == user.mid) UserLocate.bvid else ""
    }
    var locateHit by remember { mutableStateOf("") }
    LaunchedEffect(locateHit) {
        if (locateHit.isNotBlank()) {
            kotlinx.coroutines.delay(1800)
            locateHit = ""
        }
    }
    val listState = rememberLazyListState()
    // 投稿列表跟随设置里的「双列布局」，和首页、搜索、收藏用同一个口径
    val defaultColumns = com.lihuan.bili.ui.components.Adaptive.listColumns()
    var spaceColumns by remember { mutableStateOf(Prefs.int("space_columns", defaultColumns)) }
    val columns = spaceColumns
    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()

    var dynamics by remember { mutableStateOf<List<DynamicEntry>>(emptyList()) }
    var dynOffset by remember { mutableStateOf("") }
    var dynLoading by remember { mutableStateOf(false) }
    var dynEnded by remember { mutableStateOf(false) }
    // 空间动态的评论面板：和首页动态分区一样弹底部评论卡
    var commentEntry by remember { mutableStateOf<DynamicEntry?>(null) }

    // 投稿 / 动态 左右滑动切换：手势滑动与顶部标签双向同步
    val pagerState = androidx.compose.foundation.pager.rememberPagerState(pageCount = { 2 })
    LaunchedEffect(tab) {
        if (pagerState.currentPage != tab) pagerState.animateScrollToPage(tab)
    }
    LaunchedEffect(pagerState.currentPage) {
        if (tab != pagerState.currentPage) tab = pagerState.currentPage
    }

    // 投稿内搜索：点右上角放大镜展开输入框，服务端按关键词在该 UP 投稿里筛
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<VideoItem>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }

    fun runSearch() {
        val q = query.trim()
        if (q.isBlank()) {
            results = emptyList()
            searched = false
            return
        }
        searching = true
        searched = true
        scope.launch {
            val res = runCatching { BiliApi.userVideosSearch(user.mid, user.name, q) }
                .getOrDefault(emptyList())
            results = res
            searching = false
        }
    }

    fun closeSearch() {
        searchOpen = false
        query = ""
        results = emptyList()
        searched = false
        searching = false
    }
    var dynFailed by remember { mutableStateOf(false) }
    val dynState = rememberLazyListState()

    /** 服务端只认最新/最热，时长排序靠客户端，所以要一次多拿几页再排。 */
    fun orderOf(mode: Int): String = if (mode == 1) "click" else "pubdate"

    suspend fun loadVideos(next: Int, order: String): Boolean {
        if (loading) return false
        loading = true
        val pageItems = runCatching { BiliApi.userVideos(user.mid, user.name, next, order) }
            .getOrDefault(emptyList())
        if (pageItems.isEmpty()) {
            if (next == 1) failed = true else ended = true
        } else {
            items = if (next == 1) pageItems else items + pageItems.filter { new ->
                items.none { it.bvid == new.bvid }
            }
            page = next
            // 一页不满 20 条不等于没有下一页：空间接口里折叠/联合投稿会被跳过，
            // 只有真的拿到空页才算到底（上面 pageItems.isEmpty() 那一支）
        }
        loading = false
        return pageItems.isNotEmpty()
    }

    suspend fun reloadVideos() {
        items = emptyList()
        page = 0
        ended = false
        failed = false
        loading = false
        val order = orderOf(sortMode)
        // 必须先取数据再滚动：列表还没组合/没有子项时 scrollToItem 会一直等 measure，
        // 卡在这里后面的请求永远发不出去，页面就是一片空白
        val ok = loadVideos(1, order)
        runCatching { listState.scrollToItem(0) }
        runCatching { gridState.scrollToItem(0) }
        if (!ok) return
        if (sortMode == 2) {
            // 时长排序：先抓几页让排序有意义，剩下的随滚动继续补
            for (p in 2..6) {
                if (ended || page + 1 != p) break
                if (!loadVideos(p, order)) break
                kotlinx.coroutines.delay(260L)
            }
        }
    }

    suspend fun loadDynamics() {
        if (dynLoading || dynEnded) return
        dynLoading = true
        val result = runCatching { BiliApi.spaceDynamics(user.mid, dynOffset) }
        val (list, nextOffset) = result.getOrDefault(emptyList<DynamicEntry>() to "")
        if (list.isEmpty()) {
            if (dynamics.isEmpty()) dynFailed = true else dynEnded = true
        } else {
            dynamics = dynamics + list.filter { new -> dynamics.none { it.id == new.id } }
            dynOffset = nextOffset
            if (nextOffset.isBlank()) dynEnded = true
        }
        dynLoading = false
    }

    LaunchedEffect(user.mid) {
        dynamics = emptyList()
        dynOffset = ""
        dynEnded = false
        dynFailed = false
        reloadVideos()
    }

    var lastSort by remember { mutableStateOf(sortMode) }
    LaunchedEffect(sortMode) {
        if (lastSort != sortMode) {
            lastSort = sortMode
            reloadVideos()
        }
    }

    // 触底加载要单独挂在 listState 上：以前的写法把 loading/items.size 一起当 key，
    // 一进加载 loading 就翻成 true，effect 重启把正在跑的请求直接取消掉，
    // 结果永远只停在第 1 页（20 条），后面再也加载不出来
    LaunchedEffect(gridState) {
        snapshotFlow {
            val info = gridState.layoutInfo
            (info.visibleItemsInfo.lastOrNull()?.index ?: -1) to (info.totalItemsCount to items.size)
        }.collect { (last, counts) ->
            val total = counts.first
            if (total > 0 && last >= total - 3 && !loading && !ended && !failed && items.isNotEmpty()) {
                loadVideos(page + 1, orderOf(sortMode))
            }
        }
    }

    // 动态同样挂在列表滚动上，避免加载中 effect 重启把自己取消
    LaunchedEffect(dynState) {
        snapshotFlow {
            val info = dynState.layoutInfo
            (info.visibleItemsInfo.lastOrNull()?.index ?: -1) to info.totalItemsCount
        }.collect { (last, total) ->
            if (total > 0 && last >= total - 2 && !dynLoading && !dynEnded && dynamics.isNotEmpty()) {
                loadDynamics()
            }
        }
    }
    LaunchedEffect(tab, dynamics.size, dynFailed) {
        if (tab == 1 && dynamics.isEmpty() && !dynFailed) loadDynamics()
    }

    BackHandler(enabled = backActive) { onBack() }

    // 时长排序只在本地重排，服务端给的是最新发布
    val shown = remember(items, sortMode) {
        if (sortMode == 2) items.sortedByDescending { it.durationSec } else items
    }
    val searchingMode = searchOpen && searched
    val listItems = if (searchingMode) results else shown

    /**
     * 一键定位：切回投稿、必要时往后多翻几页，把刚才那条滚到眼前并高亮一下。
     * 找不到就只提示一句，不擅自把用户弹去别的页面。
     */
    fun locatePrevious() {
        val bv = pinnedBvid
        if (bv.isBlank()) return
        if (searchOpen) closeSearch()
        tab = 0
        scope.launch {
            if (items.isEmpty()) loadVideos(1, orderOf(sortMode))
            var extra = 0
            while (items.none { it.bvid == bv } && !ended && !failed && extra < 6) {
                loadVideos(page + 1, orderOf(sortMode))
                extra += 1
            }
            val nowList = if (sortMode == 2) items.sortedByDescending { it.durationSec } else items
            val idx = nowList.indexOfFirst { it.bvid == bv }
            if (idx >= 0) {
                runCatching { gridState.animateScrollToItem(idx) }
                locateHit = bv
            } else {
                Toast.makeText(context, "这条不在这位 UP 的投稿列表里", Toast.LENGTH_SHORT).show()
            }
        }
    }

    PageScaffold(title = name, onBack = onBack) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                // 空白处自己吃掉点击：以前这块透明，点在「动态」右边会直接漏到底下的首页继续观看卡（22.76）
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {},
        ) {
        Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FeedImage(face, Modifier.size(56.dp), CircleShape)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    BasicText(
                        name,
                        style = AppText.title(15f).copy(color = AppColors.primary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    BasicText(
                        buildString {
                            append("${formatCount(fans)} 粉丝")
                            if (videos > 0) append("  ·  ${formatCount(videos)} 投稿")
                        },
                        style = AppText.numbers(11.5f).copy(color = AppColors.secondary),
                    )
                    if (ipLocation.isNotBlank()) {
                        BasicText(
                            "IP属地：$ipLocation",
                            style = AppText.numbers(11.5f).copy(color = AppColors.secondary),
                        )
                    }
                    if (sign.isNotBlank()) {
                        BasicText(
                            sign,
                            style = AppText.normal(11.5f).copy(color = AppColors.secondary),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable {
                            if (!Session.isLogin || user.mid <= 0L) return@clickable
                            val target = !following
                            scope.launch {
                                val code = BiliApi.setFollow(user.mid, target)
                                if (code == 0L) {
                                    serverFollowing = target
                                    FollowStore.put(user.mid, target)
                                    Session.bumpProfile()
                                } else {
                                    // 失败就回到服务端原来的状态，不做乐观翻转
                                    serverFollowing = !target
                                    FollowStore.put(user.mid, !target)
                                    Toast.makeText(
                                        context,
                                        "${if (target) "关注" else "取消关注"}失败（$code）",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            }
                        }
                        .background(if (following) AppColors.card else accent)
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    BasicText(
                        if (following) "已关注" else "关注",
                        style = AppText.title(12f).copy(
                            color = if (following) AppColors.secondary else Color.White,
                            fontWeight = AppText.weight(FontWeight.Medium),
                        ),
                    )
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                UserTab("投稿 ${if (videos > 0) formatCount(videos) else ""}".trim(), tab == 0) { tab = 0 }
                Spacer(Modifier.width(20.dp))
                UserTab("动态", tab == 1) { tab = 1 }
                if (pinnedBvid.isNotBlank()) {
                    Spacer(Modifier.width(8.dp))
                    // 从视频页进来的：一下定位回刚才那条，省得在几百上千条投稿里翻（22.76）
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(accent.copy(alpha = 0.12f))
                            .clickable { locatePrevious() }
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    ) {
                        BasicText(
                            "↩ 刚才那条",
                            style = AppText.normal(10.5f).copy(color = accent),
                            maxLines = 1,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                if (tab == 0) {
                    // 单/双列就地切换，不动全局设置，下次进空间页沿用上次选择
                    Box(
                        Modifier.clip(CircleShape).clickable {
                            spaceColumns = if (spaceColumns <= 1) 2 else 1
                            Prefs.put("space_columns", spaceColumns)
                        }.padding(4.dp),
                    ) {
                        AppIcon(
                            if (spaceColumns <= 1) Icons.Rounded.GridView else Icons.Rounded.ViewAgenda,
                            AppColors.secondary,
                            18.dp,
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    SortChip(sortMode) { sortMode = (sortMode + 1) % 3 }
                    Spacer(Modifier.width(10.dp))
                    Box(
                        Modifier.clip(CircleShape).clickable {
                            if (searchOpen) closeSearch() else {
                                searchOpen = true
                                tab = 0
                            }
                        }.padding(4.dp),
                    ) {
                        AppIcon(Icons.Rounded.Search, AppColors.secondary, 18.dp)
                    }
                }
            }
            if (searchOpen) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        Modifier.weight(1f).clip(RoundedCornerShape(50)).background(AppColors.card)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppIcon(Icons.Rounded.Search, AppColors.secondary, 15.dp)
                        Spacer(Modifier.width(8.dp))
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) {
                                BasicText(
                                    "搜索这个 UP 主的投稿",
                                    style = AppText.normal(13f).copy(color = AppColors.secondary),
                                )
                            }
                            BasicTextField(
                                value = query,
                                onValueChange = { query = it },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                textStyle = AppText.normal(13f).copy(color = AppColors.primary),
                                cursorBrush = SolidColor(AppColors.accent),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { runSearch() }),
                            )
                        }
                        if (query.isNotEmpty()) {
                            AppIcon(
                                Icons.Rounded.Close,
                                AppColors.secondary,
                                15.dp,
                                modifier = Modifier.clickable { query = "" },
                            )
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    BasicText(
                        "搜索",
                        style = AppText.normal(12.5f).copy(color = AppColors.accent),
                        modifier = Modifier.clickable { runSearch() }.padding(vertical = 4.dp),
                    )
                }
            }

            androidx.compose.foundation.pager.HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                beyondViewportPageCount = 1,
            ) { page ->
            if (page == 0) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    modifier = Modifier.fillMaxSize(),
                    state = gridState,
                    contentPadding = PaddingValues(
                        start = 12.dp,
                        end = 12.dp,
                        top = 6.dp,
                        bottom = padding.calculateBottomPadding() + 24.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (searchingMode) {
                        if (results.isEmpty() && searching) {
                            item(span = { GridItemSpan(maxLineSpan) }) { com.lihuan.bili.ui.components.SearchSkeleton(count = 6) }
                        }
                        if (results.isEmpty() && !searching) {
                            item(span = { GridItemSpan(maxLineSpan) }) { HintBox("没搜到相关视频") }
                        }
                    } else {
                        if (items.isEmpty() && !loading && !searchingMode) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                HintBox(
                                    text = "暂时拿不到这个 UP 主的投稿",
                                    action = "重新加载",
                                    onAction = { scope.launch { reloadVideos() } },
                                )
                            }
                        }
                        if (items.isEmpty() && loading) {
                            item(span = { GridItemSpan(maxLineSpan) }) { com.lihuan.bili.ui.components.SearchSkeleton(count = 6) }
                        }
                    }
                    items(count = listItems.size, key = { i: Int -> "v" + listItems[i].bvid + "_" + i }) { i: Int ->
                        val item = listItems[i]
                        // 一键定位滚过去之后，这条套一圈淡粉底闪一下，一眼找到
                        Box(
                            if (locateHit == item.bvid) {
                                Modifier
                                    .background(AppColors.accent.copy(alpha = 0.16f), RoundedCornerShape(16.dp))
                                    .padding(3.dp)
                            } else {
                                Modifier
                            },
                        ) {
                            if (columns <= 1) {
                                UserVideoRow(item, onOpenVideo)
                            } else {
                                com.lihuan.bili.ui.components.SmallVideoCard(
                                    item = item,
                                    onClick = { onOpenVideo(item.bvid, item.title) },
                                    subtitle = "${formatCount(item.views)} 播放  ·  ${formatDate(item.pubDate)}",
                                )
                            }
                        }
                    }
                    if (!searchingMode && loading) item(span = { GridItemSpan(maxLineSpan) }) { LoadingRow() }
                    if (!searchingMode && ended && items.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { EndHint("没有更多了") }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    state = dynState,
                    contentPadding = PaddingValues(
                        start = 14.dp,
                        end = 14.dp,
                        top = 2.dp,
                        bottom = padding.calculateBottomPadding() + 24.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (dynamics.isEmpty() && dynFailed && !dynLoading) {
                        item { HintBox("这个 UP 主暂时没有可显示的动态") }
                    }
                    items(dynamics.size, key = { i -> "d" + dynamics[i].id + "_" + i }) { i ->
                        val entry = dynamics[i]
                        DynamicCard(
                            entry = entry,
                            onOpenVideo = { bvid, title -> onOpenVideo(bvid, title) },
                            onLike = { liked ->
                                val id = entry.id
                                scope.launch {
                                    val ok = BiliApi.likeDynamic(id, liked)
                                    if (ok) {
                                        dynamics = dynamics.map {
                                            if (it.id == id) it.copy(
                                                liked = liked,
                                                likes = (it.likes + if (liked) 1 else -1)
                                                    .coerceAtLeast(0L),
                                            ) else it
                                        }
                                    }
                                }
                            },
                            onOpenComment = { commentEntry = it },
                            onOpenWeb = onOpenWeb,
                            onOpenDynamic = onOpenDynamic,
                        )
                    }
                    if (dynLoading) item { LoadingRow() }
                    if (dynEnded && dynamics.isNotEmpty()) item { EndHint("没有更多了") }
                }
            }
            }
        }
        // 图片查看器：点动态里的图全屏看，双指缩放、长按保存
        com.lihuan.bili.ui.components.ImageViewerHost()
        }
    }

    // 动态评论：底部弹出真实评论，和首页动态分区同一套面板
    commentEntry?.let { entry ->
        com.lihuan.bili.ui.dynamic.DynamicCommentSheet(
            entry = entry,
            onBack = { commentEntry = null },
        )
    }
}

@Composable
private fun SortChip(mode: Int, onClick: () -> Unit) {
    val label = when (mode) {
        1 -> "最多播放"
        2 -> "时长最长"
        else -> "最新发布"
    }
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .background(AppColors.card)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        androidx.compose.foundation.Image(
            imageVector = Icons.Rounded.SwapVert,
            contentDescription = null,
            colorFilter = ColorFilter.tint(AppColors.secondary),
            modifier = Modifier.size(13.dp),
        )
        BasicText(label, style = AppText.numbers(11f).copy(color = AppColors.secondary))
    }
}

@Composable
private fun UserTab(text: String, selected: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BasicText(
            text,
            style = AppText.title(14f).copy(
                color = if (selected) AppColors.primary else AppColors.secondary,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            ),
        )
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier
                .width(if (selected) 16.dp else 0.dp)
                .height(3.dp)
                .clip(RoundedCornerShape(50))
                .background(AppColors.accent),
        )
    }
}

@Composable
private fun EndHint(text: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
        BasicText(text, style = AppText.numbers(11.5f).copy(color = AppColors.secondary))
    }
}

@Composable
private fun DynamicCard(
    entry: DynamicEntry,
    onOpenVideo: (String, String) -> Unit,
    onLike: (Boolean) -> Unit,
    onOpenComment: (DynamicEntry) -> Unit,
    onOpenWeb: (String, String) -> Unit = { _, _ -> },
    onOpenDynamic: (DynamicEntry) -> Unit = {},
) {
    // 单图真实比例：接口带宽高就按接口的来，没带就等图解码出来再定
    var decodedAspect by remember(entry.id) { mutableStateOf(0f) }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(AppColors.card)
            // 整块可点：专栏/图文进文章页，普通动态进动态详情（正文不截断、能看评论）
            // 多图图文例外：文章页只有一张封面，剩下的图在详情页才看得到
            .clickable {
                com.lihuan.bili.ui.components.Haptics.tick()
                if (entry.articleUrl.isNotBlank() && entry.images.size <= 1) {
                    onOpenWeb(entry.articleUrl, entry.articleTitle.ifBlank { "文章" })
                } else {
                    onOpenDynamic(entry)
                }
            }
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FeedImage(entry.authorFace, Modifier.size(26.dp), CircleShape)
            Spacer(Modifier.width(8.dp))
            BasicText(
                entry.authorName,
                style = AppText.title(12f).copy(color = AppColors.secondary),
                maxLines = 1,
            )
            Spacer(Modifier.weight(1f))
            BasicText(
                formatDate(entry.time),
                style = AppText.numbers(10.5f).copy(color = AppColors.secondary.copy(alpha = 0.7f)),
            )
        }
        if (entry.text.isNotBlank()) {
            com.lihuan.bili.ui.video.CommentText(
                text = entry.text,
                atMids = entry.atMids(),
                style = AppText.normal(13f).copy(color = AppColors.primary),
                maxLines = 6,
            )
        }
        if (entry.images.isNotEmpty()) {
            // 和首页动态分区同一套宫格：单图按真实比例铺满，多图按 2/3 列切方块；
            // 点开走图片查看器（可双指缩放、长按保存）
            val single = entry.images.size == 1
            val singleAspect = when {
                entry.imageW > 0 && entry.imageH > 0 ->
                    (entry.imageW.toFloat() / entry.imageH).coerceIn(0.62f, 2.2f)
                decodedAspect > 0f -> decodedAspect.coerceIn(0.62f, 2.2f)
                else -> 4f / 3f
            }
            val cols = when (entry.images.size) {
                1 -> 1
                2, 4 -> 2
                else -> 3
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                var rowIdx = 0
                entry.images.chunked(cols).forEach { rowItems ->
                    val base = rowIdx * cols
                    rowIdx++
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        rowItems.forEachIndexed { i, url ->
                            Box(
                                Modifier
                                    .weight(1f)
                                    .then(
                                        if (single) Modifier.aspectRatio(singleAspect)
                                        else Modifier.aspectRatio(1f)
                                    )
                                    .clip(RoundedCornerShape(10.dp))
                                    .then(
                                        // 文章卡里的封面不抢点击：整卡点了进文章
                                        if (entry.articleUrl.isNotBlank()) {
                                            Modifier
                                        } else {
                                            Modifier.clickable {
                                                com.lihuan.bili.ui.components.Haptics.tick()
                                                com.lihuan.bili.ui.components.ImageViewer.open(
                                                    entry.images, base + i,
                                                )
                                            }
                                        },
                                    ),
                            ) {
                                FeedImage(
                                    url,
                                    modifier = Modifier.fillMaxSize(),
                                    shape = RoundedCornerShape(10.dp),
                                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                    sharp = true,
                                    onSize = if (single) { w, h ->
                                        if (decodedAspect <= 0f) decodedAspect = w.toFloat() / h
                                    } else null,
                                )
                            }
                        }
                        repeat(cols - rowItems.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        // 专栏/图文动态：空间页以前这块只有文字和封面，整块点不动；
        // 补一张明确的「阅读全文」，落地页和官方一致（read/cv 或 opus）
        if (entry.articleUrl.isNotBlank()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(AppColors.primary.copy(alpha = 0.05f))
                    .clickable {
                        com.lihuan.bili.ui.components.Haptics.tick()
                        onOpenWeb(entry.articleUrl, entry.articleTitle.ifBlank { "文章" })
                    }
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    entry.articleTitle.ifBlank { "查看全文" },
                    style = AppText.normal(12.5f).copy(color = AppColors.primary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(6.dp))
                BasicText(
                    "阅读全文",
                    style = AppText.normal(11f).copy(color = AppColors.accent),
                )
                AppIcon(Icons.Rounded.KeyboardArrowRight, AppColors.accent, 15.dp)
            }
        }
        val video = entry.video
        if (video != null && video.bvid.isNotBlank()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onOpenVideo(video.bvid, video.title) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(width = 108.dp, height = 62.dp)) {
                    FeedImage(video.cover, Modifier.fillMaxSize(), RoundedCornerShape(8.dp))
                    Box(Modifier.align(Alignment.BottomEnd).padding(4.dp)) {
                        DurationBadge(video.durationSec)
                    }
                }
                Spacer(Modifier.width(9.dp))
                BasicText(
                    video.title,
                    style = AppText.title(12.5f).copy(color = AppColors.primary),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        // 转发的原动态：图文能直接点开看大图，视频能直接进播放页。
        // 以前这里只有一行灰字，分享别人的图文等于看不了。
        val fwImages = entry.forwardImages
        val fwVideo = entry.forwardVideo
        if (entry.forwardText.isNotBlank() || fwImages.isNotEmpty() || fwVideo != null) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (AppColors.isDark) Color(0xFF232325) else Color(0xFFF7F7F9))
                    .clickable {
                        com.lihuan.bili.ui.components.Haptics.tick()
                        when {
                            // 转发的原动态是专栏/图文：整块点开看原文，别只放大那张封面
                            entry.forwardUrl.isNotBlank() ->
                                onOpenWeb(
                                    entry.forwardUrl,
                                    entry.forwardTitle.ifBlank {
                                        entry.forwardAuthor.ifBlank { "文章" }
                                    },
                                )
                            fwVideo != null && fwVideo.bvid.isNotBlank() ->
                                onOpenVideo(fwVideo.bvid, fwVideo.title)
                            fwImages.isNotEmpty() ->
                                com.lihuan.bili.ui.components.ImageViewer.open(fwImages, 0)
                        }
                    }
                    .padding(9.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                BasicText(
                    "@${entry.forwardAuthor.ifBlank { "原作者" }}",
                    style = AppText.normal(11.5f).copy(color = AppColors.accent),
                    maxLines = 1,
                )
                // 转发的原文有标题（专栏/图文）就显在引用块里，和官方一样能看出是篇文章
                if (entry.forwardTitle.isNotBlank()) {
                    BasicText(
                        entry.forwardTitle,
                        style = AppText.title(13f).copy(color = AppColors.primary),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (entry.forwardText.isNotBlank()) {
                    BasicText(
                        entry.forwardText,
                        style = AppText.normal(12.5f).copy(color = AppColors.secondary),
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (entry.forwardUrl.isNotBlank()) {
                    BasicText(
                        "查看完整文章 ›",
                        style = AppText.normal(11f).copy(color = AppColors.accent),
                        maxLines = 1,
                    )
                }
                if (fwImages.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        var fwRow = 0
                        fwImages.chunked(3).forEach { rowItems ->
                            val base = fwRow * 3
                            fwRow++
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                rowItems.forEachIndexed { i, url ->
                                    Box(
                                        Modifier
                                            .weight(1f)
                                            .aspectRatio(1f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable {
                                                com.lihuan.bili.ui.components.Haptics.tick()
                                                com.lihuan.bili.ui.components.ImageViewer.open(
                                                    fwImages, base + i,
                                                )
                                            },
                                    ) {
                                        FeedImage(
                                            url,
                                            modifier = Modifier.fillMaxSize(),
                                            shape = RoundedCornerShape(8.dp),
                                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                            sharp = true,
                                        )
                                    }
                                }
                                repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
                if (fwVideo != null && fwVideo.bvid.isNotBlank()) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (AppColors.isDark) Color(0xFF2E2E30) else Color.White)
                            .clickable { onOpenVideo(fwVideo.bvid, fwVideo.title) }
                            .padding(5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FeedImage(
                            fwVideo.cover,
                            modifier = Modifier.width(92.dp).aspectRatio(16f / 9f),
                            shape = RoundedCornerShape(6.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            BasicText(
                                fwVideo.title.ifBlank { "视频" },
                                style = AppText.title(12f).copy(color = AppColors.primary),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (fwVideo.upName.isNotBlank()) {
                                BasicText(
                                    fwVideo.upName,
                                    style = AppText.normal(10.5f).copy(color = AppColors.secondary),
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
        // 和首页动态分区一致：点赞 + 评论，0 也把数字摆出来
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable {
                        com.lihuan.bili.ui.components.Haptics.tick()
                        onLike(!entry.liked)
                    }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(
                    if (entry.liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    if (entry.liked) AppColors.accent else AppColors.secondary,
                    17.dp,
                )
                if (entry.likes > 0L) {
                    Spacer(Modifier.width(4.dp))
                    BasicText(
                        formatCount(entry.likes),
                        style = AppText.normal(12f).copy(
                            color = if (entry.liked) AppColors.accent else AppColors.secondary,
                        ),
                    )
                }
            }
            Spacer(Modifier.width(16.dp))
            Row(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable {
                        com.lihuan.bili.ui.components.Haptics.tick()
                        onOpenComment(entry)
                    }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(Icons.Rounded.ChatBubbleOutline, AppColors.secondary, 16.dp)
                Spacer(Modifier.width(4.dp))
                BasicText(
                    formatCount(entry.comments),
                    style = AppText.normal(12f).copy(color = AppColors.secondary),
                )
            }
        }
    }
}

/** 空间投稿行：统一走 COUI 卡片（和首页/动态/收藏用的是同一套圆角与底色）。 */
@Composable
private fun UserVideoRow(item: VideoItem, onClick: (String, String) -> Unit) {
    var bounds by remember(item.bvid) { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    com.lihuan.bili.ui.components.CouiFeedCard(
        Modifier
            .fillMaxWidth()
            .onGloballyPositioned { bounds = it.boundsInWindow() }
            .clickable {
                com.lihuan.bili.ui.NavGeo.remember(bounds, item.cover)
                onClick(item.bvid, item.title)
            },
        contentPadding = 9.dp,
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(width = 128.dp, height = 76.dp)) {
                FeedImage(item.cover, Modifier.fillMaxSize(), RoundedCornerShape(12.dp))
                Box(Modifier.align(Alignment.BottomEnd).padding(5.dp)) {
                    DurationBadge(item.durationSec)
                }
            }
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BasicText(
                    item.title,
                    style = AppText.title(13f).copy(color = AppColors.primary),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                BasicText(
                    "${formatCount(item.views)} 播放  ·  ${formatDate(item.pubDate)}",
                    style = AppText.numbers(11f).copy(color = AppColors.secondary),
                )
            }
        }
    }
}
