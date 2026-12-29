package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.PlaybackPrefetch
import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitle
import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitles
import io.github.gladtbam.koi.core.data.subtitles.SubtitleImport
import io.github.gladtbam.koi.core.data.subtitles.SubtitleItem
import io.github.gladtbam.koi.core.data.subtitles.SubtitleUpload
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.testing.FakePlaybackMemoryRepository
import io.github.gladtbam.koi.core.testing.testSession
import io.github.gladtbam.koi.core.testing.unused
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class SubtitleFilesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val store by lazy { LocalSubtitles(folder.newFolder("store"), io = EmptyCoroutineContext) }
    private val item = SubtitleItem(testSession.server.id, "e1")
    private val chinese = subtitleTrack(3, "chi")
    private val stage =
        stage().apply { playing = playing(version = mediaVersion(listOf(audioTrack(1, "jpn")), listOf(chinese))) }
    private val playing: PlayingItem get() = stage.playing!!
    private val done = mutableListOf<String>()

    private val host = object : SubtitleFiles.Host {
        var subtitle: Int? = 3
        var secondary: Int? = null
        var fail: ((ServerError) -> Unit)? = null

        override fun currentAudio(): Int? = 1

        override fun currentSubtitle(): Int? = subtitle

        override fun currentSecondary(): Int? = secondary

        override fun selectNow(subtitle: Int?) {
            done += "换成 $subtitle"
        }

        override fun closeSecondary() {
            done += "关第二条"
        }

        override fun rematchTracks() {
            done += "重新对应"
        }

        override fun switchSource(
            audio: Int?,
            subtitle: Int,
            secondary: Int?,
            onSuccess: () -> Unit,
            onFailure: ((ServerError) -> Unit)?,
        ) {
            done += "重放 $audio $subtitle $secondary"
            fail = onFailure
        }
    }

    private fun TestScope.files() = SubtitleFiles(
        stage,
        this,
        store,
        RemoteSubtitleFetcher(
            this,
            object : PlaybackService by unused() {},
            FakeLibrary(),
            object : PlaybackPrefetch by unused() {},
            {},
            {},
        ) { _, _ -> },
        TrackChoices(FakePlaybackMemoryRepository(), store, this),
        NoticeBoard(this) {},
        host,
    )

    private suspend fun add(name: String): LocalSubtitle {
        val file = folder.newFile().apply { writeText("1\n00:00:01,000 --> 00:00:02,000\n你好\n") }
        return (store.import(item, name, file) as SubtitleImport.Added).subtitle
    }

    @Test
    fun `传来的字幕加进这一集并换上`() = runTest {
        val added = add("a.srt")
        files().onUploaded(SubtitleUpload(item, listOf(added), emptyList()))
        assertEquals(listOf("重放 1 ${added.trackIndex} null"), done)
        assertEquals(listOf(added), playing.localSubtitles.files)
        assertTrue(playing.version.subtitleTracks.any { it.index == added.trackIndex })
    }

    @Test
    fun `传给别的集的只存着`() = runTest {
        val added = add("a.srt")
        files().onUploaded(SubtitleUpload(SubtitleItem(testSession.server.id, "e2"), listOf(added), emptyList()))
        stage.ui.value = PlayerUiState.Loading
        files().onUploaded(SubtitleUpload(item, listOf(added), emptyList()))
        assertEquals(emptyList<String>(), done)
    }

    @Test
    fun `删掉正在用的那条时换成自动选的，没有别的字幕时第二条也关掉`() = runTest {
        val added = add("a.srt")
        playing.useLocalSubtitles(store.load(item))
        host.subtitle = added.trackIndex
        host.secondary = 3
        files().delete(added)
        advanceUntilIdle()
        assertEquals(listOf("关第二条", "换成 null", "重新对应"), done)
        assertEquals(emptyList<LocalSubtitle>(), store.load(item).files)
        assertEquals(listOf(chinese), playing.version.subtitleTracks)
    }

    @Test
    fun `删掉没在用的那条时，正在用的不变`() = runTest {
        val added = add("a.srt")
        playing.useLocalSubtitles(store.load(item))
        files().delete(added)
        advanceUntilIdle()
        assertEquals(listOf("重新对应"), done)
    }

    @Test
    fun `下载好的字幕换不上时退回原来的版本`() = runTest {
        val old = playing.version
        val downloaded = subtitleTrack(4, "eng", external = true)
        val updated = old.copy(subtitleTracks = old.subtitleTracks + downloaded)
        files().useDownloaded(updated, downloaded)
        assertEquals(updated, playing.version)
        assertEquals(listOf("重放 1 4 null"), done)
        host.fail!!(ServerError.UNREACHABLE)
        assertEquals(old, playing.version)
    }
}
