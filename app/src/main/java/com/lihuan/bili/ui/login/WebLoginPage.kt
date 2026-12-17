package com.lihuan.bili.ui.login

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.lihuan.bili.data.BiliApi
import com.lihuan.bili.data.Session
import com.lihuan.bili.ui.components.PageScaffold
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import kotlinx.coroutines.launch

private const val WEB_UA =
    "Mozilla/5.0 (Linux; Android 14; PJD110 Build/UKQ1.230924.001; wv) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Version/4.0 Chrome/131.0.0.0 Mobile Safari/537.36"

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebLoginPage(onBack: () -> Unit, onSuccess: () -> Unit) {
    var status by remember { mutableStateOf("在下方页面完成登录即可") }
    var checking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun harvest(url: String?) {
        if (checking) return
        val cookie = listOf(
            "https://www.bilibili.com",
            "https://passport.bilibili.com",
            "https://api.bilibili.com",
        ).mapNotNull { runCatching { CookieManager.getInstance().getCookie(it) }.getOrNull() }
            .joinToString(";")
        if (!cookie.contains("SESSDATA")) {
            if (url != null && url.contains("www.bilibili.com")) {
                status = "已登录，正在同步账号信息…"
            }
            return
        }
        checking = true
        status = "正在校验登录状态…"
        scope.launch {
            Session.absorbCookieString(cookie)
            val user = runCatching { BiliApi.nav() }.getOrNull()
            if (user != null) {
                status = "登录成功"
                onSuccess()
            } else {
                status = "校验未通过，请重新登录"
                checking = false
            }
        }
    }

    PageScaffold(title = "网页登录", onBack = onBack) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.setSupportZoom(false)
                        settings.loadsImagesAutomatically = true
                        settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                        settings.userAgentString = WEB_UA
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                super.onPageStarted(view, url, favicon)
                                harvest(url)
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                harvest(url)
                            }

                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?,
                            ): Boolean {
                                val link = request?.url?.toString() ?: return false
                                return !link.contains("bilibili.com")
                            }
                        }
                        loadUrl("https://passport.bilibili.com/login?gourl=https%3A%2F%2Fwww.bilibili.com")
                    }
                },
            )

            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(AppColors.card.copy(alpha = 0.94f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                BasicText(
                    status,
                    style = AppText.normal(12f).copy(color = AppColors.secondary),
                )
            }
        }
    }
}
