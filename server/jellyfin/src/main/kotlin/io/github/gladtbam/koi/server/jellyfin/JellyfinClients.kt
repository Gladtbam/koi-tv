package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.DeviceName
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.errorOrNull
import io.github.gladtbam.koi.server.common.isRefusedBeforeServer
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.Jellyfin
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.client.extensions.systemApi
import org.jellyfin.sdk.api.client.extensions.userApi
import org.jellyfin.sdk.api.client.util.AuthorizationHeaderBuilder

/** 登录后各个服务共用的 API 客户端和请求方式。 */
@Singleton
internal class JellyfinClients @Inject constructor(
    private val jellyfin: Jellyfin,
    private val deviceName: DeviceName,
) {
    private var cachedClient: Pair<Session, ApiClient>? = null

    /** 同一个会话复用一个客户端；换了账号或令牌、给电视改了名就新建一个。 */
    @Synchronized
    fun client(session: Session): ApiClient {
        cachedClient?.let { (cachedSession, client) ->
            if (cachedSession == session && client.deviceInfo.name == deviceName.current()) return client
        }
        return jellyfin.createApi(baseUrl = session.server.baseUrl, accessToken = session.accessToken)
            .also { cachedClient = session to it }
    }

    /**
     * 不经过 SDK 的请求（播放器直接拉视频和字幕）用的登录请求头。
     * 设备 ID 必须和登录时一致，令牌是绑定在设备上的。
     */
    fun authorizationHeader(session: Session): String {
        val client = client(session)
        return AuthorizationHeaderBuilder.buildHeader(
            clientName = client.clientInfo.name,
            clientVersion = client.clientInfo.version,
            deviceId = client.deviceInfo.id,
            deviceName = client.deviceInfo.name,
            accessToken = session.accessToken,
        )
    }

    /**
     * 已登录后的请求，在 IO 线程上执行：401 表示令牌失效，404 按 [notFound] 处理。
     *
     * 回 401 的不都是令牌失效，弄错了账号就会退出登录，所以先弄清：服务器前面的代理拒绝时也回 401，
     * 见 [refusedBeforeServer]；这个账号不能看、不能删的条目，Jellyfin 回的也是 401，这时失败为 [ServerError.NOT_ALLOWED]。
     */
    suspend fun <T> call(
        session: Session,
        tag: String,
        notFound: ServerError = ServerError.UNKNOWN,
        block: suspend (ApiClient) -> ServerResult<T>,
    ): ServerResult<T> = withContext(Dispatchers.IO) {
        val result = callJellyfin(tag, unauthorized = ServerError.SESSION_EXPIRED, notFound = notFound) {
            block(client(session))
        }
        when {
            result.errorOrNull != ServerError.SESSION_EXPIRED -> result
            refusedBeforeServer(session) -> ServerResult.Failure(ServerError.UNKNOWN)
            isSignedIn(session) -> ServerResult.Failure(ServerError.NOT_ALLOWED)
            else -> result
        }
    }

    /** 令牌还能用。连不上时不知道，当作不能用。 */
    private suspend fun isSignedIn(session: Session): Boolean = try {
        client(session).userApi.getCurrentUser()
        true
    } catch (_: ApiClientException) {
        false
    }

    /** 不带令牌读服务器的公开信息，看是不是连这个也不让，见 [isRefusedBeforeServer]。连不上时不知道，当作不是。 */
    suspend fun refusedBeforeServer(session: Session): Boolean = try {
        jellyfin.createApi(baseUrl = session.server.baseUrl).systemApi.getPublicSystemInfo()
        false
    } catch (e: InvalidStatusException) {
        isRefusedBeforeServer(e.status)
    } catch (_: ApiClientException) {
        false
    }
}
