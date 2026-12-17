package com.lihuan.bili.ui.video

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.lihuan.bili.data.PetDaily
import com.lihuan.bili.data.PetSignal
import com.lihuan.bili.data.Prefs
import com.lihuan.bili.data.Settings
import com.lihuan.bili.data.WatchRest
import com.lihuan.bili.ui.components.Haptics
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * 电子宠物（22.81 / 22.82）：挂在整屏最上层的一颗蛋。
 *
 * 交互定死的几条：
 *  - 能在「整个屏幕」任意拖（不是只在播放器里），松手记位置，下次进来还在原地；
 *  - 一开始落在右下角（底栏上方那一片），不压底栏；
 *  - 它自己那一小块的手势优先级最高：点在蛋上就是蛋，不会穿透去点下面的视频封面；
 *  - 32 秒没碰它，自己溜到最近的一条竖边、半透明贴着，点一下就回来；
 *  - 当天看满 30 分钟破壳，出一只随机的（设置里能钉死某只）；
 *  - 破壳后随观看时长慢慢长大，90 分钟到顶，最长也就 44dp；
 *  - 点一下：破壳前报还差多久，破壳后冒一句暖心短话（每次不一样）；
 *  - 长按只是摸摸头，不再弹数据卡片；
 *  - 闲着没事会自己找事做（22.85 / 22.86）：睡觉飘 Z、捧书翻页、举杯喝水、拉长伸懒腰、
 *    原地扑蝴蝶；正在放片的时候更爱抱着爆米花桶一起看。
 *    深夜 23 点到 6 点更容易睡，长大以后伸懒腰更勤。点它/拖它立刻打断当前动作。
 *
 * 方位用屏幕比例存（不是 px），换设备、转屏都不会跑到屏幕外。
 */
