package com.lihuan.bili.ui.scan

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.lihuan.bili.data.ScanAuth
import com.lihuan.bili.data.ScanAuthException
import com.lihuan.bili.data.Session
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

private val ScanPink = Color(0xFFFB7299)
private val ScanInk = Color(0xFFF5F6F8)
private val ScanSub = Color(0xFFA9ADB8)

@Composable
fun WebScanPage(onClose: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val sessionVer = Session.stateVersion
    val loggedIn = remember(sessionVer) { Session.isLogin }
    var activated by remember { mutableStateOf(ScanAuth.hasToken()) }
    BackHandler { onClose() }

    // 扫码页是深色界面，临时把状态栏图标调成白色，退出后还原
    DisposableEffect(Unit) {
        val window = context.findActivity()?.window
        val controller = window?.let {
            WindowInsetsControllerCompat(it, view)
        }
        val previous = controller?.isAppearanceLightStatusBars
        controller?.isAppearanceLightStatusBars = false
        onDispose {
            if (previous != null) controller?.isAppearanceLightStatusBars = previous
        }
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF0B0B0E))) {
        when {
            !loggedIn -> SimpleMessagePanel(
                title = "请先登录 B 站账号",
                message = "扫一扫需要用当前登录账号替电脑端确认登录，请先返回登录 Cheers。",
                buttonText = "返回设置",
                onClick = onClose,
                onClose = onClose,
            )
            !activated -> ActivationPanel(
                onActivated = { activated = true },
                onClose = onClose,
            )
            else -> ScannerPanel(
                onClose = onClose,
                onNeedActivate = { activated = false },
            )
        }
    }
}

@Composable
private fun SimpleMessagePanel(
    title: String,
    message: String,
    buttonText: String,
    onClick: () -> Unit,
    onClose: () -> Unit,
    secondaryText: String? = null,
    onSecondary: (() -> Unit)? = null,
) {
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        ScanTopBar("扫一扫", onClose)
        Column(
            Modifier.weight(1f).padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            BasicText(
                title,
                style = scanStyle(19f, FontWeight.SemiBold, ScanInk),
            )
            Spacer(Modifier.height(12.dp))
            BasicText(
                message,
                style = scanStyle(13f, FontWeight.Normal, ScanSub, 20f),
            )
            Spacer(Modifier.height(24.dp))
            ScanButton(buttonText, onClick)
            if (secondaryText != null && onSecondary != null) {
                Spacer(Modifier.height(10.dp))
                ScanTextButton(secondaryText, onSecondary)
            }
        }
    }
}

@Composable
private fun ScanTopBar(title: String, onClose: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(Color(0x66000000))
                .clickable { onClose() },
            contentAlignment = Alignment.Center,
        ) {
            BasicText("←", style = scanStyle(19f, FontWeight.Medium, Color.White))
        }
        Spacer(Modifier.width(10.dp))
        BasicText(title, style = scanStyle(17f, FontWeight.SemiBold, Color.White))
    }
}

