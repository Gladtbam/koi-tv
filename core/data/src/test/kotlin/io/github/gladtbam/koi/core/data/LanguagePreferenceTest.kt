package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.AudioTrack
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.SubtitleTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LanguagePreferenceTest {

    private fun audio(
        index: Int,
        language: String?,
        title: String? = null,
        external: Boolean = false,
        default: Boolean = false,
    ) = AudioTrack(
        index,
        codec = "aac",
        profile = null,
        language,
        title,
        channels = 2,
        isDefault = default,
        isExternal = external,
    )

    private fun subtitle(
        index: Int,
        language: String?,
        title: String? = null,
        forced: Boolean = false,
        default: Boolean = false,
    ) = SubtitleTrack(
        index,
        codec = "ass",
        language,
        title,
        isDefault = default,
        isForced = forced,
        isExternal = false,
        isHearingImpaired = false,
    )

    private fun version(audio: List<AudioTrack> = emptyList(), subtitles: List<SubtitleTrack> = emptyList()) =
        MediaVersion(
            id = "v", name = "v", container = "mkv", sizeBytes = null, bitrate = null, video = null,
            audioTracks = audio, subtitleTracks = subtitles, defaultAudioIndex = null, defaultSubtitleIndex = null,
        )

    private fun audioIn(language: String?, vararg tracks: AudioTrack) =
        LanguagePreference(audio = language).audioIn(version(audio = tracks.toList()))

    private fun subtitleIn(language: String?, vararg tracks: SubtitleTrack, hideOthers: Boolean = false) =
        LanguagePreference(subtitle = language, hideOtherSubtitles = hideOthers).subtitleIn(
            version(subtitles = tracks.toList()),
            audioIndex = null,
        )

    @Test
    fun `没设首选语言时听服务器的`() {
        assertNull(audioIn(null, audio(1, "jpn")))
        assertEquals(SubtitleChoice.Default, subtitleIn(null, subtitle(1, "chi")))
    }

    @Test
    fun `音轨避开评论音轨，内嵌的优先于外挂的`() {
        assertEquals(
            3,
            audioIn(
                "ja",
                audio(1, "jpn", "Staff Commentary", default = true),
                audio(2, "jpn", external = true),
                audio(3, "jpn"),
                audio(4, "eng"),
            ),
        )
        // 只有评论音轨时也比别的语言强
        assertEquals(1, audioIn("ja", audio(1, "jpn", "评论音轨"), audio(2, "eng")))
        assertNull(audioIn("ko", audio(1, "jpn"), audio(2, null)))
    }

    @Test
    fun `国语和粤语都标成中文时靠标题分`() {
        val tracks = arrayOf(audio(1, "chi", "粤语"), audio(2, "chi", "国语"), audio(3, "yue"))
        assertEquals(2, audioIn("zh", *tracks))
        assertEquals(1, audioIn("yue", *tracks))
        assertNull(audioIn("zh", audio(1, "chi", "Cantonese 5.1")))
    }

    @Test
    fun `简体、繁体按语言代码和标题认，说不准的次之`() {
        val tracks =
            arrayOf(
                subtitle(1, "chi", "繁體中文"),
                subtitle(2, "chi", "中文"),
                subtitle(3, "chi", "简日双语"),
                subtitle(4, "jpn"),
            )
        assertEquals(SubtitleChoice.Track(3), subtitleIn("zh-Hans", *tracks))
        assertEquals(SubtitleChoice.Track(1), subtitleIn("zh-Hant", *tracks))
        assertEquals(SubtitleChoice.Track(2), subtitleIn("zh-Hans", tracks[0], tracks[1]))
        // 只有繁体时也用，比没有字幕强
        assertEquals(SubtitleChoice.Track(1), subtitleIn("zh-Hans", tracks[0], tracks[3]))
        // 没标语言，标题里写着
        assertEquals(SubtitleChoice.Track(5), subtitleIn("zh-Hans", subtitle(5, null, "[Group] CHS"), tracks[3]))
        // 文件名里的 hi（听障）被服务器当成了语言，真正的语言在标题里
        val mislabeled = arrayOf(subtitle(6, "hi", "zh"), subtitle(7, "hi", "zh-TW"), subtitle(8, "hi", "ja"))
        assertEquals(SubtitleChoice.Track(7), subtitleIn("zh-Hant", *mislabeled))
        assertEquals(SubtitleChoice.Track(6), subtitleIn("zh-Hans", *mislabeled))
    }

    @Test
    fun `只有强制字幕的那条放在最后`() {
        assertEquals(
            SubtitleChoice.Track(2),
            subtitleIn("en", subtitle(1, "eng", "Signs", forced = true, default = true), subtitle(2, "eng", "Full")),
        )
        assertEquals(SubtitleChoice.Track(1), subtitleIn("en", subtitle(1, "eng", "Signs", forced = true)))
    }

    @Test
    fun `没有首选语言的字幕时按设置决定`() {
        assertEquals(SubtitleChoice.Default, subtitleIn("en", subtitle(1, "chi")))
        assertEquals(SubtitleChoice.Off, subtitleIn("en", subtitle(1, "chi"), hideOthers = true))
        assertEquals(SubtitleChoice.Off, subtitleIn(LanguagePreference.SUBTITLES_OFF, subtitle(1, "chi")))
    }

    @Test
    fun `为这部剧选过的优先，找不到时才看首选语言，最后听服务器的`() {
        val version = version(
            audio = listOf(audio(1, "chi"), audio(2, "jpn"), audio(3, "eng")),
            subtitles = listOf(subtitle(4, "chi", "简体"), subtitle(5, "eng"), subtitle(6, "jpn")),
        ).copy(defaultAudioIndex = 1, defaultSubtitleIndex = 6)
        val languages = LanguagePreference(audio = "ja", subtitle = "zh-Hans")
        assertEquals(2, version.preferredAudio(emptyList(), languages))
        assertEquals(4, version.preferredSubtitle(emptyList(), languages, audioIndex = 2))
        val picked = TrackPreference(audio = audio(9, "eng").traits(), subtitle = subtitle(9, "eng").traits())
        assertEquals(3, version.preferredAudio(listOf(picked), languages))
        assertEquals(5, version.preferredSubtitle(listOf(picked), languages, audioIndex = 2))
        // 这部剧选过的语言，这一集里没有
        val missing = TrackPreference(audio = audio(9, "kor").traits(), subtitle = subtitle(9, "kor").traits())
        assertEquals(2, version.preferredAudio(listOf(missing), languages))
        assertEquals(4, version.preferredSubtitle(listOf(missing), languages, audioIndex = 2))
        assertEquals(6, version.preferredSubtitle(listOf(missing), LanguagePreference(subtitle = "ko"), audioIndex = 2))
        assertNull(version.preferredSubtitle(listOf(TrackPreference(subtitlesOff = true)), languages, audioIndex = 2))
    }

    // ---- 听得懂的语言 ----

    private val forcedAndFull = listOf(
        subtitle(11, "chi", "简体"),
        subtitle(12, "chi", "简体 强制", forced = true),
        subtitle(13, "chi", "繁體 強制", forced = true),
        subtitle(14, "eng", "Full", default = true),
        subtitle(15, "eng", "Forced", forced = true),
    )
    private val languagesAudio =
        listOf(audio(1, "eng"), audio(2, "jpn"), audio(3, "chi", "粤语"), audio(4, "chi", "国语"), audio(5, null))

    private fun understoodIn(
        audioIndex: Int?,
        subtitle: String?,
        vararg understood: String,
        subtitles: List<SubtitleTrack> = forcedAndFull,
    ) = LanguagePreference(subtitle = subtitle, understood = understood.toSet()).subtitleIn(
        version(languagesAudio, subtitles),
        audioIndex,
    )

    @Test
    fun `音轨听得懂时只显示首选语言的强制字幕，没有就不显示`() {
        assertEquals(SubtitleChoice.Track(12), understoodIn(1, "zh-Hans", "en"))
        assertEquals(SubtitleChoice.Track(13), understoodIn(1, "zh-Hant", "en", "zh"))
        assertEquals(SubtitleChoice.Off, understoodIn(1, "ko", "en"))
        assertEquals(
            SubtitleChoice.Off,
            understoodIn(1, "zh-Hans", "en", subtitles = forcedAndFull.filter { !it.isForced }),
        )
    }

    @Test
    fun `没设首选字幕语言时，强制字幕和音轨同一种语言`() {
        assertEquals(SubtitleChoice.Track(15), understoodIn(1, null, "en"))
        assertEquals(SubtitleChoice.Track(12), understoodIn(3, null, "yue"))
        assertEquals(SubtitleChoice.Off, understoodIn(2, null, "ja"))
    }

    @Test
    fun `听不懂、没标语言或者没有音轨时和原来一样`() {
        assertEquals(SubtitleChoice.Track(11), understoodIn(2, "zh-Hans", "en"))
        assertEquals(SubtitleChoice.Default, understoodIn(2, null, "en"))
        assertEquals(SubtitleChoice.Track(11), understoodIn(5, "zh-Hans", "en", "zh"))
        assertEquals(SubtitleChoice.Track(11), understoodIn(null, "zh-Hans", "en"))
        // 没选听得懂的语言
        assertEquals(SubtitleChoice.Track(11), understoodIn(1, "zh-Hans"))
        // 国语、粤语分开算
        assertEquals(SubtitleChoice.Track(11), understoodIn(3, "zh-Hans", "zh"))
        assertEquals(SubtitleChoice.Track(12), understoodIn(4, "zh-Hans", "zh"))
        // 设成不显示字幕时，强制字幕也不显示
        assertEquals(SubtitleChoice.Off, understoodIn(1, LanguagePreference.SUBTITLES_OFF, "en"))
    }

    @Test
    fun `为这部剧选过的字幕不受听得懂的语言影响`() {
        val version = version(languagesAudio, forcedAndFull).copy(defaultSubtitleIndex = 14)
        val languages = LanguagePreference(subtitle = "zh-Hans", understood = setOf("en"))
        val picked = TrackPreference(subtitle = forcedAndFull[0].traits())
        assertEquals(11, version.preferredSubtitle(listOf(picked), languages, audioIndex = 1))
        assertEquals(12, version.preferredSubtitle(emptyList(), languages, audioIndex = 1))
        // 选过的语言这一集里没有：照听得懂处理，不退回服务器的默认选择
        val missing = TrackPreference(subtitle = subtitle(9, "kor").traits())
        assertEquals(12, version.preferredSubtitle(listOf(missing), languages, audioIndex = 1))
        assertNull(version.preferredSubtitle(emptyList(), languages.copy(subtitle = "ko"), audioIndex = 1))
    }

    @Test
    fun `选上和去掉听得懂的语言`() {
        val both = LanguagePreference().withUnderstood("en", true).withUnderstood("zh", true)
        assertEquals(setOf("en", "zh"), both.understood)
        assertEquals(setOf("zh"), both.withUnderstood("en", false).understood)
    }
}
