package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import io.github.gladtbam.koi.core.testing.unused
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SeriesOriginalTitlesTest {

    private class Service : MediaLibraryService by unused() {
        val asked = mutableListOf<List<String>>()
        var failing = false

        override suspend fun itemsByIds(session: Session, ids: List<String>): ServerResult<List<MediaItem>> {
            asked += ids
            if (failing) return ServerResult.Failure(ServerError.UNREACHABLE)
            // 没有原名的一部叫 none
            return ServerResult.Success(
                ids.map {
                    MediaItem(
                        it,
                        MediaType.SERIES,
                        "译名",
                        originalTitle = "${session.server.id} $it".takeIf { _ -> it != "none" },
                    )
                },
            )
        }
    }

    private fun session(server: String) =
        Session(ServerInfo(server, server, "1", ServerType.EMBY, "http://$server"), "u", "小明", "token")

    private val service = Service()
    private val home = session("home")
    private val away = session("away")
    private val sessions = FakeSessionRepository(listOf(home, away), active = home)

    private fun TestScope.titles() = SeriesOriginalTitles(service, sessions, this)

    @Test
    fun `同时要的合成一次问，问过的不再问，没有原名的也不再问`() = runTest {
        val titles = titles()
        listOf("a", "b", "none", "a").forEach(titles::need)
        advanceUntilIdle()
        assertEquals(listOf(listOf("a", "b", "none")), service.asked)
        assertEquals(mapOf("a" to "home a", "b" to "home b"), titles.titles.value)

        listOf("a", "none", "c").forEach(titles::need)
        advanceUntilIdle()
        assertEquals(listOf("c"), service.asked.last())
        assertEquals(setOf("a", "b", "c"), titles.titles.value.keys)
    }

    @Test
    fun `没问到的下次再问`() = runTest {
        val titles = titles()
        service.failing = true
        titles.need("a")
        advanceUntilIdle()
        assertEquals(emptyMap<String, String>(), titles.titles.value)

        service.failing = false
        titles.need("a")
        advanceUntilIdle()
        assertEquals(mapOf("a" to "home a"), titles.titles.value)
    }

    @Test
    fun `换了服务器，同样的 ID 也重新问`() = runTest {
        val titles = titles()
        titles.need("a")
        advanceUntilIdle()
        sessions.switchTo(away.key)
        titles.need("a")
        advanceUntilIdle()
        assertEquals(mapOf("a" to "away a"), titles.titles.value)
    }
}
