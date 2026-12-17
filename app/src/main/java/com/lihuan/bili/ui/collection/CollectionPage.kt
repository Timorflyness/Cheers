package com.lihuan.bili.ui.collection

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lihuan.bili.data.BiliApi
import com.lihuan.bili.data.FavFolder
import com.lihuan.bili.data.Session
import com.lihuan.bili.data.VideoItem
import com.lihuan.bili.ui.components.AppIcon
import com.lihuan.bili.ui.components.CouiConfirmDialog
import com.lihuan.bili.ui.components.CouiFeedCard
import com.lihuan.bili.ui.components.CouiInputDialog
import com.lihuan.bili.ui.components.CouiListCard
import com.lihuan.bili.ui.components.DurationBadge
import com.lihuan.bili.ui.components.FeedImage
import com.lihuan.bili.ui.components.HintBox
import com.lihuan.bili.ui.components.LoadingRow
import com.lihuan.bili.ui.components.PageScaffold
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import kotlinx.coroutines.launch

@Composable
fun CollectionPage(
    kind: String,
    title: String,
    mediaId: Long,
    onBack: () -> Unit,
    onOpenVideo: (String) -> Unit,
) {
    var items by remember { mutableStateOf<List<VideoItem>>(emptyList()) }
    var folders by remember { mutableStateOf<List<FavFolder>>(emptyList()) }
    var openedFolder by remember { mutableStateOf<FavFolder?>(null) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }

    // 批量管理（历史 / 稍后再看）
    var editing by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var confirmClear by remember { mutableStateOf(false) }
    // 收藏夹的排序 / 搜索 / UP 主筛选
    var sort by remember { mutableIntStateOf(0) }          // 0 最近收藏, 1 最多播放
    var sortMode by remember { mutableIntStateOf(0) }      // 0 默认 1 时长升 2 时长降 3 UP 主
    var durFilter by remember { mutableIntStateOf(0) }     // 0 全部 1 5 分钟内 2 5~20 分钟 3 20 分钟以上
    var query by remember { mutableStateOf("") }
    var upFilter by remember { mutableStateOf("") }
    // 收藏夹管理
    var showNewFolder by remember { mutableStateOf(false) }
    var folderToDelete by remember { mutableStateOf<FavFolder?>(null) }
    // 收藏夹分页：接口一页 20 条，滚到底继续往下要，别再只显示第一页
    var favPn by remember { mutableIntStateOf(1) }
    var favEnd by remember { mutableStateOf(false) }
    var favMoreLoading by remember { mutableStateOf(false) }
    val gridState = rememberLazyGridState()

    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val currentTitle = openedFolder?.title ?: title
    val editable = kind == "history" || kind == "watchlater" ||
        (kind == "fav" && openedFolder != null)

    LaunchedEffect(kind, mediaId, openedFolder?.id, reload, sort) {
        loading = true
        failed = false
        // 换了收藏夹 / 换了排序：分页从头来
        favPn = 1
        favEnd = false
        favMoreLoading = false
        if (!Session.isLogin) {
            loading = false
            return@LaunchedEffect
        }
        when {
            kind == "history" -> {
                items = runCatching { BiliApi.history() }.getOrDefault(emptyList())
            }
            kind == "watchlater" -> {
                items = runCatching { BiliApi.watchLater() }.getOrDefault(emptyList())
            }
            else -> {
                val folderId = openedFolder?.id ?: mediaId.takeIf { it > 0 }
                if (folderId != null && folderId > 0) {
                    items = runCatching {
                        BiliApi.favVideos(folderId, 1, if (sort == 1) "view" else "mtime")
                    }.getOrDefault(emptyList())
                    favEnd = items.size < 20
                } else {
                    folders = runCatching { BiliApi.favFolders() }.getOrDefault(emptyList())
                }
            }
        }
        failed = if (kind == "fav") (folders.isEmpty() && items.isEmpty()) else items.isEmpty()
        loading = false
    }

    // 收藏夹续页：一页 20 条，滚到底再要下一页；某页不满 20 条就当到底了
    fun loadFavMore() {
        if (kind != "fav") return
        val folderId = openedFolder?.id ?: mediaId.takeIf { it > 0 } ?: return
        if (favEnd || favMoreLoading || loading) return
        favMoreLoading = true
        scope.launch {
            val next = favPn + 1
            val more = runCatching {
                BiliApi.favVideos(folderId, next, if (sort == 1) "view" else "mtime")
            }.getOrDefault(emptyList())
            if (more.isEmpty()) {
                favEnd = true
            } else {
                favPn = next
                val seen = items.map { it.bvid }.toHashSet()
                items = items + more.filter { it.bvid !in seen }
                if (more.size < 20) favEnd = true
            }
            favMoreLoading = false
        }
    }

    // 露出末尾 6 个格子就要下一页：不用真滚到最底
    LaunchedEffect(kind, openedFolder?.id, mediaId) {
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .collect { last ->
                val total = gridState.layoutInfo.totalItemsCount
                if (last >= 0 && total > 0 && last >= total - 6) loadFavMore()
            }
    }

    fun rowKey(item: VideoItem, index: Int): String =
        if (kind == "history") "k" + item.kid + "_" + index else "a" + item.aid + "_" + index

    // 打开一行：历史记录里带着「看的是哪一 P、看到第几秒」，多P合集（官方 App 里看的 P5）
    // 从这里点进去要直接落到那一 P，而不是回到 P1
    fun openRow(item: VideoItem) {
        if (item.bvid.isBlank()) return
        if (kind == "history") {
            com.lihuan.bili.AppController.resumeBvid = item.bvid
            com.lihuan.bili.AppController.resumeMs = item.views * 1000L
            com.lihuan.bili.AppController.resumeCid = item.cid
        }
        onOpenVideo(item.bvid)
    }

    fun deleteSelected() {
        val pickedIdx = items.indices.filter { rowKey(items[it], it) in selected }
        if (pickedIdx.isEmpty()) {
            editing = false
            return
        }
        val total = pickedIdx.size
        scope.launch {
            var failCode = 0L
            // 成功删掉的按下标记下来：一条失败不影响其余几条真的从列表里消失
            val gone = HashSet<Int>()
            if (kind == "history") {
                pickedIdx.forEach { i ->
                    val item = items[i]
                    val code = BiliApi.deleteHistory(item.kid, item.aid, item.business)
                    if (code == 0L) {
                        gone.add(i)
                    } else if (failCode == 0L) {
                        failCode = code
                    }
                }
            } else if (kind == "fav" && openedFolder != null) {
                val folderId = openedFolder?.id ?: mediaId
                pickedIdx.forEach { i ->
                    val item = items[i]
                    if (item.aid > 0L && BiliApi.favDeal(item.aid, emptyList(), listOf(folderId))) {
                        gone.add(i)
                    } else failCode = -1L
                }
            } else {
                pickedIdx.forEach { i ->
                    if (BiliApi.deleteWatchLater(items[i].aid)) gone.add(i) else failCode = -1L
                }
            }
            if (gone.isNotEmpty()) {
                items = items.filterIndexed { index, _ -> index !in gone }
            }
            when {
                gone.size == total -> android.widget.Toast.makeText(
                    context, "已删除 $total 条", android.widget.Toast.LENGTH_SHORT,
                ).show()
                // 部分成功：把失败条数和服务端 code 一起说出来，别只丢一句「稍后再试」
                gone.isNotEmpty() -> android.widget.Toast.makeText(
                    context,
                    "已删除 ${gone.size} 条，${total - gone.size} 条失败（$failCode）",
                    android.widget.Toast.LENGTH_LONG,
                ).show()
                else -> android.widget.Toast.makeText(
                    context,
                    when (failCode) {
                        -101L -> "删除失败：登录已失效，请重新登录"
                        -111L -> "删除失败：Cookie 校验没过，重新登录后再试"
                        -352L -> "删除失败：被风控拦了，稍后再试"
                        -400L -> "删除失败：这条记录服务端不认（-400）"
                        -1L -> "删除失败：网络没通，检查一下网络"
                        else -> "删除失败（$failCode）"
                    },
                    android.widget.Toast.LENGTH_LONG,
                ).show()
            }
            selected = emptySet()
            editing = false
        }
    }

    fun clearAll() {
        scope.launch {
            val ok = if (kind == "history") BiliApi.clearHistory() else BiliApi.clearWatchLater()
            if (ok) {
                items = emptyList()
                selected = emptySet()
                editing = false
                android.widget.Toast.makeText(context, "已清空", android.widget.Toast.LENGTH_SHORT).show()
            } else {
                android.widget.Toast.makeText(context, "清空失败，稍后再试", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    val ups = remember(items) {
        items.map { it.upName }.filter { it.isNotBlank() }.distinct().take(10)
    }
    val visible = remember(items, query, upFilter, sortMode, durFilter) {
        items
            .filter { query.isBlank() || it.title.contains(query, true) || it.upName.contains(query, true) }
            .filter { upFilter.isBlank() || it.upName == upFilter }
            .filter {
                when (durFilter) {
                    1 -> it.durationSec in 1..299
                    2 -> it.durationSec in 300..1199
                    3 -> it.durationSec >= 1200
                    else -> true
                }
            }
            .let { list ->
                when (sortMode) {
                    1 -> list.sortedBy { it.durationSec }
                    2 -> list.sortedByDescending { it.durationSec }
                    3 -> list.sortedWith(compareBy({ it.upName }, { it.title }))
                    else -> list
                }
            }
    }

    PageScaffold(
        title = if (editing) "已选 ${selected.size}" else currentTitle,
        onBack = {
            when {
                editing -> {
                    editing = false
                    selected = emptySet()
                }
                openedFolder != null -> openedFolder = null
                else -> onBack()
            }
        },
        actions = {
            if (editable && items.isNotEmpty() && !(kind == "fav" && openedFolder == null)) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable {
                            editing = !editing
                            if (!editing) selected = emptySet()
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        if (editing) "取消" else "编辑",
                        style = AppText.normal(12.5f).copy(color = AppColors.accent),
                    )
                }
            }
        },
    ) { padding ->
        if (!Session.isLogin) {
            Box(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
                HintBox("登录后可查看", "返回", onBack)
            }
            return@PageScaffold
        }
        Box(Modifier.fillMaxSize()) {
            val columns = com.lihuan.bili.ui.components.Adaptive.listColumns()
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                state = gridState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = if (kind == "fav" && openedFolder == null) 0.dp else 14.dp,
                    end = if (kind == "fav" && openedFolder == null) 0.dp else 14.dp,
                    top = padding.calculateTopPadding() + 6.dp,
                    bottom = padding.calculateBottomPadding() + if (editing) 90.dp else 24.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(if (kind == "fav" && openedFolder == null) 0.dp else 8.dp),
            ) {
                if (kind == "fav" && openedFolder == null) {
                    // 收藏夹是一排导航条目，不跟着内容网格切列，永远占满整行
                    item(key = "new_folder", span = { GridItemSpan(maxLineSpan) }) {
                        CouiListCard {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { showNewFolder = true }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AppIcon(Icons.Rounded.Add, AppColors.accent, 19.dp)
                                Spacer(Modifier.width(9.dp))
                                BasicText(
                                    "新建收藏夹",
                                    style = AppText.title(14f).copy(color = AppColors.accent),
                                )
                            }
                        }
                    }
                    items(folders.size, key = { i -> "f" + folders[i].id + "_" + i }, span = { GridItemSpan(maxLineSpan) }) { i ->
                        val folder = folders[i]
                        CouiListCard {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { openedFolder = folder },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    BasicText(
                                        folder.title,
                                        style = AppText.title(15f).copy(color = AppColors.primary),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.height(3.dp))
                                    BasicText(
                                        "${folder.count} 个视频",
                                        style = AppText.numbers(11.5f).copy(color = AppColors.secondary),
                                    )
                                }
                                Box(
                                    Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(50))
                                        .clickable { folderToDelete = folder },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    AppIcon(Icons.Rounded.Delete, AppColors.secondary, 16.dp)
                                }
                                AppIcon(Icons.Rounded.KeyboardArrowRight, AppColors.secondary, 18.dp)
                            }
                        }
                    }
                } else {
                    // 收藏夹：搜索 + 排序 + UP 主筛选；合集/历史也保留搜索
                    if (items.isNotEmpty()) {
                        item(key = "toolbar", span = { GridItemSpan(maxLineSpan) }) {
                            Column(Modifier.padding(horizontal = if (kind == "fav" && openedFolder == null) 16.dp else 0.dp)) {
                                SearchField(query) { query = it }
                                Spacer(Modifier.height(8.dp))
                                // 排序：默认 / 时长 / UP 主
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (kind == "fav") {
                                        item { Chip("最近收藏", sort == 0) { sort = 0 } }
                                        item { Chip("最多播放", sort == 1) { sort = 1 } }
                                    }
                                    item { Chip("默认", sortMode == 0) { sortMode = 0 } }
                                    item { Chip("时长↑", sortMode == 1) { sortMode = 1 } }
                                    item { Chip("时长↓", sortMode == 2) { sortMode = 2 } }
                                    item { Chip("UP 主", sortMode == 3) { sortMode = 3 } }
                                }
                                Spacer(Modifier.height(6.dp))
                                // 时长筛选
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    item { Chip("全部时长", durFilter == 0) { durFilter = 0 } }
                                    item { Chip("5 分钟内", durFilter == 1) { durFilter = 1 } }
                                    item { Chip("5~20 分钟", durFilter == 2) { durFilter = 2 } }
                                    item { Chip("20 分钟以上", durFilter == 3) { durFilter = 3 } }
                                }
                                Spacer(Modifier.height(6.dp))
                                // UP 主筛选
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(ups) { up ->
                                        Chip(up, upFilter == up) { upFilter = if (upFilter == up) "" else up }
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                            }
                        }
                    }
                    if (kind == "history" && items.isNotEmpty() && sortMode == 0 && durFilter == 0) {
                        historyGroups(visible).forEach { (label, list) ->
                            item(key = "h" + label, span = { GridItemSpan(maxLineSpan) }) {
                                DayHeader(label, list.size)
                            }
                            items(list.size, key = { i -> "c" + list[i].bvid + i }) { i ->
                                val item = list[i]
                                val index = items.indexOf(item)
                                val key = rowKey(item, index)
                                CollectionCell(
                                    item = item,
                                    columns = columns,
                                    showProgress = true,
                                    selectable = editing,
                                    checked = key in selected,
                                    onClick = {
                                        if (editing) selected = toggle(selected, key)
                                        else openRow(item)
                                    },
                                )
                            }
                        }
                    } else {
                        items(count = visible.size, key = { index -> "c" + visible[index].bvid + index }) { index ->
                            val item = visible[index]
                            val key = rowKey(item, index)
                            CollectionCell(
                                item = item,
                                columns = columns,
                                showProgress = kind == "history",
                                selectable = editing,
                                checked = key in selected,
                                onClick = {
                                    if (editing) selected = toggle(selected, key)
                                    else openRow(item)
                                },
                            )
                        }
                    }
                }

                if (loading) item(span = { GridItemSpan(maxLineSpan) }) { LoadingRow() }
                if (favMoreLoading) item(span = { GridItemSpan(maxLineSpan) }) { LoadingRow() }
                if (!loading && kind == "fav" && favEnd && items.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
                            BasicText(
                                "已经到底啦",
                                style = AppText.normal(11.5f).copy(color = AppColors.secondary),
                            )
                        }
                    }
                }
                if (!loading && failed && items.isEmpty() && folders.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) { HintBox("这里还没有内容", null, null) }
                }
                if (!loading && items.isNotEmpty() && visible.isEmpty() && query.isNotBlank()) {
                    item(span = { GridItemSpan(maxLineSpan) }) { HintBox("没有找到「$query」", null, null) }
                }
            }

            if (editing) {
                Row(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(AppColors.card)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        "全选",
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable {
                                val all = items.indices.map { rowKey(items[it], it) }.toSet()
                                selected = if (selected.size == all.size) emptySet() else all
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        style = AppText.normal(12.5f).copy(color = AppColors.secondary),
                    )
                    if (kind == "history" || kind == "watchlater") {
                        BasicText(
                            "清空",
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { confirmClear = true }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            style = AppText.normal(12.5f).copy(color = AppColors.secondary),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (selected.isEmpty()) AppColors.accent.copy(alpha = 0.4f) else AppColors.accent)
                            .clickable(enabled = selected.isNotEmpty()) { deleteSelected() }
                            .padding(horizontal = 18.dp, vertical = 8.dp),
                    ) {
                        BasicText(
                            "删除 ${selected.size}",
                            style = AppText.normal(12.5f, FontWeight.Medium).copy(color = Color.White),
                        )
                    }
                }
            }
        }
    }

    if (confirmClear) {
        CouiConfirmDialog(
            title = if (kind == "history") "清空全部观看历史？" else "清空稍后再看？",
            message = "清空后无法恢复",
            confirmText = "清空",
            onConfirm = { clearAll() },
            onDismiss = { confirmClear = false },
        )
    }

    if (showNewFolder) {
        CouiInputDialog(
            title = "新建收藏夹",
            placeholder = "给收藏夹起个名字",
            confirmText = "创建",
            maxLength = 30,
            onConfirm = { name ->
                scope.launch {
                    val (ok, message) = BiliApi.createFavFolder(name)
                    android.widget.Toast.makeText(
                        context,
                        if (ok) "收藏夹已创建" else message,
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                    if (ok) reload++
                }
            },
            onDismiss = { showNewFolder = false },
        )
    }

    folderToDelete?.let { folder ->
        CouiConfirmDialog(
            title = "删除「${folder.title}」？",
            message = "只删除收藏夹，里面的视频不会从收藏里消失",
            confirmText = "删除",
            onConfirm = {
                scope.launch {
                    val (ok, message) = BiliApi.deleteFavFolder(folder.id)
                    android.widget.Toast.makeText(
                        context,
                        if (ok) "收藏夹已删除" else message,
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                    if (ok) reload++
                }
            },
            onDismiss = { folderToDelete = null },
        )
    }
}

private fun toggle(set: Set<String>, key: String): Set<String> =
    if (key in set) set - key else set + key

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(50))
            .background(AppColors.card)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(Icons.Rounded.Search, AppColors.secondary, 15.dp)
        Spacer(Modifier.size(8.dp))
        Box(Modifier.weight(1f)) {
            if (query.isBlank()) {
                BasicText(
                    "搜索标题 / UP 主",
                    style = AppText.normal(12.5f).copy(color = AppColors.secondary.copy(alpha = 0.7f)),
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onChange,
                singleLine = true,
                textStyle = AppText.normal(12.5f).copy(color = AppColors.primary),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(AppColors.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotBlank()) {
            BasicText(
                "×",
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable { onChange("") }
                    .padding(horizontal = 6.dp),
                style = TextStyle(color = AppColors.secondary, fontSize = 14.sp),
            )
        }
    }
}

@Composable
private fun Chip(text: String, active: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (active) AppColors.accent.copy(alpha = 0.12f) else AppColors.card)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
    ) {
        BasicText(
            text,
            style = AppText.normal(11.5f).copy(color = if (active) AppColors.accent else AppColors.secondary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DayHeader(label: String, count: Int) {
    Row(
        Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 14.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            label,
            style = AppText.title(13f).copy(
                color = AppColors.primary,
                fontWeight = AppText.weight(FontWeight.SemiBold),
            ),
        )
        Spacer(Modifier.size(6.dp))
        BasicText(
            "$count",
            style = AppText.numbers(10.5f).copy(color = AppColors.secondary),
        )
    }
}

/** 按观看时间分天：今天 / 昨天 / 前天 / 更早的。 */
private fun historyGroups(items: List<VideoItem>): List<Pair<String, List<VideoItem>>> {
    val zone = java.time.ZoneId.systemDefault()
    val today = java.time.LocalDate.now()
    val labels = ArrayList<String>()
    val grouped = LinkedHashMap<String, MutableList<VideoItem>>()
    items.forEach { item ->
        val day = if (item.pubDate > 0L) {
            java.time.Instant.ofEpochSecond(item.pubDate).atZone(zone).toLocalDate()
        } else {
            today
        }
        val diff = today.toEpochDay() - day.toEpochDay()
        val label = when {
            diff <= 0L -> "今天"
            diff == 1L -> "昨天"
            diff == 2L -> "前天"
            diff < 7L -> "本周早些"
            else -> "更早"
        }
        if (label !in grouped) {
            grouped[label] = ArrayList()
            labels.add(label)
        }
        grouped.getValue(label).add(item)
    }
    return labels.map { it to (grouped.getValue(it) as List<VideoItem>) }
}

/**
 * 收藏/历史/合集页的单条渲染：单列沿用原来的横向大行（能看到「看到 xx:xx」这类细节），
 * 双列换成封面大图的网格卡。设置里的「双列布局」关掉时这里就是 1 列，全站统一单列。
 */
@Composable
private fun CollectionCell(
    item: VideoItem,
    columns: Int,
    showProgress: Boolean,
    selectable: Boolean,
    checked: Boolean,
    onClick: () -> Unit,
) {
    val ratio = if (showProgress && item.durationSec > 0 && item.views > 0) {
        (item.views.toFloat() / item.durationSec).coerceIn(0f, 1f)
    } else {
        0f
    }
    if (columns <= 1) {
        VideoRow(
            item = item,
            showProgress = showProgress,
            selectable = selectable,
            checked = checked,
            onClick = onClick,
        )
    } else {
        com.lihuan.bili.ui.components.SmallVideoCard(
            item = item,
            onClick = onClick,
            progress = ratio,
            selectable = selectable,
            checked = checked,
            subtitle = if (showProgress && item.views > 0) "看到 ${mmss(item.views.toInt())}" else null,
        )
    }
}

@Composable
private fun VideoRow(
    item: VideoItem,
    showProgress: Boolean,
    selectable: Boolean,
    checked: Boolean,
    onClick: () -> Unit,
) {
    CouiFeedCard(contentPadding = 10.dp) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selectable) {
                Box(
                    Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(if (checked) AppColors.accent else AppColors.card),
                    contentAlignment = Alignment.Center,
                ) {
                    if (checked) AppIcon(Icons.Rounded.Check, Color.White, 12.dp)
                }
                Spacer(Modifier.size(10.dp))
            }
            Box(Modifier.size(width = 118.dp, height = 70.dp)) {
                FeedImage(item.cover, Modifier.fillMaxSize(), RoundedCornerShape(10.dp))
                Box(Modifier.align(Alignment.BottomEnd).padding(5.dp)) { DurationBadge(item.durationSec) }
                if (showProgress && item.durationSec > 0 && item.views > 0) {
                    val ratio = (item.views.toFloat() / item.durationSec).coerceIn(0f, 1f)
                    Box(
                        Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth(ratio)
                            .height(2.5.dp)
                            .background(AppColors.accent, RoundedCornerShape(bottomStart = 10.dp, bottomEnd = 2.dp)),
                    )
                }
            }
            Spacer(Modifier.size(11.dp))
            Column(Modifier.weight(1f)) {
                BasicText(
                    item.title,
                    style = AppText.title(13.5f).copy(color = AppColors.primary),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText(
                        item.upName.ifBlank { " " },
                        style = AppText.normal(11.5f).copy(color = AppColors.secondary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (showProgress && item.views > 0) {
                        Spacer(Modifier.size(6.dp))
                        BasicText(
                            "看到 ${mmss(item.views.toInt())}",
                            style = AppText.numbers(10.5f).copy(color = AppColors.accent.copy(alpha = 0.85f)),
                        )
                    }
                }
            }
        }
    }
}

private fun mmss(seconds: Int): String {
    val s = seconds.coerceAtLeast(0)
    val m = s / 60
    val sec = s % 60
    return if (m >= 60) {
        "%d:%02d:%02d".format(m / 60, m % 60, sec)
    } else {
        "%d:%02d".format(m, sec)
    }
}
