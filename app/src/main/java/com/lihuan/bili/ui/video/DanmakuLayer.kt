package com.lihuan.bili.ui.video

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import com.lihuan.bili.data.DanmakuItem
import com.lihuan.bili.data.Settings
import kotlinx.coroutines.delay

/**
 * ★ 25.63.110：上中下三段弹幕区。
 * 轨道按 3 段划分：上段放顶部固定弹幕 + 上方滚动弹幕，中段放滚动弹幕，下段放底部固定弹幕 + 下方滚动弹幕。
 * 和官方一样，没有固定弹幕占位时滚动弹幕会铺满整块区域（上中下都有），而不是只挤在中间几条轨。
 */

/** 一条正在飘的弹幕。渲染层内部结构，不参与 Compose 组合。 */
private class LiveDm(
    val text: String,
    val color: Int,
    val lane: Int,
    val fixedTop: Boolean,
    val fixed: Boolean,
    var bornMs: Long,
    val widthPx: Float,
    /** 该条弹幕从右侧完全进入到飞出左侧所需时长；长文本会比短文本稍久，保证同速不追尾。 */
    val durationMs: Long,
)

/** 一条屏蔽规则：纯关键词按包含匹配，带 regex 的按正则匹配。 */
private data class BlockRule(val text: String, val regex: Regex?)

/** 画笔复用：填充、描边、量宽度各一支，避免每帧新建对象。 */
private object DmPaint {
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT }
    val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    val measure = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT }

    fun sizeTo(px: Float) {
        if (fill.textSize != px) {
            fill.textSize = px
            stroke.textSize = px
            stroke.strokeWidth = (px * 0.15f).coerceAtLeast(2.5f)
        }
        if (measure.textSize != px) measure.textSize = px
    }

    fun width(text: String, px: Float): Float {
        if (measure.textSize != px) measure.textSize = px
        return measure.measureText(text)
    }
}

/**
 * 轻量弹幕层：滚动 / 顶部 / 底部三种类型，参数全部跟随设置实时变化。
 *
 * 和以前最大的区别：
 * 1. 不再「每条弹幕一个 BasicText、每帧改 graphicsLayer」——那样每帧都要重组合、重走布局，
 *    弹幕一多就一卡一卡。现在整层只有一张 Canvas，文字用原生 Paint 直绘，只重画不重组合。
 * 2. 帧时钟改成 withFrameNanos 跟屏幕 vsync 走（60/120fps），不再是 delay(33) 的 30fps 节拍器。
 * 3. 文字不再用模糊阴影（那就是你说的「虚影」），改成黑色描边 + 实心填充，边缘是硬的，
 *    亮背景上也清楚，和官方一个观感。
 */
