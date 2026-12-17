package io.github.gladtbam.koi.server.jellyfin

import android.util.Log
import io.github.gladtbam.koi.core.model.DiscoveredServer
import io.github.gladtbam.koi.core.model.QuickConnectState
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.sdk.Jellyfin
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.client.extensions.authenticateUserByName
import org.jellyfin.sdk.api.client.extensions.authenticateWithQuickConnect
import org.jellyfin.sdk.api.client.extensions.authenticationApi
import org.jellyfin.sdk.api.client.extensions.sessionApi
import org.jellyfin.sdk.discovery.RecommendedServerInfoScore
import org.jellyfin.sdk.model.api.AuthenticationResult

/*
 * 设备 ID 由 SDK 按 ANDROID_ID 生成，所有用户共用。Jellyfin 会让同一设备 ID 的旧令牌失效，
 * 现在只保留一个当前会话所以没有影响；以后做多账号切换时，要按用户区分设备 ID。
 */

@Singleton
class JellyfinAuthenticator @Inject constructor(
    private val jellyfin: Jellyfin,
) : ServerAuthenticator {

    override fun discoverLocalServers(): Flow<DiscoveredServer> =
        jellyfin.discovery.discoverLocalServers()
            .map { DiscoveredServer(id = it.id, name = it.name, address = it.address) }
            .flowOn(Dispatchers.IO)

    override suspend fun connect(address: String): ServerResult<ServerInfo> = withContext(Dispatchers.IO) {
        callServer {
            val candidates = jellyfin.discovery.getRecommendedServers(address.trim())
            // 无法解析的地址不会抛异常，只是得不到任何候选地址
            if (candidates.isEmpty()) return@callServer ServerResult.Failure(ServerError.INVALID_ADDRESS)
            // SDK 会把地址补全成多个候选（http/https、默认端口），选评分最高、响应最快的
            val best = candidates
                .filter { it.score != RecommendedServerInfoScore.BAD }
                .minWithOrNull(compareBy({ it.score.ordinal }, { it.responseTime }))
                ?: return@callServer ServerResult.Failure(candidates.flatMap { it.issues }.toServerError())

            val systemInfo = best.systemInfo.getOrNull()
                ?: return@callServer ServerResult.Failure(ServerError.NOT_A_SERVER)
            ServerResult.Success(
                ServerInfo(
                    id = systemInfo.id ?: best.address,
                    name = systemInfo.serverName?.takeIf { it.isNotBlank() } ?: best.address,
                    version = systemInfo.version.orEmpty(),
                    type = ServerType.JELLYFIN,
                    baseUrl = best.address,
                ),
            )
        }
    }

    override suspend fun authenticateByName(
        server: ServerInfo,
        username: String,
        password: String,
    ): ServerResult<Session> = withContext(Dispatchers.IO) {
        callServer {
            val api = jellyfin.createApi(baseUrl = server.baseUrl)
            val result = api.authenticationApi.authenticateUserByName(username, password).content
            ServerResult.Success(result.toSession(server))
        }
    }

    override suspend fun isQuickConnectEnabled(server: ServerInfo): Boolean = withContext(Dispatchers.IO) {
        try {
            jellyfin.createApi(baseUrl = server.baseUrl).authenticationApi.getQuickConnectEnabled().content
        } catch (e: ApiClientException) {
            Log.w(TAG, "查询快速连接是否开启失败", e)
            false
        }
    }

    override fun quickConnect(server: ServerInfo): Flow<QuickConnectState> = flow {
        // 发起和换取令牌必须用同一个客户端，服务器按设备 ID 对应
        val auth = jellyfin.createApi(baseUrl = server.baseUrl).authenticationApi
        while (true) {
            var state = auth.initiateQuickConnect().content
            emit(QuickConnectState.WaitingForApproval(state.code))
            var expired = false
            while (!state.authenticated) {
                delay(QUICK_CONNECT_POLL_INTERVAL)
                state = try {
                    auth.getQuickConnectState(state.secret).content
                } catch (e: InvalidStatusException) {
                    // 代码过期后服务器返回 404，换个新代码继续等
                    if (e.status != 404) throw e
                    expired = true
                    break
                }
            }
            if (expired) continue

            val result = auth.authenticateWithQuickConnect(state.secret).content
            emit(QuickConnectState.Authorized(result.toSession(server)))
            return@flow
        }
    }.catch { e ->
        val error = when (e) {
            // 发起快速连接时返回 401 表示服务器没有开启这个功能
            is ApiClientException -> e.toServerError(unauthorized = ServerError.QUICK_CONNECT_DISABLED)
            // 服务器返回的登录结果缺字段
            is IllegalStateException -> ServerError.UNKNOWN
            else -> throw e
        }
        Log.w(TAG, "快速连接失败", e)
        emit(QuickConnectState.Failed(error))
    }.flowOn(Dispatchers.IO)

    override suspend fun logout(session: Session) {
        withContext(Dispatchers.IO) {
            withTimeoutOrNull(LOGOUT_TIMEOUT) {
                try {
                    jellyfin.createApi(baseUrl = session.server.baseUrl, accessToken = session.accessToken)
                        .sessionApi
                        .reportSessionEnded()
                } catch (e: ApiClientException) {
                    // 服务器连不上也照样退出，本地会话照常删除
                    Log.w(TAG, "通知服务器注销会话失败", e)
                }
            }
        }
    }

    /** 把 SDK 抛出的异常换成界面能显示的原因，取消协程的异常照常抛出。 */
    private inline fun <T> callServer(block: () -> ServerResult<T>): ServerResult<T> = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: ApiClientException) {
        Log.w(TAG, "调用 Jellyfin 接口失败", e)
        ServerResult.Failure(e.toServerError())
    } catch (e: IllegalStateException) {
        // 服务器返回的数据缺字段
        Log.w(TAG, "Jellyfin 返回的数据不完整", e)
        ServerResult.Failure(ServerError.UNKNOWN)
    }

    private companion object {
        const val TAG = "JellyfinAuthenticator"
        val QUICK_CONNECT_POLL_INTERVAL = 5.seconds
        val LOGOUT_TIMEOUT = 5.seconds
    }
}

internal fun AuthenticationResult.toSession(server: ServerInfo): Session {
    val user = checkNotNull(user) { "登录结果里没有用户信息" }
    return Session(
        server = server,
        userId = user.id.toString(),
        userName = user.name.orEmpty(),
        accessToken = checkNotNull(accessToken) { "登录结果里没有访问令牌" },
    )
}
