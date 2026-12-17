package com.lihuan.bili.ui.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import com.itos.coui.backdrop.CouiBackdrop
import com.itos.coui.chip.ChipTab
import com.kyant.backdrop.Backdrop
import kotlinx.coroutines.launch

// 分区顺序固定：推荐 / 热门 / [AI剧] / [番剧] / [影视] / [直播] / 追更。
// 「追更」永远在最后，前面几个开关关掉谁，它就往前挪，不会掉。
private fun homeTabLabels(
    live: Boolean = com.lihuan.bili.data.Settings.liveEnabled,
    bangumi: Boolean = com.lihuan.bili.data.Settings.bangumiEnabled,
    cinema: Boolean = com.lihuan.bili.data.Settings.cinemaEnabled,
    aiDrama: Boolean = com.lihuan.bili.data.Settings.aiDramaEnabled,
): List<String> {
    val list = ArrayList<String>(8)
    list.add("推荐")
    list.add("热门")
    if (bangumi) list.add("番剧")
    if (cinema) list.add("影视")
    if (live) list.add("直播")
    list.add("追更")
    // 旧「抖音」分区已移除，只保留「抖新」（抖新是独立浮层，不进这个列表）
    if (aiDrama) list.add("AI剧")
    return list
}

/** 首页现在有几个分区（MainShell 的 pager 页数要和它一致）。 */
fun homeSectionCount(): Int = homePagerLabels().size

/**
 * pager 里的分区顺序：只有顶部这排 chips 的分区（推荐/热门/番剧/影视/直播/追更）。
 *
 * AI剧 和 抖音 不占 pager 的页：用户要求「首页左右滑只切上面那排分区，抖音只能点底栏进」，
 * 所以它们改成跟抖音一样的整页浮层（AiRoute / DouyinRoute），左右滑再也滑不进去。
 */
fun homePagerLabels(): List<String> =
    homeTabLabels().filter { it != "AI剧" && it != "抖音" }

/** 「抖音」浮层开没开：底栏高亮、首页浮层都用它 */
object DouyinRoute {
    var open by androidx.compose.runtime.mutableStateOf(false)
}

/** 「AI剧」浮层开没开（同上，只从底栏进） */
object AiRoute {
    var open by androidx.compose.runtime.mutableStateOf(false)
}

