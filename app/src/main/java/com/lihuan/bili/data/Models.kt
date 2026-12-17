package com.lihuan.bili.data

import androidx.compose.runtime.Immutable

@Immutable
data class VideoItem(
    val aid: Long = 0L,
    val bvid: String = "",
    val cid: Long = 0L,
    /** 多P视频：观看历史里记录的是第几 P（1 起），0 表示未知 */
    val page: Int = 0,
    val title: String = "",
    val cover: String = "",
    val upMid: Long = 0L,
    val upName: String = "",
    val upFace: String = "",
    val views: Long = 0L,
    val danmaku: Long = 0L,
    val durationSec: Int = 0,
    val pubDate: Long = 0L,
    val desc: String = "",
    /** 观看历史的记录 id，删除单条历史要用它 */
    val kid: Long = 0L,
    /** 历史条目的业务类型（archive/pgc/live/article/article-list）：删历史时拼成 archive_{aid} 这种 kid */
    val business: String = "",
    /** 首页推荐接口直接带的 is_followed，用来给「已关注」标做服务端兜底 */
    val followed: Boolean = false,
    /** 竖屏视频（高大于宽）：首页卡片标「竖屏」，点进去直接进竖屏播放 */
    val portrait: Boolean = false,
    /** 服务端下发的内容角标文案（如「AI 生成」/「会员」），空表示无角标 */
    val badgeText: String = "",
    /** PGC 剧集的短标（「1上」「3」），选集面板用来标集数；普通视频为空 */
    val epLabel: String = "",
)

/** 关注列表里的一个直播间（开播中才会带 roomId）。 */
data class LiveFollow(
    val mid: Long = 0L,
    val uname: String = "",
    val face: String = "",
    val roomId: Long = 0L,
    val title: String = "",
    val cover: String = "",
    val online: Long = 0L,
    val live: Boolean = false,
    /** true = 关注里没人在播时兜底给的全站热门直播 */
    val hot: Boolean = false,
)

/** 本地缓存的视频（已下到私有目录，播放时直接读文件）。 */
data class CachedVideo(
    val bvid: String = "",
    val cid: Long = 0L,
    val aid: Long = 0L,
    val title: String = "",
    val cover: String = "",
    val upName: String = "",
    val qn: Int = 0,
    val durationMs: Long = 0L,
    val size: Long = 0L,
    val path: String = "",
    /** 存在用户自己选的目录里（SAF 文档 uri）时用这个播放/删除，path 为空 */
    val uri: String = "",
    val time: Long = 0L,
)

data class LiveArea(val id: Int = 0, val name: String = "")

/** 直播二级分区（全部标签页里那一格格图标）。 */
data class LiveSubArea(
    val id: Int = 0,
    val name: String = "",
    val pic: String = "",
    val parentId: Int = 0,
)

/** 直播一级分区 + 它下面的二级分区，用来拼「全部标签」页。 */
data class LiveAreaGroup(
    val id: Int = 0,
    val name: String = "",
    val subs: List<LiveSubArea> = emptyList(),
)

data class LiveRoom(
    val roomId: Long = 0L,
    val title: String = "",
    val cover: String = "",
    val uname: String = "",
    val face: String = "",
    val online: Long = 0L,
    val area: String = "",
)

data class RichNode(
    val text: String = "",
    val type: String = "",
    val jumpUrl: String = "",
    /** 表情节点的图：动态里「[doge]」这种要画成表情图，不能把方括号原文漏出来 */
    val emojiUrl: String = "",
)

