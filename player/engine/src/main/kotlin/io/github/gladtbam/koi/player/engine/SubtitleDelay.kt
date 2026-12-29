package io.github.gladtbam.koi.player.engine

import android.os.SystemClock
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.RendererConfiguration
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SampleStream
import androidx.media3.exoplayer.text.TextRenderer
import io.github.gladtbam.koi.core.model.SubtitleTiming
import java.io.IOException
import java.util.concurrent.CopyOnWriteArraySet

/**
 * 字幕相对视频的延迟，两条字幕各用各的，见 [SubtitleDelays]。正数让字幕晚出现，负数让字幕早出现。
 *
 * 播放线程、字幕预渲染线程和主线程都会读，所以用 volatile；改了以后通知字幕层重画。
 */
internal class SubtitleDelay {

    @Volatile
    var timing = SubtitleTiming()
        private set

    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    fun set(timing: SubtitleTiming) {
        if (this.timing == timing) return
        this.timing = timing
        listeners.forEach { it() }
    }

    /** 视频播到 [positionUs] 时的延迟，微秒。 */
    fun atUs(positionUs: Long): Long = timing.delayUsAt(positionUs)

    /** [listener] 在调用 [set] 的线程上执行。 */
    fun addListener(listener: () -> Unit) {
        listeners += listener
    }

    fun removeListener(listener: () -> Unit) {
        listeners -= listener
    }
}

/** 同时显示的两条字幕各自的延迟：按片子里的字幕对齐过的外挂字幕有自己的时间，另一条不能跟着错开。 */
internal class SubtitleDelays {
    val primary = SubtitleDelay()
    val secondary = SubtitleDelay()

    fun addListener(listener: () -> Unit) {
        primary.addListener(listener)
        secondary.addListener(listener)
    }

    fun removeListener(listener: () -> Unit) {
        primary.removeListener(listener)
        secondary.removeListener(listener)
    }
}

/**
 * 给 Media3 的字幕渲染器（SRT、图形字幕等，ASS 不走这里）一个错开的播放位置：
 * 延迟 d 时，它在视频播到 t 时显示 t - d 的字幕。
 *
 * 播放中调大延迟，相当于字幕渲染器的位置往回退。渲染器已经丢掉了显示过的字幕，退回去的这一小段里
 * 本该显示的上一句补不出来，屏幕上会继续显示当前这句（暂停时一直显示），直到位置重新走到它开始的时间；
 * 之后的字幕照常按新的时间显示。播放中每次只调 0.1 秒，几乎看不出来，所以不为此重新加载（跳转会让画面卡一下）。
 * 字幕提前出现要读到更后面的字幕，超出已缓冲的部分时要等缓冲到了才显示，所以提前的量不宜太大。
 */
