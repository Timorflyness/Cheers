package com.lihuan.bili.ui.video

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Mood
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.lihuan.bili.data.BiliApi
import com.lihuan.bili.data.Emote
import com.lihuan.bili.data.Session
import com.lihuan.bili.ui.components.AppIcon
import com.lihuan.bili.ui.components.FeedImage
import com.lihuan.bili.ui.components.ImageViewer
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import kotlinx.coroutines.launch

/** 表情面板全局缓存，避免每次打开评论框重复请求。 */
object EmoteCache {
    var loaded = false
    var list: List<Emote> = emptyList()
}

/** 渲染带表情图片和可点链接的评论正文；BV 号 / 站内链接点了跳视频，其它交给外部浏览器。 */
@Composable
fun CommentText(
    text: String,
    emotes: Map<String, String> = emptyMap(),
    style: TextStyle,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    onLink: (String) -> Unit = { com.lihuan.bili.ui.components.LinkOpener.open(it) },
    prefix: String = "",
    prefixColor: Color = AppColors.secondary,
    emoteSize: androidx.compose.ui.unit.TextUnit = 18.sp,
    /** 评论里 @ 到的人：名字 → mid，接口 members 里带，点了直接进空间 */
    atMids: Map<String, Long> = emptyMap(),
) {
    // 表情面板整表兜底：接口只在 emote 里给自己用过的自定义表情，
    // [吃瓜][大哭] 这种内置的得靠总表换图；页面传进来的（回复里带的）优先
    com.lihuan.bili.ui.components.EmoteStore.ensure()
    val allEmotes = com.lihuan.bili.ui.components.EmoteStore.map.value + emotes
    val builder = AnnotatedString.Builder()
    val inlineMap = LinkedHashMap<String, InlineTextContent>()
    if (prefix.isNotEmpty()) {
        builder.pushStyle(SpanStyle(color = prefixColor))
        builder.append(prefix)
        builder.pop()
    }
    val pattern = remember {
        Regex("""\[([^\[\]]{1,20})\]|(https?://[^\s，。、；;）)】」]+)|(BV[0-9A-Za-z]{10})|(@[^\s@:：，。、]{1,20})""")
    }
    var last = 0
    for (match in pattern.findAll(text)) {
        if (match.range.first > last) builder.append(text.substring(last, match.range.first))
        val value = match.value
        val emoteName = match.groups[1]?.value
        val link = match.groups[2]?.value ?: match.groups[3]?.value
        val mention = match.groups[4]?.value
        when {
            emoteName != null -> {
                val url = allEmotes[emoteName] ?: allEmotes[value]
                if (url != null) {
                    val key = "emote_${inlineMap.size}"
                    builder.appendInlineContent(key, value)
                    inlineMap[key] = InlineTextContent(
                        placeholder = Placeholder(emoteSize, emoteSize, PlaceholderVerticalAlign.TextCenter),
                    ) { _ ->
                        AsyncImage(
                            model = url,
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Fit,
                        )
                    }
                } else {
                    builder.append(value)
                }
            }
            link != null -> {
                builder.withLink(
                    LinkAnnotation.Clickable(
                        tag = link,
                        styles = TextLinkStyles(style = SpanStyle(color = AppColors.accent)),
                        linkInteractionListener = { onLink(link) },
                    ),
                ) { append(value) }
            }
            mention != null -> {
                // @某人：正文 / 评论里出现的名字一律可点进空间。
                // 知道 mid 直接进；只有名字（富文本没带 members、纯文本正文）就先按名字搜一次再进
                val who = mention.trimStart('@').trim()
                val mid = atMids[who] ?: atMids.entries.firstOrNull {
                    it.key.equals(who, ignoreCase = true)
                }?.value
                val enc = runCatching { java.net.URLEncoder.encode(who, "UTF-8") }.getOrDefault(who)
                val url = if (mid != null && mid > 0L) {
                    "bilibili://user/$mid?name=$enc"
                } else {
                    "bilibili://user?name=$enc"
                }
                builder.withLink(
                    LinkAnnotation.Clickable(
                        tag = url,
                        styles = TextLinkStyles(style = SpanStyle(color = Color(0xFF00AEEC))),
                        linkInteractionListener = { onLink(url) },
                    ),
                ) { append(mention) }
            }
            else -> builder.append(value)
        }
        last = match.range.last + 1
    }
    if (last < text.length) builder.append(text.substring(last))
    val context = androidx.compose.ui.platform.LocalContext.current
    // 长按先给两个选择：整条复制，或者只挑其中一段（自由复制）
    var copyMenu by remember { mutableStateOf(false) }
    var freeCopy by remember { mutableStateOf(false) }
    Box {
        BasicText(
            builder.toAnnotatedString(),
            // 正文里的 BV 号/链接仍然点得动
            Modifier
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                    onLongClick = {
                        com.lihuan.bili.ui.components.Haptics.tick()
                        copyMenu = true
                    },
                )
                .then(modifier),
            style = style,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            inlineContent = inlineMap,
        )
        if (copyMenu) {
            CopyChoiceMenu(
                onCopyAll = {
                    copyMenu = false
                    com.lihuan.bili.ui.components.copyToClipboard(context, text, "评论已复制")
                },
                onFreeCopy = {
                    copyMenu = false
                    freeCopy = true
                },
                onDismiss = { copyMenu = false },
            )
        }
    }
    if (freeCopy) {
        FreeCopyDialog(text = text, onDismiss = { freeCopy = false })
    }
}

