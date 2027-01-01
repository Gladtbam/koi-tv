package io.github.gladtbam.koi.feature.search

import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async

/**
 * 每个账号第一次用到时才读、之后一直用的表，比如拼音搜索的名称表。[load] 返回 null 是没读到，下次用到时再读。
 * 放在 [scope] 里读：搜索词变了、这次搜索作废时也不中断。
 */
internal class AccountTable<T : Any>(private val scope: CoroutineScope, private val load: suspend (Session) -> T?) {
    /** 键是会话的 key。 */
    private val loads = mutableMapOf<String, Pair<Session, Deferred<T?>>>()

    suspend fun of(session: Session): T? {
        val loading = loads[session.key]?.takeIf { it.first == session }?.second
            ?: scope.async { load(session) }.also { loads[session.key] = session to it }
        val table = loading.await()
        if (table == null && loads[session.key]?.second === loading) loads -= session.key
        return table
    }
}
