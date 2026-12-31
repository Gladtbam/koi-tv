package io.github.gladtbam.koi.player.engine

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererCapabilities
import io.github.gladtbam.koi.core.model.SoundOutput
import java.util.concurrent.ConcurrentHashMap

/**
 * 高于 16 位的音轨（24 位的 FLAC、TrueHD 等）什么时候按原来的精度输出。
 *
 * Koi 的音效都按 16 位处理，所以平时解码出来就是 16 位。没有一样音效会改动声音时换一条路：解码成浮点数
 * （24 位的整数能分毫不差地放进去），直接交给系统。打开了会改动声音的音效、变速，或者设备只收 16 位时仍走原来那条。
 *
 * 两条路各是一组渲染器，见 [KoiRenderersFactory]。该换时要重新选一次轨道，声音会停顿一下。
 */
@OptIn(UnstableApi::class)
internal class FullDepthAudio(
    private val effects: AudioEffects,
    /** 用户限制的声道数；要把多出来的声道混掉时由 Koi 混。 */
    private val maxChannels: Int?,
    private val normalSpeed: () -> Boolean,
    /** 设备收不收高于 16 位的这种音轨。要问系统，放在最后问。 */
    private val deviceTakesIt: (Format) -> Boolean,
    /** 系统开不了这种输出的设备，以后都不用。所有播放器共用。 */
    private val refusals: OutputRefusals,
) {
    /** 在播放线程上调用。 */
    fun allows(format: Format): Boolean = !refusals.isRefused &&
        isDeeperThan16Bits(format) &&
        normalSpeed() &&
        !effects.alters(format.channelCount) &&
        format.channelCount <= (maxChannels ?: Int.MAX_VALUE) &&
        deviceTakesIt(format)

    fun onRefused() = refusals.add()
}

/**
 * 在哪些输出设备上开不了某种输出，下次在它上面就不再试；换到别的设备时照常。[output] 是现在用的设备。
 * 播放线程上问和记，换设备在别的线程上。
 */
internal class OutputRefusals(private val output: () -> SoundOutput) {
    private val refused = ConcurrentHashMap.newKeySet<SoundOutput>()

    val isRefused: Boolean get() = output() in refused

    fun add() {
        refused += output()
    }

    fun clear() = refused.clear()
}

/** 音轨的采样是不是高于 16 位。 */
@OptIn(UnstableApi::class)
internal fun isDeeperThan16Bits(format: Format): Boolean = when (format.sampleMimeType) {
    MimeTypes.AUDIO_RAW -> Util.isEncodingHighResolutionPcm(format.pcmEncoding)
    MimeTypes.AUDIO_FLAC -> (FlacStreamInfo.of(format)?.bitsPerSample ?: 0) > 16
    // 位数在 magic cookie 的第 6 个字节
    MimeTypes.AUDIO_ALAC -> (format.initializationData.firstOrNull()?.getOrNull(5) ?: 0) > 16
    // 文件头里没有写位数，绝大多数是 24 位。DTS-HD 在 MKV 里和普通的 DTS 标得一样，分不出来
    MimeTypes.AUDIO_TRUEHD, MimeTypes.AUDIO_DTS_HD, MimeTypes.AUDIO_DTS -> true
    else -> false
}

/** 设备报告的格式 [encodings]（和 AudioFormat 的值相同）里有没有高于 16 位的。按系统的约定，空的是什么都收。 */
@OptIn(UnstableApi::class)
internal fun takesMoreThan16Bits(encodings: IntArray): Boolean =
    encodings.isEmpty() || encodings.any { it in DEEP_ENCODINGS }

@OptIn(UnstableApi::class)
private val DEEP_ENCODINGS = setOf(C.ENCODING_PCM_FLOAT, C.ENCODING_PCM_24BIT, C.ENCODING_PCM_32BIT)

/** 包在音频渲染器外面，只接 [accepts] 的音轨。 */
@OptIn(UnstableApi::class)
internal class PickyAudioRenderer(renderer: Renderer, private val accepts: (Format) -> Boolean) :
    ForwardingRenderer(renderer) {

    private val picky = object : RendererCapabilities {
        private val all = renderer.capabilities

        override fun getName(): String = all.name

        override fun getTrackType(): Int = all.trackType

        override fun supportsFormat(format: Format): Int = if (accepts(format)) {
            all.supportsFormat(format)
        } else {
            RendererCapabilities.create(C.FORMAT_UNSUPPORTED_SUBTYPE)
        }

        override fun supportsMixedMimeTypeAdaptation(): Int = all.supportsMixedMimeTypeAdaptation()

        override fun setListener(listener: RendererCapabilities.Listener) = all.setListener(listener)

        override fun clearListener() = all.clearListener()
    }

    override fun getCapabilities(): RendererCapabilities = picky
}
