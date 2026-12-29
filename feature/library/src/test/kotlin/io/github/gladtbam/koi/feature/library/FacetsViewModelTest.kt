package io.github.gladtbam.koi.feature.library

import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.FacetCount
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.TitleFacet
import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import io.github.gladtbam.koi.core.testing.showing
import java.text.Collator
import java.util.Locale
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class FacetsViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val service = FakeMediaLibraryService()

    private val events = PlaybackEvents()

    private fun viewModel(shown: Boolean = true) =
        FacetsViewModel("lib-1", BrowseKind.TV_SHOWS, FakeSessionRepository(), service, events)
            .also { if (shown) showing(it.uiState) }

    private fun genre(name: String, count: Int) = FacetCount(TitleFacet(TitleFacet.Kind.GENRE, name, name), count)
    private fun studio(name: String, count: Int) = FacetCount(TitleFacet(TitleFacet.Kind.STUDIO, name, name), count)

    @Test
    fun `类型和制作公司分开列`() = runTest {
        service.facets = ServerResult.Success(listOf(genre("喜剧", 2), studio("某公司", 5), genre("动作", 3)))
        assertEquals(
            FacetsUiState.Loaded(listOf(genre("喜剧", 2), genre("动作", 3)), listOf(studio("某公司", 5))),
            viewModel().uiState.value,
        )
    }

    @Test
    fun `读取失败后可以重试`() = runTest {
        service.facets = ServerResult.Failure(ServerError.UNREACHABLE)
        val viewModel = viewModel()
        assertEquals(FacetsUiState.Error(ServerError.UNREACHABLE), viewModel.uiState.value)
        service.facets = ServerResult.Success(emptyList())
        viewModel.retry()
        assertEquals(FacetsUiState.Loaded(emptyList(), emptyList()), viewModel.uiState.value)
    }

    @Test
    fun `盖在下面时变了几次，显示出来只读一次`() = runTest {
        val viewModel = viewModel(shown = false)
        val before = service.facetRequests
        service.facets = ServerResult.Success(listOf(genre("喜剧", 1)))
        repeat(3) { events.onUserDataChanged("e$it") }
        events.onServerChanged()
        advanceUntilIdle()
        assertEquals(before, service.facetRequests)
        showing(viewModel.uiState)
        advanceUntilIdle()
        assertEquals(before + 1, service.facetRequests)
        assertEquals(FacetsUiState.Loaded(listOf(genre("喜剧", 1)), emptyList()), viewModel.uiState.value)
    }

    @Test
    fun `按数量排时一样多的按名称，按名称排时中文按拼音`() {
        val collator = Collator.getInstance(Locale.SIMPLIFIED_CHINESE)
        val facets = listOf(genre("喜剧", 2), genre("动作", 9), genre("爱情", 2), genre("科幻", 4))
        assertEquals(listOf("动作", "科幻", "爱情", "喜剧"), facets.sortedFor(FacetSort.COUNT, collator).map { it.facet.name })
        assertEquals(listOf("爱情", "动作", "科幻", "喜剧"), facets.sortedFor(FacetSort.NAME, collator).map { it.facet.name })
    }
}
