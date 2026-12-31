package io.github.gladtbam.koi.feature.settings.server

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.EncryptedDns
import io.github.gladtbam.koi.core.data.network.LocalNetworkAccess
import io.github.gladtbam.koi.core.data.normalizeDnsAddress
import io.github.gladtbam.koi.core.model.DnsCheck
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 保存、清除加密 DNS 的结果。填的不对时不保存；保存后马上试一次，不能用也留着，也许只是这会儿连不上。 */
enum class DnsResult { INVALID, TESTING, WORKS, UNREACHABLE, REMOVED }

/** 设置里和登录页上的“加密 DNS”。 */
@HiltViewModel
class EncryptedDnsViewModel @Inject constructor(
    private val dns: EncryptedDns,
    private val check: DnsCheck,
    private val localNetwork: LocalNetworkAccess,
) : ViewModel() {
    val address: StateFlow<String?> = dns.address

    private val _result = MutableStateFlow<DnsResult?>(null)
    val result: StateFlow<DnsResult?> = _result.asStateFlow()

    private var testing: Job? = null

    fun save(text: String) {
        testing?.cancel()
        val address = normalizeDnsAddress(text)
        if (address == null) {
            val again = _result.value == DnsResult.INVALID
            if (again) _result.value = null
            testing = viewModelScope.launch {
                // 又填错一次：说明先消失一下再出来，看得出、读屏也听得出刚才那次也不对
                if (again) delay(REPEATED_RESULT_DELAY_MS)
                _result.value = DnsResult.INVALID
            }
            return
        }
        dns.set(address)
        _result.value = DnsResult.TESTING
        testing = viewModelScope.launch {
            // 可以搭在家里
            localNetwork.request(address)
            _result.value = if (check.works(address)) DnsResult.WORKS else DnsResult.UNREACHABLE
        }
    }

    fun remove() {
        testing?.cancel()
        dns.set(null)
        _result.value = DnsResult.REMOVED
    }

    private companion object {
        const val REPEATED_RESULT_DELAY_MS = 150L
    }
}
