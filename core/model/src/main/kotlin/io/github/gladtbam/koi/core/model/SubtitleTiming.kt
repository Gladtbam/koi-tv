package io.github.gladtbam.koi.core.model

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 字幕相对视频错开多少。[delayMillis] 是片子开头的延迟，正数让字幕晚出现，负数让字幕早出现；
 * [driftPpm] 是之后每播一段再错开多少，百万分之一为单位：字幕是按另一种帧率的片源做的，就会越播越偏。
 */
data class SubtitleTiming(val delayMillis: Long = 0, val driftPpm: Int = 0) {

    /** 每播一小时再错开多少毫秒。 */
    val driftMillisPerHour: Long get() = driftPpm * 3_600L / 1_000

    /** 视频播到 [positionUs] 时字幕的延迟，都是微秒。 */
    fun delayUsAt(positionUs: Long): Long = delayMillis * 1_000 + positionUs * driftPpm / PPM

    /** 视频播到 [videoUs] 时该显示字幕里什么时间的内容，都是微秒。 */
    fun subtitleUsAt(videoUs: Long): Long = videoUs - delayUsAt(videoUs)

    /** 字幕里 [subtitleUs] 的内容在视频播到哪时显示，都是微秒。 */
    fun videoUsAt(subtitleUs: Long): Long = (subtitleUs + delayMillis * 1_000) * PPM / (PPM - driftPpm)

    /** 视频播到 [positionMillis] 时，延迟 [delayMillis] 正好对得上。 */
    data class Aligned(val positionMillis: Long, val delayMillis: Long)

    companion object {
        private const val PPM = 1_000_000L

        /** 两处至少隔这么远，不然按键调的误差就比快慢的差别还大。 */
        const val MIN_SPAN_MS = 5 * 60_000L

        /** 按键一次调 0.1 秒，再加上听的误差，两处合起来最多差这么多。 */
        private const val ERROR_MS = 400L

        /** 23.976 帧和 25 帧差 4.3%，是最多的；比这还多说明有一处没对准。 */
        private const val MAX_PPM = 60_000

        /** 常见的帧率混用时字幕会偏多少：23.976、24、25 帧两两之间，30 和 29.97 帧同 24 和 23.976 帧。第一个是 0：帧率一样。 */
        internal val KNOWN_PPM: List<Int> = listOf(24_000.0 / 1_001, 24.0, 25.0).let { rates ->
            rates.flatMap { subtitle -> rates.map { video -> ((1 - video / subtitle) * PPM).roundToInt() } }.distinct()
        }

        /** 片子里的 [videoMillis] 换算成快慢差 [driftPpm] 的字幕里的时间，不算开头的延迟。 */
        internal fun unstretch(videoMillis: Long, driftPpm: Int): Long = videoMillis * (PPM - driftPpm) / PPM

        /**
         * 按对准的两处算出整部片子的延迟和快慢。两处离得太近时返回 null。
         * 接近某种常见的帧率差别时就按它算，比手调的准。[driftPpm] 为 0 是两处差不多，不用校正。
         */
        fun fit(first: Aligned, second: Aligned): Fit? {
            val span = second.positionMillis - first.positionMillis
            if (abs(span) < MIN_SPAN_MS) return null
            val measured = ((second.delayMillis - first.delayMillis).toDouble() / span * PPM).roundToInt()
            if (abs(measured) > MAX_PPM) return Fit.TooDifferent
            val tolerance = ERROR_MS * PPM / abs(span)
            val drift = KNOWN_PPM.minBy { abs(it - measured) }.takeIf { abs(it - measured) <= tolerance } ?: measured
            if (drift == 0) return Fit.Same
            // 两处各算一个开头的延迟，取中间
            val start = listOf(first, second).sumOf { it.delayMillis - it.positionMillis * drift / PPM } / 2
            return Fit.Drift(SubtitleTiming(start, drift))
        }
    }

    sealed interface Fit {
        data class Drift(val timing: SubtitleTiming) : Fit

        /** 两处差不多，不是越播越偏。 */
        data object Same : Fit

        /** 差得太多，不像是帧率不同，有一处没对准。 */
        data object TooDifferent : Fit
    }
}