/** 长按评论后的小菜单：整条复制，还是自己挑一段。 */
@Composable
private fun CopyChoiceMenu(
    onCopyAll: () -> Unit,
    onFreeCopy: () -> Unit,
    onDismiss: () -> Unit,
) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .clip(RoundedCornerShape(18.dp))
                .background(AppColors.card)
                .padding(vertical = 6.dp),
        ) {
            CopyMenuRow("复制全文", "整条评论放进剪贴板", onCopyAll)
            CopyMenuRow("自由复制", "长按拖动，只选其中一段", onFreeCopy)
        }
    }
}

@Composable
private fun CopyMenuRow(title: String, summary: String, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 11.dp),
    ) {
        BasicText(
            title,
            style = AppText.normal(14f, androidx.compose.ui.text.font.FontWeight.Medium)
                .copy(color = AppColors.primary),
        )
        Spacer(Modifier.height(2.dp))
        BasicText(summary, style = AppText.normal(11.5f).copy(color = AppColors.secondary))
    }
}

/**
 * 自由复制：正文放进可选中容器，长按拖动手柄只选需要的那几个字，
 * 再用系统菜单「复制」——不会再一次性把整条评论塞进剪贴板。
 */
@Composable
private fun FreeCopyDialog(text: String, onDismiss: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .clip(RoundedCornerShape(20.dp))
                .background(AppColors.card)
                .padding(16.dp),
        ) {
            BasicText(
                "自由复制",
                style = AppText.title(15f).copy(color = AppColors.primary),
            )
            Spacer(Modifier.height(4.dp))
            BasicText(
                "长按文字拖动选择，再点系统菜单里的「复制」",
                style = AppText.normal(11.5f).copy(color = AppColors.secondary),
            )
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState())
                    .clip(RoundedCornerShape(12.dp))
                    .background(AppColors.primary.copy(alpha = 0.04f))
                    .padding(12.dp),
            ) {
                androidx.compose.foundation.text.selection.SelectionContainer {
                    BasicText(
                        text,
                        style = AppText.normal(14f).copy(
                            color = AppColors.primary,
                            lineHeight = 22.sp,
                        ),
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier
                    .align(Alignment.End)
                    .clip(RoundedCornerShape(50))
                    .clickable(onClick = onDismiss)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                BasicText("完成", style = AppText.normal(13f).copy(color = AppColors.accent))
            }
        }
    }
}

