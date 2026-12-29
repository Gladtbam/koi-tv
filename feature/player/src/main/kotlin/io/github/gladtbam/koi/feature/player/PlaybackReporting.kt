package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.ApplicationScope
import io.github.gladtbam.koi.core.data.Rewatches
import io.github.gladtbam.koi.core.data.StoppedReports
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.PlayMethod
import io.github.gladtbam.koi.core.model.PlaybackReport
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.QueuedItem
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.isWatchedThrough
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** 播放器现在放到了哪里。 */
internal data class PlaybackPosition(
    val millis: Long,
    /** 还不知道多长时为 null。 */
    val durationMillis: Long?,
    val isPlaying: Boolean,
    /** 播完了。 */
    val ended: Boolean = false,
)

/** 要告诉服务器的播放队列，见 [ItemSwitcher]。 */
internal interface ReportedQueue {
    val queue: PlayQueue

    /** 要告诉服务器的队列；它已经知道时为 null。队列可能很长，变了才带上。 */
    val unreported: List<QueuedItem>?

    /** 服务器知道了队列是 [items]。 */
    fun onReported(items: List<QueuedItem>)

    /** 每个开始播放时都重新告诉服务器。 */
    fun forgetReported()
}

/**
 * 向服务器报告播放：开始、播放中的进度、结束时看到了哪里。在主线程上用。
 * 报告失败不影响播放；结束时正好断网的，[StoppedReports] 会留着以后补。
 */
