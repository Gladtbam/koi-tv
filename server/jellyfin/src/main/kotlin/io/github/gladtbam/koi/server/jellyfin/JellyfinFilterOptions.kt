package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.FilterOptions
import io.github.gladtbam.koi.core.model.Genre
import io.github.gladtbam.koi.core.model.LibraryType
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.Studio
import io.github.gladtbam.koi.core.model.TitleFacet
import java.util.UUID
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.async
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

    /** 给搜索用的名单，见 [io.github.gladtbam.koi.core.model.SearchLibrary.searchFacets]。 */
    suspend fun searchFacets(
        session: Session,
        type: TitleFacet.Kind,
        libraryId: String?,
        kind: BrowseKind,
    ): ServerResult<List<TitleFacet>> = when (type) {
        TitleFacet.Kind.GENRE -> genres(session, libraryId, kind).facets { TitleFacet.of(genres = it) }
        TitleFacet.Kind.STUDIO -> studios(session, libraryId, kind).facets { TitleFacet.of(studios = it) }
        TitleFacet.Kind.TAG -> tags(session, libraryId, kind).facets { TitleFacet.of(tags = it) }
    }

    private inline fun <T> ServerResult<T>.facets(of: (T) -> List<TitleFacet>): ServerResult<List<TitleFacet>> =
        when (this) {
            is ServerResult.Failure -> this
            is ServerResult.Success -> ServerResult.Success(of(value))
        }

    /**
     * 标签要一个媒体库一个媒体库地问：不说是哪个库，服务器什么也不给。一个问完再问下一个：服务器要看整个库，
     * 一起问的话，又忙又占满连接，别的请求都得等。有的库没读出来时最后再问一次，还不行就用别的库的，
     * 不然一个坏了的库就让标签都搜不到。
     */
    private suspend fun tags(session: Session, libraryId: String?, kind: BrowseKind): ServerResult<List<String>> {
        val libraries = if (libraryId != null) {
            listOf(libraryId to kind)
        } else {
            when (val found = titleLibraries(session)) {
                is ServerResult.Failure -> return found
                is ServerResult.Success -> found.value
            }
        }
        val tags = LinkedHashSet<String>()
        var failure: ServerResult.Failure? = null

        /** 返回没读出来的。 */
        suspend fun read(asked: List<Pair<String, BrowseKind>>) = asked.filter { (id, listed) ->
            when (val values = filterValues(session, id, listed)) {
                is ServerResult.Failure -> true.also { failure = values }
                is ServerResult.Success -> false.also { tags += values.value.tags.orEmpty() }
            }
        }
        val failed = read(libraries)
        // 一个也没读出来，多半是连不上，不用再问
        if (failed.size < libraries.size) read(failed) else failure?.let { return it }
        return ServerResult.Success(tags.toList())
    }

    /** 可能有电影和剧集的媒体库，和各自列的是哪一种。 */
    private suspend fun titleLibraries(session: Session): ServerResult<List<Pair<String, BrowseKind>>> =
        call(session) { api ->
            val views = api.userViewApi.getUserViews(session.userUuid, includeHidden = false).content
            ServerResult.Success(
                views.items.map { it.toMediaLibrary(session.server.baseUrl) }.mapNotNull { library ->
                    when (library.type) {
                        LibraryType.MOVIES -> BrowseKind.MOVIES
                        LibraryType.TV_SHOWS -> BrowseKind.TV_SHOWS
                        LibraryType.MIXED -> BrowseKind.ALL_TITLES
                        else -> null
                    }?.let { library.id to it }
                },
            )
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
