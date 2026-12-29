package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import io.github.gladtbam.koi.core.testing.FakeStoppedReports
import io.github.gladtbam.koi.core.testing.testSession
import io.github.gladtbam.koi.core.testing.unused
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UserDataActionsTest {

    /** 每个条目存的结果，没列出的都成功。 */
    private val results = mutableMapOf<String, ServerError>()

    /** 不为空时收藏等它完成才存，模拟网络慢。 */
    private var gate: CompletableDeferred<Unit>? = null
    private val saved = mutableListOf<Pair<String, Boolean>>()
    private val savedBy = mutableListOf<String>()

    private val library = object : MediaLibraryService by unused() {
        private fun result(itemId: String) =
            results[itemId]?.let { ServerResult.Failure(it) } ?: ServerResult.Success(Unit)

        override suspend fun setPlayed(session: Session, itemId: String, played: Boolean) = result(itemId)

        override suspend fun setFavorite(session: Session, itemId: String, favorite: Boolean): ServerResult<Unit> {
            gate?.await()
            saved += itemId to favorite
            savedBy += session.key
            return result(itemId)
        }

        override suspend fun removeFromResume(session: Session, itemId: String) = result(itemId)

        override suspend fun seasons(session: Session, seriesId: String) =
            ServerResult.Success(listOf(season(1), season(2)))

        override suspend fun episodes(session: Session, seriesId: String, seasonId: String) =
            ServerResult.Success(listOf(episode(1), episode(2), episode(3)))
    }

    private val sessions = FakeSessionRepository()
    private val stoppedReports = FakeStoppedReports()
    private val events = PlaybackEvents()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val actions = UserDataActions(sessions, library, stoppedReports, events, scope)

    private val changed = mutableListOf<String>()
    private val failures = mutableListOf<ServerError>()

    init {
        scope.launch { events.userDataChanged.collect { changed += it } }
    }

    private fun season(number: Int) =
        MediaItem(id = "s$number", type = MediaType.SEASON, name = "", seasonNumber = number)

    private fun episode(number: Int) = MediaItem(
        id = "s2e$number",
        type = MediaType.EPISODE,
        name = "",
        seriesId = "series",
        seasonId = "s2",
        seasonNumber = 2,
        episodeNumber = number,
    )

    @Test
    fun `标记看没看过、移出继续观看后，旧进度不再补报，页面刷新`() {
        actions.setPlayed("a", played = true, failures::add)
        actions.removeFromResume("b", failures::add)
        assertEquals(listOf("a", "b"), stoppedReports.forgotten)
        assertEquals(listOf("a", "b"), changed)
        assertTrue(failures.isEmpty())
    }

    @Test
    fun `收藏不影响没报成的进度`() {
        actions.setFavorite("a", favorite = true, failures::add)
        assertTrue(stoppedReports.forgotten.isEmpty())
        assertEquals(listOf("a"), changed)
    }

    @Test
    fun `连着按两下时一个接一个存，别的条目不用等`() {
        val slow = CompletableDeferred<Unit>()
        gate = slow
        actions.setFavorite("a", favorite = true, failures::add)
        gate = null
        actions.setFavorite("a", favorite = false, failures::add)
        actions.setFavorite("b", favorite = true, failures::add)
        assertEquals(listOf("b" to true), saved)
        slow.complete(Unit)
        assertEquals(listOf("b" to true, "a" to true, "a" to false), saved)
        actions.setFavorite("a", favorite = true, failures::add)
        assertEquals("a" to true, saved.last())
    }

    @Test
    fun `排着队时换了账号，还是存到按的时候那个账号`() = runBlocking {
        val slow = CompletableDeferred<Unit>()
        gate = slow
        actions.setFavorite("a", favorite = true, failures::add)
        actions.setFavorite("a", favorite = false, failures::add)
        sessions.setActive(testSession.copy(userId = "other"))
        slow.complete(Unit)
        assertEquals(listOf(testSession.key, testSession.key), savedBy)
    }

    @Test
    fun `没存上时只告诉调用的人`() {
        results["a"] = ServerError.UNREACHABLE
        actions.setPlayed("a", played = true, failures::add)
        assertEquals(listOf(ServerError.UNREACHABLE), failures)
        assertTrue(stoppedReports.forgotten.isEmpty())
        assertTrue(changed.isEmpty())
        assertEquals(testSession, sessions.active)
    }

    @Test
    fun `令牌失效时退出登录`() {
        results["a"] = ServerError.SESSION_EXPIRED
        actions.setFavorite("a", favorite = true, failures::add)
        assertEquals(listOf(ServerError.SESSION_EXPIRED), failures)
        assertNull(sessions.active)
        assertTrue(changed.isEmpty())
    }

    @Test
    fun `标到这一集时有的没存上，存上的不再补报，页面也刷新`() {
        results["s2e1"] = ServerError.UNKNOWN
        actions.markPlayedUpTo(episode(2), failures::add)
        assertEquals(setOf("s1", "s2e2"), stoppedReports.forgotten.toSet())
        assertEquals(listOf(ServerError.UNKNOWN), failures)
        assertEquals(listOf("s2e2"), changed)
    }
}
