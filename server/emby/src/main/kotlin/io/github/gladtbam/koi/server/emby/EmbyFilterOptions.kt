package io.github.gladtbam.koi.server.emby

import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.FilterOptions
import io.github.gladtbam.koi.core.model.Genre
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.Studio
import io.github.gladtbam.koi.core.model.TitleFacet
import io.github.gladtbam.koi.core.model.orNull
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** 一个媒体库可以按哪些条件筛选。 */
internal class EmbyFilterOptions(http: EmbyHttp) : EmbyLibraryPart(http) {

    suspend fun options(session: Session, parentId: String, kind: BrowseKind): ServerResult<FilterOptions> =
        coroutineScope {
            // 分辨率、字幕和音轨记在单集上，剧集本身没有，按它们筛剧集什么也列不出来
            val ofFiles = kind == BrowseKind.MOVIES
            fun optional(path: String, extra: Map<String, Any?> = emptyMap()) =
                async { filterValues(session, path, parentId, kind, extra).orNull().orEmpty() }
            val years = optional("/Years")
            val tags = optional("/Tags")
            val studios = optional("/Studios")
            val ratings = optional("/OfficialRatings")
            val languages = if (ofFiles) optional("/StreamLanguages", mapOf("StreamType" to "Audio")) else null
            when (val genres = filterValues(session, "/Genres", parentId, kind)) {
                is ServerResult.Failure -> genres
                is ServerResult.Success -> ServerResult.Success(
                    FilterOptions(
                        genres = genres.value.map { (id, name) -> Genre(id, name) },
                        years = years.await().mapNotNull { (_, name) -> name.toIntOrNull() }.sortedDescending(),
                        tags = tags.await().map { (_, name) -> name },
                        studios = studios.await().map { (id, name) -> Studio(id, name) },
                        officialRatings = ratings.await().map { (_, name) -> name },
                        supports4k = ofFiles,
                        supportsSubtitles = ofFiles,
                        audioLanguages = languages?.await().orEmpty().map { (_, code) -> code },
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
    ): ServerResult<List<TitleFacet>> {
        val path = when (type) {
            TitleFacet.Kind.GENRE -> "/Genres"
            TitleFacet.Kind.STUDIO -> "/Studios"
            TitleFacet.Kind.TAG -> "/Tags"
        }
        return when (val found = filterValues(session, path, libraryId, kind)) {
            is ServerResult.Failure -> found
            is ServerResult.Success -> ServerResult.Success(
                when (type) {
                    TitleFacet.Kind.GENRE -> TitleFacet.of(genres = found.value.map { (id, name) -> Genre(id, name) })
                    TitleFacet.Kind.STUDIO ->
                        TitleFacet.of(studios = found.value.map { (id, name) -> Studio(id, name) })
                    TitleFacet.Kind.TAG -> TitleFacet.of(tags = found.value.map { (_, name) -> name })
                },
            )
        }
    }

    /** 类型、年份、标签、制作公司和分级的接口都一样，返回 ID 和名称，按名称排序。 */
    private suspend fun filterValues(
        session: Session,
        path: String,
        parentId: String?,
        kind: BrowseKind,
        extra: Map<String, Any?> = emptyMap(),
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
            ) + extra,
        )
        val values = EmbyJson.decodeFromString<NamedValuesDto>(body).items
        ServerResult.Success(
            values.mapNotNull { value -> value.name?.ifBlank { null }?.let { value.id?.content.orEmpty() to it } },
        )
    }
}

/** 媒体库页列出哪几类条目；按文件夹浏览时不限。 */
internal fun BrowseKind.itemTypes(): String? = when (this) {
    BrowseKind.MOVIES -> "Movie"
    BrowseKind.TV_SHOWS -> "Series"
    BrowseKind.COLLECTIONS -> "BoxSet"
    BrowseKind.ALL_TITLES -> "Movie,Series"
    BrowseKind.FAVORITES -> FAVORITE_TYPES
    BrowseKind.FOLDER -> null
}
