package com.lihuan.bili.player

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lihuan.bili.data.LiveSource
import com.lihuan.bili.data.Cdn
import com.lihuan.bili.data.PlaySource
import com.lihuan.bili.data.Prefs
import com.lihuan.bili.data.Quality
import com.lihuan.bili.data.Settings
import com.lihuan.bili.data.VideoDetail

object PlayerHolder {

    /** 试看片源专用 UA：URL 是按 platform=android 签的，桌面 UA 上去一律 403（桌面 UA 实测才复现） */
    const val PREVIEW_UA = "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36"
    const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/131.0.0.0 Safari/537.36"

    lateinit var appContext: Context
        private set

    private var exo: ExoPlayer? = null

    /** 播放器实例代数：每次新建/释放都 +1。页面读它来判断自己绑的还是不是当前这只——
     *  以前页面在 compose 时抓一次 player()，之后播放器被 release 重建成新实例，
     *  Listener 和 Surface 还挂在已释放的那只上，日志里就变成"播放 准备"之后一条 state 都没有，
     *  屏幕上永远黑着，只能退出去再进来（用户说的"视频经常打不开"）。 */
    var generation by androidx.compose.runtime.mutableIntStateOf(0)
        private set

    /** 当前这条流实际会先连的那条 CDN 地址（起播看门狗用它来标记坏线路） */
    var currentLineUrl: String = ""
        private set

    /** 本次起播以来一共读到的字节数：一直是 0 就说明这条路根本没吐数据，不用等首帧超时 */
    @Volatile
    var lineBytes: Long = 0L
        private set

    /** 播放进度对外只暴露这两个状态：由播放器回调驱动的 1s ticker 写入，Compose 直接读，不再各自开轮询。 */
    var tickPosition by androidx.compose.runtime.mutableLongStateOf(0L)
        private set
    var tickDuration by androidx.compose.runtime.mutableLongStateOf(0L)
        private set
    /** 播放状态给圆球用：播放/暂停/缓冲/播完各自显示不同动效。 */
    var playingNow by mutableStateOf(false)
        private set
    var bufferingNow by mutableStateOf(false)
        private set
    var endedNow by mutableStateOf(false)
        private set

    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val tickRunnable = object : Runnable {
        override fun run() {
            val p = exo ?: return
            runCatching {
                tickPosition = p.currentPosition
                val d = p.duration
                if (d > 0) tickDuration = d
                // 只在真正播放时继续滴答：暂停/缓冲时自然停下，避免后台空转耗电
                if (p.isPlaying) mainHandler.postDelayed(this, 1_000L)
            }
        }
    }

    /** 立即刷一帧进度；播放中再排下一次。切歌、seek、恢复播放都走这里。 */
    fun refreshTick() {
        mainHandler.removeCallbacks(tickRunnable)
        mainHandler.post(tickRunnable)
    }

    var detail: VideoDetail? = null
        private set
    var source: PlaySource? = null
        private set
    var currentQn: Int = 80
        private set
    /** 试看片源：请求头里不带 Referer（CDN 对带 Referer 的试看链接回 403） */
    private var previewNoReferer = false
    var live: LiveSource? = null
        private set
    /** 从详情页切到竖屏 feed 时先别释放主播放器：竖屏第一条要复用同一条流，退出去再正常收 */
    var preserveOnLeave: Boolean = false
    /** 当前播的是本地缓存文件，切清晰度、刷 CDN 都不该动它 */
    var playingLocal: Boolean = false
        private set

    fun attach(context: Context) {
        appContext = context.applicationContext
    }

    private var simpleCache: androidx.media3.datasource.cache.SimpleCache? = null

    /** 磁盘缓存：同一段视频反复看/来回切竖屏详情页，不再重复走流量 */
    fun cache(): androidx.media3.datasource.cache.SimpleCache? {
        val ctx = appContext ?: return null
        val existing = simpleCache
        if (existing != null) return existing
        return synchronized(this) {
            val again = simpleCache
            if (again != null) {
                again
            } else {
                runCatching {
                    val dir = java.io.File(ctx.filesDir, "media_cache")
                    val evictor = androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor(256L * 1024 * 1024)
                    androidx.media3.datasource.cache.SimpleCache(dir, evictor).also { simpleCache = it }
                }.getOrNull()
            }
        }
    }

    /** 官方也是这样：只预读一小段，不把后面几十秒全下下来 */
    /** 主播放器：只比播放进度多预留一小段，够连续播放就停，不把后面几秒全提前拖下来 */
    fun mainLoadControl(): androidx.media3.exoplayer.DefaultLoadControl =
        androidx.media3.exoplayer.DefaultLoadControl.Builder()
            // 上限 6 秒：缓冲够了就停，不在后台把后面几十秒、上百秒全拉下来；
            // 起播只等 ~0.5 秒缓冲就出首帧，别再等 2.5 秒把人卡在黑屏
            .setBufferDurationsMs(2000, 6000, 500, 1000)
            .setBackBuffer(0, false)
            .build()

    /** 竖屏 feed 用的小缓冲：只留 2 秒多，滑走的页不再闷头下载，省流量也省电 */
    fun feedLoadControl(): androidx.media3.exoplayer.DefaultLoadControl =
        androidx.media3.exoplayer.DefaultLoadControl.Builder()
            // 竖屏逐条下滑：起播 ~0.25 秒就出帧，缓冲掉了再补；minBuffer 必须 >= afterRebuffer
            .setBufferDurationsMs(1200, 3000, 250, 500)
            .setBackBuffer(0, false)
            .build()

    /** 预热页（下一屏、暂停态）：只为让解码器就绪、把首帧画出来，够 1 秒就停，不持续下载 */
    fun warmLoadControl(): androidx.media3.exoplayer.DefaultLoadControl =
        androidx.media3.exoplayer.DefaultLoadControl.Builder()
            .setBufferDurationsMs(800, 1500, 250, 400)
            .setBackBuffer(0, false)
            .build()

