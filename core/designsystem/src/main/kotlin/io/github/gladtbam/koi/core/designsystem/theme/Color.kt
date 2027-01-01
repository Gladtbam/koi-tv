package io.github.gladtbam.koi.core.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/** 叠在视频画面上的次要文字，比 [DarkText] 的次要文字浅。叠在视频上的页面总是深色的。 */
internal val TextOnVideoSecondary = Color(0xFFC8CCD3)

/** 文字和表示状态的颜色，深色主题共用一组，浅色主题共用一组。 */
@Immutable
internal data class TextPalette(
    val primary: Color,
    val secondary: Color,
    val success: Color,
    val warning: Color,
    val error: Color,
)

internal val DarkText = TextPalette(
    primary = Color(0xFFE8EAED),
    secondary = Color(0xFFA8AFBA),
    success = Color(0xFF7BD8A0),
    warning = Color(0xFFF2C46D),
    error = Color(0xFFFF8A80),
)

internal val LightText = TextPalette(
    primary = Color(0xFF16181D),
    secondary = Color(0xFF474D59),
    success = Color(0xFF17663A),
    warning = Color(0xFF7A4E00),
    error = Color(0xFFA8201A),
)

/**
 * 一套主题的底色和强调色，见 [KoiThemeStyle]。
 * 页面里不要直接引用这里的颜色，用 [KoiTheme] 提供的 ColorScheme 或 [KoiColors]。
 *
 * 除了纯黑那套，深色主题的背景都不用纯黑，层级之间的亮度差故意拉大：电视和盒子的色彩范围不匹配时，暗部容易被压死。
 * 浅色主题的背景不用纯白，在电视上一大片很刺眼；面板比页面深一点。
 * 每套和 [text] 的搭配都要够清楚，测试里检查对比度。
 */
@Immutable
internal data class ThemePalette(
    val background: Color,
    val surface: Color,
    val panel: Color,
    val border: Color,
    /** 强调色：进度条、开关、单选圈、选中标记。获得焦点时整行反色，不用它。 */
    val primary: Color,
    val onPrimary: Color,
    /** 获得焦点的一行反过来以后，上面的强调色。浅色主题的强调色深，在深色的一行上看不清，要换一个浅的。 */
    val primaryOnFocused: Color = primary,
    val text: TextPalette = DarkText,
    /** 获得焦点的按钮和列表项：整个反过来，深色主题里是浅色底配深色字，浅色主题里相反。 */
    val focused: Color = text.primary,
    val onFocused: Color = if (text === LightText) surface else background,
) {
    val isLight: Boolean get() = text === LightText
}

internal val BluePalette = ThemePalette(
    background = Color(0xFF101216),
    surface = Color(0xFF1C1F26),
    panel = Color(0xFF272B34),
    border = Color(0xFF3B414D),
    primary = Color(0xFF8AB4FF),
    onPrimary = Color(0xFF0A1A33),
)

/** 珊瑚红，和图标上的红点呼应；背景略带暖色。 */
internal val KoiRedPalette = ThemePalette(
    background = Color(0xFF14100E),
    surface = Color(0xFF221C19),
    panel = Color(0xFF2E2623),
    border = Color(0xFF483D38),
    primary = Color(0xFFFF9B7A),
    onPrimary = Color(0xFF3D1206),
)

internal val MatchaPalette = ThemePalette(
    background = Color(0xFF0F1412),
    surface = Color(0xFF1A211E),
    panel = Color(0xFF252E2A),
    border = Color(0xFF3A4540),
    primary = Color(0xFFA6D49A),
    onPrimary = Color(0xFF10260E),
)

internal val LavenderPalette = ThemePalette(
    background = Color(0xFF121119),
    surface = Color(0xFF1D1B27),
    panel = Color(0xFF292634),
    border = Color(0xFF3F3A4F),
    primary = Color(0xFFC5AEFF),
    onPrimary = Color(0xFF25104A),
)

/** 纯黑背景，给 OLED 电视。页面大多画在 surface 上，它也用纯黑；面板稍亮一些，层级还分得出来。 */
internal val BlackPalette = ThemePalette(
    background = Color.Black,
    surface = Color.Black,
    panel = Color(0xFF1C1E23),
    border = Color(0xFF383C44),
    primary = Color(0xFF8AB4FF),
    onPrimary = Color(0xFF0A1A33),
)

/** 偏冷的浅灰白，和 [BluePalette] 对应。 */
internal val SkyPalette = ThemePalette(
    background = Color(0xFFE6EBF2),
    surface = Color(0xFFEFF2F7),
    panel = Color(0xFFDCE3ED),
    border = Color(0xFFA9B4C4),
    primary = Color(0xFF1A55B0),
    onPrimary = Color(0xFFFFFFFF),
    primaryOnFocused = Color(0xFF8AB4FF),
    text = LightText,
)

/** 偏暖的米白，和 [KoiRedPalette] 对应。 */
internal val CreamPalette = ThemePalette(
    background = Color(0xFFEFE6D8),
    surface = Color(0xFFF6F0E5),
    panel = Color(0xFFE9DFCE),
    border = Color(0xFFBFAF96),
    primary = Color(0xFFA5321A),
    onPrimary = Color(0xFFFFFFFF),
    primaryOnFocused = Color(0xFFFF8F78),
    text = LightText,
)

/** 很淡的青绿，和 [MatchaPalette] 对应。 */
internal val MintPalette = ThemePalette(
    background = Color(0xFFDEEAE4),
    surface = Color(0xFFE9F3EE),
    panel = Color(0xFFD3E3DB),
    border = Color(0xFF9FB9AD),
    primary = Color(0xFF17603F),
    onPrimary = Color(0xFFFFFFFF),
    primaryOnFocused = Color(0xFF7FD6B0),
    text = LightText,
)

/** 很淡的粉，和 [LavenderPalette] 对应。 */
internal val SakuraPalette = ThemePalette(
    background = Color(0xFFF0E1E6),
    surface = Color(0xFFF7ECF0),
    panel = Color(0xFFEBD8DF),
    border = Color(0xFFC7A6B2),
    primary = Color(0xFF9C2450),
    onPrimary = Color(0xFFFFFFFF),
    primaryOnFocused = Color(0xFFF5A3BE),
    text = LightText,
)
