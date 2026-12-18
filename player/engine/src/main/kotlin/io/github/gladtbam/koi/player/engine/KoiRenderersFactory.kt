package io.github.gladtbam.koi.player.engine

import android.content.Context
import android.os.Handler
import androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.VideoRendererEventListener
import io.github.gladtbam.koi.player.ffmpeg.FfmpegVideoRenderer

/**
 * 视频先用设备的解码器（硬解），设备解不了或超出它的能力（比如 H.264 High 10，也就是 Hi10P）时用 FFmpeg 软解。
 *
 * 音频按这个顺序处理：
 * 1. 直通：HDMI 或光纤另一端的功放、电视能解 AC-3、E-AC-3、DTS、TrueHD 时，原样送过去；
 * 2. 设备自带的解码器；
 * 3. 前两样都不行，或片源超出设备解码器的能力（比如声道数、采样率）时，用 FFmpeg 软解。
 *
 * 1 和 2 都由 [KoiMediaCodecAudioRenderer]（Media3 的 MediaCodecAudioRenderer，FLAC 的输入缓冲区按帧大小配置）负责，
 * FFmpeg 排在它后面。
 * 选轨时同一条音轨两边都能处理的话，选排在前面的；只有 FFmpeg 能完整处理时才用 FFmpeg。
 */
internal class KoiRenderersFactory(
    context: Context,
    private val logVideoStats: Boolean,
) : DefaultRenderersFactory(context) {
    override fun buildVideoRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        eventHandler: Handler,
        eventListener: VideoRendererEventListener,
        allowedVideoJoiningTimeMs: Long,
        out: ArrayList<Renderer>,
    ) {
        super.buildVideoRenderers(
            context,
            EXTENSION_RENDERER_MODE_OFF,
            mediaCodecSelector,
            enableDecoderFallback,
            eventHandler,
            eventListener,
            allowedVideoJoiningTimeMs,
            out,
        )
        out += FfmpegVideoRenderer(
            context,
            allowedVideoJoiningTimeMs,
            eventHandler,
            eventListener,
            MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY,
            logVideoStats,
        )
    }

    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        out: ArrayList<Renderer>,
    ) {
        // 不调用父类：父类只会加 Media3 的 MediaCodecAudioRenderer，再按类名反射加载扩展。
        // 这里换成 Koi 的子类，FFmpeg 由下面直接加，混淆后也不会丢
        out += KoiMediaCodecAudioRenderer(
            context,
            codecAdapterFactory,
            mediaCodecSelector,
            enableDecoderFallback,
            eventHandler,
            eventListener,
            audioSink,
        )
        // 和设备解码器共用同一个 AudioSink：同一时间只有一个音频渲染器在工作
        out += FfmpegAudioRenderer(eventHandler, eventListener, audioSink)
    }
}
