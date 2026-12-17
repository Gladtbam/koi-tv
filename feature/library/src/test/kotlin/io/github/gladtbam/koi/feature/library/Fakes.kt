package io.github.gladtbam.koi.feature.library

import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.ItemPage
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.SearchCategory
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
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

/** 一次 browse 请求的参数。 */
data class BrowseRequest(val parentId: String, val kind: BrowseKind, val sort: BrowseSort, val startIndex: Int, val limit: Int)

/**
 * 媒体库里有 [items] 这些条目，按请求的位置切出一页返回；[failures] 里有结果时先用它代替。
 * [reportedTotal] 不为 null 时用它当作服务器报的总数。
 */
class FakeMediaLibraryService : MediaLibraryService {
    var items: List<MediaItem> = emptyList()
    var reportedTotal: Int? = null
    val failures = ArrayDeque<ServerError>()
    val requests = mutableListOf<BrowseRequest>()

    override suspend fun browse(
        session: Session,
        parentId: String,
        kind: BrowseKind,
        sort: BrowseSort,
        startIndex: Int,
        limit: Int,
    ): ServerResult<ItemPage> {
        requests += BrowseRequest(parentId, kind, sort, startIndex, limit)
        failures.removeFirstOrNull()?.let { return ServerResult.Failure(it) }
        val page = items.drop(startIndex).take(limit)
        return ServerResult.Success(ItemPage(page, reportedTotal ?: items.size))
    }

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
    override suspend fun seriesNextUp(session: Session, seriesId: String): ServerResult<MediaItem?> = error("媒体库页用不到")
    override suspend fun search(
        session: Session,
        query: String,
        category: SearchCategory,
        limit: Int,
    ): ServerResult<List<MediaItem>> = error("媒体库页用不到")
}

class FakeSessionRepository(initial: Session? = testSession) : SessionRepository {
    override val activeSession = MutableStateFlow(initial)
    override val sessions = MutableStateFlow(emptyList<Session>())

    override suspend fun setActive(session: Session) {
        activeSession.value = session
    }

    override suspend fun clearActive() {
        activeSession.value = null
    }

    override suspend fun switchTo(key: String) = error("测试里用不到")

    override suspend fun remove(key: String, next: String?) = error("测试里用不到")
}

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(
    private val dispatcher: TestDispatcher = UnconfinedTestDispatcher(),
) : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)
    override fun finished(description: Description) = Dispatchers.resetMain()
}
