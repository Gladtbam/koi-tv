package io.github.gladtbam.koi.feature.detail

import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.data.ServerAdmin
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import io.github.gladtbam.koi.core.testing.unused
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class RefreshMetadataViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val requested = mutableListOf<Boolean>()
    private var answer = CompletableDeferred<ServerResult<Unit>>()

    private val library = object : MediaLibraryService by unused() {
        override suspend fun refreshMetadata(
            session: Session,
            item: MediaItem,
            replaceAll: Boolean,
        ): ServerResult<Unit> {
            requested += replaceAll
            return answer.await()
        }
    }

    private val film = MediaItem(id = "m1", type = MediaType.MOVIE, name = "电影")

    /** 一创建就读账号，要等主线程的调度器换好以后。 */
    private val viewModel by lazy {
        RefreshMetadataViewModel(
            ServerAdmin(FakeSessionRepository(), library, PlaybackEvents(), CoroutineScope(Dispatchers.Unconfined)),
        )
    }

    @Test
    fun `补全直接请求，请求时不能再开始`() {
        viewModel.ask()
        viewModel.fillMissing(film)
        assertEquals(listOf(false), requested)
        viewModel.dismiss()
        viewModel.ask()
        assertEquals(RefreshStep.REQUESTING, viewModel.step.value)

        answer.complete(ServerResult.Success(Unit))
        assertEquals(RefreshStep.ACCEPTED, viewModel.step.value)
        viewModel.dismiss()
        assertNull(viewModel.step.value)
    }

    @Test
    fun `全部替换要再确认一次，没成功时有提示`() {
        // 没经过确认不算
        viewModel.ask()
        viewModel.replaceAll(film)
        assertEquals(emptyList<Boolean>(), requested)

        viewModel.askReplaceAll()
        assertEquals(RefreshStep.CONFIRMING_REPLACE, viewModel.step.value)
        viewModel.replaceAll(film)
        assertEquals(listOf(true), requested)
        answer.complete(ServerResult.Failure(ServerError.NOT_ALLOWED))
        assertEquals(RefreshStep.FAILED, viewModel.step.value)
    }
}
