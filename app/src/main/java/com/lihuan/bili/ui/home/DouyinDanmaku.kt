package com.lihuan.bili.ui.home

import android.webkit.WebView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lihuan.bili.data.DebugLog
import com.lihuan.bili.data.DouyinSign
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * 抖音弹幕。
 *
 * 数据就是网页版播放器自己用的那条：
 *   GET /aweme/v1/web/danmaku/list/?item_id=<aweme_id>&duration=<ms>&aid=6383…
 * 返回里每一条带 text + 出现时间（毫秒）。接口偶尔给别的形状，所以下面是「挑着认」的解析：
 * 只要某个数组里的对象同时有文本字段和时间字段就当弹幕，认不出来就当没有（不会报错）。
 *
 * ★ 24.77：开关在 `Settings.dyDanmaku`（默认开）。关掉之后**连请求都不发** ——
 * 用户提到「看抖音特别耗流量」，弹幕这一趟也是流量，不用就别拉。
 */
internal data class DyDm(val text: String, val at: Long)

internal object DyDmStore {
    private const val DANMAKU = "/aweme/v1/web/danmaku/list/"
    /** 片子 id → 弹幕。整个进程留一份：来回滑不重复请求 */
    private val mem = HashMap<String, List<DyDm>>()
    private val empty = ArrayList<String>()

    fun cached(id: String): List<DyDm>? = mem[id]

    fun put(id: String, list: List<DyDm>) {
        if (mem.size > 60) mem.clear()
        mem[id] = list
        if (list.isEmpty() && empty.size < 200) empty.add(id)
    }

    /** 已经确认这条片子没弹幕：别再问第二次 */
    fun known(id: String): Boolean = empty.contains(id)

    suspend fun load(web: WebView?, id: String, durationMs: Long): List<DyDm> {
        cached(id)?.let { return it }
        if (web == null || id.isBlank()) return emptyList()
        val dur = durationMs.coerceIn(1_000L, 3_600_000L)

        // ★ 24.78：这条接口对签名挑得极狠（跟楼中楼一个脾气）。24.77 那版只发了十来个
        // 手写参数，回的是一片空 —— 界面就是「开关是开的、一条弹幕都没有」。
        // 现在照页面自己的报文来：
        //   1) 抄页面刚发过的那条 /aweme/v1/web/ 的完整参数（webid / uifid / msToken /
        //      verifyFp / fp / browser_* 全在里头），只换 item_id、duration；
        //   2) 让页面自己的签名 SDK 现算一个 a_bogus 挂上去，再用 xhrRaw 发。
        val p = runCatching { DouyinSign.pageApiQuery(web) }.getOrDefault(emptyMap())
            .filterKeys {
                it !in setOf(
                    "item_id", "aweme_id", "duration", "seek_time", "danmaku_quality",
                    "a_bogus", "cursor", "count", "max_cursor", "aweme_type",
                )
            }
            .toMutableMap()
        if (p.isEmpty()) {
            // 页面还没发过 /aweme/ 请求时的兜底参数（跟别处 baseParams 同一套）
            p.putAll(
                mapOf(
                    "device_platform" to "webapp",
                    "aid" to "6383",
                    "channel" to "channel_pc_web",
                    "pc_client_type" to "1",
                    "pc_libra_divert" to "Windows",
                    "version_code" to "190500",
                    "version_name" to "19.5.0",
                    "cookie_enabled" to "true",
                    "screen_width" to "1920",
                    "screen_height" to "1080",
                    "browser_language" to "zh-CN",
                    "browser_platform" to "Win32",
                    "browser_name" to "Chrome",
                    "browser_version" to "124.0.0.0",
                    "browser_online" to "true",
                    "engine_name" to "Blink",
                    "engine_version" to "124.0.0.0",
                    "os_name" to "Windows",
                    "os_version" to "10",
                    "platform" to "PC",
                ),
            )
            runCatching { DouyinSign.msToken(web) }.getOrNull()?.takeIf { it.isNotBlank() }
                ?.let { p["msToken"] = it }
            val fp = runCatching { DouyinSign.verifyFp(web) }.getOrNull().orEmpty()
            if (fp.isNotBlank()) {
                p["verifyFp"] = fp
                p["fp"] = fp
            }
            runCatching { DouyinSign.uifid(web) }.getOrNull()?.takeIf { it.isNotBlank() }
                ?.let { p["uifid"] = it }
            runCatching { DouyinSign.webId(web) }.getOrNull()?.takeIf { it.isNotBlank() }
                ?.let { p["webid"] = it }
        }
        p["item_id"] = id
        p["aweme_id"] = id
        p["duration"] = dur.toString()
        p["seek_time"] = "0"
        p["danmaku_quality"] = "1"

        val qs = p.entries.joinToString("&") { (k, v) ->
            k + "=" + java.net.URLEncoder.encode(v, "UTF-8")
        }
        var text: String? = null
        var how = ""
        // 第一枪：跟页面一样直接带参数发（a_bogus 会被页面钩子补上）
        runCatching { DouyinSign.xhr(web, DANMAKU, p, 8_000) }.getOrNull()?.let {
            text = it
            how = "xhr"
        }
        var out = parse(text)
        // 第二枪：自己把 a_bogus 算出来挂到完整 URL 上（页面 SDK 现签优先，其次本地算）
        if (out.isEmpty()) {
            val url0 = "https://www.douyin.com" + DANMAKU + "?" + qs
            val a = runCatching { DouyinSign.pageABogus(web, url0) }.getOrDefault("")
                .ifBlank { runCatching { DouyinSign.aBogus(web, qs) }.getOrDefault("") }
            if (a.isNotBlank()) {
                runCatching { DouyinSign.xhrRaw(web, url0 + "&a_bogus=" + a, 9_000) }
                    .getOrNull()?.let {
                        text = it
                        how = "signed"
                    }
                out = parse(text)
            }
        }
        DebugLog.log(
            "DM",
            "弹幕 p=${id.takeLast(6)} how=$how 条=${out.size} 返回=${(text ?: "null").take(150)}",
        )
        put(id, out)
        return out
    }

