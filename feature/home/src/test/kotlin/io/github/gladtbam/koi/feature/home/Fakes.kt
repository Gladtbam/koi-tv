package io.github.gladtbam.koi.feature.home

import io.github.gladtbam.koi.core.data.HomeLayout
import io.github.gladtbam.koi.core.data.HomeLayoutRepository
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.AddressCheck
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseName
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.DiscoveredServer
import io.github.gladtbam.koi.core.model.FilterOptions
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.ItemPage
import io.github.gladtbam.koi.core.model.LibraryType
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PersonDetail
import io.github.gladtbam.koi.core.model.PlaybackPermissions
import io.github.gladtbam.koi.core.model.QuickConnectState
import io.github.gladtbam.koi.core.model.SearchCategory
import io.github.gladtbam.koi.core.model.SearchName
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.UpcomingEpisode
import io.github.gladtbam.koi.core.model.WatchHistoryPage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description

val testSession = Session(
    server = ServerInfo(
        id = "server-1",
        name = "家里的 NAS",
        version = "12.0.0",
        type = ServerType.JELLYFIN,
        baseUrl = "http://192.168.1.10:8096",
    ),
    userId = "user-1",
    userName = "小明",
    accessToken = "token-1",
)

val movies = MediaLibrary(id = "movies", name = "电影", type = LibraryType.MOVIES, image = null)
val shows = MediaLibrary(id = "shows", name = "动画", type = LibraryType.TV_SHOWS, image = null)
val music = MediaLibrary(id = "music", name = "音乐", type = LibraryType.MUSIC, image = null)

fun item(id: String, type: MediaType = MediaType.MOVIE) = MediaItem(id = id, type = type, name = "条目 $id")

class FakeMediaLibraryService : MediaLibraryService {
    var libraries: ServerResult<List<MediaLibrary>> = ServerResult.Success(listOf(movies, shows))
    var resume: ServerResult<List<MediaItem>> = ServerResult.Success(emptyList())
    var nextUp: ServerResult<List<MediaItem>> = ServerResult.Success(emptyList())
    var favorites: ServerResult<List<MediaItem>> = ServerResult.Success(emptyList())
    val latest = mutableMapOf<String, ServerResult<List<MediaItem>>>()

    /** 请求过“最近添加”的媒体库。 */
    val latestRequested = mutableListOf<String>()

    var suggestions: ServerResult<List<MediaItem>> = ServerResult.Success(emptyList())

    /** 不为空时推荐等它完成才返回，模拟服务器选得慢。 */
    var suggestionsGate: CompletableDeferred<Unit>? = null

    override suspend fun suggestions(session: Session, limit: Int): ServerResult<List<MediaItem>> {
        suggestionsGate?.await()
        return suggestions
    }
    override suspend fun libraries(session: Session) = libraries
    override suspend fun resumeItems(session: Session, limit: Int) = resume
    override suspend fun nextUp(session: Session, limit: Int) = nextUp
    override suspend fun favorites(session: Session, limit: Int): ServerResult<List<MediaItem>> {
        favoritesRequested++
        return favorites
    }

    var favoritesRequested = 0

    override suspend fun watchHistory(session: Session, startIndex: Int, limit: Int): ServerResult<WatchHistoryPage> =
        error("首页用不到")

    override suspend fun upcomingEpisodes(session: Session, libraryId: String, limit: Int): ServerResult<List<UpcomingEpisode>> =
        error("首页用不到")

    override suspend fun randomBackdrops(session: Session, limit: Int): ServerResult<List<MediaItem>> = error("首页用不到")
    override suspend fun setFavorite(session: Session, itemId: String, favorite: Boolean): ServerResult<Unit> =
        error("首页用不到")

    override suspend fun removeFromResume(session: Session, itemId: String): ServerResult<Unit> = error("首页用不到")

    override suspend fun setPlayed(session: Session, itemId: String, played: Boolean): ServerResult<Unit> =
        error("首页用不到")
    override suspend fun latestItems(session: Session, library: MediaLibrary, limit: Int): ServerResult<List<MediaItem>> {
        latestRequested += library.id
        return latest[library.id] ?: ServerResult.Success(emptyList())
    }

    override suspend fun browse(
        session: Session,
        parentId: String,
        kind: BrowseKind,
        sort: BrowseSort,
        filter: BrowseFilter,
        startIndex: Int,
        limit: Int,
    ): ServerResult<ItemPage> {
        browsed += Triple(parentId, sort, filter)
        return pages[parentId] ?: ServerResult.Failure(ServerError.ITEM_NOT_FOUND)
    }

