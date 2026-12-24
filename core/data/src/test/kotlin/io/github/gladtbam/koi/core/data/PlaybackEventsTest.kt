package io.github.gladtbam.koi.core.data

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
    private var refreshed = 0

    private fun TestScope.page() {
        backgroundScope.launch { events.refreshOnChange(state) { refreshed++ } }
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
}
