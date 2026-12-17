package com.lihuan.bili.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/** 扫一扫授权失败；[needActivate] 为 true 时表示 access_key 已失效，需要重新用官方 App 激活。 */
class ScanAuthException(message: String, val needActivate: Boolean = false) : Exception(message)

/**
 * 网页端 B 站扫码登录授权。
 *
 * B 站网页扫码的 check / scene / confirm 接口现在只认 access_key + 客户端签名，不认网页 Cookie。
 * Cheers 原本的网页登录只有 Cookie，所以首次使用前需要先用官方 App 扫一次“激活码”
 * （高清端扫码登录，拿到 access_token），之后扫电脑网页登录码就能直接确认。
 */
object ScanAuth {
    private const val HD_APP_KEY = "dfca71928277209b"
    private const val HD_APP_SEC = "b5475a8825547a4fc26c7d518eaaa02e"
    private const val UA =
        "Mozilla/5.0 BiliDroid/8.43.0 (bbcallen@gmail.com) os/android model/android mobi_app/android build/8430300 channel/master innerVer/8430300 osVer/15 network/2"

    private const val KEY_ACCESS = "scan_access_key"
    private const val KEY_REFRESH = "scan_refresh_token"
    private const val KEY_MID = "scan_token_mid"

    data class ActivationQr(val url: String, val authCode: String)

    data class ActivationPoll(
        val code: Int,
        val message: String = "",
        val accessToken: String = "",
        val refreshToken: String = "",
        val mid: Long = 0L,
    )

    data class PreparedWebQr(
        val key: String,
        val accountName: String,
        val mid: Long,
        val location: String = "",
        val locationDiffers: Boolean = false,
        val transient: Boolean = false,
    )

    fun hasToken(): Boolean {
        val token = Prefs.str(KEY_ACCESS)
        if (token.isBlank()) return false
        val savedMid = Prefs.str(KEY_MID).toLongOrNull() ?: 0L
        return savedMid == 0L || Session.mid <= 0L || savedMid == Session.mid
    }

    fun clearToken() {
        Prefs.putSync(KEY_ACCESS, "")
        Prefs.putSync(KEY_REFRESH, "")
        Prefs.putSync(KEY_MID, "")
    }

    private fun saveToken(accessToken: String, refreshToken: String, mid: Long) {
        Prefs.putSync(KEY_ACCESS, accessToken)
        Prefs.putSync(KEY_REFRESH, refreshToken)
        Prefs.putSync(KEY_MID, mid.takeIf { it > 0L }?.toString() ?: Session.mid.toString())
    }

    fun parseWebQrKey(raw: String): String? {
        if (raw.length > 4096) return null
        val url = raw.trim().toHttpUrlOrNull() ?: return null
        if (url.scheme != "https" || url.port != 443) return null
        val ok = (url.host == "account.bilibili.com" &&
            url.encodedPath == "/h5/account-h5/auth/scan-web") ||
            (url.host == "passport.bilibili.com" &&
                url.encodedPath == "/h5-app/passport/login/scan")
        if (!ok) return null
        val key = url.queryParameter("qrcode_key")
            ?: url.queryParameter("oauthKey")
            ?: return null
        if (key.length !in 16..128) return null
        if (!key.all { it.isLetterOrDigit() || it == '-' || it == '_' }) return null
        return key
    }

    /** 生成“官方 App 扫码激活”用的二维码（高清端登录通道）。 */
    suspend fun generateActivationQr(): ActivationQr = withContext(Dispatchers.IO) {
        val ts = nowSec()
        val raw = mapOf(
            "appkey" to HD_APP_KEY,
            "local_id" to "0",
            "mobi_app" to "android_hd",
            "platform" to "android",
            "ts" to ts,
        )
        val signed = signEncoded(raw, HD_APP_SEC)
        val url = "https://passport.bilibili.com/x/passport-tv-login/qrcode/auth_code?" + query(signed)
        val resp = runRequest(
            Request.Builder().url(url).post(FormBody.Builder().build()).build(),
        )
        requireSuccess(resp, "activation")
        val data = resp.o("data")
        val authCode = data.s("auth_code")
        if (authCode.isBlank()) throw ScanAuthException("B 站没有返回授权码，请重试")
        val qrUrl = data.s("url").ifBlank {
            "https://passport.bilibili.com/x/passport-tv-login/h5/qrcode/auth?auth_code=$authCode"
        }
        ActivationQr(qrUrl, authCode)
    }

