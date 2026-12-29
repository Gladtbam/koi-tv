package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.PlaybackReport
import io.github.gladtbam.koi.core.model.QueuedItem
import io.github.gladtbam.koi.core.model.SubtitleTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class JellyfinPlaybackServiceTest {

    private val baseUrl = "http://nas:8096/"
    private val authorization = "MediaBrowser Client=\"Koi\", Token=\"secret-token\""

    private fun subtitle(index: Int, codec: String, external: Boolean) = SubtitleTrack(
        index = index,
        codec = codec,
        language = "chi",
        title = null,
        isDefault = false,
        isForced = false,
        isExternal = external,
        isHearingImpaired = false,
    )

    private val version = MediaVersion(
        id = "abc123", name = "4K", container = "mkv", sizeBytes = null, bitrate = null, video = null,
        audioTracks = emptyList(),
        subtitleTracks = listOf(
            subtitle(3, "ass", external = false),
            subtitle(4, "ass", external = true),
            subtitle(5, "subrip", external = true),
            subtitle(6, "pgssub", external = true),
            subtitle(7, "dvdsub", external = true),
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
    fun `报告进度时带上播放队列，没变时只说放到了哪一个`() {
        val a = "7289ed1e-788a-ffa6-b5ed-5f4690d32ff4"
        val b = "125f5538-50d9-afe7-0e30-ec0ba924b74e"
        val queue = listOf(QueuedItem(0, a), QueuedItem(1, b))
        val report = PlaybackReport(
            itemId = b, mediaSourceId = "abc123", playSessionId = "p", positionMillis = 1_000, isPaused = false,
            audioStreamIndex = null, subtitleStreamIndex = null, queuedItem = queue[1], queue = queue,
        )
        val started = report.toStartInfo()
        assertEquals(listOf(a, b), started.nowPlayingQueue?.map { it.id.toString() })
        assertEquals("playlistItem1", started.playlistItemId)
        assertEquals(started.playlistItemId, started.nowPlayingQueue?.last()?.playlistItemId)
        assertEquals(10_000_000L, started.positionTicks)

        val progress = report.copy(queue = null).toProgressInfo()
        assertNull(progress.nowPlayingQueue)
        assertEquals("playlistItem1", progress.playlistItemId)
    }

    @Test
    fun `只列出外挂字幕，按原格式请求，PGS 请求 sup`() {
        val subtitles = directPlaySource(baseUrl, "item-1", version, authorization).externalSubtitles

        // VobSub 不支持，不列出
        assertEquals(listOf(4, 5, 6), subtitles.map { it.index })
        assertEquals("http://nas:8096/Videos/item-1/abc123/Subtitles/4/Stream.ass", subtitles[0].url)
        assertEquals("srt", subtitles[1].format)
        assertEquals("http://nas:8096/Videos/item-1/abc123/Subtitles/6/Stream.sup", subtitles[2].url)
    }
}
