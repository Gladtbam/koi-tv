package io.github.gladtbam.koi.player.ffmpeg

import androidx.media3.decoder.VideoDecoderOutputBuffer
import kotlin.math.max
import kotlin.math.roundToInt

/** YUV 的色彩标准，决定转 RGB 时的系数。 */
internal enum class YuvStandard(val kr: Float, val kb: Float, val media3Colorspace: Int) {
    BT601(0.299f, 0.114f, VideoDecoderOutputBuffer.COLORSPACE_BT601),
    BT709(0.2126f, 0.0722f, VideoDecoderOutputBuffer.COLORSPACE_BT709),
    BT2020(0.2627f, 0.0593f, VideoDecoderOutputBuffer.COLORSPACE_BT2020),
}

/**
 * 着色器里把 YUV 转成 RGB 用的参数：`rgb = matrix * (yuv - offset)`，输入是 0–1 的纹理值。
 *
 * [matrix] 按列排列，可以直接交给 `glUniformMatrix3fv`。
 */
internal class YuvToRgb(val standard: YuvStandard, val fullRange: Boolean) {
    val matrix: FloatArray
    val offset: FloatArray

    init {
        // 有限范围：Y 在 16–235，色度在 16–240，先拉伸到 0–1 和 -0.5–0.5
        val lumaScale = if (fullRange) 1f else 255f / 219f
        val chromaScale = if (fullRange) 1f else 255f / 224f
        val kr = standard.kr
        val kb = standard.kb
        val kg = 1f - kr - kb
        val rFromV = 2f * (1f - kr) * chromaScale
        val gFromU = -2f * kb * (1f - kb) / kg * chromaScale
        val gFromV = -2f * kr * (1f - kr) / kg * chromaScale
        val bFromU = 2f * (1f - kb) * chromaScale
        matrix = floatArrayOf(
            lumaScale, lumaScale, lumaScale, // Y 列
            0f, gFromU, bFromU, // U 列
            rFromV, gFromV, 0f, // V 列
        )
        offset = floatArrayOf(if (fullRange) 0f else 16f / 255f, 128f / 255f, 128f / 255f)
    }
}

internal object YuvColor {
    // FFmpeg 的 AVColorSpace、AVColorRange
    private const val AVCOL_SPC_BT709 = 1
    private const val AVCOL_SPC_BT470BG = 5
    private const val AVCOL_SPC_SMPTE170M = 6
    private const val AVCOL_SPC_SMPTE240M = 7
    private const val AVCOL_SPC_BT2020_NCL = 9
    private const val AVCOL_SPC_BT2020_CL = 10
    private const val AVCOL_RANGE_JPEG = 2

    private val conversions = YuvStandard.entries.associateWith { standard ->
        arrayOf(YuvToRgb(standard, fullRange = false), YuvToRgb(standard, fullRange = true))
    }

    /** 码流里标了色彩标准就按它来；没标的按分辨率猜：高清用 BT.709，标清用 BT.601，和 mpv 的做法一样。 */
    fun standardOf(colorspace: Int, width: Int, height: Int): YuvStandard = when (colorspace) {
        AVCOL_SPC_BT709, AVCOL_SPC_SMPTE240M -> YuvStandard.BT709
        AVCOL_SPC_BT470BG, AVCOL_SPC_SMPTE170M -> YuvStandard.BT601
        AVCOL_SPC_BT2020_NCL, AVCOL_SPC_BT2020_CL -> YuvStandard.BT2020
        else -> if (width >= 1280 || height > 576) YuvStandard.BT709 else YuvStandard.BT601
    }

    fun conversionOf(colorspace: Int, colorRange: Int, width: Int, height: Int): YuvToRgb {
        val pair = conversions.getValue(standardOf(colorspace, width, height))
        return pair[if (colorRange == AVCOL_RANGE_JPEG) 1 else 0]
    }

    /**
     * 按像素宽高比换算出的显示宽度。容器里标的（Matroska 的 DisplayWidth/DisplayHeight）优先，
     * 和硬解那条路一样；容器没标时再用码流里的。
     */
    fun displayWidth(width: Int, containerPixelRatio: Float, streamSarNum: Long, streamSarDen: Long): Int {
        val ratio = when {
            containerPixelRatio > 0f && containerPixelRatio != 1f -> containerPixelRatio
            streamSarNum > 0 && streamSarDen > 0 -> streamSarNum.toFloat() / streamSarDen
            else -> 1f
        }
        return max(1, (width * ratio).roundToInt())
    }
}
