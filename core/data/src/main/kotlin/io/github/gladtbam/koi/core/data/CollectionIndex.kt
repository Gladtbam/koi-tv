package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.CollectionContents
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/**
 * 条目在哪些合集里。服务器只能按合集查内容，不能反过来按条目查合集，所以第一次要用时把账号的全部合集
 * 各读一遍建成索引（合集数加一个请求，同时最多发 [CONCURRENCY] 个），用 [CACHE_MS]，换账号时重建。
 *
 * 单个合集读不到（比如刚被删掉）就跳过它；合集列表读不到或者令牌失效时整个失败，不留，下次再建。
 * 建索引在应用的作用域里进行，打开详情页的那一方离开页面也不会打断，下一页接着用。
 */
@Singleton
class CollectionIndex internal constructor(
    private val libraryService: MediaLibraryService,
    private val scope: CoroutineScope,
    private val now: () -> Long,
) {

    @Inject
    constructor(libraryService: MediaLibraryService, @ApplicationScope scope: CoroutineScope) :
        this(libraryService, scope, { System.nanoTime() / 1_000_000 })

    private class Build(val sessionKey: String, val token: String, val result: Deferred<ServerResult<Map<String, List<CollectionContents>>>>) {
        @Volatile
        var finishedAtMillis = 0L
    }

    private val mutex = Mutex()
    private var build: Build? = null

    /** 包含 [itemId] 的合集，按合集名称排序；不在任何合集里时为空。 */
    suspend fun collectionsContaining(session: Session, itemId: String): ServerResult<List<CollectionContents>> {
        val current = mutex.withLock {
            build?.takeIf { it.sessionKey == session.key && it.token == session.accessToken && it.usable() }
                ?: start(session).also { build = it }
        }
        return when (val result = current.result.await()) {
            is ServerResult.Success -> ServerResult.Success(result.value[itemId].orEmpty())
            is ServerResult.Failure -> result
        }
    }

    /** 还在建，或者建好了还没过期。被取消、失败的都不用。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun Build.usable(): Boolean = when {
        result.isActive -> true
        result.isCancelled -> false
        else -> result.getCompleted() is ServerResult.Success && now() - finishedAtMillis < CACHE_MS
    }

    private fun start(session: Session): Build {
        lateinit var build: Build
        val result = scope.async(start = CoroutineStart.LAZY) {
            index(session).also { build.finishedAtMillis = now() }
        }
        build = Build(session.key, session.accessToken, result)
        result.start()
        return build
    }

    private suspend fun index(session: Session): ServerResult<Map<String, List<CollectionContents>>> {
        val collections = when (val result = libraryService.collections(session)) {
            is ServerResult.Success -> result.value
            is ServerResult.Failure -> return result
        }
        val permits = Semaphore(CONCURRENCY)
        val contents = coroutineScope {
            collections.map { collection ->
                async { collection to permits.withPermit { libraryService.collectionItemIds(session, collection.id) } }
            }.awaitAll()
        }
        val byItem = HashMap<String, MutableList<CollectionContents>>()
        for ((collection, result) in contents) {
            when (result) {
                is ServerResult.Success -> {
                    val entry = CollectionContents(collection, result.value)
                    result.value.distinct().forEach { id -> byItem.getOrPut(id) { mutableListOf() } += entry }
                }
                is ServerResult.Failure -> if (result.error == ServerError.SESSION_EXPIRED) return result
            }
        }
        return ServerResult.Success(byItem)
    }

    internal companion object {
        const val CACHE_MS = 30 * 60 * 1000L
        const val CONCURRENCY = 6
    }
}
