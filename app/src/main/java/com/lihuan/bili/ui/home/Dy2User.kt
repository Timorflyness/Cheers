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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import androidx.activity.compose.BackHandler
import com.lihuan.bili.data.DouyinApi
import com.lihuan.bili.data.DebugLog
import com.lihuan.bili.data.Dy2Api
import com.lihuan.bili.data.DyCache
import com.lihuan.bili.ui.components.AppIcon
import com.lihuan.bili.ui.components.RotatingLoader
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import com.lihuan.bili.ui.theme.DyColors
import com.lihuan.bili.ui.theme.dyInk
import kotlinx.coroutines.launch

/**
 * 作者主页：整屏看他的作品墙，点哪条就从哪条开始刷。
 * 列表到底自己续，不再有「看更多」。
 */
@Composable
internal fun Dy2UserSheet(
    post: DouyinApi.Post,
    onClose: () -> Unit,
    onPick: (List<DouyinApi.Post>, Int) -> Unit,
) {
    val scope = rememberCoroutineScope()
    // ★ 25.63.14：这条片可能没带作者 sec_uid（旧缓存 / 兜底流的条目）。
    //   以前直接摆一句「没带 sec_uid」把用户挡在门外 —— 现在先用视频 id 反查一次详情，
    //   把 sec_uid 补回来再进空间；反查不到才报错。
    var secUid by remember { mutableStateOf(post.secUid) }
    var list by remember { mutableStateOf<List<DouyinApi.Post>>(emptyList()) }
    var cursor by remember { mutableStateOf(0L) }
    var hasMore by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var q by remember { mutableStateOf("") }
    var followed by remember {
        mutableStateOf(DyFollow.state(post.secUid) ?: (post.followed == true))
    }
    var followBusy by remember { mutableStateOf(false) }
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    // ★ 25.63.41：作者主页自己也接管系统返回 —— 先关这一页，不要穿到分区里去。
    //   以前只有 Dy2Feed 那个分层 BackHandler，它一旦被外层抢先（或没组合上），
    //   一次手势返回就直接退到推荐流首页，这一页还盖在上面。
    BackHandler(enabled = true) { onClose() }

    fun load(more: Boolean) {
        if (loading) return
        loading = true
        scope.launch {
            if (secUid.isBlank()) {
                // ★ 25.63.15：反查走页面 XHR 详情接口 / 免登录分享页（dycore 直连那条
                //   会被 Argus 的 Uifid Not Found 拦住，日志实证兜不住）
                val got = runCatching { Dy2Api.detailSec(post.id) }.getOrNull().orEmpty()
                if (got.isNotBlank()) {
                    secUid = got
                    DebugLog.log("DY2", "UP空间 sec_uid 反查成功 ${got.take(12)}…")
                } else {
                    val det = runCatching { com.lihuan.bili.data.DouyinNet.detail(post.id) }
                        .getOrNull()?.secUid.orEmpty()
                    if (det.isNotBlank()) secUid = det
                }
            }
            if (secUid.isBlank()) {
                note = "这条没带作者 sec_uid"
                loading = false
                return@launch
            }
            if (!more) {
                val cached = DyCache.posts(DyCache.kSpace(secUid))
                if (cached != null && list.isEmpty()) list = cached
            }
            var f = runCatching { Dy2Api.userPosts(secUid, if (more) cursor else 0L) }.getOrNull()
            if ((f == null || f.list.isEmpty()) && list.isEmpty()) {
                // ★ 网页接口被风控时，退回官方空间页那套（接口→借签重放→读页面卡片），
                //   25.63.11/12 的 UP 空间数据就是这条老路拿的，保留不动
                val w = Dy2Api.web
                if (w != null) {
                    val alt = runCatching {
                        com.lihuan.bili.data.DouyinApi.userPosts(w, secUid, if (more) cursor else 0L)
                    }.getOrNull()
                    if (alt != null && alt.list.isNotEmpty()) {
                        DebugLog.log("DY2", "UP空间 网页接口没给，官方空间页兜底 ${alt.list.size} 条")
                        f = Dy2Api.Flow(
                            alt.list,
                            alt.cursorMs.takeIf { it > 0 } ?: alt.cursor.toLong(),
                            alt.hasMore,
                        )
                    }
                }
            }
            if (f == null) {
                if (list.isEmpty()) note = "没拿到作品（${Dy2Api.lastNote.take(50)}）"
                hasMore = false
            } else {
                val old = list.map { it.id }.toSet()
                list = if (more) list + f.list.filter { it.id !in old } else f.list
                cursor = f.cursor
                hasMore = f.hasMore
                if (!more && list.isNotEmpty()) DyCache.putPosts(DyCache.kSpace(secUid), list)
                note = ""
            }
            loading = false
        }
    }

    LaunchedEffect(Unit) { load(false) }
    // ★ 25.63.24：进空间顺手用接口核对关注状态（复用条目里可能没带 follow_status）
    LaunchedEffect(secUid) {
        if (secUid.isBlank()) return@LaunchedEffect
        val st = runCatching { Dy2Api.followState(secUid) }.getOrNull() ?: return@LaunchedEffect
        followed = st
        DyFollow.remember(secUid, st)
        DebugLog.log("FOLLOW", "UP空间关注态校正 ${secUid.take(14)}… -> ${if (st) "已关注" else "未关注"}")
    }

    val grid = rememberLazyGridState()
    LaunchedEffect(grid, hasMore) {
        snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last ->
                if (hasMore && list.isNotEmpty() && last >= list.size - 6 && !loading) load(true)
            }
    }

    val shown = if (q.isBlank()) list else list.filter { it.title.contains(q, true) }

    Box(Modifier.fillMaxSize().background(Color(0x99000000)).clickable { onClose() }) {
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(0.86f)
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .background(DyColors.page)
                .clickable(
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                    indication = null,
                ) { },
        ) {
            Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(36.dp, 4.dp).clip(RoundedCornerShape(2.dp)).background(dyInk(0.16f)))
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(46.dp).clip(CircleShape).background(DyColors.field),
                    contentAlignment = Alignment.Center,
                ) {
                    if (post.authorAvatar.isNotBlank()) {
                        AsyncImage(
                            model = post.authorAvatar,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    BasicText(
                        "@" + post.author,
                        style = AppText.title(15.5f).copy(color = DyColors.t1),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(3.dp))
                    // 点赞/评论：接口没给总数就用已经加载出来的作品累加，总比空着强
                    val sumLikes = list.sumOf { it.likes.toLongOrNull() ?: 0L }
                    val sumComments = list.sumOf { it.comments.toLongOrNull() ?: 0L }
                    val likesTxt = post.authorLikes.ifBlank {
                        if (sumLikes > 0) sumLikes.toString() else ""
                    }
                    val commentsTxt = if (sumComments > 0) sumComments.toString() else ""
                    BasicText(
                        listOfNotNull(
                            post.awemeCount.takeIf { it.isNotBlank() }?.let { "作品 $it" }
                                ?: list.size.takeIf { it > 0 }?.let { "作品 $it" },
                            post.followers.takeIf { it.isNotBlank() }?.let { "粉丝 $it" },
                            likesTxt.takeIf { it.isNotBlank() }?.let { "点赞 ${fmtWan(it)}" },
                            commentsTxt.takeIf { it.isNotBlank() }?.let { "评论 ${fmtWan(it)}" },
                            post.ip.takeIf { it.isNotBlank() }?.let { "IP属地 $it" },
                        ).joinToString("  ·  ").ifBlank { "作品墙" },
                        style = AppText.normal(11f, FontWeight.Normal).copy(color = DyColors.t2),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                // 关注：没关注是红按钮，关注过是灰底「已关注」，点一下取关
                BasicText(
                    if (followBusy) "…" else if (followed) "已关注" else "关注",
                    style = AppText.normal(12.5f, FontWeight.Medium).copy(
                        color = if (followed) DyColors.t2 else Color.White,
                    ),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (followed) dyInk(0.08f) else AppColors.accent)
                        .clickable(enabled = !followBusy) {
                            val want = !followed
                            followBusy = true
                            scope.launch {
                                val ok = runCatching { Dy2Api.follow(secUid, want) }.getOrDefault(false)
                                if (ok) {
                                    followed = want
                                    DyFollow.remember(secUid, want)
                                } else {
                                    note = if (!Dy2Api.loggedIn()) "关注要登录抖音" else "关注没成功，抖音没响应"
                                }
                                followBusy = false
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier.size(30.dp).clip(CircleShape).clickable { onClose() },
                    contentAlignment = Alignment.Center,
                ) { AppIcon(Icons.Rounded.Close, DyColors.t3, 18.dp) }
            }

            // 在这个人的作品墙里搜他的作品
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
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
                            "搜这个作者的作品",
                            style = AppText.normal(13f, FontWeight.Normal).copy(color = DyColors.t4),
                        )
                    }
                    BasicTextField(
                        value = q,
                        onValueChange = { q = it },
                        singleLine = true,
                        textStyle = AppText.normal(13f).copy(color = DyColors.t1),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            if (note.isNotBlank()) {
                BasicText(
                    note,
                    style = AppText.normal(12f, FontWeight.Normal).copy(color = DyColors.t3),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            LazyVerticalGrid(
                state = grid,
                columns = GridCells.Adaptive(minSize = 104.dp),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(shown.size) { idx ->
                    val p = shown[idx]
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(3f / 4f)
                            .clip(RoundedCornerShape(3.dp))
                            .background(DyColors.field)
                            .clickable { onPick(shown, idx) },
                    ) {
                        if (p.cover.isNotBlank()) {
                            AsyncImage(
                                model = p.cover,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize().alpha(0.45f),
                            )
                            AsyncImage(
                                model = p.cover,
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        BasicText(
                            "赞 " + fmtWan(p.likes),
                            style = AppText.normal(9.5f, FontWeight.Normal).copy(color = Color.White),
                            modifier = Modifier.align(Alignment.BottomStart).padding(4.dp),
                        )
                        p.createTime.takeIf { it > 0 }?.let { t ->
                            BasicText(
                                fmtDate(t),
                                style = AppText.normal(9f, FontWeight.Normal).copy(color = Color(0xCCFFFFFF)),
                                modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp),
                            )
                        }
                    }
                }
                if (loading) {
                    item {
                        Box(
                            Modifier.fillMaxWidth().padding(vertical = 14.dp),
                            contentAlignment = Alignment.Center,
                        ) { RotatingLoader(size = 16.dp) }
                    }
                }
            }
            Spacer(Modifier.height(navBottom))
        }
    }
}
