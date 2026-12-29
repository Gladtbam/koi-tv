package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import io.github.gladtbam.koi.core.testing.FakeStoppedReports
import io.github.gladtbam.koi.core.testing.unused
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ItemDeletionTest {

    private var deleteResult: ServerResult<Unit> = ServerResult.Success(Unit)
    private var detailError = ServerError.UNREACHABLE

    private val library = object : MediaLibraryService by unused() {
        override suspend fun deleteItem(session: Session, itemId: String) = deleteResult

        override suspend fun itemDetail(session: Session, itemId: String): ServerResult<ItemDetail> =
            ServerResult.Failure(detailError)
    }

    private val sessions = FakeSessionRepository()
    private val stoppedReports = FakeStoppedReports()
    private val events = PlaybackEvents()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val deletion = ItemDeletion(sessions, library, stoppedReports, events, scope)
    private val changed = mutableListOf<String>()

    init {
        scope.launch { events.userDataChanged.collect { changed += it } }
    }

    @Test
    fun `删掉后各页面刷新，没报成的进度不再补报`() = runTest {
        assertTrue(deletion.delete("m1"))
        assertEquals(listOf("m1"), changed)
        assertEquals(listOf("m1"), stoppedReports.forgotten)
    }

    @Test
    fun `没有权限时不算删掉，也不退出登录`() = runTest {
        deleteResult = ServerResult.Failure(ServerError.SESSION_EXPIRED)
        assertFalse(deletion.delete("m1"))
        assertNotNull(sessions.activeSession.first())
        assertEquals(emptyList<String>(), changed)
        assertEquals(emptyList<String>(), stoppedReports.forgotten)
    }

    @Test
    fun `请求超时但条目已经不在了，算删掉`() = runTest {
        deleteResult = ServerResult.Failure(ServerError.UNREACHABLE)
        detailError = ServerError.ITEM_NOT_FOUND
        assertTrue(deletion.delete("m1"))
        assertEquals(listOf("m1"), changed)
    }
}
