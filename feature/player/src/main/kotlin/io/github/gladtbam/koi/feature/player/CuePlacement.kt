package io.github.gladtbam.koi.feature.player

import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import io.github.gladtbam.koi.core.model.TextSubtitleStyle
import io.github.gladtbam.koi.player.engine.SubtitleBox
import io.github.gladtbam.koi.player.engine.SubtitleLayout
import io.github.gladtbam.koi.player.engine.SubtitlePlacement

/**
 * Media3 画的字幕（SRT、WebVTT、图形字幕）在画面上的大致范围，以及怎么上下挪动它们。两条字幕同时显示时用，
 * 见 [io.github.gladtbam.koi.player.engine.SubtitlePlacement]。
 *
 * 位置都是字幕所在那一层的比例。文字字幕的高度按 Media3 的排版估算：没有指定位置的放在离底边 [TextCueMetrics.bottomPadding] 处，
 * 没有指定字号的按 [TextCueMetrics.textSize]，这两个跟着设置里的文字字幕样式走；行高和上下的留白按字体算，见 [TextCueMetrics]。
 * 自动换行算不出来，按原有的行数算。
 */
@UnstableApi
internal object CuePlacement {

    /** 一条字幕的范围；算不出来时为 null。 */
    fun box(cue: Cue, metrics: TextCueMetrics = TextCueMetrics.DEFAULT): SubtitleBox? =
        if (cue.bitmap != null) bitmapBox(cue) else textBox(cue, metrics)

    /**
     * 往下挪 [dy]（负数往上）。下半的字幕固定底边往上长、上半的固定顶边往下长，
     * 估算的高度不准时也不会压到挪开以后让出的位置。
     */
    fun shift(cue: Cue, dy: Float, metrics: TextCueMetrics = TextCueMetrics.DEFAULT): Cue {
        if (dy == 0f) return cue
        if (cue.bitmap != null) {
            if (cue.line == Cue.DIMEN_UNSET || cue.lineType != Cue.LINE_TYPE_FRACTION) return cue
            return cue.buildUpon().setLine(cue.line + dy, Cue.LINE_TYPE_FRACTION).build()
        }
        val box = textBox(cue, metrics) ?: return cue
        return if (box.centerY < SubtitleLayout.HALF) {
            cue.buildUpon().setLine(box.top + dy, Cue.LINE_TYPE_FRACTION).setLineAnchor(Cue.ANCHOR_TYPE_START).build()
        } else {
            cue.buildUpon().setLine(box.bottom + dy, Cue.LINE_TYPE_FRACTION).setLineAnchor(Cue.ANCHOR_TYPE_END).build()
        }
    }

    /**
     * 字幕原来按高 1 的画面放，现在它所在的层往下加高到 1 / [scale]：指定了位置和大小的按比例换算，留在画面上原来的地方。
     * 没指定位置的不用动，会落到加高后的层的底部。没指定字号的跟着 [TextCueMetrics.onTallerLayer] 走。
     */
    fun onTallerLayer(cue: Cue, scale: Float): Cue {
        if (scale == 1f) return cue
        val builder = cue.buildUpon()
        if (cue.line != Cue.DIMEN_UNSET && cue.lineType == Cue.LINE_TYPE_FRACTION) {
            builder.setLine(
                cue.line * scale,
                Cue.LINE_TYPE_FRACTION,
            )
        }
        if (cue.bitmapHeight != Cue.DIMEN_UNSET) builder.setBitmapHeight(cue.bitmapHeight * scale)
        if (cue.textSizeType == Cue.TEXT_SIZE_TYPE_FRACTIONAL && cue.textSize != Cue.DIMEN_UNSET) {
            builder.setTextSize(cue.textSize * scale, Cue.TEXT_SIZE_TYPE_FRACTIONAL)
        }
        return builder.build()
    }

    /** 中心在中线以上的算上半，和 libass 那边分法一样。 */
    fun isTop(box: SubtitleBox): Boolean = box.centerY < SubtitleLayout.HALF

