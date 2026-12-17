package com.lihuan.bili.ui.shell

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.navigation.CouiNavigationItem
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import com.lihuan.bili.data.GlassTier
import com.lihuan.bili.data.Settings
import com.lihuan.bili.ui.components.AppIcon
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private val BarHeight = 58.dp
private val BarMargin = 24.dp
private val BarShape = RoundedCornerShape(29.dp)
private val IconTop = 10.dp
private val LabelBottom = 8.dp
// ★ 25.63.70：气泡高度从 50dp 收到 42dp，宽度也不再「贴着格子的宽减 8」。
//   右下角小球出现时底栏让出 58dp，每格从 62dp 缩到 48dp，旧算法算出来是
//   40×50 的竖椭圆 —— 这就是用户说的「底栏被挤成一块、气泡变椭圆」。
//   现在宽度夹在 44..54、高度固定 42，任何宽度下都是标准的横向胶囊，不会竖起来。
private val BubbleHeight = 42.dp

/** 速度 → 果冻形变的换算，1 格/秒 ≈ 0.06 */
private const val JellyScale = 0.06f

/**
 * 手机底栏：整条浮在页面之上（左右留边、圆角胶囊、带投影），选中格子里那颗气泡跟着点走。
 *
 * 手感照酷安那只底栏：按下去整条会轻轻沉一下（缩一点、往下压），松手再弹回来；
 * 选中格里的气泡跟着换格，换到的那一格自己鼓一下，但不冲出条的边。
 * 点、按、左右拖都在这一层收：横向挪过阈值就成拖动，气泡跟手走，松手落最近一格。
 */