class PlaybackReporting internal constructor(
    private val stage: PlayerStage,
    private val scope: CoroutineScope,
    private val applicationScope: CoroutineScope,
    private val server: PlaybackService,
    private val stoppedReports: StoppedReports,
    private val rewatched: suspend (Session, MediaItem, finished: Boolean) -> Unit,
    private val queue: ReportedQueue,
    /** 没有播放器时为 null。 */
    private val position: () -> PlaybackPosition?,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    class Factory @Inject constructor(
        private val server: PlaybackService,
        private val stoppedReports: StoppedReports,
        private val rewatches: Rewatches,
        @param:ApplicationScope private val applicationScope: CoroutineScope,
    ) {
        internal fun create(
            stage: PlayerStage,
            scope: CoroutineScope,
            queue: ReportedQueue,
            position: () -> PlaybackPosition?,
        ) = PlaybackReporting(
            stage,
            scope,
            applicationScope,
            server,
            stoppedReports,
            rewatches::played,
            queue,
            position,
        )
    }

    /** 为 false 时什么都不报告，见 [PlaybackRequest.recorded][io.github.gladtbam.koi.core.model.PlaybackRequest.recorded]。 */
    var recorded = true

    private val reports = ProgressReports(applicationScope)
    private var progressJob: Job? = null

    /** 一次播放的标识，开始、进度和结束报告都带上它；换到下一集、换播放方式时换一个。 */
    private var playSessionId = newId()

    /** 已经向服务器报告了开始播放。没开始就失败的话，不报告结束，免得把上次的进度清掉。 */
    private var started = false

    /** 正在报告的是哪一次播放，结束后换一个。在报告进度的线程上也读。 */
    @Volatile
    private var play = Any()

    /** 停着的时候，播放位置是什么时候停在这里的（电视的时钟）；断网停住也算。 */
    private var movedAtMillis: Long? = null

    /** 跳过片尾后马上换集或者退出：位置还在片尾前面，但这一集算看完了。 */
    private var skippedToEnd = false

    /** 换了播放方式。转码时标识用服务器给的（[id]），服务器靠它找到转码任务。 */
    fun useSession(id: String?) {
        playSessionId = id ?: newId()
    }

    /** 每隔一会儿报告一次进度，离开播放页为止。 */
    fun keepReporting() {
        if (progressJob != null) return
        progressJob = scope.launch {
            while (isActive) {
                delay(PROGRESS_INTERVAL_MS)
                if (position()?.isPlaying == true) progress()
            }
        }
    }

    /** 播放器准备好了。这次播放第一次准备好时报告开始，返回 true。 */
    fun onReady(): Boolean {
        if (started) return false
        started = true
        send(PlaybackService::reportStart)
        return true
    }

    /** 位置、暂停、轨道、队列变了：报告一次。还没开始时不报告。 */
    fun progress() {
        if (started) send(PlaybackService::reportProgress)
    }

    /** 停下了，或者跳到了别处：位置是从现在起停在这里的。 */
    fun onMoved() {
        movedAtMillis = nowMillis()
    }

    /** 跳过了片尾，接着就换集或者退出。 */
    fun onSkippedToEnd() {
        skippedToEnd = true
    }

    /**
     * 这一集结束了：记下看到了哪里，用 [release] 放掉播放器，再在应用级作用域里报告，页面关了也能报告完。
     * 播放器要先放掉：服务器停掉转码以后，它要是还来取一段，服务器又会从那里重新转起来。
     */
    fun finish(release: () -> Unit) {
        val report = stopReport()
        release()
        if (report != null) applicationScope.launch { report() }
    }

    private fun stopReport(): (suspend () -> Unit)? {
        // 没有播放器时也要清掉，不能留给下一集
        val skippedToEnd = skippedToEnd.also { skippedToEnd = false }
        val now = position() ?: return null
        val playing = stage.playing ?: return null
        val filmParts = stage.filmParts
        if (skippedToEnd || now.isPlaying) onMoved()
        // 播完、跳过片尾时报告片长，服务器据此标记为已看
        val finished = now.ended || skippedToEnd
        val millis = now.durationMillis?.takeIf { finished } ?: now.millis
        val report = report(playing, millis, now.durationMillis, isPaused = true)
        val item = stage.readyForCurrentItem?.item
        val parentIds = item?.let { setOfNotNull(it.seasonId, it.seriesId, it.part?.filmId) }.orEmpty()
        val filmCompleted = filmParts?.completion(report, now.durationMillis)
        // 分成几段的单集，看完最后一段才算看完
        val watchedThrough =
            (finished || isWatchedThrough(millis, item?.runTimeMillis ?: now.durationMillis)) &&
                filmParts?.next(playing.id) == null
        val movedAt = movedAtMillis ?: nowMillis()
        movedAtMillis = null

        val reportsStop = started && recorded
        started = false
        play = Any()
        queue.forgetReported()
        val unfinished = reports.finish()
        val session = playing.session
        if (reportsStop) {
            return {
                // 报告完各页面就会刷新，重看到哪一集要先记下
                item?.let { rewatched(session, it, watchedThrough) }
                // 服务器同时会停掉这次播放的转码
                stoppedReports.report(session, report, movedAt, parentIds, unfinished)
                filmCompleted?.let { stoppedReports.report(session, it, movedAt) }
            }
        }
        if (!stage.isServerStream) return null
        // 还没开始播放就退出或换掉了，或者不记录：服务器不知道这次播放结束，单独让它停掉转码
        val playSessionId = playSessionId
        return { server.stopTranscode(session, playSessionId) }
    }

    private fun send(send: suspend PlaybackService.(Session, PlaybackReport) -> ServerResult<Unit>) {
        if (!recorded) return
        val now = position() ?: return
        val playing = stage.playing ?: return
        // 等着发的那条可能被更新的进度顶掉，报成了才算服务器知道了队列
        val items = queue.unreported
        val report = report(playing, now.millis, now.durationMillis, isPaused = !now.isPlaying).copy(queue = items)
        val play = play
        reports.send {
            val sent = server.send(playing.session, report) is ServerResult.Success
            // 已经换成别的了就不记：每个开始播放时都重新带上队列
            if (sent && items != null && play === this.play) queue.onReported(items)
        }
    }

    private fun report(
        playing: PlayingItem,
        positionMillis: Long,
        durationMillis: Long?,
        isPaused: Boolean,
    ): PlaybackReport {
        val ready = stage.readyForCurrentItem
        return PlaybackReport(
            itemId = playing.id,
            mediaSourceId = playing.version.id,
            playSessionId = playSessionId,
            positionMillis = stage.filmParts?.reportedPosition(playing.id, positionMillis, durationMillis)
                ?: positionMillis,
            isPaused = isPaused,
            audioStreamIndex = ready?.selectedAudio.forServer(),
            subtitleStreamIndex = ready?.selectedSubtitle.forServer(),
            playMethod = stage.source?.method ?: PlayMethod.DIRECT_PLAY,
            queuedItem = queue.queue.current,
        )
    }

    internal companion object {
        /** Jellyfin 网页端也是大约 10 秒报告一次。 */
        const val PROGRESS_INTERVAL_MS = 10_000L

        private fun newId() = UUID.randomUUID().toString()
    }
}
