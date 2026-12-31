package io.github.gladtbam.koi.core.testing

import io.github.gladtbam.koi.core.data.EncryptedDns
import kotlinx.coroutines.flow.MutableStateFlow

class FakeEncryptedDns : EncryptedDns {
    override val address = MutableStateFlow<String?>(null)

    override fun set(address: String?) {
        this.address.value = address
    }
}
