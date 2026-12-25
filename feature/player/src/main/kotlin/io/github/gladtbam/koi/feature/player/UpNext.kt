package io.github.gladtbam.koi.feature.player

import android.os.SystemClock
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.player.engine.PreloadedVideo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** 接下来放的那一项，开始播放时就去找好：剧集是下一集；电影是同一合集里的下一部，设置里打开了连播才找。 */
internal class UpNext(
    private val scope: CoroutineScope,
    private val library: MediaLibraryService,
    private val settings: PlaybackSettingsRepository,
    /** 同一合集里的下一部电影。 */
    private val nextMovie: suspend (Session, itemId: String) -> ServerResult<MediaItem?>,
) {
    /** 没有、还没找到或者没找成时为 null。 */
    var item: MediaItem? = null
        private set

    /** 找的时候服务器出错；按频道键时据此提示，不说成已经是最后一集。 */
    var failed = false
        private set
    private var job: Job? = null

    /** [item] 是同一部分段影片的下一段。 */
    private var isNextPart = false

    /**
     * 找 [current] 的下一项；[nextPart] 是分段影片的下一段，有的话就是它，不用找。
     * 找不到（出错、令牌失效）时当作没有，播完就退出；令牌失效由播放请求去发现。
     */
    fun find(session: Session, current: MediaItem, nextPart: MediaItem? = null) {
        job?.cancel()
        item = nextPart
        isNextPart = nextPart != null
        failed = false
        if (nextPart != null) return
        val seriesId = current.seriesId
        val currentId = current.part?.filmId ?: current.id
        if (current.type != MediaType.MOVIE && (current.type != MediaType.EPISODE || seriesId == null)) return
        job = scope.launch {
            val result = when {
                seriesId != null -> library.nextEpisode(session, seriesId, currentId)
                settings.settings.first().autoPlayCollection -> nextMovie(session, currentId)
                else -> return@launch
            }
            item = (result as? ServerResult.Success)?.value
            failed = result is ServerResult.Failure
        }
    }

    /** 等找完；片子很短或者服务器慢时，播完了可能还没找到。 */
    suspend fun await(): MediaItem? {
        job?.join()
        return item
    }

    /**
     * 这一项放完后不用按键就接着放的；没有，或者设置里关了自动播放时为 null。电影只有打开了合集连播才会找到，
     * 分段影片的下一段总是接着放。
     */
    suspend fun awaitAutoPlay(): MediaItem? =
        await()?.takeIf { isNextPart || it.type == MediaType.MOVIE || settings.settings.first().autoPlayNext }
}

/** 提前读好的下一项。[video] 是视频的开头，不能直接播放、内存不够时没有。 */
internal class PreparedItem(val session: Session, val detail: ItemDetail, val video: PreloadedVideo?, val atMillis: Long)

/**
 * 这一项快播完时把下一项的信息读好；能直接播放时再读视频开头的一小段，自动播放或者按“下一集”时出画面更快。
 *
 * 不要字幕，也不请求转码：有的服务器插件第一次被要字幕时才开始转换，转好之前给的是原来的字幕，
 * 而且播放器只要一次，提前要了反而用不上转好的。字幕照常等真的开始播放再要。
 */
internal class NextItemPreparer(
    private val scope: CoroutineScope,
    private val library: MediaLibraryService,
    private val upNext: UpNext,
    /** 该开始读了：快播完了，正在播的也缓冲够了。 */
    private val isTime: () -> Boolean,
    /** 读视频的开头；不能直接播放时返回 null。 */
    private val preloadVideo: suspend (Session, ItemDetail) -> PreloadedVideo?,
    private val now: () -> Long = SystemClock::elapsedRealtime,
) {
    private var prepared: PreparedItem? = null
    private var job: Job? = null

    /** 开始播一项时调用：等到快播完时读下一项。 */
    fun watch(session: Session) {
        cancel()
        job = scope.launch {
            do delay(CHECK_INTERVAL_MS) while (!isTime())
            val next = upNext.await() ?: return@launch
            val detail = (library.itemDetail(session, next.id) as? ServerResult.Success)?.value ?: return@launch
            val atMillis = now()
            prepared = PreparedItem(session, detail, video = null, atMillis)
            preloadVideo(session, detail)?.let { prepared = PreparedItem(session, detail, it, atMillis) }
        }
    }

    fun cancel() {
        job?.cancel()
    }

    /** 取走为 [itemId] 读好的；是别的条目的、别的账号的或者太旧时返回 null，不管用不用得上都丢掉。 */
    fun take(session: Session, itemId: String): PreparedItem? {
        val taken = prepared
        prepared = null
        return taken?.takeIf {
            it.detail.item.id == itemId && it.session.key == session.key && it.session.server.baseUrl == session.server.baseUrl &&
                now() - it.atMillis < VALID_MS
        }
    }

    private companion object {
        /** 隔这么久看一次是不是快播完了。 */
        const val CHECK_INTERVAL_MS = 3_000L

        /** 提前读好的过了这么久还没播，就重新读。 */
        const val VALID_MS = 10 * SleepTimers.MINUTE_MS
    }
}
