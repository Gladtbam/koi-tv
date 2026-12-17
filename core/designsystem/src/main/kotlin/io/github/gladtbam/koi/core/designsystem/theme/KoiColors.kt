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
    /** 播放控制栏底部的遮罩。 */
    val playerScrim: Color,
    /** 侧面板（字幕、音轨）背景。 */
    val playerPanel: Color,
    val progressTrack: Color,
    val progressBuffered: Color,
    val progressPlayed: Color,
    /** 进度条上的片头、片尾片段刻度。 */
    val segmentMarker: Color,
)

internal val DefaultKoiColors = KoiColors(
    textDisabled = KoiPalette.TextDisabled,
    success = KoiPalette.Success,
    warning = KoiPalette.Warning,
    playerScrim = Color.Black.copy(alpha = 0.65f),
    playerPanel = KoiPalette.Panel.copy(alpha = 0.92f),
    progressTrack = Color.White.copy(alpha = 0.20f),
    progressBuffered = Color.White.copy(alpha = 0.40f),
    progressPlayed = KoiPalette.Primary,
    segmentMarker = KoiPalette.Warning,
)

val LocalKoiColors = staticCompositionLocalOf { DefaultKoiColors }
