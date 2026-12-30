package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.data.certificates.PreferencesPinStore
import io.github.gladtbam.koi.core.data.update.SharedUpdatePrefs
import io.github.gladtbam.koi.core.model.PosterSize
import io.github.gladtbam.koi.core.model.TitleDisplay
import io.github.gladtbam.koi.core.model.UiScale
import io.github.gladtbam.koi.core.testing.PreferencesContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 从旧的正式版更新上来，存在 SharedPreferences 里的几项设置也不能丢。[STORED] 是 v0.31.0 写出来的，不能跟着代码改；
 * 主题在 core:designsystem 里测。其余数据见 [OldFormatsTest]。
 */
class OldPreferencesTest {

    @Test
    fun `旧版本存的界面设置现在都读得出来`() {
        val context = PreferencesContext(stored())
        assertEquals(AppLanguage.TRADITIONAL_CHINESE, AppLanguageSetting.get(context))
        assertEquals(PosterSize.LARGE, PreferencesPosterSizeSetting(context).size.value)
        assertEquals(TitleDisplay.BOTH, PreferencesTitleDisplaySetting(context).display.value)
        assertEquals(UiScale.EXTRA_LARGE, PreferencesUiScaleSetting(context).scale.value)
        assertTrue(PlayerKeyHelp(context).seen)
    }

    @Test
    fun `旧版本存的更新设置和信任的证书现在都读得出来`() {
        val context = PreferencesContext(stored())
        val update = SharedUpdatePrefs(context)
        assertEquals(false, update.autoCheck)
        assertEquals(true, update.testChannel)
        assertEquals(1_798_000_000_000, update.lastCheckAt)
        assertEquals("release:0.31.0", update.skipped)
        assertEquals("https://gh.example.com", DownloadMirror(context).address.value)
        val pins = PreferencesPinStore(context)
        assertEquals(setOf("nas.example:8920"), pins.endpoints())
        assertEquals("ab12", pins.get("nas.example:8920"))
    }

    private fun stored(): MutableMap<String, MutableMap<String, Any>> =
        STORED.mapValues { it.value.toMutableMap() }.toMutableMap()

    private companion object {
        val STORED: Map<String, Map<String, Any>> = mapOf(
            "koi_app_language" to mapOf("language" to "zh-TW"),
            "koi_appearance" to mapOf("poster_size" to "LARGE", "title_display" to "BOTH", "ui_scale" to "EXTRA_LARGE"),
            "koi_key_help" to mapOf("seen" to true),
            "koi_update" to mapOf(
                "auto_check" to false,
                "test_channel" to true,
                "last_check_at" to 1_798_000_000_000,
                "skipped" to "release:0.31.0",
            ),
            "koi_mirror" to mapOf("address" to "https://gh.example.com"),
            "koi_certificates" to mapOf("nas.example:8920" to "ab12"),
        )
    }
}
