package com.lihuan.bili.ui.home

import com.lihuan.bili.data.HongguoAi

/** 一季几百集时按集数分区（1-50、51-100…），选集不用一路滑到底 */
internal data class EpisodeRange(
    val fromIndex: Int,
    val toIndex: Int,
    val firstNumber: Int,
    val lastNumber: Int,
) {
    val label: String
        get() = if (firstNumber == lastNumber) "$firstNumber" else "$firstNumber-$lastNumber"
}

/** 按 episodes 的顺序每 [size] 集切一段，标签用真实集号。numbers 不连续也能正常显示 */
internal fun episodeRanges(
    episodes: List<HongguoAi.Episode>,
    size: Int = 50,
): List<EpisodeRange> {
    if (episodes.isEmpty()) return emptyList()
    return episodes.indices.chunked(size).map { idx ->
        val a = episodes[idx.first()].number
        val b = episodes[idx.last()].number
        EpisodeRange(idx.first(), idx.last(), minOf(a, b), maxOf(a, b))
    }
}
