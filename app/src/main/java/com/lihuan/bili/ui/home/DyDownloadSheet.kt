package com.lihuan.bili.ui.home

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.lihuan.bili.data.DouyinApi
import com.lihuan.bili.data.DyDownload
import com.lihuan.bili.data.Settings
import com.lihuan.bili.ui.theme.AppText
import com.lihuan.bili.ui.theme.DyColors
import com.lihuan.bili.ui.theme.dyInk

/**
 * ★ 24.86：抖音「更多 → 下载」面板。
 * 一句说明 + 保存位置 + 一个下载按钮。文件夹走系统自带的「选择文件夹」，
 * 选过就记住（SAF 持久授权），下完的文件直接躺在那个文件夹里；没选过进相册 Movies/Cheers。
 */
@Composable
internal fun DyDownloadSheet(post: DouyinApi.Post, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var tree by remember { mutableStateOf(Settings.dyDlTree) }
    val prog = DyDownload.progress[post.id]
    val running = DyDownload.running(post.id)
    // ★ 24.87：下完的留个状态，按钮上写「已完成」，不让它又变回「开始下载」
    val savedPath = DyDownload.done[post.id]

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        Settings.dyDlTree = uri.toString()
        runCatching { Settings.persistAll() }
        tree = uri.toString()
    }
    val notiPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    val where = remember(tree) {
        if (tree.isBlank()) {
            "相册 / Movies / Cheers"
        } else {
            runCatching {
                DocumentsContract.getTreeDocumentId(Uri.parse(tree)).substringAfterLast(':')
            }.getOrDefault("已选择的文件夹").ifBlank { "已选择的文件夹" }
        }
    }

    fun start() {
        // 状态栏进度要靠通知，Android 13 以后得单独要一下权限
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            runCatching { notiPerm.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }
        val urls = buildList {
            if (post.play.isNotBlank()) add(post.play)
            addAll(post.playList)
            addAll(post.qualities.map { it.second })
        }
        DyDownload.start(ctx, post, urls)
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().background(Color(0x66000000)).clickable(onClick = onClose))
            Column(
                Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                    .background(DyColors.page)
                    .padding(top = 18.dp, bottom = 26.dp),
            ) {
                BasicText(
                    "下载视频",
                    style = AppText.title(14.5f).copy(color = dyInk(0.95f)),
                    modifier = Modifier.padding(horizontal = 18.dp),
                )
                Spacer(Modifier.height(4.dp))
                BasicText(
                    post.title.take(40).ifBlank { "抖音视频" },
                    style = AppText.normal(11.5f).copy(color = dyInk(0.54f)),
                    maxLines = 2,
                    modifier = Modifier.padding(horizontal = 18.dp),
                )
                Spacer(Modifier.height(16.dp))

                // 保存位置
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        BasicText(
                            "保存到",
                            style = AppText.normal(11.5f).copy(color = dyInk(0.50f)),
                        )
                        Spacer(Modifier.height(3.dp))
                        BasicText(
                            where,
                            style = AppText.normal(13f).copy(color = dyInk(0.90f)),
                            maxLines = 1,
                        )
                    }
                    BasicText(
                        "更换",
                        style = AppText.normal(12.5f).copy(color = Color(0xFF4C9BFF)),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color(0x1A4C9BFF))
                            .clickable { runCatching { picker.launch(null) } }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
                Spacer(Modifier.height(18.dp))

                val pct = ((prog ?: 0f) * 100f).toInt()
                val label = when {
                    running && (prog ?: -1f) < 0f -> "正在解析地址…"
                    running -> "下载中 $pct% · 点一下取消"
                    savedPath != null -> "已完成"
                    else -> "开始下载"
                }
                val bg = when {
                    !running && savedPath != null -> Color(0xFF2E7D46)
                    running -> Color(0xFF3A3C42)
                    else -> Color(0xFFFE2C55)
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(bg)
                        .clickable {
                            when {
                                running -> DyDownload.cancel(ctx, post.id)
                                savedPath != null -> onClose()
                                else -> start()
                            }
                        }
                        .padding(vertical = 13.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        label,
                        style = AppText.title(13.5f).copy(color = Color.White),
                    )
                }
                Spacer(Modifier.height(10.dp))
                if (savedPath != null) {
                    // 存到哪儿了写清楚，用户可以直接去相册/文件夹里找
                    BasicText(
                        "已保存：" + savedPath.substringAfterLast('/').ifBlank { savedPath },
                        style = AppText.normal(11f).copy(color = Color(0xFF2E7D46)),
                        maxLines = 2,
                        modifier = Modifier.padding(horizontal = 18.dp),
                    )
                } else {
                    BasicText(
                        "6 线程并发下载，进度会显示在状态栏；下完可以直接在相册里看到",
                        style = AppText.normal(11f).copy(color = dyInk(0.42f)),
                        modifier = Modifier.padding(horizontal = 18.dp),
                    )
                }
            }
        }
    }
}