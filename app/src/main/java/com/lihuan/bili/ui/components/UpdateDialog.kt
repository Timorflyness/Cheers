package com.lihuan.bili.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.lihuan.bili.data.Update
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import kotlinx.coroutines.launch

/**
 * 发现新版本弹窗：应用内下载 APK，进度条展示，下载完成后拉起系统安装界面。
 */
@Composable
fun UpdateDialog(manifest: Update.Manifest?, onDismiss: () -> Unit) {
    val m = manifest ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }

    fun startDownload() {
        if (downloading) return
        downloading = true
        error = null
        scope.launch {
            val file = Update.download(context, m.url, m.versionName, m.md5) { progress = it }
            if (file == null) {
                downloading = false
                error = Update.lastError?.let { "下载失败：$it" } ?: "下载失败，请检查网络后重试"
                return@launch
            }
            Update.install(context, file)
            downloading = false
        }
    }

    Dialog(onDismissRequest = { if (!downloading) onDismiss() }) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(AppColors.card)
                .padding(horizontal = 18.dp, vertical = 16.dp),
        ) {
            BasicText(
                "发现新版本 ${m.versionName}",
                style = AppText.title(15f).copy(
                    color = AppColors.primary,
                    fontWeight = AppText.weight(FontWeight.SemiBold),
                ),
            )
            Spacer(Modifier.height(8.dp))
            BasicText(
                m.changelog.ifBlank { "修复问题并优化体验" },
                style = AppText.normal(12.5f).copy(color = AppColors.secondary),
            )
            error?.let {
                Spacer(Modifier.height(6.dp))
                BasicText(
                    it,
                    style = AppText.normal(12f).copy(color = Color(0xFFE5484D)),
                )
                Spacer(Modifier.height(8.dp))
                BasicText(
                    "应用内下不动？用浏览器打开安装包链接",
                    style = AppText.normal(12f).copy(color = AppColors.accent),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            runCatching {
                                val intent = android.content.Intent(
                                    android.content.Intent.ACTION_VIEW,
                                    android.net.Uri.parse(m.url),
                                ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                context.startActivity(intent)
                            }
                        }
                        .padding(vertical = 4.dp),
                )
            }
            Spacer(Modifier.height(18.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onDismiss() }
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                ) {
                    BasicText(
                        "下次更新",
                        style = AppText.normal(13.5f).copy(color = AppColors.secondary),
                    )
                }
                Box(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(AppColors.accent.copy(alpha = 0.12f))
                        .clickable { startDownload() }
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                ) {
                    BasicText(
                        if (downloading) "下载中 $progress%" else "马上更新",
                        style = AppText.normal(13.5f).copy(color = AppColors.accent),
                    )
                }
            }
        }
    }
}
