package com.lihuan.bili

import android.Manifest
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import com.lihuan.bili.ui.AppRoot

object AppController {
    var pipMode by mutableStateOf(false)
    /** 视频页是否开着：只有它开着时才把通知点成系统小窗，其它页面正常拉起 */
    var videoOpen by mutableStateOf(false)
    /** 是否停在播放相关页面（视频详情 / 竖屏 feed）：退桌面时决定灵动岛留不留 */
    var mediaPageOpen by mutableStateOf(false)
    /** 当前是不是竖屏 feed：灵动岛要挂的是竖屏那一页自己的播放器，别让它被详情页的主播放器顶掉 */
    var portraitOpen by mutableStateOf(false)
    /** AI 剧场播放页（漫剧/短剧）是否开着：它有自己的播放器，退后台要单独照顾 */
    var aiOpen by mutableStateOf(false)
    /** 停在抖音分区：整页黑底，状态栏/导航栏图标要转成白色，否则黑图标压黑底看不见 */
    var douyinOpen by mutableStateOf(false)
    /** App 是否退到后台（桌面/其它会话）：只有这时才允许后台听继续出声 */
    var appInBackground by mutableStateOf(false)
    /** 从通知 / 灵动岛 / 媒体卡进来的待打开视频，AppRoot 消费后跳到视频页 */
    var pendingVideo by mutableStateOf<Pair<String, String>?>(null)
    /** 短视频/竖屏点「详情页」时带过去的进度：视频页据此续播，不再从头开始 */
    var resumeBvid: String? = null
    var resumeMs: Long = 0L
    /** 多P视频：上次看的是哪一 P（观看历史里带着 cid），进视频页直接落到这一 P */
    var resumeCid: Long = 0L
    /** 「继续观看」长按选了「从头播放」：这个 bvid 进页时忽略本地/云端历史，从 0:00 起 */
    var resumeFromStart: Boolean = false
    /** 「点进视频默认竖屏」自动跳过的那条视频，避免返回时又被弹回竖屏 */
    var autoVerticalUsed: String? = null

    /** 切竖屏/横屏、进出全屏时，先抓一张当前画面垫着，避免新 Surface 起来那一帧黑屏 */
    var freezeFrame by mutableStateOf<android.graphics.Bitmap?>(null)

    /**
     * 转屏时盖在整屏上的播放器画面。系统转屏动画抓的是「当前窗口的快照」，
     * 以前抓整窗会把下面白色的评论页一起转，看着就是白闪一下；只抓视频这一帧、
     * 底下垫黑，旋转过程就是黑底带画面，不再闪白。
     */
    /**
     * 转全屏时把视频下方的内容先盖黑，转屏快照里就只剩视频和黑底，
     * 不会再连着白色评论页一起转。这里只记「从哪一像素开始盖」，不截播放器画面——
     * TextureView.getBitmap 会让解码器掉一帧，之前那几帧花屏/糊帧就是它搞出来的。
     */
    var coverFromPx by mutableStateOf(0)

    /** 从新消息通知点进来：AppRoot 消费后直接落到消息页 */
    var pendingMessages by mutableStateOf(false)

    /** 从「收到回复」点进来的评论：rpid 与它所在的一楼，视频页据此滚到那条评论 */
    var pendingComment by mutableStateOf<Pair<Long, Long>?>(null)
    fun requestOpenVideo(bvid: String, title: String) {
        if (bvid.isBlank()) return
        pendingVideo = bvid to title
    }
}

class MainActivity : ComponentActivity() {

