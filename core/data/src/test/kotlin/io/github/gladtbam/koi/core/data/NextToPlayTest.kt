package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.FakeRewatchRepository
import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import io.github.gladtbam.koi.core.testing.unused
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NextToPlayTest {

    private fun episode(season: Int, number: Int, played: Boolean = false) = MediaItem(
        id = "$season-$number",
        type = MediaType.EPISODE,
        name = "$number",
        seriesId = "a",
        seasonId = "s$season",
        seasonNumber = season,
        episodeNumber = number,
        played = played,
    )

    private val series = MediaItem(id = "a", type = MediaType.SERIES, name = "剧")
    private fun season(number: Int) =
        MediaItem(id = "s$number", type = MediaType.SEASON, name = "", seriesId = "a", seasonNumber = number)

    private val library = object : MediaLibraryService by unused() {
        var nextUp: ServerResult<MediaItem?> = ServerResult.Success(null)
        var all = listOf(episode(1, 1, played = true), episode(1, 2), episode(2, 1), episode(2, 2))
        var wait = 0L

        override suspend fun seriesNextUp(session: Session, seriesId: String) = nextUp.also { delay(wait) }
        override suspend fun seasons(session: Session, seriesId: String) =
            ServerResult.Success(all.mapNotNull { it.seasonNumber }.distinct().map(::season))

        override suspend fun episodes(session: Session, seriesId: String, seasonId: String) =
            ServerResult.Success(all.filter { it.seasonId == seasonId })

        override suspend fun itemsByIds(session: Session, ids: List<String>) =
            ServerResult.Success(all.filter { it.id in ids })
    }
    private val sessions = FakeSessionRepository()
    private val rewatches =
        Rewatches(
            FakeRewatchRepository(),
            sessions,
            library,
            PlaybackEvents(),
            CoroutineScope(Dispatchers.Unconfined),
        ) { 0 }
    private val subject = NextToPlay(sessions, library, rewatches)

    @Test
    fun `电影和单集就是它自己，不问服务器`() = runTest {
        library.nextUp = ServerResult.Failure(ServerError.UNREACHABLE)
        val film = MediaItem(id = "m", type = MediaType.MOVIE, name = "", resumePositionMillis = 5)
        assertEquals(film, subject.of(film))
        assertEquals("1-2", subject.of(episode(1, 2))?.id)
    }

    @Test
    fun `剧集放接下来该看的，没看过的从第一集开始，正在重看的放重看的`() = runTest {
        assertEquals("1-1", subject.of(series)?.id)
        library.nextUp = ServerResult.Success(episode(2, 1))
        assertEquals("2-1", subject.of(series)?.id)
        rewatches.start("a")
        assertEquals("1-1", subject.of(series)?.id)
    }

    @Test
    fun `一季里没有接下来该看的那一集时，放这一季没看过的第一集`() = runTest {
        library.nextUp = ServerResult.Success(episode(2, 2))
        assertEquals("2-2", subject.of(season(2))?.id)
        assertEquals("1-2", subject.of(season(1))?.id)
        library.all = library.all.map { it.copy(played = true) }
        assertEquals("1-1", subject.of(season(1))?.id)
    }

    @Test
    fun `读不到、服务器很久没回应时不猜`() = runTest {
        library.nextUp = ServerResult.Failure(ServerError.UNREACHABLE)
        assertNull(subject.of(series))
        library.nextUp = ServerResult.Success(episode(2, 1))
        library.wait = 60_000
        assertNull(subject.of(series))
    }

    @Test
    fun `令牌失效时退出登录`() = runTest {
        library.nextUp = ServerResult.Failure(ServerError.SESSION_EXPIRED)
        assertNull(subject.of(series))
        assertNull(sessions.active)
    }
}