    fun shortLoadControl(): androidx.media3.exoplayer.DefaultLoadControl =
        androidx.media3.exoplayer.DefaultLoadControl.Builder()
            .setBufferDurationsMs(3000, 8000, 1500, 3000)
            .setBackBuffer(0, false)
            .build()

    /** 带磁盘缓存的数据源工厂，视频和音频都走这里。
     *  urls 给全这条流的候选地址：某条线路连不上就自动换下一条，不再整条"加载失败"。 */
    fun cachedDataSource(urls: List<String> = emptyList()): androidx.media3.datasource.DataSource.Factory {
        val up = upstreamFactory(urls)
        val c = cache() ?: return up
        return androidx.media3.datasource.cache.CacheDataSource.Factory()
            .setCache(c)
            .setUpstreamDataSourceFactory(up)
            .setFlags(androidx.media3.datasource.cache.CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    /** 上游：多线路兜底 + 字节计数（每读满 2MB 记一条日志，下一轮就能看出是谁在持续下载） */
    private fun upstreamFactory(
        urls: List<String>,
    ): androidx.media3.datasource.DataSource.Factory =
        androidx.media3.datasource.DataSource.Factory {
            CountingSource(httpFactory().createDataSource(), urls)
        }

    /**
     * 一路不行就换一路：B 站 playurl 给的是 baseUrl + 若干 backupUrl，
     * 官方客户端也是连着试，谁先通就用谁；之前只钉死第一条，撞上死节点就整条播放失败。
     */
    private class CountingSource(
        private val up: androidx.media3.datasource.DataSource,
        private val urls: List<String>,
    ) : androidx.media3.datasource.DataSource {
        private var idx = 0
        private var bytes = 0L
        private var logged = 0L
        private var host = ""
        private var openedAt = 0L
        private var curUrl = ""

        override fun open(dataSpec: androidx.media3.datasource.DataSpec): Long {
            bytes = 0L
            logged = 0L
            val candidates = urls.ifEmpty { listOf(dataSpec.uri.toString()) }
            var last: java.io.IOException? = null
            for (step in candidates.indices) {
                val at = (idx + step) % candidates.size
                val uri = Uri.parse(candidates[at])
                if (uri.host.isNullOrBlank()) continue
                host = uri.host.orEmpty() + uri.path.orEmpty().takeLast(6)
                curUrl = candidates[at]
                openedAt = System.currentTimeMillis()
                try {
                    val len = up.open(dataSpec.withUri(uri))
                    if (at != idx && step > 0) {
                        com.lihuan.bili.data.DebugLog.log("MEDIA", "换线 ${candidates.size}选1 -> $host")
                    }
                    idx = at
                    return len
                } catch (e: java.io.IOException) {
                    last = e
                    runCatching { up.close() }
                }
            }
            throw last ?: java.io.IOException("所有线路都连不上")
        }

        override fun read(
            buffer: ByteArray,
            offset: Int,
            length: Int,
        ): Int = up.read(buffer, offset, length).also { n ->
            if (n > 0) {
                bytes += n
                lineBytes += n
                // ★ 25.49.25：B 站的取流也记进抖音那边的账本。
                // 用户在抖音分区里刷，首页那套播放器/预载可能还在后台吃流量，
                // 记到「站内」这一栏，下一份日志就能分清那 131MB 是签名页还是自己人
                runCatching { com.lihuan.bili.ui.home.DyBytes.addBili(n) }
                // ★ 25.63.40：B站/直播的播放流量单独记账，别让它全部落进抖音流量页的「其他」
                runCatching { com.lihuan.bili.data.TrafficMeter.addOtherVideoNet(n.toLong()) }
                if (bytes - logged >= 2L * 1024 * 1024) {
                    logged = bytes
                    com.lihuan.bili.data.DebugLog.log(
                        "MEDIA",
                        "已读 ${bytes / 1024 / 1024}MB  $host",
                    )
                }
            }
        }

        override fun getUri(): Uri? = up.uri

        override fun close() {
            if (bytes > 0) {
                com.lihuan.bili.data.DebugLog.log(
                    "MEDIA",
                    "结束 ${bytes / 1024}KB  $host",
                )
            }
            // 一次 open 到 close 之间，跑了很久却几乎没下到东西 = 这条线路不行，
            // 记下来，下一次直接把它排到后面，不要再让用户等一轮
            val cost = System.currentTimeMillis() - openedAt
            // 2.6 秒还没下到 256KB 就没救了：日志里 mirrorhwo1 只有 15KB、mirrorcoso1 只有 2KB、
            // mountaintoys 是 0 字节，以前要等 5 秒才判慢，用户已经盯着黑屏好几秒
            if (openedAt > 0L && cost > 2600L && bytes < 256L * 1024) {
                com.lihuan.bili.data.Cdn.markSlow(curUrl)
            } else if (openedAt > 0L && cost > 200L && bytes > 512L * 1024 &&
                bytes * 1000L / cost > 400L
            ) {
                // 半秒不到就下了一大截 = 这条线路很顺，记住它，下一个视频直接先连这条
                com.lihuan.bili.data.Cdn.markFast(curUrl)
            }
            up.close()
        }

        override fun addTransferListener(
            transferListener: androidx.media3.datasource.TransferListener,
        ) {
            up.addTransferListener(transferListener)
        }
    }

    fun player(): ExoPlayer {
        val existing = exo
        if (existing != null) return existing
        val renderers = androidx.media3.exoplayer.DefaultRenderersFactory(appContext)
            // 优先走系统 MediaCodec（硬解），软解只作为兜底，功耗和发热都更低
            .setMediaCodecSelector(androidx.media3.exoplayer.mediacodec.MediaCodecSelector.DEFAULT)
            .setEnableDecoderFallback(true)
            .setExtensionRendererMode(
                androidx.media3.exoplayer.DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF,
            )
        val created = ExoPlayer.Builder(appContext, renderers)
            // 片源 24/25/30fps 时跟着切显示帧率，别让 120Hz 屏一直空转（只在能无缝切换时切）
            .setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS)
            .setLoadControl(mainLoadControl())
            .build().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                true,
            )
            setHandleAudioBecomingNoisy(true)
            repeatMode = Player.REPEAT_MODE_OFF
            playWhenReady = false
        }
        exo = created
        generation += 1
        created.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playingNow = isPlaying
                if (isPlaying) endedNow = false
                refreshTick()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                bufferingNow = playbackState == Player.STATE_BUFFERING
                endedNow = playbackState == Player.STATE_ENDED
                if (endedNow) playingNow = false
                refreshTick()
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                refreshTick()
            }
        })
        return created
    }

    fun release() {
        mainHandler.removeCallbacks(tickRunnable)
        tickPosition = 0L
        tickDuration = 0L
        playingNow = false
        bufferingNow = false
        endedNow = false
        exo?.release()
        exo = null
        detail = null
        source = null
        live = null
        currentLineUrl = ""
        generation += 1
    }

    private fun httpFactory(referer: String = "https://www.bilibili.com/"): DefaultHttpDataSource.Factory =
        // 试看片源（大会员片的 mp4 试看片段）的 CDN 会拒绝带 Referer 的请求：直接 403。
        // 实测同一链接不带 Referer 就是 206。所以预览流单独走一套不带 Referer 的请求头。
        /* previewNoReferer 见 buildSource */
        DefaultHttpDataSource.Factory()
            .setUserAgent(if (previewNoReferer) PREVIEW_UA else UA)
            .setAllowCrossProtocolRedirects(true)
            // 撞上烂节点时不要一直等：官方客户端几秒没数据就换线，
            // 之前 20 秒读超时 + 15 秒连接超时，用户看到的就是"20 秒纯黑屏"
            .setConnectTimeoutMs(6000)
            .setReadTimeoutMs(6000)
            .setDefaultRequestProperties(
                buildMap {
                    put("User-Agent", if (previewNoReferer) PREVIEW_UA else UA)
                    // 试看片段千万不要带 Referer：CDN 直接回 403，播放器表现就是「视频加载失败」
                    if (!previewNoReferer) put("Referer", referer)
                    put("Accept", "*/*")
                }
            )

    private fun videoSource(urls: List<String>, detail: VideoDetail?): MediaSource {
        val meta = MediaMetadata.Builder()
            .setTitle(detail?.title.orEmpty())
            .setArtist(detail?.upName.orEmpty())
            .apply {
                detail?.cover?.takeIf { it.isNotBlank() }?.let { setArtworkUri(Uri.parse(it)) }
            }
            .build()
        return ProgressiveMediaSource.Factory(cachedDataSource(urls))
            .createMediaSource(
                MediaItem.Builder()
                    .setUri(Uri.parse(urls.firstOrNull().orEmpty()))
                    .setMediaId(detail?.bvid.orEmpty())
                    .setMimeType(MimeTypes.VIDEO_MP4)
                    .setMediaMetadata(meta)
                    .build()
            )
    }

    private fun audioSource(urls: List<String>, mime: String = ""): MediaSource {
        // Hi-Res 是 FLAC，标成 AUDIO_MP4 会解不出来（只有画面没声音），按片源给的类型标
        val type = if (mime.contains("flac", ignoreCase = true)) MimeTypes.AUDIO_FLAC else MimeTypes.AUDIO_MP4
        return ProgressiveMediaSource.Factory(cachedDataSource(urls))
            .createMediaSource(
                MediaItem.Builder()
                    .setUri(Uri.parse(urls.firstOrNull().orEmpty()))
                    .setMimeType(type)
                    .build()
            )
    }

    /** 竖屏 feed 每页一只独立播放器，退到后台要一起按住，否则会继续偷偷拉流 */
    private val slots = java.util.Collections.synchronizedList(
        ArrayList<java.lang.ref.WeakReference<ExoPlayer>>()
    )
    private val slotActive = java.util.WeakHashMap<ExoPlayer, Boolean>()

    /** 竖屏 feed 后台播放时临时交给前台服务的播放器，媒体卡/灵动岛才有东西可显示 */
    var bgPlayer: ExoPlayer? = null
        private set
    var bgBvid: String = ""
        private set
    var bgTitle: String = ""
        private set

    fun setBackgroundPlayer(player: ExoPlayer?, bvid: String = "", title: String = "") {
        bgPlayer = player
        if (bvid.isNotBlank()) bgBvid = bvid
        if (title.isNotBlank()) bgTitle = title
    }

    /** 播放器里是不是真的挂着一条能播的视频（退后台时用它判断该不该挂媒体卡） */
    fun hasPlayableMedia(): Boolean {
        val p = exo ?: return false
        return p.mediaItemCount > 0 &&
            p.playbackState != Player.STATE_IDLE &&
            p.playbackState != Player.STATE_ENDED
    }

    /** 主播放器、竖屏后台播放器、当前竖屏页，任意一只挂着能播的视频 */
    fun hasAnyPlayable(): Boolean {
        if (hasPlayableMedia()) return true
        val bg = bgPlayer
        if (bg != null && bg.mediaItemCount > 0 && bg.playbackState != Player.STATE_IDLE) return true
        val slot = activeSlot
        return slot != null && slot.mediaItemCount > 0 && slot.playbackState != Player.STATE_IDLE
    }

    /** 开始播就把前台服务拉起来（还在前台时才允许 startService）：
     *  等退到桌面再拉，会撞上后台启动限制，岛就"过一会儿才出来"甚至出不来 */
    fun ensureServiceAlive() {
        runCatching {
            appContext.startService(
                Intent(appContext, PlaybackService::class.java)
                    .setAction(PlaybackService.ACTION_SWITCH_PLAYER)
            )
        }
    }

    /** 退到桌面时把媒体卡/灵动岛钉住：只要在视频页退后台就一直挂前台，别让系统回收 */
    var islandPinned: Boolean = false
        private set

    fun pinIsland() { islandPinned = true }

    /** 媒体服务要挂的那只播放器：有竖屏后台播放就优先它，否则是主播放器。
     *  竖屏页销毁后 bgPlayer 指向的是已经 release 的实例，这里退回主播放器，别让会话挂在尸体上。 */
    fun sessionPlayer(): Player {
        val bg = bgPlayer
        // 挂到一只已经 stop 掉（IDLE）的播放器上，系统那边等于"没有正在播的内容"，岛就没了
        if (bg != null && bg.mediaItemCount > 0 && bg.playbackState != Player.STATE_IDLE) return bg
        return player()
    }

    /** 会话退回主播放器（离开竖屏、或主播放器才是真正在放的那只时） */
    fun clearBackgroundPlayer() {
        if (bgPlayer != null) {
            bgPlayer = null
            runCatching { syncMediaSession() }
        }
    }

    /** 让前台服务把 MediaSession 换成现在这只播放器（竖屏后台播放用） */
    fun syncMediaSession() {
        runCatching {
            appContext.startService(
                Intent(appContext, PlaybackService::class.java)
                    .setAction(PlaybackService.ACTION_SWITCH_PLAYER)
            )
        }
    }

    /** 竖屏当前这一页的播放器：退桌面时优先把它交给前台服务，媒体卡/灵动岛才不会时有时无 */
    private var activeSlot: ExoPlayer? = null

    fun markSlot(player: ExoPlayer, active: Boolean) {
        slotActive[player] = active
        if (active) activeSlot = player else if (activeSlot === player) activeSlot = null
    }

    /**
     * 退桌面前把竖屏当前页钉成后台播放器。
     * 以前靠 PortraitSlot 里的 screenOn 状态去切换，而 ON_STOP 和 Activity.onStop 是两条线，
     * 谁先谁后不固定——所以灵动岛才会时有时无。这里无条件兜一次。
     */
    fun promoteSlotToBackground() {
        val p = activeSlot ?: return
        if (p.mediaItemCount <= 0) return
        if (p.playbackState == Player.STATE_IDLE) return
        // 竖屏那一页要是已经暂停/被按住，而主播放器还在放，就别把会话抢走
        val main = exo
        if (main != null && main.isPlaying && !p.isPlaying) return
        if (bgPlayer !== p) {
            bgPlayer = p
            bgBvid = detailOf(p).first
            bgTitle = detailOf(p).second
            runCatching { syncMediaSession() }
        }
    }

    /** 从播放器里挂的媒体项取标题（竖屏 slot 没有 PlayerHolder.detail） */
    private fun detailOf(p: Player): Pair<String, String> {
        val meta = p.mediaMetadata
        val title = meta.title?.toString().orEmpty()
        val artist = meta.artist?.toString().orEmpty()
        val bvid = p.currentMediaItem?.mediaId.orEmpty()
        return bvid to title.ifBlank { artist }
    }

    /** 竖屏 feed 每一页自己的播放器：小缓冲，滑动预加载用。
     *  lean=true 是预热页（下一屏、不播）：缓冲上限压到 1 秒，出完首帧就停，别在后台一直拉。 */
    fun slotPlayer(lean: Boolean = false): ExoPlayer {
        val ctx = appContext!!
        val renderers = androidx.media3.exoplayer.DefaultRenderersFactory(ctx)
            .setEnableDecoderFallback(true)
            .setExtensionRendererMode(
                androidx.media3.exoplayer.DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF,
            )
        val created = ExoPlayer.Builder(ctx, renderers)
            // 跟着片源帧率走，别让 120Hz 屏一直满速刷新，功耗差一截
            .setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS)
            .setLoadControl(if (lean) warmLoadControl() else feedLoadControl())
            .build()
        slots.add(java.lang.ref.WeakReference(created))
        if (slots.size > 16) slots.removeAll { it.get() == null }
        return created
    }

    /**
     * 页面自己 new 出来的播放器（抖音这一路就是自己建的）也登记进来：
     * 这样「后台播放」关掉时退桌面，pauseSlots 才能把它一起按住，
     * 开着的时候留在 slotActive 里那只则继续播、并且能挂到灵动岛。
     */
    fun registerSlot(player: ExoPlayer) {
        if (slots.none { it.get() === player }) {
            slots.add(java.lang.ref.WeakReference(player))
            if (slots.size > 16) slots.removeAll { it.get() == null }
        }
    }

    fun unregisterSlot(player: ExoPlayer) {
        slots.removeAll { it.get() === player || it.get() == null }
        markSlot(player, false)
        if (bgPlayer === player) {
            bgPlayer = null
            runCatching { syncMediaSession() }
        }
    }

    /** 同一时刻只允许一只播放器出声。
     *  开新视频 / 竖屏某一页成为当前页时，把其余的都按住：圆球里保留的那只、竖屏其它页、
     *  后台播放器。之前这些各管各的，退出再开另一个视频就会两路声音一起响。 */
    fun silenceOthers(keep: Player?) {
        // 主播放器也要算进来：竖屏第一页有时直接复用主播放器，以前这里不管它，
        // 切数据源（左滑 UP 面板点投稿）就会"旧的一条 + 新的一条"两路声音一起响
        val main = exo
        if (main != null && main !== keep) {
            runCatching { main.pause() }
            runCatching { main.playWhenReady = false }
        }
        runCatching {
            val h = com.lihuan.bili.ui.components.MiniReturn.handoff
            if (h != null) {
                if (h === keep) {
                    com.lihuan.bili.ui.components.MiniReturn.dropHandoff()
                } else {
                    // 只按住、不释放：球里保留暂停的那一帧，点开还能接着看，也不会再出声
                    runCatching { h.pause() }
                    runCatching { h.playWhenReady = false }
                }
            }
        }
        runCatching {
            slots.removeAll { it.get() == null }
            slots.forEach { ref ->
                val p = ref.get() ?: return@forEach
                if (p === keep) return@forEach
                runCatching { p.pause() }
                runCatching { p.playWhenReady = false }
            }
        }
        val bg = bgPlayer
        if (bg != null && bg !== keep) {
            runCatching { bg.pause() }
            bgPlayer = null
        }
    }

    /** 退到后台：竖屏所有播放器直接 stop（release 缓冲），彻底断掉后台下载。
     *  keepActive=true 时（开了后台播放）当前这一页留着继续播，只把其它页按住。 */
    fun pauseSlots(keepActive: Boolean = false) {
        slots.removeAll { it.get() == null }
        slots.forEach { ref ->
            ref.get()?.let { p ->
                if (keepActive && slotActive[p] == true) return@let
                runCatching {
                    // 只暂停不 stop：stop 会把播放状态打成 IDLE，MediaSession 随之撤掉，
                    // 系统那边的灵动岛就会"过一会儿自己消失"
                    p.pause()
                    p.playWhenReady = false
                }
            }
        }
    }

    /** 竖屏页离场（App 仍在前台）：除了交给右下角小球的那只，其余全部按住并停播。
     *  竖屏这一路是页面自己建的播放器，以前离场没人管，回到首页声音还在响。 */
    fun pausePortraitOnLeave() {
        val keep = runCatching { com.lihuan.bili.ui.components.MiniReturn.handoff }.getOrNull()
        slots.removeAll { it.get() == null }
        slots.forEach { ref ->
            val p = ref.get() ?: return@forEach
            if (p === keep) return@forEach
            runCatching { p.pause() }
            runCatching { p.playWhenReady = false }
        }
        // 从详情页带过来的主播放器同理：离开竖屏回首页时也别留着出声
        val main = exo
        if (main != null && main !== keep) {
            runCatching { main.pause() }
            runCatching { main.playWhenReady = false }
        }
    }

    /** 竖屏 feed 每一页自己组装 MediaSource（复用主播放器的同一套取流/缓存逻辑） */
    fun slotSource(
        playSource: PlaySource,
        qn: Int,
        title: String,
        upName: String,
        cover: String,
        bvid: String,
    ): MediaSource = buildSource(
        playSource,
        qn,
        VideoDetail(bvid = bvid, title = title, upName = upName, cover = cover),
    )

    private fun buildSource(playSource: PlaySource, qn: Int, detail: VideoDetail?): MediaSource {
        previewNoReferer = playSource.preview || playSource.mobileUa
        // 要的档位不存在（比如没登录拿不到 1080P）就降到不高于它的最高档，别直接掉到列表第一条
        val chosen: Quality = playSource.qualities.firstOrNull { it.qn == qn }
            ?: playSource.qualities.filter { it.qn <= qn }.maxByOrNull { it.qn }
            ?: playSource.qualities.minByOrNull { it.qn }!!
        val ranked = Cdn.rank(chosen.urls.ifEmpty { listOf(chosen.url) })
        currentLineUrl = ranked.firstOrNull().orEmpty()
        com.lihuan.bili.data.DebugLog.player(
            "线路",
            "qn=${chosen.qn} 候选=${ranked.size} 首选=" +
                ranked.firstOrNull()?.substringAfter("//")?.substringBefore('/').orEmpty(),
        )
        val video = videoSource(ranked, detail)
        val audioList = Cdn.rank(
            playSource.audioUrls.ifEmpty { listOfNotNull(playSource.audioUrl) }
        )
        return if (audioList.isEmpty()) video
        else MergingMediaSource(video, audioSource(audioList, playSource.audioMime))
    }

    /** 后台播放开着时把播放器挂到前台服务，系统的媒体控制（灵动岛/实况窗）才会出现。
     *  只用普通 startService：前台服务由 media3 在真正开始播放、发出通知时自己转前台，
     *  用 startForegroundService 会因为"5 秒内没 startForeground"直接崩（已踩过）。 */
    private fun syncPlaybackService() {
        runCatching {
            // 服务只要在视频页就挂着：灵动岛显示与否交给「退后台时在不在视频页」决定，
            // 不再跟着「后台播放」开关走（暂停状态也要能看到媒体卡）
            appContext.startService(
                Intent(appContext, PlaybackService::class.java)
                    .setAction(PlaybackService.ACTION_SWITCH_PLAYER)
            )
        }
    }

    /** 视频页切后台时补一次：确保 MediaSession 和前台服务已经挂上，不等播放状态回调。 */
    fun ensurePlaybackService() {
        runCatching {
            appContext.startService(
                Intent(appContext, PlaybackService::class.java)
                    .setAction(PlaybackService.ACTION_SWITCH_PLAYER)
            )
        }
    }

    /** 退到桌面且当前在视频页：把媒体卡/灵动岛稳稳挂上（暂停也显示）。 */
    fun showMediaCard() {
        ensurePlaybackService()
    }

    /** 不在视频页就退后台：直接收掉服务与媒体卡，灵动岛不再出现。 */
    fun hideMediaCard() {
        islandPinned = false
        runCatching { appContext.stopService(Intent(appContext, PlaybackService::class.java)) }
    }

    /** 只暂停、不清媒体项：清了播放器会变 IDLE，系统立刻撤掉灵动岛。 */
    fun pauseKeepSession() {
        runCatching { exo?.pause() }
    }

    /** 一次性放行：自动连播/换集是系统主动接的，不归「进入视频自动播放」这个开关管 */
    private var forceAutoplayOnce = false
    fun requestAutoplayOnce() {
        forceAutoplayOnce = true
    }

    /** 一次性「从 0:00 起播」：自动连播/换集接下一段时，绝不吃上一段留下来的历史进度 */
    private var startZeroOnce = false
    fun requestStartZeroOnce() {
        startZeroOnce = true
    }

    /** 取走「从 0 起播」标记（取一次就清），页面加载时按它决定起播位置 */
    fun takeStartZeroOnce(): Boolean {
        val v = startZeroOnce
        startZeroOnce = false
        return v
    }

    /** 打开视频，保留当前位置以便切换清晰度时瞬时接续。 */
    fun play(
        detail: VideoDetail,
        playSource: PlaySource,
        qn: Int,
        startPositionMs: Long,
        // 进页面要不要直接出声：设置里「进入视频自动播放」关掉时先停在首帧
        autoStart: Boolean = com.lihuan.bili.data.Settings.autoPlayEnter,
    ) {
        // 自动连播/换下一集这类"系统主动开的"视频，即使关掉自动播放也要真的放
        val startNow = autoStart || forceAutoplayOnce
        forceAutoplayOnce = false
        // 主播放器要接管了：把圆球里的、竖屏其它页的、后台那只全部按住，不然两路声音一起响
        silenceOthers(exo)
        this.detail = detail
        this.source = playSource
        this.currentQn = qn
        this.live = null
        this.playingLocal = false
        endedNow = false
        lineBytes = 0L
        val p = player()
        com.lihuan.bili.data.DebugLog.player(
            "播放", "准备 bvid=${detail.bvid} qn=$qn 档位=${playSource.qualities.size} 起播=${startPositionMs}ms",
        )
        // 主播放器接管：把竖屏 feed 留下的后台播放器解绑，会话要跟着这一只走
        bgPlayer = null
        ensureServiceAlive()
        p.setMediaSource(buildSource(playSource, qn, detail))
        p.prepare()
        if (startPositionMs > 0) p.seekTo(startPositionMs)
        // 先把服务挂上再开播：后面每一次状态变化 media3 都会把通知/灵动岛刷出来
        syncPlaybackService()
        p.playWhenReady = startNow
        // 记一下"准备完的那一刻是哪只播放器、什么状态"：要是之后一条 state 回调都没有，
        // 就说明页面绑的和这只不是同一个实例（或这条路一直卡在缓冲不吭声）
        com.lihuan.bili.data.DebugLog.player(
            "播放",
            "起播 state=${p.playbackState} 项=${p.mediaItemCount} 实例=${System.identityHashCode(p)}",
        )
    }

    /** 播放器是否已经载着这条视频（同 bvid + cid）且还没播完：从圆球点回来时直接接着放，不重新拉流。 */
    fun isLoadedFor(bvid: String, cid: Long): Boolean {
        val d = detail ?: return false
        val p = exo ?: return false
        if (d.bvid != bvid || d.cid != cid) return false
        if (p.mediaItemCount == 0) return false
        // IDLE 说明媒体项已经被 stop/清过，画面里是空的，这时不能再"复用"，否则一直停在 0:00
        if (p.playbackState == Player.STATE_IDLE || p.playbackState == Player.STATE_ENDED) return false
        // 再核对一眼播放器里挂的到底是哪一条：detail 字段可能是刚换上的新视频，
        // 而媒体项还是上一条（进度条会显示上一条的时长，画面永远是黑屏）
        val itemId = p.currentMediaItem?.mediaId
        return itemId.isNullOrEmpty() || itemId == bvid
    }

    /** 播用户目录里的缓存（content:// 文档 uri），同样不碰网络。 */
    fun playLocalUri(detail: VideoDetail, uri: Uri, startPositionMs: Long, autoStart: Boolean = com.lihuan.bili.data.Settings.autoPlayEnter) = playLocalInternal(detail, uri, startPositionMs, autoStart)

    /** 播本地缓存：走 ProgressiveMediaSource，完全不碰网络。 */
    fun playLocal(detail: VideoDetail, file: java.io.File, startPositionMs: Long, autoStart: Boolean = com.lihuan.bili.data.Settings.autoPlayEnter) =
        playLocalInternal(detail, Uri.fromFile(file), startPositionMs, autoStart)

    private fun playLocalInternal(detail: VideoDetail, uri: Uri, startPositionMs: Long, autoStart: Boolean = true) {
        silenceOthers(exo)
        this.detail = detail
        this.source = null
        this.live = null
        this.playingLocal = true
        val p = player()
        val meta = MediaMetadata.Builder()
            .setTitle(detail.title)
            .setArtist(detail.upName)
            .apply { detail.cover.takeIf { it.isNotBlank() }?.let { setArtworkUri(Uri.parse(it)) } }
            .build()
        val item = MediaItem.Builder()
            .setUri(uri)
            .setMediaId(detail.bvid)
            .setMimeType(MimeTypes.VIDEO_MP4)
            .setMediaMetadata(meta)
            .build()
        ensureServiceAlive()
        p.setMediaSource(
            ProgressiveMediaSource.Factory(
                androidx.media3.datasource.DefaultDataSource.Factory(appContext),
            ).createMediaSource(item)
        )
        p.prepare()
        if (startPositionMs > 0) p.seekTo(startPositionMs)
        syncPlaybackService()
        p.playWhenReady = autoStart
    }

    /** 切清晰度：请求档位不存在时自动落到实际可用档，返回真正生效的 qn。 */
    fun switchQuality(qn: Int): Int {
        val playSource = source ?: return currentQn
        if (playingLocal) return currentQn
        if (playSource.qualities.isEmpty()) return currentQn
        val actual = playSource.qualities.firstOrNull { it.qn == qn }?.qn
            ?: playSource.qualities.first().qn
        val p = player()
        val position = p.currentPosition
        val playing = p.playWhenReady
        currentQn = actual
        endedNow = false
        p.setMediaSource(buildSource(playSource, actual, detail))
        p.prepare()
        p.seekTo(position)
        p.playWhenReady = playing
        return actual
    }

    fun playLive(liveSource: LiveSource, forceHls: Boolean = false) {
        // 进直播间先把视频那一路全按住：圆球里的、竖屏的、后台的那只，否则直播和视频同时出声
        silenceOthers(exo)
        this.live = liveSource
        this.detail = null
        this.source = null
        val p = player()
        // 官方 App 播直播走的是 FLV 直连（一个长连接，头部一到就能出画面），
        // HLS 要先把 playlist 拉下来、再倒回若干分片，天生慢半拍。
        // 所以优先 FLV，失败或迟迟不出画面时由页面切回 HLS。
        val useFlv = !forceHls && liveSource.flvUrl.isNotBlank()
        val url = if (useFlv) liveSource.flvUrl else liveSource.hlsUrl
        val source = if (useFlv) {
            ProgressiveMediaSource.Factory(httpFactory("https://live.bilibili.com/"))
                .createMediaSource(
                    MediaItem.Builder()
                        .setUri(Uri.parse(url))
                        .setMimeType(MimeTypes.VIDEO_FLV)
                        .build()
                )
        } else {
            // HLS 兜底：目标延迟压到 4 秒，允许 0.96–1.06 倍速慢慢追
            val factory = androidx.media3.exoplayer.source.DefaultMediaSourceFactory(appContext)
                .setDataSourceFactory(httpFactory("https://live.bilibili.com/"))
                .setLiveTargetOffsetMs(4_000L)
                .setLiveMinOffsetMs(2_000L)
                .setLiveMaxOffsetMs(15_000L)
                .setLiveMinSpeed(0.96f)
                .setLiveMaxSpeed(1.06f)
            factory.createMediaSource(
                MediaItem.Builder()
                    .setUri(Uri.parse(url))
                    .setMimeType(MimeTypes.APPLICATION_M3U8)
                    .build()
            )
        }
        p.setMediaSource(source)
        p.prepare()
        syncPlaybackService()
        p.playWhenReady = true
    }

    fun pause() {
        exo?.pause()
    }

    /**
     * 做梦模式弹窗用的「按住所有声音」：只暂停、不动 playWhenReady，
     * 并把当时真正在播的播放器记下来，点「继续观看」时原样恢复。
     */
    private val nightHeld = java.util.Collections.synchronizedSet(
        java.util.Collections.newSetFromMap(java.util.WeakHashMap<ExoPlayer, Boolean>())
    )

    fun pauseForNight() {
        nightHeld.clear()
        fun hold(p: ExoPlayer?) {
            if (p == null) return
            if (p.isPlaying || p.playWhenReady) {
                nightHeld.add(p)
                runCatching { p.pause() }
            }
        }
        hold(exo)
        hold(bgPlayer)
        runCatching { hold(com.lihuan.bili.ui.components.MiniReturn.handoff) }
        runCatching {
            slots.removeAll { it.get() == null }
            slots.forEach { ref -> hold(ref.get()) }
        }
    }

    /** 点「继续观看」之后，把刚才按住、本来在播的那几只重新放开 */
    fun resumeAfterNight() {
        nightHeld.forEach { p ->
            runCatching {
                if (p.playbackState == Player.STATE_READY || p.playbackState == Player.STATE_BUFFERING) {
                    p.play()
                }
            }
        }
        nightHeld.clear()
    }

    /** 切到另一条视频前把上一条画面/声音立刻清掉，但不释放播放器实例，播放页的 PlayerView 仍然可用。 */
    fun clearForNextVideo() {
        detail = null
        exo?.let { p ->
            runCatching { p.stop() }
            runCatching { p.clearMediaItems() }
        }
    }

    /** 退出播放页：停下来，并把系统媒体控制/前台服务一起收掉。
     *  后台播放只针对「退回手机桌面」，不是「退回 App 首页」。
     *  这里必须连缓冲一起停掉，否则 ExoPlayer 还在后台继续往下下片子（用户能看到一直在下载）。 */
    fun pauseAndStop() {
        islandPinned = false
        exo?.let { p ->
            runCatching { p.pause() }
            runCatching { p.stop() }
            runCatching { p.clearMediaItems() }
        }
        runCatching { appContext.stopService(Intent(appContext, PlaybackService::class.java)) }
        // 连播放器实例一起收掉：软/硬解码器不释放就会一直挂在后台耗电
        release()
    }

    fun resume() {
        val p = exo ?: return
        // 媒体项空了（退到圆球/切页时被 stop 过）：光 play() 是空转，这里直接按当前片源重建
        if (p.mediaItemCount == 0) {
            val d = detail
            val s = source
            if (d != null && s != null && s.qualities.isNotEmpty()) {
                play(d, s, currentQn, savedProgress(d.bvid), autoStart = true)
                return
            }
        }
        // 停在 IDLE 的播放器也必须 prepare 一次，否则永远停在 0:00 黑屏
        if (p.playbackState == Player.STATE_IDLE) runCatching { p.prepare() }
        silenceOthers(p)
        runCatching { p.play() }
    }

    /** 兜底自救：片源明明在，播放器却停在 IDLE / 没媒体项，就按当前这条强制重建并起播。 */
    fun nudge(): Boolean {
        val p = exo ?: player()
        val d = detail ?: return false
        val s = source ?: return false
        if (p.mediaItemCount > 0 && p.playbackState != Player.STATE_IDLE) {
            silenceOthers(p)
            runCatching { p.play() }
            return true
        }
        play(d, s, currentQn, p.currentPosition, autoStart = true)
        return true
    }

    fun togglePlay() {
        // AI 剧场那只是独立播放器，挂在会话上的就是它：媒体卡的播放/暂停必须落到它身上
        val bg = bgPlayer
        if (bg != null && bg.mediaItemCount > 0 && bg.playbackState != Player.STATE_IDLE &&
            exo?.isPlaying != true
        ) {
            if (bg.isPlaying) bg.pause() else runCatching { bg.play() }
            return
        }
        val p = exo ?: return
        // 已经播到结尾：再点一下就是从 0 重播。
        // ExoPlayer 到 STATE_ENDED 后单给 play() 不会回开头，只会原地停着，表现就是「点了没反应」
        if (p.playbackState == Player.STATE_ENDED) {
            silenceOthers(p)
            p.seekTo(0L)
            runCatching { p.play() }
            refreshTick()
            return
        }
        // 每次真正开声前再清一次场，防止别的页面/圆球还留着一只在响
        if (!p.isPlaying) silenceOthers(p)
        if (p.isPlaying) p.pause() else p.play()
    }

    val isPlaying: Boolean get() = exo?.isPlaying == true || bgPlayer?.isPlaying == true

    /** 退后台但没开「后台播放」：把会话上那只（竖屏/AI 剧场）也按住，只暂停不 stop，岛还留着 */
    fun pauseBackground() {
        bgPlayer?.let { p ->
            runCatching {
                p.pause()
                p.playWhenReady = false
            }
        }
    }

    /** 从后台回来接着播：会话上挂的是 AI 剧场那只时，主播放器的 resume 不管用 */
    fun resumeBackground() {
        bgPlayer?.let { p ->
            if (p.mediaItemCount > 0 && p.playbackState != Player.STATE_IDLE) {
                runCatching { p.play() }
            }
        }
    }

    /** 关掉 AI 剧场 / 竖屏页销毁：别让会话挂在一只已经 release 的播放器上 */
    fun releaseBackgroundPlayer(p: Player?) {
        if (p != null && bgPlayer === p) {
            bgPlayer = null
            runCatching { syncMediaSession() }
        }
    }

    /** 播放意图：缓冲中也算“想播”。退出播放页时用它决定小球是继续还是保持暂停。 */
    val wantsPlay: Boolean get() = exo?.playWhenReady == true

    fun seekTo(positionMs: Long) {
        exo?.seekTo(positionMs.coerceAtLeast(0L))
        refreshTick()
    }

    fun setSpeed(speed: Float) {
        exo?.setPlaybackSpeed(speed)
    }

    /** 只读现状，绝不新建实例：组合期挂监听、离场清理读进度都用它 */
    fun existing(): ExoPlayer? = exo

    fun position(): Long = exo?.currentPosition ?: 0L
    fun duration(): Long = exo?.duration?.takeIf { it > 0 } ?: -1L

    fun saveProgress(bvid: String) {
        val p = exo ?: return
        if (bvid.isBlank()) return
        // 播放器已经切到别的视频时不能再记到当前 key 上，否则会把新视频的 0 秒写成旧视频的进度
        val owner = detail?.bvid.orEmpty()
        if (owner.isNotBlank() && bvid.substringBefore('_') != owner) return
        val pos = p.currentPosition
        val dur = p.duration
        if (pos <= 3000 || dur <= 0) return
        Prefs.put("progress_$bvid", pos)
        Prefs.put("progress_time_$bvid", System.currentTimeMillis())
    }

    /** 竖屏 feed 自己按当前播放位置落盘：不走主播放器，但同样是「下次接着看」的那份记录 */
    fun saveProgressAt(bvid: String, positionMs: Long) {
        if (bvid.isBlank() || positionMs <= 3000L) return
        Prefs.put("progress_$bvid", positionMs)
        Prefs.put("progress_time_$bvid", System.currentTimeMillis())
    }

    fun savedProgress(bvid: String): Long {
        if (bvid.isBlank()) return 0
        val saved = Prefs.long("progress_$bvid", 0)
        val at = Prefs.long("progress_time_$bvid", 0)
        if (saved <= 0) return 0
        // 记忆播放保留一年，几天后再点回来仍然接着上次的进度
        if (System.currentTimeMillis() - at > 365L * 24 * 3600 * 1000) return 0
        return saved
    }

    fun defaultQuality(available: List<Quality>): Int {
        if (available.isEmpty()) return 0
        val wanted = Settings.defaultQn
        // 0 = 默认 1080P：有哪些高清档就取 1080P，缺 1080P 时降一档，不要一上来就 4K/8K 吃流量
        if (wanted <= 0) {
            // 默认档位就是 1080P：没有 1080P 才往下退，不要一上来就 4K/8K
            available.firstOrNull { it.qn == 80 }?.let { return it.qn }
            available.filter { it.qn <= 80 }.maxByOrNull { it.qn }?.let { return it.qn }
            return available.maxByOrNull { it.qn }!!.qn
        }
        available.firstOrNull { it.qn == wanted }?.let { return it.qn }
        // 没有完全一致的档位就降一档：取不高于目标里的最高一档；都比目标低时用最低的
        available.filter { it.qn <= wanted }.maxByOrNull { it.qn }?.let { return it.qn }
        return available.minByOrNull { it.qn }!!.qn
    }

    /** 当前是不是 Wi‑Fi：移动网络默认降到 720P，省流量也省电 */
    fun onWifi(): Boolean = runCatching {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return@runCatching false
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }.getOrDefault(false)

    /** 没手动选过清晰度时按网络自适应：Wi‑Fi 1080P，移动网络 720P，减少首帧等待和后台流量 */
    fun autoQn(wanted: Int): Int {
        if (wanted > 0) return wanted
        return if (onWifi()) 80 else 64
    }
}
