package com.lihuan.bili.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lihuan.bili.data.VideoItem
import com.lihuan.bili.ui.components.AppIcon
import com.lihuan.bili.ui.components.FeedImage
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val monthFmt = SimpleDateFormat("yyyy 年 M 月", Locale.CHINA)

private fun watchedLabel(item: VideoItem): String {
    val whenText = if (item.pubDate > 0L) monthFmt.format(Date(item.pubDate * 1000L)) else "很久以前"
    val dur = item.durationSec
    val sec = item.views
    val where = when {
        dur <= 0 || sec <= 0L -> "刚开个头"
        sec >= dur * 0.95 -> "几乎看完了"
        sec >= dur -> "看完了"
        else -> "看到 ${(sec * 100 / dur).coerceIn(1L, 99L)}%"
    }
    return "$whenText · $where"
}

/**
 * 考古卡片：挖到的东西浮在底部，封面 + 标题 + 「什么时候看的、看到哪」，
 * 下面「换一条」「看这条」两个按钮。
 */
@Composable
fun ExcavateSheet(
    item: VideoItem?,
    loading: Boolean,
    onOpen: (VideoItem) -> Unit,
    onNext: () -> Unit,
    onDismiss: () -> Unit,
) {
    val slide = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        slide.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow))
    }

    fun close(after: () -> Unit = {}) {
        if (closing) return
        closing = true
        scope.launch {
            slide.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow))
            after()
            onDismiss()
        }
    }
    BackHandler { close() }

    Dialog(onDismissRequest = { close() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = (1f - slide.value) * 0.4f }
                    .background(Color.Black)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { close() },
            )
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 10.dp)
                    .graphicsLayer { translationY = slide.value * size.height }
                    .clip(RoundedCornerShape(24.dp))
                    .background(AppColors.card)
                    .padding(bottom = 14.dp),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 10.dp, top = 14.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        BasicText(
                            "考古",
                            style = AppText.title(16f).copy(
                                color = AppColors.primary,
                                fontWeight = AppText.weight(FontWeight.SemiBold),
                            ),
                        )
                        Spacer(Modifier.height(2.dp))
                        BasicText(
                            "从你的观看历史深处挖一条",
                            style = AppText.normal(11.5f).copy(color = AppColors.secondary.copy(alpha = 0.75f)),
                        )
                    }
                    Box(
                        Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .clickable { close() },
                        contentAlignment = Alignment.Center,
                    ) {
                        AppIcon(Icons.Rounded.Close, AppColors.secondary, 16.dp)
                    }
                }

                if (loading) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(150.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            "正在往回翻你的历史…",
                            style = AppText.normal(13f).copy(color = AppColors.secondary),
                        )
                    }
                } else if (item == null) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(120.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            "历史里翻不到更早的了，先去多看几条吧",
                            style = AppText.normal(13f).copy(color = AppColors.secondary),
                        )
                    }
                } else {
                    Column(Modifier.padding(horizontal = 14.dp).padding(top = 10.dp)) {
                        FeedImage(
                            item.cover,
                            Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                            RoundedCornerShape(14.dp),
                        )
                        Spacer(Modifier.height(10.dp))
                        BasicText(
                            item.title,
                            style = AppText.normal(14.5f).copy(
                                color = AppColors.primary,
                                fontWeight = AppText.weight(FontWeight.Medium),
                                lineHeight = 20.sp,
                            ),
                            maxLines = 2,
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BasicText(
                                item.upName,
                                style = AppText.normal(11.5f).copy(color = AppColors.secondary),
                                modifier = Modifier.weight(1f, fill = false),
                                maxLines = 1,
                            )
                            Spacer(Modifier.width(8.dp))
                            BasicText(
                                watchedLabel(item),
                                style = AppText.normal(11.5f).copy(color = AppColors.accent),
                                maxLines = 1,
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                Modifier
                                    .weight(1f)
                                    .height(40.dp)
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(AppColors.page)
                                    .clickable { onNext() },
                                contentAlignment = Alignment.Center,
                            ) {
                                BasicText(
                                    "换一条",
                                    style = AppText.normal(13.5f).copy(color = AppColors.primary),
                                )
                            }
                            Box(
                                Modifier
                                    .weight(1.4f)
                                    .height(40.dp)
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(AppColors.accent)
                                    .clickable { close { onOpen(item) } },
                                contentAlignment = Alignment.Center,
                            ) {
                                BasicText(
                                    "看这条",
                                    style = AppText.normal(13.5f).copy(
                                        color = Color.White,
                                        fontWeight = AppText.weight(FontWeight.Medium),
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
