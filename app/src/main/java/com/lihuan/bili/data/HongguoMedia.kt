package com.lihuan.bili.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 红果分集的解密播放（22.93）。
 *
 * 红果所有分集都是 cenc-aes-ctr 加密的 mp4（senc 里每个样本一个 8 字节 IV，整样本加密，
 * 视频/音频共用同一个内容密钥）。ExoPlayer 播不了这种，所以这里：
 *   1. 把分集整段下到 cache；
 *   2. 按 stsz / stsc / stco 把每个样本在文件里的位置算出来，用 AES-128-CTR 逐个解密（原地覆盖，偏移不变）；
 *   3. 把 sample entry 的 encv→hvc1 / enca→mp4a，并把 senc / saiz / saio 的 box 名改成 free（长度不变，不用重排 moov）；
 *   4. 落到本地文件，交给 ExoPlayer 播。
 * 因为只改名不改长度，stco 里的偏移全都不动，比重新封装 moov 省事也不会错位。
 */
object HongguoMedia {
    private val http by lazy { OkHttpClient.Builder().build() }

    /**
     * @param onStage (阶段文案, 0..100)
     */
    suspend fun prepare(
        ctx: Context,
        url: String,
        keyHex: String?,
        onStage: (String, Int) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "hongguo").apply { mkdirs() }
        dir.listFiles()?.forEach { if (it.isFile) it.delete() }

        onStage("下载中", 0)
        val bytes = download(url) { pct -> onStage("下载中", pct) }

        if (!keyHex.isNullOrBlank()) {
            onStage("解密中", 0)
            val mp4 = CencMp4(bytes)
            mp4.decrypt(keyHex) { pct -> onStage("解密中", pct) }
        }

        val out = File(dir, "hg_${System.currentTimeMillis()}.mp4")
        out.writeBytes(bytes)
        onStage("准备播放", 100)
        out
    }

    private fun download(url: String, onPct: (Int) -> Unit): ByteArray {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 15; Mobile) AppleWebKit/537.36")
            .build()
        http.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("下载失败 HTTP ${resp.code}")
            val body = resp.body ?: throw IOException("下载失败：响应为空")
            val total = body.contentLength()
            val out = java.io.ByteArrayOutputStream(if (total > 0) total.toInt() else 1 shl 20)
            body.byteStream().use { input ->
                val buf = ByteArray(64 * 1024)
                var read = 0L
                var lastPct = -1
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    read += n
                    if (total > 0) {
                        val pct = (read * 100 / total).toInt().coerceIn(0, 99)
                        if (pct != lastPct) {
                            lastPct = pct
                            onPct(pct)
                        }
                    }
                }
            }
            return out.toByteArray()
        }
    }
}

/** 极简 mp4 解析：只认 moov/trak/stbl 那一条链，够把样本表和 IV 表读出来即可。 */
private class CencMp4(private val b: ByteArray) {

    private class Box(val type: String, val start: Int, val header: Int, val size: Int) {
        val end: Int get() = start + size
        val payload: Int get() = start + header
    }

    private fun u32(p: Int): Int =
        ((b[p].toInt() and 0xFF) shl 24) or
            ((b[p + 1].toInt() and 0xFF) shl 16) or
            ((b[p + 2].toInt() and 0xFF) shl 8) or
            (b[p + 3].toInt() and 0xFF)

    private fun u64(p: Int): Long = (u32(p).toLong() shl 32) or (u32(p + 4).toLong() and 0xFFFFFFFFL)

    private fun typeAt(p: Int): String = String(b, p + 4, 4, Charsets.US_ASCII)

    private fun children(start: Int, end: Int): List<Box> {
        val out = ArrayList<Box>()
        var p = start
        while (p + 8 <= end) {
            var size = u32(p).toLong()
            var header = 8
            if (size == 1L) {
                size = u64(p + 8)
                header = 16
            }
            if (size == 0L) size = (end - p).toLong()
            if (size < 8 || p + size > end) break
            out.add(Box(typeAt(p), p, header, size.toInt()))
            p += size.toInt()
        }
        return out
    }

    private fun stblOf(trak: Box): Box? {
        val mdia = children(trak.payload, trak.end).firstOrNull { it.type == "mdia" } ?: return null
        val minf = children(mdia.payload, mdia.end).firstOrNull { it.type == "minf" } ?: return null
        return children(minf.payload, minf.end).firstOrNull { it.type == "stbl" }
    }

