package io.github.gladtbam.koi.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import io.github.gladtbam.koi.core.designsystem.RefuseRemoteInput
import kotlinx.coroutines.delay

/**
 * “再按一次确认”，再按的那一下只能用电视的遥控器：退出账号、清除服务器上的设置。用 [rememberTvConfirmation] 取得。
 *
 * 问的时候不接收手机上的按键。手机连按两下时，第二下可能在这之前就送出来了，所以不接收以后又过了一帧，按的才算数。
 * 过一会儿没按就不问了，不然手机一直操作不了这一页。
 */
@Stable
class TvConfirmation internal constructor() {
    var isAsking by mutableStateOf(false)
        private set

    /** 问到第几次了。 */
    internal var round by mutableIntStateOf(0)
        private set
    internal var isReady = false

    /** 按了一下：还没问的先问，问过的做 [action]。 */
    fun press(action: () -> Unit) {
        if (!isAsking) {
            round++
            isAsking = true
        } else if (isReady) {
            cancel()
            action()
        }
    }

    fun cancel() {
        isAsking = false
        isReady = false
    }
}

@Composable
fun rememberTvConfirmation(): TvConfirmation {
    val confirmation = remember { TvConfirmation() }
    if (confirmation.isAsking) {
        RefuseRemoteInput()
        LaunchedEffect(confirmation.round) {
            withFrameNanos { }
            confirmation.isReady = true
            delay(ASKING_MS)
            confirmation.cancel()
        }
    }
    return confirmation
}

private const val ASKING_MS = 5_000L
