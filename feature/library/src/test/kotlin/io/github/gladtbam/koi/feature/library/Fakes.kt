package io.github.gladtbam.koi.feature.library

import io.github.gladtbam.koi.core.data.LibraryView
import io.github.gladtbam.koi.core.data.PosterSizeSetting
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseName
import io.github.gladtbam.koi.core.model.BrowseQuery
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.FacetCount
import io.github.gladtbam.koi.core.model.FilterOptions
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.ItemPage
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PosterSize
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.UpcomingEpisode
import io.github.gladtbam.koi.core.model.WatchHistoryPage
import io.github.gladtbam.koi.core.testing.unused
import java.time.LocalDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow

fun item(id: String, type: MediaType = MediaType.MOVIE, name: String = "条目 $id") =
    MediaItem(id = id, type = type, name = name)

/** 一次 browse 请求的参数。 */
data class NameRequest(
    val sort: BrowseSort,
    val filter: BrowseFilter,
    val reversed: Boolean = false,
    val foldersFirst: Boolean = false,
    override val groupCollections: Boolean? = null,
) : GroupedRequest

data class BrowseRequest(
    val parentId: String,
    val kind: BrowseKind,
    val sort: BrowseSort,
    val startIndex: Int,
    val limit: Int,
    val filter: BrowseFilter = BrowseFilter(),
    val details: Boolean = false,
    val reversed: Boolean = false,
    val foldersFirst: Boolean = false,
    override val groupCollections: Boolean? = null,
) : GroupedRequest

/** 内容和名单的请求要一样：合不合成一张。 */
interface GroupedRequest {
    val groupCollections: Boolean?
}

/** 测试里的首字母：拉丁字母取大写，其他都归到 #，不用 ICU。 */
fun testInitial(name: String): Char = name.firstOrNull()?.uppercaseChar()?.takeIf { it in 'A'..'Z' } ?: '#'

/** 直接在当前线程建跳转栏。 */
class DirectJumpIndexBuilder : JumpIndexBuilder() {
    override suspend fun build(names: List<BrowseName>, view: LibraryView, foldersFirst: Boolean): JumpIndex =
        buildJumpIndex(names, ::testInitial, view, foldersFirst)
}

/**
 * 媒体库里有 [items] 这些条目，按请求的位置切出一页返回；[failures] 里有结果时先用它代替。
 * [reportedTotal] 不为 null 时用它当作服务器报的总数。[filtered] 里有这个筛选条件时用它代替 [items]。
 */
class FakeMediaLibraryService : MediaLibraryService by unused() {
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
    val nameRequests = mutableListOf<NameRequest>()

    var options = FilterOptions()
    var upcoming: ServerResult<List<UpcomingEpisode>> = ServerResult.Success(emptyList())
    val optionFailures = ArrayDeque<ServerError>()
    var optionRequests = 0

    private fun itemsFor(filter: BrowseFilter) = filtered[filter] ?: items

    override suspend fun browse(
        session: Session,
        query: BrowseQuery,
        startIndex: Int,
        limit: Int,
        details: Boolean,
    ): ServerResult<ItemPage> {
        requests += query.run {
            BrowseRequest(
                parentId,
                kind,
                sort,
                startIndex,
                limit,
                filter,
                details,
                reversed,
                foldersFirst,
                groupCollections,
            )
        }
        hold?.await()
        failures.removeFirstOrNull()?.let { return ServerResult.Failure(it) }
        val source = itemsFor(query.filter)
        val page = source.drop(startIndex).take(limit)
        return ServerResult.Success(ItemPage(page, reportedTotal ?: source.size))
    }

    override suspend fun browseNames(session: Session, query: BrowseQuery): ServerResult<List<BrowseName>> {
        nameRequests += query.run { NameRequest(sort, filter, reversed, foldersFirst, groupCollections) }
        namesFailure?.let { return ServerResult.Failure(it) }
        return ServerResult.Success(
            names
                ?: itemsFor(query.filter).map {
                    BrowseName(it.id, it.type, it.name, sortName = null, it.productionYear)
                },
        )
    }

    override suspend fun filterOptions(
        session: Session,
        parentId: String,
        kind: BrowseKind,
    ): ServerResult<FilterOptions> {
        optionRequests++
        optionFailures.removeFirstOrNull()?.let { return ServerResult.Failure(it) }
        return ServerResult.Success(options)
    }

    /** 合集的资料，按 ID；没有的读不到。 */
    val details = mutableMapOf<String, ItemDetail>()
    val detailRequests = mutableListOf<String>()

    override suspend fun itemDetail(session: Session, itemId: String): ServerResult<ItemDetail> {
        detailRequests += itemId
        return details[itemId]?.let { ServerResult.Success(it) } ?: ServerResult.Failure(ServerError.ITEM_NOT_FOUND)
    }

    var facets: ServerResult<List<FacetCount>> = ServerResult.Success(emptyList())

    var facetRequests = 0

    override suspend fun facetCounts(
        session: Session,
        parentId: String,
        kind: BrowseKind,
    ): ServerResult<List<FacetCount>> {
        facetRequests++
        return facets
    }

    /** 观看历史，按从第几项开始取；没有的当作空的一页。 */
    val history = mutableMapOf<Int, ServerResult<WatchHistoryPage>>()
    val historyRequests = mutableListOf<Pair<Int, Int>>()

    override suspend fun watchHistory(session: Session, startIndex: Int, limit: Int): ServerResult<WatchHistoryPage> {
        historyRequests += startIndex to limit
        return history[startIndex] ?: ServerResult.Success(WatchHistoryPage(emptyList(), nextStart = null))
    }

    override suspend fun upcomingEpisodes(
        session: Session,
        libraryId: String,
        limit: Int,
    ): ServerResult<List<UpcomingEpisode>> = upcoming.also { calendarRequests += "upcoming" }

    var aired: ServerResult<List<UpcomingEpisode>> = ServerResult.Success(emptyList())

    /** 播出日历读过什么，按先后。 */
    val calendarRequests = mutableListOf<String>()

    override suspend fun airedEpisodes(
        session: Session,
        libraryId: String,
        from: LocalDate,
        to: LocalDate,
        limit: Int,
    ): ServerResult<List<UpcomingEpisode>> = aired.also { calendarRequests += "aired" }

    override suspend fun setFavorite(session: Session, itemId: String, favorite: Boolean): ServerResult<Unit> =
        error("媒体库页用不到")

    override suspend fun resumeItems(session: Session, limit: Int): ServerResult<List<MediaItem>> = error("媒体库页用不到")
    override suspend fun latestItems(
        session: Session,
        library: MediaLibrary,
        limit: Int,
    ): ServerResult<List<MediaItem>> = error("媒体库页用不到")
    override suspend fun seasons(session: Session, seriesId: String): ServerResult<List<MediaItem>> = error("媒体库页用不到")
    override suspend fun nextEpisode(session: Session, seriesId: String, episodeId: String): ServerResult<MediaItem?> =
        error("媒体库页用不到")

    override suspend fun seriesNextUp(session: Session, seriesId: String): ServerResult<MediaItem?> = error("媒体库页用不到")
}

class FakePosterSize : PosterSizeSetting {
    override val size = MutableStateFlow(PosterSize.MEDIUM)
    override fun set(size: PosterSize) = error("测试里用不到")
}
