package io.github.gladtbam.koi.server.jellyfin

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.github.gladtbam.koi.core.model.ServerResult
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.jellyfin.sdk.Jellyfin
import org.jellyfin.sdk.api.okhttp.OkHttpFactory
import org.jellyfin.sdk.discovery.RecommendedServerInfo
import org.jellyfin.sdk.discovery.RecommendedServerInfoScore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JellyfinConnectTest {

    private fun candidate(
        address: String,
        millis: Long,
        score: RecommendedServerInfoScore = RecommendedServerInfoScore.GREAT,
    ) = RecommendedServerInfo(address, millis, score, emptyList(), Result.failure(IllegalStateException("用不到")))

    private fun best(vararg candidates: RecommendedServerInfo) = candidates.toList().best()?.address

    @Test
    fun `http 和 https 都能用时用 https，慢一点也一样`() {
        val http = candidate("http://media.example.com:8096", millis = 20)
        val https = candidate("https://media.example.com", millis = 900)
        assertEquals(https.address, best(http, https))
        assertEquals(
            https.address,
            best(http, candidate(https.address, millis = 3_000, RecommendedServerInfoScore.GOOD)),
        )
    }

    @Test
    fun `https 用不了时用 http，同一种里选评分高、快的`() {
        val broken = candidate("https://nas", millis = 1, RecommendedServerInfoScore.BAD)
        assertEquals("http://nas:8096", best(broken, candidate("http://nas", 50), candidate("http://nas:8096", 10)))
        assertEquals(
            "http://nas",
            best(broken, candidate("http://nas", 50), candidate("http://nas:8096", 10, RecommendedServerInfoScore.OK)),
        )
        assertNull(best(broken))
    }

    private val servers = mutableListOf<HttpServer>()

    @After
    fun tearDown() = servers.forEach { it.stop(0) }

    private fun server(respond: (HttpExchange) -> Pair<Int, String>): String {
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/") { exchange ->
            val (status, body) = respond(exchange)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, body.length.toLong().takeIf { it > 0 } ?: -1)
            exchange.responseBody.use { it.write(body.toByteArray()) }
        }
        server.start()
        servers += server
        return "http://127.0.0.1:${server.address.port}"
    }

    /** 用真的 SDK 连，它试地址时不跟重定向。 */
    private fun connect(address: String) = runBlocking {
        val http = OkHttpFactory()
        val jellyfin = Jellyfin(FakeJellyfinApi { "" }.jellyfin.options.copy(apiClientFactory = http))
        val connections = OkHttpClient()
        JellyfinAuthenticator(
            jellyfin,
            QuickConnectApproval(JellyfinClients(jellyfin) { "电视" }, connections),
            JellyfinWhereabouts(connections),
        ).connect(address)
    }

    @Test
    fun `填的是转到新域名的旧域名时，直接用新的`() {
        // 127.0.0.1 和 localhost 是两个主机名，通的是同一个地方
        val now = server { 200 to INFO }.replace("127.0.0.1", "localhost")
        val before = server {
            it.responseHeaders.add("Location", now + it.requestURI)
            308 to ""
        }
        assertEquals(now, (connect(now) as ServerResult.Success).value.baseUrl)
        val found = (connect(before) as ServerResult.Success).value
        assertEquals("server-1" to now, found.id to found.baseUrl)
    }

    @Test
    fun `转到登录网页之类的地方时照样连不上`() {
        val page = server { 200 to "<html>login</html>" }
        val gateway = server {
            it.responseHeaders.add("Location", "$page/login")
            302 to ""
        }
        assertTrue(connect(gateway) is ServerResult.Failure)
    }

    private companion object {
        const val INFO =
            """{"LocalAddress":null,"ServerName":"NAS","Version":"12.0.0","ProductName":"Jellyfin Server",""" +
                """"Id":"server-1","StartupWizardCompleted":true}"""
    }
}
