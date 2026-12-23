package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseName
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.FilterOptions
import io.github.gladtbam.koi.core.model.Genre
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.ItemPage
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.PersonDetail
import io.github.gladtbam.koi.core.model.PlayedFilter
import io.github.gladtbam.koi.core.model.SearchCategory
import io.github.gladtbam.koi.core.model.SearchName
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.Studio
import io.github.gladtbam.koi.core.model.UpcomingEpisode
import io.github.gladtbam.koi.core.model.WatchHistoryPage
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.filterApi
import org.jellyfin.sdk.api.client.extensions.genreApi
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.api.client.extensions.showApi
import org.jellyfin.sdk.api.client.extensions.studioApi
import org.jellyfin.sdk.api.client.extensions.suggestionApi
import org.jellyfin.sdk.api.client.extensions.userApi
import org.jellyfin.sdk.api.client.extensions.userDataApi
import org.jellyfin.sdk.api.client.extensions.userViewApi
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.MediaType as JellyfinMediaType
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.UpdateUserItemDataDto

@Singleton
internal class JellyfinLibraryService @Inject constructor(
    private val clients: JellyfinClients,
) : MediaLibraryService {

    override suspend fun libraries(session: Session): ServerResult<List<MediaLibrary>> = call(session) { api ->
        val views = api.userViewApi.getUserViews(userId = session.userUuid, includeHidden = false).content
        ServerResult.Success(views.items.map { it.toMediaLibrary(session.server.baseUrl) })
    }

    override suspend fun resumeItems(session: Session, limit: Int): ServerResult<List<MediaItem>> =
        call(session) { api ->
            val result = api.libraryApi.getResumeItems(
                userId = session.userUuid,
                limit = limit,
                mediaTypes = listOf(JellyfinMediaType.VIDEO),
                enableUserData = true,
                enableImageTypes = CARD_IMAGE_TYPES,
                imageTypeLimit = 1,
                enableTotalRecordCount = false,
            ).content
            ServerResult.Success(result.items.map { it.toMediaItem(session.server.baseUrl) })
        }

    override suspend fun nextUp(session: Session, limit: Int): ServerResult<List<MediaItem>> = call(session) { api ->
        val result = api.showApi.getNextUp(
            userId = session.userUuid,
            limit = limit,
            enableUserData = true,
            enableImageTypes = CARD_IMAGE_TYPES,
            imageTypeLimit = 1,
            enableTotalRecordCount = false,
            // 看了一半的集已经在“继续观看”里，这里不重复
            enableResumable = false,
            enableRewatching = false,
        ).content
        ServerResult.Success(result.items.map { it.toMediaItem(session.server.baseUrl) })
    }

    override suspend fun favorites(session: Session, limit: Int): ServerResult<List<MediaItem>> = call(session) { api ->
        val result = api.libraryApi.getItems(
            userId = session.userUuid,
            recursive = true,
            includeItemTypes = FAVORITE_TYPES,
            filters = listOf(ItemFilter.IS_FAVORITE),
            sortBy = listOf(ItemSortBy.SORT_NAME),
            sortOrder = listOf(SortOrder.ASCENDING),
            limit = limit,
            enableUserData = true,
            enableImageTypes = CARD_IMAGE_TYPES,
            imageTypeLimit = 1,
            enableTotalRecordCount = false,
        ).content
        ServerResult.Success(result.items.map { it.toMediaItem(session.server.baseUrl) })
    }

    override suspend fun suggestions(session: Session, limit: Int): ServerResult<List<MediaItem>> = call(session) { api ->
        val result = api.suggestionApi.getSuggestions(
            userId = session.userUuid,
            type = listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES),
            limit = limit,
        ).content
        ServerResult.Success(result.items.map { it.toMediaItem(session.server.baseUrl) })
    }

    override suspend fun randomBackdrops(session: Session, limit: Int): ServerResult<List<MediaItem>> = call(session) { api ->
        val result = api.libraryApi.getItems(
            userId = session.userUuid,
            recursive = true,
            includeItemTypes = BACKDROP_TYPES,
            imageTypes = listOf(ImageType.BACKDROP),
            sortBy = listOf(ItemSortBy.RANDOM),
            limit = limit,
            enableUserData = false,
            enableImageTypes = listOf(ImageType.BACKDROP, ImageType.LOGO),
            imageTypeLimit = 1,
            enableTotalRecordCount = false,
        ).content
        ServerResult.Success(
            result.items.map { it.toMediaItem(session.server.baseUrl) }.filter { it.backdrop != null },
        )
    }

    override suspend fun setFavorite(session: Session, itemId: String, favorite: Boolean): ServerResult<Unit> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            val id = UUID.fromString(itemId)
            if (favorite) {
                api.userDataApi.markFavoriteItem(itemId = id, userId = session.userUuid)
            } else {
                api.userDataApi.unmarkFavoriteItem(itemId = id, userId = session.userUuid)
            }
            ServerResult.Success(Unit)
        }

    override suspend fun setPlayed(session: Session, itemId: String, played: Boolean): ServerResult<Unit> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            val id = UUID.fromString(itemId)
            if (played) {
                api.userDataApi.markPlayedItem(itemId = id, userId = session.userUuid)
            } else {
                api.userDataApi.markUnplayedItem(itemId = id, userId = session.userUuid)
            }
            ServerResult.Success(Unit)
        }

    // Jellyfin 按有没有播放进度列“继续观看”，没有单独隐藏的接口。只清进度，看过的标记不动
    override suspend fun removeFromResume(session: Session, itemId: String): ServerResult<Unit> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            api.userDataApi.updateItemUserData(
                itemId = UUID.fromString(itemId),
                userId = session.userUuid,
                data = UpdateUserItemDataDto(playbackPositionTicks = 0),
            )
            ServerResult.Success(Unit)
        }

    override suspend fun browse(
        session: Session,
        parentId: String,
        kind: BrowseKind,
        sort: BrowseSort,
        filter: BrowseFilter,
        startIndex: Int,
        limit: Int,
    ): ServerResult<ItemPage> = callInFolder(session) { api ->
        val query = browseQuery(kind, sort, filter)
        val result = api.libraryApi.getItems(
            userId = session.userUuid,
            parentId = parentId.takeIf { kind != BrowseKind.ALL_TITLES }?.let(UUID::fromString),
            recursive = query.recursive,
            includeItemTypes = query.itemTypes,
            filters = query.filters,
            genreIds = query.genreIds,
            years = query.years,
            tags = query.tags,
            studioIds = query.studioIds,
            is4k = query.is4k,
            sortBy = query.sortBy,
            sortOrder = query.sortOrder,
            startIndex = startIndex,
            limit = limit,
            enableUserData = true,
            enableImageTypes = CARD_IMAGE_TYPES,
            imageTypeLimit = 1,
            enableTotalRecordCount = true,
        ).content
        ServerResult.Success(
            ItemPage(items = result.items.map { it.toMediaItem(session.server.baseUrl) }, totalCount = result.totalRecordCount),
        )
    }

    override suspend fun browseNames(
        session: Session,
        parentId: String,
        kind: BrowseKind,
        sort: BrowseSort,
        filter: BrowseFilter,
    ): ServerResult<List<BrowseName>> = callInFolder(session) { api ->
        val query = browseQuery(kind, sort, filter)
        val result = api.libraryApi.getItems(
            userId = session.userUuid,
            parentId = parentId.takeIf { kind != BrowseKind.ALL_TITLES }?.let(UUID::fromString),
            recursive = query.recursive,
            includeItemTypes = query.itemTypes,
            filters = query.filters,
            genreIds = query.genreIds,
            years = query.years,
            tags = query.tags,
            studioIds = query.studioIds,
            is4k = query.is4k,
            sortBy = query.sortBy,
            sortOrder = query.sortOrder,
            fields = listOf(ItemFields.SORT_NAME),
            enableImages = false,
            enableUserData = false,
            enableTotalRecordCount = false,
        ).content
        ServerResult.Success(
            result.items.map { BrowseName(it.id.toString(), it.type.toMediaType(), it.name.orEmpty(), it.sortName) },
        )
    }

    override suspend fun filterOptions(session: Session, parentId: String, kind: BrowseKind): ServerResult<FilterOptions> =
        coroutineScope {
            val filters = async { yearsAndTags(session, parentId, kind).orNull() }
            val studios = async { studios(session, parentId, kind).orNull() }
            when (val genres = genres(session, parentId, kind)) {
                is ServerResult.Failure -> genres
                is ServerResult.Success -> ServerResult.Success(
                    FilterOptions(
                        genres = genres.value,
                        years = filters.await()?.first.orEmpty().sortedDescending(),
                        tags = filters.await()?.second.orEmpty().sortedWith(String.CASE_INSENSITIVE_ORDER),
                        studios = studios.await().orEmpty(),
                        supports4k = true,
                    ),
                )
            }
        }

    private fun <T> ServerResult<T>.orNull(): T? = (this as? ServerResult.Success)?.value

    private suspend fun genres(session: Session, parentId: String, kind: BrowseKind): ServerResult<List<Genre>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            val result = api.genreApi.getGenres(
                userId = session.userUuid,
                parentId = UUID.fromString(parentId),
                includeItemTypes = kind.itemTypes(),
                sortBy = listOf(ItemSortBy.SORT_NAME),
                sortOrder = listOf(SortOrder.ASCENDING),
                enableImages = false,
                enableTotalRecordCount = false,
            ).content
            ServerResult.Success(result.items.mapNotNull { genre -> genre.name?.let { Genre(genre.id.toString(), it) } })
        }

    /** 旧的筛选接口：新的那个要读完整个库的轨道信息，慢得多，又不给年份。 */
    private suspend fun yearsAndTags(session: Session, parentId: String, kind: BrowseKind): ServerResult<Pair<List<Int>, List<String>>> =
        call(session) { api ->
            val filters = api.filterApi.getQueryFiltersLegacy(
                userId = session.userUuid,
                parentId = UUID.fromString(parentId),
                includeItemTypes = kind.itemTypes(),
            ).content
            ServerResult.Success(filters.years.orEmpty() to filters.tags.orEmpty())
        }

    private suspend fun studios(session: Session, parentId: String, kind: BrowseKind): ServerResult<List<Studio>> =
        call(session) { api ->
            val result = api.studioApi.getStudios(
                userId = session.userUuid,
                parentId = UUID.fromString(parentId),
                includeItemTypes = kind.itemTypes(),
                enableUserData = false,
                enableImages = false,
                enableTotalRecordCount = false,
            ).content
            ServerResult.Success(result.items.mapNotNull { studio -> studio.name?.let { Studio(studio.id.toString(), it) } })
        }

    /** [browse] 和 [browseNames] 共用的查询条件，两者的顺序才一致。 */
    private class BrowseQuery(
        val itemTypes: List<BaseItemKind>?,
        val recursive: Boolean,
        val filters: List<ItemFilter>?,
        val genreIds: List<UUID>?,
        val years: List<Int>?,
        val tags: List<String>?,
        val studioIds: List<UUID>?,
        val is4k: Boolean?,
        val sortBy: List<ItemSortBy>,
        val sortOrder: List<SortOrder>,
    )

    private fun browseQuery(kind: BrowseKind, sort: BrowseSort, filter: BrowseFilter): BrowseQuery {
        // 电影、剧集和合集库不管文件夹怎么放，列出库里所有这类条目；按文件夹浏览时只列这一层
        val itemTypes = kind.itemTypes()
        val (sortBy, sortOrder) = sortFields(kind, sort)
        return BrowseQuery(
            itemTypes = itemTypes,
            recursive = itemTypes != null,
            filters = listOfNotNull(
                when (filter.played) {
                    PlayedFilter.ALL -> null
                    PlayedFilter.UNPLAYED -> ItemFilter.IS_UNPLAYED
                    PlayedFilter.PLAYED -> ItemFilter.IS_PLAYED
                },
                ItemFilter.IS_FAVORITE.takeIf { filter.favoritesOnly },
            ).ifEmpty { null },
            genreIds = filter.genreId?.let { listOf(UUID.fromString(it)) },
            years = filter.year?.let(::listOf),
            tags = filter.tag?.let(::listOf),
            studioIds = filter.studioId?.let { listOf(UUID.fromString(it)) },
            is4k = true.takeIf { filter.only4k },
            sortBy = sortBy,
            sortOrder = sortOrder,
        )
    }

    private fun BrowseKind.itemTypes(): List<BaseItemKind>? = when (this) {
        BrowseKind.MOVIES -> listOf(BaseItemKind.MOVIE)
        BrowseKind.TV_SHOWS -> listOf(BaseItemKind.SERIES)
        BrowseKind.COLLECTIONS -> listOf(BaseItemKind.BOX_SET)
        BrowseKind.ALL_TITLES -> listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES)
        BrowseKind.FOLDER -> null
    }

    /** 排序字段和各自的方向。一样时再按名称排，翻页时顺序才稳定。 */
    private fun sortFields(kind: BrowseKind, sort: BrowseSort): Pair<List<ItemSortBy>, List<SortOrder>> =
        when (sort) {
            BrowseSort.NAME -> listOf(ItemSortBy.SORT_NAME) to listOf(SortOrder.ASCENDING)
            BrowseSort.DATE_ADDED -> {
                // 剧集按最近一次加入新集的时间，追的剧更新了会排到前面
                val added = if (kind == BrowseKind.TV_SHOWS) ItemSortBy.DATE_LAST_CONTENT_ADDED else ItemSortBy.DATE_CREATED
                listOf(added, ItemSortBy.SORT_NAME) to listOf(SortOrder.DESCENDING, SortOrder.ASCENDING)
            }
            BrowseSort.YEAR ->
                listOf(ItemSortBy.PRODUCTION_YEAR, ItemSortBy.SORT_NAME) to listOf(SortOrder.DESCENDING, SortOrder.ASCENDING)
            BrowseSort.RATING ->
                listOf(ItemSortBy.COMMUNITY_RATING, ItemSortBy.SORT_NAME) to listOf(SortOrder.DESCENDING, SortOrder.ASCENDING)
            BrowseSort.LAST_PLAYED -> {
                val played = if (kind == BrowseKind.TV_SHOWS) ItemSortBy.SERIES_DATE_PLAYED else ItemSortBy.DATE_PLAYED
                listOf(played, ItemSortBy.SORT_NAME) to listOf(SortOrder.DESCENDING, SortOrder.ASCENDING)
            }
        }

    override suspend fun upcomingEpisodes(
        session: Session,
        libraryId: String,
        limit: Int,
    ): ServerResult<List<UpcomingEpisode>> = call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
        val result = api.showApi.getUpcomingEpisodes(
            userId = session.userUuid,
            parentId = UUID.fromString(libraryId),
            limit = limit,
            enableUserData = true,
            enableImageTypes = CARD_IMAGE_TYPES,
            imageTypeLimit = 1,
        ).content
        ServerResult.Success(result.items.mapNotNull { it.toUpcomingEpisode(session.server.baseUrl) }.sortedBy { it.airDate })
    }

    override suspend fun watchHistory(session: Session, startIndex: Int, limit: Int): ServerResult<WatchHistoryPage> = call(session) { api ->
        val result = api.libraryApi.getItems(
            userId = session.userUuid,
            recursive = true,
            includeItemTypes = listOf(BaseItemKind.MOVIE, BaseItemKind.EPISODE, BaseItemKind.VIDEO, BaseItemKind.MUSIC_VIDEO),
            sortBy = listOf(ItemSortBy.DATE_PLAYED),
            sortOrder = listOf(SortOrder.DESCENDING),
            startIndex = startIndex,
            limit = limit,
            enableUserData = true,
            enableImageTypes = CARD_IMAGE_TYPES,
            imageTypeLimit = 1,
            // 服务器设了把电影合并成合集显示时，也要列出电影本身
            collapseBoxSetItems = false,
            enableTotalRecordCount = false,
        ).content
        val items = result.items.map { item ->
            item.toMediaItem(session.server.baseUrl) to item.userData?.lastPlayedDate?.atZone(ZoneId.systemDefault())?.toInstant()
        }
        ServerResult.Success(WatchHistoryPage.of(items, startIndex, limit))
    }

    override suspend fun latestItems(
        session: Session,
        library: MediaLibrary,
        limit: Int,
    ): ServerResult<List<MediaItem>> = call(session) { api ->
        val items = api.libraryApi.getLatestMedia(
            userId = session.userUuid,
            parentId = UUID.fromString(library.id),
            limit = limit,
            enableUserData = true,
            enableImageTypes = CARD_IMAGE_TYPES,
            imageTypeLimit = 1,
            groupItems = true,
        ).content
        ServerResult.Success(items.map { it.toMediaItem(session.server.baseUrl) })
    }

    override suspend fun itemDetail(session: Session, itemId: String): ServerResult<ItemDetail> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            // 单个条目的接口默认返回全部字段，包括版本、音轨和字幕
            val item = api.libraryApi.getItem(itemId = UUID.fromString(itemId), userId = session.userUuid).content
            ServerResult.Success(item.toItemDetail(session.server.baseUrl))
        }

    override suspend fun seasons(session: Session, seriesId: String): ServerResult<List<MediaItem>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            val result = api.showApi.getSeasons(
                seriesId = UUID.fromString(seriesId),
                userId = session.userUuid,
                isMissing = false,
                enableUserData = true,
                enableImageTypes = CARD_IMAGE_TYPES,
                imageTypeLimit = 1,
            ).content
            ServerResult.Success(result.items.map { it.toMediaItem(session.server.baseUrl) })
        }

    override suspend fun episodes(session: Session, seriesId: String, seasonId: String): ServerResult<List<MediaItem>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            val result = api.showApi.getEpisodes(
                seriesId = UUID.fromString(seriesId),
                userId = session.userUuid,
                seasonId = UUID.fromString(seasonId),
                fields = listOf(ItemFields.OVERVIEW),
                isMissing = false,
                enableUserData = true,
                enableImageTypes = CARD_IMAGE_TYPES,
                imageTypeLimit = 1,
            ).content
            ServerResult.Success(result.items.map { it.toMediaItem(session.server.baseUrl) })
        }

    override suspend fun nextEpisode(session: Session, seriesId: String, episodeId: String): ServerResult<MediaItem?> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            val current = UUID.fromString(episodeId)
            // 从这一集开始列出整部剧的单集，第二项就是下一集
            val result = api.showApi.getEpisodes(
                seriesId = UUID.fromString(seriesId),
                userId = session.userUuid,
                startItemId = current,
                isMissing = false,
                limit = 2,
                enableUserData = true,
                enableImageTypes = CARD_IMAGE_TYPES,
                imageTypeLimit = 1,
            ).content
            val next = result.items.dropWhile { it.id != current }.getOrNull(1)
            ServerResult.Success(next?.toMediaItem(session.server.baseUrl))
        }

    override suspend fun previousEpisode(session: Session, seriesId: String, episodeId: String): ServerResult<MediaItem?> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            val current = UUID.fromString(episodeId)
            // 服务器只能从某一集往后列，往前找要列出整部剧的单集：只要 id，不带图片和观看状态，再单独取前一集
            val all = api.showApi.getEpisodes(
                seriesId = UUID.fromString(seriesId),
                userId = session.userUuid,
                isMissing = false,
                enableImages = false,
                enableUserData = false,
            ).content
            val previousId = itemBefore(all.items.map { it.id }, current)
                ?: return@call ServerResult.Success(null)
            val result = api.libraryApi.getItems(
                userId = session.userUuid,
                ids = listOf(previousId),
                enableUserData = true,
                enableImageTypes = CARD_IMAGE_TYPES,
                imageTypeLimit = 1,
                enableTotalRecordCount = false,
            ).content
            ServerResult.Success(result.items.firstOrNull()?.toMediaItem(session.server.baseUrl))
        }

    override suspend fun seriesNextUp(session: Session, seriesId: String): ServerResult<MediaItem?> =
        call(session) { api ->
            // Jellyfin 的“接下来”只按看完的集往后推：一集都没看完时总是第一集，
            // 哪怕刚看了一半第 2 季第 11 集。所以先看最近一次看的是哪一集，没看完就接着看它
            val lastPlayed = api.libraryApi.getItems(
                userId = session.userUuid,
                parentId = UUID.fromString(seriesId),
                recursive = true,
                includeItemTypes = listOf(BaseItemKind.EPISODE),
                sortBy = listOf(ItemSortBy.DATE_PLAYED),
                sortOrder = listOf(SortOrder.DESCENDING),
                limit = 1,
                enableUserData = true,
                enableImageTypes = CARD_IMAGE_TYPES,
                imageTypeLimit = 1,
                enableTotalRecordCount = false,
            ).content.items.firstOrNull()?.toMediaItem(session.server.baseUrl)
            if (lastPlayed?.resumePositionMillis != null) return@call ServerResult.Success(lastPlayed)

            val result = api.showApi.getNextUp(
                userId = session.userUuid,
                seriesId = UUID.fromString(seriesId),
                limit = 1,
                enableUserData = true,
                enableImageTypes = CARD_IMAGE_TYPES,
                imageTypeLimit = 1,
                enableTotalRecordCount = false,
                enableResumable = true,
                enableRewatching = false,
            ).content
            ServerResult.Success(result.items.firstOrNull()?.toMediaItem(session.server.baseUrl))
        }

    override suspend fun search(
        session: Session,
        query: String,
        category: SearchCategory,
        limit: Int,
    ): ServerResult<List<MediaItem>> = call(session) { api ->
        val itemTypes = when (category) {
            SearchCategory.MOVIES -> listOf(BaseItemKind.MOVIE)
            SearchCategory.SERIES -> listOf(BaseItemKind.SERIES)
            SearchCategory.EPISODES -> listOf(BaseItemKind.EPISODE)
            SearchCategory.VIDEOS -> listOf(BaseItemKind.VIDEO, BaseItemKind.MUSIC_VIDEO)
            SearchCategory.COLLECTIONS -> listOf(BaseItemKind.BOX_SET)
        }
        // 不指定排序：带搜索词时服务器按匹配程度排，完全匹配的在前
        val result = api.libraryApi.getItems(
            userId = session.userUuid,
            searchTerm = query,
            includeItemTypes = itemTypes,
            recursive = true,
            limit = limit,
            enableUserData = true,
            enableImageTypes = CARD_IMAGE_TYPES,
            imageTypeLimit = 1,
            enableTotalRecordCount = false,
        ).content
        ServerResult.Success(result.items.map { it.toMediaItem(session.server.baseUrl) })
    }

    override suspend fun searchNames(session: Session): ServerResult<List<SearchName>> = call(session) { api ->
        val result = api.libraryApi.getItems(
            userId = session.userUuid,
            includeItemTypes = SEARCH_NAME_TYPES,
            recursive = true,
            sortBy = listOf(ItemSortBy.SORT_NAME),
            enableImages = false,
            enableUserData = false,
            enableTotalRecordCount = false,
        ).content
        ServerResult.Success(
            result.items.mapNotNull { item ->
                item.type.toSearchCategory()?.let { SearchName(item.id.toString(), item.name.orEmpty(), it) }
            },
        )
    }

    override suspend fun itemsByIds(session: Session, ids: List<String>): ServerResult<List<MediaItem>> {
        if (ids.isEmpty()) return ServerResult.Success(emptyList())
        return call(session) { api ->
            val result = api.libraryApi.getItems(
                userId = session.userUuid,
                ids = ids.map(UUID::fromString),
                enableUserData = true,
                enableImageTypes = CARD_IMAGE_TYPES,
                imageTypeLimit = 1,
                enableTotalRecordCount = false,
            ).content
            val byId = result.items.associateBy { it.id.toString() }
            ServerResult.Success(ids.mapNotNull { id -> byId[id]?.toMediaItem(session.server.baseUrl) })
        }
    }

    override suspend fun person(session: Session, personId: String): ServerResult<PersonDetail> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            val item = api.libraryApi.getItem(itemId = UUID.fromString(personId), userId = session.userUuid).content
            ServerResult.Success(item.toPersonDetail(session.server.baseUrl))
        }

    override suspend fun personItems(session: Session, personId: String, limit: Int): ServerResult<List<MediaItem>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            val result = api.libraryApi.getItems(
                userId = session.userUuid,
                personIds = listOf(UUID.fromString(personId)),
                recursive = true,
                includeItemTypes = PERSON_ITEM_TYPES,
                // 年份相同时按首播日期从新到旧，再按名称
                sortBy = listOf(ItemSortBy.PRODUCTION_YEAR, ItemSortBy.PREMIERE_DATE, ItemSortBy.SORT_NAME),
                sortOrder = listOf(SortOrder.DESCENDING, SortOrder.DESCENDING, SortOrder.ASCENDING),
                limit = limit,
                enableUserData = true,
                enableImageTypes = CARD_IMAGE_TYPES,
                imageTypeLimit = 1,
                enableTotalRecordCount = false,
            ).content
            ServerResult.Success(result.items.map { it.toMediaItem(session.server.baseUrl) })
        }

    override suspend fun collections(session: Session): ServerResult<List<MediaItem>> = call(session) { api ->
        val result = api.libraryApi.getItems(
            userId = session.userUuid,
            recursive = true,
            includeItemTypes = listOf(BaseItemKind.BOX_SET),
            sortBy = listOf(ItemSortBy.SORT_NAME),
            sortOrder = listOf(SortOrder.ASCENDING),
            enableUserData = true,
            enableImageTypes = CARD_IMAGE_TYPES,
            imageTypeLimit = 1,
            enableTotalRecordCount = false,
        ).content
        ServerResult.Success(result.items.map { it.toMediaItem(session.server.baseUrl) })
    }

    override suspend fun collectionItemIds(session: Session, collectionId: String): ServerResult<List<String>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            val result = api.libraryApi.getItems(
                userId = session.userUuid,
                parentId = UUID.fromString(collectionId),
                sortBy = listOf(ItemSortBy.PRODUCTION_YEAR, ItemSortBy.PREMIERE_DATE, ItemSortBy.SORT_NAME),
                sortOrder = listOf(SortOrder.ASCENDING, SortOrder.ASCENDING, SortOrder.ASCENDING),
                enableImages = false,
                enableUserData = false,
                enableTotalRecordCount = false,
            ).content
            ServerResult.Success(result.items.map { it.id.toString() })
        }

    override suspend fun similarItems(session: Session, itemId: String, limit: Int): ServerResult<List<MediaItem>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            val result = api.libraryApi.getSimilarItems(
                itemId = UUID.fromString(itemId),
                userId = session.userUuid,
                limit = limit,
            ).content
            ServerResult.Success(result.items.map { it.toMediaItem(session.server.baseUrl) })
        }

    override suspend fun extras(session: Session, itemId: String): ServerResult<List<MediaItem>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            val id = UUID.fromString(itemId)
            val (trailers, features) = coroutineScope {
                val trailers = async { api.libraryApi.getLocalTrailers(itemId = id, userId = session.userUuid).content }
                val features = async { api.libraryApi.getSpecialFeatures(itemId = id, userId = session.userUuid).content }
                trailers.await() to features.await()
            }
            ServerResult.Success((trailers + features).map { it.toMediaItem(session.server.baseUrl) })
        }

    private suspend fun <T> call(
        session: Session,
        notFound: ServerError = ServerError.UNKNOWN,
        block: suspend (ApiClient) -> ServerResult<T>,
    ): ServerResult<T> = clients.call(session, TAG, notFound, block)

    /**
     * 列一个文件夹、合集里的内容。它不让这个账号看时，Jellyfin 回的也是 401，和令牌失效分不出来：
     * 再问一次当前用户，问得到就不是令牌的问题，当作内容不在了。
     */
    private suspend fun <T> callInFolder(session: Session, block: suspend (ApiClient) -> ServerResult<T>): ServerResult<T> {
        val result = call(session, notFound = ServerError.ITEM_NOT_FOUND, block)
        if ((result as? ServerResult.Failure)?.error != ServerError.SESSION_EXPIRED) return result
        val signedIn = call(session) { api -> ServerResult.Success(api.userApi.getCurrentUser().content) } is ServerResult.Success
        return if (signedIn) ServerResult.Failure(ServerError.ITEM_NOT_FOUND) else result
    }

    private val Session.userUuid: UUID get() = UUID.fromString(userId)

    private companion object {
        const val TAG = "JellyfinLibraryService"

        /** 卡片用得到的图片类型，其他类型的图片标签不用下载。 */
        val CARD_IMAGE_TYPES = listOf(ImageType.PRIMARY, ImageType.THUMB, ImageType.BACKDROP)

        /** 屏保轮流显示的类型。 */
        val BACKDROP_TYPES = listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES)

        /** 首页“收藏”一行列出的类型。 */
        val FAVORITE_TYPES = listOf(
            BaseItemKind.MOVIE,
            BaseItemKind.SERIES,
            BaseItemKind.EPISODE,
            BaseItemKind.VIDEO,
            BaseItemKind.MUSIC_VIDEO,
            BaseItemKind.BOX_SET,
        )

        /** 人物页列出的作品类型。 */
        val PERSON_ITEM_TYPES = listOf(
            BaseItemKind.MOVIE,
            BaseItemKind.SERIES,
            BaseItemKind.EPISODE,
            BaseItemKind.VIDEO,
            BaseItemKind.MUSIC_VIDEO,
        )

        /** 拼音首字母搜索的名称表里的类型，和 [search] 里除单集外的分类对应。 */
        val SEARCH_NAME_TYPES = listOf(
            BaseItemKind.MOVIE,
            BaseItemKind.SERIES,
            BaseItemKind.VIDEO,
            BaseItemKind.MUSIC_VIDEO,
            BaseItemKind.BOX_SET,
        )
    }
}
