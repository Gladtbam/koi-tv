package io.github.gladtbam.koi.core.model

import java.net.URLDecoder

/**
 * 服务器转码地址里的 TranscodeReasons 参数，说明为什么不能原样转发，Jellyfin 和 Emby 写法相同。
 * 视频、音频和码率方面的原因都没有时，服务器把视频和音频原样复制，只换容器（转封装）。
 */
object ServerTranscodeReasons {

    /** 地址里没有这个参数时为 null。 */
    fun fromUrl(url: String): Set<String>? {
        val query = url.substringAfter('?', "").ifEmpty { return null }
        val value = query.split('&')
            .firstOrNull { it.substringBefore('=').equals("TranscodeReasons", ignoreCase = true) }
            ?.substringAfter('=', "")
            ?: return null
        return URLDecoder.decode(value, "UTF-8").split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }

    /** 视频和音频都原样复制。[reasons] 为 null（不知道）时当作要转码。 */
    fun copiesBoth(reasons: Set<String>?): Boolean = reasons != null && reasons.none { it in REENCODE_REASONS }

    // 服务器的 VideoReasons、AudioReasons 和码率超限；DirectPlayError、ContainerNotSupported、AudioIsExternal 这些换容器就能解决
    private val REENCODE_REASONS = setOf(
        "VideoCodecNotSupported",
        "VideoProfileNotSupported",
        "VideoLevelNotSupported",
        "VideoResolutionNotSupported",
        "VideoBitDepthNotSupported",
        "VideoFramerateNotSupported",
        "RefFramesNotSupported",
        "AnamorphicVideoNotSupported",
        "InterlacedVideoNotSupported",
        "VideoRangeTypeNotSupported",
        "VideoBitrateNotSupported",
        "VideoRotationNotSupported",
        "AudioCodecNotSupported",
        "AudioChannelsNotSupported",
        "AudioProfileNotSupported",
        "AudioSampleRateNotSupported",
        "AudioBitDepthNotSupported",
        "AudioBitrateNotSupported",
        "SecondaryAudioNotSupported",
        "ContainerBitrateExceedsLimit",
    )
}
