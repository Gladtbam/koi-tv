package io.github.gladtbam.koi.core.model

import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HeaderRoutesTest {

    private val nas = listOf(ServerHeader("X-Key", "nas"))
    private val friend = listOf(ServerHeader("X-Key", "friend"))

    private fun route(headers: List<ServerHeader>, vararg addresses: String) = HeaderRoute(addresses.map { URI(it).toURL() }, headers)

    private fun HeaderRoutes.sent(server: String, current: String = server) = headersFor(URI(server).toURL(), URI(current).toURL())

    @Test
    fun `发给服务器自己的都带，路径不同也一样`() {
        val routes = HeaderRoutes(listOf(route(nas, "https://nas.example.com")))
        for (url in listOf("https://nas.example.com", "https://NAS.example.com/Items?x=1", "https://nas.example.com:443/socket")) {
            assertEquals(url, nas, routes.sent(url))
        }
        assertEquals(nas, routes.sent("https://nas.example.com/a", "https://nas.example.com/b"))
    }

    @Test
    fun `别的主机、别的端口、别的账号的服务器都不带`() {
        val routes = HeaderRoutes(listOf(route(nas, "https://nas.example.com"), route(emptyList(), "https://friend.example.com")))
        for (
        url in listOf(
            "https://friend.example.com/Items", "https://api.github.com/repos", "https://example.com/", "https://cdn.nas.example.com/",
            "https://nas.example.com.evil.com/", "https://nas.example.com@evil.com/", "https://nas.example.com:8443/",
        )
        ) {
            assertEquals(url, emptyList<ServerHeader>(), routes.sent(url))
            assertEquals(url, emptyList<ServerHeader>(), routes.sent("https://nas.example.com/", url))
        }
    }

    @Test
    fun `别的主机跳回服务器时也不带`() {
        val routes = HeaderRoutes(listOf(route(nas, "https://nas.example.com")))
        assertEquals(emptyList<ServerHeader>(), routes.sent("https://evil.com/", "https://nas.example.com/"))
    }

    @Test
    fun `给 https 填的不发到 http，从 http 换到 https 时照样带`() {
        val https = HeaderRoutes(listOf(route(nas, "https://nas.example.com")))
        assertEquals(emptyList<ServerHeader>(), https.sent("http://nas.example.com/"))
        assertEquals(emptyList<ServerHeader>(), https.sent("https://nas.example.com/", "http://nas.example.com/"))

        val http = HeaderRoutes(listOf(route(nas, "http://nas.example.com:8096")))
        assertEquals(nas, http.sent("http://nas.example.com:8096/"))
        assertEquals(nas, http.sent("http://nas.example.com:8096/", "https://nas.example.com/"))
    }

    @Test
    fun `有 https 地址的服务器，局域网里的 http 地址不带`() {
        val routes = HeaderRoutes(listOf(route(nas, "http://192.168.1.10:8096", "https://nas.example.com")))
        assertEquals(emptyList<ServerHeader>(), routes.sent("http://192.168.1.10:8096/"))
        assertEquals(nas, routes.sent("https://nas.example.com/"))
        assertEquals(nas, HeaderRoutes(listOf(route(nas, "http://192.168.1.10:8096"))).sent("http://192.168.1.10:8096/"))
    }

    @Test
    fun `同一个主机上按路径分给几台服务器时各带各的`() {
        val routes = HeaderRoutes(
            listOf(route(nas, "https://example.com/jellyfin"), route(friend, "https://example.com/emby"), route(emptyList(), "https://example.com/open")),
        )
        assertEquals(nas, routes.sent("https://example.com/jellyfin/Items"))
        assertEquals(friend, routes.sent("https://example.com/emby/Items"))
        assertEquals(emptyList<ServerHeader>(), routes.sent("https://example.com/open/Items"))
        // 名称开头一样的不是同一个路径
        assertEquals(emptyList<ServerHeader>(), routes.sent("https://example.com/jellyfin2/Items"))
        assertEquals(emptyList<ServerHeader>(), routes.sent("https://example.com/jellyfin/a", "https://example.com/open/a"))
    }

    @Test
    fun `正在登录的服务器用刚填的，别的服务器不受影响`() {
        val typed = listOf(ServerHeader("X-Key", "new"))
        val routes = HeaderRoutes(listOf(route(nas, "https://nas.example.com")), connecting = route(typed, "https://nas.example.com"))
        assertEquals(typed, routes.sent("https://nas.example.com/"))

        val other = HeaderRoutes(listOf(route(nas, "https://nas.example.com")), connecting = route(typed, "https://new.example.com"))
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
        for (address in listOf("", "  ", "https://", "nas example", "ftp2://nas", "https://[")) assertNull(address, serverUrl(address))
    }
}
