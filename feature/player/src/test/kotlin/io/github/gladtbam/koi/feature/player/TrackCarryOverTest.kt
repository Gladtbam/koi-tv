package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.model.AudioTrack
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.SubtitleTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrackCarryOverTest {

    private fun audio(index: Int, language: String?, title: String? = null, codec: String = "aac", channels: Int = 2) =
        AudioTrack(index, codec, profile = null, language = language, title = title, channels = channels, isDefault = false)

    private fun subtitle(
        index: Int,
        language: String?,
        title: String? = null,
        codec: String = "ass",
        forced: Boolean = false,
        external: Boolean = false,
    ) = SubtitleTrack(
        index, codec, language, title,
        isDefault = false, isForced = forced, isExternal = external, isHearingImpaired = false,
    )

    private fun version(audio: List<AudioTrack> = emptyList(), subtitles: List<SubtitleTrack> = emptyList()) =
        MediaVersion(
            id = "v", name = "v", container = "mkv", sizeBytes = null, bitrate = null, video = null,
            audioTracks = audio, subtitleTracks = subtitles,
            defaultAudioIndex = null, defaultSubtitleIndex = null,
        )

    @Test
    fun `字幕按标题找，序号和顺序变了也能找到`() {
        val last = subtitle(3, "chi", "繁體中文")
        val next = version(subtitles = listOf(subtitle(2, "chi", "简体中文"), subtitle(5, "chi", "繁體中文")))
        val preference = TrackPreference(audio = null, subtitle = last, subtitlesOff = false)
        assertEquals(SubtitleChoice.Track(5), preference.subtitleIn(next))
    }

    @Test
    fun `语言代码写法不同也算同一种语言`() {
        val last = subtitle(3, "chi", "简体中文")
        assertEquals(4, last.closestIn(listOf(subtitle(2, "eng"), subtitle(4, "zh-CN", "简体中文")))?.index)
        assertEquals(7, audio(1, "ja").closestIn(listOf(audio(6, "eng"), audio(7, "jpn")))?.index)
    }

    @Test
    fun `没有同语言的轨道时交给服务器默认`() {
        val preference = TrackPreference(audio = audio(1, "jpn"), subtitle = subtitle(3, "chi"), subtitlesOff = false)
        val next = version(audio = listOf(audio(1, "eng")), subtitles = listOf(subtitle(2, "eng")))
        assertNull(preference.audioIn(next))
        assertEquals(SubtitleChoice.Default, preference.subtitleIn(next))
    }

    @Test
    fun `这一集关着字幕，下一集也关`() {
        val preference = TrackPreference(audio = null, subtitle = null, subtitlesOff = true)
        assertEquals(SubtitleChoice.Off, preference.subtitleIn(version(subtitles = listOf(subtitle(2, "chi")))))
    }

    @Test
    fun `标题都对不上时，不是强制字幕、格式相同的优先`() {
        val last = subtitle(3, "chi", "中文", codec = "ass")
        val candidates = listOf(
            subtitle(4, "chi", "Signs", codec = "ass", forced = true),
            subtitle(5, "chi", "字幕", codec = "subrip", external = true),
            subtitle(6, "chi", "字幕", codec = "ass"),
        )
        assertEquals(6, last.closestIn(candidates)?.index)
    }

    @Test
    fun `音轨按标题、声道数选，一样像时取靠前的`() {
        val last = audio(1, "jpn", title = "评论音轨", codec = "aac", channels = 2)
        val candidates = listOf(audio(2, "jpn", codec = "flac", channels = 6), audio(3, "jpn", title = "评论音轨"))
        assertEquals(3, last.closestIn(candidates)?.index)
        assertEquals(2, audio(1, "jpn").closestIn(listOf(audio(2, "jpn"), audio(3, "jpn")))?.index)
    }

    @Test
    fun `两条都没标语言也算相同`() {
        assertEquals(9, subtitle(1, null).closestIn(listOf(subtitle(8, "eng"), subtitle(9, null)))?.index)
    }
}
