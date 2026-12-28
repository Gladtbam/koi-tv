package io.github.gladtbam.koi.core.model

import kotlinx.serialization.Serializable

/**
 * SRT、WebVTT 这类文字字幕的样式。ASS 照样按字幕自带的样式画，图形字幕（PGS、VobSub）是图片，都不受影响。
 * 字幕自己指定了字号、位置的，按字幕的来。
 */
@Serializable
data class TextSubtitleStyle(
    val size: TextSubtitleSize = TextSubtitleSize.STANDARD,
    val margin: TextSubtitleMargin = TextSubtitleMargin.STANDARD,
    val edge: TextSubtitleEdge = TextSubtitleEdge.OUTLINE,
    val color: TextSubtitleColor = TextSubtitleColor.WHITE,
    /** 字体名；null 用内置的 Noto Sans CJK。这台电视上没有这个字体时也用内置的。 */
    val font: String? = null,
    val bold: Boolean = false,
)

/** 字号，[fraction] 是画面高度的比例。标准的和 Media3 的默认值一样。 */
@Serializable
enum class TextSubtitleSize(val fraction: Float) {
    SMALL(0.045f),
    STANDARD(0.0533f),
    LARGE(0.064f),
    EXTRA_LARGE(0.075f),
}

/** 没有指定位置的字幕离画面底边多远，[bottom] 是画面高度的比例。标准的和 Media3 的默认值一样。 */
@Serializable
enum class TextSubtitleMargin(val bottom: Float) {
    LOW(0.04f),
    STANDARD(0.08f),
    HIGH(0.15f),
}

/** 文字的描边和底框。 */
@Serializable
enum class TextSubtitleEdge {
    /** 黑色描边，没有底框。 */
    OUTLINE,

    /** 右下方的黑色阴影。 */
    SHADOW,

    /** 每行文字下面一块半透明的黑底。 */
    BACKGROUND,

    /** 什么都不加。 */
    NONE,
}

@Serializable
enum class TextSubtitleColor {
    WHITE,
    YELLOW,
}
