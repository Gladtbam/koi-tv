package io.github.gladtbam.koi.server.jellyfin

import android.util.Log
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerRoutes
import io.github.gladtbam.koi.core.model.ServerTls
import io.github.gladtbam.koi.server.common.PUBLIC_INFO
import io.github.gladtbam.koi.server.common.ServerAt
import io.github.gladtbam.koi.server.common.answer
import io.github.gladtbam.koi.server.common.forServer
import io.github.gladtbam.koi.server.common.httpStatusError
import io.github.gladtbam.koi.server.common.redirectedBase
import io.github.gladtbam.koi.server.common.toConnectionError
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import javax.net.ssl.SSLException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * 不带令牌问一个地址上是哪台 Jellyfin，跟着重定向走，说出最后到了哪里。
 *
 * 不用 SDK 的 getPublicSystemInfo：它只给内容。服务器换了域名、旧域名转到新的上时，内容读得到，
 * 登录后的请求却都到不了，见 [io.github.gladtbam.koi.core.model.AddressCheck.Moved]。
 */
@Singleton
internal class JellyfinWhereabouts(private val http: OkHttpClient) {
    @Inject
    constructor(tls: ServerTls, routes: ServerRoutes) : this(OkHttpClient.Builder().forServer(tls, routes).build())

    suspend fun ask(baseUrl: String): ServerResult<ServerAt> = withContext(Dispatchers.IO) {
        val url = (baseUrl.trimEnd('/') + PUBLIC_INFO).toHttpUrlOrNull()
            ?: return@withContext ServerResult.Failure(ServerError.INVALID_ADDRESS)
        try {
            http.newCall(Request.Builder().url(url).build()).answer { response ->
                if (!response.isSuccessful) {
                    // 公开信息谁都能读：不是反向代理说服务器没有回应的话，就是这里没有 Jellyfin
                    val error = httpStatusError(response.code, ServerError.NOT_A_SERVER, ServerError.NOT_A_SERVER)
                    return@answer ServerResult.Failure(
                        if (error == ServerError.SERVER_DOWN) error else ServerError.NOT_A_SERVER,
                    )
                }
                val info = JSON.decodeFromString<PublicInfoDto>(response.body.string())
                // 没被转走时原样返回，不改用户填的写法
                val address = if (response.request.url == url) {
                    baseUrl
                } else {
                    redirectedBase(baseUrl, response.request.url.toString(), PUBLIC_INFO)
                }
                ServerResult.Success(ServerAt(info.id, address))
            }
        } catch (_: IllegalArgumentException) {
            // 地址上是网页或别的服务
            ServerResult.Failure(ServerError.NOT_A_SERVER)
        } catch (e: SSLException) {
            Log.w(TAG, "无法建立安全连接：${e.javaClass.simpleName}")
            ServerResult.Failure(ServerError.SECURE_CONNECTION_FAILED)
        } catch (e: IOException) {
            // 异常信息里可能有地址，只记类型
            Log.w(TAG, "问地址上是哪台服务器时连不上：${e.javaClass.simpleName}")
            ServerResult.Failure(e.toConnectionError())
        }
    }

    @Serializable
    private class PublicInfoDto(@SerialName("Id") val id: String? = null)

    private companion object {
        const val TAG = "JellyfinWhereabouts"
        val JSON = Json { ignoreUnknownKeys = true }
    }
}
