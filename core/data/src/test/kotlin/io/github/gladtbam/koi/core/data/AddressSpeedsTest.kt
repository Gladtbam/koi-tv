package io.github.gladtbam.koi.core.data

import androidx.datastore.core.DataStoreFactory
import io.github.gladtbam.koi.core.model.AddressCheck
import io.github.gladtbam.koi.core.model.Connections
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.FakeLocalNetworkAccess
import io.github.gladtbam.koi.core.testing.unused
import java.io.File
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val LAN = "http://192.168.1.10:8096"
private const val SLOW = "https://slow.example.com"
private const val FAST = "https://fast.example.com"

class AddressSpeedsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val server = ServerInfo("server-1", "NAS", "12.0.0", ServerType.JELLYFIN, SLOW)
    private val session = Session(server, userId = "user-1", userName = "小明", accessToken = "token-1")

    /** 连得上的地址和它们的网速，Mbps。 */
    private val network = mutableMapOf(SLOW to 20L, FAST to 90L)

    /** 带着令牌去测过的地址，按先后。 */
    private val measured = mutableListOf<String>()
    private val playing = MutableStateFlow(false)

    private val authenticator = object : ServerAuthenticator by unused() {
        override suspend fun checkAddress(server: ServerInfo, address: String): AddressCheck =
            if (address in network) AddressCheck.Found(address) else AddressCheck.OtherServer
    }

    private inner class Koi(scope: TestScope) {
        val repository = SessionStores(
            DataStoreFactory.create(
                StoredSessionsSerializer,
                scope = scope.backgroundScope,
                produceFile = { File(tmp.root, "sessions.json") },
            ),
        )
        val addresses = DefaultServerAddresses(
            repository,
            repository,
            authenticator,
            FakeCertificates(),
            {},
            { scope.currentTime },
            FakeLocalNetworkAccess(),
            ServerRouteTable(Connections.System),
        )

        /** 和 [ReadySession] 一样，只在换了连接时变。 */
        private val ready =
            repository.activeSession.distinctUntilChangedBy { it?.run { Triple(key, accessToken, server.baseUrl) } }
        val speeds = AddressSpeeds(
            repository,
            repository,
            addresses,
            authenticator,
            ready,
            playing,
            { START + scope.currentTime },
        ) { session ->
            delay(2.seconds)
            measured += session.server.baseUrl
            network[session.server.baseUrl]?.let {
                AddressSpeed.Measured(latencyMillis = 10, bitsPerSecond = it * 1_000_000)
            }
        }

        suspend fun current() = repository.activeSession.first()?.server?.baseUrl
    }

    private suspend fun TestScope.koi(vararg addresses: String, automatic: Boolean = true) = Koi(this).apply {
        repository.setActive(session)
        repository.updateAddresses("server-1") { addresses.toList() }
        repository.setFastestAddress("server-1", automatic)
    }

    @Test
    fun `一个一个测，每有进展就发出，测完换成最快的`() = runTest {
        val koi = koi(SLOW, "https://dead.example.com", FAST)
        val progress = koi.speeds.test().toList()
        assertEquals(6, progress.size)
        assertEquals(mapOf(SLOW to AddressSpeed.Testing), progress.first())
        assertEquals(1, progress.maxOf { step -> step.values.count { it == AddressSpeed.Testing } })
        assertEquals(AddressSpeed.Unreachable, progress.last()["https://dead.example.com"])
        assertEquals(AddressSpeed.Measured(10, 90_000_000), progress.last()[FAST])
        // 不是这台服务器的地址不带令牌去测
        assertEquals(listOf(SLOW, FAST), measured)
        assertEquals(FAST, koi.current())
    }

    @Test
    fun `没打开自动选时只是测，用哪个还是按顺序`() = runTest {
        val koi = koi(SLOW, FAST, automatic = false)
        koi.speeds.test().last()
        assertEquals(SLOW, koi.current())
    }

    @Test
    fun `局域网地址连得上时，再慢也优先`() = runTest {
        network[LAN] = 5
        val koi = koi(SLOW, FAST, LAN)
        koi.speeds.test().last()
        assertEquals(LAN, koi.current())
        network -= LAN
        koi.addresses.prepare(session.key, recheck = true)
        assertEquals(FAST, koi.current())
    }

    @Test
    fun `差不多快时不换来换去`() = runTest {
        network[SLOW] = 80
        val koi = koi(SLOW, FAST)
        koi.speeds.test().last()
        assertEquals(SLOW, koi.current())
        network[SLOW] = 60
        koi.speeds.test().last()
        assertEquals(FAST, koi.current())
    }

    @Test
    fun `关掉自动选后回到列表里的第一个`() = runTest {
        val koi = koi(SLOW, FAST)
        koi.speeds.test().last()
        koi.speeds.setAutomatic(server, enabled = false)
        assertEquals(SLOW, koi.current())
    }

    @Test
    fun `一个都连不上时不算测过`() = runTest {
        val koi = koi(SLOW, FAST)
        network.clear()
        koi.speeds.test().last()
        assertNull(koi.repository.addressSpeeds("server-1"))
    }

    @Test
    fun `后台每天测一次，播放时不测，刚打开时先等一会儿`() = runTest {
        val koi = koi(SLOW, FAST)
        playing.value = true
        koi.speeds.start(backgroundScope)
        advanceTimeBy(60.seconds)
        assertTrue(measured.isEmpty())

        playing.value = false
        advanceTimeBy(9.seconds)
        assertTrue(measured.isEmpty())
        advanceTimeBy(8.seconds)
        assertEquals(listOf(SLOW, FAST), measured)
        assertEquals(FAST, koi.current())

        // 播放完不会又测一次，过了一天才测
        repeat(2) {
            playing.value = true
            advanceTimeBy(1.seconds)
            playing.value = false
            advanceTimeBy(60.seconds)
        }
        assertEquals(2, measured.size)
        advanceTimeBy(24.hours)
        playing.value = true
        advanceTimeBy(1.seconds)
        playing.value = false
        advanceTimeBy(60.seconds)
        assertEquals(4, measured.size)
    }

    @Test
    fun `测到一半开始播放就停下，之后重新测`() = runTest {
        val koi = koi(SLOW, FAST)
        koi.speeds.start(backgroundScope)
        advanceTimeBy(13.seconds)
        assertEquals(listOf(SLOW), measured)
        playing.value = true
        advanceTimeBy(60.seconds)
        assertEquals(listOf(SLOW), measured)
        assertNull(koi.repository.addressSpeeds("server-1"))
        playing.value = false
        advanceTimeBy(60.seconds)
        assertEquals(listOf(SLOW, SLOW, FAST), measured)
    }

    @Test
    fun `添加了地址后重新测，退出最后一个账号时删掉结果`() = runTest {
        val koi = koi(SLOW, FAST)
        koi.speeds.start(backgroundScope)
        advanceTimeBy(60.seconds)
        network["https://new.example.com"] = 500
        koi.repository.updateAddresses("server-1") { it + "https://new.example.com" }
        advanceTimeBy(60.seconds)
        assertEquals("https://new.example.com", koi.current())

        koi.repository.remove(session.key)
        koi.repository.setActive(session)
        assertNull(koi.repository.addressSpeeds("server-1"))
    }

    @Test
    fun `打开着 Koi 时打开自动选，不用重新启动就会测`() = runTest {
        val koi = koi(SLOW, FAST, automatic = false)
        koi.speeds.start(backgroundScope)
        advanceTimeBy(60.seconds)
        assertTrue(measured.isEmpty())
        koi.speeds.setAutomatic(server, enabled = true)
        advanceTimeBy(60.seconds)
        assertEquals(FAST, koi.current())
    }

    private companion object {
        /** 系统时间不从 0 开始。 */
        const val START = 1_800_000_000_000L
    }
}