    private fun parse(text: String?): List<DyDm> {
        val o = runCatching { JSONObject(text ?: "") }.getOrNull() ?: return emptyList()
        val arr = o.optJSONArray("danmaku_list")
            ?: o.optJSONArray("data")
            ?: o.optJSONArray("comments")
            ?: o.optJSONArray("danmaku")
            ?: return emptyList()
        val out = ArrayList<DyDm>(arr.length())
        for (i in 0 until arr.length()) {
            val it = arr.optJSONObject(i) ?: continue
            val s = it.optString("text")
                .ifBlank { it.optString("content") }
                .ifBlank { it.optString("danmaku") }
                .trim()
            if (s.isEmpty()) continue
            // 时间：★ 24.79 日志实证 —— 真实字段是 offset_time（毫秒），
            // 24.78 只认 time/time_offset/offset/timepoint，于是回来的 100 多条全被当成「没有时间」扔掉，
            // 界面就是「接口明明有数据、一条弹幕也不显示」
            var at = it.optLong("offset_time", -1L)
            if (at < 0) at = it.optLong("time", -1L)
            if (at < 0) at = it.optLong("time_offset", -1L)
            if (at < 0) at = it.optLong("offset", -1L)
            if (at < 0) at = it.optLong("timepoint", -1L)
            if (at < 0) continue
            // 秒级的时间戳（小于 1 万基本就是秒）统一换成毫秒
            if (at in 1..9_999) at *= 1000
            if (at > 7_200_000) at %= 7_200_000
            out += DyDm(s.take(60), at)
        }
        return out.sortedBy { it.at }
    }
}

/** 排好道的一条弹幕：排好的文本、落在第几道、什么时候从右边进场、真实宽度（像素） */
private class DyShot(val lay: TextLayoutResult, val lane: Int, val start: Long, val tw: Float)

/**
 * 弹幕层：贴在视频画面上，从右往左飘。
 *
 * ★ 24.80：以前是「文字哈希 % 道数」——撞道是必然的，同一道里两条叠在一起就是用户看到的
 * 「有点混乱」。现在改成**排班**：按时间顺序给每条弹幕找一条「前一条已经整个进屋了」的道，
 * 全忙就顺延到最早空出来的那道（宁可在右边多等半拍，也不在画面中间叠字）。
 *
 * ★ 24.81：两处硬伤一起修。
 *  1) 排班用的是「13.6 当汉字宽」——那是 dp，可这里是像素。这块屏 3 倍密度，
 *     一条 30 字的弹幕实际 1100 多像素，我按 400 算，同一条道里留的间隔只有三分之一，
 *     照样叠。现在每条先真量一遍宽度（TextMeasurer），按真实像素排班。
 *  2) 以前每帧 `withFrameMillis` 写一个 state → 每帧重组一整排 BasicText，很吃 CPU。
 *     现在改成一块 Canvas：位置在 draw 阶段读时钟算，只重画不重组、不重新布局。
 */
