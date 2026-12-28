package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.AudioPassthrough
import io.github.gladtbam.koi.core.model.BufferSize
import io.github.gladtbam.koi.core.model.DialogueBoost
import io.github.gladtbam.koi.core.model.HdrVideoMode
import io.github.gladtbam.koi.core.model.LeadingSilence
import io.github.gladtbam.koi.core.model.PcmChannels
import io.github.gladtbam.koi.core.model.PlayingClock
import io.github.gladtbam.koi.core.model.SecondarySubtitlePosition
import io.github.gladtbam.koi.core.model.SeekSeconds
import io.github.gladtbam.koi.core.model.SkipMode
import io.github.gladtbam.koi.core.model.SkipPreferences
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.SubtitleLook
import io.github.gladtbam.koi.core.model.SubtitleResolution
import io.github.gladtbam.koi.core.model.TextSubtitleSize
import io.github.gladtbam.koi.core.model.TextSubtitleStyle
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * 加了新的播放设置时这里会失败，要做两件事：在 [SettingScope] 里定好它跟着谁，在 [changed] 里给它一个和默认不同的值。
 */
@OptIn(ExperimentalSerializationApi::class)
class SettingScopeTest {

    /** 每一项都和默认的不同。 */
    private val changed = PlaybackSettings(
        autoFrameRate = false,
        matchResolution = true,
        defaultQuality = StreamQuality.entries.last(),
        lowerQualityOnSlowNetwork = false,
        bufferSize = BufferSize.MAX,
        bufferToStorage = true,
        secondarySubtitlePosition = SecondarySubtitlePosition.entries.last { it != SecondarySubtitlePosition.AVOID },
        textSubtitleStyle = TextSubtitleStyle(size = TextSubtitleSize.LARGE),
        subtitleLook = SubtitleLook(assSizePercent = 120),
        subtitleResolution = SubtitleResolution.P2160,
        slowSoftwareDecoding = setOf("vc1-1080"),
        hdrVideo = HdrVideoMode.entries.last { it != HdrVideoMode.AUTO },
        pictureBrightnessPercent = 60,
        remoteKeyBindings = mapOf(183 to "STOP"),
        remoteLongPressBindings = mapOf(23 to "NIGHT_MODE"),
        autoPlayNext = false,
        autoPlayCollection = true,
        showMissingEpisodes = true,
        pauseInfo = false,
        playingClock = PlayingClock.ALWAYS,
        castReceiver = true,
        resumeOnOpen = true,
        animations = false,
        backdropFollowsFocus = false,
        subtitlesInBlackBar = true,
        alignSubtitles = false,
        volumeLeveling = true,
        nightMode = true,
        dialogueBoost = DialogueBoost.entries.last { it != DialogueBoost.OFF },
        audioPassthrough = AudioPassthrough(ac3 = false),
        dolbyDigitalOutput = true,
        pcmChannels = PcmChannels.STEREO,
        leadingSilence = LeadingSilence.ONE_SECOND,
        audioDelayMillis = 150,
        audioDelayByOutput = mapOf("ARC" to -50L),
        languages = LanguagePreference(audio = "ja"),
        skipPreferences = SkipPreferences(intro = SkipMode.AUTO),
        seekSeconds = SeekSeconds(back = 5),
        resumeRewindSeconds = 10,
    )

    private val names = PlaybackSettings.serializer().descriptor.elementNames.toSet()

    private val json = Json { encodeDefaults = true }

    private fun fields(settings: PlaybackSettings): JsonObject =
        json.encodeToJsonElement(PlaybackSettings.serializer(), settings).jsonObject

    @Test
    fun `每一项播放设置都定了跟着谁`() {
        assertEquals(names, SettingScope.OF_PLAYBACK_SETTINGS.keys)
        // 存在服务器上的名字
        assertEquals(setOf("playback", "subtitles", "remote"), SettingScope.SYNCED_PLAYBACK_SETTINGS.keys)
        assertEquals(names.filter { SettingScope.OF_PLAYBACK_SETTINGS[it]?.section != null }.toSet(), SettingScope.SYNCED_PLAYBACK_SETTINGS.values.flatten().toSet())
    }

    @Test
    fun `样例里每一项都改过`() {
        val defaults = fields(PlaybackSettings())
        for ((name, value) in fields(changed)) assertNotEquals(name, defaults[name], value)
    }

    @Test
    fun `导入别的型号的设置时，看设备的都留着自己的`() {
        val defaults = fields(PlaybackSettings())
        for ((name, value) in fields(PlaybackSettings().importing(changed, sameModel = false))) {
            val followsPerson = SettingScope.OF_PLAYBACK_SETTINGS.getValue(name).section != null
            assertEquals(name, if (followsPerson) fields(changed)[name] else defaults[name], value)
        }
    }

    @Test
    fun `导入同型号的设置时，只有接收投屏留着自己的`() {
        assertEquals(changed.copy(castReceiver = false), PlaybackSettings().importing(changed, sameModel = true))
        assertEquals(PlaybackSettings(castReceiver = true), changed.importing(PlaybackSettings(), sameModel = true))
    }
}