internal class DelayedTextRenderer(
    private val renderer: Renderer,
    private val delay: SubtitleDelay,
    /** 逐帧往前走时，视频比播放器的位置靠前，字幕按画面上的那一帧显示。 */
    private val frameAdvancer: FrameAdvancer,
    /** 不为 null 时对选轨报这个轨道类型，见 [KoiTrackSelector]。 */
    private val trackType: Int? = null,
) : ForwardingRenderer(renderer) {

    private val capabilities: RendererCapabilities? = trackType?.let { type ->
        val delegate = renderer.capabilities
        object : RendererCapabilities by delegate {
            override fun getTrackType(): Int = type

            override fun getName(): String = SECONDARY_NAME

            override fun supportsFormat(format: Format): Int = delegate.supportsFormat(format)
        }
    }

    override fun getTrackType(): Int = trackType ?: super.getTrackType()

    override fun getName(): String = if (trackType != null) SECONDARY_NAME else super.getName()

    override fun getCapabilities(): RendererCapabilities = capabilities ?: super.getCapabilities()

    /** 第二条字幕读不出来或者解析出错了，这次播放就不显示它。 */
    private var failed = false

    init {
        frameAdvancer.addFollower { if (state != Renderer.STATE_DISABLED) renderAdvancedFrame() }
    }

    private fun renderAdvancedFrame() {
        val positionUs = frameAdvancer.positionUs ?: return
        try {
            render(positionUs, SystemClock.elapsedRealtime() * 1000)
        } catch (e: ExoPlaybackException) {
            // 播放器不在这里接错误。真的坏了的话，它自己渲染时照样会出错
            Log.w(TAG, "Subtitle of the advanced frame failed", e)
        }
    }

    private var timeline = Timeline.EMPTY
    private var periodId: MediaSource.MediaPeriodId? = null
    private var offsetUs = 0L

    /** 渲染器的位置比片子里的多 [offsetUs]，延迟按片子里的位置算。 */
    private fun delayed(positionUs: Long): Long = positionUs - delay.atUs(positionUs - offsetUs)

    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
        updateStreamEnd()
        unlessFailed { super.render(delayed(frameAdvancer.positionUs ?: positionUs), elapsedRealtimeUs) }
    }

    /**
     * 字幕出错时 Media3 只关掉字幕、视频照播，但它按轨道类型认字幕，不认得第二条的类型，会让整个视频停下。
     * 所以第二条的错误在这里接住，之后当作已经放完；第一条照旧交给 Media3。
     */
    private inline fun unlessFailed(block: () -> Unit) {
        if (failed) return
        try {
            block()
        } catch (e: ExoPlaybackException) {
            fail(e)
        } catch (e: IOException) {
            fail(e)
        }
    }

    private fun fail(e: Exception) {
        if (trackType == null) throw e
        Log.w(TAG, "Second subtitle disabled", e)
        failed = true
    }

    override fun maybeThrowStreamError() = unlessFailed { super.maybeThrowStreamError() }

    override fun isReady(): Boolean = failed || super.isReady()

    override fun isEnded(): Boolean = failed || super.isEnded()

    override fun hasReadStreamToEnd(): Boolean = failed || super.hasReadStreamToEnd()

    override fun setTimeline(timeline: Timeline) {
        this.timeline = timeline
        super.setTimeline(timeline)
    }

    override fun setCurrentStreamFinal() {
        super.setCurrentStreamFinal()
        updateStreamEnd()
    }

    /**
     * 告诉字幕渲染器片子到哪里结束，之后的字幕不再等。Media3 只对 TextRenderer 这个类直接设，包了一层它认不出来：
     * 最后一句字幕的时间超出片长、或者字幕延后时，片子要等字幕放完才算播完，下一集也跟着晚开始。
     * 字幕延迟播放中会改，渲染时每次都重新设。
     */
    private fun updateStreamEnd() {
        if (renderer !is TextRenderer || !renderer.isCurrentStreamFinal) return
        val index = periodId?.let { timeline.getIndexOfPeriod(it.periodUid) } ?: return
        if (index == C.INDEX_UNSET) return
        val durationUs = timeline.getPeriod(index, period).durationUs
        if (durationUs != C.TIME_UNSET) {
            renderer.setFinalStreamEndPositionUs(offsetUs + durationUs - delay.atUs(durationUs))
        }
    }

    private val period = Timeline.Period()

    override fun resetPosition(positionUs: Long, sampleStreamIsResetToKeyFrame: Boolean) {
        super.resetPosition(delayed(positionUs), sampleStreamIsResetToKeyFrame)
    }

    // 启用时渲染器也会按这个位置重置，和 render、resetPosition 一样要挪，不然开始播放后的第一句可能按没挪的位置判断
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
        failed = false
        periodId = mediaPeriodId
        this.offsetUs = offsetUs
        super.enable(
            configuration,
            formats,
            stream,
            delayed(positionUs),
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
        periodId = mediaPeriodId
        this.offsetUs = offsetUs
        super.replaceStream(formats, stream, startPositionUs, offsetUs, mediaPeriodId)
    }

    private companion object {
        const val TAG = "KoiSubtitles"
        const val SECONDARY_NAME = "KoiSecondaryTextRenderer"
    }
}
