package io.github.gladtbam.koi.feature.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.media3.common.C
import io.github.gladtbam.koi.core.data.KeyBindings
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.data.RemoteKeyBindings

/** 遥控器上的数字键：1–9 跳到片长的 10%–90%，0 回到开头。哪些键做什么见 core:data 的 RemoteKeyBindings。 */
internal object RemoteKeys {

    /** 按数字 [digit] 跳到的位置：片长的 [digit] × 10%。片长还不知道时为 null。 */
    fun seekTarget(durationMillis: Long, digit: Int): Long? {
        if (durationMillis == C.TIME_UNSET || durationMillis <= 0) return null
        return durationMillis * digit.coerceIn(0, 9) / 10
    }
}

/** 设置里给播放页的按键定的操作；简洁界面里只用一部分。投屏的播放页也用它。 */
@Composable
internal fun rememberKeyBindings(settings: PlaybackSettings, simple: Boolean): KeyBindings =
    remember(settings.remoteKeyBindings, settings.remoteLongPressBindings, simple) {
        RemoteKeyBindings.resolveAll(settings.remoteKeyBindings, settings.remoteLongPressBindings)
            .let { if (simple) it.simple() else it }
    }
