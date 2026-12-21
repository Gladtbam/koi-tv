package io.github.gladtbam.koi.core.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * 各套主题共用的颜色：文字和表示状态的颜色。只有深色主题。
 * 页面里不要直接引用这里的颜色，用 [KoiTheme] 提供的 ColorScheme 或 [KoiColors]。
 */
internal object KoiPalette {
    val TextPrimary = Color(0xFFE8EAED)
    val TextSecondary = Color(0xFFA8AFBA)
    val TextDisabled = Color(0xFF6E7581)
    /** 叠在视频画面上的次要文字，比 [TextSecondary] 浅。 */
    val TextOnVideoSecondary = Color(0xFFC8CCD3)

    val Success = Color(0xFF7BD8A0)
    val Warning = Color(0xFFF2C46D)
    val Error = Color(0xFFFF8A80)
}

/**
 * 一套主题的底色和强调色，见 [KoiThemeStyle]。
 *
 * 除了纯黑那套，背景都不用纯黑，层级之间的亮度差故意拉大：电视和盒子的色彩范围不匹配时，暗部容易被压死。
 * 每套和 [KoiPalette] 的文字搭配都要够清楚，测试里检查对比度。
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
)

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
