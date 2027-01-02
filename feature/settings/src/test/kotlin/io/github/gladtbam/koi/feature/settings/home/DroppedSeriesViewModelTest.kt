package io.github.gladtbam.koi.feature.settings.home

import io.github.gladtbam.koi.core.data.DroppedSeries
import io.github.gladtbam.koi.core.data.NextUp
import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.data.Rewatch
import io.github.gladtbam.koi.core.data.Rewatches
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.FakeAccountLists
import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import io.github.gladtbam.koi.core.testing.testSession
import io.github.gladtbam.koi.core.testing.unused
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class DroppedSeriesViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val library = object : MediaLibraryService by unused() {
        /** 服务器上还有的剧；为 null 时读不到。 */
        var existing: Set<String>? = setOf("a", "b", "c")
        val requests = mutableListOf<List<String>>()

        override suspend fun itemsByIds(session: Session, ids: List<String>): ServerResult<List<MediaItem>> {
            requests += ids
            val found = existing ?: return ServerResult.Failure(ServerError.UNREACHABLE)
            return ServerResult.Success(
                ids.filter { it in found }.map { MediaItem(id = it, type = MediaType.SERIES, name = "剧 $it") },
            )
        }
    }
    private val store = FakeAccountLists<DroppedSeries>()
    private val sessions = FakeSessionRepository()

    private fun viewModel(): DroppedSeriesViewModel {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val events = PlaybackEvents()
        val rewatches =
            Rewatches(FakeAccountLists<Rewatch>(), sessions, library, events, scope, System::currentTimeMillis)
        return DroppedSeriesViewModel(sessions, store, library, NextUp(store, rewatches, sessions, events, scope))
    }

    private suspend fun drop(vararg series: String) =
        store.update(testSession.key) { all -> all + series.map { DroppedSeries(it, "$it-3", 1, 3) } }

    private fun DroppedSeriesViewModel.ids() = series.value.map { it.id }

    @Test
    fun `最近移出的在前，服务器上已经没有的不列`() = runTest {
        drop("a", "没有了", "b")
        assertEquals(listOf("b", "a"), viewModel().ids())
    }

    @Test
    fun `重新列出一部以后，其余的不用再问服务器`() = runTest {
        drop("a", "b")
        val viewModel = viewModel()
        viewModel.restore("b")
        assertEquals(listOf("a"), viewModel.ids())
        assertEquals(listOf("a"), store.accounts.value.getValue(testSession.key).map { it.seriesId })
        viewModel.restore("a")
        assertEquals(emptyList<String>(), viewModel.ids())
        assertEquals(listOf(listOf("b", "a")), library.requests)
    }

    @Test
    fun `没有移出过的不问服务器，读不到时不列`() = runTest {
        assertEquals(emptyList<String>(), viewModel().ids())
        assertEquals(emptyList<List<String>>(), library.requests)
        library.existing = null
        drop("a")
        val viewModel = viewModel()
        assertEquals(emptyList<String>(), viewModel.ids())
        library.existing = setOf("a")
        viewModel.retry()
        assertEquals("这一页按“重试”时再读一次", listOf("a"), viewModel.ids())
    }
}
