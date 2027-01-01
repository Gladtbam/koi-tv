package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseLibrary
import io.github.gladtbam.koi.core.model.BrowseName
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.FacetCount
import io.github.gladtbam.koi.core.model.FilterOptions
import io.github.gladtbam.koi.core.model.ItemPage
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.PlayedFilter
import io.github.gladtbam.koi.core.model.SeriesStatus
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.UpcomingEpisode
import io.github.gladtbam.koi.server.common.FACET_PAGE_SIZE
import io.github.gladtbam.koi.server.common.countFacets
import java.time.LocalDate
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.get
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SeriesStatus as JellyfinSeriesStatus
import org.jellyfin.sdk.model.api.SortOrder

/** 媒体库页：内容、筛选、分类、播出日历和合集。 */
internal class JellyfinBrowseLibrary(clients: JellyfinClients) :
    JellyfinLibraryPart(clients),
    BrowseLibrary {

    private val filters = JellyfinFilterOptions(clients)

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
    ): ServerResult<FilterOptions> = filters.options(session, parentId, kind)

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
            "parentId" to parentId.takeUnless { kind.wholeServer },
            "includeItemTypes" to itemTypes,
            "recursive" to (itemTypes != null),
            "filters" to listOfNotNull(
                when (filter.played) {
                    PlayedFilter.ALL -> null
                    PlayedFilter.UNPLAYED -> ItemFilter.IS_UNPLAYED
                    PlayedFilter.PLAYED -> ItemFilter.IS_PLAYED
                },
                ItemFilter.IS_FAVORITE.takeIf { filter.favoritesOnly || kind == BrowseKind.FAVORITES },
            ).ifEmpty { null },
            "genreIds" to filter.genreIds.toList().ifEmpty { null },
            "years" to filter.years.ifEmpty { null },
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
            "audioLanguages" to filter.audioLanguages.sorted().ifEmpty { null },
            "sortBy" to sortBy,
            "sortOrder" to sortOrder,
        )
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
        BrowseSort.RUNTIME -> listOf(ItemSortBy.RUNTIME, ItemSortBy.SORT_NAME) to List(2) { SortOrder.ASCENDING }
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

    override suspend fun airedEpisodes(
        session: Session,
        libraryId: String,
        from: LocalDate,
        to: LocalDate,
        limit: Int,
    ): ServerResult<List<UpcomingEpisode>> = call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
        val result = api.cards(
            session,
            "/Items",
            NAMES_QUERY + mapOf(
                "parentId" to libraryId,
                "recursive" to true,
                "includeItemTypes" to listOf(BaseItemKind.EPISODE),
                "isMissing" to false,
                "minPremiereDate" to "${from}T00:00:00Z",
                "maxPremiereDate" to "${to}T23:59:59Z",
                "sortBy" to listOf(ItemSortBy.PREMIERE_DATE),
                "sortOrder" to listOf(SortOrder.DESCENDING),
                "limit" to limit,
            ),
        )
        ServerResult.Success(
            result.items.mapNotNull { it.toUpcomingEpisode(session.server.baseUrl) }.filter { it.available },
        )
    }

    override suspend fun collections(session: Session): ServerResult<List<MediaItem>> = call(session) { api ->
        val result = api.cards(
            session,
            "/Items",
            COLLECTIONS_QUERY + mapOf(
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

    private companion object {
        /** 列表视图比卡片多要的字段，评分不用另外要。 */
        val DETAIL_FIELDS = listOf(ItemFields.ORIGINAL_TITLE, ItemFields.OVERVIEW, ItemFields.RECURSIVE_ITEM_COUNT)
    }
}
