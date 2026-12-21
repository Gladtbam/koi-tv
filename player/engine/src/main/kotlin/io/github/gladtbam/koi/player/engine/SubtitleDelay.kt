package io.github.gladtbam.koi.player.engine

import androidx.media3.common.Format
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.RendererConfiguration
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SampleStream
import java.util.concurrent.CopyOnWriteArraySet

/**
 * 字幕相对视频的延迟，一次播放内所有字幕共用。正数让字幕晚出现，负数让字幕早出现。
 *
 * 播放线程、字幕预渲染线程和主线程都会读，所以用 volatile；改了以后通知字幕层重画。
 */
internal class SubtitleDelay {

    @Volatile
    var delayUs: Long = 0
        private set

    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    fun set(delayUs: Long) {
        if (this.delayUs == delayUs) return
        this.delayUs = delayUs
        listeners.forEach { it() }
    }

    /** [listener] 在调用 [set] 的线程上执行。 */
    fun addListener(listener: () -> Unit) {
        listeners += listener
    }

    fun removeListener(listener: () -> Unit) {
        listeners -= listener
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
    renderer: Renderer,
    private val delay: SubtitleDelay,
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

    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
        super.render(positionUs - delay.delayUs, elapsedRealtimeUs)
    }

    override fun resetPosition(positionUs: Long, sampleStreamIsResetToKeyFrame: Boolean) {
        super.resetPosition(positionUs - delay.delayUs, sampleStreamIsResetToKeyFrame)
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
        super.enable(
            configuration,
            formats,
            stream,
            positionUs - delay.delayUs,
            joining,
            mayRenderStartOfStream,
            startPositionUs,
            offsetUs,
            mediaPeriodId,
        )
    }

    private companion object {
        const val SECONDARY_NAME = "KoiSecondaryTextRenderer"
    }
}
