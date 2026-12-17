package com.lihuan.bili.data

import android.content.Context
import android.net.Uri
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File

/**
 * 「抖新」的播放缓存 + 流量计数。
 *
 * 以前每次换片都从 CDN 现拉，回头再看一遍又要重拉一遍——这就是「卡、费流量」的大头。
 * 现在所有播放都过 SimpleCache（256MB，LRU），看过的分片留在盘上；循环播放/回划/重进
 * 都不会再重下。注意：上游包了一层计数，只有真正走网络的字节才记进「视频流量」，
 * 缓存命中的只记进「读取量」，两者之差就是缓存省下的流量。
 */
object Dy2Media {

    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    @Volatile
    private var cache: SimpleCache? = null

    fun cache(ctx: Context): SimpleCache {
        cache?.let { return it }
        synchronized(this) {
            cache?.let { return it }
            val dir = File(ctx.applicationContext.cacheDir, "dy2media2")
            val c = SimpleCache(
                dir,
                LeastRecentlyUsedCacheEvictor(256L * 1024 * 1024),
                StandaloneDatabaseProvider(ctx.applicationContext),
            )
            cache = c
            return c
        }
    }

    /**
     * 走缓存的取流口：拿过的段不再问 CDN。
     * 上游（缓存下面那层）记「视频网络字节」，最外层记「总读出字节」。
     */
    fun source(ctx: Context): DataSource.Factory {
        val upstream = DefaultHttpDataSource.Factory()
            .setUserAgent(UA)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(12_000)
            .setReadTimeoutMs(15_000)
            .setDefaultRequestProperties(mapOf("Referer" to "https://www.douyin.com/"))
        val netCounted = DataSource.Factory {
            NetCountSource(upstream.createDataSource())
        }
        val cacheFactory = CacheDataSource.Factory()
            .setCache(cache(ctx))
            .setUpstreamDataSourceFactory(netCounted)
            // ★ 25.63.44：抖音的播放地址每次取 playurl 都会带一套新的签名/过期参数，
            //   同一个文件换个 query 就可能是另一个 cache key —— 循环播放/回划/重新
            //   prepare 会重下。
            // ★ 25.63.45：上一版用「只保留 br/mime_type」的白名单是错的：
            //   /aweme/v1/play/ 这种地址的 path 对所有视频都一样，video_id 又被丢掉，
            //   结果所有视频共用一个缓存键，ExoPlayer 把第一条的字节喂给每一条 ——
            //   表现就是「刷来刷去全是同一个画面」。改成**黑名单**：只剔除签名/时间戳/
            //   追踪类易变参数，其余参数（video_id、file_id、br、ratio…）全部保留，
            //   既让同一文件的不同签名命中，又绝不能把不同视频并成一个键。
            .setCacheKeyFactory { spec ->
                runCatching {
                    val u = spec.uri
                    val volatile = setOf(
                        "a", "bt", "cd", "cr", "cs", "dr", "ds", "dy", "ed", "ef", "eh",
                        "ft", "l", "rc", "ri", "s", "se", "t", "v", "expire", "sign",
                        "signature", "x-expires", "x-signature", "x-amz-signature",
                        "x-amz-date", "x-amz-security-token", "x-amz-credential",
                        "x-amz-signedheaders", "x-amz-expires", "request_id", "trace_id", "_r", "ts",
                    )
                    val kept = u.queryParameterNames
                        .filter { it.lowercase() !in volatile }
                        .sorted()
                        .joinToString("&") { name ->
                            val v = u.getQueryParameter(name).orEmpty()
                            "$name=$v"
                        }
                    val host = u.host.orEmpty()
                    val path = u.path.orEmpty().ifBlank { u.toString() }
                    if (kept.isEmpty()) "$host$path" else "$host$path?$kept"
                }.getOrDefault(spec.uri.toString())
            }
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        return DataSource.Factory { ReadCountSource(cacheFactory.createDataSource()) }
    }

    /**
     * 把下一条的开头先拉进缓存（阻塞，务必放在 IO 线程）。
     *
     * 不用 CacheWriter —— 它那一版构造签名跟 SDK 对不上；直接开一条 CacheDataSource
     * 往后读，读到的字节会顺手落进 SimpleCache，效果一样。
     */
    fun prefetch(ctx: Context, url: String, bytes: Long = 2_000_000) {
        if (url.isBlank() || !url.startsWith("http")) return
        runCatching {
            val ds = source(ctx).createDataSource()
            val spec = DataSpec(Uri.parse(url), 0, bytes)
            ds.open(spec)
            val buf = ByteArray(64 * 1024)
            var got = 0L
            while (got < bytes) {
                val n = ds.read(buf, 0, buf.size)
                if (n <= 0) break
                got += n
            }
            runCatching { ds.close() }
        }
    }

    /** ★ 25.63.89：直播间（HLS/FLV）播放用：不缓存、PC UA + live.douyin.com Referer、记账到「其他视频」 */
    fun liveSource(): DataSource.Factory {
        val upstream = DefaultHttpDataSource.Factory()
            .setUserAgent(UA)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(12_000)
            .setReadTimeoutMs(15_000)
            .setDefaultRequestProperties(mapOf("Referer" to "https://live.douyin.com/"))
        return DataSource.Factory { OtherVideoCountSource(upstream.createDataSource()) }
    }
}

/**
 * ★ 25.63.89：直播间（HLS）用的数据源 —— 不走短视频缓存（直播流不可缓存），
 * 但照样记账：读到的字节记进「其他视频」栏，别让它在面板里落成「未归类」。
 */
private class OtherVideoCountSource(private val up: DataSource) : DataSource {
    override fun open(dataSpec: DataSpec): Long = up.open(dataSpec)

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val r = up.read(buffer, offset, length)
        if (r > 0) runCatching { TrafficMeter.addOtherVideoNet(r.toLong()) }
        return r
    }

    override fun getUri(): Uri? = up.uri
    override fun getResponseHeaders(): Map<String, List<String>> = up.responseHeaders
    override fun close() = up.close()
    override fun addTransferListener(transferListener: TransferListener) =
        up.addTransferListener(transferListener)
}

/** 缓存上游：只有真的从网络读到字节才记视频流量 */
private class NetCountSource(private val up: DataSource) : DataSource {
    override fun open(dataSpec: DataSpec): Long = up.open(dataSpec)

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val r = up.read(buffer, offset, length)
        if (r > 0) TrafficMeter.addVideoNet(r.toLong())
        return r
    }

    override fun getUri(): Uri? = up.uri
    override fun getResponseHeaders(): Map<String, List<String>> = up.responseHeaders
    override fun close() = up.close()
    override fun addTransferListener(transferListener: TransferListener) =
        up.addTransferListener(transferListener)
}

/** 最外层：统计播放器实际读出的字节（含缓存命中），用来对比「缓存省下多少」 */
private class ReadCountSource(private val up: DataSource) : DataSource {
    override fun open(dataSpec: DataSpec): Long = up.open(dataSpec)

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val r = up.read(buffer, offset, length)
        if (r > 0) TrafficMeter.addVideoRead(r.toLong())
        return r
    }

    override fun getUri(): Uri? = up.uri
    override fun getResponseHeaders(): Map<String, List<String>> = up.responseHeaders
    override fun close() = up.close()
    override fun addTransferListener(transferListener: TransferListener) =
        up.addTransferListener(transferListener)
}
