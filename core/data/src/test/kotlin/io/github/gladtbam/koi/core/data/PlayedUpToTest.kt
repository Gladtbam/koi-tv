package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import java.lang.reflect.Proxy
import java.util.Collections
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayedUpToTest {

    private fun season(number: Int, played: Boolean = false) =
        MediaItem(id = "s$number", type = MediaType.SEASON, name = "", seasonNumber = number, played = played)

    private fun episode(season: Int, number: Int, played: Boolean = false) = MediaItem(
        id = "s${season}e$number",
        type = MediaType.EPISODE,
        name = "",
        seriesId = "series",
        seasonId = "s$season",
        seasonNumber = season,
        episodeNumber = number,
        played = played,
    )

    private class Service(
        private val seasons: List<MediaItem>,
        private val episodes: Map<String, List<MediaItem>>,
        private val failing: Set<String> = emptySet(),
    ) : MediaLibraryService by unused() {
        val marked: MutableList<String> = Collections.synchronizedList(mutableListOf<String>())

        override suspend fun seasons(session: Session, seriesId: String) = ServerResult.Success(seasons)

        override suspend fun episodes(session: Session, seriesId: String, seasonId: String) =
            ServerResult.Success(episodes[seasonId].orEmpty())

        override suspend fun setPlayed(session: Session, itemId: String, played: Boolean): ServerResult<Unit> {
            check(played)
            if (itemId in failing) return ServerResult.Failure(ServerError.UNREACHABLE)
            marked += itemId
            return ServerResult.Success(Unit)
        }
    }

    private val seasons = listOf(season(0), season(1, played = true), season(2), season(3), season(4))

    @Test
    fun `前面的季整季标记，这一季标到这一集`() = runTest {
        val service = Service(
            seasons,
            // 特别篇按播出时间插在第 3 季中间
            mapOf("s3" to listOf(episode(3, 1, played = true), episode(0, 5).copy(seasonId = "s0"), episode(3, 2), episode(3, 3), episode(3, 4))),
        )
        assertEquals(ServerResult.Success(Unit), service.markPlayedUpTo(session, episode(3, 3)))
        assertEquals(setOf("s2", "s3e2", "s3e3"), service.marked.toSet())
        assertEquals(3, service.marked.size)
    }

    @Test
    fun `特别篇只标记前面的特别篇`() = runTest {
        val service = Service(seasons, mapOf("s0" to listOf(episode(0, 1), episode(0, 2), episode(0, 3))))
        service.markPlayedUpTo(session, episode(0, 2))
        assertEquals(setOf("s0e1", "s0e2"), service.marked.toSet())
    }

    @Test
    fun `有一项没存上时返回错误`() = runTest {
        val service = Service(seasons, mapOf("s1" to listOf(episode(1, 1), episode(1, 2))), failing = setOf("s1e1"))
        assertEquals(ServerResult.Failure(ServerError.UNREACHABLE), service.markPlayedUpTo(session, episode(1, 2)))
        assertEquals(listOf("s1e2"), service.marked.toList())
    }

    @Test
    fun `列表里没有这一集时一集都不标记`() = runTest {
        val service = Service(seasons, mapOf("s2" to listOf(episode(2, 1))))
        assertEquals(ServerResult.Failure(ServerError.ITEM_NOT_FOUND), service.markPlayedUpTo(session, episode(2, 9)))
        assertEquals(emptyList<String>(), service.marked.toList())
    }

    @Test
    fun `不知道是哪一季的单集和别的类型不能这样标记`() {
        assertTrue(episode(1, 1).canMarkPlayedUpTo)
        assertFalse(episode(1, 1).copy(seasonId = null).canMarkPlayedUpTo)
        assertFalse(season(1).copy(seriesId = "series", seasonId = "s1").canMarkPlayedUpTo)
    }

    private companion object {
        val session = Session(ServerInfo("id", "server", "1", ServerType.JELLYFIN, "http://server"), "user", "name", "token")

        fun unused(): MediaLibraryService = Proxy.newProxyInstance(
            MediaLibraryService::class.java.classLoader,
            arrayOf(MediaLibraryService::class.java),
        ) { _, method, _ -> error("用不到 ${method.name}") } as MediaLibraryService
    }
}
