package com.lihuan.bili.ui.messages

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Send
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lihuan.bili.data.BiliApi
import com.lihuan.bili.data.ChatMessage
import com.lihuan.bili.data.Emotes
import com.lihuan.bili.ui.live.EmoteRichText
import com.lihuan.bili.data.Session
import com.lihuan.bili.ui.components.AppIcon
import com.lihuan.bili.ui.components.ChatSkeleton
import com.lihuan.bili.ui.components.FeedImage
import com.lihuan.bili.ui.components.HintBox
import com.lihuan.bili.ui.components.LoadingRow
import com.lihuan.bili.ui.components.PageScaffold
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import kotlinx.coroutines.launch

/** 私信聊天页：文字 / 表情 / 图片，风格跟 App 其它页面统一。 */
@Composable
fun ChatPage(
    mid: Long,
    name: String,
    face: String,
    onBack: () -> Unit,
    onOpenVideo: (String, String) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val listState = rememberLazyListState()
    var messages by remember { mutableStateOf<List<ChatMessage>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var input by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var uploading by remember { mutableStateOf(false) }
    var showEmoji by remember { mutableStateOf(false) }

    fun append(msg: ChatMessage) {
        messages = messages + msg
    }

    fun reload(silent: Boolean = false) {
        scope.launch {
            if (!silent) loading = true
            messages = runCatching { BiliApi.chatMessages(mid) }.getOrDefault(emptyList())
            loading = false
        }
    }

    LaunchedEffect(mid) { reload() }
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.scrollToItem(messages.size - 1)
    }

    fun sendText() {
        val text = input.trim()
        if (text.isBlank() || sending) return
        input = ""
        showEmoji = false
        sending = true
        append(
            ChatMessage(
                id = -(System.currentTimeMillis()),
                fromMe = true,
                type = 1,
                text = text,
                time = System.currentTimeMillis() / 1000,
            ),
        )
        scope.launch {
            val ok = runCatching { BiliApi.sendPrivateText(mid, text) }.getOrDefault(false)
            sending = false
            if (!ok) {
                messages = messages.filterNot { it.id < 0L && it.text == text }
                input = text
                android.widget.Toast.makeText(context, "发送失败，请稍后再试", android.widget.Toast.LENGTH_SHORT).show()
            } else {
                keyboard?.hide()
                reload(true)
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            uploading = true
            val bytes = runCatching {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }.getOrNull()
            if (bytes == null || bytes.isEmpty()) {
                uploading = false
                android.widget.Toast.makeText(context, "读取图片失败", android.widget.Toast.LENGTH_SHORT).show()
                return@launch
            }
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            runCatching {
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, opts)
                }
            }
            val w = opts.outWidth.coerceAtLeast(1)
            val h = opts.outHeight.coerceAtLeast(1)
            val url = runCatching {
                BiliApi.uploadCommentImage(bytes, "chat_${System.currentTimeMillis()}.jpg")
            }.getOrDefault("")
            if (url.isBlank()) {
                uploading = false
                android.widget.Toast.makeText(context, "图片上传失败", android.widget.Toast.LENGTH_SHORT).show()
                return@launch
            }
            append(
                ChatMessage(
                    id = -(System.currentTimeMillis()),
                    fromMe = true,
                    type = 2,
                    image = url,
                    imageW = w,
                    imageH = h,
                    time = System.currentTimeMillis() / 1000,
                ),
            )
            val ok = runCatching {
                BiliApi.sendPrivateImage(mid, url, w, h, bytes.size.toLong())
            }.getOrDefault(false)
            uploading = false
            if (!ok) {
                messages = messages.filterNot { it.id < 0L && it.image == url }
                android.widget.Toast.makeText(context, "图片发送失败", android.widget.Toast.LENGTH_SHORT).show()
            } else {
                reload(true)
            }
        }
    }

    BackHandler { onBack() }

    PageScaffold(
        title = name.ifBlank { "私信" },
        onBack = onBack,
        titleContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FeedImage(face, Modifier.size(28.dp), CircleShape)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    BasicText(
                        name.ifBlank { "私信" },
                        style = AppText.title(15f).copy(color = AppColors.primary, fontWeight = AppText.weight(FontWeight.SemiBold)),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    BasicText(
                        if (uploading) "正在发送图片…" else "私信",
                        style = AppText.numbers(10.5f).copy(color = AppColors.secondary),
                    )
                }
            }
        },
    ) { padding ->
    Column(Modifier.fillMaxSize().padding(padding).imePadding()) {

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                loading && messages.isEmpty() -> ChatSkeleton()
                messages.isEmpty() -> HintBox("还没有聊过，打个招呼吧")

                else -> LazyColumn(
                    Modifier.fillMaxSize(),
                    state = listState,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(messages) { msg -> ChatBubble(msg, face, onOpenVideo) }
                }
            }
        }

        if (showEmoji) {
            EmojiPanel(onPick = { token -> input = input + token })
        }

        Row(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(50))
                .background(AppColors.card)
                .padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val hasEmote = remember(input) { EMOTE_CODE.containsMatchIn(input) }
            Box(Modifier.weight(1f)) {
                if (input.isEmpty()) {
                    BasicText(
                        "发条消息…",
                        style = AppText.normal(13f).copy(color = AppColors.secondary.copy(alpha = 0.55f)),
                    )
                }
                // 输入框里出现 [微笑] 这种表情代码时，底下铺一层富文本把表情画成图，
                // 上面这层输入框的文字设成透明，光标和输入都不受影响
                if (hasEmote) {
                    EmoteRichText(
                        text = input,
                        style = AppText.normal(13f),
                        color = AppColors.primary,
                        maxHeight = 96.dp,
                        emoteSize = 17.dp,
                    )
                }
                BasicTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { if (it.isFocused && showEmoji) showEmoji = false },
                    textStyle = AppText.normal(13f).copy(
                        color = if (hasEmote) Color.Transparent else AppColors.primary,
                    ),
                    cursorBrush = SolidColor(AppColors.accent),
                    maxLines = 4,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { sendText() }),
                )
            }
            Spacer(Modifier.width(6.dp))
            Box(
                Modifier.size(26.dp).clickable {
                    showEmoji = !showEmoji
                    // 开表情面板就把键盘收掉，两个一起弹会把输入栏顶没
                    if (showEmoji) keyboard?.hide()
                },
                contentAlignment = Alignment.Center,
            ) { AppIcon(Icons.Rounded.Mood, AppColors.primary, 20.dp) }
            Spacer(Modifier.width(6.dp))
            Box(
                Modifier.size(26.dp).clickable(enabled = !uploading) { picker.launch("image/*") },
                contentAlignment = Alignment.Center,
            ) { AppIcon(Icons.Rounded.Image, AppColors.primary, 20.dp) }
            Spacer(Modifier.width(4.dp))
            Box(
                Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(if (input.isNotBlank()) AppColors.accent else AppColors.card)
                    .clickable(enabled = !sending && input.isNotBlank()) { sendText() },
                contentAlignment = Alignment.Center,
            ) {
                AppIcon(
                    Icons.Rounded.Send,
                    if (input.isNotBlank()) Color.White else AppColors.secondary,
                    18.dp,
                )
            }
        }
    }
    }
}

