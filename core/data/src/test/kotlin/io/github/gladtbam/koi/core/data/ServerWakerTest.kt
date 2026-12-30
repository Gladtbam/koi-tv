package io.github.gladtbam.koi.core.data

import androidx.datastore.core.DataStoreFactory
import io.github.gladtbam.koi.core.model.AddressCheck
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.unused
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val LAN = "http://192.168.1.10:8096"
private const val WAN = "https://nas.example.com"
private const val MAC = "00:11:32:AA:BB:CC"

@OptIn(ExperimentalCoroutinesApi::class)
class ServerWakerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val server = ServerInfo("server-1", "家里的服务器", "12.0.0", ServerType.JELLYFIN, LAN)
    private val session = Session(server, userId = "user-1", userName = "小明", accessToken = "token-1")
    private val sent = mutableListOf<String>()

    /** [upAt] 之前没有回应；不在里面的地址一直没有回应。 */
    private val upAt = mutableMapOf<String, Long>()

    /** 服务器醒着，但换了域名。 */
    private var moved = false

    private fun TestScope.authenticator() = object : ServerAuthenticator by unused() {
        override suspend fun checkAddress(server: ServerInfo, address: String): AddressCheck {
            if (currentTime < (upAt[address] ?: Long.MAX_VALUE)) awaitCancellation()
            return if (moved) AddressCheck.Moved("https://new.example.com") else AddressCheck.Found(address)
        }
    }

    private fun TestScope.repository() = SessionStores(
        DataStoreFactory.create(
            StoredSessionsSerializer,
            scope = backgroundScope,
            produceFile = { File(tmp.root, "sessions.json") },
        ),
    )

    private fun TestScope.waker(repository: SessionStores) =
        ServerWaker(repository, repository, authenticator()) { sent += it }

    @Test
    fun `没填 MAC 地址的不唤醒也不等`() = runTest {
        val repository = repository().apply { setActive(session) }
        assertFalse(waker(repository).awaitServer(session.key))
        assertEquals(0L, currentTime)
        assertEquals(emptyList<String>(), sent)
    }

    @Test
    fun `醒着时发一次就进去，几个地址里有一个回应就行`() = runTest {
        val repository = repository().apply {
            setActive(session)
            updateAddresses("server-1") { listOf(LAN, WAN) }
            setMacAddress("server-1", MAC)
        }
        upAt[WAN] = 0
        assertFalse(waker(repository).awaitServer(session.key))
        assertEquals(0L, currentTime)
        assertEquals(listOf(MAC), sent)
    }

    @Test
    fun `换了域名的服务器醒着，不用等`() = runTest {
        val repository = repository().apply {
            setActive(session)
            setMacAddress("server-1", MAC)
        }
        upAt[LAN] = 0
        moved = true
        assertFalse(waker(repository).awaitServer(session.key))
        assertEquals(0L, currentTime)
    }

    @Test
    fun `休眠时隔一会儿发一次，醒了就进去`() = runTest {
        val repository = repository().apply {
            setActive(session)
            setMacAddress("server-1", MAC)
        }
        upAt[LAN] = 20_000
        val waker = waker(repository)
        val waited = async { waker.awaitServer(session.key) }
        advanceTimeBy(5_000)
        assertTrue(waker.waking.value)
        assertTrue(waited.await())
        assertTrue("$currentTime", currentTime in 20_000L..27_000L)
        assertTrue("${sent.size}", sent.size in 3..6)
        assertFalse(waker.waking.value)
    }

    @Test
    fun `一直不醒时等一分半，用户也可以不等`() = runTest {
        val repository = repository().apply {
            setActive(session)
            setMacAddress("server-1", MAC)
        }
        val waker = waker(repository)
        assertTrue(waker.awaitServer(session.key))
        assertEquals(94_000L, currentTime)

        val waiting = launch { waker.awaitServer(session.key) }
        advanceTimeBy(10_000)
        assertTrue(waker.waking.value)
        waiting.cancelAndJoin()
        assertFalse(waker.waking.value)
    }

    @Test
    fun `同一台服务器的账号一起改，重新登录后还在，清除后不再唤醒`() = runTest {
        val repository = repository()
        val other = session.copy(userId = "user-2")
        repository.setActive(session)
        repository.setActive(other)
        val waker = waker(repository)
        waker.setMacAddress(server, MAC)
        runCurrent()
        repository.setActive(session)
        assertEquals(listOf(MAC, MAC), repository.sessions.first().map { it.server.macAddress })

        repository.setParallelLoading(server.id, enabled = true)
        repository.setActive(session)
        assertEquals(listOf(true, true), repository.sessions.first().map { it.server.parallelLoading })

        waker.setMacAddress(server, null)
        assertNull(repository.activeSession.first()?.server?.macAddress)
        waker.awaitServer(session.key)
        assertEquals(emptyList<String>(), sent)
    }
}
