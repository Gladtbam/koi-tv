package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import io.github.gladtbam.koi.core.testing.testSession
import io.github.gladtbam.koi.core.testing.unused
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ServerAdminTest {

    private var answer: ServerResult<Unit> = ServerResult.Success(Unit)
    private val asked = mutableListOf<String>()

    private val library = object : MediaLibraryService by unused() {
        override suspend fun refreshLibraries(session: Session): ServerResult<Unit> {
            asked += "scan"
            return answer
        }

        override suspend fun refreshMetadata(
            session: Session,
            item: MediaItem,
            replaceAll: Boolean,
        ): ServerResult<Unit> {
            asked += "refresh ${item.id} $replaceAll"
            return answer
        }
    }

    private val film = MediaItem(id = "m1", type = MediaType.MOVIE, name = "电影")
    private val sessions = FakeSessionRepository()
    private val events = PlaybackEvents()
    private val changed = mutableListOf<RefreshCause>()

    private fun TestScope.admin(): ServerAdmin {
        CoroutineScope(Dispatchers.Unconfined).launch { events.refreshes.collect { changed += it } }
        return ServerAdmin(sessions, library, events, this)
    }

    @Test
    fun `服务器答应后过一会儿让页面刷新两次`() = runTest {
        assertTrue(admin().refreshMetadata(film, replaceAll = true))
        assertEquals(listOf("refresh m1 true"), asked)
        advanceTimeBy(4_000)
        assertEquals(emptyList<RefreshCause>(), changed)
        advanceTimeBy(2_000)
        assertEquals(listOf(RefreshCause.SERVER_CHANGE), changed)
        advanceUntilIdle()
        assertEquals(listOf(RefreshCause.SERVER_CHANGE, RefreshCause.SERVER_CHANGE), changed)
    }

    @Test
    fun `没有权限时不退出登录，页面也不刷新`() = runTest {
        val admin = admin()
        for (error in listOf(ServerError.SESSION_EXPIRED, ServerError.NOT_ALLOWED)) {
            answer = ServerResult.Failure(error)
            assertFalse(admin.scanLibraries())
            assertFalse(admin.refreshMetadata(film, replaceAll = false))
        }
        advanceUntilIdle()
        assertEquals(emptyList<RefreshCause>(), changed)
        assertNotNull(sessions.activeSession.first())
    }

    @Test
    fun `只有管理员能用`() = runTest {
        val admin = admin()
        assertFalse(admin.available.first())
        sessions.update(testSession.key) { it.copy(administrator = true) }
        assertTrue(admin.available.first())
    }
}
