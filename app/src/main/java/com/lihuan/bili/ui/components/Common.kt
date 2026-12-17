package com.lihuan.bili.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.BasicText
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.lihuan.bili.data.Settings
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import com.itos.coui.text.CouiTextKind
import com.kyant.backdrop.Backdrop
import kotlinx.coroutines.launch
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import kotlin.math.roundToInt

fun formatCount(count: Long): String = when {
    count >= 100_000_000L -> String.format("%.1f亿", count / 100_000_000.0)
    count >= 10_000L -> String.format("%.1f万", count / 10_000.0)
    count < 0L -> "0"
    else -> count.toString()
}

fun formatDuration(seconds: Int): String {
    if (seconds <= 0) return ""
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/**
 * 动态页专用：日期后面还要带时分秒（用户明确要求「2026-12-11 19:40:34」这种）。
 * 评论那种一行里还要塞 IP 属地的地方仍然用 formatDate，别把一行撑爆。
 */
fun formatDateTime(timestamp: Long): String {
    if (timestamp <= 0) return ""
    val cal = java.util.Calendar.getInstance().apply { timeInMillis = timestamp * 1000 }
    return "%d-%02d-%02d %02d:%02d:%02d".format(
        cal.get(java.util.Calendar.YEAR),
        cal.get(java.util.Calendar.MONTH) + 1,
        cal.get(java.util.Calendar.DAY_OF_MONTH),
        cal.get(java.util.Calendar.HOUR_OF_DAY),
        cal.get(java.util.Calendar.MINUTE),
        cal.get(java.util.Calendar.SECOND),
    )
}

fun formatDate(timestamp: Long): String {
    if (timestamp <= 0) return ""
    // 用户要求：时间一律显示具体日期，不再出现「刚刚 / x 天前」
    val cal = java.util.Calendar.getInstance().apply { timeInMillis = timestamp * 1000 }
    return "%d-%02d-%02d".format(
        cal.get(java.util.Calendar.YEAR),
        cal.get(java.util.Calendar.MONTH) + 1,
        cal.get(java.util.Calendar.DAY_OF_MONTH),
    )
}

/** 真实安装的版本号：界面上别再写死，改版本时对不上。 */
fun appVersionName(context: android.content.Context): String = runCatching {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName
}.getOrNull().orEmpty()

/**
 * 已经解码好的封面位图缓存。
 *
 * 返回动画要把封面画回列表卡片的位置，如果这里再去走 Coil 的异步加载，
 * 收回的最后一帧封面还没画出来，卡片位置就会先露一块灰白底——「一块白的」就是这么来的。
 * 列表卡片解码成功时把位图存下来，收回时直接同步画上去。
 */
/** B 站图片支持在 URL 后面挂 @宽w_高h_1c.webp 让 CDN 直接返回缩略图，别再拖原图。 */
object ImgUrl {
    fun thumb(url: String, width: Int = 480): String {
        if (url.isBlank()) return url
        if (!url.contains("hdslb.com", ignoreCase = true)) return url
        if (url.contains("@")) return url
        val height = (width * 9 / 16)
        return "$url@${width}w_${height}h_1c.webp"
    }

    /**
     * 只限宽、按原比例缩，不套 16:9 裁剪。
     * 评论配图是方图/竖图，用 thumb 那种 480x270 会被裁成一窄条再放大，看着就是糊的。
     */
    /**
     * 头像专用：按正方形裁，别再套 16:9。
     * 以前头像也走 thumb()，被 CDN 裁成 480x270 的横条再塞进圆里，
     * 看着就是「头像比例不对、只剩中间一条」。
     */
    fun avatar(url: String, size: Int = 200): String {
        if (url.isBlank()) return url
        if (!url.contains("hdslb.com", ignoreCase = true)) return url
        val base = url.substringBefore("@")
        return "$base@${size}w_${size}h_1c.webp"
    }

    fun scaled(url: String, width: Int = 720): String {
        if (url.isBlank()) return url
        if (!url.contains("hdslb.com", ignoreCase = true)) return url
        // 这里千万别加 _1c：那是让 CDN 按给定宽高「裁剪」，只给宽也会被裁成方图，
        // 动态里的横图在卡片上就成了放大后的一条，点进大图才是正常的原图。
        // 接口自带的 @ 后缀也先剥掉，避免继承那边的裁剪参数
        val base = url.substringBefore("@")
        return "$base@${width}w.webp"
    }
}

object CoverCache {
    /** 按字节算的 LRU：上限 32MB（够竖屏前后几页的封面都留住），单张超过 3MB 直接不收。 */
    private const val MAX_BYTES = 32L * 1024 * 1024
    private const val MAX_ENTRY_BYTES = 3L * 1024 * 1024

    private class Entry(val bitmap: ImageBitmap, val bytes: Long)

    private val map = object : LinkedHashMap<String, Entry>(32, 0.75f, true) {}
    private var bytes = 0L

    fun put(url: String, bitmap: ImageBitmap) {
        if (url.isBlank()) return
        val size = bitmap.width.toLong() * bitmap.height.toLong() * 4L
        if (size <= 0L || size > MAX_ENTRY_BYTES) return
        synchronized(map) {
            val old = map.put(url, Entry(bitmap, size))
            if (old != null) bytes -= old.bytes
            bytes += size
            trim()
        }
    }

    fun get(url: String): ImageBitmap? = synchronized(map) { map[url]?.bitmap }

    fun clear() = synchronized(map) {
        map.clear()
        bytes = 0L
    }

    private fun trim() {
        val iterator = map.entries.iterator()
        while (bytes > MAX_BYTES && iterator.hasNext()) {
            val entry = iterator.next()
            bytes -= entry.value.bytes
            iterator.remove()
        }
    }
}

@Composable
fun FeedImage(
    url: String,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(12.dp),
    contentScale: androidx.compose.ui.layout.ContentScale = androidx.compose.ui.layout.ContentScale.Crop,
    showShimmer: Boolean = true,
    /** true：评论配图这类方图/竖图，走等比缩略，不裁 16:9，不糊 */
    sharp: Boolean = false,
    /** 图还没解码出来时的底色；竖屏全屏封面必须传黑，否则浅色主题会闪一整屏白 */
    placeholder: Color? = null,
    /** 解码出真实尺寸后回调：单图要按原图比例铺满宽度，接口不给宽高时靠这个兜 */
    onSize: ((Int, Int) -> Unit)? = null,
) {
    val context = LocalContext.current
    // 圆形 = 头像：必须按方图裁；原来也走 thumb() 的 480x270，头像就成了横着一条
    val isAvatar = shape == CircleShape
    val request = remember(url, context, sharp, isAvatar) {
        ImageRequest.Builder(context)
            .data(
                when {
                    isAvatar -> ImgUrl.avatar(url)
                    sharp -> ImgUrl.scaled(url)
                    else -> ImgUrl.thumb(url)
                }
            )
            // 直接拿缩略图解码：原来拉的是 1080P 原图，列表一屏十几张，网速全耗在这
            .memoryCacheKey(if (isAvatar) "$url#avatar" else if (sharp) "$url#sharp" else url)
            .crossfade(false)
            .build()
    }
    Box(
        modifier.clip(shape)
            .background(placeholder ?: if (AppColors.isDark) Color(0xFF232326) else Color(0xFFE7E8EA))
    ) {
        if (url.isNotBlank()) {
            AsyncImage(
                // 不再做 220ms 淡入：内存命中的封面直接出图，
                // 之前来回切页面时这张图总是"从灰底慢慢淡出来"，看着就像每次都在重新加载
                model = request,
                contentDescription = null,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize(),
                onSuccess = { state ->
                    val drawable = state.result.drawable
                    if (drawable is android.graphics.drawable.BitmapDrawable) {
                        drawable.bitmap?.let { CoverCache.put(url, it.asImageBitmap()) }
                    }
                    if (onSize != null) {
                        val w = drawable.intrinsicWidth
                        val h = drawable.intrinsicHeight
                        if (w > 0 && h > 0) onSize(w, h)
                    }
                },
            )
        }
    }
}

/** 长按复制：写剪贴板并给一条短提示，别让用户不知道复制成功没有。 */
fun copyToClipboard(context: android.content.Context, text: String, tip: String = "已复制") {
    if (text.isBlank()) return
    runCatching {
        val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
            as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("Cheers", text))
        android.widget.Toast.makeText(context, tip, android.widget.Toast.LENGTH_SHORT).show()
    }
}

