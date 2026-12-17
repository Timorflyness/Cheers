package com.lihuan.bili.ui.dynamic

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lihuan.bili.data.BiliApi
import com.lihuan.bili.data.DynamicEntry
import com.lihuan.bili.data.Emotes
import com.lihuan.bili.data.Session
import com.lihuan.bili.data.VideoItem
import com.lihuan.bili.ui.components.AppIcon
import com.lihuan.bili.ui.components.FeedImage
import com.lihuan.bili.ui.components.Haptics
import com.lihuan.bili.ui.components.ImageViewer
import com.lihuan.bili.ui.components.PageScaffold
import com.lihuan.bili.ui.components.formatCount
import com.lihuan.bili.ui.components.formatDate
import com.lihuan.bili.ui.live.EmoteRichText
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import kotlinx.coroutines.launch

/**
 * 从「我的动态」点开视频 / 动态详情再退回来时，这一页会被重新组合。
 * 列表和翻页位置放在这里，退回来直接是原来那一屏，不再闪一下「加载中」；
 * 但滚动位置不做记忆——每次进页面都从第一条开始。
 */
private object MyDynamicsCache {
    val items = mutableStateListOf<DynamicEntry>()
    var offset = ""
    var ended = false
    var loaded = false
}

/**
 * 我的动态：自己在 B 站发过 / 转过的动态（走 space 接口，转发成功后这里立刻能看到）。
 * 「我的」页里排在观看历史上面，属于自己的一块数据。
 */
