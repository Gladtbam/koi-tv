package io.github.gladtbam.koi.server.emby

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
import io.github.gladtbam.koi.server.common.urlEncode
import java.time.LocalDate

/** 媒体库页：内容、筛选、分类、播出日历和合集。 */
internal class EmbyBrowseLibrary(http: EmbyHttp) :
    EmbyLibraryPart(http),
    BrowseLibrary {

    private val filters = EmbyFilterOptions(http)

    override suspend fun browse(
        session: Session,
        parentId: String,
        kind: BrowseKind,
        sort: BrowseSort,
        filter: BrowseFilter,
        startIndex: Int,
        limit: Int,
        details: Boolean,
        reversed: Boolean,
        foldersFirst: Boolean,
    ): ServerResult<ItemPage> = call(session, notFound = ServerError.ITEM_NOT_FOUND) {
        val result = items(
            session,
            "/Users/${urlEncode(session.userId)}/Items",
            CARD_QUERY + browseQuery(parentId, kind, filter, sortFields(kind, sort, reversed, foldersFirst)) + mapOf(
                "StartIndex" to startIndex,
                "Limit" to limit,
                "Fields" to if (details) "$WORK_FIELDS,Overview" else WORK_FIELDS,
            ),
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
        reversed: Boolean,
        foldersFirst: Boolean,
    ): ServerResult<List<BrowseName>> = call(session, notFound = ServerError.ITEM_NOT_FOUND) {
        val result = items(
            session,
            "/Users/${urlEncode(session.userId)}/Items",
            browseQuery(parentId, kind, filter, sortFields(kind, sort, reversed, foldersFirst)) + mapOf(
                "Fields" to "SortName",
                "EnableImages" to false,
                "EnableUserData" to false,
                "EnableTotalRecordCount" to false,
            ),
        )
        ServerResult.Success(
            result.items.map { BrowseName(it.id, it.type.toMediaType(), it.name.orEmpty(), it.sortName) },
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
    ): ServerResult<List<FacetCount>> = call(session, notFound = ServerError.ITEM_NOT_FOUND) {
        val query = mapOf(
            "ParentId" to parentId,
            "Recursive" to true,
            "IncludeItemTypes" to kind.itemTypes(),
            "Fields" to "Genres,Studios",
            "SortBy" to "SortName",
            "EnableImages" to false,
            "EnableUserData" to false,
            "EnableTotalRecordCount" to false,
            "Limit" to FACET_PAGE_SIZE,
        )
        val path = "/Users/${urlEncode(session.userId)}/Items"
        ServerResult.Success(
            countFacets { start ->
                val body =
                    http.get(session.server.baseUrl, path, session.accessToken, query + ("StartIndex" to start))
                EmbyJson.decodeFromString<FacetedPageDto>(body).items.map { it.facets() }
            },
        )
    }

    /** [browse] 和 [browseNames] 共用的查询条件，两者的顺序才一致。 */
    private fun browseQuery(
        parentId: String,
        kind: BrowseKind,
        filter: BrowseFilter,
        order: Pair<String, String>,
    ): Map<String, Any?> {
        // 电影、剧集和合集库不管文件夹怎么放，列出库里所有这类条目；按文件夹浏览时只列这一层
        val itemTypes = kind.itemTypes()
        val (sortBy, sortOrder) = order
        return mapOf(
            "ParentId" to parentId.takeUnless { kind.wholeServer },
            "Recursive" to (itemTypes != null),
            "IncludeItemTypes" to itemTypes,
            "Filters" to listOfNotNull(
                when (filter.played) {
                    PlayedFilter.ALL -> null
                    PlayedFilter.UNPLAYED -> "IsUnplayed"
                    PlayedFilter.PLAYED -> "IsPlayed"
                },
                "IsFavorite".takeIf { filter.favoritesOnly || kind == BrowseKind.FAVORITES },
            ).joinToString(",").ifEmpty { null },
            "GenreIds" to filter.genreIds.anyOf(),
            "Years" to filter.years.joinToString(",").ifEmpty { null },
            "MinPremiereDate" to filter.premiereDates?.first,
            "MaxPremiereDate" to filter.premiereDates?.second,
            "Tags" to filter.tags.anyOf(),
            "StudioIds" to filter.studioIds.anyOf(),
            "Is4K" to true.takeIf { filter.only4k },
            "SeriesStatus" to when (filter.status) {
                null -> null
                SeriesStatus.CONTINUING -> "Continuing"
                SeriesStatus.ENDED -> "Ended"
            },
            "OfficialRatings" to filter.officialRating,
            "HasSubtitles" to filter.hasSubtitles,
            // 这个参数只认逗号
            "AudioLanguages" to filter.audioLanguages.sorted().joinToString(",").ifEmpty { null },
            "SortBy" to sortBy,
            "SortOrder" to sortOrder,
        )
    }

    /** 符合其中任意一个的都列出来。用竖线隔开：标签里可能有逗号。 */
    private fun Set<String>.anyOf(): String? = joinToString("|").ifEmpty { null }

    /** 排序字段和各自的方向。数值相同或者没有数值时按名称排，翻页时顺序才稳定。 */
    private fun sortFields(
        kind: BrowseKind,
        sort: BrowseSort,
        reversed: Boolean,
        foldersFirst: Boolean,
    ): Pair<String, String> {
        val direction = if (sort.ascending != reversed) "Ascending" else "Descending"
        val field = when (sort) {
            BrowseSort.NAME -> null
            // 剧集按最近一次加入新集的时间，追的剧更新了会排到前面
            BrowseSort.DATE_ADDED -> if (kind == BrowseKind.TV_SHOWS) "DateLastContentAdded" else "DateCreated"
            BrowseSort.YEAR -> "ProductionYear"
            BrowseSort.RATING -> "CommunityRating"
            BrowseSort.LAST_PLAYED -> if (kind == BrowseKind.TV_SHOWS) "SeriesDatePlayed" else "DatePlayed"
            BrowseSort.RUNTIME -> "Runtime"
        }
        val folders = if (foldersFirst) "IsFolder" else null
        return listOfNotNull(folders, field, "SortName").joinToString(",") to
            listOfNotNull(folders?.let { "Ascending" }, direction, field?.let { "Ascending" }).joinToString(",")
    }

    override suspend fun upcomingEpisodes(
        session: Session,
        libraryId: String,
        limit: Int,
    ): ServerResult<List<UpcomingEpisode>> = call(session, notFound = ServerError.ITEM_NOT_FOUND) {
        val result = items(
            session,
            "/Shows/Upcoming",
            CARD_QUERY + mapOf(
                "UserId" to session.userId,
                "ParentId" to libraryId,
                "Limit" to limit,
                "Fields" to "ProductionYear,PremiereDate",
            ),
        )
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
    ): ServerResult<List<UpcomingEpisode>> = call(session, notFound = ServerError.ITEM_NOT_FOUND) {
        val result = items(
            session,
            "/Users/${urlEncode(session.userId)}/Items",
            mapOf(
                "ParentId" to libraryId,
                "Recursive" to true,
                "IncludeItemTypes" to "Episode",
                "IsMissing" to false,
                "MinPremiereDate" to "${from}T00:00:00Z",
                "MaxPremiereDate" to "${to}T23:59:59Z",
                "SortBy" to "PremiereDate",
                "SortOrder" to "Descending",
                "Limit" to limit,
                "Fields" to "PremiereDate",
                "EnableImages" to false,
                "EnableUserData" to false,
                "EnableTotalRecordCount" to false,
            ),
        )
        ServerResult.Success(
            result.items.mapNotNull { it.toUpcomingEpisode(session.server.baseUrl) }.filter { it.available },
        )
    }

    override suspend fun collections(session: Session): ServerResult<List<MediaItem>> = call(session) {
        val result = items(
            session,
            "/Users/${urlEncode(session.userId)}/Items",
            COLLECTIONS_QUERY + mapOf(
                "Recursive" to true,
                "IncludeItemTypes" to "BoxSet",
                "SortBy" to "SortName",
                "SortOrder" to "Ascending",
                "EnableTotalRecordCount" to false,
            ),
        )
        ServerResult.Success(result.items.toMediaItems(session.server.baseUrl))
    }

    override suspend fun collectionItemIds(session: Session, collectionId: String): ServerResult<List<String>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) {
            val result = items(
                session,
                "/Users/${urlEncode(session.userId)}/Items",
                mapOf(
                    "ParentId" to collectionId,
                    "SortBy" to "ProductionYear,PremiereDate,SortName",
                    "SortOrder" to "Ascending",
                    "EnableImages" to false,
                    "EnableUserData" to false,
                    "EnableTotalRecordCount" to false,
                ),
            )
            ServerResult.Success(result.items.map { it.id })
        }
}
