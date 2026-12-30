package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.data.certificates.certificateAt
import io.github.gladtbam.koi.core.model.ServerCertificate
import io.github.gladtbam.koi.core.model.ServerCertificates
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerProxy
import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime

/** 测试用的服务器地址：[unchecked] 里的地址还没核对。 */
internal class FakeAddresses : ServerAddresses {
    val unchecked = MutableStateFlow(emptySet<String>())
    override val checks: Flow<Any> = unchecked
    override fun isChecked(server: ServerInfo): Boolean = server.baseUrl !in unchecked.value
    override val unusable = MutableStateFlow(emptySet<String>())
    override val moved = MutableStateFlow(emptyMap<String, MovedAddress>())
    override suspend fun follow(server: ServerInfo, moved: MovedAddress) = error("用不到")
    override fun setForeground(visible: Boolean) = Unit
    override fun start(scope: CoroutineScope) = error("用不到")
    override suspend fun prepare(key: String, recheck: Boolean) = error("用不到")
    override suspend fun confirm(server: ServerInfo) = error("用不到")
    override suspend fun answers(server: ServerInfo) = error("用不到")
    override suspend fun add(server: ServerInfo, address: String) = error("用不到")
    override suspend fun update(server: ServerInfo, transform: (List<String>) -> List<String>) = error("用不到")
}

/** 当前会话就是选好的账号，时间用测试的虚拟时间。 */
internal fun TestScope.readySession(
    activeSession: Flow<Session?>,
    gateState: Flow<AccountGateState> = activeSession.map {
        it?.let { s -> AccountGateState.Entered(s.key) } ?: AccountGateState.SignedOut
    },
    addresses: ServerAddresses = FakeAddresses(),
    settlingLocalNetwork: Flow<Boolean> = flowOf(false),
    proxyOf: (String) -> Flow<ServerProxy?> = { flowOf(null) },
) = ReadySession(activeSession, gateState, addresses, settlingLocalNetwork, proxyOf) { currentTime }

/** 测试用的证书记录：[reject] 相当于连的时候没通过验证，[trusted] 是信任过的。 */
internal class FakeCertificates : ServerCertificates {
    override val rejected = MutableStateFlow(emptyMap<String, ServerCertificate>())
    val trusted = mutableListOf<ServerCertificate>()

    override fun rejectedAt(address: String) = certificateAt(address, rejected.value)

    override fun forgetRejected(address: String) {
        rejectedAt(address)?.let { stale -> rejected.update { it - stale.endpoint } }
    }

    override fun trust(certificate: ServerCertificate) {
        trusted += certificate
        rejected.update { it - certificate.endpoint }
    }

    fun reject(certificate: ServerCertificate) = rejected.update { it + (certificate.endpoint to certificate) }
}

internal fun testCertificate(endpoint: String, sha256: String = "aa") = ServerCertificate(
    endpoint,
    sha256,
    subject = "NAS",
    validFromMillis = 0,
    validUntilMillis = 1,
    replacesTrusted = false,
)
