package io.github.gladtbam.koi.server.jellyfin

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class JellyfinWhereaboutsTest {

    private val servers = mutableListOf<HttpServer>()

    @After
    fun tearDown() = servers.forEach { it.stop(0) }

    private fun server(respond: (HttpExchange) -> Pair<Int, String>): String {
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/") { exchange ->
            val (status, body) = respond(exchange)
            exchange.sendResponseHeaders(status, body.length.toLong().takeIf { it > 0 } ?: -1)
            exchange.responseBody.use { it.write(body.toByteArray()) }
        }
        server.start()
        servers += server
        return "http://127.0.0.1:${server.address.port}"
    }

    private fun ask(address: String): Any = runBlocking {
        when (val result = JellyfinWhereabouts(OkHttpClient()).ask(address)) {
            is ServerResult.Success -> result.value.id to result.value.address
            is ServerResult.Failure -> result.error
        }
    }

    @Test
    fun `说出最后到了哪个地址，没被转走时写法不变`() {
        val asked = mutableListOf<String>()
        val nas = server {
            asked += "${it.requestURI} ${it.requestHeaders.containsKey("Authorization")}"
            200 to INFO
        }
        assertEquals("server-1" to "$nas/jf/", ask("$nas/jf/"))
        assertEquals(listOf("/jf/System/Info/Public false"), asked)

        val old = server {
            it.responseHeaders.add("Location", "$nas/media" + it.requestURI)
            308 to ""
        }
        assertEquals("server-1" to "$nas/media", ask(old))
    }

    @Test
    fun `不是 Jellyfin 的、连不上的和写错的地址`() {
        assertEquals(ServerError.NOT_A_SERVER, ask(server { 200 to "<html>login</html>" }))
        assertEquals(ServerError.NOT_A_SERVER, ask(server { 403 to "" }))
        assertEquals(ServerError.SERVER_DOWN, ask(server { 502 to "" }))
        val stopped = server { 200 to INFO }
        servers.last().stop(0)
        assertEquals(ServerError.CONNECTION_REFUSED, ask(stopped))
        assertEquals(ServerError.INVALID_ADDRESS, ask("nas local"))
    }

    private companion object {
        const val INFO = """{"LocalAddress":null,"ServerName":"NAS","Version":"12.0.0","Id":"server-1"}"""
    }
}
