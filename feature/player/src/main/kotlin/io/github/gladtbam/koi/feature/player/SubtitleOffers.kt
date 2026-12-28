package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.model.SubtitleTiming
import io.github.gladtbam.koi.core.model.SubtitleTrack
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 提示把外挂字幕调成 [timing]；[laterMillis] 是现在这里要晚多少才对得上，负数是要早。 */
data class SubtitleOffer(val timing: SubtitleTiming, val laterMillis: Long)

/**
 * 播放外挂字幕时，拿片子里的内封字幕对一对时间，对不上就在右下角提示，按确认键调好。
 * 不自己动手：片子里的字幕也可能是错的。用户调过字幕时间、或者关掉过提示后，这一集不再提。
 */
internal class SubtitleOffers(
    private val stage: PlayerStage,
    private val scope: CoroutineScope,
    private val sync: SubtitleSync,
    private val enabled: suspend () -> Boolean,
    /** 正在显示的外挂字幕要怎么错开；现在看不出来时为 null。 */
    private val measure: suspend () -> SubtitleTiming? = { stage.playback.value?.timingOfEmbedded() },
    private val positionMillis: () -> Long? = { stage.player?.takeIf { it.isPlaying }?.currentPosition },
) : SubtitleOfferActions {
    private var watching: Job? = null
    private var hiding: Job? = null

    /** 有了新的播放器：从头开始，隔一会儿看一次。 */
    fun start() {
        watching?.cancel()
        hide()
        watching = scope.launch {
            var checks = 0
            while (true) {
                // 刚开始播时读到的句子还少，多看几次；一直看不出来就看得少一些
                delay(if (checks < EARLY_CHECKS) CHECK_MS else LATE_CHECK_MS)
                checks = if (check()) EARLY_CHECKS else checks + 1
            }
        }
    }

    override fun accept() {
        val offer = stage.ready?.subtitleOffer ?: return
        hide()
        sync.align(offer.timing)
    }

    override fun dismiss() {
        stage.playing?.subtitleOffersLeft = 0
        hide()
    }

    /** 看出来了（不管对不对得上）时返回 true。 */
    private suspend fun check(): Boolean {
        val playing = stage.playing ?: return false
        val subtitle = shownExternal(playing) ?: return false
        if (positionMillis() == null || !enabled()) return false
        val timing = measure() ?: return false
        // 算的这一会儿里可能换了集、换了字幕，或者正好在调
        val position = positionMillis() ?: return false
        if (stage.playing !== playing || shownExternal(playing) != subtitle) return false
        val later = (timing.delayUsAt(position * 1_000) - playing.subtitleTiming.delayUsAt(position * 1_000)) / 1_000
        if (abs(later) >= MIN_OFF_MS) offer(playing, SubtitleOffer(timing, later))
        return true
    }

    /** 正在单独显示的外挂字幕；这一集不用再提时也是 null。 */
    private fun shownExternal(playing: PlayingItem): SubtitleTrack? {
        val ready = stage.ready ?: return null
        // 两条字幕一起显示时时间也一起调，对齐了这条，另一条就偏了
        if (ready.selectedSecondarySubtitle != null || ready.error != null || ready.subtitleOffer != null) return null
        if (playing.subtitleTimedByHand || playing.subtitleOffersLeft <= 0) return null
        return playing.version.subtitleTracks.firstOrNull { it.index == ready.selectedSubtitle }?.takeIf { it.isExternal }
    }

    private fun offer(playing: PlayingItem, offer: SubtitleOffer) {
        playing.subtitleOffersLeft--
        stage.update { it.copy(subtitleOffer = offer) }
        hiding?.cancel()
        hiding = scope.launch {
            delay(SHOWN_MS)
            stage.update { it.copy(subtitleOffer = null) }
        }
    }

    private fun hide() {
        hiding?.cancel()
        stage.update { it.copy(subtitleOffer = null) }
    }

    companion object {
        const val CHECK_MS = 20_000L
        const val LATE_CHECK_MS = 120_000L
        const val EARLY_CHECKS = 15

        /** 差得比这少看不太出来，两条字幕打轴的习惯也会差这么多。 */
        const val MIN_OFF_MS = 400L

        /** 提示显示多久。 */
        const val SHOWN_MS = 10_000L

        /** 一集里最多提几次：没人理时过一会儿再提一次，片子中间换了剪辑时要再调。 */
        const val MAX_OFFERS = 3
    }
}
