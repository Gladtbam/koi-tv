package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.PlaybackPrefetch
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.RemoteSubtitle
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.SubtitleTrack
import io.github.gladtbam.koi.core.testing.unused
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RemoteSubtitleFetcherTest {
    private class Server : PlaybackService by unused() {
        var found: ServerResult<List<RemoteSubtitle>> = ServerResult.Success(emptyList())
        var downloaded: ServerResult<Int?> = ServerResult.Success(null)
        val searches = mutableListOf<String>()
        val downloads = mutableListOf<String>()

        override suspend fun searchRemoteSubtitles(
            session: Session,
            itemId: String,
            version: MediaVersion,
            language: String,
        ) = found.also {
            searches += language
            delay(100)
        }

        override suspend fun downloadRemoteSubtitle(
            session: Session,
            itemId: String,
            version: MediaVersion,
            subtitleId: String,
        ) = downloaded.also {
            downloads += subtitleId
            delay(100)
        }
    }

    private class Prefetch : PlaybackPrefetch by unused() {
        val forgotten = mutableListOf<String>()

        override fun forget(session: Session, itemId: String) {
            forgotten += itemId
        }
    }

    private val server = Server()
    private val library = FakeLibrary()
    private val prefetch = Prefetch()
    private var shown: RemoteSubtitleSearch? = null
    private var expired = 0
    private val downloaded = mutableListOf<SubtitleTrack>()

    private fun fetcher(scope: CoroutineScope) = RemoteSubtitleFetcher(
        scope,
        server,
        library,
        prefetch,
        onChange = { shown = it },
        onSessionExpired = { expired++ },
        onDownloaded = { _, track -> downloaded += track },
    )

    private val chinese = subtitleTrack(3, "chi")
    private val added = subtitleTrack(4, "eng", external = true)
    private val before = mediaVersion(subtitles = listOf(chinese))
    private val after = mediaVersion(subtitles = listOf(chinese, added))
    private val playing = playing(version = before)
    private val result = remote("r1")

    private fun remote(id: String, hashMatch: Boolean = false) =
        RemoteSubtitle(id = id, name = id, provider = null, format = "srt", language = "eng", hashMatch = hashMatch)

    private fun show(version: MediaVersion) {
        library.details["e1"] = ServerResult.Success(itemDetail(playing.item, version))
    }

    @Test
    fun `搜到的按文件匹配的排在前面，出错时说明原因`() = runTest {
        server.found = ServerResult.Success(listOf(remote("a"), remote("b", hashMatch = true)))
        val fetcher = fetcher(this)
        fetcher.search(playing, "eng")
        assertEquals(RemoteSubtitlePhase.Searching, shown?.phase)
        advanceUntilIdle()
        assertEquals(RemoteSubtitlePhase.Done, shown?.phase)
        assertEquals(listOf("b", "a"), shown?.results?.map { it.id })

        server.found = ServerResult.Failure(ServerError.UNREACHABLE)
        fetcher.search(playing, "jpn")
        advanceUntilIdle()
        assertEquals(RemoteSubtitlePhase.SearchFailed(ServerError.UNREACHABLE), shown?.phase)
        assertEquals("jpn", shown?.language)
    }

    @Test
    fun `登录失效时交给播放页退出账号`() = runTest {
        server.found = ServerResult.Failure(ServerError.SESSION_EXPIRED)
        fetcher(this).search(playing, "eng")
        advanceUntilIdle()
        assertEquals(1, expired)
    }

    @Test
    fun `下载后等新字幕出现在条目里，再交给播放页换上`() = runTest {
        show(before)
        val fetcher = fetcher(this)
        fetcher.search(playing, "eng")
        advanceUntilIdle()
        fetcher.download(playing, result)
        assertEquals(RemoteSubtitlePhase.Downloading(result), shown?.phase)
        advanceTimeBy(3_000)
        assertEquals(RemoteSubtitlePhase.Waiting(result), shown?.phase)
        // 详情页记着的那份没有新字幕，已经丢掉
        assertEquals(listOf("e1"), prefetch.forgotten)
        assertTrue(downloaded.isEmpty())

        show(after)
        advanceUntilIdle()
        assertEquals(listOf(added), downloaded)
        fetcher.clear()
        assertNull(shown)
    }

    @Test
    fun `等了 20 秒还没出现就说明，不一直等`() = runTest {
        show(before)
        val fetcher = fetcher(this)
        fetcher.search(playing, "eng")
        advanceUntilIdle()
        val start = currentTime
        fetcher.download(playing, result)
        advanceUntilIdle()
        assertEquals(RemoteSubtitlePhase.NotAppeared, shown?.phase)
        assertEquals(20_100L, currentTime - start)
        assertTrue(downloaded.isEmpty())
    }

    @Test
    fun `下载时不能再搜、再下载；换了一集就不等了`() = runTest {
        show(before)
        val fetcher = fetcher(this)
        // 还没搜过，没有可下载的
        fetcher.download(playing, result)
        assertTrue(server.downloads.isEmpty())
        fetcher.search(playing, "eng")
        advanceUntilIdle()
        fetcher.download(playing, result)
        runCurrent()
        fetcher.search(playing, "jpn")
        fetcher.download(playing, remote("r2"))
        runCurrent()
        assertEquals(listOf("eng"), server.searches)
        assertEquals(listOf("r1"), server.downloads)

        fetcher.clear()
        show(after)
        advanceUntilIdle()
        assertNull(shown)
        assertTrue(downloaded.isEmpty())
    }

    @Test
    fun `下载失败、换不上时说明原因`() = runTest {
        server.downloaded = ServerResult.Failure(ServerError.NOT_ALLOWED)
        val fetcher = fetcher(this)
        fetcher.search(playing, "eng")
        advanceUntilIdle()
        fetcher.download(playing, result)
        advanceUntilIdle()
        assertEquals(RemoteSubtitlePhase.DownloadFailed(ServerError.NOT_ALLOWED), shown?.phase)
        fetcher.switchFailed(ServerError.TRANSCODE_NOT_ALLOWED)
        assertEquals(RemoteSubtitlePhase.SwitchFailed(ServerError.TRANSCODE_NOT_ALLOWED), shown?.phase)
    }
}
