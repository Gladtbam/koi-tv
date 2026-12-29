package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.ServerHeader
import io.github.gladtbam.koi.core.model.ServerProxy
import io.github.gladtbam.koi.core.model.with
import io.github.gladtbam.koi.core.model.without
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** [file] 里保存的每台服务器的自定义请求头和代理。登录时填的由 [DataStoreSessionRepository] 存进来。 */
internal class DataStoreRouteSettings(private val file: SessionFile) :
    CustomHeaders,
    ServerProxies {

    override fun headerNames(serverId: String): Flow<List<String>> = file.contents
        .map { stored -> stored.requestHeaders[serverId]?.headers.orEmpty().map { it.name } }
        .distinctUntilChanged()

    override suspend fun putHeader(serverId: String, header: ServerHeader) = updateHeaders(serverId) { it.with(header) }

    override suspend fun removeHeader(serverId: String, name: String) = updateHeaders(serverId) { it.without(name) }

    private suspend fun updateHeaders(serverId: String, transform: (List<ServerHeader>) -> List<ServerHeader>) {
        file.update { stored ->
            if (stored.sessions.none { it.server.id == serverId }) return@update stored
            stored.withSettings(serverId) { it.copy(headers = transform(it.headers)) }
        }
    }

    override fun proxy(serverId: String): Flow<ServerProxy?> =
        file.contents.map { it.requestHeaders[serverId]?.proxy }.distinctUntilChanged()

    override suspend fun setProxy(serverId: String, proxy: ServerProxy?) {
        file.update { stored ->
            if (stored.sessions.none { it.server.id == serverId }) return@update stored
            stored.copy(requestHeaders = stored.requestHeaders.withLogin(proxy)).withSettings(serverId) {
                it.copy(proxy = proxy)
            }
        }
    }
}