    /** 退后台前是否在播放：返回前台时据此续播，避免切出去再回来视频被暂停 */
    private var wasPlayingBeforeBg = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        // 按机型能力决定液态玻璃是全效还是降级
        runCatching { com.lihuan.bili.data.GlassTier.detect(this) }
        if (Build.VERSION.SDK_INT >= 29) {
            // 系统自带的对比度蒙层会在状态栏显隐时刷一层白，转屏那一下特别明显，关掉
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        setContent {
            // 全局字体缩放：只改 sp 与 dp 的换算比例（fontScale），布局尺寸不变，
            // 字号变大时列表/卡片会按新的行高自己重排，不会把内容顶出屏幕
            val base = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(
                    base.density,
                    com.lihuan.bili.data.Settings.fontScale,
                ),
            ) {
                AppRoot()
            }
        }
        // 后台播放要在通知 / 灵动岛里露出来，没有通知权限就什么都不显示
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            runCatching { requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 9001) }
        }
        handleIntent(intent)
        // 开播提醒的常驻轮询在 App 存活期间跑，设置里打开才真正请求
        com.lihuan.bili.data.LiveAlert.start(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        AppController.appInBackground = false
        // 退后台前在播、回来时仍停在播放相关页：接着播，不保持暂停态
        if (wasPlayingBeforeBg) {
            wasPlayingBeforeBg = false
            if (AppController.videoOpen || AppController.mediaPageOpen) {
                runCatching { com.lihuan.bili.player.PlayerHolder.resume() }
            }
            if (AppController.aiOpen) {
                // AI 剧场那只不在主播放器上，单独放行
                runCatching { com.lihuan.bili.player.PlayerHolder.resumeBackground() }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        // 用户是暂停状态就退后台：把预载页和缓冲一起按住，不然 ExoPlayer 还会把 buffer 填满
        if (!com.lihuan.bili.player.PlayerHolder.isPlaying &&
            !com.lihuan.bili.data.Settings.backgroundPlay
        ) {
            runCatching { com.lihuan.bili.player.PlayerHolder.pauseSlots(keepActive = false) }
        }
        // 在播放相关页面的第一时间把前台服务拉起来（此时还在前台，不会被后台启动限制挡掉），
        // 之后退桌面只是切换会话，不用再临时 startService
        if (AppController.mediaPageOpen) {
            com.lihuan.bili.player.PlayerHolder.ensurePlaybackService()
        }
    }

    override fun onStop() {
        super.onStop()
        // 设置全量落盘：ColorOS 从最近任务清掉进程时不会等 apply() 的异步写，
        // 之前字号滑条就吃过这个亏——调完退出去，重进又回到旧值
        runCatching {
            com.lihuan.bili.data.Settings.persistAll()
            com.lihuan.bili.data.DouyinSign.persistCookies()
            com.lihuan.bili.data.Prefs.flush()
        }
        AppController.appInBackground = true
        // 观看数据别等到下次追加才落盘，退后台就写一次
        runCatching { com.lihuan.bili.data.WatchStats.flush() }
        wasPlayingBeforeBg = com.lihuan.bili.player.PlayerHolder.isPlaying
        // 竖屏 feed 每页一只播放器，不受下面那套主播放器逻辑管，单独按住
        // 后台播放照旧由开关决定：开就用流量也照播，关就彻底停
        val bgKeep = com.lihuan.bili.data.Settings.backgroundPlay
        runCatching {
            com.lihuan.bili.player.PlayerHolder.pauseSlots(keepActive = bgKeep)
        }
        com.lihuan.bili.data.DebugLog.player(
            "岛", "退后台 mediaPage=${AppController.mediaPageOpen} portrait=${AppController.portraitOpen} " +
                "在播=${com.lihuan.bili.player.PlayerHolder.isPlaying} 后台播放=$bgKeep",
        )
        // 页面标志可能在收球/转场那一瞬是 false，但播放器里明明挂着正在放的视频：
        // 这时也得把岛挂上，不然就是"有时候退桌面根本没有岛"
        val mediaContext = com.lihuan.bili.player.PlayerHolder.hasAnyPlayable() ||
            AppController.mediaPageOpen || AppController.aiOpen
        if (mediaContext && !AppController.pipMode) {
            if (AppController.portraitOpen) {
                // 竖屏 feed：先把当前页那只播放器钉成后台播放器，再挂服务。
                // 不这么做就要赌 ON_STOP 和 screenOn 谁先到，灵动岛就时有时无
                com.lihuan.bili.player.PlayerHolder.promoteSlotToBackground()
            } else if (AppController.aiOpen) {
                // AI 剧场：会话本来就挂着它（进播放页时已 setBackgroundPlayer），别在这儿清掉
                com.lihuan.bili.player.PlayerHolder.syncMediaSession()
            } else {
                // 详情页：会话必须挂主播放器。以前这里也会去 promote 竖屏残留的 slot，
                // 会话被抢到一只已经暂停/停掉的播放器上，灵动岛就时有时无
                com.lihuan.bili.player.PlayerHolder.clearBackgroundPlayer()
            }
            // 在视频页：暂停也保留媒体项和会话，退桌面后灵动岛一直在
            if (!bgKeep) {
                runCatching { com.lihuan.bili.player.PlayerHolder.pauseKeepSession() }
                // 竖屏/AI 剧场那只不归主播放器管，也要一起按住
                runCatching { com.lihuan.bili.player.PlayerHolder.pauseBackground() }
            }
            // 钉住：之后不管播放/暂停，都不让系统把前台和媒体卡撤掉（岛"过几秒自己没了"就是被撤了）
            com.lihuan.bili.player.PlayerHolder.pinIsland()
            com.lihuan.bili.player.PlayerHolder.showMediaCard()
        } else {
            // 不在视频页：该停的停、该收的收，媒体卡一并撤掉，不要冒灵动岛
            if (!AppController.pipMode) {
                val keep = com.lihuan.bili.player.PlayerHolder.isPlaying && bgKeep
                if (!keep) {
                    com.lihuan.bili.player.PlayerHolder.pauseAndStop()
                    com.lihuan.bili.ui.components.MiniReturn.hide()
                }
            }
            com.lihuan.bili.player.PlayerHolder.hideMediaCard()
        }
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(EXTRA_OPEN_VIDEO, false)) {
            intent.removeExtra(EXTRA_OPEN_VIDEO)
            val extraBvid = intent.getStringExtra(EXTRA_OPEN_VIDEO_BVID).orEmpty()
            val extraTitle = intent.getStringExtra(EXTRA_OPEN_VIDEO_TITLE).orEmpty()
            intent.removeExtra(EXTRA_OPEN_VIDEO_BVID)
            intent.removeExtra(EXTRA_OPEN_VIDEO_TITLE)
            val playing = com.lihuan.bili.player.PlayerHolder.detail
            val bvid = extraBvid.ifBlank { playing?.bvid.orEmpty() }
            if (bvid.isNotBlank()) {
                AppController.requestOpenVideo(
                    bvid,
                    extraTitle.ifBlank { playing?.title.orEmpty() },
                )
            }
        }
        if (intent.getBooleanExtra(EXTRA_OPEN_MESSAGES, false)) {
            intent.removeExtra(EXTRA_OPEN_MESSAGES)
            AppController.pendingMessages = true
        }
        if (intent.getBooleanExtra(EXTRA_OPEN_PIP, false) != true) return
        intent.removeExtra(EXTRA_OPEN_PIP)
        if (!AppController.videoOpen) return
        // 等窗口真正可见再进小窗，否则 enterPictureInPictureMode 会直接返回 false
        window.decorView.postDelayed({
            if (!AppController.pipMode) enterPip()
        }, 260L)
    }

    fun enterPip(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        return runCatching {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            enterPictureInPictureMode(params)
        }.getOrDefault(false)
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        AppController.pipMode = isInPictureInPictureMode
    }

    companion object {
        const val EXTRA_OPEN_PIP = "cocobili_open_pip"
        const val EXTRA_OPEN_MESSAGES = "cocobili_open_messages"
        const val EXTRA_OPEN_VIDEO = "cocobili_open_video"
        const val EXTRA_OPEN_VIDEO_BVID = "cocobili_open_bvid"
        const val EXTRA_OPEN_VIDEO_TITLE = "cocobili_open_title"
    }
}

