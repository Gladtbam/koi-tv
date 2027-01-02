package io.github.gladtbam.koi.feature.home

import io.github.gladtbam.koi.core.model.AddedItem
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseQuery
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.ItemPage
import io.github.gladtbam.koi.core.model.LibraryType
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.WatchHistoryPage
import io.github.gladtbam.koi.core.testing.unused
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.map

val movies = MediaLibrary(id = "movies", name = "电影", type = LibraryType.MOVIES, image = null)
val shows = MediaLibrary(id = "shows", name = "动画", type = LibraryType.TV_SHOWS, image = null)
val music = MediaLibrary(id = "music", name = "音乐", type = LibraryType.MUSIC, image = null)

fun item(id: String, type: MediaType = MediaType.MOVIE) = MediaItem(id = id, type = type, name = "条目 $id")

class FakeMediaLibraryService : MediaLibraryService by unused() {
    var libraries: ServerResult<List<MediaLibrary>> = ServerResult.Success(listOf(movies, shows))
    var resume: ServerResult<List<MediaItem>> = ServerResult.Success(emptyList())
    var nextUp: ServerResult<List<MediaItem>> = ServerResult.Success(emptyList())
    var favorites: ServerResult<List<MediaItem>> = ServerResult.Success(emptyList())
    val latest = mutableMapOf<String, ServerResult<List<MediaItem>>>()

    /** 请求过“最近添加”的媒体库。 */
    val latestRequested = mutableListOf<String>()

    var suggestions: ServerResult<List<MediaItem>> = ServerResult.Success(emptyList())

    /** 不为空时推荐等它完成才返回，模拟服务器选得慢。 */
    var suggestionsGate: CompletableDeferred<Unit>? = null

    override suspend fun suggestions(session: Session, limit: Int): ServerResult<List<MediaItem>> {
        suggestionsGate?.await()
        return suggestions
    }
    override suspend fun libraries(session: Session) = libraries

    var added: ServerResult<List<AddedItem>> = ServerResult.Success(emptyList())
    override suspend fun recentlyAdded(session: Session, limit: Int) = added

    override suspend fun resumeItems(session: Session, limit: Int) = resume

    /** 问“接下来”时说的，多久以后看过的才列。 */
    var nextUpSince: Instant? = null

    override suspend fun nextUp(session: Session, limit: Int, since: Instant?) = nextUp.also { nextUpSince = since }

    var history: ServerResult<WatchHistoryPage> = ServerResult.Success(WatchHistoryPage(emptyList(), null))
    override suspend fun watchHistory(session: Session, startIndex: Int, limit: Int) = history
    override suspend fun favorites(session: Session, limit: Int): ServerResult<List<MediaItem>> {
        favoritesRequested++
        return favorites
    }

    var favoritesRequested = 0

    override suspend fun setFavorite(session: Session, itemId: String, favorite: Boolean): ServerResult<Unit> =
        error("首页用不到")

    override suspend fun latestItems(
        session: Session,
        library: MediaLibrary,
        limit: Int,
    ): ServerResult<List<MediaItem>> {
        latestRequested += library.id
        return latest[library.id] ?: ServerResult.Success(emptyList())
    }

    override suspend fun browse(
        session: Session,
        query: BrowseQuery,
        startIndex: Int,
        limit: Int,
        details: Boolean,
    ): ServerResult<ItemPage> {
        val parentId = query.parentId
        browsed += Triple(parentId, query.sort, query.filter)
        if (query.reversed) browsedReversed += parentId
        if (query.foldersFirst) browsedFoldersFirst += parentId
        browsedGrouping += query.groupCollections
        browseGates[parentId]?.await()
        return pages[parentId] ?: ServerResult.Failure(ServerError.ITEM_NOT_FOUND)
    }

    /** 自己加的行：每个合集（同类的是空字符串）里的内容，和请求过的。 */
    val pages = mutableMapOf<String, ServerResult<ItemPage>>()
    val browsed = mutableListOf<Triple<String, BrowseSort, BrowseFilter>>()
    val browsedReversed = mutableListOf<String>()
    val browsedFoldersFirst = mutableListOf<String>()
    val browsedGrouping = mutableSetOf<Boolean?>()

    /** 有的话等它完成才返回，模拟服务器读得慢。 */
    val browseGates = mutableMapOf<String, CompletableDeferred<Unit>>()

    override suspend fun seasons(session: Session, seriesId: String): ServerResult<List<MediaItem>> = error("首页用不到")
    override suspend fun nextEpisode(session: Session, seriesId: String, episodeId: String): ServerResult<MediaItem?> =
        error("首页用不到")

    override suspend fun seriesNextUp(session: Session, seriesId: String): ServerResult<MediaItem?> = error("首页用不到")

    override suspend fun itemsByIds(session: Session, ids: List<String>): ServerResult<List<MediaItem>> =
        ServerResult.Success(ids.map { item(it) })
}
