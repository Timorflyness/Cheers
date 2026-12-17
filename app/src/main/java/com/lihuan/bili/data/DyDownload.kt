package com.lihuan.bili.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.compose.runtime.mutableStateMapOf
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * ★ 24.86：抖音视频下载。
 *
 * 只做三件事：**快**、**能选文件夹**、**状态栏能看到进度**。
 * - 快：先探一次总长度，然后 6 条 Range 请求同时从 6 个位置往回拉，写进同一个文件的对应偏移；
 *   服务器不认 Range（返回 200）就退回单流整条拉，不会卡死。
 * - 文件夹：用户在「更多 → 下载」里用系统的「选择文件夹」挑一次，之后记住（SAF 授权持久化）；
 *   没挑过就默认存到 相册/Movies/Cheers。
 * - 进度：常驻一条通知，带百分比 + 实时速度，下完变成「已保存 · 点一下打开所在应用」。
 */
object DyDownload {

    private const val CH = "dy_download"
    private const val NOTI_BASE = 8100
    private const val THREADS = 6

    /** 视频 id → 0f..1f（<0 表示在解析地址/探长度） */
    val progress = mutableStateMapOf<String, Float>()

    /**
     * ★ 24.87：下完的记一笔（id → 存到哪儿了）。
     * 以前下完就把 progress 抹掉，界面又变回「开始下载」—— 用户看不出到底下没下完
     */
    val done = androidx.compose.runtime.mutableStateMapOf<String, String>()

    fun isDone(id: String): Boolean = done.containsKey(id)

