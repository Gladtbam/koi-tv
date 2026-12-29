package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.AddedItem
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseName
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.FacetCount
import io.github.gladtbam.koi.core.model.FilmPart
import io.github.gladtbam.koi.core.model.FilterOptions
import io.github.gladtbam.koi.core.model.Genre
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.ItemPage
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MissingEpisode
import io.github.gladtbam.koi.core.model.Person
import io.github.gladtbam.koi.core.model.PersonDetail
import io.github.gladtbam.koi.core.model.PlayedFilter
import io.github.gladtbam.koi.core.model.SearchCategory
import io.github.gladtbam.koi.core.model.SearchName
import io.github.gladtbam.koi.core.model.SeriesStatus
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.Studio
import io.github.gladtbam.koi.core.model.UpcomingEpisode
import io.github.gladtbam.koi.core.model.WatchHistoryPage
import io.github.gladtbam.koi.server.common.FACET_PAGE_SIZE
import io.github.gladtbam.koi.server.common.countFacets
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.filterApi
import org.jellyfin.sdk.api.client.extensions.get
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.api.client.extensions.userDataApi
import org.jellyfin.sdk.api.client.extensions.userViewApi
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.LocationType
import org.jellyfin.sdk.model.api.MediaType as JellyfinMediaType
import org.jellyfin.sdk.model.api.MetadataRefreshMode
import org.jellyfin.sdk.model.api.QueryFiltersLegacy
import org.jellyfin.sdk.model.api.SeriesStatus as JellyfinSeriesStatus
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.UpdateUserItemDataDto

@Singleton
internal class JellyfinLibraryService @Inject constructor(private val clients: JellyfinClients) : MediaLibraryService {

    override suspend fun libraries(session: Session): ServerResult<List<MediaLibrary>> = call(session) { api ->
        val views = api.userViewApi.getUserViews(userId = session.userUuid, includeHidden = false).content
        ServerResult.Success(views.items.map { it.toMediaLibrary(session.server.baseUrl) }.distinctBy { it.id })
    }

    override suspend fun resumeItems(session: Session, limit: Int): ServerResult<List<MediaItem>> =
        call(session) { api ->
            val result = api.cards(
                session,
                "/UserItems/Resume",
                ITEMS_CARD_QUERY + mapOf(
                    "limit" to limit,
                    "mediaTypes" to listOf(JellyfinMediaType.VIDEO),
                    "excludeActiveSessions" to false,
                    "enableTotalRecordCount" to false,
                ),
            )
            ServerResult.Success(result.items.toMediaItems(session.server.baseUrl))
        }

    override suspend fun nextUp(session: Session, limit: Int): ServerResult<List<MediaItem>> = call(session) { api ->
        val result = api.cards(
            session,
            "/Shows/NextUp",
            CARD_QUERY + mapOf(
                "limit" to limit,
                "enableTotalRecordCount" to false,
                // 看了一半的集已经在“继续观看”里，这里不重复
                "enableResumable" to false,
                "enableRewatching" to false,
            ),
        )
        ServerResult.Success(result.items.toMediaItems(session.server.baseUrl))
    }

    override suspend fun favorites(session: Session, limit: Int): ServerResult<List<MediaItem>> = call(session) { api ->
        val result = api.cards(
            session,
            "/Items",
            ITEMS_CARD_QUERY + mapOf(
                "recursive" to true,
                "includeItemTypes" to FAVORITE_TYPES,
                "filters" to listOf(ItemFilter.IS_FAVORITE),
                "sortBy" to listOf(ItemSortBy.SORT_NAME),
                "sortOrder" to listOf(SortOrder.ASCENDING),
                "limit" to limit,
                "enableTotalRecordCount" to false,
            ),
        )
        ServerResult.Success(result.items.toMediaItems(session.server.baseUrl))
    }

