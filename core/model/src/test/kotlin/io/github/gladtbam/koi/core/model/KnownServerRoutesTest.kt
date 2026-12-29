package io.github.gladtbam.koi.core.model

import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KnownServerRoutesTest {

    private val nas = listOf(ServerHeader("X-Key", "nas"))
    private val friend = listOf(ServerHeader("X-Key", "friend"))

    private fun route(headers: List<ServerHeader>, vararg addresses: String) =
        ServerRoute(addresses.map { URI(it).toURL() }, headers)

    private fun KnownServerRoutes.sent(server: String, current: String = server) =
        headersFor(URI(server).toURL(), URI(current).toURL())

    @Test
    fun `发给服务器自己的都带，路径不同也一样`() {
        val routes = KnownServerRoutes(listOf(route(nas, "https://nas.example.com")))
        for (url in listOf(
            "https://nas.example.com",
            "https://NAS.example.com/Items?x=1",
            "https://nas.example.com:443/socket",
        )) {
            assertEquals(url, nas, routes.sent(url))
        }
        assertEquals(nas, routes.sent("https://nas.example.com/a", "https://nas.example.com/b"))
    }

    @Test
    fun `别的主机、别的端口、别的账号的服务器都不带`() {
        val routes =
            KnownServerRoutes(
                listOf(route(nas, "https://nas.example.com"), route(emptyList(), "https://friend.example.com")),
            )
        for (
        url in listOf(
            "https://friend.example.com/Items",
            "https://api.github.com/repos",
            "https://example.com/",
            "https://cdn.nas.example.com/",
            "https://nas.example.com.evil.com/",
            "https://nas.example.com@evil.com/",
            "https://nas.example.com:8443/",
        )
        ) {
            assertEquals(url, emptyList<ServerHeader>(), routes.sent(url))
            assertEquals(url, emptyList<ServerHeader>(), routes.sent("https://nas.example.com/", url))
        }
    }

    @Test
    fun `别的主机跳回服务器时也不带`() {
        val routes = KnownServerRoutes(listOf(route(nas, "https://nas.example.com")))
        assertEquals(emptyList<ServerHeader>(), routes.sent("https://evil.com/", "https://nas.example.com/"))
    }

    @Test
    fun `给 https 填的不发到 http，从 http 换到 https 时照样带`() {
        val https = KnownServerRoutes(listOf(route(nas, "https://nas.example.com")))
        assertEquals(emptyList<ServerHeader>(), https.sent("http://nas.example.com/"))
        assertEquals(emptyList<ServerHeader>(), https.sent("https://nas.example.com/", "http://nas.example.com/"))

        val http = KnownServerRoutes(listOf(route(nas, "http://nas.example.com:8096")))
        assertEquals(nas, http.sent("http://nas.example.com:8096/"))
        assertEquals(nas, http.sent("http://nas.example.com:8096/", "https://nas.example.com/"))
    }

    @Test
    fun `有 https 地址的服务器，局域网里的 http 地址不带`() {
        val routes = KnownServerRoutes(listOf(route(nas, "http://192.168.1.10:8096", "https://nas.example.com")))
        assertEquals(emptyList<ServerHeader>(), routes.sent("http://192.168.1.10:8096/"))
        assertEquals(nas, routes.sent("https://nas.example.com/"))
        assertEquals(
            nas,
            KnownServerRoutes(listOf(route(nas, "http://192.168.1.10:8096"))).sent("http://192.168.1.10:8096/"),
        )
    }

    @Test
    fun `同一个主机上按路径分给几台服务器时各带各的`() {
        val routes = KnownServerRoutes(
            listOf(
                route(nas, "https://example.com/jellyfin"),
                route(friend, "https://example.com/emby"),
                route(emptyList(), "https://example.com/open"),
            ),
        )
        assertEquals(nas, routes.sent("https://example.com/jellyfin/Items"))
        assertEquals(friend, routes.sent("https://example.com/emby/Items"))
        assertEquals(emptyList<ServerHeader>(), routes.sent("https://example.com/open/Items"))
        // 名称开头一样的不是同一个路径
        assertEquals(emptyList<ServerHeader>(), routes.sent("https://example.com/jellyfin2/Items"))
        assertEquals(
            emptyList<ServerHeader>(),
            routes.sent("https://example.com/jellyfin/a", "https://example.com/open/a"),
        )
    }

    @Test
    fun `正在登录的服务器用刚填的，别的服务器不受影响`() {
        val typed = listOf(ServerHeader("X-Key", "new"))
        val routes =
            KnownServerRoutes(
                listOf(route(nas, "https://nas.example.com")),
                connecting = route(typed, "https://nas.example.com"),
            )
        assertEquals(typed, routes.sent("https://nas.example.com/"))

        val other =
            KnownServerRoutes(
                listOf(route(nas, "https://nas.example.com")),
                connecting = route(typed, "https://new.example.com"),
            )
        assertEquals(nas, other.sent("https://nas.example.com/"))
        assertEquals(typed, other.sent("https://new.example.com/"))
        assertEquals(emptyList<ServerHeader>(), other.sent("https://new.example.com:8920/"))
        assertEquals(emptyList<ServerHeader>(), other.sent("http://new.example.com/"))
    }

    @Test
    fun `地址写得不对时没有主机可比`() {
        assertEquals("https", serverUrl("nas.example.com:8920")?.protocol)
        assertEquals("http", serverUrl(" http://nas ")?.protocol)
        assertEquals("xn--fiq228c.example.com", serverUrl("https://中文.example.com/a")?.host)
        for (address in listOf("", "  ", "https://", "nas example", "ftp2://nas", "https://[")) {
            assertNull(
                address,
                serverUrl(address),
            )
        }
    }

    private val proxy = ServerProxy(ProxyType.SOCKS5, "192.168.1.2", 1080)

    private fun proxied(vararg addresses: String) = ServerRoute(addresses.map { URI(it).toURL() }, emptyList(), proxy)

    private fun KnownServerRoutes.proxy(url: String) = proxyFor(URI(url).toURL())

    @Test
    fun `代理只给填了它的服务器用，同一个主机上不看路径`() {
        val routes =
            KnownServerRoutes(
                listOf(proxied("https://nas.example.com/jellyfin"), route(emptyList(), "https://friend.example.com")),
            )
        assertEquals(proxy, routes.proxy("https://nas.example.com/jellyfin/Items"))
        assertEquals(proxy, routes.proxy("https://nas.example.com/"))
        assertNull(routes.proxy("https://nas.example.com:9000/"))
        assertNull(routes.proxy("https://friend.example.com/"))
        assertNull(routes.proxy("https://github.com/"))
        assertEquals(listOf(proxy), routes.proxies)
    }

    @Test
    fun `连接时另外试的默认端口也走代理`() {
        val routes = KnownServerRoutes(listOf(proxied("https://nas.example.com/jellyfin")))
        assertEquals(proxy, routes.proxy("https://nas.example.com:8920/jellyfin/System/Info/Public"))
        assertNull(routes.proxy("http://nas.example.com:8096/"))
        // 写明了端口的不会去试
        assertNull(
            KnownServerRoutes(listOf(proxied("https://nas.example.com:443"))).proxy("https://nas.example.com:8920/"),
        )
    }

    @Test
    fun `同一个主机上的另一台服务器没填代理时直接连`() {
        val both = listOf(proxied("http://nas.example.com:8096"), route(emptyList(), "https://nas.example.com:8920"))
        for (known in listOf(both, both.reversed())) {
            assertNull(KnownServerRoutes(known).proxy("https://nas.example.com:8920/Items"))
            assertEquals(proxy, KnownServerRoutes(known).proxy("http://nas.example.com:8096/Items"))
        }
    }

    @Test
    fun `另外有外网地址时，局域网地址直接连，只有局域网地址时走代理`() {
        for (local in listOf("192.168.1.10", "10.0.0.2", "172.20.0.1", "[fd12::1]", "[fe80::1]", "nas", "nas.local")) {
            val both = KnownServerRoutes(listOf(proxied("http://$local:8096", "https://nas.example.com")))
            assertNull(local, both.proxy("http://$local:8096/Items"))
            assertEquals(local, proxy, both.proxy("https://nas.example.com/Items"))
            assertEquals(
                local,
                proxy,
                KnownServerRoutes(listOf(proxied("http://$local:8096"))).proxy("http://$local:8096/"),
            )
        }
        for (remote in listOf("172.32.0.1", "8.8.8.8", "100.64.0.1", "10.example.com")) {
            val both = KnownServerRoutes(listOf(proxied("http://$remote:8096", "https://nas.example.com")))
            assertEquals(remote, proxy, both.proxy("http://$remote:8096/"))
        }
    }

    @Test
    fun `正在登录的只按主机认，协议和端口还在试，比保存着的优先`() {
        val typed = ServerProxy(ProxyType.HTTP, "proxy", 3128)
        val routes =
            KnownServerRoutes(
                listOf(proxied("https://nas.example.com")),
                connectingProxy = ConnectingProxy("NAS.example.com", typed),
            )
        assertEquals(typed, routes.proxy("http://nas.example.com:8096/"))
        assertEquals(typed, routes.proxy("https://nas.example.com/"))
        assertNull(routes.proxy("https://other.example.com/"))
        assertEquals(listOf(typed, proxy), routes.proxies)
    }
}
