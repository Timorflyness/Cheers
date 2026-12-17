package com.lihuan.bili.ui.video

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lihuan.bili.ui.components.Haptics
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import java.io.File

/**
 * 分享图预览：视频详情页那套（白卡片 + 大图 + 复制文案 / 分享图片）。
 * 动态卡和竖屏 feed 都用它，别再各写一份。
 */
@Composable
fun ShareCardPreview(
    file: File,
    bvid: String,
    title: String,
    upName: String,
    onDismiss: () -> Unit,
    linkUrl: String = "",
    tip: String = "带封面和二维码",
) {
    val context = LocalContext.current
    val shot = remember(file) {
        runCatching { android.graphics.BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(AppColors.card)
                .padding(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    "分享图",
                    style = AppText.title(14f).copy(
                        color = AppColors.primary,
                        fontWeight = AppText.weight(FontWeight.SemiBold),
                    ),
                )
                Spacer(Modifier.width(8.dp))
                BasicText(
                    tip,
                    style = AppText.normal(11f).copy(color = AppColors.secondary),
                )
            }
            Spacer(Modifier.height(10.dp))
            if (shot != null) {
                Image(
                    bitmap = shot.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp)),
                    contentScale = ContentScale.FillWidth,
                )
            } else {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(AppColors.secondary.copy(alpha = 0.10f)),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        "图片生成失败",
                        style = AppText.normal(12f).copy(color = AppColors.secondary),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(50))
                        .background(AppColors.secondary.copy(alpha = 0.12f))
                        .clickable {
                            Haptics.tap()
                            val text = ShareCard.captionOf(
                                title,
                                upName,
                                linkUrl.ifBlank { ShareCard.link(bvid) },
                            )
                            runCatching {
                                val cm = context.getSystemService(
                                    android.content.Context.CLIPBOARD_SERVICE
                                ) as android.content.ClipboardManager
                                cm.setPrimaryClip(
                                    android.content.ClipData.newPlainText("视频链接", text),
                                )
                            }
                            Toast.makeText(context, "文案和链接已复制", Toast.LENGTH_SHORT).show()
                            onDismiss()
                        }
                        .padding(vertical = 11.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        "复制文案",
                        style = AppText.title(12.5f).copy(color = AppColors.primary),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(50))
                        .background(AppColors.accent)
                        .clickable {
                            Haptics.tap()
                            ShareCard.share(context, file, bvid, title, upName, linkUrl)
                            onDismiss()
                        }
                        .padding(vertical = 11.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        "分享图片",
                        style = AppText.title(12.5f).copy(color = Color.White),
                    )
                }
            }
        }
    }
}