/**
 * 评论配图：按用户实际发的张数排版 —— 1 张大图、2 张并排、3 张及以上九宫格（3 列）。
 * ★ 25.63.35：之前只画前 3 张再挂个「+6」，用户发九宫格在回复详情里只能看到第一排。
 *   现在最多完整铺 9 张（真正的 3×3），超过 9 张才在最后一格叠角标；点开仍进看图器。
 */
@Composable
fun CommentPictures(pictures: List<String>, modifier: Modifier = Modifier) {
    if (pictures.isEmpty()) return
    val shown = pictures.take(9)
    BoxWithConstraints(modifier) {
        val spacing = 6.dp
        val maxW = if (constraints.hasBoundedWidth) maxWidth else 300.dp
        val cols = when {
            shown.size == 1 -> 1
            shown.size == 2 -> 2
            else -> 3
        }
        val cell = when (cols) {
            1 -> 168.dp
            2 -> ((maxW - spacing) / 2).coerceAtMost(150.dp)
            else -> ((maxW - spacing * 2) / 3).coerceAtMost(128.dp)
        }
        Column(verticalArrangement = Arrangement.spacedBy(spacing)) {
            shown.chunked(cols).forEachIndexed { rowIdx, row ->
                Row(horizontalArrangement = Arrangement.spacedBy(spacing)) {
                    row.forEachIndexed { colIdx, url ->
                        val idx = rowIdx * cols + colIdx
                        Box(
                            Modifier
                                .size(cell)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { ImageViewer.open(pictures, idx) },
                        ) {
                            FeedImage(
                                url,
                                Modifier.fillMaxSize(),
                                RoundedCornerShape(8.dp),
                                sharp = true,
                            )
                            if (idx == shown.lastIndex && pictures.size > shown.size) {
                                Box(
                                    Modifier
                                        .fillMaxSize()
                                        .background(Color.Black.copy(alpha = 0.45f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    BasicText(
                                        "+${pictures.size - shown.size}",
                                        style = AppText.numbers(18f).copy(color = Color.White),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 评论输入框：支持表情面板、本地相册选图（最多 3 张）与楼中楼回复。
 *
 * @param root 回复一级评论时传该评论 rpid，否则传 0
 * @param parent 回复楼中楼时传被回复的 rpid，否则传 0
 * @param hint 输入框占位文案，如「回复 @xxx：」
 */
@Composable
fun ReplyComposer(
    aid: Long,
    root: Long,
    parent: Long,
    hint: String,
    onDismiss: () -> Unit,
    onSent: (String, List<String>) -> Unit,
    // 从底部输入条搬过来的草稿（25.63.45：避免两个框、已输入文字丢失）
    initialText: String = "",
    // 不走视频评论时（比如动态详情）把发送动作整段换成自己的实现
    post: (suspend (body: String, pictures: List<String>) -> Pair<Boolean, String>)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var value by remember { mutableStateOf(TextFieldValue(initialText)) }
    var emotes by remember { mutableStateOf(EmoteCache.list) }
    var showEmote by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }

    BackHandler { onDismiss() }

    LaunchedEffect(Unit) {
        if (!EmoteCache.loaded) {
            EmoteCache.list = runCatching { BiliApi.emotePanel() }.getOrDefault(emptyList())
            EmoteCache.loaded = true
        }
        emotes = EmoteCache.list
        runCatching { focus.requestFocus() }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null && picked.size < 3) picked = picked + uri
    }

    fun send() {
        if (sending) return
        if (!Session.isLogin) {
            error = "请先登录后再评论"
            return
        }
        val body = value.text.trim()
        if (body.isEmpty() && picked.isEmpty()) return
        scope.launch {
            sending = true
            error = ""
            val urls = ArrayList<String>()
            picked.forEachIndexed { index, uri ->
                runCatching {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: ByteArray(0)
                    if (bytes.isNotEmpty()) {
                        val url = BiliApi.uploadCommentImage(
                            bytes,
                            "cheers_${System.currentTimeMillis()}_$index.jpg",
                        )
                        if (url.isNotBlank()) urls.add(url)
                    }
                }
            }
            if (picked.isNotEmpty() && urls.isEmpty()) {
                sending = false
                error = "图片上传失败，请重试"
                return@launch
            }
            val result = if (post != null) post(body, urls) else BiliApi.postReply(aid, body, root, parent, urls)
            sending = false
            if (result.first) {
                onSent(body, urls)
                onDismiss()
            } else {
                error = result.second.ifBlank { "发送失败，请稍后再试" }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { onDismiss() },
        )
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .background(AppColors.card)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    if (root > 0L) "回复评论" else "发表评论",
                    style = AppText.normal(13.5f).copy(color = AppColors.primary),
                    modifier = Modifier.weight(1f),
                )
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(AppColors.accent.copy(alpha = if (sending) 0.35f else 1f))
                        .clickable(enabled = !sending) { send() }
                        .padding(horizontal = 16.dp, vertical = 7.dp),
                ) {
                    BasicText(
                        if (sending) "发送中…" else "发送",
                        style = AppText.normal(12.5f).copy(color = Color.White),
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(AppColors.page)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                if (value.text.isEmpty()) {
                    BasicText(
                        hint,
                        style = AppText.normal(13f).copy(color = AppColors.secondary),
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = { value = it; if (error.isNotEmpty()) error = "" },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 22.dp, max = 96.dp)
                        .focusRequester(focus),
                    textStyle = AppText.normal(13.5f).copy(color = AppColors.primary),
                    cursorBrush = SolidColor(AppColors.accent),
                )
            }

            if (picked.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    picked.forEach { uri ->
                        Box {
                            AsyncImage(
                                model = uri,
                                contentDescription = null,
                                modifier = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)),
                                contentScale = ContentScale.Crop,
                            )
                            Box(
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.55f))
                                    .clickable { picked = picked - uri },
                                contentAlignment = Alignment.Center,
                            ) {
                                AppIcon(Icons.Rounded.Close, Color.White, 12.dp)
                            }
                        }
                    }
                    if (picked.size < 3) {
                        Box(
                            Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(AppColors.page)
                                .clickable {
                                    picker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                    )
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            AppIcon(Icons.Rounded.Add, AppColors.secondary, 20.dp)
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showEmote = !showEmote }
                        .padding(6.dp),
                ) {
                    AppIcon(
                        Icons.Rounded.Mood,
                        if (showEmote) AppColors.accent else AppColors.secondary,
                        20.dp,
                    )
                }
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            picker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        }
                        .padding(6.dp),
                ) {
                    AppIcon(Icons.Rounded.Image, AppColors.secondary, 20.dp)
                }
                Spacer(Modifier.weight(1f))
                if (error.isNotEmpty()) {
                    BasicText(
                        error,
                        style = AppText.normal(11.5f).copy(
                            color = AppColors.accent,
                            textAlign = TextAlign.End,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.width(200.dp),
                    )
                }
            }

            if (showEmote) {
                Spacer(Modifier.height(8.dp))
                if (emotes.isEmpty()) {
                    BasicText(
                        if (Session.isLogin) "表情加载中…" else "登录后可加载表情",
                        style = AppText.normal(11.5f).copy(color = AppColors.secondary),
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                } else {
                    LazyColumn(Modifier.fillMaxWidth().height(160.dp)) {
                        items((emotes.size + 7) / 8) { rowIndex ->
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 3.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                emotes.drop(rowIndex * 8).take(8).forEach { emote ->
                                    AsyncImage(
                                        model = emote.url,
                                        contentDescription = emote.name,
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .clickable {
                                                val token = "[${emote.name}]"
                                                val at = value.selection.end.coerceAtMost(value.text.length)
                                                val newText = value.text.substring(0, at) + token +
                                                    value.text.substring(at)
                                                value = TextFieldValue(newText, TextRange(at + token.length))
                                            },
                                        contentScale = ContentScale.Fit,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
