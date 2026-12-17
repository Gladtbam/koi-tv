package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.ServerError
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.exception.InvalidContentException
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.client.exception.SecureConnectionException
import org.jellyfin.sdk.api.client.exception.TimeoutException
import org.jellyfin.sdk.discovery.RecommendedServerIssue

/**
 * 把接口异常换成失败原因。
 *
 * @param unauthorized 服务器返回 401 时的含义：登录时是密码错误，发起快速连接时是功能没开启。
 */
internal fun ApiClientException.toServerError(
    unauthorized: ServerError = ServerError.INVALID_CREDENTIALS,
): ServerError = when (this) {
    is InvalidStatusException -> when (status) {
        401 -> unauthorized
        404 -> ServerError.NOT_A_SERVER
        else -> ServerError.UNKNOWN
    }
    is SecureConnectionException -> ServerError.SECURE_CONNECTION_FAILED
    is TimeoutException -> ServerError.UNREACHABLE
    is InvalidContentException -> ServerError.NOT_A_SERVER
    // 其余是网络层错误，例如连接被拒绝、域名解析失败
    else -> ServerError.UNREACHABLE
}

/**
 * 所有候选地址都不可用时，挑最能说明问题的原因。
 *
 * 只要有一个候选地址真的连上了服务器，它给出的原因（版本太旧、不是 Jellyfin）
 * 就比其他候选地址的“连不上”更有用。
 */
internal fun List<RecommendedServerIssue>.toServerError(): ServerError {
    val errors = map { issue ->
        when (issue) {
            is RecommendedServerIssue.UnsupportedServerVersion -> ServerError.UNSUPPORTED_VERSION
            is RecommendedServerIssue.InvalidProductName,
            RecommendedServerIssue.MissingVersion,
            -> ServerError.NOT_A_SERVER
            is RecommendedServerIssue.MissingSystemInfo -> when (val cause = issue.throwable) {
                is ApiClientException -> cause.toServerError()
                else -> ServerError.UNREACHABLE
            }
            is RecommendedServerIssue.SecureConnectionFailed -> ServerError.SECURE_CONNECTION_FAILED
            is RecommendedServerIssue.ServerUnreachable -> ServerError.UNREACHABLE
            else -> ServerError.UNKNOWN
        }
    }
    return ISSUE_PRIORITY.firstOrNull { it in errors } ?: ServerError.UNREACHABLE
}

private val ISSUE_PRIORITY = listOf(
    ServerError.UNSUPPORTED_VERSION,
    ServerError.NOT_A_SERVER,
    ServerError.SECURE_CONNECTION_FAILED,
    ServerError.UNREACHABLE,
    ServerError.UNKNOWN,
)
