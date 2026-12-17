package com.lihuan.bili.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lihuan.bili.data.DouyinApi
import com.lihuan.bili.data.DouyinWork
import com.lihuan.bili.ui.components.FeedImage
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import com.lihuan.bili.ui.theme.DyColors
import kotlinx.coroutines.launch

/**
 * 抖音 UP 主空间：从竖屏页点一下头像进来，铺他所有作品（按 sec_uid 翻页）。
 * 点其中一条 = 这些作品整批铺进竖屏流，从这一条开始看（跟搜索结果一个走法）。
 */
@Composable
internal fun DouyinUserSpace(
    web: android.webkit.WebView?,
    name: String,
    avatar: String,
    secUid: String,
    followers: String = "",
    following: String = "",
    awemeCount: String = "",
    /** 从竖屏页点进来时那一条上的「我关注他没有」，网络资料回来之前先拿它垫 */
    followedHint: Boolean? = null,
    onClose: () -> Unit,
    onPlay: (List<DouyinApi.Post>, Int) -> Unit,
) {
    // 上次进过这个人的空间就直接把上次的作品墙摆出来（第二次点进来秒出，不再重拉）
    val spKey = remember(secUid) { com.lihuan.bili.data.DyCache.kSpace(secUid) }
    // ★ 24.61：内存里已经有这个人的作品墙就先用它（关掉再进来不用重拉），其次才看磁盘
    val seedSp = remember(secUid) {
        DyMemo.space(secUid) ?: com.lihuan.bili.data.DyCache.posts(spKey)
    }
    // 这份是从内存里直接端出来的：说明已经「全部加载过」，连刷新都不用再自动跑
    val fromMemo = remember(secUid) { DyMemo.space(secUid) != null }
    var list by remember(secUid) { mutableStateOf(seedSp ?: emptyList()) }
    // 主页作品的游标是毫秒时间戳（1.7e12），不能用 Int
    var cursorMs by remember(secUid) { mutableLongStateOf(0L) }
    var hasMore by remember(secUid) { mutableStateOf(seedSp == null) }
    var loading by remember(secUid) { mutableStateOf(false) }
    var err by remember(secUid) { mutableStateOf<String?>(null) }
    // 主页资料（粉丝/关注/作品数）单独拉一次；头像昵称也跟着校正
    var nick by remember(secUid) { mutableStateOf(name) }
    var face by remember(secUid) { mutableStateOf(avatar) }
    var fans by remember(secUid) { mutableStateOf(followers) }
    var follows by remember(secUid) { mutableStateOf(following) }
    var works by remember(secUid) { mutableStateOf(awemeCount) }
    var bio by remember(secUid) { mutableStateOf("") }
    var dyId by remember(secUid) { mutableStateOf("") }
    // ★ 25.49.9：关注状态。先吃上次点的结果，再吃外面传进来的提示，最后等接口回来校正
    var followed by remember(secUid) {
        mutableStateOf(DyFollow.state(secUid) ?: followedHint)
    }
    var followBusy by remember(secUid) { mutableStateOf(false) }
    var askUnfollow by remember(secUid) { mutableStateOf(false) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // 正在把官方主页的作品墙滚动补齐（这时列表还在一条条往上加）
    var filling by remember(secUid) { mutableStateOf(false) }
    // 空间里的搜索：只过一遍已经拉到的作品（本地筛，立等可出），不去再打接口
    var q by remember(secUid) { mutableStateOf("") }
    val shown = remember(list, q) {
        val k = q.trim()
        if (k.isEmpty()) list else list.filter { it.title.contains(k, ignoreCase = true) }
    }
    val grid = rememberLazyGridState()

    fun load(more: Boolean) {
        if (loading) return
        val w = web ?: run { err = "签名页还没好"; return }
        if (more && (list.isEmpty() || !hasMore)) return
        loading = true
        if (!more) { err = null; cursorMs = 0L; hasMore = true }
        DouyinWork.scope.launch {
            try {
                // 主页一页 20 条，但图文/直播回放这些条目没有可播地址会被丢掉，
                // 只打一页就会出现「粉丝 68 万、作品 251，结果只摆 6 条 + 没有更多了」。
                // 所以一次最多连打 3 页，凑够十来条再收手
                var c = if (more) cursorMs else 0L
                // 刷新（more=false）时也从现有列表接着长，不要先清空再一页页填回来 ——
                // 那样用户会看着一墙作品忽然缩成 20 条再慢慢长回去
                var acc = list
                var morePages = true
                var rounds = 0
                while (rounds < 8 && morePages && acc.size < 60) {
                    rounds++
                    val page = DouyinApi.userPosts(w, secUid, c, 20)
                    val added = page.list.filter { np -> acc.none { it.id == np.id } }
                    acc = acc + added
                    // 每拿到一页就立刻摆上去：以前要等这一轮 8 页全打完才赋值，
                    // 用户点开头像先干等十几秒才看见第一条 —— 就是「出来有点慢」
                    list = acc
                    morePages = page.hasMore && page.list.isNotEmpty()
                    // 服务端没给新游标就别死循环
                    val nextC = if (page.cursorMs > c) page.cursorMs else 0L
                    if (nextC <= 0L) { morePages = false } else { c = nextC }
                    // 一页被过滤得太狠就继续补；够 60 条先收手，剩下的交给下滑继续拉
                    if (page.cursorMs <= 0L) break
                }
                list = acc
                cursorMs = c
                hasMore = morePages
                // 接口翻到底（has_more 变 0）但作品数还差得多：说明网页接口只给了前面这些页。
                // 这时打开官方主页，把作品墙一屏屏滚到底，直到真的拿到「作品 N」那么多
                val want = works.toIntOrNull() ?: runCatching {
                    DouyinApi.userProfile(w, secUid).awemeCount.toIntOrNull()
                }.getOrNull() ?: 0
                if (want > 2 && acc.size < want - 2 && !DouyinApi.spaceReplayOnly) {
                    filling = true
                    // 目标多少条就把它当终止条件：够了立刻收手，不够就继续往下滚（最多 120 屏）
                    val dom = runCatching {
                        DouyinApi.userPostsDom(w, secUid, scrolls = 360, want = want) { grow ->
                            list = acc + grow.filter { d -> acc.none { it.id == d.id } }
                        }
                    }.getOrDefault(emptyList())
                    filling = false
                    val merged = acc + dom.filter { d -> acc.none { it.id == d.id } }
                    acc = merged
                    list = merged
                    com.lihuan.bili.data.DebugLog.log(
                        "DYAPI",
                        "空间补齐 主页滚动拿到 ${dom.size} 条，合计 ${merged.size} / 作品 $works",
                    )
                }
                hasMore = false
                if (acc.isNotEmpty()) {
                    com.lihuan.bili.data.DyCache.putPosts(spKey, acc)
                    DyMemo.putSpace(secUid, acc)
                }
            } catch (t: Throwable) {
                if (!DouyinWork.isCancel(t)) {
                    err = t.message?.take(80) ?: "主页没拉到"
                    com.lihuan.bili.data.DebugLog.log("抖音空间", "失败 sec=$secUid ${t.message}")
                }
                if (list.isNotEmpty()) {
                    com.lihuan.bili.data.DyCache.putPosts(spKey, list)
                    DyMemo.putSpace(secUid, list)
                }
            }
            loading = false
        }
    }

    // ★ 25.49.9：真去服务器关注 / 取关。
    // 走的还是 DouyinApi.setFollow（页面里现签打 commit/follow/user，
    // 被拒就回主页点那颗官方按钮），成了才改按钮、才落盘，失败就说清楚为什么
    fun tip(msg: String) {
        runCatching {
            android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    fun doFollow(want: Boolean) {
        if (followBusy) return
        val w = web
        if (w == null) {
            tip("关注没同步：签名页还没好")
            return
        }
        if (!com.lihuan.bili.data.DouyinSign.loggedIn()) {
            tip("关注没同步：抖音还没登录")
            return
        }
        followBusy = true
        DouyinWork.scope.launch {
            val r = runCatching { DouyinApi.setFollow(w, secUid, "", want) }
                .getOrDefault("FAIL:ERR")
            val ok = r == "API" || r == "CLICK"
            com.lihuan.bili.data.DebugLog.log(
                "DYAPI",
                "空间关注 sec=${secUid.takeLast(8)} want=$want how=$r",
            )
            if (ok) {
                followed = want
                DyFollow.remember(secUid, want)
                tip(if (want) "已关注 ${nick.ifBlank { "他" }}" else "已取消关注")
            } else {
                tip(
                    "没成功：" + when (r.removePrefix("FAIL:")) {
                        "NOLOGIN" -> "抖音没登录"
                        "NOBTN" -> "没找到关注按钮"
                        "NOEFFECT" -> "抖音没响应"
                        "NOSEC" -> "缺作者信息"
                        else -> r.removePrefix("FAIL:")
                    },
                )
            }
            followBusy = false
        }
    }

    // 取关前先问一句（点错一次就掉关注太亏）
    if (askUnfollow) {
        Dialog(onDismissRequest = { askUnfollow = false }) {
            Column(
                Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(DyColors.bg)
                    .padding(horizontal = 22.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                BasicText(
                    "不再关注 ${nick.ifBlank { "他" }}？",
                    style = AppText.title(15f).copy(color = DyColors.t1),
                )
                Spacer(Modifier.height(6.dp))
                BasicText(
                    "取消后他的新作品不会再出现在你的关注里",
                    style = AppText.normal(11.5f).copy(color = DyColors.t3, textAlign = TextAlign.Center),
                )
                Spacer(Modifier.height(18.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .weight(1f)
                            .height(38.dp)
                            .clip(RoundedCornerShape(50))
                            .background(DyColors.field)
                            .clickable { askUnfollow = false },
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText("再想想", style = AppText.normal(13f).copy(color = DyColors.t1))
                    }
                    Spacer(Modifier.width(10.dp))
                    Box(
                        Modifier
                            .weight(1f)
                            .height(38.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color(0xFFFF2C55))
                            .clickable {
                                askUnfollow = false
                                doFollow(false)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            "取消关注",
                            style = AppText.normal(13f).copy(color = Color.White, fontWeight = FontWeight.Medium),
                        )
                    }
                }
            }
        }
    }

    LaunchedEffect(secUid) {
        // ★ 24.61：用户要的是「加载过一次就永远别再拉」——
        // 只要有列表（内存里的、或磁盘上的）就直接上屏，一个请求都不发；
        // 想更新就滑到底继续翻，或关掉重进来时点刷新
        if (fromMemo && list.isNotEmpty()) {
            com.lihuan.bili.data.DebugLog.log("抖音空间", "内存命中 ${list.size} 条，不发请求 sec=$secUid")
            hasMore = false
            return@LaunchedEffect
        }
        if (list.isNotEmpty()) {
            com.lihuan.bili.data.DebugLog.log("抖音空间", "走缓存 ${list.size} 条，不发请求 sec=$secUid")
            return@LaunchedEffect
        }
        load(false)
    }
    // 资料单独拉：作品接口里 author 那几个数经常是空的，这条接口才有准数
    LaunchedEffect(secUid) {
        val w = web ?: return@LaunchedEffect
        // 作品墙是缓存来的，说明资料上一次也拉过了，不再重复问
        if (list.isNotEmpty() && com.lihuan.bili.data.DyCache.fresh(spKey, com.lihuan.bili.data.DyCache.TTL_SPACE) &&
            fans.isNotBlank() && works.isNotBlank()
        ) return@LaunchedEffect
        runCatching { DouyinApi.userProfile(w, secUid) }
            .onSuccess { p ->
                if (p.nickname.isNotBlank()) nick = p.nickname
                if (p.avatar.isNotBlank()) face = p.avatar
                if (p.followers.isNotBlank()) fans = p.followers
                if (p.following.isNotBlank()) follows = p.following
                if (p.awemeCount.isNotBlank()) works = p.awemeCount
                if (p.dyId.isNotBlank()) dyId = p.dyId
                bio = p.signature
                // ★ 25.49.9：接口给的关注状态是准的（本机那份只用于先垫一下）
                val f = p.followed
                if (f != null) {
                    followed = f
                    DyFollow.remember(secUid, f)
                }
                com.lihuan.bili.data.DebugLog.log(
                    "DYAPI",
                    "UP 资料 sec=$secUid 关注=${p.followStatus} 粉丝=${p.followers} 作品=${p.awemeCount}",
                )
            }
            .onFailure {
                com.lihuan.bili.data.DebugLog.log("DYAPI", "UP 资料失败 ${it.message}")
            }
    }
    LaunchedEffect(grid) {
        snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last ->
                if (hasMore && !loading && last >= list.size - 3) load(true)
            }
    }

    Dialog(
        onDismissRequest = onClose,
        // ★ 25.49.9：整窗铺满（连状态栏底下也画），底色自己铺。
        // 以前窗口只从状态栏下面开始，顶上留一条露出底下的视频/黑边，
        // 白页面配上一条黑顶 —— 用户说的「上面和下面 UI 不一致」就是这个
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val view = androidx.compose.ui.platform.LocalView.current
        val dwin = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
        val darkMode = com.lihuan.bili.ui.theme.AppColors.isDark
        androidx.compose.runtime.SideEffect {
            dwin?.setDimAmount(0f)
            dwin?.setBackgroundDrawable(
                android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT),
            )
            runCatching {
                val c = dwin?.let {
                    androidx.core.view.WindowCompat.getInsetsController(it, it.decorView)
                }
                c?.isAppearanceLightStatusBars = !darkMode
            }
        }
        androidx.compose.runtime.DisposableEffect(Unit) {
            onDispose {
                // 退出这个空间就把状态栏图标还给黑底的抖音流
                runCatching {
                    val c = dwin?.let {
                        androidx.core.view.WindowCompat.getInsetsController(it, it.decorView)
                    }
                    c?.isAppearanceLightStatusBars = false
                }
            }
        }
        Box(Modifier.fillMaxSize().background(DyColors.page)) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                // —— 顶栏：只放一个关闭（官方主页也是这样浮在右上角）——
                Row(
                    Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp, top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Spacer(Modifier.weight(1f))
                    Box(
                        Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onClose),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText("✕", style = AppText.normal(15f).copy(color = DyColors.t2))
                    }
                }
                // —— 资料：头像 + 昵称（后面跟关注按钮）+ 抖音号 ——
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 16.dp, top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(72.dp).clip(CircleShape).background(DyColors.field),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (face.isNotBlank()) {
                            FeedImage(face, Modifier.fillMaxSize(), shape = CircleShape)
                        } else {
                            BasicText(
                                nick.trim().take(1).ifBlank { "抖" },
                                style = AppText.title(22f).copy(color = DyColors.t3),
                            )
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BasicText(
                                nick.ifBlank { "抖音用户" },
                                style = AppText.title(18f).copy(color = DyColors.t1),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Spacer(Modifier.width(8.dp))
                            DyFollowPill(
                                followed = followed == true,
                                busy = followBusy,
                                onClick = {
                                    if (followBusy) return@DyFollowPill
                                    if (followed == true) {
                                        // 取关要确认一下：误触把关注掉了最烦人
                                        askUnfollow = true
                                    } else {
                                        doFollow(true)
                                    }
                                },
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        BasicText(
                            if (dyId.isBlank()) "抖音号 —" else "抖音号 $dyId",
                            style = AppText.normal(11.5f).copy(color = DyColors.t3),
                            maxLines = 1,
                        )
                    }
                }
                // —— 粉丝 / 关注 / 作品（数字粗体在上，标签在下，跟官方那排一致）——
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 18.dp, top = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DyNum("粉丝", fans)
                    Spacer(Modifier.width(26.dp))
                    DyNum("关注", follows)
                    Spacer(Modifier.width(26.dp))
                    DyNum("作品", works.ifBlank { if (list.isEmpty()) "-" else list.size.toString() })
                }
                if (bio.isNotBlank()) {
                    BasicText(
                        bio,
                        style = AppText.normal(12f).copy(color = DyColors.t2),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 12.dp),
                    )
                }
                // —— 「作品」栏：一条红色下划线，把上面资料和下面网格连成一张页 ——
                Row(
                    Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 14.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Column {
                        BasicText(
                            "作品",
                            style = AppText.title(14.5f).copy(color = DyColors.t1),
                        )
                        Spacer(Modifier.height(6.dp))
                        Box(
                            Modifier
                                .width(20.dp)
                                .height(2.5.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color(0xFFFF2C55)),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    if (filling) {
                        BasicText(
                            "补齐中…",
                            style = AppText.normal(11f).copy(color = DyColors.t3),
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))

                // 搜这位 UP 的作品：输入就立刻筛，不走网络（等接口那套只会更慢）
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 10.dp)
                        .clip(RoundedCornerShape(50))
                        .background(DyColors.field)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText("🔍", style = AppText.normal(12f).copy(color = DyColors.t3))
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.weight(1f)) {
                        if (q.isEmpty()) {
                            BasicText(
                                "搜这里的作品",
                                style = AppText.normal(12f).copy(color = DyColors.t4),
                            )
                        }
                        BasicTextField(
                            value = q,
                            onValueChange = { q = it },
                            singleLine = true,
                            textStyle = AppText.normal(12f).copy(color = DyColors.t1),
                            cursorBrush = SolidColor(Color(0xFFFF2C55)),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (q.isNotEmpty()) {
                        BasicText(
                            "✕",
                            style = AppText.normal(12f).copy(color = DyColors.t3),
                            modifier = Modifier
                                .clickable { q = "" }
                                .padding(start = 8.dp),
                        )
                    }
                }

                when {
                    err != null && list.isEmpty() -> Box(
                        Modifier.fillMaxWidth().padding(top = 50.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.clickable { load(false) },
                        ) {
                            BasicText(
                                "没拉到作品：${err}",
                                style = AppText.normal(12f).copy(color = Color(0xFFFF8A80)),
                                    modifier = Modifier.padding(horizontal = 30.dp),
                            )
                            Spacer(Modifier.height(10.dp))
                            BasicText(
                                "点一下重试",
                                style = AppText.normal(12f).copy(color = DyColors.link),
                            )
                        }
                    }

                    list.isEmpty() -> Box(
                        Modifier.fillMaxWidth().padding(top = 60.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText("正在拉他的作品…", style = AppText.normal(12f).copy(color = DyColors.t3))
                    }

                    else -> LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        state = grid,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 30.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (shown.isEmpty()) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Box(
                                    Modifier.fillMaxWidth().padding(top = 40.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    BasicText(
                                        "已拉到的 ${list.size} 条里没有「${q.trim()}」，再往下滑会接着拉",
                                        style = AppText.normal(12f).copy(
                                            color = DyColors.t3,
                                            textAlign = TextAlign.Center,
                                        ),
                                    )
                                }
                            }
                        }
                        gridItems(shown, key = { it.id }) { p ->
                            Column(
                                Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onPlay(shown, shown.indexOfFirst { it.id == p.id }) },
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(0.76f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(DyColors.field),
                                ) {
                                    if (p.cover.isNotBlank()) {
                                        FeedImage(p.cover, Modifier.fillMaxSize())
                                    }
                                    BasicText(
                                        "▶",
                                        style = AppText.normal(11f).copy(color = DyColors.t4),
                                        modifier = Modifier.align(Alignment.TopEnd).padding(5.dp),
                                    )
                                    BasicText(
                                        "♥ " + p.likes.ifBlank { "0" },
                                        style = AppText.normal(10f).copy(color = Color(0xDDFFFFFF)),
                                        modifier = Modifier.align(Alignment.BottomStart).padding(5.dp),
                                    )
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
                    }
                }
            }
        }
    }
}

/**
 * ★ 25.49.9：空间页昵称后面那颗关注按钮。
 * 没关注 = 抖音红实心胶囊；关注了 = 灰色胶囊写「已关注」（跟官方一个样子）。
 * 正在请求时变「处理中」并锁住，避免连点连写。
 */
@Composable
private fun DyFollowPill(
    followed: Boolean,
    busy: Boolean,
    onClick: () -> Unit,
) {
    val bg = if (followed) DyColors.field else Color(0xFFFF2C55)
    val fg = if (followed) DyColors.t2 else Color.White
    Box(
        Modifier
            .height(30.dp)
            .clip(RoundedCornerShape(50))
            .background(bg)
            .clickable(enabled = !busy, onClick = onClick)
            .padding(horizontal = 15.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            when {
                busy -> "处理中"
                followed -> "已关注"
                else -> "关注"
            },
            style = AppText.normal(12.5f).copy(
                color = if (busy) DyColors.t3 else fg,
                fontWeight = FontWeight.Medium,
            ),
            maxLines = 1,
        )
    }
}

/** 数字在上、标签在下（粉丝 / 关注 / 作品） */
@Composable
private fun DyNum(label: String, value: String) {
    Row(verticalAlignment = Alignment.Bottom) {
        BasicText(
            // ★ 25.49.10：没有数字就直接写 0（用户要求；以前写的 "-" 看着像坏了）
            value.ifBlank { "0" },
            style = AppText.title(15f).copy(color = DyColors.t1),
            maxLines = 1,
        )
        Spacer(Modifier.width(3.dp))
        BasicText(
            label,
            style = AppText.normal(11f).copy(color = DyColors.t3),
            maxLines = 1,
            modifier = Modifier.padding(bottom = 1.dp),
        )
    }
}

/**
 * ★ 25.49.9：本机记着「这个作者我关注了 / 我取关了」。
 *
 * 官方主页的那排数每次都要打一次接口才准，而按钮不能等到那儿才画对；
 * 所以点完就落盘一份，下次进空间先用它，接口回来再校正。
 * 已关注的存 secUid，取关过的存 "!secUid"（存两种状态，免得「取关过」被当成「没记录」）。
 */
internal object DyFollow {
    private const val KEY = "dy_follow_state"
    private const val MAX = 600
    private var mem: MutableSet<String>? = null

    private fun load(): MutableSet<String> {
        mem?.let { return it }
        val set = runCatching {
            val raw = com.lihuan.bili.data.Prefs.str(KEY, "")
            if (raw.isBlank()) LinkedHashSet() else
                raw.split(',').filter { it.isNotBlank() }.toCollection(LinkedHashSet())
        }.getOrDefault(LinkedHashSet())
        mem = set
        return set
    }

    /** true=已关注 false=没关注 null=不知道 */
    fun state(secUid: String): Boolean? {
        val s = secUid.trim()
        if (s.isEmpty()) return null
        val set = load()
        return when {
            set.contains(s) -> true
            set.contains("!$s") -> false
            else -> null
        }
    }

    fun remember(secUid: String, on: Boolean) {
        val s = secUid.trim()
        if (s.isEmpty()) return
        if (state(s) == on) return
        val set = load()
        set.remove(s)
        set.remove("!$s")
        set.add(if (on) s else "!$s")
        while (set.size > MAX) {
            val first = set.firstOrNull() ?: break
            set.remove(first)
        }
        mem = set
        runCatching {
            com.lihuan.bili.data.Prefs.put(KEY, set.joinToString(","))
            com.lihuan.bili.data.Prefs.flush()
        }
    }
}







