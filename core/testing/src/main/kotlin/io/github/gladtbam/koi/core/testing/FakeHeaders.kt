package io.github.gladtbam.koi.core.testing

import io.github.gladtbam.koi.core.data.CustomHeaders
import io.github.gladtbam.koi.core.data.LoginHeaders
import io.github.gladtbam.koi.core.model.ServerHeader
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.isSameServer
import io.github.gladtbam.koi.core.model.serverUrl
import io.github.gladtbam.koi.core.model.with
import io.github.gladtbam.koi.core.model.without
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** 登录页填的请求头。[sentTo] 是每次连接的地址带的请求头，按连接的先后。 */
class FakeLoginHeaders : LoginHeaders {
    override val names = MutableStateFlow(emptyList<String>())
    var entered = emptyList<ServerHeader>()
        private set
    val sentTo = mutableListOf<Pair<String?, List<ServerHeader>>>()

    /** 保存着的服务器没有用过的地址。 */
    val newAddresses = mutableSetOf<String>()

    private fun enter(headers: List<ServerHeader>) {
        entered = headers
        names.value = headers.map { it.name }
    }

    override fun put(header: ServerHeader) = enter(entered.with(header))

    override fun remove(name: String) = enter(entered.without(name))

    override fun replace(headers: List<ServerHeader>) = enter(headers)

    override fun connectTo(address: String): String {
        sentTo += address to entered
        return if (entered.isEmpty() || "://" in address) address else "https://$address"
    }

    /** 连上的服务器的地址。 */
    val connected = mutableListOf<String>()

    override fun connected(server: ServerInfo) {
        connected += server.baseUrl
    }

    override fun isFor(address: String): Boolean {
        val (to, headers) = sentTo.lastOrNull() ?: return false
        return headers.isNotEmpty() && isSameServer(
            serverUrl(to ?: return false) ?: return false,
            serverUrl(address) ?: return false,
        )
    }

    override fun connectWithout(address: String?) {
        sentTo += null to emptyList()
    }

    override fun isNewAddress(server: ServerInfo) = server.baseUrl in newAddresses

    override fun clear() = enter(emptyList())
}

/** 保存着的请求头，键是服务器 ID。 */
class FakeCustomHeaders : CustomHeaders {
    val stored = MutableStateFlow(emptyMap<String, List<ServerHeader>>())

    override fun headerNames(serverId: String): Flow<List<String>> =
        stored.map { headers -> headers[serverId].orEmpty().map { it.name } }

    override suspend fun putHeader(serverId: String, header: ServerHeader) =
        stored.update { it + (serverId to it[serverId].orEmpty().with(header)) }

    override suspend fun removeHeader(serverId: String, name: String) =
        stored.update { it + (serverId to it[serverId].orEmpty().without(name)) }
}
