package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.AudioTrack
import io.github.gladtbam.koi.core.model.SubtitleTrack
import org.junit.Assert.assertEquals
import org.junit.Test

class TrackOrderTest {

    private fun subtitle(index: Int, language: String?, title: String?) = SubtitleTrack(
        index,
        codec = "subrip",
        language,
        title,
        isDefault = false,
        isForced = false,
        isExternal = false,
        isHearingImpaired = false,
    )

    private fun audio(index: Int, language: String) = AudioTrack(
        index,
        codec = "aac",
        profile = null,
        language,
        title = null,
        channels = 2,
        isDefault = false,
        isExternal = false,
    )

    private fun subtitles(vararg tracks: Pair<String?, String?>) =
        tracks.mapIndexed { index, (language, title) -> subtitle(index, language, title) }

    private fun TrackOrder.subtitleOrder(tracks: List<SubtitleTrack>) = subtitles(tracks).map { it.index }

    private fun TrackOrder.audioOrder(tracks: List<AudioTrack>) = audio(tracks).map { it.index }

    private val many = subtitles(
        "eng" to "English",
        "ara" to null,
        "chi" to "繁體中文",
        "fre" to "Français",
        "chi" to "简体中文",
        "jpn" to null,
        "chi" to "特效",
    )

    @Test
    fun `没选首选语言时，界面语言的字幕排在最前面，其余照原来的顺序`() {
        assertEquals(listOf(4, 6, 2, 0, 1, 3, 5), TrackOrder(LanguagePreference(), "zh-CN").subtitleOrder(many))
        assertEquals(listOf(2, 6, 4, 0, 1, 3, 5), TrackOrder(LanguagePreference(), "zh-TW").subtitleOrder(many))
        assertEquals(listOf(3, 0, 1, 2, 4, 5, 6), TrackOrder(LanguagePreference(), "fr-FR").subtitleOrder(many))
    }

    @Test
    fun `首选语言在界面语言前面`() {
        val japanese = LanguagePreference(subtitle = "ja")
        assertEquals(listOf(5, 4, 6, 2, 0, 1, 3), TrackOrder(japanese, "zh-Hans-CN").subtitleOrder(many))
        // 设成不显示字幕的，列表还是照界面语言排
        val off = LanguagePreference(subtitle = LanguagePreference.SUBTITLES_OFF)
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 6), TrackOrder(off, "en").subtitleOrder(many))
    }

    @Test
    fun `简日双语标成日文的也算中文`() {
        val tracks = subtitles("eng" to null, "jpn" to "简日双语", "jpn" to "日本語")
        assertEquals(listOf(1, 0, 2), TrackOrder(LanguagePreference(), "zh-CN").subtitleOrder(tracks))
    }

    @Test
    fun `音轨依次是首选的、听得懂的、界面语言的`() {
        val tracks = listOf("eng", "jpn", "chi", "fre", "yue").mapIndexed { index, language -> audio(index, language) }
        assertEquals(listOf(2, 4, 0, 1, 3), TrackOrder(LanguagePreference(), "zh-CN").audioOrder(tracks))
        assertEquals(listOf(4, 2, 0, 1, 3), TrackOrder(LanguagePreference(), "zh-HK").audioOrder(tracks))
        val preference = LanguagePreference(audio = "ja", understood = setOf("fr"))
        assertEquals(listOf(1, 3, 2, 4, 0), TrackOrder(preference, "zh-CN").audioOrder(tracks))
    }

    @Test
    fun `不知道界面语言、没有这些语言的，照文件里的顺序`() {
        assertEquals(many, TrackOrder.AS_IN_FILE.subtitles(many))
        val unmarked = subtitles(null to null, "und" to "字幕 2", "ger" to null)
        assertEquals(listOf(0, 1, 2), TrackOrder(LanguagePreference(), "zh-CN").subtitleOrder(unmarked))
    }
}
