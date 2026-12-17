package com.lihuan.bili.ui.web

import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.lihuan.bili.ui.components.PageScaffold
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText

private const val UA =
    "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/131.0.0.0 Mobile Safari/537.36"

/**
 * 专栏/图文页里经常自动跳 `bilibili://article/xxx?jump_opus=1...` 想唤醒 App，
 * WebView 不认这个 scheme，会直接落一页「网页无法打开 ERR_UNKNOWN_URL_SCHEME」。
 * 这里把站内 deeplink 还原成对应的 https 页面，其余 scheme 一律拦掉。
 */
private fun httpForDeepLink(url: String): String? {
    if (!url.startsWith("bilibili://", ignoreCase = true)) return null
    val path = url.substring("bilibili://".length).substringBefore('?').trim('/')
    val parts = path.split('/')
    if (parts.size < 2) return null
    val id = parts[1].trim()
    if (id.isBlank()) return null
    return when (parts[0].lowercase()) {
        "article", "read" ->
            if (id.all { it.isDigit() }) "https://www.bilibili.com/read/cv$id" else null
        "opus" -> "https://www.bilibili.com/opus/$id"
        "video" ->
            if (id.startsWith("BV", ignoreCase = true)) "https://www.bilibili.com/video/$id" else null
        else -> null
    }
}

/** 用手机自带浏览器打开当前链接；没浏览器可接就提示一句。 */
private fun openInSystemBrowser(context: android.content.Context, url: String) {
    val clean = url.trim()
    if (!clean.startsWith("http")) return
    val intent = android.content.Intent(
        android.content.Intent.ACTION_VIEW,
        android.net.Uri.parse(clean),
    ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }.onFailure {
        android.widget.Toast.makeText(context, "没找到可用的浏览器", android.widget.Toast.LENGTH_SHORT).show()
    }
}

/** 忽略 query / 结尾斜杠，判断是不是同一张页面（页面自己反复跳 deeplink 时用来去重）。 */
private fun samePage(a: String, b: String): Boolean {
    fun norm(s: String) = s.substringBefore('?').substringBefore('#').trimEnd('/')
    return a.isBlank() || b.isBlank() || norm(a).equals(norm(b), ignoreCase = true)
}
/** 动态里的站内链接、图文外链在这里以网页形式查看，顶栏返回优先回退网页历史。 */
@Composable
fun WebPage(url: String, title: String, onBack: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var webView by remember { mutableStateOf<WebView?>(null) }
    var pageTitle by remember { mutableStateOf(title) }

    val back: () -> Unit = {
        val view = webView
        if (view != null && view.canGoBack()) view.goBack() else onBack()
    }
    BackHandler { back() }

    PageScaffold(
        title = pageTitle.ifBlank { "网页" },
        onBack = back,
        actions = {
            // 有些外链在 WebView 里打不开（登录墙 / 需要 App 跳转 / 脚本不兼容），
            // 给一个显式的出口：拿当前页地址丢给手机自带浏览器
            BasicText(
                "浏览器打开",
                style = AppText.normal(12.5f).copy(color = AppColors.accent),
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable {
                        val target = webView?.url?.takeIf { it.startsWith("http") } ?: url
                        openInSystemBrowser(context, target)
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.cacheMode = WebSettings.LOAD_DEFAULT
                        settings.loadsImagesAutomatically = true
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                        settings.userAgentString = UA
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?,
                            ): Boolean {
                                val target = request?.url?.toString().orEmpty()
                                // 正常网页链接放行
                                if (target.startsWith("http://") || target.startsWith("https://")) {
                                    return false
                                }
                                // bilibili:// 这类站内 deeplink 换成 https 继续在页内看；
                                // 如果换出来的地址就是当前页，直接忽略，避免页面自己反复跳 deeplink 造成刷新循环
                                val mapped = httpForDeepLink(target)
                                if (mapped != null && !samePage(mapped, view?.url.orEmpty())) {
                                    view?.loadUrl(mapped)
                                }
                                return true
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                val current = view?.title.orEmpty()
                                if (current.isNotBlank()) pageTitle = current
                            }
                        }
                        loadUrl(httpForDeepLink(url) ?: url)
                        webView = this
                    }
                },
                onRelease = { it.stopLoading() },
            )
        }
    }
}
