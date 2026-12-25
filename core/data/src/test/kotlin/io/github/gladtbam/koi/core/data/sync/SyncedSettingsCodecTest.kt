package io.github.gladtbam.koi.core.data.sync

import io.github.gladtbam.koi.core.data.CustomHomeRow
import io.github.gladtbam.koi.core.data.HomeLayout
import io.github.gladtbam.koi.core.data.LanguagePreference
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.fonts.SubstituteRules
import io.github.gladtbam.koi.core.fonts.SubtitleFontStyle
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BufferSize
import io.github.gladtbam.koi.core.model.PosterSize
import io.github.gladtbam.koi.core.model.SecondarySubtitlePosition
import io.github.gladtbam.koi.core.model.SeekSeconds
import io.github.gladtbam.koi.core.model.SkipMode
import io.github.gladtbam.koi.core.model.SkipPreferences
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.SubtitleLook
import io.github.gladtbam.koi.core.model.TextSubtitleSize
import io.github.gladtbam.koi.core.model.TextSubtitleStyle
import io.github.gladtbam.koi.core.model.TitleFacet
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SyncedSettingsCodecTest {

    private val codec = SyncedSettingsCodec(isKnownTheme = { it in setOf("blue", "matcha") })

    /** 每一样都和默认的不同。 */
    private val customized = SyncedSettings(
        playback = PlaybackSettings(
            secondarySubtitlePosition = SecondarySubtitlePosition.entries.last(),
            textSubtitleStyle = TextSubtitleStyle(size = TextSubtitleSize.LARGE),
            subtitleLook = SubtitleLook(assSizePercent = 120, brightnessPercent = 70),
            remoteKeyBindings = mapOf(183 to "STOP", 184 to "SOMETHING_NEW"),
            remoteLongPressBindings = mapOf(23 to "NIGHT_MODE"),
            autoPlayNext = false,
            autoPlayCollection = true,
            pauseInfo = false,
            subtitlesInBlackBar = true,
            languages = LanguagePreference(audio = "ja", subtitle = "zh-Hans", understood = setOf("zh", "en")),
            skipPreferences = SkipPreferences(intro = SkipMode.AUTO),
            seekSeconds = SeekSeconds(back = 5),
            resumeRewindSeconds = 10,
            showMissingEpisodes = true,
        ),
        home = HomeLayout(
            rowOrder = listOf("next-up", "resume"),
            hiddenRows = setOf("suggestions", "favorites"),
            hiddenLibraries = setOf("lib-2", "lib-1"),
            customRows = listOf(
                CustomHomeRow("", "动画", BrowseKind.entries.last(), facet = TitleFacet(TitleFacet.Kind.GENRE, "g1", "动画")),
                CustomHomeRow("box-1", "合集", BrowseKind.entries.first(), landscape = true),
            ),
            mergeNextUp = true,
        ),
        fonts = SubstituteRules(mapOf(SubtitleFontStyle.KAI to "霞鹜文楷"), mapOf("方正准圆_GBK" to "Noto Sans CJK")),
        theme = "matcha",
        posterSize = PosterSize.LARGE,
    )

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    @Test
    fun `会同步的设置换到另一台电视上都一样`() {
        val content = codec.encode(customized)
        assertEquals(SyncedSettingsCodec.SECTIONS, content.keys)
        assertEquals(customized, codec.decode(content, SyncedSettings(theme = "blue")))
        // 从服务器上来时是文字
        assertEquals(customized, codec.decode(json(content.toString()), SyncedSettings(theme = "blue")))
        // 也能改回默认
        assertEquals(SyncedSettings(theme = "blue"), codec.decode(codec.encode(SyncedSettings(theme = "blue")), customized))
    }

    @Test
    fun `集合的先后不同不算不同`() {
        val other = customized.copy(
            playback = customized.playback.copy(languages = customized.playback.languages.copy(understood = setOf("en", "zh"))),
            home = customized.home.copy(hiddenRows = setOf("favorites", "suggestions"), hiddenLibraries = setOf("lib-1", "lib-2")),
        )
        assertEquals(codec.encode(customized), codec.encode(other))
    }

    @Test
    fun `跟着设备的设置不写出去，换上别处的设置时也不变`() {
        val local = SyncedSettings(
            PlaybackSettings(autoFrameRate = false, bufferSize = BufferSize.MAX, nightMode = true, defaultQuality = StreamQuality.entries.last()),
        )
        val sent = codec.encode(local).toString()
        for (name in DEVICE_FIELDS) assertFalse(name, "\"$name\"" in sent)
        val updated = codec.decode(codec.encode(customized), local)
        assertEquals(customized.playback.copy(autoFrameRate = false, bufferSize = BufferSize.MAX, nightMode = true, defaultQuality = local.playback.defaultQuality), updated.playback)
    }

    /**
     * [PlaybackSettings] 加了新的设置时这里会失败：想好它在别的电视上合不合适，
     * 合适就写进 [SyncedSettingsCodec.PLAYBACK_SECTIONS]，不合适就写进下面的 [DEVICE_FIELDS]。
     */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @Test
    fun `每一项播放设置都定了同不同步`() {
        val synced = SyncedSettingsCodec.PLAYBACK_SECTIONS.values.flatten()
        assertEquals(PlaybackSettings.serializer().descriptor.elementNames.toSet(), (synced + DEVICE_FIELDS).toSet())
        assertEquals(emptySet<String>(), synced.toSet().intersect(DEVICE_FIELDS))
        assertEquals(synced.size, synced.toSet().size)
    }

    @Test
    fun `读不懂的几项留着电视上的，别的照样换`() {
        val content = json(
            """
            {"playback":{"autoPlayNext":"也许","seekSeconds":[1],"resumeRewindSeconds":5,"skipPreferences":{"intro":"BY_VOICE","outro":"AUTO"},"later":1},
             "subtitles":{"subtitleLook":{"assSizePercent":9000,"brightnessPercent":50}},
             "remote":[],
             "home":{"hiddenRows":7,"mergeNextUp":true,"customRows":{"a":{"parentId":"p","name":"新的","kind":"HOLOGRAM"},"b":{"parentId":"q","name":"旧的","kind":"${BrowseKind.entries.first()}"}}},
             "fonts":{"styles":{"KAI":"楷体","NEON":"x","SANS":1},"fonts":"?"},
             "appearance":{"theme":"rainbow","posterSize":"HUGE"}}
            """,
        )
        val updated = codec.decode(content, customized)
        with(updated.playback) {
            assertEquals(false, autoPlayNext)
            assertEquals(customized.playback.seekSeconds, seekSeconds)
            assertEquals(5, resumeRewindSeconds)
            // 新版本才有的选项用默认的，和存在电视上的文件一样
            assertEquals(SkipPreferences(intro = SkipMode.ASK, outro = SkipMode.AUTO), skipPreferences)
            // 超出范围的收回来
            assertEquals(SubtitleLook(assSizePercent = 200, brightnessPercent = 50), subtitleLook)
            assertEquals(customized.playback.remoteKeyBindings, remoteKeyBindings)
        }
        assertEquals(customized.home.hiddenRows, updated.home.hiddenRows)
        assertEquals(listOf("旧的"), updated.home.customRows.map { it.name })
        assertEquals(SubstituteRules(mapOf(SubtitleFontStyle.KAI to "楷体"), customized.fonts.fonts), updated.fonts)
        assertEquals("matcha", updated.theme)
        assertEquals(PosterSize.LARGE, updated.posterSize)
    }

    @Test
    fun `没有的组不动`() {
        assertEquals(customized, codec.decode(JsonObject(emptyMap()), customized))
        assertEquals(customized, codec.decode(JsonObject(mapOf("home" to JsonPrimitive("?"))), customized))
    }

    private companion object {
        /** 跟着这台电视走，不同步。 */
        val DEVICE_FIELDS = setOf(
            // 看这台电视的网速
            "defaultQuality",
            "lowerQualityOnSlowNetwork",
            "bufferSize",
            // 看屏幕和解码器
            "autoFrameRate",
            "matchResolution",
            "hdrVideo",
            "subtitleResolution",
            "slowSoftwareDecoding",
            // 看接的音响和所在的房间
            "nightMode",
            "dialogueBoost",
            "audioPassthrough",
            "dolbyDigitalOutput",
            "pcmChannels",
            "audioDelayMillis",
            // 打开后局域网里的设备都能投，要在每台电视上自己打开
            "castReceiver",
        )
    }
}
