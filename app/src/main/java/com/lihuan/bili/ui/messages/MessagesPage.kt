package com.lihuan.bili.ui.messages

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lihuan.bili.data.BiliApi
import com.lihuan.bili.data.Prefs
import com.lihuan.bili.data.ChatSession
import com.lihuan.bili.data.FanItem
import com.lihuan.bili.data.MsgItem
import com.lihuan.bili.data.MsgUnread
import com.lihuan.bili.data.Session
import com.lihuan.bili.ui.components.AppIcon
import com.lihuan.bili.ui.components.FeedImage
import com.lihuan.bili.ui.components.FeedSkeleton
import com.lihuan.bili.ui.components.HintBox
import com.lihuan.bili.ui.components.LoadingRow
import com.lihuan.bili.ui.components.PageScaffold
import com.lihuan.bili.ui.components.formatDate
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import kotlinx.coroutines.launch

private val BiliPink = Color(0xFFFB7299)
private val ReplyGreen = Color(0xFF23C08A)
private val LikePink = Color(0xFFFF5C8A)
private val FanBlue = Color(0xFF3C9DFF)

private data class MsgTab(
    val key: String,
    val title: String,
    val tint: Color,
    val icon: ImageVector,
)

/** 三块入口，顺序和官方一致：收到回复 / 收到喜欢 / 新增粉丝。 */
private val TABS = listOf(
    MsgTab("reply", "收到回复", ReplyGreen, Icons.Rounded.ChatBubble),
    MsgTab("like", "收到喜欢", LikePink, Icons.Rounded.ThumbUp),
    MsgTab("fans", "新增粉丝", FanBlue, Icons.Rounded.PersonAdd),
)

/** 「我的」页铃铛角标：打开消息页就清零，回首页立刻同步，不再各算各的。 */
object MsgBadge {
    var count by mutableIntStateOf(0)

    /** 扣掉「一键清除」基线后的未读数（回复/at/点赞），和消息页里显示的数字对得上 */
    fun from(u: MsgUnread): Int {
        val baseReply = Prefs.int("msg_clear_reply")
        val baseLike = Prefs.int("msg_clear_like")
        val reply = if (u.reply < baseReply) u.reply else u.reply - baseReply
        val like = if (u.like < baseLike) u.like else u.like - baseLike
        return reply.coerceAtLeast(0) + like.coerceAtLeast(0) + u.at.coerceAtLeast(0)
    }

    /** 私信会话里还没点开的条数：点进去过（记过 chat_read）的那条不算 */
    fun chatUnread(list: List<ChatSession>): Int =
        list.sumOf { s ->
            if (s.time > Prefs.long("chat_read_${s.mid}")) s.unread.coerceAtLeast(0) else 0
        }
}

/**
 * 消息页：上面三块入口，下面默认是「聊天列表」（私信）。
 * 版式照官方：入口是浅底圆角方块 + 彩色图标，列表整条白底、头像 + 名字 + 最后一条 + 时间 + 免打扰铃铛。
 * 收到回复 / 收到喜欢 各自是官方那种「两行正文 + 下方时间 + 右侧视频封面」；
 * 新增粉丝是「谁关注了我 + 日期 + 回关」。
 */
