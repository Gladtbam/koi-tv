package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.Session
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first

/** 刚放完的电影，或者刚放完最后一集的剧。[id] 是整部电影、整部剧的。 */
data class FinishedTitle(val accountKey: String, val id: String, val name: String)

/** 一部片放完、后面没有要接着放的时，应用据此打开“接着看什么”。播放页是另一个 Activity，不能直接换应用里的页面。 */
@Singleton
class AfterPlay @Inject constructor(private val settings: PlaybackSettingsRepository) {
    private val _finished = MutableSharedFlow<FinishedTitle>(extraBufferCapacity = 1)
    val finished: SharedFlow<FinishedTitle> = _finished.asSharedFlow()

    /** [item] 放到了结尾，它是电影，或者一部剧的最后一集。设置里关了，或者是别的视频（比如花絮）时什么也不做。 */
    suspend fun onFinished(session: Session, item: MediaItem) {
        if (!settings.settings.first().suggestAfterPlay) return
        val seriesId = item.seriesId
        val title = when {
            item.type == MediaType.MOVIE -> FinishedTitle(session.key, item.part?.filmId ?: item.id, item.name)
            item.type == MediaType.EPISODE && seriesId != null ->
                FinishedTitle(session.key, seriesId, item.seriesName ?: item.name)
            else -> return
        }
        _finished.tryEmit(title)
    }
}
