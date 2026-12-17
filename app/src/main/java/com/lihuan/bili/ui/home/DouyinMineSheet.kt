package com.lihuan.bili.ui.home

import androidx.compose.foundation.background
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lihuan.bili.data.DouyinApi
import com.lihuan.bili.data.DouyinWork
import com.lihuan.bili.ui.components.FeedImage
import com.lihuan.bili.ui.theme.AppText
import com.lihuan.bili.ui.theme.DyColors
import kotlinx.coroutines.launch
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 「我的」三个 tab 共用一个签名页，进页面必须串行 */
private val mineLock = Mutex()

/**
 * ★ 25.27：记住上次停在哪个分区。
 *
 * 从消息页点视频进播放，返回时这个面板是**重新创建**的（mineOpen 先关再开），
 * 状态全没了就掉回「收藏」—— 用户说「点视频播放后返回应该回到消息列表」。
 * 所以把「是不是消息页 / 哪个分区」放到组件外面存着，重建时照它恢复。
 */
private object DyMineTabState {
    var msg = false
    var kind = DouyinApi.MyKind.COLLECT
}

/**
 * 抖音「我的」：收藏 / 历史 / 点赞 三个列表。
 * 列表走登录态接口（页面 SDK 现签）；历史接口没给的话，退回本机记下的观看记录。
 */
