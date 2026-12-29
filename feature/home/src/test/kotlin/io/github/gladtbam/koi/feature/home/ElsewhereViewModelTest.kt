package io.github.gladtbam.koi.feature.home

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.PlayingElsewhere
import io.github.gladtbam.koi.core.model.RemoteControlService
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import io.github.gladtbam.koi.core.testing.unused
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ElsewhereViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private class Remote : RemoteControlService by unused() {
        var playing: ServerResult<List<PlayingElsewhere>> = ServerResult.Success(emptyList())
        var asked = 0
        var hangs = false
        val stopped = mutableListOf<PlayingElsewhere>()

        override suspend fun playingElsewhere(session: Session): ServerResult<List<PlayingElsewhere>> {
            asked++
            if (hangs) awaitCancellation()
            return playing
        }

        override suspend fun stopElsewhere(session: Session, playing: PlayingElsewhere): ServerResult<Unit> {
            stopped += playing
            return ServerResult.Success(Unit)
        }
    }

    private class Library(private val service: FakeMediaLibraryService = FakeMediaLibraryService()) :
        MediaLibraryService by service {
        val requested = mutableListOf<List<String>>()
        override suspend fun itemsByIds(session: Session, ids: List<String>): ServerResult<List<MediaItem>> {
            requested += ids
            return service.itemsByIds(session, ids)
        }
    }

    private val remote = Remote()
    private val library = Library()
    private val viewModel by lazy { ElsewhereViewModel(FakeSessionRepository(), remote, library) }

    private fun phone(
        position: Long = 60_000,
        item: String = "e1",
        session: String = "phone",
        canStop: Boolean = true,
    ) = PlayingElsewhere(session, "Pixel 9", item, position, canStop)

    private fun playing(vararg all: PlayingElsewhere) {
        remote.playing = ServerResult.Success(all.toList())
    }

    @Test
    fun `首页显示着时隔一会儿问一次，不显示时不问`() = runTest {
        playing(phone())
        runCurrent()
        assertEquals(0, remote.asked)
        val shown = launch { viewModel.items.collect {} }
        runCurrent()
        assertEquals(listOf("e1"), viewModel.items.value.map { it.item.id })
        playing(phone(position = 75_000))
        advanceTimeBy(15_001)
        assertEquals(75_000L, viewModel.items.value.single().playing.positionMillis)
        assertEquals("片名只读一次", listOf(listOf("e1")), library.requested)
        shown.cancel()
        runCurrent()
        val asked = remote.asked
        advanceTimeBy(60_000)
        assertEquals(asked, remote.asked)
    }

    @Test
    fun `没问到时照原来的显示，停了就去掉，最多显示两台`() = runTest {
        playing(phone())
        val shown = launch { viewModel.items.collect {} }
        runCurrent()
        remote.playing = ServerResult.Failure(ServerError.UNREACHABLE)
        advanceTimeBy(15_001)
        assertEquals(1, viewModel.items.value.size)
        playing(phone(session = "a"), phone(session = "b"), phone(session = "c"))
        advanceTimeBy(15_000)
        assertEquals(listOf("a", "b"), viewModel.items.value.map { it.playing.sessionId })
        playing()
        advanceTimeBy(15_000)
        assertTrue(viewModel.items.value.isEmpty())
        shown.cancel()
    }

    @Test
    fun `接着看时按最新的位置，并让那台设备停下`() = runTest {
        playing(phone(position = 95_000))
        assertEquals(PlaybackRequest("e1", startPositionMillis = 95_000), viewModel.takeOver(phone()))
        assertEquals(listOf(phone(position = 95_000)), remote.stopped)
    }

    @Test
    fun `那台设备已经接着放下一集时，从下一集接着看`() = runTest {
        playing(phone(item = "e2", position = 5_000), phone(item = "e1", session = "web"))
        assertEquals(PlaybackRequest("e2", startPositionMillis = 5_000), viewModel.takeOver(phone()))
        assertEquals(listOf(phone(item = "e2", position = 5_000)), remote.stopped)
    }

    @Test
    fun `那台设备已经停了或者不能遥控时，不让它停`() = runTest {
        assertEquals(PlaybackRequest("e1", startPositionMillis = 60_000), viewModel.takeOver(phone()))
        playing(phone(canStop = false))
        assertEquals(PlaybackRequest("e1", startPositionMillis = 60_000), viewModel.takeOver(phone(canStop = false)))
        assertTrue(remote.stopped.isEmpty())
    }

    @Test
    fun `服务器不回应时不一直等`() = runTest {
        remote.hangs = true
        assertEquals("e1", viewModel.takeOver(phone()).itemId)
        assertEquals(listOf(phone()), remote.stopped)
        assertEquals(2_000L, currentTime)
    }
}
