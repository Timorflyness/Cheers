package com.lihuan.bili.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/**
 * 动态页顶部的「最常访问」。
 *
 * 官方那一栏不是服务端下发的，是按你在这台手机上点开过谁算出来的；这里同样只在本地记。
 * 每次进视频详情（拿到 upMid）记一次，UP 空间里也能补记，按「次数 + 最近打开时间」排序。
 */
object FrequentUps {
    data class Up(
        val mid: Long = 0L,
        val name: String = "",
        val face: String = "",
        val count: Int = 1,
        val last: Long = 0L,
    )

    private const val KEY = "frequent_ups_v1"
    private const val MAX = 24

    private val list = ArrayList<Up>()
    private var loaded = false

    /** 读数变了就自增：动态页靠它及时刷新这一栏 */
    var version by mutableIntStateOf(0)
        private set

    private fun loadOnce() {
        if (loaded) return
        loaded = true
        runCatching {
            val raw = Prefs.str(KEY, "")
            if (raw.isBlank()) return@runCatching
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val mid = o.optLong("mid")
                if (mid <= 0L) continue
                list.add(
                    Up(
                        mid = mid,
                        name = o.optString("name"),
                        face = o.optString("face"),
                        count = o.optInt("count", 1).coerceAtLeast(1),
                        last = o.optLong("last"),
                    ),
                )
            }
        }
        list.sortByDescending { score(it) }
    }

    private fun persist() {
        runCatching {
            val array = JSONArray()
            list.take(MAX).forEach { up ->
                array.put(
                    JSONObject()
                        .put("mid", up.mid)
                        .put("name", up.name)
                        .put("face", up.face)
                        .put("count", up.count)
                        .put("last", up.last),
                )
            }
            Prefs.put(KEY, array.toString())
        }
    }

    /** 次数为主，最近打开做小幅加成：刚看过的同一个人排位会往前挪一点 */
    private fun score(up: Up): Double {
        val days = if (up.last <= 0L) 30.0 else {
            ((System.currentTimeMillis() - up.last) / 86_400_000.0).coerceIn(0.0, 30.0)
        }
        return up.count + (30.0 - days) / 30.0
    }

    fun record(mid: Long, name: String, face: String) {
        if (mid <= 0L) return
        loadOnce()
        val now = System.currentTimeMillis()
        val index = list.indexOfFirst { it.mid == mid }
        if (index >= 0) {
            val old = list[index]
            list[index] = old.copy(
                name = name.ifBlank { old.name },
                face = face.ifBlank { old.face },
                count = old.count + 1,
                last = now,
            )
        } else {
            list.add(Up(mid = mid, name = name, face = face, count = 1, last = now))
        }
        list.sortByDescending { score(it) }
        while (list.size > MAX) list.removeAt(list.lastIndex)
        persist()
        version++
    }

    fun top(n: Int): List<Up> {
        loadOnce()
        return list.take(n)
    }
}