@Composable
private fun ActivationPanel(onActivated: () -> Unit, onClose: () -> Unit) {
    var genTick by remember { mutableIntStateOf(0) }
    var qr by remember { mutableStateOf<ScanAuth.ActivationQr?>(null) }
    var status by remember { mutableStateOf("正在生成激活二维码…") }
    var needRegen by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(genTick) {
        qr = null
        needRegen = false
        loading = true
        status = "正在生成激活二维码…"
        val activation = try {
            ScanAuth.generateActivationQr()
        } catch (e: Exception) {
            loading = false
            needRegen = true
            status = e.message ?: "生成激活二维码失败，请重试"
            return@LaunchedEffect
        }
        qr = activation
        loading = false
        status = "请用 B 站官方 App 扫码并确认授权"
        var failures = 0
        while (true) {
            delay(1800)
            val poll = try {
                ScanAuth.pollActivation(activation.authCode)
            } catch (e: Exception) {
                failures++
                if (failures >= 3) {
                    needRegen = true
                    status = e.message ?: "网络异常，请重新生成二维码"
                    return@LaunchedEffect
                }
                delay(700)
                continue
            }
            failures = 0
            when (poll.code) {
                0 -> {
                    try {
                        ScanAuth.activateWithPoll(poll)
                        onActivated()
                    } catch (e: Exception) {
                        needRegen = true
                        status = e.message ?: "授权失败，请重新扫码"
                    }
                    return@LaunchedEffect
                }
                86039 -> status = "等待官方 App 确认授权…"
                86090 -> status = "已扫码，请在官方 App 点击确认"
                86038 -> {
                    needRegen = true
                    status = "激活二维码已过期，请重新生成"
                    return@LaunchedEffect
                }
                else -> if (poll.message.isNotBlank()) status = poll.message
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF0D0D11))
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        ScanTopBar("扫一扫", onClose)
        Column(
            Modifier
                .weight(1f)
                .padding(horizontal = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            BasicText(
                "首次使用 · 激活扫一扫",
                style = scanStyle(20f, FontWeight.SemiBold, ScanInk),
            )
            Spacer(Modifier.height(10.dp))
            BasicText(
                "用 B 站官方 App 扫一次下面的二维码并确认授权。授权只用于替电脑网页确认登录，之后换电脑也不用官方 App 再扫。",
                style = scanStyle(12.5f, FontWeight.Normal, ScanSub, 19f),
            )
            Spacer(Modifier.height(22.dp))
            Box(
                Modifier
                    .size(248.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color.White)
                    .padding(12.dp),
                contentAlignment = Alignment.Center,
            ) {
                val bitmap = remember(qr?.url) {
                    qr?.url?.let { runCatching { makeQrBitmap(it, 600) }.getOrNull() }
                }
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "B 站官方 App 激活二维码",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit,
                    )
                } else {
                    BasicText(
                        if (loading) "生成中…" else "二维码不可用",
                        style = scanStyle(13f, FontWeight.Normal, Color(0xFF666A73)),
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            BasicText(
                status,
                style = scanStyle(12.5f, FontWeight.Normal, ScanSub, 19f),
            )
            if (needRegen) {
                Spacer(Modifier.height(16.dp))
                ScanButton("重新生成二维码", onClick = { genTick++ })
            }
        }
    }
}

@Composable
private fun ScannerPanel(onClose: () -> Unit, onNeedActivate: () -> Unit) {
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { ok -> granted = ok }
    var askedOnce by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!granted && !askedOnce) {
            askedOnce = true
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    if (!granted) {
        SimpleMessagePanel(
            title = "需要相机权限",
            message = "扫一扫需要使用相机识别电脑网页上的 B 站登录二维码，不会保存或上传相机画面。",
            buttonText = "授权相机",
            onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
            onClose = onClose,
            secondaryText = "返回设置",
            onSecondary = onClose,
        )
        return
    }

    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("对准电脑网页上的 B 站登录二维码") }
    var prepared by remember { mutableStateOf<ScanAuth.PreparedWebQr?>(null) }
    var confirming by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var invalidHint by remember { mutableStateOf<String?>(null) }
    var lastInvalidAt by remember { mutableLongStateOf(0L) }

    fun resetScan() {
        busy = false
        status = "对准电脑网页上的 B 站登录二维码"
        prepared = null
        confirming = false
        done = false
        error = null
        invalidHint = null
    }

    fun handleDecoded(raw: String) {
        if (busy || done) return
        val key = ScanAuth.parseWebQrKey(raw)
        if (key == null) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastInvalidAt > 2200L) {
                lastInvalidAt = now
                invalidHint = "这不是 B 站电脑网页登录二维码"
            }
            return
        }
        invalidHint = null
        busy = true
        error = null
        prepared = null
        status = "正在验证二维码…"
        scope.launch {
            try {
                val p = ScanAuth.prepareWebQr(key)
                prepared = p
                status = "已识别，请确认替电脑端登录"
            } catch (e: ScanAuthException) {
                if (e.needActivate) {
                    onNeedActivate()
                } else {
                    error = e.message ?: "二维码校验失败，请刷新电脑二维码后重试"
                    busy = false
                }
            } catch (_: Exception) {
                error = "网络异常，请检查网络后重新扫描"
                busy = false
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        CameraPreview(
            scanning = !busy && !done,
            onDecoded = { handleDecoded(it) },
        )
        ScannerGuide()

        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            ScanTopBar("扫一扫", onClose)
            Spacer(Modifier.weight(1f))

            when {
                done -> BottomCard {
                    BasicText(
                        "已确认登录",
                        style = scanStyle(18f, FontWeight.SemiBold, ScanInk),
                    )
                    Spacer(Modifier.height(6.dp))
                    BasicText(
                        "电脑端马上就会进入登录状态，可以关掉扫码页了。",
                        style = scanStyle(12.5f, FontWeight.Normal, ScanSub, 19f),
                    )
                    Spacer(Modifier.height(14.dp))
                    ScanButton("完成", onClose)
                }
                prepared != null -> {
                    val p = prepared!!
                    BottomCard {
                        BasicText(
                            "替电脑端确认登录",
                            style = scanStyle(17f, FontWeight.SemiBold, ScanInk),
                        )
                        Spacer(Modifier.height(8.dp))
                        BasicText(
                            "账号：${p.accountName}",
                            style = scanStyle(13f, FontWeight.Medium, ScanInk),
                        )
                        if (p.location.isNotBlank() || p.locationDiffers) {
                            Spacer(Modifier.height(4.dp))
                            val loc = p.location.takeIf { it.isNotBlank() }?.let { "扫码位置：$it" }.orEmpty()
                            BasicText(
                                listOf(loc, if (p.locationDiffers) "检测到异地扫码，确认前请留意" else "")
                                    .filter { it.isNotBlank() }.joinToString(" · "),
                                style = scanStyle(12f, FontWeight.Normal, if (p.locationDiffers) Color(0xFFFFC24B) else ScanSub, 18f),
                            )
                        }
                        if (p.transient) {
                            Spacer(Modifier.height(4.dp))
                            BasicText(
                                "本次为短期登录，电脑端一段时间后会自动退出。",
                                style = scanStyle(12f, FontWeight.Normal, ScanSub, 18f),
                            )
                        }
                        if (error != null) {
                            Spacer(Modifier.height(8.dp))
                            BasicText(
                                error!!,
                                style = scanStyle(12f, FontWeight.Normal, Color(0xFFFF6B6B), 18f),
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            ScanButton(
                                text = if (confirming) "正在确认…" else "确认登录",
                                onClick = {
                                    if (confirming) return@ScanButton
                                    confirming = true
                                    error = null
                                    scope.launch {
                                        try {
                                            ScanAuth.confirmWebQr(p)
                                            done = true
                                            confirming = false
                                            prepared = null
                                            delay(1600)
                                            if (!done) return@launch
                                            onClose()
                                        } catch (e: ScanAuthException) {
                                            confirming = false
                                            if (e.needActivate) {
                                                onNeedActivate()
                                            } else {
                                                error = e.message ?: "确认失败，请刷新电脑二维码后重试"
                                            }
                                        } catch (_: Exception) {
                                            confirming = false
                                            error = "网络异常，未能确认授权结果，请查看电脑端是否已登录"
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                            ScanButton(
                                text = "重新扫描",
                                onClick = {
                                    if (!confirming) resetScan()
                                },
                                modifier = Modifier.weight(0.72f),
                                filled = false,
                            )
                        }
                    }
                }
                busy -> BottomCard {
                    BasicText(
                        status,
                        style = scanStyle(14f, FontWeight.Medium, ScanInk),
                    )
                    Spacer(Modifier.height(8.dp))
                    BasicText(
                        "请稍候，不要移开电脑上的二维码。",
                        style = scanStyle(12f, FontWeight.Normal, ScanSub, 18f),
                    )
                }
                error != null -> BottomCard {
                    BasicText(
                        error!!,
                        style = scanStyle(13.5f, FontWeight.Medium, Color(0xFFFF6B6B), 20f),
                    )
                    Spacer(Modifier.height(14.dp))
                    ScanButton("重新扫描", { resetScan() })
                }
                else -> BottomCard {
                    BasicText(
                        invalidHint ?: status,
                        style = scanStyle(
                            14f,
                            FontWeight.Medium,
                            if (invalidHint != null) Color(0xFFFFC24B) else ScanInk,
                        ),
                    )
                    Spacer(Modifier.height(6.dp))
                    BasicText(
                        "在电脑浏览器打开 B 站登录页，手机对准页面上的二维码即可。",
                        style = scanStyle(12f, FontWeight.Normal, ScanSub, 18f),
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}

@Composable
private fun BottomCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xE61A1B20))
            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(20.dp))
            .padding(horizontal = 18.dp, vertical = 16.dp),
        content = content,
    )
}

@Composable
private fun ScannerGuide() {
    val density = LocalDensity.current
    val framePx = with(density) { 248.dp.toPx() }
    val cornerPx = with(density) { 26.dp.toPx() }
    val strokePx = with(density) { 4.dp.toPx() }
    val topOffsetPx = with(density) { 40.dp.toPx() }
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val left = (w - framePx) / 2f
        val top = ((h - framePx) / 2f - topOffsetPx).coerceAtLeast(70.dp.toPx())
        val right = left + framePx
        val bottom = top + framePx
        val scrim = Color.Black.copy(alpha = 0.36f)
        drawRect(scrim, Offset(0f, 0f), Size(w, top))
        drawRect(scrim, Offset(0f, bottom), Size(w, (h - bottom).coerceAtLeast(0f)))
        drawRect(scrim, Offset(0f, top), Size(left.coerceAtLeast(0f), framePx))
        drawRect(scrim, Offset(right, top), Size((w - right).coerceAtLeast(0f), framePx))
        val c = ScanPink
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) {
            drawLine(c, Offset(x1, y1), Offset(x2, y2), strokeWidth = strokePx, cap = StrokeCap.Round)
        }
        line(left, top + cornerPx, left, top)
        line(left, top, left + cornerPx, top)
        line(right - cornerPx, top, right, top)
        line(right, top, right, top + cornerPx)
        line(left, bottom - cornerPx, left, bottom)
        line(left, bottom, left + cornerPx, bottom)
        line(right - cornerPx, bottom, right, bottom)
        line(right, bottom, right, bottom - cornerPx)
    }
}

@Composable
private fun CameraPreview(scanning: Boolean, onDecoded: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(context).apply {
            // TextureView 模式不会溢出到周围界面，也方便叠加 Compose 画层
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }
    val scanningNow = rememberUpdatedState(scanning)
    val decodeNow = rememberUpdatedState(onDecoded)
    var cameraError by remember { mutableStateOf<String?>(null) }

    DisposableEffect(lifecycleOwner, previewView) {
        val executor = Executors.newSingleThreadExecutor()
        val active = AtomicBoolean(true)
        val mainExecutor = ContextCompat.getMainExecutor(context)
        val future = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        var preview: Preview? = null
        var analysis: ImageAnalysis? = null

        val listener = Runnable {
            if (!active.get()) return@Runnable
            try {
                val p = future.get()
                val selector = when {
                    p.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> CameraSelector.DEFAULT_BACK_CAMERA
                    p.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> CameraSelector.DEFAULT_FRONT_CAMERA
                    else -> null
                }
                if (selector == null) {
                    cameraError = "没有找到可用的摄像头"
                    return@Runnable
                }
                val pv = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                val ia = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                var lastAnalyzedAt = 0L
                var lastDeliveredAt = 0L
                ia.setAnalyzer(executor) { image ->
                    try {
                        val now = SystemClock.elapsedRealtime()
                        if (active.get() && scanningNow.value &&
                            now - lastAnalyzedAt >= 160L && now - lastDeliveredAt >= 700L
                        ) {
                            lastAnalyzedAt = now
                            val bytes = image.toLuminanceBytes()
                            if (bytes != null) {
                                val code = decodeQrLuminance(
                                    bytes, image.width, image.height, image.imageInfo.rotationDegrees,
                                )
                                if (code != null && active.get() && scanningNow.value) {
                                    lastDeliveredAt = now
                                    mainExecutor.execute {
                                        if (active.get() && scanningNow.value) decodeNow.value(code)
                                    }
                                }
                            }
                        }
                    } catch (_: Exception) {
                        // 坏帧直接丢弃，不能漏 close 导致 CameraX 卡住
                    } finally {
                        image.close()
                    }
                }
                p.bindToLifecycle(lifecycleOwner, selector, pv, ia)
                provider = p
                preview = pv
                analysis = ia
                cameraError = null
            } catch (e: Exception) {
                cameraError = "无法启动相机：${e.message ?: "未知错误"}"
            }
        }
        future.addListener(listener, mainExecutor)
        onDispose {
            active.set(false)
            analysis?.clearAnalyzer()
            runCatching { provider?.unbind(preview, analysis) }
            executor.shutdown()
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { previewView },
            modifier = Modifier.fillMaxSize(),
        )
        if (cameraError != null) {
            BasicText(
                cameraError!!,
                style = scanStyle(13f, FontWeight.Medium, Color.White),
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 30.dp),
            )
        }
    }
}

@Composable
private fun ScanButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    filled: Boolean = true,
) {
    Box(
        modifier
            .clip(CircleShape)
            .background(if (filled) ScanPink else Color.White.copy(alpha = 0.12f))
            .clickable { onClick() }
            .padding(horizontal = 18.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text,
            style = scanStyle(
                14f,
                FontWeight.SemiBold,
                if (filled) Color.White else ScanInk,
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun ScanTextButton(text: String, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(CircleShape)
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        BasicText(text, style = scanStyle(13f, FontWeight.Medium, ScanPink))
    }
}

private fun scanStyle(
    size: Float,
    weight: FontWeight,
    color: Color,
    lineHeight: Float = size * 1.35f,
) = androidx.compose.ui.text.TextStyle(
    fontSize = size.sp,
    fontWeight = weight,
    color = color,
    lineHeight = lineHeight.sp,
    textAlign = TextAlign.Center,
)

private fun makeQrBitmap(text: String, size: Int): Bitmap {
    val hints = mapOf(
        EncodeHintType.CHARACTER_SET to "UTF-8",
        EncodeHintType.MARGIN to 1,
        EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
    )
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
    val pixels = IntArray(size * size)
    for (y in 0 until size) {
        val offset = y * size
        for (x in 0 until size) {
            pixels[offset + x] = if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
        }
    }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
}

private fun decodeQrLuminance(
    bytes: ByteArray,
    width: Int,
    height: Int,
    rotation: Int,
): String? {
    val frame = rotateLuminance(bytes, width, height, rotation) ?: return null
    val source = PlanarYUVLuminanceSource(
        frame.bytes, frame.width, frame.height, 0, 0, frame.width, frame.height, false,
    )
    val hints = mapOf(
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.TRY_HARDER to true,
    )
    return try {
        MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(source)), hints).text
    } catch (_: ReaderException) {
        try {
            MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(source.invert())), hints).text
        } catch (_: ReaderException) {
            null
        }
    }
}

