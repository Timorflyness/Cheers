package com.lihuan.bili.ui.components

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
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Schedule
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import com.itos.coui.layout.Divider
import kotlinx.coroutines.launch

/** 长按视频封面弹出的悬浮操作卡：圆角卡片 + 卡片内可滚动，不贴底、不带系统白条。 */
@Composable
fun VideoLongPressSheet(
    upName: String,
    onAddWatchLater: () -> Unit,
    onCopyLink: () -> Unit = {},
    onPick: (String) -> Unit,
    /** 最下面那行「按关键词 / UP 主精细屏蔽…」：关掉这张卡，打开精细屏蔽面板 */
    onFineBlock: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val slide = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        slide.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow))
    }
    val screenH = LocalConfiguration.current.screenHeightDp.dp
    // 底部那行固定栏另算高度，滚动区收一点，整张卡不会顶到状态栏
    val maxCardHeight = screenH * 0.60f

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

    fun pick(key: String) {
        close { onPick(key) }
    }

    Dialog(
        onDismissRequest = { close() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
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
                    .background(AppColors.card),
            ) {
                Box(
                    Modifier
                        .padding(top = 8.dp)
                        .width(36.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(AppColors.divider)
                        .align(Alignment.CenterHorizontally),
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 12.dp, top = 10.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        "更多操作",
                        style = AppText.title(15f).copy(
                            color = AppColors.primary,
                            fontWeight = AppText.weight(FontWeight.SemiBold),
                        ),
                        modifier = Modifier.weight(1f),
                    )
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
                // 上面这截内容多了才滚；最下面那行「按关键词 / UP 主精细屏蔽…」固定在卡片底部，
                // 永远一眼可见，不用先上滑才露出来（22.90）
                Column(
                    Modifier
                        .heightIn(max = maxCardHeight)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 11.dp)
                        .padding(top = 8.dp, bottom = 10.dp),
                ) {
                    SectionCard {
                        ActionRow("添加至稍后再看") {
                            onAddWatchLater()
                            close()
                        }
                        Divider()
                        ActionRow("复制视频链接") {
                            onCopyLink()
                            close()
                        }
                    }
                    // 原来「反馈」和「我不想看」两节说的其实是同一件事，合并成一节：
                    // 四个质量原因收成一行小标签，省下的高度正好够末尾那行常驻
                    SectionLabel("我不想看", "点一下这类内容立刻少掉")
                    SectionCard {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Chip("恐怖血腥", false) { pick("gross") }
                            Chip("色情低俗", false) { pick("sexy") }
                            Chip("封面恶心", false) { pick("cover") }
                            Chip("标题党", false) { pick("clickbait") }
                        }
                        Divider()
                        ActionRow("UP主：${upName.ifBlank { "该UP主" }}") { pick("up") }
                        Divider()
                        ActionRow("频道：相关") { pick("channel") }
                        Divider()
                        ActionRow("此类内容过多") { pick("tooMany") }
                        Divider()
                        ActionRow("推荐过") { pick("again") }
                        Divider()
                        ActionRow("这个内容") { pick("this") }
                    }
                }
                Divider()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { close { onFineBlock() } }
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        "按关键词 / UP 主精细屏蔽…",
                        style = AppText.normal(13.5f).copy(
                            color = AppColors.primary,
                            fontWeight = AppText.weight(FontWeight.Medium),
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    BasicText(
                        "立即编辑",
                        style = AppText.normal(12f).copy(
                            color = AppColors.accent,
                            fontWeight = AppText.weight(FontWeight.Medium),
                        ),
                    )
                    Spacer(Modifier.width(2.dp))
                    Cheveron()
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(title: String, footer: String) {
    Column(Modifier.padding(start = 4.dp, top = 14.dp, bottom = 6.dp)) {
        BasicText(
            title,
            style = AppText.normal(12f).copy(color = AppColors.secondary, fontWeight = AppText.weight(FontWeight.Medium)),
        )
        Spacer(Modifier.height(1.dp))
        BasicText(
            footer,
            style = AppText.normal(10.5f).copy(color = AppColors.secondary.copy(alpha = 0.65f)),
        )
    }
}

@Composable
private fun SectionCard(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(AppColors.page),
    ) { content() }
}

@Composable
private fun ActionRow(title: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            title,
            style = AppText.normal(14f).copy(color = AppColors.primary),
            modifier = Modifier.weight(1f),
        )
        Cheveron()
    }
}

@Composable
private fun Cheveron() {
    AppIcon(
        androidx.compose.material.icons.Icons.Rounded.KeyboardArrowRight,        AppColors.secondary.copy(alpha = 0.55f),
        16.dp,
    )
}
