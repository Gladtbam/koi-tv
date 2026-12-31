package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** 在卡片上直接播放一部片时放哪一个：剧集和一季是接下来该看的那一集，和详情页的播放按钮一样。 */
class NextToPlay @Inject constructor(
    private val sessions: SessionRepository,
    private val library: MediaLibraryService,
    private val rewatches: Rewatches,
) {
    /** 读不到、一集都没有时为 null。[item] 本来就能播放时马上返回。 */
    suspend fun of(item: MediaItem): MediaItem? {
        val seriesId = when (item.type) {
            MediaType.SERIES -> item.id
            MediaType.SEASON -> item.seriesId ?: return null
            else -> return item
        }
        val session = sessions.activeSession.first() ?: return null
        val seasonId = item.id.takeIf { item.type == MediaType.SEASON }
        return when (val result = withTimeoutOrNull(TIMEOUT_MS) { find(session, seriesId, seasonId) }) {
            is ServerResult.Success -> result.value
            is ServerResult.Failure -> {
                if (result.error == ServerError.SESSION_EXPIRED) sessions.expire(session)
                null
            }
            null -> null
        }
    }

    private suspend fun find(session: Session, seriesId: String, seasonId: String?): ServerResult<MediaItem?> {
        // 正在重看的以重看的为准，再是服务器说的。选的是一季时，接下来的一集不在这一季里就不算
        for (next in listOf(rewatches::next, library::seriesNextUp)) {
            val result = next(session, seriesId)
            if (result !is ServerResult.Success) return result
            if (result.value != null && (seasonId == null || result.value?.seasonId == seasonId)) return result
        }
        if (seasonId == null) return library.firstRegularEpisode(session, seriesId)
        return when (val episodes = library.episodes(session, seriesId, seasonId)) {
            is ServerResult.Success -> {
                val all = episodes.value
                ServerResult.Success(all.firstOrNull { !it.played } ?: all.firstOrNull())
            }
            is ServerResult.Failure -> episodes
        }
    }

    private companion object {
        /** 等了这么久还没读到就不等了，去详情页看。 */
        const val TIMEOUT_MS = 8_000L
    }
}
