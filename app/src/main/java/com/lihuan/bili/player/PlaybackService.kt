package com.lihuan.bili.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.MediaStyleNotificationHelper
import com.lihuan.bili.MainActivity
import com.lihuan.bili.R
import com.lihuan.bili.data.SleepTimer

/**
 * 后台播放：把共享播放器挂到 MediaSession，由前台服务维持播放。
 * 系统媒体控制（通知 / 灵动岛 / 实况窗）直接读 MediaSession 的播放状态和进度。
 * 通知和 MediaSession 的点击入口都指向当前视频，荣耀等系统会把它当成可交互的媒体卡。
 *
 * 这里不依赖 media3 自己什么时候转前台：只要服务活着、有视频在放，
 * 就自己发一条带 session token 的 MediaStyle 通知并 startForeground，
 * 保证控制中心一定拿得到 Cheers 的媒体卡。
 */
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null
    private var sessionPlayer: Player? = null
    private val handler = Handler(Looper.getMainLooper())

    /** 换视频时同步刷新点击入口，避免灵动岛点开的还是上一集 */
    private val mediaListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            session?.setSessionActivity(videoIntent())
            refreshNotification()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            refreshNotification()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            refreshNotification()
        }

        override fun onMediaMetadataChanged(mediaMetadata: androidx.media3.common.MediaMetadata) {
            refreshNotification()
        }
    }
    /** 只要还在播，每 2 秒补发一次媒体通知：荣耀这类系统偶尔会丢首帧通知 */
    private val mediaTicker = object : Runnable {
        override fun run() {
            // 自愈：会话挂的播放器被换掉/被释放（竖屏页滑走、转详情页）时重新建会话，
            // 不然会出现"进后台一开始有岛，过几秒自己没了"
            runCatching {
                val want = PlayerHolder.sessionPlayer()
                if (session == null || sessionPlayer !== want) buildSession()
            }
            // 只要服务活着就一直补发：暂停时也保持媒体卡，别让系统把它回收掉
            refreshNotification()
            handler.postDelayed(this, 2000L)
        }
    }
    private val sleepTick = object : Runnable {
        override fun run() {
            // 睡眠定时到点：不管页面在不在，都由服务把播放按停
            if (SleepTimer.check()) PlayerHolder.pause()
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        running = true
        // 一建服务就把媒体通道建好：诊断里"媒体通道未创建"就是因为之前只在发通知时才建
        CoCoMediaNotification.ensureChannel(this)
        PlayerHolder.player().addListener(mediaListener)
        // 先装好通知提供器，再建会话：部分系统在会话注册的瞬间就会抓一次媒体卡
        setMediaNotificationProvider(CoCoMediaNotificationProvider(this))
        buildSession()
        // 服务可能在 detail 写入前就被拉起，补刷一次点击入口
        handler.postDelayed({ session?.setSessionActivity(videoIntent()) }, 280L)
        // media3 在部分 ROM 上不会主动转前台，自己补一次，确保媒体卡真的挂上去
        handler.postDelayed({ refreshNotification() }, 300L)
        handler.post(mediaTicker)
        handler.postDelayed(sleepTick, 1000L)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_TOGGLE) {
            PlayerHolder.togglePlay()
            refreshNotification()
            return START_STICKY
        }
        if (intent?.action == ACTION_HIDE) {
            // 不在视频页就退后台：撤掉媒体卡，灵动岛不出现
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                }
            }
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_SWITCH_PLAYER) {
            // 竖屏页进后台 / 回前台：把 MediaSession 换成当前真正在播的那只播放器
            buildSession()
            refreshNotification()
            return START_STICKY
        }
        return super.onStartCommand(intent, flags, startId)
    }

    /** 按 PlayerHolder.sessionPlayer() 建会话；换播放器时先释放旧会话 */
    private fun buildSession() {
        val player = PlayerHolder.sessionPlayer()
        if (session != null && player === sessionPlayer) return
        // 先建新会话再放旧的：先 release 会出现几秒"没有会话"的空档，系统就会把灵动岛撤掉
        com.lihuan.bili.data.DebugLog.player(
            "岛", "会话挂到 ${if (player === PlayerHolder.bgPlayer) "竖屏slot" else "主播放器"} " +
                "state=${player.playbackState} 有媒体=${player.mediaItemCount > 0}",
        )
        val old = session
        sessionPlayer = player
        runCatching {
            session = MediaSession.Builder(this, player)
                .setSessionActivity(videoIntent())
                .build()
        }
        runCatching { old?.release() }
    }

    /**
     * media3 默认实现会在「暂停 / 不需要前台」时把前台撤掉（stopForeground），
     * 灵动岛就是跟着这个闪一下就没了。这里自己接管：只要还在视频页退后台，就一直在前台。
     */
    override fun onUpdateNotification(
        session: MediaSession,
        startInForegroundRequired: Boolean,
    ) {
        // 一律自己发：media3 默认会在"暂停/不需要前台"时 stopForeground，
        // 前端一撤，系统那边的灵动岛就跟着撤掉——这就是"退桌面有岛，几秒后自己消失"
        refreshNotification()
    }

    /** 发一条带 MediaSession token 的常驻媒体通知，并把服务转前台。 */
    private fun refreshNotification() {
        val session = session ?: return
        // 没有可播内容（页面已经退干净）就别挂常驻通知
        if (!PlayerHolder.hasAnyPlayable()) return
        runCatching {
            val notification = CoCoMediaNotification.build(this, session)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    CoCoMediaNotification.NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                )
            } else {
                startForeground(CoCoMediaNotification.NOTIFICATION_ID, notification)
            }
        }.onFailure {
            com.lihuan.bili.data.DebugLog.player("岛", "发通知失败 ${it::class.simpleName} ${it.message}")
        }
    }

    /** 点通知 / 灵动岛：回到正在播放的视频页；拿不到视频信息时退回首页。 */
    private fun videoIntent(): PendingIntent {
        val detail = PlayerHolder.detail
        val bvid = detail?.bvid.orEmpty().ifBlank { PlayerHolder.bgBvid }
        val title = detail?.title.orEmpty().ifBlank { PlayerHolder.bgTitle }
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_VIDEO, true)
            putExtra(MainActivity.EXTRA_OPEN_VIDEO_BVID, bvid)
            putExtra(MainActivity.EXTRA_OPEN_VIDEO_TITLE, title)
        }
        return PendingIntent.getActivity(
            this,
            1002,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        running = false
        handler.removeCallbacks(sleepTick)
        handler.removeCallbacks(mediaTicker)
        PlayerHolder.player().removeListener(mediaListener)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            }
        }
        session?.release()
        session = null
        super.onDestroy()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // 从最近任务里划掉 App 时别立刻收服务：此时用户多半还停在视频页看剧，
        // 媒体卡/灵动岛要留着；真正该收的时候是退后台且不在播放页（由 Activity 调 hideMediaCard）
        super.onTaskRemoved(rootIntent)
    }

    companion object {
        const val ACTION_TOGGLE = "com.lihuan.bili.player.TOGGLE"
        const val ACTION_HIDE = "com.lihuan.bili.player.HIDE"
        const val ACTION_SWITCH_PLAYER = "com.lihuan.bili.player.SWITCH_PLAYER"

        /** 给设置页的媒体卡诊断用：前台服务是否真的活着 */
        @Volatile
        var running: Boolean = false
            private set
    }
}
