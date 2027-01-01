package io.github.gladtbam.koi.player.engine

import android.os.Handler
import android.os.SystemClock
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

/** 最近 [WINDOW_MS] 里从网络下载的速度。[add] 在读取线程上调用，其余在主线程上。 */
internal class DownloadSpeed(private val now: () -> Long = SystemClock::elapsedRealtime) {
    /** 每格 [SLOT_MS] 收到的字节，按时间轮着用。 */
    private val bytes = LongArray(SLOTS)
    private val slots = LongArray(SLOTS) { -1 }
    private var startedAt = now()

    /** [startedAt] 以来收到的字节。 */
    private var received = 0L

    @Synchronized
    fun add(count: Int) {
        val slot = now() / SLOT_MS
        val index = (slot % SLOTS).toInt()
        if (slots[index] != slot) {
            slots[index] = slot
            bytes[index] = 0
        }
        bytes[index] += count.toLong()
        received += count
    }

    /** 从现在开始量，之前的不算。 */
    @Synchronized
    fun restart() {
        slots.fill(-1)
        startedAt = now()
        received = 0
    }

    /** 从 [restart] 到现在平均多快。 */
    @Synchronized
    fun average(): Long = received * 1000 / (now() - startedAt).coerceAtLeast(SLOT_MS)

    @Synchronized
    fun bytesPerSecond(): Long {
        val time = now()
        val newest = time / SLOT_MS
        val total = slots.indices.sumOf { if (slots[it] > newest - SLOTS) bytes[it] else 0 }
        // 最早的一格还在，最新的一格还没过完
        val span = time - maxOf(startedAt, (newest - SLOTS + 1) * SLOT_MS)
        return if (span < SLOT_MS) 0 else total * 1000 / span
    }

    companion object {
        private const val SLOT_MS = 250L
        private const val SLOTS = 12
        const val WINDOW_MS = SLOT_MS * SLOTS
    }
}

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
    /** 存储空间里还有多长，没有下载到存储空间时为 null。 */
    private val storedMillis: (() -> Long)?,
) {
    private val handler = Handler(player.applicationLooper)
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

    private fun onStalled() {
        patience ?: return
        patience.onStalled()
        if (!patience.isLonger) return
        hold.isOn = true
        handler.post(::check)
    }

    /** 隔一会儿看一眼攒够了没有。 */
    private fun check() {
        if (!hold.isOn || patience == null) return
        if (patience.isEnough(aheadMillis(), player.isLoading, toStorage = storedMillis != null)) {
            letGo()
        } else {
            handler.postDelayed(::check, CHECK_MS)
        }
    }

    private fun letGo() {
        hold.isOn = false
        handler.removeCallbacksAndMessages(null)
    }

    /** 照现在的速度，攒好的还能放多久。 */
    private fun aheadMillis(): Long {
        val buffered = player.bufferedPosition - player.currentPosition + (storedMillis?.invoke() ?: 0)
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
