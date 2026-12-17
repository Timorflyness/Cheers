package com.lihuan.bili.data

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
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
 * 新私信提醒。
 *
 * 说明：B 站的推送是走它自己的长连接 + 厂商通道下发的，我们这边没有服务端，
 * 接不了小米/华为/OPPO/vivo 那套（要企业开发者账号、包名签名在厂商平台备案、
 * 再由服务端调各家 REST 接口下发）。这里做的是本机方案：
 *
 * 1. App 活着时每 90 秒拉一次私信会话，来新消息就发本地通知；
 * 2. App 被杀掉后靠 AlarmManager 每 15 分钟拉一次（系统会合并唤醒，实际有延迟）；
 * 3. 点通知直接进消息页。
 *
 * 只对「新出现的会话 / 会话时间往前走了」提醒，首次运行只记基线不弹通知，不会一开就炸一串。
 */
object MsgPush {
    private const val CHANNEL = "msg_alert"
    private const val SEEN_KEY = "msg_push_seen"
    private const val ALARM_REQ = 0x4D53
    const val ACTION_POLL = "com.lihuan.bili.MSG_POLL"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loopStarted = false

    @Volatile
    private var running = false

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "新消息", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "收到新的私信 / 回复时提醒"
            }
        )
    }

    /** App 在前台或后台存活期间的小轮询：比系统闹钟及时，但只在进程活着时有效。 */
    fun start(context: Context) {
        if (loopStarted) return
        loopStarted = true
        val app = context.applicationContext
        ensureChannel(app)
        scope.launch {
            while (true) {
                if (Settings.msgPush && Session.isLogin) {
                    runCatching { check(app) }
                }
                delay(90_000L)
            }
        }
    }

    /** 拉一次会话，跟上次记下的时间比，多出来的发通知。返回新消息条数。 */
    suspend fun check(context: Context): Int {
        if (!Settings.msgPush || !Session.isLogin) return 0
        if (running) return 0
        running = true
        try {
            val sessions = runCatching { BiliApi.chatSessions() }.getOrDefault(emptyList())
            if (sessions.isEmpty()) return 0
            val seen = loadSeen()
            val firstRun = seen.isEmpty()
            val fresh = ArrayList<ChatSession>()
            for (s in sessions) {
                val old = seen[s.mid]
                if (old == null) {
                    // 新会话：只有真的带未读才算新消息，老会话翻历史不会刷屏
                    if (s.unread > 0) fresh.add(s)
                } else if (s.time > old && s.unread > 0) {
                    fresh.add(s)
                }
            }
            saveSeen(sessions)
            if (firstRun) return 0
            fresh.take(3).forEach { notify(context, it) }
            return fresh.size
        } finally {
            running = false
        }
    }

    private fun loadSeen(): Map<Long, Long> {
        val raw = Prefs.str(SEEN_KEY, "")
        if (raw.isBlank()) return emptyMap()
        val out = HashMap<Long, Long>()
        raw.split(',').forEach { pair ->
            val parts = pair.split(':')
            if (parts.size == 2) {
                val mid = parts[0].toLongOrNull() ?: return@forEach
                val ts = parts[1].toLongOrNull() ?: return@forEach
                out[mid] = ts
            }
        }
        return out
    }

    private fun saveSeen(sessions: List<ChatSession>) {
        val text = sessions.take(60).joinToString(",") { "${it.mid}:${it.time}" }
        Prefs.put(SEEN_KEY, text)
    }

    private fun notify(context: Context, session: ChatSession) {
        ensureChannel(context)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_MESSAGES, true)
        }
        val pending = PendingIntent.getActivity(
            context,
            0x4D00 + (session.mid % 300).toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(session.name)
            .setContentText(session.preview)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .setGroup("cheers_msg")
            .build()
        runCatching { manager.notify(0x4D00 + (session.mid % 300).toInt(), notification) }
    }

    /* ---------------- 后台闹钟 ---------------- */

    private fun pending(context: Context): PendingIntent {
        val intent = Intent(context, MsgPollReceiver::class.java).setAction(ACTION_POLL)
        return PendingIntent.getBroadcast(
            context,
            ALARM_REQ,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun schedule(context: Context) {
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        runCatching { alarm.cancel(pending(context)) }
        runCatching {
            alarm.setInexactRepeating(
                AlarmManager.RTC,
                System.currentTimeMillis() + 60_000L,
                AlarmManager.INTERVAL_FIFTEEN_MINUTES,
                pending(context),
            )
        }
    }

    fun cancel(context: Context) {
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        runCatching { alarm.cancel(pending(context)) }
    }
}

/** 闹钟 / 开机广播：拉到后台跑一次检查，跑完再 finish，别让系统提前杀掉进程。 */
class MsgPollReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            if (Settings.msgPush) MsgPush.schedule(context)
            return
        }
        val pending = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { MsgPush.check(app) }
            runCatching { pending.finish() }
        }
    }
}
