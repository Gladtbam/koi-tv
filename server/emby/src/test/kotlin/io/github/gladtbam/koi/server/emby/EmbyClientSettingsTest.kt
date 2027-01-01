package io.github.gladtbam.koi.server.emby

import com.sun.net.httpserver.HttpServer
import io.github.gladtbam.koi.core.model.ClientSettings
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class EmbyClientSettingsTest {

    /** 存着一份，写什么就换成什么。 */
    private var stored = """{"CustomPrefs":{},"SortOrder":"Ascending","Client":"koi"}"""
    private var status = 200
    private val received = mutableListOf<String>()

    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/") { exchange ->
            received += "${exchange.requestMethod} ${exchange.requestURI} " +
                "${exchange.requestHeaders.getFirst("X-Emby-Token")}"
            val body = exchange.requestBody.readBytes().decodeToString()
            if (exchange.requestMethod == "POST") stored = body
            val bytes = if (exchange.requestMethod == "POST") ByteArray(0) else stored.toByteArray()
            // 公开信息不用令牌也能读
            val code = if (exchange.requestURI.path.endsWith("/System/Info/Public")) 200 else status
            exchange.sendResponseHeaders(code, if (bytes.isEmpty()) -1 else bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        start()
    }

    @After
    fun tearDown() = server.stop(0)

    private val session = Session(
        server = ServerInfo(
            "bef2",
            "Emby",
            "4.10.3.0",
            ServerType.EMBY,
            "http://127.0.0.1:${server.address.port}/emb" +
                "y",
        ),
        userId = "u1",
        userName = "koi",
        accessToken = "token",
    )
    private val settings = EmbyClientSettings(EmbyHttp(OkHttpClient(), EmbyClientInfo("Koi", "0.1.0", "dev1") { "TV" }))

    @Test
    fun `读出来改几个键再整份写回`() = runBlocking {
        val read = (settings.read(session) as ServerResult.Success<ClientSettings>).value
        assertEquals(emptyMap<String, String>(), read.values)
        assertEquals(ServerResult.Success(Unit), settings.save(session, read, mapOf("koi.fonts" to "思源宋体")))
        assertEquals(
            Json.parseToJsonElement("""{"CustomPrefs":{"koi.fonts":"思源宋体"},"SortOrder":"Ascending","Client":"koi"}"""),
            Json.parseToJsonElement(stored),
        )
        assertEquals(
            mapOf("koi.fonts" to "思源宋体"),
            (settings.read(session) as ServerResult.Success<ClientSettings>).value.values,
        )
        assertEquals(
            listOf("GET", "POST", "GET").map { "$it /emby/DisplayPreferences/koi?userId=u1&client=koi token" },
            received,
        )
    }

    @Test
    fun `令牌失效和读不懂的回应`() = runBlocking {
        status = 401
        assertEquals(ServerResult.Failure(ServerError.SESSION_EXPIRED), settings.read(session))
        status = 200
        stored = "<html></html>"
        assertEquals(ServerResult.Failure(ServerError.UNKNOWN), settings.read(session))
    }
}
