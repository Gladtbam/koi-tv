package io.github.gladtbam.koi.core.designsystem.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KoiThemeSettingsTest {

    @Test
    fun `按时间时白天用浅色的，其余时间用深色的`() {
        val settings = KoiThemeSettings(mode = KoiThemeMode.BY_TIME, fixed = KoiThemeStyle.MATCHA)
        assertEquals(KoiThemeStyle.MATCHA, settings.style(hour = 6, systemDark = false))
        assertEquals(KoiThemeStyle.MINT, settings.style(hour = 7, systemDark = true))
        assertEquals(KoiThemeStyle.MINT, settings.style(hour = 18, systemDark = true))
        assertEquals(KoiThemeStyle.MATCHA, settings.style(hour = 19, systemDark = false))
        assertEquals(KoiThemeStyle.MATCHA, settings.copy(dayStartHour = 9).style(hour = 8, systemDark = false))
    }

    @Test
    fun `跟随系统时按系统的深色模式，固定时都不管`() {
        val settings = KoiThemeSettings(mode = KoiThemeMode.SYSTEM, lightChoice = KoiThemeStyle.SAKURA)
        assertEquals(KoiThemeStyle.BLUE, settings.style(hour = 12, systemDark = true))
        assertEquals(KoiThemeStyle.SAKURA, settings.style(hour = 0, systemDark = false))
        assertEquals(KoiThemeStyle.BLUE, settings.copy(mode = KoiThemeMode.FIXED).style(hour = 12, systemDark = false))
    }

    @Test
    fun `叠在视频上的总是深色主题`() {
        KoiThemeMode.entries.forEach { mode ->
            KoiThemeStyle.entries.forEach { fixed ->
                assertTrue(!KoiThemeSettings(mode, fixed, lightChoice = KoiThemeStyle.CREAM).playerStyle.isLight)
            }
        }
        // 固定用深色主题时就是这一套，不管以前给夜间选过哪套
        val fixed = KoiThemeSettings(fixed = KoiThemeStyle.LAVENDER, darkChoice = KoiThemeStyle.BLACK)
        assertEquals(KoiThemeStyle.LAVENDER, fixed.playerStyle)
        assertEquals(KoiThemeStyle.BLACK, fixed.copy(fixed = KoiThemeStyle.MINT).playerStyle)
        assertEquals(KoiThemeStyle.BLACK, fixed.copy(mode = KoiThemeMode.BY_TIME).playerStyle)
    }

    @Test
    fun `没单独选过时，浅色和深色的色调相近`() {
        KoiThemeStyle.entries.forEach { style ->
            assertTrue(style.isLight != style.counterpart.isLight)
            val settings = KoiThemeSettings(fixed = style)
            assertTrue(style == settings.light || style == settings.dark)
        }
    }

    @Test
    fun `不合适的值换回原来的`() {
        val good = KoiThemeSettings(lightChoice = KoiThemeStyle.MINT, dayStartHour = 8)
        val bad =
            good.copy(
                lightChoice = KoiThemeStyle.BLACK,
                darkChoice = KoiThemeStyle.SKY,
                dayStartHour = 99,
                dayEndHour = 20,
            )
        assertEquals(good.copy(dayEndHour = 20), bad.coerced(good))
        assertEquals(good.copy(lightChoice = null), good.copy(lightChoice = null).coerced(good))
    }
}
