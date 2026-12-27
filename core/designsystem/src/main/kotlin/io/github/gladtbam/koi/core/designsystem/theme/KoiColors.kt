package io.github.gladtbam.koi.core.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** ColorScheme 之外、按业务语义命名的颜色。 */
@Immutable
data class KoiColors(
    /** 视频画面以外的黑边。和界面背景不同，用纯黑，电视上才看不出边界。 */
    val videoBackground: Color,
    /** 播放控制栏底部的遮罩。 */
    val playerScrim: Color,
    /** 暂停一会儿后显示片名和简介时，把整个画面压暗。 */
    val pauseScrim: Color,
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
    /** 海报和缩略图上的进度条的底：浅色主题的强调色深，直接放在图上看不出来，要垫一条浅色的。 */
    val imageProgressTrack: Color,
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

/** 浅色主题里面板要更不透明：后面是压暗了的页面，透出来会把浅色弄脏。叠在视频上的几种只在深色主题里用。 */
internal fun koiColors(palette: ThemePalette) = KoiColors(
    videoBackground = Color.Black,
    playerScrim = Color.Black.copy(alpha = 0.65f),
    pauseScrim = Color.Black.copy(alpha = 0.7f),
    playerPanel = palette.panel.copy(alpha = 0.92f),
    playerSidePanel = palette.panel.copy(alpha = 0.55f),
    osdButton = palette.panel.copy(alpha = 0.45f),
    playerTextSecondary = TextOnVideoSecondary,
    sidePanel = palette.panel.copy(alpha = if (palette.isLight) 0.96f else 0.85f),
    sidePanelUndimmed = palette.panel.copy(alpha = if (palette.isLight) 0.96f else 0.93f),
    progressTrack = if (palette.isLight) Color.Black.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.20f),
    imageProgressTrack = if (palette.isLight) palette.surface.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.20f),
    progressBuffered = Color.White.copy(alpha = 0.40f),
    progressPlayed = palette.primary,
    segmentMarker = DarkText.warning,
    subtitleText = Color.White,
    subtitleTextYellow = Color(0xFFFFE45C),
    subtitleEdge = Color.Black,
    subtitleBackground = Color.Black.copy(alpha = 0.6f),
)

internal val DefaultKoiColors = koiColors(BluePalette)

val LocalKoiColors = staticCompositionLocalOf { DefaultKoiColors }