    suspend fun pollActivation(authCode: String): ActivationPoll = withContext(Dispatchers.IO) {
        val ts = nowSec()
        val raw = mapOf(
            "appkey" to HD_APP_KEY,
            "auth_code" to authCode,
            "local_id" to "0",
            "ts" to ts,
        )
        val signed = signEncoded(raw, HD_APP_SEC)
        val url = "https://passport.bilibili.com/x/passport-tv-login/qrcode/poll?" + query(signed)
        val resp = runRequest(
            Request.Builder().url(url).post(FormBody.Builder().build()).build(),
        )
        val code = resp.i("code")
        if (code != 0) {
            ActivationPoll(code, resp.s("message"))
        } else {
            val data = resp.o("data")
            ActivationPoll(
                code = 0,
                message = resp.s("message"),
                accessToken = data.s("access_token"),
                refreshToken = data.s("refresh_token"),
                mid = data.l("mid"),
            )
        }
    }

    suspend fun activateWithPoll(p: ActivationPoll): Boolean {
        if (p.code != 0) return false
        if (p.accessToken.isBlank()) throw ScanAuthException("B 站没有返回授权凭证，请重新生成二维码")
        if (Session.mid > 0L && p.mid > 0L && p.mid != Session.mid) {
            throw ScanAuthException("扫码的账号与当前 Cheers 账号不一致，请用同一账号重新扫码")
        }
        saveToken(p.accessToken, p.refreshToken, p.mid)
        return true
    }

    /** 扫码后先做 check + scene：确认二维码有效，并读取是否异地 / 短期登录。 */
    suspend fun prepareWebQr(key: String): PreparedWebQr = withContext(Dispatchers.IO) {
        if (!Session.isLogin) throw ScanAuthException("请先登录 B 站账号再使用扫一扫")
        val token = Prefs.str(KEY_ACCESS)
        if (token.isBlank()) throw ScanAuthException("尚未激活扫一扫", needActivate = true)
        val savedMid = Prefs.str(KEY_MID).toLongOrNull() ?: 0L
        if (savedMid > 0L && Session.mid > 0L && savedMid != Session.mid) {
            clearToken()
            throw ScanAuthException("当前账号已变化，请重新激活扫一扫", needActivate = true)
        }

        val check = webGet("check", key, token)
        requireSuccess(check, "check")
        val scene = webGet("scene", key, token)
        requireSuccess(scene, "scene")
        val d = scene.o("data")
            ?: throw ScanAuthException("无法读取登录请求信息，请在电脑上刷新二维码后重试")
        PreparedWebQr(
            key = key,
            accountName = Session.name.ifBlank { "当前账号" },
            mid = Session.mid,
            location = d.s("qrcode_location"),
            locationDiffers = d.b("location_diff"),
            transient = d.b("transient"),
        )
    }

    /** 替电脑网页端确认登录。 */
    suspend fun confirmWebQr(p: PreparedWebQr) = withContext(Dispatchers.IO) {
        if (p.mid > 0L && Session.mid > 0L && p.mid != Session.mid) {
            throw ScanAuthException("当前账号已变化，请重新扫描", needActivate = true)
        }
        val token = Prefs.str(KEY_ACCESS)
        if (token.isBlank()) throw ScanAuthException("尚未激活扫一扫", needActivate = true)
        val extra = mapOf(
            "transient" to p.transient.toString(),
            "env_key" to "",
            "verify_type" to "verify_tel",
            "verify_code" to "",
            "verify_key" to "",
        )
        val signed = signedWebParams(p.key, token, extra)
        val form = FormBody.Builder().apply {
            signed.forEach { (k, v) -> add(k, v) }
        }.build()
        val resp = runRequest(
            Request.Builder()
                .url("https://passport.bilibili.com/x/passport-login/web/qrcode/confirm")
                .post(form)
                .apply { webHeaders().forEach { (k, v) -> header(k, v) } }
                .build(),
        )
        requireSuccess(resp, "confirm")
    }

