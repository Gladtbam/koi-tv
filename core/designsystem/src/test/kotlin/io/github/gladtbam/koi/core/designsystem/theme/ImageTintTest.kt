package io.github.gladtbam.koi.core.designsystem.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageTintTest {

    /** 一张图，每种颜色各占多少份。 */
    private fun image(vararg parts: Pair<Color, Int>): IntArray =
        parts.flatMap { (color, share) -> List(share * 40) { color.toArgb() } }.toIntArray()

    private fun hue(color: Color): Float = color.convert(ColorSpaces.Oklab).let { atan2(it.blue, it.green) }

    private fun assertHue(expected: Color, tint: ImageTint?) {
        val difference = abs(hue(expected) - checkNotNull(tint).hue)
        assertTrue("差了 $difference", minOf(difference, (2 * PI).toFloat() - difference) < 0.1f)
    }

    private val red = Color(0xFFC62828)
    private val navy = Color(0xFF1F3A7A)
    private val skin = Color(0xFFD9B79C)

    @Test
    fun `取图里最显眼的颜色，黑边和白字不算`() {
        assertHue(red, ImageTint.of(image(Color.Black to 50, red to 30, Color.White to 20)))
        assertHue(navy, ImageTint.of(image(navy to 60, Color.White to 40)))
    }

    @Test
    fun `肤色占的地方大，也不盖过鲜艳的颜色`() {
        assertHue(red, ImageTint.of(image(skin to 60, red to 20, Color.Black to 20)))
    }

    @Test
    fun `红色正好在色相的两头也认得出来`() {
        val a = Color(0xFFE0245E)
        val b = Color(0xFFE02A50)
        assertNotNull(ImageTint.of(image(a to 50, b to 50)))
        assertHue(a, ImageTint.of(image(a to 90, b to 10)))
    }

    @Test
    fun `黑白的图、只有一个小标志有颜色的图，都不取`() {
        assertNull(ImageTint.of(image(Color.Black to 50, Color.Gray to 30, Color.White to 20)))
        assertNull(ImageTint.of(image(Color.Gray to 98, red to 2)))
        assertNull(ImageTint.of(IntArray(0)))
    }

    @Test
    fun `什么颜色配到每套主题上都看得清`() {
        for (style in KoiThemeStyle.entries) {
            for (degrees in 0 until 360 step 10) {
                for (chroma in listOf(0.04f, 0.1f, 0.3f)) {
                    val palette = style.palette.tinted(ImageTint((degrees * PI / 180).toFloat(), chroma))
                    fun check(what: String, a: Color, b: Color, minimum: Float) {
                        val ratio = contrast(a, b)
                        assertTrue("$style $degrees 度 $chroma $what 对比度 $ratio 低于 $minimum", ratio >= minimum)
                    }
                    check("强调色/背景", palette.primary, palette.background, if (style.isLight) 5f else 7f)
                    check("强调色/面板", palette.primary, palette.panel, 5f)
                    check("强调色上的字", palette.onPrimary, palette.primary, 7f)
                    check("焦点上的字", palette.onFocused, palette.focused, 7f)
                    check("焦点上的强调色", palette.primaryOnFocused, palette.focused, 7f)
                    if (style.isLight) {
                        for (image in listOf(Color.Black, Color.Gray, Color.White)) {
                            val track = koiColors(palette).imageProgressTrack.compositeOver(image)
                            check("图上的进度条", palette.primary, track, 4f)
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `底色和文字不变，没有取到颜色时焦点还是反过来的颜色`() {
        val tinted = BluePalette.tinted(ImageTint(hue = 0f, chroma = 0.1f))
        assertEquals(BluePalette.background, tinted.background)
        assertEquals(BluePalette.text, tinted.text)
        assertEquals(BluePalette.text.primary, BluePalette.focused)
        assertEquals(SkyPalette.surface, SkyPalette.onFocused)
    }
}
