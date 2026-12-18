package io.github.gladtbam.koi.feature.player

import kotlin.math.abs
import kotlin.math.roundToInt

/** 屏幕的一种显示模式。 */
internal data class DisplayModeSpec(val id: Int, val width: Int, val height: Int, val refreshRate: Float)

internal sealed interface RefreshRateChoice {
    /** 换到 [mode]。 */
    data class Switch(val mode: DisplayModeSpec) : RefreshRateChoice

    /** 现在的刷新率已经合适，不用换。 */
    data object AlreadyMatching : RefreshRateChoice

    /** 屏幕没有合适的刷新率。 */
    data object NoMatchingMode : RefreshRateChoice
}

/**
 * 按片源帧率挑屏幕刷新率：刷新率是帧率的整数倍时每帧显示的次数一样，画面不会一顿一顿的
 * （24 帧在 60 Hz 上只能交替显示 2 次、3 次）。
 *
 * 只在和现在一样的分辨率里挑，不换分辨率。先找正好是整数倍的，倍数小的优先（23.976 帧用 23.976 Hz，
 * 没有再用 47.952 Hz）；没有再找差 0.1% 左右的（23.976 帧用 24 Hz，大约每 40 秒多显示一次同一帧，
 * 比交替显示好得多）。现在的刷新率已经正好是整数倍（30 帧在 60 Hz 上）时不换。
 */
internal object RefreshRateMatcher {

    /** 误差在这以内算正好对上：屏幕报的刷新率常有 60.000004 这样的小数。 */
    private const val EXACT_TOLERANCE = 0.0005

    /** 23.976 和 24、29.97 和 30、59.94 和 60 之间差 0.1%。 */
    private const val NEAR_TOLERANCE = 0.0015

    /** 最多用到帧率的这么多倍（24 帧对 144 Hz）。 */
    private const val MAX_MULTIPLE = 6

    /** 帧率在这个范围外当作服务器给错了，不切换。 */
    val FRAME_RATE_RANGE = 10f..121f

    private enum class Quality { EXACT, NEAR }

    private class Match(val mode: DisplayModeSpec, val quality: Quality, val multiple: Int)

    fun pick(frameRate: Float, current: DisplayModeSpec, modes: List<DisplayModeSpec>): RefreshRateChoice {
        if (frameRate !in FRAME_RATE_RANGE) return RefreshRateChoice.NoMatchingMode
        val currentMatch = match(current, frameRate)
        if (currentMatch?.quality == Quality.EXACT) return RefreshRateChoice.AlreadyMatching
        val best = modes
            .filter { it.width == current.width && it.height == current.height }
            .mapNotNull { match(it, frameRate) }
            .minWithOrNull(compareBy<Match> { it.quality }.thenBy { it.multiple }.thenBy { it.mode.refreshRate })
        return when {
            best == null -> if (currentMatch != null) RefreshRateChoice.AlreadyMatching else RefreshRateChoice.NoMatchingMode
            best.mode.id == current.id -> RefreshRateChoice.AlreadyMatching
            // 只有差一点的模式可选，现在的也差一点，不值得黑屏换一次
            best.quality == Quality.NEAR && currentMatch != null -> RefreshRateChoice.AlreadyMatching
            else -> RefreshRateChoice.Switch(best.mode)
        }
    }

    private fun match(mode: DisplayModeSpec, frameRate: Float): Match? {
        val multiple = (mode.refreshRate / frameRate).roundToInt()
        if (multiple !in 1..MAX_MULTIPLE) return null
        val target = multiple * frameRate.toDouble()
        val error = abs(mode.refreshRate - target) / target
        val quality = when {
            error <= EXACT_TOLERANCE -> Quality.EXACT
            error <= NEAR_TOLERANCE -> Quality.NEAR
            else -> return null
        }
        return Match(mode, quality, multiple)
    }
}
