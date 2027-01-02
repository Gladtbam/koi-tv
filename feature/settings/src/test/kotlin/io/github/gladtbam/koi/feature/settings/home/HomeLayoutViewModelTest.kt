package io.github.gladtbam.koi.feature.settings.home

import io.github.gladtbam.koi.core.data.CustomHomeRow
import io.github.gladtbam.koi.core.data.HomeLayout
import io.github.gladtbam.koi.core.data.HomeLayoutRepository
import io.github.gladtbam.koi.core.data.MediaLibraries
import io.github.gladtbam.koi.core.data.StartLibrary
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.LibraryType
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.SyncPlayAccess
import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import io.github.gladtbam.koi.feature.settings.arrange.RowAction
import io.github.gladtbam.koi.feature.settings.xiaohong
import io.github.gladtbam.koi.feature.settings.xiaoming
import java.lang.reflect.Proxy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

class HomeLayoutViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val anime = MediaLibrary("anime", "动画", LibraryType.TV_SHOWS, image = null)
    private val movies = MediaLibrary("movies", "电影", LibraryType.MOVIES, image = null)
    private val music = MediaLibrary("music", "音乐", LibraryType.MUSIC, image = null)

    private var answer: ServerResult<List<MediaLibrary>> = ServerResult.Success(listOf(anime, music, movies))

    /** 存在内存里的首页布局。 */
    private val layouts = MutableStateFlow<Map<String, HomeLayout>>(emptyMap())

    /** 不为 null 时存得慢，等它完成才存。 */
    private var saving: CompletableDeferred<Unit>? = null
    private val homeLayouts = object : HomeLayoutRepository {
        override fun layout(accountKey: String): Flow<HomeLayout> = layouts.map { it[accountKey] ?: HomeLayout() }

        override suspend fun update(accountKey: String, transform: (HomeLayout) -> HomeLayout) {
            saving?.await()
            layouts.value += accountKey to transform(layouts.value[accountKey] ?: HomeLayout())
        }
    }

    private val unused = Proxy.newProxyInstance(
        MediaLibraryService::class.java.classLoader,
        arrayOf(MediaLibraryService::class.java),
    ) { _, method, _ -> error("测试里用不到：${method.name}") } as MediaLibraryService

    private val service = object : MediaLibraryService by unused {
        override suspend fun libraries(session: Session): ServerResult<List<MediaLibrary>> = answer
    }

    private fun viewModel(active: Session = xiaoming) = HomeLayoutViewModel(
        FakeSessionRepository(listOf(active, xiaohong), active = active),
        // 每次都重新读，不用缓存
        MediaLibraries(service, CoroutineScope(Dispatchers.Unconfined), { 0 }),
        homeLayouts,
    )

    private fun HomeLayoutViewModel.ready() = uiState.value as HomeLayoutUiState.Ready

    @Test
    fun `选打开 Koi 时进入哪个媒体库，服务器上没有了就当首页`() {
        val viewModel = viewModel()
        assertEquals(null, viewModel.ready().startLibraryId)
        viewModel.setStartLibrary("anime")
        assertEquals("anime", viewModel.ready().startLibraryId)
        val stored = layouts.value.getValue(xiaoming.key)
        assertEquals(StartLibrary("anime", "动画", BrowseKind.TV_SHOWS), stored.startLibrary)
        // 各个账号分开
        assertEquals(null, layouts.value[xiaohong.key])

        answer = ServerResult.Success(listOf(movies))
        assertEquals(null, viewModel().ready().startLibraryId)
        viewModel.setStartLibrary(null)
        assertEquals(null, layouts.value.getValue(xiaoming.key).startLibrary)
    }

    @Test
    fun `列出默认的行和侧栏里的媒体库，音乐库都不在里面`() {
        val state = viewModel().ready()
        assertEquals(
            listOf(
                HomeRowItem("resume", HomeRowKind.CONTINUE_WATCHING),
                HomeRowItem("next-up", HomeRowKind.NEXT_UP),
                HomeRowItem("favorites", HomeRowKind.FAVORITES, landscape = false),
                HomeRowItem("suggestions", HomeRowKind.SUGGESTIONS, landscape = false),
                HomeRowItem("latest-anime", HomeRowKind.LATEST, "动画", landscape = false),
                HomeRowItem("latest-movies", HomeRowKind.LATEST, "电影", landscape = false),
            ),
            state.rows,
        )
        assertEquals(listOf("anime", "movies"), state.startLibraries.map { it.id })
    }

    @Test
    fun `移动和隐藏行只存到当前账号，可以恢复默认`() {
        val viewModel = viewModel()
        viewModel.onRowAction("latest-movies", RowAction.MOVE_TOP)
        viewModel.onRowAction("resume", RowAction.MOVE_DOWN)
        viewModel.onRowAction("next-up", RowAction.TOGGLE)
        val state = viewModel.ready()
        assertEquals(
            listOf("latest-movies", "next-up", "resume", "favorites", "suggestions", "latest-anime"),
            state.rows.map { it.key },
        )
        assertFalse(state.rows.first { it.key == "next-up" }.shown)
        assertEquals(setOf(xiaoming.key), layouts.value.keys)

        viewModel.onRowAction("latest-movies", RowAction.MOVE_UP)
        assertEquals("latest-movies", viewModel.ready().rows.first().key)
        viewModel.onRowAction("latest-movies", RowAction.MOVE_BOTTOM)
        assertEquals("latest-movies", viewModel.ready().rows.last().key)

        viewModel.reset()
        assertEquals(HomeLayout(), layouts.value[xiaoming.key])
    }

    @Test
    fun `连着按几下，还没存好时也一下都不少`() {
        val viewModel = viewModel()
        val save = CompletableDeferred<Unit>()
        saving = save
        repeat(3) { viewModel.onRowAction("resume", RowAction.MOVE_DOWN) }
        repeat(2) { viewModel.onSidebarAction("search", RowAction.MOVE_DOWN) }
        save.complete(Unit)
        assertEquals(3, viewModel.ready().rows.indexOfFirst { it.key == "resume" })
        assertEquals(2, viewModel.ready().sidebar.indexOfFirst { it.key == "search" })
    }

    @Test
    fun `自己加的行可以移除，恢复默认时留着`() {
        val row = CustomHomeRow("box", "变形金刚（系列）", BrowseKind.FOLDER)
        layouts.value = mapOf(xiaoming.key to HomeLayout().withCustomRow(row))
        val viewModel = viewModel()
        assertEquals(
            HomeRowItem("custom-box", HomeRowKind.CUSTOM, "变形金刚（系列）", landscape = false),
            viewModel.ready().rows.last(),
        )
        assertEquals(RowAction.entries, viewModel.ready().rows.last().actions)
        assertFalse(RowAction.REMOVE in viewModel.ready().rows.first().actions)
        assertFalse(RowAction.RENAME in viewModel.ready().rows.first().actions)

        viewModel.rename("custom-box", "  变形金刚  ")
        assertEquals("变形金刚", viewModel.ready().rows.last().name)
        // 清空了就当没改
        viewModel.rename("custom-box", " ")
        assertEquals("变形金刚", viewModel.ready().rows.last().name)

        viewModel.onRowAction("custom-box", RowAction.MOVE_TOP)
        viewModel.reset()
        assertEquals("custom-box", viewModel.ready().rows.last().key)

        viewModel.onRowAction("custom-box", RowAction.REMOVE)
        assertFalse(viewModel.ready().rows.any { it.kind == HomeRowKind.CUSTOM })
    }

    @Test
    fun `可以不列很久没看的剧，恢复默认后一直列着`() {
        val viewModel = viewModel()
        assertEquals(0, viewModel.ready().nextUpMonths)
        viewModel.setNextUpMonths(3)
        assertEquals(3, viewModel.ready().nextUpMonths)
        viewModel.reset()
        assertEquals(0, viewModel.ready().nextUpMonths)
    }

    @Test
    fun `海报行可以在海报和横图之间换，本来就是横图的没有这一项`() {
        val videos = MediaLibrary("videos", "家庭视频", LibraryType.HOME_VIDEOS, image = null)
        answer = ServerResult.Success(listOf(anime, videos))
        val own = CustomHomeRow("clips", "剪辑", BrowseKind.FOLDER, landscape = true)
        layouts.value = mapOf(xiaoming.key to HomeLayout().withCustomRow(own))
        val viewModel = viewModel()
        fun pictures() = viewModel.ready().rows.associate { it.key to it.landscape }
        val poster = mapOf("favorites" to false, "suggestions" to false, "latest-anime" to false)
        val fixed = mapOf("resume" to null, "next-up" to null, "latest-videos" to null, "custom-clips" to null)
        assertEquals(poster + fixed, pictures())
        for (row in viewModel.ready().rows) assertEquals(row.landscape != null, RowAction.PICTURES in row.actions)

        viewModel.onRowAction("latest-anime", RowAction.PICTURES)
        assertEquals(poster + fixed + ("latest-anime" to true), pictures())
        viewModel.onRowAction("latest-anime", RowAction.PICTURES)
        assertEquals(poster + fixed, pictures())
    }

    @Test
    fun `侧栏的各项可以不显示、调顺序，不能用一起看的账号没有那一项`() {
        val allowed = viewModel(xiaoming.copy(syncPlay = SyncPlayAccess.JOIN)).ready()
        assertEquals("syncplay", allowed.sidebar.last().key)

        val viewModel = viewModel(xiaoming.copy(syncPlay = SyncPlayAccess.NONE))
        fun shown() = viewModel.ready().sidebar.filter { it.shown }.map { it.key }
        // 音乐库 Koi 浏览不了，不在里面
        val libraries = listOf("library/anime", "library/movies")
        assertEquals(listOf("search", "home", "history") + libraries, shown())

        viewModel.onSidebarAction("library/anime", RowAction.TOGGLE)
        viewModel.onSidebarAction("history", RowAction.TOGGLE)
        assertEquals(listOf("search", "home") + (libraries - "library/anime"), shown())
        val stored = layouts.value.getValue(xiaoming.key)
        assertEquals(setOf("anime"), stored.hiddenLibraries)
        assertEquals(setOf("history"), stored.hiddenSidebar)

        viewModel.onSidebarAction("home", RowAction.MOVE_TOP)
        viewModel.onSidebarAction("library/anime", RowAction.TOGGLE)
        viewModel.onSidebarAction("library/anime", RowAction.MOVE_TOP)
        assertEquals(listOf("library/anime", "home", "search"), shown().take(3))
        // 存着的顺序里有“一起看”，这个账号不列它：照样一次移一格
        layouts.value = mapOf(xiaoming.key to HomeLayout(sidebarOrder = listOf("search", "syncplay", "home")))
        viewModel.onSidebarAction("search", RowAction.MOVE_DOWN)
        assertEquals(listOf("home", "search", "history"), shown().take(3))
        // 首页的行不受影响
        assertEquals(emptyList<String>(), layouts.value.getValue(xiaoming.key).rowOrder)
    }

    @Test
    fun `读不到媒体库时可以重试`() {
        answer = ServerResult.Failure(ServerError.UNREACHABLE)
        val viewModel = viewModel()
        assertEquals(HomeLayoutUiState.Failed, viewModel.uiState.value)

        answer = ServerResult.Success(listOf(anime))
        viewModel.retry()
        assertEquals(5, viewModel.ready().rows.size)
    }
}
