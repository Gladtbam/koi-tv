package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.AudioTrack
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.SubtitleTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrackPreferenceTest {

    private fun audio(index: Int, language: String?, title: String? = null, codec: String = "aac", channels: Int = 2) =
        AudioTrack(
            index,
            codec,
            profile = null,
            language = language,
            title = title,
            channels = channels,
            isDefault = false,
        )

    private fun subtitle(
        index: Int,
        language: String?,
        title: String? = null,
        codec: String = "ass",
        forced: Boolean = false,
        external: Boolean = false,
    ) = SubtitleTrack(
        index,
        codec,
        language,
        title,
        isDefault = false,
        isForced = forced,
        isExternal = external,
        isHearingImpaired = false,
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
        val preference = TrackPreference(subtitle = last.traits())
        assertEquals(SubtitleChoice.Track(5), preference.subtitleIn(next))
    }

    @Test
    fun `语言代码写法不同也算同一种语言`() {
        val last = subtitle(3, "chi", "简体中文")
        assertEquals(4, last.traits().closestIn(listOf(subtitle(2, "eng"), subtitle(4, "zh-CN", "简体中文")))?.index)
        assertEquals(7, audio(1, "ja").traits().closestIn(listOf(audio(6, "eng"), audio(7, "jpn")))?.index)
    }

    @Test
    fun `没有同语言的轨道时交给服务器默认`() {
        val preference = TrackPreference(audio = audio(1, "jpn").traits(), subtitle = subtitle(3, "chi").traits())
        val next = version(audio = listOf(audio(1, "eng")), subtitles = listOf(subtitle(2, "eng")))
        assertNull(preference.audioIn(next))
        assertEquals(SubtitleChoice.Default, preference.subtitleIn(next))
    }

    @Test
    fun `这一集关着字幕，下一集也关`() {
        val preference = TrackPreference(subtitlesOff = true)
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
        assertEquals(6, last.traits().closestIn(candidates)?.index)
    }

    @Test
    fun `音轨按标题、声道数选，一样像时取靠前的`() {
        val last = audio(1, "jpn", title = "评论音轨", codec = "aac", channels = 2)
        val candidates = listOf(audio(2, "jpn", codec = "flac", channels = 6), audio(3, "jpn", title = "评论音轨"))
        assertEquals(3, last.traits().closestIn(candidates)?.index)
        assertEquals(2, audio(1, "jpn").traits().closestIn(listOf(audio(2, "jpn"), audio(3, "jpn")))?.index)
    }

    @Test
    fun `两条都没标语言也算相同`() {
        assertEquals(9, subtitle(1, null).traits().closestIn(listOf(subtitle(8, "eng"), subtitle(9, null)))?.index)
    }

    @Test
    fun `没有偏好或找不到时用服务器的默认选择`() {
        val tracks = version(
            audio = listOf(audio(1, "chi"), audio(2, "jpn")),
            subtitles = listOf(subtitle(3, "chi", "简体"), subtitle(4, "chi", "繁體")),
        ).copy(defaultAudioIndex = 1, defaultSubtitleIndex = 3)
        val languages = LanguagePreference()
        assertEquals(1, tracks.preferredAudio(emptyList(), languages))
        assertEquals(3, tracks.preferredSubtitle(emptyList(), languages, audioIndex = 1))
        val preference = TrackPreference(audio = audio(9, "jpn").traits(), subtitle = subtitle(9, "chi", "繁體").traits())
        assertEquals(2, tracks.preferredAudio(listOf(preference), languages))
        assertEquals(4, tracks.preferredSubtitle(listOf(preference), languages, audioIndex = 1))
        assertEquals(1, tracks.preferredAudio(listOf(TrackPreference(audio = audio(9, "eng").traits())), languages))
        assertNull(tracks.preferredSubtitle(listOf(TrackPreference(subtitlesOff = true)), languages, audioIndex = 1))
    }

    @Test
    fun `第二条字幕按记下的找，不和第一条重复`() {
        val next = version(
            subtitles = listOf(
                subtitle(2, "chi", "简体中文"),
                subtitle(3, "chi", "繁體中文"),
                subtitle(4, "eng", "English", codec = "PGSSUB"),
            ),
        )
        val english = TrackPreference(secondarySubtitle = subtitle(7, "eng", "English", codec = "PGSSUB").traits())
        assertEquals(4, english.secondarySubtitleIn(next, primary = 2))
        // 记下的第二条和这一集的第一条是同一条：换成同语言里最像的另一条
        val simplified = TrackPreference(secondarySubtitle = subtitle(5, "chi", "简体中文").traits())
        assertEquals(3, simplified.secondarySubtitleIn(next, primary = 2))
        assertNull(english.secondarySubtitleIn(next, primary = 4))
        // 关着字幕时没有第二条
        assertNull(english.secondarySubtitleIn(next, primary = null))
        // 这部剧关着字幕，只有这一次显示别的一条：以前的第二条不跟着出来
        assertNull(english.withSubtitlesOff(true).secondarySubtitleIn(next, primary = 2))
        assertNull(TrackPreference().secondarySubtitleIn(next, primary = 2))
    }

    @Test
    fun `选了字幕就不再是关着，选了关闭还记得原来的字幕`() {
        val chinese = subtitle(3, "chi").traits()
        val english = subtitle(4, "eng").traits()
        val off = TrackPreference(subtitlesOff = true).withSubtitle(chinese)
        assertEquals(TrackPreference(subtitle = chinese), off)
        // 关掉以后还留着，再打开时好恢复；关着时另选一条，以前的第二条不跟着出来
        assertEquals(TrackPreference(subtitle = chinese, subtitlesOff = true), off.withSubtitle(null))
        assertEquals(TrackPreference(subtitle = chinese), off.withSubtitle(null).withSubtitlesOff(false))
        val both = off.withSecondarySubtitle(english)
        assertEquals(both, both.withSubtitlesOff(true).withSubtitlesOff(false))
        assertEquals(TrackPreference(subtitle = english), both.withSubtitlesOff(true).withSubtitle(english))
        assertEquals(english, both.withSubtitlesOff(true, last = english).subtitle)
    }
}
