package io.github.gladtbam.koi.feature.settings.server

import io.github.gladtbam.koi.core.data.ServerAddresses
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.feature.settings.FakeCertificates
import io.github.gladtbam.koi.feature.settings.FakeSessionRepository
import io.github.gladtbam.koi.feature.settings.MainDispatcherRule
import io.github.gladtbam.koi.feature.settings.testCertificate
import io.github.gladtbam.koi.feature.settings.xiaoming
import java.lang.reflect.Proxy
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private const val LAN = "https://192.168.1.10:8920"
private const val WAN = "https://nas.example.com"

class CertificatePromptTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val unused = Proxy.newProxyInstance(
        ServerAddresses::class.java.classLoader,
        arrayOf(ServerAddresses::class.java),
    ) { _, method, _ -> error("测试里用不到：${method.name}") } as ServerAddresses

    private val addresses = object : ServerAddresses by unused {
        override val unusable = MutableStateFlow(emptySet<String>())
        var checked = true
        val prepared = mutableListOf<String>()
        override fun isChecked(server: ServerInfo) = checked
        override suspend fun prepare(key: String, recheck: Boolean) {
            assertTrue(recheck)
            prepared += key
        }
    }
    private val certificates = FakeCertificates()

    private fun viewModel(vararg serverAddresses: String): CertificatePromptViewModel {
        val server = xiaoming.server.copy(
            baseUrl = serverAddresses.first(),
            addresses = if (serverAddresses.size > 1) serverAddresses.toList() else emptyList(),
        )
        val session: Session = xiaoming.copy(server = server)
        return CertificatePromptViewModel(FakeSessionRepository(listOf(session), session), addresses, certificates)
    }

    @Test
    fun `正在用的地址证书没通过时才问`() {
        val viewModel = viewModel(LAN)
        certificates.reject(testCertificate("other.local:443"))
        assertNull(viewModel.certificate.value)
        val changed = testCertificate("192.168.1.10:8920")
        certificates.reject(changed)
        assertEquals(changed, viewModel.certificate.value)

        var ready = false
        viewModel.trust(changed) { ready = true }
        assertTrue(ready)
        assertEquals(listOf(changed), certificates.trusted)
        assertNull(viewModel.certificate.value)
        assertEquals(1, addresses.prepared.size)
    }

    @Test
    fun `不信任后不再问同一张，换了证书或者重新打开时再问`() {
        val viewModel = viewModel(LAN)
        val first = testCertificate("192.168.1.10:8920", "aa")
        certificates.reject(first)
        viewModel.dismiss(first)
        certificates.reject(first)
        assertNull(viewModel.certificate.value)

        val second = testCertificate("192.168.1.10:8920", "bb")
        certificates.reject(second)
        assertEquals(second, viewModel.certificate.value)
        viewModel.dismiss(second)
        viewModel.askAgain()
        assertEquals(second, viewModel.certificate.value)
    }

    @Test
    fun `有几个地址时，都用不了才问别的地址的证书`() {
        val viewModel = viewModel(LAN, WAN)
        addresses.checked = false
        val wan = testCertificate("nas.example.com:443")
        certificates.reject(wan)
        assertNull(viewModel.certificate.value)
        addresses.unusable.value = setOf(xiaoming.server.id)
        assertEquals(wan, viewModel.certificate.value)
    }
}
