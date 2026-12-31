package io.github.gladtbam.koi.feature.login

import androidx.lifecycle.ViewModelStore
import io.github.gladtbam.koi.core.model.DiscoveredServer
import io.github.gladtbam.koi.core.model.ServerCertificate
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerHeader
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.testing.FakeCertificates
import io.github.gladtbam.koi.core.testing.FakeEncryptedDns
import io.github.gladtbam.koi.core.testing.FakeLocalNetworkAccess
import io.github.gladtbam.koi.core.testing.FakeLoginHeaders
import io.github.gladtbam.koi.core.testing.FakeLoginProxy
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import io.github.gladtbam.koi.core.testing.testCertificate
import io.github.gladtbam.koi.core.testing.testServer
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ServerSelectViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val authenticator = FakeServerAuthenticator()
    private val certificates = FakeCertificates()
    private val headers = FakeLoginHeaders()
    private val proxy = FakeLoginProxy()
    private val dns = FakeEncryptedDns()
    private val localNetwork = FakeLocalNetworkAccess()

    @Test
    fun `同一台服务器被重复发现时只显示一次`() = runTest {
        val nas = DiscoveredServer(id = "1", name = "NAS", address = "http://192.168.1.10:8096")
        val pc = DiscoveredServer(id = "2", name = "电脑", address = "http://192.168.1.23:8096")
        authenticator.discovered = flowOf(nas, nas, pc)

        val state = ServerSelectViewModel(authenticator, certificates, headers, proxy, dns, localNetwork).uiState.value

        assertEquals(listOf(nas, pc), state.discovered)
        assertFalse(state.searching)
    }

    @Test
    fun `没有允许连接局域网时不查找，说明原因，允许后重新搜索`() = runTest {
        authenticator.discovered = flowOf(
            DiscoveredServer(id = "1", name = "NAS", address = "http://192.168.1.10:8096"),
        )
        localNetwork.answer(allowed = false)
        val viewModel = ServerSelectViewModel(authenticator, certificates, headers, proxy, dns, localNetwork)
        assertTrue(viewModel.uiState.value.localNetworkBlocked)
        assertFalse(viewModel.uiState.value.searching)
        assertEquals(emptyList<DiscoveredServer>(), viewModel.uiState.value.discovered)

        localNetwork.answer(allowed = true)
        viewModel.discover()
        assertFalse(viewModel.uiState.value.localNetworkBlocked)
        assertEquals(1, viewModel.uiState.value.discovered.size)
    }

    @Test
    fun `查找和连接之前先问能不能用局域网`() = runTest {
        val viewModel = ServerSelectViewModel(authenticator, certificates, headers, proxy, dns, localNetwork)
        assertEquals(listOf<String?>(null), localNetwork.requests)

        viewModel.connect("192.168.1.10")

        assertEquals(listOf(null, "192.168.1.10"), localNetwork.requests)
    }

    @Test
    fun `连接成功后交出服务器信息，处理后清掉`() = runTest {
        val viewModel = ServerSelectViewModel(authenticator, certificates, headers, proxy, dns, localNetwork)

        viewModel.connect(" 192.168.1.10 ")

        assertEquals(listOf("192.168.1.10"), authenticator.connectedAddresses)
        assertEquals(testServer, viewModel.uiState.value.connectedServer)
        // 可能转到了别的地址，登录也要走填的代理
        assertEquals(listOf(testServer.baseUrl), headers.connected)
        viewModel.onConnectedHandled()
        assertNull(viewModel.uiState.value.connectedServer)
    }

    @Test
    fun `连接失败时显示原因`() = runTest {
        authenticator.connectResult = failure(ServerError.UNREACHABLE)
        val viewModel = ServerSelectViewModel(authenticator, certificates, headers, proxy, dns, localNetwork)

        viewModel.connect("192.168.1.99")

        val state = viewModel.uiState.value
        assertEquals(ServerError.UNREACHABLE, state.error)
        assertFalse(state.connecting)
        assertNull(state.connectedServer)
    }

    @Test
    fun `地址为空时不发起连接`() = runTest {
        ServerSelectViewModel(authenticator, certificates, headers, proxy, dns, localNetwork).connect("   ")
        assertEquals(emptyList<String>(), authenticator.connectedAddresses)
    }

    @Test
    fun `证书验证不了时先问，信任后自动再连一次`() = runTest {
        val certificate = testCertificate("nas.local:8920")
        authenticator.connectResult = failure(ServerError.SECURE_CONNECTION_FAILED)
        authenticator.onConnect = { certificates.reject(certificate) }
        val viewModel = ServerSelectViewModel(authenticator, certificates, headers, proxy, dns, localNetwork)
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
        val viewModel = ServerSelectViewModel(authenticator, certificates, headers, proxy, dns, localNetwork)
        viewModel.connect("nas.local")
        viewModel.rejectCertificate()
        assertNull(viewModel.uiState.value.untrusted)
        assertEquals(ServerError.SECURE_CONNECTION_FAILED, viewModel.uiState.value.error)
        assertEquals(emptyList<ServerCertificate>(), certificates.trusted)
    }

    private val key = ServerHeader("X-Key", "secret")
    private val nas = DiscoveredServer(id = "1", name = "NAS", address = "http://192.168.1.10:8096")

    @Test
    fun `填的请求头只带给手动输入的地址，不带给发现的服务器`() = runTest {
        headers.put(key)
        val viewModel = ServerSelectViewModel(authenticator, certificates, headers, proxy, dns, localNetwork)
        viewModel.connect("nas.example.com")
        viewModel.connect(nas)
        assertEquals(listOf("nas.example.com" to listOf(key), null to emptyList<ServerHeader>()), headers.sentTo)
        assertEquals(listOf("https://nas.example.com", "http://192.168.1.10:8096"), authenticator.connectedAddresses)
    }

    @Test
    fun `信任证书后再连的还是刚才那一台，请求头也一样`() = runTest {
        headers.put(key)
        authenticator.connectResult = failure(ServerError.SECURE_CONNECTION_FAILED)
        authenticator.onConnect = { certificates.reject(testCertificate("192.168.1.10:8096")) }
        val viewModel = ServerSelectViewModel(authenticator, certificates, headers, proxy, dns, localNetwork)
        viewModel.connect(nas)
        viewModel.trustCertificate()
        assertEquals(listOf(nas.address, nas.address), authenticator.connectedAddresses)
        assertEquals(listOf(emptyList<ServerHeader>(), emptyList()), headers.sentTo.map { it.second })
    }

    @Test
    fun `改用手机登录时，请求头给输入的地址；没输入时先填发现的服务器，不给它`() = runTest {
        headers.put(key)
        authenticator.discovered = flowOf(nas)
        val viewModel = ServerSelectViewModel(authenticator, certificates, headers, proxy, dns, localNetwork)
        assertEquals("https://nas.example.com", viewModel.phoneLoginAddress(" nas.example.com "))
        assertEquals(listOf(key), headers.sentTo.last().second)
        assertEquals(nas.address, viewModel.phoneLoginAddress(" "))
        assertEquals(emptyList<ServerHeader>(), headers.sentTo.last().second)
    }

    @Test
    fun `离开登录流程就丢掉填的请求头`() = runTest {
        headers.put(key)
        val viewModel = ServerSelectViewModel(authenticator, certificates, headers, proxy, dns, localNetwork)
        assertEquals(listOf("X-Key"), viewModel.headerNames.value)
        ViewModelStore().apply { put("select", viewModel) }.clear()
        assertEquals(emptyList<ServerHeader>(), headers.entered)
    }

    @Test
    fun `局域网里找到的服务器报的是已有的服务器、地址却没用过时，先问要不要添加`() = runTest {
        headers.newAddresses += testServer.baseUrl
        val viewModel = ServerSelectViewModel(authenticator, certificates, headers, proxy, dns, localNetwork)
        viewModel.connect(nas)
        assertEquals(testServer, viewModel.uiState.value.newAddress)
        assertNull(viewModel.uiState.value.connectedServer)

        viewModel.rejectAddress()
        assertNull(viewModel.uiState.value.newAddress)
        assertNull(viewModel.uiState.value.connectedServer)

        viewModel.connect(nas)
        viewModel.addAddress()
        assertNull(viewModel.uiState.value.newAddress)
        assertEquals(testServer, viewModel.uiState.value.connectedServer)
    }

    @Test
    fun `地址是自己输入的不用问`() = runTest {
        headers.newAddresses += testServer.baseUrl
        val viewModel = ServerSelectViewModel(authenticator, certificates, headers, proxy, dns, localNetwork)
        viewModel.connect("192.168.1.10")
        assertNull(viewModel.uiState.value.newAddress)
        assertEquals(testServer, viewModel.uiState.value.connectedServer)
    }

    @Test
    fun `输入的地址转到了别的主机上时也要问`() = runTest {
        headers.newAddresses += testServer.baseUrl
        val viewModel = ServerSelectViewModel(authenticator, certificates, headers, proxy, dns, localNetwork)
        viewModel.connect("http://old.example.com")
        assertEquals(testServer, viewModel.uiState.value.newAddress)
        assertTrue(viewModel.uiState.value.redirected)
        assertNull(viewModel.uiState.value.connectedServer)
    }

    @Test
    fun `别的设备冒充同一台服务器时，两个地址都列出来`() = runTest {
        val fake = nas.copy(address = "http://192.168.1.66:8096")
        authenticator.discovered = flowOf(fake, nas, fake)
        val viewModel = ServerSelectViewModel(authenticator, certificates, headers, proxy, dns, localNetwork)
        assertEquals(listOf(fake, nas), viewModel.uiState.value.discovered)
    }
}
