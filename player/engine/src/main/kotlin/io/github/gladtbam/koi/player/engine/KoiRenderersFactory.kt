package io.github.gladtbam.koi.player.engine

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.MimeTypes
import androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.AudioTrackAudioOutputProvider
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.video.VideoRendererEventListener
import io.github.gladtbam.koi.player.ffmpeg.FfmpegVideoRenderer

/**
 * 视频先用设备的解码器（硬解），设备解不了或超出它的能力（比如 H.264 High 10，也就是 Hi10P）时用 FFmpeg 软解，
 * 见 [DeviceDecoderSupport.needsSoftware]；[preferSoftwareVideo] 时 FFmpeg 能解的都软解。
 *
 * 音频按这个顺序处理：
 * 1. 直通：能原样交给 AudioSink 的不解码，包括 HDMI 或光纤另一端的功放、电视能解的 AC-3、E-AC-3、DTS、TrueHD，
 *    以及本来就是 PCM 的音轨；
 * 2. 其余一律用 FFmpeg 软解。各家芯片的音频解码器表现不一（有的没有杜比授权，有的 FLAC 大帧会出错），
 *    统一用 FFmpeg，各设备的声音一致；
 *    [dolbyDigital] 打开时，多声道的解码后再编成 AC-3 输出，见 [DolbyDigitalAudioSink]；
 * 3. Koi 的 FFmpeg 只编了常见的几种解码器（见 player/ffmpeg 的 build-ffmpeg.sh），其余格式才用设备自带的解码器。
 *
 * 1 和 3 是 [KoiMediaCodecAudioRenderer] 的两个实例，FFmpeg 排在中间（编成 AC-3 的那个在前）。
 * 高于 16 位的音轨在 [fullDepth] 让时按原来的精度输出：PCM 的和用 FFmpeg 解码的各多一个渲染器排在前面，用另一个 AudioSink。
 * 选轨时同一条音轨有几个渲染器都能处理的话，用排在前面的。
 *
 * [passthroughAllowed] 返回 false 的压缩音频不直通，改用 FFmpeg 解码：在设置里关掉了，或者在变速播放（见 [KoiPlayback.playbackSpeed]）。
 *
 * 解码出来的 PCM 在送去输出前经过 [effects]（对白增强、夜间模式、按设置混掉多出来的声道、音量增强）。
 * 音频输出外面套一层 [DelayedAudioSink]，按 [audioDelay] 错开声音和画面；[leadingSilenceMillis] 大于 0 时里面再套一层 [LeadingSilenceAudioSink]；[soundOutputs] 从这里得知声音用的是哪个设备。
 *
 * Media3 的字幕渲染器套一层 [DelayedTextRenderer]，按 [subtitleDelays] 错开显示时间。
 * 视频渲染器套一层 [FrameAdvancingRenderer]，暂停时能一帧一帧地走，字幕渲染器跟着它走到的那一帧。
 * 字幕渲染器有两个：第二个显示第二条字幕，输出交给 [secondaryOutput]，见 [KoiTrackSelector]。
 */
