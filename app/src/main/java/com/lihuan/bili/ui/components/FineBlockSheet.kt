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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lihuan.bili.data.BlockRules
import com.lihuan.bili.data.FeedHide
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import com.itos.coui.layout.Divider
import kotlinx.coroutines.launch

/**
 * 精细屏蔽面板（22.89）：从「更多操作」弹窗底部那行「按关键词 / UP 主精细屏蔽…」进来。
 *
 * 一屏把能给的都摆出来：点选标题里的词、手动输入、选匹配方式、选生效范围、一键拉黑 UP。
 * 点「立即生效」就是往本地屏蔽词表里追加几条规则，首页立刻重算，不重启。
 */
@Composable
fun FineBlockSheet(
    title: String,
    upName: String,
    upMid: Long,
    onDismiss: () -> Unit,
    onApplied: (Int) -> Unit,
) {
    val slide = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        slide.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow))
    }
    val screenH = LocalConfiguration.current.screenHeightDp.dp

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

    val suggestions = remember(title) { suggestWords(title) }
    val picked = remember { mutableStateListOf<String>() }
    var input by remember { mutableStateOf("") }
    // 0=包含即屏蔽 1=精准匹配 2=同时包含
    var mode by remember { mutableIntStateOf(0) }
    // 生效范围：标题/评论/弹幕各一位，跟 BlockRules 的掩码对齐
    var scopes by remember { mutableIntStateOf(BlockRules.SCOPE_ALL) }
    var upBlocked by remember { mutableStateOf(upMid > 0L && upMid in FeedHide.upIds()) }
    var tip by remember { mutableStateOf("") }

    val scopeAll = scopes == BlockRules.SCOPE_ALL
    val canApply = picked.isNotEmpty() || input.isNotBlank()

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
                    .imePadding()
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
                        "精细屏蔽",
                        style = AppText.title(15f).copy(
                            color = AppColors.primary,
                            fontWeight = AppText.weight(FontWeight.SemiBold),
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    BasicText(
                        "已有 ${BlockRules.wordCount()} 条",
                        style = AppText.normal(11f).copy(color = AppColors.secondary.copy(alpha = 0.7f)),
                    )
                    Spacer(Modifier.width(6.dp))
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
                Column(
                    Modifier
                        .heightIn(max = screenH * 0.72f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp)
                        .padding(top = 6.dp, bottom = 14.dp),
                ) {
                    if (title.isNotBlank()) {
                        BasicText(
                            "“${title.trim()}”",
                            style = AppText.normal(12.5f).copy(
                                color = AppColors.secondary,
                            ).copy(lineHeight = AppText.normal(18f).lineHeight),
                            maxLines = 2,
                            modifier = Modifier.padding(bottom = 10.dp),
                        )
                    }

                    if (suggestions.isNotEmpty()) {
                        GroupLabel("点选屏蔽关键词")
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(bottom = 12.dp),
                        ) {
                            suggestions.forEach { w ->
                                Chip(
                                    text = w,
                                    selected = w in picked,
                                    onClick = { if (w in picked) picked.remove(w) else picked.add(w) },
                                )
                            }
                        }
                    }

                    GroupLabel("输入屏蔽词")
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 74.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(AppColors.page)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        if (input.isBlank()) {
                            BasicText(
                                "一行一条；支持 =精准词、词1+词2、regex:正则",
                                style = AppText.normal(12f).copy(color = AppColors.secondary.copy(alpha = 0.6f)),
                            )
                        }
                        BasicTextField(
                            value = input,
                            onValueChange = {
                                input = it
                                tip = ""
                            },
                            textStyle = TextStyle(
                                color = AppColors.primary,
                                fontSize = AppText.normal(13.5f).fontSize,
                                lineHeight = AppText.normal(20f).lineHeight,
                            ),
                            cursorBrush = SolidColor(AppColors.accent),
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                imeAction = ImeAction.Default,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    GroupLabel("匹配方式")
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(bottom = 12.dp),
                    ) {
                        Chip("包含即屏蔽", mode == 0) { mode = 0 }
                        Chip("精准匹配", mode == 1) { mode = 1 }
                        Chip("同时包含", mode == 2) { mode = 2 }
                    }

                    GroupLabel(if (scopeAll) "屏蔽词生效范围 · 全部" else "屏蔽词生效范围")
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(bottom = 4.dp),
                    ) {
                        Chip("视频标题", scopes and BlockRules.SCOPE_TITLE != 0) {
                            scopes = scopes xor BlockRules.SCOPE_TITLE
                        }
                        Chip("评论正文", scopes and BlockRules.SCOPE_COMMENT != 0) {
                            scopes = scopes xor BlockRules.SCOPE_COMMENT
                        }
                        Chip("弹幕内容", scopes and BlockRules.SCOPE_DANMAKU != 0) {
                            scopes = scopes xor BlockRules.SCOPE_DANMAKU
                        }
                    }
                    if (scopes == 0) {
                        BasicText(
                            "至少留一个范围，否则规则不起作用",
                            style = AppText.normal(11f).copy(color = AppColors.accent),
                            modifier = Modifier.padding(top = 2.dp, start = 2.dp),
                        )
                    }

                    GroupLabel("快捷屏蔽")
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(bottom = 12.dp),
                    ) {
                        Chip(
                            if (upBlocked) "已拉黑 ${upName.ifBlank { "该UP主" }}" else "拉黑 ${upName.ifBlank { "该UP主" }}",
                            upBlocked,
                        ) {
                            if (!upBlocked && upMid > 0L) {
                                FeedHide.hideUp(upMid)
                                upBlocked = true
                                tip = "已拉黑该 UP 主，这个 UP 的内容不再出现"
                            }
                        }
                    }

                    if (tip.isNotBlank()) {
                        BasicText(
                            tip,
                            style = AppText.normal(11f).copy(color = AppColors.secondary),
                            modifier = Modifier.padding(bottom = 6.dp),
                        )
                    }
                }

                Divider()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    BasicText(
                        "取消",
                        style = AppText.normal(13.5f).copy(color = AppColors.secondary),
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { close() }
                            .padding(vertical = 10.dp),
                    )
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (canApply && scopes != 0) AppColors.accent else AppColors.page)
                            .clickable(enabled = canApply && scopes != 0) {
                                val lines = buildRules(picked, input, mode, scopes)
                                if (lines.isEmpty()) return@clickable
                                val added = BlockRules.addRules(lines)
                                close { onApplied(added) }
                            }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            "立即生效",
                            style = AppText.normal(13.5f).copy(
                                color = if (canApply && scopes != 0) Color.White else AppColors.secondary.copy(alpha = 0.55f),
                                fontWeight = AppText.weight(FontWeight.Medium),
                            ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupLabel(text: String) {
    BasicText(
        text,
        style = AppText.normal(12f).copy(color = AppColors.secondary),
        modifier = Modifier.padding(start = 2.dp, bottom = 7.dp, top = 4.dp),
    )
}

/** 从标题里挑几个能当屏蔽词的片段（去掉引号、括号、标点，按长度取前三个） */
private fun suggestWords(title: String): List<String> {
    val t = title.trim()
    if (t.isEmpty()) return emptyList()
    val sep = Regex("[\\s#【】\\[\\]（）()《》〈〉“”\"'‘’|｜/\\\\、,，。.!！?？:：;；~～·…\\-—]+")
    val words = LinkedHashSet<String>()
    t.split(sep)
        .map { it.trim() }
        .filter { it.length in 1..12 }
        .sortedByDescending { it.length }
        .forEach { if (words.size < 3) words.add(it) }
    return words.toList()
}

/**
 * 把「点选的词 + 手输的词」按匹配方式和生效范围拼成真正的规则行。
 * 手输的如果自己带了语法（=、+、regex:、/xx/），就按原文保留，只补范围前缀。
 */
private fun buildRules(picked: List<String>, input: String, mode: Int, scopes: Int): List<String> {
    val out = ArrayList<String>()
    fun add(word: String) {
        val w = word.trim()
        if (w.isEmpty()) return
        val line = maskPrefix(scopes) + ruleBody(w, mode)
        if (out.none { it.equals(line, ignoreCase = true) }) out.add(line)
    }
    picked.forEach { add(it) }
    input.split('\n').forEach { add(it) }
    return out
}

private fun ruleBody(word: String, mode: Int): String {
    val hasSyntax = word.startsWith("=") ||
        word.startsWith("regex:", ignoreCase = true) ||
        (word.length > 2 && word.startsWith("/") && word.endsWith("/")) ||
        word.contains("+")
    if (hasSyntax) return word
    return when (mode) {
        1 -> "=$word"
        2 -> {
            val parts = word.split(Regex("[\\s，,]+")).filter { it.isNotBlank() }
            if (parts.size >= 2) parts.joinToString("+") else word
        }
        else -> word
    }
}

private fun maskPrefix(scopes: Int): String {
    if (scopes == BlockRules.SCOPE_ALL) return ""
    val sb = StringBuilder("#")
    if (scopes and BlockRules.SCOPE_TITLE != 0) sb.append('t')
    if (scopes and BlockRules.SCOPE_COMMENT != 0) sb.append('c')
    if (scopes and BlockRules.SCOPE_DANMAKU != 0) sb.append('d')
    return sb.append('|').toString()
}
