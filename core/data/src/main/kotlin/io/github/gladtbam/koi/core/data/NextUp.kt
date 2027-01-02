package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.WatchedItem
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 首页的“接下来”：服务器给的和正在重看的（[Rewatches.nextUp]），去掉用户不再追的剧。
 *
 * 看了几集就不想看的剧，服务器会一直列着它的下一集，也没有接口能去掉，所以由 Koi 记着（[DroppedSeriesRepository]），
 * 连同当时列的是哪一集。服务器改列另一集，就是又看了这部剧，在手机上看的也算，这时自动恢复。
 */
@Singleton
class NextUp @Inject constructor(
    private val store: DroppedSeriesRepository,
    private val rewatches: Rewatches,
    private val sessions: SessionRepository,
    private val events: PlaybackEvents,
    @param:ApplicationScope private val scope: CoroutineScope,
) {
    /** 给了 [since] 时，在那以后没看过的剧不列。 */
    suspend fun get(session: Session, limit: Int, since: Instant? = null): ServerResult<List<MediaItem>> {
        val dropped = store.series(session.key).first().associateBy { it.seriesId }
        if (dropped.isEmpty()) return rewatches.nextUp(session, limit, since)
        return when (val result = rewatches.nextUp(session, limit + dropped.size, since)) {
            is ServerResult.Failure -> result
            is ServerResult.Success -> {
                val shown = result.value.filterNot { dropped[it.seriesId]?.isStillAt(it) == true }
                val back = shown.mapNotNullTo(mutableSetOf()) { episode -> episode.seriesId?.takeIf { it in dropped } }
                if (back.isNotEmpty()) store.update(session.key) { all -> all.filterNot { it.seriesId in back } }
                ServerResult.Success(shown.take(limit))
            }
        }
    }

    /** 把“继续观看”[resume] 和“接下来”[nextUp] 合成一行，最近看的在前，见 [mergeNextUp]。 */
    suspend fun merge(
        session: Session,
        resume: List<MediaItem>,
        nextUp: List<MediaItem>,
        history: List<WatchedItem>,
    ): List<MediaItem> = mergeNextUp(resume, nextUp, history, rewatches.watchedAt(session))

    /** 不再列出 [episode] 所在的剧。在应用级作用域里存，按完马上离开页面也能存上。 */
    fun drop(episode: MediaItem) {
        val seriesId = episode.seriesId ?: return
        scope.launch {
            val session = sessions.activeSession.first() ?: return@launch
            val dropped = DroppedSeries(seriesId, episode.id, episode.seasonNumber, episode.episodeNumber)
            store.update(session.key) { all -> all.filterNot { it.seriesId == seriesId } + dropped }
            events.onUserDataChanged(seriesId)
        }
    }

    /** 用户改了主意，重新列出 [seriesId] 这部剧。 */
    fun restore(seriesId: String) {
        scope.launch {
            val session = sessions.activeSession.first() ?: return@launch
            store.update(session.key) { all -> all.filterNot { it.seriesId == seriesId } }
            events.onUserDataChanged(seriesId)
        }
    }
}
