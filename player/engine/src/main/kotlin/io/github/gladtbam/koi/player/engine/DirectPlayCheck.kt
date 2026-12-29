package io.github.gladtbam.koi.player.engine

import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.StuckPlayerException
import androidx.media3.exoplayer.ExoPlaybackException
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.TranscodeRequest
import io.github.gladtbam.koi.core.model.VideoDecoding
import io.github.gladtbam.koi.core.model.VideoStream
import io.github.gladtbam.koi.core.model.isHdr
import java.util.Locale

/** 原文件为什么不能直接播放，要请服务器转。 */
enum class TranscodeReason {
    /** 容器格式播放器读不了，比如 RMVB、WMV。 */
    CONTAINER,

    /** 设备解不了这个视频，比如没有 HEVC 10 位硬解。 */
    VIDEO,

    /** 解不了选中的音轨。 */
    AUDIO,

    /** 选中的是外挂音轨，原文件里没有。 */
    EXTERNAL_AUDIO,

    /** 直接播放时解码出错，换成转码再试。 */
    PLAYBACK_FAILED,

    /** 这台设备 FFmpeg 软解这种视频跟不上（播放中发现的，或者以前记下的）。 */
    SLOW_DECODING,

    /** HDR 视频按设置转为 SDR，本机的解码器转不了，或者设置成了交给服务器。 */
    HDR_TO_SDR,

    /** 播放时选了由服务器转码视频。 */
    DECODING_CHOICE,

    /** 原文件超过了选的画质。 */
    QUALITY,

    /** 网速不够播放原文件，按网速自动降了画质。判断能不能直接播放时不会给出，由播放页按网速换上。 */
    BANDWIDTH,
}

/** 某一种解码方式解不解得了一个视频。 */
enum class DecodingAbility {
    OK,

    /** 能解，但这台设备以前软解这类视频跟不上，见 [SoftwareDecodeKey]。 */
    TOO_SLOW,
    UNSUPPORTED,
}

/** 设备能解码什么。真实设备查 MediaCodec 和 Koi 的 FFmpeg，测试里用假的。 */
interface DecoderSupport {
    fun canDecodeVideo(video: VideoStream): Boolean

    /** 设备只能用 FFmpeg 软解这个视频，可这台设备以前软解它跟不上，[canDecodeVideo] 因此为 false。 */
    fun softwareTooSlow(video: VideoStream): Boolean = false

    /** 设备能解这个 HDR 视频，但要交给服务器转为 SDR，[canDecodeVideo] 因此为 false。 */
    fun convertsHdr(video: VideoStream): Boolean = false

    /** 设备能解这个视频，但用户选了由服务器转码，[canDecodeVideo] 因此为 false。 */
    fun leftToServer(video: VideoStream): Boolean = false

    /** [codec] 用服务器的写法，比如 aac、truehd、pcm_s24le。 */
    fun canDecodeAudio(codec: String?): Boolean

    /**
     * 降低 [video] 的画质时，可以让服务器转成 HEVC：同样的码率比 H.264 清楚。只有设备能硬解时才行。
     * HDR 的不要：服务器转 HEVC 时可能保留 HDR，颜色对不对说不准。
     */
    fun prefersHevc(video: VideoStream): Boolean = false

    /** 转出来的视频最大能多大，用设备的 H.264 解码器的能力。 */
    val maxTranscodeWidth: Int
    val maxTranscodeHeight: Int
}

/**
 * 决定直接播放原文件，还是请服务器转码。能直接播放就直接播放：画质原样、服务器不用干活。
 *
 * 只看容器、视频和选中的音轨，字幕不影响：转码时字幕也是单独取来由 Koi 渲染，不会烧进画面。
 */
object DirectPlayCheck {

    /** 直接播放不了的原因；能直接播放时为 null。设备的原因优先，都没问题时再看是否超过了选的画质 [quality]。 */
    fun reason(
        version: MediaVersion,
        audioIndex: Int?,
        support: DecoderSupport,
        quality: StreamQuality = StreamQuality.AUTO,
    ): TranscodeReason? {
        if (!containerSupported(version.container)) return TranscodeReason.CONTAINER
        version.video?.let {
            if (!support.canDecodeVideo(it)) {
                return when {
                    support.convertsHdr(it) -> TranscodeReason.HDR_TO_SDR
                    support.softwareTooSlow(it) -> TranscodeReason.SLOW_DECODING
                    support.leftToServer(it) -> TranscodeReason.DECODING_CHOICE
                    else -> TranscodeReason.VIDEO
                }
            }
        }
        val audio = version.audioTracks.firstOrNull { it.index == audioIndex }
        if (audio?.isExternal == true) return TranscodeReason.EXTERNAL_AUDIO
        if (audio != null && !support.canDecodeAudio(audio.codec)) return TranscodeReason.AUDIO
        if (!quality.fits(version)) return TranscodeReason.QUALITY
        return null
    }

