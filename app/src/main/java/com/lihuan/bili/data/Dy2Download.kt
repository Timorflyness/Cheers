package com.lihuan.bili.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * 抖新的下载器：分片多线程 + 用户自己挑文件夹（SAF 授权，永久有效）。
 *
 * 抖音 CDN 支持 Range，所以按 Content-Length 切成 6 段并发拉，落到 cache 里的临时
 * 文件（RandomAccessFile 按偏移写，互不干扰），全齐之后再一次性塞进用户选的那个目录。
 * 不支持 Range 的地址退化成单线程整拉，别卡在那儿。
 */
object Dy2Dl {

    private const val PREF = "dy2_dl"
    private const val KEY_TREE = "tree"
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    /** 6 线并发：再多 CDN 也压不住，还容易被限速 */
    private const val THREADS = 6

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    /** 抖音的转发口带上网页那份 cookie 才稳；每次下载开始时刷一次 */
    @Volatile
    private var cookie: String = ""

    var running by mutableStateOf(false)
        private set
    var progress by mutableFloatStateOf(0f)
        private set
    var lastText by mutableStateOf("")
        private set

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun treeUri(ctx: Context): Uri? {
        val s = prefs(ctx).getString(KEY_TREE, "").orEmpty()
        if (s.isBlank()) return null
        return runCatching { Uri.parse(s) }.getOrNull()
    }

    /** 目录显示名：主存储根就是「手机存储」，子目录显示最后那段 */
    fun dirName(ctx: Context): String {
        val u = treeUri(ctx) ?: return ""
        val id = runCatching { DocumentsContract.getTreeDocumentId(u) }.getOrNull() ?: return ""
        val tail = id.substringAfter(':', "")
        return tail.ifBlank { "手机存储" }.substringAfterLast('/')
    }

    fun rememberDir(ctx: Context, uri: Uri) {
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        prefs(ctx).edit().putString(KEY_TREE, uri.toString()).apply()
        lastText = "保存到 " + dirName(ctx)
    }

    private fun req(url: String, range: String? = null): Request =
        Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Referer", "https://www.douyin.com/")
            .apply { if (cookie.isNotBlank()) header("Cookie", cookie) }
            .apply { if (range != null) header("Range", range) }
            .build()

    fun start(ctx: Context, url: String, title: String) {
        if (running) return
        if (url.isBlank()) {
            lastText = "这条没拿到地址"
            return
        }
        val tree = treeUri(ctx)
        if (tree == null) {
            lastText = "先选一个保存文件夹"
            return
        }
        running = true
        progress = 0f
        lastText = "准备下载…"
        cookie = runCatching {
            android.webkit.CookieManager.getInstance().getCookie("https://www.douyin.com")
        }.getOrNull().orEmpty()
        scope.launch {
            val app = ctx.applicationContext
            var tmp: File? = null
            try {
                val total = probeLength(url)
                tmp = File(app.cacheDir, "dy2dl_" + System.currentTimeMillis() + ".mp4")
                if (total > 0 && total > 512 * 1024) {
                    pullParallel(url, tmp, total)
                } else {
                    pullSingle(url, tmp, total)
                }
                lastText = "写入相册目录…"
                val name = safeName(title)
                val saved = saveTo(app, tree, name, tmp)
                lastText = if (saved) "已保存：" + name else "保存失败（目录权限没了，重选一次）"
                progress = 1f
            } catch (e: Exception) {
                lastText = "下载失败：" + (e.message ?: e.javaClass.simpleName).take(40)
            } finally {
                runCatching { tmp?.delete() }
                running = false
            }
        }
    }

    /** 拿总长度：先发一个 1 字节的 Range 探针，能拿到 Content-Range 就顺便确认支持分片 */
    private fun probeLength(url: String): Long {
        runCatching {
            client.newCall(req(url, "bytes=0-0")).execute().use { r ->
                val cr = r.header("Content-Range").orEmpty()
                val n = cr.substringAfter('/', "").trim().toLongOrNull()
                if (n != null && n > 0) return n
                val len = r.header("Content-Length")?.toLongOrNull() ?: 0L
                if (r.code == 206) return len.coerceAtLeast(0L)
                // 200 说明不吃 Range，整包长度就是 Content-Length
                if (r.code == 200) return len
            }
        }
        return 0L
    }

