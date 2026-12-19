package io.github.gladtbam.koi.core.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** ColorScheme 之外、按业务语义命名的颜色。 */
@Immutable
data class KoiColors(
    val textDisabled: Color,
    val success: Color,
    val warning: Color,
    /** 视频画面以外的黑边。和界面背景不同，用纯黑，电视上才看不出边界。 */
    val videoBackground: Color,
    /** 播放控制栏底部的遮罩。 */
    val playerScrim: Color,
    /** 侧面板（字幕、音轨）背景。 */
    val playerPanel: Color,
    val progressTrack: Color,
    val progressBuffered: Color,
    val progressPlayed: Color,
    /** 进度条上的片头、片尾片段刻度。 */
    val segmentMarker: Color,
    /** SRT 等纯文字字幕：默认白字黑描边、无底框，设置里可以换成黄字、阴影或半透明底框。ASS 用字幕自己的样式。 */
    val subtitleText: Color,
    val subtitleTextYellow: Color,
    val subtitleEdge: Color,
    val subtitleBackground: Color,
)

internal val DefaultKoiColors = KoiColors(
    textDisabled = KoiPalette.TextDisabled,
    success = KoiPalette.Success,
    warning = KoiPalette.Warning,
    videoBackground = Color.Black,
    playerScrim = Color.Black.copy(alpha = 0.65f),
    playerPanel = KoiPalette.Panel.copy(alpha = 0.92f),
    progressTrack = Color.White.copy(alpha = 0.20f),
    progressBuffered = Color.White.copy(alpha = 0.40f),
    progressPlayed = KoiPalette.Primary,
    segmentMarker = KoiPalette.Warning,
    subtitleText = Color.White,
    subtitleTextYellow = Color(0xFFFFE45C),
    subtitleEdge = Color.Black,
    subtitleBackground = Color.Black.copy(alpha = 0.6f),
)

val LocalKoiColors = staticCompositionLocalOf { DefaultKoiColors }
