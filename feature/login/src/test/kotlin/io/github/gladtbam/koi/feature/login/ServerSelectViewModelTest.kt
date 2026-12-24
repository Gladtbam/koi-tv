package io.github.gladtbam.koi.feature.login

import io.github.gladtbam.koi.core.model.DiscoveredServer
import io.github.gladtbam.koi.core.model.ServerCertificate
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.testing.FakeCertificates
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import io.github.gladtbam.koi.core.testing.testCertificate
import io.github.gladtbam.koi.core.testing.testServer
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
    private val certificates = FakeCertificates()

    @Test
    fun `同一台服务器被重复发现时只显示一次`() = runTest {
        val nas = DiscoveredServer(id = "1", name = "NAS", address = "http://192.168.1.10:8096")
        val pc = DiscoveredServer(id = "2", name = "电脑", address = "http://192.168.1.23:8096")
        authenticator.discovered = flowOf(nas, nas, pc)

        val state = ServerSelectViewModel(authenticator, certificates).uiState.value

        assertEquals(listOf(nas, pc), state.discovered)
        assertFalse(state.searching)
    }

    @Test
    fun `连接成功后交出服务器信息，处理后清掉`() = runTest {
        val viewModel = ServerSelectViewModel(authenticator, certificates)

        viewModel.connect(" 192.168.1.10 ")

        assertEquals(listOf("192.168.1.10"), authenticator.connectedAddresses)
        assertEquals(testServer, viewModel.uiState.value.connectedServer)
        viewModel.onConnectedHandled()
        assertNull(viewModel.uiState.value.connectedServer)
    }

    @Test
    fun `连接失败时显示原因`() = runTest {
        authenticator.connectResult = failure(ServerError.UNREACHABLE)
        val viewModel = ServerSelectViewModel(authenticator, certificates)

        viewModel.connect("192.168.1.99")

        val state = viewModel.uiState.value
        assertEquals(ServerError.UNREACHABLE, state.error)
        assertFalse(state.connecting)
        assertNull(state.connectedServer)
    }

    @Test
    fun `地址为空时不发起连接`() = runTest {
        ServerSelectViewModel(authenticator, certificates).connect("   ")
        assertEquals(emptyList<String>(), authenticator.connectedAddresses)
    }

    @Test
    fun `证书验证不了时先问，信任后自动再连一次`() = runTest {
        val certificate = testCertificate("nas.local:8920")
        authenticator.connectResult = failure(ServerError.SECURE_CONNECTION_FAILED)
        authenticator.onConnect = { certificates.reject(certificate) }
        val viewModel = ServerSelectViewModel(authenticator, certificates)
        viewModel.connect(" nas.local ")
        assertEquals(certificate, viewModel.uiState.value.untrusted)
        assertEquals(ServerError.SECURE_CONNECTION_FAILED, viewModel.uiState.value.error)

        authenticator.connectResult = ServerResult.Success(testServer)
        authenticator.onConnect = {}
        viewModel.trustCertificate()
        assertEquals(listOf(certificate), certificates.trusted)
        assertEquals(listOf("nas.local", "nas.local"), authenticator.connectedAddresses)
        assertEquals(testServer, viewModel.uiState.value.connectedServer)
        assertNull(viewModel.uiState.value.untrusted)
    }

    @Test
    fun `不信任时只留下出错的原因`() = runTest {
        authenticator.connectResult = failure(ServerError.SECURE_CONNECTION_FAILED)
        authenticator.onConnect = { certificates.reject(testCertificate("nas.local:8920")) }
        val viewModel = ServerSelectViewModel(authenticator, certificates)
        viewModel.connect("nas.local")
        viewModel.rejectCertificate()
        assertNull(viewModel.uiState.value.untrusted)
        assertEquals(ServerError.SECURE_CONNECTION_FAILED, viewModel.uiState.value.error)
        assertEquals(emptyList<ServerCertificate>(), certificates.trusted)
    }
}
