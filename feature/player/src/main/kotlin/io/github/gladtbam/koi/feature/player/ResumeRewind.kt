package io.github.gladtbam.koi.feature.player

/** 设置里的“续播时后退”：接着上次的位置播，或者暂停很久后继续时，往回退几秒，好接上剧情。 */
internal object ResumeRewind {
    /** 暂停超过这么久才退，刚离开一会儿回来的不退。 */
    const val PAUSE_THRESHOLD_MS = 5 * 60_000L

    /** 从 [positionMillis] 接着播时，实际从哪里开始。 */
    fun startPosition(positionMillis: Long, seconds: Int): Long =
        (positionMillis - seconds.coerceAtLeast(0) * 1_000L).coerceAtLeast(0)

    /** 暂停了 [pausedMillis] 以后继续，要退到哪里；不用退时为 null。 */
    fun afterPause(positionMillis: Long, pausedMillis: Long, seconds: Int): Long? =
        startPosition(positionMillis, seconds).takeIf { pausedMillis >= PAUSE_THRESHOLD_MS && it < positionMillis }
}
