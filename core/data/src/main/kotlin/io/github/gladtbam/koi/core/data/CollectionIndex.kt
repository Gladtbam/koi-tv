package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.CollectionContents
import io.github.gladtbam.koi.core.model.LibraryType
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.ServerChange
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * 条目在哪些合集里。服务器只能按合集查内容，不能反过来按条目查合集，所以第一次要用时把账号的全部合集
 * 各读一遍建成索引（合集数加一个请求，同时最多发 [CONCURRENCY] 个），用 [CACHE_MS]，换账号时重建。
 *
 * 单个合集已经没有了（刚被删掉）就跳过它；这次没读到的（网络断了一下）也先跳过，但索引只用 [PARTIAL_CACHE_MS]，
 * 过后重建；重建时还是同样几个读不到，就是一直读不到的（没有权限、服务器出错），不再当成一时的。合集列表读不到或者令牌失效时整个失败，不留，下次再建。
 * 建索引在应用的作用域里进行，打开详情页的那一方离开页面也不会打断，下一页接着用。
 */
@Singleton
class CollectionIndex internal constructor(
    private val libraryService: MediaLibraryService,
    scope: CoroutineScope,
    now: () -> Long,
) {

    @Inject
    constructor(libraryService: MediaLibraryService, @ApplicationScope scope: CoroutineScope) :
        this(libraryService, scope, { System.nanoTime() / 1_000_000 })

    // 索引可能很大，只留当前账号的
    private val builds =
        SharedServerRequests<Index>(scope, now, { if (it.complete) CACHE_MS else PARTIAL_CACHE_MS }, maxAccounts = 1)

    /** 上次建索引时没读到的合集。 */
    @Volatile
    private var missedBefore = emptySet<String>()

    /** [complete] 为 false 时有的合集这次没读到。 */
    private class Index(
        val collectionIds: Set<String>,
        val byItem: Map<String, List<CollectionContents>>,
        val complete: Boolean,
    )

    /**
     * 媒体库里的内容变了：动到合集时丢掉索引，下次要用时重建。重建要把合集各读一遍，扫描时又隔一阵就变一次，
     * 所以别的变化（剧多了一集）不丢。合集里的条目变了时，服务器说这个合集也变了。
     *
     * 新加的里面有没有合集，只能从变化在哪个媒体库里看；[libraries] 是现在知道的媒体库，看不出来时当作有。
     */
    suspend fun onLibraryChanged(session: Session, change: ServerChange.LibraryChanged, libraries: List<MediaLibrary>) {
        val typeOf = libraries.associate { it.id to it.type }
        val elsewhere = change.libraryIds.isNotEmpty() &&
            change.libraryIds.all { id -> typeOf[id].let { it != null && it != LibraryType.COLLECTIONS } }
        builds.drop(session) { index ->
            (change.added && !elsewhere) || index?.collectionIds.orEmpty().any { it in change.changedIds }
        }
    }

    /** 包含 [itemId] 的合集，按合集名称排序；不在任何合集里时为空。 */
    suspend fun collectionsContaining(session: Session, itemId: String): ServerResult<List<CollectionContents>> =
        when (val result = builds.get(session) { index(session) }) {
            is ServerResult.Success -> ServerResult.Success(result.value.byItem[itemId].orEmpty())
            is ServerResult.Failure -> result
        }

    /**
     * 同一个合集里排在 [itemId] 后面的那部电影，也就是下一部上映的；没有时为 null。
     * 在几个合集里时先看小的：系列合集比“超级英雄”这种大合集更像是要接着看的。
     */
    suspend fun nextMovie(session: Session, itemId: String): ServerResult<MediaItem?> {
        val collections = when (val result = collectionsContaining(session, itemId)) {
            is ServerResult.Success -> result.value.sortedBy { it.itemIds.size }
            is ServerResult.Failure -> return result
        }
        for (collection in collections) {
            val following = collection.itemIds.dropWhile { it != itemId }.drop(1).take(MAX_LOOKAHEAD)
            if (following.isEmpty()) continue
            when (val result = libraryService.itemsByIds(session, following)) {
                is ServerResult.Success -> result.value.firstOrNull {
                    it.type == MediaType.MOVIE
                }?.let { return ServerResult.Success(it) }
                is ServerResult.Failure -> return result
            }
        }
        return ServerResult.Success(null)
    }

    private suspend fun index(session: Session): ServerResult<Index> {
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
        val missed = mutableSetOf<String>()
        for ((collection, result) in contents) {
            when (result) {
                is ServerResult.Success -> {
                    val entry = CollectionContents(collection, result.value)
                    result.value.distinct().forEach { id -> byItem.getOrPut(id) { mutableListOf() } += entry }
                }
                is ServerResult.Failure -> {
                    if (result.error == ServerError.SESSION_EXPIRED) return result
                    if (result.error.isTemporary) missed += collection.id
                }
            }
        }
        val complete = missedBefore.containsAll(missed)
        missedBefore = missed
        return ServerResult.Success(Index(collections.mapTo(HashSet()) { it.id }, byItem, complete))
    }

    internal companion object {
        const val CACHE_MS = 30 * 60 * 1000L
        const val PARTIAL_CACHE_MS = 2 * 60 * 1000L

        /** 网络库对同一台服务器同时最多发 5 个请求，留两个给正在用的页面，不然按下播放也要排在后面。 */
        const val CONCURRENCY = 3

        /** 合集里也可能放着剧集，往后看这么多个来找下一部电影。 */
        const val MAX_LOOKAHEAD = 20
    }
}