    private fun bitmapBox(cue: Cue): SubtitleBox? {
        if (cue.line == Cue.DIMEN_UNSET || cue.lineType != Cue.LINE_TYPE_FRACTION) return null
        if (cue.position == Cue.DIMEN_UNSET || cue.size == Cue.DIMEN_UNSET ||
            cue.bitmapHeight == Cue.DIMEN_UNSET
        ) {
            return null
        }
        val left = anchored(cue.position, cue.size, cue.positionAnchor)
        val top = anchored(cue.line, cue.bitmapHeight, cue.lineAnchor)
        return SubtitleBox(left, top, left + cue.size, top + cue.bitmapHeight)
    }

    private fun textBox(cue: Cue, metrics: TextCueMetrics): SubtitleBox? {
        val text = cue.text ?: return null
        if (text.isBlank()) return null
        val lines = text.count { it == '\n' } + 1
        val textSize = if (cue.textSizeType == Cue.TEXT_SIZE_TYPE_FRACTIONAL && cue.textSize != Cue.DIMEN_UNSET) {
            cue.textSize
        } else {
            metrics.textSize
        }
        val lineHeight = textSize * metrics.lineHeight
        val height = lines * lineHeight + textSize * metrics.padding
        val top = when {
            cue.line == Cue.DIMEN_UNSET -> 1f - metrics.bottomPadding - height
            cue.lineType == Cue.LINE_TYPE_FRACTION -> anchored(cue.line, height, cue.lineAnchor)
            // 按行数：正数从上往下数，负数从下往上数
            cue.line >= 0 -> cue.line * lineHeight
            else -> 1f + (cue.line + 1) * lineHeight - height
        }
        // 文字的宽度算不出来，按铺满中间算，宁可多让一点
        val left = if (cue.position != Cue.DIMEN_UNSET && cue.size != Cue.DIMEN_UNSET) {
            anchored(cue.position, cue.size, cue.positionAnchor)
        } else {
            TEXT_MARGIN
        }
        val width = if (cue.size != Cue.DIMEN_UNSET) cue.size else 1f - 2 * TEXT_MARGIN
        return SubtitleBox(left, top, left + width, top + height)
    }

    /** 锚点在 [anchor] 处、长 [length] 的一段的起点。 */
    private fun anchored(at: Float, length: Float, anchor: Int): Float = when (anchor) {
        Cue.ANCHOR_TYPE_MIDDLE -> at - length / 2
        Cue.ANCHOR_TYPE_END -> at - length
        else -> at
    }

    private const val TEXT_MARGIN = 0.1f
}

/**
 * 文字字幕没有指定字号和位置时用的字号 [textSize]、离底边的距离 [bottomPadding]，都是画面高度的比例；
 * 一行的高度 [lineHeight] 和整段上下多出的留白 [padding] 是字号的倍数。
 *
 * Media3 排版时留出字体最高、最低字形的空间（includePad），内置的 Noto Sans CJK 这部分很大：
 * 只有一行时整段高度约是字号的 2.8 倍，半透明底框也是这么高。所以这两个按实际字体量出来，见 [withFont]。
 */
internal data class TextCueMetrics(
    val textSize: Float,
    val bottomPadding: Float,
    val lineHeight: Float = DEFAULT_LINE_HEIGHT,
    val padding: Float = 0f,
) {
    /** 换成字体量出来的行高和留白。 */
    fun withFont(lineHeight: Float, padding: Float) = copy(lineHeight = lineHeight, padding = padding)

    /**
     * 字幕所在的层往下加高到 1 / [scale]、伸进黑边后：字号的比例相应变小，画出来还是一样大；
     * 离底边只留一点，不按设置里的底边距，不然黑边里放不下。
     */
    fun onTallerLayer(scale: Float) =
        if (scale == 1f) this else copy(textSize = textSize * scale, bottomPadding = BLACK_BAR_PADDING * scale)

    /** 下方的黑边做进了画面里：层不用加高，贴着底边放就在黑边里。 */
    fun atBottom() = copy(bottomPadding = BLACK_BAR_PADDING)

    companion object {
        /** 内置 Noto Sans CJK 不算留白时的行高。 */
        private const val DEFAULT_LINE_HEIGHT = 1.45f

        /** 放在黑边里时离屏幕底边的距离。字体自己还有不少留白。 */
        const val BLACK_BAR_PADDING = 0.01f

        val DEFAULT = of(TextSubtitleStyle())

        fun of(style: TextSubtitleStyle) = TextCueMetrics(style.size.fraction, style.margin.bottom)
    }
}

