package io.github.gladtbam.koi.feature.login

import androidx.annotation.StringRes
import io.github.gladtbam.koi.core.model.ServerError

@StringRes
internal fun ServerError.messageRes(): Int = when (this) {
    ServerError.INVALID_ADDRESS -> R.string.login_error_invalid_address
    // 看得出原因的由 connectionText 写明，这里只用来兜底
    ServerError.UNREACHABLE,
    ServerError.HOST_NOT_FOUND,
    ServerError.CONNECTION_REFUSED,
    ServerError.NO_RESPONSE,
    ServerError.PROXY_FAILED,
    ServerError.SERVER_DOWN,
    -> R.string.login_error_unreachable
    ServerError.SECURE_CONNECTION_FAILED -> R.string.login_error_secure_connection
    ServerError.NOT_A_SERVER -> R.string.login_error_not_a_server
    ServerError.UNSUPPORTED_VERSION -> R.string.login_error_unsupported_version
    ServerError.INVALID_CREDENTIALS -> R.string.login_error_invalid_credentials
    ServerError.QUICK_CONNECT_DISABLED -> R.string.login_error_quick_connect_disabled
    ServerError.SESSION_EXPIRED -> R.string.login_error_session_expired
    ServerError.NOT_SAVED -> R.string.login_error_not_saved
    // 登录页不会读条目、不会转码、不会上传日志、不会搜字幕，不会遇到
    ServerError.ITEM_NOT_FOUND,
    ServerError.TRANSCODE_NOT_ALLOWED,
    ServerError.TRANSCODE_UNAVAILABLE,
    ServerError.CLIENT_LOG_DISABLED,
    ServerError.NOT_SUPPORTED,
    ServerError.NOT_ALLOWED,
    -> R.string.login_error_unknown
    ServerError.UNKNOWN -> R.string.login_error_unknown
}