@Composable
internal fun FloatingPet(
    modifier: Modifier = Modifier,
) {
    // 设置里可以整个关掉（不影响进度条上那只陪看形象）
    if (!Settings.petOn) return

    val hatched = PetDaily.hatchedToday()
    val petId = if (hatched) PetDaily.activePet() else "egg"
    val grow = PetDaily.scale()
    val crack = PetDaily.eggCrack()
    // 蛋 55dp，破壳后 48dp 起、看满 90 分钟长到约 61dp 封顶
    val baseDp = if (hatched) 48.dp * grow else 55.dp

    BoxWithConstraints(modifier.fillMaxSize()) {
        val wPx = constraints.maxWidth.toFloat()
        val hPx = constraints.maxHeight.toFloat()
        if (wPx <= 0f || hPx <= 0f) return@BoxWithConstraints
        val densityNow = LocalDensity.current
        val sizePx = with(densityNow) { baseDp.toPx() }
        val scope = rememberCoroutineScope()

        val px = remember { Animatable(0f) }
        val py = remember { Animatable(0f) }
        val fade = remember { Animatable(1f) }
        val pop = remember { Animatable(1f) }
        var placed by remember { mutableStateOf(false) }
        var hidden by remember { mutableStateOf(false) }
        var keepX by remember { mutableFloatStateOf(0f) }
        // 每次互动 +1，用来把「该贴边了」的计时重新数
        var touches by remember { mutableIntStateOf(0) }
        var bubble by remember { mutableStateOf<String?>(null) }
        var bubbleHold by remember { mutableStateOf("") }
        var tipSeq by remember { mutableIntStateOf(0) }
        var tipW by remember { mutableIntStateOf(0) }
        var tipH by remember { mutableIntStateOf(0) }

        // —— 待机行为（22.85）：没人碰的时候自己玩，一次一段 ——
        var act by remember { mutableStateOf(PetAct.IDLE) }
        val actProg = remember { Animatable(0f) }
        // 每次点/拖 +1，用来把当前行为打断、重新排队
        var interact by remember { mutableIntStateOf(0) }

        fun say(t: String) {
            bubbleHold = t
            bubble = t
            tipSeq++
        }

        // 初始落点：最后一次拖到的位置；第一次进来放右下角（底栏上方，不挡按钮）
        LaunchedEffect(wPx, hPx) {
            if (placed) return@LaunchedEffect
            val rx = Prefs.str("pet_pos_x").toFloatOrNull()?.coerceIn(0.02f, 0.98f) ?: 0.87f
            val ry = Prefs.str("pet_pos_y").toFloatOrNull()?.coerceIn(0.08f, 0.94f) ?: 0.70f
            px.snapTo((rx * wPx).coerceIn(0f, (wPx - sizePx).coerceAtLeast(0f)))
            py.snapTo((ry * hPx).coerceIn(0f, (hPx - sizePx).coerceAtLeast(0f)))
            placed = true
        }

        // 破壳那一下：原地弹一下 + 一句「我出来了」
        LaunchedEffect(hatched) {
            if (!hatched) return@LaunchedEffect
            if (!PetDaily.needCelebrate()) return@LaunchedEffect
            PetDaily.markCelebrated()
            Haptics.confirm()
            say("${PetDaily.petName(PetDaily.activePet())}出来啦，今天我陪你")
            pop.snapTo(0.55f)
            pop.animateTo(1.24f, spring(dampingRatio = 0.42f, stiffness = 320f))
            pop.animateTo(1f, tween(220))
        }

        // 气泡 2.8 秒自己收；每说一句 +1，重复同一句也能重新计时
        LaunchedEffect(tipSeq) {
            if (bubble == null) return@LaunchedEffect
            delay(2800)
            bubble = null
        }

        // 32 秒没人理 -> 贴到最近的竖边半透明待着（整只还在屏幕里，别藏得看不见）
        LaunchedEffect(touches, hidden) {
            if (hidden) return@LaunchedEffect
            delay(32_000)
            if (hidden) return@LaunchedEffect
            keepX = px.value
            val goLeft = px.value + sizePx * 0.5f < wPx * 0.5f
            val edge = with(densityNow) { 3.dp.toPx() }
            val target = if (goLeft) edge else (wPx - sizePx - edge).coerceAtLeast(edge)
            hidden = true
            launch { px.animateTo(target, tween(280)) }
            fade.animateTo(0.55f, tween(280))
        }

        fun savePos() {
            if (wPx <= 0f || hPx <= 0f) return
            Prefs.put("pet_pos_x", (px.value / wPx).coerceIn(0f, 1f).toString())
            Prefs.put("pet_pos_y", (py.value / hPx).coerceIn(0f, 1f).toString())
        }

        // —— 常态小动画：呼吸、轻晃、上下浮；破壳后幅度大一点；偶尔眨眼 ——
        val idle = rememberInfiniteTransition(label = "petIdle")
        val breath by idle.animateFloat(
            initialValue = 1f,
            targetValue = if (hatched) 1.045f else 1.02f,
            animationSpec = infiniteRepeatable(tween(1500, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "breath",
        )
        val sway by idle.animateFloat(
            initialValue = -3f,
            targetValue = 3f,
            animationSpec = infiniteRepeatable(tween(2400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "sway",
        )
        val bob by idle.animateFloat(
            initialValue = 0f,
            targetValue = if (hatched) -3.5f else -1.6f,
            animationSpec = infiniteRepeatable(tween(1200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "bob",
        )
        var eyesShut by remember { mutableStateOf(false) }
        LaunchedEffect(petId) {
            while (true) {
                delay(2600L + Random.nextLong(2600L))
                eyesShut = true
                delay(160)
                eyesShut = false
            }
        }
        val tapPop = remember { Animatable(1f) }
        val bobPx = with(densityNow) { bob.dp.toPx() }

        // 看满 15 分钟一轮就让它强制伸个懒腰、冒一句提醒（不弹卡，不打断你看）
        var wantStretch by remember { mutableStateOf(false) }
        var restMark by remember { mutableIntStateOf(0) }
        LaunchedEffect(petId) {
            while (true) {
                delay(5_000)
                val min = (WatchRest.watchedMs / 60_000L).toInt()
                if (min < restMark) restMark = 0
                if (min >= restMark + 15) {
                    restMark = min
                    if (!hidden && hatched) {
                        wantStretch = true
                        say("看满 $min 分钟了，起来动动，我陪你伸个腰")
                    }
                }
            }
        }

        // 待机行为调度：闲着 5–10 秒就抽一件事做；贴边收起时不做，点/拖立刻打断
        LaunchedEffect(petId, hatched, hidden, interact, PetSignal.playing, PetSignal.paused) {
            act = PetAct.IDLE
            actProg.snapTo(0f)
            if (hidden) return@LaunchedEffect
            while (true) {
                delay(5200L + Random.nextLong(4800L))
                if (hidden) break
                val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
                val playing = PetSignal.playing
                val paused = PetSignal.paused
                val pool = if (!hatched) {
                    // 蛋阶段只会晃：壳里那位在动
                    listOf(PetAct.WIGGLE, PetAct.WIGGLE)
                } else {
                    val p = mutableListOf(PetAct.READ, PetAct.DRINK, PetAct.STRETCH, PetAct.CHASE)
                    // 深夜（23 点到 6 点）更容易睡；其余时段偶尔打个盹
                    repeat(if (hour < 6 || hour >= 23) 3 else 1) { p += PetAct.SLEEP }
                    // 正在放片：更爱抱着爆米花一起看；刚按暂停就一直歪头看你
                    when {
                        playing -> repeat(3) { p += PetAct.WATCH }
                        paused -> repeat(6) { p += PetAct.TILT }
                        else -> p += PetAct.CHASE
                    }
                    // 已经长大一点了，伸懒腰也比小时候勤快
                    if (PetDaily.scale() > 1.1f) p += PetAct.STRETCH
                    p
                }
                act = if (wantStretch) {
                    wantStretch = false
                    PetAct.STRETCH
                } else {
                    pool.random()
                }
                val dur = when (act) {
                    PetAct.SLEEP -> 4600
                    PetAct.READ -> 5200
                    PetAct.DRINK -> 3400
                    PetAct.STRETCH -> 2400
                    PetAct.WIGGLE -> 1700
                    PetAct.CHASE -> 4200
                    PetAct.WATCH -> 5200
                    PetAct.TILT -> 3000
                    PetAct.IDLE -> 0
                }
                actProg.snapTo(0f)
                actProg.animateTo(1f, tween(dur, easing = LinearEasing))
                act = PetAct.IDLE
                actProg.snapTo(0f)
                delay(700L + Random.nextLong(900L))
            }
        }

        // 气泡：宽度量出来后才敢定位；贴着宠物头顶，靠边时自己往里让
        if (bubble != null) {
            val bw = tipW.toFloat().takeIf { it > 0f } ?: (wPx * 0.55f)
            val bh = tipH.toFloat().takeIf { it > 0f } ?: with(densityNow) { 34.dp.toPx() }
            val centerX = px.value + sizePx * 0.5f
            val left = (centerX - bw * 0.5f).coerceIn(8f, (wPx - bw - 8f).coerceAtLeast(8f))
            val top = (py.value - bh + 4f).coerceAtLeast(4f)
            Box(
                Modifier
                    .offset { IntOffset(left.roundToInt(), top.roundToInt()) }
                    .onSizeChanged { tipW = it.width; tipH = it.height },
            ) {
                DuckTipBubble(
                    text = bubbleHold,
                    tailCenterPx = centerX - left,
                )
            }
        }

        Box(
            Modifier
                .offset { IntOffset(px.value.roundToInt(), py.value.roundToInt()) }
                .size(baseDp)
                .alpha(fade.value)
                .graphicsLayer {
                    scaleX = pop.value * breath * tapPop.value
                    scaleY = pop.value * breath * tapPop.value
                    rotationZ = sway
                    translationY = bobPx
                }
                .pointerInput(petId, hatched) {
                    detectTapGestures(
                        onTap = {
                            Haptics.tick()
                            touches++
                            // 一碰就放下手里的事
                            act = PetAct.IDLE
                            interact++
                            if (hidden) {
                                hidden = false
                                scope.launch {
                                    px.animateTo(
                                        keepX.coerceIn(0f, (wPx - sizePx).coerceAtLeast(0f)),
                                        spring(dampingRatio = 0.55f, stiffness = 520f),
                                    )
                                }
                                scope.launch { fade.animateTo(1f, tween(160)) }
                            }
                            scope.launch {
                                tapPop.snapTo(1.16f)
                                tapPop.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 420f))
                            }
                            say(if (hatched) PetDaily.tip() else PetDaily.eggTip())
                        },
                        onLongPress = {
                            // 只是摸摸头：冒一句，不再弹数据卡片
                            Haptics.longPress()
                            touches++
                            act = PetAct.IDLE
                            interact++
                            say(if (hatched) PetDaily.tip() else PetDaily.eggTip())
                        },
                    )
                }
                .pointerInput(petId, hatched) {
                    detectDragGestures(
                        onDragStart = {
                            touches++
                            act = PetAct.IDLE
                            interact++
                            if (hidden) {
                                hidden = false
                                scope.launch { fade.animateTo(1f, tween(120)) }
                            }
                        },
                        onDrag = { change, drag ->
                            change.consume()
                            scope.launch {
                                px.snapTo(
                                    (px.value + drag.x).coerceIn(
                                        -sizePx * 0.30f,
                                        (wPx - sizePx * 0.70f).coerceAtLeast(0f),
                                    ),
                                )
                                py.snapTo((py.value + drag.y).coerceIn(0f, (hPx - sizePx).coerceAtLeast(0f)))
                            }
                        },
                        onDragEnd = {
                            touches++
                            savePos()
                        },
                        onDragCancel = { savePos() },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                // 在绘制阶段读进度，只重绘不重组
                val t = actProg.value
                when {
                    !hatched -> drawEggAct(size.width, size.height, crack, t, act == PetAct.WIGGLE)
                    act == PetAct.IDLE -> drawPet(petId, size.width, size.height, eyesShut = eyesShut)
                    else -> drawPetAct(petId, size.width, size.height, eyesShut, act, t)
                }
            }
        }
    }
}
