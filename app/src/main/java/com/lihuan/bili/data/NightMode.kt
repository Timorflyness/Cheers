package com.lihuan.bili.data

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import java.util.Calendar

/**
 * 午夜模式：到了设定时间，整窗压一层暗色、首页挂一句「夜深了」。
 *
 * 窗口按「生效时间 → 次日早上 6 点」算，比如设 23:30 就是 23:30–06:00；
 * 凌晨 1 点也还在窗口里，不会一过零点就自己亮回去。
 */
object NightMode {
    /**
     * 设置页点「试一下」时置为 true，AppRoot 看到就立刻弹一次；弹完立刻清掉。
     * 不是计数器，所以不会因为界面重建、重新组合又冒出来一张。
     */
    var previewAsked by mutableStateOf(false)
        private set

    /** 本次运行里已经应答过的那一晚，写盘失败也还能挡住重复弹窗 */
    private var answeredNight: String = ""

    fun requestPreview() {
        previewAsked = true
    }

    fun clearPreview() {
        previewAsked = false
    }

    /** 生效时间的分钟数。自定义时间解析失败时退回 22:30，不至于把提醒时间定错 */
    fun startMinutes(): Int = when (Settings.nightModePreset) {
        "2230" -> 22 * 60 + 30
        "2330" -> 23 * 60 + 30
        "2300" -> 23 * 60
        else -> parseMinutes(Settings.nightModeCustom) ?: (22 * 60 + 30)
    }

    /** 给人看的生效时间：「22:30」 */
    fun startLabel(): String = formatMinutes(startMinutes())

    /**
     * 「这一晚」的编号：晚上算当天的日期，凌晨（0–6 点）还算前一晚。
     * 用来记「今晚已经点过继续观看」，换到第二天晚上就自动作废。
     */
    fun nightId(now: Calendar = Calendar.getInstance()): String {
        val c = now.clone() as Calendar
        if (c.get(Calendar.HOUR_OF_DAY) < 6) c.add(Calendar.DAY_OF_MONTH, -1)
        val y = c.get(Calendar.YEAR)
        val m = c.get(Calendar.MONTH) + 1
        val d = c.get(Calendar.DAY_OF_MONTH)
        return String.format(java.util.Locale.US, "%04d%02d%02d", y, m, d)
    }

    /**
     * 今晚是不是已经应答过（点了继续观看或关机睡觉）。
     * 内存里一份 + 配置里一份，两个任一命中就算答过：
     * 写盘慢一点、被系统杀掉进程、改过生效时间，都不会让弹窗再冒出来。
     */
    fun answeredNow(now: Calendar = Calendar.getInstance()): Boolean {
        val id = nightId(now)
        return answeredNight == id || Settings.nightDismissed == id
    }

    /**
     * 正在设置页里敲自定义时间。期间一律不弹窗，
     * 免得时间还没输完（比如刚敲到「23」）就被当成生效时间打断。
     */
    var editingTime by mutableStateOf(false)
        private set

    fun setEditing(editing: Boolean) {
        editingTime = editing
    }

    /** 撤掉「今晚已应答」，改完生效时间后按新时间重新来 */
    fun clearAnswered() {
        answeredNight = ""
        if (Settings.nightDismissed != "") {
            Settings.nightDismissed = ""
            Settings.persistAll()
        }
    }

    /**
     * 生效时间被改过之后调用。
     * 新时间还没到 → 作废今晚的应答，到点照常弹；
     * 新时间已经过了 → 算今晚已经响过，不再补弹一张，省得刚改完就被弹窗糊一脸。
     */
    fun onScheduleChanged() {
        val now = Calendar.getInstance()
        if (activeNow(now)) markAnswered(now) else clearAnswered()
    }

    /** 应答一次：整晚生效，写到配置里，重启也不再弹 */
    fun markAnswered(now: Calendar = Calendar.getInstance()) {
        val id = nightId(now)
        answeredNight = id
        Settings.nightDismissed = id
        Settings.persistAll()
    }

