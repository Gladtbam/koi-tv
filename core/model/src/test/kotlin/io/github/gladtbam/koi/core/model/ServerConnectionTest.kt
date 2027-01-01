package io.github.gladtbam.koi.core.model

import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.io.InterruptedIOException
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

    /** 一台服务器有 [dead] 和 [alive] 两个地址。[asked] 是问过几次“别的地址能不能用”。 */
    private inner class TwoAddresses(val dead: String, private val alive: String?) : ServerRoutes {
        var asked = 0
        private var moved = false

        override fun headersFor(server: URL, current: URL): List<ServerHeader> =
            headersFor(alive ?: dead).headersFor(server, current)

        override fun inUse(url: URL): URL = if (moved) url.movedTo(URL(dead), URL(checkNotNull(alive))) ?: url else url

        override fun findAnother(url: URL): URL? {
            asked++
            moved = alive != null
            return inUse(url).takeIf { moved }
        }
    }

    /** 没有人在听的地址。 */
    private fun deadAddress() = server().also {
        servers.removeLast().stop(0)
        received.clear()
    }

    @Test
    fun `连不上时换到另一个地址，令牌和自定义请求头一起带过去，之后直接连它`() {
        val alive = server() + "/base"
        val dead = deadAddress()
        val both = TwoAddresses(dead, alive)
        val result = open("$dead/video?static=true", both)
        assertTrue(result.onServer)
        assertEquals("static=true", result.connection.url.query)
        open("$dead/next", both)
        assertEquals(listOf("/base/video" to "secret", "/base/next" to "secret"), received.toList())
        assertEquals(listOf("custom", "custom"), custom.takeLast(2))
        assertEquals(1, both.asked)
    }

    @Test
    fun `分段在同一台服务器的另一个地址上时也带着令牌，在别的主机上时不带`() {
        val lan = server()
        val wan = server()
        val routes = object : ServerRoutes {
            val route = ServerRoute(listOf(URL(lan), URL(wan)), listOf(ServerHeader(CUSTOM, "custom")))
            override fun headersFor(server: URL, current: URL) =
                KnownServerRoutes(listOf(route)).headersFor(server, current)
            override fun addressFor(url: URL, server: URL): URL = route.addressOf(url) ?: server
        }
        fun segment(at: String) =
            openServerConnection(URL("$at/segment.ts"), mapOf(TOKEN to "secret"), routes, server = URL(lan)) {}

        assertTrue(segment(wan).onServer)
        assertTrue(segment(lan).onServer)
        assertFalse(segment(server()).onServer)
        assertEquals(listOf("secret", "secret", null), received.map { it.second })
        assertEquals(listOf("custom", "custom", null), custom.toList())
    }

    @Test
    fun `反向代理说连不上服务器时也换，服务器正在启动时不换`() {
        val alive = server()
        val proxy = TwoAddresses(server(status = 502), alive)
        assertEquals(200, open("${proxy.dead}/video", proxy).connection.responseCode)

        val starting = TwoAddresses(server(status = 503), alive)
        assertEquals(503, open("${starting.dead}/video", starting).connection.responseCode)
        assertEquals(0, starting.asked)
    }

    @Test
    fun `没有别的地址能用时照常报错，自己停下来的不去找`() {
        val dead = deadAddress()
        val routes = TwoAddresses(dead, alive = null)
        assertThrows(IOException::class.java) { open("$dead/video", routes) }
        assertEquals(1, routes.asked)
        assertThrows(InterruptedIOException::class.java) {
            openServerConnection(URL("$dead/video"), emptyMap(), routes) { throw InterruptedIOException() }
        }
        assertThrows(IOException::class.java) {
            openServerConnection(URL("$dead/video"), emptyMap(), routes, wanted = { false }) {}
        }
        assertEquals(1, routes.asked)
        // 测的就是这个地址
        assertThrows(IOException::class.java) {
            openServerConnection(URL("$dead/video"), emptyMap(), routes, exactly = true) {}
        }
        assertEquals(1, routes.asked)
    }

    @Test
    fun `换地址时接上同样的路径和参数，不在它下面的不动`() {
        fun moved(url: String, from: String, to: String) = URL(url).movedTo(URL(from), URL(to))?.toString()
        assertEquals(
            "https://nas.example.com/emby2/Items?x=1",
            moved("http://nas:8096/emby/Items?x=1", "http://nas:8096/emby/", "https://nas.example.com/emby2/"),
        )
        assertEquals("http://nas//a", moved("https://tv.example.com//a", "https://tv.example.com", "http://nas"))
        assertEquals(null, moved("http://nas:8096/embyother", "http://nas:8096/emby", "http://b"))
        assertEquals(null, moved("http://nas:8097/emby", "http://nas:8096/emby", "http://b"))
        assertEquals("http://[fe80::1]:8096/a", moved("http://nas/a", "http://nas", "http://[fe80::1]:8096"))
    }

    private companion object {
        const val TOKEN = "X-Emby-Token"
        const val CUSTOM = "CF-Access-Client-Secret"
        val NoHeaders = ServerRoutes { _, _ -> emptyList() }
    }
}
