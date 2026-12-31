package io.github.gladtbam.koi.core.data

import androidx.datastore.core.DataStore
import io.github.gladtbam.koi.core.model.Connections
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach

/**
 * 用 DataStore 存在应用私有目录里的会话文件，几个仓库共用这一个，各管自己的一部分。
 *
 * 令牌以明文保存，靠的是应用私有目录和关闭备份（见 app 的清单和数据提取规则）。
 * 账号的 PIN、服务器的自定义请求头和代理也在这个文件里，删掉账号时跟着删掉。
 *
 * 请求头和代理每次有变化都告诉 [routes]，发请求的地方从它那里取。
 */
internal class SessionFile(
    store: DataStore<StoredSessions>,
    val routes: ServerRouteTable = ServerRouteTable(Connections.System),
) {

    private val dataStore = MemoryFallbackDataStore(store) { routes.store(it.serverRoutes()) }

    /** 拿到会话的人马上会用它发请求，所以先把请求头和代理准备好。 */
    val contents: Flow<StoredSessions> = dataStore.data.onEach { routes.load(it.serverRoutes()) }

    suspend fun read(): StoredSessions = dataStore.data.first()

    /** 没有变化时 DataStore 不会重写文件。 */
    suspend fun update(transform: (StoredSessions) -> StoredSessions) {
        dataStore.updateData { transform(it) }
    }

    /** 存不下时抛 [java.io.IOException]，什么也不改。 */
    suspend fun updateOrThrow(transform: (StoredSessions) -> StoredSessions) {
        dataStore.updateOrThrow { transform(it) }
    }
}
