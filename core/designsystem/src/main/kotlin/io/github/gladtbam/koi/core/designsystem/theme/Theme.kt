package io.github.gladtbam.koi.core.designsystem.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.compositeOver
import androidx.tv.material3.ColorScheme
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme
import androidx.tv.material3.lightColorScheme

/**
 * 设置里可选的几套主题。[storedValue] 是存下来的名字，导出的设置文件里也用它，不能改。
 *
 * 前面几套是深色的，后面几套是浅色的，见 [isLight]。
 */
enum class KoiThemeStyle(val storedValue: String, internal val palette: ThemePalette) {
    BLUE("blue", BluePalette),
    KOI_RED("koi-red", KoiRedPalette),
    MATCHA("matcha", MatchaPalette),
    LAVENDER("lavender", LavenderPalette),

    /** 纯黑背景，适合 OLED 电视。 */
    BLACK("black", BlackPalette),

    SKY("sky", SkyPalette),
    CREAM("cream", CreamPalette),
    MINT("mint", MintPalette),
    SAKURA("sakura", SakuraPalette),
    ;

    val isLight: Boolean get() = palette.isLight

    /** 色调相近的另一种：深色主题对应的浅色主题，浅色的对应深色的。没单独选过时用它。 */
    internal val counterpart: KoiThemeStyle
        get() = when (this) {
            BLUE, BLACK -> SKY
            KOI_RED -> CREAM
            MATCHA -> MINT
            LAVENDER -> SAKURA
            SKY -> BLUE
            CREAM -> KOI_RED
            MINT -> MATCHA
            SAKURA -> LAVENDER
        }

    companion object {
        /** 夜间用的几套。 */
        val DARK: List<KoiThemeStyle> = entries.filterNot { it.isLight }

        /** 白天用的几套。 */
        val LIGHT: List<KoiThemeStyle> = entries.filter { it.isLight }

        /** 没存过或者认不出的值都用默认的蓝色。 */
        internal fun fromStored(value: String?): KoiThemeStyle = entries.firstOrNull { it.storedValue == value } ?: BLUE
    }
}

internal fun colorScheme(palette: ThemePalette): ColorScheme =
    if (palette.isLight) lightScheme(palette) else darkScheme(palette)

private fun darkScheme(palette: ThemePalette): ColorScheme = darkColorScheme(
    primary = palette.primary,
    onPrimary = palette.onPrimary,
    inversePrimary = palette.primaryOnFocused,
    background = palette.background,
    onBackground = palette.text.primary,
    surface = palette.surface,
    onSurface = palette.text.primary,
    surfaceVariant = palette.panel,
    onSurfaceVariant = palette.text.secondary,
    // 按钮、列表项获得焦点时整体反色：浅色底配深色字
    inverseSurface = palette.text.primary,
    inverseOnSurface = palette.background,
    error = palette.text.error,
    onError = palette.background,
    border = palette.border,
    borderVariant = palette.panel,
)

private fun lightScheme(palette: ThemePalette): ColorScheme = lightColorScheme(
    primary = palette.primary,
    onPrimary = palette.onPrimary,
    inversePrimary = palette.primaryOnFocused,
    // 选中的导航项、标签：强调色淡淡地染在面板上
    secondaryContainer = palette.primary.copy(alpha = 0.18f).compositeOver(palette.panel),
    onSecondaryContainer = palette.text.primary,
    background = palette.background,
    onBackground = palette.text.primary,
    surface = palette.surface,
    onSurface = palette.text.primary,
    surfaceVariant = palette.panel,
    onSurfaceVariant = palette.text.secondary,
    // 获得焦点时反过来：深色底配浅色字
    inverseSurface = palette.text.primary,
    inverseOnSurface = palette.surface,
    error = palette.text.error,
    onError = palette.surface,
    border = palette.border,
    borderVariant = palette.panel,
)

/**
 * [style] 不填是默认的蓝色，预览用；应用里的页面用 [savedKoiThemeStyle]，叠在视频上的用 [savedPlayerThemeStyle]。
 *
 * 换主题时重新建一层 MaterialTheme：TV Material 把开关、单选圈的默认颜色缓存在第一次的配色上，
 * 只换配色的话它们还是旧的颜色。页面内容用 movableContentOf 挪到新的一层里，返回栈、滚动位置和焦点都保留。
 */
@Composable
fun KoiTheme(style: KoiThemeStyle = KoiThemeStyle.BLUE, content: @Composable () -> Unit) {
    val colorScheme = remember(style) { colorScheme(style.palette) }
    val colors = remember(style) { koiColors(style.palette) }
    val currentContent by rememberUpdatedState(content)
    val movableContent = remember { movableContentOf { currentContent() } }
    CompositionLocalProvider(LocalKoiColors provides colors, LocalKoiThemeStyle provides style) {
        key(style) {
            MaterialTheme(
                colorScheme = colorScheme,
                typography = KoiTypography,
                content = movableContent,
            )
        }
    }
}

private val LocalKoiThemeStyle = staticCompositionLocalOf { KoiThemeStyle.BLUE }

/** 访问当前的主题和业务语义颜色：`KoiTheme.colors.playerScrim`。 */
object KoiTheme {
    val colors: KoiColors
        @Composable
        @ReadOnlyComposable
        get() = LocalKoiColors.current

    /** 正在用的是哪一套。换主题时页面会重新挂上去，焦点会丢，要放回去的地方看它变没变。 */
    val style: KoiThemeStyle
        @Composable
        @ReadOnlyComposable
        get() = LocalKoiThemeStyle.current
}