@Composable
fun MessagesPage(
    onBack: () -> Unit,
    onOpenVideo: (String, String) -> Unit,
    onOpenUser: (Long, String, String) -> Unit,
    onOpenChat: (Long, String, String) -> Unit = { _, _, _ -> },
    onOpenVideoAtComment: (String, String, Long, Long) -> Unit = { bvid, title, _, _ ->
        onOpenVideo(bvid, title)
    },
) {
    // 0 = 聊天列表（默认，和官方一致）；1 回复 / 2 喜欢 / 3 新增粉丝
    var mode by remember { mutableIntStateOf(0) }
    var items by remember { mutableStateOf<List<MsgItem>>(emptyList()) }
    var cursor by remember { mutableStateOf(0L) }
    var likeCursor by remember { mutableStateOf(0L) }
    var end by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var unread by remember { mutableStateOf(MsgUnread()) }
    // 「清除红点」时记下当时的未读数当基线：之后接口报的还是旧数字，减掉基线就剩真正的新消息
    var baseReply by remember { mutableIntStateOf(Prefs.int("msg_clear_reply")) }
    var baseLike by remember { mutableIntStateOf(Prefs.int("msg_clear_like")) }
    val shownUnread = MsgUnread(
        reply = (unread.reply - baseReply).coerceAtLeast(0),
        like = (unread.like - baseLike).coerceAtLeast(0),
        at = unread.at,
        sys = unread.sys,
    )
    var sessions by remember { mutableStateOf<List<ChatSession>>(emptyList()) }
    // 系统通知会话（社区中心）点进去是官方那种「登录操作通知」卡片页，不是私信
    var sysSession by remember { mutableStateOf<ChatSession?>(null) }
    var chatLoading by remember { mutableStateOf(false) }
    // 清除所有消息前先问一句；点重试时改 reloadTick 重拉当前这一类
    var askClear by remember { mutableStateOf(false) }
    var reloadTick by remember { mutableIntStateOf(0) }
    // 三个入口的红色数字角标：只算「上次看过这个入口之后」的新消息，点开哪个清哪个
    var badgeReply by remember { mutableIntStateOf(0) }
    var badgeLike by remember { mutableIntStateOf(0) }
    var badgeFans by remember { mutableIntStateOf(0) }
    // 新增粉丝
    var fans by remember { mutableStateOf<List<FanItem>>(emptyList()) }
    var fanTotal by remember { mutableLongStateOf(0L) }
    var fanPage by remember { mutableIntStateOf(1) }
    var fanEnd by remember { mutableStateOf(false) }
    var fanLoading by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    // 进了消息页就当已读，首页铃铛的角标一起清掉
    LaunchedEffect(Unit) { MsgBadge.count = 0 }

    LaunchedEffect(Unit, Session.stateVersion) {
        if (!Session.isLogin) return@LaunchedEffect
        // 先举骨架屏再发请求：以前是「空态提示 → 骨架 → 真列表」三连闪，
        // 因为骨架要等 unread 那一串请求回来才亮，中间空档就先露出「还没有私信会话」
        chatLoading = true
        unread = runCatching { BiliApi.msgUnread() }.getOrDefault(MsgUnread())
        // 在别处（官方 App / 网页）已经读过，接口数字比基线还小：基线作废，别把新消息也减没了
        if (unread.reply < baseReply) { baseReply = 0; Prefs.put("msg_clear_reply", 0) }
        if (unread.like < baseLike) { baseLike = 0; Prefs.put("msg_clear_like", 0) }
        // 进过消息页就当这批已读：基线推到当前值，返回「我的」时头像旁铃铛不会残留旧红点
        if (unread.reply >= baseReply) { baseReply = unread.reply; Prefs.put("msg_clear_reply", unread.reply) }
        if (unread.like >= baseLike) { baseLike = unread.like; Prefs.put("msg_clear_like", unread.like) }
        // 入口红角标：上次看过该入口时的数字当基线，只把之后新增的亮出来
        badgeReply = (unread.reply - Prefs.int("msg_tab_reply")).coerceAtLeast(0)
        badgeLike = (unread.like - Prefs.int("msg_tab_like")).coerceAtLeast(0)
        runCatching { BiliApi.newFans(1) }.getOrNull()?.let { (_, total) ->
            val seen = Prefs.long("msg_tab_fans")
            badgeFans = if (seen <= 0L) 0 else (total - seen).coerceIn(0L, 999L).toInt()
        }
        chatLoading = true
        sessions = runCatching { BiliApi.chatSessions() }.getOrDefault(emptyList())
            .map { s ->
                // 点进去过 / 手动清过红点的会话不再显示未读
                if (s.time <= Prefs.long("chat_read_${s.mid}")) s.copy(unread = 0) else s
            }
        chatLoading = false
    }

    LaunchedEffect(mode, Session.stateVersion, reloadTick) {
        if (!Session.isLogin) return@LaunchedEffect
        // 点进某个入口就把它上面那个红角标清掉，基线推到当前数字
        when (mode) {
            1 -> { Prefs.put("msg_tab_reply", unread.reply); badgeReply = 0 }
            2 -> { Prefs.put("msg_tab_like", unread.like); badgeLike = 0 }
        }
        when (mode) {
            0 -> return@LaunchedEffect
            3 -> {
                badgeFans = 0
                if (fans.isNotEmpty()) return@LaunchedEffect
                fanLoading = true
                val (list, total) = runCatching { BiliApi.newFans(1) }
                    .getOrDefault(emptyList<FanItem>() to 0L)
                fans = list
                fanTotal = total
                if (total > 0L) Prefs.put("msg_tab_fans", total)
                fanPage = 1
                fanEnd = list.size < 30
                fanLoading = false
            }
            else -> {
                items = emptyList()
                cursor = 0L
                likeCursor = 0L
                end = true
                loading = true
                // 首屏一次拉 3 页：官方进来就能连着翻，别只露几条还得等滑到底
                val acc = ArrayList<MsgItem>()
                var id = 0L
                var time = 0L
                var done = false
                for (round in 0 until 3) {
                    val page = runCatching { BiliApi.msgFeed(TABS[mode - 1].key, id, time) }
                        .getOrDefault(BiliApi.MsgPage())
                    acc += page.items.filter { next -> acc.none { it.id == next.id } }
                    id = page.id
                    time = page.likeTime
                    done = page.end || page.items.isEmpty()
                    if (done) break
                }
                items = acc
                cursor = id
                likeCursor = time
                end = done
                loading = false
            }
        }
    }

    // 滑到底自动续页：单类消息和粉丝列表都走这里
    LaunchedEffect(mode) {
        snapshotFlow {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            info.totalItemsCount > 0 && last >= info.totalItemsCount - 3
        }.collect { near ->
            if (!near) return@collect
            if (mode == 3) {
                if (fanLoading || fanEnd) return@collect
                fanLoading = true
                val (list, total) = runCatching { BiliApi.newFans(fanPage + 1) }
                    .getOrDefault(emptyList<FanItem>() to fanTotal)
                if (list.isNotEmpty()) {
                    fans = fans + list.filter { next -> fans.none { it.mid == next.mid } }
                }
                fanTotal = total
                fanPage += 1
                fanEnd = list.isEmpty()
                fanLoading = false
                return@collect
            }
            if (mode == 0 || loadingMore || end || items.isEmpty()) return@collect
            loadingMore = true
            val page = runCatching { BiliApi.msgFeed(TABS[mode - 1].key, cursor, likeCursor) }
                .getOrDefault(BiliApi.MsgPage())
            if (page.items.isNotEmpty()) {
                items = items + page.items.filter { next -> items.none { it.id == next.id } }
            }
            cursor = page.id
            likeCursor = page.likeTime
            end = page.end
            loadingMore = false
        }
    }

    Box(Modifier.fillMaxSize()) {
    PageScaffold(
        title = "消息",
        onBack = onBack,
        actions = {
            // 一键清除：所有消息红点（三类入口的粉点 + 聊天列表未读数）一起清掉
            Box(
                Modifier
                    .padding(end = 8.dp)
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable { askClear = true },
                contentAlignment = Alignment.Center,
            ) { AppIcon(Icons.Rounded.NotificationsOff, AppColors.primary, 20.dp) }
        },
    ) { padding ->
        if (!Session.isLogin) {
            Column(Modifier.fillMaxSize().padding(padding)) {
                HintBox("登录后可查看消息", "返回", onBack)
            }
            return@PageScaffold
        }

        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            state = listState,
            contentPadding = PaddingValues(bottom = 28.dp),
        ) {
            item {
                EntryBand(
                    badges = listOf(badgeReply, badgeLike, badgeFans),
                    mode = mode,
                    onPick = { mode = it },
                )
            }
            item { Spacer(Modifier.height(10.dp)) }
            item {
                SectionBar(
                    title = if (mode == 0) "聊天列表" else TABS[mode - 1].title,
                    total = if (mode == 3) fanTotal else 0L,
                    showBack = mode > 0,
                    onBack = { mode = 0 },
                )
            }

            when (mode) {
                0 -> {
                    if (chatLoading && sessions.isEmpty()) item { FeedSkeleton(6) }
                    if (!chatLoading && sessions.isEmpty()) {
                        item { HintBox("还没有私信会话，去视频页给 UP 主发一条吧", null, null) }
                    }
                    items(sessions, key = { "c" + it.mid }) { s ->
                        ChatSessionRow(s) {
                            // 点进会话就算读过：当前行立刻去角标，并记下这次读的时间
                            val now = System.currentTimeMillis() / 1000
                            Prefs.put("chat_read_${s.mid}", now)
                            sessions = sessions.map { if (it.mid == s.mid) it.copy(unread = 0) else it }
                            // 社区中心这类系统通知：进通知详情页，别当私信聊
                            if (isSysSession(s)) sysSession = s else onOpenChat(s.mid, s.name, s.face)
                        }
                    }
                }
                3 -> {
                    if (fanLoading && fans.isEmpty()) item { FeedSkeleton(6) }
                    if (!fanLoading && fans.isEmpty()) item { HintBox("还没有新增粉丝", null, null) }
                    items(fans, key = { "f" + it.mid }) { fan ->
                        FanRow(fan, onOpen = { onOpenUser(fan.mid, fan.name, fan.face) }) {
                            scope.launch {
                                val code = runCatching { BiliApi.setFollow(fan.mid, true) }
                                    .getOrDefault(-1L)
                                if (code == 0L) {
                                    fans = fans.map { if (it.mid == fan.mid) it.copy(mutual = true) else it }
                                    com.lihuan.bili.ui.components.Haptics.confirm()
                                }
                            }
                        }
                    }
                    if (fanLoading && fans.isNotEmpty()) item { LoadingRow() }
                }
                else -> {
                    if (loading) item { FeedSkeleton(6) }
                    if (!loading && items.isEmpty()) {
                        // 收到的赞偶尔整页拉空（接口参数或风控），给个能重试的提示，别只写「这里还没有消息」
                        if (TABS[mode - 1].key == "like") {
                            item { HintBox("没拉到收到的赞，点这里重试", "重试") { reloadTick++ } }
                        } else {
                            item { HintBox("这里还没有消息", null, null) }
                        }
                    }

                    items(items, key = { "m" + it.id }) { msg ->
                        if (TABS[mode - 1].key == "reply") {
                            ReplyRow(msg) { onOpenVideoAtComment(msg.bvid, msg.title, msg.rpid, msg.rootId) }
                        } else {
                            MessageRow(
                                msg = msg,
                                kind = TABS[mode - 1].key,
                                onOpen = {
                                    when {
                                        msg.bvid.isNotBlank() -> onOpenVideo(msg.bvid, msg.title)
                                        msg.mid > 0L -> onOpenUser(msg.mid, msg.uname, msg.avatar)
                                    }
                                },
                            )
                        }
                    }

                    if (loadingMore) item { LoadingRow() }
                    if (!loading && !loadingMore && end && items.isNotEmpty()) {
                        item {
                            Box(
                                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                BasicText(
                                    "没有更多消息了",
                                    style = AppText.normal(11f).copy(color = AppColors.secondary),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

        // 社区中心通知详情：盖在列表上，返回直接回列表
        sysSession?.let { s ->
            SysNotifyPage(
                mid = s.mid,
                title = s.name,
                onBack = { sysSession = null },
                fallback = s.preview,
            )
        }
    }

    if (askClear) {
        ClearAllDialog(
            onDismiss = { askClear = false },
            onConfirm = {
                askClear = false
                val now = System.currentTimeMillis() / 1000
                baseReply = unread.reply
                baseLike = unread.like
                Prefs.put("msg_clear_reply", unread.reply)
                Prefs.put("msg_clear_like", unread.like)
                sessions.forEach { Prefs.put("chat_read_${it.mid}", now) }
                sessions = sessions.map { it.copy(unread = 0) }
                badgeReply = 0
                badgeLike = 0
                badgeFans = 0
                MsgBadge.count = 0
                com.lihuan.bili.ui.components.Haptics.confirm()
            },
        )
    }
}

/** 清除所有消息的二次确认：只清红点，聊天记录不动，这点在文案里写清楚。 */
@Composable
private fun ClearAllDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val window = (androidx.compose.ui.platform.LocalView.current.parent
            as? androidx.compose.ui.window.DialogWindowProvider)?.window
        androidx.compose.runtime.SideEffect {
            window?.setDimAmount(0.45f)
            window?.setBackgroundDrawable(
                android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)
            )
        }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                Modifier
                    .fillMaxWidth(0.82f)
                    .clip(RoundedCornerShape(20.dp))
                    .background(AppColors.card)
                    .padding(top = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                BasicText(
                    "清除所有消息",
                    style = AppText.title(16.5f).copy(
                        color = AppColors.primary,
                        fontWeight = AppText.weight(FontWeight.SemiBold),
                    ),
                )
                Spacer(Modifier.height(10.dp))
                BasicText(
                    "清除后三类消息的红点和聊天列表的未读数都会消失，聊天记录本身不会删除。",
                    style = AppText.normal(13f).copy(color = AppColors.secondary),
                    modifier = Modifier.padding(horizontal = 26.dp),
                )
                Spacer(Modifier.height(18.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(0.6.dp)
                        .background(AppColors.primary.copy(alpha = 0.07f)),
                )
                Row(Modifier.fillMaxWidth().height(52.dp)) {
                    Box(
                        Modifier.weight(1f).fillMaxSize().clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            "取消",
                            style = AppText.normal(15f).copy(color = AppColors.primary),
                        )
                    }
                    Box(
                        Modifier
                            .width(0.6.dp)
                            .fillMaxHeight()
                            .background(AppColors.primary.copy(alpha = 0.07f)),
                    )
                    Box(
                        Modifier.weight(1f).fillMaxSize().clickable(onClick = onConfirm),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            "清除",
                            style = AppText.normal(15f).copy(
                                color = AppColors.accent,
                                fontWeight = AppText.weight(FontWeight.SemiBold),
                            ),
                        )
                    }
                }
            }
        }
    }
}

/** 顶部三块入口：浅底圆角方块 + 彩色图标，有未读就在右上角挂一个红色数字角标。 */
@Composable
private fun EntryBand(badges: List<Int>, mode: Int, onPick: (Int) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(AppColors.card)
            .padding(horizontal = 6.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        TABS.forEachIndexed { index, tab ->
            EntryTile(
                label = tab.title,
                icon = tab.icon,
                tint = tab.tint,
                count = badges.getOrElse(index) { 0 },
                selected = mode == index + 1,
                modifier = Modifier.weight(1f),
            ) { onPick(index + 1) }
        }
    }
}

@Composable
private fun EntryTile(
    label: String,
    icon: ImageVector,
    tint: Color,
    count: Int,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            Box(
                Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        if (selected) tint.copy(alpha = 0.14f)
                        else AppColors.primary.copy(alpha = 0.045f),
                    ),
                contentAlignment = Alignment.Center,
            ) { AppIcon(icon, tint, 26.dp) }
            if (count > 0) {
                // 官方那种红色数字角标：1–99 直接写，超过 99 写 99+
                val text = if (count > 99) "99+" else count.toString()
                val wide = text.length > 1
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 2.dp, y = (-2).dp)
                        .height(16.dp)
                        .widthIn(min = 16.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFFFA5A57))
                        .border(1.5.dp, AppColors.card, RoundedCornerShape(8.dp))
                        .padding(horizontal = if (wide) 4.dp else 0.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        text,
                        style = AppText.numbers(10f).copy(
                            color = Color.White,
                            fontWeight = AppText.weight(FontWeight.SemiBold),
                        ),
                        maxLines = 1,
                    )
                }
            }
        }
        Spacer(Modifier.height(9.dp))
        BasicText(
            label,
            style = AppText.normal(12f, if (selected) FontWeight.SemiBold else FontWeight.Normal)
                .copy(color = if (selected) AppColors.accent else AppColors.primary),
        )
    }
}