@Composable
fun BubbleNavBar(
    items: List<CouiNavigationItem>,
    selectedIndex: Int,
    backdrop: Backdrop?,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    /** 右下角小球出现时让出来的宽度，条会自己收短，跟球并排在同一行 */
    endInset: Dp = 0.dp,
) {
    if (items.isEmpty()) return
    val dark = AppColors.isDark
    val index = selectedIndex.coerceIn(0, items.lastIndex)
    // ★ 25.63.99：设置里关掉「液态玻璃效果」＝传统整条底栏（通栏实底 + 图标 + 文字），
    //   不再显示悬浮胶囊和气泡；打开才走下面这套玻璃胶囊。
    if (!Settings.glass) {
        ClassicNavBar(items, index, onSelect, modifier)
        return
    }
    val safeEndInset = endInset.coerceAtLeast(0.dp)
    val glassOn = !GlassTier.weak && backdrop != null
    val lastIndex = items.lastIndex
    val curIndex by rememberUpdatedState(index)

    // 气泡所在的格（可以停在两格之间）
    val pos = remember { Animatable(index.toFloat()) }
    // 拖动时手指偏出去的距离（单位是格），松手后还给 pos
    var dragFrac by remember { mutableFloatStateOf(0f) }
    // 松手瞬间先把气泡钉在手指松开的位置，再由弹簧接管，避免回跳一帧
    var pendingSnap by remember { mutableStateOf<Float?>(null) }
    // 落格时气泡自己鼓一下：1 → 0
    val pop = remember { Animatable(0f) }
    // 按住时再叠一层，按住不放气泡一直鼓着
    val press = remember { Animatable(0f) }
    // 整条底栏被按住的「沉一下」：1 = 按到底，松手用弹簧带一点回弹回到 0
    val squash = remember { Animatable(0f) }
    var pressedIndex by remember { mutableIntStateOf(-1) }
    // 果冻：-0.35..0.35，正负只表示方向，形变按绝对值来
    var jelly by remember { mutableFloatStateOf(0f) }
    // 正在拖：这期间不让外部选中变化把气泡拽走
    var dragActive by remember { mutableStateOf(false) }
    // 落格的一次性信号：哪怕选的还是同一格（比如拖到「搜索」），也要重跑一次回弹
    var settleTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(index, settleTick) {
        if (dragActive) return@LaunchedEffect
        val snap = pendingSnap
        if (snap != null) {
            pendingSnap = null
            pos.snapTo(snap)
            dragFrac = 0f
        }
        launch {
            pop.snapTo(1f)
            pop.animateTo(0f, spring(dampingRatio = 0.5f, stiffness = 220f))
        }
        pos.animateTo(
            targetValue = index.toFloat(),
            animationSpec = spring(dampingRatio = 0.5f, stiffness = 480f),
        ) {
            jelly = (velocity * JellyScale).coerceIn(-0.35f, 0.35f)
        }
        jelly = 0f
    }
    LaunchedEffect(pressedIndex) {
        if (pressedIndex >= 0) {
            // 手指按下这一帧就整条沉下去（snap 立即生效），
            // 千万别排在 press 的 70ms 动画后面：那样手指早就点完了栏才开始动
            squash.snapTo(1f)
            launch { press.animateTo(1f, tween(70)) }
        } else {
            launch { press.animateTo(0f, spring(dampingRatio = 0.6f, stiffness = 380f)) }
            // 松手只负责弹回来：阻尼压得低，会过冲一点点，像被踩了一下又弹起
            squash.animateTo(
                targetValue = 0f,
                animationSpec = spring(dampingRatio = 0.30f, stiffness = 150f),
            )
        }
    }

    /**
     * 松手落格：挪过半格直接落到那一格；挪得不多但甩得快，也认方向走一格；
     * 都不满足就是原格弹回。落完一定重跑一次动画，气泡不会卡在两格之间。
     */
    fun settle() {
        val base = curIndex
        val raw = (pos.value + dragFrac).coerceIn(0f, lastIndex.toFloat())
        val moved = raw - base
        val fling = jelly / JellyScale
        val dir = if (moved >= 0f) 1 else -1
        val target = when {
            abs(moved) >= 0.5f -> raw.roundToInt().coerceIn(0, lastIndex)
            abs(moved) >= 0.10f &&
                abs(fling) > 1.0f &&
                (if (fling > 0f) 1 else -1) == dir ->
                (base + dir).coerceIn(0, lastIndex)
            else -> base
        }
        dragActive = false
        pendingSnap = raw
        jelly = 0f
        settleTick++
        if (target != base) onSelect(target)
    }

    // 液态玻璃那一档只在真有快照源时才用；页面区撤掉快照层之后，它采到的是一块纯色，
    // 模糊等于没做 —— 所以这层底要自己扛住「看得清」，不再靠 40% 白硬撑
    val panelColor = if (dark) Color(0xE61A1A1C) else Color(0xE6FFFFFF)
    // 实心底：乳白 / 深灰压到接近不透明。之前 0xB8（72%）压在最花的封面上，
    // 字和图标直接和底下的封面糊在一起，就是「底栏太透明」。留一点点透（91%）保住通透感
    val solidPanel = if (dark) Color(0xE81B1B1F) else Color(0xE8F4F6FA)

    Box(
        modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = BarMargin, end = BarMargin + safeEndInset, bottom = BarMargin),
    ) {
        // 整条（底板 + 气泡 + 图标）一起受「沉一下」影响，按的时候才有整块动的手感
        Box(
            Modifier
                .fillMaxWidth()
                .height(BarHeight)
                .graphicsLayer {
                    val s = squash.value
                    // 按下：横向缩 3.6%、纵向缩 3%、整体往下压 3.2dp；松手过冲时反过来微微浮起
                    scaleX = 1f - 0.036f * s
                    scaleY = 1f - 0.030f * s
                    translationY = 3.2.dp.toPx() * s
                },
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .shadow(
                        elevation = 12.dp,
                        shape = BarShape,
                        clip = false,
                        ambientColor = Color.Black.copy(alpha = if (dark) 0.5f else 0.16f),
                        spotColor = Color.Black.copy(alpha = if (dark) 0.6f else 0.2f),
                    )
                    .clip(BarShape)
                    .then(
                        if (glassOn) {
                            // ★ 25.63.106：照 Kyant0/AndroidLiquidGlass 示例的 LiquidBottomTabs 重做底栏：
                            //   1) 整条底板：薄模糊(8dp) + 强折射(lens) + 色散 + 顶部镜面高光，表面只留 35% 色，别再把折射盖死；
                            //   2) 选中指示器不再是纯色圆点，而是真正的「玻璃透镜胶囊」——把图标层录进
                            //      tabsBackdrop 再和底板背景叠加，通过透镜时图标会被折射/放大并带色散边，
                            //      按住/拖动时透镜变厚、高光和阴影一起浮现，和官方示例一致。
                            val squeeze = (press.value * 10f).roundToInt() / 10f
                            Modifier.drawBackdrop(
                                backdrop = backdrop!!,
                                shape = { BarShape },
                                effects = {
                                    vibrancy()
                                    // 官方示例用的是 8dp：再大就把下面的界面糊成死灰，折射才是液态玻璃的主角
                                    blur(8.dp.toPx())
                                    if (android.os.Build.VERSION.SDK_INT >= 33) {
                                        lens(
                                            refractionHeight = 24.dp.toPx(),
                                            refractionAmount = (22f + 10f * squeeze).dp.toPx(),
                                            depthEffect = true,
                                            chromaticAberration = true,
                                        )
                                    }
                                },
                                // 方向性镜面高光（默认样式带角度渐变），比纯白描边更像玻璃受光
                                highlight = { Highlight.Default.copy(alpha = 0.82f) },
                                innerShadow = {
                                    InnerShadow(
                                        radius = 10.dp,
                                        offset = DpOffset(0.dp, 4.dp),
                                        alpha = 0.32f,
                                    )
                                },
                                // ★ 25.63.108：整条底栏表面色提升到 85% 不透明（原 35%），
                                //   下面的封面和标题不再透上来抢字，同时保留模糊 / 折射 / 透镜高光
                                onDrawSurface = {
                                    drawRect(if (dark) Color(0xD91A1A1E) else Color(0xD9FFFFFF))
                                },
                            )
                        } else {
                            Modifier.background(solidPanel)
                        }
                    )
                    // 玻璃边缘的一圈亮边：有这道反光才不是一块半透明灰板
                    .border(
                        width = 1.dp,
                        // ★ 25.63.88：亮边收细收淡 —— 折射和 innerShadow 已给了边缘体积，再加粗白边就成了描边贴纸
                        color = if (dark) Color.White.copy(0.12f) else Color.White.copy(0.42f),
                        shape = BarShape,
                    ),
            ) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val tabWidth = maxWidth / items.size
                    val tabPx = with(LocalDensity.current) { tabWidth.toPx() }
                    // ★ 25.63.106：选中指示器从「实心蓝圆点」换成真正的液态玻璃胶囊：
                    //   宽度按格子铺开、高 46dp；胶囊里折射的是下面录进 tabsBackdrop 的图标层。
                    val bubbleW = (tabWidth - 6.dp).coerceAtLeast(30.dp)
                    val bubbleH = 46.dp
                    val bubbleInset = (tabWidth - bubbleW) / 2
                    val bubbleShape = RoundedCornerShape(bubbleH / 2)
                    val tabsBackdrop = rememberLayerBackdrop()
                    val accentColor = AppColors.accent

                    // 图标 + 文字，等分格子；点、按、左右拖全在这一层收手势
                    Row(
                        Modifier
                            .fillMaxSize()
                            .pointerInput(tabPx, items.size) {
                                val slop = viewConfiguration.touchSlop
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val startX = down.position.x
                                    val startIndex = (startX / tabPx).toInt().coerceIn(0, lastIndex)
                                    pressedIndex = startIndex
                                    var dragging = false
                                    var total = 0f
                                    var lastX = startX
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change =
                                            event.changes.firstOrNull { it.id == down.id } ?: break
                                        if (!change.pressed) {
                                            // 抬手：没拖就是点，拖了就落格
                                            if (dragging) {
                                                settle()
                                            } else {
                                                onSelect(startIndex)
                                            }
                                            pressedIndex = -1
                                            break
                                        }
                                        val dx = change.position.x - lastX
                                        lastX = change.position.x
                                        total += dx
                                        if (!dragging) {
                                            // 横向挪过 touchSlop 就转成拖动，此后不再判点击
                                            if (abs(total) > slop) {
                                                dragging = true
                                                dragActive = true
                                                pressedIndex = -1
                                                dragFrac = (total / tabPx)
                                                    .coerceIn(-pos.value, lastIndex - pos.value)
                                            }
                                        } else {
                                            dragFrac = (dragFrac + dx / tabPx)
                                                .coerceIn(-pos.value, lastIndex - pos.value)
                                            jelly = (dx / tabPx * 2.2f)
                                                .coerceIn(-0.35f, 0.35f)
                                        }
                                        if (dragging) change.consume()
                                    }
                                }
                            },
                    ) {
                        items.forEachIndexed { i, item ->
                            val active = i == index
                            Box(
                                Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            ) {
                                AppIcon(
                                    vector = if (active) item.selectedIcon else item.icon,
                                    // ★ 25.63.106：选中项压在玻璃胶囊上，图标走主题色（和官方示例一致），
                                    //   不再是「蓝底白图」的实心按钮观感
                                    tint = if (active) accentColor else AppColors.secondary,
                                    size = 23.dp,
                                    modifier = Modifier
                                        .align(Alignment.TopCenter)
                                        .padding(top = IconTop),
                                )
                                BasicText(
                                    text = item.title,
                                    style = AppText.normal(
                                        11f,
                                        if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    ).copy(
                                        color = if (active) accentColor
                                        else if (Settings.tabAccent) AppColors.accent.copy(alpha = 0.72f)
                                        else AppColors.secondary,
                                        textAlign = TextAlign.Center,
                                    ),
                                    maxLines = 1,
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .padding(bottom = LabelBottom),
                                )
                            }
                        }
                    }

                    // 幽灵层：和上面一模一样的图标/文字，全染主题色，alpha 0 不显示，
                    // 只录进 tabsBackdrop —— 这就是示例里「玻璃胶囊把图标放大/掰弯」的内容来源。
                    if (glassOn) Row(
                        Modifier
                            .fillMaxSize()
                            .clearAndSetSemantics {}
                            .alpha(0f)
                            .layerBackdrop(tabsBackdrop),
                    ) {
                        items.forEachIndexed { i, item ->
                            val active = i == index
                            Box(Modifier.weight(1f).fillMaxHeight()) {
                                AppIcon(
                                    vector = if (active) item.selectedIcon else item.icon,
                                    tint = accentColor,
                                    size = 23.dp,
                                    modifier = Modifier
                                        .align(Alignment.TopCenter)
                                        .padding(top = IconTop),
                                )
                                // ★ 25.63.106.1：幽灵层只录图标、不录文字。
                                //   文字落在胶囊下缘的强折射区，录进去会被透镜再画一遍 → 和真文字
                                //   错位叠成重影（用户截图里「动态」糊成一团）。文字只留真实那一层，
                                //   玻璃只对图标做放大/色散，和官方示例一致。
                            }
                        }
                    }

                    // 选中玻璃胶囊：位置由 pos + 拖动量决定，走快时拉成果冻；
                    // 透镜把 tabsBackdrop 里的图标折射/色散，按住时折射变厚、高光与阴影一起浮现。
                    Box(
                        Modifier
                            .align(Alignment.TopStart)
                            .offset(x = bubbleInset, y = (BarHeight - bubbleH) / 2)
                            .width(bubbleW)
                            .height(bubbleH)
                            .graphicsLayer {
                                val dragPos = pos.value + dragFrac
                                val p = press.value.coerceIn(0f, 1f)
                                // 按住别的格子时，气泡先往那一格挪（按得越久走得越远）
                                val target =
                                    if (dragActive || dragFrac != 0f || pressedIndex < 0) dragPos
                                    else pressedIndex.toFloat()
                                val shown = dragPos + (target - dragPos) * p
                                val swell =
                                    (pop.value.coerceIn(0f, 1f) * 0.70f + p * 0.35f)
                                        .coerceIn(0f, 1f)
                                val stretch = abs(jelly).coerceIn(0f, 0.35f)
                                translationX = shown * tabPx
                                scaleX = 1f + 0.08f * swell + stretch
                                scaleY = 1f + 0.04f * swell - stretch * 0.45f
                            }
                            .then(
                                if (glassOn) Modifier.drawBackdrop(
                                    backdrop = tabsBackdrop,
                                    shape = { bubbleShape },
                                    effects = {
                                        if (android.os.Build.VERSION.SDK_INT >= 33) {
                                            val p = press.value.coerceIn(0f, 1f)
                                            lens(
                                                refractionHeight = (11f + 8f * p).dp.toPx(),
                                                refractionAmount = (10f + 12f * p).dp.toPx(),
                                                depthEffect = true,
                                                chromaticAberration = true,
                                            )
                                        }
                                    },
                                    highlight = {
                                        Highlight.Default.copy(
                                            alpha = 0.55f + 0.40f * press.value.coerceIn(0f, 1f),
                                        )
                                    },
                                    shadow = {
                                        Shadow(
                                            radius = 12.dp,
                                            offset = DpOffset(0.dp, 3.dp),
                                            alpha = 0.16f + 0.34f * press.value.coerceIn(0f, 1f),
                                        )
                                    },
                                    innerShadow = {
                                        val p = press.value.coerceIn(0f, 1f)
                                        InnerShadow(
                                            radius = (5f + 5f * p).dp,
                                            offset = DpOffset(0.dp, (2f + 2f * p).dp),
                                            alpha = 0.24f + 0.40f * p,
                                        )
                                    },
                                    onDrawSurface = {
                                        val p = press.value.coerceIn(0f, 1f)
                                        drawRect(
                                            accentColor.copy(
                                                alpha = if (dark) 0.28f + 0.10f * p
                                                else 0.22f + 0.10f * p,
                                            ),
                                        )
                                    },
                                ) else Modifier.clip(bubbleShape).background(accentColor)
                            )
                    )
                        }
                    }
                }
            }
}

