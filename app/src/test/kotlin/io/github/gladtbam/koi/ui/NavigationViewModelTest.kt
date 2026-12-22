package io.github.gladtbam.koi.ui

import io.github.gladtbam.koi.core.data.AccountGate
import io.github.gladtbam.koi.core.data.AccountGateState
import io.github.gladtbam.koi.core.data.HomeLayout
import io.github.gladtbam.koi.core.data.HomeLayoutRepository
import io.github.gladtbam.koi.core.data.MediaLibraries
import io.github.gladtbam.koi.core.data.ReadySession
import io.github.gladtbam.koi.core.data.ServerAddresses
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.LibraryType
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.PlaybackPermissions
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import java.lang.reflect.Proxy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NavigationViewModelTest {

    private val server = ServerInfo("server-1", "家里的服务器", "10.11.0", ServerType.JELLYFIN, "http://192.168.1.10:8096")
    private val koi = Session(server, userId = "user-1", userName = "koi", accessToken = "token-1")
    private val movies = MediaLibrary("movies", "电影", LibraryType.MOVIES, image = null)
    private val shows = MediaLibrary("shows", "剧集", LibraryType.TV_SHOWS, image = null)

    /** 存在内存里的首页布局。 */
    private val layouts = MutableStateFlow<Map<String, HomeLayout>>(emptyMap())
    private val homeLayouts = object : HomeLayoutRepository {
        override fun layout(accountKey: String): Flow<HomeLayout> = layouts.map { it[accountKey] ?: HomeLayout() }

        override suspend fun update(accountKey: String, transform: (HomeLayout) -> HomeLayout) {
            layouts.value += accountKey to transform(layouts.value[accountKey] ?: HomeLayout())
        }
    }

    private val active = MutableStateFlow<Session?>(koi)
    private var calls = 0
    private var answer: ServerResult<List<MediaLibrary>> = ServerResult.Success(listOf(movies))
    private var gate: CompletableDeferred<Unit>? = null

    /** 只用到读媒体库列表，其余方法调到了就报错。 */
    private val unused = proxy<MediaLibraryService> { name, _ -> error("测试里用不到：$name") }

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    /** 账号选好了没有、服务器的地址核对过没有。 */
    private val gateState = MutableStateFlow<AccountGateState>(AccountGateState.Entered(koi.key))

    private fun viewModel(): NavigationViewModel {
        val sessions = proxy<SessionRepository> { name, _ -> check(name == "getActiveSession"); active }
        return NavigationViewModel(
            sessions,
            MediaLibraries(serviceWithGate(), CoroutineScope(Dispatchers.Unconfined)),
            homeLayouts,
            ReadySession(
                sessions,
                proxy<AccountGate> { name, _ -> check(name == "getState"); gateState },
                proxy<ServerAddresses> { name, _ -> if (name == "getChecks") MutableStateFlow(0) else true },
            ),
        )
    }

    /** [gate] 不为空时等它完成才返回，模拟还在读。 */
    private fun serviceWithGate() = object : MediaLibraryService by unused {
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
    fun `设置里不显示的媒体库不列出，改回来马上出现`() {
        answer = ServerResult.Success(listOf(movies, shows))
        layouts.value = mapOf(koi.key to HomeLayout(hiddenLibraries = setOf("movies")))
        val viewModel = viewModel()
        assertEquals(listOf(shows), viewModel.libraries.value)

        layouts.value = emptyMap()
        assertEquals(listOf(movies, shows), viewModel.libraries.value)
        assertEquals(1, calls)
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
    fun `换了服务器地址时再读`() {
        answer = ServerResult.Failure(ServerError.UNREACHABLE)
        val viewModel = viewModel()
        answer = ServerResult.Success(listOf(movies))
        active.value = koi.copy(server = server.copy(baseUrl = "https://nas.example.com"))
        assertEquals(listOf(movies), viewModel.libraries.value)
    }

    private companion object {
        inline fun <reified T : Any> proxy(crossinline answer: (String, Array<Any?>?) -> Any?): T =
            Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
                answer(method.name, args)
            } as T
    }
}
