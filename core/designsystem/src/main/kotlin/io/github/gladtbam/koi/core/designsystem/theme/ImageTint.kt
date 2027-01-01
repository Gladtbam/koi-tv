package io.github.gladtbam.koi.core.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.luminance
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * 从一张图里取出来的颜色：OKLab 里的色相 [hue]（弧度）和鲜艳程度 [chroma]。
 * 用在哪套主题上、多亮才看得清，由 [TintedTheme] 定。
 */
@Immutable
data class ImageTint internal constructor(internal val hue: Float, internal val chroma: Float) {

    companion object {
        /** 色相分成这么多份，每份 10 度。 */
        private const val BINS = 36

        /** 太暗、太亮、发灰的不看：海报的黑边、白底和字。 */
        private val LIGHTNESS = 0.2f..0.95f
        private const val MIN_CHROMA = 0.04f

        /** 选中的颜色至少要占整张图的这么多，不然只是一个小标志。 */
        private const val MIN_SHARE = 0.03f

        /** 取得太密没有用，还慢。 */
        private const val SAMPLES = 2_000

        /**
         * 图里最显眼的一种颜色：又多又鲜艳的那一种。[pixels] 是 ARGB。黑白的、发灰的图返回 null。
         */
        fun of(pixels: IntArray): ImageTint? {
            val step = (pixels.size / SAMPLES).coerceAtLeast(1)
            val weight = FloatArray(BINS)
            val count = IntArray(BINS)
            val a = FloatArray(BINS)
            val b = FloatArray(BINS)
            var seen = 0
            for (i in pixels.indices step step) {
                seen++
                val lab = Color(pixels[i]).convert(ColorSpaces.Oklab)
                val chroma = hypot(lab.green, lab.blue)
                if (lab.red !in LIGHTNESS || chroma < MIN_CHROMA) continue
                val turn = (atan2(lab.blue, lab.green) / (2 * PI) + 1) % 1
                val bin = (turn * BINS).toInt().coerceAtMost(BINS - 1)
                // 鲜艳的算得重：不然占地方的肤色和木头色总是赢
                val w = chroma * chroma
                weight[bin] += w
                count[bin]++
                a[bin] += lab.green * w
                b[bin] += lab.blue * w
            }

            // 一种颜色常常跨两三份，连着左右两份一起算
            fun around(bin: Int, value: (Int) -> Float): Float = (-1..1).map { value((bin + it + BINS) % BINS) }.sum()
            val best = (0 until BINS).maxBy { around(it, weight::get) }
            if (around(best) { count[it].toFloat() } <= seen * MIN_SHARE) return null
            val total = around(best, weight::get)
            val meanA = around(best, a::get) / total
            val meanB = around(best, b::get) / total
            return ImageTint(atan2(meanB, meanA), hypot(meanA, meanB))
        }
    }
}

/** 深色主题的强调色从这么亮开始试，浅色主题的从这么暗开始，都和自带的几套差不多。 */
private const val DARK_START = 78
private const val LIGHT_START = 48

/** 太灰看不出颜色，太艳刺眼。 */
private val ACCENT_CHROMA = 0.07f..0.14f

/**
 * 把强调色换成 [tint] 的颜色：获得焦点的按钮和列表项也用它，不再是反过来的白色或黑色。
 * 一点点变亮（浅色主题里变暗），直到和自带的几套一样看得清。
 */
internal fun ThemePalette.tinted(tint: ImageTint): ThemePalette {
    val chroma = tint.chroma.coerceIn(ACCENT_CHROMA)
    val onAccent = if (isLight) Color.White else oklch(0.2f, 0.04f, tint.hue)
    val candidates = if (isLight) LIGHT_START downTo 1 else DARK_START..100
    val accent = candidates.asSequence().map { oklch(it / 100f, chroma, tint.hue) }.first { color ->
        contrast(color, background) >= (if (isLight) 5f else 7f) &&
            contrast(color, panel) >= 5f &&
            contrast(color, onAccent) >= 7f
    }
    return copy(
        primary = accent,
        onPrimary = onAccent,
        primaryOnFocused = onAccent,
        focused = accent,
        onFocused = onAccent,
    )
}

private fun oklch(lightness: Float, chroma: Float, hue: Float): Color =
    Color(lightness, chroma * cos(hue), chroma * sin(hue), colorSpace = ColorSpaces.Oklab).convert(ColorSpaces.Srgb)

/** WCAG 的对比度，1 到 21。 */
internal fun contrast(a: Color, b: Color): Float {
    val (dark, light) = listOf(a.luminance(), b.luminance()).sorted()
    return (light + 0.05f) / (dark + 0.05f)
}
