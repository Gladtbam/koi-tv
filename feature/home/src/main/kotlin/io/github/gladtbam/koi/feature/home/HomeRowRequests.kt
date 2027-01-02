package io.github.gladtbam.koi.feature.home

import io.github.gladtbam.koi.core.data.HomeLayout
import io.github.gladtbam.koi.core.data.HomeRowKeys
import io.github.gladtbam.koi.core.data.NextUp
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async

/** 读一次首页要向服务器要的各行，在 [scope] 里一起读。不显示的行不要，值是 null。 */
internal class HomeRowRequests(
    private val scope: CoroutineScope,
    private val session: Session,
    private val layout: HomeLayout,
    private val library: MediaLibraryService,
    nextUp: NextUp,
) {
    private val all = mutableListOf<Deferred<*>>()

    val resume = ifShown(HomeRowKeys.CONTINUE_WATCHING) {
        when (val result = library.resumeItems(session, RESUME_ASKED)) {
            is ServerResult.Success -> ServerResult.Success(result.value.latestOfEachSeries().take(RESUME_LIMIT))
            is ServerResult.Failure -> result
        }
    }
    val nextUp = ifShown(if (layout.mergeNextUp) HomeRowKeys.CONTINUE_WATCHING else HomeRowKeys.NEXT_UP) {
        nextUp.get(session, NEXT_UP_LIMIT, layout.nextUpSince(Instant.now()))
    }

    /** “继续观看”和“接下来”合成一行时才要，用来排先后。 */
    val history = if (layout.mergeNextUp) {
        ifShown(HomeRowKeys.CONTINUE_WATCHING) { library.watchHistory(session, 0, HISTORY_LIMIT) }
    } else {
        null
    }
    val favorites = ifShown(HomeRowKeys.FAVORITES) { library.favorites(session, FAVORITES_LIMIT) }

    /** 自己加的行。 */
    val custom = layout.customRows.mapNotNull { row ->
        ifShown(row.key) { library.itemsOf(session, row, CUSTOM_LIMIT) }?.let { row to it }
    }

    /** 各媒体库的“最近添加”，读到有哪些媒体库以后才能要。 */
    fun latest(libraries: List<MediaLibrary>): List<Pair<MediaLibrary, Deferred<ServerResult<List<MediaItem>>>>> =
        libraries.filter { it.type.isVideo }.mapNotNull { one ->
            ifShown(HomeRowKeys.latest(one.id)) { library.latestItems(session, one, LATEST_LIMIT) }?.let { one to it }
        }

    fun <T> ifShown(key: String, request: suspend () -> ServerResult<T>): Deferred<ServerResult<T>>? =
        if (layout.isRowShown(key)) scope.async { request() }.also(all::add) else null

    /** 不用再读了，还没读完的都停下。 */
    fun cancel() = all.forEach { it.cancel() }

    companion object {
        private const val RESUME_LIMIT = 12

        /** 多读一些：同一部剧只留一集以后还要够数。 */
        private const val RESUME_ASKED = RESUME_LIMIT * 2
        private const val NEXT_UP_LIMIT = 12

        /** 够找到首页上那几部剧最近看过的一集就行。 */
        private const val HISTORY_LIMIT = 100
        const val FAVORITES_LIMIT = 24
        private const val LATEST_LIMIT = 16
        private const val CUSTOM_LIMIT = 20
    }
}

/** 同一部剧有几集都看了一半时，只留最近看的那一集：看过的排在前面。 */
internal fun List<MediaItem>.latestOfEachSeries(): List<MediaItem> = distinctBy { it.seriesId ?: it.id }
