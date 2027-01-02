package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PartNumber
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.FakeRewatchRepository
import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import io.github.gladtbam.koi.core.testing.testSession
import io.github.gladtbam.koi.core.testing.unused
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RewatchesTest {

    private fun episode(season: Int, number: Int, series: String = "a") = MediaItem(
        id = "$series-$season-$number",
        type = MediaType.EPISODE,
        name = "第 $number 集",
        seriesId = series,
        seasonNumber = season,
        episodeNumber = number,
        played = true,
    )

    /** 一部剧各集，服务器把特别篇排在最前。 */
    private val library = object : MediaLibraryService by unused() {
        val series = mutableMapOf("a" to listOf(episode(0, 1), episode(1, 1), episode(1, 2), episode(2, 1)))
        var nextUp: List<MediaItem> = emptyList()
        var error: ServerError? = null

        /** 服务器说后面没有了，比如 Emby 只往后看几集。 */
        var nextUnknown = false

        private fun <T> result(value: () -> T?): ServerResult<T> {
            error?.let { return ServerResult.Failure(it) }
            return value()?.let { ServerResult.Success(it) } ?: ServerResult.Failure(ServerError.ITEM_NOT_FOUND)
        }

        override suspend fun nextUp(session: Session, limit: Int, since: Instant?) = result { nextUp }

        override suspend fun itemsByIds(session: Session, ids: List<String>) =
            result { series.values.flatten().filter { it.id in ids } }

        override suspend fun seasons(session: Session, seriesId: String) = result {
            series[seriesId]?.map { it.seasonNumber }?.distinct()?.map { number ->
                MediaItem(
                    id = "$seriesId-$number",
                    type = MediaType.SEASON,
                    name = "第 $number 季",
                    seasonNumber = number,
                )
            }
        }

        override suspend fun episodes(session: Session, seriesId: String, seasonId: String) =
            result { series[seriesId]?.filter { "$seriesId-${it.seasonNumber}" == seasonId } }

        override suspend fun nextEpisode(
            session: Session,
            seriesId: String,
            episodeId: String,
        ): ServerResult<MediaItem?> {
            error?.let { return ServerResult.Failure(it) }
            val all = series[seriesId] ?: return ServerResult.Failure(ServerError.ITEM_NOT_FOUND)
            val index = all.indexOfFirst { it.id == episodeId }
            return ServerResult.Success(if (nextUnknown || index < 0) null else all.getOrNull(index + 1))
        }
    }

    private val store = FakeRewatchRepository()
    private val sessions = FakeSessionRepository()
    private val events = PlaybackEvents()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private var now = TimeUnit.DAYS.toMillis(100)
    private val rewatches = Rewatches(store, sessions, library, events, scope) { now }
    private val changed = mutableListOf<String>()

    init {
        scope.launch { events.userDataChanged.collect { changed += it } }
    }

    private suspend fun stored() = store.rewatches(testSession.key).first()

    private suspend fun next(series: String = "a") =
        (rewatches.next(testSession, series) as ServerResult.Success).value?.id

    private suspend fun nextUp(since: Long? = null) =
        (rewatches.nextUp(testSession, 12, since?.let(Instant::ofEpochMilli)) as ServerResult.Success).value.map {
            it.id
        }

    @Test
    fun `从第一集正片开始，看完一集接着是下一集，跨到下一季`() = runTest {
        assertEquals("a-1-1", (rewatches.start("a") as ServerResult.Success).value.id)
        assertEquals(listOf("a"), changed)
        assertEquals("a-1-1", next())

        rewatches.played(testSession, episode(1, 1), finished = false)
        assertEquals("a-1-1", next())
        rewatches.played(testSession, episode(1, 1), finished = true)
        assertEquals("a-1-2", next())
        rewatches.played(testSession, episode(1, 2), finished = true)
        assertEquals("a-2-1", next())
    }

    @Test
    fun `最近放的那一集说了算，跳着看也行，特别篇不算`() = runTest {
        rewatches.start("a")
        rewatches.played(testSession, episode(2, 1), finished = false)
        assertEquals("a-2-1", next())
        rewatches.played(testSession, episode(1, 1), finished = true)
        assertEquals("a-1-2", next())
        rewatches.played(testSession, episode(0, 1), finished = true)
        assertEquals("a-1-2", next())
    }

    @Test
    fun `看完最后一集就结束，后来加了新的一集也不再出现`() = runTest {
        rewatches.start("a")
        rewatches.played(testSession, episode(2, 1), finished = true)
        assertNull(next())
        assertEquals(emptyList<Rewatch>(), stored())

        library.series["a"] = library.series.getValue("a") + episode(2, 2)
        assertNull(next())
    }

    @Test
    fun `看的时候加了新的一集，接着就是它`() = runTest {
        rewatches.start("a")
        rewatches.played(testSession, episode(2, 1), finished = true)
        library.series["a"] = library.series.getValue("a") + episode(2, 2)
        assertEquals("a-2-2", next())
    }

    @Test
    fun `服务器说没有下一集时按季再找一遍`() = runTest {
        rewatches.start("a")
        library.nextUnknown = true
        rewatches.played(testSession, episode(1, 2), finished = true)
        assertEquals("a-2-1", next())
    }

    @Test
    fun `看完两集合成的一个文件，拆成单集后接着是第三集`() = runTest {
        rewatches.start("a")
        rewatches.played(testSession, episode(1, 1).copy(id = "both", lastEpisodeNumber = 2), finished = true)
        library.series["a"] = listOf(episode(1, 1), episode(1, 2), episode(1, 3))
        assertEquals("a-1-3", next())

        // 反过来，拆开的两集合成了一个文件
        rewatches.played(testSession, episode(1, 2), finished = false)
        library.series["a"] = listOf(episode(1, 1).copy(id = "both", lastEpisodeNumber = 2), episode(1, 3))
        assertEquals("both", next())
    }

    @Test
    fun `记着的那一集换了文件时按集号找，删掉了就用后面的`() = runTest {
        rewatches.start("a")
        rewatches.played(testSession, episode(1, 2), finished = false)
        library.series["a"] = listOf(episode(1, 1), episode(1, 2).copy(id = "new"), episode(2, 1))
        assertEquals("new", next())

        rewatches.played(testSession, episode(1, 2), finished = false)
        library.series["a"] = listOf(episode(1, 1), episode(2, 1))
        assertEquals("a-2-1", next())
    }

    @Test
    fun `剧删掉了就结束，连不上服务器时还记着`() = runTest {
        rewatches.start("a")
        library.error = ServerError.UNREACHABLE
        assertEquals(ServerResult.Failure(ServerError.UNREACHABLE), rewatches.next(testSession, "a"))
        assertEquals(1, stored().size)

        library.error = null
        library.series.clear()
        assertNull(next())
        assertEquals(emptyList<Rewatch>(), stored())
    }

    @Test
    fun `分段的单集记第一段`() = runTest {
        rewatches.start("a")
        val second = episode(1, 2).let { it.copy(id = "part-2", part = PartNumber(it.id, 2, 2)) }
        rewatches.played(testSession, second, finished = true)
        assertEquals("a-1-2", stored().single().episodeId)
        assertEquals("a-2-1", next())
    }

    @Test
    fun `很久没在这里重看的不列，在手机上接着看了的列服务器给的`() = runTest {
        rewatches.start("a")
        val started = now
        now += TimeUnit.DAYS.toMillis(100)
        val since = now - TimeUnit.DAYS.toMillis(90)
        assertEquals(emptyList<String>(), nextUp(since))
        // 服务器说最近看过
        library.nextUp = listOf(episode(2, 1))
        assertEquals(listOf("a-2-1"), nextUp(since))
        // 不限时间时只列重看的那一集
        assertEquals(listOf("a-1-1"), nextUp())
        assertEquals(listOf("a-1-1"), nextUp(since = started))
    }

    @Test
    fun `没在重看的剧放了也不记`() = runTest {
        rewatches.played(testSession, episode(1, 1), finished = true)
        assertEquals(emptyList<Rewatch>(), stored())
        assertNull(next())
    }

    @Test
    fun `停止以后不再出现`() = runTest {
        rewatches.start("a")
        rewatches.stop("a")
        assertEquals(emptyList<Rewatch>(), stored())
        assertEquals(listOf("a", "a"), changed)
    }

    @Test
    fun `首页一部剧只有一张卡片，看了一半的不列，读不到时只有服务器给的`() = runTest {
        library.nextUp = listOf(episode(5, 1, "b"), episode(2, 9, "a"))
        assertEquals(listOf("b-5-1", "a-2-9"), nextUp())

        rewatches.start("a")
        assertEquals(listOf("a-1-1", "b-5-1"), nextUp())

        library.series["a"] = library.series.getValue("a").map {
            if (it.id == "a-1-1") it.copy(resumePositionMillis = 60_000) else it
        }
        assertEquals(listOf("b-5-1"), nextUp())
    }

    @Test
    fun `很久没接着看的排到最后`() = runTest {
        library.nextUp = listOf(episode(5, 1, "b"))
        rewatches.start("a")
        now += TimeUnit.DAYS.toMillis(15)
        assertEquals(listOf("b-5-1", "a-1-1"), nextUp())
    }

    @Test
    fun `一集正片都没有时不能开始`() = runTest {
        library.series["a"] = listOf(episode(0, 1))
        assertEquals(ServerResult.Failure(ServerError.ITEM_NOT_FOUND), rewatches.start("a"))
        assertEquals(emptyList<Rewatch>(), stored())
        assertNotNull(sessions.activeSession.first())
    }
}
