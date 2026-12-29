package io.github.gladtbam.koi.player.engine

import io.github.gladtbam.koi.core.model.RepeatedSound.Companion.SPARSE
import io.github.gladtbam.koi.core.model.SoundPrint
import kotlin.math.max
import kotlin.math.min

/** 比较两集的指纹，找出两集里都有的那一段。用九集真实的片子调过：同一部剧的都认得出，不同的剧没有误认的。 */
object SoundComparison {
    /** 两个毫不相干的指纹平均差 16 位；没听到的当作不相干。 */
    internal const val UNRELATED = 16

    /** 连着这么多个（4 秒）平均差得不超过 [ALIKE] 位，才算同一段声音。 */
    private const val WINDOW = 32
    private const val ALIKE = 11

    private const val PER_SECOND = SoundPrint.FRAMES_PER_SECOND / SPARSE

    /** 比这短的多半是转场音乐，比这长的是同一集的另一个版本。 */
    private const val SHORTEST = 20 * PER_SECOND
    private const val LONGEST = 200 * PER_SECOND

    internal fun difference(one: Int, other: Int): Int =
        if (one == SoundPrint.UNKNOWN || other == SoundPrint.UNKNOWN) UNRELATED else (one xor other).countOneBits()

    /** 隔 [SPARSE] 帧取一个，存下来的样子。 */
    fun sparse(frames: IntArray): IntArray = IntArray(frames.size / SPARSE) { frames[it * SPARSE] }

    /**
     * [now] 和 [before] 里都有的最长的一段，返回它在 [now] 里的指纹（隔一帧取一个）；没有时返回 null。
     * [now] 是每一帧的，[before] 是 [sparse] 过的。两边各 12 分钟时电脑上要 0.3 秒，弱盒子上几秒，在后台算。
     */
    fun repeated(now: IntArray, before: IntArray): IntArray? {
        var best: Match? = null
        for (shift in -SPARSE * (before.size - WINDOW)..now.size - SPARSE * WINDOW) {
            best = longer(best, longestAt(now, before, shift))
        }
        val found = best?.let { trimmed(now, before, it) } ?: return null
        if (found.length !in SHORTEST..LONGEST) return null
        return IntArray(found.length) { now[SPARSE * (found.start + it) + found.shift] }
    }

    /** [before] 从 [start] 起的 [length] 个，和 [now] 错开 [shift] 帧时一样；[total] 是一共差多少位。 */
    private class Match(val shift: Int, val start: Int, val length: Int, val total: Int) {
        /** 又长又像的分数高。 */
        val score: Int get() = length * UNRELATED - total
    }

    private fun longer(one: Match?, other: Match?): Match? =
        if (one == null || (other != null && other.score > one.score)) other else one

    private fun longestAt(now: IntArray, before: IntArray, shift: Int): Match? {
        val first = max(0, (1 - shift) / SPARSE)
        val end = min(before.size, (now.size - shift + 1) / SPARSE)
        var best: Match? = null
        var sum = 0
        var start = -1
        var total = 0
        for (index in first until end) {
            val difference = difference(now[SPARSE * index + shift], before[index])
            sum += difference
            total += difference
            val old = index - WINDOW
            if (old >= first) sum -= difference(now[SPARSE * old + shift], before[old])
            if (index - first < WINDOW - 1) continue
            val alike = sum <= ALIKE * WINDOW
            if (alike && start < 0) {
                start = old + 1
                total = sum
            }
            if (start >= 0 && (!alike || index == end - 1)) {
                best = longer(best, Match(shift, start, index - start + 1, total))
                start = -1
            }
        }
        return best
    }

    /**
     * 去掉两头不一样的：窗口有 4 秒，两头会带上一小段别的。
     * 以这一段的平均和 [UNRELATED] 的中间为界，从中间往两头累加，加到最高的地方就是边。
     */
    private fun trimmed(now: IntArray, before: IntArray, match: Match): Match {
        val border = (match.total.toFloat() / match.length + UNRELATED) / 2
        val middle = match.start + match.length / 2
        fun edge(indices: IntProgression): Int {
            var sum = 0f
            var highest = 0f
            var edge = middle
            for (index in indices) {
                sum += border - difference(now[SPARSE * index + match.shift], before[index])
                if (sum > highest) {
                    highest = sum
                    edge = index
                }
            }
            return edge
        }
        val start = edge(middle downTo match.start)
        val last = edge(middle until match.start + match.length)
        return Match(match.shift, start, last - start + 1, match.total)
    }
}
