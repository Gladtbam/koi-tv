package io.github.gladtbam.koi.feature.player

import androidx.compose.ui.input.key.Key
import androidx.media3.common.C

/**
 * 遥控器上的数字键：1–9 跳到片长的 10%–90%，0 回到开头。
 * 频道键（切换上一集、下一集）由播放页直接交给 [PlayerViewModel]。
 */
internal object RemoteKeys {

    /** [key] 是数字键时的数字，主键盘区和小键盘的都算；不是数字键时为 null。 */
    fun digit(key: Key): Int? = when (key) {
        Key.Zero, Key.NumPad0 -> 0
        Key.One, Key.NumPad1 -> 1
        Key.Two, Key.NumPad2 -> 2
        Key.Three, Key.NumPad3 -> 3
        Key.Four, Key.NumPad4 -> 4
        Key.Five, Key.NumPad5 -> 5
        Key.Six, Key.NumPad6 -> 6
        Key.Seven, Key.NumPad7 -> 7
        Key.Eight, Key.NumPad8 -> 8
        Key.Nine, Key.NumPad9 -> 9
        else -> null
    }

    /** 按数字 [digit] 跳到的位置：片长的 [digit] × 10%。片长还不知道时为 null。 */
    fun seekTarget(durationMillis: Long, digit: Int): Long? {
        if (durationMillis == C.TIME_UNSET || durationMillis <= 0) return null
        return durationMillis * digit.coerceIn(0, 9) / 10
    }
}
