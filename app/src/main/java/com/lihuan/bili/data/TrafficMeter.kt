package com.lihuan.bili.data

import android.app.Activity
import android.app.Application
import android.net.TrafficStats
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * 「抖新 → 更多 → 流量统计」的数据源。
 *
 * 这里只做四本账，口径都写在字段注释里，互相能对得上：
 *  1. **系统流量**：`TrafficStats.getUidRxBytes/TxBytes(本 App uid)`，内核按 UID 记的收发字节，
 *     和手机设置里的「流量使用」同一个来源 —— 视频、接口、WebView、图片、后台全在里面。
 *  2. **视频流量**：抖新播放器的上游网络数据源读了多少字节（只记真正走网的，缓存命中的不算）。
 *     每读一个字节就累加，跟系统口径能逐条对账。
 *  3. **抖音取数接口**：`Dy2Api.fetchText` 从抖音页面里取回来的 JSON 大小（推荐流、评论、
 *     关注态、搜索……），单独记一栏，看接口占了多少。
 *  4. **后台流量**：每 2 秒采样一次 UID 流量，采样时 App 不在前台（没有任何 Activity
 *     started）就把这段增量记到后台账上；前台/后台的分界用 ActivityLifecycleCallbacks 判定。
 *
 * 「今日」按自然日（LocalDate）滚动，跨重启会从 Prefs 恢复，开机/跨天自动清零基线；
 * 「本次抖音」是进入抖新分区那一刻的快照，退出后冻结保留。
 */
object TrafficMeter {

    /** 给 UI 用的一屏快照（全部只读） */
    data class Stats(
        val uidOk: Boolean,
        /** 自开机累计（收/发） */
        val bootRx: Long,
        val bootTx: Long,
        /** 今日（收/发） */
        val dayRx: Long,
        val dayTx: Long,
        /** 进程启动以来（收/发） */
        val appRx: Long,
        val appTx: Long,
        /** 今日：视频网络字节、抖音接口字节、B站/直播等其他视频、后台上传下载、缓存省下 */
        val dayVideo: Long,
        val dayOtherVideo: Long,
        val dayVideoRead: Long,
        val dayApi: Long,
        val dayBgRx: Long,
        val dayBgTx: Long,
        /** 进程累计 */
        val allVideo: Long,
        val allApi: Long,
        /** 本次抖音（进入分区起的增量） */
        val sessionSysRx: Long,
        val sessionSysTx: Long,
        val sessionVideo: Long,
        val sessionApi: Long,
        val sessionBgRx: Long,
        val sessionBgTx: Long,
        val sessionRead: Long,
        val sessionMs: Long,
        /** ★ 25.63.87：同一段时间整机网卡收了多少（用来判断 UID 口径是否虚高） */
        val sessionTotalRx: Long,
        /** 其他 OkHttp 通道（B站接口/图片，仅进程内统计，作参考） */
        val netOther: Long,
        val netImage: Long,
        /** ★ 25.63.83：本次会话里 B 站视频 / 图片各自走了多少（用来摊平「其余」那一坨） */
        val sessionOtherVideo: Long,
        val sessionImage: Long,
        /** ★ 25.63.84：本次会话里所有 OkHttp 请求合计（B站接口/封面/头像/评论图，含图片） */
        val sessionNetOther: Long,
        val topHosts: String,
        /** ★ 25.63.37：取数页拦下的网页视频/分段请求数 */
        val webMediaBlocked: Long,
        /** ★ 25.63.39：取数页拦下的页面杂项请求数（推荐流/埋点/图片/字体等） */
        val webOtherBlocked: Long,
    )

    private const val KEY_DAY = "tm_day"
    private const val KEY_BOOT = "tm_boot_elapsed"
    private const val KEY_BASE_RX = "tm_base_rx"
    private const val KEY_BASE_TX = "tm_base_tx"
    private const val KEY_VIDEO = "tm_video"
    private const val KEY_OTHER_VIDEO = "tm_other_video"
    private const val KEY_READ = "tm_video_read"
    private const val KEY_API = "tm_api"
    private const val KEY_BG_RX = "tm_bg_rx"
    private const val KEY_BG_TX = "tm_bg_tx"

    private val bootRx = AtomicLong(0)        // 进程启动时的 UID 值（也算进程累计基线）
    private val bootTx = AtomicLong(0)
    private val appStartAt = AtomicLong(0)