@Composable
fun HomeHeader(
    pagerState: PagerState,
    glass: Backdrop,
    couiBackdrop: CouiBackdrop,
    /** 关掉底栏时：动态并进分区、搜索/我的挪到右上角 */
    showExtras: Boolean = false,
    /** 往下滑时把整块顶部（标题 + 分区栏）都收起来（设置里可关） */
    tabsHidden: Boolean = false,
    onOpenDynamic: () -> Unit = {},
    onOpenSearch: () -> Unit = {},
    onOpenMine: () -> Unit = {},
    /** 考古挖到的视频直接从顶栏进详情页 */
    onOpenVideo: (String, String) -> Unit = { _, _ -> },
    /** 盲盒抽到 UP 主卡：进他的空间 */
    onOpenUser: (Long, String, String) -> Unit = { _, _, _ -> },
) {
    val scope = rememberCoroutineScope()
    // ★ 25.49.18：点分区 chip 一律「直接落位」，不再走 280ms 位移动画。
    // 25.49.17 日志/截图的症状：关掉底栏后点「抖音」，屏幕被劈成左右两半
    // （左半边是上一页、右半边是抖音），左右滑过去却完全正常。
    // 原因就是 animateScrollToPage 在半路被打断（这一页一落地就会把外壳顶栏/底栏收掉，
    // 尺寸一变、加上抖音那页自己的竖向 pager 抢手势，位移动画就停在 0.5 页那儿），
    // pager 停在非整数偏移上，两页就并排露出来了。落位是瞬时的就没有「半路」可言，
    // 落完再核一次，非整数就钉回去
    fun jumpTo(i: Int) {
        scope.launch {
            pagerState.scrollToPage(i)
            kotlinx.coroutines.delay(150)
            if (pagerState.currentPage != i || pagerState.currentPageOffsetFraction != 0f) {
                pagerState.scrollToPage(i)
            }
        }
    }
    val ctx = LocalContext.current
    // 考古：沙漏点开 → 翻历史 → 底部卡片
    var digOpen by remember { mutableStateOf(false) }
    var digLoading by remember { mutableStateOf(false) }
    var digItem by remember { mutableStateOf<com.lihuan.bili.data.VideoItem?>(null) }
    fun digNext() {
        digLoading = true
        scope.launch {
            digItem = com.lihuan.bili.ui.home.Excavation.dig()
            digLoading = false
        }
    }

    // 盲盒三连：骰子点一下甩三张卡（视频 / UP 主 / 盲盒），挑一张进去
    var blindOpen by remember { mutableStateOf(false) }
    var trio by remember { mutableStateOf(BlindTrio()) }
    fun rollBlind() {
        val pool = HomeRandom.pool().filter { it.bvid.isNotBlank() }
        val next = rollTrio(pool)
        if (next.video == null) {
            android.widget.Toast.makeText(ctx, "先滑一屏加载几条，再抽", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        trio = next
        blindOpen = true
        // 三张卡甩出来的时候「叮」一声（设置里能单独关掉）
        BlindSound.play(ctx)
    }
    // 盲盒卡开箱：当场从这一屏里随机挑一条播
    fun openBlindNow() {
        val pick = pickRandomVideo(HomeRandom.pool())
        if (pick == null) {
            android.widget.Toast.makeText(ctx, "这一屏没内容可开，换一屏再试", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        onOpenVideo(pick.bvid, pick.cover)
    }
    // 骰子抽的是「当前分区」的内容：翻页时告诉它现在在哪个分区
    val pageNow = pagerState.currentPage
    LaunchedEffect(pageNow) {
        HomeRandom.setSection(homePagerLabels().getOrElse(pageNow) { "推荐" })
    }
    // 午夜模式：到点后首页顶栏下面挂一句提醒（整屏压暗在 AppRoot 里做）
    val nightNow = com.lihuan.bili.data.rememberNightActive()

    Column(Modifier.fillMaxWidth().background(AppColors.page)) {
        // 状态栏高度一直留着，收起时内容也不会钻到时间和信号下面
        Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
        // 午夜提示：整晚常驻在顶部，不跟着下滑收起；到了早上 6 点自己消失
        androidx.compose.animation.AnimatedVisibility(
            visible = nightNow.value,
            enter = androidx.compose.animation.fadeIn(
                androidx.compose.animation.core.tween(240)
            ),
            exit = androidx.compose.animation.fadeOut(
                androidx.compose.animation.core.tween(160)
            ),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText("🌙", style = AppText.normal(12f))
                Spacer(Modifier.width(7.dp))
                BasicText(
                    "夜深了，明天再看也行",
                    style = AppText.normal(11.5f).copy(
                        color = AppColors.primary.copy(alpha = 0.9f),
                        fontWeight = AppText.weight(FontWeight.Medium),
                    ),
                )
            }
        }
        // 往下滑时整块顶部一起收起来：标题、品牌标、右上角按钮、分区栏全不见
        androidx.compose.animation.AnimatedVisibility(
            visible = !tabsHidden,
            enter = androidx.compose.animation.expandVertically(
                animationSpec = androidx.compose.animation.core.tween(220)
            ) + androidx.compose.animation.fadeIn(
                animationSpec = androidx.compose.animation.core.tween(160)
            ),
            exit = androidx.compose.animation.shrinkVertically(
                animationSpec = androidx.compose.animation.core.tween(220)
            ) + androidx.compose.animation.fadeOut(
                animationSpec = androidx.compose.animation.core.tween(100)
            ),
        ) {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 15.dp, top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        "Cheers",
                        style = AppText.title(23f).copy(
                            fontWeight = AppText.weight(FontWeight.SemiBold),
                            color = AppColors.primary,
                            letterSpacing = (-0.4).sp,
                        ),
                    )
                    Spacer(Modifier.width(6.dp))
                    // 品牌标：透明底两只碰杯，跟着标题走，不额外占一行
                    HomeBrandLogo(23.dp)
                    Spacer(Modifier.weight(1f))
                    // 骰子：盲盒三连（三张卡里挑一张进去）；设置里关掉就不出现
                    if (com.lihuan.bili.data.Settings.blindOn) {
                        DiceButton {
                            com.lihuan.bili.ui.components.Haptics.tick()
                            rollBlind()
                        }
                        Spacer(Modifier.width(14.dp))
                    }
                    // 沙漏：考古。和骰子拉开一点距离，同样只放一个 emoji、不垫圆底
                    if (com.lihuan.bili.data.Settings.excavateOn) {
                        HourglassButton {
                            com.lihuan.bili.ui.components.Haptics.tick()
                            if (!com.lihuan.bili.data.Session.isLogin) {
                                android.widget.Toast.makeText(
                                    ctx,
                                    "登录后才能考古",
                                    android.widget.Toast.LENGTH_SHORT,
                                ).show()
                            } else {
                                digOpen = true
                                digNext()
                            }
                        }
                    }
                    if (showExtras) {
                        Spacer(Modifier.width(12.dp))
                        HeaderGlyph(onOpenSearch) {
                            com.lihuan.bili.ui.components.GlassSearchIcon(21.dp)
                        }
                        Spacer(Modifier.width(10.dp))
                        HeaderGlyph(onOpenMine) {
                            com.lihuan.bili.ui.components.GlassPersonIcon(21.dp)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                // 分区多到放不下（开了「隐藏底栏」就是四个）时能左右滑，不再被裁掉半个
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val rowMin = maxWidth
                    val tabScroll = rememberScrollState()
                    Row(
                        Modifier
                            .horizontalScroll(tabScroll)
                            .widthIn(min = rowMin)
                            .padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // chips 顺序：pager 分区按页序排，然后「动态」，
                        // 最后固定是「AI剧」「抖音」这两颗 —— 以后再加多少分区，
                        // 它们也永远压在最后两个，抖音最末
                        homePagerLabels().forEach { label ->
                            val pagerIndex = homePagerLabels().indexOf(label)
                            ChipTab(
                                selected = pagerState.currentPage == pagerIndex &&
                                    !AiRoute.open && !DouyinRoute.open && !Dy2Route.open,
                                onClick = { jumpTo(pagerIndex) },
                                label = label,
                                backdrop = couiBackdrop,
                            )
                        }
                        // 底栏关掉后，「动态」接在直播分区后面，和别的分区一样左右滑
                        if (showExtras) {
                            val dynamicIndex = homePagerLabels().size
                            ChipTab(
                                selected = pagerState.currentPage == dynamicIndex,
                                onClick = { jumpTo(dynamicIndex) },
                                label = "动态",
                                backdrop = couiBackdrop,
                            )
                        }
                        // 底栏关掉时：AI剧 是 pager 里最后一页；旧「抖音」已移除，只留「抖新」浮层
                        if (showExtras) {
                            val total = homePagerLabels().size
                            val aiPage = total + 1
                            if (com.lihuan.bili.data.Settings.aiDramaEnabled) {
                                ChipTab(
                                    selected = pagerState.currentPage == aiPage,
                                    onClick = { jumpTo(aiPage) },
                                    label = "AI剧",
                                    backdrop = couiBackdrop,
                                )
                            }
                            // ★ 25.63.23：抖新现在也是 pager 里真正的页（接在 AI剧 后面），
                            // 点 chip / 手指往左滑都能到；老抖音页已删
                            if (com.lihuan.bili.data.Settings.dy2Enabled) {
                                val dy2Page = total + 1 +
                                    (if (com.lihuan.bili.data.Settings.aiDramaEnabled) 1 else 0)
                                ChipTab(
                                    selected = pagerState.currentPage == dy2Page,
                                    onClick = {
                                        DouyinRoute.open = false
                                        AiRoute.open = false
                                        Dy2Route.open = false
                                        jumpTo(dy2Page)
                                    },
                                    label = "抖新",
                                    backdrop = couiBackdrop,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }

    if (digOpen) {
        ExcavateSheet(
            item = digItem,
            loading = digLoading,
            onOpen = { v ->
                digOpen = false
                onOpenVideo(v.bvid, v.cover)
            },
            onNext = { digNext() },
            onDismiss = { digOpen = false },
        )
    }

    if (blindOpen) {
        BlindBoxSheet(
            trio = trio,
            onOpenVideo = { v ->
                blindOpen = false
                onOpenVideo(v.bvid, v.cover)
            },
            onOpenUp = { v ->
                blindOpen = false
                onOpenUser(v.upMid, v.upName, v.upFace)
            },
            onOpenBlind = { openBlindNow() },
            onReroll = { rollBlind() },
            onDismiss = { blindOpen = false },
        )
    }
}

@Composable
private fun HomeBrandLogo(size: androidx.compose.ui.unit.Dp) {
    // 品牌标就是两只碰杯：透明底直接放，不带粉色底板、不切圆角
    Image(
        painter = androidx.compose.ui.res.painterResource(com.lihuan.bili.R.drawable.ic_brand_logo),
        contentDescription = null,
        modifier = Modifier.height(size),
        contentScale = androidx.compose.ui.layout.ContentScale.Fit,
    )
}

/** 顶栏骰子：只放一个彩色 🎲，不加圆底、不加白边 */
@Composable
private fun DiceButton(onClick: () -> Unit) {
    Box(
        Modifier
            .size(34.dp)
            .clickable(interactionSource = androidx.compose.foundation.interaction.MutableInteractionSource(), indication = null) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            "🎲",
            style = AppText.normal(19f).copy(
                lineHeight = 19.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            ),
        )
    }
}

/** 顶栏沙漏：只放一个 emoji，和骰子同一套样式，不垫白圆底 */
@Composable
private fun HourglassButton(onClick: () -> Unit) {
    Box(
        Modifier
            .size(34.dp)
            .clickable(interactionSource = androidx.compose.foundation.interaction.MutableInteractionSource(), indication = null) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            "⏳",
            style = AppText.normal(19f).copy(
                lineHeight = 19.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            ),
        )
    }
}

@Composable
private fun HeaderGlyph(onClick: () -> Unit, content: @Composable () -> Unit) {
    // 不垫白圆底：里面就是那只彩色玻璃图标，点区按 34dp 给足
    Box(
        Modifier
            .size(34.dp)
            .clickable(
                interactionSource = androidx.compose.foundation.interaction.MutableInteractionSource(),
                indication = null,
            ) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@Composable
fun SectionHeader(
    title: String,
    onSearch: (() -> Unit)? = null,
    /** 和首页头部对齐的最低高度：底栏关掉时「我的」是从首页标题栏右上角点进来的，
     *  两边头部差一整行（首页有分区栏、这里没有），高度一变下面的内容会整块跳一下，看着像闪 */
    minHeight: androidx.compose.ui.unit.Dp = 0.dp,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .let { if (minHeight > 0.dp) it.heightIn(min = minHeight) else it }
            .background(AppColors.page)
            .statusBarsPadding(),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 18.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                title,
                style = AppText.title(23f).copy(
                    fontWeight = AppText.weight(FontWeight.SemiBold),
                    color = AppColors.primary,
                    letterSpacing = (-0.4).sp,
                ),
            )
            if (onSearch != null) {
                Spacer(Modifier.weight(1f))
                HeaderGlyph(onSearch) {
                    com.lihuan.bili.ui.components.GlassSearchIcon(21.dp)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
fun HomePage(
    pagerState: PagerState,
    padding: PaddingValues,
    homeReset: Int = 0,
    glass: Backdrop,
    onOpenVideo: (String, String) -> Unit,
    onOpenPortrait: (com.lihuan.bili.data.VideoItem) -> Unit = {},
    onOpenLive: (Long, String) -> Unit,
    onOpenLiveFollows: () -> Unit = {},
    /** 直播分区栏右侧四宫格：进「全部标签」页 */
    onOpenLiveTags: () -> Unit = {},
    /** 底栏关掉：动态作为第 4 个分区插进来，能跟直播/推荐一样左右滑 */
    dynamicEmbedded: Boolean = false,
    dynamicReset: Int = 0,
    onOpenUser: (Long, String, String) -> Unit = { _, _, _ -> },
    onOpenWeb: (String, String) -> Unit = { _, _ -> },
    onOpenDynamic: (com.lihuan.bili.data.DynamicEntry) -> Unit = {},
    /** 动态正文里点 #话题#：按关键词搜 */
    onOpenTag: (String) -> Unit = {},
    /** 追更分区未登录时的「去登录」入口 */
    onOpenLogin: () -> Unit = {},
    /** 番剧 / 影视分区点一季作品：进详情页选集播放 */
    onOpenPgc: (Long, String) -> Unit = { _, _ -> },
    //** 番剧 / 影视排行榜入口 */
    onOpenPgcRank: (String) -> Unit = {},
    /** 上报「分区栏该不该收起」：列表往下滑就收起，往上滑再放出来 */
    onTabsHiddenChange: (Boolean) -> Unit = {},
    /** 停在抖音分区时把 App 头部 + 底栏收掉（全屏刷） */
    onDouyinActiveChange: (Boolean) -> Unit = {},
) {
    // 分区页里的每个 LazyList 的滚动都会先经过这里：往下滑累计超过一小段就收，
    // 往上滑再放出来（和官方那种"滚一下就把分区栏让出来"一致）
    val hideThreshold = with(androidx.compose.ui.platform.LocalDensity.current) { 22.dp.toPx() }
    // ★ 25.49.20：用户那句「轻轻滑动的时候，上方那个头一直在跳动」，
    // 老逻辑有两处必然抖：
    // ① 放出来是「一像素就放」：`dy > 0.5f` 直接把 acc 清零并立刻展开。轻滑时手指
    //    一上一下、手指抬起前一帧的反向增量、列表到底的回弹，都会产生零点几像素的
    //    反向位移 —— 每来一次头部就整块展开，紧接着又一次收起，来回就是"跳"。
    // ② 收/放之间没有冷却。展开/收起是 220ms 的 shrinkVertically/expandVertically，
    //    动画期间外层量到的头部高度一直在变，页面留白跟着变，这段窗口里再吃进
    //    一两个反向增量，动画就被打断反向播，看起来就是在抽搐。
    // 现在：收起要累计 22dp（不变），放出要累计 44dp；两个方向各自记账、反向只清零
    // 不直接触发；每次切换后静默 380ms（> 220ms 动画），抖动期一律不认。
    val showThreshold = with(androidx.compose.ui.platform.LocalDensity.current) { 44.dp.toPx() }
    val tabScrollConn = remember(hideThreshold, showThreshold) {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            private var accHide = 0f
            private var accShow = 0f
            private var lastToggleAt = 0L
            override fun onPreScroll(
                available: androidx.compose.ui.geometry.Offset,
                source: androidx.compose.ui.input.nestedscroll.NestedScrollSource,
            ): androidx.compose.ui.geometry.Offset {
                if (!com.lihuan.bili.data.Settings.tabsAutoHide) {
                    accHide = 0f
                    accShow = 0f
                    return androidx.compose.ui.geometry.Offset.Zero
                }
                val now = android.os.SystemClock.elapsedRealtime()
                if (now - lastToggleAt < 380L) {
                    accHide = 0f
                    accShow = 0f
                    return androidx.compose.ui.geometry.Offset.Zero
                }
                val dy = available.y
                // 小于 1px 的增量当噪声直接丢掉：手指按着不动时的坐标系抖动就这个量级
                when {
                    dy < -1f -> {
                        accHide += -dy
                        accShow = 0f
                        if (accHide > hideThreshold) {
                            accHide = 0f
                            lastToggleAt = now
                            onTabsHiddenChange(true)
                        }
                    }
                    dy > 1f -> {
                        accShow += dy
                        accHide = 0f
                        if (accShow > showThreshold) {
                            accShow = 0f
                            lastToggleAt = now
                            onTabsHiddenChange(false)
                        }
                    }
                }
                return androidx.compose.ui.geometry.Offset.Zero
            }
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .nestedScroll(tabScrollConn)
    ) {
        // 常驻的签名页 + 预取。放最前面（最底层），1dp，看不见也点不到
        DouyinBridge()
        val sections = homePagerLabels()
        androidx.compose.runtime.LaunchedEffect(sections.size) {
            // 关掉某个分区后页数变少：停在最后一页之后的会越界，退回到现在的最后一页
            val last = (sections.size - 1).coerceAtLeast(0)
            if (pagerState.currentPage > last) pagerState.scrollToPage(last)
        }
        // AI剧 / 抖音 不再占 pager 的页：只有底部导航那两格能把它们拉起来，
        // 左右滑只在上面的分区之间走（用户要求）。所以这里不需要再看 currentPage 开关浮层
        val dyScope = rememberCoroutineScope()
        // 退出浮层：只把浮层摘掉，pager 原地不动（它本来就不在这些页里）
        val closeDouyin: () -> Unit = { DouyinRoute.open = false }
        val closeAi: () -> Unit = { AiRoute.open = false }
        // 左右滑到新一分区时给一下轻反馈，切换不静悄悄
        var lastSettled by remember { mutableIntStateOf(pagerState.settledPage) }
        LaunchedEffect(pagerState) {
            snapshotFlow { pagerState.settledPage }.collect { page ->
                if (page != lastSettled) {
                    lastSettled = page
                    // 换分区等于换了列表，分区栏先放出来
                    onTabsHiddenChange(false)
                    com.lihuan.bili.ui.components.Haptics.tick()
                }
            }
        }
        HorizontalPager(
            state = pagerState,
            // 相邻分区全保活：=2，跨两页来回切时中间那页不被销毁，切回来不用重拉数据
            // 放到 3（抖音页常驻在后台预热）实测反而把启动拖重了：一进去就四页一起组合，
            // 首页首屏要等它们，抖音那颗按钮点下去也一直转不出来 —— 退回 2
            // 相邻分区保活=2：点 chip 是「直接落位」不走动画，落位那一帧目标页必须已经有内容，
            // 否则先看到它的空态/加载态，就是用户说的「进 AI剧 闪一下」。保活 2 让左右邻居
            // 一直活着（推荐↔AI剧 隔着抖音那页也够用），落位过去直接就是列表
            beyondViewportPageCount = 2,
            modifier = Modifier.fillMaxSize(),
            pageSpacing = 0.dp,
        ) { page ->
            val sections = homePagerLabels()
            val dynamicIndex = if (dynamicEmbedded) sections.size else -1
            val aiIndex = if (dynamicEmbedded && com.lihuan.bili.data.Settings.aiDramaEnabled)
                sections.size + 1 else -1
            // ★ 25.63.23：最后一页是老抖音 → 换成「抖新」（老抖音分区整个删掉）
            val dy2Index = if (dynamicEmbedded && com.lihuan.bili.data.Settings.dy2Enabled)
                sections.size + 1 + (if (com.lihuan.bili.data.Settings.aiDramaEnabled) 1 else 0) else -1
            val tab = sections.getOrNull(page)
            // 每一页自己铺一层不透明底：分区之间滑动、点 chip 落位的那一两帧里，
            // 目标页哪怕还没画完，露出来的也是页面色，而不是黑底或透明
            androidx.compose.foundation.layout.Box(
                Modifier
                    .fillMaxSize()
                    .background(if (tab == "抖音") Color.Black else AppColors.page),
            ) {
            when {
                page == dynamicIndex -> com.lihuan.bili.ui.dynamic.DynamicPage(
                    padding = padding,
                    reset = dynamicReset,
                    embedded = true,
                    onOpenVideo = onOpenVideo,
                    onOpenPortrait = onOpenPortrait,
                    onOpenUser = onOpenUser,
                    onOpenLive = onOpenLive,
                    onOpenLiveFollows = onOpenLiveFollows,
                    onOpenWeb = onOpenWeb,
                    onOpenDynamic = onOpenDynamic,
                    onOpenTag = onOpenTag,
                )
                tab == "推荐" -> RecommendFeed(padding, homeReset, onOpenVideo, onOpenPortrait, onOpenUser)
                tab == "热门" -> PopularFeed(padding, homeReset, onOpenVideo)
                // AI剧 已改成整页浮层（AiRoute），不再占 pager 的页
                // 抖音同理：整页浮层（DouyinRoute），播放器不挂在 pager 页里
                tab == "番剧" -> PgcFeed(
                    kind = "番剧",
                    padding = padding,
                    homeReset = homeReset,
                    onOpenPgc = onOpenPgc,
                    onOpenRank = onOpenPgcRank,
                )
                tab == "影视" -> PgcFeed(
                    kind = "影视",
                    padding = padding,
                    homeReset = homeReset,
                    onOpenPgc = onOpenPgc,
                    onOpenRank = onOpenPgcRank,
                )
                tab == "直播" -> LiveRecommendFeed(padding, homeReset, onOpenLive, onOpenLiveFollows, onOpenLiveTags)
                tab == "追更" -> FollowRadarFeed(
                    padding = padding,
                    homeReset = homeReset,
                    onOpenVideo = onOpenVideo,
                    onOpenUser = onOpenUser,
                    onOpenLogin = onOpenLogin,
                )
                // 底栏关掉时，AI剧 / 抖音 也是 pager 里真正的页：手指能滑到位，
                // 不再是「只能点 chip 拉浮层」
                page == aiIndex -> {
                    val density = androidx.compose.ui.platform.LocalDensity.current
                    val aiScope = rememberCoroutineScope()
                    val statusTop = with(density) {
                        androidx.compose.foundation.layout.WindowInsets.statusBars.getTop(density).toDp()
                    }
                    AiDramaFeed(
                        padding = PaddingValues(
                            top = statusTop,
                            bottom = padding.calculateBottomPadding(),
                        ),
                        homeReset = homeReset,
                        onOpenVideo = onOpenVideo,
                        onOpenUser = onOpenUser,
                        // ★ 25.08：试用窗点「返回」—— 退到前一个分区（推荐），别把 B 站困在门口
                        onLeave = { aiScope.launch { pagerState.scrollToPage((page - 1).coerceAtLeast(0)) } },
                    )
                }
                page == dy2Index -> {
                    val dyScope = rememberCoroutineScope()
                    val dyCtx = androidx.compose.ui.platform.LocalContext.current
                    val dyDensity = androidx.compose.ui.platform.LocalDensity.current
                    val dyStatusTop = with(dyDensity) {
                        androidx.compose.foundation.layout.WindowInsets.statusBars.getTop(dyDensity).toDp()
                    }
                    // ★ 25.63.30：抖新也有捐赠墙/试用窗了；墙开着时不算全屏，让外壳栏露出来
                    var dy2Locked by remember {
                        mutableStateOf(
                            com.lihuan.bili.data.PayGate.gate(dyCtx) !=
                                com.lihuan.bili.data.PayGate.Gate.OPEN,
                        )
                    }
                    // 只有真的停在这一页才组合播放器，避免滑过去的途中在隔壁页出声
                    if (pagerState.settledPage == page) {
                        androidx.compose.runtime.LaunchedEffect(dy2Locked) {
                            onDouyinActiveChange(!dy2Locked)
                        }
                        androidx.compose.runtime.DisposableEffect(Unit) {
                            onDispose { onDouyinActiveChange(false) }
                        }
                        Dy2Feed(
                            // 退出（左上返回）回到前一页 —— 也就是 AI剧，不是一路退回推荐
                            onExit = { dyScope.launch { pagerState.scrollToPage((page - 1).coerceAtLeast(0)) } },
                            padding = PaddingValues(
                                top = dyStatusTop,
                                bottom = padding.calculateBottomPadding(),
                            ),
                            onGateChange = { dy2Locked = it },
                        )
                    } else {
                        Box(Modifier.fillMaxSize().background(Color.Black))
                    }
                }
            }
            }
        }

        // ── 抖新浮层（25.50） ──────────────────────────────────────────────────
        // 和旧抖音分区完全独立：自己的取数页、自己的播放器、自己的互动。
        // 底栏那颗「抖新」进来，返回键 / 底栏切走就摘掉。
        if (com.lihuan.bili.data.Settings.dy2Enabled && Dy2Route.open) {
            // ★ 返回只交给 Dy2Feed 内部那一个 BackHandler 逐级处理（评论→我的→…→onExit）。
            //   以前这里再挂一个 enabled=true 的，两个一起响应，一次返回直接把整个浮层关掉，
            //   所以「没有一层一层退」。删掉它，层级就对了。
            val dyCtx = androidx.compose.ui.platform.LocalContext.current
            // 墙开着 = 不是「抖音全屏」：顶栏/底栏露出来（和 AI剧/老抖音的墙一致）。
            // 初值同步问一次，避免第一帧先收栏、下一帧又放出来。
            var dy2Locked by remember {
                mutableStateOf(
                    com.lihuan.bili.data.PayGate.gate(dyCtx) !=
                        com.lihuan.bili.data.PayGate.Gate.OPEN,
                )
            }
            androidx.compose.runtime.LaunchedEffect(dy2Locked) {
                onDouyinActiveChange(!dy2Locked)
            }
            androidx.compose.runtime.DisposableEffect(Unit) {
                onDispose { onDouyinActiveChange(false) }
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    // ★ 吞掉点击/手势，别穿透到底下的 B 站分区（和老抖音浮层一个写法）。
                    .clickable(
                        interactionSource = androidx.compose.foundation.interaction.MutableInteractionSource(),
                        indication = null,
                    ) { },
            ) {
                Dy2Feed(
                    onExit = { Dy2Route.open = false },
                    padding = padding,
                    onGateChange = { dy2Locked = it },
                )
            }
        }

        // ★ 25.63.23：旧「抖音」分区整个删掉了（底栏早就没有入口，只剩隐藏的滑页残留），
        // 底栏隐藏时的最后一页已经换成「抖新」，这里不再渲染老抖音浮层。

        // ── AI剧浮层 ───────────────────────────────────────────────────────────
        // 同上：底栏那一格进来，返回键/底栏切走就摘掉。
        // 它从屏幕最顶上画（外面没给它留首页那套头部的位置）：自己只让出状态栏和底栏
        if (com.lihuan.bili.data.Settings.aiDramaEnabled && AiRoute.open) {
            val density = androidx.compose.ui.platform.LocalDensity.current
            val statusTop = with(density) {
                androidx.compose.foundation.layout.WindowInsets.statusBars
                    .getTop(density).toDp()
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(AppColors.page),
            ) {
                androidx.activity.compose.BackHandler(enabled = true) { closeAi() }
                AiDramaFeed(
                    padding = PaddingValues(
                        top = statusTop,
                        bottom = padding.calculateBottomPadding(),
                    ),
                    homeReset = homeReset,
                    onOpenVideo = onOpenVideo,
                    onOpenUser = onOpenUser,
                    // ★ 25.08：试用窗「返回」= 直接摘掉浮层，回 B 站原来那一屏
                    onLeave = closeAi,
                )
            }
        }
    }
}

/**
 * 首页常驻的抖音签名页（1dp，看不见）：跑签名脚本、拿 cookie、顺便预取一页推荐流。
 *
 * 抖音浮层不打开的时候它也在，所以「滑进去 → 立刻出视频」才做得到：
 * 落位那一刻手里已经有一页流了，不用再等接口。每次退出抖音之后会重新预取一页，
 * 保证下次进来是新的一批。
 */
@Composable
private fun DouyinBridge() {
    if (!com.lihuan.bili.data.Settings.douyinEnabled && !com.lihuan.bili.data.Settings.dy2Enabled) return
    // ★ 25.02：App 退到后台就把两只隐藏页一起摁住。
    // 以前只在「退出抖音分区」的时候暂停，可用户是直接按 Home / 切去别的 App ——
    // 那会儿分区还开着，隐藏页的定时器、抖音网页版自己的心跳和「猜你喜欢」预取
    // 全在后台跑，流量和电量就是这么没的。回前台再放开。
    val dyOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(dyOwner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            when (e) {
                androidx.lifecycle.Lifecycle.Event.ON_START -> {
                    DyApp.fg = true
                    runCatching {
                        com.lihuan.bili.data.DouyinSign.pubWeb?.let {
                            it.onResume()
                            it.resumeTimers()
                        }
                    }
                }
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> {
                    DyApp.fg = false
                    runCatching {
                        com.lihuan.bili.data.DouyinSign.pubWeb?.let {
                            it.onPause()
                            it.pauseTimers()
                        }
                        DouyinCache.web?.let {
                            it.onPause()
                            it.pauseTimers()
                        }
                    }
                }
                else -> {}
            }
        }
        dyOwner.lifecycle.addObserver(obs)
        onDispose { dyOwner.lifecycle.removeObserver(obs) }
    }
    androidx.compose.ui.viewinterop.AndroidView(
        factory = { c ->
            val v = DouyinCache.web?.also {
                (it.parent as? android.view.ViewGroup)?.removeView(it)
            } ?: com.lihuan.bili.data.DouyinSign.create(c, onReady = { DouyinWarm.pull() })
                .also { DouyinCache.web = it }
            // 页面里的按钮点了要能真的落到节点上：这只 WebView 不许抢触摸
            v.isClickable = false
            // ★ 24.64：允许拿焦点 —— 24.63 日志「IME先试=false」就是不可聚焦的 WebView
            // 给不出 InputConnection，输入法上屏那条路走不通。挪在窗口外，抢焦点不影响触摸
            v.isFocusable = true
            v.isFocusableInTouchMode = true
            v
        },
        // 24.41 之前这里是 Modifier.size(1.dp)：整块页面只有 1 个像素宽。
        // 抖音网页是给 1280 宽写的，1 像素视口下：
        //   · elementFromPoint / getBoundingClientRect 全算不出坐标 → 点「展开 N 条回复」、
        //     点收藏按钮统统点了个空（楼中楼、收藏一直是空的根子就在这）
        //   · 评论列表那种虚拟滚动根本不会把后面的评论渲染出来
        //   · 页面里的风控 SDK 也拿不到正常的 window 尺寸去初始化
        // 所以现在给它一个真实屏幕大小的视口，再整块挪到窗口外：
        // 布局是真的、DOM 坐标是真的，但一个像素都不显示，也不会遮挡/抢任何触摸。
        //
        // ★ 25.49.61：**「真实屏幕大小」就是这几年所有抖音问题的总根**。
        // 这台机器是 1440 物理像素 / 2 倍屏 = 720 CSS px —— 抖音看到 720 宽，
        // 判成平板/移动端，发的是移动版壳子；而 UA 是桌面 Chrome，两边指纹对不上，
        // 于是连它自己发的请求都被判 Sign Invalid（57/59 版日志里那些 403 就是这句话）。
        // 在桌面 Chromium 上把宽度放到 1440 之后实测：页面内 fetch 一条不带任何签名参数的
        // aweme/post，直接回 200 + 1.88MB 的 aweme_list —— 签名它自己会补，我们根本不用管。
        // 所以这里不再 fillMaxSize，而是给真正的桌面宽度（1280 x 760 dp）。
        modifier = Modifier
            .requiredSize(1280.dp, 760.dp)
            .graphicsLayer { translationX = -100_000f },
    )
    // ★ 24.49：发评论专用第二只页。楼中楼握着第一只翻屏点击时，发评论以前只能干等
    // （日志「页面发评论 跳过：签名页等锁 20s 没拿到」），而且它一导航就把楼中楼打断。
    // 两只页同样铺满真实视口再挪出窗口，cookie 共用，互不抢锁。
    androidx.compose.runtime.key(com.lihuan.bili.data.DouyinSign.pubGen) {
        androidx.compose.ui.viewinterop.AndroidView(
            factory = { c ->
                val v = com.lihuan.bili.data.DouyinSign.pubWeb?.also {
                    (it.parent as? android.view.ViewGroup)?.removeView(it)
                } ?: com.lihuan.bili.data.DouyinSign.create(c).also {
                    com.lihuan.bili.data.DouyinSign.pubWeb = it
                }
                v.isClickable = false
                // ★ 24.64：同第一只页，允许聚焦才能给输入法 InputConnection
                v.isFocusable = true
                v.isFocusableInTouchMode = true
                v
            },
            modifier = Modifier
                .requiredSize(1280.dp, 760.dp)
                .graphicsLayer { translationX = -100_000f },
        )
    }
    // 退出抖音之后过一会儿再预取一页：下次滑进来直接是新视频，
    // 而不是又吃上一批（也不会再看见「正在刷抖音…」）
    LaunchedEffect(Unit) {
        snapshotFlow { DouyinRoute.open }.collect { open ->
            if (!open) {
                kotlinx.coroutines.delay(700)
                DouyinWarm.pull()
            }
        }
    }
}

/** 抖音整屏浮层：自己管捐赠墙、播放状态和退出 */
@Composable
private fun DouyinOverlay(
    padding: PaddingValues,
    homeReset: Int,
    onActiveChange: (Boolean) -> Unit,
    onClose: () -> Unit,
    onCloseHome: () -> Unit = onClose,
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // 墙开着 = 不是「抖音全屏」：头部 Cheers + chips 和底栏都要露出来（和 AI剧 的墙一样）。
    // 初值同步问一次 PayGate，避免第一帧先收栏、下一帧又放出来
    var gateOpen by androidx.compose.runtime.remember {
        // ★ 25.08：门口三态里只有 OPEN 才算「全屏」，弹试用窗和捐赠墙都要把栏露出来
        androidx.compose.runtime.mutableStateOf(
            com.lihuan.bili.data.PayGate.gate(ctx) != com.lihuan.bili.data.PayGate.Gate.OPEN,
        )
    }
    androidx.compose.runtime.SideEffect { onActiveChange(!gateOpen) }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { onActiveChange(false) }
    }
    // 墙开着时 DouyinFeed 自己的返回处理是 disabled（它按 active 开关），
    // 这里兜一层：返回＝退出抖音浮层（并把 pager 挪出那一页）。里面的评论面板等会先接管
    androidx.activity.compose.BackHandler(enabled = true) {
        onClose()
    }
    androidx.compose.foundation.layout.Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            // 抖音里左右滑不再切分区（下面就是分区 pager，得把手势吃掉）
            .clickable(
                interactionSource = androidx.compose.foundation.interaction.MutableInteractionSource(),
                indication = null,
            ) { },
    ) {
        DouyinFeed(
            padding = padding,
            homeReset = homeReset,
            active = !gateOpen,
            onGateChange = { gateOpen = it },
            onExit = { onClose() },
            onExitHome = { onCloseHome() },
        )
    }
}
