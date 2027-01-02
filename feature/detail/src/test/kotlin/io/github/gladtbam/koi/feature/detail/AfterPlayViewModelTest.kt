package io.github.gladtbam.koi.feature.detail

import io.github.gladtbam.koi.core.data.CollectionIndex
import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import io.github.gladtbam.koi.core.testing.showing
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AfterPlayViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val service = FakeMediaLibraryService()
    private val playbackEvents = PlaybackEvents()
    private val index = CollectionIndex(service, CoroutineScope(Dispatchers.Unconfined), { 0 })

    private fun viewModel() =
        AfterPlayViewModel("a", FakeSessionRepository(), service, RelatedTitles(service, index), playbackEvents)
            .also { showing(it.uiState) }

    private fun film(id: String, played: Boolean = false, type: MediaType = MediaType.MOVIE) =
        MediaItem(id = id, type = type, name = id, played = played).also {
            service.itemsById[id] = it
        }

    private fun AfterPlayViewModel.loaded() = uiState.value as AfterPlayUiState.Loaded

    private fun collect(vararg ids: String) {
        service.collections = ServerResult.Success(listOf(MediaItem(id = "c", type = MediaType.FOLDER, name = "系列")))
        service.collectionContents["c"] = ServerResult.Success(ids.toList())
    }

    @Test
    fun `先列同一合集的，再列相似的，不重复，没看过的在前`() = runTest {
        collect("a", "b")
        film("b")
        service.similar["a"] = ServerResult.Success(
            listOf(film("seen", played = true), film("b"), film("new"), film("f", type = MediaType.FOLDER)),
        )

        val state = viewModel().loaded()

        assertEquals(listOf("b"), state.collections.single().items.map { it.id })
        assertEquals(listOf("new", "seen"), state.similar.map { it.id })
    }

    @Test
    fun `一样没读到时只列另一样，都没有时不显示这一页`() = runTest {
        service.collections = ServerResult.Failure(ServerError.UNREACHABLE)
        service.similar["a"] = ServerResult.Success(listOf(film("new")))
        assertEquals(listOf("new"), viewModel().loaded().similar.map { it.id })

        service.similar["a"] = ServerResult.Failure(ServerError.UNREACHABLE)
        assertEquals(AfterPlayUiState.Nothing, viewModel().uiState.value)
    }

    @Test
    fun `从这里看完一部后只更新已看标记，不换成别的`() = runTest {
        service.similar["a"] = ServerResult.Success(listOf(film("x"), film("y")))
        val viewModel = viewModel()
        film("y", played = true)
        service.similar["a"] = ServerResult.Success(listOf(film("z")))
        playbackEvents.onUserDataChanged("y")
        assertEquals(listOf("x" to false, "y" to true), viewModel.loaded().similar.map { it.id to it.played })
    }
}
