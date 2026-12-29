package io.github.gladtbam.koi.core.model

import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerConnectionTest {

    private val servers = mutableListOf<HttpServer>()

    /** 收到的每个请求：路径和令牌请求头。 */
    private val received = CopyOnWriteArrayList<Pair<String, String?>>()

    /** 收到的每个请求里自定义请求头的值。 */
    private val custom = CopyOnWriteArrayList<String?>()

    @After
    fun tearDown() = servers.forEach { it.stop(0) }

    private fun server(redirects: Map<String, String> = emptyMap(), status: Int = 200): String {
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/") { exchange ->
            received += exchange.requestURI.path to exchange.requestHeaders.getFirst(TOKEN)
            custom += exchange.requestHeaders.getFirst(CUSTOM)
            val location = redirects[exchange.requestURI.path]
            if (location != null) exchange.responseHeaders.add("Location", location)
            exchange.sendResponseHeaders(if (location != null) 302 else status, -1)
            exchange.close()
        }
        server.start()
        servers += server
        return "http://127.0.0.1:${server.address.port}"
    }

    private fun open(
        url: String,
        routes: ServerRoutes = NoHeaders,
        credentials: Map<String, String> = mapOf(TOKEN to "secret"),
    ) = openServerConnection(URL(url), credentials, routes) { it.connectTimeout = 2_000 }

    private fun headersFor(address: String, name: String = CUSTOM) =
        KnownServerRoutes(listOf(ServerRoute(listOf(URI(address).toURL()), listOf(ServerHeader(name, "custom")))))

    @Test
    fun `跳到别的地址时不带登录请求头`() {
        val other = server()
        val koi = server(redirects = mapOf("/video" to "$other/cdn"))

        val result = open("$koi/video")

        assertEquals(listOf("/video" to "secret", "/cdn" to null), received.toList())
        assertEquals(200, result.connection.responseCode)
        assertFalse(result.onServer)
    }

    @Test
    fun `在服务器自己的地址里跳转时照样带着`() {
        val koi = server(redirects = mapOf("/a" to "/b"))

        val result = open("$koi/a")

        assertEquals(listOf("/a" to "secret", "/b" to "secret"), received.toList())
        assertTrue(result.onServer)
    }

    @Test
    fun `别的主机返回的状态码能分出来`() {
        val other = server(status = 401)
        val result = open(server(redirects = mapOf("/video" to "$other/expired")) + "/video")

        assertEquals(401, result.connection.responseCode)
        assertFalse(result.onServer)
    }

    @Test
    fun `地址本身就在别的主机上时不带登录请求头`() {
        val other = server()

        val result =
            openServerConnection(
                URL("$other/segment.ts"),
                mapOf(TOKEN to "secret"),
                NoHeaders,
                server = URL(server()),
            ) {
            }

        assertEquals(listOf("/segment.ts" to null), received.toList())
        assertFalse(result.onServer)
    }

    @Test
    fun `自定义请求头只发给服务器自己，每跳一次都重新看`() {
        val other = server(redirects = mapOf("/cdn" to "/cdn2"))
        val koi = server(redirects = mapOf("/video" to "/video2", "/video2" to "$other/cdn"))

        open("$koi/video", headersFor(koi))

        assertEquals(listOf("/video", "/video2", "/cdn", "/cdn2"), received.map { it.first })
        assertEquals(listOf("custom", "custom", null, null), custom.toList())
    }

    @Test
    fun `HLS 分段在别的主机上时不带自定义请求头`() {
        val koi = server()
        val other = server()

        openServerConnection(URI("$other/segment.ts").toURL(), emptyMap(), headersFor(koi), server = URI(koi).toURL()) {
        }

        assertEquals(listOf<String?>(null), custom.toList())
    }

    @Test
    fun `自定义请求头不会换掉登录请求头`() {
        val koi = server()

        open("$koi/video", headersFor(koi, name = TOKEN.lowercase()))

        assertEquals(listOf("/video" to "secret"), received.toList())
    }

    @Test
    fun `来回跳转不会没完没了`() {
        val koi = server(redirects = mapOf("/loop" to "/loop"))

        assertThrows(IOException::class.java) { open("$koi/loop") }
    }

    @Test
    fun `同一个主机从 http 换到 https 还是同一台服务器`() {
        assertTrue(isSameServer(URL("http://emby.example.com/a"), URL("https://emby.example.com/a")))
        assertTrue(isSameServer(URL("http://emby.example.com:8096/a"), URL("https://EMBY.example.com:8920/a")))
        assertTrue(isSameServer(URL("https://emby.example.com/a"), URL("https://emby.example.com:443/b")))
    }

    @Test
    fun `主机、端口变了或者退回 http 都不算同一台服务器`() {
        assertFalse(isSameServer(URL("https://emby.example.com/a"), URL("https://cdn.example.com/a")))
        assertFalse(isSameServer(URL("http://nas:8096/a"), URL("http://nas:5244/a")))
        assertFalse(isSameServer(URL("https://emby.example.com/a"), URL("http://emby.example.com/a")))
    }

    private companion object {
        const val TOKEN = "X-Emby-Token"
        const val CUSTOM = "CF-Access-Client-Secret"
        val NoHeaders = ServerRoutes { _, _ -> emptyList() }
    }
}
