package io.github.gladtbam.koi.feature.player

import kotlin.math.abs

/**
 * 一起看播放中和组差得多时，跳过去追上（用户选的“差距大时跳转”）。
 *
 * 跳一次要等缓冲，还要等解码器从前面的关键帧追到那里，这期间组还在往前播。只跳到组现在的位置，落地时又落后了，
 * 弱设备上会没完没了地跳。所以量出上一次落地时差了多少，下一次多跳这么多；跳了还是跟不上时，隔得越来越久。
 */
internal class GroupCatchUp {
    private var lastAt = Long.MIN_VALUE / 2

    /** 跳转要花的时间，按前几次落地时的差距估计。 */
    private var lead = 0L

    /** 跳过去以后还没量过差距。 */
    private var landing = false

    /** 连着跳了几次还没追上。 */
    private var tries = 0

    /** 换了一个文件：跳一次要多久和关键帧隔多远有关，重新估计。 */
    fun reset() {
        lastAt = Long.MIN_VALUE / 2
        lead = 0
        landing = false
        tries = 0
    }

    /** 组让大家在 [now] 前后开始播放：刚开始的一会儿不追。 */
    fun started(now: Long) {
        lastAt = now
        landing = false
        tries = 0
    }

    /** 跳过去以后又断了网：落地时的差距不是跳转造成的，不拿来估计。 */
    fun interrupted() {
        landing = false
    }

    /**
     * 组现在应该在 [expected]，本地在 [local]，片长 [duration]（不知道时为 null）。要追时返回跳到哪里。
     * 只在真的在播放时调用，[now] 是开机以来的时间。
     */
    fun target(expected: Long, local: Long, duration: Long?, now: Long): Long? {
        val behind = expected - local
        if (landing) {
            landing = false
            lead = (lead + behind).coerceIn(0, MAX_LEAD_MS)
        }
        if (abs(behind) < DRIFT_MS) {
            tries = 0
            return null
        }
        if (now - lastAt < COOLDOWN_MS shl (tries - 1).coerceIn(0, MAX_DOUBLINGS)) return null
        val target = expected + lead
        // 跳到结尾就算播完了，会让组提前换到下一项
        if (duration != null && target >= duration) return null
        lastAt = now
        landing = true
        tries++
        return target
    }

    companion object {
        /** 差这么多才追：跳一次要停一下，比一点点差距更打扰。 */
        const val DRIFT_MS = 1_000L

        /** 两次之间至少隔这么久。一直追不上时每次加倍，最久 40 秒。 */
        const val COOLDOWN_MS = 5_000L
        private const val MAX_DOUBLINGS = 3

        const val MAX_LEAD_MS = 5_000L
    }
}
