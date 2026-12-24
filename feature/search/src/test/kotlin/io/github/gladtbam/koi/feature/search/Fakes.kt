package io.github.gladtbam.koi.feature.search

import io.github.gladtbam.koi.core.data.OtherAccounts
import io.github.gladtbam.koi.core.data.SearchHistoryRepository
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.data.text.NameInitials
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseName
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.FilterOptions
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.ItemPage
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PersonDetail
import io.github.gladtbam.koi.core.model.SearchCategory
import io.github.gladtbam.koi.core.model.SearchName
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.UpcomingEpisode
import io.github.gladtbam.koi.core.model.WatchHistoryPage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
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

fun item(id: String, type: MediaType = MediaType.MOVIE) = MediaItem(id = id, type = type, name = "条目 $id")

class FakeSessionRepository(session: Session?) : SessionRepository {
    private val active = MutableStateFlow(session)
    override val activeSession: Flow<Session?> = active
    override val sessions: Flow<List<Session>> = active.map { listOfNotNull(it) }
    override suspend fun setActive(session: Session) {
        active.value = session
    }
    override suspend fun switchTo(key: String) = error("测试里用不到")
    override suspend fun expire(key: String) {
        active.value = null
    }
    override suspend fun update(key: String, transform: (Session) -> Session) = error("测试里用不到")

    override suspend fun remove(key: String, next: String?) = error("测试里用不到")

    val isLoggedIn: Boolean get() = active.value != null
}

class FakeOtherAccounts : OtherAccounts {
    var sessions: List<Session> = emptyList()

    /** 过这么久才准备好，比如还在选地址。 */
    var readyAfterMillis = 0L

    override fun searchable(current: Session): Flow<Session> = sessions.asFlow().onStart { delay(readyAfterMillis) }

    override fun switchTo(key: String) = error("测试里用不到")
}

/**
 * 按搜索词和分类返回 [results] 里的结果，没有的返回空列表；[failures] 里有的分类返回失败。
 * 每次请求记在 [requests] 里。
 *
 * 名称表是 [names]，[namesFailure] 不为空时读名称表失败；按 id 取条目时从 [itemsById] 里取。
 */
class FakeMediaLibraryService : MediaLibraryService {
    val results = mutableMapOf<Pair<String, SearchCategory>, List<MediaItem>>()
    val failures = mutableMapOf<SearchCategory, ServerError>()

    /** 其他账号的结果和错误，键是会话的 key；[results] 和 [failures] 只给 [testSession] 用。 */
    val resultsBySession = mutableMapOf<String, Map<Pair<String, SearchCategory>, List<MediaItem>>>()
    val failuresBySession = mutableMapOf<String, ServerError>()
    val requests = mutableListOf<Pair<String, SearchCategory>>()

    var names: List<SearchName> = emptyList()
    var namesFailure: ServerError? = null
    var nameRequests = 0
    val itemsById = mutableMapOf<String, MediaItem>()
    val idRequests = mutableListOf<List<String>>()

    override suspend fun searchNames(session: Session): ServerResult<List<SearchName>> {
        nameRequests++
        namesFailure?.let { return ServerResult.Failure(it) }
        return ServerResult.Success(names)
    }

    override suspend fun itemsByIds(session: Session, ids: List<String>): ServerResult<List<MediaItem>> {
        idRequests += ids
        return ServerResult.Success(ids.mapNotNull(itemsById::get))
    }

    override suspend fun search(
        session: Session,
        query: String,
        category: SearchCategory,
        limit: Int,
    ): ServerResult<List<MediaItem>> {
        if (session.key != testSession.key) {
            failuresBySession[session.key]?.let { return ServerResult.Failure(it) }
            return ServerResult.Success(resultsBySession[session.key]?.get(query to category).orEmpty())
        }
        requests += query to category
        failures[category]?.let { return ServerResult.Failure(it) }
        return ServerResult.Success(results[query to category].orEmpty())
    }

    /** 搜过的词，按顺序，每个词只记一次。 */
    val searchedQueries: List<String> get() = requests.map { it.first }.distinct()

    override suspend fun watchHistory(session: Session, startIndex: Int, limit: Int): ServerResult<WatchHistoryPage> =
        error("搜索页用不到")

    override suspend fun upcomingEpisodes(session: Session, libraryId: String, limit: Int): ServerResult<List<UpcomingEpisode>> =
        error("搜索页用不到")

    override suspend fun randomBackdrops(session: Session, limit: Int): ServerResult<List<MediaItem>> = error("搜索页用不到")

    override suspend fun favorites(session: Session, limit: Int): ServerResult<List<MediaItem>> = error("搜索页用不到")
    override suspend fun setFavorite(session: Session, itemId: String, favorite: Boolean): ServerResult<Unit> =
        error("搜索页用不到")