@Composable
internal fun DyDanmakuLayer(
    rows: List<DyDm>,
    posMs: () -> Long,
    modifier: Modifier = Modifier,
    lanes: Int = 6,
    /** 第一道离顶多少：整屏叠着画时要让开顶部那排按钮，塞进黑边里时贴上去就行 */
    topPad: Dp = 64.dp,
) {
    if (rows.isEmpty()) return
    val clock = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(rows) {
        DebugLog.log("DM", "上屏 ${rows.size} 条")
        // ★ 25.63.104：改成逐帧跟屏幕刷新（60/120Hz）同步推进。
        //   以前 32ms 节流在 60Hz 上会落成 33~50ms 的不规则步进，120Hz 上更乱，
        //   弹幕走起来一顿一顿像在「散射」。位置直接取播放器时钟，不累积误差；
        //   暂停时位置不变，不触发重画。
        while (true) withFrameMillis {
            val p = posMs().toFloat()
            if (p != clock.floatValue) clock.floatValue = p
        }
    }
    val style = remember {
        TextStyle(
            color = Color(0xF5FFFFFF),
            fontSize = 13.sp,
            fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
            // ★ 25.63.104：原来 3px 大模糊阴影叠在亚像素文字上，一动就是一层灰边
            //   （用户说的「散射」感）。改成干净的 1.2px 硬投影，字缘清楚不糊。
            shadow = Shadow(
                color = Color(0xE6000000),
                offset = Offset(1.2f, 1.2f),
                blurRadius = 0f,
            ),
        )
    }
    val measurer = rememberTextMeasurer(cacheSize = 512)
    BoxWithConstraints(modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val density = LocalDensity.current
        val laneH = with(density) { 25.dp.toPx() }
        val top = with(density) { topPad.toPx() }
        // 统一速度：从右边进屋到整个出左边大约 7 秒，跟屏幕宽度联动
        val dx = (w + 90f) / 6_900f
        // 每条只量一次；宽度是真实的像素宽，排班就按这个来
        val laid = remember(rows, style) {
            rows.map { d ->
                d.at to measurer.measure(
                    // ★ 24.87：弹幕里的「[捂脸]」「[赞]」这种表情名，接口给的是纯文字。
                    // 以前原样画出来就是一堆方括号，现在和评论区同一套映射表换成 Unicode 表情
                    AnnotatedString(dyDmEmoji(d.text)),
                    style = style,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        // 同一条道上前后两条至少隔开 ~24dp，不再首尾贴成一长串
        val gapPx = with(density) { 24.dp.toPx() }
        val shots = remember(laid, dx, gapPx) { dySchedule(laid, lanes, dx, gapPx) }
        Canvas(Modifier.fillMaxSize()) {
            val ny = clock.floatValue
            for (s in shots) {
                if (s.start > ny) continue
                // 取整到整像素：亚像素平移会让 13sp 的小字不断重采样，看起来发虚发闪
                val x = (w - (ny - s.start) * dx).roundToInt().toFloat()
                if (x > w || x + s.tw < 0f) continue
                drawText(s.lay, topLeft = Offset(x, (top + s.lane * laneH).roundToInt().toFloat()))
            }
        }
    }
}

/**
 * 排班：按时间顺序把每条弹幕塞进一道。
 * 同一道里，下一条必须等上一条的尾巴也进了画面（否则就叠在一起了），
 * 排不开就顺延 —— 弹幕晚半秒出现，比两条糊成一团强。
 */
private fun dySchedule(
    laid: List<Pair<Long, TextLayoutResult>>,
    lanes: Int,
    dx: Float,
    gap: Float,
): List<DyShot> {
    if (dx <= 0f || lanes <= 0) return emptyList()
    val free = FloatArray(lanes) { -1e9f }
    val out = ArrayList<DyShot>(laid.size)
    for ((at, lay) in laid) {
        val tw = lay.size.width.toFloat() + gap
        var pick = -1
        for (i in 0 until lanes) {
            if (free[i] <= at) {
                pick = i
                break
            }
        }
        if (pick < 0) {
            var m = 0
            for (i in 1 until lanes) if (free[i] < free[m]) m = i
            pick = m
        }
        val start = maxOf(at.toFloat(), free[pick])
        out += DyShot(lay, pick, start.toLong(), tw)
        // 这一道要等它的尾巴完全进屋，才允许下一条进场
        free[pick] = start + tw / dx
    }
    return out
}
/** ★ 24.87：弹幕里的 [表情名] → Unicode 表情（和评论区同一张映射表） */
internal fun dyDmEmoji(raw: String): String {
    if (raw.indexOf('[') < 0) return raw
    return runCatching {
        Regex("\\[([^\\[\\]]{1,8})]").replace(raw) { m ->
            DouyinEmoji.of(m.groupValues[1]) ?: m.value
        }
    }.getOrDefault(raw)
}
