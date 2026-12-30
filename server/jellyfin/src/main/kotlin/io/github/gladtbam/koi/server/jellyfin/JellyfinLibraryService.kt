package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.BrowseLibrary
import io.github.gladtbam.koi.core.model.HomeLibrary
import io.github.gladtbam.koi.core.model.ItemLibrary
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.SearchLibrary
import io.github.gladtbam.koi.core.model.SeriesLibrary
import javax.inject.Inject
import javax.inject.Singleton

/** 媒体库的各部分分别实现，见 [MediaLibraryService]。 */
@Singleton
internal class JellyfinLibraryService @Inject constructor(clients: JellyfinClients) :
    MediaLibraryService,
    HomeLibrary by JellyfinHomeLibrary(clients),
    BrowseLibrary by JellyfinBrowseLibrary(clients),
    SeriesLibrary by JellyfinSeriesLibrary(clients),
    SearchLibrary by JellyfinSearchLibrary(clients),
    ItemLibrary by JellyfinItemLibrary(clients)
