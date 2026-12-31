package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.testSession
import io.github.gladtbam.koi.core.testing.unused
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** 有同样季号的两季 A、B，后面是第 2 季。服务器总说前后是特别篇，要按季找。 */
class RegularEpisodesTest {
    private val seasons = linkedMapOf("A" to (1 to 1..3), "B" to (1 to 1..3), "C" to (2 to 1..2))

    private val library = object : MediaLibraryService by unused() {
        private val special = ServerResult.Success(MediaItem("sp", MediaType.EPISODE, "特别篇", seasonNumber = 0))

        override suspend fun seasons(session: Session, seriesId: String) = ServerResult.Success(
            seasons.map { (id, season) -> MediaItem(id, MediaType.SEASON, id, seasonNumber = season.first) },
        )

        override suspend fun episodes(session: Session, seriesId: String, seasonId: String) = ServerResult.Success(
            seasons.getValue(seasonId).let { (season, numbers) ->
                numbers.map {
                    MediaItem("$seasonId$it", MediaType.EPISODE, "", seasonNumber = season, episodeNumber = it)
                }
            },
        )

        override suspend fun nextEpisode(session: Session, seriesId: String, episodeId: String) = special

        override suspend fun previousEpisode(session: Session, seriesId: String, episodeId: String) = special
    }

    private suspend fun next(id: String, season: Int, number: Int) =
        library.nextRegularEpisode(testSession, "s", EpisodePosition(id, season, number)).id()

    private suspend fun previous(id: String, season: Int, number: Int) =
        library.previousRegularEpisode(testSession, "s", EpisodePosition(id, season, number)).id()

    private fun ServerResult<MediaItem?>.id() = (this as ServerResult.Success).value?.id

    @Test
    fun `有同样季号的两季时，在它自己那一季里找`() = runTest {
        assertEquals("B3", next("B2", 1, 2))
        assertEquals("B1", previous("B2", 1, 2))
        assertEquals("A3", next("A2", 1, 2))
        assertEquals("A1", previous("A2", 1, 2))
    }

    @Test
    fun `一季放完接着是同样季号的另一季`() = runTest {
        assertEquals("B1", next("A3", 1, 3))
        assertEquals("C1", next("B3", 1, 3))
        assertEquals(null, next("C2", 2, 2))
        assertEquals("B3", previous("C1", 2, 1))
        assertEquals("A3", previous("B1", 1, 1))
        assertEquals(null, previous("A1", 1, 1))
    }

    @Test
    fun `服务器上找不到这一集时按集号找`() = runTest {
        assertEquals("A3", next("换了文件", 1, 2))
        assertEquals("C1", next("换了文件", 1, 3))
        assertEquals("C1", previous("换了文件", 2, 2))
    }
}
