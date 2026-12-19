package io.github.gladtbam.koi.feature.player

/** 控制栏上的剩余时间和结束时间。 */
internal object OsdTime {

    /** 从 [positionMillis] 播到片尾还剩多久，不会是负数。 */
    fun remainingMillis(positionMillis: Long, durationMillis: Long): Long =
        (durationMillis - positionMillis).coerceAtLeast(0)

    /**
     * 还剩 [remainingMillis] 时照现在的速度一直播下去，几点播完（毫秒时间戳）。暂停时结束时间跟着现在的时间往后推。
     * [speed] 是播放倍速，1 是正常速度。
     */
    fun endsAtMillis(nowMillis: Long, remainingMillis: Long, speed: Float = 1f): Long =
        nowMillis + (remainingMillis.coerceAtLeast(0) / speed.coerceAtLeast(MIN_SPEED)).toLong()

    private const val MIN_SPEED = 0.1f
}
