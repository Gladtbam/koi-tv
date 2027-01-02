package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.data.boot.StartOnBoot
import io.github.gladtbam.koi.core.data.boot.StartOnBootPlatform
import io.github.gladtbam.koi.core.fonts.SubstituteRules
import io.github.gladtbam.koi.core.model.PosterSize
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.ThemeSwitching
import io.github.gladtbam.koi.core.model.TitleDisplay
import io.github.gladtbam.koi.core.model.UiScale
import io.github.gladtbam.koi.core.testing.FakePlaybackSettingsRepository
import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import io.github.gladtbam.koi.core.testing.unused
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsResetTest {
    private val changed = CHANGED_PLAYBACK_SETTINGS
    private val json = Json { encodeDefaults = true }

    private fun fields(settings: PlaybackSettings) =
        json.encodeToJsonElement(PlaybackSettings.serializer(), settings).jsonObject

    @Test
    fun `每一项播放设置都定了属于哪一组`() {
        assertEquals(
            SettingsGroup.entries.toSet(),
            SettingScope.OF_PLAYBACK_SETTINGS.values.mapNotNull { it.resetGroup }.toSet(),
        )
    }

    @Test
    fun `只恢复选了的那一组，别的不动`() {
        val defaults = fields(PlaybackSettings())
        for (group in SettingsGroup.entries) {
            for ((name, value) in fields(changed.reset(setOf(group)))) {
                if (name == "languages") continue
                val expected = if (SettingScope.OF_PLAYBACK_SETTINGS[name]?.resetGroup ==
                    group
                ) {
                    defaults[name]
                } else {
                    fields(changed)[name]
                }
                assertEquals("$group 的 $name", expected, value)
            }
        }
    }

    @Test
    fun `音轨和字幕的语言跟着各自那一页`() {
        val chosen =
            LanguagePreference(audio = "ja", subtitle = "zh-Hans", hideOtherSubtitles = true, understood = setOf("zh"))
        val settings = PlaybackSettings(languages = chosen)
        assertEquals(chosen.copy(audio = null), settings.reset(setOf(SettingsGroup.AUDIO)).languages)
        assertEquals(LanguagePreference(audio = "ja"), settings.reset(setOf(SettingsGroup.SUBTITLES)).languages)
        assertEquals(chosen, settings.reset(setOf(SettingsGroup.PLAYBACK)).languages)
    }

    @Test
    fun `全部恢复后和刚装好时一样，只留着软解跟不上的记录`() {
        val reset = changed.reset(SettingsGroup.entries.toSet())
        assertEquals(PlaybackSettings(slowSoftwareDecoding = changed.slowSoftwareDecoding), reset)
    }

    private class Platform(override var receiverEnabled: Boolean = true, override var mayOpen: Boolean = true) :
        StartOnBootPlatform

    private class Layouts : HomeLayoutRepository by unused() {
        val stored = MutableStateFlow(emptyMap<String, HomeLayout>())

        override fun layout(account: String): Flow<HomeLayout> = stored.map { it[account] ?: HomeLayout() }

        override suspend fun update(account: String, transform: (HomeLayout) -> HomeLayout) =
            stored.update { it + (account to transform(it[account] ?: HomeLayout())) }
    }

    private class Fonts : FontRulesRepository by unused() {
        var stored = SubstituteRules(fonts = mapOf("方正准圆" to "Noto Sans CJK SC"))

        override suspend fun replace(rules: SubstituteRules) {
            stored = rules
        }
    }

    private val server =
        ServerInfo(id = "s", name = "家里", version = "1", baseUrl = "http://s", type = ServerType.JELLYFIN)
    private val xiaoming = Session(server = server, userId = "u1", userName = "小明", accessToken = "t1")
    private val xiaohong = Session(server = server, userId = "u2", userName = "小红", accessToken = "t2")

    @Test
    fun `界面恢复主题、大小和当前账号的首页，别的账号的首页和字幕的规则不动`() = runTest {
        val layouts = Layouts()
        val hidden = HomeLayout(hiddenLibraries = setOf("电影"))
        layouts.stored.value = mapOf(xiaoming.key to hidden, xiaohong.key to hidden)
        val fonts = Fonts()
        val theme = FakeTheme().apply {
            value = "matcha"
            switchings.value = ThemeSwitching(mode = "time")
        }
        val posters = FakePosterSize().apply { set(PosterSize.LARGE) }
        val scale = FakeUiScale().apply { set(UiScale.entries.last()) }
        val titles = FakeTitleDisplay().apply { set(TitleDisplay.entries.last()) }
        val platform = Platform()
        val playback = FakePlaybackSettingsRepository(changed)
        val reset = SettingsReset(
            FakeSessionRepository(xiaoming),
            playback,
            layouts,
            fonts,
            theme,
            posters,
            scale,
            titles,
            StartOnBoot(platform),
        )

        reset.reset(setOf(SettingsGroup.INTERFACE))
        assertEquals("blue", theme.value)
        assertEquals(ThemeSwitching(), theme.currentSwitching())
        assertEquals(PosterSize.MEDIUM, posters.size.value)
        assertEquals(UiScale.STANDARD, scale.scale.value)
        assertEquals(TitleDisplay.TRANSLATED, titles.display.value)
        assertFalse(platform.receiverEnabled)
        assertEquals(HomeLayout(), layouts.stored.value[xiaoming.key])
        assertEquals(hidden, layouts.stored.value[xiaohong.key])
        assertTrue(fonts.stored.fonts.isNotEmpty())
        assertTrue(playback.settings.first().animations)
        assertTrue(playback.settings.first().nightMode)

        reset.reset(setOf(SettingsGroup.SUBTITLES))
        assertEquals(SubstituteRules(), fonts.stored)
    }
}