/** 列表小标题：默认「聊天列表」，点进某一类消息后变成带返回箭头的标题。 */
@Composable
private fun SectionBar(title: String, total: Long, showBack: Boolean, onBack: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(AppColors.card)
            .padding(
                start = if (showBack) 8.dp else 16.dp,
                end = 16.dp,
                top = 14.dp,
                bottom = 8.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showBack) {
            Box(
                Modifier.size(30.dp).clip(CircleShape).clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) { AppIcon(Icons.Rounded.ArrowBack, AppColors.primary, 18.dp) }
            Spacer(Modifier.width(2.dp))
        }
        BasicText(
            title,
            style = AppText.title(15.5f).copy(color = AppColors.primary, fontWeight = AppText.weight(FontWeight.SemiBold)),
            modifier = Modifier.weight(1f),
        )
        if (total > 0L) {
            BasicText(
                "共 $total 位",
                style = AppText.numbers(11.5f).copy(color = AppColors.secondary),
            )
        }
    }
}

/**
 * 私信会话行：左边头像 + 名字/最后一条，右边固定一列（时间在上、未读数+铃铛在下）。
 * 时间放在固定宽度的一列里，几行才对得齐。
 */
@Composable
private fun ChatSessionRow(session: ChatSession, onOpen: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(AppColors.card)
            .clickable(onClick = onOpen)
            .padding(start = 16.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 名片接口没给头像时别留个灰圆块，画个人形占位更像回事；
        // 社区中心这类系统号压根没有头像接口，给一个粉色底 + 「社」的品牌圆，官方也是这个位置
        if (session.face.isBlank()) {
            if (isSysSession(session)) {
                Box(
                    Modifier
                        .size(50.dp)
                        .clip(CircleShape)
                        .background(AppColors.accent),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        "社",
                        style = AppText.title(19f).copy(
                            color = Color.White,
                            fontWeight = AppText.weight(FontWeight.Bold),
                        ),
                    )
                }
            } else {
                Box(
                    Modifier
                        .size(50.dp)
                        .clip(CircleShape)
                        .background(AppColors.primary.copy(alpha = 0.10f)),
                    contentAlignment = Alignment.Center,
                ) { AppIcon(Icons.Rounded.Person, AppColors.secondary, 26.dp) }
            }
        } else {
            FeedImage(session.face, Modifier.size(50.dp), CircleShape)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    session.name,
                    style = AppText.title(15f).copy(color = AppColors.primary, fontWeight = AppText.weight(FontWeight.SemiBold)),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (session.special) {
                    Spacer(Modifier.width(6.dp))
                    SpecialTag()
                }
            }
            Spacer(Modifier.height(6.dp))
            BasicText(
                session.preview,
                style = AppText.normal(13f).copy(color = AppColors.secondary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(
            Modifier.width(72.dp),
            horizontalAlignment = Alignment.End,
        ) {
            BasicText(
                shortTime(session.time),
                style = AppText.numbers(11.5f).copy(color = AppColors.secondary),
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (session.unread > 0) {
                    UnreadBadge(session.unread)
                    Spacer(Modifier.width(6.dp))
                }
                AppIcon(
                    Icons.Rounded.NotificationsNone,
                    AppColors.secondary.copy(alpha = 0.45f),
                    15.dp,
                )
            }
        }
    }
    RowDivider()
}

/** 系统通知会话（社区中心 / 通知小助手）：没有名片也没有头像，点进去该看通知卡片，不是私信 */
internal fun isSysSession(s: ChatSession): Boolean {
    val n = s.name
    return n.contains("社区中心") || n.contains("通知小助手") || n.contains("系统通知")
}

/**
 * 收到回复 / 收到喜欢 行：照官方，两行正文 + 下面时间，右侧一张视频封面小图。
 * 收藏/点赞的文案由后端给（content 里一般就是「收藏了我的视频」这类），没有再兜底。
 */
@Composable
private fun MessageRow(msg: MsgItem, kind: String, onOpen: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(AppColors.card)
            .clickable(onClick = onOpen)
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FeedImage(msg.avatar, Modifier.size(42.dp), CircleShape)
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) {
            BasicText(
                text = previewText(msg, kind),
                style = AppText.normal(13.5f).copy(color = AppColors.primary),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(7.dp))
            BasicText(
                shortTime(msg.time),
                style = AppText.numbers(11f).copy(color = AppColors.secondary),
            )
        }
        if (msg.cover.isNotBlank()) {
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier
                    .size(width = 72.dp, height = 44.dp)
                    .clip(RoundedCornerShape(6.dp)),
            ) {
                FeedImage(msg.cover, Modifier.fillMaxSize(), RoundedCornerShape(6.dp))
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(Color(0x66000000)),
                    contentAlignment = Alignment.Center,
                ) { AppIcon(Icons.Rounded.PlayArrow, Color.White, 13.dp) }
            }
        }
    }
    RowDivider(start = 71.dp)
}

