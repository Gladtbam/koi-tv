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
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.ServerError

/** 一个按钮：文字和点击动作。 */
data class StatusAction(val label: String, val onClick: () -> Unit)

/** 用户每信任一张服务器证书加一：还停在“证书无法验证”上的页面自动重试，不用再按一次。 */
val LocalTrustedCertificates = compositionLocalOf { 0 }

/**
 * 整页居中的提示，比如加载中、读取失败；有按钮时焦点放在第一个按钮上（只有第二个按钮时放在它上面）。
 * [loading] 是在加载：很快就好时读屏不念，免得打断页面的标题。
 * [takesFocus] 为 false 时不去要焦点：用户已经自己移到页面外面（左侧导航）了。
 */
@Composable
fun StatusMessage(
    text: String,
    modifier: Modifier = Modifier,
    primaryAction: StatusAction? = null,
    secondaryAction: StatusAction? = null,
    loading: Boolean = false,
    takesFocus: Boolean = true,
) {
    val primaryFocus = remember { FocusRequester() }
    val secondaryFocus = remember { FocusRequester() }
    if (primaryAction != null || secondaryAction != null) {
        // 同步来的、到点切换的主题可能在这时换上，页面重新挂上去，焦点会丢
        LaunchedEffect(KoiTheme.style) {
            if (!takesFocus) return@LaunchedEffect
            // 等一帧，按钮排好版、挂上请求器再要焦点
            withFrameNanos { }
            if (!primaryFocus.tryRequestFocus()) secondaryFocus.tryRequestFocus()
        }
    }
    if (text == stringResource(R.string.ui_error_secure_connection)) {
        val trusted = LocalTrustedCertificates.current
        val trustedBefore = remember { trusted }
        LaunchedEffect(trusted) { if (trusted != trustedBefore) primaryAction?.onClick?.invoke() }
    }
    Box(
        modifier = modifier.fillMaxSize().spokenNow(text, delayMillis = if (loading) LOADING_SPEECH_DELAY_MS else 300),
        contentAlignment = Alignment.Center,
    ) {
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
                    Button(onClick = action.onClick, modifier = Modifier.focusRequester(secondaryFocus)) {
                        Text(action.label)
                    }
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
