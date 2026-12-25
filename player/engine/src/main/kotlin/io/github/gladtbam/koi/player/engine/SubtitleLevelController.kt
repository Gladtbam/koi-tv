package io.github.gladtbam.koi.player.engine

import kotlin.math.sqrt

/**
 * 字幕渲染的降级档位 [level]：
 * - 0：libass 按字幕层缓冲区的分辨率排版（缓冲区已按设备档位或设置封顶）
 * - 1：排版分辨率降低，画的时候放大
 * - 2：在 1 的基础上动画减半，隔一帧画一次，中间那帧沿用上一帧
 *
 * 分辨率一次降到 2/3，一般只降一次。设置里选的分辨率比这台设备平时用的（[usualPixels]）高时多降几次，
 * 最低和选自动时一样，再高的设置也不会让字幕比原来更跟不上。
 *
 * 再画不过来的帧由显示线程保留上一张，不算一档。
 *
 * 依据是 libass 画一帧花的时间占这帧可用时间的比例（占用率）。最近一批的第 90 百分位持续偏高就降一档；
 * 占用率按上一档的代价折算后仍然很低、并且保持够久才升回去。刚升回去又不得不降的话，
 * 下次升档要等更久，免得在两档之间来回跳。
 *
 * 时间都由调用方传入，方便测试。不是线程安全的。
 */
internal class SubtitleLevelController(private val usualPixels: Int) {

    /** 每降一步的分辨率比例，最后一步之后再降就是隔帧画。 */
    private var scales = listOf(1f, REDUCED_SCALE)

    /** 降了几步，0 是原样，等于 [scales] 的个数时隔帧画。 */
    private var step = 0

    val level: Int
        get() = when {
            halfRate -> MAX_LEVEL
            step > 0 -> 1
            else -> 0
        }

    /** libass 排版用的分辨率相对于缓冲区的比例。 */
    val scale: Float
        get() = scales[step.coerceAtMost(scales.lastIndex)]

    /** 是否隔一帧画一次。 */
    val halfRate: Boolean
        get() = step == scales.size

    private val utilization = FloatArray(WINDOW)
    private var sampleCount = 0
    private val missTimesNs = ArrayDeque<Long>()
    private var lastChangeNs = UNSET
    private var lastUpNs = UNSET
    private var upHoldNs = INITIAL_UP_HOLD_NS

    /** 缓冲区的尺寸变了，重新算能降到多低。隔帧画着的还是隔帧画。 */
    fun onOutputPixels(pixels: Long) {
        val new = scalesFor(pixels)
        if (new == scales) return
        step = if (halfRate) new.size else step.coerceAtMost(new.lastIndex)
        scales = new
        sampleCount = 0
    }

    private fun scalesFor(pixels: Long): List<Float> {
        val lowest = REDUCED_SCALE * sqrt(minOf(1f, usualPixels.toFloat() / pixels.coerceAtLeast(1)))
        return buildList {
            add(1f)
            // 差得很少时不再单独降一步
            while (last() > lowest * 1.1f) add(maxOf(last() * REDUCED_SCALE, lowest))
        }
    }

    /**
     * 记录一次渲染。[costNs] 是 libass 画这一帧（连同上传纹理）花的时间，
     * [budgetNs] 是这次渲染要覆盖的视频时长，隔帧画时是两帧。返回档位是否变了。
     */
    fun onRendered(costNs: Long, budgetNs: Long, nowNs: Long): Boolean {
        if (budgetNs <= 0) return false
        utilization[sampleCount % WINDOW] = costNs.toFloat() / budgetNs
        sampleCount++
        return evaluate(nowNs)
    }

    /** 有一帧视频到了上屏时间字幕还没画好。返回档位是否变了。 */
    fun onMissed(nowNs: Long): Boolean {
        missTimesNs.addLast(nowNs)
        return evaluate(nowNs)
    }

    private fun evaluate(nowNs: Long): Boolean {
        if (lastChangeNs == UNSET) lastChangeNs = nowNs
        while (missTimesNs.isNotEmpty() && nowNs - missTimesNs.first() > MISS_WINDOW_NS) missTimesNs.removeFirst()
        val samples = minOf(sampleCount, WINDOW)
        if (samples < MIN_SAMPLES) return false
        val p90 = percentile90(samples)
        val sinceChangeNs = nowNs - lastChangeNs

        val overloaded = p90 > DOWN_UTILIZATION ||
            (missTimesNs.size >= DOWN_MISSES && p90 > MISS_UTILIZATION)
        if (!halfRate && sinceChangeNs >= SETTLE_NS && overloaded) {
            // 刚升上去没多久又降，说明升早了，下次多等一会儿
            if (lastUpNs != UNSET && nowNs - lastUpNs < BACKOFF_WINDOW_NS) {
                upHoldNs = minOf(upHoldNs * 2, MAX_UP_HOLD_NS)
            }
            changeTo(step + 1, nowNs)
            return true
        }
        if (step > 0 && sinceChangeNs >= upHoldNs && samples >= UP_MIN_SAMPLES &&
            p90 * costOfStepAbove() < UP_UTILIZATION
        ) {
            lastUpNs = nowNs
            changeTo(step - 1, nowNs)
            return true
        }
        return false
    }

    /** 升一步后占用率大约是现在的几倍。 */
    private fun costOfStepAbove(): Float {
        if (halfRate) return 2f
        val ratio = scales[step - 1] / scales[step]
        return ratio * ratio
    }

    private fun changeTo(newStep: Int, nowNs: Long) {
        step = newStep
        lastChangeNs = nowNs
        // 换档后只看新档位下的数据
        sampleCount = 0
        missTimesNs.clear()
    }

    private fun percentile90(samples: Int): Float {
        val sorted = utilization.copyOf(samples).apply { sort() }
        return sorted[(samples * 9 / 10).coerceAtMost(samples - 1)]
    }

    companion object {
        const val MAX_LEVEL = 2
        private const val REDUCED_SCALE = 2f / 3f

        private const val UNSET = Long.MIN_VALUE
        private const val WINDOW = 48
        private const val MIN_SAMPLES = 8
        private const val UP_MIN_SAMPLES = 24

        /** 占用率超过这个值说明跟不上，没有余量应付偶尔的重帧。 */
        private const val DOWN_UTILIZATION = 0.8f

        /** 一秒内漏了几帧、占用率也不低时，同样降档。 */
        private const val DOWN_MISSES = 3
        private const val MISS_UTILIZATION = 0.5f
        private const val MISS_WINDOW_NS = 1_000_000_000L

        /** 升一档后估计的占用率低于这个值才升。 */
        private const val UP_UTILIZATION = 0.5f

        /** 换档后至少看这么久再降，新档位的效果要时间才显现。 */
        private const val SETTLE_NS = 1_000_000_000L
        private const val INITIAL_UP_HOLD_NS = 5_000_000_000L
        private const val MAX_UP_HOLD_NS = 60_000_000_000L
        private const val BACKOFF_WINDOW_NS = 10_000_000_000L
    }
}
