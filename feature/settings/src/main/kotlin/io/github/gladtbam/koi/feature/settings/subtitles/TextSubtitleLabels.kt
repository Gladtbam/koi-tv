package io.github.gladtbam.koi.feature.settings.subtitles

import androidx.compose.runtime.getValue
import io.github.gladtbam.koi.core.model.TextSubtitleColor
import io.github.gladtbam.koi.core.model.TextSubtitleEdge
import io.github.gladtbam.koi.core.model.TextSubtitleMargin
import io.github.gladtbam.koi.core.model.TextSubtitleSize
import io.github.gladtbam.koi.feature.settings.R

internal fun sizeLabel(size: TextSubtitleSize): Int = when (size) {
    TextSubtitleSize.SMALL -> R.string.text_subtitle_size_small
    TextSubtitleSize.STANDARD -> R.string.text_subtitle_size_standard
    TextSubtitleSize.LARGE -> R.string.text_subtitle_size_large
    TextSubtitleSize.EXTRA_LARGE -> R.string.text_subtitle_size_extra_large
}

internal fun marginLabel(margin: TextSubtitleMargin): Int = when (margin) {
    TextSubtitleMargin.LOW -> R.string.text_subtitle_margin_low
    TextSubtitleMargin.STANDARD -> R.string.text_subtitle_margin_standard
    TextSubtitleMargin.HIGH -> R.string.text_subtitle_margin_high
}

internal fun edgeLabel(edge: TextSubtitleEdge): Int = when (edge) {
    TextSubtitleEdge.OUTLINE -> R.string.text_subtitle_edge_outline
    TextSubtitleEdge.SHADOW -> R.string.text_subtitle_edge_shadow
    TextSubtitleEdge.BACKGROUND -> R.string.text_subtitle_edge_background
    TextSubtitleEdge.NONE -> R.string.text_subtitle_edge_none
}

internal fun colorLabel(color: TextSubtitleColor): Int = when (color) {
    TextSubtitleColor.WHITE -> R.string.text_subtitle_color_white
    TextSubtitleColor.YELLOW -> R.string.text_subtitle_color_yellow
}
