package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Tracks
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import io.github.peerless2012.ass.media.AssHandler

/** 播放信息浮层和诊断报告用的数据，见 [PlaybackDiagnostics.snapshot]。 */
data class DiagnosticsSnapshot(
    val video: VideoDiagnostics?,
    val audio: AudioDiagnostics?,
    /** 没有显示字幕时为 null。 */
    val subtitle: SubtitleDiagnostics?,
    /** 已经缓冲好、还没播的时长。 */
    val bufferedMs: Long,
    /** ASS 字幕用了替代字体的字体名；看不到 libass 选字体的结果时为 null。 */
    val fontSubstitutions: List<FontSubstitution>?,
    val deviceTier: DeviceTier,
    /** 系统报告的电视支持的 HDR，比如 HDR10、HLG；不支持时为空。 */
    val displayHdr: List<String>,
    /** 正在用几个连接读视频。 */
    val connections: Int = 1,
    /** 存储空间里还有多长没播，不算内存里的；没有打开时是 0。 */
    val storedMs: Long = 0,
)

enum class DecoderKind { HARDWARE, SOFTWARE, FFMPEG }

data class DecoderInfo(val name: String, val kind: DecoderKind)

data class VideoDiagnostics(
    val codec: String,
    val width: Int,
    val height: Int,
    /** 不知道时为 null。 */
    val frameRate: Float?,
    /** 不知道时为 null。 */
    val bitDepth: Int?,
    /** HDR10、HLG、Dolby Vision；SDR 为 null。 */
    val hdr: String?,
    /** HDR 有没有转成 SDR；视频是 SDR 时为 null。 */
    val hdrConversion: HdrConversion?,
    /** 还没初始化解码器时为 null。 */
    val decoder: DecoderInfo?,
    val renderedFrames: Int,
    val droppedFrames: Int,
)

sealed interface AudioDecoding {
    /** 原样交给功放或电视解码。 */
    data object Passthrough : AudioDecoding

    /** 本来就是 PCM，不用解码。 */
    data object NotNeeded : AudioDecoding

    data class Decoder(val info: DecoderInfo) : AudioDecoding

    /** 还没初始化解码器。 */
    data object Unknown : AudioDecoding
}

data class AudioDiagnostics(
    val codec: String,
    /** 不知道时为 null。 */
    val channels: Int?,
    /** 不知道时为 null。 */
    val sampleRate: Int?,
    val decoding: AudioDecoding,
    /** 送给系统音频输出的格式；还没开始输出时为 null。 */
    val output: AudioOutput?,
    /** 为了统一各片音量调了几分贝，没有起作用时为 null。 */
    val leveledDb: Float? = null,
)

/** [encoding] 是 PCM 的位深或压缩音频的编码名。 */
data class AudioOutput(
    /** 片子里的压缩音频原样输出。 */
    val passthrough: Boolean,
    /** Koi 解码后又编成 [encoding] 输出，见 [DolbyDigitalAudioSink]。 */
    val reencoded: Boolean,
    val encoding: String,
    val sampleRate: Int,
    val channels: Int,
)

enum class SubtitleRenderer {
    /** Koi 的字幕层用 libass 渲染（ASS）。 */
    LIBASS,

    /** Media3 自带的字幕显示（SRT、PGS 等）。 */
    MEDIA3,
}

data class SubtitleDiagnostics(
    val format: String,
    val renderer: SubtitleRenderer,
    /** libass 字幕层的降级档位：0 原样，1 降低分辨率，2 再减半动画帧率。 */
    val level: Int,
    /** libass 字幕层提交了多少帧、其中晚于视频的帧数、没能赶上视频的帧数。 */
    val presentedFrames: Int,
    val lateFrames: Int,
    val missedFrames: Int,
    /** libass 现在按多大的画布渲染；不是 libass 渲染的，或者还没开始渲染时为 null。 */
    val renderSize: SubtitleSize?,
)

/**
 * 收集一次播放的解码器、音频输出方式、丢帧和字幕渲染情况。Media3 只在事件里告诉解码器名字和音频输出格式，
 * 所以从创建播放器起就要监听。[snapshot] 在主线程上调用。
 */
