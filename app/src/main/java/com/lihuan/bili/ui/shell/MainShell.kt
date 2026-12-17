package com.lihuan.bili.ui.shell

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Article
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.lihuan.bili.data.Settings
import com.lihuan.bili.ui.components.Adaptive
import com.lihuan.bili.ui.components.AppIcon
import com.lihuan.bili.ui.components.Haptics
import com.lihuan.bili.ui.components.MiniReturn
import com.lihuan.bili.ui.home.HomeHeader
import com.lihuan.bili.ui.home.HomePage
import com.lihuan.bili.ui.home.SectionHeader
import com.lihuan.bili.ui.mine.MinePage
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import com.itos.coui.backdrop.couiBackdrop
import com.itos.coui.backdrop.rememberCouiBackdrop
import com.itos.coui.layout.Scaffold
import com.itos.coui.navigation.CouiNavigationItem
import com.itos.coui.navigation.NavigationBar
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.launch

private data class RailEntry(
    val label: String,
    val outlined: ImageVector,
    val filled: ImageVector,
)

// 侧栏是「首页 / 动态 / 我的」三个 tab：搜索不是 tab，底栏里它是独立入口
private val railEntries = listOf(
    RailEntry("首页", Icons.Outlined.Home, Icons.Rounded.Home),
    RailEntry("动态", Icons.Rounded.Article, Icons.Rounded.Article),
    RailEntry("我的", Icons.Outlined.Person, Icons.Rounded.Person),
)

