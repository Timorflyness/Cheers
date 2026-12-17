package com.lihuan.bili.data

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 红果分集的「边下边解边播」（22.94）。
 *
 * 22.93 是整集下完再解密，一集要等十几秒。红果的 mp4 是 ftyp + moov + mdat，moov 在最前面
 * （样本表、IV 表都在里面），所以其实可以：先拿 moov（几百 KB），把 fourcc / senc 改掉，
 * 之后 mdat 边下边按样本解密、边写进本地文件；ExoPlayer 通过一个「文件还没写完也能读」的
 * DataSource 直接播，读到还没下到的位置就阻塞等一会儿，等于在线播放，不用等整集。
 */
class HongguoStream private constructor(
    val file: File,
    val episodeId: String,
    private val url: String,
    private val keyHex: String?,
    private val replayOnly: Boolean,
) {
    /** 整集总字节数；-1 表示服务端没给 Content-Length */
    @Volatile
    var total: Long = -1L
        private set

    /** 已经写进本地文件的字节数（含 moov，已修补、已解密的部分） */
    @Volatile
    var written: Long = 0L
        private set

    /** 明文可读水位：样本是写完才解密，播放器只能读到这个位置之前的字节 */
    @Volatile
    var readable: Long = 0L
        private set

    /** moov 已经落盘，可以开始播 */
    @Volatile
    var ready: Boolean = false
        private set

    @Volatile
    var finished: Boolean = false
        private set

    @Volatile
    var error: Throwable? = null
        private set

    private val lock = Object()
    private var job: Job? = null

    val progress: Int
        get() = when {
            replayOnly -> 100
            total > 0 -> (written * 100 / total).toInt().coerceIn(0, 100)
            else -> 0
        }

    fun start(scope: CoroutineScope) {
        if (job != null) return
        if (replayOnly) {
            ready = true
            readable = written
            finish()
            return
        }
        job = scope.launch(Dispatchers.IO) {
            try {
                run()
            } catch (t: Throwable) {
                error = t
            } finally {
                finish()
            }
        }
    }

    private fun finish() {
        finished = true
        readable = maxOf(readable, written)
        notifyWaiters()
    }

    fun cancel() {
        job?.cancel()
        job = null
        finish()
    }

    private fun notifyWaiters() {
        synchronized(lock) { (lock as Object).notifyAll() }
    }

    private fun run() {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 15; Mobile) AppleWebKit/537.36")
            .build()
        hongguoHttp.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("下载失败 HTTP ${resp.code}")
            val body = resp.body ?: throw IOException("下载失败：响应为空")
            total = body.contentLength()
            body.byteStream().use { input ->
                val raf = RandomAccessFile(file, "rw")
                raf.use {
                    it.setLength(0)
                    // 1. 先把 ftyp + moov 读全，改 fourcc / 把 senc 等 box 改名，算出每个样本的位置
                    //    注意：readHead 是按 8KB 读的，读到的尾巴会超到 moov 后面，算 head 长度必须截到 moov 结尾，
                    //    否则那段 mdat 密文会被当成「已就绪」直接给播放器，还会漏解开头几个样本（表现就是容器解析失败/只有声）
                    val headFull = readHead(input)
                    val moovEnd = moovEndOf(headFull, headFull.size)
                    if (moovEnd <= 0) throw IOException("moov 解析失败")
                    val head = headFull.copyOf(moovEnd)
                    val key = keyHex?.let { hexToKey(it) } ?: throw IOException("这集红果没给内容密钥")
                    val plan = CencStream.parse(head, key)
                    it.seek(0)
                    it.write(head)
                    written = head.size.toLong()
                    readable = written
                    ready = true
                    notifyWaiters()

                    var nextSample = plan?.firstAtOrAfter(written) ?: 0

                    // readHead 多读进来的那段 mdat 也得落盘，并按样本解掉
                    if (headFull.size > moovEnd) {
                        val tail = headFull.size - moovEnd
                        it.seek(written)
                        it.write(headFull, moovEnd, tail)
                        written += tail
                        if (plan != null) nextSample = plan.decryptUpTo(it, nextSample, written)
                        readable = if (plan != null && nextSample < plan.count) {
                            minOf(written, plan.offsetAt(nextSample))
                        } else {
                            written
                        }
                        notifyWaiters()
                    }

                    if (plan == null) {
                        // 没加密：剩下的原样落盘就行
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            it.seek(written)
                            it.write(buf, 0, n)
                            written += n
                            readable = written
                            notifyWaiters()
                        }
                        return
                    }

                    // 2. mdat 边下边解密：每个样本只要字节收齐了就直接原地解掉，播放器随后就能读到明文
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        it.seek(written)
                        it.write(buf, 0, n)
                        written += n
                        nextSample = plan.decryptUpTo(it, nextSample, written)
                        // 只放到「下一个还没解密的样本」之前，避免播放器读到大半截密文
                        readable = if (nextSample < plan.count) minOf(written, plan.offsetAt(nextSample)) else written
                        notifyWaiters()
                    }
                }
            }
        }
        if (total > 0 && written != total) throw IOException("下载不完整 $written/$total")
        File(file.parentFile, file.name + ".ok").writeText(total.toString())
    }

    /** 一直读到 moov 完整为止；返回 ftyp 起的头部字节（含 moov）。 */
    private fun readHead(input: InputStream): ByteArray {
        val out = java.io.ByteArrayOutputStream(1 shl 20)
        val buf = ByteArray(8 * 1024)
        while (true) {
            val moovEnd = moovEndOf(out.toByteArray(), out.size())
            if (moovEnd > 0 && out.size() >= moovEnd) return out.toByteArray()
            val n = input.read(buf)
            if (n <= 0) throw IOException("moov 没读完连接就断了")
            out.write(buf, 0, n)
        }
    }

    /** 顶层 box 扫到 moov 且已读完整时返回 moov 的结束偏移，否则 -1。 */
    private fun moovEndOf(b: ByteArray, len: Int): Int {
        var p = 0
        while (p + 8 <= len) {
            var size = u32(b, p).toLong()
            var header = 8
            if (size == 1L) {
                if (p + 16 > len) return -1
                size = u64(b, p + 8)
                header = 16
            }
            val type = String(b, p + 4, 4, Charsets.US_ASCII)
            if (size == 0L) return if (type == "moov") len else -1
            if (size < 8) return -1
            val end = p + size
            if (end > len) return if (type == "moov") -1 else -1
            if (type == "moov") return end.toInt()
            p = end.toInt()
        }
        return -1
    }

    internal fun awaitReady() {
        synchronized(lock) {
            while (!ready) {
                error?.let { throw IOException("取流失败：${it.message}", it) }
                if (finished) throw IOException("取流中断")
                (lock as Object).wait(50)
            }
        }
    }

    /** 播放器要读 pos 之后的字节：还没下到就等一会儿，下完了就放行。 */
    internal fun waitFor(pos: Long) {
        synchronized(lock) {
            while (readable <= pos) {
                error?.let { throw IOException("下载中断：${it.message}", it) }
                if (finished) return
                (lock as Object).wait(50)
            }
        }
    }

    companion object {
        private val hongguoHttp by lazy { OkHttpClient.Builder().build() }

        /** 正在下/已经起播的流：换集时直接复用，预取过的下一集就是秒开 */
        private val active = HashMap<String, HongguoStream>()

        fun open(ctx: Context, episodeId: String, url: String, keyHex: String?): HongguoStream {
            synchronized(active) {
                val running = active[episodeId]
                if (running != null && !running.finished) return running
                val dir = File(ctx.cacheDir, "hongguo").apply { mkdirs() }
                val mp4 = File(dir, "hg_$episodeId.mp4")
                val ok = File(dir, "hg_$episodeId.mp4.ok")
                val cached = mp4.exists() && ok.exists() && mp4.length() > 0
                prune(dir, episodeId)
                return HongguoStream(mp4, episodeId, url, keyHex, cached).also {
                    if (cached) {
                        it.total = mp4.length()
                        it.written = mp4.length()
                    }
                    active[episodeId] = it
                }
            }
        }

        /** 缓存留最近几集，别把 cache 撑爆 */
        private fun prune(dir: File, keep: String) {
            val list = dir.listFiles()?.filter { it.isFile } ?: return
            val eps = list.filter { it.name.startsWith("hg_") && it.name.endsWith(".mp4") }
                .sortedByDescending { it.lastModified() }
            eps.drop(4).forEach { f ->
                if (f.name != "hg_$keep.mp4") {
                    f.delete()
                    File(f.parentFile, f.name + ".ok").delete()
                }
            }
        }

        private fun hexToKey(hex: String): ByteArray {
            val clean = hex.trim()
            require(clean.length >= 32) { "内容密钥长度不对：${clean.length}" }
            return ByteArray(16) { clean.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        }

        private fun u32(b: ByteArray, p: Int): Int =
            ((b[p].toInt() and 0xFF) shl 24) or
                ((b[p + 1].toInt() and 0xFF) shl 16) or
                ((b[p + 2].toInt() and 0xFF) shl 8) or
                (b[p + 3].toInt() and 0xFF)

        private fun u64(b: ByteArray, p: Int): Long =
            (u32(b, p).toLong() shl 32) or (u32(b, p + 4).toLong() and 0xFFFFFFFFL)

    }
}

