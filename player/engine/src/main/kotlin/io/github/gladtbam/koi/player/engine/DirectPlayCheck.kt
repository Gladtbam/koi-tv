package io.github.gladtbam.koi.player.engine

import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlaybackException
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.TranscodeRequest
import io.github.gladtbam.koi.core.model.VideoStream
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
}

/** 设备能解码什么。真实设备查 MediaCodec 和 Koi 的 FFmpeg，测试里用假的。 */
interface DecoderSupport {
    fun canDecodeVideo(video: VideoStream): Boolean

    /** [codec] 用服务器的写法，比如 aac、truehd、pcm_s24le。 */
    fun canDecodeAudio(codec: String?): Boolean

    /** 转出来的 H.264 最大能多大，用设备的 H.264 解码器的能力。 */
    val maxTranscodeWidth: Int
    val maxTranscodeHeight: Int
}

/**
 * 决定直接播放原文件，还是请服务器转码。能直接播放就直接播放：画质原样、服务器不用干活。
 *
 * 只看容器、视频和选中的音轨，字幕不影响：转码时字幕也是单独取来由 Koi 渲染，不会烧进画面。
 */
object DirectPlayCheck {

    /** 直接播放不了的原因；能直接播放时为 null。 */
    fun reason(version: MediaVersion, audioIndex: Int?, support: DecoderSupport): TranscodeReason? {
        if (!containerSupported(version.container)) return TranscodeReason.CONTAINER
        version.video?.let { if (!support.canDecodeVideo(it)) return TranscodeReason.VIDEO }
        val audio = version.audioTracks.firstOrNull { it.index == audioIndex } ?: return null
        if (audio.isExternal) return TranscodeReason.EXTERNAL_AUDIO
        if (!support.canDecodeAudio(audio.codec)) return TranscodeReason.AUDIO
        return null
    }

    /**
     * 告诉服务器设备能播什么。视频、音频设备能解就原样转发（只换容器），解不了才转码：
     * 视频转成 H.264，所有设备都能硬解；音频超过两声道时转成 AC-3，保留环绕声，FFmpeg 解起来也不费力。
     *
     * [failedVideo]、[failedAudio] 是直接播放时解码出错的那一路，这一路即使格式没问题也要转码。
     */
    fun transcodeRequest(
        version: MediaVersion,
        audioIndex: Int?,
        support: DecoderSupport,
        failedVideo: Boolean = false,
        failedAudio: Boolean = false,
    ): TranscodeRequest {
        val video = version.video
        val audio = version.audioTracks.firstOrNull { it.index == audioIndex }
        val videoCopy = video != null && !failedVideo && support.canDecodeVideo(video)
        val audioCopy = audio != null && !failedAudio && !audio.isExternal && support.canDecodeAudio(audio.codec)
        val surround = (audio?.channels ?: 2) > 2
        val audioTargets = if (surround) SURROUND_AUDIO_CODECS else STEREO_AUDIO_CODECS
        val width = support.maxTranscodeWidth
        val height = support.maxTranscodeHeight
        return TranscodeRequest(
            audioIndex = audioIndex,
            videoCodecs = (listOf(TRANSCODE_VIDEO_CODEC) + listOfNotNull(video?.codec?.takeIf { videoCopy }?.lowercase(Locale.ROOT)))
                .distinct(),
            audioCodecs = (audioTargets + listOfNotNull(audio?.codec?.takeIf { audioCopy }?.lowercase(Locale.ROOT)))
                .distinct(),
            maxWidth = width,
            maxHeight = height,
            maxBitrate = maxBitrate(width, height),
            maxAudioChannels = MAX_AUDIO_CHANNELS,
            allowVideoCopy = !failedVideo,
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
    private val STEREO_AUDIO_CODECS = listOf("aac", "mp3", "ac3", "eac3", "opus", "flac")
    private val SURROUND_AUDIO_CODECS = listOf("ac3", "eac3", "aac", "opus", "flac")
    private const val MAX_AUDIO_CHANNELS = 6
}

/** 直接播放时出错的是视频还是音频；都不是时是读文件出错。 */
data class DecodeFailure(val video: Boolean, val audio: Boolean)

/**
 * 解析文件（3xxx）和解码（4xxx）出错可以靠转码绕过去，返回出错的是哪一路（看出错的渲染器在处理什么）；
 * 其余错误（网络、音频输出等）转码也没用，返回 null。
 */
fun PlaybackException.decodeFailure(): DecodeFailure? {
    val group = errorCode / 1000
    if (group != 3 && group != 4) return null
    val mimeType = (this as? ExoPlaybackException)
        ?.takeIf { it.type == ExoPlaybackException.TYPE_RENDERER }
        ?.rendererFormat?.sampleMimeType
    return DecodeFailure(video = MimeTypes.isVideo(mimeType), audio = MimeTypes.isAudio(mimeType))
}
