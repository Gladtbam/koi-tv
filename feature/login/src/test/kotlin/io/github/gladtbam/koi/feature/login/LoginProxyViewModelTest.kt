package io.github.gladtbam.koi.feature.login

import io.github.gladtbam.koi.core.model.ProxyType
import io.github.gladtbam.koi.core.model.ServerProxy
import io.github.gladtbam.koi.core.testing.FakeLoginProxy
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import io.github.gladtbam.koi.core.ui.ProxyEdit
import io.github.gladtbam.koi.core.ui.ProxyInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class LoginProxyViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val login = FakeLoginProxy()

    @Test
    fun `记下填的代理，写得不对时留着原来的，可以清除`() {
        val viewModel = LoginProxyViewModel(login)
        val proxy = ServerProxy(ProxyType.SOCKS5, "192.168.1.2", 1080, "koi", "secret")
        viewModel.save(ProxyInput(ProxyType.SOCKS5, "192.168.1.2:1080", "koi", "secret"))
        assertEquals(proxy, login.proxy.value)
        assertEquals(ProxyEdit.Kind.SAVED, viewModel.uiState.value.result?.kind)
        assertEquals("192.168.1.2:1080", viewModel.uiState.value.saved?.address)

        viewModel.save(ProxyInput(ProxyType.HTTP, "192.168.1.2", "", ""))
        assertEquals(ProxyEdit.Kind.INVALID, viewModel.uiState.value.result?.kind)
        assertEquals(proxy, login.proxy.value)

        viewModel.remove()
        assertNull(login.proxy.value)
        assertNull(viewModel.uiState.value.saved)
    }
}
