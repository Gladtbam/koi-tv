package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.FilterOptions
import io.github.gladtbam.koi.core.model.Genre
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.Studio
import io.github.gladtbam.koi.core.model.TitleFacet
import io.github.gladtbam.koi.core.model.browseKind
import java.util.UUID
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.sdk.api.client.extensions.filterApi
import org.jellyfin.sdk.api.client.extensions.userViewApi
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.QueryFiltersLegacy
import org.jellyfin.sdk.model.api.SortOrder

/** 一个媒体库可以按哪些条件筛选。 */
internal class JellyfinFilterOptions(clients: JellyfinClients) : JellyfinLibraryPart(clients) {

    suspend fun options(session: Session, parentId: String, kind: BrowseKind): ServerResult<FilterOptions> =
        coroutineScope {
            val values = async { filterValues(session, parentId, kind).orNull() }
            val studios = async { studios(session, parentId, kind).orNull() }
            val languages = async { audioLanguages(session, parentId, kind) }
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
                        audioLanguages = languages.await(),
                    ),
                )
            }
        }

    /** 给搜索用的类型、制作公司和标签，见 [io.github.gladtbam.koi.core.model.SearchLibrary.searchFacets]。 */
    suspend fun searchFacets(session: Session, libraryId: String?, kind: BrowseKind): ServerResult<List<TitleFacet>> =
        coroutineScope {
            val studios = async { studios(session, libraryId, kind).orNull() }
            val tags = async { tags(session, libraryId, kind) }
            when (val genres = genres(session, libraryId, kind)) {
                is ServerResult.Failure -> genres
                is ServerResult.Success ->
                    ServerResult.Success(TitleFacet.of(genres.value, studios.await().orEmpty(), tags.await()))
            }
        }

    /** 标签要一个媒体库一个媒体库地问：不说是哪个库，服务器什么也不给。 */
    private suspend fun tags(session: Session, libraryId: String?, kind: BrowseKind): List<String> = coroutineScope {
        val libraries = if (libraryId != null) listOf(libraryId to kind) else titleLibraries(session)
        libraries
            .map { (id, kind) -> async { filterValues(session, id, kind).orNull()?.tags.orEmpty() } }
            .awaitAll()
            .flatten()
            .distinct()
    }

    /** 放电影和剧集的媒体库，和各自列的是哪一种。 */
    private suspend fun titleLibraries(session: Session): List<Pair<String, BrowseKind>> {
        val views = call(session) { api ->
            ServerResult.Success(api.userViewApi.getUserViews(session.userUuid, includeHidden = false).content)
        }
        return views.orNull()?.items.orEmpty()
            .map { it.toMediaLibrary(session.server.baseUrl) }
            .mapNotNull { library -> library.type.browseKind?.let { library.id to it } }
            .filter { (_, kind) -> kind == BrowseKind.MOVIES || kind == BrowseKind.TV_SHOWS }
    }

    private fun <T> ServerResult<T>.orNull(): T? = (this as? ServerResult.Success)?.value

    private suspend fun genres(session: Session, parentId: String?, kind: BrowseKind): ServerResult<List<Genre>> =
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

    /** 库里出现过的年份、标签和分级。用旧的筛选接口：新的那个不给年份和分级。 */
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

    private suspend fun studios(session: Session, parentId: String?, kind: BrowseKind): ServerResult<List<Studio>> =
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

    /**
     * 库里的音轨有哪些语言。只有新的筛选接口给，它要看整个库的轨道，有的服务器上可能很慢，等不到就不列。
     * 12 以前的服务器不给，也不能按它筛选；照样问，因为记下的版本号是登录时的，服务器后来可能升级了。
     */
    private suspend fun audioLanguages(session: Session, parentId: String, kind: BrowseKind): List<String> {
        val result = withTimeoutOrNull(LANGUAGES_TIMEOUT) {
            call(session) { api ->
                val filters = api.filterApi.getQueryFilters(
                    userId = session.userUuid,
                    parentId = UUID.fromString(parentId),
                    includeItemTypes = kind.itemTypes(),
                    recursive = true,
                ).content
                ServerResult.Success(filters.audioLanguages.orEmpty().mapNotNull { it.value })
            }
        }
        return result?.orNull().orEmpty()
    }

    private companion object {
        val LANGUAGES_TIMEOUT = 3.seconds
    }
}

/** 媒体库页列出哪几类条目；按文件夹浏览时不限。 */
internal fun BrowseKind.itemTypes(): List<BaseItemKind>? = when (this) {
    BrowseKind.MOVIES -> listOf(BaseItemKind.MOVIE)
    BrowseKind.TV_SHOWS -> listOf(BaseItemKind.SERIES)
    BrowseKind.COLLECTIONS -> listOf(BaseItemKind.BOX_SET)
    BrowseKind.ALL_TITLES -> listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES)
    BrowseKind.FAVORITES -> FAVORITE_TYPES
    BrowseKind.FOLDER -> null
}
