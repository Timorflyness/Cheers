package com.lihuan.bili.ui.dynamic

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lihuan.bili.data.BiliApi
import com.lihuan.bili.data.DynamicEntry
import com.lihuan.bili.data.Reply
import com.lihuan.bili.data.Session
import com.lihuan.bili.ui.components.AppIcon
import com.lihuan.bili.ui.components.FeedImage
import com.lihuan.bili.ui.components.Haptics
import com.lihuan.bili.ui.components.ImageViewer
import com.lihuan.bili.ui.components.LoadingRow
import com.lihuan.bili.ui.components.PageScaffold
import com.lihuan.bili.ui.components.formatDate
import com.lihuan.bili.ui.components.formatCount
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import com.lihuan.bili.ui.video.CommentText
import com.lihuan.bili.ui.video.ReplyComposer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material.icons.rounded.Person

/**
 * 动态详情：官方点任意一条动态进来的那一页 —— 作者、完整正文、全部配图、赞/评论数、评论区。
 * 评论区按动态流里的样子做：能翻页、能回复、发表情和图片；底部常驻一条悬浮输入条，
 * 往上滑看评论时它自己收起来，不挡内容。
 */
@Composable
fun DynamicDetailPage(
    entry: DynamicEntry,
    onBack: () -> Unit,
    onOpenUser: (Long, String, String) -> Unit = { _, _, _ -> },
) {
    var replies by remember(entry.id) { mutableStateOf<List<Reply>>(emptyList()) }
    var total by remember(entry.id) { mutableStateOf(-1) }
    var loading by remember(entry.id) { mutableStateOf(true) }
    var page by remember(entry.id) { mutableIntStateOf(1) }
    var end by remember(entry.id) { mutableStateOf(false) }
    var loadingMore by remember(entry.id) { mutableStateOf(false) }

    // 悬浮评论窗：root 是回复的那条评论 rpid，nick 只是占位文案里要用
    var sheetRoot by remember { mutableStateOf(-1L) }
    var sheetNick by remember { mutableStateOf("") }
    var showSheet by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()
    // 往上滑（翻更下面的评论）就把底部输入条收起来，往下滑或滚回顶部再露出来
    var barVisible by remember { mutableStateOf(true) }
    LaunchedEffect(listState) {
        var lastPos = 0
        snapshotFlow {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }.collect { (index, offset) ->
            val pos = index * 10000 + offset
            val delta = pos - lastPos
            lastPos = pos
            if (delta > 160) barVisible = false
            else if (delta < -160 || index == 0) barVisible = true
        }
    }

    androidx.activity.compose.BackHandler { onBack() }

    LaunchedEffect(entry.id) {
        loading = true
        val p = runCatching { BiliApi.dynamicComments(entry.id, 1) }.getOrNull()
        replies = p?.items.orEmpty()
        total = p?.total ?: -1
        end = p?.end ?: true
        page = 1
        loading = false
    }

    // 快滑到底再拉一页，和动态流评论区一样一直能往下翻
    val nearBottom by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            info.totalItemsCount > 0 && last >= info.totalItemsCount - 3
        }
    }
    LaunchedEffect(nearBottom, page, end) {
        if (!nearBottom || end || loading || loadingMore) return@LaunchedEffect
        loadingMore = true
        val next = page + 1
        val p = runCatching { BiliApi.dynamicComments(entry.id, next) }.getOrNull()
        if (p != null && p.items.isNotEmpty()) {
            replies = replies + p.items.filter { r -> replies.none { it.rpid == r.rpid } }
            page = next
            end = p.end
            if (p.total > 0) total = p.total
        } else {
            end = true
        }
        loadingMore = false
    }

    Box(Modifier.fillMaxSize()) {
        PageScaffold(title = entry.authorName.ifBlank { "动态" }, onBack = onBack) { padding ->
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()),
                contentPadding = PaddingValues(
                    bottom = padding.calculateBottomPadding() + if (barVisible) 86.dp else 26.dp,
                ),
            ) {
                item("author") {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 14.dp)
                            .clickable {
                                if (entry.authorMid > 0L) {
                                    Haptics.tick()
                                    onOpenUser(entry.authorMid, entry.authorName, entry.authorFace)
                                }
                            },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (entry.authorFace.isBlank()) {
                            // 头像地址缺了（转发的原动态经常没带）别留一块空白，画个人形占位
                            Box(
                                Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(AppColors.primary.copy(alpha = 0.10f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                AppIcon(
                                    Icons.Rounded.Person,
                                    AppColors.secondary,
                                    22.dp,
                                )
                            }
                        } else {
                            FeedImage(
                                url = entry.authorFace,
                                modifier = Modifier.size(40.dp),
                                shape = CircleShape,
                                contentScale = ContentScale.Crop,
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            BasicText(
                                entry.authorName.ifBlank { "UP 主" },
                                style = AppText.title(15f).copy(color = AppColors.primary),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            BasicText(
                                com.lihuan.bili.ui.components.formatDateTime(entry.time),
                                style = AppText.numbers(11f).copy(color = AppColors.secondary),
                            )
                        }
                    }
                }
                item("text") {
                    if (entry.text.isNotBlank()) {
                        CommentText(
                            text = entry.text,
                            atMids = entry.atMids(),
                            style = AppText.normal(15.5f).copy(
                                color = AppColors.primary,
                                lineHeight = 26.sp,
                            ),
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
                        )
                    }
                }
                if (entry.images.isNotEmpty()) {
                    item("images") {
                        Column(
                            Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            entry.images.forEachIndexed { index, url ->
                                var ratio by remember(url) {
                                    mutableStateOf(
                                        if (entry.images.size == 1 && entry.imageW > 0 && entry.imageH > 0) {
                                            (entry.imageW.toFloat() / entry.imageH).coerceIn(0.5f, 2.6f)
                                        } else {
                                            4f / 3f
                                        }
                                    )
                                }
                                FeedImage(
                                    url = url,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(ratio)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            Haptics.tick()
                                            ImageViewer.open(entry.images, index)
                                        },
                                    shape = RoundedCornerShape(10.dp),
                                    contentScale = ContentScale.Fit,
                                    sharp = true,
                                    onSize = { w, h ->
                                        if (w > 0 && h > 0) {
                                            ratio = (w.toFloat() / h).coerceIn(0.4f, 3f)
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
                item("stats") {
                    Row(
                        Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val count = if (total >= 0) total.toLong() else entry.comments
                        AppIcon(Icons.Rounded.FavoriteBorder, AppColors.secondary, 15.dp)
                        Spacer(Modifier.width(4.dp))
                        BasicText(
                            formatCount(entry.likes),
                            style = AppText.numbers(12f).copy(color = AppColors.secondary),
                        )
                        Spacer(Modifier.width(16.dp))
                        BasicText(
                            "评论 ${formatCount(count)}",
                            style = AppText.numbers(12f).copy(color = AppColors.secondary),
                        )
                    }
                }
                item("divider") {
                    Box(
                        Modifier
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(AppColors.primary.copy(alpha = 0.08f)),
                    )
                }
                item("head") {
                    BasicText(
                        "评论",
                        style = AppText.title(15f).copy(color = AppColors.primary),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
                if (loading && replies.isEmpty()) {
                    item("loading") { LoadingRow("评论加载中…") }
                }
                items(replies.size, key = { "r" + replies[it].rpid }) { i ->
                    val r = replies[i]
                    DynamicDetailReplyRow(
                        reply = r,
                        onOpenUser = onOpenUser,
                        onReply = {
                            Haptics.tick()
                            sheetRoot = r.rpid
                            sheetNick = r.uname
                            showSheet = true
                        },
                    )
                }
                if (loadingMore) {
                    item("more") { LoadingRow("评论加载中…") }
                }
                if (!loading && replies.isEmpty()) {
                    item("empty") {
                        BasicText(
                            "还没有评论，来抢沙发吧",
                            style = AppText.normal(12.5f).copy(color = AppColors.secondary),
                            modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
                        )
                    }
                }
            }
        }

        // 底部悬浮评论条：点开就是表情 + 图片都能发的输入窗
        AnimatedVisibility(
            visible = barVisible && !showSheet,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .clip(RoundedCornerShape(50))
                    .background(AppColors.card)
                    .clickable {
                        Haptics.tick()
                        sheetRoot = 0L
                        sheetNick = ""
                        showSheet = true
                    }
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(Icons.Rounded.Mood, AppColors.secondary, 18.dp)
                Spacer(Modifier.width(8.dp))
                BasicText(
                    "发一条友善的评论",
                    style = AppText.normal(12.5f).copy(color = AppColors.secondary),
                    modifier = Modifier.weight(1f),
                )
                BasicText(
                    "评论 ${formatCount(if (total >= 0) total.toLong() else entry.comments)}",
                    style = AppText.numbers(11f).copy(color = AppColors.secondary),
                )
            }
        }

        // 浮在最上面的评论窗：毛玻璃遮罩 + 从底部升起的输入面板
        if (showSheet) {
            ReplyComposer(
                aid = 0L,
                root = if (sheetRoot > 0L) sheetRoot else 0L,
                parent = 0L,
                hint = if (sheetRoot > 0L) "回复 @$sheetNick：" else "发一条友善的评论",
                onDismiss = { showSheet = false },
                onSent = { text, pics ->
                    // 先本地插一条，免得发完看着没反应；下拉刷新后以服务端为准
                    replies = listOf(
                        Reply(
                            rpid = -System.currentTimeMillis(),
                            uname = Session.name.ifBlank { "我" },
                            avatar = Session.face,
                            message = text,
                            pictures = pics,
                            time = System.currentTimeMillis() / 1000,
                        ),
                    ) + replies
                    if (total >= 0) total += 1
                    showSheet = false
                },
                post = { body, pics ->
                    BiliApi.postDynamicReply(
                        dynamicId = entry.id,
                        message = body,
                        root = if (sheetRoot > 0L) sheetRoot else 0L,
                        pictures = pics,
                    )
                },
            )
        }
    }
}

@Composable
private fun DynamicDetailReplyRow(
    reply: Reply,
    onOpenUser: (Long, String, String) -> Unit,
    onReply: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(AppColors.card)
            .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 8.dp),
    ) {
        FeedImage(
            url = reply.avatar,
            modifier = Modifier.size(30.dp),
            shape = CircleShape,
            contentScale = ContentScale.Crop,
        )
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            BasicText(
                reply.uname.ifBlank { "匿名用户" },
                style = AppText.normal(12f).copy(color = AppColors.secondary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (reply.message.isNotBlank()) {
                CommentText(
                    text = reply.message,
                    emotes = reply.emotes,
                    atMids = reply.atMids,
                    style = AppText.normal(13.5f).copy(color = AppColors.primary, lineHeight = 21.sp),
                    modifier = Modifier.padding(top = 3.dp, bottom = 3.dp),
                )
            }
            if (reply.pictures.isNotEmpty()) {
                Row(
                    Modifier.padding(top = 3.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    reply.pictures.take(3).forEachIndexed { index, url ->
                        FeedImage(
                            url = url,
                            modifier = Modifier
                                .size(72.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    Haptics.tick()
                                    ImageViewer.open(reply.pictures, index)
                                },
                            shape = RoundedCornerShape(8.dp),
                            contentScale = ContentScale.Crop,
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    "${formatDate(reply.time)}  赞 ${formatCount(reply.like)}",
                    style = AppText.numbers(10.5f).copy(color = AppColors.secondary),
                )
                Spacer(Modifier.width(12.dp))
                BasicText(
                    "回复",
                    style = AppText.numbers(10.5f).copy(color = AppColors.secondary),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { onReply() }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
    }
}
