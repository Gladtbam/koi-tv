package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.model.FilmParts
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.QueuedItem
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 换到别的条目：上一个、下一个、播完接着放、跳过片尾、跳过放不了的，以及手机发来的播放队列。
 *
 * 该换成哪一个往往要问服务器，问的时候还在播原来的。所有的换都从这里走，同时只等一个：又按了别的、手机投了别的，
 * 等着的就作废，不会晚到了再换一次。已经在加载新的时（[onLoading]），原来那一个的前后也不算数了，再按下一集不起作用，
 * 免得加载的还是它、队列却往后走了。
 */
internal class ItemSwitcher(
    request: PlaybackRequest,
    private val scope: CoroutineScope,
    private val upNext: UpNext,
    private val toGo: EpisodesToGo,
    private val host: Host,
) : ReportedQueue {
    /** 播放页要提供的。 */
    interface Host {
        /** 正在播分段影片时，它的每一段。 */
        val filmParts: FilmParts?

        /** 跟着一起看的组时让组换到下一项（没有时提示），返回 true；不跟着组时返回 false。 */
        fun groupNext(): Boolean

        /** 同 [groupNext]，换到上一项。 */
        fun groupPrevious(): Boolean

        /** 放掉正在播的、报告它播到了哪里，[watched] 时算看完了。这时队列还是原来的。 */
        fun release(watched: Boolean)

        fun load(request: PlaybackRequest)

        fun showNotice(notice: PlayerNotice)

        suspend fun expireSession()
    }

    private enum class Reason { NEXT, PREVIOUS, ENDED, SKIPPED }

    private class Current(val session: Session, val item: MediaItem) {
        /** 是单集时，它所属的剧。 */
        val seriesId: String? get() = item.seriesId.takeIf { item.type == MediaType.EPISODE }
    }

    /** 手机发来的播放队列；平时只有正在播的这一个，见 [PlayQueue]。跟着一起看的组时按组的播放列表放，这里也只有一个。 */
    override var queue = PlayQueue.of(request)
        private set

    private var recorded = request.recorded

    /** 自动跳过片尾换到了下一项之前的队列，撤销时换回来。 */
    private var queueBeforeSkip: PlayQueue? = null

    /** 自动跳过片尾换过去时数了几集，撤销时还回去。 */
    private var countedBySkip = 0

    /** 服务器已经知道的队列。在报告进度的线程上改。 */
    @Volatile
    private var reported: List<QueuedItem>? = null

    /** 正在播的；正在加载、加载不了时为 null。 */
    private var current: Current? = null
    private var failed = false

    /** 播完了、还没定接着放什么时，没有可放的就调它退出。 */
    private var finish: (suspend () -> Unit)? = null

    private var job: Job? = null
    private var reason = Reason.NEXT
    private val waitingFor: Reason? get() = reason.takeIf { job?.isActive == true }

    /** 按了“上一集”，还在找。 */
    val isFindingPrevious: Boolean get() = waitingFor == Reason.PREVIOUS

    // ---- 播放页告诉这里现在怎样了 ----

    /** 开始加载别的了。 */
    fun onLoading() {
        cancel()
        upNext.clear()
        current = null
        failed = false
    }

    /** 加载不了，停在错误页上。 */
    fun onFailed() {
        failed = true
    }

    /** [item] 加载好、开始播了：去找它放完以后放什么。 */
    fun onStarted(session: Session, item: MediaItem) {
        current = Current(session, item)
        queue = queue.started()
        findNext()
    }

    /** 用户自己跳到了别处：不等着自动接下一项了。按了“下一集”的照样换。 */
    fun onSeek() {
        finish = null
        if (waitingFor == Reason.SKIPPED || waitingFor == Reason.ENDED) cancel()
    }

    /** 在等着换的不换了。 */
    fun cancel() {
        finish = null
        job?.cancel()
        job = null
    }

    // ---- 换 ----

    /** 换成播另外发来的 [request]，记不记录也按它的。 */
    fun play(request: PlaybackRequest) {
        recorded = request.recorded
        play(request, PlayQueue.of(request))
    }

    /** 换成播 [request]，它是 [queue] 里正在播的那一个。[watched]：正在播的算看完了。 */
    private fun play(request: PlaybackRequest, queue: PlayQueue, watched: Boolean = false) {
        cancel()
        host.release(watched)
        // 上一个的结束报告里要的还是原来的队列，放掉以后再换
        this.queue = queue
        host.load(request.continued())
    }

    /** 在电视上另外选了 [item]，从它上次看到的地方开始。有播放队列时，放完它队列接着放。 */
    fun play(item: MediaItem) = play(item.toRequest(), queue.visit(item.id))

    /** 下一集，有播放队列时是队列的下一个，分段影片是下一段。没有时提示；不是剧集、也没有队列时什么都不做。 */
    fun next() {
        if (host.groupNext()) return
        val current = current
        if (current == null) {
            // 这一个放不了，还可以换后面的
            if (failed) queue.next()?.let { play(it.request, it) }
            return
        }
        val part = host.filmParts?.next(current.item.id)
        if (part != null) {
            play(part.toRequest(), queue.toPart(part.id))
            return
        }
        if ((current.seriesId == null && queue.items.size == 1) || waitingFor == Reason.NEXT) return
        launch(Reason.NEXT) {
            val next = upNext.await()
            when {
                next != null -> play(next)
                upNext.failed -> notSwitched(PlayerNotice.LOOKUP_FAILED)
                else -> notSwitched(PlayerNotice.NO_NEXT)
            }
        }
    }

    /** 上一集，顺序和下一集一样（跨季），有播放队列时是队列的上一个。已经是第一个时提示，其余同 [next]。 */
    fun previous() {
        if (host.groupPrevious()) return
        val current = current
        if (current == null) {
            if (failed) queue.previous()?.let { play(it.request, it) }
            return
        }
        val part = host.filmParts?.previous(current.item.id)
        if (part != null) {
            play(part.toRequest(), queue)
            return
        }
        queue.previous()?.let {
            play(it.request, it)
            return
        }
        val seriesId = current.seriesId
        if (seriesId == null) {
            if (queue.items.size > 1) host.showNotice(PlayerNotice.NO_PREVIOUS)
            return
        }
        if (waitingFor == Reason.PREVIOUS) return
        launch(Reason.PREVIOUS) {
            when (val result = upNext.episodes.previous(current.session, seriesId, current.item)) {
                is ServerResult.Success ->
                    result.value
                        ?.let { play(it.toRequest(), queue.visit(it.id, before = true)) }
                        ?: notSwitched(PlayerNotice.NO_PREVIOUS)
                is ServerResult.Failure ->
                    if (result.error == ServerError.SESSION_EXPIRED) {
                        host.expireSession()
                    } else {
                        notSwitched(PlayerNotice.LOOKUP_FAILED)
                    }
            }
        }
    }

    /** 没有可换的，提示一下。这时已经播完了的话，接着照播完处理，不会停在最后一帧。 */
    private fun notSwitched(notice: PlayerNotice) {
        host.showNotice(notice)
        finish?.let(::playNextOr)
    }

    /** 播完了：该接着放下一项时换过去，否则 [finish]。 */
    fun ended(finish: suspend () -> Unit) {
        when (waitingFor) {
            Reason.ENDED -> Unit
            // 快播完时按了“上一集”，还在找：等它找到换过去，没有的话再照播完处理，见 [notSwitched]
            Reason.PREVIOUS -> this.finish = finish
            else -> playNextOr(finish)
        }
    }

    private fun playNextOr(finish: suspend () -> Unit) {
        val next = nextToPlay()
        this.finish = finish
        launch(Reason.ENDED) { next()?.let { play(it) } ?: finish() }
    }

    /**
     * 跳过了一直到片尾的片段：该接着放下一项时换过去、正在播的算看完了，再调 [onSwitched]；否则调 [otherwise]。
     * 换过去以后可以 [undoSkip]。
     */
    fun skippedToEnd(otherwise: () -> Unit, onSwitched: () -> Unit) {
        // 按了“上一集”还在找时，等它换过去
        if (waitingFor == Reason.SKIPPED || waitingFor == Reason.PREVIOUS) return
        val nextToPlay = nextToPlay()
        launch(Reason.SKIPPED) {
            val next = nextToPlay()
            when {
                next == null -> otherwise()
                // 等的时候可能跟上了一起看的组
                host.groupNext() -> Unit
                else -> {
                    val before = queue
                    play(next, watched = true)
                    queueBeforeSkip = before
                    countedBySkip = next.kind.episodes
                    onSwitched()
                }
            }
        }
    }

    /** 播完、跳过片尾后接着放哪一个。按了“下一集”还在找，或者睡眠定时还要再播几集时，不管设置里有没有打开自动播放。 */
    private fun nextToPlay(): suspend () -> NextItem? =
        if (waitingFor == Reason.NEXT || toGo.playsOn) upNext::await else upNext::awaitAutoPlay

    /** 撤销 [skippedToEnd]，换回 [request]。 */
    fun undoSkip(request: PlaybackRequest) {
        toGo.movedOn(-countedBySkip)
        countedBySkip = 0
        play(request, queueBeforeSkip ?: queue)
    }

    /** 正在加载的这一个放不了：队列里还有可以换的就换过去，返回 true。 */
    fun skipUnplayable(): Boolean {
        val next = queue.skip() ?: return false
        queue = next
        host.load(next.request.continued())
        return true
    }

    // ---- 播放队列 ----

    /** 手机上点了“接下来播放”（[next]）或“加到播放队列”：正在播的不动，放完它或者放完整个队列再放。 */
    fun add(itemIds: List<String>, next: Boolean) {
        fun PlayQueue.added() = if (next) addNext(itemIds) else addLast(itemIds)
        queue = queue.added()
        // 撤销自动跳过时换回原来的队列，刚加的也要在里面
        queueBeforeSkip = queueBeforeSkip?.added()
        // 正在加载时，开始播了自然按新的队列找
        if (current != null) findNext()
    }

    override val unreported: List<QueuedItem>? get() = queue.items.takeIf { it !== reported }

    override fun onReported(items: List<QueuedItem>) {
        reported = items
    }

    override fun forgetReported() {
        reported = null
    }

    private fun findNext() {
        val current = current ?: return
        upNext.find(current.session, current.item, host.filmParts?.next(current.item.id), queue.upcoming)
    }

    private fun play(next: NextItem, watched: Boolean = false) {
        toGo.movedOn(next.kind.episodes)
        val queue = when (next.kind) {
            NextKind.PART -> queue.toPart(next.id)
            NextKind.QUEUE -> queue.next() ?: queue
            // 队列放完了，之后和没有队列时一样
            NextKind.EPISODE, NextKind.MOVIE -> PlayQueue.single(next.id)
        }
        play(next.request, queue, watched)
    }

    /** 换过去算放了几集：分段影片换到下一段不算。 */
    private val NextKind.episodes get() = if (this == NextKind.PART) 0 else 1

    private fun launch(reason: Reason, block: suspend () -> Unit) {
        job?.cancel()
        this.reason = reason
        job = scope.launch { block() }
    }

    /** 不记录时，接着放的也不记录，不管上次看到了哪里都从头放。 */
    private fun PlaybackRequest.continued() = when {
        recorded == this@ItemSwitcher.recorded -> this
        exactPosition -> copy(recorded = false)
        else -> copy(recorded = false, startPositionMillis = 0, resume = false)
    }

    private fun MediaItem.toRequest() = PlaybackRequest(itemId = id, startPositionMillis = resumePositionMillis ?: 0)
}
