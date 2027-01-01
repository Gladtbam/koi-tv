package io.github.gladtbam.koi.di

import io.github.gladtbam.koi.core.model.AddedItem
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseName
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.FacetCount
import io.github.gladtbam.koi.core.model.FilmPart
import io.github.gladtbam.koi.core.model.FilterOptions
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.ItemPage
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MissingEpisode
import io.github.gladtbam.koi.core.model.Person
import io.github.gladtbam.koi.core.model.PersonDetail
import io.github.gladtbam.koi.core.model.SearchCategory
import io.github.gladtbam.koi.core.model.SearchName
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.UpcomingEpisode
import io.github.gladtbam.koi.core.model.WatchHistoryPage
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/** 读取媒体库：交给 [Session] 那种服务器的实现。 */
@Singleton
internal class RoutingMediaLibraryService @Inject constructor(
    private val services: Map<String, @JvmSuppressWildcards Provider<MediaLibraryService>>,
) : MediaLibraryService {
    private fun of(session: Session) = services.of(session.server.type)

    override suspend fun libraries(session: Session): ServerResult<List<MediaLibrary>> = of(session).libraries(session)

    override suspend fun resumeItems(session: Session, limit: Int): ServerResult<List<MediaItem>> =
        of(session).resumeItems(session, limit)

    override suspend fun nextUp(session: Session, limit: Int): ServerResult<List<MediaItem>> =
        of(session).nextUp(session, limit)

    override suspend fun suggestions(session: Session, limit: Int): ServerResult<List<MediaItem>> =
        of(session).suggestions(session, limit)

    override suspend fun randomBackdrops(
        session: Session,
        limit: Int,
        libraryId: String?,
    ): ServerResult<List<MediaItem>> = of(session).randomBackdrops(session, limit, libraryId)

    override suspend fun favorites(session: Session, limit: Int): ServerResult<List<MediaItem>> =
        of(session).favorites(session, limit)

    override suspend fun setFavorite(session: Session, itemId: String, favorite: Boolean): ServerResult<Unit> =
        of(session).setFavorite(session, itemId, favorite)

    override suspend fun setPlayed(session: Session, itemId: String, played: Boolean): ServerResult<Unit> =
        of(session).setPlayed(session, itemId, played)

    override suspend fun removeFromResume(session: Session, itemId: String): ServerResult<Unit> =
        of(session).removeFromResume(session, itemId)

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
    ): ServerResult<ItemPage> = of(session)
        .browse(session, parentId, kind, sort, filter, startIndex, limit, details, reversed, foldersFirst)

    override suspend fun browseNames(
        session: Session,
        parentId: String,
        kind: BrowseKind,
        sort: BrowseSort,
        filter: BrowseFilter,
        reversed: Boolean,
        foldersFirst: Boolean,
    ): ServerResult<List<BrowseName>> =
        of(session).browseNames(session, parentId, kind, sort, filter, reversed, foldersFirst)

    override suspend fun filterOptions(
        session: Session,
        parentId: String,
        kind: BrowseKind,
    ): ServerResult<FilterOptions> = of(session).filterOptions(session, parentId, kind)

    override suspend fun facetCounts(
        session: Session,
        parentId: String,
        kind: BrowseKind,
    ): ServerResult<List<FacetCount>> = of(session).facetCounts(session, parentId, kind)

    override suspend fun upcomingEpisodes(
        session: Session,
        libraryId: String,
        limit: Int,
    ): ServerResult<List<UpcomingEpisode>> = of(session).upcomingEpisodes(session, libraryId, limit)

    override suspend fun airedEpisodes(
        session: Session,
        libraryId: String,
        from: LocalDate,
        to: LocalDate,
        limit: Int,
    ): ServerResult<List<UpcomingEpisode>> = of(session).airedEpisodes(session, libraryId, from, to, limit)

    override suspend fun watchHistory(session: Session, startIndex: Int, limit: Int): ServerResult<WatchHistoryPage> =
        of(session).watchHistory(session, startIndex, limit)

    override suspend fun recentlyAdded(session: Session, limit: Int): ServerResult<List<AddedItem>> =
        of(session).recentlyAdded(session, limit)

    override suspend fun latestItems(
        session: Session,
        library: MediaLibrary,
        limit: Int,
    ): ServerResult<List<MediaItem>> = of(session).latestItems(session, library, limit)

    override suspend fun itemDetail(session: Session, itemId: String): ServerResult<ItemDetail> =
        of(session).itemDetail(session, itemId)

    override suspend fun seasons(session: Session, seriesId: String): ServerResult<List<MediaItem>> =
        of(session).seasons(session, seriesId)

    override suspend fun episodes(session: Session, seriesId: String, seasonId: String): ServerResult<List<MediaItem>> =
        of(session).episodes(session, seriesId, seasonId)

    override suspend fun missingEpisodes(session: Session, seriesId: String): ServerResult<List<MissingEpisode>> =
        of(session).missingEpisodes(session, seriesId)

    override suspend fun seriesNextUp(session: Session, seriesId: String): ServerResult<MediaItem?> =
        of(session).seriesNextUp(session, seriesId)

    override suspend fun nextEpisode(session: Session, seriesId: String, episodeId: String): ServerResult<MediaItem?> =
        of(session).nextEpisode(session, seriesId, episodeId)

    override suspend fun previousEpisode(
        session: Session,
        seriesId: String,
        episodeId: String,
    ): ServerResult<MediaItem?> = of(session).previousEpisode(session, seriesId, episodeId)

    override suspend fun search(
        session: Session,
        query: String,
        category: SearchCategory,
        limit: Int,
        libraryId: String?,
    ): ServerResult<List<MediaItem>> = of(session).search(session, query, category, limit, libraryId)

    override suspend fun searchPeople(session: Session, query: String, limit: Int): ServerResult<List<Person>> =
        of(session).searchPeople(session, query, limit)

    override suspend fun searchNames(session: Session, libraryId: String?): ServerResult<List<SearchName>> =
        of(session).searchNames(session, libraryId)

    override suspend fun itemsByIds(session: Session, ids: List<String>): ServerResult<List<MediaItem>> =
        of(session).itemsByIds(session, ids)

    override suspend fun person(session: Session, personId: String): ServerResult<PersonDetail> =
        of(session).person(session, personId)

    override suspend fun personItems(session: Session, personId: String, limit: Int): ServerResult<List<MediaItem>> =
        of(session).personItems(session, personId, limit)

    override suspend fun collections(session: Session): ServerResult<List<MediaItem>> = of(session).collections(session)

    override suspend fun collectionItemIds(session: Session, collectionId: String): ServerResult<List<String>> =
        of(session).collectionItemIds(session, collectionId)

    override suspend fun similarItems(session: Session, itemId: String, limit: Int): ServerResult<List<MediaItem>> =
        of(session).similarItems(session, itemId, limit)

    override suspend fun extras(session: Session, itemId: String): ServerResult<List<MediaItem>> =
        of(session).extras(session, itemId)

    override suspend fun additionalParts(session: Session, itemId: String): ServerResult<List<FilmPart>> =
        of(session).additionalParts(session, itemId)

    override suspend fun deleteItem(session: Session, itemId: String): ServerResult<Unit> =
        of(session).deleteItem(session, itemId)

    override suspend fun deletePaths(session: Session, itemId: String): ServerResult<List<String>> =
        of(session).deletePaths(session, itemId)

    override suspend fun refreshLibraries(session: Session): ServerResult<Unit> = of(session).refreshLibraries(session)

    override suspend fun refreshMetadata(session: Session, item: MediaItem, replaceAll: Boolean): ServerResult<Unit> =
        of(session).refreshMetadata(session, item, replaceAll)
}
