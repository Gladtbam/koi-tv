package io.github.gladtbam.koi.core.model

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 拿时间准的字幕作参照，算出另一条字幕错开了多少。两条字幕的语言、断句可以不同，
 * 只比每句什么时候开始：错开得对的时候，大半的句子会同时开始；错开得不对时只有碰巧的几句。
 */
object SubtitleAligner {
    /** 参照的句子比这少时看不准。 */
    const val MIN_LINES = 25

    /** 最多错开这么多。再多的多半是另一个版本的字幕。 */
    private const val MAX_DELAY_MS = 60_000

    /** 两条字幕里的同一句，开始的时间相差不超过这么多。不同的字幕组打轴的习惯差零点一二秒。 */
    private const val TOLERANCE_MS = 200

    private const val BIN_MS = 50
    private const val WINDOW_BINS = 2 * TOLERANCE_MS / BIN_MS

    /** 至少有这么多句、这么大的比例对得上。 */
    private const val MIN_MATCHES = 15
    private const val MIN_SHARE = 0.5

    /** 比碰巧对上的句数多出几个标准差。 */
    private const val MIN_SIGMAS = 5

    /** 错开得差这么多以上的，算另一种对法；对得上的句数要明显比它多。 */
    private const val OTHER_MS = 1_000
    private const val MIN_LEAD = 1.5

    /** 调整到 0.1 秒，和手动调的一档一样。 */
    private const val STEP_MS = 100L

    /**
     * [subtitle] 要怎么错开才和 [reference] 对得上，两个都是每句开始的时间（毫秒，从小到大）。
     * [reference] 是片子的时间，只要片子的一段就够；[subtitle] 是字幕文件自己的时间，最好是整个文件。
     * 看不准时返回 null。
     */
    fun fit(subtitle: LongArray, reference: LongArray): SubtitleTiming? {
        if (reference.size < MIN_LINES || subtitle.isEmpty()) return null
        // 帧率一样的排在最前面，句数差不多时用它，哪怕它自己看不准：片子的一小段里，差得很少的几种帧率分不出来
        var best: Candidate? = null
        var sameRate = 0
        for (drift in SubtitleTiming.KNOWN_PPM) {
            val candidate =
                candidate(subtitle, LongArray(reference.size) { SubtitleTiming.unstretch(reference[it], drift) }, drift)
            if (drift == 0) sameRate = candidate.matches
            val better = drift == 0 ||
                (candidate.beats(sameRate) && (best == null || candidate.beats(best.matches)))
            if (candidate.clear && better) best = candidate
        }
        return best?.let { SubtitleTiming(it.delay, it.drift) }
    }

    private const val CLEARLY_MORE = 1.15
    private const val MORE_LINES = 5

    /** [clear] 是对得上的句数够多，而且明显比别的延迟多。 */
    private class Candidate(val delay: Long, val drift: Int, val matches: Int, val clear: Boolean) {
        /** 句子少时差两三句只是碰巧，比例和句数都要多。 */
        fun beats(others: Int) = matches > others * CLEARLY_MORE && matches >= others + MORE_LINES
    }

    /** 按一种快慢，找出对得上的句数最多的延迟。[reference] 已经换算成字幕的快慢。 */
    private fun candidate(subtitle: LongArray, reference: LongArray, drift: Int): Candidate {
        val bins = IntArray(2 * MAX_DELAY_MS / BIN_MS + 1)
        for (start in reference) {
            var i = subtitle.firstAtLeast(start - MAX_DELAY_MS)
            while (i < subtitle.size && subtitle[i] <= start + MAX_DELAY_MS) {
                bins[((start - subtitle[i] + MAX_DELAY_MS) / BIN_MS).toInt()]++
                i++
            }
        }
        val counts = IntArray(bins.size - WINDOW_BINS + 1)
        var sum = 0
        for (i in bins.indices) {
            sum += bins[i]
            if (i >= WINDOW_BINS) sum -= bins[i - WINDOW_BINS]
            if (i >= WINDOW_BINS - 1) counts[i - WINDOW_BINS + 1] = sum
        }
        val top = counts.max()
        // 一样多的有好几个时取中间的
        val center = counts.indices.filter { counts[it] == top }.let { it[it.size / 2] }
        val delay = (center * BIN_MS + TOLERANCE_MS - MAX_DELAY_MS).toLong()
        val other = counts.indices.maxOf { if (abs(it - center) * BIN_MS > OTHER_MS) counts[it] else 0 }

        val from = subtitle.firstAtLeast(reference.first() - delay - TOLERANCE_MS)
        val to = subtitle.firstAtLeast(reference.last() - delay + TOLERANCE_MS)
        val lines = minOf(reference.size, to - from)
        val chance = reference.size * minOf(
            1.0,
            (to - from) * 2.0 * TOLERANCE_MS / (reference.last() - reference.first()).coerceAtLeast(1),
        )
        val clear =
            top >= other * MIN_LEAD && top >= MIN_MATCHES && top >= lines * MIN_SHARE &&
                top >= chance + MIN_SIGMAS * sqrt(chance)

        // 句子各自差多少，取中间的那个，不受碰巧对上的影响
        val exact =
            reference.map { start -> subtitle.differenceNearest(start, delay) }.filter {
                abs(it - delay) <= TOLERANCE_MS
            }.sorted()
        val median = if (exact.isEmpty()) delay else exact[exact.size / 2]
        return Candidate(Math.floorDiv(median + STEP_MS / 2, STEP_MS) * STEP_MS, drift, top, clear)
    }

    /** 离 [start] − [delay] 最近的那句，和 [start] 差多少。 */
    private fun LongArray.differenceNearest(start: Long, delay: Long): Long {
        val i = firstAtLeast(start - delay)
        return listOfNotNull(getOrNull(i - 1), getOrNull(i)).map { start - it }.minBy { abs(it - delay) }
    }

    /** 第一个不小于 [value] 的位置；都比它小时是 [LongArray.size]。 */
    private fun LongArray.firstAtLeast(value: Long): Int {
        var low = 0
        var high = size
        while (low < high) {
            val middle = (low + high) / 2
            if (this[middle] < value) low = middle + 1 else high = middle
        }
        return low
    }
}
