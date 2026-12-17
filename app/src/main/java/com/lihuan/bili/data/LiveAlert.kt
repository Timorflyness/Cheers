package com.lihuan.bili.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.lihuan.bili.MainActivity
import com.lihuan.bili.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 关注的主播开播提醒：设置里打开后，App 存活期间每 5 分钟看一眼关注列表，
 * 新开播的发一条本地通知。间隔故意放长，避免常驻轮询耗电。
 */
object LiveAlert {
    private const val CHANNEL = "live_alert"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var started = false
    private var known = setOf<Long>()

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "开播提醒", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "关注的主播开播时提醒"
            }
        )
    }

    fun start(context: Context) {
        if (started) return
        started = true
        val app = context.applicationContext
        ensureChannel(app)
        scope.launch {
            var primed = false
            while (true) {
                if (Settings.liveAlert && Session.isLogin) {
                    val list = runCatching { BiliApi.liveFollows(20) }.getOrDefault(emptyList())
                    val liveIds = list.filter { it.live && it.roomId > 0L }.map { it.roomId }.toSet()
                    if (!primed) {
                        known = liveIds
                        primed = true
                    } else {
                        val fresh = list.filter { it.live && it.roomId > 0L && it.roomId !in known }
                        fresh.take(3).forEach { notify(app, it) }
                        known = known + liveIds
                        // 下播的从记录里拿掉，下次再开播还能提醒
                        known = known.intersect(liveIds)
                    }
                } else {
                    primed = false
                    known = emptySet()
                }
                delay(10L * 60 * 1000)
            }
        }
    }

    private fun notify(context: Context, room: LiveFollow) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            context,
            room.roomId.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("${room.uname} 正在直播")
            .setContentText(room.title.ifBlank { "快来看看" })
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        runCatching { manager.notify(room.roomId.toInt(), notification) }
    }
}
