package com.lihuan.douyin.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** 和 abogus 默认环境写死的 UA 保持一致，指纹才对得上 */
const val DEFAULT_USER_AGENT =
    "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/135.0.0.0 Safari/537.36"

class DouyinHttp(
    private val signer: DouyinSigner,
    private val ua: String = DEFAULT_USER_AGENT,
    private val baseUrl: String = BASE,
) {

    companion object {
        const val BASE = "https://www.douyin.com"

        /** 网页版通用参数（aid=6383）。缺了它 tab/feed 直接 400。 */
        val COMMON: LinkedHashMap<String, String> = linkedMapOf(
            "device_platform" to "webapp",
            "aid" to "6383",
            "channel" to "channel_pc_web",
            "pc_client_type" to "1",
            "pc_libra_divert" to "Windows",
            "version_code" to "190500",
            "version_name" to "19.5.0",
            "cookie_enabled" to "true",
            "screen_width" to "1920",
            "screen_height" to "1080",
            "browser_language" to "zh-CN",
            "browser_platform" to "Win32",
            "browser_name" to "Chrome",
            "browser_version" to "135.0.0.0",
            "browser_online" to "true",
            "engine_name" to "Blink",
            "engine_version" to "135.0.0.0",
            "os_name" to "Windows",
            "os_version" to "10",
            "cpu_core_num" to "8",
            "device_memory" to "8",
            "platform" to "PC",
            "downlink" to "10",
            "effective_type" to "4g",
            "round_trip_time" to "50",
        )
    }

    /** 共享连接池：复用 TCP/TLS。每次新建客户端光握手就要 200~400ms。 */
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .connectionPool(okhttp3.ConnectionPool(8, 5, TimeUnit.MINUTES))
        .followRedirects(true)
        .build()

    class ApiError(message: String) : Exception(message)

    /** 2096 / 2483：需要登录或过风控 */
    class NeedLogin(message: String) : Exception(message)

    fun shutdown() {
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }

    /**
     * 发一个带签名的 GET，返回 JSON。
     *
     * 空 body / `status_code` 2096 / 2483 → 让 signer 换一套身份**重试一次**，仍不行才抛。
     */
    suspend fun getJson(
        path: String,
        params: Map<String, String>,
        referer: String? = null,
        retried: Boolean = false,
    ): JSONObject = withContext(Dispatchers.IO) {
        val cookie = signer.cookie().orEmpty()
        val p = LinkedHashMap<String, String>()
        p.putAll(COMMON)
        p.putAll(params)
        p.putAll(Identity.fill(cookie, p))

        val qs = p.entries.joinToString("&") { "${it.key}=${enc(it.value)}" }
        val ab = signer.sign(qs, "")
        val url = "$baseUrl$path?$qs" + if (ab.isNotBlank()) "&a_bogus=${enc(ab)}" else ""

        val req = Request.Builder()
            .url(url)
            .header("User-Agent", ua)
            .header("Accept", "application/json, text/plain, */*")
            .header("Accept-Language", "zh-CN,zh;q=0.9")
            .header("Referer", referer ?: "$baseUrl/")
            .header("Cookie", cookie)
            // 25.x 网页版要这三个版本头，缺了会 2096
            .header("bd-ticket-guard-web-version", "2")
            .header("bd-ticket-guard-version", "2")
            .header("bd-ticket-guard-iteration-version", "1")
            .build()

        val body = runCatching {
            client.newCall(req).execute().use { it.body?.string().orEmpty() }
        }.getOrElse { e ->
            if (retried || !signer.refresh()) throw ApiError("请求失败：${e.message}")
            return@withContext getJson(path, params, referer, true)
        }

        if (body.isBlank()) {
            if (retried || !signer.refresh()) throw ApiError("抖音返回空（可能被风控）")
            return@withContext getJson(path, params, referer, true)
        }

        val json = runCatching { JSONObject(body) }
            .getOrElse { throw ApiError("返回的不是 JSON：${body.take(60)}") }

        when (val code = json.optInt("status_code", 0)) {
            0 -> json
            2096, 2483 -> {
                if (!retried && signer.refresh()) return@withContext getJson(path, params, referer, true)
                throw NeedLogin(json.optString("status_msg").ifBlank { "需要登录（$code）" })
            }
            else -> {
                if (!retried && signer.refresh()) return@withContext getJson(path, params, referer, true)
                throw ApiError(json.optString("status_msg").ifBlank { "抖音错误码 $code" })
            }
        }
    }

    /** POST 表单（发评论用） */
    suspend fun postForm(
        path: String,
        params: Map<String, String>,
        form: Map<String, String>,
        referer: String? = null,
    ): JSONObject = withContext(Dispatchers.IO) {
        val cookie = signer.cookie().orEmpty()
        val p = LinkedHashMap<String, String>()
        p.putAll(COMMON)
        p.putAll(params)
        p.putAll(Identity.fill(cookie, p))
        val formBody = form.entries.joinToString("&") { "${it.key}=${enc(it.value)}" }
        val qs = p.entries.joinToString("&") { "${it.key}=${enc(it.value)}" }
        val ab = signer.sign(qs, formBody)
        val url = "$baseUrl$path?$qs" + if (ab.isNotBlank()) "&a_bogus=${enc(ab)}" else ""
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", ua)
            .header("Referer", referer ?: "$baseUrl/")
            .header("Cookie", cookie)
            .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            .post(FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build())
            .build()
        val body = client.newCall(req).execute().use { it.body?.string().orEmpty() }
        if (body.isBlank()) throw ApiError("抖音返回空（可能被风控）")
        JSONObject(body)
    }

    private fun enc(s: String): String = java.net.URLEncoder.encode(s, "UTF-8")
}

