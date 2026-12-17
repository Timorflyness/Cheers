package com.lihuan.bili.data

import android.graphics.BitmapFactory
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * 判断一条视频是不是竖屏（高大于宽）。
 *
 * 推荐接口大多自带 dimension，但 App 流 / 有些卡片不带，只能看封面比例：
 * 竖屏视频的封面本来就是竖的，拿封面图头几十 KB 解一下尺寸就够了，
 * 结果按 bvid 缓存，卡片不会反复请求。
 */
object CoverAspect {

    /** 判定结果更新时自增：卡片读它一下就能重组，把「竖屏」红标补上 */
    var rev by androidx.compose.runtime.mutableIntStateOf(0)
        private set

    private val flags = HashMap<String, Boolean>()
    private val probing = HashSet<String>()
    /** 真正查过画面宽高的结论，优先级高于封面比例猜测：封面是横裁图，猜出来常常是错的 */
    private val real = LinkedHashMap<String, Boolean>()
    private var loaded = false

    /**
     * 结论落盘：冷启动第一屏不用再把每条都探一遍，竖屏标能直接在首页就出现
     * （以前只存内存，重启后得等到打开视频才知是不是竖屏）
     */
    private fun load() {
        if (loaded) return
        loaded = true
        runCatching {
            Prefs.str("cover_aspect").split(';').forEach { e ->
                val kv = e.split('=')
                if (kv.size == 2 && kv[0].isNotBlank()) {
                    real[kv[0]] = kv[1] == "1"
                    flags[kv[0]] = kv[1] == "1"
                }
            }
        }
    }

    private fun persist() {
        runCatching {
            val s = real.toList().takeLast(800).joinToString(";") { (bv, p) ->
                bv + "=" + (if (p) "1" else "0")
            }
            Prefs.put("cover_aspect", s)
        }
    }

    fun known(bvid: String): Boolean? {
        if (bvid.isBlank()) return null
        load()
        return flags[bvid]
    }

    fun knownReal(bvid: String): Boolean? {
        if (bvid.isBlank()) return null
        load()
        return real[bvid]
    }

    fun put(bvid: String, portrait: Boolean) {
        if (bvid.isNotBlank()) flags[bvid] = portrait
        rev++
    }

    fun putReal(bvid: String, portrait: Boolean) {
        if (bvid.isBlank()) return
        load()
        real[bvid] = portrait
        flags[bvid] = portrait
        persist()
        rev++
    }

    /** 同一条 bvid 同时只允许一条「封面探测 + 详情回查」链在跑，别重复发请求 */
    private val resolving = HashSet<String>()
    /** 两条路都查不到的时间戳：10 分钟内不再重试。以前失败不记账，
     *  每次下拉刷新都把整页失败条目重新查一遍，16 秒打出几百条 view 请求 */
    private val failedAt = HashMap<String, Long>()
    private const val FAIL_TTL = 10 * 60_000L
    /** 全局并发闸：封面探测和详情回查加起来最多 3 条在途，把突发抹平 */
    private val gate = kotlinx.coroutines.sync.Semaphore(3)

    /**
     * 一条视频的竖屏结论，按优先级：真实宽高缓存 → 封面图头 → 详情接口。
     * 在途去重 + 失败负缓存 + 并发闸都在这里，调用方不会再各自重复发请求。
     * 返回 null 表示「这次没查到」（在途 / 刚失败过），上层别立刻补刀。
     */
    suspend fun resolve(bvid: String, cover: String): Boolean? {
        if (bvid.isBlank()) return null
        load()
        real[bvid]?.let { return it }
        synchronized(resolving) {
            if (bvid in resolving) return null
            val f = failedAt[bvid]
            if (f != null && System.currentTimeMillis() - f < FAIL_TTL) return null
            resolving.add(bvid)
        }
        try {
            return gate.withPermit {
                // 封面只能用来「确认是竖屏」：推荐流封面多是横裁图，
                // 判出横屏不代表视频真是横屏，还得问详情接口要真实宽高
                val byCover = probeOrNull(bvid, cover)
                if (byCover == true) {
                    putReal(bvid, true)
                    return@withPermit true
                }
                val d = runCatching { BiliApi.videoDetail(bvid) }.getOrNull()
                if (d != null) {
                    putReal(bvid, d.portrait)
                    d.portrait
                } else {
                    failedAt[bvid] = System.currentTimeMillis()
                    null
                }
            }
        } finally {
            synchronized(resolving) { resolving.remove(bvid) }
        }
    }

    /** 已经在探的不重复发；探测失败就当横屏，不影响正常使用 */
    suspend fun probe(bvid: String, cover: String): Boolean = probeOrNull(bvid, cover) ?: false

    /** 同 probe，但分不清「确实不是竖屏」和「没探到」时返回 null，好让上层决定要不要再查一次接口 */
    suspend fun probeOrNull(bvid: String, cover: String): Boolean? {
        if (bvid.isBlank() || cover.isBlank()) return null
        load()
        real[bvid]?.let { return it }
        flags[bvid]?.let { return it }
        if (bvid in probing) return null
        probing.add(bvid)
        val portrait = withContext(Dispatchers.IO) {
            fun urlOf(link: String): String = if (link.startsWith("//")) "https:$link" else link

            fun once(range: Boolean): Pair<Int, Int>? = runCatching {
                val conn = URL(urlOf(cover)).openConnection() as HttpURLConnection
                conn.instanceFollowRedirects = true
                conn.connectTimeout = 4000
                conn.readTimeout = 6000
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
                // 图片有防盗链，不带 Referer 会 403，探测就永远失败
                conn.setRequestProperty("Referer", "https://www.bilibili.com/")
                // 只要图头那几 KB 就够解宽高了，别为了一张封面把整张图拖下来
                if (range) conn.setRequestProperty("Range", "bytes=0-16383")
                val bytes = conn.inputStream.use { it.readBytes() }
                if (bytes.isEmpty()) return@runCatching null
                val opt = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opt)
                if (opt.outWidth <= 0 || opt.outHeight <= 0) null
                else opt.outWidth to opt.outHeight
            }.getOrNull()

            once(true) ?: once(false)
        }
        probing.remove(bvid)
        if (portrait == null || portrait.first <= 0) return null
        val p = portrait.second > portrait.first
        flags[bvid] = p
        rev++
        return p
    }
}
