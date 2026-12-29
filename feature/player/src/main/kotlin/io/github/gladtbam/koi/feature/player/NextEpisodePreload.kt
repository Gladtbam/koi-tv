package io.github.gladtbam.koi.feature.player

/** 什么时候开始提前读下一集。 */
internal object NextEpisodePreload {
    /** 片尾曲和预告一般在最后两分半钟里，跳过它们就要播下一集了。 */
    private const val BEFORE_END_MS = 150_000L

    /** 这一集至少还有这么多缓冲才读，不和正在播的抢网速。 */
    private const val HEALTHY_BUFFER_MS = 15_000L

    /** 剩下的不到这么久时，缓冲到了片尾也差一点点。 */
    private const val END_TOLERANCE_MS = 1_000L

    /** 播到 [positionMillis]、已经缓冲到 [bufferedMillis] 时该不该开始读。时长未知时 [durationMillis] 是负数，不读。 */
    fun isTime(positionMillis: Long, bufferedMillis: Long, durationMillis: Long): Boolean {
        if (durationMillis <= 0) return false
        val left = durationMillis - positionMillis
        return left <= BEFORE_END_MS && bufferedMillis - positionMillis >= minOf(
            left - END_TOLERANCE_MS,
            HEALTHY_BUFFER_MS,
        )
    }
}
