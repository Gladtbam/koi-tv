package io.github.gladtbam.koi.player.engine

import android.content.Context
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import io.github.gladtbam.koi.core.model.DynamicRange
import io.github.gladtbam.koi.core.model.HdrVideoMode
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.TranscodeRequest
import io.github.gladtbam.koi.core.model.VersionSupport
import io.github.gladtbam.koi.core.model.VideoDecoding
import io.github.gladtbam.koi.core.model.isHdr

/**
 * 这台设备播一个文件的能力：解不解得了、HDR 怎么输出，从而决定直接播放还是请服务器转。
 * [playsDolbyVision] 给读文件的那一层用，问的是同一份能力。
 */
class DevicePlayback internal constructor(
    private val decoderSupport: DeviceDecoderSupport,
    /** 账号不能让服务器转码视频时，软解跟不上也只能在本机播。 */
    private val decoderSupportIgnoringSlow: DeviceDecoderSupport,
    internal val toneMapping: ToneMappingSupport,
    internal val displayHdr: DisplayHdr,
) : PlaybackDevice {

    internal constructor(context: Context, slowSoftwareDecoding: () -> Set<String>) : this(
        DeviceDecoderSupport(slowSoftwareDecoding),
        DeviceDecoderSupport(),
        ToneMappingSupport(),
        DisplayHdr(context),
    )

    internal fun playsDolbyVision(context: Context, format: Format): Boolean =
        decoderSupport.playsDolbyVision(context, format, displayHdr.supportsDolbyVision())

    /** 第一次遇到 HDR 视频时要创建一次解码器来问它能不能转成 SDR，几十到上百毫秒。 */
    override fun hdrOutput(version: MediaVersion, mode: HdrVideoMode, serverAllowed: Boolean): HdrOutput {
        val video = version.video?.takeIf { it.dynamicRange.isHdr } ?: return HdrOutput.ORIGINAL
        // 原样播放时也问：播放信息里要写明解码器能不能转，画面发灰时好知道该怎么设置
        val converts =
            decoderSupport.deviceDecoder(video, displayHdr.supportsDolbyVision())?.let { (decoder, mimeType) ->
                toneMapping.supports(
                    ToneMappingQuery(
                        decoder = decoder,
                        mimeType = mimeType,
                        hlg = mimeType != MimeTypes.VIDEO_DOLBY_VISION &&
                            (
                                video.dynamicRange == DynamicRange.HLG ||
                                    video.dynamicRange == DynamicRange.DOLBY_VISION_HLG
                                ),
                        uhd = isUhd(video.width ?: 0, video.height ?: 0),
                    ),
                )
            } == true
        return HdrOutput.choose(mode, displayHdr.supportsHdr(), converts, serverAllowed)
    }

    /**
     * 不知道是不是 HDR 的视频（投屏来的），[KoiPlayerFactory.create] 的 `convertHdr` 该给什么。给 true 也只转解码器转得了的 HDR 视频；
     * 没有服务器可以帮忙转码。
     */
    fun convertsUnknownHdr(mode: HdrVideoMode): Boolean =
        HdrOutput.choose(mode, displayHdr.supportsHdr(), decoderConverts = true, serverAllowed = false) ==
            HdrOutput.SDR_ON_DEVICE

    private fun support(options: DecodeOptions): DecoderSupport {
        val device = if (options.avoidSlowSoftware) decoderSupport else decoderSupportIgnoringSlow
        val base = when (options.decoding) {
            VideoDecoding.AUTO -> device
            VideoDecoding.SOFTWARE -> SoftwareOnlyDecoderSupport(device, device::softwareDecoding)
            VideoDecoding.SERVER -> ServerOnlyDecoderSupport(device)
        }
        return if (options.hdrToSdr) SdrOnlyDecoderSupport(base) else base
    }

    override fun softwareDecoding(version: MediaVersion): DecodingAbility =
        version.video?.let(decoderSupport::softwareDecoding) ?: DecodingAbility.UNSUPPORTED

    override fun videoDecoding(version: MediaVersion, chosen: VideoDecoding, serverAllowed: Boolean): VideoDecoding =
        when (chosen) {
            VideoDecoding.AUTO -> VideoDecoding.AUTO
            VideoDecoding.SOFTWARE ->
                if (softwareDecoding(version) == DecodingAbility.UNSUPPORTED) {
                    VideoDecoding.AUTO
                } else {
                    VideoDecoding.SOFTWARE
                }
            VideoDecoding.SERVER -> if (serverAllowed) VideoDecoding.SERVER else VideoDecoding.AUTO
        }

    override fun directPlayReason(
        version: MediaVersion,
        audioIndex: Int?,
        quality: StreamQuality,
        options: DecodeOptions,
    ): TranscodeReason? = DirectPlayCheck.reason(version, audioIndex, support(options), quality)

    /**
     * 这台设备怎么播 [version]，一部片有几个版本时用来挑。软解跟不上的不算能直接播放。
     * [chosen] 是为这部剧选的解码方式，[serverAllowed] 是账号能不能让服务器转码视频。不要在主线程调用。
     */
    fun versionSupport(
        version: MediaVersion,
        audioIndex: Int?,
        quality: StreamQuality,
        hdrMode: HdrVideoMode,
        chosen: VideoDecoding,
        serverAllowed: Boolean,
    ): VersionSupport {
        val hdr = hdrOutput(version, hdrMode, serverAllowed)
        val options = DecodeOptions(
            hdrToSdr = hdr == HdrOutput.SDR_ON_SERVER,
            decoding = videoDecoding(version, chosen, serverAllowed),
        )
        // 设置成不转换时，用户说了这台电视能显示 HDR，只是系统报得不对
        val showsHdr = hdr == HdrOutput.ORIGINAL && (hdrMode == HdrVideoMode.ORIGINAL || displayHdr.supportsHdr())
        return VersionSupport(
            direct = directPlayReason(version, audioIndex, quality, options) == null,
            reencodes = reencodesVideo(version, quality = quality, options = options),
            losesHdr = version.video?.dynamicRange?.isHdr == true && !showsHdr,
            software = options.decoding == VideoDecoding.SOFTWARE ||
                version.video?.let(decoderSupport::decodeBy) == DecoderKind.FFMPEG,
        )
    }

    override fun reencodesVideo(
        version: MediaVersion,
        failedVideo: Boolean,
        quality: StreamQuality,
        options: DecodeOptions,
    ): Boolean = DirectPlayCheck.reencodesVideo(version, support(options), failedVideo, quality)

    override fun transcodeRequest(
        version: MediaVersion,
        audioIndex: Int?,
        failedVideo: Boolean,
        failedAudio: Boolean,
        quality: StreamQuality,
        options: DecodeOptions,
        avoidHevc: Boolean,
    ): TranscodeRequest = DirectPlayCheck.transcodeRequest(
        version,
        audioIndex,
        support(options),
        failedVideo,
        failedAudio,
        quality,
        avoidHevc,
    )
}