@Composable
fun MainShell(
    onOpenVideo: (String, String) -> Unit,
    onOpenPortrait: (com.lihuan.bili.data.VideoItem) -> Unit = {},
    onOpenUser: (Long, String, String) -> Unit,
    onOpenLive: (Long, String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenLogin: () -> Unit,
    onOpenCollection: (String, String, Long) -> Unit,
    onOpenSearch: () -> Unit,
    /** 动态正文里点 #话题#：按关键词搜 */
    onOpenTag: (String) -> Unit = {},
    onOpenMessages: () -> Unit,
    onOpenComments: (String, String) -> Unit,
    onOpenRelations: (Long, String, String) -> Unit,
    onOpenLiveFollows: () -> Unit = {},
    onOpenLiveTags: () -> Unit = {},
    onOpenDownloads: () -> Unit = {},
    onOpenStats: () -> Unit = {},
    onOpenScan: () -> Unit = {},
    onOpenMyDynamics: () -> Unit = {},
    onOpenWeb: (String, String) -> Unit = { _, _ -> },
    /** 点动态卡：进动态详情（完整正文 + 配图 + 评论区） */
    onOpenDynamic: (com.lihuan.bili.data.DynamicEntry) -> Unit = {},
    onOpenPgc: (Long, String) -> Unit = { _, _ -> },
    onOpenPgcRank: (String) -> Unit = {},
    /**
     * 首页这一层现在是不是最上面那层。
     * 以前这里不管上面压了什么（设置、观看历史、收藏夹、消息…）都抢返回键，
     * 于是「我的 → 观看历史 → 返回」被它接管成"切回首页 tab"，而不是退出观看历史。
     */
    backEnabled: Boolean = true,
) {
    // 0 = 首页，1 = 动态，2 = 我的；「搜索」在底栏里但不是 tab
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var mineSeen by rememberSaveable { androidx.compose.runtime.mutableStateOf(true) }
    // 动态页一进来就预组合、预拉第一页：以前第一次点「动态」才组合，
    // 那一帧只有空列表/骨架，看着就是"闪一下"。预载后用透明度过渡切过去是连续的。
    var dynamicSeen by rememberSaveable { androidx.compose.runtime.mutableStateOf(true) }
    var dynamicReset by remember { mutableIntStateOf(0) }
    // 双击「首页」= 列表回到第一行
    var homeReset by remember { mutableIntStateOf(0) }
    // COUI 底栏内部自己记了一份 previewSelection：点「搜索」时它把内部选中改成 2，
    // 但搜索不是 tab、selectedIndex 一直是 0 不会变，库里的 LaunchedEffect(selectedIndex)
    // 永远不会再跑，内部选中就停在 2。返回首页后再点搜索=点"已选中项"，库直接不回调，
    // 这就是"搜索经常点不动"。每次打开搜索时给底栏换一个 key 重建内部状态（此时底栏
    // 已被搜索页盖住，重建不可见），回来就是干净的选中态。
    var searchEpoch by remember { mutableIntStateOf(0) }
    // 分区页数：推荐/热门/直播/追更(+动态)。底栏关掉后动态并进分区，和别的分区一样能左右滑
    // 分区页数 = 首页当前几个分区（推荐/热门/番剧/影视/直播/追更）
    // 底栏关掉后：+动态，再把 AI剧、抖音 也接成真正的页，手指能一路滑过去
    val pagerState = rememberPagerState(pageCount = {
        val base = com.lihuan.bili.ui.home.homeSectionCount()
        if (!Settings.hideTabBar) base else base + 1 +
            (if (Settings.aiDramaEnabled) 1 else 0) +
            (if (Settings.dy2Enabled) 1 else 0)
    })
    val scope = rememberCoroutineScope()
    // 底栏关掉时 AI剧/抖新 就是 pager 最后两页（★ 25.63.23：老抖音页已删，最后一页是抖新）
    val dyPageIndex = if (Settings.hideTabBar && Settings.dy2Enabled)
        com.lihuan.bili.ui.home.homeSectionCount() + 1 +
            (if (Settings.aiDramaEnabled) 1 else 0) else -1
    val onDouyinPage = dyPageIndex >= 0 && pagerState.currentPage == dyPageIndex
    LaunchedEffect(onDouyinPage) {
        if (Settings.hideTabBar) com.lihuan.bili.AppController.douyinOpen = onDouyinPage
    }
    val glass = rememberLayerBackdrop()
    val couiGlass = rememberCouiBackdrop()

    var lastResetAt by remember { mutableLongStateOf(0L) }
    // 首页往下滑时收起「推荐/热门/直播」，设置里可关
    var tabsHidden by remember { androidx.compose.runtime.mutableStateOf(false) }
    // 停在抖音分区：App 自己的头部（Cheers logo + 分区栏）和底栏全收
    var douyinFocus by remember { androidx.compose.runtime.mutableStateOf(false) }
    // 抖音全屏（真横屏）：连侧栏一起收。横屏窗口宽度过了 600dp，外壳会自己切到
    // 「左边一条竖向导航」—— 那条 SideNav 之前没跟着全屏收，用户横过来看到的
    // 「左边一条 Cheers / 首页 / 动态 / 我的」就是它，不是哪来的新页面。
    val dyFs = com.lihuan.bili.ui.home.DyFullscreen.on ||
        (com.lihuan.bili.ui.home.DouyinRoute.open &&
            androidx.compose.ui.platform.LocalConfiguration.current.orientation ==
            android.content.res.Configuration.ORIENTATION_LANDSCAPE)

    // —— 首页右滑出「我的」 ——
    // 现在是 QQ 那套：首页原地不动，一块侧栏从左边盖上来，只露出右边一小条首页，
    // 那一小条压一层暗色遮罩。mineP = 0 收起（整块在屏幕外），1 完全展开。
    var mineP by remember { mutableFloatStateOf(0f) }
    /** 侧栏盖住屏幕的比例：QQ 大概八成，右边留一条能看见首页、也能点一下收回 */
    val minePanelFrac = 0.84f
    // 用 derivedStateOf：跟手时 mineP 每帧都在变，直接读会把整块 shell 重组
    val mineOpen = remember { androidx.compose.runtime.derivedStateOf { mineP > 0f } }
    // 抽屉那一页提前组合好：第一次展开时不用现组合（头像卡、网络、图片解码都赶在手势
    // 那一帧，必然顿一下）。收起时只画不出去（drawWithContent 里挡掉），平时没有绘制开销。
    var mineWarm by remember { androidx.compose.runtime.mutableStateOf(false) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(2_000)
        mineWarm = true
    }
    var mineSettleSeq by remember { mutableIntStateOf(0) }
    val mineDensity = LocalDensity.current
    val minePad = androidx.compose.foundation.layout.PaddingValues(
        top = with(mineDensity) { WindowInsets.statusBars.getTop(mineDensity).toDp() },
        bottom = with(mineDensity) { WindowInsets.navigationBars.getBottom(mineDensity).toDp() },
    )
    // AppColors.page 是 @Composable getter，绘制块里不能直接读，这里先取出来
    val mineBg = AppColors.page
    fun settleMine(target: Float) {
        mineSettleSeq++
        val seq = mineSettleSeq
        val start = mineP
        scope.launch {
            // 跟着帧走（withFrameNanos），别用 delay(16)：delay 的节拍和屏幕刷新对不齐，
            // 每帧挪的位置忽大忽小，看着就是一顿一顿的掉帧。
            var t0 = 0L
            while (true) {
                if (seq != mineSettleSeq) return@launch
                val now = androidx.compose.runtime.withFrameNanos { it }
                if (t0 == 0L) t0 = now
                val t = ((now - t0) / 1_000_000f / 240f).coerceIn(0f, 1f)
                val e = 1f - (1f - t) * (1f - t) * (1f - t)
                mineP = start + (target - start) * e
                if (t >= 1f) break
            }
        }
    }
    // 只在「首页这一层真的在最上面」时接管返回键。以前少了这个条件：从抽屉点进收藏、
    // 设置这些靠 AppRoot 兜底返回的页面时，这里排得更靠后、优先级更高，一次返回被它
    // 悄悄用来收起抽屉（页面还留在上面），再返回一次才回到首页 —— 就是"直接跳回首页"。
    BackHandler(enabled = mineOpen.value && backEnabled) { settleMine(0f) }

    fun backToTop() {
        // 手势层和 selectTab 两条路都可能在报双击，500ms 内只认一次
        val at = android.os.SystemClock.elapsedRealtime()
        if (at - lastResetAt < 500L) return
        lastResetAt = at
        Haptics.tick()
        homeReset++
        tabsHidden = false
        com.lihuan.bili.data.DebugLog.log("分页", "单击首页 回第一行 reset=$homeReset tab=$tab")
        tab = 0
        scope.launch { pagerState.scrollToPage(0) }
    }

    // 双击「首页」的判定放在 selectTab 里：底栏那一格自己会先吃掉点击，
    // 之前盖在格子上的透明手势层实测一次都没触发（日志里连一条 [分页] 都没有）
    fun selectTab(index: Int) {
        // 停在首页时再点一下「首页」＝ 回到第一行并刷新（以前要双击，用户嫌别扭）
        if (index == 0 && tab == 0) {
            backToTop()
            return
        }
        if (index == 2) mineSeen = true
        if (index == 1) dynamicSeen = true
        if (index == 1 && tab == 1) dynamicReset++
        // 从 AI剧/抖音 浮层切到别的 tab：浮层收掉（它们不占 pager 的页，pager 不用挪）
        com.lihuan.bili.ui.home.DouyinRoute.open = false
        com.lihuan.bili.ui.home.AiRoute.open = false
        tab = index
    }

    // 统一返回规则：停在动态 / 我的这些 tab 时，按返回先回首页，再按一次才退桌面；
    // 首页里下滑的是推荐流，不拦，直接退桌面。
    // 前提是首页真的在最上面（backEnabled）：设置/观看历史/收藏夹这些压在上面时，
    // 返回应该先关掉那一层，而不是把下面的 tab 切回首页。
    val floatingOpen = com.lihuan.bili.ui.home.DouyinRoute.open ||
        com.lihuan.bili.ui.home.AiRoute.open
    BackHandler(enabled = backEnabled && (tab != 0 || floatingOpen || pagerState.currentPage != 0)) {
        Haptics.tick()
        // 开着 AI剧/抖音 浮层：返回＝先退出浮层（里面的评论面板会自己先接管）
        if (floatingOpen) {
            com.lihuan.bili.ui.home.DouyinRoute.open = false
            com.lihuan.bili.ui.home.AiRoute.open = false
            return@BackHandler
        }
        // 只是「退回首页」，不重拉。以前这里走的是 selectTab(0)：关掉底栏后动态是分区而不是
        // tab，tab 一直是 0，于是命中 selectTab 里"已经停在首页再点一次首页"的分支 =>
        // 从动态/直播分区按返回，推荐流被整屏重拉一遍（就是"切回首页自动刷新"）。
        // 现在刷新只剩一个入口：真的停在首页那一屏，再点一次首页按钮。
        tab = 0
        scope.launch { pagerState.animateScrollToPage(0) }
    }

    // 底栏：0 首页 / 1 动态 / 2 我的 / 4 AI剧 / 5 抖音
    // 顺序和开关都在「设置 → 底栏按钮顺序」里调，AI剧/抖音 固定排最后两颗
    val barKeys = com.lihuan.bili.data.Settings.barKeys()
    val navItems = barKeys.map { key ->
        when (key) {
            0 -> CouiNavigationItem("首页", Icons.Outlined.Home, Icons.Rounded.Home)
            1 -> CouiNavigationItem("动态", Icons.Rounded.Article, Icons.Rounded.Article)
            2 -> CouiNavigationItem("搜索", Icons.Rounded.Search, Icons.Rounded.Search)
            4 -> CouiNavigationItem("AI剧", Icons.Rounded.PlayArrow, Icons.Rounded.PlayArrow)
            6 -> CouiNavigationItem("抖新", Icons.Rounded.MusicNote, Icons.Rounded.MusicNote)
            else -> CouiNavigationItem("抖音", Icons.Rounded.MusicNote, Icons.Rounded.MusicNote)
        }
    }
    // 首页按钮在底栏里的位置：点第一格回顶刷新的手势要按它算
    val homeIndex = barKeys.indexOf(0).coerceAtLeast(0)
    // 底栏当前该高亮哪一格：开着 AI剧/抖音 浮层就是它们，别的都算首页
    fun barSelected(): Int {
        if (tab == 1) return barKeys.indexOf(1).coerceAtLeast(0)
        if (tab == 2) return 0
        if (tab == 0) {
            if (com.lihuan.bili.ui.home.AiRoute.open) return barKeys.indexOf(4).coerceAtLeast(0)
            if (com.lihuan.bili.ui.home.Dy2Route.open) return barKeys.indexOf(6).coerceAtLeast(0)
            if (com.lihuan.bili.ui.home.DouyinRoute.open) return barKeys.indexOf(5).coerceAtLeast(0)
        }
        return barKeys.indexOf(0).coerceAtLeast(0)
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // 宽度 >= 600dp 一律用侧栏：小尺寸平板、折叠屏展开、横屏大屏都走这一套
        // 抖音全屏 / 停在抖音分区时一律不要侧栏，否则横过来左边会立着一条导航
        val sideNav = maxWidth >= Adaptive.SideNavBreakpointDp.dp && !dyFs && !douyinFocus

        Row(Modifier.fillMaxSize()) {
            if (sideNav) {
                SideNav(
                    selected = when (tab) {
                        0 -> 0
                        1 -> 1
                        else -> 2
                    },
                    onSelect = { index ->
                        val target = when (index) {
                            0 -> 0
                            1 -> 1
                            else -> 2
                        }
                        if (target == tab) {
                            if (target == 0) backToTop()
                        } else {
                            Haptics.tick()
                            selectTab(target)
                        }
                    },
                )
            }
            // 内容区顶边在窗口里的 y（px），给右滑开抽屉的判定换算绝对坐标用
            val shellTopPx = remember { floatArrayOf(0f) }

            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    // 内容区在窗口里的起点：判断「这一下是不是按在继续观看那条上」要用绝对坐标
                    .onGloballyPositioned { shellTopPx[0] = it.boundsInWindow().top }
                    .pointerInput(tab) {
                        // 测滑：只在首页（且首页停在推荐第一屏）向右滑 = 拉开我的页；
                        // 我的页已经出来时向左滑 = 收回去。别的页面/别的分区不抢手势。
                        if (sideNav) return@pointerInput
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        awaitEachGesture {
                            val down = awaitFirstDown(
                                requireUnconsumed = false,
                                pass = PointerEventPass.Initial,
                            )
                            val slop = viewConfiguration.touchSlop.coerceAtLeast(1f)
                            var dragging = false
                            var lastX = down.position.x
                            var lastT = down.uptimeMillis
                            var vx = 0f
                            var totalX = 0f
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val ch = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!ch.pressed) {
                                    if (dragging) {
                                        // 把抬手也吃掉：不然松开那一下会被下面的行当成一次点击
                                        ch.consume()
                                        // 松手怎么算：先看甩的速度，再看拖了多远。
                                        // 以前只看 mineP>0.4，从展开状态快速向左一甩只挪了几十像素，
                                        // mineP 还在 0.9，于是又弹回去了 —— 就是"左滑不好收回去"。
                                        val target = when {
                                            vx > 700f -> 1f
                                            vx < -700f -> 0f
                                            totalX > w * 0.18f -> 1f
                                            totalX < -w * 0.18f -> 0f
                                            mineP >= 0.5f -> 1f
                                            else -> 0f
                                        }
                                        settleMine(target)
                                    }
                                    break
                                }
                                val dx = ch.position.x - lastX
                                lastX = ch.position.x
                                totalX = ch.position.x - down.position.x
                                val dy = ch.position.y - down.position.y
                                val dt = (ch.uptimeMillis - lastT).coerceAtLeast(1L)
                                vx = vx * 0.65f + (dx / dt * 1000f) * 0.35f
                                lastT = ch.uptimeMillis
                                if (!dragging) {
                                    // 按在首页顶部「继续观看」那一条上就别抢：那是横向滑卡片
                                    val yInWindow = down.position.y + shellTopPx[0]
                                    val inWatchStrip = yInWindow <= com.lihuan.bili.ui.home.HomeGestureZone.watchStripBottom
                                    // 右滑拉抽屉只在「首页本体」：AI 剧、抖音这两个整屏浮层里不许抢手势，
                                    // 它们自己左右滑要用来切分区/切内容
                                    val overlayOpen = com.lihuan.bili.ui.home.AiRoute.open ||
                                        com.lihuan.bili.ui.home.DouyinRoute.open ||
                                        com.lihuan.bili.ui.home.Dy2Route.open
                                    val canOpen = tab == 0 && mineP <= 0.001f && !overlayOpen &&
                                        pagerState.currentPage == 0 && !inWatchStrip
                                    val canClose = mineP > 0.001f
                                    if (canOpen && totalX > slop && totalX > kotlin.math.abs(dy) * 1.2f) {
                                        dragging = true
                                        mineSettleSeq++
                                        Haptics.tick()
                                    } else if (canClose && totalX < -slop && -totalX > kotlin.math.abs(dy) * 1.2f) {
                                        dragging = true
                                        mineSettleSeq++
                                    } else if (totalX < -slop || kotlin.math.abs(dy) > slop) {
                                        // 不是我们的手势，交回给列表/pager
                                        break
                                    }
                                }
                                if (dragging) {
                                    ch.consume()
                                    mineP = (mineP + dx / w).coerceIn(0f, 1f)
                                }
                            }
                        }
                    },
            ) {
                // 抽屉层：我的页。原来是整屏铺满、靠首页整体右移把它露出来；
                // 现在改成像 QQ 那样从左边盖上来 —— 面板只有 84% 宽，用 zIndex 压到首页上面，
                // 首页原地一点不动，右边留一条窄缝看得见后面的内容。
                if (mineWarm || mineOpen.value) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(minePanelFrac)
                            .zIndex(1f)
                            .graphicsLayer {
                                // mineP=0 时整块挪到屏幕左边外面，手指一推就滑进来
                                translationX = (mineP - 1f) * size.width
                                // 盖上来的时候给一道淡淡的投影，和后面那一小条分开
                                shadowElevation = 14f * mineP
                                shape = androidx.compose.ui.graphics.RectangleShape
                                clip = true
                            }
                            .drawWithContent {
                                // 收起状态（mineP=0）一个绘制指令都不发：组合好的这一页平时零开销
                                if (mineOpen.value) {
                                    drawRect(mineBg)
                                    drawContent()
                                }
                            },
                    ) {
                        androidx.compose.runtime.CompositionLocalProvider(
                            androidx.compose.foundation.LocalIndication provides
                                com.lihuan.bili.ui.components.NoIndication,
                        ) {
                            MinePage(
                                padding = minePad,
                                onOpenSettings = onOpenSettings,
                                onOpenLogin = onOpenLogin,
                                onOpenCollection = onOpenCollection,
                                onOpenMessages = onOpenMessages,
                                onOpenRelations = onOpenRelations,
                                onOpenDownloads = onOpenDownloads,
                                onOpenStats = onOpenStats,
                                onOpenScan = onOpenScan,
                                onOpenMyDynamics = onOpenMyDynamics,
                            )
                        }
                    }
                }

                // 右侧那一小条：压一层随手指变浓的暗色，点一下就收回
                if (mineOpen.value) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .zIndex(0.85f)
                            .graphicsLayer { alpha = (mineP * 0.34f).coerceIn(0f, 0.34f) }
                            .background(androidx.compose.ui.graphics.Color.Black)
                            .clickable(
                                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                indication = null,
                            ) {
                                Haptics.tick()
                                settleMine(0f)
                            },
                    )
                }

                // 首页和「我的」头部高度分开记：首页内部换分区（推荐/热门/AI剧/抖音）
                // 时头部始终是同一个 HomeHeader，留白就一直不变；
                // 以前共用一个变量，切分区时量到的高度抖一下，整页跟着上下跳一格
                var topH0 by remember { androidx.compose.runtime.mutableIntStateOf(0) }
                var topH2 by remember { androidx.compose.runtime.mutableIntStateOf(0) }
                var botBarH by remember { androidx.compose.runtime.mutableIntStateOf(0) }
                val shellDensity = LocalDensity.current
                // AI剧 是整页浮层：它自己从屏幕最顶上画（页面内部只让出状态栏），
                // 不再给首页那套「Cheers + 分区 chips」留位置
                val aiOpen = com.lihuan.bili.ui.home.AiRoute.open
                // 抖音全屏：外壳整块让位（dyFs 在外层算好了，转屏那一帧要用它决定侧栏去留）
                val headerHPx = if (aiOpen || dyFs) 0 else when (tab) {
                    0 -> topH0
                    2 -> topH2
                    else -> 0
                }
                // 头部/底栏改成「浮层」：以前它们挂在 Scaffold 上，抖音要全屏时一收起来，
                // Scaffold 的 padding 立刻从「头+底」变成 0，所有页面跟着变高变矮 —— 左右切
                // 分区时那一下闪屏就是从这来的。现在两根栏不参与布局，页面按量到的高度留白，
                // 收抖音时只让栏淡出，谁都不动。
                val pagesPad = PaddingValues(
                    top = if (sideNav || dyFs || onDouyinPage) 0.dp else with(shellDensity) { headerHPx.toDp() },
                    bottom = if (sideNav || Settings.hideTabBar || dyFs) 0.dp
                    else with(shellDensity) { botBarH.toDp() },
                )
                // 根底色一直是页面底色：以前抖音聚焦时连根都刷成黑，一旦判定在切换的
                // 那一两帧抖了一下（滑到一半 target/settled 短暂对上抖音），整个页面区
                // 会一起黑两帧再亮回来 —— 就是「切分区闪一下」。抖音自己的黑由那一页画
                val rootBg = AppColors.page
                Box(Modifier.fillMaxSize().background(rootBg)) {
                    // 给头部那排胶囊（以及排行榜的 chip 条）的磨砂玻璃留一个「纯色采样源」。
                    // 页面区本身不能再挂快照层（滚动时纹理只有半张，整页黑就是从这来的），
                    // 但玻璃总得采到点什么：这层只画一整块页面色、不滚动不变形，
                    // 纹理永远完整，采到的是正常底色，不会出现黑块或者半透明闪一下
                    if (!sideNav) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .background(rootBg)
                                .couiBackdrop(couiGlass)
                                // ★ 25.63.49：给 kyant 底栏玻璃一个完整、不滚动的采样层。
                                //   只挂这块纯色底（不挂会滚动的页面区），纹理永远完整，
                                //   不会复现早期整页离屏纹理半张导致的黑块。
                                .layerBackdrop(glass),
                        )
                    }
                    // 头部浮层：位置照旧在顶上，只是不占布局。抖音时换成一块同样高的空白：
                    // 量出来的高度不变（页面留白不会跳），里面却没东西，也就不会误吃到点击
                    if (!sideNav) {
                        Box(
                            Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .zIndex(2f)
                                .onGloballyPositioned {
                                    if (!douyinFocus && !onDouyinPage) {
                                        when (tab) {
                                            0 -> topH0 = it.size.height
                                            2 -> topH2 = it.size.height
                                        }
                                    }
                                },
                        ) {
                            if (douyinFocus || aiOpen || dyFs || onDouyinPage) {
                                // 停在抖音那一页：整块顶部都不画（以前只收内容、底色还在，
                                // 黑视频上顶着一条白带，就是「上方颜色不对」）
                                if (onDouyinPage) Unit else Spacer(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(with(shellDensity) { headerHPx.toDp() }),
                                )
                            } else when (tab) {
                                // 动态页自己画标题栏，不再叠一层
                                1 -> Unit
                                0 -> HomeHeader(
                                    pagerState = pagerState,
                                    glass = glass,
                                    couiBackdrop = couiGlass,
                                    showExtras = Settings.hideTabBar,
                                    tabsHidden = (tabsHidden && Settings.tabsAutoHide) || onDouyinPage,
                                    onOpenSearch = onOpenSearch,
                                    onOpenMine = { Haptics.tick(); selectTab(2) },
                                    onOpenVideo = onOpenVideo,
                                    onOpenUser = onOpenUser,
                                )
                                // 「我的」不用跟首页头部一样高：对齐后标题下面会留一大截空白
                                else -> SectionHeader(
                                    "我的",
                                    onSearch = if (Settings.hideTabBar) onOpenSearch else null,
                                )
                            }
                        }
                    }

                    // 底栏浮层
                    if (!sideNav && !Settings.hideTabBar) {
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .zIndex(2f)
                                .onGloballyPositioned { if (!douyinFocus) botBarH = it.size.height },
                        ) {
                        if (douyinFocus || dyFs) {
                            Spacer(
                                Modifier
                                    .fillMaxWidth()
                                    .height(with(shellDensity) { botBarH.toDp() }),
                            )
                        } else
                        // 设置里关掉底栏后，入口全部挪到顶部（动态分成区、搜索/我的在右上角）
                        BottomNav(
                                selectedIndex = barSelected(),
                                items = navItems,
                                homeIndex = homeIndex,
                                onSelect = { index ->
                                    // 按底栏里实际的顺序认字：点第几格就取那一格的 key
                                    when (val key = barKeys.getOrNull(index) ?: -1) {
                                        // 首页：单击切过来；已经在这一页时再单击 = 回第一行并刷新
                                        0 -> {
                                            if (tab != 0) Haptics.tick()
                                            // 首页：先把 AI剧/抖音 浮层收掉，再回第一屏
                                            val hadFloat = com.lihuan.bili.ui.home.DouyinRoute.open ||
                                                com.lihuan.bili.ui.home.AiRoute.open ||
                                                com.lihuan.bili.ui.home.Dy2Route.open
                                            com.lihuan.bili.ui.home.DouyinRoute.open = false
                                            com.lihuan.bili.ui.home.AiRoute.open = false
                                            com.lihuan.bili.ui.home.Dy2Route.open = false
                                            if (hadFloat) {
                                                tab = 0
                                            } else {
                                                selectTab(0)
                                                // 首页内部还有推荐/热门/直播几个分区，停在动态分区时
                                                // 点「首页」只切 tab 不切分区，看着就像"还是回到动态"
                                                if (pagerState.currentPage != 0) {
                                                    scope.launch { pagerState.scrollToPage(0) }
                                                }
                                            }
                                        }
                                        1 -> {
                                            Haptics.tick()
                                            selectTab(1)
                                        }
                                        2 -> {
                                            Haptics.tick()
                                            searchEpoch++
                                            onOpenSearch()
                                        }
                                        // AI剧 / 抖音：整页浮层，只在底栏能进（左右滑不经过它们）
                                        4, 5, 6 -> {
                                            Haptics.tick()
                                            selectTab(0)
                                            com.lihuan.bili.ui.home.AiRoute.open = (key == 4)
                                            com.lihuan.bili.ui.home.DouyinRoute.open = (key == 5)
                                            com.lihuan.bili.ui.home.Dy2Route.open = (key == 6)
                                        }
                                    }
                                },
                            onHomeReset = { backToTop() },
                            // ★ 25.63.49：重新接上 kyant 玻璃。采样源是上面那块不滚动的
                            //   完整底色层（layerBackdrop），不是滚动页面，稳定无黑块；
                            //   设置里关玻璃或低画质档时 BubbleNavBar 内部自动回退手绘底。
                            glass = glass,
                            resyncKey = searchEpoch,
                        )
                        }
                    }

                    // 页面区：整屏铺满，按量到的栏高自己留白（抖音那页传 0，直接铺满）。
                    // 这里只铺实色，不再叠任何「快照层」：layerBackdrop / couiBackdrop 都会把
                    // 整页先画到一张离屏纹理里，滚动、左右切分区、Slot 平移的那几帧里纹理是半张的，
                    // 没画到的区域就是黑的 —— 14:17 录屏里整页黑、右下角黑条、内容整体右移
                    // 全是这个。底栏因此改走实心底（glass 传 null），稳定、字也不透底
                    //
                    // 底色也不再跟着 douyinFocus 翻黑：那个状态是「抖音页」回填过来的，
                    // 离开抖音时晚一帧才置回 false，这一帧里整块页面区还是黑的，
                    // 切到热门 / AI剧 就先黑闪一下。抖音页自己铺黑底（DouyinSlot），不需要这里配合
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(AppColors.page)
                            .consumeWindowInsets(pagesPad),
                    ) {
                        // 首页常驻；我的第一次点进去才组合，之后常驻保留滚动位置和已加载数据
                        Slot(active = tab == 0, index = 0, current = tab) {
                            HomePage(
                                pagerState = pagerState,
                                padding = pagesPad,
                                homeReset = homeReset,
                                glass = glass,
                                onOpenVideo = onOpenVideo,
                                onOpenPortrait = onOpenPortrait,
                                onOpenLive = onOpenLive,
                                onOpenLiveFollows = onOpenLiveFollows,
                                onOpenLiveTags = onOpenLiveTags,
                                dynamicEmbedded = Settings.hideTabBar,
                                dynamicReset = dynamicReset,
                                onOpenUser = onOpenUser,
                                onOpenWeb = onOpenWeb,
                                onOpenDynamic = onOpenDynamic,
                                onOpenTag = onOpenTag,
                                onOpenLogin = onOpenLogin,
                                onOpenPgc = onOpenPgc,
                                onOpenPgcRank = onOpenPgcRank,
                                onTabsHiddenChange = { tabsHidden = it },
                                onDouyinActiveChange = {
                                    douyinFocus = it
                                    // 抖音整页黑底：状态栏/导航栏图标跟着翻白，AppRoot 那边按这个标量重设
                                    com.lihuan.bili.AppController.douyinOpen = it
                                },
                            )
                        }

                        if (dynamicSeen) {
                            // 动态页自己画「动态」标题栏，而 tab==1 时 headerHPx=0（头部浮层不画），
                            // pagesPad.top 就是 0 —— 标题直接顶到屏幕最上面，和状态栏的时钟/信号
                            // 叠在一起（左上角「重叠」就是这么来的）。这里单独给状态栏高度
                            val dynPad = androidx.compose.foundation.layout.PaddingValues(
                                top = with(shellDensity) {
                                    WindowInsets.statusBars.getTop(shellDensity).toDp()
                                },
                                bottom = pagesPad.calculateBottomPadding(),
                            )
                            Slot(active = tab == 1, index = 1, current = tab, maxContentWidth = 960.dp) {
                                com.lihuan.bili.ui.dynamic.DynamicPage(
                                    padding = dynPad,
                                    reset = dynamicReset,
                                    // 只有真停在动态这一页才允许「停留自动播」：这一页平时也留在
                                    // 组合里，以前一进 App 它就在屏幕外自己播了一条视频
                                    visible = tab == 1 && !dyFs && !douyinFocus && !aiOpen,
                                    onOpenSearch = if (Settings.hideTabBar) onOpenSearch else null,
                                    onOpenVideo = onOpenVideo,
                                    onOpenPortrait = onOpenPortrait,
                                    onOpenUser = onOpenUser,
                                    onOpenLive = onOpenLive,
                                    onOpenLiveFollows = onOpenLiveFollows,
                                    onOpenWeb = onOpenWeb,
                                    onOpenDynamic = onOpenDynamic,
                                    onOpenTag = onOpenTag,
                                )
                            }
                        }

                        if (mineSeen) {
                            Slot(active = tab == 2, index = 2, current = tab, maxContentWidth = 960.dp) {
                                // 「我的」页禁用按压水波纹：三指下滑截图时会一次压住好几行，
                                // 默认按压底色会让那几块整片变深，看着像被按住
                                androidx.compose.runtime.CompositionLocalProvider(
                                    androidx.compose.foundation.LocalIndication provides
                                        com.lihuan.bili.ui.components.NoIndication,
                                ) {
                                    MinePage(
                                        padding = pagesPad,
                                        onOpenSettings = onOpenSettings,
                                        onOpenLogin = onOpenLogin,
                                        onOpenCollection = onOpenCollection,
                                        onOpenMessages = onOpenMessages,
                                        onOpenRelations = onOpenRelations,
                                        onOpenDownloads = onOpenDownloads,
                                        onOpenStats = onOpenStats,
                                onOpenScan = onOpenScan,
                                        onOpenMyDynamics = onOpenMyDynamics,
                                    )
                                }
                            }
                        }

                    }
                }

            }
        }
    }
}

