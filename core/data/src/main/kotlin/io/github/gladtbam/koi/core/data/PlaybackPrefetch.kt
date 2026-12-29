package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.Session
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** 详情页显示条目时先把播放要用的准备好，按播放后少等一会儿。 */
interface PlaybackPrefetch {

    /**
     * 详情页显示了 [detail]（能播放的条目或者剧集）：记下详情给播放页用；
     * 设置要求按网速降画质时，在后台先量好网速。返回的任务完成时，要量的已经量好。
     */
    fun itemShown(session: Session, detail: ItemDetail): Job

    /** 刚在详情页读到的 [itemId] 的详情，播放页直接用；超过 [DefaultPlaybackPrefetch.RECENT_MS] 或没读过时为 null。 */
    fun recentDetail(session: Session, itemId: String): ItemDetail?

    /** 播放页改了 [itemId]（比如下载了字幕），记下的详情过时了，丢掉。 */
    fun forget(session: Session, itemId: String) {}
}

@Singleton
internal class DefaultPlaybackPrefetch(
    private val bandwidthEstimator: BandwidthEstimator,
    private val playbackSettings: PlaybackSettingsRepository,
    private val scope: CoroutineScope,
    private val now: () -> Long,
) : PlaybackPrefetch {

    @Inject
    constructor(
        bandwidthEstimator: BandwidthEstimator,
        playbackSettings: PlaybackSettingsRepository,
        @ApplicationScope scope: CoroutineScope,
    ) : this(bandwidthEstimator, playbackSettings, scope, { System.nanoTime() / 1_000_000 })

    private class Recent(val account: String, val detail: ItemDetail, val atMillis: Long)

    private val recent = ArrayDeque<Recent>()
    private var measuring: Job? = null

    override fun itemShown(session: Session, detail: ItemDetail): Job {
        if (detail.versions.isNotEmpty()) {
            synchronized(recent) {
                recent.removeAll { it.account == session.key && it.detail.item.id == detail.item.id }
                recent.addLast(Recent(session.key, detail, now()))
                while (recent.size > MAX_RECENT) recent.removeFirst()
            }
        }
        // 连着翻几个详情页时只量一次；量过的结果用一阵子（见 BandwidthEstimator.CACHE_MS），不会重复量
        measuring?.takeIf { it.isActive }?.let { return it }
        return scope.launch {
            val settings = playbackSettings.settings.first()
            if (!settings.measuresBandwidth(
                    chosen = null,
                    picked = false,
                    canTranscode = session.permissions?.videoTranscoding,
                )
            ) {
                return@launch
            }
            // 等详情页的图片先下完，免得和它们抢网速、量得偏低
            delay(MEASURE_DELAY_MS)
            bandwidthEstimator.estimate(session)
        }.also { measuring = it }
    }

    override fun forget(session: Session, itemId: String) {
        synchronized(recent) { recent.removeAll { it.account == session.key && it.detail.item.id == itemId } }
    }

    override fun recentDetail(session: Session, itemId: String): ItemDetail? = synchronized(recent) {
        recent.lastOrNull { it.account == session.key && it.detail.item.id == itemId }
            ?.takeIf { now() - it.atMillis < RECENT_MS }
            ?.detail
    }

    internal companion object {
        const val RECENT_MS = 60_000L
        const val MEASURE_DELAY_MS = 1_500L
        const val MAX_RECENT = 4
    }
}