@Composable
fun DanmakuLayer(
    items: List<DanmakuItem>,
    playing: Boolean,
    position: () -> Long,
    modifier: Modifier = Modifier,
    /** 顶部安全区（状态栏/挖孔摄像头那一块）：弹幕别往上钻，官方也是从状态栏下沿开始铺 */
    topInsetPx: Float = 0f,
    /**
     * 直播流模式：弹幕是「一条条追加」的，不是一条完整时间轴。
     * 这时新消息进来绝不能重排整层（以前 items 一变就 active.clear()，
     * 看着就是下方每来一条留言、屏上所有弹幕集体从右边重新飘）。
     * 改成按 timeMs 做单调递增的序号，只发序号更大的新条目，画面上正在飘的不管它。
     */
    stream: Boolean = false,
) {
    if (!Settings.danmakuEnabled || (items.isEmpty() && !stream)) return
    if (!Settings.danmakuShowTop && !Settings.danmakuShowMiddle && !Settings.danmakuShowBottom) return

    var size by remember { mutableStateOf(IntSize.Zero) }
    val active = remember { ArrayList<LiveDm>() }
    // 密集峰值时不能因为某一帧没有空轨就把弹幕永久丢掉；短暂排队，下一帧继续找轨。
    val pending = remember { ArrayDeque<DanmakuItem>() }
    var cursor by remember { mutableIntStateOf(0) }
    var frameMs by remember { mutableLongStateOf(System.nanoTime() / 1_000_000L) }
    // 直播流模式下的「已经发到哪个序号」，只增不减，列表前面被裁掉也不影响
    var highWater by remember { mutableLongStateOf(Long.MIN_VALUE) }
    // 列表整体换掉（换视频/换房间）才重排；直播流里每条新消息都会换 list 引用，不能当重排信号
    val latestItems by rememberUpdatedState(items)
    val latestPos by rememberUpdatedState(position)
    // 上一次看到的播放位置：进度条拖动/跳转会突变，靠它把弹幕游标重新对齐
    var lastPos by remember { mutableLongStateOf(-1L) }
    val resetKey: Any? = if (stream) Unit else items
    // 轨道布局：[总轨道数, 上段轨道数, 中段轨道数, 下段轨道数]；绘制时算出来，生成弹幕时读
    val laneSpec = remember { intArrayOf(8, 2, 4, 2) }

    val scale = Settings.danmakuScale / 100f
    val alpha = Settings.danmakuAlpha / 100f
    val travelMs = (6500f * 100f / Settings.danmakuSpeed.coerceAtLeast(30)).toInt()
    val densityLimit = (220 * Settings.danmakuDensity / 100).coerceIn(30, 400)
    val fontSize = 15f * scale
    val textSizePx = with(LocalDensity.current) { fontSize.sp.toPx() }

    val topUsed = remember { HashMap<Int, Long>() }
    val bottomUsed = remember { HashMap<Int, Long>() }

    // 屏蔽词：一行一条，普通词按包含匹配，/xxx/ 按正则匹配
    val blockRules = remember(Settings.danmakuBlockWords) {
        Settings.danmakuBlockWords.lines().mapNotNull { raw ->
            val line = raw.trim()
            when {
                line.isEmpty() -> null
                line.length > 2 && line.startsWith("/") && line.endsWith("/") ->
                    BlockRule(line, runCatching { Regex(line.substring(1, line.length - 1)) }.getOrNull())
                else -> BlockRule(line, null)
            }
        }
    }

    fun blocked(text: String): Boolean = blockRules.any { rule ->
        if (rule.regex != null) rule.regex.containsMatchIn(text) else text.contains(rule.text, ignoreCase = true)
    }

    LaunchedEffect(resetKey) {
        active.clear()
        pending.clear()
        topUsed.clear()
        bottomUsed.clear()
        frameMs = System.nanoTime() / 1_000_000L
        if (stream) {
            // 进房时已经在列表里的历史留言不再重飘一遍，从这一刻的新消息开始
            cursor = latestItems.size
            highWater = latestItems.maxOfOrNull { it.timeMs } ?: Long.MIN_VALUE
        } else {
            val pos = latestPos()
            lastPos = pos
            cursor = latestItems.indexOfFirst { it.timeMs > pos }.let { if (it < 0) latestItems.size else it }
        }
    }

    // vsync 帧时钟：60/120fps 跟屏幕同步；暂停就停表，不空转
    LaunchedEffect(resetKey, playing) {
        if (!playing) return@LaunchedEffect
        var last = 0L
        while (playing) {
            withFrameNanos { ns ->
                val ms = ns / 1_000_000L
                // 暂停过一段（或被系统挂起）再回来：出生时间整体挪后，别一恢复就全消失
                if (last > 0L && ms - last > 120L) {
                    val gap = ms - last
                    active.forEach { it.bornMs += gap }
                }
                last = ms
                frameMs = ms
            }
        }
    }

    LaunchedEffect(resetKey, playing, travelMs, fontSize, Settings.danmakuBlockWords) {
        if (!playing) return@LaunchedEffect
        while (true) {
            val list = latestItems
            val now = frameMs
            // 轨道三段布局 & 已开启的上/中/下区域，每个 tick 都读最新设置
            val totalLanes = laneSpec[0].coerceAtLeast(1)
            val topLanes = laneSpec[1].coerceIn(0, totalLanes)
            val middleLanes = laneSpec[2].coerceIn(0, totalLanes - topLanes)
            val bottomLanes = laneSpec[3].coerceIn(0, totalLanes)
            fun regionOn(lane: Int): Boolean = when {
                lane < topLanes -> Settings.danmakuShowTop
                lane < topLanes + middleLanes -> Settings.danmakuShowMiddle
                else -> Settings.danmakuShowBottom
            }
            // 清掉已经飘完的
            active.removeAll { now - it.bornMs > it.durationMs + 500L }
            // 固定弹幕和滚动弹幕一样在淡出结束（约 38% 行程 + 420ms）后就腾出轨道
            val fixedVisibleMs = (travelMs * 0.38f + 420f).toLong().coerceAtLeast(1200L)
            val fixedLanes = HashSet<Int>()
            for (dm in active) if (dm.fixed && now - dm.bornMs <= fixedVisibleMs) fixedLanes.add(dm.lane)
            // 这一拍要发的条目：视频按时间轴游标推；直播按序号增量取，画面上正在飘的不动。
            // 先进入短等待队列；密集峰值暂时找不到空轨时保留几拍，而不是直接丢弃。
            val pos = if (stream) 0L else latestPos()
            if (stream) {
                var added = 0
                for (item in list) {
                    if (item.timeMs > highWater) {
                        pending.addLast(item)
                        added++
                    }
                }
                if (added > 0) highWater = list.maxOfOrNull { it.timeMs } ?: highWater
            } else {
                // ★ 25.63.30：点进度条跳转后，原来的游标还停在跳转前的位置 ——
                //   往前跳会一口气补发旧弹幕，往回跳则 cursor 永远跑在 position 前面，
                //   当前这些飘完就再也没有新弹幕（开关一次弹幕才恢复，因为图层被重建了）。
                //   这里检测到位置突变就清掉屏上旧弹幕、把游标重新对齐到新位置。
                val jumped = lastPos >= 0L &&
                    (pos < lastPos - 120L || pos > lastPos + 900L)
                if (jumped) {
                    active.clear()
                    pending.clear()
                    topUsed.clear()
                    bottomUsed.clear()
                    cursor = list.indexOfFirst { it.timeMs > pos }.let { if (it < 0) list.size else it }
                }
                lastPos = pos
                var take = 0
                while (cursor < list.size && list[cursor].timeMs <= pos + 120 && take < 60) {
                    pending.addLast(list[cursor])
                    cursor++
                    take++
                }
            }
            while (pending.size > 400) pending.removeFirst()

            // 同速运动：所有滚动弹幕用同一个 px/ms，避免长文本因行程更长而速度更快、追尾前一条。
            val trackW = size.width.toFloat().coerceAtLeast(textSizePx * 4f)
            val enterDistance = trackW + textSizePx * 6f + 40f
            val speedPxPerMs = enterDistance / travelMs.toFloat()
            val horizontalGapPx = textSizePx * 0.35f

            // 每条滚动轨道上最新的一条。直接从存活弹幕计算占用，暂停/卡顿造成 bornMs 整体后移时，
            // 轨道间隔也会一起后移，不会像旧的 laneFreeAt 时间戳那样在恢复瞬间错误放行。
            val lastInLane = HashMap<Int, LiveDm>()
            for (dm in active) {
                if (dm.fixed) continue
                val old = lastInLane[dm.lane]
                if (old == null || dm.bornMs > old.bornMs) lastInLane[dm.lane] = dm
            }

            var guard = 0
            while (pending.isNotEmpty() && guard < 60) {
                guard++
                val item = pending.first()

                // 排队太久的时间轴弹幕不再补发，避免高潮过后弹幕还在追旧画面。
                if (!stream && pos - item.timeMs > 2500L) {
                    pending.removeFirst()
                    continue
                }
                if (blockRules.isNotEmpty() && blocked(item.text)) {
                    pending.removeFirst()
                    continue
                }
                val shielded = when (item.mode) {
                    4 -> Settings.danmakuShieldBottom
                    5 -> Settings.danmakuShieldTop
                    else -> Settings.danmakuShieldScroll
                }
                if (shielded) {
                    pending.removeFirst()
                    continue
                }
                if (active.size >= densityLimit) break

                var accepted = true
                if (item.mode == 5) {
                    // 顶部固定：只在「上段」内从上往下取空闲轨道，切掉上方区域就不显示
                    if (!Settings.danmakuShowTop || topLanes <= 0) {
                        pending.removeFirst()
                        continue
                    }
                    var lane = 0
                    while (lane < topLanes && (topUsed[lane] ?: 0L) > now) lane++
                    if (lane >= topLanes) {
                        pending.removeFirst()
                        continue
                    }
                    topUsed[lane] = now + fixedVisibleMs
                    fixedLanes.add(lane)
                    active.add(
                        LiveDm(
                            item.text, item.color, lane, true, true, now,
                            DmPaint.width(item.text, textSizePx), 4200L,
                        ),
                    )
                } else if (item.mode == 4) {
                    // 底部固定：只在「下段」内从下往上取空闲轨道，切掉下方区域就不显示
                    if (!Settings.danmakuShowBottom || bottomLanes <= 0) {
                        pending.removeFirst()
                        continue
                    }
                    var k = 0
                    while (k < bottomLanes && (bottomUsed[k] ?: 0L) > now) k++
                    if (k >= bottomLanes) {
                        pending.removeFirst()
                        continue
                    }
                    bottomUsed[k] = now + fixedVisibleMs
                    val lane = totalLanes - 1 - k
                    fixedLanes.add(lane)
                    active.add(
                        LiveDm(
                            item.text, item.color, lane, false, true, now,
                            DmPaint.width(item.text, textSizePx), 4200L,
                        ),
                    )
                } else {
                    // 滚动弹幕：上中下三段里开启的轨道都能用；固定弹幕当前占着的轨道临时避开。
                    // 同轨是否可进，直接看上一条弹幕已经移动了多少；所有弹幕速度一致，不会追尾。
                    var lane = -1
                    for (candidate in 0 until totalLanes) {
                        if (!regionOn(candidate)) continue
                        if (fixedLanes.contains(candidate)) continue
                        val last = lastInLane[candidate] ?: run {
                            lane = candidate
                            break
                        }
                        val elapsed = (now - last.bornMs).coerceAtLeast(0L)
                        val requiredMs =
                            (last.widthPx + horizontalGapPx) / speedPxPerMs
                        if (elapsed >= requiredMs) {
                            lane = candidate
                            break
                        }
                    }
                    if (lane < 0) {
                        accepted = false
                    } else {
                        val textW = DmPaint.width(item.text, textSizePx)
                        val durationMs = ((trackW + textW + 40f) / speedPxPerMs)
                            .toLong()
                            .coerceAtLeast(1000L)
                        val dm = LiveDm(item.text, item.color, lane, false, false, now, textW, durationMs)
                        active.add(dm)
                        lastInLane[lane] = dm
                    }
                }

                if (!accepted) break
                pending.removeFirst()
            }
            // 生成节奏 40ms：比渲染帧慢，够跟上弹幕密度，也不抢 CPU
            delay(40)
        }
    }

    Box(modifier.fillMaxSize().onSizeChanged { size = it }) {
        val width = size.width
        val height = size.height
        Canvas(Modifier.fillMaxSize()) {
            val now = frameMs
            if (width <= 0 || height <= 0) return@Canvas
            val w = width.toFloat()
            val h = height.toFloat()
            // 行距 = 字号 × 1.24（原 1.35 偏松，小显示区域里能塞下的轨道太少）
            val laneHeight = textSizePx * 1.24f
            // 显示区域：从状态栏下沿起，整块显示区域按 1 / 1/2 / 1/3 / 1/4 分配轨道。
            // 轨道再按上 / 中 / 下三等分（不足 3 条时优先保留上、下段）：
            // 上段放顶部固定 + 上方滚动，中段放滚动，下段放底部固定 + 下方滚动；
            // 固定弹幕不再永久占掉上下各一条轨，没有固定弹幕时滚动弹幕铺满整块区域。
            val areaFraction = when (Settings.danmakuArea) {
                1 -> 0.5f
                2 -> 1f / 3f
                3 -> 0.25f
                else -> 1f
            }
            val span = (h - topInsetPx).coerceAtLeast(laneHeight * 2f)
            val areaHeight = span * areaFraction
            val totalLanes = ((areaHeight - 4f) / laneHeight).toInt().coerceAtLeast(1)
            val topLanes: Int
            val middleLanes: Int
            val bottomLanes: Int
            if (totalLanes >= 3) {
                topLanes = (totalLanes / 3).coerceAtLeast(1)
                bottomLanes = (totalLanes / 3).coerceAtLeast(1)
                middleLanes = (totalLanes - topLanes - bottomLanes).coerceAtLeast(1)
            } else {
                topLanes = 1
                middleLanes = 0
                bottomLanes = if (totalLanes >= 2) 1 else 0
            }
            laneSpec[0] = totalLanes
            laneSpec[1] = topLanes
            laneSpec[2] = middleLanes
            laneSpec[3] = bottomLanes
            fun laneOn(lane: Int): Boolean = when {
                lane < topLanes -> Settings.danmakuShowTop
                lane < topLanes + middleLanes -> Settings.danmakuShowMiddle
                else -> Settings.danmakuShowBottom
            }

            DmPaint.sizeTo(textSizePx)
            val baseline = -DmPaint.fill.fontMetrics.ascent

            drawIntoCanvas { canvas ->
                val nc = canvas.nativeCanvas
                // 滚动弹幕：上中下三段开启的轨道都能飘，不再局限在中间几条轨
                for (dm in active) {
                    if (dm.fixed || dm.lane !in 0 until totalLanes) continue
                    if (!laneOn(dm.lane)) continue
                    val elapsed = (now - dm.bornMs).coerceAtLeast(0L)
                    val progress = (elapsed.toFloat() / dm.durationMs).coerceIn(0f, 1f)
                    val x = w - progress * (w + dm.widthPx + 40f)
                    val y = topInsetPx + laneHeight * dm.lane + 4f + baseline
                    drawOne(nc, dm, x, y, alpha)
                }

                for (dm in active) {
                    if (!dm.fixed) continue
                    if (dm.fixedTop && !Settings.danmakuShowTop) continue
                    if (!dm.fixedTop && !Settings.danmakuShowBottom) continue
                    val lane = dm.lane
                    if (lane !in 0 until totalLanes) continue
                    val elapsed = (now - dm.bornMs).coerceAtLeast(0L)
                    val x = (w - dm.widthPx) * 0.5f
                    val y = topInsetPx + laneHeight * lane + 4f + baseline
                    // 停留到 38% 处开始淡出，420ms 内消失
                    val fadeStart = travelMs * 0.38f
                    val fade = ((elapsed - fadeStart) / 420f).coerceIn(0f, 1f)
                    drawOne(nc, dm, x, y, alpha * (1f - fade))
                }
            }
        }
    }
}

/** 一条弹幕：先描边再填色，边缘是硬的（官方那种）。 */
private fun drawOne(
    canvas: android.graphics.Canvas,
    dm: LiveDm,
    x: Float,
    y: Float,
    alpha: Float,
) {
    if (alpha <= 0.01f) return
    val a = (alpha.coerceIn(0f, 1f) * 255).toInt()
    val base = if (dm.color == 0) android.graphics.Color.WHITE else (dm.color or 0xFF000000.toInt())
    val fill = DmPaint.fill
    val stroke = DmPaint.stroke
    fill.color = base
    fill.alpha = a
    stroke.color = android.graphics.Color.BLACK
    stroke.alpha = (a * 0.75f).toInt()
    canvas.drawText(dm.text, x, y, stroke)
    canvas.drawText(dm.text, x, y, fill)
}

/** 状态栏（含挖孔摄像头）高度，弹幕安全区用 */
@Composable
fun systemTopInsetPx(): Float {
    val top = androidx.compose.foundation.layout.WindowInsets.statusBars
    return with(LocalDensity.current) {
        top.getTop(this).toFloat()
    }
}
