package io.github.gladtbam.koi.core.model

import kotlin.math.min

/**
 * 一部片子的响度：[lufs] 是多响，[seconds] 是量了多少秒，越久越可信。统一各片音量用。
 * [settled] 表示已经按它放开了调，换播放器后不用再从头试探。
 */
data class Loudness(val lufs: Float, val seconds: Float, val settled: Boolean = seconds >= SETTLED_SECONDS) {

    /** 换成了别的音轨，或者服务器转过的声音：大概差不多，先照旧，主要靠重新量。 */
    fun unsure(): Loudness = copy(seconds = min(seconds, UNSURE_SECONDS))

    companion object {
        const val UNSURE_SECONDS = 20f
        const val SETTLED_SECONDS = 80f
    }
}