@Composable
fun RotatingLoader(modifier: Modifier = Modifier, size: Dp = 22.dp, color: Color = AppColors.accent) {
    val transition = rememberInfiniteTransition(label = "loader")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
        label = "angle",
    )
    Canvas(modifier.size(size)) {
        drawArc(
            color = color,
            startAngle = angle,
            sweepAngle = 260f,
            useCenter = false,
            topLeft = Offset.Zero,
            size = Size(this.size.width, this.size.height),
            style = Stroke(width = 2.6.dp.toPx()),
        )
    }
}

@Composable
fun LoadingRow(text: String = "加载中…") {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 22.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RotatingLoader()
        Spacer(Modifier.size(10.dp))
        BasicText(text, style = AppText.normal(13f, FontWeight.Normal).copy(color = AppColors.secondary))
    }
}

/** 骨架块：加载时先用一块会轻微呼吸的灰块占位，别让页面先空一下再跳内容。 */
@Composable
fun SkeletonBlock(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(8.dp),
) {
    val transition = rememberInfiniteTransition(label = "skeleton")
    val alpha by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse),
        label = "skeletonAlpha",
    )
    Box(
        modifier
            .clip(shape)
            .background(
                (if (AppColors.isDark) Color(0xFF2C2C30) else Color(0xFFE7E8EA)).copy(alpha = alpha),
            ),
    )
}