@Composable
internal fun DouyinMineSheet(
    web: android.webkit.WebView?,
    loggedIn: Boolean,
    localHistory: List<DouyinApi.Post>,
    onClose: () -> Unit,
    // ★ 24.80：多带一个「这是哪个分区点进来的」——点赞分区点开的视频，右边的心必须是亮的，
    // 否则用户再点一下就变成「又赞了一次」（服务端那边是重复请求，本地还会翻回未赞）
    onPlay: (List<DouyinApi.Post>, Int, DouyinApi.MyKind) -> Unit,
) {
    var kind by remember { mutableStateOf(DyMineTabState.kind) }
    // ★ 25.23：新增的「消息」页（放在「发布」左边）。它是整块盖在上面的独立页面，
    // 头部和「我的」页那块一模一样，下面才是消息列表
    var msgMode by remember { mutableStateOf(DyMineTabState.msg) }
    // ★ 25.27：聊天页 / 互动消息盖在整层上面（连头部一起盖），回到消息列表才算回到上一级
    var chatFor by remember { mutableStateOf<DouyinApi.DyChat?>(null) }
    var noticeOpen by remember { mutableStateOf(false) }
    // 每次切分区都记下来，面板重建（播放返回）时照它恢复
    LaunchedEffect(msgMode, kind) {
        DyMineTabState.msg = msgMode
        DyMineTabState.kind = kind
    }
    // ★ 24.58：页面内搜索框 —— 只筛当前分区已有的视频（标题 / 作者），不发请求
    var q by remember { mutableStateOf("") }
    // 三个 tab 各自的结果都留着：内存一份、本机磁盘一份。磁盘那份是上次退出前存下的，
    // 一打开先拿它上屏（立刻有内容、不转圈），再在后台刷一次。
    val seed = remember { DyMineStore.loadAll() }
    // ★ 24.48：三个 tab **各存一份状态**。以前 list / cursor / hasMore / err 是共用的四个变量，
    // 切 tab 时上一个 tab 的协程还在往里写（myListDom 的 onGrow 直接 list = part），
    // 于是「点历史看到的是收藏的那批」，而且必须等上一个 tab 拉完（while(loading) delay）
    // 才能开始新的 —— 用户体感就是「很慢、还串数据」。
    class Tab {
        var list by mutableStateOf<List<DouyinApi.Post>>(emptyList())
        var cursor by mutableIntStateOf(0)
        var hasMore by mutableStateOf(true)
        var loading by mutableStateOf(false)
        var err by mutableStateOf<String?>(null)
        var local by mutableStateOf(false)
        var done by mutableStateOf(false)
        var tries by mutableIntStateOf(0)
    }

    val tabs = remember {
        listOf(
            DouyinApi.MyKind.POST,
            DouyinApi.MyKind.COLLECT,
            DouyinApi.MyKind.LIKE,
        )
            .associateWith { k ->
                Tab().apply {
                    // ★ 24.61：先看内存（这次打开 App 里已经拉完的那份），再退回磁盘。
                    // 内存里有就整套照抄 —— 列表、游标、「已经到底」，一个请求都不再发
                    val m = DyMemo.mine(k)
                    if (m != null && m.list.isNotEmpty()) {
                        list = m.list
                        cursor = m.cursor
                        hasMore = m.hasMore
                        done = m.done
                        tries = m.tries
                        local = m.local
                        err = m.err
                    } else {
                        val s = seed[k].orEmpty()
                        list = s
                        // ★ 24.77：磁盘里有上次拉过的就**直接当结果用**，不再自动请求一遍。
                        // 用户的原话是「拉过一次全视频，后面进去就不用申请请求了，又快又省流量」。
                        // tries 也直接置满：两个自动拉取的 LaunchedEffect 都靠它挡住。
                        // 想拿新的就下拉刷新（或点右上角刷新）
                        hasMore = false
                        done = s.isNotEmpty()
                        tries = if (s.isNotEmpty()) 2 else 0
                    }
                }
            }
    }
    val st = tabs.getValue(kind)
    // ★ 24.51：每个 tab 一份滚动状态。共用一个时切过去还停在上一屏的位置，
    // 第一眼看到的就是「上个页面的数据」—— 换 tab 必须从头顶开始
    val grid = remember(kind) { androidx.compose.foundation.lazy.grid.LazyGridState() }

    fun load(k: DouyinApi.MyKind, more: Boolean) {
        val s = tabs.getValue(k)
        if (s.loading) return
        if (more && (s.list.isEmpty() || !s.hasMore)) return
        s.loading = true
        if (!more) { s.tries += 1; s.err = null; s.local = false; s.cursor = 0; s.hasMore = true }
        val w = web
        if (w == null) { s.err = "签名页还没好"; s.loading = false; return }
        // ★ 24.61：这一份状态随时同步进内存，关掉弹层再进来就是原样
        fun sync() {
            DyMemo.putMine(
                k,
                DyMemo.Mine(
                    list = s.list,
                    cursor = s.cursor,
                    hasMore = s.hasMore,
                    done = s.done,
                    tries = s.tries,
                    local = s.local,
                    err = s.err,
                ),
            )
        }
        DouyinWork.scope.launch {
            // 三个 tab 抢同一个签名页（myListDom 每次都要 navigate 到 user/self），
            // 必须串行；但状态各写各的，串行也不串数据
            mineLock.withLock {
            try {
                // 先走官方「我的」主页：接口那几条路子基本都被抖音关了（收藏 404、
                // 点赞 status_code:8、历史只回一页），页面上的作品墙反而稳。
                if (!more) {
                    val dom = runCatching {
                        DouyinApi.myListDom(w, k, 240) { part ->
                            // 边滚边交，而且**只写自己这个 tab**
                            if (part.size >= s.list.size) s.list = part
                            else s.list = (s.list + part).distinctBy { it.id }
                            // 第一屏一到就上屏（界面只看 st.list 空不空），剩下的继续在后台滚
                            if (part.size >= 6) { s.done = true; sync() }
                        }
                    }.getOrElse { emptyList() }
                    if (dom.size >= 8) {
                        s.list = if (dom.size >= s.list.size) dom else (s.list + dom).distinctBy { it.id }
                        s.hasMore = false
                        s.done = true
                        DyMineStore.save(k, s.list)
                        sync()
                        s.loading = false
                        return@launch
                    }
                }
                var c = if (more) s.cursor else 0
                var acc = if (more) s.list else emptyList()
                var morePages = true
                var rounds = 0
                while (rounds < 3 && morePages && acc.size < 120) {
                    val p = DouyinApi.myList(w, k, c, 20)
                    val added = p.list.filter { np -> acc.none { it.id == np.id } }
                    acc = acc + added
                    s.list = acc
                    morePages = p.hasMore && p.list.isNotEmpty()
                    if (p.cursor > c) c = p.cursor else morePages = false
                    rounds++
                }
                s.cursor = c
                s.hasMore = morePages
                if (s.list.isNotEmpty()) {
                    s.done = true
                    DyMineStore.save(k, s.list)
                }
                if (s.list.isEmpty()) {
                    if (k == DouyinApi.MyKind.HISTORY && localHistory.isNotEmpty()) {
                        s.list = localHistory
                        s.hasMore = false
                        s.local = true
                    } else {
                        s.err = "这条列表里没有内容"
                    }
                }
            } catch (t: Throwable) {
                if (!DouyinWork.isCancel(t)) {
                    if (k == DouyinApi.MyKind.HISTORY && !more && localHistory.isNotEmpty()) {
                        s.list = localHistory
                        s.hasMore = false
                        s.local = true
                        s.err = null
                    } else {
                        s.err = t.message?.take(70) ?: "没拉到"
                    }
                    com.lihuan.bili.data.DebugLog.log("DYAPI", "我的列表 ${k.name} 失败 ${t.message}")
                }
            }
            s.loading = false
            sync()
            }
        }
    }

    LaunchedEffect(kind, loggedIn) {
        // 切 tab：直接看这个 tab 自己的东西（缓存先上屏），随后自己去刷。
        // ★ 24.53：已经有数据的就**不再自动拉**（用户要求「加载过一次别重新加载」），
        // 想刷新点右上角；失败两次的分区也不再自动重试，免得每次进来白等十几秒
        val s = tabs.getValue(kind)
        if (s.list.isEmpty() && !s.done && !s.loading && s.tries < 2) {
            load(kind, false)
        }
    }
    // ★ 25.49.5：打开这张表**不再**按顺序预拉三个分区。
    // 以前一打开就跑 3 个 DOM 抓取（每个都要导航到 user/self 再往下滚几十屏，3~8 秒一个），
    // 三个串行、还都占着同一把签名页的锁 —— 用户想看的那个分区被堵在后面，
    // 表现出来就是「我的页面各分区加载很慢」。现在只有真的切到某个空分区才拉它自己。
    LaunchedEffect(loggedIn) {
        if (!loggedIn) return@LaunchedEffect
        // 自己的资料被清掉 / 从来没抓到过时，趁打开这张表补一次（只看自己的 /user/self）
        run {
            val w0 = web
            if (w0 != null && DouyinApi.myName().isBlank()) {
                DouyinWork.scope.launch {
                    mineLock.withLock {
                        runCatching {
                            com.lihuan.bili.data.DouyinSign.navigate(
                                w0,
                                "https://www.douyin.com/user/self",
                                20_000,
                            )
                            kotlinx.coroutines.delay(500)
                            DouyinApi.refreshMyHead(w0)
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(grid, kind) {
        snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last ->
                val s = tabs.getValue(kind)
                if (s.hasMore && !s.loading && !s.local && last >= s.list.size - 3) load(kind, true)
            }
    }

    // ★ 24.72：「我的」页顶上要摆自己的账号信息。数据是拉列表那趟顺手从官方
    // /user/self 页头上扒下来的（DouyinApi.refreshMyHead），meRev 一变就跟着换
    val meRev = DouyinApi.meRev.value
    val meAvatar = remember(meRev) { DouyinApi.myAvatar() }
    val meName = remember(meRev) { DouyinApi.myName() }
    val meUid = remember(meRev) { DouyinApi.myUid() }
    val meLike = remember(meRev) { DouyinApi.myLike() }
    val meFollow = remember(meRev) { DouyinApi.myFollow() }
    val meFans = remember(meRev) { DouyinApi.myFans() }

    Dialog(
        onDismissRequest = { onClose() },
        // ★ 24.72：整窗铺满（连状态栏 / 导航栏底下都画），底色自己铺 ——
        // 以前窗口只从状态栏下面开始，顶上一条露出底下的黑色抖音流，
        // 配上白页面就是用户说的「上面黑的下面黑的，一点都不协调」
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val view = androidx.compose.ui.platform.LocalView.current
        val dwin = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
        val dark = com.lihuan.bili.ui.theme.AppColors.isDark
        androidx.compose.runtime.SideEffect {
            dwin?.setDimAmount(0f)
            dwin?.setBackgroundDrawable(
                android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT),
            )
            // 白底页面配深色状态栏图标，深色模式反过来；不然白底上是一排白图标、看不见
            val c = dwin?.let {
                androidx.core.view.WindowCompat.getInsetsController(it, it.decorView)
            }
            runCatching { c?.isAppearanceLightStatusBars = !dark }
        }
        androidx.compose.runtime.DisposableEffect(Unit) {
            onDispose {
                // 退出这张表就还给黑底的抖音流：状态栏图标回到白色
                runCatching {
                    val c = dwin?.let {
                        androidx.core.view.WindowCompat.getInsetsController(it, it.decorView)
                    }
                    c?.isAppearanceLightStatusBars = false
                }
            }
        }
        Box(Modifier.fillMaxSize().background(DyColors.page)) {
            Column(
                Modifier.fillMaxSize()
                    // ★ 24.72：只让开状态栏。底部**不再**用 navigationBarsPadding ——
                    // 那样等于把手势条那块单独挖出来，小白条不是浮在内容上，
                    // 而是被一条空白带托着（用户说的「下方小白条没有做悬浮」）。
                    // 现在页面底色铺到屏幕最底，作品墙从底下穿过去，小白条浮在上层，
                    // 列表末尾用 contentPadding 让开这一块
                    .statusBarsPadding(),
            ) {
                // —— 头部：头像 / 昵称 / 抖音号 + 刷新 + 关闭 ——
                Row(
                    Modifier.fillMaxWidth()
                        .padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(54.dp).clip(CircleShape).background(DyColors.field),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (meAvatar.isNotBlank()) {
                            FeedImage(meAvatar, Modifier.fillMaxSize(), showShimmer = false)
                        } else {
                            BasicText(
                                meName.trim().take(1).ifBlank { "抖" },
                                style = AppText.title(20f).copy(color = DyColors.t3),
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        BasicText(
                            meName.ifBlank { if (loggedIn) "我" else "没登录抖音" },
                            style = AppText.title(17f).copy(color = DyColors.t1),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(3.dp))
                        BasicText(
                            if (meUid.isBlank()) "抖音号：—" else "抖音号：" + meUid,
                            style = AppText.normal(11f).copy(color = DyColors.t3),
                            maxLines = 1,
                        )
                    }
                    // 每个分区都能自己刷新（用户说「每个页面刷新功能没有」）。
                    // 点一下把这个分区的缓存和游标清掉，重新从第一页拉；顺手把头图数据也刷一次
                    Box(
                        Modifier.clip(RoundedCornerShape(50)).background(DyColors.field)
                            .clickable {
                                if (!st.loading) {
                                    st.done = false
                                    st.err = null
                                    st.cursor = 0
                                    st.hasMore = true
                                    load(kind, false)
                                }
                                val w = web
                                if (w != null) DouyinWork.scope.launch {
                                    mineLock.withLock { runCatching { DouyinApi.refreshMyHead(w) } }
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        BasicText(
                            if (st.loading) "刷新中…" else "刷新",
                            style = AppText.normal(12f).copy(color = if (st.loading) DyColors.t3 else DyColors.t1),
                        )
                    }
                    Box(
                        Modifier.clip(RoundedCornerShape(50)).clickable { onClose() }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        BasicText("✕", style = AppText.normal(15f).copy(color = DyColors.t2))
                    }
                }
                // —— 获赞 / 关注 / 粉丝（对照抖音官方个人主页那排数字）——
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                    DyStat("获赞", meLike, Modifier.weight(1f))
                    DyStat("关注", meFollow, Modifier.weight(1f))
                    DyStat("粉丝", meFans, Modifier.weight(1f))
                }
                // 三个 tab
                Row(
                    Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // ★ 25.02：消息分区整块撤掉（回退到 24.94 的「发布 / 收藏 / 点赞」三栏）
                    // ★ 25.23：按用户要求加回来，位置在「发布」左边
                    MyTab("消息", msgMode) { msgMode = true }
                    MyTab("发布", !msgMode && kind == DouyinApi.MyKind.POST) {
                        msgMode = false
                        kind = DouyinApi.MyKind.POST
                    }
                    MyTab("收藏", !msgMode && kind == DouyinApi.MyKind.COLLECT) {
                        msgMode = false
                        kind = DouyinApi.MyKind.COLLECT
                    }

                    MyTab("点赞", !msgMode && kind == DouyinApi.MyKind.LIKE) {
                        msgMode = false
                        kind = DouyinApi.MyKind.LIKE
                    }
                }
                // ★ 25.24：四个分区（消息 / 发布 / 收藏 / 点赞）能左右滑动切换。
                // 手势挂在这一整块内容上：横向拖过 60dp 就切到相邻那一页，
                // 格子本身是纵向滚动的，横向手势不会抢它
                Box(
                    Modifier.fillMaxSize().weight(1f).pointerInput(msgMode, kind) {
                        var acc = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { acc = 0f },
                            onDragEnd = {
                                val idx = if (msgMode) 0 else when (kind) {
                                    DouyinApi.MyKind.POST -> 1
                                    DouyinApi.MyKind.COLLECT -> 2
                                    else -> 3
                                }
                                if (acc <= -60f && idx < 3) {
                                    if (idx == 0) {
                                        msgMode = false
                                        kind = DouyinApi.MyKind.POST
                                    } else if (idx == 1) kind = DouyinApi.MyKind.COLLECT
                                    else kind = DouyinApi.MyKind.LIKE
                                } else if (acc >= 60f && idx > 0) {
                                    if (idx == 1) msgMode = true
                                    else if (idx == 2) kind = DouyinApi.MyKind.POST
                                    else kind = DouyinApi.MyKind.COLLECT
                                }
                            },
                        ) { _, drag -> acc += drag }
                    },
                ) {
                if (msgMode) {
                    DyMsgPage(
                        web = web,
                        loggedIn = loggedIn,
                        meAvatar = meAvatar,
                        meName = meName,
                        onPlay = { p -> onPlay(listOf(p), 0, DouyinApi.MyKind.POST) },
                        onOpenChat = { c -> chatFor = c },
                        onOpenNotice = { noticeOpen = true },
                    )
                } else {
                // ★ 25.02：搜索框 + 网格（恢复 24.94 的结构，外面那种 if/else 拆了）
                // ★ 24.58：搜索框 —— 在当前分区里按标题 / 作者筛，边打边过滤
                Box(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
                        .clip(RoundedCornerShape(50))
                        .background(DyColors.field)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.foundation.text.BasicTextField(
                            value = q,
                            onValueChange = { q = it },
                            singleLine = true,
                            textStyle = AppText.normal(13f).copy(color = DyColors.t1),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(Color(0xFFFE2C55)),
                            modifier = Modifier.weight(1f),
                            decorationBox = { inner ->
                                if (q.isEmpty()) {
                                    BasicText(
                                        "搜索这里的视频（标题 / 作者）",
                                        style = AppText.normal(12.5f).copy(color = DyColors.t3),
                                    )
                                }
                                inner()
                            },
                        )
                        if (q.isNotEmpty()) {
                            BasicText(
                                "✕",
                                style = AppText.normal(12f).copy(color = DyColors.t3),
                                modifier = Modifier
                                    .clickable { q = "" }
                                    .padding(start = 8.dp, end = 2.dp),
                            )
                        }
                    }
                }
                // 当前分区按搜索词过滤后的结果
                // ★ 24.78：刚点赞 / 刚收藏的那条永远排第一。置顶顺序就存在本机缓存里
                // （pin 是往最前面插的），这里按它重新排一遍 —— 不管列表是从缓存来
                // 还是刚从接口来，被压到末尾的情况都不会再出现
                val shown0 = if (q.isBlank()) st.list else st.list.filter {
                    it.title.contains(q, ignoreCase = true) || it.author.contains(q, ignoreCase = true)
                }
                val front = remember(kind, st.list.size) { DyMineStore.frontIds(kind) }
                val shown = if (front.isEmpty()) shown0 else {
                    val rank = front.withIndex().associate { it.value to it.index }
                    shown0.sortedBy { rank[it.id] ?: Int.MAX_VALUE }
                }
                if (!loggedIn) {
                    BasicText(
                        "没登录抖音：这三个列表都得登录才看得到",
                        style = AppText.normal(11.5f).copy(color = Color(0xFFFFB86B)),
                        modifier = Modifier.padding(start = 16.dp, top = 8.dp),
                    )
                }
                if (st.local) {
                    BasicText(
                        "抖音的历史接口没返回，这里是本机看过的记录",
                        style = AppText.normal(11f).copy(color = DyColors.t3),
                        modifier = Modifier.padding(start = 16.dp, top = 8.dp),
                    )
                }
                when {
                    st.err != null && st.list.isEmpty() -> Box(
                        Modifier.fillMaxWidth().padding(top = 50.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.clickable { load(kind, false) }) {
                            BasicText(
                                st.err!!,
                                style = AppText.normal(12f).copy(color = Color(0xFFFF8A80)),
                                    modifier = Modifier.padding(horizontal = 30.dp),
                            )
                            Spacer(Modifier.height(10.dp))
                            BasicText("点一下重试", style = AppText.normal(12f).copy(color = DyColors.link))
                        }
                    }

                    st.list.isEmpty() -> Box(
                        Modifier.fillMaxWidth().padding(top = 50.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText("加载中…", style = AppText.normal(12f).copy(color = DyColors.t3))
                    }

                    shown.isEmpty() -> Box(
                        Modifier.fillMaxWidth().padding(top = 50.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            "这里没有含「" + q.trim() + "」的视频",
                            style = AppText.normal(12f).copy(color = DyColors.t3),
                        )
                    }

                    else -> Box(Modifier.fillMaxSize()) {
                        // ★ 24.77：下拉刷新（用户要求）。自己搭一个：列表已经到顶还继续往下拽时
                        // 把整块跟着手指往下挪，松手过阈值就按当前分区重新拉一次
                        var pullY by remember(kind) { mutableFloatStateOf(0f) }
                        val sc = rememberCoroutineScope()
                        val thr = 130f
                        Box(
                            Modifier.fillMaxSize().nestedScroll(
                                remember(kind) {
                                    object : NestedScrollConnection {
                                        override fun onPreScroll(
                                            available: androidx.compose.ui.geometry.Offset,
                                            source: NestedScrollSource,
                                        ): androidx.compose.ui.geometry.Offset =
                                            if (available.y < 0f && pullY > 0f) {
                                                androidx.compose.ui.geometry.Offset(0f, available.y)
                                            } else {
                                                androidx.compose.ui.geometry.Offset.Zero
                                            }

                                        override fun onPostScroll(
                                            consumed: androidx.compose.ui.geometry.Offset,
                                            available: androidx.compose.ui.geometry.Offset,
                                            source: NestedScrollSource,
                                        ): androidx.compose.ui.geometry.Offset {
                                            // 只有「已经到头」才会有正的 available.y；阻尼 0.55，别拽出一条空白
                                            if (available.y > 0f && !st.loading) {
                                                pullY = (pullY + available.y * 0.55f)
                                                    .coerceIn(0f, thr * 1.8f)
                                            }
                                            return androidx.compose.ui.geometry.Offset.Zero
                                        }

                                        override suspend fun onPreFling(available: Velocity): Velocity {
                                            if (pullY >= thr && !st.loading) {
                                                pullY = 0f
                                                sc.launch { load(kind, false) }
                                            } else if (pullY > 0f) {
                                                // 没到阈值：弹回去
                                                while (pullY > 0f) {
                                                    pullY = (pullY - 26f).coerceAtLeast(0f)
                                                    kotlinx.coroutines.delay(8)
                                                }
                                            }
                                            return Velocity.Zero
                                        }
                                    }
                                },
                            ),
                        ) {
                            if (pullY > 4f || st.loading) {
                                Box(
                                    Modifier.align(Alignment.TopCenter)
                                        .offset {
                                            IntOffset(
                                                0,
                                                pullY.toInt() - 26,
                                            )
                                        }
                                        .clip(RoundedCornerShape(50))
                                        .background(DyColors.field)
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                ) {
                                    BasicText(
                                        when {
                                            st.loading -> "刷新中…"
                                            pullY >= thr -> "松手刷新"
                                            else -> "下拉刷新"
                                        },
                                        style = AppText.normal(12f).copy(color = DyColors.t3),
                                    )
                                }
                            }
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(3),
                                state = grid,
                                modifier = Modifier.fillMaxSize()
                                    .graphicsLayer { translationY = pullY },
                                contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 56.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                        gridItems(shown, key = { it.id }) { p ->
                            Column(
                                Modifier.clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        val at = shown.indexOfFirst { it.id == p.id }
                                        if (at >= 0) onPlay(shown, at, kind)
                                    },
                            ) {
                                Box(
                                    Modifier.fillMaxWidth().aspectRatio(0.76f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(DyColors.field),
                                ) {
                                    if (p.cover.isNotBlank()) FeedImage(p.cover, Modifier.fillMaxSize())
                                    if (p.likes.isNotBlank()) {
                                        BasicText(
                                            "♥ " + p.likes,
                                            style = AppText.normal(10f).copy(color = Color(0xDDFFFFFF)),
                                            modifier = Modifier.align(Alignment.BottomStart).padding(5.dp),
                                        )
                                    }
                                    // ★ 24.54：发布日期（今年的只写 月-日，往年的带两位年）
                                    val d = dyDateLabel(p.createTime)
                                    if (d.isNotBlank()) {
                                        BasicText(
                                            d,
                                            style = AppText.normal(9.5f).copy(color = Color(0xE6FFFFFF)),
                                            modifier = Modifier.align(Alignment.BottomEnd)
                                                .padding(4.dp)
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(Color(0x99000000))
                                                .padding(horizontal = 4.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                BasicText(
                                    p.title.ifBlank { " " },
                                    style = AppText.normal(11f).copy(color = DyColors.t1),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        // 不再放「正在拉下一批 / 加载更多 / 没有更多了」：滑到底自动接着拉，
                        // 到底了就自然停住，页面上不留任何要点的东西
                            }
                        }
                    }
                }
                }
                }
            }
            // ★ 25.27：聊天页 / 互动消息整块盖住整层（连「我的」头部和四个 chip 一起盖掉）
            chatFor?.let { c ->
                DyChatDetail(web = web, chat = c, onBack = { chatFor = null })
            }
            if (noticeOpen) {
                DyNoticePage(web = web, meAvatar = meAvatar, onBack = { noticeOpen = false })
            }
        }
    }
}

/**
 * 「我的」三个列表的本机存盘：上次拉到的结果留在本机，下次打开直接先摆出来，
 * 界面立刻有东西、不再转圈；后台刷完再悄悄替换成新的。
 * 一次存三个 tab，各最多 120 条（再多滑也够看，也免得 Prefs 撑大）。
 */
/**
 * ★ 25.23：「我的」→「消息」页的本机存盘。
 *
 * 存「别人转发给我的抖音视频」：分享链接解析出来的那条，连封面/标题/播放地址一起存，
 * 下次进来点开就能直接放，不用再解析一次。
 */
internal object DyMsgStore {
    private const val KEY = "dy_msg_v1"
    private const val MAX = 120

    internal data class Share(val post: DouyinApi.Post, val from: String, val at: Long)

    fun loadShares(): List<Share> = runCatching {
        val o = org.json.JSONObject(com.lihuan.bili.data.Prefs.str(KEY, "{}"))
        val arr = o.optJSONArray("share") ?: return@runCatching emptyList()
        val out = ArrayList<Share>()
        for (i in 0 until arr.length()) {
            val x = arr.optJSONObject(i) ?: continue
            val p = x.optJSONObject("p") ?: continue
            val id = p.optString("id")
            if (id.isBlank()) continue
            out.add(
                Share(
                    DouyinApi.Post(
                        id = id,
                        title = p.optString("t"),
                        cover = p.optString("c"),
                        play = p.optString("p"),
                        author = p.optString("a"),
                        authorAvatar = p.optString("av"),
                        likes = p.optString("l"),
                        comments = p.optString("cm"),
                        secUid = p.optString("s"),
                        createTime = p.optLong("d", 0L),
                    ),
                    x.optString("from"),
                    x.optLong("at", 0L),
                ),
            )
        }
        out
    }.getOrDefault(emptyList())

    fun saveShares(list: List<Share>) {
        runCatching {
            val o = org.json.JSONObject(com.lihuan.bili.data.Prefs.str(KEY, "{}"))
            val arr = org.json.JSONArray()
            list.take(MAX).forEach { s ->
                arr.put(
                    org.json.JSONObject().put("from", s.from).put("at", s.at)
                        .put(
                            "p",
                            org.json.JSONObject()
                                .put("id", s.post.id).put("t", s.post.title).put("c", s.post.cover)
                                .put("p", s.post.play).put("a", s.post.author)
                                .put("av", s.post.authorAvatar).put("l", s.post.likes)
                                .put("cm", s.post.comments).put("s", s.post.secUid)
                                .put("d", s.post.createTime),
                        ),
                )
            }
            o.put("share", arr)
            com.lihuan.bili.data.Prefs.put(KEY, o.toString())
            com.lihuan.bili.data.Prefs.flush()
            com.lihuan.bili.data.DebugLog.log("IM", "消息页存盘 分享 ${list.size} 条")
        }
    }

    /** 加一条转发视频：同一条只留最新的一次，排最前面 */
    fun addShare(p: DouyinApi.Post, from: String) {
        if (p.id.isBlank()) return
        val old = loadShares().filter { it.post.id != p.id }
        saveShares(listOf(Share(p, from, System.currentTimeMillis())) + old)
    }
}

/** 消息列表里的时间：今天写 时:分，昨天写「昨天」，更早写 月-日 */
private fun dyMsgTime(ms: Long): String {
    if (ms <= 0L) return ""
    return runCatching {
        val c = java.util.Calendar.getInstance().apply { timeInMillis = ms }
        val n = java.util.Calendar.getInstance()
        val sameDay = c.get(java.util.Calendar.YEAR) == n.get(java.util.Calendar.YEAR) &&
            c.get(java.util.Calendar.DAY_OF_YEAR) == n.get(java.util.Calendar.DAY_OF_YEAR)
        when {
            sameDay -> String.format(
                "%02d:%02d",
                c.get(java.util.Calendar.HOUR_OF_DAY),
                c.get(java.util.Calendar.MINUTE),
            )
            c.get(java.util.Calendar.YEAR) == n.get(java.util.Calendar.YEAR) &&
                n.get(java.util.Calendar.DAY_OF_YEAR) - c.get(java.util.Calendar.DAY_OF_YEAR) == 1 -> "昨天"
            else -> dyDateLabel(ms)
        }
    }.getOrDefault("")
}

/**
 * ★ 25.24：抖音「我的」→「消息」页，按官方 App 那个版式重做。
 *
 * 版式（照用户给的官方截图）：
 *  ① 最上面一排圆形头像：第一格是自己（「限时日常」，右下角带 ⊕），后面接有会话的对方
 *  ② 互动消息 / 团购消息 / 购物消息 三条系统入口（圆形色块图标 + 标题 + 右侧时间 + 副标题）
 *  ③ 会话行：头像 + 昵称 + 最后一条消息 + 右侧时间（未读挂小红点）
 * 别人转发来的视频放在会话上面一行，点开直接播。
 */
@Composable
internal fun DyMsgPage(
    web: android.webkit.WebView?,
    loggedIn: Boolean,
    meAvatar: String,
    meName: String,
    onPlay: (DouyinApi.Post) -> Unit,
    onOpenChat: (DouyinApi.DyChat) -> Unit,
    onOpenNotice: () -> Unit,
) {
    // ★ 25.49.5：上次读到的那份会话先直接上屏 —— 消息页一打开就有东西，
    // 不再每次都是「正在读私信…」白等一趟
    // ★ 25.49.11：内存空了就读本机存的那份（重开 App 也一样），进消息页立刻有内容
    val cachedChats = remember { DouyinApi.imCached().filter { it.name.isNotBlank() } }
    var chats by remember { mutableStateOf(cachedChats) }
    var shares by remember { mutableStateOf(DyMsgStore.loadShares()) }
    var busy by remember { mutableStateOf(cachedChats.isEmpty()) }
    var note by remember { mutableStateOf("") }
    var tick by remember { mutableIntStateOf(0) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(web, tick) {
        if (web == null) {
            note = "签名页还没准备好"
            return@LaunchedEffect
        }
        busy = chats.isEmpty()
        note = ""
        // ★ 25.49.5：先只读首屏（快），会话马上出来；再放掉锁、后台把后面的会话补齐。
        // 以前一次就读到底（还得往下滚几屏），这一趟占着签名页的锁，用户想点会话只能干等。
        val first = runCatching {
            mineLock.withLock { DouyinApi.imSessions(web, deep = false) }
        }.getOrDefault(emptyList())
        if (first.isNotEmpty()) {
            chats = first.filter { it.name.isNotBlank() }
            busy = false
        }
        val all = runCatching {
            mineLock.withLock { DouyinApi.imSessions(web, deep = true) }
        }.getOrDefault(emptyList())
        if (all.isNotEmpty()) chats = all.filter { it.name.isNotBlank() }
        if (chats.isEmpty()) note = "私信页没读到会话，点下面这行再读一次"
        busy = false
    }

    fun importFromClip() {
        if (web == null || busy) return
        val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
            as? android.content.ClipboardManager
        val txt = runCatching { cm?.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString() }
            .getOrNull().orEmpty()
        if (txt.isBlank()) {
            note = "剪贴板是空的，先复制别人发来的抖音分享链接"
            return
        }
        scope.launch {
            busy = true
            note = "正在解析分享链接…"
            val id = DouyinApi.resolveShareId(txt)
            if (id.isNullOrBlank()) {
                note = "这段文字里没有能认出来的抖音视频链接"
                busy = false
                return@launch
            }
            val p = runCatching { DouyinApi.detail(web, id) }.getOrNull()
            if (p == null) {
                note = "链接认出来了（$id），但抖音没给这条视频的信息"
                busy = false
                return@launch
            }
            val from = txt.lineSequence()
                .firstOrNull { it.isNotBlank() && !it.contains("http") }
                ?.trim()?.take(20).orEmpty()
            DyMsgStore.addShare(p, from.ifBlank { "转发" })
            shares = DyMsgStore.loadShares()
            note = "已收进来：" + p.title.take(18).ifBlank { p.id.takeLast(6) }
            busy = false
        }
    }

    androidx.compose.foundation.lazy.LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 4.dp, bottom = 26.dp),
    ) {
        // ① 一排圆形头像：自己（限时日常）+ 有会话的对方
        item {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                DyMsgHeadCell(meAvatar, "限时日常", self = true)
                chats.take(10).forEach { c ->
                    DyMsgHeadCell(c.avatar, c.name.ifBlank { "抖音好友" }, self = false)
                }
            }
        }
        // ② ★ 25.42：按用户要求，消息页不再挂「互动消息」这类系统入口，只留真实会话
        // 没读到会话时给一次重试（正常情况不占位置）
        if (chats.isEmpty()) {
            item {
                BasicText(
                    if (busy) "正在读私信…" else "没读到会话，点这里再读一次",
                    style = AppText.normal(11f).copy(color = DyColors.t3),
                    modifier = Modifier.fillMaxWidth()
                        .clickable { if (!busy) tick += 1 }
                        .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 2.dp),
                )
            }
        }
        // ③ 别人转发给我的视频
        if (shares.isNotEmpty()) {
            item {
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        "转发给我的视频",
                        style = AppText.normal(12f).copy(color = DyColors.t2),
                        modifier = Modifier.weight(1f),
                    )
                    BasicText(
                        "清空",
                        style = AppText.normal(11f).copy(color = DyColors.t3),
                        modifier = Modifier.clickable {
                            DyMsgStore.saveShares(emptyList())
                            shares = emptyList()
                        },
                    )
                }
            }
            items(shares.size) { i ->
                val s = shares[i]
                Row(
                    Modifier.fillMaxWidth().clickable { onPlay(s.post) }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(52.dp).clip(RoundedCornerShape(26.dp))
                            .background(DyColors.field),
                    ) {
                        if (s.post.cover.isNotBlank()) {
                            FeedImage(s.post.cover, Modifier.fillMaxSize())
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        BasicText(
                            s.post.author.ifBlank { "抖音好友" } + " 分享了视频",
                            style = AppText.normal(14f).copy(color = DyColors.t1),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(4.dp))
                        BasicText(
                            (s.post.title.ifBlank { "[视频]" }).take(30),
                            style = AppText.normal(12f).copy(color = DyColors.t3),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        BasicText(
                            dyMsgTime(s.at),
                            style = AppText.normal(10.5f).copy(color = DyColors.t3),
                        )
                        Spacer(Modifier.height(5.dp))
                        BasicText(
                            "播放",
                            style = AppText.normal(10.5f).copy(color = Color(0xFFFE2C55)),
                            modifier = Modifier.clip(RoundedCornerShape(50))
                                .background(Color(0x1FFE2C55))
                                .padding(horizontal = 9.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        }
        // ④ 会话行（点进去就是聊天页）
        items(chats.size) { i ->
            val c = chats[i]
            Row(
                Modifier.fillMaxWidth().clickable { onOpenChat(c) }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(52.dp).clip(CircleShape).background(DyColors.field),
                    contentAlignment = Alignment.Center,
                ) {
                    if (c.avatar.isNotBlank()) {
                        FeedImage(c.avatar, Modifier.fillMaxSize(), showShimmer = false)
                    } else {
                        BasicText(
                            c.name.trim().take(1).ifBlank { "抖" },
                            style = AppText.title(18f).copy(color = DyColors.t3),
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    BasicText(
                        c.name,
                        style = AppText.normal(15f).copy(color = DyColors.t1),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    BasicText(
                        // ★ 25.48：分享出去的那条在网页里是一段长网址，列表里照原样显示像刷屏，
                        // 跟官方一样换成一句「[视频]」
                        if (c.text.contains("douyin.com/")) "[视频]" else c.text,
                        style = AppText.normal(12.5f).copy(color = DyColors.t3),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
                BasicText(
                    c.timeText.ifBlank { dyMsgTime(c.ts) },
                    style = AppText.normal(10.5f).copy(color = DyColors.t3),
                )
            }
        }
        // 提示 + 导入按钮
        if (note.isNotBlank()) {
            item {
                BasicText(
                    note,
                    style = AppText.normal(11f).copy(color = DyColors.t3),
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
                )
            }
        }
        if (shares.isEmpty() && chats.isEmpty()) {
            item {
                BasicText(
                    if (busy) "正在读私信…" else "私信页里没读到会话。点右上「重新同步」再读一次",
                    style = AppText.normal(12f).copy(color = DyColors.t3, textAlign = TextAlign.Center),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 26.dp),
                )
            }
        }
        // ★ 25.42：用户明确不要底部这个「导入转发来的视频（读剪贴板）」，撤掉
    }
}

/**
 * ★ 25.26：某一个会话的聊天页（照官方版式：返回 + 头像昵称 + 右侧按钮，
 * 中间左右气泡，底部输入条）。
 *
 * 消息内容来自网页私信页真实渲染出来的气泡，不是编的；发消息是把字塞进页面
 * 自己的输入框再按「发送」的坐标 —— 页面不给机会就如实报「没发出去」。
 */
/** ★ 25.41：输入条上那排 emoji，选中拼进文字里一起发 */
private val DyEmoji = listOf(
    "😀", "😁", "😂", "🤣", "😊", "😍", "🥰", "😘", "😜", "🤔",
    "😏", "😴", "😭", "😡", "👍", "👎", "👏", "🙏", "💪", "🤝",
    "❤️", "🔥", "🎉", "🌹", "🌙", "☀️", "🍺", "☕", "🎁", "💯",
)

/** ★ 25.42：照官方表情面板那些名字，作为文字短语发出去（原图资源不在手上） */
private val DyPhrase = listOf(
    "比心", "笑死", "麻了", "躺平", "在干嘛", "摇骰子",
    "续火花", "早安", "晚安", "笑哭", "捂脸", "点赞",
)

/**
 * ★ 25.49：分享卡的封面 / 标题补齐。
 * 我们自己发出去的那条在网页里只有一段网址，detail 接口能给出封面和标题，
 * 拉到之后就存在这里，卡片照官方那样「封面 + 标题」显示。
 */
private object DyCardMeta {
    private val covers = androidx.compose.runtime.mutableStateMapOf<String, String>()
    private val titles = androidx.compose.runtime.mutableStateMapOf<String, String>()

    /** 25.49.2：详情整条留着。补齐封面时本来就把这条视频的详情拉回来了，
     *  点开时直接播这一份，不要再打一次接口 —— 连续打 detail 会被抖音限流（日志里 8s 超时 + 50 字节）。 */
    private val posts = java.util.concurrent.ConcurrentHashMap<String, DouyinApi.Post>()
    private val tried = java.util.concurrent.ConcurrentHashMap<String, Long>()

    fun idOf(link: String): String =
        Regex("(?:video|note)/(\\d{15,25})").find(link)?.groupValues?.getOrNull(1).orEmpty()

    fun cover(id: String): String = covers[id].orEmpty()
    fun title(id: String): String = titles[id].orEmpty()
    fun has(id: String): Boolean = covers.containsKey(id)
    fun post(id: String): DouyinApi.Post? = posts[id]

    /** 刚失败过的 id 两分钟内别再打，越打越被限流 */
    fun triedRecently(id: String): Boolean =
        System.currentTimeMillis() - (tried[id] ?: 0L) < 120_000L

    fun markTried(id: String) {
        tried[id] = System.currentTimeMillis()
    }

    fun put(id: String, p: DouyinApi.Post) {
        if (id.isBlank()) return
        if (p.cover.isNotBlank()) covers[id] = p.cover
        if (p.title.isNotBlank()) titles[id] = p.title
        if (p.play.isNotBlank()) posts[id] = p
    }
}

/**
 * ★ 25.46：私信里点开一条分享视频，用 App 自己的播放器全屏放。
 * 以前是甩 `snssdk1128://aweme/detail/...` 给抖音 App，那边会弹「抱歉出错了」，
 * 用户明确否掉：链接必须在 Cheers 里播。
 */
@Composable
private fun DyVideoPeek(post: DouyinApi.Post, onClose: () -> Unit) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        val player = remember(post.id) {
            androidx.media3.exoplayer.ExoPlayer.Builder(ctx).build().apply {
                runCatching {
                    setMediaItem(androidx.media3.common.MediaItem.fromUri(post.play))
                    prepare()
                    playWhenReady = true
                }
            }
        }
        // ★ 25.49：顶栏那块一直是一条黑 + 一个 ✕，还把系统状态栏漏在外面。
        // 这里把弹窗铺满整屏、系统栏收起来，顶部再压一层渐变，✕ 坐在渐变上，看着才像个播放页。
        val view = androidx.compose.ui.platform.LocalView.current
        androidx.compose.runtime.DisposableEffect(Unit) {
            val win = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
            val ctl = win?.let { androidx.core.view.WindowCompat.getInsetsController(it, it.decorView) }
            win?.let { w ->
                w.setLayout(
                    android.view.WindowManager.LayoutParams.MATCH_PARENT,
                    android.view.WindowManager.LayoutParams.MATCH_PARENT,
                )
                w.setBackgroundDrawable(
                    android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK)
                )
            }
            ctl?.let { c ->
                c.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                c.systemBarsBehavior =
                    androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
            onDispose {
                ctl?.let { c -> c.show(androidx.core.view.WindowInsetsCompat.Type.systemBars()) }
                runCatching { player.release() }
            }
        }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            androidx.compose.ui.viewinterop.AndroidView(
                factory = { c ->
                    (android.view.LayoutInflater.from(c)
                        .inflate(com.lihuan.bili.R.layout.player_view, null) as androidx.media3.ui.PlayerView).apply {
                        useController = true
                        setShowBuffering(androidx.media3.ui.PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                        this.player = player
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
            // 顶部渐变：✕ 压在亮画面上也看得清
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(110.dp)
                    .background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            listOf(Color(0xB3000000), Color(0x00000000)),
                        ),
                    ),
            )
            BasicText(
                "✕",
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(start = 14.dp, top = 14.dp)
                    .clip(CircleShape)
                    .background(Color(0x59000000))
                    .clickable { onClose() }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                style = AppText.normal(15f).copy(color = Color.White),
            )
            // 底部渐变 + 标题
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(150.dp)
                    .background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            listOf(Color(0x00000000), Color(0xA6000000)),
                        ),
                    ),
            )
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, bottom = 26.dp),
            ) {
                if (post.title.isNotBlank()) {
                    BasicText(
                        post.title,
                        style = AppText.normal(13f).copy(color = Color.White),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (post.author.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    BasicText(
                        "@" + post.author,
                        style = AppText.normal(11.5f).copy(color = Color(0xCCFFFFFF)),
                    )
                }
            }
        }
    }
}

@Composable
internal fun DyChatDetail(
    web: android.webkit.WebView?,
    chat: DouyinApi.DyChat,
    onBack: () -> Unit,
) {
    var lines by remember { mutableStateOf<List<DouyinApi.DyMsgLine>>(emptyList()) }
    var busy by remember { mutableStateOf(true) }
    var input by remember { mutableStateOf("") }
    var emojiOpen by remember { mutableStateOf(false) }
    // ★ 25.43：官方那套贴纸（续火花/比心/毁灭博士/雷神/史蒂夫/在干嘛/笑死/麻了/躺平/摇骰子…）
    // 是网页表情面板里的图片。点 ☺ 时把面板在后台戳开、把图抓回来，照原样铺在这里，点一下原路发出去。
    var stickers by remember { mutableStateOf(emptyList<String>()) }
    var stickerBusy by remember { mutableStateOf(false) }
    // ★ 25.45：卡片正在解析时别让用户连点 —— 上次日志里同一张卡被点了十几遍
    var cardBusy by remember { mutableStateOf(false) }
    // ★ 25.46：点开分享视频卡时不再甩给抖音 App（那边只会弹「抱歉出错了」），
    // 在本机用 App 自己的播放器放。拿到这条的详情就塞进 peek，弹层由下面渲染。
    var peek by remember { mutableStateOf<DouyinApi.Post?>(null) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var hint by remember { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    BackHandler { onBack() }

    LaunchedEffect(web, reload, chat.name) {
        val w = web
        if (w == null) {
            busy = false
            hint = "签名页还没好"
            return@LaunchedEffect
        }
        // ★ 25.47：先把上次读到的这一路直接摆出来（秒开），再默默刷新
        val cached = DouyinApi.DyChatCache.get(chat.name)
        if (cached.isNotEmpty()) lines = cached
        busy = cached.isEmpty()
        hint = ""
        mineLock.withLock {
            // 面板如果恰好还停在这一路，直接读 DOM 就行 —— 不用再点会话行，省掉 2~4 秒
            if (DouyinApi.onChat(w, chat.name)) {
                val quick = runCatching { DouyinApi.chatMessages(w) }.getOrDefault(emptyList())
                if (quick.isNotEmpty()) {
                    lines = quick
                    busy = false
                    return@withLock
                }
            }
            // ★ 25.30：点开 + 读消息合成一步，读到就算成功（不再用「输入框出现」当判据）
            val got = runCatching { DouyinApi.chatOpenAndRead(w, chat.name) }.getOrDefault(emptyList())
            val ok = got.isNotEmpty()
            if (ok) {
                // ★ 25.48：本地记下的「我刚分享出去的那条」这次没读回来的话，别让它消失
                val localMine = cached.filter { it.mine && it.link.isNotBlank() }
                val missing = localMine.filter { lm -> got.none { it.link == lm.link } }
                lines = if (missing.isEmpty()) got else got + missing
            }
            // 聊天记录打不开时，至少把这路会话的最后一句（会话列表里就有的真数据）摆出来
            if (lines.isEmpty() && chat.text.isNotBlank() && chat.text != "[表情]") {
                lines = listOf(
                    DouyinApi.DyMsgLine(
                        text = chat.text,
                        mine = false,
                        time = chat.timeText.ifBlank { dyMsgTime(chat.ts) },
                        avatar = chat.avatar,
                    ),
                )
                hint = if (ok) "只读到会话列表里的最后一句，完整记录没渲染出来"
                else "聊天面板没点开，这里是会话列表里的最后一句"
            } else if (!ok && lines.isEmpty()) {
                hint = "没点开这一路聊天，点 ‹ 返回消息列表再点一次"
            } else if (lines.isEmpty()) {
                hint = "这一路聊天还没渲染出来，点右上 ⟳ 再读一次"
            }
        }
        busy = false
    }

    fun send() {
        val w = web ?: return
        val t = input.trim()
        if (t.isBlank() || busy) return
        scope.launch {
            busy = true
            hint = ""
            val ok = mineLock.withLock { runCatching { DouyinApi.chatSend(w, t) }.getOrDefault(false) }
            if (ok) {
                input = ""
                kotlinx.coroutines.delay(1_200)
                val got = mineLock.withLock {
                    runCatching { DouyinApi.chatMessages(w) }.getOrDefault(emptyList())
                }
                // ★ 25.40：网页那边有时只渲染出时间分隔、还没把自己这条挂上去，
                // 以前一看到「读到 1 条」就拿它整体覆盖，刚发的「哈哈」当场消失。
                // 现在先确认记录里真的有这条，没有再补一条「我说的」垫在最下面。
                val mineIn = got.any { !it.image.isNotBlank() && it.text.contains(t.take(10)) }
                lines = if (mineIn) got
                else got + DouyinApi.DyMsgLine(text = t, mine = true, time = "", avatar = "")
                hint = ""
            } else {
                hint = "这条没发出去（网页输入框没收到），再试一次"
            }
            busy = false
        }
    }

    /**
     * ★ 25.49.11：右上角 ⟳ 只「重读当前 DOM」，绝不点页面、绝不导航。
     * 以前它走 reload → LaunchedEffect → 不在这一路就 chatOpenAndRead，而那一步要
     * 按坐标去点会话行 —— 页面刚好漂在视频页上时，就成了「点刷新反而跳进抖音视频页」。
     * 现在读不到就直说，让用户按 ‹ 回消息列表。
     */
    fun softRefresh() {
        val w = web ?: return
        if (busy) return
        busy = true
        hint = ""
        scope.launch {
            val got = mineLock.withLock {
                runCatching { DouyinApi.chatMessages(w) }.getOrDefault(emptyList())
            }
            if (got.isNotEmpty()) {
                lines = got
                hint = ""
            } else {
                hint = "没读到新内容（签名页这会儿不在这一路会话里），点 ‹ 回消息列表再进来"
            }
            busy = false
        }
    }

    // ★ 25.49：把只有网址的分享卡补齐成「封面 + 标题」（跟官方那张一样）
    LaunchedEffect(lines) {
        val w = web ?: return@LaunchedEffect
        val need = lines.mapNotNull { l ->
            val id = DyCardMeta.idOf(l.link)
            if (id.isNotBlank() && !DyCardMeta.has(id) && !DyCardMeta.triedRecently(id)) id else null
        }.distinct().take(4)
        com.lihuan.bili.data.DebugLog.log("IM", "卡片 待补封面=${need.size} 条")
        for (id in need) {
            DyCardMeta.markTried(id)
            val p = runCatching { DouyinApi.detail(w, id) }.getOrNull() ?: continue
            DyCardMeta.put(id, p)
            com.lihuan.bili.data.DebugLog.log(
                "IM",
                "卡片 补封面 ${id.takeLast(6)} 图=${p.cover.isNotBlank()} 标题=${p.title.take(16)}",
            )
        }
    }

    // ★ 25.41：以前整页顶死在状态栏下面，输入法一弹就把输入条和最后几条消息全盖住。
    // 这里补 imePadding，键盘起来时整块往上抬，消息列表跟着缩，输入条始终露在键盘上方。
    Column(Modifier.fillMaxSize().background(Color(0xFFFFFFFF)).statusBarsPadding().imePadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                "‹",
                style = AppText.title(30f).copy(color = DyColors.t1),
                modifier = Modifier.clickable { onBack() }.padding(horizontal = 8.dp),
            )
            Box(
                Modifier.size(38.dp).clip(CircleShape).background(DyColors.field),
                contentAlignment = Alignment.Center,
            ) {
                if (chat.avatar.isNotBlank()) {
                    FeedImage(chat.avatar, Modifier.fillMaxSize(), showShimmer = false)
                } else {
                    BasicText(
                        chat.name.trim().take(1).ifBlank { "抖" },
                        style = AppText.title(16f).copy(color = DyColors.t3),
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            BasicText(
                chat.name,
                style = AppText.normal(16f).copy(color = DyColors.t1),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            BasicText(
                "⟳",
                style = AppText.normal(17f).copy(color = DyColors.t2),
                modifier = Modifier.clickable { softRefresh() }.padding(horizontal = 10.dp),
            )
        }
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(Color(0x14000000)))

        // ★ 25.41：内容一变就贴到最新一条；键盘弹起时（下面输入框拿到焦点）再贴一次，
        // 免得挤压之后停在中间。
        val listState = androidx.compose.foundation.lazy.rememberLazyListState()
        LaunchedEffect(lines.size) {
            if (lines.isNotEmpty()) {
                runCatching { listState.animateScrollToItem(lines.size - 1) }
            }
        }
        androidx.compose.foundation.lazy.LazyColumn(
            Modifier.fillMaxWidth().weight(1f).background(Color(0xFFF7F7F7)),
            state = listState,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        ) {
            items(lines.size) { i ->
                val m = lines[i]
                if (m.time.isNotBlank()) {
                    BasicText(
                        m.time,
                        style = AppText.normal(11.5f).copy(color = DyColors.t3, textAlign = TextAlign.Center),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    )
                } else if (m.sys) {
                    // ★ 25.38：系统提示（互关、入群、自律公约）居中灰字，不画成对方气泡
                    BasicText(
                        m.text,
                        style = AppText.normal(11.5f).copy(color = DyColors.t3, textAlign = TextAlign.Center),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 5.dp),
                    )
                } else if (m.image.isNotBlank() || m.link.isNotBlank() || m.text.contains("聊天记录") ||
                    m.text.contains("douyin.com")
                ) {
                    // ★ 25.39：图片消息（照片 / 表情包）—— 方形裁剪，和官方那种贴图观感一致
                    // ★ 25.43：分享视频那种卡片也走这里：上面封面（带播放角标），下面白色文字块，整块可点
                    // ★ 25.44：卡片本身没带 href（网页把跳转挂在 React 上），
                    // 所以点的时候真去点一次网页那张卡，把它里面的视频 id 捞出来再打开。
                    val openCard: () -> Unit = {
                        val w = web
                        if (w != null && !cardBusy) {
                            scope.launch {
                                cardBusy = true
                                hint = "正在取这条视频…"
                                // 卡片自带 href 的直接从链接里抽 id；没有的才去网页里挖/点
                                // ★ 25.47：我们自己分享出去的那条，网页里根本没有 href，正文就是一段网址，
                                // 所以 link 空的时候拿正文去解析
                                val lk = m.link.ifBlank { m.text }
                                val idFromLink = lk.takeIf { it.contains("douyin.com") }?.let {
                                    runCatching { DouyinApi.resolveShareId(it) }.getOrNull()
                                }
                                val idFromCard = if (idFromLink.isNullOrBlank()) {
                                    mineLock.withLock {
                                        runCatching { DouyinApi.openChatCard(w, m.text) }.getOrDefault("")
                                    }
                                } else ""
                                val id = idFromLink?.takeIf { it.isNotBlank() } ?: idFromCard
                                if (id.isBlank()) {
                                    hint = "这条卡片网页版没给出视频地址（网页只渲染了个壳）"
                                    cardBusy = false
                                    return@launch
                                }
                                // ★ 25.49.2：补封面时已经把这条的详情拉回来过，直接用它播，
                                // 别再打一次 detail —— 日志里连打几次就 8 秒超时、兜底只回 50 字节。
                                val cachedPost = DyCardMeta.post(id)
                                if (cachedPost != null && cachedPost.play.isNotBlank()) {
                                    peek = cachedPost
                                    hint = ""
                                    cardBusy = false
                                    return@launch
                                }
                                hint = "正在取播放地址…"
                                val post = runCatching { DouyinApi.detail(w, id) }.getOrNull()
                                if (post != null && post.play.isNotBlank()) {
                                    DyCardMeta.put(id, post)
                                    // ★ 25.46：就在我们自己 App 里放，不再开抖音深链
                                    peek = post
                                    hint = ""
                                } else {
                                    hint = "拿到 id 了，但抖音没给播放地址（作品可能已删或限流）"
                                }
                                cardBusy = false
                            }
                        }
                    }
                    Box(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        contentAlignment = if (m.mine) Alignment.CenterEnd else Alignment.CenterStart,
                    ) {
                        Column(
                            Modifier.widthIn(max = 210.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White)
                                .then(
                                    if (m.link.isNotBlank() || m.text.contains("聊天记录") ||
                                        (m.image.isNotBlank() && m.text.isNotBlank())
                                    ) {
                                        Modifier.clickable { openCard() }
                                    } else {
                                        Modifier
                                    },
                                ),
                        ) {
                            // ★ 25.49：我们自己分享出去的那条，网页里只有一段网址，没有封面也没有标题。
                            // 后台用 detail 接口把它补齐（封面 + 标题），卡片就跟官方那张一样有图有字。
                            val cid = DyCardMeta.idOf(m.link)
                            val cover0 = m.image.ifBlank { DyCardMeta.cover(cid) }
                            val title0 = if (m.text.startsWith("http") || m.text.contains("douyin.com")) {
                                DyCardMeta.title(cid)
                            } else {
                                m.text
                            }
                            if (cover0.isNotBlank()) {
                                Box {
                                    FeedImage(
                                        cover0,
                                        Modifier.size(168.dp),
                                        shape = RectangleShape,
                                        showShimmer = false,
                                    )
                                    // 中间那个播放三角，一眼看出这是能点开的视频
                                    BasicText(
                                        "▶",
                                        style = AppText.normal(22f).copy(color = Color.White),
                                        modifier = Modifier.align(Alignment.Center),
                                    )
                                }
                            } else if (cid.isNotBlank() || m.text.contains("douyin.com")) {
                                // 封面还没补回来（或在路上）：先给个占位块，别退化成一行小字
                                Box(
                                    Modifier.size(168.dp).background(Color(0xFF232329)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    BasicText(
                                        "▶",
                                        style = AppText.normal(22f).copy(color = Color(0x99FFFFFF)),
                                    )
                                }
                            }
                            BasicText(
                                title0.ifBlank { "抖音视频 · 点击播放" },
                                style = AppText.normal(12.5f).copy(color = DyColors.t1),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            )
                        }
                    }
                } else {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        horizontalArrangement = if (m.mine) Arrangement.End else Arrangement.Start,
                        verticalAlignment = Alignment.Top,
                    ) {
                        if (!m.mine) {
                            Box(
                                Modifier.size(36.dp).clip(CircleShape).background(DyColors.field),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (m.avatar.isNotBlank()) {
                                    FeedImage(m.avatar, Modifier.fillMaxSize(), showShimmer = false)
                                } else {
                                    BasicText(
                                        chat.name.trim().take(1).ifBlank { "抖" },
                                        style = AppText.normal(15f).copy(color = DyColors.t3),
                                    )
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                        }
                        // ★ 25.42：分享视频那种卡片，点一下直接跳过去看
                        val openLink: () -> Unit = {
                            if (m.link.isNotBlank()) {
                                runCatching {
                                    ctx.startActivity(
                                        android.content.Intent(
                                            android.content.Intent.ACTION_VIEW,
                                            android.net.Uri.parse(m.link),
                                        ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                }
                            }
                        }
                        Box(
                            Modifier.widthIn(max = 260.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White)
                                .then(if (m.link.isNotBlank()) Modifier.clickable { openLink() } else Modifier)
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                        ) {
                            BasicText(
                                m.text,
                                style = AppText.normal(15f).copy(color = DyColors.t1),
                            )
                        }
                    }
                }
            }
            if (lines.isEmpty() && !busy) {
                item {
                    BasicText(
                        hint.ifBlank { "这一路没有消息" },
                        style = AppText.normal(12f).copy(color = DyColors.t3, textAlign = TextAlign.Center),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 30.dp),
                    )
                }
            }
        }

        if (hint.isNotBlank() && lines.isNotEmpty()) {
            BasicText(
                hint,
                style = AppText.normal(11f).copy(color = DyColors.t3),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        // ★ 25.41：表情面板。
        // ★ 25.43：优先显示从网页表情面板抓回来的官方贴纸（整屏网格，点一下就发出去）；
        // 抓不到才退回本地 emoji + 文字短语。
        if (emojiOpen) {
            Column(Modifier.fillMaxWidth().background(Color(0xFFF7F7F7)).padding(vertical = 4.dp)) {
                if (stickerBusy && stickers.isEmpty()) {
                    BasicText(
                        "正在打开网页表情面板…",
                        style = AppText.normal(11.5f).copy(color = DyColors.t3, textAlign = TextAlign.Center),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    )
                }
                if (stickers.isNotEmpty()) {
                    LazyVerticalGrid(
                        GridCells.Fixed(5),
                        Modifier.fillMaxWidth().height(232.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp),
                    ) {
                        gridItems(stickers) { src ->
                            Box(
                                Modifier.clickable {
                                    val w = web ?: return@clickable
                                    scope.launch {
                                        runCatching { DouyinApi.sendSticker(w, src) }
                                        kotlinx.coroutines.delay(1_000)
                                        val got = mineLock.withLock {
                                            runCatching { DouyinApi.chatMessages(w) }.getOrDefault(emptyList())
                                        }
                                        if (got.isNotEmpty()) lines = got
                                    }
                                }.padding(4.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                FeedImage(
                                    src,
                                    Modifier.size(62.dp),
                                    shape = RectangleShape,
                                    showShimmer = false,
                                )
                            }
                        }
                    }
                }
                androidx.compose.foundation.lazy.LazyRow(
                    Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                ) {
                    items(DyEmoji.size) { i ->
                        BasicText(
                            DyEmoji[i],
                            style = AppText.normal(23f),
                            modifier = Modifier
                                .clickable { input = input + DyEmoji[i] }
                                .padding(horizontal = 7.dp, vertical = 4.dp),
                        )
                    }
                }
                if (stickers.isEmpty()) {
                    androidx.compose.foundation.lazy.LazyRow(
                        Modifier.fillMaxWidth().padding(top = 2.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp),
                    ) {
                        items(DyPhrase.size) { i ->
                            Box(
                                Modifier
                                    .padding(horizontal = 3.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(Color.White)
                                    .clickable { input = input + DyPhrase[i] }
                                    .padding(horizontal = 11.dp, vertical = 5.dp),
                            ) {
                                BasicText(
                                    DyPhrase[i],
                                    style = AppText.normal(12.5f).copy(color = DyColors.t1),
                                )
                            }
                        }
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                if (emojiOpen) "⌨" else "☺",
                style = AppText.normal(21f).copy(color = DyColors.t2),
                modifier = Modifier
                    .clickable {
                    emojiOpen = !emojiOpen
                    val w = web
                    if (emojiOpen && w != null && stickers.isEmpty() && !stickerBusy) {
                        stickerBusy = true
                        scope.launch {
                            val got = runCatching { DouyinApi.emojiPanel(w) }.getOrDefault(emptyList())
                            stickers = got.map { it.first }
                            hint = if (got.isEmpty()) "网页表情面板没打开，这次没抓到贴纸"
                            else "抓到 ${got.size} 张官方贴纸，点一下就发出去"
                            stickerBusy = false
                        }
                    }
                }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
            )
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(DyColors.field)
                    .padding(horizontal = 14.dp, vertical = 9.dp),
            ) {
                androidx.compose.foundation.text.BasicTextField(
                    value = input,
                    onValueChange = { input = it },
                    textStyle = AppText.normal(14f).copy(color = DyColors.t1),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(Color(0xFFFE2C55)),
                    modifier = Modifier.fillMaxWidth().onFocusChanged { st: FocusState ->
                        // 键盘弹起会挤压列表，聚焦时再贴一次最新一条
                        if (st.isFocused && lines.isNotEmpty()) {
                            scope.launch {
                                runCatching { listState.animateScrollToItem(lines.size - 1) }
                            }
                        }
                    },
                    decorationBox = { inner ->
                        if (input.isEmpty()) {
                            BasicText(
                                "发消息或按住说话…",
                                style = AppText.normal(14f).copy(color = DyColors.t3),
                            )
                        }
                        inner()
                    },
                )
            }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.clip(RoundedCornerShape(20.dp))
                    .background(if (input.isBlank()) DyColors.field else Color(0xFFFE2C55))
                    .clickable { send() }
                    .padding(horizontal = 16.dp, vertical = 9.dp),
            ) {
                BasicText(
                    if (busy) "…" else "发送",
                    style = AppText.normal(14f)
                        .copy(color = if (input.isBlank()) DyColors.t3 else Color.White),
                )
            }
        }
    }

    // ★ 25.46：从私信点开的分享视频，在 App 内全屏播放
    peek?.let { p ->
        DyVideoPeek(p) { peek = null }
    }
}

/** ★ 25.26：互动消息（谁赞了 / 收藏了 / 访问了主页），版式照官方的通知列表 */
@Composable
internal fun DyNoticePage(web: android.webkit.WebView?, meAvatar: String, onBack: () -> Unit) {
    var rows by remember { mutableStateOf<List<DouyinApi.DyNotice>>(emptyList()) }
    var mineVids by remember { mutableStateOf<List<DouyinApi.Post>>(emptyList()) }
    var busy by remember { mutableStateOf(true) }
    var reload by remember { mutableIntStateOf(0) }

    LaunchedEffect(web, reload) {
        // ★ 25.29：确认了两件事 —— 网页 /notice 是空页；把我自己的作品当「互动消息」是错的。
        // 网页端根本不提供逐人互动通知（谁赞了/谁评了），这里不再凑数据。
        rows = emptyList()
        mineVids = emptyList()
        busy = false
    }
    BackHandler { onBack() }

    Column(Modifier.fillMaxSize().background(Color.White).statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                "‹",
                style = AppText.title(30f).copy(color = DyColors.t1),
                modifier = Modifier.clickable { onBack() }.padding(horizontal = 8.dp),
            )
            BasicText(
                "互动消息",
                style = AppText.normal(17f).copy(color = DyColors.t1),
                modifier = Modifier.weight(1f),
            )
            BasicText(
                "⟳",
                style = AppText.normal(17f).copy(color = DyColors.t2),
                modifier = Modifier.clickable { if (!busy) reload += 1 }.padding(horizontal = 10.dp),
            )
        }
        androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
            items(rows.size) { i ->
                val r = rows[i]
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).background(DyColors.field),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (r.avatar.isNotBlank()) {
                            FeedImage(r.avatar, Modifier.fillMaxSize(), showShimmer = false)
                        } else {
                            BasicText(
                                r.name.take(1).ifBlank { "抖" },
                                style = AppText.normal(16f).copy(color = DyColors.t3),
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        BasicText(
                            r.name,
                            style = AppText.normal(15f).copy(color = DyColors.t1),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(4.dp))
                        BasicText(
                            (r.action + "  " + r.time).trim(),
                            style = AppText.normal(12f).copy(color = DyColors.t3),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (r.thumb.isNotBlank()) {
                        Spacer(Modifier.width(10.dp))
                        Box(Modifier.size(width = 46.dp, height = 60.dp).clip(RoundedCornerShape(6.dp))) {
                            FeedImage(r.thumb, Modifier.fillMaxSize(), showShimmer = false)
                        }
                    }
                }
            }
            if (rows.isEmpty() && !busy) {
                item {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 40.dp)) {
                        BasicText(
                            "网页端没有互动通知",
                            style = AppText.normal(14f).copy(color = DyColors.t1, textAlign = TextAlign.Center),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                        BasicText(
                            "「谁赞了你的视频 / 谁评论了 / 谁收藏了」这类逐人提醒只在抖音 App 里，抖音网页版只开放了私信。",
                            style = AppText.normal(12f).copy(color = DyColors.t3, textAlign = TextAlign.Center),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

/** 消息页最上面那排头像：自己那格右下角带 ⊕（「限时日常」） */
@Composable
private fun DyMsgHeadCell(avatar: String, name: String, self: Boolean) {
    Column(
        Modifier.width(72.dp).padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(58.dp)) {
            Box(
                Modifier.size(58.dp).clip(CircleShape).background(DyColors.field),
                contentAlignment = Alignment.Center,
            ) {
                if (avatar.isNotBlank()) {
                    FeedImage(avatar, Modifier.fillMaxSize(), showShimmer = false)
                } else {
                    BasicText(
                        name.trim().take(1).ifBlank { "抖" },
                        style = AppText.title(20f).copy(color = DyColors.t3),
                    )
                }
            }
            if (self) {
                Box(
                    Modifier.align(Alignment.BottomEnd).size(20.dp).clip(CircleShape)
                        .background(Color(0xFF3BD14A)),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText("+", style = AppText.normal(13f).copy(color = Color.White))
                }
            }
        }
        Spacer(Modifier.height(5.dp))
        BasicText(
            name,
            style = AppText.normal(11.5f).copy(color = DyColors.t1),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 消息页的「互动消息 / 团购消息 / 购物消息」这一类入口行 */
@Composable
private fun DySysMsgRow(
    icon: String,
    color: Color,
    title: String,
    time: String,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(46.dp).clip(CircleShape).background(color),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(icon, style = AppText.title(19f).copy(color = Color.White))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            BasicText(title, style = AppText.normal(15f).copy(color = DyColors.t1), maxLines = 1)
        }
        if (time.isNotBlank()) {
            BasicText(time, style = AppText.normal(10.5f).copy(color = DyColors.t3))
        }
    }
}

internal object DyMineStore {
    private const val KEY = "dy_mine_cache_v5"
    private const val MAX = 200

    private fun toJson(list: List<DouyinApi.Post>, arr: org.json.JSONArray) {
        list.take(MAX).forEach { x ->
            if (x.id.isBlank()) return@forEach
            arr.put(
                org.json.JSONObject()
                    .put("id", x.id).put("t", x.title).put("c", x.cover)
                    .put("p", x.play).put("a", x.author).put("av", x.authorAvatar)
                    .put("l", x.likes).put("s", x.secUid).put("cm", x.comments)
                    // ★ 24.54：发布日期（毫秒）也一起存，卡片上要显示
                    .put("d", x.createTime),
            )
        }
    }

    private fun fromJson(arr: org.json.JSONArray?): List<DouyinApi.Post> {
        if (arr == null) return emptyList()
        val out = ArrayList<DouyinApi.Post>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            if (id.isBlank()) continue
            out.add(
                DouyinApi.Post(
                    id = id,
                    title = o.optString("t"),
                    cover = o.optString("c"),
                    play = o.optString("p"),
                    author = o.optString("a"),
                    authorAvatar = o.optString("av"),
                    likes = o.optString("l"),
                    comments = o.optString("cm"),
                    secUid = o.optString("s"),
                    createTime = o.optLong("d", 0L),
                ),
            )
        }
        return out
    }

    /** ★ 24.54：刚收藏 / 点赞的那条直接插到分区缓存最前面，用户进「我的」第一眼就看见 */
    fun pin(k: DouyinApi.MyKind, p: DouyinApi.Post) {
        if (p.id.isBlank()) return
        // ★ 24.61：内存那份也要插，不然关掉重进又看不到这条
        runCatching { DyMemo.pin(k, p) }
        runCatching {
            val old = loadAll()[k].orEmpty().filter { it.id != p.id }
            save(k, (listOf(p) + old).take(MAX))
        }
    }

    /** ★ 24.78：置顶顺序（最新的在前）。「我的」页按它重排，刚点的永远排第一 */
    fun frontIds(k: DouyinApi.MyKind, n: Int = 6): List<String> =
        runCatching { loadAll()[k].orEmpty().take(n).map { it.id } }.getOrDefault(emptyList())

    /** 取消收藏 / 取消点赞：把那条从分区缓存里拿掉 */
    fun unpin(k: DouyinApi.MyKind, id: String) {
        if (id.isBlank()) return
        runCatching { DyMemo.unpin(k, id) }
        runCatching {
            val old = loadAll()[k].orEmpty()
            if (old.none { it.id == id }) return@runCatching
            save(k, old.filter { it.id != id }, allowEmpty = true)
        }
    }

    fun loadAll(): Map<DouyinApi.MyKind, List<DouyinApi.Post>> = runCatching {
        val o = org.json.JSONObject(com.lihuan.bili.data.Prefs.str(KEY, "{}"))
        mapOf(
            DouyinApi.MyKind.POST to fromJson(o.optJSONArray("POST")),
            DouyinApi.MyKind.COLLECT to fromJson(o.optJSONArray("COLLECT")),
            DouyinApi.MyKind.HISTORY to fromJson(o.optJSONArray("HISTORY")),
            DouyinApi.MyKind.LIKE to fromJson(o.optJSONArray("LIKE")),
        ).filterValues { it.isNotEmpty() }
    }.getOrDefault(emptyMap())

    fun save(k: DouyinApi.MyKind, list: List<DouyinApi.Post>, allowEmpty: Boolean = false) {
        if (list.isEmpty() && !allowEmpty) return
        runCatching {
            val o = org.json.JSONObject(com.lihuan.bili.data.Prefs.str(KEY, "{}"))
            val arr = org.json.JSONArray()
            toJson(list, arr)
            o.put(k.name, arr)
            com.lihuan.bili.data.Prefs.put(KEY, o.toString())
            com.lihuan.bili.data.Prefs.flush()
            com.lihuan.bili.data.DebugLog.log("DYAPI", "我的列表存盘 ${k.name} ${list.size} 条")
        }
    }
}

/**
 * ★ 24.54：把 createTime（毫秒）变成卡片角上的小日期。
 * 今年的写「09-18」，往年的写「24-09-18」；没时间就返回空串，不占位。
 */
internal fun dyDateLabel(ms: Long): String {
    if (ms <= 0L) return ""
    return runCatching {
        val c = java.util.Calendar.getInstance()
        c.timeInMillis = ms
        val now = java.util.Calendar.getInstance()
        val mm = (c.get(java.util.Calendar.MONTH) + 1).toString().padStart(2, '0')
        val dd = c.get(java.util.Calendar.DAY_OF_MONTH).toString().padStart(2, '0')
        if (c.get(java.util.Calendar.YEAR) == now.get(java.util.Calendar.YEAR)) {
            "$mm-$dd"
        } else {
            (c.get(java.util.Calendar.YEAR) % 100).toString().padStart(2, '0') + "-$mm-$dd"
        }
    }.getOrDefault("")
}

/** 本机看过的抖音（历史接口没返回时用它兜底，也让「历史」不至于空着） */
internal object DyHistory {    private const val KEY = "dy_watch_hist"
    private const val MAX = 60

    fun load(): List<DouyinApi.Post> = runCatching {
        val raw = com.lihuan.bili.data.Prefs.str(KEY, "[]")
        val arr = org.json.JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    DouyinApi.Post(
                        id = o.optString("id"),
                        title = o.optString("t"),
                        cover = o.optString("c"),
                        play = o.optString("p"),
                        author = o.optString("a"),
                        authorAvatar = o.optString("av"),
                        likes = o.optString("l"),
                        comments = o.optString("cm"),
                        secUid = o.optString("s"),
                        createTime = o.optLong("d", 0L),
                    ),
                )
            }
        }
    }.getOrDefault(emptyList())

    fun add(p: DouyinApi.Post) {
        if (p.id.isBlank()) return
        runCatching {
            val old = load().filter { it.id != p.id }
            val all = (listOf(p) + old).take(MAX)
            val arr = org.json.JSONArray()
            all.forEach { x ->
                arr.put(
                    org.json.JSONObject()
                        .put("id", x.id).put("t", x.title).put("c", x.cover)
                        .put("p", x.play).put("a", x.author).put("av", x.authorAvatar)
                        .put("l", x.likes).put("s", x.secUid)
                        .put("cm", x.comments).put("d", x.createTime),
                )
            }
            com.lihuan.bili.data.Prefs.put(KEY, arr.toString())
            com.lihuan.bili.data.Prefs.flush()
        }
    }
}

@Composable
private fun MyTab(text: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50))
            .background(if (on) Color(0xFFFE2C55) else DyColors.field)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 7.dp),
    ) {
        BasicText(
            text,
            style = AppText.normal(13f).copy(color = if (on) Color.White else DyColors.t2),
        )
    }
}

/**
 * ★ 24.72：「我的」页顶上那排数字（获赞 / 关注 / 粉丝），照抖音官方个人主页的版式：
 * 上面大数字、下面小灰字，三个等分。拿不到就摆「—」，不留空。
 */
@Composable
private fun DyStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        BasicText(
            value.ifBlank { "—" },
            style = AppText.title(16f).copy(color = DyColors.t1),
            maxLines = 1,
        )
        Spacer(Modifier.height(2.dp))
        BasicText(
            label,
            style = AppText.normal(11f).copy(color = DyColors.t3),
            maxLines = 1,
        )
    }
}


