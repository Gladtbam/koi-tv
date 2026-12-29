package io.github.gladtbam.koi.feature.settings.server

import io.github.gladtbam.koi.core.model.ProxyType
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerHeader
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerProxy
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerRoute
import io.github.gladtbam.koi.core.model.ServerRoutes
import io.github.gladtbam.koi.core.testing.FakeLocalNetworkAccess
import io.github.gladtbam.koi.core.testing.FakeServerProxies
import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import io.github.gladtbam.koi.core.testing.testSession
import io.github.gladtbam.koi.core.testing.unused
import io.github.gladtbam.koi.core.ui.ProxyEdit
import io.github.gladtbam.koi.core.ui.ProxyInput
import io.github.gladtbam.koi.core.ui.SavedProxy
import java.net.URI
import java.net.URL
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ServerProxyViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val home = "http://192.168.1.10:8096"
    private val away = "https://nas.example.com"
    private val session =
        testSession.copy(server = testSession.server.copy(baseUrl = home, addresses = listOf(home, away)))
    private val proxies = FakeServerProxies()
    private val saved get() = proxies.stored.value[session.server.id]

    private val connected = mutableListOf<String>()
    private var answer: suspend () -> ServerResult<ServerInfo> = { ServerResult.Success(session.server) }

    private val authenticator = object : ServerAuthenticator by unused() {
        override suspend fun connect(address: String): ServerResult<ServerInfo> {
            connected += address
            return answer()
        }
    }

    private val routes = object : ServerRoutes {
        override fun headersFor(server: URL, current: URL) = emptyList<ServerHeader>()
        override fun proxyFor(server: URL) =
            ServerRoute(listOf(home, away).map { URI(it).toURL() }, emptyList(), saved).proxyTo(server)
    }

    private fun viewModel() =
        ServerProxyViewModel(FakeSessionRepository(session), proxies, routes, authenticator, FakeLocalNetworkAccess())

    private fun input(address: String, user: String = "", password: String = "") =
        ProxyInput(ProxyType.HTTP, address, user, password)

    private val ServerProxyViewModel.shown get() = uiState.value.result?.kind

    @Test
    fun `保存后马上通过它连一次，试的是要走代理的地址`() = runTest {
        val viewModel = viewModel()
        viewModel.save(input("192.168.1.2:7890", "koi", "secret"))
        assertEquals(ServerProxy(ProxyType.HTTP, "192.168.1.2", 7890, "koi", "secret"), saved)
        assertEquals(listOf(away), connected)
        assertEquals(ProxyEdit.Kind.CONNECTED, viewModel.shown)
        // 密码不到界面上来
        assertEquals(
            SavedProxy(ProxyType.HTTP, "192.168.1.2:7890", "koi", hasPassword = true),
            viewModel.uiState.value.saved,
        )

        answer = { ServerResult.Failure(ServerError.UNREACHABLE) }
        viewModel.save(input("192.168.1.3:7890"))
        assertEquals(ProxyEdit.Kind.UNREACHABLE, viewModel.shown)
        assertEquals("192.168.1.3", saved?.host)
    }

    @Test
    fun `没有重新填密码时沿用原来的，换了主机或用户名就不沿用`() = runTest {
        val viewModel = viewModel()
        viewModel.save(input("192.168.1.2:7890", "koi", "secret"))
        viewModel.save(input("192.168.1.2:7891", "koi"))
        assertEquals("secret", saved?.password)
        viewModel.save(input("192.168.1.2:7891", "other"))
        assertEquals("", saved?.password)
        viewModel.save(input("192.168.1.2:7891", "koi", "secret"))
        viewModel.save(input("proxy.example.com:7891", "koi"))
        assertEquals("", saved?.password)
    }

    @Test
    fun `写得不对时不存，也不去连`() = runTest {
        val viewModel = viewModel()
        viewModel.save(input("192.168.1.2"))
        assertEquals(ProxyEdit.Kind.INVALID, viewModel.shown)
        assertNull(saved)
        assertTrue(connected.isEmpty())
    }

    @Test
    fun `还在试时清除，原来的结果不再显示`() = runTest {
        val waiting = CompletableDeferred<ServerResult<ServerInfo>>()
        answer = { waiting.await() }
        val viewModel = viewModel()
        viewModel.save(input("192.168.1.2:7890"))
        assertEquals(ProxyEdit.Kind.TESTING, viewModel.shown)
        viewModel.remove()
        waiting.complete(ServerResult.Success(session.server))
        assertEquals(ProxyEdit.Kind.REMOVED, viewModel.shown)
        assertNull(saved)
        assertNull(viewModel.uiState.value.saved)
    }
}
