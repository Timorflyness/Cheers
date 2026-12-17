package com.lihuan.bili.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.buffer
import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

/**
 * ★ 25.49.13：OkHttp 这条通道的流量账（按 host）。
 *
 * 抖音分区里三本账原来是这样：
 *   · 视频流 —— CountSource 精确量着
 *   · 列表接口 —— addApi 量着
 *   · 剩下的（网页、封面、B站这边）—— 只有一条「内核总数 − 已记」的黑箱
 * 黑箱里到底是谁，一直说不清。这一条把走 `Net.client` 的每一个响应按 host 累起来，
 * host 名字一眼就能认出是 bilibili 接口、bilivideo 分片、还是 douyinpic 封面。
 */
object NetBytes {
    private val map = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** ★ 25.49.16：图片单独一栏（Coil 自己那只 client），和接口分开看 */
    private val img = java.util.concurrent.atomic.AtomicLong(0)

    /** ★ 25.63.39：给 Coil 的请求打个标记，图片记到「图片」栏就不重复记进 host 账 */
    class ImageTag

    fun add(host: String, n: Long) {
        if (n > 0L && host.isNotBlank()) map.merge(host, n, Long::plus)
    }

    fun addImage(n: Long) {
        if (n > 0L) img.addAndGet(n)
    }

    fun imageSum(): Long = img.get()

    fun total(): Long = map.values.sumOf { it }

    fun top(k: Int = 3): String = map.entries
        .sortedByDescending { it.value }
        .take(k)
        .joinToString("、") { "${it.key} ${it.value / 1024}KB" }

    fun reset() {
        map.clear()
        img.set(0)
    }

    /**
     * ★ 25.49.16：图片走的那只 client（Coil 自建的），套一层计数再交回去。
     * 25.49.13～15 的账里图片一直是个洞：Coil 不用 Net.client，一字节都没进过账。
     */
    val imageClient: OkHttpClient by lazy {
        Net.client.newBuilder()
            .apply {
                // 必须插在 Net 那个按 host 记账的拦截器之前，先把请求打上图片标记
                interceptors().add(0, okhttp3.Interceptor { chain ->
                    val req = chain.request().newBuilder()
                        .tag(ImageTag::class.java, ImageTag())
                        .build()
                    chain.proceed(req)
                })
            }
            .build()
    }
}

val JsonElement?.jobj: JsonObject? get() = this as? JsonObject
val JsonElement?.jarr: JsonArray? get() = this as? JsonArray
fun JsonElement?.s(key: String): String =
    ((this as? JsonObject)?.get(key) as? JsonPrimitive)?.content?.takeUnless { it == "null" }.orEmpty()
fun JsonElement?.l(key: String): Long = s(key).toLongOrNull() ?: 0L
fun JsonElement?.i(key: String): Int = s(key).toIntOrNull() ?: 0
fun JsonElement?.b(key: String): Boolean = s(key) == "true"
fun JsonElement?.o(key: String): JsonObject? = (this as? JsonObject)?.get(key) as? JsonObject
fun JsonElement?.a(key: String): JsonArray? = (this as? JsonObject)?.get(key) as? JsonArray
operator fun JsonElement?.get(key: String): JsonElement? = (this as? JsonObject)?.get(key)
fun JsonElement?.raw(): String = (this as? JsonPrimitive)?.content ?: ""

/** 登录态：手动维护 Cookie，便于跨请求与持久化。 */
object Session {
    private val map = mutableMapOf<String, String>()

    /** 登录态变更计数，供 Compose 感知状态变化。 */
    var stateVersion: Int by mutableIntStateOf(0)
        private set

    /** 账号数值（硬币/等级等）变更计数：投币、点赞之后让「我的」页重新拉一次。 */
    var profileVersion: Int by mutableIntStateOf(0)
        private set

    fun bumpProfile() {
        profileVersion++
    }

    val isLogin: Boolean get() = map["SESSDATA"]?.isNotBlank() == true