    private val webMediaBlocked = AtomicLong(0)

    private val pVideo = AtomicLong(0)
    private val pRead = AtomicLong(0)
    private val pApi = AtomicLong(0)
    private val pOtherVideo = AtomicLong(0)

    private val dVideo = AtomicLong(0)
    private val dRead = AtomicLong(0)
    private val dApi = AtomicLong(0)
    private val dOtherVideo = AtomicLong(0)
    private val dBgRx = AtomicLong(0)
    private val dBgTx = AtomicLong(0)

    private val startedCount = AtomicInteger(0)
    private val lastSampleRx = AtomicLong(-1)
    private val lastSampleTx = AtomicLong(-1)

    @Volatile private var dayKey = ""
    @Volatile private var dayBaseRx = -1L
    @Volatile private var dayBaseTx = -1L
    @Volatile private var lastSaveAt = 0L
    @Volatile private var attached = false

    // 本次抖音
    @Volatile private var sessionOn = false
    @Volatile private var sessionAt = 0L
    @Volatile private var sBaseRx = 0L
    @Volatile private var sBaseTx = 0L
    @Volatile private var sBaseVideo = 0L
    @Volatile private var sBaseApi = 0L
    @Volatile private var sBaseRead = 0L
    @Volatile private var sBaseBgRx = 0L
    @Volatile private var sBaseBgTx = 0L
    // 25.63.83：本次会话里 B 站视频 / 图片各占多少
    @Volatile private var sBaseOtherVideo = 0L
    @Volatile private var sBaseImage = 0L
    @Volatile private var sBaseNetOther = 0L
    // 25.63.87：整机网卡基线（对照 UID 口径用）
    @Volatile private var sBaseTotalRx = 0L
    // 退出后的冻结值
    @Volatile private var fSysRx = 0L
    @Volatile private var fSysTx = 0L
    @Volatile private var fVideo = 0L
    @Volatile private var fApi = 0L
    @Volatile private var fRead = 0L
    @Volatile private var fBgRx = 0L
    @Volatile private var fBgTx = 0L
    @Volatile private var fMs = 0L

    private fun today(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    private fun rxNow(): Long = runCatching { TrafficStats.getUidRxBytes(Process.myUid()) }.getOrDefault(-1L)
    private fun txNow(): Long = runCatching { TrafficStats.getUidTxBytes(Process.myUid()) }.getOrDefault(-1L)

    /** 在 Application.onCreate 里调一次 */
    fun attach(app: Application) {
        if (attached) return
        attached = true
        appStartAt.set(System.currentTimeMillis())
        runCatching { bootRx.set(rxNow()); bootTx.set(txNow()) }
        loadToday()
        lastSampleRx.set(bootRx.get())
        lastSampleTx.set(bootTx.get())

        runCatching {
            app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
                override fun onActivityCreated(a: Activity, b: Bundle?) {}
                override fun onActivityStarted(a: Activity) {
                    sampleNow() // 先把刚才后台那一段算进后台账，再标记回前台
                    startedCount.incrementAndGet()
                }
                override fun onActivityResumed(a: Activity) {}
                override fun onActivityPaused(a: Activity) {}
                override fun onActivityStopped(a: Activity) {
                    val n = startedCount.decrementAndGet().coerceAtLeast(0)
                    if (n == 0) sampleNow()
                }
                override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
                override fun onActivityDestroyed(a: Activity) {
                    startedCount.updateAndGet { if (it < 0) 0 else it }
                }
            })
        }

