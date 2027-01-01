package io.github.gladtbam.koi.core.data.remote

import io.github.gladtbam.koi.core.model.ServerChange
import io.github.gladtbam.koi.core.model.ServerDown
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.testSession
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ServerDowntimeTest {
    private val session = MutableStateFlow<Session?>(testSession)
    private val changes = MutableSharedFlow<ServerChange>()
    private var ready = true
    private val downtime = ServerDowntime(session, changes, isReady = { ready })

    private suspend fun TestScope.receive(change: ServerChange) {
        changes.emit(change)
        runCurrent()
    }

    private fun TestScope.start() {
        downtime.start(backgroundScope)
        runCurrent()
    }

    @Test
    fun `说了要重启就记着，重新连上后清掉`() = runTest {
        start()
        receive(ServerChange.Connected)
        assertEquals(1, downtime.connections.value)
        receive(ServerChange.GoingDown(ServerDown.RESTARTING))
        // 内容变了的通知不影响
        receive(ServerChange.UserDataChanged)
        assertEquals(ServerDown.RESTARTING, downtime.down.value)
        assertEquals(1, downtime.connections.value)
        receive(ServerChange.Connected)
        // 页面马上重试，读完之前说法不变
        assertEquals(2, downtime.connections.value)
        assertEquals(ServerDown.RESTARTING, downtime.down.value)
        advanceTimeBy(ServerDowntime.SETTLE_MS + 1)
        assertNull(downtime.down.value)
    }

    @Test
    fun `连上了但还答不上来时，等它准备好才让页面重试`() = runTest {
        start()
        receive(ServerChange.GoingDown(ServerDown.RESTARTING))
        ready = false
        receive(ServerChange.Connected)
        advanceTimeBy(60_000)
        assertEquals(0, downtime.connections.value)
        assertEquals(ServerDown.RESTARTING, downtime.down.value)

        ready = true
        advanceTimeBy(ServerDowntime.POLL_MS + 1)
        assertEquals(1, downtime.connections.value)
        advanceTimeBy(ServerDowntime.SETTLE_MS + 1)
        assertNull(downtime.down.value)
    }

    @Test
    fun `一直答不上来时不无限等下去`() = runTest {
        start()
        receive(ServerChange.GoingDown(ServerDown.RESTARTING))
        ready = false
        receive(ServerChange.Connected)
        advanceTimeBy(ServerDowntime.EXPIRE_MS + ServerDowntime.SETTLE_MS + 1)
        assertEquals(1, downtime.connections.value)
        assertNull(downtime.down.value)
    }

    @Test
    fun `反复连上又断开、一直答不上来，也只从说要重启算起`() = runTest {
        start()
        receive(ServerChange.GoingDown(ServerDown.RESTARTING))
        ready = false
        repeat(4) {
            advanceTimeBy(ServerDowntime.EXPIRE_MS / 4 - 1)
            assertEquals(ServerDown.RESTARTING, downtime.down.value)
            receive(ServerChange.Connected)
        }
        advanceTimeBy(5)
        assertNull(downtime.down.value)
    }

    @Test
    fun `过了很久还没恢复，不再说是在重启`() = runTest {
        start()
        receive(ServerChange.GoingDown(ServerDown.STOPPED))
        advanceTimeBy(ServerDowntime.EXPIRE_MS - 1)
        assertEquals(ServerDown.STOPPED, downtime.down.value)
        advanceTimeBy(2)
        assertNull(downtime.down.value)
    }

    @Test
    fun `换账号、退出登录后不算数了，同一个账号换了地址还算`() = runTest {
        start()
        receive(ServerChange.GoingDown(ServerDown.RESTARTING))
        session.value = testSession.copy(server = testSession.server.copy(baseUrl = "http://10.0.0.2:8096"))
        runCurrent()
        assertEquals(ServerDown.RESTARTING, downtime.down.value)
        session.value = null
        runCurrent()
        assertNull(downtime.down.value)
    }
}
