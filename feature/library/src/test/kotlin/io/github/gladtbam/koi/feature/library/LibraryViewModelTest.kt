package io.github.gladtbam.koi.feature.library

import io.github.gladtbam.koi.core.data.CustomHomeRow
import io.github.gladtbam.koi.core.data.HomeLayout
import io.github.gladtbam.koi.core.data.HomeLayoutRepository
import io.github.gladtbam.koi.core.data.HomeRowView
import io.github.gladtbam.koi.core.data.LibraryLayout
import io.github.gladtbam.koi.core.data.LibraryView
import io.github.gladtbam.koi.core.data.LibraryViewRepository
import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.FilterOptions
import io.github.gladtbam.koi.core.model.Genre
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PlayedFilter
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.TitleFacet
import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import io.github.gladtbam.koi.core.testing.showing
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class LibraryViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val service = FakeMediaLibraryService()
    private val sessions = FakeSessionRepository()
    private val playbackEvents = PlaybackEvents()

    private val posterSize = FakePosterSize()

    /** 存在内存里的首页布局，只有一个账号。 */
    private val homeLayout = MutableStateFlow(HomeLayout())
    private val homeLayouts = object : HomeLayoutRepository {
        override fun layout(accountKey: String) = homeLayout

        override suspend fun update(accountKey: String, transform: (HomeLayout) -> HomeLayout) =
            homeLayout.update(transform)
    }

    private val views = mutableMapOf<String, LibraryView>()
    private val libraryViews = object : LibraryViewRepository {
        override suspend fun view(accountKey: String, parentId: String) =
            views["$accountKey $parentId"] ?: LibraryView()

        override suspend fun remember(accountKey: String, parentId: String, view: LibraryView) {
            views["$accountKey $parentId"] = view
        }
    }

    private fun viewModel(
        kind: BrowseKind = BrowseKind.MOVIES,
        facet: TitleFacet? = null,
        parentId: String = "lib-1",
        opened: HomeRowView? = null,
        inFolders: Boolean = false,
    ) = LibraryViewModel(
        parentId, kind, facet, opened, inFolders, sessions, service, playbackEvents, DirectJumpIndexBuilder(),
        homeLayouts, libraryViews, posterSize,
    )
        .also { showing(it.uiState) }

    private fun LibraryViewModel.items(): LibraryContent.Items = uiState.value.content as LibraryContent.Items

    private fun movies(count: Int, prefix: String = "m") = (1..count).map { item("$prefix$it") }

    @Test
    fun `先读第一页，按名称排序`() = runTest {
        service.items = movies(150)
        val content = viewModel(BrowseKind.TV_SHOWS).items()

        assertEquals(listOf(BrowseRequest("lib-1", BrowseKind.TV_SHOWS, BrowseSort.NAME, 0, 60)), service.requests)
        assertEquals(60, content.items.size)
        assertEquals(150, content.totalCount)
        assertTrue(content.hasMore)
    }

    @Test
    fun `再进来时用上次选的排序和筛选，第一次请求就带上`() = runTest {
        service.items = movies(3)
        val unplayed = BrowseFilter(played = PlayedFilter.UNPLAYED)
        viewModel().run {
            selectSort(BrowseSort.RATING)
            changeFilter { unplayed }
        }
        service.requests.clear()
        val again = viewModel()
        assertEquals(BrowseSort.RATING to unplayed, again.uiState.value.run { sort to filter })
        assertEquals(
            listOf(BrowseRequest("lib-1", BrowseKind.MOVIES, BrowseSort.RATING, 0, 60, unplayed)),
            service.requests,
        )

        // 看同类的页面不记，也不受影响
        val facet = viewModel(BrowseKind.ALL_TITLES, TitleFacet(TitleFacet.Kind.GENRE, "7", "悬疑"))
        assertEquals(BrowseSort.NAME, facet.uiState.value.sort)
        facet.selectSort(BrowseSort.YEAR)
        assertEquals(1, views.size)

        again.changeFilter { BrowseFilter() }
        assertEquals(LibraryView(BrowseSort.RATING), views.values.single())
    }

    @Test
    fun `换成列表时从头重读，带上简介，下次进来还是列表`() = runTest {
        service.items = movies(150)
        val viewModel = viewModel()
        viewModel.changeView { it.copy(layout = LibraryLayout.LIST) }
        viewModel.loadMore()
        assertEquals(listOf(0 to false, 0 to true, 60 to true), service.requests.map { it.startIndex to it.details })
        assertEquals(LibraryView(layout = LibraryLayout.LIST), views.values.single())

        service.requests.clear()
        assertEquals(LibraryLayout.LIST, viewModel().uiState.value.view.layout)
        assertEquals(listOf(true), service.requests.map { it.details })
        playbackEvents.onUserDataChanged("m1")
        assertTrue(service.requests.all { it.details })

        // 从这个媒体库打开的同类页面也用列表，在那里换不影响媒体库
        val facet = viewModel(BrowseKind.ALL_TITLES, TitleFacet(TitleFacet.Kind.GENRE, "7", "悬疑"))
        assertEquals(LibraryLayout.LIST, facet.uiState.value.view.layout)
        facet.changeView { it.copy(layout = LibraryLayout.POSTERS) }
        assertEquals(LibraryView(layout = LibraryLayout.LIST), views.values.single())

        viewModel.changeView { it.copy(layout = LibraryLayout.POSTERS) }
        assertEquals(false, service.requests.last().details)
    }

    @Test
    fun `同一合集的电影合成一张，只有电影库整理好的列表这样问服务器`() = runTest {
        service.items = movies(3) + item("c1", MediaType.FOLDER)
        val viewModel = viewModel()
        assertEquals(null, service.requests.last().groupCollections)
        assertTrue("没选过，服务器自己合了", viewModel.uiState.value.grouped)

        viewModel.changeView { it.copy(groupCollections = false) }
        assertEquals(false, service.requests.last().groupCollections)
        assertFalse(viewModel.uiState.value.grouped)
        viewModel.changeView { it.copy(groupCollections = true) }
        assertEquals(
            listOf(true, true),
            listOf(service.requests, service.nameRequests).map { it.last().groupCollections },
        )

        // 下次进来照旧；按文件夹看时列的是文件夹，不合
        service.requests.clear()
        val again = viewModel()
        assertEquals(true, service.requests.single().groupCollections)
        again.selectFolders(true)
        assertEquals("服务器自己设置了合也不合", false, service.requests.last().groupCollections)
        again.selectFolders(false)
        viewModel(BrowseKind.TV_SHOWS)
        assertEquals(null, service.requests.last().groupCollections)
    }

    @Test
    fun `从详情页打开的同类页面不属于哪个媒体库，单独记住布局，不记排序`() = runTest {
        val facet = TitleFacet(TitleFacet.Kind.GENRE, "7", "悬疑")
        val first = viewModel(BrowseKind.ALL_TITLES, facet, parentId = "")
        first.selectSort(BrowseSort.YEAR)
        assertEquals(LibraryView(), views.values.single())
        first.changeView { it.copy(layout = LibraryLayout.LIST) }
        assertEquals(
            LibraryView(layout = LibraryLayout.LIST),
            viewModel(BrowseKind.ALL_TITLES, facet, parentId = "").uiState.value.view,
        )
        assertEquals(LibraryLayout.POSTERS, viewModel().uiState.value.view.layout)
    }

    @Test
    fun `选了筛选再加到首页，筛选也带过去，换一种筛选是另一行`() = runTest {
        val viewModel = viewModel(BrowseKind.TV_SHOWS)
        viewModel.changeFilter { BrowseFilter(genreIds = setOf("g1", "g2")) }
        viewModel.toggleHomeRow("悬疑或推理", "动画", landscape = false)
        assertTrue(viewModel.onHome.value)
        assertEquals(
            HomeRowView(filter = BrowseFilter(genreIds = setOf("g1", "g2"))),
            homeLayout.value.customRows.single().view,
        )

        viewModel.selectSort(BrowseSort.RATING)
        assertFalse(viewModel.onHome.value)
        viewModel.toggleHomeRow("按评分", "动画", landscape = false)
        assertEquals(listOf("悬疑或推理", "按评分"), homeLayout.value.customRows.map { it.name })
        // 打开这一行后又改了筛选时，标题从这个名字另外写
        assertEquals(listOf("动画", "动画"), homeLayout.value.customRows.map { it.listName })
    }

    @Test
    fun `正用横图看着的加到首页也用横图，本来就是横图的不用记`() = runTest {
        val viewModel = viewModel(BrowseKind.TV_SHOWS)
        viewModel.changeView { it.copy(layout = LibraryLayout.LANDSCAPE) }
        viewModel.toggleHomeRow("动画", "动画", landscape = false)
        assertEquals(setOf("custom-lib-1"), homeLayout.value.landscapeRows)
        viewModel.toggleHomeRow("动画", "动画", landscape = false)
        assertEquals(emptySet<String>(), homeLayout.value.landscapeRows)
        viewModel.toggleHomeRow("家庭视频", "家庭视频", landscape = true)
        assertEquals(emptySet<String>(), homeLayout.value.landscapeRows)
    }

    @Test
    fun `从首页的一行打开，照那一行列，改了也不影响媒体库上次选的`() = runTest {
        viewModel(BrowseKind.TV_SHOWS).selectSort(BrowseSort.YEAR)
        val before = views.toMap()
        val row = HomeRowView(BrowseSort.RATING, BrowseFilter(PlayedFilter.UNPLAYED))
        val viewModel = viewModel(BrowseKind.TV_SHOWS, opened = row)
        assertEquals(LibraryView(row.sort, row.filter, groupCollections = false), viewModel.uiState.value.view)
        assertEquals(row.sort to row.filter, service.requests.last().let { it.sort to it.filter })
        assertEquals("服务器可能把剧集也归进合集", false, service.requests.last().groupCollections)
        viewModel.selectSort(BrowseSort.NAME)
        assertEquals(before, views)
    }

    @Test
    fun `从首页的一行打开的电影库不合，新加的电影才和那一行一样排在前面`() = runTest {
        viewModel().changeView { it.copy(groupCollections = true) }
        val opened = viewModel(opened = HomeRowView(BrowseSort.DATE_ADDED))
        assertEquals(false, service.requests.last().groupCollections)
        assertFalse(opened.uiState.value.grouped)
        assertEquals("媒体库的不变", true, views.values.single().groupCollections)
    }

    @Test
    fun `加到首页成为一行，再按一次去掉`() = runTest {
        val facet = TitleFacet(TitleFacet.Kind.GENRE, "7", "悬疑")
        val viewModel = viewModel(BrowseKind.ALL_TITLES, facet)
        assertFalse(viewModel.onHome.value)

        viewModel.toggleHomeRow("悬疑", "动画", landscape = false)
        assertTrue(viewModel.onHome.value)
        assertEquals(
            listOf(CustomHomeRow("lib-1", "悬疑", BrowseKind.ALL_TITLES, facet = facet)),
            homeLayout.value.customRows,
        )

        viewModel.toggleHomeRow("悬疑", "动画", landscape = false)
        assertFalse(viewModel.onHome.value)
        assertEquals(HomeLayout(), homeLayout.value)
    }

    @Test
    fun `按文件夹浏览时点进来的文件夹，加到首页后文件夹也在前`() = runTest {
        viewModel(BrowseKind.FOLDER, parentId = "folder", inFolders = true)
            .toggleHomeRow("动画", "动画", landscape = false)
        assertEquals(
            listOf(CustomHomeRow("folder", "动画", BrowseKind.FOLDER, inFolders = true)),
            homeLayout.value.customRows,
        )
    }

    @Test
    fun `看同类时每次都带上这一类，另外选的条件加在上面`() = runTest {
        service.items = movies(150)
        val viewModel = viewModel(BrowseKind.ALL_TITLES, TitleFacet(TitleFacet.Kind.STUDIO, "7", "某公司"))
        // 这一类不算用户选的筛选条件，“清除筛选”清不掉它
        assertFalse(viewModel.uiState.value.filter.isActive)

        viewModel.changeFilter { BrowseFilter(played = PlayedFilter.UNPLAYED) }
        viewModel.loadMore()
        viewModel.changeFilter { BrowseFilter() }

        val base = BrowseFilter(studioIds = setOf("7"))
        val narrowed = base.copy(played = PlayedFilter.UNPLAYED)
        assertEquals(listOf(base, narrowed, narrowed, base), service.requests.map { it.filter })
        assertEquals(listOf(base, narrowed, base), service.nameRequests.map { it.filter })
        assertEquals(0, service.optionRequests)
    }

    @Test
    fun `接着往后读，后面的每页多读一些，读完就不再请求`() = runTest {
        service.items = movies(300)
        val viewModel = viewModel()

        viewModel.loadMore()
        viewModel.loadMore()
        assertEquals(listOf(0 to 60, 60 to 180, 240 to 180), service.requests.map { it.startIndex to it.limit })
        assertEquals(300, viewModel.items().items.size)
        assertFalse(viewModel.items().hasMore)

        viewModel.loadMore()
        assertEquals(3, service.requests.size)
    }

    @Test
    fun `换排序从头重读，再选同一种就反过来`() = runTest {
        service.items = movies(150)
        val viewModel = viewModel()
        viewModel.loadMore()

        viewModel.selectSort(BrowseSort.DATE_ADDED)
        assertEquals(BrowseSort.DATE_ADDED, viewModel.uiState.value.sort)
        assertEquals(BrowseRequest("lib-1", BrowseKind.MOVIES, BrowseSort.DATE_ADDED, 0, 60), service.requests.last())
        assertEquals(60, viewModel.items().items.size)

        viewModel.selectSort(BrowseSort.DATE_ADDED)
        val reversed = BrowseRequest("lib-1", BrowseKind.MOVIES, BrowseSort.DATE_ADDED, 0, 60, reversed = true)
        assertEquals(reversed, service.requests.last())
        viewModel.selectSort(BrowseSort.DATE_ADDED)
        assertEquals(reversed.copy(reversed = false), service.requests.last())

        // 换成别的排序，总是从平常的方向开始
        viewModel.selectSort(BrowseSort.DATE_ADDED)
        viewModel.selectSort(BrowseSort.RATING)
        assertFalse(viewModel.uiState.value.view.reversed)
    }

    @Test
    fun `反过来的排序下次还在，也能加到首页`() = runTest {
        service.items = movies(3)
        viewModel().run { repeat(2) { selectSort(BrowseSort.YEAR) } }

        val again = viewModel()
        assertEquals(LibraryView(BrowseSort.YEAR, reversed = true), again.uiState.value.view)
        assertTrue(service.requests.last().reversed)
        assertEquals(HomeRowView(BrowseSort.YEAR, reversed = true), again.uiState.value.view.forHome)
    }

    @Test
    fun `按文件夹看时只列一层，去掉文件夹里用不上的筛选和排序`() = runTest {
        service.items = movies(3)
        val viewModel = viewModel()
        viewModel.changeFilter { BrowseFilter(PlayedFilter.UNPLAYED, setOf("g"), year = 2020) }
        viewModel.selectSort(BrowseSort.RUNTIME)

        viewModel.selectFolders(true)
        val unplayed = BrowseFilter(PlayedFilter.UNPLAYED)
        assertEquals(
            BrowseRequest(
                "lib-1",
                BrowseKind.FOLDER,
                BrowseSort.NAME,
                0,
                60,
                unplayed,
                foldersFirst = true,
                groupCollections = false,
            ),
            service.requests.last(),
        )

        // 下次进来照旧，换回去又是整个库
        val again = viewModel()
        assertTrue(again.uiState.value.view.folders)
        again.selectFolders(false)
        assertEquals(BrowseKind.MOVIES, service.requests.last().kind)
    }

    @Test
    fun `文件夹只在按文件夹浏览时排在前面，合集里不分先后，字母跳转的名单也一样`() = runTest {
        service.items = movies(3)
        viewModel(BrowseKind.FOLDER).selectSort(BrowseSort.YEAR)
        assertEquals(listOf(false, false), service.requests.map { it.foldersFirst })
        val sorts = listOf(BrowseSort.NAME, BrowseSort.YEAR)
        assertEquals(sorts.map { NameRequest(it, BrowseFilter()) }, service.nameRequests)

        viewModel(BrowseKind.FOLDER, parentId = "folder", inFolders = true).selectSort(BrowseSort.NAME)
        assertEquals(listOf(true, true), service.requests.drop(2).map { it.foldersFirst })
        assertEquals(
            NameRequest(
                BrowseSort.NAME,
                BrowseFilter(),
                reversed = true,
                foldersFirst = true,
                groupCollections = false,
            ),
            service.nameRequests.last(),
        )
    }

    @Test
    fun `打不开的条目不显示，但下一页从服务器的位置接着读`() = runTest {
        service.items = movies(59) + item("song", MediaType.OTHER) + movies(10, prefix = "n")
        val viewModel = viewModel(BrowseKind.FOLDER)
        assertEquals(59, viewModel.items().items.size)

        viewModel.loadMore()
        assertEquals(60, service.requests.last().startIndex)
        assertEquals(69, viewModel.items().items.size)
    }

    @Test
    fun `没有内容或者全是打不开的条目时显示为空`() = runTest {
        assertEquals(LibraryContent.Empty, viewModel().uiState.value.content)

        service.items = listOf(item("song", MediaType.OTHER), item("photo", MediaType.OTHER))
        assertEquals(LibraryContent.Empty, viewModel(BrowseKind.FOLDER).uiState.value.content)
    }

    @Test
    fun `一页全是打不开的条目，读完后面也没有内容时显示为空`() = runTest {
        service.items = (1..60).map { item("song$it", MediaType.OTHER) } + item("last", MediaType.OTHER)
        val viewModel = viewModel(BrowseKind.FOLDER)
        assertTrue(viewModel.items().items.isEmpty())

        viewModel.loadMore()
        assertEquals(LibraryContent.Empty, viewModel.uiState.value.content)
    }

    @Test
    fun `服务器报的总数偏大时读到空页就停`() = runTest {
        service.items = movies(70)
        service.reportedTotal = 200
        val viewModel = viewModel()

        viewModel.loadMore()
        viewModel.loadMore()
        assertEquals(70, viewModel.items().items.size)
        assertFalse(viewModel.items().hasMore)

        viewModel.loadMore()
        assertEquals(3, service.requests.size)
    }

    @Test
    fun `前后两页有重复的条目时只保留一个`() = runTest {
        service.items = movies(60) + movies(5)
        val viewModel = viewModel()
        viewModel.loadMore()
        assertEquals(60, viewModel.items().items.size)
    }

    @Test
    fun `第一页读取失败显示错误，重试后显示内容`() = runTest {
        service.items = movies(3)
        service.failures += ServerError.UNREACHABLE
        val viewModel = viewModel()
        assertEquals(LibraryContent.Error(ServerError.UNREACHABLE), viewModel.uiState.value.content)

        viewModel.retry()
        assertEquals(3, viewModel.items().items.size)
    }

    @Test
    fun `下一页读取失败后不自动重读，点重试才读`() = runTest {
        service.items = movies(100)
        val viewModel = viewModel()
        service.failures += ServerError.UNREACHABLE

        viewModel.loadMore()
        assertTrue(viewModel.items().loadMoreFailed)
        assertEquals(60, viewModel.items().items.size)

        viewModel.loadMore()
        assertEquals(2, service.requests.size)

        viewModel.retryLoadMore()
        assertFalse(viewModel.items().loadMoreFailed)
        assertEquals(100, viewModel.items().items.size)
    }

    @Test
    fun `令牌失效时退出登录`() = runTest {
        service.failures += ServerError.SESSION_EXPIRED
        viewModel()
        assertNull(sessions.active)
    }

    @Test
    fun `播放结束后重读已经显示的内容，失败时保留原来的`() = runTest {
        service.items = movies(100)
        val viewModel = viewModel()
        viewModel.loadMore()

        service.items = listOf(item("new")) + movies(100)
        playbackEvents.onUserDataChanged("m1")
        assertEquals(BrowseRequest("lib-1", BrowseKind.MOVIES, BrowseSort.NAME, 0, 100), service.requests.last())
        assertEquals("new", viewModel.items().items.first().id)

        service.failures += ServerError.UNREACHABLE
        playbackEvents.onUserDataChanged("m1")
        assertEquals("new", viewModel.items().items.first().id)
    }

    // ---- 别处引起的变化 ----

    @Test
    fun `媒体库里多了几部时后台重读，到底时最后几部不会被挤掉`() = runTest {
        service.items = movies(70)
        val viewModel = viewModel()
        viewModel.loadMore()

        service.items = movies(3, "new") + movies(70)
        playbackEvents.onServerChanged()
        assertEquals(73, viewModel.items().items.size)
        // 名单也要跟着更新
        assertEquals(2, service.nameRequests.size)
    }

    @Test
    fun `打开着的空媒体库扫描到内容后显示出来，筛选后没有的不动`() = runTest {
        val viewModel = viewModel()
        val filtered = viewModel().apply { changeFilter { BrowseFilter(favoritesOnly = true) } }
        service.items = movies(3)
        service.filtered[BrowseFilter(favoritesOnly = true)] = movies(1)

        playbackEvents.onServerChanged()
        assertEquals(3, viewModel.items().items.size)
        assertEquals(3, viewModel.items().totalCount)
        assertEquals(LibraryContent.Empty, filtered.uiState.value.content)
    }

    @Test
    fun `读了很多页以后只因为自己改的刷新`() = runTest {
        service.items = movies(2_000)
        val viewModel = viewModel()
        while (viewModel.items().items.size <= 600) viewModel.loadMore()
        service.requests.clear()

        playbackEvents.onServerChanged()
        assertEquals(emptyList<BrowseRequest>(), service.requests)
        playbackEvents.onUserDataChanged("m1")
        assertEquals(1, service.requests.size)
    }

    // ---- 筛选 ----

    @Test
    fun `筛选后从头重读，同样的条件不动`() = runTest {
        service.items = movies(150)
        val viewModel = viewModel()
        viewModel.loadMore()

        viewModel.changeFilter { BrowseFilter(played = PlayedFilter.UNPLAYED) }
        val unplayed = BrowseFilter(played = PlayedFilter.UNPLAYED)
        assertEquals(unplayed, viewModel.uiState.value.filter)
        assertEquals(
            BrowseRequest("lib-1", BrowseKind.MOVIES, BrowseSort.NAME, 0, 60, unplayed),
            service.requests.last(),
        )

        viewModel.changeFilter { BrowseFilter(played = PlayedFilter.UNPLAYED) }
        assertEquals(3, service.requests.size)

        viewModel.changeFilter { unplayed.copy(genreIds = setOf("g1"), year = 2023) }
        assertEquals(BrowseFilter(PlayedFilter.UNPLAYED, setOf("g1"), year = 2023), service.requests.last().filter)

        viewModel.changeFilter { BrowseFilter() }
        assertEquals(BrowseFilter(), service.requests.last().filter)
        assertEquals(5, service.requests.size)
    }

    @Test
    fun `筛选后没有内容时显示为空`() = runTest {
        service.items = movies(10)
        service.filtered[BrowseFilter(played = PlayedFilter.PLAYED)] = emptyList()
        val viewModel = viewModel()

        viewModel.changeFilter { BrowseFilter(played = PlayedFilter.PLAYED) }
        assertEquals(LibraryContent.Empty, viewModel.uiState.value.content)

        viewModel.changeFilter { BrowseFilter() }
        assertEquals(10, viewModel.items().items.size)
    }

    @Test
    fun `电影库和剧集库读可选的筛选条件，按文件夹浏览不读`() = runTest {
        service.options = FilterOptions(genres = listOf(Genre("g1", "喜剧")), years = listOf(2024, 2023))
        assertEquals(service.options, viewModel(BrowseKind.TV_SHOWS).uiState.value.filterOptions)
        assertEquals(1, service.optionRequests)

        assertNull(viewModel(BrowseKind.FOLDER).uiState.value.filterOptions)
        assertEquals(1, service.optionRequests)
    }

    @Test
    fun `筛选条件读取失败时，打开筛选面板再读一次`() = runTest {
        service.options = FilterOptions(genres = listOf(Genre("g1", "喜剧")))
        service.optionFailures += ServerError.UNREACHABLE
        val viewModel = viewModel()
        assertNull(viewModel.uiState.value.filterOptions)
        assertTrue(viewModel.uiState.value.filterOptionsFailed)

        viewModel.loadFilterOptions()
        assertEquals(service.options, viewModel.uiState.value.filterOptions)
        assertFalse(viewModel.uiState.value.filterOptionsFailed)

        viewModel.loadFilterOptions()
        assertEquals(2, service.optionRequests)
    }

    @Test
    fun `上次选的分级已经没有了就去掉，重新列出来，也不再记着`() = runTest {
        service.items = movies(3)
        service.options = FilterOptions(genres = listOf(Genre("g1", "喜剧")), officialRatings = listOf("PG", "R"))
        val stale = BrowseFilter(played = PlayedFilter.UNPLAYED, officialRating = "PG-13")
        service.filtered[stale] = emptyList()
        viewModel().changeFilter { stale }
        val key = views.keys.single()
        assertEquals(stale, views.getValue(key).filter)

        val again = viewModel()
        val cleaned = BrowseFilter(played = PlayedFilter.UNPLAYED)
        assertEquals(cleaned, again.uiState.value.filter)
        assertEquals(3, again.items().items.size)
        assertEquals(cleaned, views.getValue(key).filter)
        assertEquals(service.options, again.uiState.value.filterOptions)
    }

    @Test
    fun `上次选的条件还在，读到可选的条件以后不重新读内容`() = runTest {
        service.items = movies(3)
        service.options = FilterOptions(officialRatings = listOf("PG-13"), supportsSubtitles = true)
        val filter = BrowseFilter(officialRating = "PG-13", hasSubtitles = true)
        viewModel().changeFilter { filter }
        service.requests.clear()

        assertEquals(filter, viewModel().uiState.value.filter)
        assertEquals(1, service.requests.size)
    }

    // ---- 字母跳转 ----

    /** 50 个 A 开头、50 个 B 开头、50 个 C 开头的条目，已经按名称排好。 */
    private fun lettered() = listOf('A', 'B', 'C').flatMap { letter ->
        (1..50).map { item("$letter$it", name = "$letter-$it") }
    }

    @Test
    fun `按名称排序时建跳转栏，换成别的排序就没有`() = runTest {
        service.items = lettered()
        val viewModel = viewModel()

        val index = viewModel.uiState.value.jumpIndex
        assertNotNull(index)
        assertEquals(listOf("A", "B", "C"), index!!.targets.keys.toList())
        assertEquals(JumpTarget("B1", 50), index.targets["B"])
        assertEquals(listOf(NameRequest(BrowseSort.NAME, BrowseFilter())), service.nameRequests)

        viewModel.selectSort(BrowseSort.RATING)
        assertNull(viewModel.uiState.value.jumpIndex)
        assertEquals(1, service.nameRequests.size)

        viewModel.selectSort(BrowseSort.NAME)
        assertNotNull(viewModel.uiState.value.jumpIndex)
    }

    @Test
    fun `按年份排序时跳转栏上是年份，只有一年的没有`() = runTest {
        service.items = (2026 downTo 2000).flatMap { year ->
            (1..4).map { item("$year-$it").copy(productionYear = year) }
        }
        val viewModel = viewModel()
        viewModel.selectSort(BrowseSort.YEAR)
        val index = viewModel.uiState.value.jumpIndex
        assertEquals((2026 downTo 2000).map { "$it" }, index!!.targets.keys.toList())
        viewModel.jumpTo(index.targets.getValue("2001"))
        assertEquals("2001-1", viewModel.uiState.value.jumpFocus?.itemId)

        service.items = service.items.map { it.copy(productionYear = 2026) }
        viewModel.changeFilter { it.copy(year = 2026) }
        assertNull(viewModel.uiState.value.jumpIndex)
    }

    @Test
    fun `合集和文件夹读简介，媒体库和同类页不读，读不到不影响浏览`() = runTest {
        service.items = listOf(item("m1"))
        service.details["box"] = about("  一个系列。 ")
        service.details["blank"] = about(" ")
        fun overview(id: String) = viewModel(BrowseKind.FOLDER, parentId = id).overview.value
        assertEquals("一个系列。", overview("box"))
        assertNull(overview("blank"))
        assertNull(overview("gone"))
        assertEquals(listOf("box", "blank", "gone"), service.detailRequests)

        // 服务器刚才连不上，恢复后再读一遍；读到过的不再读
        val later = viewModel(BrowseKind.FOLDER, parentId = "later")
        service.details["later"] = about("后来读到的。")
        later.retry()
        assertEquals("后来读到的。", later.overview.value)
        later.retry()
        assertEquals(listOf("later", "later"), service.detailRequests.drop(3))
        service.detailRequests.clear()

        viewModel(BrowseKind.MOVIES)
        viewModel(BrowseKind.ALL_TITLES, TitleFacet(TitleFacet.Kind.GENRE, "7", "悬疑"), parentId = "")
        assertEquals(0, service.detailRequests.size)
    }

    @Test
    fun `内容太少、只有一个字母或者名单读不到时没有跳转栏`() = runTest {
        service.items = lettered().take(20) + lettered().drop(50).take(5)
        assertNull(viewModel().uiState.value.jumpIndex)

        service.items = lettered().take(50)
        assertNull(viewModel().uiState.value.jumpIndex)

        service.items = lettered()
        service.namesFailure = ServerError.UNREACHABLE
        val viewModel = viewModel()
        assertNull(viewModel.uiState.value.jumpIndex)
        assertEquals(60, viewModel.items().items.size)
    }

    @Test
    fun `跳到已经读到的字母时只放焦点，不重新读`() = runTest {
        service.items = lettered()
        val viewModel = viewModel()

        viewModel.jumpTo('B')
        assertEquals("B1", viewModel.uiState.value.jumpFocus?.itemId)
        assertEquals(1, service.requests.size)

        viewModel.onJumpFocused()
        assertNull(viewModel.uiState.value.jumpFocus)

        // 连着跳到同一项也要再放一次焦点
        viewModel.jumpTo('B')
        val again = viewModel.uiState.value.jumpFocus
        viewModel.onJumpFocused()
        viewModel.jumpTo('B')
        assertTrue(viewModel.uiState.value.jumpFocus!!.serial != again!!.serial)
    }

    @Test
    fun `跳到没读到的字母时从它所在的那一页开始读两页`() = runTest {
        service.items = lettered()
        val viewModel = viewModel()

        viewModel.jumpTo('C')
        assertEquals(BrowseRequest("lib-1", BrowseKind.MOVIES, BrowseSort.NAME, 60, 120), service.requests.last())
        val content = viewModel.items()
        assertEquals(60, content.startIndex)
        assertEquals("B11", content.items.first().id)
        assertEquals(90, content.items.size)
        assertTrue(content.hasEarlier)
        assertFalse(content.hasMore)
        assertEquals("C1", viewModel.uiState.value.jumpFocus?.itemId)
    }

    @Test
    fun `往回滚时读前一页，接在前面`() = runTest {
        service.items = lettered()
        val viewModel = viewModel()
        viewModel.jumpTo('C')

        viewModel.loadEarlier()
        assertEquals(BrowseRequest("lib-1", BrowseKind.MOVIES, BrowseSort.NAME, 0, 60), service.requests.last())
        val content = viewModel.items()
        assertEquals(0, content.startIndex)
        assertEquals(150, content.items.size)
        assertEquals(lettered().map { it.id }, content.items.map { it.id })
        assertFalse(content.hasEarlier)

        viewModel.loadEarlier()
        assertEquals(3, service.requests.size)
    }

    @Test
    fun `一行 7 张时按 7 的倍数读，往回读以后卡片还在原来那一列`() = runTest {
        // 前面要有不止一页，不然从头读起，总是对得齐
        service.items = ('A'..'E').flatMap { letter -> (1..100).map { item("$letter$it", name = "$letter-$it") } }
        val viewModel = viewModel()
        viewModel.onColumns(7)
        viewModel.jumpTo('E')
        assertEquals(378, viewModel.items().startIndex)

        viewModel.loadEarlier()
        assertEquals(BrowseRequest("lib-1", BrowseKind.MOVIES, BrowseSort.NAME, 196, 182), service.requests.last())
        assertEquals(service.items.drop(196).take(3).map { it.id }, viewModel.items().items.take(3).map { it.id })
    }

    @Test
    fun `前一页读取失败后不自动重读，点重试才读`() = runTest {
        service.items = lettered()
        val viewModel = viewModel()
        viewModel.jumpTo('C')
        service.failures += ServerError.UNREACHABLE

        viewModel.loadEarlier()
        assertTrue(viewModel.items().loadEarlierFailed)
        assertEquals(60, viewModel.items().startIndex)

        viewModel.loadEarlier()
        assertEquals(3, service.requests.size)

        viewModel.retryLoadEarlier()
        assertFalse(viewModel.items().loadEarlierFailed)
        assertEquals(0, viewModel.items().startIndex)
    }

    @Test
    fun `跳到后面以后全没有了，往回读完算空的，不一直显示正在读`() = runTest {
        service.items = lettered()
        val viewModel = viewModel()
        viewModel.jumpTo('C')

        service.items = emptyList()
        playbackEvents.onUserDataChanged("C1")
        viewModel.loadEarlier()
        assertEquals(LibraryContent.Empty, viewModel.uiState.value.content)
    }

    @Test
    fun `跳转时那一段已经没有内容了，就从头读`() = runTest {
        service.items = lettered()
        val viewModel = viewModel()

        service.items = lettered().take(40)
        viewModel.jumpTo('C')
        assertEquals(listOf(0, 60, 0), service.requests.map { it.startIndex })
        assertEquals(0, viewModel.items().startIndex)
        assertNull(viewModel.uiState.value.jumpFocus)
    }

    @Test
    fun `跳到后面以后，播放结束只重读显示的那一段`() = runTest {
        service.items = lettered()
        val viewModel = viewModel()
        viewModel.jumpTo('C')

        playbackEvents.onUserDataChanged("C1")
        assertEquals(BrowseRequest("lib-1", BrowseKind.MOVIES, BrowseSort.NAME, 60, 90), service.requests.last())
        assertEquals(60, viewModel.items().startIndex)
        assertEquals(90, viewModel.items().items.size)
    }

    @Test
    fun `按看没看过筛选时，播放结束后跳转栏的名单也重读`() = runTest {
        service.items = lettered()
        val viewModel = viewModel()
        playbackEvents.onUserDataChanged("A1")
        assertEquals(1, service.nameRequests.size)

        viewModel.changeFilter { BrowseFilter(played = PlayedFilter.UNPLAYED) }
        assertEquals(2, service.nameRequests.size)
        playbackEvents.onUserDataChanged("A1")
        assertEquals(3, service.nameRequests.size)
    }

    @Test
    fun `后台刷新时滚到了底，刷新完接着读下一页`() = runTest {
        service.items = movies(300)
        val viewModel = viewModel()
        val refresh = CompletableDeferred<Unit>().also { service.hold = it }
        playbackEvents.onUserDataChanged("m1")
        viewModel.loadMore()
        assertEquals(2, service.requests.size)

        service.hold = null
        refresh.complete(Unit)
        assertEquals(listOf(0, 0, 60), service.requests.map { it.startIndex })
        assertEquals(240, viewModel.items().items.size)
        assertFalse(viewModel.items().loadingMore)
    }

    @Test
    fun `读下一页时有条目变了，读完再刷新`() = runTest {
        service.items = movies(300)
        val viewModel = viewModel()
        val page = CompletableDeferred<Unit>().also { service.hold = it }
        viewModel.loadMore()
        playbackEvents.onUserDataChanged("m1")
        assertEquals(2, service.requests.size)

        service.hold = null
        page.complete(Unit)
        assertEquals(listOf(0 to 60, 60 to 180, 0 to 240), service.requests.map { it.startIndex to it.limit })
        assertEquals(240, viewModel.items().items.size)
    }

    /** 列表里没有的字母，跳转栏上也没有。 */
    private fun LibraryViewModel.jumpTo(letter: Char) {
        uiState.value.jumpIndex?.targets?.get("$letter")?.let(::jumpTo)
    }

    private fun about(overview: String) = ItemDetail(
        item = item("box", MediaType.FOLDER),
        originalTitle = null,
        overview = overview,
        genres = emptyList(),
        officialRating = null,
        communityRating = null,
        endYear = null,
        continuing = false,
        backdrop = null,
        versions = emptyList(),
    )
}