/**
 * 「收到回复」行，照官方图：头像 + 「名字 对我的视频发表了评论 / 回复了我的评论」
 * + 评论正文两行 + 下面「日期 · 回复 · 点赞」，右侧有封面就小图、没有就竖排视频标题。
 */
@Composable
private fun ReplyRow(msg: MsgItem, onOpen: () -> Unit) {
    val topLevel = msg.rootId <= 0L || msg.rootId == msg.rpid
    Row(
        Modifier
            .fillMaxWidth()
            .background(AppColors.card)
            .clickable(onClick = onOpen)
            .padding(start = 16.dp, end = 14.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.Top,
    ) {
        FeedImage(msg.avatar, Modifier.size(42.dp), CircleShape)
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    msg.uname.ifBlank { "有人" },
                    style = AppText.title(14.5f).copy(color = AppColors.primary, fontWeight = AppText.weight(FontWeight.SemiBold)),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // 名字给足宽度，挤的时候由后半句省略，不再把名字截成「枫已…」
                BasicText(
                    if (topLevel) " 对我的视频发表了评论" else " 回复了我的评论",
                    style = AppText.normal(13f).copy(color = AppColors.secondary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(6.dp))
            BasicText(
                msg.content.ifBlank { msg.title },
                style = AppText.normal(13.5f).copy(color = AppColors.primary),
                // 官方这里正文是整段显示，之前卡两行会把稍长的评论截掉半截
                maxLines = 6,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(9.dp))
            BasicText(
                shortTime(msg.time),
                style = AppText.numbers(11f).copy(color = AppColors.secondary),
            )
        }
        Spacer(Modifier.width(10.dp))
        if (msg.cover.isNotBlank()) {
            Box(
                Modifier
                    .size(width = 72.dp, height = 44.dp)
                    .clip(RoundedCornerShape(6.dp)),
            ) {
                FeedImage(msg.cover, Modifier.fillMaxSize(), RoundedCornerShape(6.dp))
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(Color(0x66000000)),
                    contentAlignment = Alignment.Center,
                ) { AppIcon(Icons.Rounded.PlayArrow, Color.White, 13.dp) }
            }
        } else if (msg.title.isNotBlank()) {
            // 回复的是别人视频下的我的评论：官方这里放的是视频标题
            BasicText(
                msg.title,
                style = AppText.normal(11.5f).copy(color = AppColors.secondary),
                maxLines = 6,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.width(84.dp),
            )
        }
    }
    RowDivider(start = 71.dp)
}

