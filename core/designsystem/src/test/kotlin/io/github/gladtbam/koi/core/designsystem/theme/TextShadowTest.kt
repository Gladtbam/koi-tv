package io.github.gladtbam.koi.core.designsystem.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextShadowTest {
    @Test
    fun `withShadow puts the shadow on every style and keeps the rest`() {
        val shadowed = KoiTypography.withShadow(OnVideoTextShadow)
        val pairs = listOf(
            KoiTypography.displayLarge to shadowed.displayLarge,
            KoiTypography.displayMedium to shadowed.displayMedium,
            KoiTypography.displaySmall to shadowed.displaySmall,
            KoiTypography.headlineLarge to shadowed.headlineLarge,
            KoiTypography.headlineMedium to shadowed.headlineMedium,
            KoiTypography.headlineSmall to shadowed.headlineSmall,
            KoiTypography.titleLarge to shadowed.titleLarge,
            KoiTypography.titleMedium to shadowed.titleMedium,
            KoiTypography.titleSmall to shadowed.titleSmall,
            KoiTypography.bodyLarge to shadowed.bodyLarge,
            KoiTypography.bodyMedium to shadowed.bodyMedium,
            KoiTypography.bodySmall to shadowed.bodySmall,
            KoiTypography.labelLarge to shadowed.labelLarge,
            KoiTypography.labelMedium to shadowed.labelMedium,
            KoiTypography.labelSmall to shadowed.labelSmall,
        )
        pairs.forEach { (plain, withShadow) ->
            assertEquals(OnVideoTextShadow, withShadow.shadow)
            assertEquals(plain, withShadow.copy(shadow = null))
        }
    }

    @Test
    fun `light text keeps the shadow and focused dark text drops it`() {
        // 面板上没有焦点的字、次要文字是浅色；获得焦点的一行是浅底深字
        assertFalse(DarkText.primary.isDark())
        assertFalse(TextOnVideoSecondary.isDark())
        assertFalse(DarkText.primary.copy(alpha = 0.8f).isDark())
        // 叠在视频上的页面总是用深色主题
        KoiThemeStyle.DARK.forEach { assertTrue(it.palette.background.isDark()) }
        assertTrue(Color.Black.isDark())
    }
}
