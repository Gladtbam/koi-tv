package io.github.gladtbam.koi.player.engine

import android.content.Context
import android.os.Handler
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector

/**
 * Media3 的 MediaCodecAudioRenderer。Koi 用它的两个实例，见 [KoiRenderersFactory]：
 * - [directOnly] 为 true：只接 [AudioSink] 能原样播放的音轨，也就是直通给功放或电视的 AC-3 等，以及 PCM，不经过解码器；
 * - [directOnly] 为 false：用设备自带的解码器，给 FFmpeg 解不了的格式兜底。
 *
 * 配置设备解码器的输入缓冲区时，FLAC 按 STREAMINFO 里的最大帧大小来，见 [FlacInputSize]。
 *
 * [passthroughAllowed] 对某种 MIME 类型返回 false 时，[directOnly] 的实例不直通这种压缩音频（PCM 照样接），改由后面的渲染器解码：
 * 用户在设置里关掉了；或者在变速播放，直通的音频不能变速，要先解码成 PCM，见 [KoiPlayback.playbackSpeed]。
 */
internal class KoiMediaCodecAudioRenderer(
    context: Context,
    codecAdapterFactory: MediaCodecAdapter.Factory,
    mediaCodecSelector: MediaCodecSelector,
    enableDecoderFallback: Boolean,
    eventHandler: Handler?,
    eventListener: AudioRendererEventListener?,
    private val audioSink: AudioSink,
    private val directOnly: Boolean,
    private val passthroughAllowed: (mimeType: String?) -> Boolean = { true },
) : MediaCodecAudioRenderer(
    context,
    codecAdapterFactory,
    mediaCodecSelector,
    enableDecoderFallback,
    eventHandler,
    eventListener,
    audioSink,
) {
    override fun getName(): String = if (directOnly) DIRECT_NAME else super.getName()

    override fun supportsFormat(mediaCodecSelector: MediaCodecSelector, format: Format): Int {
        // 要解码的留给后面的渲染器
        if (directOnly && MimeTypes.isAudio(format.sampleMimeType)) {
            val passthrough = format.sampleMimeType != MimeTypes.AUDIO_RAW
            if (!audioSink.supportsFormat(format) || (passthrough && !passthroughAllowed(format.sampleMimeType))) {
                return RendererCapabilities.create(C.FORMAT_UNSUPPORTED_SUBTYPE)
            }
        }
        return super.supportsFormat(mediaCodecSelector, format)
    }

    override fun getCodecMaxInputSize(
        codecInfo: MediaCodecInfo,
        format: Format,
        streamFormats: Array<out Format>,
    ): Int {
        // 同一个解码器可能接着解后面的流，按它们当中最大的帧来
        val flacMaxFrameSize = (streamFormats.asSequence() + format).maxOf(FlacInputSize::of)
        return maxOf(super.getCodecMaxInputSize(codecInfo, format, streamFormats), flacMaxFrameSize)
    }

    private companion object {
        const val DIRECT_NAME = "KoiDirectAudioRenderer"
    }
}