    /** 大会员状态：nav 的 vip.status > 0 就是有效大会员，清晰度菜单靠它说清楚为什么没有 4K。 */
    var vip: Boolean
        get() = Prefs.bool("vip_status", false)
        set(value) = Prefs.put("vip_status", value)
    val csrf: String get() = map["bili_jct"] ?: ""
    val mid: Long get() = map["DedeUserID"]?.toLongOrNull() ?: 0L

    /** 自己的昵称/头像：发评论时先本地乐观插入，必须带上头像才不会露出空白圆圈。 */
    val name: String get() = Prefs.str("self_name")
    val face: String get() = Prefs.str("self_face")

    fun putSelf(nick: String, faceUrl: String) {
        if (nick.isNotBlank()) Prefs.put("self_name", nick)
        if (faceUrl.isNotBlank()) Prefs.put("self_face", faceUrl)
    }

    fun load() {
        map.clear()
        Prefs.str("cookie").split(";").forEach { kv ->
            val p = kv.trim().split("=", limit = 2)
            if (p.size == 2 && p[0].isNotBlank()) {
                // 服务端下发的 Cookie 原样保存：SESSDATA 里本身就带 %2C，解码后服务端不认
                map[p[0]] = p[1]
            }
        }
    }

    fun put(key: String, value: String) {
        if (value.isBlank()) return
        map[key] = value
        stateVersion++
        persist()
    }

    fun clear() {
        map.clear()
        stateVersion++
        Prefs.put("cookie", "")
    }

    /**
     * 请求头用的 Cookie 串。
     * ★ 25.63.73：以前是「把所有项原样拼一串」，只要其中某一个值里混进了换行/空格
     *   （比如从 WebView 读回来的值带 \n），整串 Cookie 头就会被服务端判成畸形 ——
     *   SESSDATA 明明在里面，接口却回「账号未登录(-101)」或「访问权限不足(-403)」。
     *   现在登录必需的几项排前面、值里清掉换行和首尾空白、空值不拼。
     */
    fun header(): String {
        val head = ORDERED_COOKIE_KEYS
        val ordered = ArrayList<Pair<String, String>>(map.size)
        head.forEach { k -> map[k]?.takeIf { it.isNotBlank() }?.let { ordered.add(k to it) } }
        map.entries.forEach { e ->
            if (e.key !in head && e.value.isNotBlank()) ordered.add(e.key to e.value)
        }
        return ordered.joinToString("; ") { (k, v) ->
            "$k=" + v.replace("\r", "").replace("\n", "").trim()
        }
    }

    private val ORDERED_COOKIE_KEYS = listOf(
        "SESSDATA", "bili_jct", "DedeUserID", "DedeUserID__ckMd5", "sid", "buvid3", "buvid4",
    )

    /** 读单个 Cookie（App 接口要把 buvid 单独作为参数带上） */
    fun cookie(key: String): String = map[key].orEmpty()

    /**
     * 写操作（关注、点赞、投币、收藏…）除了 SESSDATA/bili_jct，还需要 b_lsid/_uuid/b_nut 这几个
     * 客户端标识；缺了它们部分账号会被判成异常请求直接打回。缺哪个补哪个，不覆盖已有的。
     */
    fun ensureWriteCookies() {
        val rnd = java.util.Random()
        if (map["b_lsid"].isNullOrBlank()) {
            map["b_lsid"] = String.format("%08X_%08X", rnd.nextInt(), System.currentTimeMillis() / 1000)
        }
        if (map["_uuid"].isNullOrBlank()) {
            map["_uuid"] = buildString {
                val hex = "0123456789ABCDEF"
                fun part(n: Int) = (0 until n).joinToString("") { hex[rnd.nextInt(16)].toString() }
                append(part(8)).append("-").append(part(4).lowercase()).append("-")
                append(part(4).lowercase()).append("-").append(part(4).lowercase())
                append("-").append(part(12)).append(part(5))
            }
        }
        if (map["b_nut"].isNullOrBlank()) {
            map["b_nut"] = (System.currentTimeMillis() / 1000).toString()
        }
        persist()
    }