@Composable
private fun ChatBubble(msg: ChatMessage, face: String, onOpenVideo: (String, String) -> Unit = { _, _ -> }) {
    // 系统提示（含私信限制、撤回）不再套气泡，居中一行灰字
    if (msg.type == 12 || msg.type == 7) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .widthIn(max = 300.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(AppColors.card.copy(alpha = 0.6f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                BasicText(
                    msg.text,
                    style = AppText.normal(11.5f).copy(
                        color = AppColors.secondary,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    ),
                )
            }
        }
        return
    }
    val fromMe = msg.fromMe
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        horizontalArrangement = if (fromMe) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Top,
    ) {
        if (!fromMe) {
            FeedImage(face, Modifier.size(30.dp), CircleShape)
            Spacer(Modifier.width(8.dp))
        }
        if (msg.cardTitle.isNotBlank()) {
            // 分享视频卡片：封面 + 标题，点开就是那条视频，不再只显示「[视频] 标题」一行字
            Column(
                Modifier
                    .width(232.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(AppColors.card)
                    .clickable(enabled = msg.cardBvid.isNotBlank()) {
                        onOpenVideo(msg.cardBvid, msg.cardTitle)
                    },
            ) {
                if (msg.cardCover.isNotBlank()) {
                    Box(Modifier.fillMaxWidth()) {
                        FeedImage(
                            msg.cardCover,
                            Modifier.fillMaxWidth().height(130.dp),
                            RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp),
                        )
                        Box(
                            Modifier
                                .align(Alignment.Center)
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color(0x66000000)),
                            contentAlignment = Alignment.Center,
                        ) { AppIcon(Icons.Rounded.PlayArrow, Color.White, 20.dp) }
                    }
                }
                Column(Modifier.padding(horizontal = 10.dp, vertical = 9.dp)) {
                    BasicText(
                        msg.cardTitle,
                        style = AppText.normal(13f).copy(color = AppColors.primary),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(5.dp))
                    BasicText(
                        "视频",
                        style = AppText.normal(10.5f).copy(color = AppColors.secondary),
                    )
                }
            }
        } else {
            Column(
                Modifier
                    .widthIn(max = 250.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (fromMe) AppColors.accent else AppColors.card)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                if (msg.image.isNotBlank()) {
                    val w = msg.imageW.takeIf { it > 0 } ?: 4
                    val h = msg.imageH.takeIf { it > 0 } ?: 3
                    val widthDp = 170
                    val heightDp = (widthDp * h / w).coerceIn(90, 260)
                    FeedImage(msg.image, Modifier.size(widthDp.dp, heightDp.dp), RoundedCornerShape(9.dp))
                } else {
                    BasicText(
                        msg.text,
                        style = AppText.normal(13f).copy(
                            color = if (fromMe) Color.White else AppColors.primary,
                        ),
                    )
                }
            }
        }
    }
}

