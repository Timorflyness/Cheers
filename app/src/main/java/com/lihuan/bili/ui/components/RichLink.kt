package com.lihuan.bili.ui.components

import androidx.compose.runtime.mutableStateOf
import com.lihuan.bili.data.BiliApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 全站统一的「点链接」出口：正文、评论、动态里点到的任何链接都走这里。
 * AppRoot 启动时把真正的跳转逻辑塞进来（站内视频进播放页，其余开网页），
 * 这样任何一个页面都不用再各自接一遍回调。
 */
object LinkOpener {
    var handler: ((String) -> Unit)? = null

    fun open(raw: String) {
        val url = raw.trim()
        if (url.isEmpty()) return
        handler?.invoke(url)
    }
}

/**
 * 表情整表缓存：评论/正文里只有 [吃瓜] 这种文字时，用它换出图片地址。
 * 接口挂了就一直是空表，正文照旧显示方括号，不会崩。
 */
object EmoteStore {
    val map = mutableStateOf<Map<String, String>>(emptyMap())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var started = false

    fun ensure() {
        if (started) return
        started = true
        scope.launch {
            val list = runCatching { BiliApi.emotePanel() }.getOrNull().orEmpty()
            if (list.isNotEmpty()) {
                map.value = list.associate { it.name to it.url }
            } else {
                // 失败就允许下次再试，别把空结果永久钉住
                started = false
            }
        }
    }
}
