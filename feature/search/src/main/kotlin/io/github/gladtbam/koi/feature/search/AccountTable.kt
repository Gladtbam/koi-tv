package io.github.gladtbam.koi.feature.search

import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async

/**
 * 每个账号第一次用到时才读、之后一直用的表，比如拼音搜索的名称表。[load] 返回 null 是没读到，下次用到时再读。
 * 放在 [scope] 里读：搜索词变了、这次搜索作废时也不中断。
 */
internal class AccountTable<T : Any>(private val scope: CoroutineScope, private val load: suspend (Session) -> T?) {
    /** 键是会话的 key。重新登录过的重新读；打开 Koi 后补上权限、头像时会话也会变，那时不用。 */
    private val loads = mutableMapOf<String, Pair<Session, Deferred<T?>>>()

    suspend fun of(session: Session): T? {
        val loading = ofLogin(session)
            ?: scope.async { load(session) }.also { loads[session.key] = session to it }
        val table = loading.await()
        if (table == null && loads[session.key]?.second === loading) loads -= session.key
        return table
    }

    /** 已经读到了的；还没读、没读完时为 null，也不去读。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun loaded(session: Session): T? = ofLogin(session)?.takeIf { it.isCompleted }?.getCompleted()

    private fun ofLogin(session: Session): Deferred<T?>? =
        loads[session.key]?.takeIf { it.first.accessToken == session.accessToken }?.second
}
