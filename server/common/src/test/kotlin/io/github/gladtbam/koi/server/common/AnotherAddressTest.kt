package io.github.gladtbam.koi.server.common

import com.sun.net.httpserver.HttpServer
import io.github.gladtbam.koi.core.model.ServerHeader
import io.github.gladtbam.koi.core.model.ServerRoutes
import io.github.gladtbam.koi.core.model.isSameServer
import io.github.gladtbam.koi.core.model.movedTo
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** 正在用的地址断了时，请求换到服务器的另一个地址再发一次。 */
class AnotherAddressTest {

    private val servers = mutableListOf<HttpServer>()

    /** 收到的每个请求：“方法 路径 令牌 自定义请求头 内容”。 */
    private val received = CopyOnWriteArrayList<String>()

    @After
    fun tearDown() = servers.forEach { it.stop(0) }

    private fun server(status: Int = 200, redirects: Map<String, String> = emptyMap()): String {
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/") { exchange ->
            val body = exchange.requestBody.readBytes().decodeToString()
            val headers = exchange.requestHeaders
            received += listOf(
                exchange.requestMethod,
                exchange.requestURI.path,
                headers.getFirst(TOKEN),
                headers.getFirst(CUSTOM),
                body,
            ).joinToString(" ").trim()
            val location = redirects[exchange.requestURI.path]
            location?.let { exchange.responseHeaders.add("Location", it) }
            exchange.sendResponseHeaders(if (location != null) 302 else status, -1)
            exchange.close()
        }
        server.start()
        servers += server
        return "http://127.0.0.1:${server.address.port}"
    }

    /** 没有人在听的地址。 */
    private fun deadAddress() = server().also { servers.removeLast().stop(0) }

    /** 服务器有 [dead] 和 [alive] 两个地址，自定义请求头只发给它自己。 */
    private class TwoAddresses(private val dead: String, private val alive: String?) : ServerRoutes {
        var asked = 0
        private var moved = false

        override fun headersFor(server: URL, current: URL): List<ServerHeader> =
            if (isSameServer(server, current)) listOf(ServerHeader(CUSTOM, "custom")) else emptyList()

        override fun inUse(url: URL): URL = if (moved) url.movedTo(url(dead), url(checkNotNull(alive))) ?: url else url

        override fun findAnother(url: URL): URL? {
            asked++
            moved = alive != null
            return inUse(url).takeIf { moved }
        }

        private fun url(text: String) = URI(text).toURL()
    }

    /** 和 [forServer] 用同样的拦截器、同样的顺序，只是不用证书。 */
    private fun client(routes: ServerRoutes) = OkHttpClient.Builder()
        .addInterceptor(AnotherAddress(routes))
        .addNetworkInterceptor(ServerRedirects)
        .addNetworkInterceptor(CustomHeaders(routes))
        .build()

    private fun OkHttpClient.send(url: String, body: String? = null): Int {
        val request = Request.Builder().url(url).header(TOKEN, "token")
        if (body != null) request.post(body.toRequestBody())
        return newCall(request.build()).execute().use { it.code }
    }

    @Test
    fun `换过去以后令牌、自定义请求头和内容都一样，之后直接发到新的`() {
        val alive = server(redirects = mapOf("/old" to "/new"))
        val dead = deadAddress()
        val routes = TwoAddresses(dead, alive)
        val client = client(routes)
        assertEquals(200, client.send("$dead/Progress", body = "12"))
        // 在新地址上跟着重定向走，还算服务器自己
        assertEquals(200, client.send("$dead/old"))
        assertEquals(
            listOf("POST /Progress token custom 12", "GET /old token custom", "GET /new token custom"),
            received.toList(),
        )
        assertEquals(1, routes.asked)
    }

    @Test
    fun `新地址转到别的主机时，令牌和自定义请求头不跟过去`() {
        val cdn = server()
        val dead = deadAddress()
        val client = client(TwoAddresses(dead, server(redirects = mapOf("/image" to "$cdn/image"))))
        assertEquals(200, client.send("$dead/image"))
        assertEquals(listOf("GET /image token custom", "GET /image null null"), received.toList())
    }

    @Test
    fun `反向代理说连不上服务器时也换，服务器正在启动时不换`() {
        val alive = server()
        val proxy = server(status = 502)
        assertEquals(200, client(TwoAddresses(proxy, alive)).send("$proxy/Items"))
        val starting = server(status = 503)
        val routes = TwoAddresses(starting, alive)
        assertEquals(503, client(routes).send("$starting/Items"))
        assertEquals(0, routes.asked)
    }

    @Test
    fun `没有别的地址能用时照常报错，看地址上是谁的请求不换`() {
        val dead = deadAddress()
        val routes = TwoAddresses(dead, alive = null)
        assertThrows(IOException::class.java) { client(routes).send("$dead/Items") }
        assertEquals(1, routes.asked)

        val both = TwoAddresses(dead, server())
        assertThrows(IOException::class.java) { client(both).send("$dead/emby/System/Info/Public") }
        assertEquals(0, both.asked)
    }

    private companion object {
        const val TOKEN = "X-Emby-Token"
        const val CUSTOM = "CF-Access-Client-Secret"
    }
}
