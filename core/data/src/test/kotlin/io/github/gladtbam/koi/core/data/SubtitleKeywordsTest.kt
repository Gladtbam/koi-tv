package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.AudioTrack
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.SubtitleTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SubtitleKeywordsTest {
    private fun subtitle(
        index: Int,
        language: String?,
        title: String?,
        forced: Boolean = false,
        default: Boolean = false,
        hearingImpaired: Boolean = false,
    ) = SubtitleTrack(
        index,
        codec = "ass",
        language,
        title,
        isDefault = default,
        isForced = forced,
        isExternal = false,
        isHearingImpaired = hearingImpaired,
    )

    private fun version(vararg subtitles: SubtitleTrack, default: Int? = null) = MediaVersion(
        id = "v", name = "v", container = "mkv", sizeBytes = null, bitrate = null, video = null,
        audioTracks = listOf(AudioTrack(1, "aac", null, "en", null, channels = 2, isDefault = true)),
        subtitleTracks = subtitles.toList(), defaultAudioIndex = null, defaultSubtitleIndex = default,
    )

    private val fansub = arrayOf(
        subtitle(2, "chi", "简体中文", default = true),
        subtitle(3, "chi", "简日双语"),
        subtitle(4, "chi", "繁日雙語"),
        subtitle(5, "chi", "简体中文（特效）"),
        subtitle(6, "jpn", "日文特效"),
    )

    /** 按 [language] 选，返回第几条。 */
    private fun pick(language: String?, words: String, version: MediaVersion, audio: Int? = null): Int? =
        AutomaticTracks(
            settings = PlaybackSettings(
                languages = LanguagePreference(subtitle = language, understood = setOf("en")),
                subtitleKeywords = SubtitleKeywords.parse(words),
            ),
        ).subtitle(version, audio)

    @Test
    fun `首选语言有几条时，标题里有关键词的优先，排在前面的词更优先`() {
        val version = version(*fansub)
        assertEquals(2, pick("zh-Hans", "", version))
        assertEquals(3, pick("zh-Hans", "简日", version))
        assertEquals(5, pick("zh-Hans", "特效，简日", version))
        assertEquals(3, pick("zh-Hans", "简日，特效", version))
        assertEquals("都没有时和没填一样", 2, pick("zh-Hans", "双字", version))
        assertEquals("别的语言的不选", 5, pick("zh-Hans", "日文特效，特效", version))
    }

    @Test
    fun `简繁写反了的有关键词也不选，没写明的可以`() {
        assertEquals(4, pick("zh-Hant", "特效", version(*fansub)))
        val unclear = subtitle(7, "chi", "特效")
        assertEquals(7, pick("zh-Hans", "特效", version(fansub[0], unclear)))
    }

    @Test
    fun `只有强制字幕的那条有关键词时仍然放最后`() {
        val forced = subtitle(7, "chi", "简体 特效", forced = true)
        assertEquals(2, pick("zh-Hans", "特效", version(fansub[0], forced)))
        // 听得懂音轨时只在强制字幕里选
        val other = subtitle(8, "chi", "简体", forced = true, default = true)
        assertEquals(7, pick("zh-Hans", "特效", version(fansub[0], other, forced), audio = 1))
    }

    @Test
    fun `没设首选语言时，在服务器选的那种语言里按关键词换`() {
        assertEquals(3, pick(null, "简日", version(*fansub, default = 2)))
        assertEquals("简繁不同不换", 2, pick(null, "繁日", version(*fansub, default = 2)))
        assertEquals("语言不同不换", 2, pick(null, "日文", version(*fansub, default = 2)))
        assertEquals("已经有靠前的词", 3, pick(null, "简日，特效", version(*fansub, default = 3)))
        assertNull("服务器不显示字幕时不开", pick(null, "简日", version(*fansub)))
        val forced = subtitle(7, "chi", "简日", forced = true)
        assertEquals("强制字幕不当成普通的", 2, pick(null, "简日", version(fansub[0], forced, default = 2)))
    }

    @Test
    fun `为这部剧选过的不看关键词`() {
        val picked = TrackPreference(subtitle = fansub[0].traits())
        val settings = PlaybackSettings(subtitleKeywords = listOf("简日"))
        assertEquals(2, AutomaticTracks(listOf(picked), settings).subtitle(version(*fansub, default = 4), null))
    }

    @Test
    fun `不分大小写和全角半角`() {
        val version = version(subtitle(2, "eng", "Full"), subtitle(3, "eng", "Signs ＆ Songs [SubsPlease]"))
        assertEquals(3, pick("en", "subsplease", version))
        assertEquals(3, pick("en", "ＳＩＧＮＳ &", version))
    }

    @Test
    fun `输入按逗号和顿号拆开，空格留着，重复的和空的去掉`() {
        assertEquals(
            listOf("简日", "Nekomoe kissaten", "特效"),
            SubtitleKeywords.parse(" 简日，Nekomoe kissaten、、特效;nekomoe Kissaten, "),
        )
        assertEquals(emptyList<String>(), SubtitleKeywords.parse(" ， "))
        assertEquals(SubtitleKeywords.MAX_WORDS, SubtitleKeywords.parse((1..50).joinToString(",")).size)
        assertEquals(SubtitleKeywords.MAX_LENGTH, SubtitleKeywords.parse("长".repeat(200)).single().length)
    }
}
