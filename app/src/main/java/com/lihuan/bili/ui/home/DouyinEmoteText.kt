package com.lihuan.bili.ui.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import coil.compose.rememberAsyncImagePainter
import com.lihuan.bili.data.DouyinApi

/**
 * 抖音表情名 → Unicode。抖音 web 评论接口很多时候只在 text_extra 里给名字、
 * 不给图片地址，这时用它把「[捂脸]」兑成一个能显示的表情，不至于原样挂着方括号。
 */
object DouyinEmoji {
    private val map = mapOf(
        "捂脸" to "🤦", "微笑" to "🙂", "大笑" to "😄", "呲牙" to "😁", "笑哭" to "😂",
        "哭" to "😭", "大哭" to "😭", "流泪" to "😢", "快哭了" to "🥹", "害羞" to "😊",
        "色" to "😍", "爱慕" to "😍", "亲亲" to "😘", "舔" to "🤤", "白眼" to "🙄",
        "鄙视" to "😒", "无语" to "😶", "思考" to "🤔", "疑问" to "❓", "惊讶" to "😲",
        "呆" to "😐", "酷" to "😎", "汗" to "😅", "晕" to "😵", "困" to "😪",
        "睡" to "😴", "生病" to "🤒", "口罩" to "😷", "委屈" to "🥺", "可怜" to "🥺",
        "无奈" to "😑", "憨笑" to "😆", "开心" to "😃", "奸笑" to "😏", "机智" to "🤓",
        "灵机一动" to "💡", "激动" to "😆", "发怒" to "😡", "咒骂" to "🤬", "打脸" to "🖐️",
        "抠鼻" to "😏", "裂开" to "💔", "破防" to "💔", "狗头" to "🐶", "熊猫" to "🐼",
        "猪头" to "🐷", "摸鱼" to "🐟", "吃瓜" to "🍉", "看" to "👀", "暗中观察" to "👀",
        "OK" to "👌", "ok" to "👌", "好的" to "👌", "赞" to "👍", "强" to "👍",
        "弱" to "👎", "鼓掌" to "👏", "耶" to "✌️", "比心" to "🫰", "心碎" to "💔",
        "爱心" to "❤️", "玫瑰" to "🌹", "送心" to "💗", "干杯" to "🍻", "蛋糕" to "🎂",
        "咖啡" to "☕", "火锅" to "🍲", "糖果" to "🍬", "红包" to "🧧", "礼物" to "🎁",
        "庆祝" to "🎉", "撒花" to "🎊", "六六六" to "6️⃣", "加油" to "💪", "握手" to "🤝",
        "拥抱" to "🤗", "挥手" to "👋", "拜拜" to "👋", "吐" to "🤮", "呕吐" to "🤮",
        "拳头" to "👊", "月亮" to "🌙", "太阳" to "☀️", "火" to "🔥", "炸弹" to "💣",
        "刀" to "🔪", "骷髅" to "💀", "鬼" to "👻", "便便" to "💩", "屎" to "💩",
        "猫" to "🐱", "兔子" to "🐰", "星星" to "⭐", "音乐" to "🎵", "下雨" to "🌧️",
        "冷" to "🥶", "热" to "🥵", "感叹" to "❗", "摊手" to "🤷", "作揖" to "🙏",
        "抱拳" to "🙏", "膜拜" to "🙇", "拒绝" to "🙅", "不行" to "🙅", "666" to "6️⃣",
        "黑脸" to "😑", "黑线" to "😓", "doge" to "🐶", "柴犬" to "🐕", "比耶" to "✌️",
        "捂眼" to "🙈", "捂嘴" to "🤭", "偷笑" to "🤭", "哈欠" to "🥱", "叹气" to "😮‍💨",
        "心累" to "😩", "崩溃" to "😫", "发火" to "😡", "生气" to "😠", "吓" to "😱",
        "惊恐" to "😱", "舔屏" to "🤤", "点赞" to "👍", "踩" to "👎", "跪求" to "🙏",
        "谢谢" to "🙏", "爱你" to "😘", "么么哒" to "😘", "飞吻" to "😘", "花" to "🌸",
        "烟花" to "🎆", "灯泡" to "💡", "问号" to "❓", "省略号" to "…", "撒钱" to "💸",
        "金币" to "🪙", "口罩脸" to "😷", "冷笑" to "😏", "淡定" to "😌", "嘲笑" to "😆",
    )

