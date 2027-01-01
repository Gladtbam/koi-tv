package io.github.gladtbam.koi.server.emby

import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.Person
import io.github.gladtbam.koi.core.model.PersonDetail
import io.github.gladtbam.koi.core.model.SearchCategory
import io.github.gladtbam.koi.core.model.SearchLibrary
import io.github.gladtbam.koi.core.model.SearchName
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.TitleFacet
import io.github.gladtbam.koi.server.common.urlEncode

/** 搜索、按 ID 读取和人物。 */
internal class EmbySearchLibrary(http: EmbyHttp) :
    EmbyLibraryPart(http),
    SearchLibrary {

    private val filters = EmbyFilterOptions(http)

    override suspend fun search(
        session: Session,
        query: String,
        category: SearchCategory,
        limit: Int,
        libraryId: String?,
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
                "ParentId" to libraryId,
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

    override suspend fun searchNames(session: Session, libraryId: String?): ServerResult<List<SearchName>> =
        call(session) {
            val result = items(
                session,
                "/Users/${urlEncode(session.userId)}/Items",
                mapOf(
                    "ParentId" to libraryId,
                    "IncludeItemTypes" to "Movie,Series,Video,MusicVideo,BoxSet",
                    "Recursive" to true,
                    // 服务器设了把电影归进合集时，也要列出电影本身
                    "GroupItemsIntoCollections" to false,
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

    override suspend fun searchFacets(
        session: Session,
        type: TitleFacet.Kind,
        libraryId: String?,
        kind: BrowseKind,
    ): ServerResult<List<TitleFacet>> = filters.searchFacets(session, type, libraryId, kind)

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
}
