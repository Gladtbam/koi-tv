package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.PlaybackPermissions
import io.github.gladtbam.koi.core.model.ProxyType
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerProxy
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ReadySessionTest {

    private val lan = "http://192.168.1.10:8096"
    private val wan = "https://nas.example.com"
    private val server =
        ServerInfo("server-1", "家里的服务器", "12.0.0", ServerType.JELLYFIN, lan, addresses = listOf(lan, wan))
    private val session = Session(server, userId = "user-1", userName = "小明", accessToken = "token-1")

    private val active = MutableStateFlow<Session?>(session)
    private val gate = MutableStateFlow<AccountGateState>(AccountGateState.Entered(session.key))
    private val addresses = FakeAddresses()

    private fun TestScope.record(flow: Flow<Session?>): List<String?> {
        val seen = mutableListOf<String?>()
        backgroundScope.launch { flow.collect { seen += it?.server?.baseUrl } }
        runCurrent()
        return seen
    }

    @Test
    fun `选好账号之前没有`() = runTest {
        gate.value = AccountGateState.Choosing
        val seen = record(readySession(active, gate, addresses).session)
        assertEquals(listOf(null), seen)

        gate.value = AccountGateState.Entered(session.key)
        runCurrent()
        assertEquals(listOf(null, lan), seen)
    }

    @Test
    fun `进入账号前问能不能连接局域网时没有，答完再发一次`() = runTest {
        val asking = MutableStateFlow(false)
        val seen = record(readySession(active, gate, addresses, asking).session)
        asking.value = true
        runCurrent()
        asking.value = false
        runCurrent()
        assertEquals(listOf(lan, null, lan), seen)
    }

    @Test
    fun `核对过服务器地址之后才有，换了地址再发一次`() = runTest {
        addresses.unchecked.value = setOf(lan)
        val seen = record(readySession(active, gate, addresses).session)
        assertEquals(listOf(null), seen)

        addresses.unchecked.value = emptySet()
        runCurrent()
        active.value = session.copy(server = server.copy(baseUrl = wan))
        runCurrent()
        assertEquals(listOf(null, lan, wan), seen)
    }

    @Test
    fun `记下权限时不再发`() = runTest {
        val seen = record(readySession(active, gate, addresses).session)
        active.value = session.copy(permissions = PlaybackPermissions.ALL)
        runCurrent()
        assertEquals(listOf(lan), seen)
    }

    @Test
    fun `显示着时才有，切换页面不算离开，离开久了回来再发一次`() = runTest {
        val ready = readySession(active, gate, addresses)
        val seen = record(ready.whileVisible)
        ready.setForeground(true)
        runCurrent()
        assertEquals(listOf(lan), seen)
        val before = seen.size

        ready.setForeground(false)
        advanceTimeBy(ReadySession.AWAY_AFTER_MS / 2)
        ready.setForeground(true)
        runCurrent()
        assertEquals(before, seen.size)

        ready.setForeground(false)
        advanceTimeBy(ReadySession.AWAY_AFTER_MS + 1)
        ready.setForeground(true)
        runCurrent()
        assertEquals(listOf(null, lan), seen.drop(before))
    }

    @Test
    fun `换了服务器的代理时再发一次，一直开着的连接才会重新连`() = runTest {
        val proxy = MutableStateFlow<ServerProxy?>(null)
        val ready = readySession(active, gate, addresses, proxyOf = { proxy })
        val seen = record(ready.whileVisible)
        ready.setForeground(true)
        runCurrent()
        assertEquals(listOf(lan), seen)

        proxy.value = ServerProxy(ProxyType.HTTP, "192.168.1.2", 3128)
        runCurrent()
        assertEquals(listOf(lan, lan), seen)
    }

    @Test
    fun `离开久了回来时，地址重新核对完才有`() = runTest {
        // 真的那个在切到前台时让核对过的地址作废
        val forgetting = object : ServerAddresses by addresses {
            override fun setForeground(visible: Boolean) {
                if (visible && testScheduler.currentTime > 0) addresses.unchecked.value = setOf(lan)
            }
        }
        val ready = readySession(active, gate, forgetting)
        val seen = record(ready.whileVisible)
        ready.setForeground(true)
        runCurrent()
        ready.setForeground(false)
        advanceTimeBy(ReadySession.AWAY_AFTER_MS + 1)
        val before = seen.size

        ready.setForeground(true)
        runCurrent()
        assertEquals(before, seen.size)

        addresses.unchecked.value = emptySet()
        runCurrent()
        assertEquals(listOf(lan), seen.drop(before))
    }
}
