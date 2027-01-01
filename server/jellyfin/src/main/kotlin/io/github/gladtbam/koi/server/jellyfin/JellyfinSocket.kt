package io.github.gladtbam.koi.server.jellyfin

import android.util.Log
import io.github.gladtbam.koi.core.model.ServerProxy
import io.github.gladtbam.koi.core.model.ServerRoutes
import io.github.gladtbam.koi.core.model.ServerTls
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.serverUrl
import io.github.gladtbam.koi.server.common.HTTP_UNAUTHORIZED
import io.github.gladtbam.koi.server.common.NetworkReturns
import io.github.gladtbam.koi.server.common.ReconnectPace
import io.github.gladtbam.koi.server.common.ReconnectWait
import io.github.gladtbam.koi.server.common.forServerSocket
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.jellyfin.sdk.api.client.util.ApiSerializer
import org.jellyfin.sdk.model.api.ForceKeepAliveMessage
import org.jellyfin.sdk.model.api.InboundKeepAliveMessage
import org.jellyfin.sdk.model.api.OutboundKeepAliveMessage
import org.jellyfin.sdk.model.api.OutboundWebSocketMessage
import org.jellyfin.sdk.model.api.ServerRestartingMessage
import org.jellyfin.sdk.model.api.ServerShuttingDownMessage

internal sealed interface JellyfinSocketEvent {
    data object Connected : JellyfinSocketEvent

    data class Message(val message: OutboundWebSocketMessage) : JellyfinSocketEvent
}

/**
 * 和 Jellyfin 服务器的 WebSocket 连接，手机遥控和一起看共用一条。
 *
 * 不用 SDK 自带的连接：SDK（1.9.4，主分支也一样）把收到的每条消息写进一个 StateFlow，
 * 两条消息挨着到时，前一条还没被读到就被后一条盖掉了。一起看的“已加入”和播放列表、
 * 组的状态和指令都是同时发来的，丢一条组就乱了。这里每条消息按收到的顺序放进不限长度的队列。
 *
 * 有人收集时才连接，最后一个收集者走后过一会儿断开。断了等一会儿重连；令牌失效（401）时不再重连。
 * 一直连不上时越等越久，电视的网络恢复时不等，马上重连（[ReconnectWait]）。服务器发来 ForceKeepAlive 后按它给的间隔的一半发 KeepAlive。
 */