/**
 * Media3 字幕所在的层和 libass 字幕层的关系。两边的上边和高度可能不同，位置要换算到 libass 字幕层上才能比：
 * 一般的字幕画在原比例的画面上，16:9 画布的图形字幕画在整个屏幕上，见 [PictureLayout]。
 */
internal class CueLayer(private val offsetY: Float = 0f, private val scaleY: Float = 1f) {

    /** 这一层上的范围换算成 libass 字幕层上的。 */
    fun toLibass(box: SubtitleBox): SubtitleBox =
        box.copy(top = (box.top - offsetY) / scaleY, bottom = (box.bottom - offsetY) / scaleY)

    /** 在 libass 字幕层上挪 [dy]，在这一层上挪多少。 */
    fun fromLibass(dy: Float): Float = dy * scaleY

    companion object {
        /** 和 libass 字幕层一样大。 */
        val SAME = CueLayer()

        /** libass 字幕层上边在 [libassTop]、高 [libassHeight]，这一层上边在 [layerTop]、高 [layerHeight]。 */
        fun of(libassTop: Float, libassHeight: Float, layerTop: Float, layerHeight: Float): CueLayer {
            if (libassHeight <= 0f || layerHeight <= 0f) return SAME
            return CueLayer(offsetY = (libassTop - layerTop) / layerHeight, scaleY = libassHeight / layerHeight)
        }

        /** 两层都在屏幕上居中。 */
        fun centered(libassHeight: Float, layerHeight: Float): CueLayer =
            of(-libassHeight / 2, libassHeight, -layerHeight / 2, layerHeight)
    }
}

/** 几组字幕合起来在 libass 字幕层上的范围。 */
@UnstableApi
internal fun cueLayout(
    groups: List<Pair<List<Cue>, CueLayer>>,
    metrics: TextCueMetrics = TextCueMetrics.DEFAULT,
): SubtitleLayout = SubtitleLayout.of(
    groups.flatMap { (cues, layer) -> cues.mapNotNull { CuePlacement.box(it, metrics)?.let(layer::toLibass) } },
)

/** 按上下两半分别挪 [topDy]、[bottomDy]（libass 字幕层高度的比例）。 */
@UnstableApi
internal fun List<Cue>.shifted(
    layer: CueLayer,
    topDy: Float,
    bottomDy: Float,
    metrics: TextCueMetrics = TextCueMetrics.DEFAULT,
): List<Cue> {
    if (topDy == 0f && bottomDy == 0f) return this
    return map { cue ->
        val box = CuePlacement.box(cue, metrics)?.let(layer::toLibass) ?: return@map cue
        val dy = if (CuePlacement.isTop(box)) topDy else bottomDy
        CuePlacement.shift(cue, layer.fromLibass(dy), metrics)
    }
}

/**
 * 控制栏打开时下半字幕的底边最低能到哪，按 libass 字幕层高度的比例，见 [SubtitlePlacement.shifts]。
 * 字幕层高 [layerHeight]，上边在屏幕上的 [layerTop] 处，不指定时上下居中；[controlsTop] 是控制栏上边缘在屏幕上的位置；
 * 控制栏收起时（null）或尺寸还不知道时不限制。最多移到画面中线，免得和上半的字幕混在一起。
 */
internal fun subtitleBottomLimit(
    controlsTop: Float?,
    screenHeight: Int,
    layerHeight: Int,
    layerTop: Float = (screenHeight - layerHeight) / 2f,
): Float {
    if (controlsTop == null || screenHeight <= 0 || layerHeight <= 0) return SubtitlePlacement.NO_LIMIT
    return ((controlsTop - layerTop) / layerHeight).coerceIn(SubtitleLayout.HALF, SubtitlePlacement.NO_LIMIT)
}
