package io.github.gladtbam.koi.core.ui

import android.graphics.Typeface
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import io.github.gladtbam.koi.core.designsystem.theme.KoiColors
import io.github.gladtbam.koi.core.fonts.BundledFonts
import io.github.gladtbam.koi.core.fonts.CjkVariant
import io.github.gladtbam.koi.core.fonts.SubtitleTypefaces
import io.github.gladtbam.koi.core.model.TextSubtitleColor
import io.github.gladtbam.koi.core.model.TextSubtitleEdge
import io.github.gladtbam.koi.core.model.TextSubtitleStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 把文字字幕样式 [style] 用到 Media3 的 [SubtitleView] 上。播放器和设置页的预览都用它，预览里看到的就是播放时的样子。
 *
 * [typeface] 见 [rememberSubtitleTypeface]。字幕自己指定了颜色、字号的照样用字幕的。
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
    setStyle(
        CaptionStyleCompat(text.toArgb(), background, transparent, edgeType, colors.subtitleEdge.toArgb(), typeface),
    )
    setFractionalTextSize(style.size.fraction)
    setBottomPaddingFraction(style.margin.bottom)
}

/**
 * 文字字幕的字体：[style] 里选的字体和粗细，没选时是内置的 Noto Sans CJK，按字幕语言用 [variant] 的字形。
 * 选了的要读文件，读好之前先用原来的。
 */
@Composable
fun rememberSubtitleTypeface(style: TextSubtitleStyle, variant: CjkVariant): Typeface {
    val context = LocalContext.current
    val bundled = remember(variant) { BundledFonts.notoSansCjk(context, variant) }
    var loaded by remember { mutableStateOf<Typeface?>(null) }
    val plain = style.font == null && !style.bold
    LaunchedEffect(style.font, style.bold, variant) {
        loaded = if (plain) {
            null
        } else {
            withContext(Dispatchers.IO) { SubtitleTypefaces.load(context, style.font, style.bold, variant) }
        }
    }
    return if (plain) bundled else loaded ?: bundled
}
