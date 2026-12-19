package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 账号的媒体库列表。侧边导航和首页都要，启动时会同时要：同一账号同时要时只向服务器读一次，
 * 读到的结果用 [CACHE_MS]。读取失败不留，下次再读。
 *
 * 请求在应用的作用域里进行，要的那一方离开页面也不会打断，别的页面接着用。
 */
@Singleton
class MediaLibraries internal constructor(
    private val libraryService: MediaLibraryService,
    private val scope: CoroutineScope,
    private val now: () -> Long,
) {

    @Inject
    constructor(libraryService: MediaLibraryService, @ApplicationScope scope: CoroutineScope) :
        this(libraryService, scope, { System.nanoTime() / 1_000_000 })

    private class Request(val token: String, val result: Deferred<ServerResult<List<MediaLibrary>>>) {
        @Volatile
        var finishedAtMillis = 0L
    }

    private val mutex = Mutex()
    private val requests = HashMap<String, Request>()

    suspend fun get(session: Session): ServerResult<List<MediaLibrary>> {
        val request = mutex.withLock {
            requests[session.key]?.takeIf { it.token == session.accessToken && it.usable() }
                ?: start(session).also { requests[session.key] = it }
        }
        return request.result.await()
    }

    /** 还在读，或者读成功了还没过期。被取消、出了异常的都不用。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun Request.usable(): Boolean = when {
        result.isActive -> true
        result.isCancelled -> false
        else -> result.getCompleted() is ServerResult.Success && now() - finishedAtMillis < CACHE_MS
    }

    private fun start(session: Session): Request {
        lateinit var request: Request
        val result = scope.async(start = CoroutineStart.LAZY) {
            libraryService.libraries(session).also { request.finishedAtMillis = now() }
        }
        request = Request(session.accessToken, result)
        result.start()
        return request
    }

    internal companion object {
        const val CACHE_MS = 5 * 60 * 1000L
    }
}
