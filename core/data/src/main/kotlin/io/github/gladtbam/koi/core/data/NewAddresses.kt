package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.data.network.LocalNetworkAccess
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerCertificates
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.isOnAnotherHost
import kotlinx.coroutines.flow.first

/** 给服务器添加地址之前，连一下看是不是同一台。 */
internal class NewAddresses(
    private val sessions: SessionRepository,
    private val authenticator: ServerAuthenticator,
    private val certificates: ServerCertificates,
    private val localNetwork: LocalNetworkAccess,
    private val routes: ServerRouteTable,
) {
    /** 可以添加时把实际连上的地址交给 [save]，地址可能补上了协议和端口。 */
    suspend fun check(server: ServerInfo, address: String, save: suspend (String) -> Unit): AddAddressResult {
        certificates.forgetRejected(address)
        localNetwork.request(address)
        return when (val result = routes.tryAddress(server.id, address) { authenticator.connect(address) }) {
            is ServerResult.Success -> when {
                result.value.id != server.id || result.value.type != server.type -> AddAddressResult.OtherServer
                result.value.baseUrl in known(server) -> AddAddressResult.Duplicate
                // 重定向谁都能伪造，添加后各账号的令牌可能会发过去，要用户看过才行
                isOnAnotherHost(address, result.value.baseUrl) -> AddAddressResult.Redirected(result.value.baseUrl)
                else -> {
                    save(result.value.baseUrl)
                    AddAddressResult.Added
                }
            }
            is ServerResult.Failure -> AddAddressResult.Failed(
                error = result.error,
                unverifiedAddress = completeAddress(address)?.takeIf {
                    result.error.isTemporary && it !in known(server)
                },
                certificate = certificates.rejectedAt(address),
            )
        }
    }

    private suspend fun known(server: ServerInfo): List<String> =
        sessions.sessions.first().filter { it.server.id == server.id }.flatMap { it.server.allAddresses }
}