data class DynamicEntry(
    val id: String = "",
    val type: String = "",
    val authorName: String = "",
    val authorFace: String = "",
    val authorMid: Long = 0L,
    /** 当前账号是否已点赞，用于动态卡的点赞按钮初始态 */
    val liked: Boolean = false,
    val time: Long = 0L,
    val text: String = "",
    val richText: List<RichNode> = emptyList(),
    val images: List<String> = emptyList(),
    /** 首图的真实宽高（接口带就带）：单图按真实比例铺满宽度，别一刀切成 1:1 */
    val imageW: Int = 0,
    val imageH: Int = 0,
    val video: VideoItem? = null,
    val forwardAuthor: String = "",
    /** 原动态作者的头像 / UID：点进原动态详情时头像不能是空的，作者也能点进空间 */
    val forwardAuthorFace: String = "",
    val forwardAuthorMid: Long = 0L,
    val forwardText: String = "",
    /** 转发里原动态的图片 / 视频：以前只取了文字，导致「分享视频」只剩四个字 */
    val forwardImages: List<String> = emptyList(),
    val forwardVideo: VideoItem? = null,
    /** 转发原动态自己的 id/类型/专栏号/视频号：点原动态必须落到原作者那条上，
     *  以前没有这些字段，点不进去就只能退回转发者自己那条（看着就是"点不开"） */
    val forwardId: String = "",
    val forwardType: String = "",
    val forwardArticleId: Long = 0L,
    /** 转发原文的标题（专栏/图文才有），用于引用块首行和打开后的标题栏 */
    val forwardTitle: String = "",
    /** 转发的原动态如果是专栏/图文，点开要落到原文；以前只有 id，没有落地页 */
    val forwardUrl: String = "",
    val forwardBv: String = "",
    val likes: Long = 0L,
    val comments: Long = 0L,
    /** major.article：专栏动态，卡片点开看专栏 */
    val articleId: Long = 0L,
    val articleTitle: String = "",
    val articleCovers: List<String> = emptyList(),
    val articleDesc: String = "",
    /** 文章/图文动态的真正落地页：专栏走 read/cv，新版图文走 opus/<id> */
    val articleUrl: String = "",
    /** 评论挂载点：列表里就带着 comment_type / comment_id_str，不用再打一次详情接口 */
    val commentType: Int = 0,
    val commentOid: String = "",
    /** DYNAMIC_TYPE_LIVE_RCMD：UP 主正在直播，卡片要能点进直播间 */
    val liveRoomId: Long = 0L,
    val liveTitle: String = "",
    val liveCover: String = "",
    val liveOnline: Long = 0L,
    val liveOn: Boolean = false,
)

/** 专栏 / 图文正文：x/article/view 的完整 content，原生排版用，不走 WebView。 */
data class ArticleDetail(
    val id: Long = 0L,
    val title: String = "",
    val cover: String = "",
    val authorName: String = "",
    val authorFace: String = "",
    val authorMid: Long = 0L,
    val pubDate: Long = 0L,
    val content: String = "",
    val views: Long = 0L,
    val likes: Long = 0L,
    val comments: Long = 0L,
    val shares: Long = 0L,
    /** 评论挂载点：专栏是 type=12 + cv 号，图文是 type=17 + 动态号 */
    val commentType: Int = 12,
    val commentOid: Long = 0L,
    /** 图文来源的动态号：评论挂载点是 11/17 时用它走动态评论接口 */
    val dynamicId: String = "",
    val referer: String = "https://www.bilibili.com/",
)

data class VideoPage(val cid: Long, val page: Int, val part: String, val duration: Int)

/** x/web-interface/card 的头部资料，未登录也能拿到名字/粉丝/签名/投稿数。 */
data class UserCardInfo(
    val mid: Long = 0L,
    val name: String = "",
    val face: String = "",
    val fans: Long = 0L,
    val sign: String = "",
    val archives: Long = 0L,
    val following: Boolean = false,
    val followingKnown: Boolean = false,
)

