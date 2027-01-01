package io.github.gladtbam.koi.feature.settings.server

import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.EncryptedDns
import io.github.gladtbam.koi.core.data.network.LocalNetworkAccess
import io.github.gladtbam.koi.core.data.normalizeDnsAddress
import io.github.gladtbam.koi.core.model.DnsCheck
import io.github.gladtbam.koi.feature.settings.TestedAddressViewModel
import javax.inject.Inject

/** 设置里和登录页上的“加密 DNS”。 */
@HiltViewModel
class EncryptedDnsViewModel @Inject constructor(
    private val dns: EncryptedDns,
    private val check: DnsCheck,
    localNetwork: LocalNetworkAccess,
) : TestedAddressViewModel(dns.address, localNetwork) {
    override fun normalize(text: String): String? = normalizeDnsAddress(text)

    override fun store(address: String?) = dns.set(address)

    override suspend fun works(address: String): Boolean = check.works(address)
}
