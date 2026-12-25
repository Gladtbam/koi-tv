package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.unused
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeSuggestionsTest {

    private val koi = Session(
        ServerInfo("server-1", "家里的服务器", "10.11.0", ServerType.JELLYFIN, "http://192.168.1.10:8096"),
        userId = "user-1",
        userName = "koi",
        accessToken = "token-1",
    )

    /** 每次推荐都是另一批：a1、a2，b1、b2…… */
    private class Service : MediaLibraryService by unused() {
        var batches = 0
        var failing = false
        val played = mutableSetOf<String>()

        override suspend fun suggestions(session: Session, limit: Int): ServerResult<List<MediaItem>> {
            if (failing) return ServerResult.Failure(ServerError.UNREACHABLE)
            val batch = 'a' + batches++
            return ServerResult.Success(listOf(item("${batch}1"), item("${batch}2")))
        }

        override suspend fun itemsByIds(session: Session, ids: List<String>): ServerResult<List<MediaItem>> =
            ServerResult.Success(ids.map(::item))

        private fun item(id: String) = MediaItem(id = id, type = MediaType.MOVIE, name = id, played = id in played)
    }

    private val service = Service()
    private var clock = 0L

    private fun ids(result: ServerResult<List<MediaItem>>) = (result as ServerResult.Success).value.map { it.id }

    @Test
    fun `刷新时还是同一批，看过的去掉，过几个小时才换`() = runTest {
        val suggestions = HomeSuggestions(service, backgroundScope) { clock }
        assertEquals(listOf("a1", "a2"), ids(suggestions.get(koi)))

        service.played += "a1"
        assertEquals(listOf("a2"), ids(suggestions.get(koi)))
        assertEquals(1, service.batches)

        clock += HomeSuggestions.CACHE_MS
        assertEquals(listOf("b1", "b2"), ids(suggestions.get(koi)))
    }

    @Test
    fun `别处引起的刷新过了时间也不换一批`() = runTest {
        val suggestions = HomeSuggestions(service, backgroundScope) { clock }
        suggestions.get(koi)
        clock += HomeSuggestions.CACHE_MS * 2
        service.played += "a2"
        assertEquals(listOf("a1"), ids(suggestions.get(koi, keepBatch = true)))
        assertEquals(listOf("b1", "b2"), ids(suggestions.get(koi)))
    }

    @Test
    fun `读取失败不留，下次再要`() = runTest {
        val suggestions = HomeSuggestions(service, backgroundScope) { clock }
        service.failing = true
        assertEquals(ServerResult.Failure(ServerError.UNREACHABLE), suggestions.get(koi))
        service.failing = false
        assertEquals(listOf("a1", "a2"), ids(suggestions.get(koi)))
    }
}
