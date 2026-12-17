package com.lihuan.bili.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * 离线缓存：多连接分块下载到 App 私有目录（支持断点续传），整段下完再导出到用户选的目录。
 * 播放时优先读用户目录的文档 uri，读不到读私有文件。
 */
object DownloadStore {
    private const val CHANNEL_ID = "cocobili_download"
    private const val NOTICE_BASE = 7100

    /** 小于这个体积不值得多开连接，直接单流下 */
    private const val PARALLEL_MIN = 4L * 1024 * 1024

    private lateinit var ctx: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** bvid_cid -> 正在下载，防重复任务把进度搞乱 */
    private val running = ConcurrentHashMap<String, Boolean>()

    /**
     * 下载专用客户端：绝不能带 callTimeout。
     * 以前复用 Net.client，它带 12 秒总时限，大文件下到十几秒就被强行掐断，
     * 表现就是「下到 20% 归零重下」和「速度上不去」。
     */
    private val downloadClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(45, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .dispatcher(Dispatcher().apply {
                maxRequests = 64
                maxRequestsPerHost = 24
            })
            .connectionPool(ConnectionPool(24, 5, TimeUnit.MINUTES))
            .build()
    }

    val items = mutableStateListOf<CachedVideo>()
    /** bvid -> 0..1，只增不减 */
    val progress = mutableStateMapOf<String, Float>()
    val errors = mutableStateMapOf<String, String>()
    /** bvid -> 标题，下载中列表要用 */
    val activeTitles = mutableStateMapOf<String, String>()

    /** 上次选过的下载目录（SAF 树），下次点缓存时直接以它作为起点 */
    var treeUri: Uri? = null
        private set

    private fun dir(): File = File(ctx.filesDir, "downloads").apply { if (!exists()) mkdirs() }
    private fun indexFile(): File = File(dir(), "index.json")

    fun init(context: Context) {
        if (::ctx.isInitialized) return
        ctx = context.applicationContext
        treeUri = Prefs.str("download_tree_uri", "").takeIf { it.isNotBlank() }?.let {
            runCatching { Uri.parse(it) }.getOrNull()
        }
        runCatching { load() }
    }

    /** 本地缓存文件（旧版落在私有目录的条目才有） */
    fun fileFor(bvid: String, cid: Long): File? {
        val hit = items.firstOrNull { it.bvid == bvid && (cid <= 0L || it.cid == cid) } ?: return null
        if (hit.path.isBlank()) return null
        val f = File(hit.path)
        return if (f.exists() && f.length() > 1024) f else null
    }

    /** 存在用户目录里的那条：content:// 文档 uri */
    fun uriFor(bvid: String, cid: Long): Uri? {
        val hit = items.firstOrNull { it.bvid == bvid && (cid <= 0L || it.cid == cid) } ?: return null
        if (hit.uri.isBlank()) return null
        val exists = runCatching {
            ctx.contentResolver.openInputStream(Uri.parse(hit.uri))?.use { true } ?: false
        }.getOrDefault(false)
        return if (exists) Uri.parse(hit.uri) else null
    }

    fun isCached(bvid: String, cid: Long): Boolean =
        fileFor(bvid, cid) != null || uriFor(bvid, cid) != null

    /** 不探测能否读取，直接返回记下的文档 uri（个别文件管理器拒绝 openInputStream，播放器却读得了） */
    fun rawUriFor(bvid: String, cid: Long): Uri? {
        val hit = items.firstOrNull { it.bvid == bvid && (cid <= 0L || it.cid == cid) } ?: return null
        if (hit.uri.isBlank()) return null
        return runCatching { Uri.parse(hit.uri) }.getOrNull()
    }

