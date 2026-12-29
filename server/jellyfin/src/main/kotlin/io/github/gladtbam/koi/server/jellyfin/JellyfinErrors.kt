package io.github.gladtbam.koi.server.jellyfin

import android.util.Log
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.server.common.httpStatusError
import io.github.gladtbam.koi.server.common.isRefusedBeforeServer
import java.time.DateTimeException
import kotlin.coroutines.cancellation.CancellationException
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.exception.InvalidContentException
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.client.exception.SecureConnectionException
import org.jellyfin.sdk.api.client.exception.TimeoutException
import org.jellyfin.sdk.discovery.RecommendedServerIssue

/**
 * 调用 Jellyfin 接口，把 SDK 抛出的异常换成界面能显示的失败原因。取消协程的异常照常抛出。
 *
 * 参数含义同 [toServerError]。
 */
internal inline fun <T> callJellyfin(
    tag: String,
    unauthorized: ServerError = ServerError.INVALID_CREDENTIALS,
    notFound: ServerError = ServerError.NOT_A_SERVER,
    block: () -> ServerResult<T>,
): ServerResult<T> = try {
    block()
} catch (e: CancellationException) {
    // CancellationException 是 IllegalStateException 的子类，必须先单独放行
    throw e
} catch (e: ApiClientException) {
    Log.w(tag, "调用 Jellyfin 接口失败", e)
    ServerResult.Failure(e.toServerError(unauthorized, notFound))
} catch (e: IllegalStateException) {
    // 服务器返回的数据缺少必需的字段
    Log.w(tag, "Jellyfin 返回的数据不完整", e)
    ServerResult.Failure(ServerError.UNKNOWN)
} catch (e: IllegalArgumentException) {
    // 条目 ID 不是 Jellyfin 的格式，比如刚从 Emby 账号切换过来、页面还拿着 Emby 的 ID
    Log.w(tag, "参数不对", e)
    ServerResult.Failure(ServerError.UNKNOWN)
} catch (e: DateTimeException) {
    // 服务器返回的时间格式不对
    Log.w(tag, "Jellyfin 返回的时间读不出来", e)
    ServerResult.Failure(ServerError.UNKNOWN)
}

/**
 * 把接口异常换成失败原因。
 *
 * @param unauthorized 服务器返回 401 时的含义：登录时是密码错误，发起快速连接时是功能没开启，
 *   已登录后的请求是令牌失效。
 * @param notFound 服务器返回 404 时的含义：连接服务器时说明这个地址上不是 Jellyfin，
 *   已登录后的请求一般是条目不存在。
 */
internal fun ApiClientException.toServerError(
    unauthorized: ServerError = ServerError.INVALID_CREDENTIALS,
    notFound: ServerError = ServerError.NOT_A_SERVER,
): ServerError = when (this) {
    is InvalidStatusException -> httpStatusError(status, unauthorized, notFound)
    is SecureConnectionException -> ServerError.SECURE_CONNECTION_FAILED
    is TimeoutException -> ServerError.UNREACHABLE
    // 返回的不是预期的 JSON：连接时说明这个地址上不是 Jellyfin，登录后是服务器返回的数据不对
    is InvalidContentException -> if (notFound == ServerError.NOT_A_SERVER) {
        ServerError.NOT_A_SERVER
    } else {
        ServerError.UNKNOWN
    }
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
                is InvalidStatusException -> if (isRefusedBeforeServer(cause.status)) {
                    ServerError.NOT_A_SERVER
                } else {
                    cause.toServerError()
                }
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

/**
 * 去掉一个候选地址的问题里推出来的那一条：读不到服务器信息时，SDK 除了写明连不上，还会加一条“没有版本号”，
 * 照它算就成了“地址上不是 Jellyfin”。
 */
internal fun List<RecommendedServerIssue>.withoutImpliedIssues(): List<RecommendedServerIssue> {
    val noAnswer = any {
        it is RecommendedServerIssue.ServerUnreachable ||
            it is RecommendedServerIssue.SecureConnectionFailed ||
            it is RecommendedServerIssue.MissingSystemInfo
    }
    return if (noAnswer) filterNot { it == RecommendedServerIssue.MissingVersion } else this
}

private val ISSUE_PRIORITY = listOf(
    ServerError.UNSUPPORTED_VERSION,
    ServerError.NOT_A_SERVER,
    ServerError.SECURE_CONNECTION_FAILED,
    ServerError.UNREACHABLE,
    ServerError.UNKNOWN,
)
