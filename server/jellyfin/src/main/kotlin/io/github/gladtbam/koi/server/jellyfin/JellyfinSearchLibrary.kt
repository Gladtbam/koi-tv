package io.github.gladtbam.koi.server.jellyfin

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
import io.github.gladtbam.koi.server.common.toSearchCategory
import java.util.UUID
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder

/** 搜索、按 ID 读取和人物。 */
internal class JellyfinSearchLibrary(clients: JellyfinClients) :
    JellyfinLibraryPart(clients),
    SearchLibrary {

    private val filters = JellyfinFilterOptions(clients)

    override suspend fun search(
        session: Session,
        query: String,
        category: SearchCategory,
        limit: Int,
        libraryId: String?,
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
                "parentId" to libraryId,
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

    override suspend fun searchNames(session: Session, libraryId: String?): ServerResult<List<SearchName>> =
        call(session) { api ->
            val result = api.cards(
                session,
                "/Items",
                NAMES_QUERY + mapOf(
                    "parentId" to libraryId,
                    "includeItemTypes" to SEARCH_NAME_TYPES,
                    "recursive" to true,
                    // 服务器设了把电影归进合集时，也要列出电影本身
                    "collapseBoxSetItems" to false,
                    "sortBy" to listOf(ItemSortBy.SORT_NAME),
                ),
            )
            ServerResult.Success(
                result.items.mapNotNull { item ->
                    item.type.serialName.toSearchCategory()?.let {
                        SearchName(item.id.toString(), item.name.orEmpty(), it)
                    }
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

    private companion object {
        /** ID 写在地址里，每个三十多个字符，太多了服务器嫌地址太长不认。 */
        const val MAX_IDS_PER_REQUEST = 100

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
