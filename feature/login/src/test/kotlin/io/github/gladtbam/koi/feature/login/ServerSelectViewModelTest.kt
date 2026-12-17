package io.github.gladtbam.koi.feature.login

import io.github.gladtbam.koi.core.model.DiscoveredServer
import io.github.gladtbam.koi.core.model.ServerError
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class ServerSelectViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val authenticator = FakeServerAuthenticator()

    @Test
    fun `同一台服务器被重复发现时只显示一次`() = runTest {
        val nas = DiscoveredServer(id = "1", name = "NAS", address = "http://192.168.1.10:8096")
        val pc = DiscoveredServer(id = "2", name = "电脑", address = "http://192.168.1.23:8096")
        authenticator.discovered = flowOf(nas, nas, pc)

        val state = ServerSelectViewModel(authenticator).uiState.value

        assertEquals(listOf(nas, pc), state.discovered)
        assertFalse(state.searching)
    }

    @Test
    fun `连接成功后交出服务器信息，处理后清掉`() = runTest {
        val viewModel = ServerSelectViewModel(authenticator)

        viewModel.connect(" 192.168.1.10 ")

        assertEquals(listOf("192.168.1.10"), authenticator.connectedAddresses)
        assertEquals(testServer, viewModel.uiState.value.connectedServer)
        viewModel.onConnectedHandled()
        assertNull(viewModel.uiState.value.connectedServer)
    }

    @Test
    fun `连接失败时显示原因`() = runTest {
        authenticator.connectResult = failure(ServerError.UNREACHABLE)
        val viewModel = ServerSelectViewModel(authenticator)

        viewModel.connect("192.168.1.99")

        val state = viewModel.uiState.value
        assertEquals(ServerError.UNREACHABLE, state.error)
        assertFalse(state.connecting)
        assertNull(state.connectedServer)
    }

    @Test
    fun `地址为空时不发起连接`() = runTest {
        ServerSelectViewModel(authenticator).connect("   ")
        assertEquals(emptyList<String>(), authenticator.connectedAddresses)
    }
}
