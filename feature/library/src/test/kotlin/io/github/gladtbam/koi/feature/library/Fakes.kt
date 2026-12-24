package io.github.gladtbam.koi.feature.library

import io.github.gladtbam.koi.core.data.SessionRepository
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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

fun item(id: String, type: MediaType = MediaType.MOVIE, name: String = "条目 $id") = MediaItem(id = id, type = type, name = name)

/** 一次 browse 请求的参数。 */
data class BrowseRequest(
    val parentId: String,
    val kind: BrowseKind,
    val sort: BrowseSort,
    val startIndex: Int,
    val limit: Int,
    val filter: BrowseFilter = BrowseFilter(),
)

/** 测试里的首字母：拉丁字母取大写，其他都归到 #，不用 ICU。 */
fun testInitial(name: String): Char = name.firstOrNull()?.uppercaseChar()?.takeIf { it in 'A'..'Z' } ?: '#'

/** 直接在当前线程建跳转栏。 */
class DirectJumpIndexBuilder : JumpIndexBuilder() {
    override suspend fun build(names: List<BrowseName>): JumpIndex = buildJumpIndex(names, ::testInitial)
}

/**
 * 媒体库里有 [items] 这些条目，按请求的位置切出一页返回；[failures] 里有结果时先用它代替。
 * [reportedTotal] 不为 null 时用它当作服务器报的总数。[filtered] 里有这个筛选条件时用它代替 [items]。
 */
class FakeMediaLibraryService : MediaLibraryService {
    var items: List<MediaItem> = emptyList()
    val filtered = mutableMapOf<BrowseFilter, List<MediaItem>>()
    var reportedTotal: Int? = null
    val failures = ArrayDeque<ServerError>()
    val requests = mutableListOf<BrowseRequest>()

    /** 不为 null 时 [browse] 记下请求以后等它完成才返回。 */
    var hold: CompletableDeferred<Unit>? = null

    /** 不为 null 时 [browseNames] 返回它代替 [items] 的名称，模拟名单和内容对不上。 */
    var names: List<BrowseName>? = null
    var namesFailure: ServerError? = null
    val nameRequests = mutableListOf<Pair<BrowseSort, BrowseFilter>>()

    var options = FilterOptions()
    var upcoming: ServerResult<List<UpcomingEpisode>> = ServerResult.Success(emptyList())
    val optionFailures = ArrayDeque<ServerError>()
    var optionRequests = 0

    private fun itemsFor(filter: BrowseFilter) = filtered[filter] ?: items

    override suspend fun browse(
        session: Session,
        parentId: String,
        kind: BrowseKind,
        sort: BrowseSort,
        filter: BrowseFilter,
        startIndex: Int,
        limit: Int,
    ): ServerResult<ItemPage> {
        requests += BrowseRequest(parentId, kind, sort, startIndex, limit, filter)
        hold?.await()
        failures.removeFirstOrNull()?.let { return ServerResult.Failure(it) }
        val source = itemsFor(filter)
        val page = source.drop(startIndex).take(limit)
        return ServerResult.Success(ItemPage(page, reportedTotal ?: source.size))
    }

    override suspend fun browseNames(
        session: Session,
        parentId: String,
        kind: BrowseKind,
        sort: BrowseSort,
        filter: BrowseFilter,
    ): ServerResult<List<BrowseName>> {
        nameRequests += sort to filter
        namesFailure?.let { return ServerResult.Failure(it) }
        return ServerResult.Success(names ?: itemsFor(filter).map { BrowseName(it.id, it.type, it.name, sortName = null) })
    }

    override suspend fun filterOptions(session: Session, parentId: String, kind: BrowseKind): ServerResult<FilterOptions> {
        optionRequests++
        optionFailures.removeFirstOrNull()?.let { return ServerResult.Failure(it) }
        return ServerResult.Success(options)
    }

    /** 观看历史，按从第几项开始取；没有的当作空的一页。 */
    val history = mutableMapOf<Int, ServerResult<WatchHistoryPage>>()
    val historyRequests = mutableListOf<Pair<Int, Int>>()

    override suspend fun watchHistory(session: Session, startIndex: Int, limit: Int): ServerResult<WatchHistoryPage> {
        historyRequests += startIndex to limit
        return history[startIndex] ?: ServerResult.Success(WatchHistoryPage(emptyList(), nextStart = null))
    }

