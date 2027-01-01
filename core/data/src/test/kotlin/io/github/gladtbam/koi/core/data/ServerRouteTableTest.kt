package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.Connections
import io.github.gladtbam.koi.core.model.ProxyType
import io.github.gladtbam.koi.core.model.ServerHeader
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerProxy
import io.github.gladtbam.koi.core.model.ServerRoute
import io.github.gladtbam.koi.core.model.ServerType
import java.io.IOException
import java.net.URI
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerRouteTableTest {

    private val key = ServerHeader("X-Key", "secret")
    private val headers = ServerRouteTable(Connections.System)

    private fun sent(url: String) = URI(url).toURL().let { headers.headersFor(it, it) }

    private fun server(address: String) = ServerInfo("server-1", "NAS", "1", ServerType.JELLYFIN, address)

    private fun known(address: String, vararg values: ServerHeader) =
        ServerRouteTable.Known("server-1", ServerRoute(listOf(URI(address).toURL()), values.toList()))

    @Test
    fun `填了以后只发给正在连接的地址，离开登录页就不再发`() {
        headers.put(key)
        assertEquals(emptyList<ServerHeader>(), sent("https://nas.example.com"))

        headers.connectTo("https://nas.example.com")
        assertEquals(listOf(key), sent("https://nas.example.com/System/Info/Public"))
        assertEquals(emptyList<ServerHeader>(), sent("https://other.example.com"))
        assertTrue(headers.isFor("nas.example.com"))
        assertFalse(headers.isFor("other.example.com"))
        // 改连别的，前一个就不再发
        headers.connectTo("https://other.example.com")
        assertEquals(emptyList<ServerHeader>(), sent("https://nas.example.com"))

        headers.clear()
        assertEquals(emptyList<ServerHeader>(), sent("https://other.example.com"))
        assertEquals(emptyList<String>(), headers.names.value)
    }

    @Test
    fun `断了的地址换成现在用的，同一台服务器的别的地址不动`() {
        val lan = "http://192.168.1.10:8096/emby"
        val wan = "https://nas.example.com"
        val vpn = "http://100.64.0.2:8096"
        val both = server(wan).copy(addresses = listOf(lan, wan, vpn))

        headers.moves.settle(both, working = setOf(vpn))
        assertEquals("$wan/Items?a=1", inUse("$lan/Items?a=1"))
        assertEquals("$vpn/Items", inUse("$vpn/Items"))
        assertEquals("https://other.example.com/a", inUse("https://other.example.com/a"))

        // 又换回局域网的
        headers.moves.settle(both.copy(baseUrl = lan), working = emptySet())
        assertEquals("$lan/Items", inUse("$lan/Items"))
        assertEquals("$lan/Items", inUse("$wan/Items"))
        // 删掉了两个地址：手里还是旧地址的页面照样能用
        headers.moves.settle(server(wan), working = emptySet())
        assertEquals("$wan/Items", inUse("$lan/Items"))
        assertEquals("$wan/Items", inUse("$wan/Items"))
    }

    private fun inUse(url: String) = headers.inUse(URI(url).toURL()).toString()

    private fun saved(id: String, vararg addresses: String) =
        ServerRouteTable.Known(id, ServerRoute(addresses.map { URI(it).toURL() }, emptyList()))

    @Test
    fun `几台服务器填了同一个地址时不换，不把一台的令牌发到另一台`() {
        val lan = "http://192.168.1.10:8096"
        val wan = "https://a.example.com"
        val a = server(wan).copy(addresses = listOf(lan, wan))
        headers.store(listOf(saved("server-1", lan, wan)))
        headers.moves.settle(a, working = emptySet())
        assertEquals("$wan/Items", inUse("$lan/Items"))

        // 另一个家里的服务器正好也是这个地址：正在登录时不动，登录以后说不清是谁的
        headers.connected(server(lan).copy(id = "server-2"))
        assertEquals("$lan/Users/AuthenticateByName", inUse("$lan/Users/AuthenticateByName"))
        headers.store(listOf(saved("server-1", lan, wan), saved("server-2", lan)))
        headers.clear()
        assertEquals("$lan/Items", inUse("$lan/Items"))
        // 退出了第一台的账号，它换过的也不留着
        headers.store(listOf(saved("server-2", lan)))
        assertEquals("$lan/Items", inUse("$lan/Items"))
        headers.store(listOf(saved("server-1", lan, wan)))
        assertEquals("$lan/Items", inUse("$lan/Items"))
    }

    @Test
    fun `一个主机上按路径或端口分给几台服务器时各换各的`() {
        val lan = "http://nas:8096"
        val wan = "https://home.example.com"
        headers.store(
            listOf(saved("server-1", lan, wan), saved("emby", "$wan/emby"), saved("other", "https://nas:8920")),
        )
        headers.moves.settle(server(lan).copy(addresses = listOf(lan, wan)), working = emptySet())
        assertEquals("$lan/Items", inUse("$wan/Items"))
        assertEquals("$wan/emby/Items", inUse("$wan/emby/Items"))
        assertEquals("$lan/embypremiere", inUse("$wan/embypremiere"))

        headers.moves.settle(server(wan).copy(addresses = listOf(lan, wan)), working = emptySet())
        assertEquals("$wan/Items", inUse("$lan/Items"))
        assertEquals("https://nas:8920/Items", inUse("https://nas:8920/Items"))
    }

    @Test
    fun `同一台服务器的另一个地址上的也算它的，别的服务器的不算`() {
        val lan = "http://nas:8096"
        val wan = "https://home.example.com"
        headers.store(listOf(saved("server-1", lan, wan), saved("emby", "$wan/emby")))
        fun addressFor(url: String, server: String = lan) =
            headers.addressFor(URI(url).toURL(), URI(server).toURL()).toString()
        assertEquals(wan, addressFor("$wan/videos/1/segment.ts"))
        assertEquals(lan, addressFor("$lan/videos/1/segment.ts"))
        assertEquals(lan, addressFor("$wan/emby/videos/1/segment.ts"))
        assertEquals(lan, addressFor("https://cdn.example.net/segment.ts"))
        assertEquals("http://nobody", addressFor("$wan/a", server = "http://nobody"))
    }

    @Test
    fun `连不上时才去找，已经换好了就不再找`() {
        val lan = "http://192.168.1.10:8096"
        val wan = "https://nas.example.com"
        val url = URI("$lan/Items").toURL()
        assertNull(headers.findAnother(url))
        var looked = 0
        headers.onUnreachable = { looked++ }
        assertNull(headers.findAnother(url))
        headers.onUnreachable = {
            looked++
            headers.moves.settle(server(wan).copy(addresses = listOf(lan, wan)), working = emptySet())
        }
        assertEquals("$wan/Items", headers.findAnother(url).toString())
        assertEquals("$wan/Items", headers.findAnother(url).toString())
        assertEquals(2, looked)
    }

    @Test
    fun `没写协议时填了请求头就只用 https，没填时照原样`() {
        assertEquals("nas:8096", headers.connectTo("nas:8096"))
        headers.put(key)
        assertEquals("https://nas:8096", headers.connectTo("nas:8096"))
        assertEquals(emptyList<ServerHeader>(), sent("http://nas:8096"))
        assertEquals("http://nas:8096", headers.connectTo("http://nas:8096"))
        assertEquals(listOf(key), sent("http://nas:8096"))
    }

    @Test
    fun `局域网里发现的服务器不带填的请求头，登录后也不存`() {
        headers.put(key)
        headers.connectTo("https://nas.example.com")
        headers.connectWithout()
        assertEquals(emptyList<ServerHeader>(), sent("https://nas.example.com"))
        assertNull(headers.entered(server("https://nas.example.com")))
        assertFalse(headers.isFor("https://nas.example.com"))
        // 填的还在，回去手动输入地址时不用重填
        assertEquals(listOf("X-Key"), headers.names.value)
    }

    @Test
    fun `登录到了别的地址时不算是给它填的`() {
        headers.put(key)
        headers.connectTo("https://nas.example.com")
        assertEquals(listOf(key), headers.entered(server("https://nas.example.com/emby")))
        assertNull(headers.entered(server("https://elsewhere.example.com")))
    }

    @Test
    fun `给服务器加地址时，只在试的时候发给新地址`() = runTest {
        headers.store(listOf(known("https://nas.example.com", key)))
        val during = headers.tryAddress("server-1", "https://new.example.com") { sent("https://new.example.com") }
        assertEquals(listOf(key), during)
        assertEquals(emptyList<ServerHeader>(), sent("https://new.example.com"))

        runCatching { headers.tryAddress("server-1", "https://new.example.com") { throw IOException() } }
        assertEquals(emptyList<ServerHeader>(), sent("https://new.example.com"))
    }

    @Test
    fun `有 https 地址的服务器，试 http 的新地址时不带`() = runTest {
        headers.store(listOf(known("https://nas.example.com", key)))
        for (address in listOf("http://192.168.1.10:8096", "192.168.1.10:8096")) {
            assertEquals(
                emptyList<ServerHeader>(),
                headers.tryAddress("server-1", address) { sent("http://192.168.1.10:8096") },
            )
        }
        // 别的服务器、没填请求头的服务器
        assertEquals(
            emptyList<ServerHeader>(),
            headers.tryAddress("server-2", "https://new.example.com") { sent("https://new.example.com") },
        )
    }

    @Test
    fun `刚写进文件的比从文件里读到的新`() {
        headers.store(listOf(known("https://nas.example.com", key)))
        headers.load(listOf(known("https://nas.example.com")))
        assertEquals(listOf(key), sent("https://nas.example.com"))
    }

    @Test
    fun `报的 ID 是保存着的服务器、地址却没用过时认得出来`() {
        assertFalse(headers.isNewAddress(server("https://evil.example.com")))
        headers.store(listOf(known("http://nas.example.com:8096", key)))
        assertTrue(headers.isNewAddress(server("https://evil.example.com")))
        assertTrue(headers.isNewAddress(server("http://nas.example.com:8097")))
        assertFalse(headers.isNewAddress(server("http://nas.example.com:8096/jellyfin")))
        // 同一个主机换成了 https
        assertFalse(headers.isNewAddress(server("https://nas.example.com")))
        assertFalse(headers.isNewAddress(server("https://evil.example.com").copy(id = "server-2")))
    }

    private val proxy = ServerProxy(ProxyType.HTTP, "192.168.1.2", 7890)

    private fun proxy(url: String) = headers.proxyFor(URI(url).toURL())

    @Test
    fun `登录页填的代理只用于手动输入的地址，离开后不再用`() {
        headers.setProxy(proxy)
        assertNull(proxy("https://nas.example.com"))
        // 没有填请求头，地址照原样
        assertEquals("nas.example.com", headers.connectTo("nas.example.com"))
        assertEquals(proxy, proxy("http://nas.example.com:8096"))
        assertEquals(proxy, headers.enteredProxy(server("http://nas.example.com:8096")))
        // 局域网里找到的直接连，手机上填的地址也走代理
        headers.connectWithout()
        assertNull(proxy("http://nas.example.com:8096"))
        headers.connectWithout("friend.example.com")
        assertEquals(proxy, proxy("https://friend.example.com"))

        headers.clear()
        assertNull(proxy("https://friend.example.com"))
        assertNull(headers.proxy.value)
    }

    @Test
    fun `连接时转到了别的主机，登录也走填的代理，请求头不跟过去`() {
        headers.setProxy(proxy)
        headers.put(key)
        headers.connectTo("https://nas.example.com")
        val moved = server("https://media.example.net")
        headers.connected(moved)
        assertEquals(proxy, proxy("https://media.example.net"))
        assertEquals(proxy, headers.enteredProxy(moved))
        assertEquals(emptyList<ServerHeader>(), headers.sentTo(moved))
        assertNull(headers.entered(moved))
        // 没填代理的不会多出来
        headers.connectWithout()
        headers.connected(moved)
        assertNull(proxy("https://media.example.net"))
    }

    @Test
    fun `给服务器添加地址时也走它的代理，添加的是局域网地址就不走`() = runTest {
        val route = ServerRoute(listOf(URI("https://nas.example.com").toURL()), emptyList(), proxy)
        headers.store(listOf(ServerRouteTable.Known("server-1", route)))
        assertEquals(
            proxy,
            headers.tryAddress("server-1", "https://new.example.com") { proxy("https://new.example.com") },
        )
        assertNull(headers.tryAddress("server-1", "http://192.168.1.10:8096") { proxy("http://192.168.1.10:8096") })
        assertNull(headers.tryAddress("nobody", "https://new.example.com") { proxy("https://new.example.com") })
        assertNull(proxy("https://new.example.com"))
    }
}
