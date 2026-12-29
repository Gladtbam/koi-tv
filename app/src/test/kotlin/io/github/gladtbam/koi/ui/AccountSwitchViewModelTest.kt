package io.github.gladtbam.koi.ui

import io.github.gladtbam.koi.core.model.PinCheck
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.FakeAccountGate
import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AccountSwitchViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val home = ServerInfo("server-1", "家里的服务器", "10.11.0", ServerType.JELLYFIN, "http://192.168.1.10:8096")
    private val other = ServerInfo("server-2", "朋友的服务器", "4.9.0", ServerType.EMBY, "https://emby.example.com")
    private val koi = Session(home, userId = "user-1", userName = "koi", accessToken = "token-1")
    private val guest = Session(other, userId = "user-2", userName = "guest", accessToken = "token-2")

    @Test
    fun `只有一个账号时不显示`() = runTest {
        val sessions = FakeSessionRepository(koi)
        assertEquals(
            emptyList<SwitchableAccount>(),
            AccountSwitchViewModel(sessions, FakeAccountGate(sessions)).accounts.value,
        )
    }

    @Test
    fun `列出全部账号，标出正在用的`() = runTest {
        val sessions = FakeSessionRepository(listOf(koi, guest), active = koi)
        val viewModel = AccountSwitchViewModel(sessions, FakeAccountGate(sessions))
        assertEquals(listOf("koi" to true, "guest" to false), viewModel.accounts.value.map { it.name to it.isActive })

        viewModel.switchTo(guest.key)

        assertEquals(guest.key, sessions.activeKey)
        assertEquals(listOf(false, true), viewModel.accounts.value.map { it.isActive })
    }

    @Test
    fun `上了锁的账号 PIN 对了才换过去`() = runTest {
        val sessions = FakeSessionRepository(listOf(koi, guest), active = koi)
        val viewModel = AccountSwitchViewModel(sessions, FakeAccountGate(sessions, mutableMapOf(guest.key to "1234")))
        assertTrue(viewModel.accounts.value.last().locked)

        viewModel.switchTo(guest.key)
        assertEquals(koi.key, sessions.activeKey)
        assertEquals(PinCheck.Wrong, viewModel.unlock(guest.key, "0000"))
        assertEquals(koi.key, sessions.activeKey)

        assertEquals(PinCheck.Right, viewModel.unlock(guest.key, "1234"))
        assertEquals(guest.key, sessions.activeKey)
    }
}
