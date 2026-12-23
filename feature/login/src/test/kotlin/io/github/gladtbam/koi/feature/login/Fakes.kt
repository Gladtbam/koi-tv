package io.github.gladtbam.koi.feature.login

import io.github.gladtbam.koi.core.data.AccountGate
import io.github.gladtbam.koi.core.data.AccountGateState
import io.github.gladtbam.koi.core.data.AccountLockSettings
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.data.certificates.certificateAt
import io.github.gladtbam.koi.core.model.AddressCheck
import io.github.gladtbam.koi.core.model.DiscoveredServer
import io.github.gladtbam.koi.core.model.QuickConnectState
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerCertificate
import io.github.gladtbam.koi.core.model.ServerCertificates
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description

val testServer = ServerInfo(
    id = "server-1",
    name = "家里的 NAS",
    version = "12.0.0",
    type = ServerType.JELLYFIN,
    baseUrl = "http://192.168.1.10:8096",
)

val testSession = Session(testServer, userId = "user-1", userName = "小明", accessToken = "token-1")

class FakeServerAuthenticator : ServerAuthenticator {
    var discovered: Flow<DiscoveredServer> = emptyFlow()
    var connectResult: ServerResult<ServerInfo> = ServerResult.Success(testServer)
    var signInResult: ServerResult<Session> = ServerResult.Success(testSession)
    var quickConnectEnabled = true
    var quickConnectStates: Flow<QuickConnectState> = emptyFlow()

    val connectedAddresses = mutableListOf<String>()
    var onConnect: () -> Unit = {}

    override fun discoverLocalServers(): Flow<DiscoveredServer> = discovered

    override suspend fun connect(address: String): ServerResult<ServerInfo> {
        connectedAddresses += address
        onConnect()
        return connectResult
    }

    override suspend fun checkAddress(server: ServerInfo, address: String): AddressCheck = error("测试里用不到")

    override suspend fun authenticateByName(server: ServerInfo, username: String, password: String) = signInResult

    override suspend fun isQuickConnectEnabled(server: ServerInfo) = quickConnectEnabled

    override fun quickConnect(server: ServerInfo) = quickConnectStates

    override suspend fun logout(session: Session) = Unit
}

class FakeSessionRepository : SessionRepository {
    override val activeSession = MutableStateFlow<Session?>(null)
    override val sessions = MutableStateFlow(emptyList<Session>())

    override suspend fun setActive(session: Session) {
        activeSession.value = session
    }

    override suspend fun expire(key: String) {
        activeSession.value = null
    }

    override suspend fun switchTo(key: String) = error("测试里用不到")

    override suspend fun update(key: String, transform: (Session) -> Session) = error("测试里用不到")

    override suspend fun remove(key: String, next: String?) = error("测试里用不到")
}

/** 让 viewModelScope 使用测试调度器，虚拟时间由 runTest 控制。 */
@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(
    private val dispatcher: TestDispatcher = UnconfinedTestDispatcher(),
) : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)
    override fun finished(description: Description) = Dispatchers.resetMain()
}

fun failure(error: ServerError) = ServerResult.Failure(error)

/** 换账号直接改 [sessions]；[pins] 里有的账号要用对应的 PIN。 */
class FakeAccountGate(private val sessions: SessionRepository, val pins: MutableMap<String, String> = mutableMapOf()) : AccountGate {
    private val lock = MutableStateFlow(AccountLockSettings(locked = pins.keys.toSet()))
    override val settings: Flow<AccountLockSettings> = lock
    override val state: Flow<AccountGateState> get() = error("测试里用不到")

    /** 电视的存储空间满了。 */
    var full = false

    override suspend fun signIn(session: Session) {
        if (full) throw IOException("没有空间")
        sessions.setActive(session)
    }

    override suspend fun enter(key: String, pin: String?): Boolean {
        if (pins[key] != null && pins[key] != pin) return false
        sessions.switchTo(key)
        return true
    }

    override suspend fun leave(key: String, next: String?) = sessions.remove(key, next)

    override suspend fun isOpen(key: String) = key !in pins

    override suspend fun setPin(key: String, pin: String) {
        pins[key] = pin
        lock.value = lock.value.copy(locked = pins.keys.toSet())
    }

    override suspend fun clearPin(key: String, pin: String): Boolean {
        if (pins[key] != pin) return false
        pins -= key
        lock.value = lock.value.copy(locked = pins.keys.toSet())
        return true
    }

    override suspend fun setAskOnStart(enabled: Boolean) {
        lock.value = lock.value.copy(askOnStart = enabled)
    }

    override fun setForeground(visible: Boolean) = Unit
}

/** 测试用的证书记录：[reject] 相当于连的时候没通过验证，[trusted] 是信任过的。 */
class FakeCertificates : ServerCertificates {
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

fun testCertificate(endpoint: String, sha256: String = "aa") =
    ServerCertificate(endpoint, sha256, subject = "NAS", validFromMillis = 0, validUntilMillis = 1, replacesTrusted = false)
