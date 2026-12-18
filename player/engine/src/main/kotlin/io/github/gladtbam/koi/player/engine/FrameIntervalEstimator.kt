package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import kotlin.math.abs

/**
 * 从最近几帧视频的时间戳推算帧间隔，用来预测接下来几帧的时间。
 *
 * 先取中位数排除跳转、丢帧造成的异常间隔，再对剩下的取平均：MKV 的时间戳精确到毫秒，
 * 23.976 帧的间隔是 42、42、41 毫秒交替，平均下来才是真正的 41.708 毫秒，往后预测十几帧也不会偏。
 * 帧率中途变了的话，新间隔占到一半以上时自然换成新的。
 */
internal class FrameIntervalEstimator(window: Int = DEFAULT_WINDOW) {

    private val deltas = LongArray(window)
    private var count = 0
    private var next = 0
    private var lastPtsUs = C.TIME_UNSET
    private var cachedIntervalUs = C.TIME_UNSET
    private var cacheValid = false

    /** 估计的帧间隔，样本不够时为 [C.TIME_UNSET]。 */
    val intervalUs: Long
        get() {
            if (!cacheValid) {
                cachedIntervalUs = compute()
                cacheValid = true
            }
            return cachedIntervalUs
        }

    /** 每帧视频上屏前调用一次，按出现的顺序。 */
    fun onFrame(ptsUs: Long) {
        val last = lastPtsUs
        lastPtsUs = ptsUs
        if (last == C.TIME_UNSET) return
        val delta = ptsUs - last
        // 往回跳或者跳得很远，不是帧间隔
        if (delta <= 0 || delta > MAX_INTERVAL_US) return
        deltas[next] = delta
        next = (next + 1) % deltas.size
        if (count < deltas.size) count++
        cacheValid = false
    }

    private fun compute(): Long {
        if (count < MIN_SAMPLES) return C.TIME_UNSET
        val sorted = deltas.copyOf(count).apply { sort() }
        val median = sorted[count / 2]
        var sum = 0L
        var inliers = 0
        for (delta in sorted) {
            if (abs(delta - median) * INLIER_DIVISOR <= median) {
                sum += delta
                inliers++
            }
        }
        return if (inliers >= MIN_SAMPLES) sum / inliers else C.TIME_UNSET
    }

    private companion object {
        const val DEFAULT_WINDOW = 32
        const val MIN_SAMPLES = 4

        /** 低于 4 帧每秒的不当作帧间隔。 */
        const val MAX_INTERVAL_US = 250_000L

        /** 和中位数相差四分之一以内的才算正常间隔。 */
        const val INLIER_DIVISOR = 4
    }
}