data class VideoDetail(
    val aid: Long = 0L,
    val bvid: String = "",
    val cid: Long = 0L,
    /** 合集（ugc_season）名，空串表示不是合集 */
    val seasonTitle: String = "",
    /** 合集内的全部单集，按分节顺序 */
    val seasonEpisodes: List<VideoItem> = emptyList(),
    val title: String = "",
    val cover: String = "",
    val desc: String = "",
    val upMid: Long = 0L,
    val upName: String = "",
    val upFace: String = "",
    val views: Long = 0L,
    val danmaku: Long = 0L,
    val like: Long = 0L,
    val coin: Long = 0L,
    val favorite: Long = 0L,
    val share: Long = 0L,
    val reply: Long = 0L,
    val duration: Int = 0,
    val pubDate: Long = 0L,
    val pages: List<VideoPage> = emptyList(),
    val tname: String = "",
    /** 竖屏视频（画面高大于宽）：详情页据此直接进竖屏播放 */
    val portrait: Boolean = false,
    /** 服务端记录的观看进度（秒），登录状态下跨设备同步 */
    val progress: Long = 0L,
    /** 番剧/影视：整季简介（evaluate），选集面板顶部展示 */
    val seasonDesc: String = "",
    /** 番剧/影视：整季评分，如「9.5」，空表示暂无 */
    val seasonScore: String = "",
    /** 稿件发布时的 IP 属地（接口给了才有，如「广东」） */
    val pubLocation: String = "",
)

data class Quality(
    val qn: Int,
    val label: String,
    val url: String,
    /** 同一条流的所有 CDN 备用地址（baseUrl + backupUrl），用于手动切线路 */
    val urls: List<String> = emptyList(),
)

data class PlaySource(
    val qualities: List<Quality> = emptyList(),
    val audioUrl: String? = null,
    val durationMs: Long = 0L,
    /** 伴音流的所有 CDN 备用地址（baseUrl + backupUrl），主线路失败时换镜像 */
    val audioUrls: List<String> = emptyList(),
    /** 伴音容器：普通音轨是 mp4(ma4)，Hi-Res 无损是 flac */
    val audioMime: String = "",
    /** 音轨说明，比如「Hi-Res 无损 1536kbps」，调试日志和菜单里显示 */
    val audioLabel: String = "",
    /** 大会员影片在未开通时给的试看片段（官方也是只放几分钟就停） */
    val preview: Boolean = false,
    /** 片源来自 platform=android 的 PGC 接口：CDN 只认移动端 UA，且不能带 Referer */
    val mobileUa: Boolean = false,
    /** 取流失败时接口的原话，播放页按它给准确提示 */
    val message: String = "",
)

data class Reply(
    val rpid: Long = 0L,
    val uname: String = "",
    /** ★ 24.68：评论者的 mid。拿它跟视频作者比一下，就能给 UP 主自己的回复打个红标 */
    val mid: Long = 0L,
    val avatar: String = "",
    val message: String = "",
    val like: Long = 0L,
    val count: Long = 0L,
    val time: Long = 0L,
    val location: String = "",
    val subReplies: List<Reply> = emptyList(),
    val emotes: Map<String, String> = emptyMap(),
    val pictures: List<String> = emptyList(),
    val parent: Long = 0L,
    /** 评论正文里 @ 到的人：名字 → mid（接口 content.members 带的），点了要能进空间 */
    val atMids: Map<String, Long> = emptyMap(),
    /** ★ 25.46：评论者等级 0~6，名字后面那个 LV 徽章要按它上色 */
    val level: Int = 0,
)

data class Emote(val name: String = "", val url: String = "")

data class UserInfo(
    val mid: Long = 0L,
    val name: String = "",
    val face: String = "",
    val following: Long = 0L,
    val follower: Long = 0L,
    val level: Int = 0,
    val coins: Long = 0L,
)

data class FavFolder(val id: Long = 0L, val title: String = "", val count: Int = 0)

data class SearchUser(
    val mid: Long = 0L,
    val name: String = "",
    val face: String = "",
    val fans: Long = 0L,
    val videos: Long = 0L,
    val sign: String = "",
)

data class LiveQuality(val qn: Int = 0, val name: String = "")