    private val jobs = HashMap<String, kotlinx.coroutines.Job>()
    private val scope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.Dispatchers.IO + kotlinx.coroutines.SupervisorJob(),
    )
    private var nextId = NOTI_BASE

    fun running(id: String): Boolean = jobs.containsKey(id)

    fun cancel(ctx: Context, id: String) {
        jobs.remove(id)?.cancel()
        progress.remove(id)
        runCatching {
            androidx.core.app.NotificationManagerCompat.from(ctx).cancel(NOTI_BASE + id.hashCode() and 0xFFFF)
        }
    }

    /** 起一个下载；同一支视频重复点只当一次 */
    fun start(ctx: Context, post: DouyinApi.Post, urls: List<String>) {
        val list = urls.filter { it.isNotBlank() }.distinct()
        if (list.isEmpty()) return
        if (jobs.containsKey(post.id)) return
        val app = ctx.applicationContext
        val job = scope.launch {
            val nid = NOTI_BASE + (post.id.hashCode() and 0xFFFF)
            progress[post.id] = -1f
            done.remove(post.id)
            notifyProgress(app, nid, post.title, 0, 0L, true)
            val tmp = File(app.cacheDir, "dytmp").apply { mkdirs() }
                .let { File(it, "${post.id}.mp4") }
            val ok = runCatching { download(app, post.id, list, tmp) { done, total, speed ->
                val p = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
                progress[post.id] = p
                notifyProgress(app, nid, post.title, (p * 100).toInt(), speed, false)
            } }.getOrDefault(false)

            if (!ok) {
                progress.remove(post.id)
                notifyDone(app, nid, "下载失败", post.title.take(40), false)
                jobs.remove(post.id)
                return@launch
            }
            val saved = runCatching { export(app, tmp, saveName(post)) }.getOrNull()
            tmp.delete()
            jobs.remove(post.id)
            if (saved != null) {
                // 留个「已完成」：进度停在 100%，再记一条存到哪儿了（界面靠它显示「已完成」）
                progress[post.id] = 1f
                done[post.id] = saved
                notifyDone(app, nid, "已保存到本地", saved, true)
            } else {
                progress.remove(post.id)
                notifyDone(app, nid, "下载失败", "存不进你选的文件夹，换个文件夹再试", false)
            }
        }
        jobs[post.id] = job
    }

    private fun saveName(post: DouyinApi.Post): String {
        val raw = post.title.replace(Regex("[\\\\/:*?\"<>|\\n\\r\\t]"), " ").trim()
        val base = if (raw.isBlank()) "抖音_${post.id.takeLast(6)}" else raw.take(40)
        return "${base}_${post.id.takeLast(6)}.mp4"
    }

    // —— 真正的下载 ——

    private fun req(url: String, from: Long, to: Long): okhttp3.Request {
        val b = okhttp3.Request.Builder()
            .url(url)
            .header("Referer", "https://www.douyin.com/")
            .header("User-Agent", DouyinSign.API_UA)
            .header("Accept", "*/*")
        val cookie = runCatching { DouyinSign.cookie() }.getOrDefault("")
        if (cookie.isNotBlank()) b.header("Cookie", cookie)
        if (from >= 0) b.header("Range", "bytes=$from-$to")
        return b.get().build()
    }

    private fun totalOf(resp: okhttp3.Response): Long {
        val cr = resp.header("Content-Range") ?: return -1L
        val slash = cr.lastIndexOf('/')
        if (slash < 0) return -1L
        return cr.substring(slash + 1).trim().toLongOrNull() ?: -1L
    }

    /**
     * 多线程分段下载。返回 true 表示文件完整落好。
     * @param onTick 每 300ms 回调一次（已下载字节 / 总字节 / 速度 B/s）
     */
    private suspend fun download(
        ctx: Context,
        id: String,
        urls: List<String>,
        out: File,
        onTick: (Long, Long, Long) -> Unit,
    ): Boolean = kotlinx.coroutines.coroutineScope {
        // 1) 挑一条能用的地址：先探总长度、确认认不认 Range
        var url = ""
        var total = -1L
        var ranged = false
        for (u in urls) {
            runCatching {
                Net.client.newCall(req(u, 0, 1)).execute().use { r ->
                    val t = totalOf(r)
                    if (r.code == 206 && t > 0L) {
                        url = u
                        total = t
                        ranged = true
                    } else if (r.isSuccessful) {
                        // 200：服务器不认 Range，只能整条拉
                        url = u
                        total = r.body?.contentLength() ?: -1L
                        ranged = false
                    }
                }
            }
            if (url.isNotBlank()) break
        }
        if (url.isBlank()) return@coroutineScope false

        if (!ranged || total <= 0L) {
            // 整条拉，进度用已下载字节数估（总长度未知就报 0）
            val got = AtomicLong(0L)
            runCatching {
                Net.client.newCall(req(url, -1, -1)).execute().use { r ->
                    if (!r.isSuccessful) return@use
                    val len = r.body?.contentLength() ?: -1L
                    out.outputStream().use { o ->
                        r.body?.byteStream()?.use { input ->
                            val buf = ByteArray(256 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                o.write(buf, 0, n)
                                got.addAndGet(n.toLong())
                                onTick(got.get(), len, 0L)
                            }
                        }
                    }
                }
            }
            return@coroutineScope out.length() > 0L
        }

        val done = AtomicLong(0L)
        val speed = AtomicLong(0L)
        val err = AtomicReference<Throwable?>(null)

        // 2) 分 6 段并发拉
        val n = if (ranged) THREADS else 1
        RandomAccessFile(out, "rw").use { raf -> raf.setLength(total) }
        val chunk = if (ranged) (total + n - 1) / n else total

        val monitor = launch {
            var lastDone = 0L
            var lastAt = System.currentTimeMillis()
            while (isActive) {
                kotlinx.coroutines.delay(300)
                val now = System.currentTimeMillis()
                val cur = done.get()
                val dt = (now - lastAt).coerceAtLeast(1L)
                speed.set((cur - lastDone) * 1000L / dt)
                lastDone = cur
                lastAt = now
                onTick(cur, total, speed.get())
            }
        }

        val parts = (0 until n).map { i ->
            val from = i * chunk
            val to = if (i == n - 1) total - 1 else (from + chunk - 1)
            launch {
                if (from > to) return@launch
                runCatching {
                    Net.client.newCall(req(url, from, to)).execute().use { r ->
                        if (!r.isSuccessful && r.code != 206) {
                            err.set(RuntimeException("HTTP ${r.code}"))
                            return@use
                        }
                        val raf = RandomAccessFile(out, "rw")
                        try {
                            raf.seek(from)
                            val buf = ByteArray(256 * 1024)
                            r.body?.byteStream()?.use { input ->
                                while (isActive) {
                                    val read = input.read(buf)
                                    if (read <= 0) break
                                    raf.write(buf, 0, read)
                                    done.addAndGet(read.toLong())
                                }
                            }
                        } finally {
                            runCatching { raf.close() }
                        }
                    }
                }.onFailure { err.set(it) }
            }
        }
        parts.forEach { it.join() }
        monitor.cancel()
        onTick(done.get(), total, 0L)
        err.get() == null && out.length() == total && done.get() >= total
    }

    /** 落到用户选的那个文件夹（SAF）；没选过就进相册 Movies/Cheers */
    private fun export(ctx: Context, tmp: File, name: String): String? {
        val tree = Settings.dyDlTree
        if (tree.isNotBlank()) {
            runCatching {
                val uri = Uri.parse(tree)
                val docId = DocumentsContract.getTreeDocumentId(uri)
                val parent = DocumentsContract.buildDocumentUriUsingTree(uri, docId)
                val target = DocumentsContract.createDocument(
                    ctx.contentResolver, parent, "video/mp4", name,
                ) ?: return@runCatching null
                ctx.contentResolver.openOutputStream(target, "wt")?.use { o ->
                    tmp.inputStream().use { it.copyTo(o, 256 * 1024) }
                    o.flush()
                } ?: return@runCatching null
                val label = runCatching {
                    DocumentsContract.getDocumentId(target).substringAfterLast(':')
                }.getOrDefault(name)
                return label
            }.getOrNull()?.let { return it }
        }
        // 默认：相册里的 Movies/Cheers
        if (Build.VERSION.SDK_INT >= 29) {
            runCatching {
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, name)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(
                        MediaStore.Video.Media.RELATIVE_PATH,
                        Environment.DIRECTORY_MOVIES + "/Cheers",
                    )
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                val uri = ctx.contentResolver.insert(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values,
                ) ?: return@runCatching null
                ctx.contentResolver.openOutputStream(uri)?.use { o ->
                    tmp.inputStream().use { it.copyTo(o, 256 * 1024) }
                    o.flush()
                }
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                ctx.contentResolver.update(uri, values, null, null)
                return "相册/Movies/Cheers/$name"
            }.getOrNull()?.let { return it }
        }
        // 最后的退路：应用自己的外部目录，至少文件在
        val dir = (ctx.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: ctx.filesDir)
            .let { File(it, "Cheers").apply { mkdirs() } }
        val dst = File(dir, name)
        return runCatching {
            FileOutputStream(dst).use { o -> tmp.inputStream().use { it.copyTo(o, 256 * 1024) } }
            dst.absolutePath
        }.getOrNull()
    }

    // —— 通知 ——

    private fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CH) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CH, "视频下载", NotificationManager.IMPORTANCE_LOW).apply {
                description = "抖音视频下载进度"
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            },
        )
    }

    private fun notifyProgress(
        ctx: Context,
        id: Int,
        title: String,
        percent: Int,
        speed: Long,
        indeterminate: Boolean,
    ) {
        ensureChannel(ctx)
        val text = buildString {
            if (indeterminate) append("正在准备…") else {
                append("$percent%")
                if (speed > 0L) append(" · ").append(fmtSpeed(speed))
            }
        }
        val b = androidx.core.app.NotificationCompat.Builder(ctx, CH)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("正在下载 · ${title.take(24)}")
            .setContentText(text)
            .setProgress(100, percent.coerceIn(0, 100), indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(androidx.core.app.NotificationCompat.PRIORITY_LOW)
        runCatching {
            androidx.core.app.NotificationManagerCompat.from(ctx).notify(id, b.build())
        }
    }

    private fun notifyDone(ctx: Context, id: Int, title: String, text: String, ok: Boolean) {
        ensureChannel(ctx)
        val b = androidx.core.app.NotificationCompat.Builder(ctx, CH)
            .setSmallIcon(
                if (ok) android.R.drawable.stat_sys_download_done
                else android.R.drawable.stat_notify_error,
            )
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setPriority(androidx.core.app.NotificationCompat.PRIORITY_DEFAULT)
        runCatching {
            androidx.core.app.NotificationManagerCompat.from(ctx).notify(id, b.build())
        }
    }

    private fun fmtSpeed(bps: Long): String =
        if (bps >= 1024L * 1024L) String.format(java.util.Locale.US, "%.1f MB/s", bps / 1048576f)
        else "${(bps / 1024L).coerceAtLeast(0L)} KB/s"
}