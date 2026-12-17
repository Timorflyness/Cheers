package com.lihuan.bili.ui.article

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lihuan.bili.data.ArticleDetail
import com.lihuan.bili.data.BiliApi
import com.lihuan.bili.data.Reply
import com.lihuan.bili.ui.components.FeedImage
import com.lihuan.bili.ui.components.LoadingRow
import com.lihuan.bili.ui.components.PageScaffold
import com.lihuan.bili.ui.components.formatDate
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText

/**
 * 专栏 / 图文阅读页，照官方排版：封面 → 大标题 → 作者行 → 正文 → 评论区。
 * 全程原生绘制，不进 WebView（那边会自己跳 bilibili:// 唤端，一直闪还退不出去）。
 */
@Composable
fun ArticlePage(
    url: String,
    titleHint: String = "",
    onBack: () -> Unit,
    onOpenLink: (String) -> Unit = {},
) {
    var article by remember(url) { mutableStateOf<ArticleDetail?>(null) }
    var loading by remember(url) { mutableStateOf(true) }
    var failed by remember(url) { mutableStateOf(false) }
    var retry by remember(url) { mutableStateOf(0) }

    var replies by remember(url) { mutableStateOf<List<Reply>>(emptyList()) }
    var replyTotal by remember(url) { mutableStateOf(-1) }
    var replyLoading by remember(url) { mutableStateOf(false) }
    // 评论里 [吃瓜][大哭] 这类内置表情，接口只在 content.emote 里给自定义的那几个，
    // 剩下的要用表情面板的整表兜底，不然正文里只能看见方括号
    var emoteMap by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    LaunchedEffect(Unit) {
        val list = runCatching { BiliApi.emotePanel() }.getOrNull().orEmpty()
        val source = if (list.isNotEmpty()) list else com.lihuan.bili.ui.video.EmoteCache.list
        if (list.isNotEmpty()) {
            com.lihuan.bili.ui.video.EmoteCache.list = list
            com.lihuan.bili.ui.video.EmoteCache.loaded = true
        }
        emoteMap = source.associate { it.name to it.url }
    }

    androidx.activity.compose.BackHandler { onBack() }

    LaunchedEffect(url, retry) {
        loading = true
        failed = false
        val result = BiliApi.openArticle(url)
        if (result != null) article = result else failed = true
        loading = false
    }

    // 评论区：专栏挂 type=12/cv 号，图文挂 type=17/动态号
    LaunchedEffect(url, article?.commentType, article?.commentOid) {
        val data = article ?: return@LaunchedEffect
        if (data.commentOid <= 0L) return@LaunchedEffect
        replyLoading = true
        // 图文/动态（type=11/17）走动态评论那条已验证的路：wbi main + pagination_str 游标，
        // 老接口对这种 oid 会回 code 0 但 replies 是空的，界面就只剩「还没有评论」
        val page = runCatching {
            if (data.commentType == 12) {
                BiliApi.replies(
                    aid = data.commentOid,
                    sort = 0,
                    next = 0,
                    commentType = 12,
                    refererUrl = data.referer,
                )
            } else if (data.dynamicId.isNotBlank()) {
                BiliApi.dynamicComments(data.dynamicId, 1)
            } else {
                BiliApi.ReplyPage()
            }
        }.getOrNull()
        replies = page?.items.orEmpty()
        replyTotal = page?.total ?: -1
        replyLoading = false
    }

    PageScaffold(title = article?.title?.take(16) ?: "专栏", onBack = onBack) { padding ->
        val data = article
        when {
            data != null -> ArticleBody(
                article = data,
                replies = replies,
                replyTotal = replyTotal,
                replyLoading = replyLoading,
                titleHint = titleHint,
                padding = padding,
                emotes = emoteMap,
                onOpenLink = onOpenLink,
            )
            loading -> Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                LoadingRow("文章加载中…")
            }
            else -> Column(
                Modifier.fillMaxSize().padding(padding).padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                BasicText(
                    titleHint.ifBlank { "这篇图文暂时读不到" },
                    style = AppText.title(15f).copy(color = AppColors.primary),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(8.dp))
                BasicText(
                    if (failed) "文章内容拉取失败，检查网络后再试" else "内容为空",
                    style = AppText.normal(12.5f).copy(color = AppColors.secondary),
                )
                Spacer(Modifier.height(14.dp))
                BasicText(
                    "重试",
                    style = AppText.normal(13f).copy(color = AppColors.accent),
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(AppColors.primary.copy(alpha = 0.06f))
                        .clickable { retry++ }
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                )
            }
        }
    }
}

