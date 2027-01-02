package io.github.gladtbam.koi.feature.settings.search

import io.github.gladtbam.koi.core.data.LanguagePreference
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.designsystem.theme.KoiThemeMode
import io.github.gladtbam.koi.feature.settings.SettingsCategory
import io.github.gladtbam.koi.feature.settings.SettingsDestination
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingEntriesTest {
    private val sources = File("src/main/kotlin/io/github/gladtbam/koi/feature/settings")

    /** 各个分类页的源文件里写着的那些行。 */
    private fun rowsIn(vararg files: String): Set<String> = files.flatMap { name ->
        val text = File(sources, name).readText()
        ROW.findAll(text).map { it.groupValues[1] } + DESTINATION_ROW.findAll(text).map { it.groupValues[1] }
    }.toSet()

    @Test
    fun `分类页上的每一行都搜得到，搜到的行页面上也都有`() {
        val pages = mapOf(
            SettingsCategory.ACCOUNTS to rowsIn("category/AccountSettingsPage.kt", "category/AccountRows.kt"),
            SettingsCategory.INTERFACE to rowsIn("category/InterfaceSettingsPage.kt", "category/ThemeRows.kt"),
            SettingsCategory.PLAYBACK to rowsIn(
                "category/PlaybackSettingsPage.kt",
                "category/OnScreenRows.kt",
                "category/NightRows.kt",
            ),
            SettingsCategory.AUDIO to rowsIn("category/AudioSettingsPage.kt"),
            SettingsCategory.SUBTITLES to rowsIn("category/SubtitleSettingsPage.kt"),
            SettingsCategory.REMOTE to rowsIn("category/RemoteSettingsPage.kt"),
            SettingsCategory.ABOUT to rowsIn("category/AboutSettingsPage.kt", "update/UpdateSettings.kt"),
        )
        assertEquals(SettingsCategory.entries.toSet(), pages.keys)
        // 页面上照焦点 key 找标题和说明，别的分类里也不能有一样的
        assertEquals("有重复的", emptySet<String>(), SETTING_ENTRIES.groupBy { it.row }.filterValues { it.size > 1 }.keys)
        pages.forEach { (category, rows) ->
            assertTrue("$category 一行也没认出来", rows.size >= 5)
            val searchable = SETTING_ENTRIES.filter { it.category == category }.map { it.row }
            assertEquals(
                "$category：新加的设置要写进 SettingEntries.kt",
                rows - NOT_SEARCHABLE,
                searchable.toSet() - linkedPages(category),
            )
        }
    }

    /** “关于”里的几个链接是照着列表生成的，源文件里找不到。 */
    private fun linkedPages(category: SettingsCategory): Set<String> = if (category == SettingsCategory.ABOUT) {
        SettingsDestination.entries.map { it.name }.toSet() - SettingsDestination.DOWNLOAD_MIRROR.name
    } else {
        emptySet()
    }

    @Test
    fun `现在没有的那一行改到决定它的那一行，都没有时搜不到`() {
        fun row(name: String, shown: SettingsShown) = SETTING_ENTRIES.single { it.row == name }.rowIn(shown)
        val fixed = SettingsShown(themeMode = KoiThemeMode.FIXED)
        val byTime = SettingsShown(themeMode = KoiThemeMode.BY_TIME)
        assertEquals("theme", row("theme", fixed))
        assertEquals("themeMode", row("theme", byTime))
        assertEquals("themeMode", row("lightTheme", fixed))
        assertEquals("dayStart", row("dayStart", byTime))
        assertEquals("themeMode", row("dayStart", SettingsShown(themeMode = KoiThemeMode.SYSTEM)))

        fun subtitle(language: String?) =
            SettingsShown(PlaybackSettings(languages = LanguagePreference(subtitle = language)))
        assertEquals("subtitleLanguage", row("hideOtherSubtitles", subtitle(null)))
        assertEquals("hideOtherSubtitles", row("hideOtherSubtitles", subtitle("zh")))
        assertEquals("understoodLanguages", row("understoodLanguages", subtitle(null)))
        assertEquals("subtitleLanguage", row("understoodLanguages", subtitle(LanguagePreference.SUBTITLES_OFF)))

        // 插着 U 盘才有“缓冲位置”；没插时搜到了，打开的那一行也和它没关系
        val buffering = PlaybackSettings(bufferToStorage = true)
        assertEquals("bufferVolume", row("bufferVolume", SettingsShown(buffering, bufferPlaces = true)))
        assertEquals("bufferToStorage", row("bufferVolume", SettingsShown(bufferPlaces = true)))
        assertNull(row("bufferVolume", SettingsShown(buffering)))

        assertNull(row("quickConnect", fixed))
        assertEquals("quickConnect", row("quickConnect", SettingsShown(quickConnect = true)))
    }

    private companion object {
        val ROW =
            Regex("""(?:settingRow|switchRow|linkRow|restorableFocus)\(\s*focusMemory,\s*(?:key = )?"([A-Za-z]+)"""")
        val DESTINATION_ROW =
            Regex("""(?:settingRow|switchRow|linkRow)\(\s*focusMemory,\s*SettingsDestination\.([A-Z_]+)\.name""")

        /** 已经同步过才有的清理操作，跟在“同步设置”下面。 */
        val NOT_SEARCHABLE = setOf("clearSyncedSettings")
    }
}