private data class LumaFrame(val bytes: ByteArray, val width: Int, val height: Int)

private fun rotateLuminance(
    bytes: ByteArray,
    width: Int,
    height: Int,
    rotation: Int,
): LumaFrame? {
    if (width <= 0 || height <= 0 || width.toLong() * height > bytes.size) return null
    if (rotation !in listOf(0, 90, 180, 270)) return null
    if (rotation == 0) return LumaFrame(bytes, width, height)
    val rotatedWidth = if (rotation == 180) width else height
    val rotatedHeight = if (rotation == 180) height else width
    val output = ByteArray(width * height)
    for (y in 0 until height) {
        for (x in 0 until width) {
            val index = when (rotation) {
                90 -> x * rotatedWidth + (height - 1 - y)
                180 -> (height - 1 - y) * width + (width - 1 - x)
                else -> (width - 1 - x) * rotatedWidth + y
            }
            output[index] = bytes[y * width + x]
        }
    }
    return LumaFrame(output, rotatedWidth, rotatedHeight)
}

private fun ImageProxy.toLuminanceBytes(): ByteArray? {
    val yPlane = planes.getOrNull(0) ?: return null
    val output = ByteArray(width * height)
    val yBuffer = yPlane.buffer.duplicate()
    val start = yBuffer.position()
    for (row in 0 until height) {
        for (col in 0 until width) {
            val index = start + row * yPlane.rowStride + col * yPlane.pixelStride
            if (index >= yBuffer.limit()) return null
            output[row * width + col] = yBuffer.get(index)
        }
    }
    return output
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