/** ExoPlayer 的 DataSource：文件还在写，读不到就先阻塞等下载，读到结尾才算 EOF。 */
class HongguoStreamDataSourceFactory(private val stream: HongguoStream) : DataSource.Factory {
    override fun createDataSource(): DataSource = HongguoStreamDataSource(stream)
}

private class HongguoStreamDataSource(private val stream: HongguoStream) : DataSource {
    private var raf: RandomAccessFile? = null
    private var position = 0L
    private var currentUri: Uri? = null

    override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) = Unit

    override fun open(dataSpec: DataSpec): Long {
        currentUri = dataSpec.uri
        position = dataSpec.position
        stream.awaitReady()
        raf = RandomAccessFile(stream.file, "r")
        return if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
            dataSpec.length
        } else if (stream.total > 0) {
            stream.total - position
        } else {
            C.LENGTH_UNSET.toLong()
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val f = raf ?: return C.RESULT_END_OF_INPUT
        stream.waitFor(position)
        val avail = stream.readable - position
        if (avail <= 0) return C.RESULT_END_OF_INPUT
        val n = minOf(avail, length.toLong()).toInt()
        f.seek(position)
        val read = f.read(buffer, offset, n)
        if (read > 0) position += read
        return read
    }

    override fun close() {
        runCatching { raf?.close() }
        raf = null
    }

    override fun getUri(): Uri = currentUri ?: Uri.EMPTY

    override fun getResponseHeaders(): Map<String, List<String>> = emptyMap()
}

