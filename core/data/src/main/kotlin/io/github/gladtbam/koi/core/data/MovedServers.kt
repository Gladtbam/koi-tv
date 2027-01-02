package io.github.gladtbam.koi.core.data

import android.util.Log
import io.github.gladtbam.koi.core.model.AddressCheck
import io.github.gladtbam.koi.core.model.ServerInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** 换到了别的主机上、要问用户改不改用新地址的服务器，见 [ServerAddresses.moved]。 */
internal class MovedServers {

    private val _servers = MutableStateFlow(emptyMap<String, MovedAddress>())
    val servers: StateFlow<Map<String, MovedAddress>> = _servers

    /** 地址改过了，不用再问。 */
    fun settle(serverId: String) = _servers.update { it - serverId }

    /** 按 [results] 更新 [servers]。有一个地址能用，或者没有哪个转到了别处时，就没有要问的。 */
    fun note(server: ServerInfo, results: Map<String, AddressCheck?>) {
        val found = results.values.any { it is AddressCheck.Found }
        val moved = server.allAddresses.firstNotNullOfOrNull { address ->
            (results[address] as? AddressCheck.Moved)?.let { MovedAddress(from = address, to = it.address) }
        }.takeUnless { found }
        // 没有回应的说不清换没换：上次看到换了的，网络断一下还是要问
        if (moved == null && !found && results.values.all { it == null || it == AddressCheck.NoAnswer }) return
        if (moved != null && _servers.value[server.id] != moved) Log.i("MovedServers", "服务器转到了别的主机，要问用户改不改用新地址")
        _servers.update { if (moved == null) it - server.id else it + (server.id to moved) }
    }
}
