package io.github.gladtbam.koi.server.common

import io.github.gladtbam.koi.core.model.ProxyType
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerHeader
import io.github.gladtbam.koi.core.model.ServerProxy
import io.github.gladtbam.koi.core.model.ServerRoutes
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.NoRouteToHostException
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ConnectionErrorsTest {

    private val sockets = mutableListOf<ServerSocket>()
    private var proxy: ServerProxy? = null

    private val routes = object : ServerRoutes {
        override fun headersFor(server: URL, current: URL) = emptyList<ServerHeader>()
        override fun proxyFor(server: URL) = proxy
    }

    private val client = OkHttpClient.Builder().through(routes)
        .connectTimeout(2, TimeUnit.SECONDS).readTimeout(300, TimeUnit.MILLISECONDS).build()

    @After
    fun tearDown() = sockets.forEach { it.close() }

    /** 每来一个连接交给 [answer]，返回端口。 */
    private fun listen(answer: (Socket) -> Unit): Int {
        val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
        sockets += server
        thread(isDaemon = true) {
            while (!server.isClosed) {
                try {
                    server.accept().use(answer)
                } catch (_: IOException) {
                    // 测试结束了，或者对方先断开
                }
            }
        }
        return server.localPort
    }

    private fun error(url: String): ServerError = assertThrows(IOException::class.java) {
        client.newCall(Request.Builder().url(url).build()).execute().close()
    }.toConnectionError()

    private fun Socket.reply(text: String) {
        getInputStream().read(ByteArray(4096))
        getOutputStream().write(text.toByteArray())
    }

    @Test
    fun `真的去连，说出原因`() {
        assertEquals(ServerError.CONNECTION_REFUSED, error("http://127.0.0.1:${CLOSED_PORT}/"))
        assertEquals(ServerError.HOST_NOT_FOUND, error("http://koi-test.invalid/"))
        val silent = listen { Thread.sleep(2_000) }
        assertEquals(ServerError.NO_RESPONSE, error("http://127.0.0.1:$silent/"))
        // 连上了，没说完就断开：看不出原因
        val broken = listen { it.reply("HTTP/1.1 200 OK\r\nContent") }
        assertEquals(ServerError.UNREACHABLE, error("http://127.0.0.1:$broken/"))
    }

    @Test
    fun `经过代理时，没接通都算代理的问题`() {
        for (type in ProxyType.entries) {
            proxy = ServerProxy(type, "127.0.0.1", CLOSED_PORT)
            assertEquals("$type", ServerError.PROXY_FAILED, error("https://nas.example.com/"))
            proxy = ServerProxy(type, "koi-proxy.invalid", 1080)
            assertEquals("$type", ServerError.PROXY_FAILED, error("https://nas.example.com/"))
        }
        // 密码不对，和代理说接不通服务器
        for (status in listOf("407 Proxy Authentication Required", "502 Bad Gateway")) {
            val port = listen { it.reply("HTTP/1.1 $status\r\nContent-Length: 0\r\nConnection: close\r\n\r\n") }
            proxy = ServerProxy(ProxyType.HTTP, "127.0.0.1", port)
            assertEquals(status, ServerError.PROXY_FAILED, error("https://nas.example.com/"))
        }
        val socks = listen {
            it.getInputStream().read(ByteArray(64))
            it.getOutputStream().write(byteArrayOf(5, 0xFF.toByte()))
        }
        proxy = ServerProxy(ProxyType.SOCKS5, "127.0.0.1", socks)
        assertEquals(ServerError.PROXY_FAILED, error("https://nas.example.com/"))
        // 代理接通了，是服务器不回应
        val silent = listen { Thread.sleep(2_000) }
        proxy = ServerProxy(ProxyType.HTTP, "127.0.0.1", silent)
        assertEquals(ServerError.NO_RESPONSE, error("http://nas.example.com/"))
    }

    @Test
    fun `安卓系统的写法`() {
        fun failed(reason: String) =
            ConnectException("Failed to connect to /10.0.0.2:8096").apply { initCause(ConnectException(reason)) }
        assertEquals(
            ServerError.CONNECTION_REFUSED,
            failed("failed to connect to /10.0.0.2: connect failed: ECONNREFUSED (Connection refused)")
                .toConnectionError(),
        )
        assertEquals(
            ServerError.NO_RESPONSE,
            SocketTimeoutException("failed to connect to /10.0.0.2 after 10000ms").toConnectionError(),
        )
        // 局域网里那台设备没开机
        assertEquals(ServerError.NO_RESPONSE, NoRouteToHostException("No route to host").toConnectionError())
        assertEquals(
            ServerError.UNREACHABLE,
            failed("connect failed: ENETUNREACH (Network is unreachable)").toConnectionError(),
        )
        assertEquals(ServerError.UNREACHABLE, SocketException("Connection reset").toConnectionError())
    }

    @Test
    fun `几个 IP 地址都连不上时，看后面那个说得清的`() {
        val first = ConnectException("connect failed: ENETUNREACH (Network is unreachable)")
        first.addSuppressed(ConnectException("connect failed: ECONNREFUSED (Connection refused)"))
        assertEquals(ServerError.CONNECTION_REFUSED, first.toConnectionError())
    }
}

/**
 * 系统保留、没有程序监听的端口，连它一定被拒绝。不要借一个空闲端口再放掉：几个模块的测试同时在跑，别的测试可能马上拿去用。
 */
internal const val CLOSED_PORT = 1
