package io.github.gladtbam.koi.core.designsystem.theme

import androidx.compose.ui.graphics.Color

/**
 * 原始色板。只有深色主题。
 *
 * 不用纯黑，层级之间的亮度差故意拉大：电视和盒子的色彩范围不匹配时，暗部容易被压死。
 * 页面里不要直接引用这里的颜色，用 [KoiTheme] 提供的 ColorScheme 或 [KoiColors]。
 */
internal object KoiPalette {
    val Background = Color(0xFF101216)
    val Surface = Color(0xFF1C1F26)
    val Panel = Color(0xFF272B34)
    val Border = Color(0xFF3B414D)

    val TextPrimary = Color(0xFFE8EAED)
    val TextSecondary = Color(0xFFA8AFBA)
    val TextDisabled = Color(0xFF6E7581)
    /** 叠在视频画面上的次要文字，比 [TextSecondary] 浅。 */
    val TextOnVideoSecondary = Color(0xFFC8CCD3)

    val Primary = Color(0xFF8AB4FF)
    val OnPrimary = Color(0xFF0A1A33)

    val Success = Color(0xFF7BD8A0)
    val Warning = Color(0xFFF2C46D)
    val Error = Color(0xFFFF8A80)
}