/** 新增粉丝行：谁关注了我 + 日期，右边「回关」/「已互粉」。 */
@Composable
private fun FanRow(fan: FanItem, onOpen: () -> Unit, onFollow: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(AppColors.card)
            .clickable(onClick = onOpen)
            .padding(start = 16.dp, end = 16.dp, top = 13.dp, bottom = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FeedImage(fan.face, Modifier.size(44.dp), CircleShape)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    fan.name,
                    style = AppText.title(14.5f).copy(color = AppColors.primary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                BasicText(
                    " 关注了我",
                    style = AppText.normal(13.5f).copy(color = AppColors.secondary),
                )
            }
            Spacer(Modifier.height(5.dp))
            BasicText(
                fanTime(fan.time),
                style = AppText.numbers(11f).copy(color = AppColors.secondary),
            )
        }
        Spacer(Modifier.width(10.dp))
        if (fan.mutual) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(AppColors.primary.copy(alpha = 0.08f))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                BasicText(
                    "已互粉",
                    style = AppText.normal(12.5f).copy(color = AppColors.secondary),
                )
            }
        } else {
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .border(1.dp, AppColors.accent, RoundedCornerShape(50))
                    .clickable(onClick = onFollow)
                    .padding(horizontal = 16.dp, vertical = 5.dp),
            ) {
                BasicText(
                    "回关",
                    style = AppText.normal(12.5f).copy(color = AppColors.accent),
                )
            }
        }
    }
    RowDivider()
}

