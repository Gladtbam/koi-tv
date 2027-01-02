package io.github.gladtbam.koi.core.data.sync

import io.github.gladtbam.koi.core.data.CHANGED_PLAYBACK_SETTINGS
import io.github.gladtbam.koi.core.data.CustomHomeRow
import io.github.gladtbam.koi.core.data.HomeLayout
import io.github.gladtbam.koi.core.data.HomeRowView
import io.github.gladtbam.koi.core.data.LanguagePreference
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.data.ScreensaverSettings
import io.github.gladtbam.koi.core.data.SettingScope
import io.github.gladtbam.koi.core.fonts.SubstituteRules
import io.github.gladtbam.koi.core.fonts.SubtitleFontStyle
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.BufferSize
import io.github.gladtbam.koi.core.model.ControlBarLayout
import io.github.gladtbam.koi.core.model.PlayedFilter
import io.github.gladtbam.koi.core.model.PosterSize
import io.github.gladtbam.koi.core.model.SecondarySubtitlePosition
import io.github.gladtbam.koi.core.model.SeekSeconds
import io.github.gladtbam.koi.core.model.SkipMode
import io.github.gladtbam.koi.core.model.SkipPreferences
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.SubtitleLook
import io.github.gladtbam.koi.core.model.TextSubtitleSize
import io.github.gladtbam.koi.core.model.TextSubtitleStyle
import io.github.gladtbam.koi.core.model.ThemeSwitching
import io.github.gladtbam.koi.core.model.TitleDisplay
import io.github.gladtbam.koi.core.model.TitleFacet
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncedSettingsCodecTest {

    private val codec =
        SyncedSettingsCodec(
            isKnownTheme = { it in setOf("blue", "matcha", "mint") },
            isKnownThemeMode = { it in setOf("fixed", "time") },
        )

    /** 每一样都和默认的不同。 */
    private val customized = SyncedSettings(
        playback = PlaybackSettings(
            secondarySubtitlePosition = SecondarySubtitlePosition.entries.last(),
            textSubtitleStyle = TextSubtitleStyle(size = TextSubtitleSize.LARGE),
            subtitleLook = SubtitleLook(assSizePercent = 120, brightnessPercent = 70, hdrBrightnessPercent = 50),
            remoteKeyBindings = mapOf(183 to "STOP", 184 to "SOMETHING_NEW"),
            remoteLongPressBindings = mapOf(23 to "NIGHT_MODE"),
            autoPlayNext = false,
            autoPlayCollection = true,
            pauseInfo = false,
            subtitlesInBlackBar = true,
            alignSubtitles = false,
            languages = LanguagePreference(audio = "ja", subtitle = "zh-Hans", understood = setOf("zh", "en")),
            skipPreferences = SkipPreferences(intro = SkipMode.AUTO),
            seekSeconds = SeekSeconds(back = 5),
            resumeRewindSeconds = 10,
            showMissingEpisodes = true,
            screensaver = ScreensaverSettings(slideSeconds = 60, showClock = false),
        ),
        home = HomeLayout(
            rowOrder = listOf("next-up", "resume"),
            hiddenRows = setOf("suggestions", "favorites"),
            hiddenLibraries = setOf("lib-2", "lib-1"),
            customRows = listOf(
                CustomHomeRow(
                    "",
                    "动画",
                    BrowseKind.entries.last(),
                    facet = TitleFacet(TitleFacet.Kind.GENRE, "g1", "动画"),
                ),
                CustomHomeRow("box-1", "合集", BrowseKind.entries.first(), landscape = true),
                unseen,
            ),
            mergeNextUp = true,
            screensaverExcluded = setOf("lib-3", "lib-1"),
            sidebarOrder = listOf("home", "library/lib-1", "search"),
            hiddenSidebar = setOf("history", "syncplay"),
            landscapeRows = setOf("latest-lib-1", "favorites"),
            nextUpMonths = 3,
        ),
        fonts = SubstituteRules(mapOf(SubtitleFontStyle.KAI to "霞鹜文楷"), mapOf("方正准圆_GBK" to "Noto Sans CJK")),
        theme = "matcha",
        themeSwitching = ThemeSwitching("time", light = "mint", dark = "blue", dayStartHour = 8, dayEndHour = 20),
        posterSize = PosterSize.LARGE,
        titleDisplay = TitleDisplay.BOTH,
    )

    /** 一行带筛选的。 */
    private val unseen
        get() = CustomHomeRow(
            "lib-1",
            "没看过的",
            BrowseKind.TV_SHOWS,
            view = HomeRowView(BrowseSort.RATING, BrowseFilter(played = PlayedFilter.UNPLAYED)),
        )

    @Test
    fun `带筛选的行旧版本读不懂，不会把筛选弄丢`() {
        val home =
            codec.encode(SyncedSettings(home = HomeLayout(customRows = listOf(unseen)))).getValue("home").jsonObject
        val written = home.getValue("customRows").jsonObject.getValue(unseen.key).jsonObject
        assertEquals(setOf("filtered"), written.keys)
    }

    @Test
    fun `一个媒体库里的一类，旧版本读不懂，键不对的行不显示`() {
        val inLibrary =
            CustomHomeRow("lib-1", "动画", BrowseKind.TV_SHOWS, facet = TitleFacet(TitleFacet.Kind.GENRE, "g1", "动画"))
        val whole = inLibrary.copy(parentId = "", kind = BrowseKind.ALL_TITLES)
        val rows =
            codec.encode(SyncedSettings(home = HomeLayout(customRows = listOf(inLibrary, whole))))
                .getValue("home").jsonObject.getValue("customRows").jsonObject
        assertEquals(
            listOf(true, false),
            listOf(inLibrary, whole).map { "filtered" in rows.getValue(it.key).jsonObject },
        )

        // 更新的版本另有内容、键也不同的行：显示出来删不掉
        val content =
            JsonObject(
                mapOf(
                    "home" to JsonObject(
                        mapOf(
                            "customRows" to JsonObject(
                                rows.mapKeys { if (it.key == whole.key) it.key + "~new" else it.key },
                            ),
                        ),
                    ),
                ),
            )
        assertEquals(listOf(inLibrary), codec.decode(content, SyncedSettings()).home.customRows)
    }

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    @Test
    fun `会同步的设置换到另一台电视上都一样`() {
        val content = codec.encode(customized)
        assertEquals(SyncedSettingsCodec.SECTIONS, content.keys)
        assertEquals(customized, codec.decode(content, SyncedSettings(theme = "blue")))
        // 从服务器上来时是文字
        assertEquals(customized, codec.decode(json(content.toString()), SyncedSettings(theme = "blue")))
        // 也能改回默认
        assertEquals(
            SyncedSettings(theme = "blue"),
            codec.decode(codec.encode(SyncedSettings(theme = "blue")), customized),
        )
    }

    @Test
    fun `集合的先后不同不算不同`() {
        val other = customized.copy(
            playback = customized.playback.copy(
                languages = customized.playback.languages.copy(understood = setOf("en", "zh")),
                controlBar = ControlBarLayout(tucked = setOf("SPEED", "INFO")),
            ),
            home = customized.home.copy(
                hiddenRows = setOf("favorites", "suggestions"),
                hiddenLibraries = setOf("lib-1", "lib-2"),
                screensaverExcluded = setOf("lib-1", "lib-3"),
                hiddenSidebar = setOf("syncplay", "history"),
                landscapeRows = setOf("favorites", "latest-lib-1"),
            ),
        )
        val tucked = customized.playback.copy(controlBar = ControlBarLayout(tucked = setOf("INFO", "SPEED")))
        assertEquals(codec.encode(customized.copy(playback = tucked)), codec.encode(other))
    }

    @Test
    fun `跟着设备的设置不写出去，换上别处的设置时也不变`() {
        val local = SyncedSettings(
            PlaybackSettings(
                autoFrameRate = false,
                bufferSize = BufferSize.MAX,
                nightMode = true,
                defaultQuality = StreamQuality.entries.last(),
            ),
        )
        val sent = codec.encode(local).toString()
        val unsynced = SettingScope.OF_PLAYBACK_SETTINGS.filterValues { it.scope.section == null }.keys
        for (name in unsynced) assertFalse(name, "\"$name\"" in sent)
        val updated = codec.decode(codec.encode(customized), local)
        assertEquals(
            customized.playback.copy(
                autoFrameRate = false,
                bufferSize = BufferSize.MAX,
                nightMode = true,
                defaultQuality = local.playback.defaultQuality,
            ),
            updated.playback,
        )
    }

    @Test
    fun `读不懂的几项留着电视上的，别的照样换`() {
        val content = json(
            """
            {"playback":{"autoPlayNext":"也许","seekSeconds":[1],"resumeRewindSeconds":5,"skipPreferences":{"intro":"BY_VOICE","outro":"AUTO"},"later":1},
             "subtitles":{"subtitleLook":{"assSizePercent":9000,"brightnessPercent":50}},
             "remote":[],
             "home":{"hiddenRows":7,"mergeNextUp":true,"customRows":{"custom-p":{"parentId":"p","name":"新的","kind":"HOLOGRAM"},"custom-q":{"parentId":"q","name":"旧的","kind":"${BrowseKind.entries.first()}"}}},
             "fonts":{"styles":{"KAI":"楷体","NEON":"x","SANS":1},"fonts":"?"},
             "appearance":{"theme":"rainbow","themeMode":"moon","lightTheme":"","darkTheme":"rainbow","dayStartHour":99,"dayEndHour":21,"posterSize":"HUGE","titleDisplay":"LATIN"}}
            """,
        )
        val updated = codec.decode(content, customized)
        with(updated.playback) {
            assertEquals(false, autoPlayNext)
            assertEquals(customized.playback.seekSeconds, seekSeconds)
            assertEquals(5, resumeRewindSeconds)
            // 新版本才有的选项不能当成默认的
            assertEquals(SkipPreferences(intro = SkipMode.AUTO, outro = SkipMode.AUTO), skipPreferences)
            // 超出范围的收回来
            assertEquals(SubtitleLook(assSizePercent = 200, brightnessPercent = 50), subtitleLook)
            assertEquals(customized.playback.remoteKeyBindings, remoteKeyBindings)
        }
        assertEquals(customized.home.hiddenRows, updated.home.hiddenRows)
        assertEquals(listOf("旧的"), updated.home.customRows.map { it.name })
        assertEquals(SubstituteRules(mapOf(SubtitleFontStyle.KAI to "楷体"), customized.fonts.fonts), updated.fonts)
        assertEquals("matcha", updated.theme)
        // 空的是没单独选过，读得懂
        assertEquals(
            ThemeSwitching("time", light = "", dark = "blue", dayStartHour = 8, dayEndHour = 21),
            updated.themeSwitching,
        )
        assertEquals(PosterSize.LARGE, updated.posterSize)
        assertEquals(TitleDisplay.BOTH, updated.titleDisplay)
    }

    @Test
    fun `没有的组不动`() {
        assertEquals(customized, codec.decode(JsonObject(emptyMap()), customized))
        assertEquals(customized, codec.decode(JsonObject(mapOf("home" to JsonPrimitive("?"))), customized))
    }

    @Test
    fun `旧版本没写的小项，补出来和读出来的一样`() {
        val content = codec.encode(SyncedSettings(playback = CHANGED_PLAYBACK_SETTINGS))
        val merge = SettingsMerge(codec.defaults)
        var checked = 0
        for ((section, fields) in content - SyncedSettingsCodec.HOME) {
            for ((field, value) in fields.jsonObject) {
                for (part in (value as? JsonObject).orEmpty().keys) {
                    // 键随便取的映射表，少一个是删掉了
                    if (codec.defaults.getValue(section).jsonObject[field] == JsonObject(emptyMap())) continue
                    val older = JsonObject(value.jsonObject - part)
                    val old = JsonObject(content + (section to JsonObject(fields.jsonObject + (field to older))))
                    assertEquals(
                        "$field.$part",
                        codec.encode(codec.decode(old, SyncedSettings())),
                        merge.complete(codec.fillDerived(old), codec.defaults),
                    )
                    checked++
                }
            }
        }
        assertTrue("$checked", checked > 15)
    }
}