@Singleton
internal class JellyfinSocket @Inject constructor(
    private val clients: JellyfinClients,
    tls: ServerTls,
    private val routes: ServerRoutes,
    private val network: NetworkReturns,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // 连接上之后没有读超时，靠心跳发现断线
    private val http = OkHttpClient.Builder()
        .forServerSocket(tls, routes)
        .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS)
        .pingInterval(PING_INTERVAL_SECONDS, TimeUnit.SECONDS)
        .build()

    /** 换令牌、换地址、换代理都要重新连，所以都有。 */
    private data class ConnectionKey(
        val account: String,
        val token: String,
        val address: String,
        val proxy: ServerProxy?,
    )

    /**
     * 大家共用的一条连接。[deviceName] 是电视现在的名字，服务器按连接上的名字显示它，改了就重新连。
     * 改名不能另开一条：服务器把两条都算到同一个会话上，消息只发给其中一条，没跟着换的收集者就收不到了。
     */
    private class Connection(val events: SharedFlow<JellyfinSocketEvent>, val deviceName: MutableStateFlow<String>)

    private val connections = HashMap<ConnectionKey, Connection>()

    /** [session] 的连接上收到的消息（心跳除外），按收到的顺序。同一个会话的几个收集者共用一条连接。 */
    fun messages(session: Session): Flow<OutboundWebSocketMessage> =
        events(session).mapNotNull { (it as? JellyfinSocketEvent.Message)?.message }

    /** 同 [messages]，另外每次连上（包括断线后重连）时有一个 [JellyfinSocketEvent.Connected]。 */
    @Synchronized
    fun events(session: Session): Flow<JellyfinSocketEvent> {
        val address = session.server.baseUrl
        val key = ConnectionKey(
            account = session.key,
            token = session.accessToken,
            address = address,
            proxy = serverUrl(address)?.let(routes::proxyFor),
        )
        val name = clients.client(session).deviceInfo.name
        val connection = connections.getOrPut(key) {
            val deviceName = MutableStateFlow(name)
            val events = connection(session, deviceName)
            Connection(events.shareIn(scope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS)), deviceName)
        }
        // 改名后遥控会重新来要一次（RemoteControl.start），这时让连接换成新的名字
        connection.deviceName.value = name
        return connection.events
    }

    private fun connection(session: Session, deviceName: StateFlow<String>): Flow<JellyfinSocketEvent> = channelFlow {
        val reconnect = ReconnectWait(ReconnectPace(RETRY_MIN_MS), network, this)
        while (isActive) {
            val closed = CompletableDeferred<Int?>()
            var keepAlive: Job? = null
            reconnect.onConnecting()
            val name = deviceName.value
            val request = Request.Builder()
                .url(clients.client(session).createUrl(SOCKET_PATH))
                // 和 HTTP 请求一样的登录请求头：服务器按它把这条连接算到 Koi 的会话上
                .header(AUTHORIZATION, clients.authorizationHeader(session))
                .build()
            val socket = http.newWebSocket(
                request,
                object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        Log.i(TAG, "已连上服务器")
                        trySend(JellyfinSocketEvent.Connected)
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        val message = try {
                            ApiSerializer.decodeSocketMessage(text)
                        } catch (e: IllegalArgumentException) {
                            // 服务器比 SDK 新时可能发来不认识的消息，跳过
                            Log.w(TAG, "读不懂服务器的一条消息：${e.javaClass.simpleName}")
                            return
                        }
                        when (message) {
                            is ForceKeepAliveMessage -> {
                                keepAlive?.cancel()
                                val interval = (message.data * 1000L / 2).coerceAtLeast(KEEP_ALIVE_MIN_MS)
                                keepAlive = launch {
                                    while (isActive) {
                                        webSocket.send(KEEP_ALIVE)
                                        delay(interval)
                                    }
                                }
                            }
                            is OutboundKeepAliveMessage -> Unit
                            else -> {
                                if (message is ServerRestartingMessage || message is ServerShuttingDownMessage) {
                                    reconnect.onGoingDown()
                                }
                                // 队列不限长度，放得进去
                                trySend(JellyfinSocketEvent.Message(message))
                            }
                        }
                    }

                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        webSocket.close(CLOSE_NORMAL, null)
                    }

                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                        closed.complete(null)
                    }

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        Log.w(TAG, "连接断开：${t.javaClass.simpleName}，状态码 ${response?.code}")
                        closed.complete(response?.code)
                    }
                },
            )
            val renamed = launch {
                deviceName.first { it != name }
                closed.complete(null)
            }
            try {
                if (closed.await() == HTTP_UNAUTHORIZED && !clients.refusedBeforeServer(session)) {
                    reconnect.stop()
                    return@channelFlow
                }
            } finally {
                renamed.cancel()
                keepAlive?.cancel()
                socket.cancel()
            }
            if (deviceName.value == name) reconnect.await()
        }
    }.buffer(Channel.UNLIMITED)

    private companion object {
        const val TAG = "JellyfinSocket"
        const val SOCKET_PATH = "/socket"
        const val AUTHORIZATION = "Authorization"
        const val CONNECT_TIMEOUT_SECONDS = 10L
        const val PING_INTERVAL_SECONDS = 30L
        const val STOP_TIMEOUT_MS = 5_000L
        const val RETRY_MIN_MS = 2_000L
        const val KEEP_ALIVE_MIN_MS = 5_000L
        const val CLOSE_NORMAL = 1000
        val KEEP_ALIVE: String = ApiSerializer.encodeSocketMessage(InboundKeepAliveMessage())
    }
}
