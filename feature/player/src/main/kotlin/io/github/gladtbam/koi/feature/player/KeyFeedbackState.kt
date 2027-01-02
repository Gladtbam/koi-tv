package io.github.gladtbam.koi.feature.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay

/** 按键直接换字幕、音轨或调字幕时间后，顶部提示一会儿现在是什么。 */
@Stable
internal class KeyFeedbackState {
    var shown by mutableStateOf<KeyFeedback?>(null)

    private var serial = 0

    /** [make] 的参数每次不同：连着按同一个键时也重新计时。 */
    fun show(make: (Int) -> KeyFeedback) {
        shown = make(++serial)
    }
}

@Composable
internal fun rememberKeyFeedback(): KeyFeedbackState {
    val state = remember { KeyFeedbackState() }
    LaunchedEffect(state.shown) {
        if (state.shown != null) {
            delay(KEY_FEEDBACK_MS)
            state.shown = null
        }
    }
    return state
}

/** 按键换字幕、音轨或调字幕时间后，提示显示多久。 */
private const val KEY_FEEDBACK_MS = 2_500L
