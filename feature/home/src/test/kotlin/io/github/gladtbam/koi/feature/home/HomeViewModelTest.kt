package io.github.gladtbam.koi.feature.home

import io.github.gladtbam.koi.core.data.CustomHomeRow
import io.github.gladtbam.koi.core.data.DroppedSeries
import io.github.gladtbam.koi.core.data.HomeLayout
import io.github.gladtbam.koi.core.data.HomeRowKeys
import io.github.gladtbam.koi.core.data.HomeRowView
import io.github.gladtbam.koi.core.data.HomeSuggestions
import io.github.gladtbam.koi.core.data.LibraryVisit
import io.github.gladtbam.koi.core.data.MediaLibraries
import io.github.gladtbam.koi.core.data.NewItems
import io.github.gladtbam.koi.core.data.NextUp
import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.data.Rewatch
import io.github.gladtbam.koi.core.data.Rewatches
import io.github.gladtbam.koi.core.data.StartLibrary
import io.github.gladtbam.koi.core.model.AddedItem
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.ItemPage
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.TitleFacet
import io.github.gladtbam.koi.core.model.WatchHistoryPage
import io.github.gladtbam.koi.core.model.WatchedItem
import io.github.gladtbam.koi.core.testing.FakeAccountLists
import io.github.gladtbam.koi.core.testing.FakeHomeLayoutRepository
import io.github.gladtbam.koi.core.testing.FakeLocalNetworkAccess
import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import io.github.gladtbam.koi.core.testing.showing
import io.github.gladtbam.koi.core.testing.testSession
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class HomeViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val service = FakeMediaLibraryService()
    private val sessions = FakeSessionRepository()
    private val signedOut = mutableListOf<Session>()

    private val playbackEvents = PlaybackEvents()

    private val mediaLibraries = MediaLibraries(service, CoroutineScope(Dispatchers.Unconfined), { 0 })

    private val homeLayouts = FakeHomeLayoutRepository()

    private val rewatchStore = FakeAccountLists<Rewatch>()
    private val rewatches =
        Rewatches(
            rewatchStore,
            sessions,
            service,
            playbackEvents,
            CoroutineScope(Dispatchers.Unconfined),
            System::currentTimeMillis,
        )

    private val nextUp =
        NextUp(
            FakeAccountLists<DroppedSeries>(),
            rewatches,
            sessions,
            playbackEvents,
            CoroutineScope(Dispatchers.Unconfined),
        )

    private val visits = FakeAccountLists<LibraryVisit>()

    private fun viewModel() = HomeViewModel(
        sessions, service, { signedOut += it }, playbackEvents, mediaLibraries, homeLayouts,
        HomeSuggestions(service, CoroutineScope(Dispatchers.Unconfined), {
            0
        }),
        nextUp, NewItems(service, visits, System::currentTimeMillis),
        FakeLocalNetworkAccess(),
    ).also { showing(it.uiState) }

    private fun HomeViewModel.rows(): List<HomeRow> = (uiState.value.content as HomeContent.Rows).rows

    @Test
    fun `按固定顺序排列各行，空的行不显示`() = runTest {
        service.resume = ServerResult.Success(listOf(item("r1", MediaType.EPISODE)))
        service.favorites = ServerResult.Success(listOf(item("f1", MediaType.SERIES)))
        service.suggestions = ServerResult.Success(listOf(item("g1")))
        service.libraries = ServerResult.Success(listOf(movies, shows, music))
        service.latest[movies.id] = ServerResult.Success(listOf(item("m1")))
        service.latest[shows.id] = ServerResult.Success(listOf(item("s1", MediaType.SERIES)))

        val viewModel = viewModel()

        assertEquals(
            listOf("resume", "favorites", "suggestions", "latest-movies", "latest-shows"),
            viewModel.rows().map { it.key },
        )
        assertEquals("小明", viewModel.uiState.value.accountName)
        assertEquals("家里的 NAS", viewModel.uiState.value.serverName)
    }

    @Test
    fun `在设置里给账号改了名字，回来时已经是新的`() = runTest {
        val viewModel = viewModel()
        sessions.update(testSession.key) { it.copy(nickname = "爸妈") }
        assertEquals("爸妈", viewModel.uiState.value.accountName)
    }

    @Test
    fun `上次打开以后入库的标出来，这次没读到时原来标着的不变`() = runTest {
        val hourAgo = Instant.now().minusSeconds(3600)
        visits.update(testSession.key) { listOf(LibraryVisit(hourAgo.toEpochMilli(), hourAgo.toEpochMilli())) }
        service.latest[shows.id] = ServerResult.Success(listOf(item("s1", MediaType.SERIES)))
        service.added = ServerResult.Success(
            listOf(AddedItem(item("e1", MediaType.EPISODE).copy(seriesId = "s1"), Instant.now())),
        )
        val viewModel = viewModel()
        assertEquals(setOf("e1", "s1"), viewModel.uiState.value.newItems)

        service.added = ServerResult.Failure(ServerError.UNREACHABLE)
        viewModel.refresh()
        assertEquals(setOf("e1", "s1"), viewModel.uiState.value.newItems)
    }

    @Test
    fun `正在重看的剧接下来的一集在“接下来”里`() = runTest {
        service.nextUp = ServerResult.Success(listOf(item("n1", MediaType.EPISODE)))
        rewatchStore.accounts.value = mapOf(
            testSession.key to listOf(
                Rewatch("series", "e5", 1, 5, finished = false, watchedAtMillis = System.currentTimeMillis()),
            ),
        )

        val nextUp = viewModel().rows().single { it.key == HomeRowKeys.NEXT_UP } as HomeRow.Items

        assertEquals(listOf("e5", "n1"), nextUp.items.map { it.id })
    }

    @Test
    fun `按账号的布局排序，不显示的行不向服务器要`() = runTest {
        service.resume = ServerResult.Success(listOf(item("r1", MediaType.EPISODE)))
        service.favorites = ServerResult.Success(listOf(item("f1", MediaType.SERIES)))
        service.latest[movies.id] = ServerResult.Success(listOf(item("m1")))
        service.latest[shows.id] = ServerResult.Success(listOf(item("s1", MediaType.SERIES)))
        homeLayouts.layouts.value = mapOf(
            testSession.key to HomeLayout(
                rowOrder = listOf("latest-shows", "resume"),
                hiddenRows = setOf("favorites", "latest-movies"),
            ),
        )

        val viewModel = viewModel()

        assertEquals(listOf("latest-shows", "resume"), viewModel.rows().map { it.key })
        assertEquals(listOf(shows.id), service.latestRequested)
        assertEquals(0, service.favoritesRequested)
    }

    @Test
    fun `自己加的行，没列完时可以查看全部，读不到的不显示`() = runTest {
        val mystery =
            CustomHomeRow("", "悬疑", BrowseKind.ALL_TITLES, facet = TitleFacet(TitleFacet.Kind.GENRE, "7", "悬疑"))
        val series = CustomHomeRow("box", "变形金刚（系列）", BrowseKind.FOLDER)
        val gone = CustomHomeRow("gone", "删掉的合集", BrowseKind.FOLDER)
        service.pages[""] = ServerResult.Success(ItemPage(listOf(item("s1", MediaType.SERIES)), totalCount = 30))
        service.pages["box"] = ServerResult.Success(
            ItemPage(listOf(item("m1"), item("song", MediaType.OTHER)), totalCount = 2),
        )
        homeLayouts.update(testSession.key) {
            it.withCustomRow(mystery).withCustomRow(series).withCustomRow(gone)
        }

        val rows = viewModel().rows()

        assertEquals(
            listOf(
                HomeRow.Items(
                    "custom-genre-7",
                    RowTitle.Custom("悬疑"),
                    CardStyle.POSTER,
                    listOf(item("s1", MediaType.SERIES)),
                    mystery,
                ),
                HomeRow.Items("custom-box", RowTitle.Custom("变形金刚（系列）"), CardStyle.POSTER, listOf(item("m1"))),
            ),
            rows,
        )
        assertEquals(Triple("", BrowseSort.DATE_ADDED, BrowseFilter(genreIds = setOf("7"))), service.browsed.first())
        assertEquals(Triple("box", BrowseSort.NAME, BrowseFilter()), service.browsed[1])
    }

    @Test
    fun `改用横图的行换成横图，继续观看不变，这次没读到的行也跟着换`() = runTest {
        service.resume = ServerResult.Success(listOf(item("e1", MediaType.EPISODE)))
        service.favorites = ServerResult.Success(listOf(item("f1")))
        for (id in listOf("movies", "shows")) service.latest[id] = ServerResult.Success(listOf(item("new-$id")))
        val viewModel = viewModel()
        fun styles() = viewModel.rows().associate { it.key to (it as HomeRow.Items).style }
        val before = mapOf(
            "resume" to CardStyle.THUMB,
            "favorites" to CardStyle.POSTER,
            "latest-movies" to CardStyle.POSTER,
            "latest-shows" to CardStyle.POSTER,
        )
        assertEquals(before, styles())

        service.favorites = ServerResult.Failure(ServerError.UNREACHABLE)
        homeLayouts.update(testSession.key) {
            it.withRowLandscape("favorites", true).withRowLandscape("latest-movies", true)
                .withRowLandscape("resume", true)
        }
        advanceUntilIdle()
        assertEquals(
            before + mapOf("favorites" to CardStyle.LANDSCAPE, "latest-movies" to CardStyle.LANDSCAPE),
            styles(),
        )
    }

    @Test
    fun `同一部剧有几集都看了一半时只列最近的一集，电影不受影响`() = runTest {
        fun half(id: String, series: String?) =
            item(id, if (series == null) MediaType.MOVIE else MediaType.EPISODE).copy(seriesId = series)
        service.resume = ServerResult.Success(
            listOf(half("a7", "a"), half("film", null), half("b1", "b"), half("a3", "a"), half("film2", null)),
        )
        val row = viewModel().rows().first { it.key == "resume" } as HomeRow.Items
        assertEquals(listOf("a7", "film", "b1", "film2"), row.items.map { it.id })
    }

    @Test
    fun `设了不列很久没看的剧，向服务器要的时候说明从什么时候算起`() = runTest {
        viewModel()
        assertEquals(null, service.nextUpSince)
        homeLayouts.update(testSession.key) { it.copy(nextUpMonths = 1) }
        advanceUntilIdle()
        val days = Duration.between(service.nextUpSince, Instant.now()).toDays()
        assertEquals(30, days)
    }

    @Test
    fun `自己加的行照着加的时候的方向排，按文件夹浏览时加的文件夹在前`() = runTest {
        val view = HomeRowView(BrowseSort.YEAR, reversed = true)
        listOf("old", "box", "folder").forEach {
            service.pages[it] = ServerResult.Success(ItemPage(listOf(item("in-$it")), totalCount = 1))
        }
        homeLayouts.update(testSession.key) {
            it.withCustomRow(CustomHomeRow("old", "老片", BrowseKind.MOVIES, view = view))
                .withCustomRow(CustomHomeRow("box", "合集", BrowseKind.FOLDER))
                .withCustomRow(CustomHomeRow("folder", "动画", BrowseKind.FOLDER, inFolders = true))
        }
        viewModel().rows()
        assertEquals(setOf("old", "box", "folder"), service.browsed.map { it.first }.toSet())
        assertEquals(listOf("folder"), service.browsedFoldersFirst)
        assertEquals("新加的电影不能藏在老合集里", setOf<Boolean?>(false), service.browsedGrouping)
        assertEquals(listOf("old"), service.browsedReversed)
    }

    @Test
    fun `在设置里改了布局，首页跟着变`() = runTest {
        service.resume = ServerResult.Success(listOf(item("r1", MediaType.EPISODE)))
        service.latest[movies.id] = ServerResult.Success(listOf(item("m1")))
        val viewModel = viewModel()
        assertEquals(listOf("resume", "latest-movies"), viewModel.rows().map { it.key })

        homeLayouts.update(testSession.key) { it.withRowShown("resume", false) }
        advanceUntilIdle()
        assertEquals(listOf("latest-movies"), viewModel.rows().map { it.key })
    }

    @Test
    fun `继续观看和接下来合成一行，后台刷新有一边没读到时留着原来的`() = runTest {
        homeLayouts.update(testSession.key) { it.withRowShown("resume", false).withNextUpMerged(true) }
        val half = item("a3", MediaType.EPISODE).copy(seriesId = "a", resumePositionMillis = 1)
        val watched = item("b4", MediaType.EPISODE).copy(seriesId = "b", played = true)
        service.resume = ServerResult.Success(listOf(half))
        service.nextUp = ServerResult.Success(listOf(item("b5", MediaType.EPISODE).copy(seriesId = "b")))
        service.history = ServerResult.Success(
            WatchHistoryPage(
                listOf(WatchedItem(watched, Instant.ofEpochSecond(20)), WatchedItem(half, Instant.ofEpochSecond(10))),
                null,
            ),
        )
        val viewModel = viewModel()
        fun shown() = viewModel.rows().associate { row -> row.key to (row as HomeRow.Items).items.map { it.id } }
        assertEquals(mapOf("resume" to listOf("b5", "a3")), shown())

        val history = service.history
        service.history = ServerResult.Failure(ServerError.UNREACHABLE)
        playbackEvents.onUserDataChanged("a3")
        advanceUntilIdle()
        assertEquals("没有历史排不出先后", mapOf("resume" to listOf("b5", "a3")), shown())

        service.history = history
        service.nextUp = ServerResult.Failure(ServerError.UNREACHABLE)
        playbackEvents.onUserDataChanged("a3")
        advanceUntilIdle()
        assertEquals(mapOf("resume" to listOf("b5", "a3")), shown())
        // “接下来”一直读不到时，不能总是留着原来的，不再更新
        service.resume = ServerResult.Success(listOf(half, item("c1", MediaType.EPISODE).copy(seriesId = "c")))
        playbackEvents.onUserDataChanged("a3")
        advanceUntilIdle()
        assertEquals(setOf("a3", "c1"), shown()["resume"]?.toSet())
        service.resume = ServerResult.Success(listOf(half))
        // 用户自己点刷新、又没读到“接下来”时，先显示读到的
        viewModel.refresh()
        advanceUntilIdle()
        assertEquals(mapOf("resume" to listOf("a3")), shown())
    }

    @Test
    fun `只改了侧栏、屏保、打开时进入哪一页时首页不重新读，连着改几次只读一遍`() = runTest {
        viewModel()
        val before = service.favoritesRequested

        homeLayouts.update(testSession.key) { it.withLibraryShown(movies.id, false) }
        advanceUntilIdle()
        homeLayouts.update(testSession.key) { it.copy(screensaverExcluded = setOf(movies.id)) }
        advanceUntilIdle()
        homeLayouts.update(testSession.key) { it.copy(startLibrary = StartLibrary.of(movies)) }
        advanceUntilIdle()
        assertEquals(before, service.favoritesRequested)

        homeLayouts.update(testSession.key) { it.withRowShown("resume", false) }
        homeLayouts.update(testSession.key) { it.withRowShown("next-up", false) }
        advanceUntilIdle()
        assertEquals(before + 1, service.favoritesRequested)
    }

    @Test
    fun `每一行都不显示时提示去设置里打开`() = runTest {
        homeLayouts.layouts.value = mapOf(
            testSession.key to HomeLayout(
                hiddenRows = setOf("resume", "next-up", "favorites", "suggestions", "latest-movies", "latest-shows"),
            ),
        )
        assertEquals(HomeContent.AllRowsHidden, viewModel().uiState.value.content)
        assertTrue(service.latestRequested.isEmpty())
    }

    @Test
    fun `只为视频库请求最近添加`() = runTest {
        service.libraries = ServerResult.Success(listOf(movies, music))
        viewModel()
        assertEquals(listOf(movies.id), service.latestRequested)
    }

    @Test
    fun `收藏列不下时可以看全部，最近添加总是可以`() = runTest {
        service.libraries = ServerResult.Success(listOf(movies))
        service.latest[movies.id] = ServerResult.Success(listOf(item("m1")))
        service.favorites = ServerResult.Success(List(23) { item("f$it") })
        val viewModel = viewModel()
        fun more(key: String) = (viewModel.rows().first { it.key == key } as HomeRow.Items).more
        assertNull(more("favorites"))
        assertEquals(movies.id, more("latest-movies")?.parentId)
        assertEquals(BrowseSort.DATE_ADDED, more("latest-movies")?.sort)

        service.favorites = ServerResult.Success(List(24) { item("f$it") })
        viewModel.refresh()
        assertEquals(BrowseKind.FAVORITES, more("favorites")?.kind)
    }

    @Test
    fun `同一行里重复的条目只保留一个`() = runTest {
        service.nextUp = ServerResult.Success(listOf(item("e1"), item("e1"), item("e2")))
        val row = viewModel().rows().first() as HomeRow.Items
        assertEquals(listOf("e1", "e2"), row.items.map { it.id })
    }

    @Test
    fun `媒体库读取失败时整页显示错误，重试成功后显示内容`() = runTest {
        service.libraries = ServerResult.Failure(ServerError.UNREACHABLE)
        val viewModel = viewModel()
        assertEquals(HomeContent.Error(ServerError.UNREACHABLE), viewModel.uiState.value.content)

        service.libraries = ServerResult.Success(listOf(movies))
        service.latest[movies.id] = ServerResult.Success(listOf(item("m1")))
        viewModel.refresh()
        assertTrue(viewModel.uiState.value.content is HomeContent.Rows)
    }

    @Test
    fun `播放结束后在后台刷新，失败时保留原来的内容`() = runTest {
        service.latest[movies.id] = ServerResult.Success(listOf(item("m1")))
        val viewModel = viewModel()
        assertTrue(viewModel.rows().none { it.key == "resume" })

        service.resume = ServerResult.Success(listOf(item("r1", MediaType.EPISODE)))
        playbackEvents.onUserDataChanged("r1")
        assertEquals("resume", viewModel.rows().first().key)

        service.libraries = ServerResult.Failure(ServerError.UNREACHABLE)
        playbackEvents.onUserDataChanged("r1")
        assertEquals("resume", viewModel.rows().first().key)
    }

    @Test
    fun `别处引起的刷新不显示加载中和错误，推荐还是原来那一批`() = runTest {
        service.suggestions = ServerResult.Success(listOf(item("g1")))
        val viewModel = viewModel()
        service.suggestions = ServerResult.Success(listOf(item("g2")))
        service.resume = ServerResult.Success(listOf(item("r1", MediaType.EPISODE)))
        playbackEvents.onServerChanged()
        assertEquals(listOf("resume", "suggestions"), viewModel.rows().map { it.key })
        assertEquals("g1", (viewModel.rows().last() as HomeRow.Items).items.single().id)

        // 还没有媒体库的账号，页面也不闪一下
        service.libraries = ServerResult.Success(emptyList())
        mediaLibraries.drop(testSession)
        val empty = viewModel()
        assertEquals(HomeContent.Empty, empty.uiState.value.content)
        val seen = mutableListOf<HomeContent>()
        backgroundScope.launch(Dispatchers.Unconfined) { empty.uiState.collect { seen += it.content } }
        service.libraries = ServerResult.Failure(ServerError.UNREACHABLE)
        mediaLibraries.drop(testSession)
        playbackEvents.onServerChanged()
        assertEquals(listOf(HomeContent.Empty), seen.distinct())
    }

    @Test
    fun `第一次还没读完时，别处的变化不打断它`() = runTest {
        service.suggestions = ServerResult.Success(listOf(item("g1")))
        service.suggestionsGate = CompletableDeferred()
        val viewModel = viewModel()
        playbackEvents.onServerChanged()
        assertEquals(1, service.favoritesRequested)

        service.suggestionsGate?.complete(Unit)
        assertEquals(listOf("suggestions"), viewModel.rows().map { it.key })
    }

    @Test
    fun `其他行读取失败时只是不显示那一行`() = runTest {
        service.resume = ServerResult.Failure(ServerError.UNREACHABLE)
        service.latest[movies.id] = ServerResult.Success(listOf(item("m1")))
        assertEquals(listOf("latest-movies"), viewModel().rows().map { it.key })
    }

    @Test
    fun `后台刷新时哪一行没读到就保留原来的，已经没有内容的照样去掉`() = runTest {
        homeLayouts.update(testSession.key) { it.withCustomRow(CustomHomeRow("box", "变形金刚（系列）", BrowseKind.FOLDER)) }
        service.pages["box"] = ServerResult.Success(ItemPage(listOf(item("t1")), 1))
        service.resume = ServerResult.Success(listOf(item("r1", MediaType.EPISODE)))
        service.nextUp = ServerResult.Success(listOf(item("n1", MediaType.EPISODE)))
        service.latest[movies.id] = ServerResult.Success(listOf(item("m1")))
        val viewModel = viewModel()
        val before = viewModel.rows()
        assertEquals(4, before.size)

        service.resume = ServerResult.Failure(ServerError.UNREACHABLE)
        service.latest[movies.id] = ServerResult.Failure(ServerError.UNREACHABLE)
        service.pages["box"] = ServerResult.Failure(ServerError.ITEM_NOT_FOUND)
        service.nextUp = ServerResult.Success(emptyList())
        playbackEvents.onUserDataChanged("r1")
        assertEquals(before.filter { it.key == "resume" || it.key == "latest-movies" }, viewModel.rows())
    }

    @Test
    fun `有媒体库但一行内容也没有时提示从左侧打开媒体库`() = runTest {
        assertEquals(HomeContent.NothingToShow, viewModel().uiState.value.content)
    }

    @Test
    fun `一行内容也没有、又有读取失败时显示错误`() = runTest {
        service.resume = ServerResult.Failure(ServerError.UNREACHABLE)
        assertEquals(HomeContent.Error(ServerError.UNREACHABLE), viewModel().uiState.value.content)
    }

    @Test
    fun `没有媒体库时显示空状态`() = runTest {
        service.libraries = ServerResult.Success(emptyList())
        assertEquals(HomeContent.Empty, viewModel().uiState.value.content)
    }

    @Test
    fun `令牌失效时删掉本地会话`() = runTest {
        service.nextUp = ServerResult.Failure(ServerError.SESSION_EXPIRED)
        viewModel()
        assertNull(sessions.active)
    }

    @Test
    fun `自己加的合集不让看了时不退出账号，只是不显示那一行`() = runTest {
        service.pages["box"] = ServerResult.Failure(ServerError.SESSION_EXPIRED)
        homeLayouts.update(testSession.key) { it.withCustomRow(CustomHomeRow("box", "变形金刚（系列）", BrowseKind.FOLDER)) }

        val content = viewModel().uiState.value.content
        assertEquals(testSession, sessions.active)
        assertTrue(content !is HomeContent.Error)
    }

    @Test
    fun `读取媒体库时发现令牌失效也删掉本地会话`() = runTest {
        service.libraries = ServerResult.Failure(ServerError.SESSION_EXPIRED)
        viewModel()
        assertNull(sessions.active)
    }

    @Test
    fun `退出登录只做一次`() = runTest {
        val viewModel = viewModel()
        viewModel.logout()
        viewModel.logout()
        assertEquals(listOf(testSession), signedOut)
        assertTrue(viewModel.uiState.value.loggingOut)
    }

    @Test
    fun `自己加的行慢时等一小会儿，先显示其他行，读到了再补上`() = runTest {
        service.resume = ServerResult.Success(listOf(item("r1", MediaType.EPISODE)))
        homeLayouts.update(testSession.key) {
            it.withCustomRow(CustomHomeRow("box", "合集", BrowseKind.FOLDER))
                .withCustomRow(CustomHomeRow("big", "很大的文件夹", BrowseKind.FOLDER))
        }
        for (id in listOf("box", "big")) {
            service.pages[id] = ServerResult.Success(ItemPage(listOf(item("in $id")), totalCount = 1))
        }
        val gate = CompletableDeferred<Unit>()
        service.browseGates["big"] = gate

        val viewModel = viewModel()
        assertEquals(HomeContent.Loading, viewModel.uiState.value.content)
        advanceTimeBy(HomeRowsLoader.CUSTOM_WAIT_MS + 1)
        assertEquals(setOf("resume", "custom-box"), viewModel.rows().map { it.key }.toSet())
        gate.complete(Unit)
        runCurrent()
        assertEquals(setOf("resume", "custom-box", "custom-big"), viewModel.rows().map { it.key }.toSet())

        // 已经显示着的一起换，不会消失一下又出来
        val again = CompletableDeferred<Unit>()
        service.browseGates["big"] = again
        service.resume = ServerResult.Success(listOf(item("r2", MediaType.EPISODE)))
        playbackEvents.onUserDataChanged("r1")
        advanceTimeBy(HomeRowsLoader.CUSTOM_WAIT_MS + 1)
        fun first() = viewModel.rows().filterIsInstance<HomeRow.Items>().single { it.key == "resume" }.items.first().id
        assertEquals("r1", first())
        again.complete(Unit)
        runCurrent()
        assertEquals("r2", first())
    }

    @Test
    fun `有一行一直读不出来时，不挡着别的慢的行和推荐`() = runTest {
        service.resume = ServerResult.Success(listOf(item("r1", MediaType.EPISODE)))
        homeLayouts.update(testSession.key) {
            it.withCustomRow(CustomHomeRow("stuck", "读不出来", BrowseKind.FOLDER))
                .withCustomRow(CustomHomeRow("slow", "慢", BrowseKind.FOLDER))
        }
        service.pages["slow"] = ServerResult.Success(ItemPage(listOf(item("in slow")), totalCount = 1))
        service.suggestions = ServerResult.Success(listOf(item("g1")))
        val slow = CompletableDeferred<Unit>()
        service.browseGates["stuck"] = CompletableDeferred()
        service.browseGates["slow"] = slow
        service.suggestionsGate = slow

        val viewModel = viewModel()
        advanceTimeBy(HomeRowsLoader.CUSTOM_WAIT_MS + 1)
        assertEquals(setOf("resume"), viewModel.rows().map { it.key }.toSet())
        slow.complete(Unit)
        runCurrent()
        assertEquals(setOf("resume", "suggestions", "custom-slow"), viewModel.rows().map { it.key }.toSet())
    }

    @Test
    fun `推荐慢时先显示其他行，读到了再补上`() = runTest {
        service.resume = ServerResult.Success(listOf(item("r1", MediaType.EPISODE)))
        service.latest[movies.id] = ServerResult.Success(listOf(item("m1")))
        service.suggestions = ServerResult.Success(listOf(item("g1")))
        val gate = CompletableDeferred<Unit>()
        service.suggestionsGate = gate

        val viewModel = viewModel()
        assertEquals(listOf("resume", "latest-movies"), viewModel.rows().map { it.key })

        // 推荐一直没读到时，后台刷新也不等它
        service.resume = ServerResult.Success(listOf(item("r2", MediaType.EPISODE)))
        playbackEvents.onUserDataChanged("r1")
        assertEquals("r2", (viewModel.rows().first() as HomeRow.Items).items.first().id)

        gate.complete(Unit)
        assertEquals(listOf("resume", "suggestions", "latest-movies"), viewModel.rows().map { it.key })
    }

    @Test
    fun `只有推荐有内容时，读到之前还是正在加载`() = runTest {
        service.suggestions = ServerResult.Success(listOf(item("g1")))
        val gate = CompletableDeferred<Unit>()
        service.suggestionsGate = gate

        val viewModel = viewModel()
        assertEquals(HomeContent.Loading, viewModel.uiState.value.content)

        gate.complete(Unit)
        assertEquals(listOf("suggestions"), viewModel.rows().map { it.key })
    }
}
