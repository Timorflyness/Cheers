package com.lihuan.douyin.core

/**
 * 抖音推荐流一条视频（只保留客户端真正用得上的字段）。
 */
data class Aweme(
    val id: String,
    val desc: String = "",
    val authorName: String = "",
    val authorAvatar: String = "",
    val authorSecUid: String = "",
    val cover: String = "",
    val playUrls: List<String> = emptyList(),
    val durationMs: Long = 0L,
    val digg: Int = 0,
    val comment: Int = 0,
    val share: Int = 0,
    val createTime: Long = 0L,
)

data class Comment(
    val id: String,
    val text: String = "",
    val userName: String = "",
    val avatar: String = "",
    val digg: Int = 0,
    val replyTotal: Int = 0,
    val createTime: Long = 0L,
)

/**
 * 一页推荐流。
 *
 * [nextCursor] 是**已经算好**的下一页游标 —— 抖音 `max_cursor` 恒为 0，不能直接用。
 */
data class FeedPage(
    val items: List<Aweme>,
    val nextCursor: Int,
    val hasMore: Boolean,
    val refreshIndex: Int,
)

/** 一页数据来源：真实实现是 [DouyinClient]，测试里换成假的。 */
interface PageSource {
    suspend fun page(cursor: Int, count: Int, refreshIndex: Int): FeedPage
}