    fun decrypt(keyHex: String, onPct: (Int) -> Unit) {
        val key = SecretKeySpec(keyHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray(), "AES")
        val moov = children(0, b.size).firstOrNull { it.type == "moov" } ?: return
        val traks = children(moov.payload, moov.end).filter { it.type == "trak" }
        val totalSamples = traks.sumOf { trak ->
            stblOf(trak)?.let { stbl ->
                children(stbl.payload, stbl.end).firstOrNull { it.type == "stsz" }?.let { u32(it.payload + 8) } ?: 0
            } ?: 0
        }.coerceAtLeast(1)
        var done = 0
        for (trak in traks) {
            val stbl = stblOf(trak) ?: continue
            val boxes = children(stbl.payload, stbl.end)
            val stsz = boxes.firstOrNull { it.type == "stsz" } ?: continue
            val stco = boxes.firstOrNull { it.type == "stco" } ?: boxes.firstOrNull { it.type == "co64" } ?: continue
            val stsc = boxes.firstOrNull { it.type == "stsc" } ?: continue
            val senc = boxes.firstOrNull { it.type == "senc" } ?: continue
            val stsd = boxes.firstOrNull { it.type == "stsd" } ?: continue

            val count = u32(stsz.payload + 8)
            val fixed = u32(stsz.payload + 4)
            val sizes = IntArray(count) { if (fixed > 0) fixed else 0 }
            if (fixed == 0) for (i in 0 until count) sizes[i] = u32(stsz.payload + 12 + i * 4)

            val chunkCount = u32(stco.payload + 4)
            val co64 = stco.type == "co64"
            val chunkOffsets = LongArray(chunkCount) {
                if (co64) u64(stco.payload + 8 + it * 8) else u32(stco.payload + 8 + it * 4).toLong()
            }

            val perChunk = IntArray(chunkCount)
            val entryCount = u32(stsc.payload + 4)
            for (e in 0 until entryCount) {
                val first = u32(stsc.payload + 8 + e * 12) - 1
                val spc = u32(stsc.payload + 12 + e * 12)
                val next = if (e + 1 < entryCount) u32(stsc.payload + 8 + (e + 1) * 12) - 1 else chunkCount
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

            val sencFlags = u32(senc.payload) and 0xFFFFFF
            val sencCount = u32(senc.payload + 4)
            if (sencFlags and 0x02 != 0) throw IOException("这集用的是分片加密（subsample），当前还不支持")

            val ivs = ByteArray(sencCount * 8)
            b.copyInto(ivs, 0, senc.payload + 8, senc.payload + 8 + sencCount * 8)

            // 逐个样本解密，原地写回，文件偏移不变
            val iv16 = ByteArray(16)
            for (i in 0 until count.coerceAtMost(sencCount)) {
                val off = sampleOffsets[i].toInt()
                val len = sizes[i]
                if (off <= 0 || len <= 0 || off + len > b.size) continue
                System.arraycopy(ivs, i * 8, iv16, 0, 8)
                for (k in 8 until 16) iv16[k] = 0
                val cipher = Cipher.getInstance("AES/CTR/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key, IvParameterSpec(iv16))
                val plain = cipher.doFinal(b, off, len)
                System.arraycopy(plain, 0, b, off, len)
                done++
                if (done % 500 == 0) onPct((done * 100 / totalSamples).coerceIn(0, 99))
            }

            // 改 fourcc：加密 sample entry -> 原始编码；加密相关 box 改名（长度不变，偏移不动）
            patchStsd(stsd)
            patchOne(boxes.firstOrNull { it.type == "senc" })
            patchOne(boxes.firstOrNull { it.type == "saiz" })
            patchOne(boxes.firstOrNull { it.type == "saio" })
        }
        onPct(100)
    }

    private fun patchOne(box: Box?) {
        if (box == null) return
        b[box.start + 4] = 'f'.code.toByte()
        b[box.start + 5] = 'r'.code.toByte()
        b[box.start + 6] = 'e'.code.toByte()
        b[box.start + 7] = 'e'.code.toByte()
    }

    /** stsd 里第一个（也是唯一那个）sample entry：encv/enca 换成 sinf->frma 的原始编码。 */
    private fun patchStsd(stsd: Box) {
        val entry = stsd.payload + 8
        if (entry + 8 > stsd.end) return
        val entryEnd = entry + u32(entry)
        val frma = indexOf("frma", entry, entryEnd)
        if (frma < 0) return
        val original = b.copyOfRange(frma + 4, frma + 8)
        b[entry + 4] = original[0]
        b[entry + 5] = original[1]
        b[entry + 6] = original[2]
        b[entry + 7] = original[3]
    }

    private fun indexOf(needle: String, from: Int, to: Int): Int {
        val n = needle.toByteArray(Charsets.US_ASCII)
        outer@ for (i in from..(to - n.size)) {
            for (k in n.indices) if (b[i + k] != n[k]) continue@outer
            return i
        }
        return -1
    }
}
