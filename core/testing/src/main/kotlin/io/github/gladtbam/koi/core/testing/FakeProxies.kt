package io.github.gladtbam.koi.core.testing

import io.github.gladtbam.koi.core.data.LoginProxy
import io.github.gladtbam.koi.core.data.ServerProxies
import io.github.gladtbam.koi.core.model.ServerProxy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** 登录页填的代理。 */
class FakeLoginProxy : LoginProxy {
    override val proxy = MutableStateFlow<ServerProxy?>(null)

    override fun setProxy(proxy: ServerProxy?) {
        this.proxy.value = proxy
    }
}

/** 保存着的代理，键是服务器 ID。 */
class FakeServerProxies : ServerProxies {
    val stored = MutableStateFlow(emptyMap<String, ServerProxy>())

    override fun proxy(serverId: String): Flow<ServerProxy?> = stored.map { it[serverId] }

    override suspend fun setProxy(serverId: String, proxy: ServerProxy?) =
        stored.update { if (proxy == null) it - serverId else it + (serverId to proxy) }
}