    /** 拷贝当前 Cookie，用于登录时尝试不同的编码组合。 */
    fun snapshot(): Map<String, String> = map.toMap()

    /** 用一组 Cookie 覆盖当前会话。 */
    fun restore(values: Map<String, String>) {
        map.clear()
        map.putAll(values)
        persist()
        stateVersion++
    }

    private fun persist() {
        Prefs.put("cookie", map.entries.joinToString(";") { "${it.key}=${it.value}" })
    }

    /** 吸收 CookieManager 读回的一整串 Cookie（k=v; k=v），值已是服务端原样。 */
    fun absorbCookieString(cookie: String) {
        if (cookie.isBlank()) return
        var changed = false
        cookie.split(';').forEach { kv ->
            val p = kv.trim().split('=', limit = 2)
            if (p.size == 2) {
                val key = p[0].trim()
                if (key in COOKIE_KEYS) {
                    val value = p[1].trim().trim('"')
                    if (value.isNotBlank()) {
                        map[key] = value
                        changed = true
                    }
                }
            }
        }
        if (changed) {
            persist()
            stateVersion++
        }
    }

    private val COOKIE_KEYS = setOf(
        "SESSDATA",
        "bili_jct",
        "DedeUserID",
        "DedeUserID__ckMd5",
        "sid",
        "buvid3",
        "buvid4",
    )
}

private val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
    "Chrome/131.0.0.0 Safari/537.36"

/**
 * 只读接口的内存缓存：key 是完整 URL，value 是原始响应体。
 * 只给「同一份 URL 一段时间内结果不会变」的接口用（详情、标签、相关推荐、表情、热词…），
 * 列表类接口一律不进来，免得把翻页的「新内容」变成旧内容。
 */
object HttpCache {
    private class Entry(val body: String, val until: Long)

    private val map = object : LinkedHashMap<String, Entry>(64, 0.75f, true) {}
    private const val MAX_ENTRIES = 160

    @Synchronized
    fun get(url: String): String? {
        val e = map[url] ?: return null
        if (e.until <= System.currentTimeMillis()) {
            map.remove(url)
            return null
        }
        return e.body
    }

    @Synchronized
    fun put(url: String, body: String, ttlMs: Long) {
        if (body.isBlank() || ttlMs <= 0L) return
        map[url] = Entry(body, System.currentTimeMillis() + ttlMs)
        val it = map.entries.iterator()
        while (map.size > MAX_ENTRIES && it.hasNext()) {
            it.next()
            it.remove()
        }
    }

    /** 任何写操作成功之后整体清掉：点赞/收藏/关注之后缓存里的计数就是错的。 */
    @Synchronized
    fun clear() = map.clear()
}

object Net {
    /** 磁盘缓存要落地到 cacheDir/http_cache，首次请求前由 BiliApp 注入 */
    @Volatile
    private var appCtx: android.content.Context? = null

    fun attach(context: android.content.Context) {
        appCtx = context.applicationContext
    }

    /** 只有不计费网络（Wi‑Fi / 以太网）才做封面预取，移动网络只加载屏幕上真正要显示的图。 */
    fun isUnmetered(context: android.content.Context): Boolean {
        return runCatching {
            val cm = context.getSystemService(android.content.Context.CONNECTIVITY_SERVICE)
                as android.net.ConnectivityManager
            val network = cm.activeNetwork
            val caps = network?.let { cm.getNetworkCapabilities(it) }
            caps?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
        }.getOrDefault(false)
    }