/**
 * 手绘的液态玻璃胶囊，对着 iOS 26 / ColorOS 那套「透镜」观感来：
 * 玻璃本身几乎是空的，看得见的是「一圈亮边 + 一圈内壁 + 底下那层阴影」，
 * 再让背景里的光带在玻璃边缘被掰弯 —— 有这道弯，才像透镜而不是一层膜。
 *
 *   1. 本底：几乎全透，只有极边缘带一点冷调
 *   2. 外壁：1dp 亮白细边，上亮下暗
 *   3. 内壁：往里 3dp 再一圈更细的亮线，两圈就是玻璃的厚度
 *   4. 底缘折光：贴在底边的亮弧，光在这里聚成一条线
 *   5. 折射光带：一条横贯的光带在两端微微翘起，模拟背景被透镜掰弯
 *   6. 内阴影：底缘一道极淡的暗，玻璃才有体积
 *   7. 色散：左右两端各一点冷暖
 */
private fun DrawScope.drawLiquidGlass(dark: Boolean) {
    val w = size.width
    val h = size.height
    val r = h / 2f
    val pill = CornerRadius(r, r)

    // 1. 玻璃本体：一块真的"看得见"的磨砂板。
    //    以前把本体做成几乎全空，压在白底栏上等于什么都没画 —— 玻璃在白纸上
    //    本来也不是"更白"，而是被冷调压下去一点点、边缘更厚。
    drawRoundRect(
        brush = Brush.verticalGradient(
            0f to Color.White.copy(alpha = if (dark) 0.30f else 0.62f),
            0.42f to (if (dark) Color(0xFF6F7B90) else Color(0xFFEAF0FA)).copy(alpha = if (dark) 0.20f else 0.30f),
            0.78f to (if (dark) Color(0xFF7E8CA6) else Color(0xFFCEDCF1)).copy(alpha = if (dark) 0.22f else 0.34f),
            1f to (if (dark) Color(0xFF8E9CB6) else Color(0xFFB9CCE6)).copy(alpha = if (dark) 0.26f else 0.40f),
        ),
        size = Size(w, h),
        cornerRadius = pill,
    )

    // 2. 透镜厚度：沿边一整圈更厚的光，中间才显得空
    val thick = 5.dp.toPx()
    drawRoundRect(
        brush = Brush.verticalGradient(
            0f to Color.White.copy(alpha = if (dark) 0.44f else 0.90f),
            0.28f to Color.White.copy(alpha = if (dark) 0.10f else 0.16f),
            0.72f to Color.Transparent,
            1f to (if (dark) Color(0xFF9FB0C8) else Color(0xFFA9BEDD)).copy(alpha = if (dark) 0.24f else 0.32f),
        ),
        topLeft = Offset(thick * 0.5f, thick * 0.5f),
        size = Size(w - thick, h - thick),
        cornerRadius = CornerRadius(r - thick * 0.5f),
        style = Stroke(width = thick),
    )

    // 3. 内壁：往里 3dp 的第二圈细亮线 —— 两圈之间就是玻璃的壁
    val ins = 3.dp.toPx()
    drawRoundRect(
        brush = Brush.verticalGradient(
            0f to Color.White.copy(alpha = if (dark) 0.22f else 0.72f),
            0.5f to Color.White.copy(alpha = if (dark) 0.06f else 0.18f),
            1f to Color.White.copy(alpha = if (dark) 0.14f else 0.42f),
        ),
        topLeft = Offset(ins, ins),
        size = Size(w - ins * 2, h - ins * 2),
        cornerRadius = CornerRadius(r - ins),
        style = Stroke(width = 1.dp.toPx()),
    )

    // 4. 底缘折光：贴着底边的一道亮弧，光在这里聚成一根线
    val arc = 1.8.dp.toPx()
    drawRoundRect(
        brush = Brush.verticalGradient(
            0f to Color.Transparent,
            0.60f to Color.Transparent,
            0.88f to Color.White.copy(alpha = if (dark) 0.34f else 0.96f),
            1f to Color.White.copy(alpha = if (dark) 0.10f else 0.30f),
        ),
        topLeft = Offset(arc, arc),
        size = Size(w - arc * 2, h - arc * 2),
        cornerRadius = CornerRadius(r - arc),
        style = Stroke(width = 2.dp.toPx()),
    )

    // 5. 顶面受光：上半部一块横向拉长的柔光，玻璃才有"被打亮"的面
    drawRoundRect(
        brush = Brush.verticalGradient(
            0f to Color.White.copy(alpha = if (dark) 0.26f else 0.60f),
            0.5f to Color.Transparent,
        ),
        size = Size(w, h * 0.5f),
        cornerRadius = pill,
    )

    // 6. 内阴影：底缘一道内向暗，玻璃才有体积
    drawRoundRect(
        brush = Brush.verticalGradient(
            0.70f to Color.Transparent,
            1f to Color.Black.copy(alpha = if (dark) 0.16f else 0.07f),
        ),
        size = Size(w, h),
        cornerRadius = pill,
    )

    // 7. 色散：左右两端各一点冷暖，边缘像被掰开了一点点
    drawRoundRect(
        brush = Brush.horizontalGradient(
            0f to Color(0x38FF9FC6),
            0.20f to Color.Transparent,
            0.80f to Color.Transparent,
            1f to Color(0x3880A8FF),
        ),
        topLeft = Offset(1f, 1f),
        size = Size(w - 2f, h - 2f),
        cornerRadius = pill,
        style = Stroke(width = 1.6.dp.toPx()),
    )
}


