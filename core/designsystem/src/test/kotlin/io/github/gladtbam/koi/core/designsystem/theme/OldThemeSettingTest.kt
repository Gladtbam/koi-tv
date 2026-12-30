package io.github.gladtbam.koi.core.designsystem.theme

import io.github.gladtbam.koi.core.testing.PreferencesContext
import org.junit.Assert.assertEquals
import org.junit.Test

/** 从旧的正式版更新上来，选过的主题不能丢。存着的名字不能跟着代码改。 */
class OldThemeSettingTest {

    @Test
    fun `旧版本存的主题设置现在读得出来`() {
        val v0310 = mutableMapOf<String, Any>(
            "style" to "matcha",
            "mode" to "time",
            "light" to "sakura",
            "dark" to "black",
            "day_start" to 9,
            "day_end" to 21,
        )
        val expected = KoiThemeSettings(
            mode = KoiThemeMode.BY_TIME,
            fixed = KoiThemeStyle.MATCHA,
            lightChoice = KoiThemeStyle.SAKURA,
            darkChoice = KoiThemeStyle.BLACK,
            dayStartHour = 9,
            dayEndHour = 21,
        )
        // 读到的值留在内存里，整个进程只读一次，所以只能有这一个测试读它
        assertEquals(expected, KoiThemeSetting.get(PreferencesContext(mutableMapOf("koi_theme" to v0310))))
    }

    @Test
    fun `旧版本能选的主题和切换方式现在都认得`() {
        val styles = listOf("blue", "koi-red", "matcha", "lavender", "black", "sky", "cream", "mint", "sakura")
        assertEquals(emptyList<String>(), styles - KoiThemeStyle.entries.map { it.storedValue }.toSet())
        val modes = listOf("fixed", "time", "system")
        assertEquals(emptyList<String>(), modes - KoiThemeMode.entries.map { it.storedValue }.toSet())
    }
}
