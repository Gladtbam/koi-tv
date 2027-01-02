package io.github.gladtbam.koi.server.emby

import android.util.Log
import io.github.gladtbam.koi.core.model.AddedItem
import io.github.gladtbam.koi.core.model.HomeLibrary
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.WatchHistoryPage
import io.github.gladtbam.koi.server.common.urlEncode
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

/** 首页、观看历史和屏保要的列表。 */
internal class EmbyHomeLibrary(http: EmbyHttp) :
    EmbyLibraryPart(http),
    HomeLibrary {

    override suspend fun libraries(session: Session): ServerResult<List<MediaLibrary>> = call(session) {
        val result = items(session, "/Users/${urlEncode(session.userId)}/Views")
        ServerResult.Success(result.items.map { it.toMediaLibrary(session.server.baseUrl) }.distinctBy { it.id })
    }

    override suspend fun resumeItems(session: Session, limit: Int): ServerResult<List<MediaItem>> = call(session) {
        val result = items(
            session,
            "/Users/${urlEncode(session.userId)}/Items/Resume",
            CARD_QUERY + mapOf("Limit" to limit, "MediaTypes" to "Video", "Recursive" to true),
        )
        ServerResult.Success(result.items.toMediaItems(session.server.baseUrl))
    }

    override suspend fun nextUp(session: Session, limit: Int, since: Instant?): ServerResult<List<MediaItem>> =
        call(session) {
            coroutineScope {
                // 和“接下来”一起要：大多数人读这一页就够了
                val recent = since?.let { async { watchedPage(session, it, page = 0) } }
                // 多取几项：看了一半的集已经在“继续观看”里，这里去掉后还要够数；要去掉很久没看的剧时再多取些
                val asked = if (since == null) limit * 2 else maxOf(limit * 2, NEXT_UP_ASKED)
                val result =
                    items(session, "/Shows/NextUp", CARD_QUERY + mapOf("UserId" to session.userId, "Limit" to asked))
                val episodes = result.items.filter { (it.userData?.playbackPositionTicks ?: 0L) <= 0L }
                val watched = recent?.let { first ->
                    watchedSince(session, since, first, episodes.mapNotNullTo(mutableSetOf()) { it.seriesId })
                        .also { first.cancel() }
                }
                ServerResult.Success(
                    episodes
                        .filter { watched == null || it.seriesId in watched }
                        .take(limit)
                        .toMediaItems(session.server.baseUrl),
                )
            }
        }

    /**
     * [listed] 里哪些剧在 [since] 以后看过。Emby 不能按时间筛“接下来”，从最近看过的单集里找，一页页往前读，[first] 是第一页。
     * 读不到、太久、看得太多没读到那个时候时返回 null：没找到的剧不一定是很久没看，不能为这个让首页一直等着。
     */
    private suspend fun watchedSince(
        session: Session,
        since: Instant,
        first: Deferred<WatchedPage?>,
        listed: Set<String>,
    ): Set<String>? = withTimeoutOrNull(WATCHED_TIMEOUT_MS) {
        val series = mutableSetOf<String>()
        repeat(WATCHED_PAGES) { page ->
            val read = (if (page == 0) first.await() else watchedPage(session, since, page))
                ?: return@withTimeoutOrNull null
            series += read.series
            if (read.isLast || series.containsAll(listed)) return@withTimeoutOrNull series
        }
        null
    }

    /** 一页最近看过的单集是哪些剧的，[isLast] 是再往前的都在那个时候以前。 */
    private class WatchedPage(val series: Set<String>, val isLast: Boolean)

    private suspend fun watchedPage(session: Session, since: Instant, page: Int): WatchedPage? = try {
        val result = items(
            session,
            "/Users/${urlEncode(session.userId)}/Items",
            mapOf(
                "Recursive" to true,
                "IncludeItemTypes" to "Episode",
                "SortBy" to "DatePlayed",
                "SortOrder" to "Descending",
                "StartIndex" to page * WATCHED_PAGE_SIZE,
                "Limit" to WATCHED_PAGE_SIZE,
                "EnableUserData" to true,
                "EnableImages" to false,
                "Fields" to "UserDataLastPlayedDate",
                "EnableTotalRecordCount" to false,
            ),
        )
        val recent = result.items.takeWhile { instant(it.userData?.lastPlayedDate)?.isBefore(since) == false }
        WatchedPage(recent.mapNotNullTo(mutableSetOf()) { it.seriesId }, isLast = recent.size < WATCHED_PAGE_SIZE)
    } catch (e: IOException) {
        Log.w(TAG, "读不到最近看过的剧：${e.javaClass.simpleName}")
        null
    }

    override suspend fun favorites(session: Session, limit: Int): ServerResult<List<MediaItem>> = call(session) {
        val result = items(
            session,
            "/Users/${urlEncode(session.userId)}/Items",
            CARD_QUERY + mapOf(
                "Recursive" to true,
                "IncludeItemTypes" to FAVORITE_TYPES,
                "Filters" to "IsFavorite",
                "SortBy" to "SortName",
                "SortOrder" to "Ascending",
                "Limit" to limit,
                "EnableTotalRecordCount" to false,
            ),
        )
        ServerResult.Success(result.items.toMediaItems(session.server.baseUrl))
    }

    override suspend fun suggestions(session: Session, limit: Int): ServerResult<List<MediaItem>> = call(session) {
        val result = items(
            session,
            "/Users/${urlEncode(session.userId)}/Suggestions",
            // 不限类型时大多是单集
            CARD_QUERY + mapOf("IncludeItemTypes" to "Movie,Series", "Limit" to limit),
        )
        ServerResult.Success(result.items.toMediaItems(session.server.baseUrl))
    }

    override suspend fun randomBackdrops(
        session: Session,
        limit: Int,
        libraryId: String?,
    ): ServerResult<List<MediaItem>> = call(session) {
        val result = items(
            session,
            "/Users/${urlEncode(session.userId)}/Items",
            mapOf(
                "ParentId" to libraryId,
                "Recursive" to true,
                "IncludeItemTypes" to "Movie,Series",
                "ImageTypes" to "Backdrop",
                "SortBy" to "Random",
                "Limit" to limit,
                "EnableUserData" to false,
                "EnableImageTypes" to "Backdrop,Logo",
                "ImageTypeLimit" to 1,
                "Fields" to CARD_FIELDS,
                "EnableTotalRecordCount" to false,
            ),
        )
        ServerResult.Success(
            result.items.toMediaItems(session.server.baseUrl).filter { it.backdrop != null },
        )
    }

    override suspend fun watchHistory(session: Session, startIndex: Int, limit: Int): ServerResult<WatchHistoryPage> =
        call(session) {
            val result = items(
                session,
                "/Users/${urlEncode(session.userId)}/Items",
                CARD_QUERY + mapOf(
                    "Recursive" to true,
                    "IncludeItemTypes" to "Movie,Episode,Video,MusicVideo",
                    "SortBy" to "DatePlayed",
                    "SortOrder" to "Descending",
                    "StartIndex" to startIndex,
                    "Limit" to limit,
                    "Fields" to "$CARD_FIELDS,UserDataLastPlayedDate",
                ),
            )
            val items =
                result.items.map { it.toMediaItem(session.server.baseUrl) to instant(it.userData?.lastPlayedDate) }
            ServerResult.Success(WatchHistoryPage.of(items, startIndex, limit))
        }

    override suspend fun recentlyAdded(session: Session, limit: Int): ServerResult<List<AddedItem>> = call(session) {
        val result = items(
            session,
            "/Users/${urlEncode(session.userId)}/Items",
            mapOf(
                "Recursive" to true,
                "IncludeItemTypes" to "Movie,Episode,Video",
                "Filters" to "IsUnplayed",
                "SortBy" to "DateCreated",
                "SortOrder" to "Descending",
                "Limit" to limit,
                "Fields" to "DateCreated",
                "EnableUserData" to true,
                "EnableImages" to false,
                "EnableTotalRecordCount" to false,
            ),
        )
        ServerResult.Success(
            // 服务器按剧集资料补出来、没有文件的不算入库
            result.items.filterNot { it.isVirtual }.mapNotNull { item ->
                instant(item.dateCreated)?.let { AddedItem(item.toMediaItem(session.server.baseUrl), it) }
            },
        )
    }

    override suspend fun latestItems(
        session: Session,
        library: MediaLibrary,
        limit: Int,
    ): ServerResult<List<MediaItem>> = call(session) {
        val body = http.get(
            session.server.baseUrl,
            "/Users/${urlEncode(session.userId)}/Items/Latest",
            session.accessToken,
            CARD_QUERY + mapOf("ParentId" to library.id, "Limit" to limit, "GroupItems" to true),
        )
        // 这个接口直接返回数组，不是 { Items: [...] }
        val items = EmbyJson.decodeFromString<List<BaseItemDto>>(body)
        ServerResult.Success(items.toMediaItems(session.server.baseUrl))
    }
}

/** 首页“收藏”一行和它的完整列表列出的类型。 */
internal const val FAVORITE_TYPES = "Movie,Series,Episode,Video,MusicVideo,BoxSet"

/** 要去掉很久没看的剧时，“接下来”至少多取到这么多。 */
private const val NEXT_UP_ASKED = 60

/** 找最近看过哪些剧时每次读多少集，最多读几次：大多数人一次就够。 */
private const val WATCHED_PAGE_SIZE = 200
private const val WATCHED_PAGES = 10

/** 首页在等，找这么久还没找完就不筛了。 */
private const val WATCHED_TIMEOUT_MS = 3_000L

private const val TAG = "EmbyHomeLibrary"
