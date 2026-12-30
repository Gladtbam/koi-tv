package io.github.gladtbam.koi.server.emby

import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseLibrary
import io.github.gladtbam.koi.core.model.BrowseName
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.FacetCount
import io.github.gladtbam.koi.core.model.FilterOptions
import io.github.gladtbam.koi.core.model.Genre
import io.github.gladtbam.koi.core.model.ItemPage
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.PlayedFilter
import io.github.gladtbam.koi.core.model.SeriesStatus
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.Studio
import io.github.gladtbam.koi.core.model.UpcomingEpisode
import io.github.gladtbam.koi.server.common.FACET_PAGE_SIZE
import io.github.gladtbam.koi.server.common.countFacets
import io.github.gladtbam.koi.server.common.urlEncode
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** 媒体库页：内容、筛选、分类、播出日历和合集。 */
internal class EmbyBrowseLibrary(http: EmbyHttp) :
    EmbyLibraryPart(http),
    BrowseLibrary {

    override suspend fun browse(
        session: Session,
        parentId: String,
        kind: BrowseKind,
        sort: BrowseSort,
        filter: BrowseFilter,
        startIndex: Int,
        limit: Int,
        details: Boolean,
    ): ServerResult<ItemPage> = call(session, notFound = ServerError.ITEM_NOT_FOUND) {
        val result = items(
            session,
            "/Users/${urlEncode(session.userId)}/Items",
            CARD_QUERY + browseQuery(parentId, kind, sort, filter) + mapOf(
                "StartIndex" to startIndex,
                "Limit" to limit,
                "Fields" to if (details) "$CARD_FIELDS,Overview,CommunityRating,RecursiveItemCount" else CARD_FIELDS,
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
    ): ServerResult<List<BrowseName>> = call(session, notFound = ServerError.ITEM_NOT_FOUND) {
        val result = items(
            session,
            "/Users/${urlEncode(session.userId)}/Items",
            browseQuery(parentId, kind, sort, filter) + mapOf(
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
    ): ServerResult<FilterOptions> = coroutineScope {
        fun optional(path: String) =
            async { (filterValues(session, path, parentId, kind) as? ServerResult.Success)?.value.orEmpty() }
        val years = optional("/Years")
        val tags = optional("/Tags")
        val studios = optional("/Studios")
        val ratings = optional("/OfficialRatings")
        when (val genres = filterValues(session, "/Genres", parentId, kind)) {
            is ServerResult.Failure -> genres
            is ServerResult.Success -> ServerResult.Success(
                FilterOptions(
                    genres = genres.value.map { (id, name) -> Genre(id, name) },
                    years = years.await().mapNotNull { (_, name) -> name.toIntOrNull() }.sortedDescending(),
                    tags = tags.await().map { (_, name) -> name },
                    studios = studios.await().map { (id, name) -> Studio(id, name) },
                    officialRatings = ratings.await().map { (_, name) -> name },
                    // 分辨率和字幕记在单集上，剧集本身没有，按它们筛剧集什么也列不出来
                    supports4k = kind == BrowseKind.MOVIES,
                    supportsSubtitles = kind == BrowseKind.MOVIES,
                ),
            )
        }
    }

    /** 类型、年份、标签、制作公司和分级的接口都一样，返回 ID 和名称，按名称排序。 */
    private suspend fun filterValues(
        session: Session,
        path: String,
        parentId: String,
        kind: BrowseKind,
    ): ServerResult<List<Pair<String, String>>> = call(session, notFound = ServerError.ITEM_NOT_FOUND) {
        val body = http.get(
            session.server.baseUrl,
            path,
            session.accessToken,
            mapOf(
                "UserId" to session.userId,
                "ParentId" to parentId,
                "IncludeItemTypes" to kind.itemTypes(),
                "Recursive" to true,
                "SortBy" to "SortName",
                "SortOrder" to "Ascending",
                "EnableImages" to false,
                "EnableTotalRecordCount" to false,
            ),
        )
        val values = EmbyJson.decodeFromString<NamedValuesDto>(body).items
        ServerResult.Success(
            values.mapNotNull { value -> value.name?.ifBlank { null }?.let { value.id?.content.orEmpty() to it } },
        )
    }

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
        sort: BrowseSort,
        filter: BrowseFilter,
    ): Map<String, Any?> {
        // 电影、剧集和合集库不管文件夹怎么放，列出库里所有这类条目；按文件夹浏览时只列这一层
        val itemTypes = kind.itemTypes()
        val (sortBy, sortOrder) = sortFields(kind, sort)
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
            "Years" to filter.year?.takeIf { filter.premiereDates == null },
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
            "SortBy" to sortBy,
            "SortOrder" to sortOrder,
        )
    }

    /** 符合其中任意一个的都列出来。用竖线隔开：标签里可能有逗号。 */
    private fun Set<String>.anyOf(): String? = joinToString("|").ifEmpty { null }

    private fun BrowseKind.itemTypes(): String? = when (this) {
        BrowseKind.MOVIES -> "Movie"
        BrowseKind.TV_SHOWS -> "Series"
        BrowseKind.COLLECTIONS -> "BoxSet"
        BrowseKind.ALL_TITLES -> "Movie,Series"
        BrowseKind.FAVORITES -> FAVORITE_TYPES
        BrowseKind.FOLDER -> null
    }

    /** 排序字段和各自的方向。数值相同或者没有数值时按名称排，翻页时顺序才稳定。 */
    private fun sortFields(kind: BrowseKind, sort: BrowseSort): Pair<String, String> {
        val field = when (sort) {
            BrowseSort.NAME -> return "SortName" to "Ascending"
            // 剧集按最近一次加入新集的时间，追的剧更新了会排到前面
            BrowseSort.DATE_ADDED -> if (kind == BrowseKind.TV_SHOWS) "DateLastContentAdded" else "DateCreated"
            BrowseSort.YEAR -> "ProductionYear"
            BrowseSort.RATING -> "CommunityRating"
            BrowseSort.LAST_PLAYED -> if (kind == BrowseKind.TV_SHOWS) "SeriesDatePlayed" else "DatePlayed"
            BrowseSort.RUNTIME -> return "Runtime,SortName" to "Ascending,Ascending"
        }
        return "$field,SortName" to "Descending,Ascending"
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

    override suspend fun collections(session: Session): ServerResult<List<MediaItem>> = call(session) {
        val result = items(
            session,
            "/Users/${urlEncode(session.userId)}/Items",
            CARD_QUERY + mapOf(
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
