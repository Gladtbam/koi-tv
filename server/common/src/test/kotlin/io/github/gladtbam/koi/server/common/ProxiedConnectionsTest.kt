package io.github.gladtbam.koi.server.common

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.github.gladtbam.koi.core.model.KnownServerRoutes
import io.github.gladtbam.koi.core.model.ProxyType
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerHeader
import io.github.gladtbam.koi.core.model.ServerProxy
import io.github.gladtbam.koi.core.model.ServerRoute
import io.github.gladtbam.koi.core.model.ServerRoutes
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** 每个测试都看代理和服务器各自实际收到了什么。 */
class ProxiedConnectionsTest {

    private val servers = mutableListOf<HttpServer>()

    /** 收到的每个请求：谁收到的、完整地址（发给代理的才有主机名）、代理的登录信息。 */
    private val received = CopyOnWriteArrayList<String>()

    /** 现在给服务器填的代理，可以中途换。 */
    private var proxy: ServerProxy? = null

    private val routes = object : ServerRoutes {
        override fun headersFor(server: URL, current: URL) = emptyList<ServerHeader>()
        override fun proxyFor(server: URL) =
            KnownServerRoutes(listOf(ServerRoute(listOf(URI(nas).toURL()), emptyList(), proxy))).proxyFor(server)
    }

    private lateinit var nas: String

    private val client = OkHttpClient.Builder().through(routes).connectTimeout(2, TimeUnit.SECONDS).build()

    private val executor = Executors.newCachedThreadPool()

    @After
    fun tearDown() {
        servers.forEach { it.stop(0) }
        executor.shutdownNow()
    }

    /** 名叫 [name] 的服务器或代理，返回端口。[login] 不为 null 时没带对就回 407。 */
    private fun serve(name: String, login: String? = null, onRequest: (HttpExchange) -> Int = { 200 }): Int {
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/") { exchange ->
            val given = exchange.requestHeaders.getFirst("Proxy-Authorization")
            received += "$name ${exchange.requestURI} $given"
            val allowed = login == null || given == login
            if (!allowed) exchange.responseHeaders.add("Proxy-Authenticate", "Basic realm=\"proxy\"")
            exchange.sendResponseHeaders(if (allowed) onRequest(exchange) else 407, -1)
            exchange.close()
        }
        server.executor = executor
        server.start()
        servers += server
        return server.address.port
    }

    private fun http(port: Int, user: String = "", password: String = "") =
        ServerProxy(ProxyType.HTTP, "127.0.0.1", port, user, password)

    private fun get(url: String): Int = client.newCall(Request.Builder().url(url).build()).execute().use { it.code }

    @Test
    fun `填了代理的服务器经过代理，别的主机直接连`() {
        nas = "http://nas.example.com:8096"
        proxy = http(serve("代理"))
        val github = "http://127.0.0.1:${serve("别的")}"

        assertEquals(200, get("$nas/Items"))
        assertEquals(200, get("$github/repos"))

        assertEquals(listOf("代理 $nas/Items null", "别的 /repos null"), received.toList())
    }

    @Test
    fun `代理要求登录时给出用户名和密码，不对时不反复试`() {
        nas = "http://nas.example.com:8096"
        val login = "Basic a29pOnNlY3JldA=="
        val port = serve("代理", login)
        proxy = http(port, "koi", "secret")
        assertEquals(200, get("$nas/Items"))
        assertEquals(listOf("代理 $nas/Items null", "代理 $nas/Items $login"), received.toList())

        received.clear()
        proxy = http(port, "koi", "wrong")
        val failure = assertThrows(IOException::class.java) { get("$nas/Items") }
        assertEquals(ServerError.PROXY_FAILED, failure.toConnectionError())
        assertEquals(2, received.size)
    }

    @Test
    fun `代理说连不上服务器时怪代理，服务器自己正在启动时不怪`() {
        nas = "http://nas.example.com:8096"
        var status = 502
        proxy = http(serve("代理") { status })
        val failure = assertThrows(IOException::class.java) { get("$nas/Items") }
        assertEquals(ServerError.PROXY_FAILED, failure.toConnectionError())
        status = 503
        assertEquals(503, get("$nas/Items"))
    }

    @Test
    fun `换掉或者清除代理后，不再用原来的连接`() {
        nas = "http://127.0.0.1:${serve("服务器")}"
        proxy = http(serve("代理一"))
        get("$nas/a")
        proxy = http(serve("代理二"))
        get("$nas/b")
        proxy = null
        get("$nas/c")
        assertEquals(listOf("代理一 $nas/a null", "代理二 $nas/b null", "服务器 /c null"), received.toList())
    }

    @Test(timeout = 20_000)
    fun `换代理时还有请求没收完，后面的请求也不用原来的连接`() {
        val started = CountDownLatch(1)
        val finish = CountDownLatch(1)
        nas = "http://127.0.0.1:" + serve("服务器") {
            if (it.requestURI.path == "/slow") {
                started.countDown()
                finish.await()
            }
            200
        }
        val slow = executor.submit { get("$nas/slow") }
        started.await()
        proxy = http(serve("代理"))
        get("$nas/a")
        finish.countDown()
        slow.get()
        repeat(3) { get("$nas/b") }
        assertEquals(
            listOf("服务器 /slow null") + listOf("a", "b", "b", "b").map { "代理 $nas/$it null" },
            received.toList(),
        )
    }

    @Test
    fun `跳转到别的主机时也走代理，代理的密码只发给代理`() {
        nas = "http://nas.example.com:8096"
        val login = "Basic a29pOnNlY3JldA=="
        val port = serve("代理", login) {
            if (it.requestURI.host != "nas.example.com") return@serve 200
            it.responseHeaders.add("Location", "http://cdn.example.com/video")
            302
        }
        proxy = http(port, "koi", "secret")
        assertEquals(200, get("$nas/Items"))
        assertEquals("代理 http://cdn.example.com/video $login", received.last())

        received.clear()
        val other = "http://127.0.0.1:${serve("别的")}"
        client.newCall(Request.Builder().url(other).header("Proxy-Authorization", login).build()).execute().close()
        assertEquals(listOf("别的 / null"), received.toList())
    }

    @Test
    fun `连不上代理时失败，不会改成直接连`() {
        nas = "http://127.0.0.1:${serve("服务器")}"
        proxy = http(CLOSED_PORT)
        assertThrows(IOException::class.java) { get("$nas/Items") }
        assertEquals(emptyList<String>(), received.toList())
    }
}
