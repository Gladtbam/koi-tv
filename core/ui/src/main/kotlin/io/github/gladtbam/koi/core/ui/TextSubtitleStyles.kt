package io.github.gladtbam.koi.core.ui

import android.graphics.Typeface
import androidx.annotation.OptIn
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import io.github.gladtbam.koi.core.designsystem.theme.KoiColors
import io.github.gladtbam.koi.core.model.TextSubtitleColor
import io.github.gladtbam.koi.core.model.TextSubtitleEdge
import io.github.gladtbam.koi.core.model.TextSubtitleStyle

/**
 * 把文字字幕样式 [style] 用到 Media3 的 [SubtitleView] 上。播放器和设置页的预览都用它，预览里看到的就是播放时的样子。
 *
 * [typeface] 是按字幕语言选好字形的内置 Noto Sans CJK。字幕自己指定了颜色、字号的照样用字幕的。
 */
@OptIn(UnstableApi::class)
fun SubtitleView.applyTextSubtitleStyle(style: TextSubtitleStyle, colors: KoiColors, typeface: Typeface?) {
    val transparent = Color.Transparent.toArgb()
    val text = when (style.color) {
        TextSubtitleColor.WHITE -> colors.subtitleText
        TextSubtitleColor.YELLOW -> colors.subtitleTextYellow
    }
    val edgeType = when (style.edge) {
        TextSubtitleEdge.OUTLINE -> CaptionStyleCompat.EDGE_TYPE_OUTLINE
        TextSubtitleEdge.SHADOW -> CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW
        TextSubtitleEdge.BACKGROUND, TextSubtitleEdge.NONE -> CaptionStyleCompat.EDGE_TYPE_NONE
    }
    val background = if (style.edge == TextSubtitleEdge.BACKGROUND) colors.subtitleBackground.toArgb() else transparent
    setStyle(CaptionStyleCompat(text.toArgb(), background, transparent, edgeType, colors.subtitleEdge.toArgb(), typeface))
    setFractionalTextSize(style.size.fraction)
    setBottomPaddingFraction(style.margin.bottom)
}
