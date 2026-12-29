package io.github.gladtbam.koi.server.emby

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
import io.github.gladtbam.koi.core.model.MediaType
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
import io.github.gladtbam.koi.server.common.urlEncode
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * Emby 的媒体库接口和 Jellyfin 同源，大部分只是参数写法不同。差别：没有“缺失的集”这个过滤参数，
 * 改按 LocationType 去掉；“接下来”接口不能排除看了一半的集，在这里去掉。
 */
@Singleton
internal class EmbyLibraryService @Inject constructor(private val http: EmbyHttp) : MediaLibraryService {

    override suspend fun libraries(session: Session): ServerResult<List<MediaLibrary>> = call(session) {
        val result = items(session, "/Users/${urlEncode(session.userId)}/Views")
        ServerResult.Success(result.items.map { it.toMediaLibrary(session.server.baseUrl) }.distinctBy { it.id })
    }

    override suspend fun resumeItems(session: Session, limit: Int): ServerResult<List<MediaItem>> = call(session) {
        val result = items(
            session,
            "/Users/${urlEncode(session.userId)}/Items/Resume",
            CARD_QUERY + mapOf("Limit" to limit, "MediaTypes" to "Video", "Recursive" to true),
        )
        ServerResult.Success(result.items.toMediaItems(session.server.baseUrl))
    }

    override suspend fun nextUp(session: Session, limit: Int): ServerResult<List<MediaItem>> = call(session) {
        // 多取几项：看了一半的集已经在“继续观看”里，这里去掉后还要够数
        val result =
            items(session, "/Shows/NextUp", CARD_QUERY + mapOf("UserId" to session.userId, "Limit" to limit * 2))
        ServerResult.Success(
            result.items
                .filter { (it.userData?.playbackPositionTicks ?: 0L) <= 0L }
                .take(limit)
                .toMediaItems(session.server.baseUrl),
        )
    }

    override suspend fun favorites(session: Session, limit: Int): ServerResult<List<MediaItem>> = call(session) {
        val result = items(
            session,
            "/Users/${urlEncode(session.userId)}/Items",
            CARD_QUERY + mapOf(
                "Recursive" to true,
                "IncludeItemTypes" to "Movie,Series,Episode,Video,MusicVideo,BoxSet",
                "Filters" to "IsFavorite",
                "SortBy" to "SortName",
                "SortOrder" to "Ascending",
                "Limit" to limit,
                "EnableTotalRecordCount" to false,
            ),
        )
        ServerResult.Success(result.items.toMediaItems(session.server.baseUrl))
    }

    override suspend fun suggestions(session: Session, limit: Int): ServerResult<List<MediaItem>> = call(session) {
        val result = items(
            session,
            "/Users/${urlEncode(session.userId)}/Suggestions",
            // 不限类型时大多是单集
            CARD_QUERY + mapOf("IncludeItemTypes" to "Movie,Series", "Limit" to limit),
        )
        ServerResult.Success(result.items.toMediaItems(session.server.baseUrl))
    }

    override suspend fun randomBackdrops(
        session: Session,
        limit: Int,
        libraryId: String?,
    ): ServerResult<List<MediaItem>> = call(session) {
        val result = items(
            session,
            "/Users/${urlEncode(session.userId)}/Items",
            mapOf(
                "ParentId" to libraryId,
                "Recursive" to true,
                "IncludeItemTypes" to "Movie,Series",
                "ImageTypes" to "Backdrop",
                "SortBy" to "Random",
                "Limit" to limit,
                "EnableUserData" to false,
                "EnableImageTypes" to "Backdrop,Logo",
                "ImageTypeLimit" to 1,
                "Fields" to CARD_FIELDS,
                "EnableTotalRecordCount" to false,
            ),
        )
        ServerResult.Success(
            result.items.toMediaItems(session.server.baseUrl).filter { it.backdrop != null },
        )
    }