/** 列表骨架：头像 + 两行文字，首页、消息页、评论列表都用同一套。 */
@Composable
fun FeedSkeleton(count: Int = 6, avatar: Boolean = true) {
    Column(Modifier.fillMaxWidth()) {
        repeat(count) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (avatar) {
                    SkeletonBlock(Modifier.size(46.dp), CircleShape)
                    Spacer(Modifier.size(12.dp))
                }
                Column(Modifier.weight(1f)) {
                    SkeletonBlock(Modifier.fillMaxWidth(0.55f).height(13.dp))
                    Spacer(Modifier.height(8.dp))
                    SkeletonBlock(Modifier.fillMaxWidth(0.9f).height(10.dp))
                    Spacer(Modifier.height(6.dp))
                    SkeletonBlock(Modifier.fillMaxWidth(0.35f).height(10.dp))
                }
            }
        }
    }
}

/** 首页/分区双列网格骨架：先占住版位，别再空着等接口。 */
@Composable
fun FeedGridSkeleton(columns: Int = 2, rows: Int = 3) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
        repeat(rows) {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                repeat(columns) {
                    Column(Modifier.weight(1f)) {
                        SkeletonBlock(
                            Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                            RoundedCornerShape(12.dp),
                        )
                        Spacer(Modifier.height(7.dp))
                        SkeletonBlock(Modifier.fillMaxWidth(0.92f).height(11.dp))
                        Spacer(Modifier.height(5.dp))
                        SkeletonBlock(Modifier.fillMaxWidth(0.4f).height(9.dp))
                    }
                }
            }
        }
    }
}

/** 聊天页骨架：左右交错的几个气泡。 */
@Composable
fun ChatSkeleton(count: Int = 8) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
        repeat(count) { index ->
            val mine = index % 3 != 1
            Row(
                Modifier.fillMaxWidth().padding(vertical = 5.dp),
                horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
            ) {
                SkeletonBlock(
                    Modifier
                        .fillMaxWidth(if (index % 2 == 0) 0.46f else 0.34f)
                        .height(if (index % 4 == 0) 40.dp else 30.dp),
                    RoundedCornerShape(14.dp),
                )
            }
        }
    }
}

@Composable
fun HintBox(
    text: String,
    action: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 56.dp, horizontal = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // 全 App 统一空态：一个淡淡的圆形底座 + 一个空盒子线稿 + 主文案
        Box(
            Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(AppColors.card),
            contentAlignment = Alignment.Center,
        ) {
            val tint = AppColors.secondary.copy(alpha = 0.45f)
            Canvas(Modifier.size(30.dp)) {
                val stroke = 1.6.dp.toPx()
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(2f, 6f),
                    size = Size(size.width - 4f, size.height - 12f),
                    cornerRadius = CornerRadius(5f, 5f),
                    style = Stroke(stroke),
                )
                drawLine(
                    color = tint,
                    start = Offset(7f, size.height * 0.55f),
                    end = Offset(size.width - 7f, size.height * 0.55f),
                    strokeWidth = stroke,
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        BasicText(
            text,
            style = AppText.title(13.5f).copy(color = AppColors.primary, textAlign = TextAlign.Center),
        )
        if (action != null && onAction != null) {
            Spacer(Modifier.height(16.dp))
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(AppColors.accent.copy(alpha = 0.12f))
                    .clickable(onClick = onAction)
                    .padding(horizontal = 20.dp, vertical = 9.dp),
            ) {
                BasicText(action, style = AppText.normal(13f, FontWeight.Medium).copy(color = AppColors.accent))
            }
        }
    }
}