        // 后台采样：App 活着就每 2 秒看一次 UID 增量；在后台就记入后台账
        Thread({
            while (true) {
                runCatching { Thread.sleep(2_000L) }
                runCatching { sampleNow() }
            }
        }, "traffic-meter").apply { isDaemon = true; start() }
    }

    @Synchronized
    private fun loadToday() {
        val today = today()
        val savedDay = Prefs.str(KEY_DAY, "")
        val curRx = rxNow()
        val curTx = txNow()
        val elapsed = SystemClock.elapsedRealtime()
        val savedBoot = Prefs.long(KEY_BOOT, 0L)
        val savedBaseRx = Prefs.long(KEY_BASE_RX, -1L)
        val savedBaseTx = Prefs.long(KEY_BASE_TX, -1L)
        val rebooted = savedBoot > 0L && elapsed + 10_000L < savedBoot
        val uidReset = curRx >= 0L && savedBaseRx > 0L && curRx + 1024L < savedBaseRx

        if (savedDay != today || rebooted || uidReset || savedBaseRx < 0L) {
            dayKey = today
            dayBaseRx = curRx.coerceAtLeast(0L)
            dayBaseTx = curTx.coerceAtLeast(0L)
            dVideo.set(0)
            dRead.set(0)
            dApi.set(0)
            dOtherVideo.set(0)
            dBgRx.set(0)
            dBgTx.set(0)
            saveToday(true)
        } else {
            dayKey = savedDay
            dayBaseRx = savedBaseRx
            dayBaseTx = if (savedBaseTx >= 0L) savedBaseTx else curTx.coerceAtLeast(0L)
            dVideo.set(Prefs.long(KEY_VIDEO, 0L))
            dRead.set(Prefs.long(KEY_READ, 0L))
            dApi.set(Prefs.long(KEY_API, 0L))
            dOtherVideo.set(Prefs.long(KEY_OTHER_VIDEO, 0L))
            dBgRx.set(Prefs.long(KEY_BG_RX, 0L))
            dBgTx.set(Prefs.long(KEY_BG_TX, 0L))
        }
    }

    /** 跨天/重启检查 + 落盘 */
    @Synchronized
    private fun ensureDay() {
        val today = today()
        if (dayKey != today) {
            val curRx = rxNow()
            val curTx = txNow()
            dayKey = today
            dayBaseRx = curRx.coerceAtLeast(0L)
            dayBaseTx = curTx.coerceAtLeast(0L)
            dVideo.set(0)
            dRead.set(0)
            dApi.set(0)
            dOtherVideo.set(0)
            dBgRx.set(0)
            dBgTx.set(0)
            saveToday(true)
        }
    }

    @Synchronized
    private fun saveToday(force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastSaveAt < 5_000L) return
        lastSaveAt = now
        Prefs.put(KEY_DAY, dayKey)
        Prefs.put(KEY_BOOT, now)
        Prefs.put(KEY_BASE_RX, dayBaseRx)
        Prefs.put(KEY_BASE_TX, dayBaseTx)
        Prefs.put(KEY_VIDEO, dVideo.get())
        Prefs.put(KEY_READ, dRead.get())
        Prefs.put(KEY_API, dApi.get())
        Prefs.put(KEY_OTHER_VIDEO, dOtherVideo.get())
        Prefs.put(KEY_BG_RX, dBgRx.get())
        Prefs.put(KEY_BG_TX, dBgTx.get())
    }

    /** 读一次 UID 增量：后台记后台账；不管前后台都更新采样基线 */
    @Synchronized
    fun sampleNow() {
        if (!attached) return
        ensureDay()
        val rx = rxNow()
        val tx = txNow()
        if (rx < 0L || tx < 0L) return
        val prx = lastSampleRx.get()
        val ptx = lastSampleTx.get()
        if (prx >= 0L && ptx >= 0L && rx >= prx && tx >= ptx) {
            val drx = rx - prx
            val dtx = tx - ptx
            if (startedCount.get() <= 0) {
                if (drx > 0) dBgRx.addAndGet(drx)
                if (dtx > 0) dBgTx.addAndGet(dtx)
            }
        }
        lastSampleRx.set(rx)
        lastSampleTx.set(tx)
        saveToday()
    }

    // ── 各分类累加口 ─────────────────────────────────────────────────────────

    /** 视频流真正走网络的字节（缓存命中不经过这里） */
    fun addVideoNet(n: Long) {
        if (n <= 0L) return
        pVideo.addAndGet(n)
        dVideo.addAndGet(n)
    }

    /** 视频数据源读出的总字节（含缓存命中，用来算「缓存省下多少」） */
    fun addVideoRead(n: Long) {
        if (n <= 0L) return
        pRead.addAndGet(n)
        dRead.addAndGet(n)
    }

    /** 抖音取数接口回包字节（页面 fetch 拿回来的 JSON 长度） */
    fun addDouyinApi(n: Long) {
        if (n <= 0L) return
        pApi.addAndGet(n)
        dApi.addAndGet(n)
    }

    /** ★ 25.63.40：B站/直播等其他播放器真正走网的字节，单独一栏，别再混进「其他/未归类」 */
    fun addOtherVideoNet(n: Long) {
        if (n <= 0L) return
        pOtherVideo.addAndGet(n)
        dOtherVideo.addAndGet(n)
    }

    /** ★ 25.63.40：App 是否在前台（WebView 后台断网用） */
    fun isForeground(): Boolean = startedCount.get() > 0

    /** ★ 25.63.37：取数页在请求层拦下的视频/分段请求（按次计数，不按字节） */
    fun addBlockedWebMedia() {
        webMediaBlocked.incrementAndGet()
    }

    // ★ 25.63.82：隐藏取数页（PC 版抖音）自己的页面资源字节 —— JS chunk / CSS / 页面接口。
    //   这部分走 WebView 内部网络栈，不经过我们的 OkHttp，所以以前只在「系统口径」里体现，
    //   用户看到「系统 60MB、视频 20MB」就会有 30 多 MB 说不清。
    //   现在由页面里的 performance.getEntriesByType('resource') 汇总 transferSize 回报，
    //   取历史最大值（页面只增不减），「更多」面板里单独列一行。
    private val webPageMax = java.util.concurrent.atomic.AtomicLong(0L)

    fun noteWebPageTotal(total: Long) {
        if (total <= 0L) return
        var cur = webPageMax.get()
        while (total > cur) {
            if (webPageMax.compareAndSet(cur, total)) return
            cur = webPageMax.get()
        }
    }

    fun webPageTotal(): Long = webPageMax.get()

    // ── 本次抖音 ─────────────────────────────────────────────────────────────

    @Synchronized
    fun markDouyinStart() {
        if (sessionOn) return
        sessionOn = true
        sessionAt = System.currentTimeMillis()
        val rx = rxNow()
        val tx = txNow()
        sBaseRx = if (rx >= 0L) rx else dayBaseRx + (dVideo.get() + dApi.get())
        sBaseTx = if (tx >= 0L) tx else dayBaseTx
        sBaseVideo = pVideo.get()
        sBaseApi = pApi.get()
        sBaseRead = pRead.get()
        sBaseBgRx = dBgRx.get()
        sBaseBgTx = dBgTx.get()
        sBaseOtherVideo = pOtherVideo.get()
        // ★ 25.63.87：按域名的账每次都从零起，面板上那行 TopHost 才是「本次」的，不掺历史
        runCatching { NetBytes.reset() }
        sBaseImage = 0L
        sBaseNetOther = 0L
        sBaseTotalRx = runCatching { android.net.TrafficStats.getTotalRxBytes() }.getOrDefault(0L)
    }

    @Synchronized
    fun markDouyinEnd() {
        if (!sessionOn) return
        val rx = rxNow()
        val tx = txNow()
        fSysRx = if (rx >= 0L) (rx - sBaseRx).coerceAtLeast(0L) else 0L
        fSysTx = if (tx >= 0L) (tx - sBaseTx).coerceAtLeast(0L) else 0L
        fVideo = (pVideo.get() - sBaseVideo).coerceAtLeast(0L)
        fApi = (pApi.get() - sBaseApi).coerceAtLeast(0L)
        fRead = (pRead.get() - sBaseRead).coerceAtLeast(0L)
        fBgRx = (dBgRx.get() - sBaseBgRx).coerceAtLeast(0L)
        fBgTx = (dBgTx.get() - sBaseBgTx).coerceAtLeast(0L)
        fMs = (System.currentTimeMillis() - sessionAt).coerceAtLeast(0L)
        sessionOn = false
        saveToday(true)
        runCatching {
            DebugLog.log(
                "TRAFFIC",
                "本次抖音 ${fMs / 1000}s 系统=${(fSysRx + fSysTx) / 1024}KB" +
                    " 视频=${fVideo / 1024}KB 接口=${fApi / 1024}KB" +
                    " 后台=${(fBgRx + fBgTx) / 1024}KB 缓存省=${(fRead - fVideo).coerceAtLeast(0L) / 1024}KB",
            )
        }
    }

    /** 重置今日 + 本次抖音的统计（方便改完设置后重新对比） */
    @Synchronized
    fun resetAll() {
        ensureDay()
        val rx = rxNow()
        val tx = txNow()
        dayBaseRx = rx.coerceAtLeast(0L)
        dayBaseTx = tx.coerceAtLeast(0L)
        dVideo.set(0)
        dRead.set(0)
        dApi.set(0)
        dOtherVideo.set(0)
        dBgRx.set(0)
        dBgTx.set(0)
        if (sessionOn) {
            sBaseRx = dayBaseRx
            sBaseTx = dayBaseTx
            sBaseVideo = pVideo.get()
            sBaseApi = pApi.get()
            sBaseRead = pRead.get()
            sBaseBgRx = 0L
            sBaseBgTx = 0L
            sessionAt = System.currentTimeMillis()
        }
        saveToday(true)
        DebugLog.log("TRAFFIC", "流量统计已重置")
    }

    fun snapshot(): Stats {
        ensureDay()
        val rx = rxNow()
        val tx = txNow()
        val uidOk = rx >= 0L && tx >= 0L
        val brx = bootRx.get()
        val btx = bootTx.get()
        val appRx = if (uidOk && brx >= 0L) (rx - brx).coerceAtLeast(0L) else 0L
        val appTx = if (uidOk && btx >= 0L) (tx - btx).coerceAtLeast(0L) else 0L
        val dayRx = if (uidOk) (rx - dayBaseRx).coerceAtLeast(0L) else 0L
        val dayTx = if (uidOk) (tx - dayBaseTx).coerceAtLeast(0L) else 0L

        val sysRxSession: Long
        val sysTxSession: Long
        val videoSession: Long
        val apiSession: Long
        val readSession: Long
        val bgRxSession: Long
        val bgTxSession: Long
        val msSession: Long
        if (sessionOn) {
            sysRxSession = if (uidOk) (rx - sBaseRx).coerceAtLeast(0L) else 0L
            sysTxSession = if (uidOk) (tx - sBaseTx).coerceAtLeast(0L) else 0L
            videoSession = (pVideo.get() - sBaseVideo).coerceAtLeast(0L)
            apiSession = (pApi.get() - sBaseApi).coerceAtLeast(0L)
            readSession = (pRead.get() - sBaseRead).coerceAtLeast(0L)
            bgRxSession = (dBgRx.get() - sBaseBgRx).coerceAtLeast(0L)
            bgTxSession = (dBgTx.get() - sBaseBgTx).coerceAtLeast(0L)
            msSession = (System.currentTimeMillis() - sessionAt).coerceAtLeast(0L)
        } else {
            sysRxSession = fSysRx
            sysTxSession = fSysTx
            videoSession = fVideo
            apiSession = fApi
            readSession = fRead
            bgRxSession = fBgRx
            bgTxSession = fBgTx
            msSession = fMs
        }

        return Stats(
            uidOk = uidOk,
            bootRx = brx.coerceAtLeast(0L),
            bootTx = btx.coerceAtLeast(0L),
            dayRx = dayRx,
            dayTx = dayTx,
            appRx = appRx,
            appTx = appTx,
            dayVideo = dVideo.get(),
            dayOtherVideo = dOtherVideo.get(),
            dayVideoRead = dRead.get(),
            dayApi = dApi.get(),
            dayBgRx = dBgRx.get(),
            dayBgTx = dBgTx.get(),
            allVideo = pVideo.get(),
            allApi = pApi.get(),
            sessionSysRx = sysRxSession,
            sessionSysTx = sysTxSession,
            sessionVideo = videoSession,
            sessionApi = apiSession,
            sessionBgRx = bgRxSession,
            sessionBgTx = bgTxSession,
            sessionRead = readSession,
            sessionMs = msSession,
            sessionTotalRx = (runCatching { android.net.TrafficStats.getTotalRxBytes() }.getOrDefault(0L) - sBaseTotalRx).coerceAtLeast(0L),
            netOther = runCatching { NetBytes.total() }.getOrDefault(0L),
            netImage = runCatching { NetBytes.imageSum() }.getOrDefault(0L),
            sessionOtherVideo = (pOtherVideo.get() - sBaseOtherVideo).coerceAtLeast(0L),
            sessionImage = (runCatching { NetBytes.imageSum() }.getOrDefault(0L) - sBaseImage).coerceAtLeast(0L),
            sessionNetOther = (runCatching { NetBytes.total() }.getOrDefault(0L) - sBaseNetOther).coerceAtLeast(0L),
            topHosts = runCatching { NetBytes.top(4) }.getOrDefault(""),
            webMediaBlocked = webMediaBlocked.get(),
            webOtherBlocked = runCatching { Dy2Api.blockedWebOther() }.getOrDefault(0L),
        )
    }
}