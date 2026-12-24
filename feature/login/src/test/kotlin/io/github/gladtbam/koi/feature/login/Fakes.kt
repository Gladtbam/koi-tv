package io.github.gladtbam.koi.feature.login

import io.github.gladtbam.koi.core.model.DiscoveredServer
import io.github.gladtbam.koi.core.model.QuickConnectState
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.testServer
import io.github.gladtbam.koi.core.testing.testSession
import io.github.gladtbam.koi.core.testing.unused
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

class FakeServerAuthenticator : ServerAuthenticator by unused() {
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

    override suspend fun authenticateByName(server: ServerInfo, username: String, password: String) = signInResult

    override suspend fun isQuickConnectEnabled(server: ServerInfo) = quickConnectEnabled

    override fun quickConnect(server: ServerInfo) = quickConnectStates

    override suspend fun logout(session: Session) = Unit
}

fun failure(error: ServerError) = ServerResult.Failure(error)
