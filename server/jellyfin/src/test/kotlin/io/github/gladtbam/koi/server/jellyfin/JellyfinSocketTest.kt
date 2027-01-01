package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.KnownServerRoutes
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerTls
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.unused
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.Collections
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** 几个收集者共用一条连接，用真的 WebSocket。 */
class JellyfinSocketTest {

    private val server = SocketServer()
    private val scope = CoroutineScope(Dispatchers.Default)
    private val session = Session(
        server = ServerInfo("server", "NAS", "12.4.0", baseUrl = server.address, type = ServerType.JELLYFIN),
        userId = "7289ed1e788affa6b5ed5f4690d32ff4",
        userName = "koi",
        accessToken = "token",
    )
    private val api = FakeJellyfinApi { "" }
    private val socket = JellyfinSocket(api.clients, tls(), KnownServerRoutes(emptyList())) { emptyFlow() }

    @After
    fun tearDown() {
        scope.cancel()
        server.close()
    }

    /** 收到的事件个数。 */
    private fun collect(): AtomicInteger {
        val connected = AtomicInteger()
        scope.launch { socket.events(session).collect { connected.incrementAndGet() } }
        return connected
    }

    @Test
    fun `给电视改名后大家共用的那条连接换成新名字，旧的关掉，不会同时有两条`() {
        val remote = collect()
        val group = collect()
        await("两个收集者都连上") { remote.get() == 1 && group.get() == 1 }
        assertEquals(1, server.names.size)
        assertSame(socket.events(session), socket.events(session))

        // 只有遥控在改名后重新来要
        api.deviceName = "客厅"
        socket.events(session)

        await("一起看也跟着连到新的上") { group.get() == 2 && remote.get() == 2 }
        await("旧的关掉了") { server.open.get() == 1 }
        assertEquals(2, server.names.size)
        assertTrue(server.names.last(), server.names.last().contains("Device=\"%E5%AE%A2%E5%8E%85\""))
    }

    private fun await(what: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + WAIT_NANOS
        while (!condition()) {
            assertTrue("$what，名字 ${server.names}，开着 ${server.open}", System.nanoTime() < deadline)
            Thread.sleep(10)
        }
    }

    private fun tls(): ServerTls {
        val trust = object : X509TrustManager by unused() {
            override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
        }
        return object : ServerTls {
            override val socketFactory =
                SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }.socketFactory
            override val trustManager = trust
            override val hostnameVerifier = HostnameVerifier { _, _ -> false }
        }
    }

    /** 只会接受 WebSocket 连接的服务器，连上后什么也不发。 */
    private class SocketServer : AutoCloseable {
        /** 每条连接的登录请求头，里面有电视的名字。 */
        val names = CopyOnWriteArrayList<String>()
        val open = AtomicInteger()
        private val listener = ServerSocket(0, 10, InetAddress.getLoopbackAddress())
        private val sockets = Collections.synchronizedList(mutableListOf<Socket>())
        val address = "http://127.0.0.1:${listener.localPort}"

        init {
            thread(isDaemon = true) {
                while (true) {
                    val socket = runCatching { listener.accept() }.getOrNull() ?: break
                    sockets += socket
                    thread(isDaemon = true) { runCatching { serve(socket) } }
                }
            }
        }

        private fun serve(socket: Socket) {
            val lines = socket.getInputStream().bufferedReader().let { reader ->
                generateSequence(reader::readLine).takeWhile(String::isNotEmpty).toList()
            }
            val headers = lines.drop(1).associate { it.substringBefore(": ").lowercase() to it.substringAfter(": ") }
            names += headers.getValue("authorization")
            val key = headers.getValue("sec-websocket-key") + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
            val accept =
                Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest(key.toByteArray()))
            open.incrementAndGet()
            try {
                socket.getOutputStream().write(
                    "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                        .plus("Sec-WebSocket-Accept: $accept\r\n\r\n").toByteArray(),
                )
                while (socket.getInputStream().read() >= 0) Unit
            } finally {
                open.decrementAndGet()
            }
        }

        override fun close() {
            listener.close()
            synchronized(sockets) { sockets.forEach(Socket::close) }
        }
    }

    private companion object {
        const val WAIT_NANOS = 10_000_000_000L
    }
}
