package io.github.gladtbam.koi.core.testing

import io.github.gladtbam.koi.core.data.network.LocalNetworkAccess
import io.github.gladtbam.koi.core.data.network.LocalNetworkState
import kotlinx.coroutines.flow.MutableStateFlow

/** 默认和不需要权限的系统一样，总能用局域网；[allowed] 为 false 时每次问都是不允许。 */
class FakeLocalNetworkAccess(allowed: Boolean = true) : LocalNetworkAccess {
    override val state = MutableStateFlow(if (allowed) LocalNetworkState.ALLOWED else LocalNetworkState.DENIED)
    override val settling = MutableStateFlow(false)
    override var systemAsked = false

    /** 为哪些地址问过，不为某个地址时是 null。 */
    val requests = mutableListOf<String?>()

    override suspend fun settleFor(account: String) = Unit

    override suspend fun request(address: String?, again: Boolean): Boolean {
        requests += address
        return state.value == LocalNetworkState.ALLOWED
    }

    override fun answer(allowed: Boolean) {
        state.value = if (allowed) LocalNetworkState.ALLOWED else LocalNetworkState.DENIED
    }

    override fun refresh() = Unit
}
