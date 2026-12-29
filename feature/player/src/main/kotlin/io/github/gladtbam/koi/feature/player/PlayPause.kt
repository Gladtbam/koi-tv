package io.github.gladtbam.koi.feature.player

import android.os.SystemClock
import androidx.media3.common.Player
import kotlinx.coroutines.flow.StateFlow

/** 播放、暂停、跳转要先问的一起看的组，见 [GroupFollower]。 */
internal interface GroupControl {
    /** 正在跟着组播放。 */
    val following: Boolean

    /** 跟着组、组正在等有人缓冲好时为 true。 */
    val waiting: StateFlow<Boolean>

    /** 交给组时返回 true，不跟着组时返回 false，由播放页自己来。 */
    fun play(): Boolean

    fun pause(): Boolean

    fun seekTo(positionMillis: Long): Boolean
}

/**
 * 播放和暂停。跟着一起看的组时交给组；屏幕正在换显示模式、还没开始播放时先记下来，换好以后照做；
 * 暂停很久后继续时往回退一点。只在主线程上用。
 */
internal class PlayPause(
    private val stage: PlayerStage,
    private val player: () -> Player?,
    private val group: GroupControl,
    /** 屏幕正在换显示模式，还不能开始播放。 */
    private val isHolding: () -> Boolean,
    private val elapsedRealtime: () -> Long = SystemClock::elapsedRealtime,
) {
    /** 什么时候暂停的；没暂停，或者暂停后自己跳转过时为 null。 */
    private var pausedAt: Long? = null

    /** 换显示模式、换播放方式之前是暂停的，换好以后也停着，不自己播起来。 */
    private var startPaused = false

    /** 正在播时先停一会儿，见 [holdForNow]。 */
    private var heldForNow = false

    /** 续播时往回退几秒，每次开始播放时从设置里读。 */
    var resumeRewindSeconds = 0

    /** 现在是播放（包括正在缓冲，好了就会播）还是暂停。 */
    val wantsToPlay: Boolean
        get() {
            val player = player() ?: return false
            if (isHolding() && !group.following) return !startPaused
            return player.playWhenReady && player.playbackState != Player.STATE_IDLE &&
                player.playbackState != Player.STATE_ENDED
        }

    val phase: PlayingPhase
        get() = playingPhase(
            player(),
            wantsToPlay || heldForNow || group.waiting.value,
            failed = stage.ready?.error != null,
        )

    /** 新的播放器能不能马上开始播放：跟着一起看的组时先不播，缓冲好了等组让大家一起开始。 */
    val startsRightAway: Boolean get() = !isHolding() && !group.following && !startPaused

    /** 换播放方式时，新的播放器要不要停着。 */
    val staysPaused: Boolean
        get() = !group.following && if (isHolding()) startPaused else player()?.playWhenReady == false

    /** [beforeResuming] 在真的要在本机继续播放之前调用。 */
    fun play(beforeResuming: () -> Unit = {}) {
        heldForNow = false
        if (group.play()) return
        val player = player() ?: return
        beforeResuming()
        if (isHolding()) {
            startPaused = false
            show()
            return
        }
        pausedAt?.takeIf { !player.playWhenReady }?.let { pausedAt ->
            ResumeRewind.afterPause(player.currentPosition, elapsedRealtime() - pausedAt, resumeRewindSeconds)
                ?.let(player::seekTo)
        }
        player.play()
    }

    fun pause() {
        heldForNow = false
        if (group.pause()) return
        if (isHolding()) {
            // 正在切换屏幕的显示模式，还没开始播放：记下来，换好以后也停着
            startPaused = true
            show()
            return
        }
        player()?.pause()
    }

    /** 先停下，等 [resumeHeld] 再接着播。这期间按了播放或暂停、断开了耳机、关了电视，都以那个为准，不再自己播起来。 */
    fun holdForNow() {
        val wasPlaying = wantsToPlay
        pause()
        heldForNow = wasPlaying
    }

    fun resumeHeld() {
        if (heldForNow) play()
    }

    /** 马上要新建播放器。[paused] 是换之前就暂停着，[soundLost] 是刚断开了耳机或者关了电视，都停着开始。 */
    fun onNewPlayer(paused: Boolean, soundLost: Boolean) {
        startPaused = soundLost || paused
        // 换了一集：上一集转到其他设备时的先停一会儿也不算了
        if (!paused) {
            pausedAt = null
            heldForNow = false
        }
    }

    /** 屏幕换好了（或者不用换、换不了），可以开始播放。 */
    fun onDisplaySettled() {
        // 跟着一起看的组时等组让大家一起开始
        if (!group.following && !startPaused) player()?.playWhenReady = true
    }

    fun onPlayWhenReadyChanged(playWhenReady: Boolean) {
        pausedAt = if (playWhenReady) null else elapsedRealtime()
        show()
    }

    /** 暂停时自己挑了位置，继续时就从那里开始。 */
    fun onSeek() {
        pausedAt = null
    }

    /** 播放按钮显示成播放还是暂停。 */
    fun show() {
        val wants = wantsToPlay
        stage.update { it.copy(wantsToPlay = wants) }
    }
}