    override suspend fun setFavorite(session: Session, itemId: String, favorite: Boolean): ServerResult<Unit> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) {
            userItemState(session, "FavoriteItems", itemId, add = favorite)
            ServerResult.Success(Unit)
        }

    override suspend fun setPlayed(session: Session, itemId: String, played: Boolean): ServerResult<Unit> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) {
            userItemState(session, "PlayedItems", itemId, add = played)
            ServerResult.Success(Unit)
        }

    override suspend fun removeFromResume(session: Session, itemId: String): ServerResult<Unit> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) {
            http.post(
                session.server.baseUrl,
                "/Users/${urlEncode(session.userId)}/Items/${urlEncode(itemId)}/HideFromResume",
                session.accessToken,
                body = null,
                query = mapOf("Hide" to true),
            )
            ServerResult.Success(Unit)
        }

    /** 收藏和看过的标记：POST 加上，DELETE 去掉。 */
    private suspend fun userItemState(session: Session, kind: String, itemId: String, add: Boolean) {
        val path = "/Users/${urlEncode(session.userId)}/$kind/${urlEncode(itemId)}"
        if (add) {
            http.post(session.server.baseUrl, path, session.accessToken, body = null)
        } else {
            http.delete(session.server.baseUrl, path, session.accessToken)
        }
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
            "ParentId" to parentId.takeIf { kind != BrowseKind.ALL_TITLES },
            "Recursive" to (itemTypes != null),
            "IncludeItemTypes" to itemTypes,
            "Filters" to listOfNotNull(
                when (filter.played) {
                    PlayedFilter.ALL -> null
                    PlayedFilter.UNPLAYED -> "IsUnplayed"
                    PlayedFilter.PLAYED -> "IsPlayed"
                },
                "IsFavorite".takeIf { filter.favoritesOnly },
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
        BrowseKind.FOLDER -> null
    }

    /** 排序字段和各自的方向。数值相同或者没有数值时按名称排，翻页时顺序才稳定。 */
    private fun sortFields(kind: BrowseKind, sort: BrowseSort): Pair<String, String> {
        val series = kind == BrowseKind.TV_SHOWS
        val field = when (sort) {
            BrowseSort.NAME -> return "SortName" to "Ascending"
            // 剧集按最近一次加入新集的时间，追的剧更新了会排到前面
            BrowseSort.DATE_ADDED -> if (series) "DateLastContentAdded" else "DateCreated"
            BrowseSort.YEAR -> "ProductionYear"
            BrowseSort.RATING -> "CommunityRating"
            BrowseSort.LAST_PLAYED -> if (series) "SeriesDatePlayed" else "DatePlayed"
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

    override suspend fun watchHistory(session: Session, startIndex: Int, limit: Int): ServerResult<WatchHistoryPage> =
        call(session) {
            val result = items(
                session,
                "/Users/${urlEncode(session.userId)}/Items",
                CARD_QUERY + mapOf(
                    "Recursive" to true,
                    "IncludeItemTypes" to "Movie,Episode,Video,MusicVideo",
                    "SortBy" to "DatePlayed",
                    "SortOrder" to "Descending",
                    "StartIndex" to startIndex,
                    "Limit" to limit,
                    "Fields" to "$CARD_FIELDS,UserDataLastPlayedDate",
                ),
            )
            val items =
                result.items.map { it.toMediaItem(session.server.baseUrl) to instant(it.userData?.lastPlayedDate) }
            ServerResult.Success(WatchHistoryPage.of(items, startIndex, limit))
        }

    override suspend fun recentlyAdded(session: Session, limit: Int): ServerResult<List<AddedItem>> = call(session) {
        val result = items(
            session,
            "/Users/${urlEncode(session.userId)}/Items",
            mapOf(
                "Recursive" to true,
                "IncludeItemTypes" to "Movie,Episode,Video",
                "Filters" to "IsUnplayed",
                "SortBy" to "DateCreated",
                "SortOrder" to "Descending",
                "Limit" to limit,
                "Fields" to "DateCreated",
                "EnableUserData" to true,
                "EnableImages" to false,
                "EnableTotalRecordCount" to false,
            ),
        )
        ServerResult.Success(
            // 服务器按剧集资料补出来、没有文件的不算入库
            result.items.filterNot { it.isVirtual }.mapNotNull { item ->
                instant(item.dateCreated)?.let { AddedItem(item.toMediaItem(session.server.baseUrl), it) }
            },
        )
    }

    override suspend fun latestItems(
        session: Session,
        library: MediaLibrary,
        limit: Int,
    ): ServerResult<List<MediaItem>> = call(session) {
        val body = http.get(
            session.server.baseUrl,
            "/Users/${urlEncode(session.userId)}/Items/Latest",
            session.accessToken,
            CARD_QUERY + mapOf("ParentId" to library.id, "Limit" to limit, "GroupItems" to true),
        )
        // 这个接口直接返回数组，不是 { Items: [...] }
        val items = EmbyJson.decodeFromString<List<BaseItemDto>>(body)
        ServerResult.Success(items.toMediaItems(session.server.baseUrl))
    }

    override suspend fun itemDetail(session: Session, itemId: String): ServerResult<ItemDetail> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) {
            // 单个条目的接口返回全部字段，包括版本、音轨、字幕和章节
            val body =
                http.get(
                    session.server.baseUrl,
                    "/Users/${urlEncode(session.userId)}/Items/${urlEncode(itemId)}",
                    session.accessToken,
                )
            ServerResult.Success(EmbyJson.decodeFromString<BaseItemDto>(body).toItemDetail(session.server.baseUrl))
        }

    override suspend fun seasons(session: Session, seriesId: String): ServerResult<List<MediaItem>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) {
            val result = items(
                session,
                "/Shows/${urlEncode(seriesId)}/Seasons",
                CARD_QUERY + mapOf("UserId" to session.userId, "Fields" to "$CARD_FIELDS,ChildCount,Overview"),
            )
            ServerResult.Success(
                result.items.filterNot { it.isEmptyVirtualSeason }.toMediaItems(session.server.baseUrl),
            )
        }

    override suspend fun episodes(session: Session, seriesId: String, seasonId: String): ServerResult<List<MediaItem>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) {
            val result = items(
                session,
                "/Shows/${urlEncode(seriesId)}/Episodes",
                CARD_QUERY + mapOf(
                    "UserId" to session.userId,
                    "SeasonId" to seasonId,
                    "Fields" to "$CARD_FIELDS,Overview",
                ),
            )
            ServerResult.Success(result.items.filterNot { it.isVirtual }.toMediaItems(session.server.baseUrl))
        }

    override suspend fun missingEpisodes(session: Session, seriesId: String): ServerResult<List<MissingEpisode>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) {
            // /Shows/{id}/Episodes 只在这个用户自己打开了“显示缺失的单集”时才给。这两个接口不看那个开关，一个给播过的，一个给还没播的
            val query = CARD_QUERY + mapOf(
                "UserId" to session.userId,
                "ParentId" to seriesId,
                "Limit" to MISSING_LIMIT,
                "Fields" to "$CARD_FIELDS,Overview,PremiereDate",
            )
            val episodes = coroutineScope {
                listOf("/Shows/Missing", "/Shows/Upcoming").map { path ->
                    async { items(session, path, query).items }
                }.awaitAll().flatten()
            }
            ServerResult.Success(
                episodes.filter { it.isVirtual }.map { it.toMissingEpisode(session.server.baseUrl) }
                    .distinctBy { it.item.id },
            )
        }

    override suspend fun nextEpisode(session: Session, seriesId: String, episodeId: String): ServerResult<MediaItem?> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) {
            // 从这一集开始列出整部剧的单集，后面第一个有文件的就是下一集
            suspend fun following(limit: Int) = items(
                session,
                "/Shows/${urlEncode(seriesId)}/Episodes",
                CARD_QUERY + mapOf("UserId" to session.userId, "StartItemId" to episodeId, "Limit" to limit),
            ).items.dropWhile { it.id != episodeId }

            fun List<BaseItemDto>.next() = drop(1).firstOrNull { !it.isVirtual }
            val near = following(NEXT_EPISODE_LOOKAHEAD)
            // 后面一连好几集都没有文件时往后多看一些，不然会当成最后一集
            val next = near.next() ?: if (near.size < NEXT_EPISODE_LOOKAHEAD) null else following(MISSING_LIMIT).next()
            ServerResult.Success(next?.toMediaItem(session.server.baseUrl))
        }

    override suspend fun previousEpisode(
        session: Session,
        seriesId: String,
        episodeId: String,
    ): ServerResult<MediaItem?> = call(session, notFound = ServerError.ITEM_NOT_FOUND) {
        // 服务器只能从某一集往后列，往前找要列出整部剧的单集：不带图片和观看状态，再单独取前一集
        val all = items(
            session,
            "/Shows/${urlEncode(seriesId)}/Episodes",
            mapOf("UserId" to session.userId, "EnableImages" to false, "EnableUserData" to false),
        )
        val previousId = playableBefore(all.items, episodeId)?.id ?: return@call ServerResult.Success(null)
        val result = items(
            session,
            "/Users/${urlEncode(session.userId)}/Items",
            CARD_QUERY + mapOf("Ids" to previousId, "EnableTotalRecordCount" to false),
        )
        ServerResult.Success(result.items.firstOrNull()?.toMediaItem(session.server.baseUrl))
    }

    override suspend fun seriesNextUp(session: Session, seriesId: String): ServerResult<MediaItem?> = call(session) {
        // “接下来”只按看完的集往后推，刚看了一半的那集不算。先看最近一次看的是哪一集，没看完就接着看它
        val lastPlayed = items(
            session,
            "/Users/${urlEncode(session.userId)}/Items",
            CARD_QUERY + mapOf(
                "ParentId" to seriesId,
                "Recursive" to true,
                "IncludeItemTypes" to "Episode",
                "SortBy" to "DatePlayed",
                "SortOrder" to "Descending",
                "Limit" to 1,
            ),
        ).items.firstOrNull()?.toMediaItem(session.server.baseUrl)
        if (lastPlayed?.resumePositionMillis != null) return@call ServerResult.Success(lastPlayed)

        val result =
            items(
                session,
                "/Shows/NextUp",
                CARD_QUERY + mapOf("UserId" to session.userId, "SeriesId" to seriesId, "Limit" to 1),
            )
        ServerResult.Success(result.items.firstOrNull()?.toMediaItem(session.server.baseUrl))
    }

    override suspend fun search(
        session: Session,
        query: String,
        category: SearchCategory,
        limit: Int,
    ): ServerResult<List<MediaItem>> = call(session) {
        val itemTypes = when (category) {
            SearchCategory.MOVIES -> "Movie"
            SearchCategory.SERIES -> "Series"
            SearchCategory.EPISODES -> "Episode"
            SearchCategory.VIDEOS -> "Video,MusicVideo"
            SearchCategory.COLLECTIONS -> "BoxSet"
        }
        // 不指定排序：带搜索词时服务器按匹配程度排
        val result = items(
            session,
            "/Users/${urlEncode(session.userId)}/Items",
            CARD_QUERY + mapOf(
                "SearchTerm" to query,
                "IncludeItemTypes" to itemTypes,
                "Recursive" to true,
                "Limit" to limit,
            ),
        )
        ServerResult.Success(result.items.toMediaItems(session.server.baseUrl))
    }

    override suspend fun searchPeople(session: Session, query: String, limit: Int): ServerResult<List<Person>> =
        call(session) {
            // 有结果时这里的 TotalRecordCount 也是 0，不能用来判断找没找到
            val result = items(
                session,
                "/Persons",
                mapOf(
                    "SearchTerm" to query,
                    "UserId" to session.userId,
                    "Limit" to limit,
                    "EnableUserData" to false,
                    "EnableImageTypes" to "Primary",
                    "ImageTypeLimit" to 1,
                ),
            )
            ServerResult.Success(result.items.mapNotNull { it.toPerson(session.server.baseUrl) })
        }

    override suspend fun searchNames(session: Session): ServerResult<List<SearchName>> = call(session) {
        val result = items(
            session,
            "/Users/${urlEncode(session.userId)}/Items",
            mapOf(
                "IncludeItemTypes" to "Movie,Series,Video,MusicVideo,BoxSet",
                "Recursive" to true,
                "SortBy" to "SortName",
                "EnableImages" to false,
                "EnableUserData" to false,
                "EnableTotalRecordCount" to false,
            ),
        )
        ServerResult.Success(
            result.items.mapNotNull { item ->
                item.type.toSearchCategory()?.let { SearchName(item.id, item.name.orEmpty(), it) }
            },
        )
    }

    override suspend fun itemsByIds(session: Session, ids: List<String>): ServerResult<List<MediaItem>> {
        if (ids.isEmpty()) return ServerResult.Success(emptyList())
        return call(session) {
            val result = items(
                session,
                "/Users/${urlEncode(session.userId)}/Items",
                CARD_QUERY + mapOf("Ids" to ids.joinToString(","), "EnableTotalRecordCount" to false),
            )
            val byId = result.items.associateBy { it.id }
            ServerResult.Success(ids.distinct().mapNotNull { id -> byId[id]?.toMediaItem(session.server.baseUrl) })
        }
    }

    override suspend fun person(session: Session, personId: String): ServerResult<PersonDetail> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) {
            val body =
                http.get(
                    session.server.baseUrl,
                    "/Users/${urlEncode(session.userId)}/Items/${urlEncode(personId)}",
                    session.accessToken,
                )
            ServerResult.Success(EmbyJson.decodeFromString<BaseItemDto>(body).toPersonDetail(session.server.baseUrl))
        }

    override suspend fun personItems(session: Session, personId: String, limit: Int): ServerResult<List<MediaItem>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) {
            val result = items(
                session,
                "/Users/${urlEncode(session.userId)}/Items",
                CARD_QUERY + mapOf(
                    "PersonIds" to personId,
                    "Recursive" to true,
                    "IncludeItemTypes" to "Movie,Series,Episode,Video,MusicVideo",
                    "SortBy" to "ProductionYear,PremiereDate,SortName",
                    "SortOrder" to "Descending,Descending,Ascending",
                    "Limit" to limit,
                    "EnableTotalRecordCount" to false,
                ),
            )
            ServerResult.Success(result.items.toMediaItems(session.server.baseUrl))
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

    override suspend fun similarItems(session: Session, itemId: String, limit: Int): ServerResult<List<MediaItem>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) {
            val result = items(
                session,
                "/Items/${urlEncode(itemId)}/Similar",
                CARD_QUERY + mapOf("UserId" to session.userId, "Limit" to limit),
            )
            ServerResult.Success(result.items.toMediaItems(session.server.baseUrl))
        }

    override suspend fun extras(session: Session, itemId: String): ServerResult<List<MediaItem>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) {
            val base = "/Users/${urlEncode(session.userId)}/Items/${urlEncode(itemId)}"
            val (trailers, features) = coroutineScope {
                val trailers = async { http.get(session.server.baseUrl, "$base/LocalTrailers", session.accessToken) }
                val features = async { http.get(session.server.baseUrl, "$base/SpecialFeatures", session.accessToken) }
                trailers.await() to features.await()
            }
            val items = EmbyJson.decodeFromString<List<BaseItemDto>>(trailers) +
                EmbyJson.decodeFromString<List<BaseItemDto>>(features)
            ServerResult.Success(items.toMediaItems(session.server.baseUrl))
        }

    override suspend fun additionalParts(session: Session, itemId: String): ServerResult<List<FilmPart>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) {
            val query = mapOf("UserId" to session.userId, "Fields" to "UserDataLastPlayedDate")
            val result = items(session, "/Videos/${urlEncode(itemId)}/AdditionalParts", query)
            ServerResult.Success(result.items.map { it.toFilmPart(session.server.baseUrl) })
        }

    override suspend fun deleteItem(session: Session, itemId: String): ServerResult<Unit> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) {
            http.delete(session.server.baseUrl, "/Items/${urlEncode(itemId)}", session.accessToken)
            ServerResult.Success(Unit)
        }

    override suspend fun deletePaths(session: Session, itemId: String): ServerResult<List<String>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) {
            val body = http.get(session.server.baseUrl, "/Items/${urlEncode(itemId)}/DeleteInfo", session.accessToken)
            ServerResult.Success(EmbyJson.decodeFromString<DeleteInfoDto>(body).paths.orEmpty())
        }

    override suspend fun refreshLibraries(session: Session): ServerResult<Unit> = call(session) {
        http.post(session.server.baseUrl, "/Library/Refresh", session.accessToken, body = null)
        ServerResult.Success(Unit)
    }

    override suspend fun refreshMetadata(session: Session, item: MediaItem, replaceAll: Boolean): ServerResult<Unit> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) {
            http.post(
                session.server.baseUrl,
                "/Items/${urlEncode(item.id)}/Refresh",
                session.accessToken,
                body = null,
                query = mapOf(
                    "MetadataRefreshMode" to "FullRefresh",
                    "ImageRefreshMode" to "FullRefresh",
                    "ReplaceAllMetadata" to replaceAll,
                    "ReplaceAllImages" to false,
                    // 不写时只刷新剧集自己，不包括各季和各集
                    "Recursive" to (item.type == MediaType.SERIES),
                ),
            )
            ServerResult.Success(Unit)
        }

    private suspend fun items(session: Session, path: String, query: Map<String, Any?> = emptyMap()): ItemsResultDto =
        EmbyJson.decodeFromString(http.get(session.server.baseUrl, path, session.accessToken, query))

    private suspend fun <T> call(
        session: Session,
        notFound: ServerError = ServerError.UNKNOWN,
        block: suspend () -> ServerResult<T>,
    ): ServerResult<T> = callEmby(TAG, notFound = notFound, block = block)

    private companion object {
        const val TAG = "EmbyLibraryService"

        /** 一部剧最多列这么多缺失的集。 */
        const val MISSING_LIMIT = 500

        /** 找下一集时往后看几集，跳过中间缺文件的集。 */
        const val NEXT_EPISODE_LOOKAHEAD = 6

        /** 卡片要用的字段：电影和剧集的卡片下面显示年份。Emby 的列表默认不带年份，要明确请求。 */
        const val CARD_FIELDS = "ProductionYear,OriginalTitle"

        /** 卡片用得到的图片类型（其他类型的图片标签不用下载）和字段。另外要字段时接在 [CARD_FIELDS] 后面，不要盖掉它。 */
        val CARD_QUERY: Map<String, Any?> = mapOf(
            "EnableUserData" to true,
            "EnableImageTypes" to "Primary,Thumb,Backdrop",
            "ImageTypeLimit" to 1,
            "Fields" to CARD_FIELDS,
        )
    }
}