data class LiveSource(
    val hlsUrl: String = "",
    /** FLV 直连：官方 App 走的就是这条，起播比 HLS 快一截 */
    val flvUrl: String = "",
    val title: String = "",
    val uname: String = "",
    val cover: String = "",
    val roomId: Long = 0L,
    val qualities: List<LiveQuality> = emptyList(),
    val currentQn: Int = 0,
)

/** 直播间的一条留言：带上 uid、UL 等级和粉丝牌，界面才能显示等级/牌子并点开这个人 */
data class LiveChat(
    val nick: String = "",
    val text: String = "",
    val uid: Long = 0L,
    val level: Int = 0,
    val medalName: String = "",
    val medalLevel: Int = 0,
    val medalColor: Int = 0,
    val isAdmin: Boolean = false,
)

/** 直播间主播信息（昵称/头像/关注数），直播间页顶部和关注按钮用 */
data class LiveAnchor(
    val uid: Long = 0L,
    val uname: String = "",
    val face: String = "",
    val attention: Long = 0L,
    val title: String = "",
    val online: Long = 0L,
    val liveStatus: Int = 0,
)

data class DanmakuItem(
    val timeMs: Long,
    val mode: Int,
    val color: Int,
    val text: String,
    /** B 站弹幕 dmid：seg.so / list.so 合并去重用；老来源可能为 0 */
    val id: Long = 0L,
)

/** 消息中心的一条（回复我的 / 提到我的 / 收到的赞）。 */
data class MsgItem(
    val id: Long = 0L,
    val uname: String = "",
    val avatar: String = "",
    val mid: Long = 0L,
    /** 视频或专栏标题 */
    val title: String = "",
    /** 对方说的话 */
    val content: String = "",
    val time: Long = 0L,
    val bvid: String = "",
    val uri: String = "",
    val counts: Long = 0L,
    /** 被回复 / 被赞的那条视频封面，列表右侧那张小图 */
    val cover: String = "",
    /** 消息指向的评论：rpid 是这条评论本身，rootId 是它所在楼的一楼 */
    val rpid: Long = 0L,
    val rootId: Long = 0L,
)

/** 新增粉丝页的一条：谁关注了我、什么时候、要不要回关。 */
data class FanItem(
    val mid: Long = 0L,
    val name: String = "",
    val face: String = "",
    val time: Long = 0L,
    /** 已经回关 / 互粉 */
    val mutual: Boolean = false,
)

data class MsgUnread(
    val reply: Int = 0,
    val at: Int = 0,
    val like: Int = 0,
    val sys: Int = 0,
) {
    val total: Int get() = reply + at + like + sys
}

/** 私信会话列表里的一条（对方 mid + 最后一条消息摘要）。 */
data class ChatSession(
    val mid: Long = 0L,
    val name: String = "",
    val face: String = "",
    val preview: String = "",
    val time: Long = 0L,
    val unread: Int = 0,
    /** 对方是不是我的「特别关注」：有的话列表里挂个小标 */
    val special: Boolean = false,
)

/** 私信里的一条消息。 */
data class ChatMessage(
    val id: Long = 0L,
    val fromMe: Boolean = false,
    val type: Int = 1,
    val text: String = "",
    val image: String = "",
    val imageW: Int = 0,
    val imageH: Int = 0,
    val time: Long = 0L,
    /** 分享卡片（视频 / 专栏）：标题、封面、bvid 都空就是普通消息 */
    val cardTitle: String = "",
    val cardCover: String = "",
    val cardBvid: String = "",
)

/** 关注 / 粉丝列表里的一个人。 */
data class RelationUser(
    val mid: Long = 0L,
    val name: String = "",
    val face: String = "",
    val sign: String = "",
    val fans: Long = 0L,
)

/** 关注分组：tagId = -1 表示「全部」。 */
data class RelationTag(
    val tagId: Long = 0L,
    val name: String = "",
    val count: Long = 0L,
)


/** 「最常访问」里的 UP 主：只用于本地渲染头像和名字。 */
data class FollowUser(
    val mid: Long = 0L,
    val uname: String = "",
    val face: String = "",
)
