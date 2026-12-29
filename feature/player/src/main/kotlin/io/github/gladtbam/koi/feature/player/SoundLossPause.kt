package io.github.gladtbam.koi.feature.player

import android.os.SystemClock
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

/** 耳机断开、电视关了的那一刻，播放器在做什么。 */
internal enum class PlayingPhase {
    /** 在播，或者缓冲好了就会播。 */
    PLAYING,

    /** 正在换集、换播放方式，新的播放器准备好就会自己播起来。 */
    SWITCHING,

    /** 已经停着。 */
    STOPPED,
}

/** [player] 为 null 时正在换。[wantsToPlay] 是在播或者好了就会播，一起看的组在等别人缓冲也算；[failed] 是停在出错的提示上。 */
internal fun playingPhase(player: Player?, wantsToPlay: Boolean, failed: Boolean): PlayingPhase = when {
    wantsToPlay -> PlayingPhase.PLAYING
    failed || player?.playWhenReady == false -> PlayingPhase.STOPPED
    else -> PlayingPhase.SWITCHING
}

/**
 * 耳机断开、电视关了以后停下来，和按暂停一样。
 *
 * 正好在换集时没有播放器可停：记下来，新的播放器停着开始（[startsPaused]）。
 * 跟着一起看的组时，关电视的人不看了，离开组，别人接着看；耳机断开和自己按暂停一样，整个组一起停。
 */
internal class SoundLossPause(
    private val scope: CoroutineScope,
    private val phase: () -> PlayingPhase,
    private val pause: () -> Unit,
    private val leaveGroup: () -> Unit,
    private val notices: NoticeBoard,
    private val now: () -> Long = SystemClock::elapsedRealtime,
) {
    private var pending: SoundLoss? = null
    private var pendingAt = 0L

    fun onLost(loss: SoundLoss) {
        val current = phase()
        // 组里的人正暂停着、这台正停在出错的提示上时也要离开：不然别人接着看时，这台关着电视也跟着播
        if (loss == SoundLoss.SCREEN) leaveGroup()
        if (current == PlayingPhase.STOPPED) return
        pause()
        if (current == PlayingPhase.SWITCHING) {
            pending = loss
            pendingAt = now()
        } else if (loss == SoundLoss.HEADPHONES) {
            showHeadphonesNotice()
        }
    }

    private fun showHeadphonesNotice() = notices.show(PlayerNotice.HEADPHONES_DISCONNECTED, NoticeBoard.LONG_NOTICE_MS)

    /** 新的播放器该不该停着开始，只算一次。隔得太久的是后来自己选了别的来看，不算。 */
    fun startsPaused(): Boolean {
        val loss = pending ?: return false
        pending = null
        if (now() - pendingAt > PENDING_MS) return false
        // 播放页要等这一步做完才换成新的一集，提示在那之后显示
        if (loss == SoundLoss.HEADPHONES) {
            scope.launch {
                yield()
                showHeadphonesNotice()
            }
        }
        return true
    }

    companion object {
        const val PENDING_MS = 60_000L
    }
}