/** 搜索结果骨架：左边封面块，右边两行标题，和真实结果行的比例对齐。 */
@Composable
fun SearchSkeleton(count: Int = 7) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)) {
        repeat(count) {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SkeletonBlock(Modifier.size(width = 132.dp, height = 79.dp), RoundedCornerShape(10.dp))
                Spacer(Modifier.size(10.dp))
                Column(Modifier.weight(1f)) {
                    SkeletonBlock(Modifier.fillMaxWidth(0.94f).height(12.dp))
                    Spacer(Modifier.height(7.dp))
                    SkeletonBlock(Modifier.fillMaxWidth(0.62f).height(12.dp))
                    Spacer(Modifier.height(9.dp))
                    SkeletonBlock(Modifier.fillMaxWidth(0.45f).height(9.dp))
                }
            }
        }
    }
}

/** 极简下拉刷新：作用在任意可滚动内容上，必须手指松开后才触发，拖拽中途不刷新。 */
@Composable
fun RefreshBox(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    /** 内容顶部距屏幕顶的距离（状态栏 + 首页标题栏）：指示器从这里滑出来，
     *  以前固定画在 y=0，被标题栏压住，看起来像"下拉没有转圈" */
    indicatorTopPadding: Dp = 0.dp,
    content: @Composable () -> Unit,
) {
    var pull by remember { mutableFloatStateOf(0f) }
    var fired by remember { mutableStateOf(false) }
    var armed by remember { mutableStateOf(false) }
    // 收圈用「自增序号」而不是布尔：以前两次请求几乎同时设 settling=true 时，
    // LaunchedEffect 认为值没变就不重跑，回弹动画一次都没播，pull 留在 260，
    // 顶上那个圈就永远挂在那儿（用户看到的就是"刷新一下，圈一直在"）
    var settleTick by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    // 阈值放大 + 阻尼加重：官方/主流视频流都是"必须拖出一段明显距离才刷"，
    // 轻轻一带或者惯性冲顶绝不触发
    val threshold = 180f
    val maxPull = 260f
    val density = LocalDensity.current

    // 松手后平滑回弹（以前直接清零，看着是"啪"一下跳回去）
    LaunchedEffect(settleTick) {
        if (settleTick == 0) return@LaunchedEffect
        val from = pull
        if (from > 0f) {
            androidx.compose.animation.core.animate(
                from,
                0f,
                animationSpec = tween(if (fired || refreshing) 260 else 180),
            ) { v, _ -> pull = v }
        }
        pull = 0f
        armed = false
    }

    LaunchedEffect(refreshing) {
        if (!refreshing) fired = false
    }

    // 兜底收圈：手势被子列表吃掉、页面被切走、刷新手势中途断开时 pull 会卡在非零值，
    // 顶部那个圈就一直挂着。没有新的位移超过 0.9 秒，就当手势结束，立刻收回去。
    LaunchedEffect(pull, refreshing) {
        if (pull > 3f && !refreshing) {
            kotlinx.coroutines.delay(900)
            if (!refreshing && pull > 0f) settleTick++
        }
    }

    fun fire() {
        if (refreshing || fired) return
        // 关键守卫：只看松手这一刻实际拉到的距离，没越过阈值就不刷。
        // 之前 armed 是个会残留的状态：上一次拉过阈值后它没被清掉，回弹到 0 也还挂着 true，
        // 下一次轻轻一碰触发 onDragEnd 就拿着旧的 armed=true 直接刷了——这就是"一碰就刷新"。
        if (pull < threshold) return
        fired = true
        Haptics.tick()
        onRefresh()
    }

    val connection = remember(refreshing) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (refreshing) return Offset.Zero
                // 只认"手指按住往下拖"（UserInput）。惯性滑行（Fling）冲到顶时也会把
                // 溢出的位移传下来，以前照样累积成 pull，列表一滑到顶部就自己刷了——
                // 这就是"滑到上方自动刷新"的根因。惯性阶段一律不累积、不触发。
                val dragging = source == NestedScrollSource.UserInput
                if (available.y > 0f && dragging) {
                    // 阻尼：★ 24.68 整体调轻一档（用户嫌太沉）：起手 0.5 → 0.65 更跟手，
                    // 越过阈值后 0.15 → 0.28，后半段也不至于拉着一动不动
                    val ratio = (pull / threshold).coerceIn(0f, 1f)
                    val damped = available.y * (0.65f - 0.37f * ratio)
                    pull = (pull + damped).coerceIn(0f, maxPull)
                    armed = pull >= threshold
                    return Offset(0f, available.y)
                }
                if (pull > 0f && available.y < 0f) {
                    val used = minOf(pull, -available.y)
                    pull = (pull - used).coerceAtLeast(0f)
                    armed = pull >= threshold
                    return Offset(0f, -used)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                // 只有"往下拉"的松手（velocity.y >= 0）才可能是刷新；
                // 往上甩（<0）说明用户是在滚列表，绝不触发
                if (armed && !refreshing && available.y >= 0f) fire()
                settleTick++
                armed = false
                return Velocity.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                return Velocity.Zero
            }
        }
    }

    // 触发之后一直转，转到数据回来（官方那种：松手就转圈，转完再停）
    val spin = rememberInfiniteTransition(label = "refreshSpin")
    val spinAngle by spin.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(760, easing = LinearEasing), RepeatMode.Restart),
        label = "refreshSpinAngle",
    )

    Box(
        modifier
            .nestedScroll(connection)
            // 只识别竖向拖拽：横向手势直接放行给首页分区 Pager，不会被这里吃掉
            .pointerInput(refreshing) {
                detectVerticalDragGestures(
                    onVerticalDrag = { _, _ -> },
                    onDragEnd = {
                        if (armed && !refreshing) fire()
                        armed = false
                        settleTick++
                    },
                    onDragCancel = {
                        armed = false
                        settleTick++
                    },
                )
            },
    ) {
        // 内容只轻微跟手：以前整页拉下去两百多像素，看着像把页面拽走，
        // 官方是下拉时页面几乎不动、顶部出来一个转的圈
        Box(Modifier.fillMaxSize().graphicsLayer { translationY = pull * 0.32f }) { content() }

        if (pull > 3f || refreshing) {
            val p = if (refreshing) 1f else (pull / threshold).coerceIn(0f, 1f)
            // 在 Compose 作用域里先取色：drawArc 的 lambda 里不能读 AppColors（那是 @Composable）
            val ringColor = AppColors.accent
            val bubbleBg = if (AppColors.isDark) Color(0xF22C2C31) else Color(0xF7FFFFFF)
            // 转的角度：拉着的时候跟着手指转，松手触发后连续转
            val angle = if (refreshing) spinAngle else p * 300f
            // 位置：从内容顶部（标题栏下沿）滑出来；下拉越深露出越多，刷新中固定在顶部
            val dropped = with(density) { (pull * 0.32f).toDp() }
            val top = if (refreshing) indicatorTopPadding - 2.dp else indicatorTopPadding + dropped - 46.dp
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                Box(
                    Modifier
                        .padding(top = top.coerceAtLeast(0.dp))
                        .size(36.dp)
                        .graphicsLayer {
                            rotationZ = angle
                            val s = 0.80f + 0.20f * p
                            scaleX = s
                            scaleY = s
                            alpha = if (refreshing) 1f else (0.55f + 0.45f * p)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    // 白（深色下深灰）圆底：压在封面上也能看清这个圈在转
                    Box(
                        Modifier
                            .fillMaxSize()
                            .shadow(6.dp, CircleShape)
                            .clip(CircleShape)
                            .background(bubbleBg),
                    )
                    Canvas(Modifier.size(22.dp)) {
                        val sw = 2.6.dp.toPx()
                        val inset = sw / 2f
                        drawArc(
                            color = ringColor,
                            startAngle = -90f,
                            // 拉得越深弧越长；刷新中固定一段长弧在转
                            sweepAngle = 70f + 230f * p,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = Size(size.width - sw, size.height - sw),
                            style = Stroke(
                                width = sw,
                                cap = androidx.compose.ui.graphics.StrokeCap.Round,
                            ),
                        )
                    }
                }
            }
        }
    }
}

/** 视频封面右下角的时长标签。 */
@Composable
fun DurationBadge(seconds: Int, fontSize: Float = 10.5f) {
    if (seconds <= 0) return
    BasicText(
        formatDuration(seconds),
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0x99000000))
            .padding(horizontal = 5.dp, vertical = 2.dp),
        style = AppText.numbers(fontSize).copy(color = Color.White),
    )
}

@Composable
fun AppIcon(
    vector: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    size: Dp = 20.dp,
    modifier: Modifier = Modifier,
) {
    androidx.compose.foundation.Image(
        imageVector = vector,
        contentDescription = null,
        colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(tint),
        modifier = modifier.size(size),
    )
}
