package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.SubtitleTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class JellyfinPlaybackServiceTest {

    private val baseUrl = "http://nas:8096/"
    private val authorization = "MediaBrowser Client=\"Koi\", Token=\"secret-token\""

    private fun subtitle(index: Int, codec: String, external: Boolean) = SubtitleTrack(
        index = index, codec = codec, language = "chi", title = null,
        isDefault = false, isForced = false, isExternal = external, isHearingImpaired = false,
    )

    private val version = MediaVersion(
        id = "abc123", name = "4K", container = "mkv", sizeBytes = null, bitrate = null, video = null,
        audioTracks = emptyList(),
        subtitleTracks = listOf(
            subtitle(3, "ass", external = false),
            subtitle(4, "ass", external = true),
            subtitle(5, "subrip", external = true),
            subtitle(6, "pgssub", external = true),
        ),
        defaultAudioIndex = null,
        defaultSubtitleIndex = null,
    )

    @Test
    fun `直接播放原文件，令牌放在请求头里`() {
        val source = directPlaySource(baseUrl, "item-1", version, authorization)

        assertEquals("http://nas:8096/Videos/item-1/stream?static=true&mediaSourceId=abc123", source.url)
        assertFalse(source.url.contains("secret-token"))
        assertEquals(authorization, source.headers["Authorization"])
        // 日志里不能出现令牌
        assertFalse(source.toString().contains("secret-token"))
    }

    @Test
    fun `只列出外挂的文字字幕，按原格式请求`() {
        val subtitles = directPlaySource(baseUrl, "item-1", version, authorization).externalSubtitles

        assertEquals(listOf(4, 5), subtitles.map { it.index })
        assertEquals("http://nas:8096/Videos/item-1/abc123/Subtitles/4/Stream.ass", subtitles[0].url)
        assertEquals("srt", subtitles[1].format)
    }
}
