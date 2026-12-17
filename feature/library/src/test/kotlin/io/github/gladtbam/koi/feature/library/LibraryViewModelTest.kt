package io.github.gladtbam.koi.feature.library

import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.ServerError
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class LibraryViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val service = FakeMediaLibraryService()
    private val sessions = FakeSessionRepository()
    private val playbackEvents = PlaybackEvents()

    private fun viewModel(kind: BrowseKind = BrowseKind.MOVIES) =
        LibraryViewModel("lib-1", kind, sessions, service, playbackEvents)

    private fun LibraryViewModel.items(): LibraryContent.Items = uiState.value.content as LibraryContent.Items

    private fun movies(count: Int, prefix: String = "m") = (1..count).map { item("$prefix$it") }

    @Test
    fun `先读第一页，按名称排序`() = runTest {
        service.items = movies(150)
        val content = viewModel(BrowseKind.TV_SHOWS).items()

        assertEquals(listOf(BrowseRequest("lib-1", BrowseKind.TV_SHOWS, BrowseSort.NAME, 0, 60)), service.requests)
        assertEquals(60, content.items.size)
        assertEquals(150, content.totalCount)
        assertTrue(content.hasMore)
    }

    @Test
    fun `接着往后读，读完就不再请求`() = runTest {
        service.items = movies(150)
        val viewModel = viewModel()

        viewModel.loadMore()
        viewModel.loadMore()
        assertEquals(listOf(0, 60, 120), service.requests.map { it.startIndex })
        assertEquals(150, viewModel.items().items.size)
        assertFalse(viewModel.items().hasMore)

        viewModel.loadMore()
        assertEquals(3, service.requests.size)
    }

    @Test
    fun `换排序从头重读，选同一种不动`() = runTest {
        service.items = movies(150)
        val viewModel = viewModel()
        viewModel.loadMore()

        viewModel.selectSort(BrowseSort.DATE_ADDED)
        assertEquals(BrowseSort.DATE_ADDED, viewModel.uiState.value.sort)
        assertEquals(BrowseRequest("lib-1", BrowseKind.MOVIES, BrowseSort.DATE_ADDED, 0, 60), service.requests.last())
        assertEquals(60, viewModel.items().items.size)

        viewModel.selectSort(BrowseSort.DATE_ADDED)
        assertEquals(3, service.requests.size)
    }

    @Test
    fun `打不开的条目不显示，但下一页从服务器的位置接着读`() = runTest {
        service.items = movies(59) + item("song", MediaType.OTHER) + movies(10, prefix = "n")
        val viewModel = viewModel(BrowseKind.FOLDER)
        assertEquals(59, viewModel.items().items.size)

        viewModel.loadMore()
        assertEquals(60, service.requests.last().startIndex)
        assertEquals(69, viewModel.items().items.size)
    }

    @Test
    fun `没有内容或者全是打不开的条目时显示为空`() = runTest {
        assertEquals(LibraryContent.Empty, viewModel().uiState.value.content)

        service.items = listOf(item("song", MediaType.OTHER), item("photo", MediaType.OTHER))
        assertEquals(LibraryContent.Empty, viewModel(BrowseKind.FOLDER).uiState.value.content)
    }

    @Test
    fun `一页全是打不开的条目，读完后面也没有内容时显示为空`() = runTest {
        service.items = (1..60).map { item("song$it", MediaType.OTHER) } + item("last", MediaType.OTHER)
        val viewModel = viewModel(BrowseKind.FOLDER)
        assertTrue(viewModel.items().items.isEmpty())

        viewModel.loadMore()
        assertEquals(LibraryContent.Empty, viewModel.uiState.value.content)
    }

    @Test
    fun `服务器报的总数偏大时读到空页就停`() = runTest {
        service.items = movies(70)
        service.reportedTotal = 200
        val viewModel = viewModel()

        viewModel.loadMore()
        viewModel.loadMore()
        assertEquals(70, viewModel.items().items.size)
        assertFalse(viewModel.items().hasMore)

        viewModel.loadMore()
        assertEquals(3, service.requests.size)
    }

    @Test
    fun `前后两页有重复的条目时只保留一个`() = runTest {
        service.items = movies(60) + movies(5)
        val viewModel = viewModel()
        viewModel.loadMore()
        assertEquals(60, viewModel.items().items.size)
    }

    @Test
    fun `第一页读取失败显示错误，重试后显示内容`() = runTest {
        service.items = movies(3)
        service.failures += ServerError.UNREACHABLE
        val viewModel = viewModel()
        assertEquals(LibraryContent.Error(ServerError.UNREACHABLE), viewModel.uiState.value.content)

        viewModel.retry()
        assertEquals(3, viewModel.items().items.size)
    }

    @Test
    fun `下一页读取失败后不自动重读，点重试才读`() = runTest {
        service.items = movies(100)
        val viewModel = viewModel()
        service.failures += ServerError.UNREACHABLE

        viewModel.loadMore()
        assertTrue(viewModel.items().loadMoreFailed)
        assertEquals(60, viewModel.items().items.size)

        viewModel.loadMore()
        assertEquals(2, service.requests.size)

        viewModel.retryLoadMore()
        assertFalse(viewModel.items().loadMoreFailed)
        assertEquals(100, viewModel.items().items.size)
    }

    @Test
    fun `令牌失效时退出登录`() = runTest {
        service.failures += ServerError.SESSION_EXPIRED
        viewModel()
        assertNull(sessions.activeSession.value)
    }

    @Test
    fun `播放结束后重读已经显示的内容，失败时保留原来的`() = runTest {
        service.items = movies(100)
        val viewModel = viewModel()
        viewModel.loadMore()

        service.items = listOf(item("new")) + movies(100)
        playbackEvents.onPlaybackStopped("m1")
        assertEquals(BrowseRequest("lib-1", BrowseKind.MOVIES, BrowseSort.NAME, 0, 100), service.requests.last())
        assertEquals("new", viewModel.items().items.first().id)

        service.failures += ServerError.UNREACHABLE
        playbackEvents.onPlaybackStopped("m1")
        assertEquals("new", viewModel.items().items.first().id)
    }
}
