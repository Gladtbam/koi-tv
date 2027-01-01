package io.github.gladtbam.koi.server.jellyfin

import android.content.ContextWrapper
import java.util.Collections
import org.jellyfin.sdk.Jellyfin
import org.jellyfin.sdk.JellyfinOptions
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.ApiClientFactory
import org.jellyfin.sdk.api.client.HttpClientOptions
import org.jellyfin.sdk.api.client.HttpMethod
import org.jellyfin.sdk.api.client.RawResponse
import org.jellyfin.sdk.api.client.util.UrlBuilder
import org.jellyfin.sdk.api.sockets.SocketApi
import org.jellyfin.sdk.api.sockets.SocketConnectionFactory
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo
import org.jellyfin.sdk.model.ServerVersion

/** 不联网的服务器：[requests] 记下每个请求的方法和地址（查询参数按名称排好，同名的保持原来的顺序），[respond] 按路径给出回应的 JSON。 */
internal class FakeJellyfinApi(private val respond: (path: String) -> String) {

    init {
        // 和 KoiJellyfin 一样，不然 SDK 写日志要 slf4j
        System.setProperty("kotlin-logging-to-android-native", "true")
    }

    val requests: MutableList<String> = Collections.synchronizedList(mutableListOf())

    /** 和 [requests] 一一对应的请求内容。 */
    val bodies: MutableList<Any?> = Collections.synchronizedList(mutableListOf())

    /** 给电视起的名字。 */
    var deviceName = "电视"

    val jellyfin = Jellyfin(
        JellyfinOptions(
            context = ContextWrapper(null),
            clientInfo = ClientInfo("Koi", "1.0.0"),
            deviceInfo = DeviceInfo("device", "电视"),
            apiClientFactory = ApiClientFactory { baseUrl, accessToken, clientInfo, deviceInfo, options, _ ->
                Client(baseUrl, accessToken, clientInfo, deviceInfo, options)
            }.named { deviceName },
            socketConnectionFactory = SocketConnectionFactory { _, _ -> error("测试里没有 WebSocket") },
            minimumServerVersion = ServerVersion(10, 0, 0, 0),
        ),
    )

    val clients = JellyfinClients(jellyfin) { deviceName }

    private inner class Client(
        override val baseUrl: String?,
        override val accessToken: String?,
        override val clientInfo: ClientInfo,
        override val deviceInfo: DeviceInfo,
        override val httpClientOptions: HttpClientOptions,
    ) : ApiClient() {
        override val webSocket: SocketApi get() = error("测试里没有 WebSocket")

        override fun update(baseUrl: String?, accessToken: String?, clientInfo: ClientInfo, deviceInfo: DeviceInfo) =
            Unit

        override suspend fun request(
            method: HttpMethod,
            pathTemplate: String,
            pathParameters: Map<String, Any?>,
            queryParameters: Map<String, Any?>,
            requestBody: Any?,
        ): RawResponse {
            val url =
                UrlBuilder.buildUrl("http://nas", pathTemplate, pathParameters, queryParameters)
                    .removePrefix("http://nas")
            val path = url.substringBefore('?')
            val query =
                url.substringAfter('?', "")
                    .split('&')
                    .filter { it.isNotEmpty() }
                    .sortedBy { it.substringBefore('=') }
                    .joinToString("&")
            requests += "$method $path $query".trim()
            bodies += requestBody
            return RawResponse(respond(path).toByteArray(), 200, emptyMap())
        }
    }
}