@Composable
fun MyDynamicsPage(
    onBack: () -> Unit,
    onOpenVideo: (String, String) -> Unit = { _, _ -> },
    onOpenPortrait: (VideoItem) -> Unit = {},
    onOpenUser: (Long, String, String) -> Unit = { _, _, _ -> },
    onOpenWeb: (String, String) -> Unit = { _, _ -> },
    onOpenDynamic: (DynamicEntry) -> Unit = {},
) {
    val items = MyDynamicsCache.items
    var offset by remember { mutableStateOf(MyDynamicsCache.offset) }
    var loading by remember { mutableStateOf(false) }
    var ended by remember { mutableStateOf(MyDynamicsCache.ended) }
    var failed by remember { mutableStateOf(false) }
    var commentEntry by remember { mutableStateOf<DynamicEntry?>(null) }
    val scope = rememberCoroutineScope()
    // 不用 rememberLazyListState：那个会在进程被杀后把上次的滚动位置从 savedInstanceState 里恢复回来，
    // 冷启动进来就停在上次看的那一屏。这里自己 new 一个，每次都从第 0 条开始。
    val listState = remember { androidx.compose.foundation.lazy.LazyListState() }

    suspend fun load(more: Boolean) {
        if (loading) return
        if (more && (ended || offset.isBlank())) return
        if (!Session.isLogin || Session.mid <= 0L) return
        loading = true
        val firstPage = !more
        val hadCache = items.isNotEmpty()
        val (list, next) = runCatching { BiliApi.spaceDynamics(Session.mid, if (more) offset else "") }
            .getOrElse { emptyList<DynamicEntry>() to "" }
        if (list.isEmpty() && firstPage && !hadCache) failed = true
        val before = items.size
        if (firstPage && hadCache) {
            // 退回来做的静默刷新：新发的排在顶上，已经翻到的位置跟着往下挪同样多条
            val fresh = list.filter { e -> items.none { it.id == e.id } }
            if (fresh.isNotEmpty()) {
                val index = listState.firstVisibleItemIndex
                val offsetPx = listState.firstVisibleItemScrollOffset
                for (e in fresh.asReversed()) items.add(0, e)
                // 已经在第一条就别跟着往下挪，不然刚进页面就看到第二屏
                runCatching { listState.scrollToItem(if (index > 0) index + fresh.size else 0, offsetPx) }
            }
        } else {
            for (e in list) {
                if (items.none { it.id == e.id }) items.add(e)
            }
            offset = next
        }
        if (firstPage) {
            if (!hadCache) {
                offset = next
                ended = next.isBlank()
                // 列表刚铺满这一下再顶一次：保证进页面第一屏永远是第 1 条
                runCatching { listState.scrollToItem(0) }
            }
        } else if (next.isBlank() || list.isEmpty() || items.size == before) {
            ended = true
        } else {
            offset = next
        }
        MyDynamicsCache.offset = offset
        MyDynamicsCache.ended = ended
        MyDynamicsCache.loaded = true
        loading = false
    }

    LaunchedEffect(Session.stateVersion) {
        if (Session.isLogin && Session.mid > 0L) load(false)
    }
    // 每次进「我的动态」都从第一条开始：不做位置记忆，退出去再进一律回到顶部
    LaunchedEffect(Unit) {
        runCatching { listState.scrollToItem(0) }
    }
    // 正文里的「[doge]」这类表情要靠表情表才能变成图，进页面先把表拉好
    LaunchedEffect(Unit) { runCatching { Emotes.ensure() } }

    LaunchedEffect(listState, items.size) {
        while (true) {
            kotlinx.coroutines.delay(400)
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            if (last >= items.size - 3 && !loading && !ended) load(true)
        }
    }

    Box(Modifier.fillMaxSize()) {
        PageScaffold(title = "我的动态", onBack = onBack) { padding ->
            if (!Session.isLogin) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    BasicText(
                        "登录后才能看到自己的动态",
                        style = AppText.normal(13f).copy(color = AppColors.secondary),
                    )
                }
                return@PageScaffold
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 12.dp,
                    end = 12.dp,
                    top = padding.calculateTopPadding() + 8.dp,
                    bottom = padding.calculateBottomPadding() + 28.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (items.isEmpty() && !loading) {
                    item(key = "empty") {
                        Box(
                            Modifier.fillMaxWidth().padding(vertical = 60.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText(
                                if (failed) "没拉到动态，重进再试" else "还没有发过动态",
                                style = AppText.normal(13f).copy(color = AppColors.secondary),
                            )
                        }
                    }
                }
                items(items, key = { it.id.ifBlank { "k${it.authorMid}-${it.time}" } }) { entry ->
                    MyDynamicCard(
                        entry = entry,
                        onOpenVideo = onOpenVideo,
                        onOpenPortrait = onOpenPortrait,
                        onOpenUser = onOpenUser,
                        onOpenWeb = onOpenWeb,
                        onOpenDynamic = onOpenDynamic,
                        onOpenComment = { commentEntry = it },
                        onLike = { liked ->
                            scope.launch {
                                val ok = BiliApi.likeDynamic(entry.id, liked)
                                if (ok) {
                                    val i = items.indexOfFirst { it.id == entry.id }
                                    if (i >= 0) {
                                        items[i] = items[i].copy(
                                            liked = liked,
                                            likes = (items[i].likes + if (liked) 1 else -1)
                                                .coerceAtLeast(0),
                                        )
                                    }
                                }
                            }
                        },
                    )
                }
                item(key = "tail") {
                    Box(
                        Modifier.fillMaxWidth().padding(vertical = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            when {
                                // 有缓存时静默刷新不写「加载中」，不然退回来先闪一下这几个字
                                loading && items.isEmpty() -> "加载中…"
                                ended && items.isNotEmpty() -> "没有更多了"
                                else -> ""
                            },
                            style = AppText.normal(12f).copy(color = AppColors.secondary),
                        )
                    }
                }
            }
        }

        // 评论面板跟着这一页走，不新开整页（和动态流里的用法一致）
        commentEntry?.let { entry ->
            DynamicCommentSheet(entry = entry, onBack = { commentEntry = null })
        }
    }
}

