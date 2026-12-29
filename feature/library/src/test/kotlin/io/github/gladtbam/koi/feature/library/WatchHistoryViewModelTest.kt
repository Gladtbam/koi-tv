package io.github.gladtbam.koi.feature.library

import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.WatchHistoryPage
import io.github.gladtbam.koi.core.model.WatchedItem
import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import io.github.gladtbam.koi.core.testing.showing
import io.github.gladtbam.koi.feature.library.WatchHistoryViewModel.Companion.PAGE_SIZE
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class WatchHistoryViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val service = FakeMediaLibraryService()
    private val events = PlaybackEvents()

    private fun viewModel() =
        WatchHistoryViewModel(FakeSessionRepository(), service, events).also { showing(it.uiState) }

    private fun item(id: String, played: Boolean = true, resume: Long? = null) =
        MediaItem(id, MediaType.EPISODE, id, played = played, resumePositionMillis = resume)

    private fun time(day: Int, hour: Int): Instant =
        LocalDateTime.of(2026, 12, day, hour, 0).atZone(ZoneId.systemDefault()).toInstant()

    private fun page(ids: IntRange, next: Int?) =
        ServerResult.Success(WatchHistoryPage(ids.map { WatchedItem(item("e$it"), time(20, 12)) }, next))

    private fun WatchHistoryViewModel.ids() =
        (uiState.value as WatchHistoryUiState.Loaded).days.flatMap { day -> day.items.map { it.item.id } }

    @Test
    fun `一页里只留看过和看了一半的，到没有时间的就到头`() {
        val items = listOf(
            item("half", played = false, resume = 1_000) to time(22, 20),
            item("opened", played = false) to time(22, 19),
            item("played") to time(21, 20),
        )
        val full = WatchHistoryPage.of(items, startIndex = 60, limit = 3)
        assertEquals(listOf("half", "played"), full.items.map { it.item.id })
        assertEquals(63, full.nextStart)

        // 后面是从没放过的
        assertNull(
            WatchHistoryPage.of(items + (item("never", played = false) to null), startIndex = 0, limit = 4).nextStart,
        )
        assertNull(WatchHistoryPage.of(items, startIndex = 0, limit = 10).nextStart)
    }

    @Test
    fun `按天分组，保持服务器的先后`() = runTest {
        service.history[0] = ServerResult.Success(
            WatchHistoryPage(
                listOf(
                    WatchedItem(item("a"), time(22, 21)),
                    WatchedItem(item("b"), time(22, 1)),
                    WatchedItem(item("c"), time(20, 9)),
                ),
                nextStart = null,
            ),
        )
        val days = (viewModel().uiState.value as WatchHistoryUiState.Loaded).days
        assertEquals(listOf(22, 20), days.map { it.date.dayOfMonth })
        assertEquals(listOf(listOf("a", "b"), listOf("c")), days.map { day -> day.items.map { it.item.id } })
    }

    @Test
    fun `翻到底时接着读，读完了不再请求`() = runTest {
        service.history[0] = page(1..60, next = 60)
        service.history[60] = page(61..70, next = null)
        val viewModel = viewModel()
        assertEquals(60, viewModel.ids().size)

        viewModel.loadMore()
        assertEquals(70, viewModel.ids().size)
        viewModel.loadMore()
        assertEquals(listOf(0 to PAGE_SIZE, 60 to PAGE_SIZE), service.historyRequests)
    }

    @Test
    fun `一页里能列的太少时马上接着读下一页`() = runTest {
        service.history[0] = page(1..2, next = 60)
        service.history[60] = page(3..30, next = null)
        assertEquals(30, viewModel().ids().size)
    }

    @Test
    fun `后面的没读到时列出已经读到的，按重试接着读`() = runTest {
        service.history[0] = page(1..2, next = 60)
        service.history[60] = ServerResult.Failure(ServerError.UNREACHABLE)
        val viewModel = viewModel()
        assertEquals(listOf("e1", "e2"), viewModel.ids())
        assertEquals(true, (viewModel.uiState.value as WatchHistoryUiState.Loaded).moreFailed)

        // 焦点移动时不自动重试
        viewModel.loadMore()
        assertEquals(2, service.historyRequests.size)

        service.history[60] = page(3..30, next = null)
        viewModel.retryLoadMore()
        assertEquals(30, viewModel.ids().size)
        assertEquals(false, (viewModel.uiState.value as WatchHistoryUiState.Loaded).moreFailed)
    }

    @Test
    fun `翻得很远以后分几次重读`() = runTest {
        for (start in 0 until 420 step PAGE_SIZE) {
            service.history[start] = page(start + 1..start + PAGE_SIZE, next = start + PAGE_SIZE)
        }
        val viewModel = viewModel()
        repeat(6) { viewModel.loadMore() }
        assertEquals(420, viewModel.ids().size)

        service.history[0] = page(2..301, next = 300)
        // 读完前一次以后，在别处又把 e2 标记为没看过：后面的往前挪了一项，302 挪到了前一次读过的位置上
        service.history[290] = page(293..421, next = 420)
        events.onUserDataChanged("e1")
        assertEquals(listOf(0 to 300, 290 to 130), service.historyRequests.takeLast(2))
        assertEquals((2..421).map { "e$it" }, viewModel.ids())
    }

    @Test
    fun `标记为没看过后，从头重读到翻过的地方`() = runTest {
        service.history[0] = page(1..60, next = 60)
        service.history[60] = page(61..70, next = null)
        val viewModel = viewModel()
        viewModel.loadMore()

        service.history[0] = page(2..70, next = null)
        events.onUserDataChanged("e1")

        assertEquals(0 to 120, service.historyRequests.last())
        assertEquals("e2", viewModel.ids().first())
    }

    @Test
    fun `读取失败后可以重试，后台重读失败时不动现有的内容`() = runTest {
        service.history[0] = ServerResult.Failure(ServerError.UNREACHABLE)
        val viewModel = viewModel()
        assertEquals(WatchHistoryUiState.Error(ServerError.UNREACHABLE), viewModel.uiState.value)

        service.history[0] = page(1..3, next = null)
        viewModel.retry()
        assertEquals(3, viewModel.ids().size)

        service.history[0] = ServerResult.Failure(ServerError.UNREACHABLE)
        events.onUserDataChanged("e1")
        assertEquals(3, viewModel.ids().size)
    }

    @Test
    fun `服务器不理会从第几项开始、每页都一样时读一遍就停`() = runTest {
        for (start in 0..6_000 step 60) service.history[start] = page(1..5, next = start + 60)
        val viewModel = viewModel()
        assertEquals((1..5).map { "e$it" }, viewModel.ids())
        assertEquals(2, service.historyRequests.size)
        viewModel.loadMore()
        assertEquals(2, service.historyRequests.size)
    }

    @Test
    fun `一直没有能列的也不会没完没了地读`() = runTest {
        for (start in 0..60_000 step 60) {
            service.history[start] = ServerResult.Success(WatchHistoryPage(emptyList(), nextStart = start + 60))
        }
        viewModel()
        assertEquals(WatchHistoryViewModel.MAX_PAGES_WHILE_EMPTY, service.historyRequests.size)
    }
}