@Composable
private fun ArticleBody(
    article: ArticleDetail,
    replies: List<Reply>,
    replyTotal: Int,
    replyLoading: Boolean,
    titleHint: String,
    padding: PaddingValues,
    emotes: Map<String, String> = emptyMap(),
    onOpenLink: (String) -> Unit = {},
) {
    val paragraphs = remember(article.content) {
        article.content.replace("\r\n", "\n").split("\n").map { it.trim() }
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()),
        contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 40.dp),
    ) {
        if (article.cover.isNotBlank()) {
            item("cover") {
                FeedImage(
                    url = article.cover,
                    modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                    shape = RoundedCornerShape(0.dp),
                    contentScale = ContentScale.Crop,
                    sharp = true,
                )
            }
        }
        item("title") {
            BasicText(
                article.title.ifBlank { titleHint.ifBlank { "专栏" } },
                style = AppText.title(21f).copy(
                    color = AppColors.primary,
                    fontWeight = AppText.weight(FontWeight.Bold),
                    lineHeight = 30.sp,
                ),
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
            )
        }
        item("author") {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (article.authorFace.isNotBlank()) {
                        FeedImage(
                            url = article.authorFace,
                            modifier = Modifier.size(28.dp),
                            shape = CircleShape,
                            contentScale = ContentScale.Crop,
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        BasicText(
                            article.authorName.ifBlank { "未知作者" },
                            style = AppText.normal(13f).copy(
                                color = AppColors.primary,
                                fontWeight = AppText.weight(FontWeight.Medium),
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val date = formatDate(article.pubDate)
                        if (date.isNotBlank()) {
                            BasicText(
                                date,
                                style = AppText.normal(11f).copy(color = AppColors.secondary),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                val viewsText = if (article.views > 0) "阅读 ${article.views}  ·  " else ""
                BasicText(
                    "${viewsText}点赞 ${article.likes}  ·  评论 " +
                        (if (replyTotal >= 0) replyTotal.toString() else article.comments.toString()),
                    style = AppText.normal(11f).copy(color = AppColors.secondary),
                )
            }
        }
        item("divider") {
            Box(
                Modifier
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(AppColors.primary.copy(alpha = 0.08f)),
            )
        }
        items(paragraphs.size, key = { "p$it" }) { i ->
            val line = paragraphs[i]
            if (line.isBlank()) {
                Spacer(Modifier.height(10.dp))
            } else {
                com.lihuan.bili.ui.video.CommentText(
                    text = line,
                    emotes = emotes,
                    style = AppText.normal(15f).copy(
                        color = AppColors.primary,
                        lineHeight = 26.sp,
                    ),
                    modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp),
                    // 正文里的网盘链接、站内链接都要有颜色且点得动
                    onLink = onOpenLink,
                )
            }
        }
        item("commentHead") {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText(
                        "评论",
                        style = AppText.title(15f).copy(
                            color = AppColors.primary,
                            fontWeight = AppText.weight(FontWeight.Bold),
                        ),
                    )
                    Spacer(Modifier.width(6.dp))
                    val total = if (replyTotal >= 0) replyTotal.toLong() else article.comments
                    if (total > 0L) {
                        BasicText(
                            total.toString(),
                            style = AppText.normal(12f).copy(color = AppColors.secondary),
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(AppColors.primary.copy(alpha = 0.07f)),
                )
            }
        }
        if (replyLoading && replies.isEmpty()) {
            item("replyLoading") { LoadingRow("评论加载中…") }
        }
        items(replies.size, key = { "r" + replies[it].rpid }) { i ->
            ArticleReplyRow(replies[i], emotes, onOpenLink)
        }
        if (!replyLoading && replies.isEmpty()) {
            item("noReply") {
                BasicText(
                    "还没有评论，来抢沙发吧",
                    style = AppText.normal(12.5f).copy(color = AppColors.secondary),
                    modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun ArticleReplyRow(
    reply: Reply,
    fallbackEmotes: Map<String, String> = emptyMap(),
    onOpenLink: (String) -> Unit = {},
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
    ) {
        if (reply.avatar.isNotBlank()) {
            FeedImage(
                url = reply.avatar,
                modifier = Modifier.size(30.dp),
                shape = CircleShape,
                contentScale = ContentScale.Crop,
            )
            Spacer(Modifier.width(9.dp))
        }
        Column(Modifier.weight(1f)) {
            BasicText(
                reply.uname.ifBlank { "匿名用户" },
                style = AppText.normal(12f).copy(color = AppColors.secondary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            com.lihuan.bili.ui.video.CommentText(
                text = reply.message,
                emotes = if (reply.emotes.isNotEmpty()) fallbackEmotes + reply.emotes else fallbackEmotes,
                atMids = reply.atMids,
                style = AppText.normal(13.5f).copy(
                    color = AppColors.primary,
                    lineHeight = 21.sp,
                ),
                modifier = Modifier.padding(top = 3.dp, bottom = 3.dp),
                // 评论里的链接和 BV 号点得动：站内视频进播放页，其余开网页
                onLink = onOpenLink,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                val date = formatDate(reply.time)
                if (date.isNotBlank()) {
                    BasicText(
                        date,
                        style = AppText.normal(10.5f).copy(color = AppColors.secondary),
                    )
                    Spacer(Modifier.width(10.dp))
                }
                BasicText(
                    "赞 ${reply.like}",
                    style = AppText.normal(10.5f).copy(color = AppColors.secondary),
                )
                if (reply.count > 0) {
                    Spacer(Modifier.width(10.dp))
                    BasicText(
                        "回复 ${reply.count}",
                        style = AppText.normal(10.5f).copy(color = AppColors.secondary),
                    )
                }
            }
        }
    }
}
