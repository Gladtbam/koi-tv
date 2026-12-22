package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime

/** 测试用的服务器地址：[unchecked] 里的地址还没核对。 */
internal class FakeAddresses : ServerAddresses {
    val unchecked = MutableStateFlow(emptySet<String>())
    override val checks: Flow<Any> = unchecked
    override fun isChecked(server: ServerInfo): Boolean = server.baseUrl !in unchecked.value
    override fun setForeground(visible: Boolean) = Unit
    override fun start(scope: CoroutineScope) = error("用不到")
    override suspend fun prepare(key: String) = error("用不到")
    override suspend fun add(server: ServerInfo, address: String) = error("用不到")
    override suspend fun update(server: ServerInfo, transform: (List<String>) -> List<String>) = error("用不到")
}

/** 当前会话就是选好的账号，时间用测试的虚拟时间。 */
internal fun TestScope.readySession(
    activeSession: Flow<Session?>,
    gateState: Flow<AccountGateState> = activeSession.map { it?.let { s -> AccountGateState.Entered(s.key) } ?: AccountGateState.SignedOut },
    addresses: ServerAddresses = FakeAddresses(),
) = ReadySession(activeSession, gateState, addresses) { currentTime }
