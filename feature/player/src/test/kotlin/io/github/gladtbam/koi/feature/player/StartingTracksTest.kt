package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.LanguagePreference
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.data.TrackPreference
import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitle
import io.github.gladtbam.koi.core.data.subtitles.withLocalSubtitles
import io.github.gladtbam.koi.core.data.traits
import io.github.gladtbam.koi.core.model.PlaybackRequest
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StartingTracksTest {

    private val japanese = audioTrack(1, "ja")
    private val english = audioTrack(2, "en")
    private val simplified = subtitleTrack(3, "zh-Hans")
    private val englishSubtitle = subtitleTrack(4, "en")
    private val file = mediaVersion(audio = listOf(japanese, english), subtitles = listOf(simplified, englishSubtitle))
        .copy(defaultAudioIndex = 1, defaultSubtitleIndex = 3)

    /** 从手机传来的两条，都标着中文。 */
    private val uploaded =
        listOf(LocalSubtitle(1, "a.zh-Hans.ass", "ass", File("a")), LocalSubtitle(2, "b.zh-Hans.ass", "ass", File("b")))

    private fun choose(
        audio: Int? = null,
        subtitle: Int? = null,
        local: Int? = null,
        remembered: TrackPreference? = null,
        languages: LanguagePreference = LanguagePreference(),
        files: List<LocalSubtitle> = emptyList(),
    ) = StartingTracks.choose(
        PlaybackRequest(itemId = "e1", audioStreamIndex = audio, subtitleStreamIndex = subtitle),
        file.withLocalSubtitles(files),
        local,
        remembered,
        PlaybackSettings(languages = languages),
    )

    @Test
    fun `没有指定时按这部剧选过的、首选语言、服务器默认的先后`() {
        assertEquals(1 to 3, choose().run { audio to subtitle })
        val preferEnglish = LanguagePreference(audio = "en", subtitle = "en")
        assertEquals(2 to 4, choose(languages = preferEnglish).run { audio to subtitle })
        val remembered = TrackPreference().withAudio(japanese.traits()).withSubtitle(simplified.traits())
        assertEquals(1 to 3, choose(remembered = remembered, languages = preferEnglish).run { audio to subtitle })
    }

    @Test
    fun `手机点播时带来的轨道，和会自动选的、服务器默认的都不同才算特意选的`() {
        val preferEnglish = LanguagePreference(audio = "en", subtitle = "en")
        for (tracks in listOf(
            choose(audio = 1, subtitle = 3, languages = preferEnglish),
            choose(audio = 2, subtitle = 4, languages = preferEnglish),
        )) {
            assertFalse(tracks.audioPicked)
            assertFalse(tracks.subtitlePicked)
        }
        val picked = choose(audio = 2, subtitle = PlaybackRequest.SUBTITLES_OFF)
        assertEquals(2, picked.audio)
        assertNull(picked.subtitle)
        assertTrue(picked.audioPicked)
        assertTrue(picked.subtitlePicked)
    }

    @Test
    fun `从手机传来的字幕，上次用着的那条才接着用，别的不自动选`() {
        val local = uploaded[1].trackIndex
        val tracks = choose(local = local, files = uploaded)
        assertEquals(local, tracks.subtitle)
        // 删掉它以后换成片子自己的
        assertEquals(3, tracks.fileSubtitle)
        assertFalse(tracks.subtitlePicked)

        // 没有接着用的时，不能因为语言、标题更像就选了传来的
        val remembered =
            TrackPreference().withSubtitle(file.withLocalSubtitles(uploaded).subtitleTracks.last().traits())
        assertEquals(3, choose(remembered = remembered, files = uploaded).subtitle)
    }

    @Test
    fun `第二条字幕按记下的找，关着字幕时没有`() {
        val remembered = TrackPreference().withSecondarySubtitle(englishSubtitle.traits())
        assertEquals(4, choose(remembered = remembered).secondary)
        assertNull(choose(subtitle = PlaybackRequest.SUBTITLES_OFF, remembered = remembered).secondary)
    }
}