    /**
     * 下一次该醒来的毫秒数：到生效时间点或早上 6 点，取最近的那个。
     * 离判定点只剩几秒时就睡那几秒，所以弹窗不会拖到下一次轮询（以前最多慢 20 秒）。
     */
    fun millisToNextTick(now: Calendar = Calendar.getInstance()): Long {
        val msOfDay = ((now.get(Calendar.HOUR_OF_DAY) * 60L + now.get(Calendar.MINUTE)) * 60L +
            now.get(Calendar.SECOND)) * 1000L + now.get(Calendar.MILLISECOND)
        val dayMs = 24L * 60 * 60 * 1000
        val targets = longArrayOf(startMinutes() * 60_000L, 6L * 60 * 60_000L)
        val nearest = targets.minOf { t ->
            val d = (t - msOfDay + dayMs) % dayMs
            if (d < 300L) 300L else d
        }
        // 平时 20 秒兜一次，免得手机待机回来时间跳了没跟上
        return nearest.coerceAtMost(20_000L)
    }

    /** 现在是深夜吗（设置没开就一律 false） */
    fun activeNow(now: Calendar = Calendar.getInstance()): Boolean {
        if (!Settings.nightModeOn) return false
        val cur = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        val start = startMinutes()
        return if (start <= 6 * 60) {
            cur in start until 6 * 60
        } else {
            cur >= start || cur < 6 * 60
        }
    }

    /** 解析 "23:15" / "9：05" / "2315"，非法就 null */
    fun parseMinutes(text: String): Int? {
        val s = text.trim().replace('：', ':')
        val h: Int
        val m: Int
        if (s.contains(':')) {
            val parts = s.split(':')
            if (parts.size != 2) return null
            h = parts[0].toIntOrNull() ?: return null
            m = parts[1].toIntOrNull() ?: return null
        } else if (s.length == 3 || s.length == 4) {
            h = s.substring(0, s.length - 2).toIntOrNull() ?: return null
            m = s.substring(s.length - 2).toIntOrNull() ?: return null
        } else {
            return null
        }
        if (h !in 0..23 || m !in 0..59) return null
        return h * 60 + m
    }

    fun formatMinutes(minutes: Int): String {
        val h = (minutes / 60).coerceIn(0, 23)
        val m = (minutes % 60).coerceIn(0, 59)
        return (if (h < 10) "0$h" else "$h") + ":" + (if (m < 10) "0$m" else "$m")
    }

    /** 「关机睡觉」：直接把软件退掉，回到桌面 */
    fun quitApp(context: android.content.Context) {
        val activity = findActivity(context)
        runCatching { activity?.finishAffinity() }
        runCatching {
            activity?.moveTaskToBack(true)
        }
        runCatching {
            android.os.Process.killProcess(android.os.Process.myPid())
        }
    }

    private fun findActivity(context: android.content.Context): android.app.Activity? {
        var ctx: android.content.Context? = context
        while (ctx is android.content.ContextWrapper) {
            if (ctx is android.app.Activity) return ctx
            ctx = ctx.baseContext
        }
        return null
    }
}

/**
 * 跟着时间自己刷新的「现在是不是深夜」。
 * 不再是死板 20 秒一查：算到下一个判定点（生效时间 / 早上 6 点）还差多少毫秒，
 * 到点那一刻立刻刷新，所以弹窗最多慢几十毫秒；平时还是 20 秒兜一次底。
 */
@Composable
fun rememberNightActive(): State<Boolean> {
    val state = remember { mutableStateOf(NightMode.activeNow()) }
    val on = rememberUpdatedState(Settings.nightModeOn)
    val preset = rememberUpdatedState(Settings.nightModePreset)
    val custom = rememberUpdatedState(Settings.nightModeCustom)
    LaunchedEffect(on.value, preset.value, custom.value) {
        while (true) {
            state.value = NightMode.activeNow()
            delay(NightMode.millisToNextTick())
        }
    }
    return state
}
