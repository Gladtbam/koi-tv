package io.github.gladtbam.koi.feature.settings.server

import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.data.ServerAdmin
import io.github.gladtbam.koi.core.model.MediaLibraryService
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
import org.junit.Rule
import org.junit.Test

class LibraryScanViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private var asked = 0
    private var answer = CompletableDeferred<ServerResult<Unit>>()

    private val library = object : MediaLibraryService by unused() {
        override suspend fun refreshLibraries(session: Session): ServerResult<Unit> {
            asked++
            return answer.await()
        }
    }

    private val viewModel = LibraryScanViewModel(
        ServerAdmin(FakeSessionRepository(), library, PlaybackEvents(), CoroutineScope(Dispatchers.Unconfined)),
    )

    @Test
    fun `请求时不重复发，没成功可以再试`() {
        viewModel.scan()
        viewModel.scan()
        assertEquals(1, asked)
        assertEquals(LibraryScanState.REQUESTING, viewModel.state.value)

        answer.complete(ServerResult.Failure(ServerError.NOT_ALLOWED))
        assertEquals(LibraryScanState.FAILED, viewModel.state.value)

        answer = CompletableDeferred(ServerResult.Success(Unit))
        viewModel.scan()
        assertEquals(LibraryScanState.STARTED, viewModel.state.value)
    }
}