    /**
     * @param target 用户在系统「保存到」里选好的那个文件（content 文档 uri）。
     * 为空就只存 App 私有目录。私有目录下完再导出，导出失败也不影响离线播放。
     */
    fun start(detail: VideoDetail, cid: Long, qn: Int, target: Uri? = null) {
        val bvid = detail.bvid
        if (bvid.isBlank() || cid <= 0L) return
        if (items.any { it.bvid == bvid && it.cid == cid }) return
        val key = "${bvid}_$cid"
        if (running.putIfAbsent(key, true) != null) return
        progress[bvid] = 0f
        activeTitles[bvid] = detail.title
        errors.remove(bvid)
        val noticeId = NOTICE_BASE + (bvid.hashCode() and 0xFF)
        notifyProgress(noticeId, detail.title, 0, 0L)
        scope.launch {
            try {
                val picked = pickSegments(bvid, cid, qn)
                if (picked == null) {
                    withContext(Dispatchers.Main) {
                        errors[bvid] = "取流失败，换个视频再试"
                        notifyDone(noticeId, detail.title, "下载失败：拿不到视频流", false)
                    }
                    return@launch
                }
                val segments = picked.first
                val gotQn = picked.second
                val expected = segments.sumOf { it.size.coerceAtLeast(0L) }
                val durationMs = segments.firstOrNull { it.durationMs > 0L }?.durationMs ?: 0L
                val local = buildLocalFile(bvid, cid, segments, expected, noticeId, detail.title)
                if (local == null) {
                    withContext(Dispatchers.Main) {
                        errors[bvid] = "网络断了，再点一次会接着下"
                        notifyDone(noticeId, detail.title, "下载中断，再点一次会接着下", false)
                    }
                    return@launch
                }
                var savedUri = ""
                if (target != null) {
                    val exported = exportTo(local, target)
                    if (exported) {
                        savedUri = target.toString()
                    } else {
                        runCatching { DocumentsContract.deleteDocument(ctx.contentResolver, target) }
                    }
                }
                val size = local.length()
                withContext(Dispatchers.Main) {
                    items.add(
                        0,
                        CachedVideo(
                            bvid = bvid,
                            cid = cid,
                            aid = detail.aid,
                            title = detail.title,
                            cover = detail.cover,
                            upName = detail.upName,
                            qn = gotQn,
                            durationMs = durationMs,
                            size = size,
                            path = local.absolutePath,
                            uri = savedUri,
                            time = System.currentTimeMillis(),
                        ),
                    )
                    persist()
                    notifyDone(
                        noticeId,
                        detail.title,
                        if (savedUri.isNotBlank()) "下载完成，已保存到你选的文件夹"
                        else "下载完成，已存到离线缓存",
                        true,
                    )
                    progress[bvid] = 1f
                }
            } finally {
                running.remove(key)
                withContext(Dispatchers.Main) {
                    if (progress[bvid]?.let { it >= 1f } != true) progress.remove(bvid)
                    activeTitles.remove(bvid)
                }
            }
        }
    }

    /** 逐档往下退，拿到能下的那一档：返回（全部分段, 实际清晰度） */
    private suspend fun pickSegments(bvid: String, cid: Long, qn: Int): Pair<List<BiliApi.CacheUrl>, Int>? {
        for (q in listOf(qn, 80, 64, 32, 16).distinct()) {
            if (q <= 0) continue
            val r = runCatching { BiliApi.cacheSegments(bvid, cid, q) }.getOrDefault(emptyList())
            if (r.isNotEmpty()) return r to q
        }
        return null
    }

    /** 全部分段下到私有目录，再按顺序合成一个 mp4 */
    private suspend fun buildLocalFile(
        bvid: String,
        cid: Long,
        segments: List<BiliApi.CacheUrl>,
        expected: Long,
        noticeId: Int,
        title: String,
    ): File? {
        val base = dir()
        val pieces = ArrayList<File>()
        var done = 0L
        segments.forEachIndexed { index, seg ->
            val files = fetchSegment(base, "${bvid}_${cid}_$index", seg, bvid, noticeId, title, done, expected)
                ?: return null
            pieces.addAll(files)
            done += files.sumOf { it.length() }
        }
        val merged = File(base, "${bvid}_$cid.mp4")
        if (merged.exists()) merged.delete()
        val ok = if (pieces.size == 1) {
            pieces[0].renameTo(merged) || (copyFile(pieces[0], merged) && pieces[0].delete())
        } else {
            // 分片合并走 FileChannel.transferFrom（内核零拷贝），不再用户态逐块搬
            runCatching {
                java.io.RandomAccessFile(merged, "rw").use { raf ->
                    var pos = 0L
                    pieces.forEach { p ->
                        java.io.FileInputStream(p).use { input ->
                            val channel = input.channel
                            val size = channel.size()
                            var written = 0L
                            while (written < size) {
                                val n = raf.channel.transferFrom(channel, pos + written, size - written)
                                if (n <= 0L) break
                                written += n
                            }
                            pos += written
                        }
                    }
                    raf.setLength(pos)
                }
                true
            }.getOrDefault(false)
        }
        if (!ok || (expected > 0L && merged.length() < expected - 8192L)) {
            merged.delete()
            return null
        }
        pieces.forEach { if (it.exists()) it.delete() }
        return merged
    }

