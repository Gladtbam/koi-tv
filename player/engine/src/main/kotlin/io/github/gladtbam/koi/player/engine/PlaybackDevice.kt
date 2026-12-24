package io.github.gladtbam.koi.player.engine

import io.github.gladtbam.koi.core.model.HdrVideoMode
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.TranscodeRequest
import io.github.gladtbam.koi.core.model.VideoDecoding

/** 判断能不能直接播放时要考虑的选择。 */
data class DecodeOptions(
    /** 这台设备以前软解跟不上的视频不再软解。 */
    val avoidSlowSoftware: Boolean = true,
    /** HDR 视频交给服务器转为 SDR。 */
    val hdrToSdr: Boolean = false,
    /** 视频由谁解码，要先用 [PlaybackDevice.videoDecoding] 算出实际按哪种来。 */
    val decoding: VideoDecoding = VideoDecoding.AUTO,
)

/**
 * 这台设备播一个文件的能力，播放页据此决定直接播放还是请服务器转。真实的是 [KoiPlayerFactory]，测试里用假的。
 * 要查询设备的解码器，第一次几十到上百毫秒，不要在主线程调用。
 */
interface PlaybackDevice {
    /** 这个视频是 HDR 时怎么输出，不是 HDR 时是 [HdrOutput.ORIGINAL]。[serverAllowed] 是账号能不能让服务器转码视频。 */
    fun hdrOutput(version: MediaVersion, mode: HdrVideoMode, serverAllowed: Boolean): HdrOutput

    /** Koi 能不能软解这个视频，软解跟不上的也列出来。 */
    fun softwareDecoding(version: MediaVersion): DecodingAbility

    /**
     * 选了 [chosen] 的解码方式时，这个视频实际按哪种来：这一集软解不了、或者账号不能让服务器转码视频
     * （[serverAllowed] 为 false）时按自动。
     */
    fun videoDecoding(version: MediaVersion, chosen: VideoDecoding, serverAllowed: Boolean): VideoDecoding

    /** 原文件为什么不能直接播放；能直接播放时为 null。[audioIndex] 是要听的音轨。 */
    fun directPlayReason(
        version: MediaVersion,
        audioIndex: Int?,
        quality: StreamQuality = StreamQuality.AUTO,
        options: DecodeOptions = DecodeOptions(),
    ): TranscodeReason?

    /** 请服务器时视频要不要重新编码，见 [DirectPlayCheck.reencodesVideo]。 */
    fun reencodesVideo(
        version: MediaVersion,
        failedVideo: Boolean = false,
        quality: StreamQuality = StreamQuality.AUTO,
        options: DecodeOptions = DecodeOptions(),
    ): Boolean

    /** 请服务器转码时说明设备能播什么。[failedVideo]、[failedAudio]、[quality] 见 [DirectPlayCheck.transcodeRequest]。 */
    fun transcodeRequest(
        version: MediaVersion,
        audioIndex: Int?,
        failedVideo: Boolean = false,
        failedAudio: Boolean = false,
        quality: StreamQuality = StreamQuality.AUTO,
        options: DecodeOptions = DecodeOptions(),
    ): TranscodeRequest
}
