package com.lihuan.bili.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import androidx.core.app.NotificationCompat
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaStyleNotificationHelper
import com.lihuan.bili.MainActivity
import com.lihuan.bili.R
import com.google.common.collect.ImmutableList

/**
 * 媒体通知统一构建入口。
 * 前台服务自己发、media3 的 provider 也发，但都用同一个 channel 和同一个通知 id，
 * 保证系统（尤其荣耀 MagicOS 的控制中心媒体卡 / 灵动胶囊）能稳定接管这一条媒体通知。
 */
object CoCoMediaNotification {

    const val CHANNEL_ID = "cocobili_media"
    const val NOTIFICATION_ID = 1001

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "媒体播放",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "后台播放视频时的媒体控制"
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setSound(null, null)
            enableVibration(false)
        }
        nm.createNotificationChannel(channel)
    }

    fun build(context: Context, session: MediaSession): Notification {
        ensureChannel(context)
        val detail = PlayerHolder.detail
        val playing = PlayerHolder.isPlaying
        val toggle = PendingIntent.getService(
            context,
            2001,
            Intent(context, PlaybackService::class.java).setAction(PlaybackService.ACTION_TOGGLE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val content = session.sessionActivity ?: PendingIntent.getActivity(
            context,
            1002,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_OPEN_VIDEO, true)
                putExtra(MainActivity.EXTRA_OPEN_VIDEO_BVID, detail?.bvid.orEmpty())
                putExtra(MainActivity.EXTRA_OPEN_VIDEO_TITLE, detail?.title.orEmpty())
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val largeIcon = runCatching { BitmapFactory.decodeResource(context.resources, R.mipmap.ic_launcher) }.getOrNull()
        // 竖屏 feed 播的是 slot 播放器，PlayerHolder.detail 可能是别的视频：以会话那只播放器
        // 自己的元数据为准，通知/灵动岛的标题才不会串
        val sp = runCatching { PlayerHolder.sessionPlayer() }.getOrNull()
        val metaTitle = sp?.mediaMetadata?.title?.toString().orEmpty()
        val metaArtist = sp?.mediaMetadata?.artist?.toString().orEmpty()
        val title = metaTitle.takeIf { it.isNotBlank() }
            ?: detail?.title?.takeIf { it.isNotBlank() }
            ?: PlayerHolder.bgTitle.takeIf { it.isNotBlank() }
            ?: "Cheers"
        val sub = metaArtist.takeIf { it.isNotBlank() }
            ?: detail?.upName?.takeIf { it.isNotBlank() }
            ?: "Cheers"
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_player)
            .setContentTitle(title)
            .setContentText((if (playing) "正在播放 · " else "已暂停 · ") + sub)
            .setSubText("Cheers")
            .setContentIntent(content)
            .apply { if (largeIcon != null) setLargeIcon(largeIcon) }
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setOngoing(true)
            // 前台服务立刻生效：退桌面那一瞬间系统就抓得到媒体卡，不用等下一轮通知
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setColorized(true)
            .setColor(0xFFFB7299.toInt())
            .addAction(
                if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (playing) "暂停" else "播放",
                toggle,
            )
            .setStyle(
                MediaStyleNotificationHelper.MediaStyle(session)
                    .setShowActionsInCompactView(0)
            )
            .build()
    }
}

class CoCoMediaNotificationProvider(private val context: Context) : MediaNotification.Provider {

    override fun createNotification(
        mediaSession: MediaSession,
        customLayout: ImmutableList<CommandButton>,
        actionFactory: MediaNotification.ActionFactory,
        onNotificationChangedCallback: MediaNotification.Provider.Callback,
    ): MediaNotification {
        val notification = CoCoMediaNotification.build(context, mediaSession)
        return MediaNotification(CoCoMediaNotification.NOTIFICATION_ID, notification)
    }

    override fun handleCustomCommand(
        mediaSession: MediaSession,
        action: String,
        extras: android.os.Bundle,
    ): Boolean = false
}
