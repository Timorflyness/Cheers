package com.lihuan.bili.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit
import java.util.zip.Inflater

/**
 * 直播间弹幕 / 留言。
 *
 * 以前是轮询 `dM/gethistory`，那个接口现在对没人气的房间、以及没带登录态时一律回空，
 * 表现就是「弹幕与留言 0 条、一直没人说话」。这里改成官方那套：连弹幕服务器
 * `wss://.../sub`，认证一次、30 秒心跳、按 zlib 解包，掉线自己重连。
 *
 * 只做「收」：进房、发弹幕还是走原来的接口。
 */
object LiveDanmaku {
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/131.0.0.0 Safari/537.36"

    // 自己建一个客户端：Net.client 设了 12 秒 callTimeout，长连接的 WebSocket 会被它掐掉
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private var socket: WebSocket? = null
    private var loop: Job? = null
    private var alive = false

    /** 一条连接要往界面回的东西：留言、真实在线人数、看过人数、进房提示 */
    class Sink(
        val onMsg: (LiveChat) -> Unit,
        val onOnline: (Long) -> Unit = {},
        val onWatched: (Long) -> Unit = {},
        val onInteract: (String, Int) -> Unit = { _, _ -> },
    )

    @Volatile private var sink: Sink? = null

    /** 诊断用：收了多少个包、连了几次、最后一次失败原因（界面空态会读它） */
    @Volatile var packets = 0
        private set
    /** 真正解析出的业务消息（弹幕 / 进房提示）条数：>0 才说明通道是活的 */
    @Volatile var messages = 0
        private set
    @Volatile var attempts = 0
        private set
    @Volatile var lastError = ""
        private set
    /** 只用来打一条日志：这次连接到底有没有收到过在线人数 */
    private var onlineSeen = false

    /** 同一房间的 token/节点复用：二十分钟内重连不再去请求 wbi 接口，省掉最容易卡住的一步 */
    private class Ticket(val token: String, val urls: List<String>, val at: Long)
    private val tickets = HashMap<Long, Ticket>()

    fun start(
        scope: CoroutineScope,
        roomId: Long,
        onMsg: (LiveChat) -> Unit,
        onOnline: (Long) -> Unit = {},
        onWatched: (Long) -> Unit = {},
        onInteract: (String, Int) -> Unit = { _, _ -> },
    ) {
        stop()
        alive = true
        packets = 0
        messages = 0
        attempts = 0
        lastError = ""
        onlineSeen = false
        sink = Sink(onMsg, onOnline, onWatched, onInteract)
        loop = scope.launch {
            var tries = 0
            // 先用登录态连；连着秒断两次才退回匿名（uid=0 不带 Cookie），别一断就降级
            var anon = !Session.isLogin
            var quickDrops = 0
            while (isActive && alive) {
                // 认证包里必须是真实房间号：短号会让服务端认不出这个房间，连上也收不到弹幕
                val authRoom = runCatching { BiliApi.realRoomId(roomId) }.getOrDefault(roomId)
                // 设备指纹和 token 并行取：这两步以前是一前一后串着等，白白多一个来回
                val buvidJob = CoroutineScope(Dispatchers.IO).async {
                    runCatching { BiliApi.buvid3() }.getOrDefault("")
                }
                val cached = synchronized(tickets) { tickets[authRoom] }
                    ?.takeIf { System.currentTimeMillis() - it.at < 20 * 60_000L }
                val info = cached?.let { it.token to it.urls }
                    ?: runCatching { BiliApi.liveDanmuInfo(authRoom) }.getOrNull()
                if (info == null) {
                    buvidJob.cancel()
                    tries++
                    attempts = tries
                    lastError = "取弹幕节点失败"
                    // 取不到 token 就慢慢重试，但绝不放弃：放弃之后这个房间的留言就永远不出来了
                    delay((600L * tries).coerceAtMost(5000L))
                    continue
                }
                val buvid = runCatching { buvidJob.await() }.getOrDefault("")
                if (cached == null) {
                    synchronized(tickets) { tickets[authRoom] = Ticket(info.first, info.second, System.currentTimeMillis()) }
                }
                val closed = CompletableDeferred<Unit>()
                val t0 = System.currentTimeMillis()
                attempts = tries + 1
                val packetsBefore = packets
                open(info.first, info.second, authRoom, closed, tries, anon, buvid)
                closed.await()
                if (!alive) return@launch
                // 这条连接收到过任何一帧，说明 token/节点是对的：重试计数清零，
                // 别因为一次长时间断开就把 60 次额度耗光、后面再也不连
                if (packets > packetsBefore) tries = 0
                tries++
                // 连上就断且活得很短：连着两次才判定登录态被拒，换匿名再试
                if (!anon && System.currentTimeMillis() - t0 < 1200L) {
                    quickDrops++
                    if (quickDrops >= 2) anon = true
                } else if (System.currentTimeMillis() - t0 > 3000L) {
                    quickDrops = 0
                }
                // 重连要快：400ms 起步，最多 1.5s；不设次数上限，断了就一直补
                delay((400L * tries).coerceAtMost(1500L))
            }
        }
    }