internal class KoiRenderersFactory(
    context: Context,
    private val logVideoStats: Boolean,
    private val subtitleDelays: SubtitleDelays,
    private val secondaryOutput: TextOutput,
    private val passthroughAllowed: (mimeType: String?) -> Boolean = { true },
    private val effects: AudioEffects,
    /** 用户关掉了时为 null。 */
    private val fullDepth: FullDepthAudio?,
    private val dolbyDigital: DolbyDigitalOutput,
    private val audioDelay: AudioDelay,
    private val leadingSilenceMillis: Int,
    private val soundOutputs: SoundOutputs,
    private val hdrConverter: HdrConverter,
    /** 暂停时一帧一帧地走。 */
    private val frameAdvancer: FrameAdvancer,
    private val preferSoftwareVideo: Boolean = false,
    /** 调试用：FFmpeg 软解每帧额外等的毫秒数。 */
    private val debugExtraDecodeMs: () -> Int = { 0 },
) : DefaultRenderersFactory(context) {
    // 创建视频解码器时按需要加上"输出 SDR"的请求，音频解码器不受影响
    override fun getCodecAdapterFactory(): MediaCodecAdapter.Factory = hdrConverter.wrap(super.getCodecAdapterFactory())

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
        val renderers = ArrayList<Renderer>()
        super.buildVideoRenderers(
            context,
            EXTENSION_RENDERER_MODE_OFF,
            mediaCodecSelector,
            enableDecoderFallback,
            eventHandler,
            eventListener,
            allowedVideoJoiningTimeMs,
            renderers,
        )
        val support = DeviceDecoderSupport()
        val ffmpeg = FfmpegVideoRenderer(
            context,
            allowedVideoJoiningTimeMs,
            eventHandler,
            eventListener,
            MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY,
            logVideoStats,
            accepts = { preferSoftwareVideo || support.needsSoftware(context, it) },
            debugExtraDecodeMs = debugExtraDecodeMs,
        )
        // 都能处理时选轨用排在前面的。它只接设备解不了的，排在前面才不会让安卓自带的纯软件解码器抢走
        renderers.add(0, ffmpeg)
        renderers.mapTo(out) { FrameAdvancingRenderer(it, frameAdvancer) }
    }

    // 和父类一样建 DefaultAudioSink，再加上音效处理、开头的静音和音画同步
    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioOutputPlaybackParameters: Boolean,
    ): AudioSink {
        val output = DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParameters)
            .setAudioProcessors(effects.pcm.processors.toTypedArray())
            .setAudioOutputProvider(soundOutputs.watching(AudioTrackAudioOutputProvider.Builder(context).build()))
            .build()
        val chosen = ChosenOutputSink(output.withLeadingSilence(context), soundOutputs::refusePassthrough)
        return DelayedAudioSink(chosen, audioDelay)
    }

    private fun AudioSink.withLeadingSilence(context: Context): AudioSink = if (leadingSilenceMillis > 0) {
        LeadingSilenceAudioSink(this, leadingSilenceMillis) { it.read(context) }
    } else {
        this
    }

    /** 高于 16 位的声音用的，见 [FullDepthAudioSink]。这种输出 Media3 不让经过 16 位的处理。 */
    private fun fullDepthSink(context: Context, fullDepth: FullDepthAudio): AudioSink {
        val output = DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(true)
            .setAudioOutputProvider(soundOutputs.watching(AudioTrackAudioOutputProvider.Builder(context).build()))
            .build()
        val listening = FullDepthAudioSink(output.withLeadingSilence(context), fullDepth) { effects.episodeSound }
        return DelayedAudioSink(listening, audioDelay)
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
        // 这里换成 Koi 的子类，FFmpeg 由下面直接加，混淆后也不会丢。
        // 除了 [fullDepth] 用的，这些渲染器共用同一个 AudioSink：同一时间只有一个音频渲染器在工作
        fun mediaCodecRenderer(directOnly: Boolean, sink: AudioSink = audioSink) = KoiMediaCodecAudioRenderer(
            context,
            getCodecAdapterFactory(),
            mediaCodecSelector,
            enableDecoderFallback,
            eventHandler,
            eventListener,
            sink,
            directOnly,
            passthroughAllowed,
        )
        val encodingSink = if (dolbyDigital.enabled) {
            DolbyDigitalAudioSink(
                audioSink,
                dolbyDigital,
                allowed = { passthroughAllowed(MimeTypes.AUDIO_AC3) },
                processors = effects.dolbyDigital.processors,
                onVolume = { effects.dolbyDigital.volumeBoost.volume = it },
            )
        } else {
            null
        }
        // 片子里就是多声道 PCM 的不用解码，也要编成 AC-3：排在最前面，不然下面那个会直接把 PCM 接走
        encodingSink?.let { out += mediaCodecRenderer(directOnly = true, sink = it) }
        val fullDepthSink = fullDepth?.let { fullDepthSink(context, it) }
        // 直通的压缩音频不归它
        fullDepthSink?.let { sink ->
            out += PickyAudioRenderer(mediaCodecRenderer(directOnly = true, sink = sink)) {
                it.sampleMimeType == MimeTypes.AUDIO_RAW && fullDepth.allows(it)
            }
        }
        out += mediaCodecRenderer(directOnly = true)
        encodingSink?.let { out += FfmpegAudioRenderer(eventHandler, eventListener, it) }
        fullDepthSink?.let { sink ->
            out += PickyAudioRenderer(FfmpegAudioRenderer(eventHandler, eventListener, sink), fullDepth::allows)
        }
        out += FfmpegAudioRenderer(eventHandler, eventListener, audioSink)
        out += mediaCodecRenderer(directOnly = false)
    }

    override fun buildTextRenderers(
        context: Context,
        output: TextOutput,
        outputLooper: Looper,
        extensionRendererMode: Int,
        out: ArrayList<Renderer>,
    ) {
        val textRenderers = ArrayList<Renderer>()
        super.buildTextRenderers(context, output, outputLooper, extensionRendererMode, textRenderers)
        textRenderers.mapTo(out) { DelayedTextRenderer(it, subtitleDelays.primary, frameAdvancer) }
        // 第二条字幕：同样的渲染器，排在后面，字幕轨道都先归前面那个
        val secondary = ArrayList<Renderer>()
        super.buildTextRenderers(context, secondaryOutput, outputLooper, extensionRendererMode, secondary)
        secondary.mapTo(out) {
            DelayedTextRenderer(it, subtitleDelays.secondary, frameAdvancer, KoiTrackSelector.SECONDARY_TEXT_TRACK_TYPE)
        }
    }
}
