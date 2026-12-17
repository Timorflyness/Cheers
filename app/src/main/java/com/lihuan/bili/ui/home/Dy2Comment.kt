package com.lihuan.bili.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.lihuan.bili.data.DebugLog
import com.lihuan.bili.data.DouyinApi
import com.lihuan.bili.data.Dy2Api
import com.lihuan.bili.data.DyCache
import com.lihuan.bili.ui.components.AppIcon
import com.lihuan.bili.ui.components.ImageViewer
import com.lihuan.bili.ui.components.RotatingLoader
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import com.lihuan.bili.ui.theme.DyColors
import com.lihuan.bili.ui.theme.dyInk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * ★ 25.63.26：评论/楼中楼请求不挂在评论面板的 rememberCoroutineScope 上。
 * 面板一关（或重组离开组合）会把协程取消，日志里就出现
 * 「x60 The coroutine was canceled because it left the composition」，
 * 请求白做、结果也没存下来。这里用进程级作用域，关掉面板后台照样跑完并写缓存，
 * 下次点开直接就有；面板还开着时状态更新照常生效。
 */
private val dy2CmScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

/**
 * 评论面板：只占下半屏，上面那截视频照样在播（和官方一样边看边聊）。
 *
 * 楼中楼走真接口（comment/list/reply），先露 2 条，点「展开 N 条」再拉；
 * 拉不到会留一句「点这里重试」，不会卡在转圈上。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Dy2CommentSheet(
    post: DouyinApi.Post,
    height: Dp = 480.dp,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    // ★ 25.63.79：底部那条系统小白条要「悬浮」在评论上。
    //   以前用 asPaddingValues() 取，外层早就把导航栏 inset 消费掉了，取回来经常是 0 ——
    //   列表一路铺到屏幕最底，最后一条评论被小白条直接压住，看着就像白条没浮起来。
    //   这里直接读原始 inset；真机上报 0 的（手势条机型偶发）兜底 24dp。
    val navBottom = with(LocalDensity.current) {
        val px = WindowInsets.navigationBars.getBottom(this)
        (if (px > 0) px else (24 * density).toInt()).toDp()
    }
    // ★ 输入法弹出时把整个面板顶上去：窗口是 adjustResize + edge-to-edge，
    //   仅靠外层 imePadding 在「固定高度贴底」的面板上不生效，输入行会被键盘整个盖住。
    //   这里直接读 IME 的像素高度，把面板上移同样的距离，输入行就始终露在键盘上方。
    val density = LocalDensity.current
    val imePx = WindowInsets.ime.getBottom(density)

    var list by remember { mutableStateOf<List<DouyinApi.Comment>>(emptyList()) }
    // ★ 25.63.68：评论排序。0 = 按热门（点赞多的在前），1 = 按时间（新的在前）。
    //   抖音接口本身只有一个默认顺序，这里在已拉到的评论上本地重排，翻页时继续排。
    var order by remember { mutableStateOf(0) }
    var cursor by remember { mutableStateOf(0L) }
    var hasMore by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var total by remember { mutableStateOf(0) }

    val reps = remember { mutableStateMapOf<String, List<DouyinApi.Comment>>() }
    val repMore = remember { mutableStateMapOf<String, Boolean>() }
    val repCursor = remember { mutableStateMapOf<String, Long>() }
    val repBusy = remember { mutableStateMapOf<String, Boolean>() }
    val repErr = remember { mutableStateMapOf<String, Boolean>() }
    val opened = remember { mutableStateMapOf<String, Boolean>() }

    var text by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var replyTo by remember { mutableStateOf<DouyinApi.Comment?>(null) }
    var replyParent by remember { mutableStateOf<DouyinApi.Comment?>(null) }

    /**
     * ★ 25.63.29：把我自己刚发的评论（本机暂存）合进服务端列表。
     * 服务端列表里已经出现同 cid 的，就摘掉暂存；没出现的，留在最前面，
     * 这样重开评论区自己那条不会凭空消失（官方 App 里其实一直有）。
     */
    fun mergeMine(base: List<DouyinApi.Comment>, parentCid: String): List<DouyinApi.Comment> {
        val mine = runCatching { DyCache.myComments(post.id) }.getOrDefault(emptyList())
            .filter { it.first == parentCid }
        mine.forEach { (_, c) ->
            if (base.any { it.id == c.id }) runCatching { DyCache.removeMyComment(post.id, c.id) }
        }
        val left = mine.map { it.second }.filter { c -> base.none { it.id == c.id } }
        if (left.isEmpty()) return base
        return (left + base).distinctBy { it.id }
    }

    fun loadMore(first: Boolean) {
        if (loading) return
        loading = true
        scope.launch {
            try {
                if (first) {
                    val cached = DyCache.comments(DyCache.kComments(post.id, 0))
                    if (cached != null && list.isEmpty()) {
                        val mergedCached = mergeMine(cached.list, "")
                        list = mergedCached
                        cursor = cached.cursor.toLong()
                        hasMore = cached.hasMore
                        total = mergedCached.size
                    }
                }
                val page = runCatching { Dy2Api.comments(post.id, if (first) 0L else cursor) }.getOrNull()
                if (page == null) {
                    if (list.isEmpty()) note = "评论没取到（${Dy2Api.lastNote.take(52)}）"
                } else {
                    val old = list.map { it.id }.toSet()
                    list = if (first) mergeMine(page.list, "") else list + page.list.filter { it.id !in old }
                    cursor = page.cursor
                    hasMore = page.hasMore
                    if (total < list.size) total = list.size
                    if (list.isEmpty()) note = "这条还没有评论"
                    if (list.isNotEmpty()) {
                        DyCache.putComments(DyCache.kComments(post.id, 0), list, cursor.toInt(), hasMore)
                    }
                }
            } finally {
                loading = false
            }
        }
    }

    fun openReplies(c: DouyinApi.Comment, index: Int = -1, force: Boolean = false) {
        opened[c.id] = true
        if (!force && (reps[c.id] != null || repBusy[c.id] == true)) return
        // 先把主评论里自带的那两三条回复摆出来，再在后台补全，避免一上来就转圈
        val cached = DyCache.replies(DyCache.kReplies(post.id, c.id))
        val seed0 = if (!cached.isNullOrEmpty()) cached else c.replies
        val seed = mergeMine(seed0, c.id)
        reps[c.id] = seed
        repMore[c.id] = c.replyCount > seed.size
        repErr[c.id] = false
        // ★ 25.63.24：主评论里已经自带全部回复（常见 1~3 条）就不用再打一次网络，
        //   点「展开 N 条回复」立刻铺开，不会再转圈后报「回复没取到」。
        if (!force && seed.isNotEmpty() && c.replyCount > 0 && seed.size >= c.replyCount) {
            opened[c.id] = true
            repBusy[c.id] = false
            repMore[c.id] = false
            DebugLog.log("DY2", "楼中楼开 ${c.id} 自带已齐=${seed.size}/${c.replyCount}，不再请求")
            return
        }
        repBusy[c.id] = true
        DebugLog.log("DY2", "楼中楼开 ${c.id} 自带=${seed.size} 总数=${c.replyCount} 第${index}条")
        dy2CmScope.launch {
            try {
                // ★ 25.63.26：点击法要按正文/用户名/楼层定位这条评论，参数必须带上
                val page = runCatching {
                    Dy2Api.replies(
                        awemeId = post.id,
                        commentId = c.id,
                        cursor = 0L,
                        count = 20,
                        expectReply = c.replyCount,
                        expectText = c.text,
                        expectUser = c.user,
                        expectIndex = index,
                    )
                }
                    .onFailure { DebugLog.log("DY2", "楼中楼 ${c.id} 异常 ${it.javaClass.simpleName}: ${it.message}") }
                    .getOrNull()
                if (page != null && page.list.isNotEmpty()) {
                    val merged = mergeMine(page.list, c.id)
                    reps[c.id] = merged
                    repCursor[c.id] = page.cursor
                    repMore[c.id] = page.hasMore
                    DyCache.putReplies(DyCache.kReplies(post.id, c.id), page.list)
                    DebugLog.log("DY2", "楼中楼 ${c.id} 拿到 ${page.list.size} 条 more=${page.hasMore}")
                } else if (reps[c.id].isNullOrEmpty()) {
                    repMore[c.id] = false
                    repErr[c.id] = true
                    DebugLog.log("DY2", "楼中楼 ${c.id} 没拿到：${Dy2Api.lastNote.take(60)}")
                } else {
                    // 自带的几条还在，但更多没取到：标失败让用户能重试
                    repErr[c.id] = true
                    DebugLog.log("DY2", "楼中楼 ${c.id} 只拿到自带 ${reps[c.id]?.size} 条：${Dy2Api.lastNote.take(60)}")
                }
            } finally {
                repBusy[c.id] = false
            }
        }
    }

    fun moreReplies(c: DouyinApi.Comment) {
        if (repBusy[c.id] == true) return
        repBusy[c.id] = true
        dy2CmScope.launch {
            try {
                val page = runCatching { Dy2Api.replies(post.id, c.id, repCursor[c.id] ?: 0L) }
                    .onFailure { DebugLog.log("DY2", "楼中楼更多 ${c.id} 异常: ${it.message}") }
                    .getOrNull()
                if (page != null) {
                    val old = reps[c.id].orEmpty()
                    val ids = old.map { it.id }.toSet()
                    reps[c.id] = old + page.list.filter { it.id !in ids }
                    repCursor[c.id] = page.cursor
                    repMore[c.id] = page.hasMore
                } else repMore[c.id] = false
            } finally {
                repBusy[c.id] = false
            }
        }
    }

    LaunchedEffect(post.id) { loadMore(true) }

    val state = rememberLazyListState()
    // 排序只在已拉到的这批评论上生效；切排序后回到顶部，免得停在中间看半天
    val shown = remember(list, order) {
        when (order) {
            1 -> list.sortedByDescending { it.createdAt }
            else -> list.sortedByDescending { cmLikes(it.likes) }
        }
    }
    LaunchedEffect(order) { runCatching { state.scrollToItem(0) } }
    LaunchedEffect(state, hasMore) {
        snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last ->
                if (hasMore && list.isNotEmpty() && last >= list.size - 2 && !loading) loadMore(false)
            }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .height(height)
            // 键盘弹出时整体上移 IME 高度，输入行不再被挡；键盘收起归零
            .offset { IntOffset(0, -imePx) }
            // ★ 25.63.82：底部回到面板同色（用户明确要求：下面应该是白的，跟面板一致，
            //   只是那条系统手势白条要浮在评论面板上面）。面板照旧铺到屏幕最底，
            //   留白改到列表内部（contentPadding），最后一条不会被白条压住。
            .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
            .background(DyColors.bg),
    ) {
        Box(Modifier.fillMaxWidth().padding(top = 7.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(34.dp, 4.dp).clip(RoundedCornerShape(2.dp)).background(dyInk(0.14f)))
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // ★ 左上角显示这条视频的总评论数（来自 comment_count），不是当前拉到的条数。
            //   以前优先用 total（本页条数），所以永远显示「评论 20」这种分页数字。
            val totalText = post.comments.ifBlank { if (total > 0) total.toString() else "0" }
            BasicText(
                "评论 " + fmtWan(totalText),
                style = AppText.title(16.5f).copy(color = DyColors.t1),
            )
            Spacer(Modifier.weight(1f))
            // ★ 25.63.68：排序切换。热门 = 点赞多的在前，最新 = 发布时间新的在前
            CmSortChip("热门", order == 0) { order = 0 }
            Spacer(Modifier.width(6.dp))
            CmSortChip("最新", order == 1) { order = 1 }
            Spacer(Modifier.width(4.dp))
            Box(
                Modifier.size(30.dp).clip(CircleShape).clickable { onClose() },
                contentAlignment = Alignment.Center,
            ) { AppIcon(Icons.Rounded.Close, DyColors.t3, 18.dp) }
        }

        if (note.isNotBlank()) {
            // ★ 25.63.20：没取到 / 没发出去 / 已发布 都用彩色提示条，不再是灰字
            Dy2TipPill(
                text = note,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
            )
        }
        // 「已发布」这类成功回执看一眼就行，两秒多自己收起；失败的那句留着让人看清楚原因
        LaunchedEffect(note) {
            if (note.isNotBlank() && dy2TipKind(note) == Dy2TipKind.GOOD) {
                kotlinx.coroutines.delay(2_400)
                note = ""
            }
        }

        // ★ 25.63.81：底部不再单独垫一条空白（面板自己已经整体缩进 navBottom），
        //   列表滚到底时最后一条正好停在面板下沿，白条浮在面板下面的视频上。
        LazyColumn(
            state = state,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            // ★ 25.63.82：白条（导航栏）那一段留在列表内部，滚到底时最后一条正好停在白条上方，
            //   白条浮在面板的白底上，不会压住文字。
            contentPadding = PaddingValues(bottom = navBottom + 10.dp),
        ) {
            items(shown.size) { i ->
                val c = shown[i]
                // ★ 25.63.65：去卡片化。一级评论直接平铺，行距收到 4dp，
                //   一屏能多看三到四条；楼中楼和「展开 N 条回复」按用户要求整体去掉。
                CmRow(c = c)
            }
            if (loading && list.isNotEmpty()) {
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                    ) { RotatingLoader(size = 16.dp) }
                }
            }
            item { Spacer(Modifier.height(6.dp)) }
        }
    }
}

