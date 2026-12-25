package io.github.gladtbam.koi.core.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackEventsTest {

    private val events = PlaybackEvents()
    private val state = MutableStateFlow(0)
    private val causes = mutableListOf<RefreshCause>()
    private val refreshed get() = causes.size

    private fun TestScope.page() {
        backgroundScope.launch { events.refreshOnChange(state) { causes += it } }
        runCurrent()
    }

    @Test
    fun `正显示着的页面马上刷新`() = runTest {
        page()
        backgroundScope.launch { state.collect {} }
        runCurrent()

        events.onUserDataChanged("e1")
        runCurrent()
        assertEquals(1, refreshed)
    }

    @Test
    fun `盖在下面的页面晚一点刷新，连着变几次只刷新一次`() = runTest {
        page()
        events.onUserDataChanged("e1")
        advanceTimeBy(PlaybackEvents.HIDDEN_DELAY_MS - 1)
        events.onUserDataChanged("e2")
        runCurrent()
        assertEquals(0, refreshed)

        advanceTimeBy(PlaybackEvents.HIDDEN_DELAY_MS + 1)
        assertEquals(1, refreshed)
    }

    @Test
    fun `等的时候显示出来了就马上刷新`() = runTest {
        page()
        events.onUserDataChanged("e1")
        advanceTimeBy(1_000)
        assertEquals(0, refreshed)

        backgroundScope.launch { state.collect {} }
        runCurrent()
        assertEquals(1, refreshed)
    }

    @Test
    fun `服务器上的内容变了时，盖在下面的页面一直等到显示出来，变了几次也只刷新一次`() = runTest {
        page()
        events.onServerChanged()
        advanceTimeBy(PlaybackEvents.HIDDEN_DELAY_MS * 10)
        events.onServerChanged()
        advanceTimeBy(PlaybackEvents.HIDDEN_DELAY_MS * 10)
        assertEquals(0, refreshed)

        backgroundScope.launch { state.collect {} }
        runCurrent()
        assertEquals(listOf(RefreshCause.SERVER_CHANGE), causes)
    }

    @Test
    fun `等着刷新自己改的时服务器上也变了，还是按自己改的刷新，之后分开算`() = runTest {
        page()
        events.onUserDataChanged("e1")
        advanceTimeBy(1_000)
        events.onServerChanged()
        advanceTimeBy(PlaybackEvents.HIDDEN_DELAY_MS + 1)
        assertEquals(listOf(RefreshCause.OWN_CHANGE), causes)

        backgroundScope.launch { state.collect {} }
        events.onServerChanged()
        runCurrent()
        assertEquals(listOf(RefreshCause.OWN_CHANGE, RefreshCause.SERVER_CHANGE), causes)
    }

    @Test
    fun `自己改的条目和服务器上的变化分开通知`() = runTest {
        val items = mutableListOf<String>()
        backgroundScope.launch { events.userDataChanged.collect { items += it } }
        runCurrent()
        events.onServerChanged()
        events.onUserDataChanged("e1")
        runCurrent()
        assertEquals(listOf("e1"), items)
    }

    @Test
    fun `自己的改动没存完时算正在改，出错了也会结束`() = runTest {
        val changing = mutableListOf<Boolean>()
        backgroundScope.launch { events.changing.collect { changing += it } }
        runCurrent()
        val saved = CompletableDeferred<Unit>()
        val save = launch { runCatching { events.whileChanging { saved.await() } } }
        runCurrent()
        assertEquals(listOf(false, true), changing)

        saved.completeExceptionally(IllegalStateException())
        save.join()
        runCurrent()
        assertEquals(listOf(false, true, false), changing)
    }
}