class PlaybackDiagnostics internal constructor(
    private val player: ExoPlayer,
    private val assHandler: AssHandler,
    private val overlayStats: OverlayFrameStats,
    private val fontLog: AssFontLog?,
    private val deviceTier: DeviceTier,
    private val dolbyDigital: DolbyDigitalOutput,
    private val hdrConverter: HdrConverter,
    private val displayHdr: DisplayHdr,
    /** 正在用几个连接读视频。 */
    private val connections: () -> Int,
    private val storedMillis: () -> Long,
    /** 为了统一各片音量调了几分贝，没有起作用时为 null。 */
    private val leveledDb: () -> Float?,
    /** 播放器当前的轨道，去掉了第二条字幕，见 [KoiTrackSelector.withoutSecondary]。 */
    private val currentTracks: () -> Tracks,
) {
    private var videoDecoder: String? = null
    private var audioDecoder: String? = null
    private var audioOutput: AudioSink.AudioTrackConfig? = null

    private val listener = object : AnalyticsListener {
        override fun onVideoDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long,
        ) {
            videoDecoder = decoderName
        }

        override fun onVideoDecoderReleased(eventTime: AnalyticsListener.EventTime, decoderName: String) {
            if (videoDecoder == decoderName) videoDecoder = null
        }

        override fun onAudioDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long,
        ) {
            audioDecoder = decoderName
        }

        override fun onAudioDecoderReleased(eventTime: AnalyticsListener.EventTime, decoderName: String) {
            if (audioDecoder == decoderName) audioDecoder = null
        }

        override fun onAudioInputFormatChanged(
            eventTime: AnalyticsListener.EventTime,
            format: Format,
            decoderReuseEvaluation: DecoderReuseEvaluation?,
        ) {
            // 换音轨后输出格式要等新的 AudioTrack 建好才知道
            audioOutput = null
        }

        override fun onAudioTrackInitialized(
            eventTime: AnalyticsListener.EventTime,
            audioTrackConfig: AudioSink.AudioTrackConfig,
        ) {
            audioOutput = audioTrackConfig
        }
    }

    init {
        player.addAnalyticsListener(listener)
    }

    fun snapshot(): DiagnosticsSnapshot = DiagnosticsSnapshot(
        video = player.videoFormat?.let(::video),
        audio = player.audioFormat?.let(::audio),
        subtitle = subtitle(),
        bufferedMs = player.totalBufferedDuration,
        fontSubstitutions = fontLog?.substitutions(),
        deviceTier = deviceTier,
        displayHdr = displayHdr.types().map(DisplayHdr::label),
        connections = connections(),
        storedMs = storedMillis(),
    )

    private fun video(format: Format): VideoDiagnostics {
        val counters = player.videoDecoderCounters?.apply { ensureUpdated() }
        val color = format.colorInfo
        val hdr = when {
            format.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION -> "Dolby Vision"
            color?.colorTransfer == C.COLOR_TRANSFER_ST2084 -> "HDR10"
            color?.colorTransfer == C.COLOR_TRANSFER_HLG -> "HLG"
            else -> null
        }
        val decoder = videoDecoder?.let { DecoderInfo(it, MediaLabels.decoderKind(it)) }
        return VideoDiagnostics(
            codec = MediaLabels.codec(format.sampleMimeType, format.codecs),
            width = format.width,
            height = format.height,
            frameRate = format.frameRate.takeIf { it > 0 },
            bitDepth = color?.lumaBitdepth?.takeIf { it > 0 },
            hdr = hdr,
            hdrConversion = hdr?.let { hdrConverter.status(format, decoder) },
            decoder = decoder,
            renderedFrames = counters?.renderedOutputBufferCount ?: 0,
            droppedFrames = counters?.droppedBufferCount ?: 0,
        )
    }

    private fun audio(format: Format): AudioDiagnostics {
        val output = audioOutput?.let {
            AudioOutput(
                passthrough = !Util.isEncodingLinearPcm(it.encoding) && !dolbyDigital.active,
                reencoded = dolbyDigital.active,
                encoding = MediaLabels.audioEncoding(it.encoding),
                sampleRate = it.sampleRate,
                channels = Integer.bitCount(it.channelConfig),
            )
        }
        val decoding = when {
            output?.passthrough == true -> AudioDecoding.Passthrough
            format.sampleMimeType == MimeTypes.AUDIO_RAW -> AudioDecoding.NotNeeded
            else -> audioDecoder?.let { AudioDecoding.Decoder(DecoderInfo(it, MediaLabels.decoderKind(it))) }
                ?: AudioDecoding.Unknown
        }
        return AudioDiagnostics(
            codec = MediaLabels.codec(format.sampleMimeType, format.codecs),
            channels = format.channelCount.takeIf { it > 0 },
            sampleRate = format.sampleRate.takeIf { it > 0 },
            decoding = decoding,
            output = output,
            leveledDb = leveledDb().takeUnless { output?.passthrough == true },
        )
    }

    private fun subtitle(): SubtitleDiagnostics? {
        val format = currentTracks().groups
            .firstOrNull { it.type == C.TRACK_TYPE_TEXT && it.isSelected }
            ?.let { group -> (0 until group.length).firstOrNull(group::isTrackSelected)?.let(group::getTrackFormat) }
            ?: return null
        val totals = overlayStats.totals()
        val renderer = if (assHandler.track != null) SubtitleRenderer.LIBASS else SubtitleRenderer.MEDIA3
        return SubtitleDiagnostics(
            format = MediaLabels.codec(format.sampleMimeType, format.codecs),
            renderer = renderer,
            level = overlayStats.level,
            presentedFrames = totals.presented,
            lateFrames = totals.late,
            missedFrames = totals.missed,
            renderSize = overlayStats.renderSize.takeIf { renderer == SubtitleRenderer.LIBASS },
        )
    }

    internal fun release() {
        player.removeAnalyticsListener(listener)
    }
}
