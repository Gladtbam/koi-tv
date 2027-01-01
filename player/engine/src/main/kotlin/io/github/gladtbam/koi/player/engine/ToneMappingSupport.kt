package io.github.gladtbam.koi.player.engine

import android.graphics.ImageFormat
import android.media.ImageReader
import android.media.MediaCodec
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaFormat
import android.os.Build
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import java.util.concurrent.ConcurrentHashMap

/** 问解码器能不能把 HDR 转成 SDR 时要说明的画面。 */
internal data class ToneMappingQuery(
    val decoder: String,
    val mimeType: String,
    val hlg: Boolean,
    /** 超过 1080p。有些解码器只在 1080p 以内能转。 */
    val uhd: Boolean,
)

/**
 * 解码器能不能把 HDR 直接转成 SDR 输出（Android 12 起）。支不支持由厂商决定，系统没有能查的能力表，
 * 只能带着请求真的创建、配置一次解码器，再看它认不认。结果按解码器记住，应用运行期间不变。
 */
internal class ToneMappingSupport(
    private val sdkInt: Int = Build.VERSION.SDK_INT,
    /** 出错时抛异常：可能只是解码器一时被占着，下次再问。 */
    private val probe: (ToneMappingQuery) -> Boolean = ::askDecoder,
) {
    private val results = ConcurrentHashMap<ToneMappingQuery, Boolean>()

    /** 这个系统有没有让解码器转 SDR 的接口。 */
    val available: Boolean get() = sdkInt >= 31

    /** 第一次问要几十到上百毫秒，不要在主线程调用。 */
    fun supports(query: ToneMappingQuery): Boolean {
        if (!available) return false
        results[query]?.let { return it }
        return try {
            probe(query).also { results[query] = it }
        } catch (e: Exception) {
            Log.w(TAG, "cannot ask ${query.decoder} about tone mapping", e)
            // 解码器明确不接受这种格式，再问也一样；每次播放都问的话要多等一两百毫秒
            if (e.isFinal()) results[query] = false
            false
        }
    }

    /** 以前问过的结果，没问过时为 null。可以在主线程调用。 */
    fun known(query: ToneMappingQuery): Boolean? = results[query]

    private companion object {
        const val TAG = "KoiToneMapping"

        fun Exception.isFinal(): Boolean = when (this) {
            is IllegalArgumentException -> true
            is MediaCodec.CodecException ->
                !isTransient && !isRecoverable &&
                    errorCode != MediaCodec.CodecException.ERROR_INSUFFICIENT_RESOURCE &&
                    errorCode != MediaCodec.CodecException.ERROR_RECLAIMED
            else -> false
        }

        fun askDecoder(query: ToneMappingQuery): Boolean {
            if (Build.VERSION.SDK_INT < 31) return false
            val (width, height) = if (query.uhd) 3840 to 2160 else 1920 to 1080
            val format = MediaFormat.createVideoFormat(query.mimeType, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT2020)
                setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
                setInteger(
                    MediaFormat.KEY_COLOR_TRANSFER,
                    if (query.hlg) MediaFormat.COLOR_TRANSFER_HLG else MediaFormat.COLOR_TRANSFER_ST2084,
                )
                if (query.mimeType == MediaFormat.MIMETYPE_VIDEO_DOLBY_VISION) {
                    setInteger(MediaFormat.KEY_PROFILE, CodecProfileLevel.DolbyVisionProfileDvheStn)
                }
                requestSdr()
            }
            // 播放时解码器直接输出到画面，问的时候也给一个输出画面：有些解码器只在这种情况下能转
            val output = ImageReader.newInstance(width, height, ImageFormat.PRIVATE, 2)
            try {
                val codec = MediaCodec.createByCodecName(query.decoder)
                try {
                    codec.configure(format, output.surface, null, 0)
                    // 支持时配置完还是请求的值，不支持时是 0
                    return codec.inputFormat.getInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, 0) ==
                        MediaFormat.COLOR_TRANSFER_SDR_VIDEO
                } finally {
                    codec.release()
                }
            } finally {
                output.close()
            }
        }
    }
}

/** 请解码器输出 SDR；Android 12 之前没有这个请求，什么都不做。 */
private fun MediaFormat.requestSdr() {
    if (Build.VERSION.SDK_INT >= 31) {
        setInteger(
            MediaFormat.KEY_COLOR_TRANSFER_REQUEST,
            MediaFormat.COLOR_TRANSFER_SDR_VIDEO,
        )
    }
}

