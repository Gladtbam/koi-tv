package io.github.gladtbam.koi.server.jellyfin

import android.util.Log
import io.github.gladtbam.koi.core.model.AddressCheck
import io.github.gladtbam.koi.core.model.DiscoveredServer
import io.github.gladtbam.koi.core.model.QuickConnectState
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.losesEncryption
import io.github.gladtbam.koi.server.common.checkCandidates
import io.github.gladtbam.koi.server.common.withDefaultPort
import javax.inject.Inject
import javax.inject.Singleton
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
import org.jellyfin.sdk.discovery.RecommendedServerInfo
import org.jellyfin.sdk.discovery.RecommendedServerInfoScore
import org.jellyfin.sdk.model.api.AuthenticationResult

/*
 * 设备 ID 由 SDK 按 ANDROID_ID 生成，几个账号共用。Jellyfin 登录时只注销同一个用户在这台设备上的旧令牌，
 * 同一台服务器上的两个账号互不影响（见服务器的 SessionManager.GetAuthorizationToken）。
 */

@Singleton
internal class JellyfinAuthenticator @Inject constructor(
    private val jellyfin: Jellyfin,
    private val approval: QuickConnectApproval,
    private val whereabouts: JellyfinWhereabouts,
) : ServerAuthenticator {

    override fun discoverLocalServers(): Flow<DiscoveredServer> = jellyfin.discovery.discoverLocalServers()
        .map { DiscoveredServer(id = it.id, name = it.name, address = it.address) }
        .flowOn(Dispatchers.IO)

    override suspend fun connect(address: String): ServerResult<ServerInfo> = withContext(Dispatchers.IO) {
        callJellyfin(TAG) {
            val candidates = jellyfin.discovery.getRecommendedServers(address.trim())
            // 无法解析的地址不会抛异常，只是得不到任何候选地址
            if (candidates.isEmpty()) return@callJellyfin ServerResult.Failure(ServerError.INVALID_ADDRESS)
            // SDK 会把地址补全成多个候选（http/https、默认端口）
            val best = candidates.best() ?: afterRedirect(candidates)
                ?: return@callJellyfin ServerResult.Failure(
                    candidates.flatMap { it.issues.toList().withoutImpliedIssues() }.toServerError(),
                )

            val systemInfo = best.systemInfo.getOrNull()
                ?: return@callJellyfin ServerResult.Failure(ServerError.NOT_A_SERVER)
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

    override suspend fun checkAddress(server: ServerInfo, address: String): AddressCheck = withContext(Dispatchers.IO) {
        checkCandidates(server.id, withDefaultPort(address), whereabouts::ask)
    }

    /**
     * SDK 试地址时不跟重定向，用户填的是转到新域名的旧域名时一个都用不了。
     * 看看转到了哪里，再让它试那里，以后直接用新的。从 https 转到 http 的不用：密码会明文发送。
     */
    private suspend fun afterRedirect(candidates: Collection<RecommendedServerInfo>): RecommendedServerInfo? =
        candidates.redirecting().firstNotNullOfOrNull { address ->
            val found = withTimeoutOrNull(WHEREABOUTS_TIMEOUT) { whereabouts.ask(address) } as? ServerResult.Success
            val reached = found?.value?.address ?: return@firstNotNullOfOrNull null
            jellyfin.discovery.getRecommendedServers(reached).filterNot { losesEncryption(address, it.address) }.best()
        }

    override suspend fun authenticateByName(
        server: ServerInfo,
        username: String,
        password: String,
    ): ServerResult<Session> = withContext(Dispatchers.IO) {
        callJellyfin(TAG) {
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

    override suspend fun approveQuickConnect(session: Session, code: String): ServerResult<Boolean> =
        when (val answer = approval.send(session, code)) {
            ApprovalAnswer.APPROVED -> ServerResult.Success(true)
            ApprovalAnswer.UNKNOWN_CODE -> ServerResult.Success(false)
            // 关了快速连接和令牌失效都是 401，再问一次才分得清
            ApprovalAnswer.UNAUTHORIZED -> ServerResult.Failure(
                if (isQuickConnectEnabled(session.server)) {
                    ServerError.SESSION_EXPIRED
                } else {
                    ServerError.QUICK_CONNECT_DISABLED
                },
            )
            ApprovalAnswer.UNREACHABLE -> ServerResult.Failure(ServerError.UNREACHABLE)
            ApprovalAnswer.UNEXPECTED -> ServerResult.Failure(ServerError.UNKNOWN)
        }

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

    private companion object {
        const val TAG = "JellyfinAuthenticator"
        val QUICK_CONNECT_POLL_INTERVAL = 5.seconds
        val LOGOUT_TIMEOUT = 5.seconds
        val WHEREABOUTS_TIMEOUT = 5.seconds
    }
}

/**
 * 能用的候选里先选 https 的，再选评分最高、响应最快的；都不能用时为 null。
 * SDK 的评分不分 http 和 https，只按快慢选的话往往选中 http，之后密码和令牌都不加密。
 */
internal fun Collection<RecommendedServerInfo>.best(): RecommendedServerInfo? = this
    .filter { it.score != RecommendedServerInfoScore.BAD }
    .minWithOrNull(
        compareBy({ !it.address.startsWith("https://", ignoreCase = true) }, { it.score.ordinal }, { it.responseTime }),
    )

/** 回答要转到别处的候选地址，先 https 的。 */
internal fun Collection<RecommendedServerInfo>.redirecting(): List<String> = this
    .filter { (it.systemInfo.exceptionOrNull() as? InvalidStatusException)?.status in 300..399 }
    .map { it.address }
    .sortedBy { !it.startsWith("https://", ignoreCase = true) }

internal fun AuthenticationResult.toSession(server: ServerInfo): Session {
    val user = checkNotNull(user) { "登录结果里没有用户信息" }
    return Session(
        server = server,
        userId = user.id.toString(),
        userName = user.name.orEmpty(),
        accessToken = checkNotNull(accessToken) { "登录结果里没有访问令牌" },
    )
}