/**
 * 身份参数：`msToken` / `webid` / `uifid` / `verifyFp`。
 *
 * 有登录 cookie 就从里面取（和网页版一致），没有就现场生成一个 ——
 * 实测匿名也能拉推荐流（只要 ttwid 在）。
 */
internal object Identity {
    fun fill(cookie: String, params: MutableMap<String, String>): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        val ms = pick(cookie, "msToken") ?: params["msToken"] ?: randomMsToken()
        out["msToken"] = ms
        pick(cookie, "webid")?.let { out["webid"] = it }
        pick(cookie, "uifid")?.let {
            out["uifid"] = it
            out["UIFID"] = it
        }
        if (out["webid"] == null) out["webid"] = randomHex(19)
        if (params["verifyFp"] == null) {
            val fp = "verify_" + java.lang.Long.toString(System.currentTimeMillis(), 36) +
                "_" + randomHex(32)
            out["verifyFp"] = fp
            out["fp"] = fp
        }
        // msToken 已经放进 out 了，不要被 params 里的旧值盖掉
        out.remove("msToken")
        out["msToken"] = ms
        return out
    }

    private fun pick(cookie: String, key: String): String? {
        if (cookie.isBlank()) return null
        return cookie.split(';').map { it.trim() }
            .firstOrNull { it.startsWith("$key=") }
            ?.substringAfter('=')
            ?.takeIf { it.isNotBlank() }
    }

    private fun randomMsToken(): String {
        val chars = "abcdef0123456789"
        return buildString { repeat(126) { append(chars.random()) }; append("==") }
    }

    private fun randomHex(n: Int): String {
        val chars = "0123456789abcdef"
        return buildString { repeat(n) { append(chars.random()) } }
    }
}

/** 匿名设备身份：没有 cookie 也能自己换一个 ttwid，推荐流/评论接口就通了。 */
object Ttwid {
    private const val URL = "https://ttwid.bytedance.com/ttwid/union/register/"

    fun bootstrap(ua: String = DEFAULT_USER_AGENT): String? = runCatching {
        val payload = JSONObject()
            .put("region", "cn")
            .put("aid", 1768)
            .put("needFid", false)
            .put("service", "www.ixigua.com")
            .put("migrate_info", JSONObject().put("ticket", "").put("source", "node"))
            .put("cbUrlProtocol", "https")
            .put("union", true)
        val req = Request.Builder()
            .url(URL)
            .header("User-Agent", ua)
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()
        val cli = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
        cli.newCall(req).execute().use { resp ->
            resp.headers.values("Set-Cookie")
                .firstOrNull { it.startsWith("ttwid=") }
                ?.substringBefore(';')
        }
    }.getOrNull()
}