/** 这个视频交给 [decoder] 解时怎么问，见 [ToneMappingSupport]。 */
@OptIn(UnstableApi::class)
internal fun Format.toneMappingQuery(decoder: String, mimeType: String) = ToneMappingQuery(
    decoder = decoder,
    mimeType = mimeType,
    hlg = mimeType != MimeTypes.VIDEO_DOLBY_VISION && colorInfo?.colorTransfer == C.COLOR_TRANSFER_HLG,
    uhd = isUhd(width, height),
)

internal fun isUhd(width: Int, height: Int): Boolean = width > 1920 || height > 1088

/** HDR 视频转成 SDR 的情况，播放信息里显示。 */
enum class HdrConversion {
    /** 解码器正在直接输出 SDR。 */
    CONVERTED,

    /** 原样输出，不过解码器能转。 */
    AVAILABLE,

    /** 原样输出，解码器不能转。 */
    UNSUPPORTED,

    /** 原样输出，系统早于 Android 12，没有这个接口。 */
    SYSTEM_TOO_OLD,

    /** 原样输出，没问出解码器能不能转。 */
    UNKNOWN,
}

/** 一个播放器的 HDR 转换：[enabled] 时创建视频解码器前加上"输出 SDR"的请求。 */
@OptIn(UnstableApi::class)
internal class HdrConverter(private val support: ToneMappingSupport, private val enabled: Boolean) {
    /** 正在用的解码器认下来的请求；没有请求时为 null。解码器在播放线程上创建，播放信息在主线程上读。 */
    @Volatile
    private var converting: ToneMappingQuery? = null

    /** 正在用的解码器把画面转成了 SDR。 */
    val active: Boolean get() = converting != null

    fun wrap(factory: MediaCodecAdapter.Factory) = MediaCodecAdapter.Factory { configuration ->
        val mimeType = configuration.codecInfo.codecMimeType
        if (MimeTypes.isVideo(mimeType)) {
            val query = configuration.format.toneMappingQuery(configuration.codecInfo.name, mimeType)
            // Media3 选的解码器可能和播放前问的不是同一个，所以按它再确认一次，问过的不会重复问
            val convert = enabled && !configuration.format.isSdr() && support.supports(query)
            if (convert) configuration.mediaFormat.requestSdr()
            converting = query.takeIf { convert }
        }
        factory.createAdapter(configuration)
    }

    /** [decoder] 解 HDR 视频 [format] 时的转换情况。 */
    fun status(format: Format, decoder: DecoderInfo?): HdrConversion {
        if (decoder == null) return HdrConversion.UNKNOWN
        if (converting?.decoder == decoder.name) return HdrConversion.CONVERTED
        if (!support.available) return HdrConversion.SYSTEM_TOO_OLD
        if (decoder.kind == DecoderKind.FFMPEG) return HdrConversion.UNSUPPORTED
        val known =
            CANDIDATE_MIME_TYPES.firstNotNullOfOrNull { support.known(format.toneMappingQuery(decoder.name, it)) }
        return when (known) {
            true -> HdrConversion.AVAILABLE
            false -> HdrConversion.UNSUPPORTED
            null -> HdrConversion.UNKNOWN
        }
    }

    /** 文件写明了是 SDR。没写时不算：HDR 信息可能只在视频数据里。 */
    private fun Format.isSdr(): Boolean = sampleMimeType != MimeTypes.VIDEO_DOLBY_VISION &&
        colorInfo?.colorTransfer.let {
            it == C.COLOR_TRANSFER_SDR || it == C.COLOR_TRANSFER_SRGB || it == C.COLOR_TRANSFER_GAMMA_2_2
        }

    private companion object {
        /** 可能是 HDR 的编码；一个解码器只解其中一种，按名字和这几种去找问过的结果。 */
        val CANDIDATE_MIME_TYPES = listOf(
            MimeTypes.VIDEO_H265,
            MimeTypes.VIDEO_VP9,
            MimeTypes.VIDEO_AV1,
            MimeTypes.VIDEO_DOLBY_VISION,
            MimeTypes.VIDEO_H264,
        )
    }
}