    override suspend fun removeFromResume(session: Session, itemId: String): ServerResult<Unit> = error("搜索页用不到")

    override suspend fun setPlayed(session: Session, itemId: String, played: Boolean): ServerResult<Unit> =
        error("搜索页用不到")

    override suspend fun libraries(session: Session): ServerResult<List<MediaLibrary>> = error("搜索页用不到")
    override suspend fun resumeItems(session: Session, limit: Int): ServerResult<List<MediaItem>> =
        error("搜索页用不到")
    override suspend fun nextUp(session: Session, limit: Int): ServerResult<List<MediaItem>> = error("搜索页用不到")
    override suspend fun browse(
        session: Session,
        parentId: String,
        kind: BrowseKind,
        sort: BrowseSort,
        filter: BrowseFilter,
        startIndex: Int,
        limit: Int,
    ): ServerResult<ItemPage> = error("搜索页用不到")

    override suspend fun browseNames(
        session: Session,
        parentId: String,
        kind: BrowseKind,
        sort: BrowseSort,
        filter: BrowseFilter,
    ): ServerResult<List<BrowseName>> = error("搜索页用不到")

    override suspend fun filterOptions(session: Session, parentId: String, kind: BrowseKind): ServerResult<FilterOptions> =
        error("搜索页用不到")
    override suspend fun latestItems(session: Session, library: MediaLibrary, limit: Int): ServerResult<List<MediaItem>> =
        error("搜索页用不到")
    override suspend fun itemDetail(session: Session, itemId: String): ServerResult<ItemDetail> = error("搜索页用不到")
    override suspend fun seasons(session: Session, seriesId: String): ServerResult<List<MediaItem>> = error("搜索页用不到")
    override suspend fun episodes(session: Session, seriesId: String, seasonId: String): ServerResult<List<MediaItem>> =
        error("搜索页用不到")
    override suspend fun seriesNextUp(session: Session, seriesId: String): ServerResult<MediaItem?> = error("搜索页用不到")
    override suspend fun nextEpisode(session: Session, seriesId: String, episodeId: String): ServerResult<MediaItem?> =
        error("搜索页用不到")

    override suspend fun previousEpisode(session: Session, seriesId: String, episodeId: String): ServerResult<MediaItem?> =
        error("搜索页用不到")

    override suspend fun person(session: Session, personId: String): ServerResult<PersonDetail> = error("搜索页用不到")

    override suspend fun personItems(session: Session, personId: String, limit: Int): ServerResult<List<MediaItem>> =
        error("搜索页用不到")

    override suspend fun collections(session: Session): ServerResult<List<MediaItem>> = error("搜索页用不到")

    override suspend fun collectionItemIds(session: Session, collectionId: String): ServerResult<List<String>> =
        error("搜索页用不到")

    override suspend fun suggestions(session: Session, limit: Int): ServerResult<List<MediaItem>> = error("测试里用不到")

    override suspend fun similarItems(session: Session, itemId: String, limit: Int): ServerResult<List<MediaItem>> =
        error("搜索页用不到")

    override suspend fun extras(session: Session, itemId: String): ServerResult<List<MediaItem>> = error("搜索页用不到")
}

/** 直接在当前线程算缩写，测试里不切线程。名称用拉丁字母写，缩写取每个词的首字母。 */
class DirectIndexBuilder : InitialsIndexBuilder() {
    override suspend fun build(names: List<SearchName>): List<IndexedName> =
        names.map { IndexedName(it.id, it.category, NameInitials.abbreviationOf(it.name)) }
}

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(
    private val dispatcher: TestDispatcher = UnconfinedTestDispatcher(),
) : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)
    override fun finished(description: Description) = Dispatchers.resetMain()
}

/** 按账号记下搜过的词，最近的在前。 */
class FakeSearchHistoryRepository : SearchHistoryRepository {
    val accounts = MutableStateFlow(emptyMap<String, List<String>>())

    override fun history(accountKey: String): Flow<List<String>> = accounts.map { it[accountKey].orEmpty() }

    override suspend fun record(accountKey: String, query: String) {
        accounts.value += accountKey to (listOf(query) + (accounts.value[accountKey].orEmpty() - query))
    }

    override suspend fun clear(accountKey: String) {
        accounts.value -= accountKey
    }
}

/** 页面正显示着：有人在收集界面状态。盖在下面的页面要晚一些才刷新，见 PlaybackEvents.refreshOnChange。 */
internal fun showing(state: StateFlow<*>) {
    CoroutineScope(Dispatchers.Unconfined).launch { state.collect {} }
}
