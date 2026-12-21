package io.github.gladtbam.koi.core.designsystem.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme

private val KoiColorScheme = darkColorScheme(
    primary = KoiPalette.Primary,
    onPrimary = KoiPalette.OnPrimary,
    background = KoiPalette.Background,
    onBackground = KoiPalette.TextPrimary,
    surface = KoiPalette.Surface,
    onSurface = KoiPalette.TextPrimary,
    surfaceVariant = KoiPalette.Panel,
    onSurfaceVariant = KoiPalette.TextSecondary,
    // 按钮、列表项获得焦点时整体反色：浅色底配深色字
    inverseSurface = KoiPalette.TextPrimary,
    inverseOnSurface = KoiPalette.Background,
    error = KoiPalette.Error,
    onError = KoiPalette.Background,
    border = KoiPalette.Border,
    borderVariant = KoiPalette.Panel,
)

@Composable
fun KoiTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalKoiColors provides DefaultKoiColors) {
        MaterialTheme(
            colorScheme = KoiColorScheme,
            typography = KoiTypography,
            content = content,
        )
    }
}

/** 访问业务语义颜色：`KoiTheme.colors.playerScrim`。 */
object KoiTheme {
    val colors: KoiColors
        @Composable
        @ReadOnlyComposable
        get() = LocalKoiColors.current
}
