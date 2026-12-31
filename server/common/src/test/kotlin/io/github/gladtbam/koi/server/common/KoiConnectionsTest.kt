package io.github.gladtbam.koi.server.common

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.github.gladtbam.koi.core.model.ProxyLogins
import io.github.gladtbam.koi.core.model.ProxyType
import io.github.gladtbam.koi.core.model.ServerHeader
import io.github.gladtbam.koi.core.model.ServerProxy
import io.github.gladtbam.koi.core.model.ServerRoutes
import io.github.gladtbam.koi.core.model.ServerTls
import io.github.gladtbam.koi.core.model.openServerConnection
import java.io.FileNotFoundException
import java.io.IOException
import java.net.Authenticator
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.net.UnknownHostException
import java.security.KeyStore
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** 用本机的 HTTP 服务器当加密 DNS 和媒体服务器：媒体服务器的域名系统解析不到。 */
class KoiConnectionsTest {
    private val servers = mutableListOf<HttpServer>()

    /** 加密 DNS 收到的每个查询：域名和类型。 */
    private val queries = CopyOnWriteArrayList<String>()
    private val stop = CountDownLatch(1)
    private val pool = Executors.newCachedThreadPool()

    private val tls = object : ServerTls {
        override val trustManager: X509TrustManager =
            TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
                .apply { init(null as KeyStore?) }.trustManagers.filterIsInstance<X509TrustManager>().first()
        override val socketFactory: SSLSocketFactory = SSLSocketFactory.getDefault() as SSLSocketFactory
        override val hostnameVerifier: HostnameVerifier = HttpsURLConnection.getDefaultHostnameVerifier()
    }

    @After
    fun tearDown() {
        stop.countDown()
        servers.forEach { it.stop(0) }
        pool.shutdownNow()
    }

    private fun serve(answer: (HttpExchange) -> Unit): Int {
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.executor = pool
        server.createContext("/") { exchange -> exchange.use(answer) }
        server.start()
        servers += server
        return server.address.port
    }

    private fun HttpExchange.reply(code: Int, body: String = "") {
        val bytes = body.toByteArray()
        sendResponseHeaders(code, if (bytes.isEmpty()) -1 else bytes.size.toLong())
        if (bytes.isNotEmpty()) responseBody.write(bytes)
    }

    /** [HOST] 的 IPv4 地址是本机，别的域名都没有。 */
    private fun dnsServer(): String {
        val port = serve { exchange ->
            val message = Base64.getUrlDecoder().decode(exchange.requestURI.query.substringAfter("dns="))
            val labels = mutableListOf<String>()
            var at = 12
            while (message[at].toInt() != 0) {
                val length = message[at].toInt()
                labels += String(message, at + 1, length)
                at += length + 1
            }
            val type = message[at + 2].toInt()
            queries += "${labels.joinToString(".")} $type"
            val known = labels.joinToString(".") == HOST
            val question = message.copyOfRange(12, at + 5)
            val answered = known && type == TYPE_A
            val header = byteArrayOf(
                message[0], message[1], 0x81.toByte(), (if (known) 0x80 else 0x83).toByte(),
                0, 1, 0, if (answered) 1 else 0, 0, 0, 0, 0,
            )
            val record = byteArrayOf(0xC0.toByte(), 12, 0, 1, 0, 1, 0, 0, 0, 60, 0, 4, 127, 0, 0, 1)
            val body = header + question + if (answered) record else ByteArray(0)
            exchange.responseHeaders.add("Content-Type", "application/dns-message")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.write(body)
        }
        return "http://127.0.0.1:$port/dns-query"
    }

    private fun url(port: Int, path: String = "/"): URL = URI("http://$HOST:$port$path").toURL()

    private fun HttpURLConnection.text() = inputStream.use { it.readBytes().decodeToString() }

