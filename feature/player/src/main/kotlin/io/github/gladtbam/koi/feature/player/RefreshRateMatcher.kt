package io.github.gladtbam.koi.feature.player

import kotlin.math.abs
import kotlin.math.roundToInt

/** 屏幕的一种显示模式。 */
internal data class DisplayModeSpec(val id: Int, val width: Int, val height: Int, val refreshRate: Float)

/**
 * 片源要什么样的显示模式。[frameRate] 为 null 时不按帧率换（设置里关了，或者不知道帧率）；
 * [width]、[height] 是要显示的视频大小，为 null 时不换分辨率。
 */
internal data class DisplayTarget(val frameRate: Float?, val width: Int? = null, val height: Int? = null)

internal sealed interface RefreshRateChoice {
    /** 换到 [mode]。 */
    data class Switch(val mode: DisplayModeSpec) : RefreshRateChoice

    /** 现在的显示模式已经合适，不用换。 */
    data object AlreadyMatching : RefreshRateChoice

    /** 屏幕没有合适的刷新率。 */
    data object NoMatchingMode : RefreshRateChoice
}

/**
 * 按片源帧率挑屏幕刷新率：刷新率是帧率的整数倍时每帧显示的次数一样，画面不会一顿一顿的
 * （24 帧在 60 Hz 上只能交替显示 2 次、3 次）。
 *
 * 没要求换分辨率时，只在和现在一样的分辨率里挑。先找正好是整数倍的，倍数小的优先（23.976 帧用 23.976 Hz，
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

    /** 差不到 1 Hz 算同样的刷新率（60 和 59.94）。 */
    private const val SAME_RATE_HZ = 1f

    /** 帧率在这个范围外当作服务器给错了，不切换。 */
    val FRAME_RATE_RANGE = 10f..121f

    private enum class Quality { EXACT, NEAR }

    private class Match(val mode: DisplayModeSpec, val quality: Quality, val multiple: Int)

    /**
     * 先定分辨率，再在那个分辨率里按帧率挑刷新率。那个分辨率里没有合适的刷新率、现在的分辨率里有时不换分辨率：
     * 画面不卡顿比由谁来放大要紧。都没有合适的，就换到刷新率和现在一样的，分辨率对上就行。
     */
    fun pick(target: DisplayTarget, current: DisplayModeSpec, modes: List<DisplayModeSpec>): RefreshRateChoice {
        val resolution = OutputResolution.choose(target, current, modes)
            ?: return target.frameRate?.let { pick(it, current, modes) } ?: RefreshRateChoice.AlreadyMatching
        val candidates = modes.filter { it.width == resolution.width && it.height == resolution.height }
        if (target.frameRate != null) {
            best(target.frameRate, candidates)?.let { return RefreshRateChoice.Switch(it.mode) }
            val here = pick(target.frameRate, current, modes)
            if (here != RefreshRateChoice.NoMatchingMode) return here
        }
        return candidates
            .filter { abs(it.refreshRate - current.refreshRate) < SAME_RATE_HZ }
            .minByOrNull { abs(it.refreshRate - current.refreshRate) }
            ?.let { RefreshRateChoice.Switch(it) }
            ?: RefreshRateChoice.NoMatchingMode
    }

    fun pick(frameRate: Float, current: DisplayModeSpec, modes: List<DisplayModeSpec>): RefreshRateChoice {
        if (frameRate !in FRAME_RATE_RANGE) return RefreshRateChoice.NoMatchingMode
        val currentMatch = match(current, frameRate)
        if (currentMatch?.quality == Quality.EXACT) return RefreshRateChoice.AlreadyMatching
        val best = best(frameRate, modes.filter { it.width == current.width && it.height == current.height })
        return when {
            best == null -> if (currentMatch != null) {
                RefreshRateChoice.AlreadyMatching
            } else {
                RefreshRateChoice.NoMatchingMode
            }
            best.mode.id == current.id -> RefreshRateChoice.AlreadyMatching
            // 只有差一点的模式可选，现在的也差一点，不值得黑屏换一次
            best.quality == Quality.NEAR && currentMatch != null -> RefreshRateChoice.AlreadyMatching
            else -> RefreshRateChoice.Switch(best.mode)
        }
    }

    private fun best(frameRate: Float, modes: List<DisplayModeSpec>): Match? = modes
        .mapNotNull { match(it, frameRate) }
        .minWithOrNull(compareBy<Match> { it.quality }.thenBy { it.multiple }.thenBy { it.mode.refreshRate })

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

/**
 * 按视频大小挑输出的分辨率：放得下视频的里面最小的，由电视或功放来放大；都放不下时用最大的。
 *
 * 不低于 1080p：控制栏和字幕也跟着输出的分辨率走，720p 的字太糙。只考虑和现在一样形状的，
 * 不会换到 4096×2160 这种更宽的模式。
 */
internal object OutputResolution {
    private const val MIN_HEIGHT = 1080

    /** 视频比屏幕大不到这么多时也算放得下，2048 宽的用 1080p。 */
    private const val OVERSIZE = 1.07

    private const val SHAPE_TOLERANCE = 0.01

    /** 要换到的分辨率（取其中一个模式），不用换时为 null。 */
    fun choose(target: DisplayTarget, current: DisplayModeSpec, modes: List<DisplayModeSpec>): DisplayModeSpec? {
        val width = target.width?.takeIf { it > 0 } ?: return null
        val height = target.height?.takeIf { it > 0 } ?: return null
        val sizes =
            modes.filter { it.height >= MIN_HEIGHT && abs(shape(it) - shape(current)) <= SHAPE_TOLERANCE }
                .sortedBy { it.height }
        val chosen =
            sizes.firstOrNull { width <= it.width * OVERSIZE && height <= it.height * OVERSIZE } ?: sizes.lastOrNull()
        return chosen?.takeUnless { it.width == current.width && it.height == current.height }
    }

    private fun shape(mode: DisplayModeSpec): Double = mode.width.toDouble() / mode.height
}
