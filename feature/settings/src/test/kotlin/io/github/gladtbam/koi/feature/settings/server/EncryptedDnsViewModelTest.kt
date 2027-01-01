package io.github.gladtbam.koi.feature.settings.server

import io.github.gladtbam.koi.core.testing.FakeEncryptedDns
import io.github.gladtbam.koi.core.testing.FakeLocalNetworkAccess
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import io.github.gladtbam.koi.feature.settings.AddressResult
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class EncryptedDnsViewModelTest {

    @get:Rule
    val dispatcher = MainDispatcherRule()

    private val dns = FakeEncryptedDns()
    private val localNetwork = FakeLocalNetworkAccess()
    private val tried = mutableListOf<String>()
    private var answer = CompletableDeferred<Boolean>()
    private val viewModel = EncryptedDnsViewModel(
        dns,
        {
            tried += it
            answer.await()
        },
        localNetwork,
    )

    @Test
    fun `保存后马上试一次，不能用也留着`() {
        viewModel.save("dns.example.com")
        assertEquals("https://dns.example.com/dns-query", dns.address.value)
        assertEquals(AddressResult.TESTING, viewModel.result.value)
        assertEquals(listOf<String?>("https://dns.example.com/dns-query"), localNetwork.requests)
        answer.complete(false)
        assertEquals(AddressResult.UNREACHABLE, viewModel.result.value)
        assertEquals("https://dns.example.com/dns-query", dns.address.value)

        answer = CompletableDeferred(true)
        viewModel.save("1.1.1.1")
        assertEquals(AddressResult.WORKS, viewModel.result.value)
        assertEquals(listOf("https://dns.example.com/dns-query", "https://1.1.1.1/dns-query"), tried)
    }

    @Test
    fun `填的不对时不保存，原来的还在`() {
        dns.set("https://1.1.1.1/dns-query")
        viewModel.save("http://1.1.1.1")
        assertEquals(AddressResult.INVALID, viewModel.result.value)
        assertEquals("https://1.1.1.1/dns-query", dns.address.value)
        assertEquals(emptyList<String>(), tried)
    }

    @Test
    fun `正在试的时候清除，结果是已清除`() {
        viewModel.save("1.1.1.1")
        viewModel.remove()
        answer.complete(true)
        assertNull(dns.address.value)
        assertEquals(AddressResult.REMOVED, viewModel.result.value)
    }
}