    override suspend fun suggestions(session: Session, limit: Int): ServerResult<List<MediaItem>> =
        call(session) { api ->
            val result = api.cards(
                session,
                "/Items/Suggestions",
                mapOf(
                    "type" to listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES),
                    "limit" to limit,
                    "enableTotalRecordCount" to false,
                ),
            )
            ServerResult.Success(result.items.toMediaItems(session.server.baseUrl))
        }

    override suspend fun randomBackdrops(
        session: Session,
        limit: Int,
        libraryId: String?,
    ): ServerResult<List<MediaItem>> = call(session) { api ->
        val result = api.cards(
            session,
            "/Items",
            mapOf(
                "parentId" to libraryId?.let(UUID::fromString),
                "recursive" to true,
                "includeItemTypes" to BACKDROP_TYPES,
                "imageTypes" to listOf(ImageType.BACKDROP),
                "sortBy" to listOf(ItemSortBy.RANDOM),
                "limit" to limit,
                "enableUserData" to false,
                "enableImages" to true,
                "enableImageTypes" to listOf(ImageType.BACKDROP, ImageType.LOGO),
                "imageTypeLimit" to 1,
                "enableTotalRecordCount" to false,
            ),
        )
        ServerResult.Success(result.items.toMediaItems(session.server.baseUrl).filter { it.backdrop != null })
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
        details: Boolean,
    ): ServerResult<ItemPage> = callInFolder(session) { api ->
        val result = api.cards(
            session,
            "/Items",
            ITEMS_CARD_QUERY + browseQuery(parentId, kind, sort, filter) +
                mapOf("startIndex" to startIndex, "limit" to limit, "enableTotalRecordCount" to true) +
                if (details) mapOf("fields" to DETAIL_FIELDS) else emptyMap(),
        )
        ServerResult.Success(
            ItemPage(
                items = result.items.map { it.toMediaItem(session.server.baseUrl) },
                totalCount = result.totalRecordCount,
            ),
        )
    }

    override suspend fun browseNames(
        session: Session,
        parentId: String,
        kind: BrowseKind,
        sort: BrowseSort,
        filter: BrowseFilter,
    ): ServerResult<List<BrowseName>> = callInFolder(session) { api ->
        val result = api.cards(
            session,
            "/Items",
            NAMES_QUERY + browseQuery(parentId, kind, sort, filter) + ("fields" to listOf(ItemFields.SORT_NAME)),
        )
        ServerResult.Success(
            result.items.map { BrowseName(it.id.toString(), it.type.toMediaType(), it.name.orEmpty(), it.sortName) },
        )
    }

    override suspend fun filterOptions(
        session: Session,
        parentId: String,
        kind: BrowseKind,
    ): ServerResult<FilterOptions> = coroutineScope {
        val values = async { filterValues(session, parentId, kind).orNull() }
        val studios = async { studios(session, parentId, kind).orNull() }
        when (val genres = genres(session, parentId, kind)) {
            is ServerResult.Failure -> genres
            is ServerResult.Success -> ServerResult.Success(
                FilterOptions(
                    genres = genres.value,
                    years = values.await()?.years.orEmpty().sortedDescending(),
                    tags = values.await()?.tags.orEmpty().sortedWith(String.CASE_INSENSITIVE_ORDER),
                    studios = studios.await().orEmpty(),
                    officialRatings = values.await()?.officialRatings.orEmpty().filter {
                        it.isNotBlank()
                    }.sortedWith(String.CASE_INSENSITIVE_ORDER),
                    supports4k = true,
                    supportsSubtitles = true,
                ),
            )
        }
    }

    private fun <T> ServerResult<T>.orNull(): T? = (this as? ServerResult.Success)?.value

    private suspend fun genres(session: Session, parentId: String, kind: BrowseKind): ServerResult<List<Genre>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            val result = api.cards(
                session,
                "/Genres",
                mapOf(
                    "parentId" to parentId,
                    "includeItemTypes" to kind.itemTypes(),
                    "sortBy" to listOf(ItemSortBy.SORT_NAME),
                    "sortOrder" to listOf(SortOrder.ASCENDING),
                    "enableImages" to false,
                    "enableTotalRecordCount" to false,
                ),
            )
            ServerResult.Success(
                result.items.mapNotNull { genre -> genre.name?.let { Genre(genre.id.toString(), it) } },
            )
        }

    /** 库里出现过的年份、标签和分级。用旧的筛选接口：新的那个要读完整个库的轨道信息，慢得多，又不给年份和分级。 */
    private suspend fun filterValues(
        session: Session,
        parentId: String,
        kind: BrowseKind,
    ): ServerResult<QueryFiltersLegacy> = call(session) { api ->
        val values = api.filterApi.getQueryFiltersLegacy(
            userId = session.userUuid,
            parentId = UUID.fromString(parentId),
            includeItemTypes = kind.itemTypes(),
        ).content
        ServerResult.Success(values)
    }

    private suspend fun studios(session: Session, parentId: String, kind: BrowseKind): ServerResult<List<Studio>> =
        call(session) { api ->
            val result =
                api.cards(
                    session,
                    "/Studios",
                    NAMES_QUERY + mapOf("parentId" to parentId, "includeItemTypes" to kind.itemTypes()),
                )
            ServerResult.Success(
                result.items.mapNotNull { studio -> studio.name?.let { Studio(studio.id.toString(), it) } },
            )
        }

    override suspend fun facetCounts(
        session: Session,
        parentId: String,
        kind: BrowseKind,
    ): ServerResult<List<FacetCount>> = call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
        val query = NAMES_QUERY + mapOf(
            "userId" to session.userId,
            "parentId" to parentId,
            "recursive" to true,
            "includeItemTypes" to kind.itemTypes(),
            "fields" to listOf(ItemFields.GENRES, ItemFields.STUDIOS),
            // 服务器开了“把电影归进合集”时，不然几部电影会合成一个合集，数就少了
            "collapseBoxSetItems" to false,
            "sortBy" to listOf(ItemSortBy.SORT_NAME),
            "limit" to FACET_PAGE_SIZE,
        )
        ServerResult.Success(
            countFacets { start ->
                api.get<FacetedPageDto>("/Items", queryParameters = query + ("startIndex" to start)).content.items
                    .map { it.facets() }
            },
        )
    }

    /** [browse] 和 [browseNames] 共用的查询条件，两者的顺序才一致。 */
    private fun browseQuery(
        parentId: String,
        kind: BrowseKind,
        sort: BrowseSort,
        filter: BrowseFilter,
    ): Map<String, Any?> {
        // 电影、剧集和合集库不管文件夹怎么放，列出库里所有这类条目；按文件夹浏览时只列这一层
        val itemTypes = kind.itemTypes()
        val (sortBy, sortOrder) = sortFields(kind, sort)
        return mapOf(
            "parentId" to parentId.takeIf { kind != BrowseKind.ALL_TITLES },
            "includeItemTypes" to itemTypes,
            "recursive" to (itemTypes != null),
            "filters" to listOfNotNull(
                when (filter.played) {
                    PlayedFilter.ALL -> null
                    PlayedFilter.UNPLAYED -> ItemFilter.IS_UNPLAYED
                    PlayedFilter.PLAYED -> ItemFilter.IS_PLAYED
                },
                ItemFilter.IS_FAVORITE.takeIf { filter.favoritesOnly },
            ).ifEmpty { null },
            "genreIds" to filter.genreIds.toList().ifEmpty { null },
            "years" to filter.year?.takeIf { filter.premiereDates == null }?.let(::listOf),
            "minPremiereDate" to filter.premiereDates?.first,
            "maxPremiereDate" to filter.premiereDates?.second,
            "tags" to filter.tags.toList().ifEmpty { null },
            "studioIds" to filter.studioIds.toList().ifEmpty { null },
            "is4K" to true.takeIf { filter.only4k },
            "seriesStatus" to when (filter.status) {
                null -> null
                SeriesStatus.CONTINUING -> listOf(JellyfinSeriesStatus.CONTINUING)
                SeriesStatus.ENDED -> listOf(JellyfinSeriesStatus.ENDED)
            },
            "officialRatings" to filter.officialRating?.let(::listOf),
            "hasSubtitles" to filter.hasSubtitles,
            "sortBy" to sortBy,
            "sortOrder" to sortOrder,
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
    private fun sortFields(kind: BrowseKind, sort: BrowseSort): Pair<List<ItemSortBy>, List<SortOrder>> = when (sort) {
        BrowseSort.NAME -> listOf(ItemSortBy.SORT_NAME) to listOf(SortOrder.ASCENDING)
        BrowseSort.DATE_ADDED -> {
            // 剧集按最近一次加入新集的时间，追的剧更新了会排到前面
            val added = if (kind == BrowseKind.TV_SHOWS) ItemSortBy.DATE_LAST_CONTENT_ADDED else ItemSortBy.DATE_CREATED
            listOf(added, ItemSortBy.SORT_NAME) to listOf(SortOrder.DESCENDING, SortOrder.ASCENDING)
        }
        BrowseSort.YEAR ->
            listOf(ItemSortBy.PRODUCTION_YEAR, ItemSortBy.SORT_NAME) to listOf(
                SortOrder.DESCENDING,
                SortOrder.ASCENDING,
            )
        BrowseSort.RATING ->
            listOf(ItemSortBy.COMMUNITY_RATING, ItemSortBy.SORT_NAME) to listOf(
                SortOrder.DESCENDING,
                SortOrder.ASCENDING,
            )
        BrowseSort.LAST_PLAYED -> {
            val played = if (kind == BrowseKind.TV_SHOWS) ItemSortBy.SERIES_DATE_PLAYED else ItemSortBy.DATE_PLAYED
            listOf(played, ItemSortBy.SORT_NAME) to listOf(SortOrder.DESCENDING, SortOrder.ASCENDING)
        }
        BrowseSort.RUNTIME ->
            listOf(ItemSortBy.RUNTIME, ItemSortBy.SORT_NAME) to listOf(SortOrder.ASCENDING, SortOrder.ASCENDING)
    }

    override suspend fun upcomingEpisodes(
        session: Session,
        libraryId: String,
        limit: Int,
    ): ServerResult<List<UpcomingEpisode>> = call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
        val result =
            api.cards(session, "/Shows/Upcoming", CARD_QUERY + mapOf("parentId" to libraryId, "limit" to limit))
        ServerResult.Success(
            result.items.mapNotNull { it.toUpcomingEpisode(session.server.baseUrl) }.sortedBy { it.airDate },
        )
    }

    override suspend fun watchHistory(session: Session, startIndex: Int, limit: Int): ServerResult<WatchHistoryPage> =
        call(session) { api ->
            val result = api.cards(
                session,
                "/Items",
                ITEMS_CARD_QUERY + mapOf(
                    "recursive" to true,
                    "includeItemTypes" to listOf(
                        BaseItemKind.MOVIE,
                        BaseItemKind.EPISODE,
                        BaseItemKind.VIDEO,
                        BaseItemKind.MUSIC_VIDEO,
                    ),
                    "sortBy" to listOf(ItemSortBy.DATE_PLAYED),
                    "sortOrder" to listOf(SortOrder.DESCENDING),
                    "startIndex" to startIndex,
                    "limit" to limit,
                    // 服务器设了把电影合并成合集显示时，也要列出电影本身
                    "collapseBoxSetItems" to false,
                    "enableTotalRecordCount" to false,
                ),
            )
            val items = result.items.map { item ->
                item.toMediaItem(session.server.baseUrl) to item.userData?.lastPlayedDate?.atZone(
                    ZoneId.systemDefault(),
                )?.toInstant()
            }
            ServerResult.Success(WatchHistoryPage.of(items, startIndex, limit))
        }

    override suspend fun recentlyAdded(session: Session, limit: Int): ServerResult<List<AddedItem>> =
        call(session) { api ->
            val result = api.cards(
                session,
                "/Items",
                mapOf(
                    "recursive" to true,
                    "includeItemTypes" to listOf(BaseItemKind.MOVIE, BaseItemKind.EPISODE, BaseItemKind.VIDEO),
                    "filters" to listOf(ItemFilter.IS_UNPLAYED),
                    // 服务器按剧集资料补出来、没有文件的不算入库
                    "isMissing" to false,
                    "sortBy" to listOf(ItemSortBy.DATE_CREATED),
                    "sortOrder" to listOf(SortOrder.DESCENDING),
                    "limit" to limit,
                    "fields" to listOf(ItemFields.DATE_CREATED),
                    "enableUserData" to true,
                    "enableImages" to false,
                    "collapseBoxSetItems" to false,
                    "enableTotalRecordCount" to false,
                ),
            )
            ServerResult.Success(
                result.items.filterNot { it.locationType == LocationType.VIRTUAL }.mapNotNull { item ->
                    // SDK 把读不懂的时间当成 LocalDateTime.MIN，换算成毫秒会溢出
                    item.dateCreated?.takeIf { it.year > 0 }?.let {
                        AddedItem(
                            item.toMediaItem(session.server.baseUrl),
                            it.atZone(ZoneId.systemDefault()).toInstant(),
                        )
                    }
                },
            )
        }

    override suspend fun latestItems(
        session: Session,
        library: MediaLibrary,
        limit: Int,
    ): ServerResult<List<MediaItem>> = call(session) { api ->
        val items = api.cardList(
            session,
            "/Items/Latest",
            CARD_QUERY + mapOf("parentId" to library.id, "limit" to limit, "groupItems" to true),
        )
        ServerResult.Success(items.toMediaItems(session.server.baseUrl))
    }

    override suspend fun itemDetail(session: Session, itemId: String): ServerResult<ItemDetail> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            // 单个条目的接口默认返回全部字段，包括版本、音轨和字幕
            val item = api.libraryApi.getItem(itemId = UUID.fromString(itemId), userId = session.userUuid).content
            ServerResult.Success(item.toItemDetail(session.server.baseUrl))
        }

    override suspend fun seasons(session: Session, seriesId: String): ServerResult<List<MediaItem>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            val result =
                api.cards(
                    session,
                    "/Shows/$seriesId/Seasons",
                    CARD_QUERY + mapOf("fields" to listOf(ItemFields.OVERVIEW), "isMissing" to false),
                )
            ServerResult.Success(result.items.toMediaItems(session.server.baseUrl))
        }

    override suspend fun episodes(session: Session, seriesId: String, seasonId: String): ServerResult<List<MediaItem>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            val result = api.cards(
                session,
                "/Shows/$seriesId/Episodes",
                CARD_QUERY + mapOf(
                    "seasonId" to seasonId,
                    "fields" to listOf(ItemFields.OVERVIEW),
                    "isMissing" to false,
                ),
            )
            ServerResult.Success(result.items.toMediaItems(session.server.baseUrl))
        }

    override suspend fun missingEpisodes(session: Session, seriesId: String): ServerResult<List<MissingEpisode>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            // /Shows/{id}/Episodes 只在这个用户自己打开了“显示缺失的单集”时才给。按 locationTypes 查没有文件的不看那个开关，
            // 但只在问某一季时有用，问整部剧时服务器不理会它。整季都没有文件的季也要这样另外查
            val virtual = mapOf("locationTypes" to listOf(LocationType.VIRTUAL), "enableTotalRecordCount" to false)
            val bare = mapOf("enableUserData" to false, "enableImages" to false)
            val seasonIds = coroutineScope {
                val real = async { api.cards(session, "/Shows/$seriesId/Seasons", bare + ("isMissing" to false)) }
                val missing = async {
                    api.cards(
                        session,
                        "/Items",
                        bare + virtual + mapOf(
                            "parentId" to seriesId,
                            "includeItemTypes" to listOf(BaseItemKind.SEASON),
                        ),
                    )
                }
                (real.await().items + missing.await().items).map { it.id }.distinct()
            }
            val parallel = Semaphore(MISSING_PARALLEL)
            val episodes = coroutineScope {
                seasonIds.map { seasonId ->
                    async {
                        parallel.withPermit {
                            api.cards(
                                session,
                                "/Items",
                                ITEMS_CARD_QUERY + virtual + mapOf(
                                    "parentId" to seasonId,
                                    "recursive" to true,
                                    "includeItemTypes" to listOf(BaseItemKind.EPISODE),
                                    "fields" to listOf(ItemFields.OVERVIEW),
                                ),
                            )
                        }
                    }
                }.awaitAll().flatMap { it.items }
            }
            ServerResult.Success(
                episodes
                    .filter { it.locationType == LocationType.VIRTUAL }
                    .map { it.toMissingEpisode(session.server.baseUrl) }
                    .distinctBy { it.item.id },
            )
        }

    override suspend fun nextEpisode(session: Session, seriesId: String, episodeId: String): ServerResult<MediaItem?> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            // 从这一集开始列出整部剧的单集，第二项就是下一集
            val result = api.cards(
                session,
                "/Shows/$seriesId/Episodes",
                CARD_QUERY + mapOf("startItemId" to episodeId, "isMissing" to false, "limit" to 2),
            )
            val current = UUID.fromString(episodeId)
            val next = result.items.dropWhile { it.id != current }.getOrNull(1)
            ServerResult.Success(next?.toMediaItem(session.server.baseUrl))
        }

    override suspend fun previousEpisode(
        session: Session,
        seriesId: String,
        episodeId: String,
    ): ServerResult<MediaItem?> = call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
        // 服务器只能从某一集往后列，往前找要列出整部剧的单集：只要 id，不带图片和观看状态，再单独取前一集
        val all = api.cards(
            session,
            "/Shows/$seriesId/Episodes",
            mapOf("isMissing" to false, "enableImages" to false, "enableUserData" to false),
        )
        val previousId = itemBefore(all.items.map { it.id }, UUID.fromString(episodeId))
            ?: return@call ServerResult.Success(null)
        val result =
            api.cards(
                session,
                "/Items",
                ITEMS_CARD_QUERY + mapOf("ids" to listOf(previousId), "enableTotalRecordCount" to false),
            )
        ServerResult.Success(result.items.firstOrNull()?.toMediaItem(session.server.baseUrl))
    }

    override suspend fun seriesNextUp(session: Session, seriesId: String): ServerResult<MediaItem?> =
        call(session) { api ->
            // Jellyfin 的“接下来”只按看完的集往后推：一集都没看完时总是第一集，
            // 哪怕刚看了一半第 2 季第 11 集。所以先看最近一次看的是哪一集，没看完就接着看它
            val lastPlayed = api.cards(
                session,
                "/Items",
                ITEMS_CARD_QUERY + mapOf(
                    "parentId" to seriesId,
                    "recursive" to true,
                    "includeItemTypes" to listOf(BaseItemKind.EPISODE),
                    "sortBy" to listOf(ItemSortBy.DATE_PLAYED),
                    "sortOrder" to listOf(SortOrder.DESCENDING),
                    "limit" to 1,
                    "enableTotalRecordCount" to false,
                ),
            ).items.firstOrNull()?.toMediaItem(session.server.baseUrl)
            if (lastPlayed?.resumePositionMillis != null) return@call ServerResult.Success(lastPlayed)

            val result = api.cards(
                session,
                "/Shows/NextUp",
                CARD_QUERY + mapOf(
                    "seriesId" to seriesId,
                    "limit" to 1,
                    "enableTotalRecordCount" to false,
                    "enableResumable" to true,
                    "enableRewatching" to false,
                ),
            )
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
        val result = api.cards(
            session,
            "/Items",
            ITEMS_CARD_QUERY + mapOf(
                "searchTerm" to query,
                "includeItemTypes" to itemTypes,
                "recursive" to true,
                "limit" to limit,
                "enableTotalRecordCount" to false,
            ),
        )
        ServerResult.Success(result.items.toMediaItems(session.server.baseUrl))
    }

    override suspend fun searchPeople(session: Session, query: String, limit: Int): ServerResult<List<Person>> =
        call(session) { api ->
            val result = api.cards(
                session,
                "/Persons",
                mapOf(
                    "searchTerm" to query,
                    "limit" to limit,
                    "enableUserData" to false,
                    "enableImages" to true,
                    "enableImageTypes" to listOf(ImageType.PRIMARY),
                    "imageTypeLimit" to 1,
                ),
            )
            ServerResult.Success(result.items.mapNotNull { it.toPerson(session.server.baseUrl) })
        }

    override suspend fun searchNames(session: Session): ServerResult<List<SearchName>> = call(session) { api ->
        val result = api.cards(
            session,
            "/Items",
            NAMES_QUERY + mapOf(
                "includeItemTypes" to SEARCH_NAME_TYPES,
                "recursive" to true,
                "sortBy" to listOf(ItemSortBy.SORT_NAME),
            ),
        )
        ServerResult.Success(
            result.items.mapNotNull { item ->
                item.type.toSearchCategory()?.let { SearchName(item.id.toString(), item.name.orEmpty(), it) }
            },
        )
    }

    override suspend fun itemsByIds(session: Session, ids: List<String>): ServerResult<List<MediaItem>> {
        if (ids.isEmpty()) return ServerResult.Success(emptyList())
        return call(session) { api ->
            val byId = ids.distinct().chunked(MAX_IDS_PER_REQUEST)
                .flatMap {
                    api.cards(
                        session,
                        "/Items",
                        ITEMS_CARD_QUERY + mapOf("ids" to it, "enableTotalRecordCount" to false),
                    ).items
                }
                .associateBy { it.id.toString() }
            ServerResult.Success(ids.distinct().mapNotNull { id -> byId[id]?.toMediaItem(session.server.baseUrl) })
        }
    }

    override suspend fun person(session: Session, personId: String): ServerResult<PersonDetail> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            val item = api.libraryApi.getItem(itemId = UUID.fromString(personId), userId = session.userUuid).content
            ServerResult.Success(item.toPersonDetail(session.server.baseUrl))
        }

    override suspend fun personItems(session: Session, personId: String, limit: Int): ServerResult<List<MediaItem>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            val result = api.cards(
                session,
                "/Items",
                ITEMS_CARD_QUERY + mapOf(
                    "personIds" to listOf(personId),
                    "recursive" to true,
                    "includeItemTypes" to PERSON_ITEM_TYPES,
                    // 年份相同时按首播日期从新到旧，再按名称
                    "sortBy" to listOf(ItemSortBy.PRODUCTION_YEAR, ItemSortBy.PREMIERE_DATE, ItemSortBy.SORT_NAME),
                    "sortOrder" to listOf(SortOrder.DESCENDING, SortOrder.DESCENDING, SortOrder.ASCENDING),
                    "limit" to limit,
                    "enableTotalRecordCount" to false,
                ),
            )
            ServerResult.Success(result.items.toMediaItems(session.server.baseUrl))
        }

    override suspend fun collections(session: Session): ServerResult<List<MediaItem>> = call(session) { api ->
        val result = api.cards(
            session,
            "/Items",
            ITEMS_CARD_QUERY + mapOf(
                "recursive" to true,
                "includeItemTypes" to listOf(BaseItemKind.BOX_SET),
                "sortBy" to listOf(ItemSortBy.SORT_NAME),
                "sortOrder" to listOf(SortOrder.ASCENDING),
                "enableTotalRecordCount" to false,
            ),
        )
        ServerResult.Success(result.items.toMediaItems(session.server.baseUrl))
    }

    override suspend fun collectionItemIds(session: Session, collectionId: String): ServerResult<List<String>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            val result = api.cards(
                session,
                "/Items",
                NAMES_QUERY + mapOf(
                    "parentId" to collectionId,
                    "sortBy" to listOf(ItemSortBy.PRODUCTION_YEAR, ItemSortBy.PREMIERE_DATE, ItemSortBy.SORT_NAME),
                    "sortOrder" to listOf(SortOrder.ASCENDING, SortOrder.ASCENDING, SortOrder.ASCENDING),
                ),
            )
            ServerResult.Success(result.items.map { it.id.toString() })
        }

    override suspend fun similarItems(session: Session, itemId: String, limit: Int): ServerResult<List<MediaItem>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            val result =
                api.cards(
                    session,
                    "/Items/$itemId/Similar",
                    mapOf("limit" to limit, "fields" to listOf(ItemFields.ORIGINAL_TITLE)),
                )
            ServerResult.Success(result.items.toMediaItems(session.server.baseUrl))
        }

    override suspend fun extras(session: Session, itemId: String): ServerResult<List<MediaItem>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            val (trailers, features) = coroutineScope {
                val trailers = async { api.cardList(session, "/Items/$itemId/LocalTrailers") }
                val features = async { api.cardList(session, "/Items/$itemId/SpecialFeatures") }
                trailers.await() to features.await()
            }
            ServerResult.Success((trailers + features).toMediaItems(session.server.baseUrl))
        }

    override suspend fun additionalParts(session: Session, itemId: String): ServerResult<List<FilmPart>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            ServerResult.Success(
                api.cards(session, "/Videos/$itemId/AdditionalParts", emptyMap()).items
                    .map { it.toFilmPart(session.server.baseUrl) },
            )
        }

    override suspend fun deleteItem(session: Session, itemId: String): ServerResult<Unit> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            api.libraryApi.deleteItem(itemId = UUID.fromString(itemId))
            ServerResult.Success(Unit)
        }

    // Jellyfin 没有接口能问会删掉哪些文件
    override suspend fun deletePaths(session: Session, itemId: String): ServerResult<List<String>> =
        ServerResult.Success(emptyList())

    override suspend fun refreshLibraries(session: Session): ServerResult<Unit> = call(session) { api ->
        api.libraryApi.refreshLibrary()
        ServerResult.Success(Unit)
    }

    // 文件夹一类的条目（剧集、季）服务器总是连里面的一起刷新
    override suspend fun refreshMetadata(session: Session, item: MediaItem, replaceAll: Boolean): ServerResult<Unit> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            api.libraryApi.refreshItem(
                itemId = UUID.fromString(item.id),
                metadataRefreshMode = MetadataRefreshMode.FULL_REFRESH,
                imageRefreshMode = MetadataRefreshMode.FULL_REFRESH,
                replaceAllMetadata = replaceAll,
                replaceAllImages = false,
            )
            ServerResult.Success(Unit)
        }

    private suspend fun <T> call(
        session: Session,
        notFound: ServerError = ServerError.UNKNOWN,
        block: suspend (ApiClient) -> ServerResult<T>,
    ): ServerResult<T> = clients.call(session, TAG, notFound, block)

    /**
     * 列一个文件夹、合集里的内容。它不让这个账号看时（[ServerError.NOT_ALLOWED]）当作内容不在了。
     */
    private suspend fun <T> callInFolder(
        session: Session,
        block: suspend (ApiClient) -> ServerResult<T>,
    ): ServerResult<T> {
        val result = call(session, notFound = ServerError.ITEM_NOT_FOUND, block)
        val hidden = (result as? ServerResult.Failure)?.error == ServerError.NOT_ALLOWED
        return if (hidden) ServerResult.Failure(ServerError.ITEM_NOT_FOUND) else result
    }

    private val Session.userUuid: UUID get() = UUID.fromString(userId)

    private companion object {
        const val TAG = "JellyfinLibraryService"

        /** ID 写在地址里，每个三十多个字符，太多了服务器嫌地址太长不认。 */
        const val MAX_IDS_PER_REQUEST = 100

        /** 查缺失的集时同时问几季。 */
        const val MISSING_PARALLEL = 4

        /** 卡片的列表都带上：要观看记录和原名，图片只要卡片用得到的几种，各一张。另外要字段的是单集列表，用不到原名。 */
        val CARD_QUERY = mapOf(
            "enableUserData" to true,
            "enableImageTypes" to listOf(ImageType.PRIMARY, ImageType.THUMB, ImageType.BACKDROP),
            "imageTypeLimit" to 1,
            "fields" to listOf(ItemFields.ORIGINAL_TITLE),
        )

        /** 同上，给 /Items 这几个接口用。 */
        val ITEMS_CARD_QUERY = CARD_QUERY + ("enableImages" to true)

        /** 列表视图比卡片多要的字段，评分不用另外要。 */
        val DETAIL_FIELDS = listOf(ItemFields.ORIGINAL_TITLE, ItemFields.OVERVIEW, ItemFields.RECURSIVE_ITEM_COUNT)

        /** 只要名称或者 ID，不要图片和观看记录。 */
        val NAMES_QUERY = mapOf("enableImages" to false, "enableUserData" to false, "enableTotalRecordCount" to false)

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
