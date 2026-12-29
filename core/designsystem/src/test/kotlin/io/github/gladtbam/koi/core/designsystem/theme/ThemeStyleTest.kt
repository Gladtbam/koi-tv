package io.github.gladtbam.koi.core.designsystem.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeStyleTest {

    /** WCAG 的对比度，1 到 21。 */
    private fun contrast(a: Color, b: Color): Float {
        val (light, dark) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (light + 0.05f) / (dark + 0.05f)
    }

    private fun assertContrast(style: KoiThemeStyle, what: String, a: Color, b: Color, minimum: Float) {
        val ratio = contrast(a, b)
        assertTrue("$style $what 对比度 $ratio 低于 $minimum", ratio >= minimum)
    }

    @Test
    fun `每套主题的文字和强调色在电视上都看得清`() {
        KoiThemeStyle.entries.forEach { style ->
            val palette = style.palette
            val text = palette.text
            assertContrast(style, "正文/背景", text.primary, palette.background, 12f)
            // 获得焦点时反色
            val scheme = colorScheme(palette)
            assertContrast(style, "焦点", scheme.inverseOnSurface, scheme.inverseSurface, 12f)
            assertContrast(style, "次要文字/面板", text.secondary, palette.panel, 5f)
            assertContrast(style, "强调色/背景", palette.primary, palette.background, if (style.isLight) 5f else 7f)
            assertContrast(style, "强调色/面板", palette.primary, palette.panel, 5f)
            assertContrast(style, "强调色上的字", palette.onPrimary, palette.primary, if (style.isLight) 6f else 7f)
            if (style.isLight) assertContrast(style, "焦点上的强调色", scheme.inversePrimary, scheme.inverseSurface, 7f)
            assertContrast(style, "选中的一项", scheme.onSecondaryContainer, scheme.secondaryContainer, 7f)
            listOf(text.success, text.warning, text.error).forEach {
                assertContrast(style, "状态/面板", it, palette.panel, 5f)
            }
            // 层级之间要分得出来：深色主题的面板比表面亮，表面不比背景暗（纯黑那套两个都是纯黑）；浅色主题的面板比背景暗
            if (style.isLight) {
                assertTrue("$style 层级", palette.panel.luminance() < palette.background.luminance())
            } else {
                assertTrue("$style 层级", palette.panel.luminance() > palette.surface.luminance())
            }
            assertTrue("$style 层级", palette.surface.luminance() >= palette.background.luminance())
        }
    }

    @Test
    fun `海报上的进度条在深色和浅色的图上都看得出看到哪里`() {
        KoiThemeStyle.LIGHT.forEach { style ->
            listOf(Color.Black, Color.Gray, Color.White).forEach { image ->
                val track = koiColors(style.palette).imageProgressTrack.compositeOver(image)
                assertContrast(style, "进度条", style.palette.primary, track, 4f)
            }
        }
    }

    @Test
    fun `浅色主题不用纯白的背景`() {
        KoiThemeStyle.LIGHT.forEach { assertTrue("$it", it.palette.surface.luminance() < 0.93f) }
        assertEquals(KoiThemeStyle.entries, KoiThemeStyle.DARK + KoiThemeStyle.LIGHT)
    }

    @Test
    fun `存下的值读回来是同一套，认不出的用默认的蓝色`() {
        KoiThemeStyle.entries.forEach { assertEquals(it, KoiThemeStyle.fromStored(it.storedValue)) }
        assertEquals(KoiThemeStyle.BLUE, KoiThemeStyle.fromStored(null))
        assertEquals(KoiThemeStyle.BLUE, KoiThemeStyle.fromStored("sunset"))
    }

    @Test
    fun `进度条和播放页面板跟着主题换色`() {
        val red = koiColors(KoiRedPalette)
        assertEquals(KoiRedPalette.primary, red.progressPlayed)
        assertEquals(KoiRedPalette.panel.copy(alpha = 0.55f), red.playerSidePanel)
        // 视频黑边和字幕不跟着主题变
        assertEquals(DefaultKoiColors.videoBackground, red.videoBackground)
        assertEquals(DefaultKoiColors.subtitleText, red.subtitleText)
    }
}
