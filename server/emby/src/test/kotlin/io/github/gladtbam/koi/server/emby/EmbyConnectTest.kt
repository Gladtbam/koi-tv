package io.github.gladtbam.koi.server.emby

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.github.gladtbam.koi.core.model.AddressCheck
import io.github.gladtbam.koi.core.model.KnownServerRoutes
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerHeader
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerRoute
import io.github.gladtbam.koi.core.model.ServerRoutes
import io.github.gladtbam.koi.core.model.ServerTls
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.server.common.forServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.security.KeyStore
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmbyConnectTest {

    @Test
    fun `没写协议和端口时依次试 https、http 和默认端口，并补上 emby 路径`() {
        assertEquals(
            listOf(
                "https://nas.example.org/emby",
                "https://nas.example.org:8920/emby",
                "http://nas.example.org/emby",
                "http://nas.example.org:8096/emby",
            ),
            embyCandidates("nas.example.org"),
        )
    }

    @Test
    fun `写了协议的只试这个协议，已有的 emby 路径不重复补`() {
        assertEquals(
            listOf("https://emby.example.org/emby", "https://emby.example.org:8920/emby"),
            embyCandidates("https://emby.example.org/emby/"),
        )
        assertEquals(listOf("http://192.168.1.2:8096/emby"), embyCandidates("http://192.168.1.2:8096"))
        assertEquals(
            listOf("https://192.168.1.2:8096/emby", "http://192.168.1.2:8096/emby"),
            embyCandidates("192.168.1.2:8096"),
        )
    }

    @Test
    fun `空地址、带空格的地址和其他协议没有候选`() {
        assertEquals(emptyList<String>(), embyCandidates(""))
        assertEquals(emptyList<String>(), embyCandidates("nas example"))
        assertEquals(emptyList<String>(), embyCandidates("ftp://nas"))
    }

    private val emby = PublicSystemInfoDto(id = "bef252", serverName = "家里的 Emby", version = "4.10.3.0")

    @Test
    fun `Emby 的公开信息认作 Emby 服务器`() {
        val result = checkServerInfo(emby, "https://nas/emby")
        val info = (result as ServerResult.Success).value
        assertEquals("bef252", info.id)
        assertEquals("家里的 Emby", info.name)
        assertEquals("4.10.3.0", info.version)
        assertEquals(ServerType.EMBY, info.type)
        assertEquals("https://nas/emby", info.baseUrl)
    }

    @Test
    fun `Jellyfin 和缺少字段的回应不是 Emby`() {
        assertEquals(
            ServerResult.Failure(ServerError.NOT_A_SERVER),
            checkServerInfo(emby.copy(productName = "Jellyfin Server", version = "10.11.0"), "https://nas"),
        )
        assertEquals(
            ServerResult.Failure(ServerError.NOT_A_SERVER),
            checkServerInfo(emby.copy(version = null), "https://nas"),
        )
        assertEquals(
            ServerResult.Failure(ServerError.NOT_A_SERVER),
            checkServerInfo(emby.copy(id = " "), "https://nas"),
        )
    }

    @Test
    fun `从 https 转到 http 的地址不用，别的照旧`() {
        val plain = checkServerInfo(emby, "http://nas:8096/emby")
        assertEquals(ServerResult.Failure(ServerError.UNREACHABLE), plain.keepingEncryption("https://nas/emby"))
        assertEquals(plain, plain.keepingEncryption("http://nas/emby"))
        val secure = checkServerInfo(emby, "https://nas:8920/emby")
        assertEquals(secure, secure.keepingEncryption("https://nas/emby"))
    }

    @Test
    fun `低于 4_8 的版本不支持`() {
        assertEquals(
            ServerResult.Failure(ServerError.UNSUPPORTED_VERSION),
            checkServerInfo(emby.copy(version = "4.7.14.0"), "x"),
        )
        assertEquals(
            ServerResult.Failure(ServerError.UNSUPPORTED_VERSION),
            checkServerInfo(emby.copy(version = "3.9"), "x"),
        )
        assertTrue(checkServerInfo(emby.copy(version = "4.8.0.0"), "x") is ServerResult.Success)
        assertTrue(checkServerInfo(emby.copy(version = "4.10.3.0"), "x") is ServerResult.Success)
        assertTrue(checkServerInfo(emby.copy(version = "5.0"), "x") is ServerResult.Success)
    }

    @Test
    fun `服务器名称为空时用地址`() {
        val info = (checkServerInfo(emby.copy(serverName = ""), "https://nas/emby") as ServerResult.Success).value
        assertEquals("https://nas/emby", info.name)
    }

    @Test
    fun `解析服务器的 JSON：字段名首字母大写，不认识的字段忽略`() {
        val info = EmbyJson.decodeFromString<PublicSystemInfoDto>(
            """{"LocalAddresses":[],"ServerName":"a9d7","Version":"4.10.3.0","Id":"bef2","Extra":1}""",
        )
        assertEquals(PublicSystemInfoDto(id = "bef2", serverName = "a9d7", version = "4.10.3.0"), info)
        assertEquals(
            """{"Username":"koi","Pw":"p"}""",
            EmbyJson.encodeToString(AuthenticateByNameDto.serializer(), AuthenticateByNameDto("koi", "p")),
        )
    }

    @Test
    fun `局域网发现的回复`() {
        val server = parseDiscoveryReply(
            """{"Address":"http://192.168.1.2:8096","Id":"bef2","Name":"家里的 Emby","EndpointAddress":"192.168.1.2"}""",
        )
        assertEquals("bef2", server?.id)
        assertEquals("家里的 Emby", server?.name)
        assertEquals("http://192.168.1.2:8096", server?.address)
        assertNull(parseDiscoveryReply("""{"Id":"bef2","Name":"x"}"""))
        assertNull(parseDiscoveryReply("not json"))
    }

    @Test
    fun `登录请求头带上客户端、设备和令牌，值里的引号、逗号和中文要编码`() {
        var name = "客厅 \"TV\", 50%"
        val http = EmbyHttp(OkHttpClient(), EmbyClientInfo("Koi", "0.1.0", "abc123") { name })
        assertEquals(
            "Emby Client=\"Koi\", Device=\"%E5%AE%A2%E5%8E%85 %22TV%22%2C 50%25\", DeviceId=\"abc123\", " +
                "Version=\"0.1.0\", Token=\"t0ken\"",
            http.authorization("t0ken"),
        )
        assertEquals(
            "Emby Client=\"Koi\", Device=\"%E5%AE%A2%E5%8E%85 %22TV%22%2C 50%25\", DeviceId=\"abc123\", " +
                "Version=\"0.1.0\"",
            http.authorization(null),
        )
        // 在设置里改名后，下一个请求就用新的
        name = "TV"
        assertEquals(
            "Emby Client=\"Koi\", Device=\"TV\", DeviceId=\"abc123\", Version=\"0.1.0\"",
            http.authorization(null),
        )
    }

    @Test
    fun `接口地址：值为 null 的参数不发送`() {
        val url =
            EmbyHttp.url(
                "https://nas/emby/",
                "/Users/u1/Items",
                mapOf("Limit" to 20, "ParentId" to null, "SearchTerm" to "虫师"),
            )
        assertEquals("https://nas/emby/Users/u1/Items?Limit=20&SearchTerm=%E8%99%AB%E5%B8%88", url.toString())
    }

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

    /** 要求带 `X-Key: secret` 的代理后面的 Emby。 */
    private fun behindProxy(refuse: (HttpExchange) -> Pair<Int, String>) = server { exchange ->
        if (exchange.requestHeaders.getFirst("X-Key") == "secret") {
            200 to INFO
        } else {
            refuse(exchange)
        }
    }

    private fun authenticator(routes: ServerRoutes): EmbyAuthenticator {
        val tls = object : ServerTls {
            override val socketFactory = SSLContext.getInstance("TLS").apply { init(null, null, null) }.socketFactory
            override val trustManager = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
                .apply { init(null as KeyStore?) }.trustManagers.filterIsInstance<X509TrustManager>().first()
            override val hostnameVerifier = HostnameVerifier { _, _ -> false }
        }
        val client = OkHttpClient.Builder().forServer(tls, routes).build()
        return EmbyAuthenticator(EmbyHttp(client, EmbyClientInfo("Koi", "0.1.0", "dev1") { "TV" }))
    }

    @Test
    fun `在代理后面的服务器，填了请求头才连得上`() = runBlocking {
        val login = server { 200 to "<html>login</html>" }
        val refusals = listOf<(HttpExchange) -> Pair<Int, String>>(
            { 403 to "" },
            {
                it.responseHeaders.add("WWW-Authenticate", "Basic realm=nas")
                401 to ""
            },
            {
                it.responseHeaders.add("Location", "$login/login")
                302 to ""
            },
        )
        for (refuse in refusals) {
            val nas = behindProxy(refuse)
            assertEquals(
                ServerResult.Failure(ServerError.NOT_A_SERVER),
                authenticator { _, _ -> emptyList() }.connect(nas),
            )

            val headers =
                KnownServerRoutes(
                    listOf(ServerRoute(listOf(URI(nas).toURL()), listOf(ServerHeader("X-Key", "secret")))),
                )
            val connected = authenticator(headers).connect(nas)
            assertEquals("bef2", (connected as ServerResult.Success).value.id)
        }
    }

    @Test
    fun `连不上时说出原因`() = runBlocking {
        val authenticator = authenticator { _, _ -> emptyList() }
        suspend fun error(address: String) = (authenticator.connect(address) as ServerResult.Failure).error

        val stopped = server { 200 to INFO }.also { servers.last().stop(0) }
        assertEquals(ServerError.CONNECTION_REFUSED, error(stopped))
        assertEquals(ServerError.SERVER_DOWN, error(server { 502 to "" }))
        assertEquals(ServerError.HOST_NOT_FOUND, error("http://koi-test.invalid"))
    }

    @Test
    fun `换了域名的服务器：登录过的先问，正在登录的直接用新的`() = runBlocking {
        // 127.0.0.1 和 localhost 是两个主机名，通的是同一个地方
        val now = server { 200 to INFO }.replace("127.0.0.1", "localhost")
        val before = server {
            it.responseHeaders.add("Location", now + it.requestURI)
            308 to ""
        }
        val authenticator = authenticator { _, _ -> emptyList() }
        val connected = authenticator.connect(before) as ServerResult.Success
        assertEquals("$now/emby", connected.value.baseUrl)
        val saved = connected.value.copy(baseUrl = "$before/emby")
        assertEquals(AddressCheck.Moved("$now/emby"), authenticator.checkAddress(saved, saved.baseUrl))
        assertEquals(AddressCheck.Found("$now/emby"), authenticator.checkAddress(saved, "$now/emby"))
        assertEquals(AddressCheck.OtherServer, authenticator.checkAddress(saved.copy(id = "别的"), saved.baseUrl))
    }

    private companion object {
        const val INFO = """{"ServerName":"NAS","Version":"4.10.3.0","Id":"bef2"}"""
    }
}
