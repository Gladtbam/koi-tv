package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope

/**
 * 首页“推荐”这一行：服务器推荐的电影和剧集，看过的不列。
 *
 * 两种服务器每次请求都另给一批，首页刷新时整行都会换掉，所以一批用 [CACHE_MS]；刷新时只重新读这一批的观看状态。
 * 不是用户自己引起的刷新（见 [RefreshCause.SERVER_CHANGE]）过了时间也不换，他可能正看着这一行。
 */
@Singleton
class HomeSuggestions internal constructor(
    private val libraryService: MediaLibraryService,
    scope: CoroutineScope,
    now: () -> Long,
) {

    @Inject
    constructor(libraryService: MediaLibraryService, @ApplicationScope scope: CoroutineScope) :
        this(libraryService, scope, { System.nanoTime() / 1_000_000 })

    private val requests = SharedServerRequests<List<MediaItem>>(scope, now, { CACHE_MS })

    suspend fun get(session: Session, keepBatch: Boolean = false): ServerResult<List<MediaItem>> {
        var fresh = false
        val batch = requests.get(session, anyAge = keepBatch) {
            fresh = true
            libraryService.suggestions(session, LIMIT)
        }
        val items = if (fresh || batch !is ServerResult.Success) {
            batch
        } else {
            libraryService.itemsByIds(
                session,
                batch.value.map { it.id },
            )
        }
        return if (items is ServerResult.Success) ServerResult.Success(items.value.filter { !it.played }) else items
    }

    internal companion object {
        const val LIMIT = 20
        const val CACHE_MS = 6 * 60 * 60 * 1000L
    }
}
