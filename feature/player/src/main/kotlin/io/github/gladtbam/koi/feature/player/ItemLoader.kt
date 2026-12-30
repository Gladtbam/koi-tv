package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.PlaybackPrefetch
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.Bandwidth
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.player.engine.PreloadedVideo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** 读好了，可以开始播放的条目。 */
internal class LoadedItem(
    val session: Session,
    /** 分段影片的某一段时，片名和图片是整部片的。 */
    val detail: ItemDetail,
    /** 从哪里开始、用哪些轨道。 */
    val request: PlaybackRequest,
    /** 量到的网速，不用量或者没量成时为 null。 */
    val bandwidth: Bandwidth?,
    /** 提前读好的视频开头，见 [NextItemPreparer]。 */
    val video: PreloadedVideo?,
)

/**
 * 加载要播的条目：读条目的详情，同时量网速，分段影片找到该接着看的那一段，再交给 [Host.start]。
 *
 * 新的加载开始时取消旧的：两次加载都走到建播放器那一步时，先建的那个没人释放，会在后台一直播
 * （比如在本季剧集里很快连选两集）。只在主线程上用。
 */
internal class ItemLoader(
    private val stage: PlayerStage,
    private val scope: CoroutineScope,
    private val sessions: SessionRepository,
    private val library: MediaLibraryService,
    private val prefetch: PlaybackPrefetch,
    private val preparer: ItemPreparer,
    private val plans: PlayPlans,
    private val nextItem: NextItemPreparer,
    first: PlaybackRequest,
    private val host: Host,
) {
    interface Host {
        /** 跟着一起看的组。 */
        val inGroup: Boolean

        /** 要开始加载 [request] 了：正在播的、正在换的都停下。 */
        fun onLoading(request: PlaybackRequest)

        /** 开始播放。还在加载的这段时间里可能被取消。 */
        suspend fun start(item: LoadedItem)

        /** 这一个是播放队列里的：跳过它，放后面的。没有可跳的时返回 false。 */
        fun skipUnplayable(): Boolean

        /** 放不了，要停在错误页上了。 */
        fun onFailed()

        suspend fun expireSession(session: Session)
    }

    /** 正在播放（或正在加载）的是哪一集、怎么播；还没开始播放就失败时，重试按它重来。 */
    var request: PlaybackRequest = first
        private set

    private var job: Job? = null

    fun load(request: PlaybackRequest) {
        this.request = request
        job?.cancel()
        host.onLoading(request)
        stage.ui.value = PlayerUiState.Loading
        job = scope.launch {
            val session = sessions.activeSession.first()
            if (session == null) {
                stage.ui.value = PlayerUiState.Finished
                return@launch
            }
            plans.useAccount(session)
            // 和取条目详情同时量网速，不耽误开始播放；详情页一般已经量好了
            val measuring = async { plans.measureBandwidth(session) }
            // 上一集快播完时读好的，或者刚从详情页过来时详情页读到的，直接用，不再读一次
            val prepared = nextItem.take(session, request.itemId)
            val recent = prepared?.detail ?: prefetch.recentDetail(session, request.itemId)
            when (
                val result =
                    recent?.let { ServerResult.Success(it) } ?: library.itemDetail(session, request.itemId)
            ) {
                is ServerResult.Success -> {
                    val detail = result.value
                    val positioned = if (request.resume) {
                        request.copy(startPositionMillis = detail.item.resumePositionMillis ?: 0, resume = false)
                    } else {
                        request
                    }
                    val part = preparer.findParts(stage, session, detail, positioned, host.inGroup)
                    if (part != positioned) {
                        measuring.cancel()
                        // 这次的加载到此为止，换成加载那一段
                        load(part)
                        return@launch
                    }
                    val shown = stage.filmParts?.present(detail) ?: detail
                    host.start(LoadedItem(session, shown, positioned, measuring.await(), prepared?.video))
                }
                is ServerResult.Failure -> {
                    measuring.cancel()
                    if (result.error == ServerError.SESSION_EXPIRED) {
                        host.expireSession(session)
                    } else {
                        fail(PlayerError.Load(result.error))
                    }
                }
            }
        }
    }

    fun cancel() {
        job?.cancel()
    }

    /**
     * 这一个加载不了。是播放队列里的就跳过它，开始放后面的时提示；网络断了、服务器正在重启时后面的也加载不了，
     * 停在错误页上，重试时还是这一个。
     */
    fun fail(error: PlayerError) {
        val canSkip = !host.inGroup && !(error is PlayerError.Load && error.error.isTemporary)
        if (canSkip && host.skipUnplayable()) return
        host.onFailed()
        stage.ui.value = PlayerUiState.Failed(error)
    }
}
