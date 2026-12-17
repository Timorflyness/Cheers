package com.lihuan.bili.data

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 本地观看数据：只记"真的在播"的秒数。
 *
 * 维度：天 / 小时 / 星期×小时 / UP 主 / 观看形态（横屏·竖屏）/ 网络 / 清晰度 / 视频。
 * 只存在这台手机上，不上传、不依赖账号；每 30 秒或退到后台落一次盘。
 */
object WatchStats {

    private const val KEY_DAYS = "ws_days_v1"
    private const val KEY_HOURS = "ws_hours_v1"
    private const val KEY_UPS = "ws_ups_v1"
    private const val KEY_SEEDED = "ws_seeded_v1"
    private const val KEY_HEAT = "ws_heat_v1"
    private const val KEY_MODES = "ws_modes_v1"
    private const val KEY_NETS = "ws_nets_v1"
    private const val KEY_QNS = "ws_qns_v1"
    private const val KEY_COUNT = "ws_count_v1"
    private const val KEY_VIDEOS = "ws_videos_v1"

    private val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
    private val days = LinkedHashMap<String, Long>()   // yyyy-MM-dd -> 秒
    private val hours = LongArray(24)
    private val heat = LongArray(7 * 24)               // 周一=0 … 周日=6，× 24 小时
    private val ups = LinkedHashMap<String, Long>()    // UP 名 -> 秒
    private val modes = LinkedHashMap<String, Long>()  // landscape / portrait
    private val nets = LinkedHashMap<String, Long>()   // wifi / cell
    private val qns = LinkedHashMap<Int, Long>()       // 清晰度 -> 秒
    private val videos = LinkedHashMap<String, Long>() // bvid -> 秒
    private val titles = HashMap<String, String>()     // bvid -> 标题
    private var starts = 0
    private var completes = 0
    private var loaded = false
    private var dirty = false
    private var lastFlush = 0L
    private var ctx: Context? = null

    fun attach(context: Context) {
        ctx = context.applicationContext
    }

    private fun load() {
        if (loaded) return
        loaded = true
        runCatching {
            Prefs.str(KEY_DAYS).split(';').forEach { one ->
                val i = one.indexOf('=')
                if (i > 0) {
                    val k = one.substring(0, i)
                    val v = one.substring(i + 1).toLongOrNull() ?: 0L
                    if (k.isNotBlank() && v > 0) days[k] = v
                }
            }
        }
        runCatching {
            Prefs.str(KEY_HOURS).split(',').forEachIndexed { index, v ->
                if (index in 0..23) hours[index] = v.toLongOrNull() ?: 0L
            }
        }
        runCatching {
            Prefs.str(KEY_UPS).split(';').forEach { one ->
                val i = one.lastIndexOf('=')
                if (i > 0) {
                    val k = one.substring(0, i)
                    val v = one.substring(i + 1).toLongOrNull() ?: 0L
                    if (k.isNotBlank() && v > 0) ups[k] = v
                }
            }
        }
        runCatching {
            Prefs.str(KEY_HEAT).split(',').forEachIndexed { index, v ->
                if (index in heat.indices) heat[index] = v.toLongOrNull() ?: 0L
            }
        }
        runCatching {
            Prefs.str(KEY_MODES).split(';').forEach { one ->
                val i = one.indexOf('=')
                if (i > 0) modes[one.substring(0, i)] = one.substring(i + 1).toLongOrNull() ?: 0L
            }
        }
        runCatching {
            Prefs.str(KEY_NETS).split(';').forEach { one ->
                val i = one.indexOf('=')
                if (i > 0) nets[one.substring(0, i)] = one.substring(i + 1).toLongOrNull() ?: 0L
            }
        }
        runCatching {
            Prefs.str(KEY_QNS).split(';').forEach { one ->
                val i = one.indexOf('=')
                if (i > 0) {
                    val k = one.substring(0, i).toIntOrNull() ?: return@forEach
                    qns[k] = one.substring(i + 1).toLongOrNull() ?: 0L
                }
            }
        }
        runCatching {
            Prefs.str(KEY_COUNT).split(';').forEach { one ->
                val i = one.indexOf('=')
                if (i > 0) {
                    val v = one.substring(i + 1).toIntOrNull() ?: 0
                    when (one.substring(0, i)) {
                        "s" -> starts = v
                        "c" -> completes = v
                    }
                }
            }
        }
        runCatching {
            Prefs.str(KEY_VIDEOS).split(';').forEach { one ->
                val i = one.indexOf('=')
                if (i > 0) {
                    val bvid = one.substring(0, i)
                    val rest = one.substring(i + 1)
                    val cut = rest.indexOf('~')
                    val sec = (if (cut > 0) rest.substring(0, cut) else rest).toLongOrNull() ?: 0L
                    val title = if (cut > 0) rest.substring(cut + 1) else ""
                    if (bvid.isNotBlank() && sec > 0) {
                        videos[bvid] = sec
                        if (title.isNotBlank()) titles[bvid] = title
                    }
                }
            }
        }
    }