    /** 带 15s 缓存的版本：竖屏 feed 每次组合都可能问一遍，不必真去查 ConnectivityManager。 */
    fun unmeteredNow(): Boolean {
        val ctx = appCtx ?: return true
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - unmeteredAt < 15_000L) return unmeteredCache
        val v = isUnmetered(ctx)
        unmeteredCache = v
        unmeteredAt = now
        return v
    }

    @Volatile
    private var unmeteredCache = true

    @Volatile
    private var unmeteredAt = 0L

    val client: OkHttpClient by lazy {
        val builder = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            // 总时限：没有它的时候，协程的 withTimeout 根本打断不了阻塞读，
            // 请求挂住后 loading 永远收不回来，列表就永远停在「加载中…」
            .callTimeout(12, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            // ★ 25.49.13：按 host 记账。视频流有 CountSource 量着、网页有导航前后的
            // 内核字节量着，可 B站这边的接口 / 封面 / feed 预载走的都是这只 client，
            // 从来没进过任何一本账 —— 抖音那 117MB 的差额里要是有它，这一条就露头了
            // ★ 25.63.86：原来只记 contentLength，chunked 响应（抖音 JSON、多数 CDN 图）
            // 长度恒为 -1，整条记不上 —— 面板上「OkHttp 2.7KB（图片 1.8MB）」自相矛盾就是这么来的。
            // 现在包一层流，按实际吐出的字节累加，chunked 也能算准。
            .addInterceptor { chain ->
                val resp = chain.proceed(chain.request())
                runCatching {
                    val body = resp.body ?: return@runCatching resp
                    val isImg = chain.request().tag(NetBytes.ImageTag::class.java) != null
                    val host = chain.request().url.host
                    val wrapped = object : okhttp3.ResponseBody() {
                        override fun contentType() = body.contentType()
                        override fun contentLength(): Long = runCatching { body.contentLength() }.getOrDefault(-1L)
                        override fun source(): okio.BufferedSource {
                            val src = body.source()
                            val counting = object : okio.ForwardingSource(src) {
                                override fun read(sink: okio.Buffer, byteCount: Long): Long {
                                    val n = super.read(sink, byteCount)
                                    if (n > 0L) {
                                        if (isImg) NetBytes.addImage(n) else NetBytes.add(host, n)
                                    }
                                    return n
                                }
                            }
                            return counting.buffer()
                        }
                    }
                    resp.newBuilder().body(wrapped).build()
                }.getOrDefault(resp)
            }
        // 40MB 磁盘缓存：接口带 Cache-Control 时（封面 JSON、部分 CDN 资源）能直接命中，
        // 回退上一页、重开详情不必再等一次往返。不带缓存头的接口照常走网络。
        appCtx?.let { ctx ->
            runCatching {
                builder.cache(okhttp3.Cache(File(ctx.cacheDir, "http_cache"), 40L * 1024 * 1024))
            }
        }
        builder.build()
    }

    @Volatile
    private var bootstrapped = false

    /**
     * ★ 25.31：把 OkHttp 的 40MB 磁盘缓存也清掉。
     *
     * HttpCache.clear() 只管进程内的内存缓存；带 Cache-Control 的接口（动态 feed 就是）
     * 落地在 http_cache 里，写操作之后不清它，一刷新读回来的还是「没点赞」的旧 JSON。
     */
    fun dropDisk() {
        runCatching { client.cache?.evictAll() }
    }

    /** 首次请求前补齐 buvid3/buvid4，否则直播与播放地址接口会 -352。 */
    private suspend fun bootstrap() {
        if (bootstrapped) return
        bootstrapped = true
        if (Session.header().contains("buvid3")) return
        runCatching {
            val request = Request.Builder()
                .url("https://api.bilibili.com/x/frontend/finger/spi")
                .header("User-Agent", UA)
                .header("Referer", "https://www.bilibili.com/")
                .header("Accept", "application/json, text/plain, */*")
                .build()
            client.newCall(request).execute().use { r ->
                val body = r.body?.string().orEmpty()
                val data = json.parseToJsonElement(body).o("data")
                Session.put("buvid3", data.s("b_3"))
                Session.put("buvid4", data.s("b_4"))
            }
        }
    }

    private fun Request.Builder.common(referer: String): Request.Builder {
        header("User-Agent", UA)
        header("Referer", referer)
        header("Accept", "application/json, text/plain, */*")
        header("Accept-Language", "zh-CN,zh;q=0.9")
        val cookie = Session.header()
        if (cookie.isNotBlank()) header("Cookie", cookie)
        return this
    }

    /**
     * 发一个 GET 并解析成 JSON。
     * [ttlMs] > 0 时这一份响应会在内存里留这么久：同一 URL 再次请求直接返回，
     * 只给结果稳定的只读接口用；默认 0 = 每次真打网络。
     */
    suspend fun json(
        url: String,
        referer: String = "https://www.bilibili.com/",
        withCookie: Boolean = true,
        ttlMs: Long = 0L,
    ): JsonElement? =
        withContext(Dispatchers.IO) {
            bootstrap()
            if (ttlMs > 0L) {
                HttpCache.get(url)?.let { body ->
                    return@withContext runCatching { json.parseToJsonElement(body) }.getOrNull()
                }
            }
            val t0 = System.currentTimeMillis()
            runCatching {
                val builder = Request.Builder().url(url).common(referer)
                // 有些老接口对「带登录 Cookie 却没有 access_key」的组合会直接判非法，
                // 匿名发反而正常，所以留一个不带 Cookie 的口子
                if (!withCookie) builder.removeHeader("Cookie")
                val response = client.newCall(builder.get().build()).execute()
                response.use { r ->
                    if (!r.isSuccessful) {
                        DebugLog.api("GET", url, -r.code, System.currentTimeMillis() - t0)
                        return@use null
                    }
                    val body = r.body?.string() ?: return@use null
                    val el = json.parseToJsonElement(body)
                    val code = el.o("code")?.i("code") ?: el.i("code")
                    DebugLog.api("GET", url, code, System.currentTimeMillis() - t0)
                    if (ttlMs > 0L && code == 0) HttpCache.put(url, body, ttlMs)
                    el
                }
            }.getOrNull()
        }

    /** 不跟随重定向：扫码登录成功时 passport 会用 302 下发 Cookie，跟随跳转会丢掉这些 Set-Cookie。 */
    suspend fun jsonNoRedirect(
        url: String,
        referer: String = "https://passport.bilibili.com/",
    ): Triple<JsonElement?, List<String>, Pair<Int, String>> = withContext(Dispatchers.IO) {
        bootstrap()
        runCatching {
            val noRedirect = client.newBuilder().followRedirects(false).followSslRedirects(false).build()
            noRedirect.newCall(Request.Builder().url(url).common(referer).get().build()).execute().use { r ->
                val cookies = r.headers.values("Set-Cookie")
                val location = r.header("Location").orEmpty()
                val body = r.body?.string().orEmpty()
                val parsed = runCatching { json.parseToJsonElement(body) }.getOrNull()
                Triple(parsed, cookies, r.code to location)
            }
        }.getOrElse { Triple(null, emptyList(), 0 to "") }
    }

    suspend fun text(url: String, referer: String = "https://www.bilibili.com/"): String =
        withContext(Dispatchers.IO) {
            bootstrap()
            runCatching {
                client.newCall(Request.Builder().url(url).common(referer).get().build()).execute().use { r ->
                    r.body?.string() ?: ""
                }
            }.getOrDefault("")
        }

    suspend fun bytes(url: String, referer: String = "https://www.bilibili.com/"): ByteArray =
        withContext(Dispatchers.IO) {
            bootstrap()
            val t0 = System.currentTimeMillis()
            runCatching {
                client.newCall(Request.Builder().url(url).common(referer).get().build()).execute().use { r ->
                    val data = r.body?.bytes() ?: ByteArray(0)
                    // 二进制接口（弹幕 seg.so 等）以前不进日志：流量排查时看不见
                    runCatching {
                        val u = java.net.URL(url)
                        DebugLog.log(
                            "BYTES",
                            "${u.host}${u.path}".take(64) +
                                "  ${(data.size / 1024)}KB  ${System.currentTimeMillis() - t0}ms",
                        )
                    }
                    data
                }
            }.getOrDefault(ByteArray(0))
        }

    suspend fun upload(
        url: String,
        fileName: String,
        bytes: ByteArray,
        extra: Map<String, String> = emptyMap(),
        referer: String = "https://www.bilibili.com/",
    ): JsonElement? = withContext(Dispatchers.IO) {
        bootstrap()
        runCatching {
            val builder = MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("file_up", fileName, bytes.toRequestBody("image/*".toMediaTypeOrNull()))
            extra.forEach { (k, v) -> builder.addFormDataPart(k, v) }
            val request = Request.Builder().url(url).common(referer).post(builder.build()).build()
            client.newCall(request).execute().use { r ->
                val body = r.body?.string().orEmpty()
                json.parseToJsonElement(body)
            }
        }.getOrNull()
    }

    suspend fun post(
        url: String,
        form: Map<String, String>,
        referer: String = "https://www.bilibili.com/",
        origin: String = "https://www.bilibili.com",
    ): JsonElement? = withContext(Dispatchers.IO) {
        bootstrap()
        Session.ensureWriteCookies()
        runCatching {
            val builder = FormBody.Builder()
            form.forEach { (k, v) -> builder.add(k, v) }
            val request = Request.Builder().url(url).common(referer)
                // 网页端的写操作会校验 Origin，缺了它有些接口直接判成跨站请求
                .header("Origin", origin)
                .post(builder.build()).build()
            client.newCall(request).execute().use { r ->
                val body = r.body?.string() ?: return@use null
                val el = json.parseToJsonElement(body)
                // 点赞/投币/收藏/关注/发评论都走这里：写成功了先清只读缓存，
                // 否则退回去看到的还是刚改之前的旧计数。
                // 播放进度上报、分享计数是高频但不改可见信息的写，别让它们把缓存冲掉。
                val bust = !url.contains("history/report") && !url.contains("share/add")
                if (((el.o("code")?.i("code") ?: el.i("code")) == 0) && bust) HttpCache.clear()
                el
            }
        }.getOrNull()
    }

    /**
     * ★ 25.35：JSON 体的 POST。
     *
     * B 站新版动态点赞 `x/dynamic/feed/dyn/thumb` 收的是 **application/json**，
     * csrf 挂在 query 上；用表单体发过去一律回 4100001 参数错误 —— 25.34 日志里
     * `动态赞#1(x/dyn/thumb) code=4100001 参数错误` 就是这么来的。
     */
    suspend fun postJson(
        url: String,
        body: String,
        referer: String = "https://www.bilibili.com/",
        origin: String = "https://www.bilibili.com",
    ): JsonElement? = withContext(Dispatchers.IO) {
        bootstrap()
        Session.ensureWriteCookies()
        runCatching {
            val request = Request.Builder().url(url).common(referer)
                .header("Origin", origin)
                .post(body.toRequestBody("application/json;charset=UTF-8".toMediaTypeOrNull()))
                .build()
            client.newCall(request).execute().use { r ->
                val s = r.body?.string() ?: return@use null
                val el = json.parseToJsonElement(s)
                if ((el.o("code")?.i("code") ?: el.i("code")) == 0) HttpCache.clear()
                el
            }
        }.getOrNull()
    }
}

