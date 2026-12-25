package io.github.gladtbam.koi.feature.detail

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.tv.material3.Button
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import kotlinx.coroutines.launch

/**
 * 看过一遍的剧上的“重看”，正在重看时是“停止重看”；别的时候不显示。
 *
 * [playFocus] 是旁边的播放按钮。开始重看后焦点移到它上面：看完一集回来，再按一下就接着看，不会按成停止。
 */
@Composable
internal fun RewatchButton(
    rewatching: Boolean,
    canRewatch: Boolean,
    playFocus: FocusRequester,
    onStart: suspend () -> Boolean,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!rewatching && !canRewatch) return
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val failedText = stringResource(R.string.detail_rewatch_failed)
    // 第一集要从服务器读，这时连按几下只算一次
    var starting by remember { mutableStateOf(false) }
    fun start() {
        if (starting) return
        starting = true
        scope.launch {
            val started = onStart()
            starting = false
            if (started) {
                // 单集列表还没读完时，播放按钮这时才刚加上
                withFrameNanos { }
                playFocus.tryRequestFocus()
            } else {
                Toast.makeText(context, failedText, Toast.LENGTH_LONG).show()
            }
        }
    }
    Button(
        onClick = {
            if (rewatching) {
                // 停止后这个按钮可能就没了；还在时再按一下又会从头开始，也不留在它上面
                playFocus.tryRequestFocus()
                onStop()
            } else {
                start()
            }
        },
        modifier = modifier,
    ) { Text(stringResource(if (rewatching) R.string.detail_rewatch_stop else R.string.detail_rewatch)) }
}
