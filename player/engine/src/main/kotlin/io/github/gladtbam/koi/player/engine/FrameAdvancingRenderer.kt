package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.Clock
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererConfiguration
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SampleStream
import androidx.media3.exoplayer.video.VideoFrameMetadataListener

/**
 * 包在视频渲染器外面，让 [FrameAdvancer] 能在暂停时单独往前走一帧，并记下每一帧的时间。平时只是原样转交。
 */
internal class FrameAdvancingRenderer(renderer: Renderer, private val advancer: FrameAdvancer) :
    ForwardingRenderer(renderer) {

    private var stream: SampleStream? = null
    private var offsetUs = 0L

    /** 字幕层登记的，见 [AssOverlayView]。 */
    private var frameListener: VideoFrameMetadataListener? = null

    private val listener = VideoFrameMetadataListener { presentationTimeUs, releaseTimeNs, format, mediaFormat ->
        advancer.onFrame(presentationTimeUs, rendererTimeUs(presentationTimeUs))
        frameListener?.onVideoFrameAboutToBeRendered(presentationTimeUs, releaseTimeNs, format, mediaFormat)
    }

    /** 最后一帧也显示了。 */
    val hasShownAll: Boolean get() = super.isEnded()

    fun rendererTimeUs(timeUs: Long): Long = timeUs + offsetUs

    /** 暂停着，解码器也不用重新开始就能接着出 [positionUs] 之后的帧。 */
    fun canAdvanceTo(positionUs: Long): Boolean =
        state == Renderer.STATE_ENABLED && super.supportsResetPositionWithoutKeyFrameReset(positionUs)

    /** 位置挪到 [positionUs]，解码器接着往下解：这之后的第一帧马上显示。 */
    fun moveTo(positionUs: Long) = super.resetPosition(positionUs, false)

    fun renderAt(positionUs: Long, elapsedRealtimeUs: Long) = super.render(positionUs, elapsedRealtimeUs)

    override fun init(index: Int, playerId: PlayerId, clock: Clock) {
        super.init(index, playerId, clock)
        // 界面没登记时也要知道显示了哪一帧
        super.handleMessage(Renderer.MSG_SET_VIDEO_FRAME_METADATA_LISTENER, listener)
    }

    override fun handleMessage(messageType: Int, message: Any?) {
        if (messageType == Renderer.MSG_SET_VIDEO_FRAME_METADATA_LISTENER) {
            frameListener = message as VideoFrameMetadataListener?
        } else {
            super.handleMessage(messageType, message)
        }
    }

    override fun enable(
        configuration: RendererConfiguration,
        formats: Array<out Format>,
        stream: SampleStream,
        positionUs: Long,
        joining: Boolean,
        mayRenderStartOfStream: Boolean,
        startPositionUs: Long,
        offsetUs: Long,
        mediaPeriodId: MediaSource.MediaPeriodId,
    ) {
        this.offsetUs = offsetUs
        advancer.onEnabled(this)
        super.enable(
            configuration,
            formats,
            recording(stream),
            positionUs,
            joining,
            mayRenderStartOfStream,
            startPositionUs,
            offsetUs,
            mediaPeriodId,
        )
    }

    override fun replaceStream(
        formats: Array<out Format>,
        stream: SampleStream,
        startPositionUs: Long,
        offsetUs: Long,
        mediaPeriodId: MediaSource.MediaPeriodId,
    ) {
        this.offsetUs = offsetUs
        advancer.timeline.restart()
        super.replaceStream(formats, recording(stream), startPositionUs, offsetUs, mediaPeriodId)
    }

    private fun recording(stream: SampleStream): SampleStream {
        this.stream = stream
        return TimeRecordingStream(stream, advancer.timeline)
    }

    /** 播放器拿它和自己手里的比，看要不要换，所以给原来的。 */
    override fun getStream(): SampleStream? = if (super.getStream() == null) null else stream

    override fun start() {
        advancer.cancel()
        super.start()
    }

    override fun resetPosition(positionUs: Long, sampleStreamIsResetToKeyFrame: Boolean) {
        advancer.cancel()
        advancer.timeline.restart()
        super.resetPosition(positionUs, sampleStreamIsResetToKeyFrame)
    }

    override fun render(positionUs: Long, elapsedRealtimeUs: Long) =
        super.render(advancer.positionUs ?: positionUs, elapsedRealtimeUs)

    override fun isReady(): Boolean = !advancer.hold.isOn && (advancer.isAdvancing || super.isReady())

    override fun disable() {
        advancer.onDisabled(this)
        super.disable()
    }
}

/** 记下读过的每一帧的时间。 */
private class TimeRecordingStream(private val stream: SampleStream, private val timeline: FrameTimeline) :
    SampleStream by stream {

    override fun readData(formatHolder: FormatHolder, buffer: DecoderInputBuffer, readFlags: Int): Int {
        val result = stream.readData(formatHolder, buffer, readFlags)
        val taken =
            result == C.RESULT_BUFFER_READ &&
                readFlags and (SampleStream.FLAG_PEEK or SampleStream.FLAG_OMIT_SAMPLE_DATA) == 0
        if (taken && !buffer.isEndOfStream) timeline.add(buffer.timeUs)
        return result
    }

    // Kotlin 的委托不包括 Java 接口的默认方法
    override fun getFlags(): Int = stream.flags
}
