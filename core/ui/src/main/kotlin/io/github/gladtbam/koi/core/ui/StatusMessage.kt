package io.github.gladtbam.koi.core.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.model.ServerError

/** 一个按钮：文字和点击动作。 */
data class StatusAction(val label: String, val onClick: () -> Unit)

/** 整页居中的提示，比如加载中、读取失败；有按钮时焦点放在第一个按钮上（只有第二个按钮时放在它上面）。 */
@Composable
fun StatusMessage(
    text: String,
    modifier: Modifier = Modifier,
    primaryAction: StatusAction? = null,
    secondaryAction: StatusAction? = null,
) {
    val primaryFocus = remember { FocusRequester() }
    val secondaryFocus = remember { FocusRequester() }
    if (primaryAction != null || secondaryAction != null) {
        LaunchedEffect(Unit) {
            // 等一帧，按钮排好版、挂上请求器再要焦点
            withFrameNanos { }
            if (!primaryFocus.tryRequestFocus()) secondaryFocus.tryRequestFocus()
        }
    }
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier.widthIn(max = 560.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Text(text = text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                primaryAction?.let { action ->
                    Button(onClick = action.onClick, modifier = Modifier.focusRequester(primaryFocus)) {
                        Text(action.label)
                    }
                }
                secondaryAction?.let { action ->
                    Button(onClick = action.onClick, modifier = Modifier.focusRequester(secondaryFocus)) { Text(action.label) }
                }
            }
        }
    }
}

/** 已登录后读取内容失败时的提示。令牌失效不在这里处理，会直接退回登录。 */
@StringRes
fun ServerError.loadErrorMessage(): Int = when (this) {
    ServerError.UNREACHABLE -> R.string.ui_error_unreachable
    ServerError.SECURE_CONNECTION_FAILED -> R.string.ui_error_secure_connection
    ServerError.ITEM_NOT_FOUND -> R.string.ui_error_item_not_found
    ServerError.TRANSCODE_NOT_ALLOWED -> R.string.ui_error_transcode_not_allowed
    ServerError.TRANSCODE_UNAVAILABLE -> R.string.ui_error_transcode_unavailable
    else -> R.string.ui_error_unknown
}