    @Test
    fun `没填时都用系统的`() {
        val connections = KoiConnections(tls) { null }
        assertThrows(UnknownHostException::class.java) { connections.lookup(HOST) }
        assertFalse(connections.open(url(80)) is OkHttpConnection)
        val proxied = KoiConnections(tls) { "https://dns.example.com/dns-query" }
        val proxy = Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved("proxy.example.com", 8080))
        assertFalse("走代理时域名由代理解析", proxied.open(url(80), proxy) is OkHttpConnection)
    }

    @Test
    fun `填了以后系统解析不到的域名也连得上，OkHttp 的客户端也一样`() {
        val address = dnsServer()
        val connections = KoiConnections(tls) { address }
        assertEquals(listOf("127.0.0.1"), connections.lookup(HOST).map { it.hostAddress })
        val port = serve { it.reply(200, "${it.requestHeaders.getFirst("Host")} ${it.requestHeaders.getFirst("X-A")}") }
        val connection = connections.open(url(port))
        connection.setRequestProperty("X-A", "1")
        assertEquals("$HOST:$port 1", connection.text())
        assertEquals("记几分钟，不用每次都问", 2, queries.size)

        val routes = object : ServerRoutes {
            override fun headersFor(server: URL, current: URL) = emptyList<ServerHeader>()

            override fun lookup(host: String) = connections.lookup(host)
        }
        val client = OkHttpClient.Builder().forServer(tls, routes).build()
        client.newCall(Request.Builder().url(url(port)).build()).execute().use { assertEquals(200, it.code) }
    }

    @Test
    fun `试一个地址能不能用`() = runBlocking {
        assertFalse("没有这个域名", DnsOverHttpsCheck.works(dnsServer()))
        assertEquals(setOf("example.com 1", "example.com 28"), queries.toSet())
        val broken = serve { it.reply(500) }
        assertFalse(DnsOverHttpsCheck.works("http://127.0.0.1:$broken/dns-query"))
    }

    @Test
    fun `局域网里的名字、加密 DNS 查不到的域名都问系统`() {
        val system = mutableListOf<String>()
        val address = dnsServer()
        val dns = KoiDns({ address }, system = {
            system += it
            listOf(InetAddress.getLoopbackAddress())
        })
        dns.lookup("nas")
        dns.lookup("nas.local")
        assertEquals(emptyList<String>(), queries.toList())
        dns.lookup("other.example.com")
        assertEquals(listOf("nas", "nas.local", "other.example.com"), system)
        assertTrue(queries.isNotEmpty())
    }

    @Test
    fun `加密 DNS 连不上时先用系统的，过半分钟再试，之前查到的接着用`() {
        var now = 0L
        var down = false
        val asked = mutableListOf<String>()
        val fake = Dns { host ->
            asked += host
            if (down) throw UnknownHostException(host).apply { initCause(SocketTimeoutException()) }
            listOf(InetAddress.getByAddress(byteArrayOf(10, 0, 0, 1)))
        }
        val systemAddress = InetAddress.getByAddress(byteArrayOf(10, 0, 0, 2))
        val dns = KoiDns({ "a" }, { listOf(systemAddress) }, { fake }, { now })
        fun last(host: String) = dns.lookup(host).single().address.last().toInt()

        assertEquals(1, last("a.com"))
        down = true
        now = 6 * 60_000
        assertEquals("过期了，但问不到新的", 1, last("a.com"))
        assertEquals("刚失败过，不再等它", 2, last("b.com"))
        assertEquals(listOf("a.com", "a.com"), asked)
        now += 31_000
        down = false
        assertEquals(1, last("b.com"))
    }

    @Test
    fun `真的连不上、答得不对时也用系统的，过半分钟再试`() {
        val broken = serve {
            queries += "broken"
            it.reply(503)
        }
        val portal = serve { it.reply(200, "<html>请先登录</html>") }
        for (address in listOf(
            "http://127.0.0.1:1/dns-query",
            "http://127.0.0.1:$broken/dns-query",
            "http://127.0.0.1:$portal/dns-query",
            "https://dns.example.com:99999/dns-query",
        )) {
            val dns = KoiDns({ address }, system = { listOf(InetAddress.getLoopbackAddress()) })
            assertEquals(address, listOf(InetAddress.getLoopbackAddress()), dns.lookup("a.example.com"))
            dns.lookup("b.example.com")
        }
        assertEquals("刚失败过，第二个域名不再问它", 2, queries.size)
    }

    @Test
    fun `刚失败过，系统也查不到的域名接着问加密 DNS`() {
        var down = true
        val fake = Dns { host ->
            if (down) throw ConnectException()
            listOf(InetAddress.getByAddress(host, byteArrayOf(10, 0, 0, 1)))
        }
        val dns = KoiDns({ "a" }, system = { throw UnknownHostException(it) }, connect = { fake }, nowMillis = { 0 })
        assertThrows(UnknownHostException::class.java) { dns.lookup("a.com") }
        down = false
        assertEquals("10.0.0.1", dns.lookup("a.com").single().hostAddress)
    }

    @Test
    fun `IP 地址和加密 DNS 自己的域名不问它`() {
        val system = mutableListOf<String>()
        val dns = KoiDns(
            { "https://dns.example.com/dns-query" },
            system = {
                system += it
                listOf(InetAddress.getLoopbackAddress())
            },
            connect = { throw AssertionError("不该问") },
        )
        val hosts = listOf("192.168.1.10", "2001:db8::1", "dns.example.com")
        hosts.forEach(dns::lookup)
        assertEquals(hosts, system)
    }

    @Test
    fun `走代理的不用加密 DNS，代理的登录照常`() {
        val address = dnsServer()
        val port = serve {
            if (it.requestHeaders.getFirst("Proxy-Authorization") == null) {
                it.responseHeaders.add("Proxy-Authenticate", "Basic realm=\"proxy\"")
                it.reply(407)
            } else {
                it.reply(200, "经过代理 ${it.requestURI}")
            }
        }
        val proxy = ServerProxy(ProxyType.HTTP, "localhost", port, "user", "password")
        val connections = KoiConnections(tls) { address }
        val routes = object : ServerRoutes {
            override val proxies = listOf(proxy)

            override fun headersFor(server: URL, current: URL) = emptyList<ServerHeader>()

            override fun proxyFor(server: URL) = proxy

            override fun lookup(host: String) = connections.lookup(host)

            override fun open(url: URL, proxy: Proxy?) = connections.open(url, proxy)
        }
        val url = url(80, "/x")
        Authenticator.setDefault(ProxyLogins { routes })
        try {
            val result = openServerConnection(url, emptyMap(), routes) {}
            assertEquals("经过代理 $url", result.connection.text())
        } finally {
            Authenticator.setDefault(null)
        }
        val client = OkHttpClient.Builder().forServer(tls, routes).build()
        client.newCall(Request.Builder().url(url).build()).execute().use { assertEquals(200, it.code) }
        assertEquals(emptyList<String>(), queries.toList())
    }

    @Test
    fun `换了地址，以前查到的不再用`() {
        var address = "a"
        val dns =
            KoiDns({ address }, connect = { used -> Dns { listOf(InetAddress.getByAddress(used, ByteArray(4))) } })
        assertEquals("a", dns.lookup("x.com").single().hostName)
        address = "b"
        assertEquals("b", dns.lookup("x.com").single().hostName)
    }

    private fun direct(url: String): OkHttpConnection = OkHttpConnection(URI(url).toURL(), OkHttpClient())

    @Test
    fun `响应、出错时的内容和系统的 HttpURLConnection 一样取`() {
        val port = serve { exchange ->
            when (exchange.requestURI.path) {
                "/range" -> {
                    exchange.responseHeaders.add("Content-Range", "bytes 2-3/10")
                    exchange.reply(206, exchange.requestHeaders.getFirst("Range"))
                }
                "/missing" -> exchange.reply(404, "没有")
                else -> exchange.reply(503, "忙")
            }
        }
        val range = direct("http://127.0.0.1:$port/range")
        range.setRequestProperty("Range", "bytes=2-3")
        assertEquals(206, range.responseCode)
        assertEquals("bytes 2-3/10", range.getHeaderField("content-range"))
        assertEquals(
            listOf("bytes 2-3/10"),
            range.headerFields.entries.first { it.key.equals("Content-Range", true) }.value,
        )
        assertNull(range.errorStream)
        assertEquals("bytes=2-3", range.text())

        val missing = direct("http://127.0.0.1:$port/missing")
        assertThrows(FileNotFoundException::class.java) { missing.inputStream }
        assertEquals("没有", missing.errorStream?.readBytes()?.decodeToString())
        val busy = direct("http://127.0.0.1:$port/busy")
        assertEquals(503, busy.responseCode)
        assertThrows(IOException::class.java) { busy.inputStream }
    }

    @Test
    fun `端口写错时当作连不上，不会崩溃`() {
        assertThrows(IOException::class.java) { direct("http://127.0.0.1:99999/").responseCode }
        runBlocking { assertFalse(DnsOverHttpsCheck.works("https://dns.example.com:99999/dns-query")) }
    }

    @Test
    fun `连不上时每次取都抛同一个异常，取响应头得到空的`() {
        val port = serve { }
        servers.last().stop(0)
        val connection = direct("http://127.0.0.1:$port/")
        val first = assertThrows(IOException::class.java) { connection.responseCode }
        assertEquals(first, assertThrows(IOException::class.java) { connection.inputStream })
        assertNull(connection.getHeaderField("Location"))
        assertTrue(connection.headerFields.isEmpty())
    }

    @Test
    fun `等太久按设的时间超时，别的线程断开时正在等的马上停下`() {
        val port = serve { stop.await(20, TimeUnit.SECONDS) }
        val slow = direct("http://127.0.0.1:$port/")
        slow.readTimeout = 200
        assertThrows(SocketTimeoutException::class.java) { slow.responseCode }

        val waiting = direct("http://127.0.0.1:$port/")
        var failure: IOException? = null
        val reader = thread {
            failure = assertThrows(IOException::class.java) { waiting.responseCode }
        }
        Thread.sleep(200)
        waiting.disconnect()
        reader.join(5_000)
        assertTrue("没有停下", failure != null)
        val cancelled = direct("http://127.0.0.1:$port/").apply { disconnect() }
        assertThrows(IOException::class.java) { cancelled.responseCode }
    }

    @Test
    fun `登录令牌不跟着重定向到别的主机，规则和用系统的连接时一样`() {
        val address = dnsServer()
        val seen = CopyOnWriteArrayList<String>()
        val other = serve { exchange ->
            seen += "other ${exchange.requestHeaders.getFirst("Authorization")}"
            exchange.reply(200, "ok")
        }
        val server = serve { exchange ->
            seen += "server ${exchange.requestHeaders.getFirst("Authorization")}"
            exchange.responseHeaders.add("Location", "http://127.0.0.1:$other/file")
            exchange.reply(302)
        }
        val connections = KoiConnections(tls) { address }
        val routes = object : ServerRoutes {
            override fun headersFor(server: URL, current: URL) = emptyList<ServerHeader>()

            override fun open(url: URL, proxy: Proxy?) = connections.open(url, proxy)
        }
        val result = openServerConnection(url(server), mapOf("Authorization" to "secret"), routes) {}
        assertFalse(result.onServer)
        assertEquals("ok", result.connection.text())
        assertEquals(listOf("server secret", "other null"), seen)
    }

    private companion object {
        const val HOST = "media.koi-tests.example"
        const val TYPE_A = 1
    }
}