    private fun pullParallel(url: String, out: File, total: Long) {
        RandomAccessFile(out, "rw").use { it.setLength(total) }
        val done = AtomicLong(0)
        val chunk = total / THREADS
        val errs = java.util.Collections.synchronizedList(ArrayList<Throwable>())
        val threads = (0 until THREADS).map { i ->
            val start = i * chunk
            val end = if (i == THREADS - 1) total - 1 else (start + chunk - 1)
            Thread {
                try {
                    client.newCall(req(url, "bytes=$start-$end")).execute().use { r ->
                        if (r.code !in 200..206) throw IllegalStateException("分片 $i 状态 ${r.code}")
                        RandomAccessFile(out, "rw").use { raf ->
                            raf.seek(start)
                            val buf = ByteArray(64 * 1024)
                            r.body!!.byteStream().use { ins ->
                                while (true) {
                                    val n = ins.read(buf)
                                    if (n <= 0) break
                                    raf.write(buf, 0, n)
                                    done.addAndGet(n.toLong())
                                    progress = (done.get().toFloat() / total).coerceIn(0f, 0.98f)
                                    lastText = "下载中 " + pct(done.get(), total)
                                }
                            }
                        }
                    }
                } catch (t: Throwable) {
                    errs.add(t)
                }
            }.apply { isDaemon = true; start() }
        }
        threads.forEach { it.join() }
        if (errs.isNotEmpty()) throw IllegalStateException(errs.first().message ?: "分片失败")
        if (out.length() != total) throw IllegalStateException("长度不符 ${out.length()}/$total")
    }

    private fun pullSingle(url: String, out: File, total: Long) {
        client.newCall(req(url)).execute().use { r ->
            if (!r.isSuccessful) throw IllegalStateException("状态 ${r.code}")
            val len = r.body!!.contentLength().let { if (it > 0) it else total }
            var got = 0L
            r.body!!.byteStream().use { ins ->
                out.outputStream().use { os ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = ins.read(buf)
                        if (n <= 0) break
                        os.write(buf, 0, n)
                        got += n
                        if (len > 0) {
                            progress = (got.toFloat() / len).coerceIn(0f, 0.98f)
                            lastText = "下载中 " + pct(got, len)
                        } else lastText = "下载中 " + (got / 1024 / 1024) + "MB"
                    }
                }
            }
        }
    }

    private fun pct(a: Long, b: Long): String {
        val p = if (b > 0) a * 100 / b else 0
        return "$p%  " + (a / 1024 / 1024) + "/" + (b / 1024 / 1024) + "MB"
    }

    private fun safeName(title: String): String {
        var n = title.replace(Regex("[\\\\/:*?\"<>|\\n\\r\\t]"), " ").trim()
        if (n.length > 42) n = n.take(42)
        if (n.isBlank()) n = "douyin_" + System.currentTimeMillis()
        if (!n.endsWith(".mp4", true)) n += ".mp4"
        return n
    }

    /** 建文档 → 流式拷进去。目录被删/权限被撤会返回 false，让用户重选 */
    private fun saveTo(ctx: Context, tree: Uri, name: String, src: File): Boolean {
        val resolver = ctx.contentResolver
        val dirId = DocumentsContract.getTreeDocumentId(tree)
        val dirUri = DocumentsContract.buildDocumentUriUsingTree(tree, dirId)
        val docUri = runCatching {
            DocumentsContract.createDocument(resolver, dirUri, "video/mp4", name)
        }.getOrNull() ?: return false
        resolver.openOutputStream(docUri, "w").use { os ->
            if (os == null) return false
            src.inputStream().use { ins -> ins.copyTo(os, 128 * 1024) }
        }
        return true
    }
}