    /**
     * 请服务器时视频要不要重新编码：设备解不了、直接播放时视频解码出错（[failedVideo]），或者原文件超过了选的画质
     * [quality]。要的话账号得有“视频转码”权限；不用的话视频原样复制，有转封装、音频转码权限也行。
     * 和 [transcodeRequest] 给服务器的条件一致。
     */
    fun reencodesVideo(
        version: MediaVersion,
        support: DecoderSupport,
        failedVideo: Boolean = false,
        quality: StreamQuality = StreamQuality.AUTO,
    ): Boolean {
        val video = version.video ?: return false
        return failedVideo || !support.canDecodeVideo(video) || !quality.fits(version)
    }

    /**
     * 告诉服务器设备能播什么。视频、音频设备能解就原样转发（只换容器），解不了才转码：
     * 视频转成 H.264，所有设备都能硬解；只是为了降低画质、设备又能硬解 HEVC 时先要 HEVC，服务器不允许用它编码时
     * 会用排在后面的 H.264。音频超过两声道时转成 AC-3，保留环绕声，FFmpeg 解起来也不费力。
     * 外挂音轨也一样：服务器把它和视频合成一路流，设备能解、分段也装得下（见 TranscodeRequest.tsAudioCodecs）
     * 就原样放进去。
     *
     * [failedVideo]、[failedAudio] 是直接播放时解码出错的那一路，这一路即使格式没问题也要转码。
     * [avoidHevc]：服务器转出来的 HEVC 出过错，只要 H.264。
     *
     * 视频能原样转发时，尺寸和码率的上限要容得下原文件，不然服务器会以为超了，把视频也重新编码。
     * 选了画质上限 [quality]、原文件又超过了它时，尺寸和码率都不超过它。
     * 无损音轨（TrueHD、FLAC、DTS 这些）动辄几 Mbps，会把视频的码率挤没，这时不原样转发，转成有损的。
     */
    fun transcodeRequest(
        version: MediaVersion,
        audioIndex: Int?,
        support: DecoderSupport,
        failedVideo: Boolean = false,
        failedAudio: Boolean = false,
        quality: StreamQuality = StreamQuality.AUTO,
        avoidHevc: Boolean = false,
    ): TranscodeRequest {
        val limited = quality != StreamQuality.AUTO
        val video = version.video
        val audio = version.audioTracks.firstOrNull { it.index == audioIndex }
        val videoCopy = video != null && !failedVideo && support.canDecodeVideo(video)
        val copied = video?.takeIf { videoCopy && quality.fits(version) }
        val hevc = video != null && !failedVideo && !avoidHevc && !quality.fits(version) && support.prefersHevc(video)
        val audioCodec = audio?.codec?.lowercase(Locale.ROOT)
        val audioCopy = audio != null && !failedAudio && support.canDecodeAudio(audio.codec) &&
            (!limited || audioCodec in LOSSY_AUDIO_CODECS)
        val surround = (audio?.channels ?: 2) > 2
        val audioTargets = (if (surround) SURROUND_AUDIO_CODECS else STEREO_AUDIO_CODECS)
            .filter { !limited || it in LOSSY_AUDIO_CODECS }
        val width = minOf(support.maxTranscodeWidth, quality.maxWidth ?: Int.MAX_VALUE)
        val height = minOf(support.maxTranscodeHeight, quality.maxHeight ?: Int.MAX_VALUE)
        val limit = minOf(
            if (videoCopy && audioCopy && audioCodec !in LOSSY_AUDIO_CODECS) {
                maxOf(maxBitrate(width, height), LOSSLESS_AUDIO_BITRATE)
            } else {
                maxBitrate(width, height)
            },
            quality.maxBitrate ?: Int.MAX_VALUE,
        )
        return TranscodeRequest(
            audioIndex = audioIndex,
            videoCodecs = listOfNotNull(
                HEVC.takeIf { hevc },
                TRANSCODE_VIDEO_CODEC,
                video?.codec?.takeIf { videoCopy }?.lowercase(Locale.ROOT),
            ).distinct(),
            audioCodecs = (audioTargets + listOfNotNull(audioCodec?.takeIf { audioCopy })).distinct(),
            maxWidth = maxOf(width, copied?.width ?: 0),
            maxHeight = maxOf(height, copied?.height ?: 0),
            maxBitrate = maxOf(limit, version.bitrate?.takeIf { copied != null }?.plus(AUDIO_ROOM) ?: 0),
            maxAudioChannels = MAX_AUDIO_CHANNELS,
            // 设备用不了原来的视频时不让服务器原样复制：原视频也是 H.264 时（比如 Hi10P、HDR），光看编码名服务器会照样复制
            allowVideoCopy = !failedVideo && (video == null || videoCopy),
            allowAudioCopy = !failedAudio,
        )
    }

    /** 转码的码率上限按画面大小定，原片码率更低时服务器用原片的。 */
    internal fun maxBitrate(width: Int, height: Int): Int = when {
        width.toLong() * height > 1920L * 1080 -> 40_000_000
        width.toLong() * height > 1280L * 720 -> 20_000_000
        else -> 8_000_000
    }

