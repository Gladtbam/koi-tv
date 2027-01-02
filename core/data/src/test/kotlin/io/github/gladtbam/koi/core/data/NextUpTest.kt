package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.FakeDroppedSeriesRepository
import io.github.gladtbam.koi.core.testing.FakeRewatchRepository
import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import io.github.gladtbam.koi.core.testing.testSession
import io.github.gladtbam.koi.core.testing.unused
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NextUpTest {

    private fun episode(series: String, number: Int, id: String = "$series$number") = MediaItem(
        id = id,
        type = MediaType.EPISODE,
        name = "第 $number 集",
        seriesId = series,
        seasonNumber = 1,
        episodeNumber = number,
    )

    private val library = object : MediaLibraryService by unused() {
        var nextUp: ServerResult<List<MediaItem>> = ServerResult.Success(emptyList())
        val limits = mutableListOf<Int>()

        var since: Instant? = null

        override suspend fun nextUp(session: Session, limit: Int, since: Instant?): ServerResult<List<MediaItem>> {
            limits += limit
            this.since = since
            return (nextUp as? ServerResult.Success)?.let { ServerResult.Success(it.value.take(limit)) } ?: nextUp
        }
    }
    private val store = FakeDroppedSeriesRepository()
    private val sessions = FakeSessionRepository()
    private val events = PlaybackEvents()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val nextUp =
        NextUp(
            store,
            Rewatches(FakeRewatchRepository(), sessions, library, events, scope) { 0 },
            sessions,
            events,
            scope,
        )

    private fun server(vararg episodes: MediaItem) {
        library.nextUp = ServerResult.Success(episodes.toList())
    }

    private suspend fun ids(limit: Int = 12) =
        (nextUp.get(testSession, limit) as ServerResult.Success).value.map { it.id }

    private fun dropped() = store.accounts.value[testSession.key].orEmpty().map { it.seriesId }

    @Test
    fun `移出的剧不再列出，页面马上刷新，也不会少列几部`() = runTest {
        val changed = mutableListOf<String>()
        val watching = scope.launch { events.userDataChanged.collect { changed += it } }
        server(episode("a", 5), episode("b", 2), episode("c", 1))
        assertEquals(listOf("a5", "b2"), ids(limit = 2))
        nextUp.drop(episode("a", 5))
        assertEquals(listOf("a"), changed)
        assertEquals(listOf("b2", "c1"), ids(limit = 2))
        assertEquals(listOf(2, 3), library.limits)
        watching.cancel()
    }

    @Test
    fun `不列很久没看的剧时，由服务器按时间去掉`() = runTest {
        val since = Instant.ofEpochSecond(1_000)
        server(episode("a", 1))
        nextUp.get(testSession, 12, since)
        assertEquals(since, library.since)
        nextUp.drop(episode("b", 1))
        nextUp.get(testSession, 12, since)
        assertEquals("移出过剧的时候也一样", since, library.since)
        nextUp.get(testSession, 12)
        assertEquals(null, library.since)
    }

    @Test
    fun `移出以后改了主意，重新列出，页面马上刷新`() = runTest {
        server(episode("a", 3), episode("b", 5))
        nextUp.drop(episode("a", 3))
        nextUp.drop(episode("b", 5))
        val refreshed = mutableListOf<RefreshCause>()
        val job = scope.launch { events.refreshes.collect { refreshed += it } }
        nextUp.restore("a")
        assertEquals(listOf("a3"), ids())
        assertEquals(listOf("b"), dropped())
        assertEquals(1, refreshed.size)
        job.cancel()
    }

    @Test
    fun `又看了一集、服务器改列后一集时恢复，以后也不再去掉`() = runTest {
        nextUp.drop(episode("a", 5))
        server(episode("a", 6))
        assertEquals(listOf("a6"), ids())
        assertTrue(dropped().isEmpty())
        server(episode("a", 5))
        assertEquals(listOf("a5"), ids())
    }

    @Test
    fun `服务器上换了文件、还是那一集时照样不列`() = runTest {
        nextUp.drop(episode("a", 5))
        server(episode("a", 5, id = "new-file"))
        assertTrue(ids().isEmpty())
        assertEquals(listOf("a"), dropped())
    }

    @Test
    fun `没有集号的只按 ID 认`() {
        val dropped = DroppedSeries("a", "x", seasonNumber = null, episodeNumber = null)
        val unnumbered = episode("a", 1).copy(seasonNumber = null, episodeNumber = null)
        assertTrue(dropped.isStillAt(unnumbered.copy(id = "x")))
        assertEquals(false, dropped.isStillAt(unnumbered.copy(id = "y")))
    }

    @Test
    fun `没读到时不当成恢复了`() = runTest {
        nextUp.drop(episode("a", 5))
        library.nextUp = ServerResult.Failure(ServerError.UNREACHABLE)
        assertEquals(ServerResult.Failure(ServerError.UNREACHABLE), nextUp.get(testSession, 12))
        assertEquals(listOf("a"), dropped())
    }

    @Test
    fun `按账号分别记，太多时忘掉最早的，写进文件再读回来不变`() = runTest {
        fun series(number: Int) = DroppedSeries("s$number", "e$number", 1, number)
        val many = (0..StoredDroppedSeries.LIMIT).map(::series)
        val stored = StoredDroppedSeries().with("a", many).with("b", listOf(series(1)))
        assertEquals(many.drop(1), stored.accounts.getValue("a"))
        assertEquals(setOf("b"), stored.with("a", emptyList()).accounts.keys)
        val bytes = ByteArrayOutputStream().also { StoredDroppedSeriesSerializer.writeTo(stored, it) }.toByteArray()
        assertEquals(stored, StoredDroppedSeriesSerializer.readFrom(ByteArrayInputStream(bytes)))
    }
}
