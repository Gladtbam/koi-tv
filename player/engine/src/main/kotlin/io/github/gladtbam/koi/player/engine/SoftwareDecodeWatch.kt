package io.github.gladtbam.koi.player.engine

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener

/**
 * FFmpeg 软解跟不上的视频记成“编码 + 分辨率档位”，比如 `video/wvc1@1080`。
 * 判断能不能直接播放时，记下的不再用 FFmpeg 软解，交给服务器转码；720p 和 1080p 分开记。
 */
object SoftwareDecodeKey {
    fun of(mimeType: String, height: Int): String = "$mimeType@${if (height in 1..720) 720 else 1080}"
}

/**
 * 判断软解跟不上：开始计算后的头 [GRACE_MS] 不算（起播、跳转、继续播放、缓冲后本来就容易丢帧），
 * 之后任意 [WINDOW_MS] 内丢帧超过 [MAX_DROPPED_RATIO] 就算跟不上。按时间取播放器累计的帧数。
 */
internal class DropWindow {
    private data class Sample(val timeMs: Long, val rendered: Long, val dropped: Long)

    private var graceUntilMs = Long.MAX_VALUE
    private val samples = ArrayDeque<Sample>()

    /** 从 [nowMs] 起重新计算。没调用过时不计算。 */
    fun reset(nowMs: Long) {
        graceUntilMs = nowMs + GRACE_MS
        samples.clear()
    }

    /** [rendered]、[dropped] 是累计的帧数。返回 true 表示跟不上。 */
    fun add(nowMs: Long, rendered: Long, dropped: Long): Boolean {
        if (nowMs < graceUntilMs) return false
        val last = samples.lastOrNull()
        // 换了解码器时计数从头算
        if (last != null && (rendered < last.rendered || dropped < last.dropped)) samples.clear()
        samples.addLast(Sample(nowMs, rendered, dropped))
        // 只留一个早于窗口起点的样本作为起点
        while (samples.size >= 2 && samples[1].timeMs <= nowMs - WINDOW_MS) samples.removeFirst()
        val first = samples.first()
        if (nowMs - first.timeMs < WINDOW_MS) return false
        val droppedInWindow = dropped - first.dropped
        val total = droppedInWindow + rendered - first.rendered
        return total > 0 && droppedInWindow > total * MAX_DROPPED_RATIO
    }

    companion object {
        const val GRACE_MS = 10_000L
        const val WINDOW_MS = 30_000L
        const val MAX_DROPPED_RATIO = 0.05
    }
}

/**
 * 盯着 FFmpeg 软解的视频，跟不上时调用 [onTooSlow]，参数见 [SoftwareDecodeKey]，每个播放器最多一次。
 * 硬解的不管：硬解丢帧多半是刷新率、系统卡顿这些原因，换成服务器转码也不一定好。
 * 变速播放时不算：快放时每秒要解的帧更多，跟不上是快放的事，正常速度时不一定跟不上。在主线程上用。
 */
@OptIn(UnstableApi::class)
internal class SoftwareDecodeWatch(
    private val player: ExoPlayer,
    private val onTooSlow: (key: String) -> Unit,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val window = DropWindow()
    private var ffmpeg = false
    private var fired = false
    private var polling = false

    private val analytics = object : AnalyticsListener {
        override fun onVideoDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long,
        ) {
            ffmpeg = MediaLabels.decoderKind(decoderName) == DecoderKind.FFMPEG
            restart()
        }

        override fun onVideoDecoderReleased(eventTime: AnalyticsListener.EventTime, decoderName: String) {
            ffmpeg = false
            update()
        }

        override fun onVideoInputFormatChanged(
            eventTime: AnalyticsListener.EventTime,
            format: androidx.media3.common.Format,
            decoderReuseEvaluation: DecoderReuseEvaluation?,
        ) = restart()
    }

    private val listener = object : Player.Listener {
        // 缓冲后、暂停后继续都会先停再播
        override fun onIsPlayingChanged(isPlaying: Boolean) = restart()

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) = restart()

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK) restart()
        }
    }

    private val poll = object : Runnable {
        override fun run() {
            if (!polling) return
            sample()
            if (polling) handler.postDelayed(this, POLL_MS)
        }
    }

    fun start() {
        player.addAnalyticsListener(analytics)
        player.addListener(listener)
    }

    fun release() {
        polling = false
        handler.removeCallbacks(poll)
        player.removeAnalyticsListener(analytics)
        player.removeListener(listener)
    }

    /** 重新开始计算。播放位置被人为改动、会顺带丢几帧时也要调用。 */
    fun restart() {
        window.reset(clock())
        update()
    }

    private fun update() {
        val active = ffmpeg && !fired && player.isPlaying && player.playbackParameters.speed == 1f
        if (active && !polling) {
            polling = true
            handler.postDelayed(poll, POLL_MS)
        } else if (!active && polling) {
            polling = false
            handler.removeCallbacks(poll)
        }
    }

    private fun sample() {
        val counters = player.videoDecoderCounters?.apply { ensureUpdated() } ?: return
        if (!window.add(clock(), counters.renderedOutputBufferCount.toLong(), counters.droppedBufferCount.toLong())) {
            return
        }
        val format = player.videoFormat ?: return
        val mimeType = format.sampleMimeType ?: return
        fired = true
        update()
        onTooSlow(SoftwareDecodeKey.of(mimeType, format.height))
    }

    private companion object {
        const val POLL_MS = 2_000L
    }
}
