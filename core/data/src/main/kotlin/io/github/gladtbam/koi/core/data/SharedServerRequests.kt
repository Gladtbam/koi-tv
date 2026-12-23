package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 按账号共用的服务器请求：同一账号同时要时只请求一次，成功的结果用 [cacheMs]，失败、取消的不留。
 * 请求在 [scope]（应用的作用域）里进行，要的那一方离开页面也不会打断，别的页面接着用。
 * 令牌换了就重新请求。
 *
 * @param now 单调时钟，毫秒。
 * @param maxAccounts 最多留几个账号的结果，多了丢最早的。
 */
internal class SharedServerRequests<T>(
    private val scope: CoroutineScope,
    private val now: () -> Long,
    /** 读到的内容用多久。 */
    private val cacheMs: (T) -> Long,
    private val maxAccounts: Int = Int.MAX_VALUE,
) {
    private class Request<T>(val token: String, val result: Deferred<ServerResult<T>>) {
        @Volatile
        var finishedAtMillis = 0L
    }

    private val mutex = Mutex()
    private val requests = LinkedHashMap<String, Request<T>>()

    suspend fun get(session: Session, load: suspend () -> ServerResult<T>): ServerResult<T> {
        val request = mutex.withLock {
            requests[session.key]?.takeIf { it.token == session.accessToken && it.usable() }
                ?: start(session.accessToken, load).also {
                    requests.remove(session.key)
                    requests[session.key] = it
                    while (requests.size > maxAccounts) requests.remove(requests.keys.first())
                }
        }
        return request.result.await()
    }

    /** 还在请求，或者成功了还没过期。被取消、失败的都不用。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun Request<T>.usable(): Boolean = when {
        result.isActive -> true
        result.isCancelled -> false
        else -> when (val loaded = result.getCompleted()) {
            is ServerResult.Success -> now() - finishedAtMillis < cacheMs(loaded.value)
            is ServerResult.Failure -> false
        }
    }

    private fun start(token: String, load: suspend () -> ServerResult<T>): Request<T> {
        lateinit var request: Request<T>
        val result = scope.async(start = CoroutineStart.LAZY) {
            load().also { request.finishedAtMillis = now() }
        }
        request = Request(token, result)
        result.start()
        return request
    }
}