/** 侧边导航栏：和底栏同一组入口，只是竖过来放大屏用 */
@Composable
private fun SideNav(selected: Int, onSelect: (Int) -> Unit) {
    Column(
        Modifier
            .width(Adaptive.SideNavWidth)
            .fillMaxHeight()
            .background(AppColors.page)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BasicText(
            text = "Cheers",
            style = AppText.title(14f).copy(color = AppColors.accent),
        )
        Spacer(Modifier.height(18.dp))

        railEntries.forEachIndexed { index, entry ->
            val active = selected == index
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 3.dp)
                    .height(64.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (active) AppColors.accent.copy(alpha = 0.12f) else Color.Transparent,
                    )
                    .clickable { onSelect(index) },
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                AppIcon(
                    vector = if (active) entry.filled else entry.outlined,
                    tint = if (active) AppColors.accent else AppColors.secondary,
                    size = 23.dp,
                )
                Spacer(Modifier.height(5.dp))
                BasicText(
                    text = entry.label,
                    style = AppText.normal(
                        11f,
                        if (active) androidx.compose.ui.text.font.FontWeight.Medium else androidx.compose.ui.text.font.FontWeight.Normal,
                    ).copy(
                        color = if (active) AppColors.primary else AppColors.secondary,
                        textAlign = TextAlign.Center,
                    ),
                )
            }
        }
    }
}