    private fun netKey(): String = runCatching {
        val c = ctx
        if (c != null && Net.isUnmetered(c)) "wifi" else "cell"
    }.getOrDefault("cell")

    /** 播放器每跳一次拍子就 +seconds：调用方自己保证只在真正播放时调用。 */
    fun add(
        seconds: Long,
        upName: String?,
        mode: String? = null,
        qn: Int = 0,
        bvid: String? = null,
        title: String? = null,
    ) {
        if (seconds <= 0L) return
        load()
        val cal = Calendar.getInstance()
        val day = dayFmt.format(cal.time)
        days[day] = (days[day] ?: 0L) + seconds
        val hour = cal.get(Calendar.HOUR_OF_DAY).coerceIn(0, 23)
        hours[hour] += seconds
        // Calendar: 周日=1 … 周六=7 -> 周一=0 … 周日=6
        val dow = ((cal.get(Calendar.DAY_OF_WEEK) + 5) % 7)
        heat[dow * 24 + hour] += seconds
        val up = upName?.trim().orEmpty().ifBlank { "未知 UP" }
        ups[up] = (ups[up] ?: 0L) + seconds
        if (!mode.isNullOrBlank()) modes[mode] = (modes[mode] ?: 0L) + seconds
        val nk = netKey()
        nets[nk] = (nets[nk] ?: 0L) + seconds
        if (qn > 0) qns[qn] = (qns[qn] ?: 0L) + seconds
        if (!bvid.isNullOrBlank()) {
            videos[bvid] = (videos[bvid] ?: 0L) + seconds
            if (!title.isNullOrBlank()) titles[bvid] = title
        }
        dirty = true
        val now = System.currentTimeMillis()
        if (now - lastFlush > 30_000L) flush()
    }

    /** 一条视频真正开始播（用于完播率的分母）。 */
    fun start() {
        load()
        starts += 1
        dirty = true
    }

    /** 一条视频播到结尾（完播率的分子）。 */
    fun complete() {
        load()
        completes += 1
        dirty = true
    }

    fun flush() {
        if (!dirty) return
        dirty = false
        lastFlush = System.currentTimeMillis()
        runCatching {
            Prefs.put(KEY_DAYS, days.entries.joinToString(";") { "${it.key}=${it.value}" })
            Prefs.put(KEY_HOURS, hours.joinToString(",") { it.toString() })
            Prefs.put(KEY_UPS, ups.entries.joinToString(";") { "${it.key}=${it.value}" })
            Prefs.put(KEY_HEAT, heat.joinToString(",") { it.toString() })
            Prefs.put(KEY_MODES, modes.entries.joinToString(";") { "${it.key}=${it.value}" })
            Prefs.put(KEY_NETS, nets.entries.joinToString(";") { "${it.key}=${it.value}" })
            Prefs.put(KEY_QNS, qns.entries.joinToString(";") { "${it.key}=${it.value}" })
            Prefs.put(KEY_COUNT, "s=$starts;c=$completes")
            // 只留时长最长的 40 条，别把 Prefs 撑大
            val keep = videos.entries.sortedByDescending { it.value }.take(40)
            Prefs.put(
                KEY_VIDEOS,
                keep.joinToString(";") {
                    val t = titles[it.key].orEmpty().replace(';', ' ').replace('~', ' ')
                    "${it.key}=${it.value}~$t"
                },
            )
        }
    }

    /** 近 n 天（含今天），从早到晚。 */
    fun recentDays(n: Int): List<Pair<String, Long>> {
        load()
        val out = ArrayList<Pair<String, Long>>(n)
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, -(n - 1))
        repeat(n) {
            val key = dayFmt.format(cal.time)
            out.add(key to (days[key] ?: 0L))
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return out
    }

    fun today(): Long = recentDays(1).firstOrNull()?.second ?: 0L

    fun week(): Long = recentDays(7).sumOf { it.second }

