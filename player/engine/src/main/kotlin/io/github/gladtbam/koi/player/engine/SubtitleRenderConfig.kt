package io.github.gladtbam.koi.player.engine

import io.github.gladtbam.koi.core.model.SubtitleResolution
import io.github.peerless2012.ass.media.AssHandlerConfig
import kotlin.math.sqrt

/** 选自动时 ASS 字幕渲染的分辨率：画面再大由 GPU 放大，几乎不花时间。 */
val DeviceTier.autoSubtitleResolution: SubtitleResolution
    get() = if (this == DeviceTier.LOW) SubtitleResolution.P720 else SubtitleResolution.P1080

/** 设置里能选的。低档设备不给 4K：三个 4K 缓冲区就要占一百兆内存，libass 也画不过来。 */
val DeviceTier.subtitleResolutions: List<SubtitleResolution>
    get() = SubtitleResolution.entries.filter { this != DeviceTier.LOW || it != SubtitleResolution.P2160 }

/** 一次播放里 ASS 字幕按多大的画布渲染、提前画多少。 */
internal data class SubtitleRenderConfig(
    /** 画布最多多少像素。 */
    val maxPixels: Int,
    /** 选自动时最多多少像素：这台设备一般画得过来的大小，降级时要能降回它的水平。 */
    val usualPixels: Int,
    /**
     * 画布按屏幕实际输出的像素算，可以比字幕层在界面里的尺寸大：电视输出 4K 时界面多半还是 1080p。
     * 选自动时不这样做，和界面一样大就够。
     */
    val fitsDisplay: Boolean,
    val prerender: SubtitlePrerenderConfig,
) {
    companion object {
        /** 这一档没有 [chosen] 时按自动。 */
        fun of(tier: DeviceTier, chosen: SubtitleResolution): SubtitleRenderConfig {
            val usual = requireNotNull(tier.autoSubtitleResolution.maxPixels)
            val picked = chosen.takeIf { it in tier.subtitleResolutions }?.maxPixels
            val maxPixels = picked ?: usual
            return SubtitleRenderConfig(
                maxPixels = maxPixels,
                usualPixels = usual,
                fitsDisplay = picked != null,
                prerender = SubtitlePrerenderConfig.forTier(tier).forLargerFrames(maxPixels.toFloat() / usual),
            )
        }
    }
}

/** 字幕层缓冲区的尺寸。 */
data class SubtitleSize(val width: Int, val height: Int) {
    val pixels: Long get() = width.toLong() * height

    companion object {
        /**
         * 界面里 [viewWidth] × [viewHeight] 的字幕层用多大的缓冲区。屏幕实际输出的像素是界面的 [displayScale] 倍，
         * 按输出的像素来，最多 [maxPixels]。缩放过的取偶数，和界面一样大时原样返回。
         */
        internal fun of(viewWidth: Int, viewHeight: Int, displayScale: Float, maxPixels: Int): SubtitleSize {
            val limit = sqrt(maxPixels.toDouble() / (viewWidth.toLong() * viewHeight)).toFloat()
            val scale = minOf(displayScale, limit)
            if (scale == 1f) return SubtitleSize(viewWidth, viewHeight)
            fun scaled(size: Int) = ((size * scale).toInt() and 1.inv()).coerceAtLeast(2)
            return SubtitleSize(scaled(viewWidth), scaled(viewHeight))
        }
    }
}

/**
 * libass 的位图缓存默认 128 MB，对 1–2 GB 内存的盒子太大。
 * 缓存只看档位，不跟着渲染分辨率加：设备的内存没有变多。分辨率选高了，缓存里放得下的特效少一些，
 * 重画多了跟不上时由 [SubtitleLevelController] 降级。
 */
internal fun DeviceTier.assConfig(maxPixels: Int): AssHandlerConfig {
    val cacheMegabytes = when (this) {
        DeviceTier.HIGH -> 128
        DeviceTier.MID -> 64
        DeviceTier.LOW -> 32
    }
    return AssHandlerConfig(cacheSize = cacheMegabytes, maxRenderPixels = maxPixels)
}
