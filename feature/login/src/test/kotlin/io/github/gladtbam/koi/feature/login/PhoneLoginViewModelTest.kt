package io.github.gladtbam.koi.feature.login

import androidx.lifecycle.ViewModelStore
import io.github.gladtbam.koi.core.data.login.PhoneLoginForm
import io.github.gladtbam.koi.core.data.login.PhoneLoginResult
import io.github.gladtbam.koi.core.data.login.PhoneLoginServer
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerHeader
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.testing.FakeAccountGate
import io.github.gladtbam.koi.core.testing.FakeCertificates
import io.github.gladtbam.koi.core.testing.FakeLocalNetworkAccess
import io.github.gladtbam.koi.core.testing.FakeLoginHeaders
import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import io.github.gladtbam.koi.core.testing.testCertificate
import io.github.gladtbam.koi.core.testing.testServer
import io.github.gladtbam.koi.core.testing.testSession
import io.github.gladtbam.koi.core.testing.unused
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class PhoneLoginViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val authenticator = FakeServerAuthenticator()
    private val certificates = FakeCertificates()
    private val sessions = FakeSessionRepository(active = null)
    private val server = PhoneLoginServer(File("unused"))
    private val gate = FakeAccountGate(sessions)
    private val headers = FakeLoginHeaders()
    private lateinit var viewModel: PhoneLoginViewModel

    /** 等 [mainDispatcher] 换好主线程再建，不然 viewModelScope 会跑到别的线程上。 */
    @Before
    fun setUp() {
        viewModel = viewModel("http://192.168.1.10:8096")
    }

    private fun viewModel(address: String) =
        PhoneLoginViewModel(address, server, authenticator, certificates, gate, headers, FakeLocalNetworkAccess())

    private val form = PhoneLoginForm("192.168.1.10", "小明", "secret")

    @Test
    fun `登录成功后保存会话，告诉手机登录到哪里`() = runTest {
        assertEquals("http://192.168.1.10:8096", server.address)
        val result = server.signIn?.invoke(form)
        assertEquals(PhoneLoginResult.SignedIn("小明", "家里的 NAS"), result)
        assertEquals(listOf("192.168.1.10"), authenticator.connectedAddresses)
        assertEquals(listOf(testServer.baseUrl), headers.connected)
        assertEquals(testSession, sessions.active)
        assertEquals(testSession.key, viewModel.uiState.value.savedAccount)
    }

    @Test
    fun `连不上服务器、密码不对时电视和手机都显示原因`() = runTest {
        authenticator.connectResult = failure(ServerError.UNREACHABLE)
        assertEquals(PhoneLoginResult.Failed(ServerError.UNREACHABLE), viewModel.signIn(form))
        assertEquals(PhoneLoginUiState(error = ServerError.UNREACHABLE), viewModel.uiState.value)

        authenticator.connectResult = ServerResult.Success(testServer)
        authenticator.signInResult = failure(ServerError.INVALID_CREDENTIALS)
        assertEquals(PhoneLoginResult.Failed(ServerError.INVALID_CREDENTIALS), viewModel.signIn(form))
        assertEquals(PhoneLoginUiState(error = ServerError.INVALID_CREDENTIALS), viewModel.uiState.value)
        assertNull(sessions.active)
    }

    @Test
    fun `存储空间满了时说明原因，可以再登录`() = runTest {
        gate.full = true
        assertEquals(PhoneLoginResult.Failed(ServerError.NOT_SAVED), viewModel.signIn(form))
        assertEquals(PhoneLoginUiState(error = ServerError.NOT_SAVED), viewModel.uiState.value)
        gate.full = false
        assertEquals(PhoneLoginResult.SignedIn("小明", "家里的 NAS"), viewModel.signIn(form))
    }

    @Test
    fun `证书通不过验证时在电视上问，信任后等手机重新提交`() = runTest {
        val certificate = testCertificate("192.168.1.10:443")
        authenticator.connectResult = failure(ServerError.SECURE_CONNECTION_FAILED)
        authenticator.onConnect = { certificates.reject(certificate) }
        val https = PhoneLoginForm("https://192.168.1.10", "小明", "secret")
        assertEquals(PhoneLoginResult.AskingCertificate, viewModel.signIn(https))
        assertEquals(certificate, viewModel.uiState.value.untrusted)
        assertNull(viewModel.uiState.value.error)

        viewModel.trustCertificate()
        assertEquals(listOf(certificate), certificates.trusted)
        assertTrue(viewModel.uiState.value.trusted)

        authenticator.connectResult = ServerResult.Success(testServer)
        authenticator.onConnect = {}
        assertEquals(PhoneLoginResult.SignedIn("小明", "家里的 NAS"), viewModel.signIn(https))
        assertFalse(viewModel.uiState.value.trusted)
    }

    @Test
    fun `保存着的服务器换了地址时，在电视上确认后才登录`() = runTest {
        headers.newAddresses += testServer.baseUrl
        assertEquals(PhoneLoginResult.AskingAddress, viewModel.signIn(form))
        assertEquals(PhoneLoginUiState(newAddress = testServer), viewModel.uiState.value)
        assertNull(sessions.active)

        viewModel.rejectAddress()
        assertEquals(PhoneLoginUiState(), viewModel.uiState.value)
        viewModel.addAddress()
        assertNull("拒绝过的不能再登录", sessions.active)

        viewModel.signIn(form)
        viewModel.addAddress()
        assertEquals(testSession, sessions.active)
        assertEquals(PhoneLoginUiState(savedAccount = testSession.key), viewModel.uiState.value)
    }

    @Test
    fun `正在问地址时又提交了别的，之前那个不算数`() = runTest {
        headers.newAddresses += testServer.baseUrl
        viewModel.signIn(form)
        authenticator.connectResult = failure(ServerError.UNREACHABLE)
        viewModel.signIn(form)
        assertEquals(PhoneLoginUiState(error = ServerError.UNREACHABLE), viewModel.uiState.value)
        viewModel.addAddress()
        assertNull(sessions.active)
    }

    @Test
    fun `离开页面后不再登录`() = runTest {
        ViewModelStore().apply { put("phone", viewModel) }.clear()
        assertEquals(PhoneLoginResult.Closed, viewModel.signIn(form))
        assertTrue(authenticator.connectedAddresses.isEmpty())
        assertNull(sessions.active)
    }

    private val key = ServerHeader("X-Key", "secret")

    private fun form(address: String, vararg entered: ServerHeader) =
        PhoneLoginForm(address, "小明", "secret", entered.toList())

    @Test
    fun `手机上填的请求头带给填的地址，没写协议时用 https`() = runTest {
        viewModel.signIn(form("nas.example.com", key))
        assertEquals(listOf("nas.example.com" to listOf(key)), headers.sentTo.toList())
        assertEquals(listOf("https://nas.example.com"), authenticator.connectedAddresses)
    }

    @Test
    fun `手机上没填时沿用在电视上填的，改了地址就不带`() = runTest {
        headers.put(key)
        val viewModel = viewModel(headers.connectTo("https://nas.example.com"))
        assertEquals(listOf("X-Key"), server.headerNames())
        for (elsewhere in listOf(
            "https://evil.example.com",
            "http://nas.example.com",
            "https://nas.example.com:8443",
            "不是地址 ",
        )) {
            viewModel.signIn(form(elsewhere))
            assertEquals(elsewhere, null to emptyList<ServerHeader>(), headers.sentTo.last())
        }
        viewModel.signIn(form("nas.example.com"))
        assertEquals("nas.example.com" to listOf(key), headers.sentTo.last())
    }

    @Test
    fun `给别的服务器填的请求头不带给这一台，也不说已经填过`() = runTest {
        headers.put(key)
        headers.connectWithout()
        val viewModel = viewModel("http://192.168.1.10:8096")
        assertEquals(emptyList<String>(), server.headerNames())
        viewModel.signIn(form("http://192.168.1.10:8096"))
        assertEquals(null to emptyList<ServerHeader>(), headers.sentTo.last())
    }

    @Test
    fun `密码填错后再提交，不用重新填请求头`() = runTest {
        authenticator.signInResult = failure(ServerError.INVALID_CREDENTIALS)
        viewModel.signIn(form("https://nas.example.com", key))
        assertEquals(listOf("X-Key"), server.headerNames())
        viewModel.signIn(form("https://nas.example.com"))
        assertEquals(listOf(listOf(key), listOf(key)), headers.sentTo.map { it.second })
    }
}
