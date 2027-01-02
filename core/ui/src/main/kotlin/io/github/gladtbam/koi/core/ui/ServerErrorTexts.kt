package io.github.gladtbam.koi.core.ui

import android.net.ConnectivityManager
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.gladtbam.koi.core.model.ServerDown
import io.github.gladtbam.koi.core.model.ServerError

/** 已登录后读取内容失败时的提示。令牌失效不在这里处理，会直接退回登录。 */
@Composable
fun ServerError.loadErrorText(): String {
    // 正在停下或者刚起来的服务器可能还有回应，只是什么都答不上来
    val down = LocalServerDown.current.takeIf { isTemporary }
    return if (down != null) stringResource(down.message()) else connectionText(loadErrorMessage())
}

/** 当前账号的服务器说过自己要重启或关闭、还没恢复时是哪一种。 */
val LocalServerDown = compositionLocalOf<ServerDown?> { null }

@StringRes
private fun ServerDown.message(): Int = when (this) {
    ServerDown.RESTARTING -> R.string.ui_error_server_restarting
    ServerDown.STOPPED -> R.string.ui_error_server_stopped
}

/** 连不上服务器时写明原因，登录前后都能用；是别的失败、看不出原因时用 [otherwise]。 */
@Composable
fun ServerError.connectionText(@StringRes otherwise: Int): String {
    val context = LocalContext.current
    // 电视没联网时，别的原因都是它引起的：域名找不到，局域网里的也等不到回应
    val offline = isUnreachable &&
        remember(this) { context.getSystemService(ConnectivityManager::class.java)?.activeNetwork == null }
    return stringResource(if (offline) R.string.ui_error_offline else connectionMessage() ?: otherwise)
}

@StringRes
private fun ServerError.connectionMessage(): Int? = when (this) {
    ServerError.HOST_NOT_FOUND -> R.string.ui_error_host_not_found
    ServerError.CONNECTION_REFUSED -> R.string.ui_error_connection_refused
    ServerError.NO_RESPONSE -> R.string.ui_error_no_response
    ServerError.PROXY_FAILED -> R.string.ui_error_proxy_failed
    ServerError.SERVER_DOWN -> R.string.ui_error_server_down
    else -> null
}

@StringRes
private fun ServerError.loadErrorMessage(): Int = when (this) {
    ServerError.UNREACHABLE -> R.string.ui_error_unreachable
    ServerError.SECURE_CONNECTION_FAILED -> R.string.ui_error_secure_connection
    ServerError.ITEM_NOT_FOUND -> R.string.ui_error_item_not_found
    ServerError.TRANSCODE_NOT_ALLOWED -> R.string.ui_error_transcode_not_allowed
    ServerError.TRANSCODE_UNAVAILABLE -> R.string.ui_error_transcode_unavailable
    else -> R.string.ui_error_unknown
}
