package io.github.gladtbam.koi.core.data.network

import io.github.gladtbam.koi.core.model.ProxyType
import io.github.gladtbam.koi.core.model.ServerHeader
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerProxy
import io.github.gladtbam.koi.core.model.ServerRoutes
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import java.net.InetAddress
import java.net.URL
import java.net.UnknownHostException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LocalNetworkAccessTest {

    private class FakePlatform(override var granted: Boolean = false, override var answered: Boolean = false) :
        LocalNetworkPlatform {
        override var systemAsked = false
    }

    private val home = session("home", "http://192.168.1.10:8096")
    private val away = session("away", "https://media.example.com")
    private val sessions = FakeSessionRepository(listOf(home, away), active = home)
    private val noticeRead = MutableStateFlow(true)

    private fun session(id: String, address: String) = Session(
        ServerInfo(id, id, "10.11.0", ServerType.JELLYFIN, address),
        userId = "user",
        userName = "koi",
        accessToken = "token",
    )

    private fun access(platform: LocalNetworkPlatform, routes: ServerRoutes = ServerRoutes { _, _ -> emptyList() }) =
        DefaultLocalNetworkAccess(platform, sessions, noticeRead, routes) { "192.168." in it }

    private fun TestScope.settle(access: LocalNetworkAccess, session: Session) =
        launch(UnconfinedTestDispatcher(testScheduler)) { access.settleFor(session.key) }

    private fun TestScope.request(access: LocalNetworkAccess, address: String? = null, again: Boolean = true) =
        async(UnconfinedTestDispatcher(testScheduler)) { access.request(address, again) }

    @Test
    fun `不需要权限的系统上什么也不问`() = runTest {
        val access = access(FakePlatform(granted = true))
        assertTrue(settle(access, home).isCompleted)
        assertTrue(access.request())
        assertEquals(LocalNetworkState.ALLOWED, access.state.value)
    }

    @Test
    fun `第一次进入账号前先问，页面还没显示，不等说明页`() = runTest {
        noticeRead.value = false
        val access = access(FakePlatform())
        val settling = settle(access, away)
        assertEquals(LocalNetworkState.ASKING, access.state.value)
        assertTrue(access.settling.value)
        assertFalse(settling.isCompleted)

        access.answer(allowed = true)
        assertTrue(settling.isCompleted)
        assertFalse(access.settling.value)
        assertEquals(LocalNetworkState.ALLOWED, access.state.value)
    }

    @Test
    fun `还没登录时看完说明页才问，不算在等着连服务器`() = runTest {
        noticeRead.value = false
        val access = access(FakePlatform())
        val searching = request(access)
        assertEquals(LocalNetworkState.UNDECIDED, access.state.value)

        noticeRead.value = true
        assertEquals(LocalNetworkState.ASKING, access.state.value)
        assertFalse(access.settling.value)
        access.answer(allowed = true)
        assertTrue(searching.await())
    }

    @Test
    fun `以前没有允许时，服务器在互联网上就不再问`() = runTest {
        val access = access(FakePlatform(answered = true))
        assertTrue(settle(access, away).isCompleted)
        assertEquals(LocalNetworkState.DENIED, access.state.value)
    }

    @Test
    fun `以前没有允许、服务器在局域网里时再问，一次运行里只问一次`() = runTest {
        val access = access(FakePlatform(answered = true))
        val settling = settle(access, home)
        assertEquals(LocalNetworkState.ASKING, access.state.value)
        access.answer(allowed = false)
        assertTrue(settling.isCompleted)

        assertTrue(settle(access, home).isCompleted)
        assertEquals(LocalNetworkState.DENIED, access.state.value)
    }

    @Test
    fun `换到局域网里的服务器时问`() = runTest {
        val access = access(FakePlatform(answered = true))
        settle(access, away)
        settle(access, home)
        assertEquals(LocalNetworkState.ASKING, access.state.value)
        access.answer(allowed = true)
    }

    @Test
    fun `用户要用局域网时可以再问`() = runTest {
        val access = access(FakePlatform())
        val first = request(access)
        access.answer(allowed = false)
        assertFalse(first.await())

        assertFalse(access.request(again = false))
        val second = request(access)
        assertEquals(LocalNetworkState.ASKING, access.state.value)
        access.answer(allowed = true)
        assertTrue(second.await())
    }

    @Test
    fun `连互联网上的地址不用问`() = runTest {
        val access = access(FakePlatform())
        assertFalse(access.request("https://media.example.com"))
        assertEquals(LocalNetworkState.UNDECIDED, access.state.value)

        val local = request(access, "192.168.1.10")
        assertEquals(LocalNetworkState.ASKING, access.state.value)
        access.answer(allowed = true)
        assertTrue(local.await())
    }

    @Test
    fun `在系统设置里允许以后回来就能用`() = runTest {
        val platform = FakePlatform()
        val access = access(platform)
        val asking = request(access)
        access.refresh()
        assertFalse(asking.isCompleted)

        platform.granted = true
        access.refresh()
        assertTrue(asking.await())
    }

    @Test
    fun `没查到域名和查到是外网分得开`() = runTest {
        suspend fun find(resolve: (String) -> List<InetAddress>) =
            findLocalAddress("https://nas.example.com", UnconfinedTestDispatcher(testScheduler), resolve)
        assertEquals(true, find { listOf(InetAddress.getByName("10.0.0.5")) })
        assertEquals(false, find { listOf(InetAddress.getByName("203.0.113.7")) })
        assertNull(find { throw UnknownHostException(it) })
    }

    @Test
    fun `局域网里的地址`() = runTest {
        val hosts =
            mapOf(
                "nas.example.com" to "10.0.0.5",
                "media.example.com" to "203.0.113.7",
                "ts.example.com" to "100.100.1.2",
            )
        suspend fun local(address: String) = isLocalAddress(address, UnconfinedTestDispatcher(testScheduler)) { host ->
            // 数字地址不会真的去查 DNS
            if (host.any { it.isLetter() } && ':' !in host) {
                listOf(InetAddress.getByName(hosts[host] ?: throw UnknownHostException(host)))
            } else {
                listOf(InetAddress.getByName(host))
            }
        }
        for (address in listOf(
            "192.168.1.10:8096", "http://10.0.0.2", "http://172.20.3.4:8096/jellyfin", "http://169.254.1.1",
            "http://[fd00::1]:8096",
            "http://[fe80::1]", "http://nas:8096", "nas", "http://jellyfin.local:8096", "https://nas.example.com",
        )) {
            assertTrue(address, local(address))
        }
        for (address in listOf(
            "https://media.example.com",
            "http://8.8.8.8:8096",
            "http://172.32.0.1",
            "http://[2001:db8::1]",
            "https://ts.example.com",
            "https://unknown.example.com",
            "",
        )) {
            assertFalse(address, local(address))
        }
    }

    @Test
    fun `走代理时看代理在不在局域网里`() = runTest {
        fun routes(proxyHost: String) = object : ServerRoutes {
            override fun headersFor(server: URL, current: URL) = emptyList<ServerHeader>()
            override fun proxyFor(server: URL) = ServerProxy(ProxyType.HTTP, proxyHost, 7890)
        }
        val nearby = request(access(FakePlatform(), routes("192.168.1.2")), "https://nas.example.com")
        assertFalse(nearby.isCompleted)
        nearby.cancel()
        // 代理在外网时，局域网的写法也是在代理那边的，不用问
        assertFalse(request(access(FakePlatform(), routes("proxy.example.com")), "http://192.168.1.10:8096").await())
    }
}
