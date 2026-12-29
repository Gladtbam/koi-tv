package io.github.gladtbam.koi.server.common

import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ServerRedirectsTest {

    private data class Received(
        val method: String,
        val path: String,
        val authorization: String?,
        val token: String?,
        val body: String,
    )

    private class Redirect(val status: Int, val location: String)

    private val servers = mutableListOf<HttpServer>()
    private val received = CopyOnWriteArrayList<Received>()
    private val client = OkHttpClient.Builder().addNetworkInterceptor(ServerRedirects).build()

    @After
    fun tearDown() = servers.forEach { it.stop(0) }

    private fun server(redirects: Map<String, Redirect> = emptyMap(), status: Int = 200): String {
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/") { exchange ->
            val path = exchange.requestURI.path
            val headers = exchange.requestHeaders
            received += Received(
                exchange.requestMethod,
                path,
                headers.getFirst("Authorization"),
                headers.getFirst("X-Emby-Token"),
                exchange.requestBody.readBytes().decodeToString(),
            )
            val redirect = redirects[path]
            if (redirect != null) exchange.responseHeaders.add("Location", redirect.location)
            exchange.sendResponseHeaders(redirect?.status ?: status, -1)
            exchange.close()
        }
        server.start()
        servers += server
        return "http://127.0.0.1:${server.address.port}"
    }

    private fun request(url: String) =
        Request.Builder().url(url).header("Authorization", "secret").header("X-Emby-Token", "secret")

    @Test
    fun `跳到别的主机时令牌请求头都不带`() {
        val other = server()
        val koi = server(mapOf("/Items" to Redirect(302, "$other/cdn")))

        val code = client.newCall(request("$koi/Items").build()).execute().use { it.code }

        assertEquals(200, code)
        assertEquals(Received("GET", "/Items", "secret", "secret", ""), received[0])
        assertEquals(Received("GET", "/cdn", null, null, ""), received[1])
    }

    @Test
    fun `别的主机返回 401 不当作服务器的`() {
        val other = server(status = 401)
        val koi = server(mapOf("/Items" to Redirect(302, "$other/cdn")))

        assertThrows(IOException::class.java) { client.newCall(request("$koi/Items").build()).execute() }
    }

    @Test
    fun `服务器自己返回的 401 照样是 401`() {
        val koi = server(status = 401)

        assertEquals(401, client.newCall(request("$koi/Items").build()).execute().use { it.code })
    }

    @Test
    fun `在服务器里跳转时提交的数据不会变成 GET`() {
        for (status in listOf(301, 302, 307, 308)) {
            received.clear()
            val koi = server(mapOf("/login" to Redirect(status, "/emby/login")))

            client.newCall(request("$koi/login").post("{}".toRequestBody()).build()).execute().close()

            assertEquals(Received("POST", "/emby/login", "secret", "secret", "{}"), received[1])
        }
    }

    @Test
    fun `没有内容的删除请求跳转后还是删除`() {
        val koi = server(mapOf("/favorite" to Redirect(301, "/emby/favorite")))

        client.newCall(request("$koi/favorite").method("DELETE", null).build()).execute().close()

        assertEquals(Received("DELETE", "/emby/favorite", "secret", "secret", ""), received[1])
    }

    @Test
    fun `WebSocket 只跟着跳到同一台服务器`() {
        val socketClient =
            OkHttpClient.Builder()
                .followRedirects(false)
                .addInterceptor(SameServerRedirects { _, _ -> emptyList() })
                .build()
        val other = server()
        val koi = server(mapOf("/socket" to Redirect(301, "/emby/socket"), "/away" to Redirect(302, "$other/socket")))

        assertEquals(200, socketClient.newCall(request("$koi/socket").build()).execute().use { it.code })
        assertEquals(302, socketClient.newCall(request("$koi/away").build()).execute().use { it.code })

        assertEquals(listOf("/socket", "/emby/socket", "/away"), received.map { it.path })
        assertEquals("secret", received[1].token)
    }
}