    /**
     * 一个分段分成多个 Range 分片并发下载，每片单独落 .part（断了只补这一片）。
     * 小文件或 CDN 不支持 Range 时退回单连接。
     */
    private suspend fun fetchSegment(
        base: File,
        key: String,
        seg: BiliApi.CacheUrl,
        bvid: String,
        noticeId: Int,
        title: String,
        baseDone: Long,
        expected: Long,
    ): List<File>? {
        val total = seg.size
        if (total >= PARALLEL_MIN) {
            // 分片越多单域名越容易被限速，这里同时把分片摊到主链和 backup_url 的几个镜像上
            val sources = (listOf(seg.url) + seg.backups).distinct().take(4)
            val count = when {
                total >= 64L * 1024 * 1024 -> 16
                total >= 16L * 1024 * 1024 -> 10
                else -> 6
            }.coerceAtLeast(2 * sources.size)
                .coerceAtMost((total / (1024L * 1024L)).toInt().coerceAtLeast(2))
            val span = (total + count - 1) / count
            val parts = ArrayList<Pair<LongRange, File>>(count)
            for (k in 0 until count) {
                val start = k * span
                if (start >= total) break
                parts.add((start until minOf(total, start + span)) to File(base, "${key}_p$k.part"))
            }
            if (parts.size >= 2) {
                val results = coroutineScope {
                    val ticker = launch {
                        while (isActive) {
                            emitProgress(bvid, noticeId, title, baseDone + parts.sumOf { it.second.length() }, expected)
                            delay(280)
                        }
                    }
                    val okList = parts.mapIndexed { k, (range, file) ->
                        async(Dispatchers.IO) {
                            fetchRange(file, sources[k % sources.size], range.first, range.last, bvid)
                        }
                    }.map { it.await() }
                    ticker.cancel()
                    okList
                }
                if (results.all { it }) {
                    emitProgress(bvid, noticeId, title, baseDone + parts.sumOf { it.second.length() }, expected)
                    return parts.map { it.second }
                }
                parts.forEach { runCatching { it.second.delete() } }
            }
        }
        val single = File(base, "${key}_c0.part")
        return if (fetchSingle(single, seg, bvid, noticeId, title, baseDone, expected)) listOf(single) else null
    }

    /** 拉一个字节区间到分片文件，续传时从分片已有长度接着要 */
    private suspend fun fetchRange(file: File, url: String, start: Long, end: Long, bvid: String): Boolean =
        withContext(Dispatchers.IO) {
            val want = end - start + 1
            var idle = 0
            repeat(4) {
                val have = if (file.exists()) file.length() else 0L
                if (have >= want) return@withContext true
                val before = have
                runCatching { pullRange(file, url, start + have, end, bvid) }
                val now = if (file.exists()) file.length() else 0L
                if (now >= want) return@withContext true
                idle = if (now > before) 0 else idle + 1
                if (idle >= 2) return@withContext false
                delay(400L * (idle + 1))
            }
            val now = if (file.exists()) file.length() else 0L
            now >= want
        }

