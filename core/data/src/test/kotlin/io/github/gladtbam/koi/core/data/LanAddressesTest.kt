package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.data.network.LocalNetworkState
import io.github.gladtbam.koi.core.model.AddressCheck
import io.github.gladtbam.koi.core.model.DiscoveredServer
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.testing.FakeLocalNetworkAccess
import io.github.gladtbam.koi.core.testing.testSession
import io.github.gladtbam.koi.core.testing.unused
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LanAddressesTest {
    private val outside = "https://media.example.com"
    private val inside = "http://192.168.1.5:8096"
    private val session = testSession.copy(server = testSession.server.copy(baseUrl = outside))
    private val server get() = session.server

    /** 局域网里回应的：服务器 ID 和报的地址。 */
    private var answers = listOf(server.id to inside)

    /** 各地址上实际是哪台服务器；不在里面的连不上。 */
    private val reachable = mutableMapOf(inside to server.id)
    private var searches = 0

    private val authenticator = object : ServerAuthenticator by unused() {
        override fun discoverLocalServers(): Flow<DiscoveredServer> {
            searches++
            return answers.map { (id, address) -> DiscoveredServer(id, "NAS", address) }.asFlow()
        }

        // 只准用这一个：connect 要经过 ServerRouteTable.tryAddress，会带上用户填的请求头
        override suspend fun checkAddress(server: ServerInfo, address: String): AddressCheck =
            when (reachable[address]) {
                null -> AddressCheck.NoAnswer
                server.id -> AddressCheck.Found(address)
                else -> AddressCheck.OtherServer
            }
    }
    private var order = listOf(outside)
    private var saving = CompletableDeferred(Unit)
    private val addresses = object : ServerAddresses by unused() {
        override suspend fun update(server: ServerInfo, transform: (List<String>) -> List<String>) {
            saving.await()
            order = transform(order)
        }
    }
    private val declined = mutableSetOf<String>()
    private val asked = mutableMapOf<String, LanQuestionAsked>()
    private val store = object : ServerAddressStore by unused() {
        override suspend fun isLanDeclined(serverId: String) = serverId in declined

        override suspend fun declineLan(serverId: String) {
            declined += serverId
        }

        override suspend fun lanAsked(serverId: String) = asked[serverId]

        override suspend fun rememberLanAsked(serverId: String, asked: LanQuestionAsked) {
            this@LanAddressesTest.asked[serverId] = asked
        }
    }
    private val localNetwork = FakeLocalNetworkAccess()
    private val locked = MutableStateFlow(false)
    private var now = 0L

    /** 打开这台电视时的日期。 */
    private var clock = 1_800_000_000_000L

    private fun lan() = DefaultLanAddresses(
        addresses,
        store,
        authenticator,
        localNetwork,
        locked,
        isLocal = { "192.168." in it },
        elapsedMillis = { now },
        nowMillis = { clock + now },
    )
    private val lan = lan()

    private suspend fun findLater(hours: Int = 1): String? {
        now += hours * 60 * 60_000L
        return lan.find(server)
    }

    @Test
    fun `找到同一台服务器，同意后排在最前面`() = runTest {
        assertEquals(inside, lan.find(server))
        assertEquals(listOf(outside), order)
        assertTrue(lan.accept(server, inside))
        assertEquals(listOf(inside, outside), order)
    }

    @Test
    fun `连不上的、不是它的和外网地址都不要，接着看下一个`() = runTest {
        reachable["http://192.168.1.9:8096"] = "别的服务器"
        answers = listOf(
            "别的服务器" to "http://192.168.1.2:8096",
            // 容器内部的地址
            server.id to "http://172.17.0.2:8096",
            // 冒用 ID 的
            server.id to "http://192.168.1.9:8096",
            server.id to "https://tv.example.com",
        )
        reachable["https://tv.example.com"] = server.id
        assertNull(lan.find(server))
        answers = answers + (server.id to inside)
        assertEquals(inside, findLater())
    }

    @Test
    fun `已经有局域网地址、说过不再问、设置上了锁、没允许连局域网时都不找`() = runTest {
        assertNull(lan.find(server.copy(addresses = listOf(outside, "http://192.168.1.7:8096"))))
        locked.value = true
        assertNull(findLater())
        locked.value = false
        for (state in listOf(LocalNetworkState.UNDECIDED, LocalNetworkState.DENIED)) {
            localNetwork.state.value = state
            assertNull(findLater())
        }
        localNetwork.state.value = LocalNetworkState.ALLOWED
        lan.decline(server)
        assertNull(findLater())
        assertEquals(0, searches)
    }

    @Test
    fun `没找到的过一阵再找，问过的隔一天，改过地址的马上找`() = runTest {
        answers = emptyList()
        assertNull(lan.find(server))
        now += 60_000
        assertNull(lan.find(server))
        assertEquals(1, searches)
        answers = listOf(server.id to inside)
        assertEquals(inside, findLater())
        // 还没显示出来的不算问过
        assertEquals(inside, findLater())
        lan.asked(server)
        assertNull(findLater())
        // 刚开机时时钟不对，后来改对了
        clock += 365 * 24 * 60 * 60_000L
        assertNull(findLater())
        assertEquals(inside, findLater(hours = 24))
        assertEquals(inside, lan.find(server.copy(baseUrl = "https://tv.example.com")))
    }

    @Test
    fun `问过的关掉 Koi 再打开也记得，时钟往回拨了就当作没问过`() = runTest {
        assertEquals(inside, lan.find(server))
        lan.asked(server)
        assertNull(lan().find(server))
        now += 23 * 60 * 60_000L
        assertNull(lan().find(server))
        now += 60 * 60_000L
        assertEquals(inside, lan().find(server))
        clock = 0
        assertEquals(inside, lan().find(server))
    }

    @Test
    fun `已经开始改了，这时反悔也改完`() = runTest {
        saving = CompletableDeferred()
        val adding = launch { lan.accept(server, inside) }
        runCurrent()
        adding.cancel()
        saving.complete(Unit)
        adding.join()
        assertEquals(listOf(inside, outside), order)
    }

    @Test
    fun `同意时又连不上了，什么也不改`() = runTest {
        reachable.clear()
        assertFalse(lan.accept(server, inside))
        assertEquals(listOf(outside), order)
    }
}