/**
 * ★ 25.63.99：传统底栏（参考官方传统底栏样式）：
 * 整条通栏实色铺到底 + 顶部一根细分隔线，每一格「图标在上、文字在下」，
 * 选中格图标换成实心并染主题色，没选中的走次要色。没有悬浮胶囊、没有气泡。
 */
@Composable
private fun ClassicNavBar(
    items: List<CouiNavigationItem>,
    index: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dark = AppColors.isDark
    val bg = if (dark) Color(0xFF141416) else Color(0xFFFFFFFF)
    val line = if (dark) Color(0xFF2A2A2E) else Color(0xFFE8E8EC)
    Column(
        modifier
            .fillMaxWidth()
            .background(bg)
            .drawBehind {
                drawRect(color = line, topLeft = Offset.Zero, size = Size(size.width, 1.dp.toPx()))
            }
            .navigationBarsPadding(),
    ) {
        Row(
            Modifier.fillMaxWidth().height(54.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEachIndexed { i, item ->
                val active = i == index
                val tint = when {
                    active -> AppColors.accent
                    Settings.tabAccent -> AppColors.accent.copy(alpha = 0.72f)
                    else -> AppColors.secondary
                }
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onSelect(i) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                ) {
                    AppIcon(
                        vector = if (active) item.selectedIcon else item.icon,
                        tint = tint,
                        size = 23.dp,
                    )
                    Spacer(Modifier.height(2.dp))
                    BasicText(
                        text = item.title,
                        style = AppText.normal(11f, if (active) FontWeight.SemiBold else FontWeight.Normal).copy(
                            color = tint,
                            fontSize = 11.sp,
                            textAlign = TextAlign.Center,
                        ),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
