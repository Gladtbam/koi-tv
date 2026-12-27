package io.github.gladtbam.koi.feature.settings.transfer

import io.github.gladtbam.koi.core.designsystem.theme.KoiThemeMode
import io.github.gladtbam.koi.core.designsystem.theme.KoiThemeSettings
import io.github.gladtbam.koi.core.designsystem.theme.KoiThemeStyle
import io.github.gladtbam.koi.core.model.ThemeSwitching
import org.junit.Assert.assertEquals
import org.junit.Test

class ThemeSwitchingTest {

    /** 不一致的话，刚升级、没改过主题的电视会把别的电视上改过的盖掉。 */
    @Test
    fun `没改过时和同步用的默认值一样`() {
        assertEquals(ThemeSwitching(), KoiThemeSettings().switching())
        assertEquals(ThemeSwitching(), KoiThemeSettings(fixed = KoiThemeStyle.SAKURA).switching())
    }

    @Test
    fun `换到另一台电视上都一样，认不出的不变`() {
        val settings = KoiThemeSettings(
            mode = KoiThemeMode.BY_TIME,
            lightChoice = KoiThemeStyle.CREAM,
            darkChoice = KoiThemeStyle.BLACK,
            dayStartHour = 6,
            dayEndHour = 21,
        )
        assertEquals(settings, KoiThemeSettings().with(settings.switching()))
        assertEquals(
            settings.copy(lightChoice = null),
            settings.with(settings.switching().copy(mode = "moon", light = "", dark = "rainbow")),
        )
    }
}