    /**
     * Media3 能读的容器。服务器有时写成一串，比如 `mov,mp4,m4a,3gp,3g2,mj2`，有一个认识就行；不知道时当作能读。
     * M2TS 每个包多 4 个字节，Media3 读不了，交给服务器转封装。
     */
    internal fun containerSupported(container: String?): Boolean {
        val names = container?.lowercase(Locale.ROOT)?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
        if (names.isNullOrEmpty()) return true
        return names.any { it in SUPPORTED_CONTAINERS }
    }

    private val SUPPORTED_CONTAINERS = setOf(
        "mkv", "matroska", "webm",
        "mp4", "m4v", "mov", "3gp", "3g2", "mj2", "m4a",
        "ts", "mpegts",
        "avi", "flv", "ogg", "ogv",
        "mpeg", "mpg", "vob",
    )

    private const val TRANSCODE_VIDEO_CODEC = "h264"
    private const val HEVC = "hevc"
    private val STEREO_AUDIO_CODECS = listOf("aac", "mp3", "ac3", "eac3", "opus", "flac")
    private val SURROUND_AUDIO_CODECS = listOf("ac3", "eac3", "aac", "opus", "flac")

    /** 限了画质时可以原样转发的音频：码率最多几百 kbps。 */
    private val LOSSY_AUDIO_CODECS = setOf("aac", "ac3", "eac3", "mp3", "mp2", "opus", "vorbis")

    /** 设置里限制了 PCM 的声道数时也要 5.1：由 Koi 自己混，对白增强才有单独的中置声道可以抬高。 */
    private const val MAX_AUDIO_CHANNELS = 6

    /** Jellyfin 按总码率上限给音频定上限，20 Mbps 以内音频最多 3.5 Mbps，5.1 声道的无损音轨会超，超了就重新编码。 */
    private const val LOSSLESS_AUDIO_BITRATE = 25_000_000

    /** 视频原样转发时，码率上限在原文件之上给音频留的：外挂音轨不算在原文件里，无损的有几 Mbps。 */
    private const val AUDIO_ROOM = 5_000_000
}

/** 直接播放时出错的是视频还是音频；都不是时是读文件出错。 */
data class DecodeFailure(
    val video: Boolean,
    val audio: Boolean,
    /** 不是出错，是 FFmpeg 软解视频跟不上，见 [SoftwareDecodeWatch]。 */
    val tooSlow: Boolean = false,
)

/**
 * 解析文件（3xxx）和解码（4xxx）出错可以靠转码绕过去，返回出错的是哪一路（看出错的渲染器在处理什么）；
 * 其余错误（网络、音频输出等）转码也没用，返回 null。音频和视频离得太远（[notLoading]）算文件的问题，
 * 服务器重新封装后就排在一起了。
 */
fun PlaybackException.decodeFailure(): DecodeFailure? {
    if (notLoading()) return DecodeFailure(video = false, audio = false)
    val group = errorCode / 1000
    if (group != 3 && group != 4) return null
    val mimeType = (this as? ExoPlaybackException)
        ?.takeIf { it.type == ExoPlaybackException.TYPE_RENDERER }
        ?.rendererFormat?.sampleMimeType
    return DecodeFailure(video = MimeTypes.isVideo(mimeType), audio = MimeTypes.isAudio(mimeType))
}

/** 内存占满了，前面却没有能放的，见 [KoiLoadControl]。 */
private fun PlaybackException.notLoading(): Boolean =
    (cause as? StuckPlayerException)?.stuckType == StuckPlayerException.STUCK_BUFFERING_NOT_LOADING

/** HDR 视频一律当作解不了，让服务器转成 SDR 的 H.264，见 [HdrOutput.SDR_ON_SERVER]。 */
internal class SdrOnlyDecoderSupport(private val base: DecoderSupport) : DecoderSupport by base {
    override fun canDecodeVideo(video: VideoStream): Boolean = !video.dynamicRange.isHdr && base.canDecodeVideo(video)

    // 设备本来就解不了时按原来的原因说
    override fun convertsHdr(video: VideoStream): Boolean = video.dynamicRange.isHdr && base.canDecodeVideo(video)
}

/** 只用 FFmpeg 解视频，不看设备的解码器，见 [VideoDecoding.SOFTWARE]。 */
internal class SoftwareOnlyDecoderSupport(
    private val base: DecoderSupport,
    private val ability: (VideoStream) -> DecodingAbility,
) : DecoderSupport by base {
    override fun canDecodeVideo(video: VideoStream): Boolean = ability(video) == DecodingAbility.OK

    override fun softwareTooSlow(video: VideoStream): Boolean = ability(video) == DecodingAbility.TOO_SLOW

    override fun prefersHevc(video: VideoStream): Boolean = false
}

/** 视频一律交给服务器转码，见 [VideoDecoding.SERVER]。 */
internal class ServerOnlyDecoderSupport(private val base: DecoderSupport) : DecoderSupport by base {
    override fun canDecodeVideo(video: VideoStream): Boolean = false

    // 选这个多半是因为硬解花屏，HEVC 可能一样花
    override fun prefersHevc(video: VideoStream): Boolean = false

    // 设备本来就解不了时按原来的原因说
    override fun leftToServer(video: VideoStream): Boolean = base.canDecodeVideo(video)
}