    private suspend fun webGet(endpoint: String, key: String, token: String): JsonElement {
        val signed = signedWebParams(key, token)
        val url = "https://passport.bilibili.com/x/passport-login/web/qrcode/$endpoint?" + query(signed)
        return runRequest(
            Request.Builder()
                .url(url)
                .get()
                .apply { webHeaders().forEach { (k, v) -> header(k, v) } }
                .build(),
        )
    }

    private fun signedWebParams(
        key: String,
        token: String,
        extra: Map<String, String> = emptyMap(),
    ): Map<String, String> {
        val params = linkedMapOf(
            "access_key" to token,
            "qrcode_key" to key,
            "build" to "8430300",
            "csrf" to Session.csrf,
            "disable_rcmd" to "0",
            "mobi_app" to "android",
            "platform" to "android",
            "statistics" to """{"appId":1,"platform":3,"version":"8.43.0","abtest":""}""",
            "ts" to nowSec(),
        )
        params.putAll(extra)
        // access_token 和签发它的 appkey 必须配套：高清端登录拿到的 token 用高清端 appkey 签名
        return signEncoded(params + ("appkey" to HD_APP_KEY), HD_APP_SEC)
    }

    private fun webHeaders(): Map<String, String> = linkedMapOf(
        "User-Agent" to UA,
        "app-key" to "android64",
        "env" to "prod",
        "Accept" to "application/json, text/plain, */*",
    )

    private fun runRequest(req: Request): JsonElement = try {
        Net.client.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (text.isBlank()) {
                throw ScanAuthException("B 站返回为空（HTTP ${resp.code}），请稍后重试")
            }
            try {
                json.parseToJsonElement(text)
            } catch (_: Exception) {
                throw ScanAuthException("B 站返回格式异常（HTTP ${resp.code}）")
            }
        }
    } catch (e: ScanAuthException) {
        throw e
    } catch (_: Exception) {
        throw ScanAuthException("网络连接失败，请检查网络后重试")
    }

    private fun requireSuccess(resp: JsonElement, endpoint: String) {
        val code = resp.i("code")
        if (code == 0) return
        val msg = resp.s("message")
        val text = when (code) {
            86038 -> "二维码已过期，请在电脑上刷新二维码后重新扫描"
            -101 -> "B 站拒绝了当前授权凭证，请重新激活扫一扫（用官方 App 扫一次激活码）"
            -111 -> "授权凭证校验失败，请重新激活扫一扫"
            -400 -> "B 站拒绝了本次授权请求（$endpoint，-400），请刷新电脑二维码后重试"
            else -> msg.ifBlank { "扫码授权失败（$code）" }
        }
        val needActivate = endpoint != "activation" && (code == -101 || code == -111)
        if (needActivate) clearToken()
        throw ScanAuthException(text, needActivate)
    }

    private fun nowSec(): String = (System.currentTimeMillis() / 1000L).toString()

    private fun query(params: Map<String, String>): String =
        params.entries.joinToString("&") {
            "${percentEncode(it.key)}=${percentEncode(it.value)}"
        }

    private fun signEncoded(params: Map<String, String>, appSec: String): Map<String, String> {
        val sorted = params.toSortedMap()
        val queryString = sorted.entries.joinToString("&") { (k, v) ->
            "${percentEncode(k)}=${percentEncode(v)}"
        }
        return sorted + ("sign" to md5(queryString + appSec))
    }

    private fun percentEncode(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")

    private fun md5(input: String): String {
        val digest = MessageDigest.getInstance("MD5")
            .digest(input.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}