/** 官方那种细描边的「特别关注」小标 */
@Composable
private fun SpecialTag() {
    Box(
        Modifier
            .clip(RoundedCornerShape(4.dp))
            .border(0.8.dp, BiliPink.copy(alpha = 0.5f), RoundedCornerShape(4.dp))
            .padding(horizontal = 4.dp, vertical = 0.5.dp),
    ) {
        BasicText("特别关注", style = AppText.normal(9.5f).copy(color = BiliPink))
    }
}

@Composable
private fun UnreadBadge(count: Int) {
    Box(
        Modifier
            .clip(CircleShape)
            .background(BiliPink)
            .padding(horizontal = 6.dp, vertical = 1.5.dp),
    ) {
        BasicText(
            if (count > 99) "99+" else count.toString(),
            style = AppText.numbers(10f).copy(color = Color.White, fontWeight = AppText.weight(FontWeight.Medium)),
        )
    }
}

@Composable
private fun RowDivider(start: Dp = 78.dp) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = start)
            .height(0.6.dp)
            .background(AppColors.primary.copy(alpha = 0.06f)),
    )
}

private fun previewText(msg: MsgItem, kind: String): String {
    val body = msg.content.ifBlank { msg.title }
    return when (kind) {
        "like" -> {
            val name = msg.uname.ifBlank { "有人" }
            // 后端给的 content 有时是视频标题，只有确实是「赞/收藏/投币」的动作描述才拿来用
            val raw = msg.content
            val action = if (raw.contains("赞了我的") || raw.contains("收藏了") ||
                raw.contains("投币") || raw.contains("点赞了")
            ) raw else "赞了我的视频"
            if (msg.counts > 1) "$name 等总计${msg.counts}人$action" else "$name $action"
        }
        else -> body.ifBlank { "回复了你" }
    }
}