    override suspend fun upcomingEpisodes(session: Session, libraryId: String, limit: Int): ServerResult<List<UpcomingEpisode>> =
        upcoming

    override suspend fun randomBackdrops(session: Session, limit: Int): ServerResult<List<MediaItem>> = error("媒体库页用不到")

    override suspend fun favorites(session: Session, limit: Int): ServerResult<List<MediaItem>> = error("媒体库页用不到")
    override suspend fun setFavorite(session: Session, itemId: String, favorite: Boolean): ServerResult<Unit> =
        error("媒体库页用不到")

    override suspend fun removeFromResume(session: Session, itemId: String): ServerResult<Unit> = error("媒体库页用不到")

    override suspend fun setPlayed(session: Session, itemId: String, played: Boolean): ServerResult<Unit> =
        error("媒体库页用不到")

    override suspend fun libraries(session: Session): ServerResult<List<MediaLibrary>> = error("媒体库页用不到")
    override suspend fun resumeItems(session: Session, limit: Int): ServerResult<List<MediaItem>> = error("媒体库页用不到")
    override suspend fun nextUp(session: Session, limit: Int): ServerResult<List<MediaItem>> = error("媒体库页用不到")
    override suspend fun latestItems(session: Session, library: MediaLibrary, limit: Int): ServerResult<List<MediaItem>> =
        error("媒体库页用不到")
    override suspend fun itemDetail(session: Session, itemId: String): ServerResult<ItemDetail> = error("媒体库页用不到")
    override suspend fun seasons(session: Session, seriesId: String): ServerResult<List<MediaItem>> = error("媒体库页用不到")
    override suspend fun episodes(session: Session, seriesId: String, seasonId: String): ServerResult<List<MediaItem>> =
        error("媒体库页用不到")
    override suspend fun nextEpisode(session: Session, seriesId: String, episodeId: String): ServerResult<MediaItem?> =
        error("媒体库页用不到")

    override suspend fun previousEpisode(session: Session, seriesId: String, episodeId: String): ServerResult<MediaItem?> =
        error("媒体库页用不到")
    override suspend fun seriesNextUp(session: Session, seriesId: String): ServerResult<MediaItem?> = error("媒体库页用不到")
    override suspend fun search(
        session: Session,
        query: String,
        category: SearchCategory,
        limit: Int,
    ): ServerResult<List<MediaItem>> = error("媒体库页用不到")

    override suspend fun searchNames(session: Session): ServerResult<List<SearchName>> = error("媒体库页用不到")

    override suspend fun itemsByIds(session: Session, ids: List<String>): ServerResult<List<MediaItem>> =
        error("媒体库页用不到")

    override suspend fun person(session: Session, personId: String): ServerResult<PersonDetail> = error("媒体库页用不到")

    override suspend fun personItems(session: Session, personId: String, limit: Int): ServerResult<List<MediaItem>> =
        error("媒体库页用不到")

    override suspend fun collections(session: Session): ServerResult<List<MediaItem>> = error("媒体库页用不到")

    override suspend fun collectionItemIds(session: Session, collectionId: String): ServerResult<List<String>> =
        error("媒体库页用不到")

    override suspend fun suggestions(session: Session, limit: Int): ServerResult<List<MediaItem>> = error("测试里用不到")

    override suspend fun similarItems(session: Session, itemId: String, limit: Int): ServerResult<List<MediaItem>> =
        error("媒体库页用不到")

    override suspend fun extras(session: Session, itemId: String): ServerResult<List<MediaItem>> = error("媒体库页用不到")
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

    override suspend fun update(key: String, transform: (Session) -> Session) = error("测试里用不到")

    override suspend fun remove(key: String, next: String?) = error("测试里用不到")
}

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(
    private val dispatcher: TestDispatcher = UnconfinedTestDispatcher(),
) : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)
    override fun finished(description: Description) = Dispatchers.resetMain()
}

/** 页面正显示着：有人在收集界面状态。盖在下面的页面要晚一些才刷新，见 PlaybackEvents.refreshOnChange。 */
internal fun showing(state: StateFlow<*>) {
    CoroutineScope(Dispatchers.Unconfined).launch { state.collect {} }
}