    fun of(name: String): String? = map[name] ?: map[name.lowercase()]
}

private sealed interface Piece {
    data class Text(val text: String) : Piece
    data class Emote(val url: String, val fallback: String) : Piece
}

/** 按 text_extra 的位置切分；接口没标的 [xxx] 也一并扫出来（很多评论压根没有 text_extra） */
private fun split(c: DouyinApi.Comment): List<Piece> {
    val out = ArrayList<Piece>()
    val text = c.text
    if (text.isEmpty()) return out

    // 正文里的所有 [xxx]：先全扫一遍
    val spans = LinkedHashMap<Int, DouyinApi.Emote>()
    Regex("""\[[^\[\]]{1,10}]""").findAll(text).forEach { m ->
        spans[m.range.first] = DouyinApi.Emote(
            start = m.range.first,
            end = m.range.last + 1,
            name = m.value.trim('[', ']'),
            url = "",
        )
    }
    // 接口标过的覆盖上去（它带图片地址，优先用）
    c.emotes.forEach { e ->
        if (e.start >= 0 && e.end <= text.length && e.end > e.start) spans[e.start] = e
    }

    var last = 0
    spans.values.sortedBy { it.start }.forEach { e ->
        if (e.start < last) return@forEach
        if (e.start > last) out += Piece.Text(text.substring(last, e.start))
        // 图片优先用抖音给的；抖音没给就试 B 站同名表情图；再不行兑 emoji；最后保留原文
        val url = e.url.ifBlank {
            runCatching { com.lihuan.bili.data.Emotes.urlOf("[" + e.name + "]") }.getOrNull() ?: ""
        }
        val fallback = DouyinEmoji.of(e.name) ?: text.substring(e.start, e.end)
        out += Piece.Emote(url, fallback)
        last = e.end
    }
    if (last < text.length) out += Piece.Text(text.substring(last))
    return out
}

/**
 * 抖音评论正文：文字和表情混排。表情优先画真图（接口给了 url 的时候），
 * 没图就兑成 emoji；连 emoji 也没有才原样显示 [xxx]。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DouyinCommentText(
    c: DouyinApi.Comment,
    style: TextStyle,
    color: Color,
    emoteSize: androidx.compose.ui.unit.Dp = 16.dp,
) {
    val pieces = remember(c.id, c.text, c.emotes) { split(c) }
    if (pieces.isEmpty()) return
    FlowRow(
        verticalArrangement = Arrangement.Center,
        horizontalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        pieces.forEach { p ->
            when (p) {
                is Piece.Text -> BasicText(p.text, style = style.copy(color = color))

                is Piece.Emote -> if (p.url.isNotBlank()) {
                    // ★ 25.63.87：抖音的表情图带防盗链，缺 Referer 一律 403 → 画出来一片空白，
                    //   看起来就是「有的表情不显示」。补上 Referer/UA，拿不到图就退回文字表情。
                    coil.compose.SubcomposeAsyncImage(
                        model = coil.request.ImageRequest.Builder(LocalContext.current)
                            .data(p.url)
                            .addHeader("Referer", "https://www.douyin.com/")
                            .addHeader(
                                "User-Agent",
                                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                                    "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
                            )
                            .build(),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .size(emoteSize * 1.25f)
                            .clip(RoundedCornerShape(3.dp)),
                        error = {
                            BasicText(p.fallback, style = style.copy(color = color))
                        },
                    )
                } else {
                    BasicText(p.fallback, style = style.copy(color = color))
                }
            }
        }
    }
}
