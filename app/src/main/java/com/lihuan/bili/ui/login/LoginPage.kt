package com.lihuan.bili.ui.login

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lihuan.bili.data.BiliApi
import com.lihuan.bili.data.Session
import com.lihuan.bili.ui.components.PageScaffold
import com.lihuan.bili.ui.components.RotatingLoader
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.delay

@Composable
fun LoginPage(onBack: () -> Unit) {
    var qrUrl by remember { mutableStateOf("") }
    var qrKey by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("正在获取二维码…") }
    var seed by remember { mutableIntStateOf(0) }
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var webMode by remember { mutableStateOf(false) }

    if (webMode) {
        WebLoginPage(onBack = onBack, onSuccess = onBack)
        return
    }

    LaunchedEffect(seed) {
        status = "正在获取二维码…"
        val code = runCatching { BiliApi.qrGenerate() }.getOrDefault(BiliApi.QrCode())
        qrUrl = code.url
        qrKey = code.key
        if (qrKey.isBlank()) {
            status = "二维码获取失败，请检查网络"
            return@LaunchedEffect
        }
        bitmap = runCatching { makeQr(code.url) }.getOrNull()
        status = "打开哔哩哔哩 App 扫描二维码"
        while (true) {
            delay(1600)
            val poll = runCatching { BiliApi.qrPoll(qrKey) }.getOrNull() ?: BiliApi.QrPollResult(code = -1)
            when (poll.code) {
                0 -> {
                    if (poll.verified) {
                        status = "登录成功"
                        delay(500)
                        onBack()
                    } else {
                        status = "登录信息校验失败，请重新扫码"
                        delay(1500)
                        seed++
                    }
                    return@LaunchedEffect
                }
                86090 -> status = "已扫码，请在手机上确认登录"
                86038 -> {
                    status = "二维码已过期，点击刷新"
                    bitmap = null
                    return@LaunchedEffect
                }
                86101 -> status = "等待扫码…"
                else -> {
                    status = poll.message.ifBlank { "登录状态校验失败，正在重试" }
                    delay(1200)
                }
            }
        }
    }

    PageScaffold(title = "扫码登录", onBack = onBack) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(24.dp))
            BasicText(
                "登录后可同步关注动态、收藏夹与观看进度",
                style = AppText.normal(13f).copy(color = AppColors.secondary, textAlign = TextAlign.Center),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(26.dp))

            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(26.dp))
                    .background(AppColors.card)
                    .padding(20.dp),
                contentAlignment = Alignment.Center,
            ) {
                val bmp = bitmap
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "登录二维码",
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        RotatingLoader(size = 26.dp)
                        Spacer(Modifier.height(12.dp))
                        BasicText(
                            "点击刷新二维码",
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(AppColors.accent.copy(alpha = 0.12f))
                                .clickable { seed++ }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            style = AppText.normal(12.5f, FontWeight.Medium).copy(color = AppColors.accent),
                        )
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
            TextStatus(status, qrKey.isNotBlank()) { seed++ }

            Spacer(Modifier.height(6.dp))
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(AppColors.accent.copy(alpha = 0.10f))
                    .clickable { webMode = true }
                    .padding(horizontal = 18.dp, vertical = 9.dp),
            ) {
                BasicText(
                    "扫码不通过？改用网页登录",
                    style = AppText.normal(12f, FontWeight.Medium).copy(color = AppColors.accent),
                )
            }
        }
    }
}

@Composable
private fun TextStatus(status: String, refreshable: Boolean, onRefresh: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        BasicText(
            status,
            style = AppText.normal(13f).copy(color = AppColors.secondary, textAlign = TextAlign.Center),
        )
    }
    if (refreshable) {
        Spacer(Modifier.height(10.dp))
        Box(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(AppColors.primary.copy(alpha = 0.05f))
                .clickable(onClick = onRefresh)
                .padding(horizontal = 18.dp, vertical = 8.dp),
        ) {
            BasicText("刷新二维码", style = AppText.normal(12f).copy(color = AppColors.secondary))
        }
    }
    Spacer(Modifier.height(18.dp))
    BasicText(
        "扫码即视为同意以只读方式同步你的公开账号信息",
        style = AppText.normal(11f).copy(color = AppColors.secondary.copy(alpha = 0.6f), textAlign = TextAlign.Center),
    )
}

private fun makeQr(text: String): Bitmap {
    val size = 640
    val hints = mapOf(EncodeHintType.MARGIN to 1, EncodeHintType.CHARACTER_SET to "UTF-8")
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
    val pixels = IntArray(size * size)
    for (y in 0 until size) {
        for (x in 0 until size) {
            pixels[y * size + x] = if (matrix.get(x, y)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
    }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
}