    private fun pullRange(file: File, url: String, from: Long, end: Long, bvid: String) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", PlayerUa)
            .header("Referer", "https://www.bilibili.com/video/$bvid/")
            .header("Cookie", Session.header())
            .header("Accept-Encoding", "identity")
            .header("Range", "bytes=$from-$end")
            .build()
        downloadClient.newCall(request).execute().use { response ->
            if (response.code != 206 && response.code != 200) throw IOException("HTTP ${response.code}")
            // 要的是区间却回了整段，说明这个 CDN 不认 Range，继续写会错位
            if (response.code == 200 && from > 0L) throw IOException("range ignored")
            val body = response.body ?: throw IOException("empty body")
            val append = response.code == 206 && from > 0L
            FileOutputStream(file, append).use { out ->
                body.byteStream().use { input ->
                    val buffer = ByteArray(512 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n <= 0) break
                        out.write(buffer, 0, n)
                    }
                    out.flush()
                }
            }
        }
    }

    /** 单连接整段下，带断点续传与进度 */
    private suspend fun fetchSingle(
        file: File,
        seg: BiliApi.CacheUrl,
        bvid: String,
        noticeId: Int,
        title: String,
        baseDone: Long,
        expected: Long,
    ): Boolean = withContext(Dispatchers.IO) {
        var idle = 0
        var lastSpeedAt = System.currentTimeMillis()
        var lastSpeedBytes = if (file.exists()) file.length() else 0L
        repeat(8) {
            val have = if (file.exists()) file.length() else 0L
            if (seg.size > 0L && have >= seg.size - 8192L) return@withContext true
            val before = have
            runCatching {
                val request = Request.Builder()
                    .url(seg.url)
                    .header("User-Agent", PlayerUa)
                    .header("Referer", "https://www.bilibili.com/video/$bvid/")
                    .header("Cookie", Session.header())
                    .header("Accept-Encoding", "identity")
                    .apply { if (have > 0L) header("Range", "bytes=$have-") }
                    .build()
                downloadClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                    val body = response.body ?: throw IOException("empty body")
                    val append = have > 0L && response.code == 206
                    var got = if (append) have else 0L
                    var lastNotify = 0L
                    FileOutputStream(file, append).use { out ->
                        body.byteStream().use { input ->
                            val buffer = ByteArray(256 * 1024)
                            while (true) {
                                val n = input.read(buffer)
                                if (n <= 0) break
                                out.write(buffer, 0, n)
                                got += n
                                val now = System.currentTimeMillis()
                                if (now - lastNotify > 300) {
                                    lastNotify = now
                                    val speed = if (now - lastSpeedAt > 600) {
                                        val bps = (got - lastSpeedBytes) * 1000L / (now - lastSpeedAt)
                                        lastSpeedAt = now
                                        lastSpeedBytes = got
                                        bps
                                    } else 0L
                                    emitProgress(bvid, noticeId, title, baseDone + got, expected, speed)
                                }
                            }
                            out.flush()
                        }
                    }
                    emitProgress(bvid, noticeId, title, baseDone + got, expected)
                    if (seg.size > 4096L && got < seg.size - 8192L) throw IOException("short $got/${seg.size}")
                }
            }
            val now = if (file.exists()) file.length() else 0L
            if (seg.size > 0L && now >= seg.size - 8192L) return@withContext true
            idle = if (now > before) 0 else idle + 1
            if (idle >= 3) return@withContext false
            delay(600L * (idle + 1))
        }
        val now = if (file.exists()) file.length() else 0L
        seg.size in 1..(now + 8192L)
    }

    /** 进度只往上走，重试也不会倒回去 */
    private suspend fun emitProgress(
        bvid: String,
        noticeId: Int,
        title: String,
        done: Long,
        expected: Long,
        speed: Long = 0L,
    ) {
        if (expected <= 0L) return
        val p = (done.toFloat() / expected).coerceIn(0f, 0.99f)
        withContext(Dispatchers.Main) {
            val old = progress[bvid] ?: 0f
            val shown = maxOf(old, p)
            progress[bvid] = shown
            notifyProgress(noticeId, title, (shown * 100).toInt(), speed)
        }
    }

    /** 把下好的私有文件整份导出到用户选的文档 uri */
    private suspend fun exportTo(local: File, target: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val out = ctx.contentResolver.openOutputStream(target, "wt")
                ?: ctx.contentResolver.openOutputStream(target)
                ?: return@runCatching false
            out.use { o ->
                local.inputStream().use { it.copyTo(o, 512 * 1024) }
                o.flush()
            }
            true
        }.getOrDefault(false)
    }

    private fun copyFile(src: File, dst: File): Boolean = runCatching {
        FileOutputStream(dst).use { out -> src.inputStream().use { it.copyTo(out, 512 * 1024) } }
        true
    }.getOrDefault(false)

    /** 下载进度通知：常驻一条进度条，完成/失败后自动可划掉 */
    private fun notifyProgress(id: Int, title: String, percent: Int, speed: Long = 0L) {
        if (!::ctx.isInitialized) return
        ensureChannel()
        val text = if (speed > 0L) "${formatSpeed(speed)} · $percent%" else "$percent%"
        val builder = androidx.core.app.NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("正在缓存 · $title")
            .setContentText(text)
            .setProgress(100, percent.coerceIn(0, 100), false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(androidx.core.app.NotificationCompat.PRIORITY_LOW)
        runCatching {
            androidx.core.app.NotificationManagerCompat.from(ctx).notify(id, builder.build())
        }
    }

    private fun formatSpeed(bytesPerSec: Long): String =
        if (bytesPerSec >= 1024L * 1024L) {
            String.format(java.util.Locale.US, "%.1f MB/s", bytesPerSec / 1024f / 1024f)
        } else {
            "${(bytesPerSec / 1024L).coerceAtLeast(0L)} KB/s"
        }

    private fun notifyDone(id: Int, title: String, text: String, success: Boolean) {
        if (!::ctx.isInitialized) return
        ensureChannel()
        val builder = androidx.core.app.NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(
                if (success) android.R.drawable.stat_sys_download_done
                else android.R.drawable.stat_notify_error
            )
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setPriority(androidx.core.app.NotificationCompat.PRIORITY_DEFAULT)
        runCatching {
            androidx.core.app.NotificationManagerCompat.from(ctx).notify(id, builder.build())
        }
    }

    private fun ensureChannel() {
        val nm = ctx.getSystemService(android.app.NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        nm.createNotificationChannel(
            android.app.NotificationChannel(
                CHANNEL_ID,
                "离线缓存下载",
                android.app.NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "缓存视频到本地时的下载进度"
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            },
        )
    }

    fun delete(item: CachedVideo) {
        if (item.path.isNotBlank()) runCatching { File(item.path).delete() }
        if (item.uri.isNotBlank()) runCatching {
            DocumentsContract.deleteDocument(ctx.contentResolver, Uri.parse(item.uri))
        }
        items.remove(item)
        persist()
    }

    fun clearAll() {
        items.forEach {
            if (it.path.isNotBlank()) runCatching { File(it.path).delete() }
            if (it.uri.isNotBlank()) runCatching {
                DocumentsContract.deleteDocument(ctx.contentResolver, Uri.parse(it.uri))
            }
        }
        items.clear()
        runCatching { indexFile().delete() }
        persist()
    }

    private fun persist() {
        runCatching {
            val array = JSONArray()
            items.forEach { item ->
                array.put(
                    JSONObject().apply {
                        put("bvid", item.bvid)
                        put("cid", item.cid)
                        put("aid", item.aid)
                        put("title", item.title)
                        put("cover", item.cover)
                        put("upName", item.upName)
                        put("qn", item.qn)
                        put("durationMs", item.durationMs)
                        put("size", item.size)
                        put("path", item.path)
                        put("uri", item.uri)
                        put("time", item.time)
                    }
                )
            }
            indexFile().writeText(array.toString())
        }
    }

    private fun load() {
        val file = indexFile()
        if (!file.exists()) return
        val array = JSONArray(file.readText())
        val list = ArrayList<CachedVideo>()
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val path = o.optString("path")
            val uri = o.optString("uri")
            // 文件被删了、目录权限没了就跳过，宁可不显示也不留死条目
            if (uri.isBlank() && !File(path).exists()) continue
            list.add(
                CachedVideo(
                    bvid = o.optString("bvid"),
                    cid = o.optLong("cid"),
                    aid = o.optLong("aid"),
                    title = o.optString("title"),
                    cover = o.optString("cover"),
                    upName = o.optString("upName"),
                    qn = o.optInt("qn"),
                    durationMs = o.optLong("durationMs"),
                    size = o.optLong("size"),
                    path = path,
                    uri = uri,
                    time = o.optLong("time"),
                )
            )
        }
        items.clear()
        items.addAll(list)
    }

    private const val PlayerUa =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/131.0.0.0 Safari/537.36"
}
