package io.github.gladtbam.koi.feature.player

import android.os.SystemClock
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.player.engine.PreloadedVideo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** 接下来放的那一项，是怎么来的。 */
internal enum class NextKind {
    /** 分段影片的下一段。 */
    PART,

    /** 播放队列里的下一个。 */
    QUEUE,
    EPISODE,

    /** 同一合集里的下一部电影。 */
    MOVIE,
    ;

    /** 换过去算放了几集：分段影片换到下一段不算。 */
    val episodes: Int get() = if (this == PART) 0 else 1
}

internal data class NextItem(val request: PlaybackRequest, val kind: NextKind) {
    val id: String get() = request.itemId

    constructor(item: MediaItem, kind: NextKind) :
        this(PlaybackRequest(itemId = item.id, startPositionMillis = item.resumePositionMillis ?: 0), kind)
}

/**
 * 接下来放的那一项，开始播放时就去找好。分段影片先放完；手机发来的播放队列里还有时是队列的下一个；
 * 都没有时，剧集是下一集，电影是同一合集里的下一部，设置里打开了连播才找。
 */
internal class UpNext(
    private val scope: CoroutineScope,
    private val library: MediaLibraryService,
    private val settings: PlaybackSettingsRepository,
    /** 同一合集里的下一部电影。 */
    private val nextMovie: suspend (Session, itemId: String) -> ServerResult<MediaItem?>,
) {
    val episodes = EpisodeOrder(library, settings)

    /** 没有、还没找到或者没找成时为 null。 */
    private var item: NextItem? = null

    /** 找的时候服务器出错；按频道键时据此提示，不说成已经是最后一集。 */
    var failed = false
        private set
    private var job: Job? = null

    /** 再找一次，见 [await]；不用找时为 null。 */
    private var look: (() -> Unit)? = null

    /** 找过了，后面确实没有了。单集还有下一集、只是没打开自动播放时不算。等找完（[await]）再问。 */
    val isLast: Boolean get() = item == null && !failed

    /** 播放队列里后面的是不是服务器自己加上的，见 [isRestOfSeries]。 */
    private var addedByServer: suspend () -> Boolean = { false }

    /**
     * 找 [current] 的下一项；[nextPart] 是分段影片的下一段，[queued] 是播放队列里后面的，有的话就是第一个，不用找。
     * 找不到（出错、令牌失效）时当作没有，播完就退出；令牌失效由播放请求去发现。
     */
    fun find(session: Session, current: MediaItem, nextPart: MediaItem? = null, queued: List<String> = emptyList()) {
        clear()
        item = nextPart?.let { NextItem(it, NextKind.PART) }
            ?: queued.firstOrNull()?.let { NextItem(PlaybackRequest(itemId = it, resume = true), NextKind.QUEUE) }
        addedByServer = { isRestOfSeries(session, current, queued) }
        if (item != null) return
        val seriesId = current.seriesId
        val currentId = current.part?.filmId ?: current.id
        if (current.type != MediaType.MOVIE && (current.type != MediaType.EPISODE || seriesId == null)) return
        look = {
            failed = false
            job = scope.launch {
                val result = when {
                    seriesId != null -> episodes.next(session, seriesId, current)
                    settings.settings.first().autoPlayCollection -> nextMovie(session, currentId)
                    else -> return@launch
                }
                item = (result as? ServerResult.Success)?.value
                    ?.let { NextItem(it, if (seriesId != null) NextKind.EPISODE else NextKind.MOVIE) }
                failed = result is ServerResult.Failure
            }
        }.also { it() }
    }

    /** 正在换成别的，原来那一个的下一项不算数了。 */
    fun clear() {
        job?.cancel()
        job = null
        look = null
        item = null
        failed = false
    }

    /**
     * 等找完；片子很短或者服务器慢时，播完了可能还没找到。等的时候又重新找了（往队列里加了片子），就等新的。
     * 开始播放时没问到的，这时再问一次：那会儿可能只是断了一下网，不能因此整集都没有下一项。
     */
    suspend fun await(): NextItem? {
        if (failed) look?.invoke()
        while (true) {
            val job = job ?: return item
            job.join()
            if (job === this.job) return item
        }
    }

    /**
     * 这一项放完后不用按键就接着放的；没有，或者设置里关了自动播放时为 null。电影只有打开了合集连播才会找到，
     * 分段影片的下一段总是接着放，特意发来的队列也是。
     */
    suspend fun awaitAutoPlay(): NextItem? {
        val next = await() ?: return null
        if (settings.settings.first().autoPlayNext) return next
        val stops = next.kind == NextKind.EPISODE || (next.kind == NextKind.QUEUE && addedByServer())
        return next.takeUnless { stops }
    }

    /**
     * [queued] 是不是 [current] 之后的全部单集。手机上只投了一集时，Jellyfin 按账号的设置自己把后面的都加上，
     * 看起来和特意投一整部剧一样；关了自动播放下一集的，这时放完一集就停。问不到时当作特意投的。
     */
    private suspend fun isRestOfSeries(session: Session, current: MediaItem, queued: List<String>): Boolean {
        val seriesId = current.seriesId ?: return false
        val next = library.nextEpisode(session, seriesId, current.part?.filmId ?: current.id) as? ServerResult.Success
        if (next?.value?.id != queued.firstOrNull()) return false
        val last = library.nextEpisode(session, seriesId, queued.last()) as? ServerResult.Success ?: return false
        return last.value == null
    }
}

/** 提前读好的下一项。[video] 是视频的开头，不能直接播放、内存不够时没有。 */
internal class PreparedItem(
    val session: Session,
    val detail: ItemDetail,
    val video: PreloadedVideo?,
    val atMillis: Long,
)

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
            it.detail.item.id == itemId && it.session.key == session.key &&
                it.session.server.baseUrl == session.server.baseUrl &&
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