/**
 * 手机底栏：点击、选中态全部交给库的 NavigationBar。
 *
 * 停在首页时按一下「首页」就回第一行并刷新：在按下的那一帧旁听 Initial 阶段的按压，
 * 只读不消费、不加覆盖层 —— 之前盖一层透明 Box，把库的点击整条吃掉了，底栏直接点不动。
 */
@Composable
private fun BottomNav(
    modifier: Modifier = Modifier,
    selectedIndex: Int,
    items: List<CouiNavigationItem>,
    onSelect: (Int) -> Unit,
    onHomeReset: () -> Unit,
    /** 「首页」在底栏里的位置：只有停在这一格时按下去才回顶刷新 */
    homeIndex: Int = 0,
    glass: com.kyant.backdrop.Backdrop? = null,
    resyncKey: Int = 0,
) {
    // 右下角小球在的时候，底栏收短给小半球让位。
    // ★ 25.63.76：球占「距右 14～70dp」（右边距 14 + 球宽 56），底栏右缘要退到球左缘之外 12dp，
    //   也就是距右 82dp = 24(底栏自带外边距) + 58。之前写 34 时底栏右缘只退到 58dp，
    //   和球横着重叠了 12dp，球就顶在「抖新」那格上。这里改 58。
    // ★ 25.63.101：传统通栏底栏时小球改为放在底栏正上方（不再挤占底栏宽度），
    //   只有液态玻璃（悬浮胶囊）模式才让底栏收短、球和底栏同一行。
    val ballOut = MiniReturn.visible && com.lihuan.bili.data.Settings.glass
    val endInset by animateDpAsState(
        targetValue = if (ballOut) 58.dp else 0.dp,
        animationSpec = spring(stiffness = 420f, dampingRatio = 0.85f),
        label = "barEndInset",
    )
    // 上一次回顶刷新的时间：系统手势偶尔漏进来时，最多 600ms 只会刷新一次
    val lastResetAt = remember { mutableLongStateOf(0L) }
    Box(
        modifier
            .fillMaxWidth()
            .pointerInput(items.size, endInset, selectedIndex, homeIndex) {
                if (selectedIndex != homeIndex) return@pointerInput
                val startPad = 24.dp.toPx()
                val endPad = (24.dp + endInset).toPx()
                val tabW = (size.width - startPad - endPad) / items.size.coerceAtLeast(1)
                val cellStart = startPad + tabW * homeIndex
                // 比系统的 touchSlop 更严：手指只要离开原点 3dp 就认为是在滑，不是点
                val tapSlop = 3.dp.toPx()
                awaitEachGesture {
                    // 只认「从首页这格按下去」的手势，滑动经过这里不算
                    val down = awaitFirstDown(
                        requireUnconsumed = false,
                        pass = PointerEventPass.Initial,
                    )
                    if (down.position.x < cellStart || down.position.x > cellStart + tabW) {
                        return@awaitEachGesture
                    }
                    var released = false
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        val netX = change.position.x - down.position.x
                        val netY = change.position.y - down.position.y
                        // 手指一动（包括系统手势刚起步、还没被系统接管的那一两帧）就不当点按
                        if (kotlin.math.abs(netX) > tapSlop || kotlin.math.abs(netY) > tapSlop) {
                            return@awaitEachGesture
                        }
                        // 按住超过 300ms 也不算点按，避免长按被当成单击
                        if (change.uptimeMillis - down.uptimeMillis > 300L) {
                            return@awaitEachGesture
                        }
                        if (event.type == PointerEventType.Release) {
                            released = true
                            break
                        }
                        // 被系统手势 cancel 的按压：pressed 变 false 但不是真抬手
                        if (!change.pressed) break
                    }
                    if (released) {
                        val now = SystemClock.uptimeMillis()
                        if (now - lastResetAt.longValue > 600L) {
                            lastResetAt.longValue = now
                            onHomeReset()
                        }
                    }
                }
            },
        contentAlignment = Alignment.BottomCenter,
    ) {
        key(resyncKey) {
            // 底栏自己带左右边距（浮在页面上），这里不再横向放大
            Box(
                Modifier.fillMaxWidth(),
                contentAlignment = Alignment.BottomCenter,
            ) {
                BubbleNavBar(
                    items = items,
                    selectedIndex = selectedIndex,
                    backdrop = glass,
                    onSelect = { index -> onSelect(index) },
                    endInset = endInset,
                )
            }
        }
    }
}

@Composable
private fun Slot(
    active: Boolean,
    index: Int,
    current: Int,
    maxContentWidth: Dp? = null,
    content: @Composable () -> Unit,
) {
    // 首页 / 动态 / 我的 之间切换：纯整页横滑，只动位置，不动大小和亮度。
    // 之前试过全屏 alpha 淡入（白底淡入整屏发亮）和缩放+压暗（切换时画面一缩一暗），
    // 都嫌晃眼；这里只平移，两页各自铺满屏幕，中间不露底色，观感最平。
    val slide by animateFloatAsState(
        targetValue = (index - current).coerceIn(-1, 1).toFloat(),
        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
        label = "slotSlide",
    )
    Box(
        Modifier
            .fillMaxSize()
            .zIndex(if (active) 1f else 0f)
            .graphicsLayer {
                translationX = slide * size.width
            },
        contentAlignment = Alignment.TopCenter,
    ) {
        if (maxContentWidth == null) {
            content()
        } else {
            Box(
                Modifier
                    .fillMaxHeight()
                    .widthIn(max = maxContentWidth)
                    .fillMaxWidth(),
            ) {
                content()
            }
        }
    }
}
