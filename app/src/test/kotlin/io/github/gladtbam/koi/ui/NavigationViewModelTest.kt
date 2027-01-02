package io.github.gladtbam.koi.ui

import io.github.gladtbam.koi.core.data.AccountGate
import io.github.gladtbam.koi.core.data.AccountGateState
import io.github.gladtbam.koi.core.data.AfterPlay
import io.github.gladtbam.koi.core.data.HomeLayout
import io.github.gladtbam.koi.core.data.MediaLibraries
import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.data.ReadySession
import io.github.gladtbam.koi.core.data.ServerAddresses
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.data.remote.RemoteControl
import io.github.gladtbam.koi.core.model.LibraryType
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.PlaybackPermissions
import io.github.gladtbam.koi.core.model.RemoteControlService
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.FakeDeviceName
import io.github.gladtbam.koi.core.testing.FakeHomeLayoutRepository
import io.github.gladtbam.koi.core.testing.FakeLocalNetworkAccess
import io.github.gladtbam.koi.core.testing.FakePlaybackSettingsRepository
import io.github.gladtbam.koi.core.testing.FakeServerProxies
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import io.github.gladtbam.koi.core.testing.unused
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class NavigationViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val server = ServerInfo("server-1", "家里的服务器", "10.11.0", ServerType.JELLYFIN, "http://192.168.1.10:8096")
    private val koi = Session(server, userId = "user-1", userName = "koi", accessToken = "token-1")
    private val movies = MediaLibrary("movies", "电影", LibraryType.MOVIES, image = null)
    private val shows = MediaLibrary("shows", "剧集", LibraryType.TV_SHOWS, image = null)

    private val homeLayouts = FakeHomeLayoutRepository()

    private val active = MutableStateFlow<Session?>(koi)
    private var calls = 0
    private var answer: ServerResult<List<MediaLibrary>> = ServerResult.Success(listOf(movies))
    private var gate: CompletableDeferred<Unit>? = null

    /** 账号选好了没有、服务器的地址核对过没有。 */
    private val gateState = MutableStateFlow<AccountGateState>(AccountGateState.Entered(koi.key))

    private val playbackEvents = PlaybackEvents()
    private val mediaLibraries by lazy {
        MediaLibraries(serviceWithGate(), CoroutineScope(Dispatchers.Unconfined), { 0 })
    }

    private fun viewModel(): NavigationViewModel {
        val sessions = object : SessionRepository by unused() {
            override val activeSession = active
        }
        val gate = object : AccountGate by unused() {
            override val state = gateState
        }
        val addresses = object : ServerAddresses by unused() {
            override val checks = MutableStateFlow(0)
            override fun isChecked(server: ServerInfo) = true
        }
        val ready = ReadySession(sessions, gate, addresses, FakeLocalNetworkAccess(), FakeServerProxies())
        return NavigationViewModel(
            sessions,
            mediaLibraries,
            homeLayouts,
            ready,
            playbackEvents,
            RemoteControl(ready, object : RemoteControlService by unused() {}, FakeDeviceName()),
            AfterPlay(FakePlaybackSettingsRepository()),
        )
    }

    /** [gate] 不为空时等它完成才返回，模拟还在读。 */
    private fun serviceWithGate() = object : MediaLibraryService by unused() {
        override suspend fun libraries(session: Session): ServerResult<List<MediaLibrary>> {
            calls++
            gate?.await()
            return answer
        }
    }

    @Test
    fun `还在读时打开导航不重读`() {
        gate = CompletableDeferred()
        val viewModel = viewModel()
        viewModel.reloadIfFailed()
        gate?.complete(Unit)
        assertEquals(listOf(movies), viewModel.libraries.value)
        assertEquals(1, calls)
    }

    @Test
    fun `会话里记下转码权限时不重读`() {
        val viewModel = viewModel()
        active.value = koi.copy(permissions = PlaybackPermissions.ALL)
        assertEquals(listOf(movies), viewModel.libraries.value)
        assertEquals(1, calls)
    }

    @Test
    fun `服务器上没有了的媒体库认得出来，读不到列表时不算`() = runTest {
        val viewModel = viewModel()
        assertFalse(viewModel.isLibraryGone("movies"))
        assertTrue(viewModel.isLibraryGone("deleted"))

        answer = ServerResult.Failure(ServerError.UNREACHABLE)
        assertFalse(viewModel().isLibraryGone("movies"))
    }

    @Test
    fun `设置里不显示的媒体库不列出，改回来马上出现`() {
        answer = ServerResult.Success(listOf(movies, shows))
        homeLayouts.layouts.value = mapOf(koi.key to HomeLayout(hiddenLibraries = setOf("movies")))
        val viewModel = viewModel()
        fun shown() = viewModel.sideItems.value.filter { it.shown }.mapNotNull { it.library }
        assertEquals(listOf(shows), shown())
        assertEquals("页面的标题还要用它的名字", listOf(movies, shows), viewModel.libraries.value)

        homeLayouts.layouts.value = emptyMap()
        assertEquals(listOf(movies, shows), shown())
        assertEquals(1, calls)
    }

    @Test
    fun `侧栏按用户排的顺序，没读到媒体库时也有别的几项`() {
        gate = CompletableDeferred()
        answer = ServerResult.Success(listOf(movies, shows))
        val layout = HomeLayout(
            hiddenLibraries = setOf("movies"),
            sidebarOrder = listOf("library/shows", "home", "library/deleted", "search"),
            hiddenSidebar = setOf("history"),
        )
        homeLayouts.layouts.value = mapOf(koi.key to layout)
        val viewModel = viewModel()
        fun shown() = viewModel.sideItems.value.filter { it.shown }.map { it.key }
        assertEquals(listOf("home", "search", "syncplay"), shown())

        gate?.complete(Unit)
        assertEquals(listOf("library/shows", "home", "search", "syncplay"), shown())
        assertEquals("不显示的也在里面，在组里时要用", 6, viewModel.sideItems.value.size)
    }

    @Test
    fun `读取失败后打开导航时再读`() {
        answer = ServerResult.Failure(ServerError.UNREACHABLE)
        val viewModel = viewModel()
        assertEquals(emptyList<MediaLibrary>(), viewModel.libraries.value)

        answer = ServerResult.Success(listOf(movies))
        viewModel.reloadIfFailed()
        assertEquals(listOf(movies), viewModel.libraries.value)
        assertEquals(2, calls)
    }

    @Test
    fun `服务器上多了媒体库时跟着更新，没读到就留着原来的`() = runTest {
        val viewModel = viewModel()
        answer = ServerResult.Failure(ServerError.UNREACHABLE)
        mediaLibraries.drop(koi)
        playbackEvents.onServerChanged()
        assertEquals(listOf(movies), viewModel.libraries.value)

        answer = ServerResult.Success(listOf(movies, shows))
        playbackEvents.onServerChanged()
        assertEquals(listOf(movies, shows), viewModel.libraries.value)
        // 自己看完了什么时用缓存
        playbackEvents.onUserDataChanged("e1")
        assertEquals(3, calls)
    }

    @Test
    fun `没选好账号时不读，重新核对地址时列表还在`() {
        gateState.value = AccountGateState.Choosing
        val viewModel = viewModel()
        assertEquals(0, calls)

        gateState.value = AccountGateState.Entered(koi.key)
        assertEquals(listOf(movies), viewModel.libraries.value)
        gateState.value = AccountGateState.Choosing
        assertEquals(listOf(movies), viewModel.libraries.value)
    }

    @Test
    fun `换到服务器连不上的账号时，不列上一个账号的媒体库`() {
        val viewModel = viewModel()
        assertEquals(listOf(movies), viewModel.libraries.value)
        // 地址还在核对，[gateState] 里进的还是原来的账号
        active.value = koi.copy(userId = "user-2", accessToken = "token-2")
        assertEquals(emptyList<MediaLibrary>(), viewModel.libraries.value)
        assertEquals(1, calls)
        // 又换回来
        active.value = koi
        assertEquals(listOf(movies), viewModel.libraries.value)
    }

    @Test
    fun `换了服务器地址时再读`() {
        answer = ServerResult.Failure(ServerError.UNREACHABLE)
        val viewModel = viewModel()
        answer = ServerResult.Success(listOf(movies))
        active.value = koi.copy(server = server.copy(baseUrl = "https://nas.example.com"))
        assertEquals(listOf(movies), viewModel.libraries.value)
    }
}
