package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.RemoteSubtitle
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.SubtitleTrack
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteSubtitlesTest {

    private fun subtitle(
        index: Int,
        language: String? = "chi",
        title: String? = null,
        codec: String? = "ass",
        external: Boolean = false,
    ) = SubtitleTrack(
        index = index,
        codec = codec,
        language = language,
        title = title,
        isDefault = false,
        isForced = false,
        isExternal = external,
        isHearingImpaired = false,
    )

    private fun version(vararg subtitles: SubtitleTrack) = MediaVersion(
        id = "v", name = "v", container = "mkv", sizeBytes = null, bitrate = null, video = null,
        audioTracks = emptyList(), subtitleTracks = subtitles.toList(),
        defaultAudioIndex = null, defaultSubtitleIndex = null,
    )

    @Test
    fun `服务器给了新字幕的序号时直接用它`() {
        val before = version(subtitle(2), subtitle(3, language = "jpn"))
        val after =
            version(
                subtitle(2),
                subtitle(3, language = "jpn"),
                subtitle(4, language = "eng", codec = "srt", external = true),
            )

        assertEquals(4, downloadedSubtitle(before, after, newIndex = 4)?.index)
    }

    @Test
    fun `服务器给的序号不在条目里时按多出来的那条找`() {
        val before = version(subtitle(2))
        val after = version(subtitle(2), subtitle(3, language = "eng", codec = "srt", external = true))

        assertEquals(3, downloadedSubtitle(before, after, newIndex = 9)?.index)
    }

    @Test
    fun `外挂字幕排在前面时序号整体后移，按特征认出新的那条`() {
        // Jellyfin 把外挂字幕排在内封的前面：多了一条外挂字幕，原来的序号都往后挪
        val before = version(
            subtitle(2, language = "chi", codec = "srt", external = true),
            subtitle(3, language = "jpn"),
        )
        val after = version(
            subtitle(2, language = "chi", codec = "srt", external = true),
            subtitle(3, language = "eng", codec = "srt", external = true),
            subtitle(4, language = "jpn"),
        )

        val found = downloadedSubtitle(before, after, newIndex = null)
        assertEquals(3, found?.index)
        assertEquals("eng", found?.language)
    }

    @Test
    fun `新字幕和已有的一条特征相同时取原来没有的序号`() {
        val before = version(subtitle(2, codec = "srt", external = true))
        val after = version(
            subtitle(2, codec = "srt", external = true),
            subtitle(3, codec = "srt", external = true),
        )

        assertEquals(3, downloadedSubtitle(before, after, newIndex = null)?.index)
    }

    @Test
    fun `条目里还没有新字幕时返回空`() {
        val before = version(subtitle(2), subtitle(3, language = "jpn"))

        assertNull(downloadedSubtitle(before, before.copy(), newIndex = null))
        assertNull(downloadedSubtitle(before, version(subtitle(2)), newIndex = null))
    }

    @Test
    fun `按文件认出来的字幕排在前面，其余保持服务器的顺序`() {
        fun remote(id: String, hashMatch: Boolean = false) =
            RemoteSubtitle(id = id, name = id, provider = null, format = null, language = null, hashMatch = hashMatch)

        val sorted =
            listOf(remote("a"), remote("b", hashMatch = true), remote("c"), remote("d", hashMatch = true))
                .sortedForDisplay()

        assertEquals(listOf("b", "d", "a", "c"), sorted.map { it.id })
    }

    @Test
    fun `默认按界面语言搜，界面语言不在列表里时搜英文`() {
        assertEquals("chi", SubtitleSearchLanguages.default(Locale.SIMPLIFIED_CHINESE))
        assertEquals("chi", SubtitleSearchLanguages.default(Locale.forLanguageTag("zh-Hant-TW")))
        assertEquals("eng", SubtitleSearchLanguages.default(Locale.US))
        assertEquals("jpn", SubtitleSearchLanguages.default(Locale.JAPAN))
        assertEquals("eng", SubtitleSearchLanguages.default(Locale.forLanguageTag("sv-SE")))
        assertTrue(SubtitleSearchLanguages.codes.all { it.length == 3 })
    }

    @Test
    fun `语言名称按界面语言显示，不认识的代码原样显示`() {
        assertEquals("Japanese", SubtitleSearchLanguages.name("jpn", Locale.US))
        assertEquals("日文", SubtitleSearchLanguages.name("jpn", Locale.TRADITIONAL_CHINESE))
        assertEquals("xyz", SubtitleSearchLanguages.name("xyz", Locale.US))
    }

    @Test
    fun `搜索、下载和等待服务器时不能再选别的`() {
        val sub = RemoteSubtitle(id = "1", name = "x", provider = null, format = null, language = null)
        assertTrue(RemoteSubtitlePhase.Searching.busy)
        assertTrue(RemoteSubtitlePhase.Downloading(sub).busy)
        assertTrue(RemoteSubtitlePhase.Waiting(sub).busy)
        assertFalse(RemoteSubtitlePhase.Done.busy)
        assertFalse(RemoteSubtitlePhase.NotAppeared.busy)
        assertFalse(RemoteSubtitlePhase.DownloadFailed(ServerError.NOT_ALLOWED).busy)
    }
}