    fun stop() {
        alive = false
        sink = null
        loop?.cancel()
        loop = null
        runCatching { socket?.cancel() }
        socket = null
    }

    private suspend fun open(
        token: String,
        urls: List<String>,
        roomId: Long,
        closed: CompletableDeferred<Unit>,
        attempt: Int,
        anonymous: Boolean,
        buvid: String = "",
    ) {
        // 断线重连时换一个节点：某个节点连不上（或被墙）不会一直卡在同一个域名上
        val url = urls.getOrNull(attempt % urls.size.coerceAtLeast(1))
            ?: "wss://broadcastlv.chat.bilibili.com:443/sub"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Origin", "https://live.bilibili.com")
            .header("Referer", "https://live.bilibili.com/$roomId")
            // 握手带上登录态：只带 uid 不带 Cookie 时服务端认不出这个 uid，认证包一发就被断
            .apply {
                if (!anonymous && Session.header().isNotBlank()) header("Cookie", Session.header())
            }
            .build()
        val hbScope = CoroutineScope(Dispatchers.IO)
        // 设备指纹走缓存，外面已经并行取好了就不要再问一遍
        val buvidNow = buvid.ifBlank { runCatching { BiliApi.buvid3() }.getOrDefault("") }
        val uid = if (anonymous) 0L else Session.mid
        val received = java.util.concurrent.atomic.AtomicInteger(0)
        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val auth = buildString {
                    append("{\"uid\":")
                    append(uid)
                    append(",\"roomid\":").append(roomId)
                    append(",\"protover\":2,\"platform\":\"web\",\"type\":2")
                    append(",\"buvid\":\"").append(buvidNow).append("\"")
                    append(",\"key\":\"").append(token).append("\"}")
                }
                webSocket.send(packet(auth.toByteArray(), 7).toByteString())
                hbScope.launch {
                    while (alive) {
                        delay(30_000)
                        runCatching { webSocket.send(packet("[object Object]".toByteArray(), 2).toByteString()) }
                    }
                }
                // 看门狗：握上手但 12 秒一条都没下发的，当这条连接是假活，主动断掉重连
                hbScope.launch {
                    delay(12_000)
                    if (alive && received.get() == 0) runCatching { webSocket.close(1000, null) }
                }
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                received.incrementAndGet()
                packets++
                runCatching { handle(bytes.toByteArray()) }
                    .onFailure { lastError = "解析失败 " + (it.message ?: it.javaClass.simpleName) }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                hbScope.coroutineContext[Job]?.cancel()
                runCatching { webSocket.close(1000, null) }
                if (!closed.isCompleted) closed.complete(Unit)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                hbScope.coroutineContext[Job]?.cancel()
                if (!closed.isCompleted) closed.complete(Unit)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                hbScope.coroutineContext[Job]?.cancel()
                lastError = "连接失败 " + (t.message ?: t.javaClass.simpleName)
                if (!closed.isCompleted) closed.complete(Unit)
            }
        }
        socket = client.newWebSocket(request, listener)
    }

    /** 16 字节头：总长 / 头长 / 协议版本 / 操作码 / 序号，全部大端 */
    private fun packet(body: ByteArray, op: Int): ByteArray {
        val len = body.size + 16
        return ByteBuffer.allocate(len).apply {
            putInt(len)
            putShort(16)
            putShort(1)
            putInt(op)
            putInt(1)
            put(body)
        }.array()
    }

    private fun handle(raw: ByteArray) {
        val s = sink ?: return
        val buf = ByteBuffer.wrap(raw)
        while (buf.remaining() >= 16) {
            val len = buf.int
            val hdr = buf.short.toInt()
            val ver = buf.short.toInt()
            val op = buf.int
            buf.int
            val bodyLen = len - hdr
            if (bodyLen < 0 || bodyLen > buf.remaining()) return
            val body = ByteArray(bodyLen)
            buf.get(body)
            when {
                // 心跳回应里带着人气值，跟弹幕无关
                op == 3 || op == 8 -> Unit
                op == 5 -> when (ver) {
                    0 -> parseJson(String(body), s.onMsg, s.onOnline, s.onWatched, s.onInteract)
                    // 2 = zlib 压的，里面还是一串同样的包
                    2 -> {
                        val inflated = inflate(body)
                        if (inflated != null) handle(inflated)
                    }
                    // 3 = brotli 压的（服务端有时无视 protover 直接发这个）
                    3 -> {
                        val out = runCatching {
                            org.brotli.dec.BrotliInputStream(java.io.ByteArrayInputStream(body))
                                .use { it.readBytes() }
                        }.getOrNull()
                        if (out != null && out.isNotEmpty()) handle(out)
                    }
                    else -> Unit
                }
            }
        }
    }

    private fun inflate(data: ByteArray): ByteArray? {
        if (data.size <= 2) return null
        val inflater = Inflater()
        return try {
            inflater.setInput(data, 2, data.size - 2)
            val out = java.io.ByteArrayOutputStream(data.size * 4)
            val chunk = ByteArray(8192)
            while (!inflater.finished()) {
                val n = inflater.inflate(chunk)
                if (n == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break
                } else {
                    out.write(chunk, 0, n)
                }
            }
            out.toByteArray().takeIf { it.isNotEmpty() }
        } catch (t: Throwable) {
            null
        } finally {
            inflater.end()
        }
    }

    private fun parseJson(
        text: String,
        onMsg: (LiveChat) -> Unit,
        onOnline: (Long) -> Unit = {},
        onWatched: (Long) -> Unit = {},
        onInteract: (String, Int) -> Unit = { _, _ -> },
    ) {
        if (text.isBlank()) return
        if (!text.contains("DANMU_MSG") && !text.contains("ONLINE_RANK_COUNT") &&
            !text.contains("WATCHED_CHANGE") && !text.contains("INTERACT_WORD")
        ) return
        val obj = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return
        val cmd = obj.s("cmd")
        // 直播间真实在线人数：官方那行「正在观看」用的就是它（room/get_info 的 online 是人气值，会大几十倍）
        if (cmd.startsWith("ONLINE_RANK_COUNT") || cmd.startsWith("ONLINE_RANK_V2") ||
            cmd.startsWith("ONLINE_RANK_V3")
        ) {
            val d = obj.o("data")
            val n = d.l("online_count").takeIf { it > 0L } ?: d.l("count")
            if (n > 0L) {
                onOnline(n)
                if (!onlineSeen) {
                    onlineSeen = true
                    DebugLog.log("LIVE", "在线人数 $n cmd=$cmd")
                }
            }
            return
        }
        // 「X人看过」的累计值
        if (cmd.startsWith("WATCHED_CHANGE")) {
            val n = obj.o("data").l("num")
            if (n > 0L) onWatched(n)
            return
        }
        // 进房 / 关注 / 分享这类提示，官方也是当一行留言显示，房间安静时留言区不至于一片空白
        if (cmd.startsWith("INTERACT_WORD")) {
            if (cmd.endsWith("_V2")) {
                val pb = obj.o("data").s("pb")
                if (pb.isNotBlank()) {
                    val raw = runCatching {
                        android.util.Base64.decode(pb, android.util.Base64.DEFAULT)
                    }.getOrNull()
                    val parsed = raw?.let { protoNameAndType(it) }
                    if (parsed != null && parsed.first.isNotBlank()) {
                        messages++
                        onInteract(parsed.first, parsed.second)
                    }
                }
            } else {
                val d = obj.o("data")
                val name = d.s("uname").ifBlank { d.s("uinfo") }
                if (name.isNotBlank()) {
                    messages++
                    onInteract(name, d.l("msg_type").toInt())
                }
            }
            return
        }
        if (!cmd.startsWith("DANMU_MSG")) return
        val info = obj["info"] as? JsonArray ?: return
        val body = (info.getOrNull(1) as? JsonPrimitive)?.content.orEmpty()
        if (body.isBlank()) return
        // info[0][13] 是这条弹幕用到的表情（主播自定义表情也只在这里给图），先登记再抛给界面
        ((info.getOrNull(0) as? JsonArray)?.getOrNull(13) as? JsonObject)?.forEach { (_, value) ->
            val o = value as? JsonObject ?: return@forEach
            val url = o.s("url").ifBlank { o.s("gif_url") }
            if (url.isBlank()) return@forEach
            o.s("emoji").takeIf { it.isNotBlank() }?.let { Emotes.remember(it, url) }
            o.s("descript").takeIf { it.isNotBlank() }?.let { Emotes.remember(it, url) }
            o.s("emoticon_unique").takeIf { it.isNotBlank() }?.let { Emotes.remember(it, url) }
        }
        // info[2] = [uid, uname, ...]；info[3] = 粉丝牌 [等级, 名字, 主播名, 房间号, 颜色, ...]；
        // info[4][0] = 用户 UL 等级。缺字段都按 0/空处理，不影响出留言
        val u = info.getOrNull(2) as? JsonArray
        val uid = (u?.getOrNull(0) as? JsonPrimitive)?.content?.toLongOrNull() ?: 0L
        val user = (u?.getOrNull(1) as? JsonPrimitive)?.content
            ?.takeIf { it.isNotBlank() } ?: "观众"
        val medal = info.getOrNull(3) as? JsonArray
        val medalLevel = (medal?.getOrNull(0) as? JsonPrimitive)?.content?.toIntOrNull() ?: 0
        val medalName = (medal?.getOrNull(1) as? JsonPrimitive)?.content.orEmpty()
        val medalColor = (medal?.getOrNull(4) as? JsonPrimitive)?.content?.toIntOrNull() ?: 0
        val level = ((info.getOrNull(4) as? JsonArray)?.getOrNull(0) as? JsonPrimitive)
            ?.content?.toIntOrNull() ?: 0
        // info[7][2] = 1 是房管（这个位置各家用得比较随意，取不到就当不是）
        val isAdmin = ((info.getOrNull(7) as? JsonArray)?.getOrNull(2) as? JsonPrimitive)
            ?.content?.toIntOrNull() == 1
        messages++
        onMsg(
            LiveChat(
                nick = user,
                text = body,
                uid = uid,
                level = level,
                medalName = medalName.takeIf { it.isNotBlank() && medalLevel > 0 }.orEmpty(),
                medalLevel = medalLevel,
                medalColor = medalColor,
                isAdmin = isAdmin,
            )
        )
    }

    /**
     * INTERACT_WORD_V2 的 data.pb 是 protobuf：field 1 = uid，field 2 = 昵称，field 5 = 行为类型。
     * 只挑这两个字段，别处结构变了也不影响。
     */
    private fun protoNameAndType(bytes: ByteArray): Pair<String, Int>? {
        var i = 0
        var name: String? = null
        var type = 0
        while (i < bytes.size) {
            var key = 0L
            var shift = 0
            while (true) {
                if (i >= bytes.size) return name?.let { it to type }
                val c = bytes[i].toInt() and 0xFF
                i++
                key = key or ((c and 0x7F).toLong() shl shift)
                shift += 7
                if (c and 0x80 == 0) break
            }
            val field = (key ushr 3).toInt()
            when ((key and 7L).toInt()) {
                0 -> {
                    var v = 0L
                    var s = 0
                    while (true) {
                        if (i >= bytes.size) return name?.let { it to type }
                        val c = bytes[i].toInt() and 0xFF
                        i++
                        v = v or ((c and 0x7F).toLong() shl s)
                        s += 7
                        if (c and 0x80 == 0) break
                    }
                    if (field == 5) type = v.toInt()
                }
                2 -> {
                    var len = 0
                    var s = 0
                    while (true) {
                        if (i >= bytes.size) return name?.let { it to type }
                        val c = bytes[i].toInt() and 0xFF
                        i++
                        len = len or ((c and 0x7F) shl s)
                        s += 7
                        if (c and 0x80 == 0) break
                    }
                    if (len <= 0 || i + len > bytes.size) return name?.let { it to type }
                    if (field == 2) {
                        val guess = runCatching { String(bytes, i, len, Charsets.UTF_8) }.getOrNull()
                        if (guess != null && guess.isNotBlank()) name = guess
                    }
                    i += len
                }
                5 -> i += 4
                1 -> i += 8
                else -> return name?.let { it to type }
            }
        }
        return name?.let { it to type }
    }
}
