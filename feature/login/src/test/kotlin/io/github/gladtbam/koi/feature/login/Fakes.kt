package io.github.gladtbam.koi.feature.login

import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.DiscoveredServer
import io.github.gladtbam.koi.core.model.PlaybackPermissions
import io.github.gladtbam.koi.core.model.QuickConnectState
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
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

    override fun discoverLocalServers(): Flow<DiscoveredServer> = discovered

    override suspend fun connect(address: String): ServerResult<ServerInfo> {
        connectedAddresses += address
        return connectResult
    }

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

    override suspend fun setPermissions(key: String, permissions: PlaybackPermissions) = error("测试里用不到")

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
