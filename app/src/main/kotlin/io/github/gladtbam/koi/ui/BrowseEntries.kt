package io.github.gladtbam.koi.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.feature.detail.AfterPlayScreen
import io.github.gladtbam.koi.feature.detail.DetailScreen
import io.github.gladtbam.koi.feature.detail.PersonScreen
import io.github.gladtbam.koi.feature.home.HomeScreen
import io.github.gladtbam.koi.feature.library.CalendarScreen
import io.github.gladtbam.koi.feature.library.FacetsScreen
import io.github.gladtbam.koi.feature.library.LibraryScreen
import io.github.gladtbam.koi.feature.library.WatchHistoryScreen
import io.github.gladtbam.koi.feature.search.SearchScreen
import io.github.gladtbam.koi.navigation.AfterPlayKey
import io.github.gladtbam.koi.navigation.FacetsKey
import io.github.gladtbam.koi.navigation.HomeKey
import io.github.gladtbam.koi.navigation.ItemDetailKey
import io.github.gladtbam.koi.navigation.LibraryKey
import io.github.gladtbam.koi.navigation.LibrarySearchKey
import io.github.gladtbam.koi.navigation.PersonKey
import io.github.gladtbam.koi.navigation.SearchKey
import io.github.gladtbam.koi.navigation.UpcomingKey
import io.github.gladtbam.koi.navigation.WatchHistoryKey

/** 左侧导航里有的几页：首页、搜索、观看历史和媒体库，以及媒体库里的分类和播出日历。 */
internal fun EntryProviderScope<NavKey>.browseEntries(
    backStack: MutableList<NavKey>,
    side: SideNavigation,
    menu: CardMenu,
    libraries: () -> List<MediaLibrary>,
    onPlay: (PlaybackRequest) -> Unit,
    guardSignOut: (() -> Unit) -> Unit,
    onOtherItemClick: (account: String, item: MediaItem) -> Unit,
) {
    entry<HomeKey> {
        side.Page(TopLevel.Home) {
            HomeScreen(
                onItemClick = { backStack.openMediaItem(it) },
                onItemMenu = menu::open,
                onOpenRow = { backStack.openRow(it) },
                onPlay = onPlay,
                guardSignOut = guardSignOut,
            )
        }
    }
    entry<SearchKey> {
        side.Page(TopLevel.Search) {
            SearchScreen(
                onItemClick = { backStack.openMediaItem(it) },
                onItemMenu = { menu.open(it) },
                onOtherItemClick = onOtherItemClick,
                onOpenPerson = { backStack.openPerson(it) },
                onOpenFacet = { backStack.openFacet(it) },
            )
        }
    }
    entry<LibrarySearchKey> { key ->
        val resources = LocalResources.current
        SearchScreen(
            libraryId = key.libraryId,
            libraryName = key.libraryName,
            kind = key.kind,
            onItemClick = { backStack.openMediaItem(it) },
            onItemMenu = { menu.open(it) },
            onOtherItemClick = onOtherItemClick,
            onOpenPerson = { backStack.openPerson(it) },
            onOpenFacet = {
                val title = resources.joinWithDot(listOf(it.name, key.libraryName))
                backStack.openLibraryFacet(key.libraryId, key.kind, it, title)
            },
        )
    }
    entry<WatchHistoryKey> {
        side.Page(TopLevel.History) {
            WatchHistoryScreen(
                onOpenItem = { backStack.openItem(it) },
                onItemMenu = { menu.open(it, inHistory = true) },
            )
        }
    }
    entry<LibraryKey> { key ->
        val screen = @Composable {
            LibraryScreen(
                parentId = key.parentId,
                kind = key.kind,
                title = libraries().nameOf(key),
                landscape = key.landscape,
                facet = key.facet,
                opened = key.opened,
                inFolders = key.inFolders,
                listName = key.listName ?: libraries().nameOf(key),
                canAddToHome = !key.topLevel,
                onItemClick = { item, inFolders -> backStack.openLibraryItem(key, item, inFolders) },
                onItemMenu = { menu.open(it) },
                onSearch = if (key.topLevel) {
                    { backStack.openOnce(LibrarySearchKey(key.parentId, libraries().nameOf(key), key.kind)) }
                } else {
                    null
                },
                onOpenUpcoming = { backStack.openOnce(UpcomingKey(key.parentId, libraries().nameOf(key))) },
                onOpenFacets = { backStack.openOnce(FacetsKey(key.parentId, libraries().nameOf(key), key.kind)) },
            )
        }
        if (key.topLevel) side.Page(TopLevel.Library(key.parentId), screen) else screen()
    }
    entry<FacetsKey> { key ->
        val resources = LocalResources.current
        FacetsScreen(
            libraryId = key.libraryId,
            libraryName = key.libraryName,
            kind = key.kind,
            onOpenFacet = {
                val title = resources.joinWithDot(listOf(it.name, key.libraryName))
                backStack.openLibraryFacet(key.libraryId, key.kind, it, title)
            },
        )
    }
    entry<UpcomingKey> { key ->
        CalendarScreen(
            libraryId = key.libraryId,
            libraryName = key.libraryName,
            onOpenItem = { backStack.openItem(it) },
            onItemMenu = { menu.open(it) },
        )
    }
}

/** 一部作品、一个人物的页面，以及播完后的“接着看什么”。 */
internal fun EntryProviderScope<NavKey>.titleEntries(
    backStack: MutableList<NavKey>,
    menu: CardMenu,
    onPlay: (PlaybackRequest) -> Unit,
) {
    entry<ItemDetailKey> { key ->
        DetailScreen(
            itemId = key.itemId,
            onPlay = onPlay,
            onOpenItem = { backStack.openItem(it) },
            onOpenPerson = { backStack.openPerson(it) },
            onOpenFacet = { backStack.openFacet(it) },
            onItemMenu = { menu.open(it) },
            onDeleted = { backStack.remove(key) },
        )
    }
    entry<PersonKey> { key ->
        PersonScreen(personId = key.personId, onOpenItem = { backStack.openItem(it) })
    }
    entry<AfterPlayKey> { key ->
        AfterPlayScreen(
            titleId = key.titleId,
            name = key.name,
            onOpenItem = { backStack.openItem(it) },
            onNothing = { backStack.remove(key) },
        )
    }
}
