package io.github.gladtbam.koi.server.common

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.github.gladtbam.koi.core.model.KnownServerRoutes
import io.github.gladtbam.koi.core.model.ServerHeader
import io.github.gladtbam.koi.core.model.ServerRoute
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private const val CUSTOM = "CF-Access-Client-Secret"

/** 用户填的请求头只发给服务器自己：每个测试都看两边的服务器实际收到了什么。 */
class CustomHeadersTest {

    private val servers = mutableListOf<HttpServer>()

    /** 收到的每个请求：“路径 自定义请求头的值”。 */
    private val received = CopyOnWriteArrayList<String>()

    @After
    fun tearDown() = servers.forEach { it.stop(0) }

    private fun server(respond: (HttpExchange) -> Int = { 200 }): String {
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/") { exchange ->
            received += "${exchange.requestURI.path} ${exchange.requestHeaders.getFirst(CUSTOM)}"
            exchange.sendResponseHeaders(respond(exchange), -1)
            exchange.close()
        }
        server.start()
        servers += server
        return "http://127.0.0.1:${server.address.port}"
    }

    private fun HttpExchange.redirect(location: String, status: Int = 302): Int {
        responseHeaders.add("Location", location)
        return status
    }

    private fun routes(vararg servers: Pair<String, String>) = KnownServerRoutes(
        servers.map { (address, value) ->
            ServerRoute(listOf(URI(address).toURL()), listOf(ServerHeader(CUSTOM, value)))
        },
    )

    /** 和 [forServer] 用同样的拦截器，只是不用证书。 */
    private fun client(headers: KnownServerRoutes) = OkHttpClient.Builder()
        .addNetworkInterceptor(ServerRedirects)
        .addNetworkInterceptor(CustomHeaders(headers))
        .build()

    private fun socketClient(headers: KnownServerRoutes) =
        OkHttpClient.Builder().followRedirects(false).addInterceptor(SameServerRedirects(headers)).build()

    private fun OkHttpClient.get(url: String): Response = newCall(Request.Builder().url(url).build()).execute()

    @Test
    fun `发给服务器的每个请求都带，别的主机的不带`() {
        val nas = server()
        val github = server()
        val client = client(routes(nas to "secret"))

        client.get("$nas/Items").close()
        client.get("$nas/Images?tag=1").close()
        client.get("$github/repos").close()

        assertEquals(listOf("/Items secret", "/Images secret", "/repos null"), received.toList())
    }

    @Test
    fun `跳到别的端口时不带，再往下跳也不带`() {
        val other = server { if (it.requestURI.path == "/cdn") it.redirect("/cdn2") else 200 }
        val nas = server { if (it.requestURI.path == "/a") it.redirect("/b") else it.redirect("$other/cdn") }

        client(routes(nas to "secret")).get("$nas/a").use { response ->
            assertEquals(200, response.code)
            // 应用拿到的请求里没有，写进日志、错误报告时就不会带上
            assertNull(response.request.header(CUSTOM))
            assertNull(response.priorResponse?.request?.header(CUSTOM))
        }

        assertEquals(listOf("/a secret", "/b secret", "/cdn null", "/cdn2 null"), received.toList())
    }

    @Test
    fun `跳到别的账号的服务器时，两边的都不带过去`() {
        val friend = server()
        val nas = server { it.redirect("$friend/video") }

        client(routes(nas to "nas", friend to "friend")).get("$nas/video").close()

        assertEquals(listOf("/video nas", "/video null"), received.toList())
    }

    @Test
    fun `提交数据的请求被转到别的主机时失败，数据和请求头都没有过去`() {
        val other = server()
        for (status in listOf(301, 302, 307, 308)) {
            received.clear()
            val nas = server { it.redirect("$other/login", status) }
            val request = Request.Builder().url("$nas/login").post("password".toRequestBody()).build()

            assertThrows(IOException::class.java) { client(routes(nas to "secret")).newCall(request).execute() }

            assertEquals(listOf("/login secret"), received.toList())
        }
    }

    @Test
    fun `请求里已经有的不换`() {
        val nas = server()
        val request = Request.Builder().url("$nas/Items").header(CUSTOM.lowercase(), "koi").build()

        client(routes(nas to "secret")).newCall(request).execute().close()

        assertEquals(listOf("/Items koi"), received.toList())
    }

    @Test
    fun `代理要求登录的 401 换成 403，不会让账号退出`() {
        for (challenge in listOf("Basic realm=\"nas\"", "digest realm=\"nas\"", "Bearer", "Negotiate")) {
            val nas = server {
                it.responseHeaders.add("WWW-Authenticate", challenge)
                401
            }
            assertEquals(challenge, 403, client(routes()).get("$nas/Users/Me").use { it.code })
            assertEquals(challenge, 403, socketClient(routes()).get("$nas/socket").use { it.code })
        }
    }

    @Test
    fun `服务器自己的 401 还是 401`() {
        val plain = server { 401 }
        val custom = server {
            it.responseHeaders.add("WWW-Authenticate", "MediaBrowser")
            401
        }
        assertEquals(401, client(routes()).get("$plain/Users/Me").use { it.code })
        assertEquals(401, client(routes()).get("$custom/Users/Me").use { it.code })
    }

    @Test
    fun `WebSocket 也带，跳到别的主机时不跟过去`() {
        val other = server()
        val nas = server {
            when (it.requestURI.path) {
                "/socket" -> it.redirect("/emby/socket")
                "/away" -> it.redirect("$other/socket")
                else -> 404
            }
        }
        val client = socketClient(routes(nas to "secret"))
        openSocket(client, "$nas/socket")
        openSocket(client, "$nas/away")

        assertEquals(listOf("/socket secret", "/emby/socket secret", "/away secret"), received.toList())
        assertFalse(received.any { it.startsWith("/socket null") })
    }

    /** 测试用的服务器不会说 WebSocket，等它失败就行：看的是握手的请求。 */
    private fun openSocket(client: OkHttpClient, url: String) {
        val done = CountDownLatch(1)
        client.newWebSocket(
            Request.Builder().url(url).build(),
            object : WebSocketListener() {
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = done.countDown()
            },
        )
        assertTrue(done.await(5, TimeUnit.SECONDS))
    }
}
