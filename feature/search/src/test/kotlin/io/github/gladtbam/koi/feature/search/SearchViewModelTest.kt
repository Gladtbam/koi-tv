package io.github.gladtbam.koi.feature.search

import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.SearchCategory
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.feature.search.SearchViewModel.Companion.DEBOUNCE_MILLIS
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val sessions = FakeSessionRepository(testSession)
    private val service = FakeMediaLibraryService()

    private fun viewModel() = SearchViewModel(sessions, service)

    @Test
    fun `输入停下来后才搜，各分类同时查，只列有结果的分类`() = runTest {
        service.results["冰海" to SearchCategory.SERIES] = listOf(item("series", MediaType.SERIES))
        service.results["冰海" to SearchCategory.EPISODES] = listOf(item("ep1", MediaType.EPISODE), item("ep2", MediaType.EPISODE))
        val viewModel = viewModel()

        viewModel.onQueryChange("  冰海 ")
        advanceTimeBy(DEBOUNCE_MILLIS - 1)
        runCurrent()
        assertTrue(service.requests.isEmpty())
        assertEquals(SearchContent.Idle, viewModel.uiState.value.content)

        advanceTimeBy(2)
        runCurrent()
        assertEquals(SearchCategory.entries.map { "冰海" to it }, service.requests)
        val state = viewModel.uiState.value
        assertEquals("冰海", state.query)
        val rows = (state.content as SearchContent.Results).rows
        assertEquals(listOf(SearchCategory.SERIES, SearchCategory.EPISODES), rows.map { it.category })
        assertEquals(listOf("ep1", "ep2"), rows[1].items.map { it.id })
    }

    @Test
    fun `连续输入只搜最后的文字`() = runTest {
        val viewModel = viewModel()

        viewModel.onQueryChange("冰")
        advanceTimeBy(DEBOUNCE_MILLIS / 2)
        viewModel.onQueryChange("冰海")
        advanceTimeBy(DEBOUNCE_MILLIS / 2)
        viewModel.onQueryChange("冰海战")
        advanceTimeBy(DEBOUNCE_MILLIS + 1)
        runCurrent()

        assertEquals(listOf("冰海战"), service.searchedQueries)
        assertEquals(SearchContent.NoResults, viewModel.uiState.value.content)
    }

    @Test
    fun `按搜索键马上搜，输入停下来后不再搜一次`() = runTest {
        val viewModel = viewModel()

        viewModel.onQueryChange("86")
        viewModel.submit("86")
        runCurrent()
        assertEquals(listOf("86"), service.searchedQueries)
        val requestCount = service.requests.size

        advanceTimeBy(DEBOUNCE_MILLIS + 1)
        runCurrent()
        assertEquals(requestCount, service.requests.size)
    }

    @Test
    fun `清空输入框回到开始的提示`() = runTest {
        service.results["86" to SearchCategory.SERIES] = listOf(item("86", MediaType.SERIES))
        val viewModel = viewModel()
        viewModel.submit("86")
        runCurrent()
        assertTrue(viewModel.uiState.value.content is SearchContent.Results)

        viewModel.onQueryChange("   ")
        runCurrent()

        assertEquals(SearchUiState(), viewModel.uiState.value)
    }

    @Test
    fun `一类失败只是不显示那一类，全都失败才显示错误，重试后重新搜`() = runTest {
        service.results["86" to SearchCategory.SERIES] = listOf(item("86", MediaType.SERIES))
        service.failures[SearchCategory.MOVIES] = ServerError.UNREACHABLE
        val viewModel = viewModel()

        viewModel.submit("86")
        runCurrent()
        val rows = (viewModel.uiState.value.content as SearchContent.Results).rows
        assertEquals(listOf(SearchCategory.SERIES), rows.map { it.category })

        SearchCategory.entries.forEach { service.failures[it] = ServerError.UNREACHABLE }
        viewModel.retry()
        runCurrent()
        assertEquals(SearchContent.Error(ServerError.UNREACHABLE), viewModel.uiState.value.content)

        service.failures.clear()
        viewModel.retry()
        runCurrent()
        assertTrue(viewModel.uiState.value.content is SearchContent.Results)
    }

    @Test
    fun `令牌失效时退出登录`() = runTest {
        service.failures[SearchCategory.EPISODES] = ServerError.SESSION_EXPIRED
        val viewModel = viewModel()

        viewModel.submit("86")
        runCurrent()

        assertFalse(sessions.isLoggedIn)
    }
}
