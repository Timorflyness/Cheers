package com.lihuan.bili.data

import android.content.Context

/** 抖新分区的小开关（弹幕开着还是关着），存本机，退出 App 也记得 */
object Dy2Prefs {
    private const val SP = "dy2_prefs"

    private fun sp(c: Context) = c.getSharedPreferences(SP, Context.MODE_PRIVATE)

    fun danmaku(c: Context): Boolean = sp(c).getBoolean("danmaku", true)

    fun setDanmaku(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("danmaku", on).apply()
    }

    // ── 刷到过的视频 id ──────────────────────────────────────────────────────
    // 必须**按顺序**存：StringSet 是无序的，只能判断「见过没见过」；
    // 有序表还能判断「谁最久没刷到」，全天候重复时按最久没见的轮换，第一屏才不会每次都一样。
    private const val SEEN = "seen_order"
    private const val SEEN_MAX = 2000

    fun seenOrder(c: Context): List<String> =
        sp(c).getString(SEEN, "").orEmpty().split('\n').filter { it.isNotBlank() }

    /** 追加到表尾（最近刷到的在最后），已存在的先挪到末尾，长度不超过 SEEN_MAX */
    fun addSeen(c: Context, ids: Collection<String>) {
        if (ids.isEmpty()) return
        val cur = seenOrder(c).toMutableList()
        for (id in ids) {
            if (id.isBlank()) continue
            cur.remove(id)
            cur.add(id)
        }
        val keep = if (cur.size <= SEEN_MAX) cur else cur.takeLast(SEEN_MAX)
        sp(c).edit().putString(SEEN, keep.joinToString("\n")).apply()
    }

    /**
     * 推荐流的 refresh_index：只在 0/1/2 之间轮换。
     * ★ 根因修复：抖音网页推荐接口把 refresh_index 当「换一批」的档位，只有 0/1/2 三档；
     *   以前这里无限 +1（3、4、5…），服务端一概按同一档处理 → 每次回来的都是同一批，
     *   这就是「每次进去都是重复视频」。改成按 3 取模，每翻一段都真的换一批。
     */
    fun refreshIndex(c: Context): Int = sp(c).getInt("refresh_index", 1)

    fun bumpRefreshIndex(c: Context): Int {
        val n = (refreshIndex(c) + 1) % 3
        sp(c).edit().putInt("refresh_index", n).apply()
        return n
    }

    /** 把轮换后的档位写回本机（首屏循环里可能连换几档） */
    fun setRefreshIndex(c: Context, v: Int) {
        sp(c).edit().putInt("refresh_index", ((v % 3) + 3) % 3).apply()
    }

    /**
     * 推荐流翻页游标：跨会话记住「上次刷到哪」，下次进分区从这里接着要，
     * 而不是永远从 0 开始拿到同一批热门池。这是「每次进去都是重复视频」的关键修复。
     */
    fun feedCursor(c: Context): Long = sp(c).getLong("feed_cursor", 0L)

    fun setFeedCursor(c: Context, cursor: Long) {
        sp(c).edit().putLong("feed_cursor", cursor).apply()
    }

    // ── 播放设置：全部记住，所有页面共用 ──────────────────────────────────
    fun speed(c: Context): Float = sp(c).getFloat("speed", 1f)
    fun setSpeed(c: Context, v: Float) { sp(c).edit().putFloat("speed", v).apply() }

    fun quality(c: Context): String = sp(c).getString("quality", "").orEmpty()
    fun setQuality(c: Context, v: String) { sp(c).edit().putString("quality", v).apply() }

    fun videoMode(c: Context): String = sp(c).getString("video_mode", "auto").orEmpty().ifBlank { "auto" }
    fun setVideoMode(c: Context, v: String) { sp(c).edit().putString("video_mode", v).apply() }

    fun muted(c: Context): Boolean = sp(c).getBoolean("muted", false)
    fun setMuted(c: Context, on: Boolean) { sp(c).edit().putBoolean("muted", on).apply() }

    /** 清屏：只留视频画面，隐藏其它一切 UI */
    fun clean(c: Context): Boolean = sp(c).getBoolean("clean_screen", false)
    fun setClean(c: Context, on: Boolean) { sp(c).edit().putBoolean("clean_screen", on).apply() }

    // ── 上次成功取到的「我的」资料（JSON）──────────────────────────────
    // 接口偶发只回粉丝数不回昵称、DOM 昵称选择器也偶尔抠空时，
    // 不能因此把头部显示成「未登录」（用户会以为号自己掉了）。留一份上次的完整资料兜底。
    fun meJson(c: Context): String = sp(c).getString("dy2_me_json", "").orEmpty()
    fun setMeJson(c: Context, v: String) {
        sp(c).edit().putString("dy2_me_json", v).apply()
    }
}
