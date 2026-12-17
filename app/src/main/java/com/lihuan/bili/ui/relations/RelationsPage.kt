package com.lihuan.bili.ui.relations

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lihuan.bili.data.BiliApi
import com.lihuan.bili.data.RelationTag
import com.lihuan.bili.data.RelationUser
import com.lihuan.bili.data.Session
import com.lihuan.bili.ui.components.CouiListCard
import com.lihuan.bili.ui.components.FeedImage
import com.lihuan.bili.ui.components.HintBox
import com.lihuan.bili.ui.components.LoadingRow
import com.lihuan.bili.ui.components.PageScaffold
import com.lihuan.bili.ui.components.formatCount
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import kotlinx.coroutines.launch

/** 关注 / 粉丝列表。kind = following 关注 / fans 粉丝。 */
@Composable
fun RelationsPage(
    mid: Long,
    kind: String,
    title: String,
    onBack: () -> Unit,
    onOpenUser: (Long, String, String) -> Unit,
) {
    var users by remember { mutableStateOf<List<RelationUser>>(emptyList()) }
    var total by remember { mutableStateOf(0L) }
    var page by remember { mutableStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var end by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    var tags by remember { mutableStateOf<List<RelationTag>>(emptyList()) }
    var selectedTag by remember { mutableStateOf(-1L) }
    var firstRun by remember { mutableStateOf(true) }
    val shown = remember(users, query) {
        val q = query.trim()
        if (q.isBlank()) users
        else users.filter { it.name.contains(q, true) || it.sign.contains(q, true) }
    }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    suspend fun load(next: Int, append: Boolean) {
        val (list, count) = runCatching { BiliApi.relations(mid, kind, next, selectedTag) }
            .getOrDefault(emptyList<RelationUser>() to 0L)
        if (count > 0L) total = count
        users = if (append) users + list else list
        page = next
        // 一页拿不满 20 就是到底了；total 只用来显示总人数，不再作为结束条件，避免服务端不返回 total 时一直翻页
        end = list.size < 20 || (total > 0L && users.size >= total)
    }

    LaunchedEffect(mid, kind, Session.stateVersion) {
        if (!Session.isLogin || mid <= 0L) return@LaunchedEffect
        if (kind != "fans") {
            tags = runCatching { BiliApi.relationTags(mid) }.getOrDefault(emptyList())
        }
        selectedTag = -1
        loading = true
        load(1, append = false)
        // 首屏如果只有一页，顺手再补两页，列表不至于短得像只有几条
        var guard = 0
        while (!end && users.size < 40 && guard < 3) {
            load(page + 1, append = true)
            guard++
        }
        loading = false
        firstRun = false
    }

    // 切换分组：重新拉该分组下的关注
    LaunchedEffect(selectedTag) {
        if (firstRun || mid <= 0L) return@LaunchedEffect
        loading = true
        load(1, append = false)
        loading = false
    }

    // 不把 end / loadingMore 放进 key：之前放进去后，一置 loadingMore=true 就会取消当前协程，
    // 导致后面几页永远加载不出来，看起来“关注/粉丝只显示几条”。
    LaunchedEffect(mid, kind, listState) {
        snapshotFlow {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            info.totalItemsCount > 0 && last >= info.totalItemsCount - 3
        }.collect { near ->
            if (near && !loadingMore && !loading && !end) {
                loadingMore = true
                load(page + 1, append = true)
                loadingMore = false
            }
        }
    }

    PageScaffold(title = title, onBack = onBack) { padding ->
        if (!Session.isLogin) {
            Box(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
                HintBox("登录后可查看", "返回", onBack)
            }
            return@PageScaffold
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp,
                bottom = padding.calculateBottomPadding() + 28.dp,
            ),
        ) {
            if (total > 0L) {
                item {
                    BasicText(
                        "共 ${formatCount(total)} 人",
                        modifier = Modifier.padding(start = 18.dp, top = 8.dp, bottom = 6.dp),
                        style = AppText.numbers(11.5f).copy(color = AppColors.secondary),
                    )
                }
            }
            if (kind != "fans" && tags.isNotEmpty()) {
                item {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TagChip("全部", selectedTag == -1L) { selectedTag = -1L }
                        tags.forEach { tag ->
                            TagChip(tag.name, selectedTag == tag.tagId) { selectedTag = tag.tagId }
                        }
                    }
                }
            }
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(AppColors.primary.copy(alpha = 0.05f))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (query.isEmpty()) {
                        BasicText(
                            "搜索昵称或签名",
                            style = AppText.normal(11.5f).copy(color = AppColors.secondary.copy(alpha = 0.7f)),
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = AppText.normal(11.5f).copy(color = AppColors.primary),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(AppColors.accent),
                        modifier = Modifier.weight(1f),
                    )
                    if (query.isNotEmpty()) {
                        BasicText(
                            "清除",
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { query = "" }
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                            style = AppText.normal(11f).copy(color = AppColors.secondary),
                        )
                    }
                }
            }
            if (loading) item { LoadingRow() }
            if (!loading && shown.isEmpty()) {
                item {
                    HintBox(
                        if (query.isBlank()) "这里还没有人" else "没有匹配的 UP 主",
                        null,
                        null,
                    )
                }
            }
            items(shown, key = { "u" + it.mid }) { user ->
                CouiListCard {
                    RelationRow(user) { onOpenUser(user.mid, user.name, user.face) }
                }
            }
            if (loadingMore) item { LoadingRow() }
        }
    }
}

@Composable
private fun RelationRow(user: RelationUser, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FeedImage(user.face, Modifier.size(46.dp), CircleShape)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            BasicText(
                user.name,
                style = AppText.title(13.5f).copy(color = AppColors.primary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            BasicText(
                user.sign.ifBlank { if (user.fans > 0) "${formatCount(user.fans)} 粉丝" else "这个人很神秘" },
                style = AppText.normal(11f).copy(color = AppColors.secondary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}


@Composable
private fun TagChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .background(if (selected) AppColors.accent else AppColors.card)
            .padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            label,
            style = AppText.normal(11.5f).copy(
                color = if (selected) Color.White else AppColors.secondary,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
