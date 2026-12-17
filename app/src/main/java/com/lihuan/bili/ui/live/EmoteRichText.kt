package com.lihuan.bili.ui.live

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.BasicText
import coil.compose.rememberAsyncImagePainter
import com.lihuan.bili.data.Emotes

/**
 * 把「[笑]」「[doge]」这类表情标记换成官方表情图，其余文字按普通文本排。
 * 官方客户端里留言就是这样：文字和表情混排，表情方块和字一样高。
 * 没查到图（表情包拉不下来 / 是别人自定义的）就保留原文，不显示破图。
 */
private sealed interface Piece {
    data class Text(val text: String) : Piece
    data class Emote(val url: String) : Piece
}

private val emoteRegex = Regex("\\[[^\\[\\]]{1,12}]")

/** 纯图片链接的留言（有些人直接甩图），整条渲染成一张圆角图 */
private fun isImageUrl(text: String): Boolean {
    val t = text.trim()
    if (!t.startsWith("http")) return false
    if (t.contains(' ')) return false
    return Regex("\\.(png|jpe?g|gif|webp)(\\?|$)", RegexOption.IGNORE_CASE).containsMatchIn(t) ||
        t.contains("hdslb.com/bfs/")
}

private fun split(text: String): List<Piece> {
    val out = ArrayList<Piece>()
    var last = 0
    emoteRegex.findAll(text).forEach { match ->
        if (match.range.first > last) {
            pushText(out, text.substring(last, match.range.first))
        }
        val url = Emotes.urlOf(match.value)
        if (url != null) out.add(Piece.Emote(url)) else pushText(out, match.value)
        last = match.range.last + 1
    }
    if (last < text.length) pushText(out, text.substring(last))
    return out
}

/** 长句切小段：FlowRow 每段整体换行，不切的话一整句话永远挤在一行里 */
private fun pushText(out: MutableList<Piece>, raw: String) {
    if (raw.isEmpty()) return
    var i = 0
    while (i < raw.length) {
        val end = (i + 12).coerceAtMost(raw.length)
        out.add(Piece.Text(raw.substring(i, end)))
        i = end
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun EmoteRichText(
    text: String,
    style: TextStyle,
    color: Color,
    maxHeight: Dp = 96.dp,
    emoteSize: Dp = 20.dp,
) {
    val trimmed = text.trim()
    if (isImageUrl(trimmed)) {
        Image(
            painter = rememberAsyncImagePainter(trimmed),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .heightIn(max = 120.dp)
                .clip(RoundedCornerShape(8.dp)),
        )
        return
    }
    val pieces = remember(trimmed, Emotes.version.intValue) { split(trimmed) }
    FlowRow(
        modifier = Modifier.heightIn(max = maxHeight),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
    ) {
        pieces.forEach { piece ->
            when (piece) {
                is Piece.Text -> BasicText(
                    piece.text,
                    style = style.copy(color = color),
                )

                is Piece.Emote -> Image(
                    painter = rememberAsyncImagePainter(piece.url),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(emoteSize)
                        .clip(RoundedCornerShape(3.dp)),
                )
            }
        }
    }
}