/**
 * 从 moov 里把每个样本的文件偏移、长度、8 字节 IV 抠出来，并把加密标记改掉（长度不变）。
 * 与 22.93 的整集解密同一套解析，只是不再遍历整个文件。
 */
private class CencStream(
    private val key: ByteArray,
    private val offsets: LongArray,
    private val sizes: IntArray,
    private val ivs: ByteArray,
) {
    val count: Int get() = offsets.size

    fun offsetAt(i: Int): Long = if (i in offsets.indices) offsets[i] else Long.MAX_VALUE

    fun firstAtOrAfter(pos: Long): Int {
        var lo = 0
        var hi = count - 1
        var ans = count
        while (lo <= hi) {
            val mid = (lo + hi) / 2
            if (offsets[mid] >= pos) {
                ans = mid
                hi = mid - 1
            } else {
                lo = mid + 1
            }
        }
        return ans
    }

    /** 解密所有 [off, off+size) 已经落在已写范围内的样本，返回下一个还没解的样本下标。 */
    fun decryptUpTo(raf: RandomAccessFile, from: Int, written: Long): Int {
        val keySpec = SecretKeySpec(key, "AES")
        val cipher = Cipher.getInstance("AES/CTR/NoPadding")
        val iv16 = ByteArray(16)
        var i = from
        while (i < count) {
            val off = offsets[i]
            val len = sizes[i]
            if (off + len > written) break
            if (len > 0) {
                raf.seek(off)
                val data = ByteArray(len)
                raf.readFully(data)
                System.arraycopy(ivs, i * 8, iv16, 0, 8)
                for (k in 8 until 16) iv16[k] = 0
                cipher.init(Cipher.DECRYPT_MODE, keySpec, IvParameterSpec(iv16))
                val plain = cipher.doFinal(data)
                raf.seek(off)
                raf.write(plain, 0, len)
            }
            i++
        }
        return i
    }

    companion object {
        fun parse(head: ByteArray, key: ByteArray): CencStream? {
            val moov = children(head, 0, head.size).firstOrNull { it.type == "moov" } ?: return null
            val traks = children(head, moov.payload, moov.end).filter { it.type == "trak" }
            val rows = ArrayList<Triple<Long, Int, Int>>()  // off, size, ivIndex
            var ivIndex = 0
            val ivArray = java.io.ByteArrayOutputStream()
            var anySenc = false
            for (trak in traks) {
                val stbl = stblOf(head, trak) ?: continue
                val boxes = children(head, stbl.payload, stbl.end)
                val stsz = boxes.firstOrNull { it.type == "stsz" } ?: continue
                val stco = boxes.firstOrNull { it.type == "stco" }
                    ?: boxes.firstOrNull { it.type == "co64" } ?: continue
                val stsc = boxes.firstOrNull { it.type == "stsc" } ?: continue
                val senc = boxes.firstOrNull { it.type == "senc" }
                val stsd = boxes.firstOrNull { it.type == "stsd" } ?: continue

                val count = u32(head, stsz.payload + 8)
                val fixed = u32(head, stsz.payload + 4)
                val sizes = IntArray(count) { if (fixed > 0) fixed else 0 }
                if (fixed == 0) for (i in 0 until count) sizes[i] = u32(head, stsz.payload + 12 + i * 4)

                val chunkCount = u32(head, stco.payload + 4)
                val co64 = stco.type == "co64"
                val chunkOffsets = LongArray(chunkCount) {
                    if (co64) u64(head, stco.payload + 8 + it * 8)
                    else u32(head, stco.payload + 8 + it * 4).toLong()
                }

                val perChunk = IntArray(chunkCount)
                val entryCount = u32(head, stsc.payload + 4)
                for (e in 0 until entryCount) {
                    val first = u32(head, stsc.payload + 8 + e * 12) - 1
                    val spc = u32(head, stsc.payload + 12 + e * 12)
                    val next = if (e + 1 < entryCount) u32(head, stsc.payload + 8 + (e + 1) * 12) - 1 else chunkCount
                    for (c in first until next.coerceAtMost(chunkCount)) if (c >= 0) perChunk[c] = spc
                }

                val sampleOffsets = LongArray(count)
                var s = 0
                for (c in 0 until chunkCount) {
                    var off = chunkOffsets[c]
                    var k = 0
                    while (k < perChunk[c] && s < count) {
                        sampleOffsets[s] = off
                        off += sizes[s]
                        s++
                        k++
                    }
                }

                if (senc != null) {
                    anySenc = true
                    val flags = u32(head, senc.payload) and 0xFFFFFF
                    if (flags and 0x02 != 0) throw IOException("这集用的是分片加密（subsample），当前还不支持")
                    val n = u32(head, senc.payload + 4)
                    val start = senc.payload + 8
                    ivArray.write(head, start, n * 8)
                    for (i in 0 until count.coerceAtMost(n)) {
                        // 介质样本都在 mdat 里，偏移 <= moov 结尾的一定是没填上的空项，别去解它
                        val off = sampleOffsets[i]
                        if (off <= moov.end || sizes[i] <= 0) continue
                        rows.add(Triple(off, sizes[i], ivIndex + i))
                    }
                    ivIndex += n
                }

                patchStsd(head, stsd)
                patchFree(head, senc)
                patchFree(head, boxes.firstOrNull { it.type == "saiz" })
                patchFree(head, boxes.firstOrNull { it.type == "saio" })
            }
            if (!anySenc) return null

            val sorted = rows.sortedBy { it.first }
            val offs = LongArray(sorted.size) { sorted[it].first }
            val szs = IntArray(sorted.size) { sorted[it].second }
            val ivBytes = ivArray.toByteArray()
            val ivOut = ByteArray(sorted.size * 8)
            sorted.forEachIndexed { i, row ->
                val idx = row.third * 8
                if (idx + 8 <= ivBytes.size) System.arraycopy(ivBytes, idx, ivOut, i * 8, 8)
            }
            return CencStream(key, offs, szs, ivOut)
        }

        private class Box(val type: String, val start: Int, val header: Int, val size: Int) {
            val end: Int get() = start + size
            val payload: Int get() = start + header
        }

        private fun u32(b: ByteArray, p: Int): Int =
            ((b[p].toInt() and 0xFF) shl 24) or
                ((b[p + 1].toInt() and 0xFF) shl 16) or
                ((b[p + 2].toInt() and 0xFF) shl 8) or
                (b[p + 3].toInt() and 0xFF)

        private fun u64(b: ByteArray, p: Int): Long =
            (u32(b, p).toLong() shl 32) or (u32(b, p + 4).toLong() and 0xFFFFFFFFL)

        private fun children(b: ByteArray, start: Int, end: Int): List<Box> {
            val out = ArrayList<Box>()
            var p = start
            while (p + 8 <= end) {
                var size = u32(b, p).toLong()
                var header = 8
                if (size == 1L) {
                    if (p + 16 > end) break
                    size = u64(b, p + 8)
                    header = 16
                }
                if (size == 0L) size = (end - p).toLong()
                if (size < 8 || p + size > end) break
                out.add(Box(String(b, p + 4, 4, Charsets.US_ASCII), p, header, size.toInt()))
                p += size.toInt()
            }
            return out
        }

        private fun stblOf(b: ByteArray, trak: Box): Box? {
            val mdia = children(b, trak.payload, trak.end).firstOrNull { it.type == "mdia" } ?: return null
            val minf = children(b, mdia.payload, mdia.end).firstOrNull { it.type == "minf" } ?: return null
            return children(b, minf.payload, minf.end).firstOrNull { it.type == "stbl" }
        }

        private fun patchFree(b: ByteArray, box: Box?) {
            if (box == null) return
            b[box.start + 4] = 'f'.code.toByte()
            b[box.start + 5] = 'r'.code.toByte()
            b[box.start + 6] = 'e'.code.toByte()
            b[box.start + 7] = 'e'.code.toByte()
        }

        private fun patchStsd(b: ByteArray, stsd: Box) {
            val entry = stsd.payload + 8
            if (entry + 8 > stsd.end) return
            val entryEnd = entry + u32(b, entry)
            val frma = indexOf(b, "frma", entry, entryEnd)
            if (frma < 0) return
            b[entry + 4] = b[frma + 4]
            b[entry + 5] = b[frma + 5]
            b[entry + 6] = b[frma + 6]
            b[entry + 7] = b[frma + 7]
        }

        private fun indexOf(b: ByteArray, needle: String, from: Int, to: Int): Int {
            val n = needle.toByteArray(Charsets.US_ASCII)
            outer@ for (i in from..(to - n.size)) {
                for (k in n.indices) if (b[i + k] != n[k]) continue@outer
                return i
            }
            return -1
        }
    }
}
