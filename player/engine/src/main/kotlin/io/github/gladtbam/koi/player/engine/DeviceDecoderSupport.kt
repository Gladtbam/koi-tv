package io.github.gladtbam.koi.player.engine

import android.content.Context
import android.media.MediaCodecInfo.CodecProfileLevel
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.CodecSpecificDataUtil
import androidx.media3.decoder.ffmpeg.FfmpegLibrary
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import io.github.gladtbam.koi.core.model.DynamicRange
import io.github.gladtbam.koi.core.model.VideoStream
import io.github.gladtbam.koi.player.ffmpeg.FfmpegVideoRenderer
import java.util.Locale

/**
 * 按设备的 MediaCodec 解码器和 Koi 的 FFmpeg 判断能不能解码。和播放器选解码器的规则一致：
 * 视频先找设备的解码器，H.264、HEVC、VC-1、MPEG-2、MPEG-4 设备解不了时用 FFmpeg 软解；
 * 音频除了 PCM 都能用 FFmpeg 或设备解码器。
 *
 * 第一次查询要读系统的解码器列表，几十到上百毫秒，不要在主线程调用。
 */
internal class DeviceDecoderSupport(
    /** 这台设备 FFmpeg 软解跟不上的视频，见 [SoftwareDecodeKey]。 */
    private val slowSoftware: () -> Set<String> = { emptySet() },
) : DecoderSupport {

    override fun canDecodeVideo(video: VideoStream): Boolean = videoDecoding(video) == DecodingAbility.OK

    override fun softwareTooSlow(video: VideoStream): Boolean = videoDecoding(video) == DecodingAbility.TOO_SLOW

    private fun videoDecoding(video: VideoStream): DecodingAbility {
        val mimeType = videoMimeType(video.codec) ?: return DecodingAbility.UNSUPPORTED
        val width = video.width ?: 0
        val height = video.height ?: 0
        val frameRate = video.frameRate?.toDouble()?.takeIf { it > 0 } ?: DEFAULT_FRAME_RATE
        // 杜比视界没有兼容层，只能用杜比视界解码器
        if (video.dynamicRange == DynamicRange.DOLBY_VISION) {
            val decodable = decoders(MimeTypes.VIDEO_DOLBY_VISION).any { it.supportsSize(width, height, frameRate) }
            return if (decodable) DecodingAbility.OK else DecodingAbility.UNSUPPORTED
        }
        val profiles = requiredProfiles(mimeType, video) ?: return DecodingAbility.UNSUPPORTED
        if (deviceDecoders(mimeType, video).any { it.canDecode(profiles, width, height, frameRate) }) {
            return DecodingAbility.OK
        }
        return softwareDecoding(video)
    }

    /** 播放时轮得到的设备解码器：FFmpeg 能软解的 HEVC 不用安卓自带的纯软件解码器，见 [needsSoftware]。 */
    private fun deviceDecoders(mimeType: String, video: VideoStream): List<MediaCodecInfo> {
        val all = decoders(mimeType)
        if (mimeType != MimeTypes.VIDEO_H265 || softwareDecoding(video) == DecodingAbility.UNSUPPORTED) return all
        return all.filterNot { it.softwareOnly }
    }

    /** FFmpeg 能不能软解 [video]，不管设备的解码器能不能解。 */
    fun softwareDecoding(video: VideoStream): DecodingAbility {
        val mimeType = videoMimeType(video.codec) ?: return DecodingAbility.UNSUPPORTED
        // 软解的画面按 8 位 SDR 输出，HDR 和 4:2:2 这类解出来也显示不对；带杜比视界的 Media3 不会交给 FFmpeg
        if (video.dynamicRange in NOT_FOR_SOFTWARE ||
            requiredProfiles(mimeType, video) == null
        ) {
            return DecodingAbility.UNSUPPORTED
        }
        val height = video.height ?: 0
        val frameRate = video.frameRate?.toDouble()?.takeIf { it > 0 } ?: DEFAULT_FRAME_RATE
        if (!ffmpegCanDecode(
                mimeType,
                video.interlaced,
                video.width ?: 0,
                height,
                frameRate,
                FfmpegVideoRenderer::supportsMimeType,
            )
        ) {
            return DecodingAbility.UNSUPPORTED
        }
        return if (SoftwareDecodeKey.of(mimeType, height) in slowSoftware()) {
            DecodingAbility.TOO_SLOW
        } else {
            DecodingAbility.OK
        }
    }

    /**
     * 播放 [format] 时要不要用 FFmpeg 软解，而不是设备的解码器。Media3 选轨时用，和 [canDecodeVideo] 的规则一致。
     *
     * 码流标的 level 高过解码器报告的不算解不了：Media3 照样会用它，多半也能解，判断能不能直接播放时也不看 level。
     * HEVC 只看设备的硬解：分辨率和位深它能解，就算码流标的 level 高过它报告的也用硬解。安卓自带的纯软件解码器不算，
     * 它跟不上时 Koi 发现不了，没法改由服务器转码。
     */
    fun needsSoftware(context: Context, format: Format): Boolean {
        val mimeType = format.sampleMimeType ?: return false
        val decoders = decoders(mimeType)
        if (mimeType != MimeTypes.VIDEO_H265) {
            return decoders.none { it.isFormatSupported(context, format) || it.canDecodeIgnoringLevel(context, format) }
        }
        if (ColorInfo.isTransferHdr(format.colorInfo)) return false
        val frameRate = format.frameRate.toDouble().takeIf { it > 0 } ?: DEFAULT_FRAME_RATE
        if (!ffmpegCanDecode(
                mimeType,
                interlaced = false,
                format.width,
                format.height,
                frameRate,
                FfmpegVideoRenderer::supportsMimeType,
            )
        ) {
            return false
        }
        val profile = CodecSpecificDataUtil.getCodecProfileAndLevel(format)?.first
        val profiles = if (profile in HEVC_MAIN_10) HEVC_MAIN_10 else emptySet()
        return decoders.none { !it.softwareOnly && it.canDecode(profiles, format.width, format.height, frameRate) }
    }

    /**
     * 播放这个视频时 Media3 会用的设备解码器，和它的 MIME 类型；要用 FFmpeg 软解或者解不了时为 null。
     * 带兼容层的杜比视界，电视支持杜比视界时用杜比视界解码器，否则解兼容层，和 Media3 的规则一致。
     */
    fun deviceDecoder(video: VideoStream, displaySupportsDolbyVision: Boolean): Pair<String, String>? {
        val width = video.width ?: 0
        val height = video.height ?: 0
        val frameRate = video.frameRate?.toDouble()?.takeIf { it > 0 } ?: DEFAULT_FRAME_RATE
        val range = video.dynamicRange
        val hasBaseLayer = range != DynamicRange.DOLBY_VISION
        if (!hasBaseLayer || (displaySupportsDolbyVision && range in DOLBY_VISION_WITH_BASE)) {
            decoders(MimeTypes.VIDEO_DOLBY_VISION).firstOrNull { it.supportsSize(width, height, frameRate) }
                ?.let { return it.name to MimeTypes.VIDEO_DOLBY_VISION }
        }
        if (!hasBaseLayer) return null
        val mimeType = videoMimeType(video.codec) ?: return null
        val profiles = requiredProfiles(mimeType, video) ?: return null
        return deviceDecoders(mimeType, video).firstOrNull { it.canDecode(profiles, width, height, frameRate) }
            ?.let { it.name to mimeType }
    }

    /**
     * 能不能按杜比视界放 [format]。只有 Profile 7 要问（见 [DolbyVisionBaseLayer]），别的 Media3 自己会退回兼容层。
     * 电视不支持杜比视界时，和 Media3 对别的 Profile 一样，不用杜比视界解码器。
     */
    fun playsDolbyVision(context: Context, format: Format, displaySupportsDolbyVision: Boolean): Boolean =
        displaySupportsDolbyVision && decoders(MimeTypes.VIDEO_DOLBY_VISION).any {
            it.isFormatSupported(context, format)
        }

    /** 这个视频会用哪一类解码器，解不了时为 null。不看以前软解跟不跟得上。 */
    fun decodeBy(video: VideoStream): DecoderKind? {
        deviceDecoder(video, displaySupportsDolbyVision = true)?.let { (name, _) ->
            return MediaLabels.decoderKind(name)
        }
        return DecoderKind.FFMPEG.takeIf { canDecodeVideo(video) }
    }

    override fun prefersHevc(video: VideoStream): Boolean {
        val profiles = transcodedHevcProfiles(video) ?: return false
        val frameRate = video.frameRate?.toDouble()?.takeIf { it > 0 } ?: DEFAULT_FRAME_RATE
        return decoders(MimeTypes.VIDEO_H265)
            .any { !it.softwareOnly && it.canDecode(profiles, maxTranscodeWidth, maxTranscodeHeight, frameRate) }
    }

    override fun canDecodeAudio(codec: String?): Boolean {
        val name = codec?.lowercase(Locale.ROOT) ?: return false
        if (name in RAW_PCM) return true
        val mimeType = AUDIO_MIME_TYPES[name] ?: return false
        return FfmpegLibrary.supportsFormat(mimeType) || decoders(mimeType).isNotEmpty()
    }

    override val maxTranscodeWidth: Int get() = transcodeSize.first
    override val maxTranscodeHeight: Int get() = transcodeSize.second

    /**
     * 转出来的视频封顶 1080p：转 4K 很吃服务器，中低端盒子接的大多也是 1080p 电视。
     * 极少数只能硬解 720p 的设备再降到 720p。
     */
    private val transcodeSize: Pair<Int, Int> by lazy {
        val fullHd = decoders(MimeTypes.VIDEO_H264)
            .any { !it.softwareOnly && it.supportsSize(1920, 1080, DEFAULT_FRAME_RATE) }
        if (fullHd) 1920 to 1080 else 1280 to 720
    }

    private fun decoders(mimeType: String): List<MediaCodecInfo> = try {
        MediaCodecUtil.getDecoderInfos(mimeType, false, false)
    } catch (_: MediaCodecUtil.DecoderQueryException) {
        emptyList()
    }

    /**
     * 解码器要支持的 profile；空集合表示哪个都行（8 位的常见 profile 解码器都支持），
     * null 表示设备一定解不了（4:2:2、4:4:4 这类专业格式）。
     */
    internal fun requiredProfiles(mimeType: String, video: VideoStream): Set<Int>? {
        val profile = video.profile.orEmpty().lowercase(Locale.ROOT)
        val tenBit = (video.bitDepth ?: 8) > 8 || "10" in profile
        val chroma422or444 = "4:2:2" in profile || "4:4:4" in profile
        return when (mimeType) {
            MimeTypes.VIDEO_H265 -> when {
                chroma422or444 || "rext" in profile || "range" in profile || "scc" in profile -> null
                tenBit -> HEVC_MAIN_10
                else -> emptySet()
            }
            // 4:2:2、4:4:4 的 H.264 设备解不了，FFmpeg 的画面输出也只支持 4:2:0
            MimeTypes.VIDEO_H264 -> when {
                chroma422or444 -> null
                tenBit -> setOf(CodecProfileLevel.AVCProfileHigh10)
                else -> emptySet()
            }
            MimeTypes.VIDEO_VP9 -> if (tenBit) VP9_PROFILE_2 else emptySet()
            MimeTypes.VIDEO_AV1 -> if (tenBit) AV1_MAIN_10 else emptySet()
            else -> if (tenBit) null else emptySet()
        }
    }

    private fun MediaCodecInfo.canDecode(profiles: Set<Int>, width: Int, height: Int, frameRate: Double): Boolean {
        // 纯软件的解码器在弱设备上解不动高清
        if (softwareOnly && width.toLong() * height > SOFTWARE_MAX_PIXELS) return false
        if (profiles.isNotEmpty()) {
            // 没列出 profile 的解码器当作都支持
            val levels = capabilities?.profileLevels.orEmpty()
            if (levels.isNotEmpty() && levels.none { it.profile in profiles }) return false
        }
        return supportsSize(width, height, frameRate)
    }

    private fun MediaCodecInfo.canDecodeIgnoringLevel(context: Context, format: Format): Boolean =
        isFormatFunctionallySupported(context, format) &&
            supportsSize(
                format.width,
                format.height,
                format.frameRate.toDouble().takeIf { it > 0 } ?: DEFAULT_FRAME_RATE,
            )

    private fun MediaCodecInfo.supportsSize(width: Int, height: Int, frameRate: Double): Boolean =
        width <= 0 || height <= 0 || isVideoSizeAndRateSupported(width, height, frameRate)

    internal companion object {
        /**
         * FFmpeg 能不能软解：1080p30 以内，再大中低端设备的 CPU 解不动。
         * 隔行扫描的不软解：Koi 不反交错，画面会有横纹；交给服务器转码时服务器会反交错。
         */
        fun ffmpegCanDecode(
            mimeType: String,
            interlaced: Boolean,
            width: Int,
            height: Int,
            frameRate: Double,
            ffmpegSupports: (String) -> Boolean,
        ): Boolean = !interlaced &&
            width.toLong() * height * frameRate <= FFMPEG_MAX_PIXEL_RATE &&
            ffmpegSupports(mimeType)

        /**
         * [video] 请服务器转成 HEVC 时，解码器要支持哪些 profile，空集合表示哪个都行；不能要 HEVC 时为 null。
         *
         * 服务器转出来的都是 8 位的，但 Jellyfin 的播放列表里照片源写：片源是 10 位的就写成 10 位，
         * 解码器不支持 10 位时 Media3 不会用它，所以跟着片源要求。
         */
        fun transcodedHevcProfiles(video: VideoStream): Set<Int>? = when {
            video.dynamicRange != DynamicRange.SDR -> null
            (video.bitDepth ?: 8) > 8 -> HEVC_MAIN_10
            else -> emptySet()
        }

        const val DEFAULT_FRAME_RATE = 24.0

        private val NOT_FOR_SOFTWARE = setOf(
            DynamicRange.HDR10,
            DynamicRange.HDR10_PLUS,
            DynamicRange.HLG,
            DynamicRange.DOLBY_VISION,
            DynamicRange.DOLBY_VISION_HDR10,
            DynamicRange.DOLBY_VISION_HLG,
            DynamicRange.DOLBY_VISION_SDR,
        )
        private val DOLBY_VISION_WITH_BASE = setOf(DynamicRange.DOLBY_VISION_HDR10, DynamicRange.DOLBY_VISION_HLG)
        const val SOFTWARE_MAX_PIXELS = 1280L * 720
        const val FFMPEG_MAX_PIXEL_RATE = 1920.0 * 1088 * 30

        // Android 10 才加的常量直接写值，免得 Lint 报 InlinedApi
        private const val HEVC_PROFILE_MAIN_10_HDR10_PLUS = 0x2000 // CodecProfileLevel.HEVCProfileMain10HDR10Plus
        private const val VP9_PROFILE_2_HDR10_PLUS = 0x4000 // CodecProfileLevel.VP9Profile2HDR10Plus
        private const val AV1_PROFILE_MAIN_10 = 0x2 // CodecProfileLevel.AV1ProfileMain10
        private const val AV1_PROFILE_MAIN_10_HDR10 = 0x1000 // CodecProfileLevel.AV1ProfileMain10HDR10
        private const val AV1_PROFILE_MAIN_10_HDR10_PLUS = 0x2000 // CodecProfileLevel.AV1ProfileMain10HDR10Plus

        val HEVC_MAIN_10 = setOf(
            CodecProfileLevel.HEVCProfileMain10,
            CodecProfileLevel.HEVCProfileMain10HDR10,
            HEVC_PROFILE_MAIN_10_HDR10_PLUS,
        )
        val VP9_PROFILE_2 = setOf(
            CodecProfileLevel.VP9Profile2,
            CodecProfileLevel.VP9Profile2HDR,
            VP9_PROFILE_2_HDR10_PLUS,
        )
        val AV1_MAIN_10 = setOf(AV1_PROFILE_MAIN_10, AV1_PROFILE_MAIN_10_HDR10, AV1_PROFILE_MAIN_10_HDR10_PLUS)

        /** 服务器的视频编码名对应的 MIME 类型。播放器不认识的（RealVideo、WMV 等）没有。 */
        fun videoMimeType(codec: String?): String? = when (codec?.lowercase(Locale.ROOT)) {
            "h264", "avc", "avc1" -> MimeTypes.VIDEO_H264
            "hevc", "h265", "hvc1", "hev1" -> MimeTypes.VIDEO_H265
            "vp9" -> MimeTypes.VIDEO_VP9
            "vp8" -> MimeTypes.VIDEO_VP8
            "av1" -> MimeTypes.VIDEO_AV1
            "mpeg2video", "mpeg2" -> MimeTypes.VIDEO_MPEG2
            "mpeg4" -> MimeTypes.VIDEO_MP4V
            "h263" -> MimeTypes.VIDEO_H263
            "vc1" -> MimeTypes.VIDEO_VC1
            else -> null
        }

        /** 播放器直接输出、不用解码的 PCM。蓝光和 DVD 的 PCM 播放器读不了。 */
        val RAW_PCM = setOf(
            "pcm_s16le",
            "pcm_s16be",
            "pcm_s24le",
            "pcm_s24be",
            "pcm_s32le",
            "pcm_s32be",
            "pcm_f32le",
            "pcm_u8",
        )

        val AUDIO_MIME_TYPES = mapOf(
            "aac" to MimeTypes.AUDIO_AAC,
            "mp3" to MimeTypes.AUDIO_MPEG,
            "mp2" to MimeTypes.AUDIO_MPEG_L2,
            "mp1" to MimeTypes.AUDIO_MPEG_L1,
            "ac3" to MimeTypes.AUDIO_AC3,
            "eac3" to MimeTypes.AUDIO_E_AC3,
            "truehd" to MimeTypes.AUDIO_TRUEHD,
            "dts" to MimeTypes.AUDIO_DTS,
            "dca" to MimeTypes.AUDIO_DTS,
            "flac" to MimeTypes.AUDIO_FLAC,
            "alac" to MimeTypes.AUDIO_ALAC,
            "opus" to MimeTypes.AUDIO_OPUS,
            "vorbis" to MimeTypes.AUDIO_VORBIS,
            "amr_nb" to MimeTypes.AUDIO_AMR_NB,
            "amrnb" to MimeTypes.AUDIO_AMR_NB,
            "amr_wb" to MimeTypes.AUDIO_AMR_WB,
            "amrwb" to MimeTypes.AUDIO_AMR_WB,
        )
    }
}
