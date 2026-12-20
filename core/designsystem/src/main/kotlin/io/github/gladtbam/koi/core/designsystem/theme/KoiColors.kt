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
    /** 播放时右侧（或左侧）的字幕、音轨、画质、章节、播放信息面板背景。比 [playerPanel] 透，少挡画面。 */
    val playerSidePanel: Color,
    /** 控制栏上没有焦点的按钮底色，半透明，少挡画面。 */
    val osdButton: Color,
    /**
     * 叠在视频画面上的次要文字：控制栏的副标题和时间，播放页侧边面板的分组标题和说明。
     * 普通的灰字（`onSurfaceVariant`）在亮画面上发淡，这里用浅一些的灰，配合 [OnVideoTextShadow]。
     */
    val playerTextSecondary: Color,
    /** 设置页和详情页从右侧弹出的选项面板背景，半透明，看得到后面的页面。 */
    val sidePanel: Color,
    /** 同一个面板在后面不压暗时（如文字字幕样式页）用的背景：后面的页面是亮的，面板要更不透明，透出来的程度才和压暗时差不多。 */
    val sidePanelUndimmed: Color,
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
    playerSidePanel = KoiPalette.Panel.copy(alpha = 0.55f),
    osdButton = KoiPalette.Panel.copy(alpha = 0.45f),
    playerTextSecondary = KoiPalette.TextOnVideoSecondary,
    sidePanel = KoiPalette.Panel.copy(alpha = 0.85f),
    sidePanelUndimmed = KoiPalette.Panel.copy(alpha = 0.93f),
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