/** App 端接口签名：官方 appkey + 参数排序 + md5(query + appsec)。 */
object AppApi {
    const val KEY = "1d8b6e7d45233436"
    private const val SECRET = "560c52ccd288fed045859ed18bffd973"

    fun md5(input: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

    /** 稳定的设备号：推荐接口靠它认出「同一台设备的同一个人」，每次随机的话画像会一直重置 */
    private fun deviceId(): String {
        val saved = Prefs.str("app_device_id")
        if (saved.length >= 10) return saved
        val made = (1..16).joinToString("") { kotlin.math.abs(java.util.Random().nextInt() % 10).toString() }
            .let { if (it.startsWith("0")) "1" + it.drop(1) else it }
        Prefs.put("app_device_id", made)
        return made
    }

    private fun fpOf(device: String): String {
        val buvid = Session.cookie("buvid3")
        return md5("$device|$buvid|android").take(32)
    }

    /** 自动补 appkey / ts / 平台等公共参数，返回可直接拼在 ? 后面的查询串。 */
    fun query(params: Map<String, String>, device: Boolean = true): String {
        val all = params.toMutableMap()
        all["appkey"] = KEY
        all["ts"] = (System.currentTimeMillis() / 1000).toString()
        all["platform"] = all["platform"] ?: "android"
        all["mobi_app"] = all["mobi_app"] ?: "android"
        // 官方客户端现在的版本号：老 build 号会被服务端按老策略发流，推荐质量差一截
        all["build"] = all["build"] ?: "8000300"
        all["version"] = all["version"] ?: "8.0.3"
        all["device_platform"] = all["device_platform"] ?: "android"
        all["channel"] = all["channel"] ?: "master"
        all["c_locale"] = "zh_CN"
        all["s_locale"] = "zh_CN"
        all["disable_rcmd"] = "0"
        // 设备指纹三件套：buvid / device_id / fp。官方 App 每条请求都带，
        // 少了它们服务端只能按通用热门发，这就是「推荐不如官方懂我」的主因之一。
        // 但空间归档这类老接口对多出来的参数很敏感，会直接回 -400/空数据，所以给它留了开关。
        if (device) {
            val buvid = Session.cookie("buvid3")
            if (buvid.isNotBlank()) all["buvid"] = buvid
            val deviceId = deviceId()
            all["device_id"] = deviceId
            all["fp"] = fpOf(deviceId)
        }
        val base = all.entries
            .sortedBy { it.key }
            .joinToString("&") { (k, v) ->
                URLEncoder.encode(k, "UTF-8") + "=" + URLEncoder.encode(v, "UTF-8")
            }
        return "$base&sign=" + md5(base + SECRET)
    }
}

/** WBI 签名，B 站新版接口必须携带 w_rid 与 wts。 */
object Wbi {
    private var mixinKey: String = ""
    private var fetchedAt: Long = 0L

