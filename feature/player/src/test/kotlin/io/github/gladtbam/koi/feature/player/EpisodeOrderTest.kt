package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.PartNumber
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.testing.FakePlaybackSettingsRepository
import io.github.gladtbam.koi.core.testing.testSession
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class EpisodeOrderTest {
    private val library = FakeLibrary()
    private val settings = FakePlaybackSettingsRepository(PlaybackSettings(skipSpecials = true))
    private val order = EpisodeOrder(library, settings)

    /** 服务器的顺序：第 1 季第 1 集、两集特别篇、第 2 集，季末又一集特别篇，然后第 2 季。 */
    private val all = listOf(
        item("1x1", 1, 1),
        item("sp1", 0, 1),
        item("sp2", 0, 2),
        item("1x2", 1, 2),
        item("sp3", 0, 3),
        item("2x1", 2, 1),
    )

    init {
        library.nextEpisode = { id -> ServerResult.Success(all.getOrNull(all.indexOfFirst { it.id == id } + 1)) }
        library.previousEpisode = { id -> ServerResult.Success(all.getOrNull(all.indexOfFirst { it.id == id } - 1)) }
        // 问某一季时，排在这一季里的特别篇也列出来
        library.episodesBySeason =
            mapOf(0 to all.filter { it.seasonNumber == 0 }, 1 to all.dropLast(1), 2 to all.takeLast(1))
    }

    private fun item(id: String, season: Int?, number: Int) =
        episode(id).copy(seasonNumber = season, episodeNumber = number)

    private suspend fun next(item: MediaItem) = (order.next(testSession, "s", item) as ServerResult.Success).value?.id

    private suspend fun previous(item: MediaItem) =
        (order.previous(testSession, "s", item) as ServerResult.Success).value?.id

    private fun byId(id: String) = all.first { it.id == id }

    @Test
    fun `打开后正片的前后只算正片，会跨季`() = runTest {
        assertEquals("1x2", next(byId("1x1")))
        assertEquals("2x1", next(byId("1x2")))
        assertEquals(null, next(byId("2x1")))
        assertEquals("1x2", previous(byId("2x1")))
        assertEquals("1x1", previous(byId("1x2")))
        assertEquals(null, previous(byId("1x1")))
    }

    @Test
    fun `没打开时照服务器的顺序`() = runTest {
        settings.update { it.copy(skipSpecials = false) }
        assertEquals("sp1", next(byId("1x1")))
        assertEquals("sp3", previous(byId("2x1")))
    }

    @Test
    fun `自己选了特别篇来看，或者不知道是第几季的，照服务器的顺序`() = runTest {
        assertEquals("sp2", next(byId("sp1")))
        assertEquals("1x2", next(byId("sp2")))
        assertEquals("sp1", previous(byId("sp2")))
        assertEquals("sp1", next(item("1x1", null, 1)))
    }

    @Test
    fun `分段的单集按整集找`() = runTest {
        assertEquals("1x2", next(item("cd2", 1, 1).copy(part = PartNumber("1x1", 2, 2))))
        assertEquals("1x1", previous(item("cd2", 1, 2).copy(part = PartNumber("1x2", 2, 2))))
    }

    @Test
    fun `服务器列不出这一集时，按季号和集号找前后的正片`() = runTest {
        library.nextEpisode = { ServerResult.Success(null) }
        library.previousEpisode = { ServerResult.Success(null) }
        assertEquals("1x2", next(item("换了文件", 1, 1)))
        assertEquals("2x1", next(item("换了文件", 1, 2)))
        assertEquals("1x1", previous(item("换了文件", 1, 2)))
        assertEquals("1x2", previous(item("换了文件", 2, 1)))
    }

    @Test
    fun `连不上服务器时照样是出错，不当作没有了`() = runTest {
        library.nextEpisode = { ServerResult.Failure(ServerError.UNREACHABLE) }
        library.previousEpisode = { ServerResult.Failure(ServerError.UNREACHABLE) }
        assertEquals(ServerResult.Failure(ServerError.UNREACHABLE), order.next(testSession, "s", byId("1x1")))
        assertEquals(ServerResult.Failure(ServerError.UNREACHABLE), order.previous(testSession, "s", byId("1x2")))
    }
}
