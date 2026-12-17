package com.lihuan.bili.ui.components

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.LazyListState
import kotlinx.coroutines.delay

/**
 * 双击「首页」回第一行。
 *
 * 只调一次 scrollToItem(0) 有时不生效：列表刚被重新组合（换过分区、从详情页回来、
 * 页面刚被 pager 挂上）时还没测量完，这一次滚动会被丢掉，看起来就是「点了没反应」。
 * 这里滚完核对一下位置，没到顶就再补两次，最多 300ms 内一定落回第一行。
 */
suspend fun LazyGridState.forceScrollToTop() {
    repeat(3) { attempt ->
        runCatching { scrollToItem(0) }
        if (firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset == 0) return
        delay(if (attempt == 0) 80L else 160L)
    }
}

suspend fun LazyListState.forceScrollToTop() {
    repeat(3) { attempt ->
        runCatching { scrollToItem(0) }
        if (firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset == 0) return
        delay(if (attempt == 0) 80L else 160L)
    }
}
