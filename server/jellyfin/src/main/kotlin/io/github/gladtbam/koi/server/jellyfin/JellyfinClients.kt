package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.Jellyfin
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.util.AuthorizationHeaderBuilder

/** 登录后各个服务共用的 API 客户端和请求方式。 */
@Singleton
internal class JellyfinClients @Inject constructor(
    private val jellyfin: Jellyfin,
) {
    private var cachedClient: Pair<Session, ApiClient>? = null

    /** 同一个会话复用一个客户端；换了账号或令牌就新建一个。 */
    @Synchronized
    fun client(session: Session): ApiClient {
        cachedClient?.let { (cachedSession, client) -> if (cachedSession == session) return client }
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

    /** 已登录后的请求，在 IO 线程上执行：401 表示令牌失效，404 按 [notFound] 处理。 */
    suspend fun <T> call(
        session: Session,
        tag: String,
        notFound: ServerError = ServerError.UNKNOWN,
        block: suspend (ApiClient) -> ServerResult<T>,
    ): ServerResult<T> = withContext(Dispatchers.IO) {
        callJellyfin(tag, unauthorized = ServerError.SESSION_EXPIRED, notFound = notFound) {
            block(client(session))
        }
    }
}
