package io.github.gladtbam.koi.feature.search

import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 每个账号第一次用到时才读、之后一直用的表，比如拼音搜索的名称表。没读到的下次用到时重新读；服务器迟迟没有回应的，
 * 过了 [timeoutRetryMillis] 才重新读，不然每次搜索都要等一遍。放在 [scope] 里读：搜索词变了、这次搜索作废时也不中断。
 */
internal class AccountTable<T : Any>(
    private val scope: CoroutineScope,
    private val timeoutRetryMillis: Long = 0,
    private val load: suspend (Session) -> ServerResult<T>,
) {
    private class Load<T>(val session: Session, val table: Deferred<ServerResult<T>>) {
        var failed = false
    }

    /** 键是会话的 key。重新登录过的重新读；打开 Koi 后补上权限、头像时会话也会变，那时不用。 */
    private val loads = mutableMapOf<String, Load<T>>()

    suspend fun of(session: Session): T? {
        val loading = ofLogin(session)
            ?: Load(session, scope.async { load(session) }).also { loads[session.key] = it }
        val result = loading.table.await()
        if (result is ServerResult.Failure && !loading.failed) {
            loading.failed = true
            scope.launch {
                if (result.error == ServerError.NO_RESPONSE) delay(timeoutRetryMillis)
                if (loads[session.key] === loading) loads -= session.key
            }
        }
        return result.orNull()
    }

    /** 没读到的马上就可以重新读：网络恢复了，或者用户要重试。 */
    fun retryFailed() {
        loads.values.removeAll { it.failed }
    }

    /** 已经读到了的；还没读、没读完时为 null，也不去读。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun loaded(session: Session): T? = ofLogin(session)?.table?.takeIf { it.isCompleted }?.getCompleted()?.orNull()

    private fun ServerResult<T>.orNull(): T? = (this as? ServerResult.Success)?.value

    private fun ofLogin(session: Session): Load<T>? =
        loads[session.key]?.takeIf { it.session.accessToken == session.accessToken }
}

internal inline fun <T, R> ServerResult<T>.mapSuccess(transform: (T) -> R): ServerResult<R> = when (this) {
    is ServerResult.Failure -> this
    is ServerResult.Success -> ServerResult.Success(transform(value))
}
