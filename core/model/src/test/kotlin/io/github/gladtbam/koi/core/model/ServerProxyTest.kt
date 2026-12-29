package io.github.gladtbam.koi.core.model

import com.sun.net.httpserver.HttpServer
import java.io.DataInputStream
import java.io.IOException
import java.net.Authenticator
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerProxyTest {

    private val closeables = mutableListOf<() -> Unit>()

    @After
    fun tearDown() {
        Authenticator.setDefault(null)
        closeables.forEach { it() }
    }

    private fun parse(address: String, type: ProxyType = ProxyType.HTTP, user: String = "", password: String = "") =
        ServerProxy.parse(type, address, user, password)

    @Test
    fun `认得各种写法的地址`() {
        assertEquals(ServerProxy(ProxyType.HTTP, "192.168.1.2", 7890), parse(" 192.168.1.2:7890 "))
        assertEquals(
            ServerProxy(ProxyType.SOCKS5, "proxy.example.com", 1080),
            parse("proxy.example.com:1080", ProxyType.SOCKS5),
        )
        assertEquals(
            ServerProxy(ProxyType.HTTP, "nas", 3128, "koi", "a:b"),
            parse("nas:3128", user = " koi ", password = "a:b"),
        )
        assertEquals("[fd00::1]:1080", parse("[fd00::1]:1080")?.address)
        // 整条粘贴的：写明的类型优先，另外填的用户名优先
        assertEquals(ServerProxy(ProxyType.SOCKS5, "nas", 1080, "koi", "p@ss"), parse("socks5h://koi:p%40ss@nas:1080/"))
        assertEquals(
            ServerProxy(ProxyType.HTTP, "nas", 8080, "other", "new"),
            parse("http://koi:old@nas:8080", ProxyType.SOCKS5, "other", "new"),
        )
    }

    @Test
    fun `写得不对的不要`() {
        for (address in listOf(
            "", "nas", "nas:", "nas:0", "nas:70000", ":1080", "nas:1080/path", "ftp://nas:21", "a b:1080", "nas:port",
        )) {
            assertNull(address, parse(address))
        }
    }

    @Test
    fun `转成文字时没有地址和密码`() {
        val text = parse("nas:1080", user = "koi", password = "secret").toString()
        for (part in listOf("nas", "1080", "koi", "secret")) assertFalse(part in text)
    }

    private fun routes(server: String, proxy: ServerProxy) =
        KnownServerRoutes(listOf(ServerRoute(listOf(URI(server).toURL()), emptyList(), proxy)))

    private fun open(url: String, routes: ServerRoutes) =
        openServerConnection(URI(url).toURL(), emptyMap(), routes) { it.connectTimeout = 2_000 }.connection

    @Test
    fun `HTTP 代理：请求经过它，要求登录时给出用户名和密码`() {
        val received = CopyOnWriteArrayList<Pair<String, String?>>()
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/") { exchange ->
            val login = exchange.requestHeaders.getFirst("Proxy-Authorization")
            received += exchange.requestURI.toString() to login
            if (login == null) exchange.responseHeaders.add("Proxy-Authenticate", "Basic realm=\"proxy\"")
            exchange.sendResponseHeaders(if (login == null) 407 else 200, -1)
            exchange.close()
        }
        server.start()
        closeables += { server.stop(0) }
        val routes =
            routes(
                "http://nas.example.com:8096",
                ServerProxy(ProxyType.HTTP, "127.0.0.1", server.address.port, "koi", "secret"),
            )
        Authenticator.setDefault(ProxyLogins { routes })

        assertEquals(200, open("http://nas.example.com:8096/Items", routes).responseCode)

        val login = "Basic " + Base64.getEncoder().encodeToString("koi:secret".toByteArray())
        assertEquals("http://nas.example.com:8096/Items" to login, received.last())
    }

    /** 只会一种登录方式的 SOCKS5 代理，记下要连的地址，自己回答请求。 */
    private fun socksProxy(user: String, password: String, asked: MutableList<String>): Int {
        val socket = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
        closeables += { socket.close() }
        thread(isDaemon = true) {
            while (!socket.isClosed) {
                val client = try {
                    socket.accept()
                } catch (_: IOException) {
                    return@thread
                }
                client.use { serveSocks(it, user, password, asked) }
            }
        }
        return socket.localPort
    }

    private fun serveSocks(client: Socket, user: String, password: String, asked: MutableList<String>) {
        val input = DataInputStream(client.getInputStream())
        val output = client.getOutputStream()
        fun text(length: Int) = ByteArray(length).also(input::readFully).decodeToString()
        input.readByte()
        input.readFully(ByteArray(input.readUnsignedByte()))
        output.write(byteArrayOf(5, 2))
        input.readByte()
        val login = text(input.readUnsignedByte()) to text(input.readUnsignedByte())
        output.write(byteArrayOf(1, if (login == user to password) 0 else 1))
        if (login != user to password) return
        input.readFully(ByteArray(3))
        // 3 是域名：在代理那边解析
        val type = input.readUnsignedByte()
        val host = if (type == 3) text(input.readUnsignedByte()) else "type $type"
        asked += "$host:${input.readUnsignedShort()}"
        output.write(byteArrayOf(5, 0, 0, 1, 0, 0, 0, 0, 0, 0))
        val reader = client.getInputStream().bufferedReader()
        while (!reader.readLine().isNullOrEmpty()) Unit
        output.write("HTTP/1.1 204 No Content\r\nConnection: close\r\n\r\n".toByteArray())
        output.flush()
    }

    @Test
    fun `SOCKS5 代理：域名在代理那边解析，登录用填的用户名和密码`() {
        val asked = CopyOnWriteArrayList<String>()
        val port = socksProxy("koi", "secret", asked)
        val routes =
            routes("http://nas.example.com:8096", ServerProxy(ProxyType.SOCKS5, "127.0.0.1", port, "koi", "secret"))
        Authenticator.setDefault(ProxyLogins { routes })

        assertEquals(204, open("http://nas.example.com:8096/Items", routes).responseCode)
        assertEquals(listOf("nas.example.com:8096"), asked.toList())

        val wrong =
            routes("http://nas.example.com:8096", ServerProxy(ProxyType.SOCKS5, "127.0.0.1", port, "koi", "wrong"))
        Authenticator.setDefault(ProxyLogins { wrong })
        assertThrows(IOException::class.java) { open("http://nas.example.com:8096/Items", wrong).responseCode }
        assertEquals(1, asked.size)
    }

    @Test
    fun `服务器自己要求登录、别的代理来问时，不给`() {
        val routes =
            routes("http://nas.example.com:8096", ServerProxy(ProxyType.HTTP, "127.0.0.1", 3128, "koi", "secret"))
        Authenticator.setDefault(ProxyLogins { routes })
        fun ask(host: String, port: Int, protocol: String, type: Authenticator.RequestorType) =
            Authenticator.requestPasswordAuthentication(host, null, port, protocol, "", "Basic", null, type)

        assertEquals("koi", ask("127.0.0.1", 3128, "http", Authenticator.RequestorType.PROXY)?.userName)
        assertNull(ask("127.0.0.1", 3128, "http", Authenticator.RequestorType.SERVER))
        assertNull(ask("127.0.0.1", 3129, "http", Authenticator.RequestorType.PROXY))
        assertNull(ask("evil.example.com", 3128, "http", Authenticator.RequestorType.PROXY))
        assertNull(ask("127.0.0.1", 3128, "SOCKS5", Authenticator.RequestorType.SERVER))
    }

    @Test
    fun `只在局域网里有的主机名`() {
        for (name in listOf("nas", "NAS.local", "tv.lan")) assertTrue(name, isLocalName(name))
        for (name in listOf("nas.example.com", "192.168.1.2", "fd00::1")) assertFalse(name, isLocalName(name))
    }
}
