package io.github.gladtbam.koi.feature.player

import androidx.media3.common.C

/** 遥控器上的数字键：1–9 跳到片长的 10%–90%，0 回到开头。哪些键做什么见 core:data 的 RemoteKeyBindings。 */
internal object RemoteKeys {

    /** 按数字 [digit] 跳到的位置：片长的 [digit] × 10%。片长还不知道时为 null。 */
    fun seekTarget(durationMillis: Long, digit: Int): Long? {
        if (durationMillis == C.TIME_UNSET || durationMillis <= 0) return null
        return durationMillis * digit.coerceIn(0, 9) / 10
    }
}