    /** 自己加的行：每个合集（同类的是空字符串）里的内容，和请求过的。 */
    val pages = mutableMapOf<String, ServerResult<ItemPage>>()
    val browsed = mutableListOf<Triple<String, BrowseSort, BrowseFilter>>()

    override suspend fun browseNames(
        session: Session,
        parentId: String,
        kind: BrowseKind,
        sort: BrowseSort,
        filter: BrowseFilter,
    ): ServerResult<List<BrowseName>> = error("首页用不到")

    override suspend fun filterOptions(session: Session, parentId: String, kind: BrowseKind): ServerResult<FilterOptions> =
        error("首页用不到")

    override suspend fun itemDetail(session: Session, itemId: String): ServerResult<ItemDetail> = error("首页用不到")
    override suspend fun seasons(session: Session, seriesId: String): ServerResult<List<MediaItem>> = error("首页用不到")
    override suspend fun episodes(session: Session, seriesId: String, seasonId: String): ServerResult<List<MediaItem>> =
        error("首页用不到")
    override suspend fun nextEpisode(session: Session, seriesId: String, episodeId: String): ServerResult<MediaItem?> =
        error("首页用不到")

    override suspend fun previousEpisode(session: Session, seriesId: String, episodeId: String): ServerResult<MediaItem?> =
        error("首页用不到")
    override suspend fun seriesNextUp(session: Session, seriesId: String): ServerResult<MediaItem?> = error("首页用不到")
    override suspend fun search(
        session: Session,
        query: String,
        category: SearchCategory,
        limit: Int,
    ): ServerResult<List<MediaItem>> = error("首页用不到")

    override suspend fun searchNames(session: Session): ServerResult<List<SearchName>> = error("首页用不到")

    override suspend fun itemsByIds(session: Session, ids: List<String>): ServerResult<List<MediaItem>> =
        ServerResult.Success(ids.map { item(it) })

    override suspend fun person(session: Session, personId: String): ServerResult<PersonDetail> = error("首页用不到")

    override suspend fun personItems(session: Session, personId: String, limit: Int): ServerResult<List<MediaItem>> =
        error("首页用不到")

    override suspend fun collections(session: Session): ServerResult<List<MediaItem>> = error("首页用不到")

    override suspend fun collectionItemIds(session: Session, collectionId: String): ServerResult<List<String>> =
        error("首页用不到")

    override suspend fun similarItems(session: Session, itemId: String, limit: Int): ServerResult<List<MediaItem>> =
        error("首页用不到")

    override suspend fun extras(session: Session, itemId: String): ServerResult<List<MediaItem>> = error("首页用不到")
}

/** 存在内存里的首页布局。 */
class FakeHomeLayoutRepository : HomeLayoutRepository {
    val layouts = MutableStateFlow<Map<String, HomeLayout>>(emptyMap())

    override fun layout(accountKey: String): Flow<HomeLayout> =
        layouts.map { it[accountKey] ?: HomeLayout() }.distinctUntilChanged()

    override suspend fun update(accountKey: String, transform: (HomeLayout) -> HomeLayout) {
        layouts.update { it + (accountKey to transform(it[accountKey] ?: HomeLayout())) }
    }
}

class FakeSessionRepository(initial: Session? = testSession) : SessionRepository {
    override val activeSession = MutableStateFlow(initial)
    override val sessions = MutableStateFlow(emptyList<Session>())

    override suspend fun setActive(session: Session) {
        activeSession.value = session
    }

    override suspend fun expire(key: String) {
        activeSession.value = null
    }

    override suspend fun switchTo(key: String) = error("测试里用不到")

    override suspend fun setPermissions(key: String, permissions: PlaybackPermissions) = error("测试里用不到")

    override suspend fun remove(key: String, next: String?) = error("测试里用不到")
}

class FakeServerAuthenticator : ServerAuthenticator {
    val loggedOut = mutableListOf<Session>()

    override fun discoverLocalServers(): Flow<DiscoveredServer> = emptyFlow()
    override suspend fun connect(address: String): ServerResult<ServerInfo> = error("首页用不到")
    override suspend fun checkAddress(server: ServerInfo, address: String): AddressCheck = error("测试里用不到")

    override suspend fun authenticateByName(server: ServerInfo, username: String, password: String) =
        error("首页用不到")
    override suspend fun isQuickConnectEnabled(server: ServerInfo) = false
    override fun quickConnect(server: ServerInfo): Flow<QuickConnectState> = emptyFlow()
    override suspend fun logout(session: Session) {
        loggedOut += session
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(
    private val dispatcher: TestDispatcher = UnconfinedTestDispatcher(),
) : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)
    override fun finished(description: Description) = Dispatchers.resetMain()
}
