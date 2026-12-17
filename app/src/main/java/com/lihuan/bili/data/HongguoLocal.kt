package com.lihuan.bili.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** AI剧的收藏和观看历史，本地存一份，不依赖红果账号。 */
object HongguoLocal {

    private const val SP = "hongguo_local"
    private const val KEY_FAV = "fav"
    private const val KEY_HIST = "hist"
    private const val KEY_SUB = "sub"
    private const val MAX_HIST = 30

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences(SP, Context.MODE_PRIVATE)

    private fun read(ctx: Context, key: String): List<HongguoAi.Drama> {
        val raw = sp(ctx).getString(key, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        HongguoAi.Drama(
                            seriesId = o.optString("id"),
                            title = o.optString("title"),
                            cover = o.optString("cover"),
                            episodeCount = o.optInt("eps"),
                            score = o.optString("score"),
                            rank = 0,
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun write(ctx: Context, key: String, list: List<HongguoAi.Drama>) {
        val arr = JSONArray()
        list.forEach { d ->
            arr.put(
                JSONObject()
                    .put("id", d.seriesId)
                    .put("title", d.title)
                    .put("cover", d.cover)
                    .put("eps", d.episodeCount)
                    .put("score", d.score),
            )
        }
        sp(ctx).edit().putString(key, arr.toString()).apply()
    }

    fun favorites(ctx: Context): List<HongguoAi.Drama> = read(ctx, KEY_FAV)

    fun isFavorite(ctx: Context, seriesId: String): Boolean =
        favorites(ctx).any { it.seriesId == seriesId }

    /** @return 操作后是否已收藏 */
    fun toggleFavorite(ctx: Context, d: HongguoAi.Drama): Boolean {
        val list = favorites(ctx).toMutableList()
        val existed = list.removeAll { it.seriesId == d.seriesId }
        if (!existed) list.add(0, d)
        write(ctx, KEY_FAV, list)
        return !existed
    }

    fun history(ctx: Context): List<HongguoAi.Drama> = read(ctx, KEY_HIST)

    /** 从「收藏」里删掉一条（列表页的删除按钮走这里） */
    fun removeFavorite(ctx: Context, seriesId: String) {
        if (seriesId.isBlank()) return
        write(ctx, KEY_FAV, favorites(ctx).filterNot { it.seriesId == seriesId })
    }

    /** 从「历史」里删掉一条，别的记录和进度都不动 */
    fun removeHistory(ctx: Context, seriesId: String) {
        if (seriesId.isBlank()) return
        write(ctx, KEY_HIST, history(ctx).filterNot { it.seriesId == seriesId })
    }

    /** 取消预约：连预约时间一起清掉，「已预约 / 预约已上新」两边都不会再出现 */
    fun removeSubscription(ctx: Context, seriesId: String) {
        if (seriesId.isBlank()) return
        write(ctx, KEY_SUB, subscriptions(ctx).filterNot { it.seriesId == seriesId })
        sp(ctx).edit().remove("sub_at_$seriesId").apply()
    }

    fun recordHistory(ctx: Context, d: HongguoAi.Drama) {
        val list = history(ctx).toMutableList()
        list.removeAll { it.seriesId == d.seriesId }
        list.add(0, d)
        write(ctx, KEY_HIST, list.take(MAX_HIST))
    }

    fun clearHistory(ctx: Context) = write(ctx, KEY_HIST, emptyList())

    /** 预约：红果 SDK 没有账号，提交不了官方预约，这里只记本地一条，等它上新了自己冒出来 */
    fun subscriptions(ctx: Context): List<HongguoAi.Drama> = read(ctx, KEY_SUB)

    fun isSubscribed(ctx: Context, seriesId: String): Boolean =
        subscriptions(ctx).any { it.seriesId == seriesId }

    fun subscribedAt(ctx: Context, seriesId: String): Long =
        sp(ctx).getLong("sub_at_$seriesId", 0L)

    /**
     * ★ 25.49.25：预约的那一季**已经上线**了，把集数写回本地预约记录。
     *
     * 用户的工单：「我对这个 AI 剧已经预约了，但这个视频都已经上线了，预约这块还在」。
     * 以前「在预约中还是在已上新」完全靠每次进榜重新问一遍接口，网络一抖就是 0 集，
     * 于是一直挂在「预约中」；这里把问到的集数落盘，之后即使离线也认它是已上新。
     */
    fun markOnline(ctx: Context, seriesId: String, count: Int) {
        if (seriesId.isBlank() || count <= 0) return
        runCatching {
            val list = subscriptions(ctx)
            val hit = list.indexOfFirst { it.seriesId == seriesId }
            if (hit < 0 || list[hit].episodeCount >= count) return
            val next = list.toMutableList()
            next[hit] = next[hit].copy(episodeCount = count)
            write(ctx, KEY_SUB, next)
        }
    }

    /** @return 操作后是否已预约 */
    fun toggleSubscribe(ctx: Context, d: HongguoAi.Drama): Boolean {
        val list = subscriptions(ctx).toMutableList()
        val existed = list.removeAll { it.seriesId == d.seriesId }
        if (!existed) list.add(0, d)
        write(ctx, KEY_SUB, list)
        val e = sp(ctx).edit()
        if (existed) e.remove("sub_at_${d.seriesId}") else e.putLong("sub_at_${d.seriesId}", System.currentTimeMillis())
        e.apply()
        return !existed
    }

    /** 每部剧看到第几集（index 从 0 起，number 是片方集号），下次进来直接续播 */
    fun progressIndex(ctx: Context, seriesId: String): Int =
        sp(ctx).getInt("pos_idx_$seriesId", -1)

    fun progressNumber(ctx: Context, seriesId: String): Int =
        sp(ctx).getInt("pos_num_$seriesId", 0)

    fun saveProgress(ctx: Context, seriesId: String, epIndex: Int, epNumber: Int) {
        if (seriesId.isBlank() || epIndex < 0) return
        sp(ctx).edit()
            .putInt("pos_idx_$seriesId", epIndex)
            .putInt("pos_num_$seriesId", epNumber)
            .apply()
    }

    /** 某一集上次看到第几毫秒：下次重新进这部剧、还停在这一集时从这里接着播 */
    fun progressMs(ctx: Context, seriesId: String, episodeId: String): Long {
        if (seriesId.isBlank() || episodeId.isBlank()) return 0L
        return sp(ctx).getLong("pos_ms_${seriesId}_$episodeId", 0L)
    }

    fun savePosition(ctx: Context, seriesId: String, episodeId: String, ms: Long) {
        if (seriesId.isBlank() || episodeId.isBlank() || ms < 1000L) return
        sp(ctx).edit().putLong("pos_ms_${seriesId}_$episodeId", ms).apply()
    }

    /** 一集播完了就把进度清掉：下次点这一集从头放，而不是停在结尾 */
    fun clearPosition(ctx: Context, seriesId: String, episodeId: String) {
        if (seriesId.isBlank() || episodeId.isBlank()) return
        sp(ctx).edit().remove("pos_ms_${seriesId}_$episodeId").apply()
    }
}
