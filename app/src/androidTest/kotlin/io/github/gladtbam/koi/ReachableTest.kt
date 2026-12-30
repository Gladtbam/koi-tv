package io.github.gladtbam.koi

import androidx.compose.runtime.Composable
import io.github.gladtbam.koi.core.data.AppLanguage
import io.github.gladtbam.koi.feature.settings.SettingsCategory
import io.github.gladtbam.koi.feature.settings.SettingsCategoryScreen
import org.junit.Assert.assertEquals
import org.junit.Test

/** 每一页上能按的控件，用遥控器都要走得到：只按上下键，每一行都会停下来。 */
class ReachableTest {

    private val koi = KoiUnderTest()

    @Test
    fun 每一页从上往下走不会跳过哪一行() {
        koi.open(AppLanguage.SIMPLIFIED_CHINESE)
        val categories = SettingsCategory.entries.map { category ->
            val page: @Composable () -> Unit = { SettingsCategoryScreen(category, row = null, onOpen = {}) }
            category.name to page
        }
        val skipped = sortedSetOf<String>()
        for ((name, page) in PAGES + categories) {
            koi.show(page)
            koi.viewer.pause()
            skipped += koi.viewer.skippedGoingDown().map { "$name：$it" }
        }
        assertEquals("用上下键走不到的", emptySet<String>(), skipped)
    }
}