@Composable
private fun CmSortChip(text: String, on: Boolean, onClick: () -> Unit) {
    val bg = if (on) AppColors.accent.copy(alpha = 0.16f) else DyColors.field
    val fg = if (on) AppColors.accent else DyColors.t3
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        BasicText(text, style = AppText.normal(12f, FontWeight.Medium).copy(color = fg))
    }
}

/** 评论点赞数排序用："1234" / "1.2万" / "3.4w" 都认得，认不出就按 0 */
private fun cmLikes(text: String): Double {
    val s = text.trim().lowercase().replace(",", "")
    if (s.isBlank()) return 0.0
    val unit = when {
        s.endsWith("万") || s.endsWith("w") -> 10_000.0
        s.endsWith("亿") -> 100_000_000.0
        else -> 1.0
    }
    val num = s.removeSuffix("万").removeSuffix("w").removeSuffix("亿").toDoubleOrNull() ?: 0.0
    return num * unit
}

@Composable
private fun CmRow(c: DouyinApi.Comment) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(top = 5.dp, bottom = 5.dp),
    ) {
        Box(
            Modifier.size(30.dp).clip(CircleShape).background(DyColors.field),
            contentAlignment = Alignment.Center,
        ) {
            if (c.avatar.isNotBlank()) {
                AsyncImage(
                    model = c.avatar,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                BasicText(
                    c.user.trim().take(1).ifBlank { "我" },
                    style = AppText.normal(13f, FontWeight.Medium).copy(color = DyColors.t2),
                )
            }
        }
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            BasicText(
                c.user.ifBlank { "抖音用户" },
                style = AppText.normal(13f, FontWeight.Medium).copy(color = DyColors.t2),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            EmoteText(c, size = 14f, color = DyColors.t1)
            if (c.image.isNotBlank()) {
                Spacer(Modifier.height(5.dp))
                AsyncImage(
                    model = c.image,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .height(110.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(DyColors.field)
                        .clickable { ImageViewer.open(listOf(c.image)) },
                )
            }
            // ★ 25.63.65：每条评论只留 IP 属地 + 日期；
            //   「回复」按钮、爱心图标和点赞数按用户要求全部去掉，行高更紧。
            if (c.createdAt > 0 || c.ip.isNotBlank()) {
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (c.createdAt > 0) {
                        BasicText(
                            ago(c.createdAt),
                            style = AppText.normal(11f, FontWeight.Normal).copy(color = DyColors.t4),
                        )
                        if (c.ip.isNotBlank()) Spacer(Modifier.width(8.dp))
                    }
                    if (c.ip.isNotBlank()) {
                        BasicText(
                            c.ip,
                            style = AppText.normal(11f, FontWeight.Normal).copy(color = DyColors.t4),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/** 评论时间：刚刚 / N分钟前 / N小时前 / N天前 / 月-日 */
private fun ago(ms: Long): String {
    if (ms <= 0) return ""
    val d = System.currentTimeMillis() - ms
    return when {
        d < 60_000 -> "刚刚"
        d < 3_600_000 -> (d / 60_000).toString() + "分钟前"
        d < 86_400_000L -> (d / 3_600_000).toString() + "小时前"
        d < 7 * 86_400_000L -> (d / 86_400_000L).toString() + "天前"
        else -> {
            val c = java.util.Calendar.getInstance().apply { timeInMillis = ms }
            "%d-%02d".format(c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH))
        }
    }
}