/** 聊天/点赞列表右侧的时间：今天只显示「时:分」，更早显示「月-日」，和官方一致 */
private fun shortTime(ts: Long): String {
    if (ts <= 0L) return ""
    val cal = java.util.Calendar.getInstance().apply { timeInMillis = ts * 1000 }
    val now = java.util.Calendar.getInstance()
    val sameYear = cal.get(java.util.Calendar.YEAR) == now.get(java.util.Calendar.YEAR)
    val sameDay = sameYear && cal.get(java.util.Calendar.DAY_OF_YEAR) == now.get(java.util.Calendar.DAY_OF_YEAR)
    return if (sameDay) {
        "%02d:%02d".format(cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE))
    } else if (sameYear) {
        "%d-%d".format(cal.get(java.util.Calendar.MONTH) + 1, cal.get(java.util.Calendar.DAY_OF_MONTH))
    } else {
        "%d-%d-%d".format(
            cal.get(java.util.Calendar.YEAR),
            cal.get(java.util.Calendar.MONTH) + 1,
            cal.get(java.util.Calendar.DAY_OF_MONTH),
        )
    }
}

/** 粉丝列表的日期：官方写「11月17日」，跨年再加年份 */
private fun fanTime(ts: Long): String {
    if (ts <= 0L) return ""
    val cal = java.util.Calendar.getInstance().apply { timeInMillis = ts * 1000 }
    val now = java.util.Calendar.getInstance()
    val m = cal.get(java.util.Calendar.MONTH) + 1
    val d = cal.get(java.util.Calendar.DAY_OF_MONTH)
    return if (cal.get(java.util.Calendar.YEAR) == now.get(java.util.Calendar.YEAR)) {
        "${m}月${d}日"
    } else {
        "${cal.get(java.util.Calendar.YEAR)}年${m}月${d}日"
    }
}
