package com.lihuan.douyin.core

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * 签名 + 登录态。抖音 web 端的 `a_bogus` 必须用它自己的 JS 算，
 * 所以这一层单独抽出来，让接入方决定 JS 从哪来（一般就是 app 里那份 assets/douyin_sign.js）。
 */
interface DouyinSigner {
    /** 算 a_bogus */
    suspend fun sign(query: String, body: String = ""): String

    /** 当前登录 cookie（没有登录态返回 null，匿名也能拉推荐流） */
    suspend fun cookie(): String? = null

    /**
     * 被风控（空 body / status_code 2096 / 2483）时刷新身份：
     * 换一套 ttwid、重算 fp。返回是否刷新成功，false 就不重试了。
     */
    suspend fun refresh(): Boolean = false
}

/**
 * 用一只隐藏 WebView 算签名。
 *
 * 用法（把你们 app 里那份 33KB 的 abogus 脚本内容传进来，脚本要暴露 `DYSign.abogus(qs, body)`）：
 *
 * ```
 * val js = context.assets.open("douyin_sign.js").bufferedReader().use { it.readText() }
 * val signer = WebViewSigner(context, js)
 * val client = DouyinClient(DouyinHttp(signer))
 * ```
 *
 * 页面本身加载的是**空白文档**（baseUrl 仍是 douyin.com，cookie 同源可读），
 * 不下站点资源，所以不会像真实首页那样在后台偷跑流量。
 */
class WebViewSigner(
    private val context: Context,
    private val js: String,
    private val baseUrl: String = "https://www.douyin.com/",
) : DouyinSigner {

    private val main = Handler(Looper.getMainLooper())
    private var ready = CompletableDeferred<Unit>()
    private var web: WebView? = null

    /** App 启动时先预热（等 WebView 注入完脚本），之后首次请求就不用再等 300~800ms */
    suspend fun warmUp(timeoutMs: Long = 15_000) = ensureReady(timeoutMs)

    /** 退出 / 换账号时释放隐藏 WebView；释放后 [sign] 会重建 */
    fun close() {
        main.post {
            runCatching { web?.destroy() }
            web = null
            ready = CompletableDeferred()
        }
    }

    private fun ensureWeb() {
        if (web != null) return
        val w = WebView(context.applicationContext)
        @SuppressLint("SetJavaScriptEnabled")
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            blockNetworkImage = true
            cacheMode = android.webkit.WebSettings.LOAD_CACHE_ELSE_NETWORK
        }
        android.webkit.CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(w, true)
        }
        w.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                view ?: return
                view.evaluateJavascript(js) {
                    if (!ready.isCompleted) ready.complete(Unit)
                }
            }
        }
        w.loadDataWithBaseURL(
            baseUrl,
            "<!doctype html><html><head><meta charset=\"utf-8\"></head><body></body></html>",
            "text/html",
            "utf-8",
            null,
        )
        web = w
    }

    private suspend fun ensureReady(timeoutMs: Long = 15_000) {
        withContext(Dispatchers.Main) { ensureWeb() }
        withTimeoutOrNull(timeoutMs) { ready.await() }
    }

    override suspend fun sign(query: String, body: String): String {
        ensureReady()
        val w = web ?: return ""
        val q = org.json.JSONObject.quote(query)
        val b = org.json.JSONObject.quote(body)
        val cmd = "(typeof DYSign==='undefined')?'':DYSign.abogus($q,$b)"
        val raw = withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                w.evaluateJavascript(cmd) { v -> if (cont.isActive) cont.resume(v) }
            }
        }
        return raw.trim().trim('"').takeIf { it != "null" } ?: ""
    }

    override suspend fun cookie(): String? = withContext(Dispatchers.IO) {
        runCatching { android.webkit.CookieManager.getInstance().getCookie(baseUrl) }.getOrNull()
    }

    override suspend fun refresh(): Boolean {
        // 换 ttwid 后重新注入脚本即可（站点 cookie 由 CookieManager 共享）
        val ttwid = Ttwid.bootstrap(DEFAULT_USER_AGENT)
        if (ttwid.isNullOrBlank()) return false
        withContext(Dispatchers.Main) {
            runCatching {
                web?.evaluateJavascript(
                    "document.cookie='$ttwid; path=/; domain=.douyin.com';",
                    null,
                )
            }
        }
        return true
    }
}
