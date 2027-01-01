package io.github.gladtbam.koi.player.engine

import android.os.Handler
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl

/**
 * 正在缓冲时的下载速度 [bytesPerSecond]、这次缓冲以来的平均速度 [averageBytesPerSecond] 和离开始播放还差多少 [percent]（0 到 99）。
 * [rebuffering]：播着播着卡住的；刚开始播、跳转后的缓冲不是。[isLonger]：连着卡过几次，这次多攒一些再放。
 */
data class BufferingState(
    val bytesPerSecond: Long,
    val averageBytesPerSecond: Long,
    val percent: Int,
    val rebuffering: Boolean,
    val isLonger: Boolean = false,
)

/**
 * 存储空间里的那一段：[millis] 是还有多长，[isFilling] 是还在不在往里下载，[isComplete] 是后面的都已经下载完了，
 * 没有用上存储空间时为 null。在主线程上读。
 */
internal class StorageAhead(val millis: () -> Long, val isFilling: () -> Boolean, val isComplete: () -> Boolean?)

/**
 * 缓冲到了哪一步，见 [BufferingState]。
 *
 * 播放器要攒够几秒才开始播：跳转、刚开始时少一些，数和 `DefaultLoadControl` 的默认值一致；播着播着卡住后要多少由 [patience] 定，
 * 比平时多时用 [hold] 拦着播放器。[patience] 为 null 时不多等。
 */
internal class BufferingMeter(
    private val player: Player,
    private val speed: DownloadSpeed,
    private val patience: RebufferPatience?,
    private val hold: PlaybackHold,
    /** 没有下载到存储空间时为 null。 */
    private val storage: StorageAhead?,
    /** 连接断了，正在重试。 */
    private val isReconnecting: () -> Boolean,
) {
    private val handler = Handler(player.applicationLooper)
    private val longer = patience?.let {
        LongerRebuffer(it, hold, ::aheadMillis, player::isLoading, ::isFilling, isReconnecting)
    }
    private var rebuffering = false
    private var wasReady = false

    private val listener = object : Player.Listener {
        // 跳转时这个回调在状态变成缓冲之前
        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            if (reason != Player.DISCONTINUITY_REASON_SEEK) return
            wasReady = false
            rebuffering = false
            letGo()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_BUFFERING) {
                rebuffering = wasReady
                speed.restart()
                if (rebuffering) onStalled()
            }
            wasReady = playbackState == Player.STATE_READY
        }
    }.also(player::addListener)

    fun state(): BufferingState = BufferingState(
        bytesPerSecond = speed.bytesPerSecond(),
        averageBytesPerSecond = speed.average(),
        percent = patience?.takeIf { rebuffering }?.percent(aheadMillis())
            ?: percent(player.bufferedPosition - player.currentPosition, player.playbackParameters.speed, rebuffering),
        rebuffering = rebuffering,
        isLonger = hold.isOn,
    )

    /** 下载时有多快。还没量到过，或者后面的全读完了、不再下载时为 null，不能写成网速是 0。 */
    val downloadSpeed: Long?
        get() {
            val complete = storage?.isComplete() ?: player.duration.let { it > 0 && player.bufferedPosition >= it }
            return if (complete) null else speed.whileDownloading()
        }

    private fun onStalled() {
        if (longer?.onStalled() == true) handler.post(::check)
    }

    /** 隔一会儿看一眼攒够了没有。 */
    private fun check() {
        if (longer?.stillWaits() == true) handler.postDelayed(::check, CHECK_MS)
    }

    private fun letGo() {
        hold.isOn = false
        handler.removeCallbacksAndMessages(null)
    }

    private fun isFilling(): Boolean = storage?.isFilling() == true

    /** 照现在的速度，攒好的还能放多久。 */
    private fun aheadMillis(): Long {
        val buffered = player.bufferedPosition - player.currentPosition + (storage?.millis() ?: 0)
        return (buffered / player.playbackParameters.speed).toLong()
    }

    fun release() {
        letGo()
        player.removeListener(listener)
    }

    companion object {
        private const val CHECK_MS = 250L

        fun percent(bufferedMillis: Long, speed: Float, rebuffering: Boolean): Int {
            val needed = if (rebuffering) {
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS
            } else {
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS
            }
            return (bufferedMillis / speed / needed * 100).toInt().coerceIn(0, 99)
        }
    }
}