/** 自己动态的卡：头像行 + 正文 + 图/视频缩略 + 赞评数，版式和动态流保持一致。 */
@Composable
private fun MyDynamicCard(
    entry: DynamicEntry,
    onOpenVideo: (String, String) -> Unit,
    onOpenPortrait: (VideoItem) -> Unit,
    onOpenUser: (Long, String, String) -> Unit,
    onOpenWeb: (String, String) -> Unit,
    onOpenDynamic: (DynamicEntry) -> Unit,
    onOpenComment: (DynamicEntry) -> Unit,
    onLike: (Boolean) -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(AppColors.card)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FeedImage(
                entry.authorFace,
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .clickable {
                        Haptics.tick()
                        onOpenUser(entry.authorMid, entry.authorName, entry.authorFace)
                    },
                shape = CircleShape,
            )
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                BasicText(
                    entry.authorName.ifBlank { "我" },
                    style = AppText.title(13.5f).copy(color = AppColors.primary),
                    maxLines = 1,
                )
                Spacer(Modifier.height(2.dp))
                BasicText(
                    com.lihuan.bili.ui.components.formatDateTime(entry.time),
                    style = AppText.normal(11f).copy(color = AppColors.secondary),
                )
            }
        }

        if (entry.text.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            // 用表情富文本：「[doge_金箍]」这类会换成官方表情图，不再是一串方括号
            EmoteRichText(
                text = entry.text,
                style = AppText.normal(13.5f),
                color = AppColors.primary,
                maxHeight = 130.dp,
                emoteSize = 19.dp,
            )
        }

        if (entry.images.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            DynamicImages(entry.images, entry.imageW, entry.imageH)
        }

        entry.video?.let { video ->
            Spacer(Modifier.height(8.dp))
            val bv = video.bvid.ifBlank {
                entry.richText.firstNotNullOfOrNull {
                    Regex("BV[0-9A-Za-z]{10}").find(it.jumpUrl)?.value
                } ?: ""
            }
            MyVideoCard(video) {
                Haptics.tick()
                when {
                    bv.isBlank() -> onOpenWeb("https://t.bilibili.com/${entry.id}", video.title)
                    video.portrait -> onOpenPortrait(video.copy(bvid = bv))
                    else -> onOpenVideo(bv, video.title)
                }
            }
        }

        // 专栏 / 图文：点开落到文章页
        if (entry.articleId > 0L || entry.articleUrl.isNotBlank() || entry.type == "DYNAMIC_TYPE_ARTICLE") {
            val url = when {
                entry.articleUrl.isNotBlank() -> entry.articleUrl
                entry.articleId > 0L -> "https://www.bilibili.com/read/cv${entry.articleId}"
                else -> ""
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (AppColors.isDark) Color(0xFF2A2A2C) else Color(0xFFF4F5F7))
                    .clickable {
                        Haptics.tick()
                        if (url.isNotBlank()) onOpenWeb(url, entry.articleTitle.ifBlank { "文章" })
                    }
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FeedImage(
                    entry.articleCovers.firstOrNull().orEmpty(),
                    modifier = Modifier.width(84.dp).aspectRatio(16f / 10f),
                    shape = RoundedCornerShape(7.dp),
                )
                Spacer(Modifier.width(9.dp))
                Column(Modifier.weight(1f)) {
                    BasicText(
                        entry.articleTitle.ifBlank { "专栏文章" },
                        style = AppText.title(12.5f).copy(color = AppColors.primary),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(3.dp))
                    BasicText(
                        "点击阅读全文",
                        style = AppText.normal(11f).copy(color = AppColors.accent),
                    )
                }
            }
        }

        // 转发块：原作者 + 原文 + 原图 + 原视频，点整块落到原动态
        if (entry.forwardAuthor.isNotBlank() || entry.forwardText.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            val fwBv = (entry.forwardVideo?.bvid ?: "").ifBlank { entry.forwardBv }
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (AppColors.isDark) Color(0xFF232325) else Color(0xFFF7F7F9))
                    .clickable {
                        Haptics.tick()
                        // 转发原文里是专栏/图文（read/cv、opus）才落到文章页，
                        // 其它（图片九宫格、纯文字）一律进 App 自己的动态详情；
                        // 以前全都丢给 WebView 开 t.bilibili.com，没有 JS 就是「什么都没找到」
                        val fwArticle = entry.forwardArticleId > 0L ||
                            entry.forwardUrl.contains("/read/cv") ||
                            entry.forwardUrl.contains("/opus/")
                        when {
                            fwBv.isNotBlank() -> onOpenVideo(fwBv, entry.forwardVideo?.title.orEmpty())
                            fwArticle -> onOpenWeb(
                                entry.forwardUrl.ifBlank {
                                    "https://www.bilibili.com/read/cv${entry.forwardArticleId}"
                                },
                                entry.forwardTitle.ifBlank { "专栏" },
                            )
                            else -> onOpenDynamic(entry.forwardAsEntry())
                        }
                    }
                    .padding(10.dp),
            ) {
                BasicText(
                    "@${entry.forwardAuthor.ifBlank { "原作者" }}",
                    style = AppText.normal(11.5f).copy(color = AppColors.accent),
                )
                if (entry.forwardText.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    EmoteRichText(
                        text = entry.forwardText,
                        style = AppText.normal(12f),
                        color = AppColors.secondary,
                        maxHeight = 96.dp,
                        emoteSize = 17.dp,
                    )
                }
                if (entry.forwardImages.isNotEmpty()) {
                    Spacer(Modifier.height(7.dp))
                    DynamicImages(entry.forwardImages.take(3), 0, 0, thumb = 74.dp)
                }
                entry.forwardVideo?.let { video ->
                    Spacer(Modifier.height(7.dp))
                    MyVideoCard(video, compact = true) {
                        Haptics.tick()
                        if (fwBv.isNotBlank()) onOpenVideo(fwBv, video.title)
                    }
                }
            }
        }

        Spacer(Modifier.height(9.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable {
                        Haptics.tick()
                        onLike(!entry.liked)
                    }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(
                    if (entry.liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    if (entry.liked) AppColors.accent else AppColors.secondary,
                    16.dp,
                )
                Spacer(Modifier.width(4.dp))
                BasicText(
                    formatCount(entry.likes),
                    style = AppText.normal(12f).copy(
                        color = if (entry.liked) AppColors.accent else AppColors.secondary,
                    ),
                )
            }
            Spacer(Modifier.width(16.dp))
            Row(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable {
                        Haptics.tick()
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

/** 图片区：单图按接口给的真实比例铺满，多图走宫格；点开就是全局看图（可缩放、可保存）。 */
@Composable
private fun DynamicImages(
    urls: List<String>,
    imageW: Int,
    imageH: Int,
    thumb: androidx.compose.ui.unit.Dp = 0.dp,
) {
    val single = urls.size == 1
    val aspect = if (single) {
        if (imageW > 0 && imageH > 0) (imageW.toFloat() / imageH).coerceIn(0.62f, 2.2f) else 4f / 3f
    } else 1f
    val cols = when (urls.size) {
        1 -> 1
        2, 4 -> 2
        else -> 3
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        var rowIdx = 0
        urls.chunked(cols).forEach { rowItems ->
            val base = rowIdx * cols
            rowIdx++
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                rowItems.forEachIndexed { i, url ->
                    Box(
                        Modifier
                            .weight(1f)
                            .then(
                                when {
                                    thumb > 0.dp -> Modifier.size(thumb)
                                    single -> Modifier.aspectRatio(aspect)
                                    else -> Modifier.aspectRatio(1f)
                                }
                            )
                            .clip(RoundedCornerShape(9.dp))
                            .clickable {
                                Haptics.tick()
                                ImageViewer.open(urls, base + i)
                            },
                    ) {
                        FeedImage(
                            url,
                            modifier = Modifier.fillMaxSize(),
                            shape = RoundedCornerShape(9.dp),
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            sharp = true,
                        )
                    }
                }
                repeat(cols - rowItems.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** 视频卡：缩略图 + 标题 + UP/播放数，点开进播放页。 */
@Composable
private fun MyVideoCard(video: VideoItem, compact: Boolean = false, onClick: () -> Unit) {
    // 记下这张卡在窗口里的矩形：点开时从卡片位置展开到全屏，和动态流/首页那套一致。
    // 不记这一笔 NavGeo 是空的，播放页就没有展开动画，啪一下整屏跳过去
    var bounds by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (AppColors.isDark) Color(0xFF2A2A2C) else Color(0xFFF4F5F7))
            .onGloballyPositioned { bounds = it.boundsInWindow() }
            .clickable {
                if (bounds.width > 0f && bounds.height > 0f) {
                    com.lihuan.bili.ui.NavGeo.remember(bounds, video.cover)
                }
                onClick()
            }
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FeedImage(
            video.cover,
            modifier = Modifier.width(if (compact) 84.dp else 100.dp).aspectRatio(16f / 9f),
            shape = RoundedCornerShape(7.dp),
        )
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            BasicText(
                video.title.ifBlank { "视频" },
                style = AppText.title(12.5f).copy(color = AppColors.primary),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            BasicText(
                "${video.upName} · ${formatCount(video.views)} 播放",
                style = AppText.normal(11f).copy(color = AppColors.secondary),
                maxLines = 1,
            )
        }
    }
}

/**
 * 把转发块里的原文拼成一条独立动态：点开落到 App 内的动态详情页（正文 + 九宫格 + 评论），
 * 而不是被 WebView 甩到 t.bilibili.com 去。作者、正文、图片、视频都取原文的。
 */
private fun DynamicEntry.forwardAsEntry(): DynamicEntry = DynamicEntry(
    id = forwardId.ifBlank { id },
    type = forwardType,
    authorName = forwardAuthor.ifBlank { authorName },
    time = time,
    text = forwardText,
    images = forwardImages,
    video = forwardVideo,
    likes = 0L,
    comments = 0L,
)