private val UNICODE_EMOJIS = listOf(
    "😀", "😄", "😂", "🤣", "😊", "😍", "🥰", "😘",
    "😜", "🤪", "🤔", "😐", "😴", "😭", "😡", "🥺",
    "👍", "👎", "👏", "🙏", "💪", "🎉", "❤️", "🔥",
)

/**
 * 私信表情键盘：照官方直接用 B 站那套表情包（接口给了顺序和图）。
 * 固定高度 + 网格滚动，不再把输入栏挤成一条；表情包拉不到时退回系统 emoji，保证能发。
 */
@Composable
private fun EmojiPanel(onPick: (String) -> Unit) {
    var emotes by remember { mutableStateOf(Emotes.panel()) }
    LaunchedEffect(Unit) {
        if (emotes.isEmpty()) {
            runCatching { Emotes.ensure() }
            emotes = Emotes.panel()
        }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .height(240.dp)
            .background(AppColors.card)
            .padding(horizontal = 8.dp, vertical = 8.dp),
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(8),
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (emotes.isEmpty()) {
                gridItems(UNICODE_EMOJIS) { emo ->
                    Box(
                        Modifier
                            .height(44.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onPick(emo) },
                        contentAlignment = Alignment.Center,
                    ) { BasicText(emo, style = AppText.normal(20f)) }
                }
            } else {
                gridItems(emotes) { pair ->
                    Box(
                        Modifier
                            .height(44.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onPick(pair.first) },
                        contentAlignment = Alignment.Center,
                    ) {
                        FeedImage(pair.second, Modifier.size(30.dp), RoundedCornerShape(4.dp))
                    }
                }
            }
        }
    }
}

/** 输入框里的表情代码：形如 [微笑] / [doge_金箍] */
private val EMOTE_CODE = Regex("\\[[^\\[\\]]{1,12}]")
