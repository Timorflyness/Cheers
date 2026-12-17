package com.lihuan.bili.data

import android.content.Context

/** 搜索历史：本机存，最多 20 条，最近搜的排最前 */
object Dy2SearchHist {
    private const val F = "dy2_search"
    private const val K = "history"

    private fun sp(ctx: Context) = ctx.getSharedPreferences(F, Context.MODE_PRIVATE)

    fun list(ctx: Context): List<String> =
        sp(ctx).getString(K, "").orEmpty().split("\n").map { it.trim() }.filter { it.isNotBlank() }

    fun push(ctx: Context, word: String) {
        val w = word.trim()
        if (w.isBlank()) return
        val cur = list(ctx).toMutableList()
        cur.remove(w)
        cur.add(0, w)
        sp(ctx).edit().putString(K, cur.take(20).joinToString("\n")).apply()
    }

    fun clear(ctx: Context) {
        sp(ctx).edit().remove(K).apply()
    }
}