    /** 上一个 7 天（不含最近 7 天）。 */
    fun prevWeek(): Long {
        load()
        var sum = 0L
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, -7)
        repeat(7) {
            sum += days[dayFmt.format(cal.time)] ?: 0L
            cal.add(Calendar.DAY_OF_YEAR, -1)
        }
        return sum
    }

    fun total(): Long {
        load()
        return days.values.sum()
    }

    fun activeDays(): Int {
        load()
        return days.count { it.value >= 60L }
    }

    /** 连续观看天数（今天没看也算断，和做事类 App 的连击一个口径）。 */
    fun streak(): Int {
        load()
        var n = 0
        val cal = Calendar.getInstance()
        while (true) {
            val key = dayFmt.format(cal.time)
            val sec = days[key] ?: 0L
            if (sec < 60L) break
            n += 1
            cal.add(Calendar.DAY_OF_YEAR, -1)
        }
        return n
    }

    fun hourHistogram(): LongArray {
        load()
        return hours.copyOf()
    }

    /** 7×24：周一=0 … 周日=6，每行 24 个小时。 */
    fun heatmap(): LongArray {
        load()
        return heat.copyOf()
    }

    fun modeSeconds(): Map<String, Long> {
        load()
        return modes.toMap()
    }

    fun netSeconds(): Map<String, Long> {
        load()
        return nets.toMap()
    }

    fun qnSeconds(): List<Pair<Int, Long>> {
        load()
        return qns.entries.sortedByDescending { it.value }.map { it.key to it.value }
    }

    fun startCount(): Int {
        load()
        return starts
    }

    fun completeCount(): Int {
        load()
        return completes
    }

    fun topUps(limit: Int = 8): List<Pair<String, Long>> {
        load()
        return ups.entries.sortedByDescending { it.value }.take(limit).map { it.key to it.value }
    }

    fun topVideos(limit: Int = 6): List<Triple<String, String, Long>> {
        load()
        return videos.entries.sortedByDescending { it.value }.take(limit).map {
            Triple(it.key, titles[it.key].orEmpty().ifBlank { it.key }, it.value)
        }
    }

    fun dayAverage(n: Int = 14): Long {
        val list = recentDays(n)
        val active = list.count { it.second >= 60L }
        val sum = list.sumOf { it.second }
        return if (active <= 0) 0L else sum / active
    }

    /** 按清晰度估算已看流量（只用来看量级，不追求和运营商账单一致）。 */
    fun estimatedBytes(): Long {
        load()
        var bytes = 0.0
        qns.forEach { (qn, sec) ->
            val mbps = when {
                qn >= 120 -> 9.0
                qn >= 116 -> 7.0
                qn >= 112 -> 5.0
                qn >= 80 -> 2.6
                qn >= 74 -> 1.6
                qn >= 64 -> 1.1
                qn >= 32 -> 0.55
                else -> 0.35
            }
            bytes += sec * mbps * 1_000_000.0 / 8.0
        }
        return bytes.toLong()
    }

    /**
     * 首次打开面板时，用服务端观看历史补一段"以前的数据"，免得新装上是空的。
     * 历史里只有「上次看到哪一秒」，拿它当这条视频的观看时长近似值，
     * 且只补今天以前的记录，不和本地实时累加重复计。
     */
    suspend fun backfillFromHistory() {
        load()
        if (Prefs.bool(KEY_SEEDED, false)) return
        if (!Session.isLogin) return
        var max = 0L
        var viewAt = 0L
        var pages = 0
        var added = 0
        val todayKey = dayFmt.format(Date())
        while (pages < 6) {
            pages += 1
            val list = runCatching { BiliApi.history(max, viewAt) }.getOrDefault(emptyList())
            if (list.isEmpty()) break
            for (v in list) {
                val at = v.pubDate
                if (at <= 0L) continue
                val date = Date(at * 1000L)
                val key = dayFmt.format(date)
                if (key == todayKey) continue
                val sec = v.views.coerceAtMost(v.durationSec.toLong()).coerceAtLeast(0L)
                if (sec <= 0L) continue
                days[key] = (days[key] ?: 0L) + sec
                val cal = Calendar.getInstance().apply { time = date }
                val hour = cal.get(Calendar.HOUR_OF_DAY).coerceIn(0, 23)
                hours[hour] += sec
                heat[((cal.get(Calendar.DAY_OF_WEEK) + 5) % 7) * 24 + hour] += sec
                val up = v.upName.trim().ifBlank { "未知 UP" }
                ups[up] = (ups[up] ?: 0L) + sec
                if (v.bvid.isNotBlank()) {
                    videos[v.bvid] = (videos[v.bvid] ?: 0L) + sec
                    if (v.title.isNotBlank()) titles[v.bvid] = v.title
                }
                added += 1
            }
            val last = list.lastOrNull() ?: break
            max = last.kid.takeIf { it > 0L } ?: break
            viewAt = last.pubDate.takeIf { it > 0L } ?: break
        }
        Prefs.put(KEY_SEEDED, true)
        if (added > 0) {
            dirty = true
            flush()
        }
        DebugLog.log("STATS", "历史回填 $added 条 页数=$pages")
    }
}
