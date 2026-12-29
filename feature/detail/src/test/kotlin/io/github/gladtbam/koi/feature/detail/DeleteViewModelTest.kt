package io.github.gladtbam.koi.feature.detail

import io.github.gladtbam.koi.core.data.ItemDeletion
import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import io.github.gladtbam.koi.core.testing.FakeStoppedReports
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import io.github.gladtbam.koi.core.testing.unused
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class DeleteViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val requested = mutableListOf<String>()
    private val answer = CompletableDeferred<ServerResult<Unit>>()

    private val library = object : MediaLibraryService by unused() {
        override suspend fun deletePaths(session: Session, itemId: String) =
            ServerResult.Success(listOf("/media/$itemId.mkv"))

        override suspend fun deleteItem(session: Session, itemId: String): ServerResult<Unit> {
            requested += itemId
            return answer.await()
        }

        override suspend fun itemDetail(session: Session, itemId: String): ServerResult<ItemDetail> =
            ServerResult.Failure(ServerError.UNREACHABLE)
    }

    private val viewModel = DeleteViewModel(
        ItemDeletion(
            FakeSessionRepository(),
            library,
            FakeStoppedReports(),
            PlaybackEvents(),
            CoroutineScope(Dispatchers.Unconfined),
        ),
    )

    @Test
    fun `确认两次才发请求，发出后不能取消`() = runTest {
        viewModel.confirmTwice("m1")
        viewModel.ask("m1")
        assertEquals(DeleteStep.Asking(listOf("/media/m1.mkv")), viewModel.step.value)
        // 跳过第二次确认不算
        viewModel.confirmTwice("m1")
        viewModel.confirmOnce()
        assertEquals(DeleteStep.Confirming, viewModel.step.value)
        assertEquals(emptyList<String>(), requested)

        viewModel.confirmTwice("m1")
        viewModel.confirmTwice("m1")
        assertEquals(listOf("m1"), requested)
        viewModel.dismiss()
        assertEquals(DeleteStep.Deleting, viewModel.step.value)

        answer.complete(ServerResult.Success(Unit))
        assertEquals(DeleteStep.Deleted, viewModel.step.value)
    }

    @Test
    fun `哪一步取消都不删，没删成时有提示`() = runTest {
        viewModel.ask("m1")
        viewModel.dismiss()
        assertNull(viewModel.step.value)
        viewModel.ask("m1")
        viewModel.confirmOnce()
        viewModel.dismiss()
        assertNull(viewModel.step.value)
        assertEquals(emptyList<String>(), requested)

        viewModel.ask("m1")
        viewModel.confirmOnce()
        viewModel.confirmTwice("m1")
        answer.complete(ServerResult.Failure(ServerError.SESSION_EXPIRED))
        assertEquals(DeleteStep.Failed, viewModel.step.value)
        viewModel.dismiss()
        assertNull(viewModel.step.value)
    }
}
