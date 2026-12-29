package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** 服务器一次只能标记一项，同时发几个请求，一季有几百集时也不会等太久。 */
private const val CONCURRENCY = 4

/** 连着这么多次连不上就不再试。只有一次的可能是那一季集数多、服务器太慢，不耽误别的。 */
private const val UNREACHABLE_TO_GIVE_UP = 2

/** 能不能“这一集和之前的都标记为已看”：要知道它是哪部剧、哪一季的。 */
val MediaItem.canMarkPlayedUpTo: Boolean
    get() = type == MediaType.EPISODE && seriesId != null && seasonId != null

/**
 * 把 [episode] 和它之前的单集都标记为看过：前面的各季整季标记，这一季标记到这一集。
 * 已经看过的不动；特别篇（第 0 季）不算在“之前”里，除非 [episode] 自己就是特别篇。
 * [markPlayed] 标记一集或一季，参数是它的 ID。
 *
 * 出错时返回第一个错误，前面的可能已经标记了。一直连不上服务器、登录失效时不再接着试：几百集一个个等超时要很久。
 */
internal suspend fun MediaLibraryService.markPlayedUpTo(
    session: Session,
    episode: MediaItem,
    markPlayed: suspend (itemId: String) -> ServerResult<Unit>,
): ServerResult<Unit> {
    val seriesId = episode.seriesId
    val seasonId = episode.seasonId
    if (seriesId == null || seasonId == null) return ServerResult.Failure(ServerError.ITEM_NOT_FOUND)
    val seasons = when (val result = seasons(session, seriesId)) {
        is ServerResult.Success -> result.value
        is ServerResult.Failure -> return result
    }
    val episodes = when (val result = episodes(session, seriesId, seasonId)) {
        is ServerResult.Success -> result.value
        is ServerResult.Failure -> return result
    }
    val index = episodes.indexOfFirst { it.id == episode.id }
    if (index < 0) return ServerResult.Failure(ServerError.ITEM_NOT_FOUND)

    val number = episode.seasonNumber ?: seasons.firstOrNull { it.id == seasonId }?.seasonNumber
    val earlierSeasons = seasons.filter { season ->
        val other = season.seasonNumber
        number != null && other != null && other in 1..<number && !season.played
    }
    // 服务器会把播出时间在这一季中间的特别篇也列进来
    val upTo =
        episodes.take(index + 1).filter {
            !it.played && (it.seasonNumber == episode.seasonNumber || it.id == episode.id)
        }

    val permits = Semaphore(CONCURRENCY)
    val failure = AtomicReference<ServerResult.Failure?>()
    val expired = AtomicBoolean()
    val unreachable = AtomicInteger()
    coroutineScope {
        (earlierSeasons + upTo).forEach { item ->
            launch {
                permits.withPermit {
                    if (expired.get() || unreachable.get() >= UNREACHABLE_TO_GIVE_UP) return@withPermit
                    when (val result = markPlayed(item.id)) {
                        is ServerResult.Success -> unreachable.set(0)
                        is ServerResult.Failure -> {
                            failure.compareAndSet(null, result)
                            when (result.error) {
                                ServerError.UNREACHABLE -> unreachable.incrementAndGet()
                                ServerError.SESSION_EXPIRED -> expired.set(true)
                                else -> Unit
                            }
                        }
                    }
                }
            }
        }
    }
    return failure.get() ?: ServerResult.Success(Unit)
}