    private val MIXIN = intArrayOf(
        46, 47, 18, 2, 53, 8, 23, 32, 15, 50, 10, 31, 58, 3, 45, 35, 27, 43, 5, 49,
        33, 9, 42, 19, 29, 28, 14, 39, 12, 38, 41, 13, 37, 48, 7, 16, 24, 55, 40, 61,
        26, 17, 0, 1, 60, 51, 30, 4, 22, 25, 54, 21, 56, 59, 6, 63, 57, 62, 11, 36,
        20, 34, 44, 52
    )

    /** 强制下次重新拉 key（签名被服务端拒的时候用） */
    fun reset() {
        mixinKey = ""
        fetchedAt = 0L
    }

    private suspend fun ensureKey() {
        if (mixinKey.isNotEmpty() && System.currentTimeMillis() - fetchedAt < 6 * 3600_000L) return
        val root = Net.json("https://api.bilibili.com/x/web-interface/nav")
        val img = root.o("data").o("wbi_img").s("img_url").substringAfterLast('/').substringBeforeLast('.')
        val sub = root.o("data").o("wbi_img").s("sub_url").substringAfterLast('/').substringBeforeLast('.')
        if (img.isBlank() || sub.isBlank()) return
        val raw = img + sub
        val sb = StringBuilder()
        for (index in MIXIN) {
            if (index < raw.length) sb.append(raw[index])
            if (sb.length == 32) break
        }
        mixinKey = sb.toString()
        fetchedAt = System.currentTimeMillis()
    }

    private fun md5(input: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    /** 返回已排序并签名的查询串。 */
    suspend fun sign(params: Map<String, String>): String {
        ensureKey()
        val withTime = params.toMutableMap()
        withTime["wts"] = (System.currentTimeMillis() / 1000).toString()
        val query = withTime.entries
            .sortedBy { it.key }
            .joinToString("&") { (k, v) ->
                val clean = v.filterNot { it == '!' || it == '\'' || it == '(' || it == ')' || it == '*' }
                "${encode(k)}=${encode(clean)}"
            }
        if (mixinKey.isEmpty()) return query
        val wRid = md5(query + mixinKey)
        return "$query&w_rid=$wRid"
    }
}

