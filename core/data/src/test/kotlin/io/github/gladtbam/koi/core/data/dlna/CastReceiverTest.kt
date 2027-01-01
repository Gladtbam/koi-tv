package io.github.gladtbam.koi.core.data.dlna

import io.github.gladtbam.koi.core.data.AccountGateState
import io.github.gladtbam.koi.core.data.ReadySession
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CastReceiverTest {
    private val enabled = MutableStateFlow(true)
    private val gate = MutableStateFlow<AccountGateState>(AccountGateState.SignedOut)
    private val renderer = CastRenderer { 0 }
    private var running = false
    private val localNetworkAllowed = MutableStateFlow(true)
    private val name = MutableStateFlow<String?>(null)
    private var starts = 0
    private val receiver = CastReceiver(enabled, gate, renderer, localNetworkAllowed, name) {
        running = true
        starts++
        try {
            awaitCancellation()
        } finally {
            running = false
        }
    }
    private var opened = 0

    private fun TestScope.start() {
        backgroundScope.launch { receiver.receive() }
        backgroundScope.launch { receiver.openRequests.collect { opened++ } }
        receiver.setForeground(true)
        runCurrent()
    }

    private fun cast(url: String = "http://a/1.mp4") {
        renderer.setMedia(CastMedia(url))
        renderer.play()
    }

    @Test
    fun `给电视改名后用新的名字重新广播`() = runTest {
        start()
        assertEquals(1, starts)
        name.value = "客厅"
        runCurrent()
        assertEquals(2, starts)
        assertTrue(running)
    }

    @Test
    fun `打开了设置、在前台、没在选账号时才接收`() = runTest {
        start()
        assertTrue(running)
        gate.value = AccountGateState.Choosing
        runCurrent()
        assertFalse(running)
        gate.value = AccountGateState.SignedOut
        runCurrent()
        assertTrue(running)
        enabled.value = false
        runCurrent()
        assertFalse(running)
    }

    @Test
    fun `允许连接局域网后才接收`() = runTest {
        localNetworkAllowed.value = false
        start()
        assertFalse(running)
        localNetworkAllowed.value = true
        runCurrent()
        assertTrue(running)
    }

    @Test
    fun `离开一会儿后才停，停下时忘掉投来的视频`() = runTest {
        start()
        cast()
        receiver.setForeground(false)
        advanceTimeBy(ReadySession.AWAY_AFTER_MS - 1)
        assertTrue(running)
        receiver.setForeground(true)
        advanceTimeBy(ReadySession.AWAY_AFTER_MS * 2)
        assertTrue(running)
        cast()
        receiver.setForeground(false)
        advanceTimeBy(ReadySession.AWAY_AFTER_MS + 1)
        assertFalse(running)
        assertEquals(TransportState.NO_MEDIA_PRESENT, renderer.status.value.state)
        assertNull(renderer.target.value)
    }

    @Test
    fun `没有播放页时才要打开，播放页开着时由它换`() = runTest {
        start()
        cast()
        runCurrent()
        assertEquals(1, opened)
        val screen = receiver.attach()
        runCurrent()
        cast("http://a/2.mp4")
        runCurrent()
        assertEquals(1, opened)
        assertEquals("http://a/2.mp4", screen.target.value?.media?.url)

        // 用户离开：手机上是停止，不会又打开一次
        screen.close(screen.target.value)
        runCurrent()
        assertEquals(1, opened)
        assertEquals(TransportState.STOPPED, renderer.status.value.state)

        cast()
        runCurrent()
        assertEquals(2, opened)
    }

    @Test
    fun `离开的同时又投来一个，重新打开`() = runTest {
        start()
        cast()
        val screen = receiver.attach()
        val playing = screen.target.value
        runCurrent()
        cast("http://a/2.mp4")
        screen.close(playing)
        runCurrent()
        assertTrue(renderer.status.value.state.active)
        assertEquals(1, opened)
        // 换了新的播放页以后，旧的再关一次没有影响
        receiver.attach()
        screen.close(playing)
        runCurrent()
        assertEquals(1, opened)
    }

    @Test
    fun `播放页一直没打开时告诉手机停下了`() = runTest {
        start()
        cast()
        runCurrent()
        assertEquals(TransportState.TRANSITIONING, renderer.status.value.state)
        advanceTimeBy(20_000)
        assertEquals(TransportState.STOPPED, renderer.status.value.state)
    }

    @Test
    fun `只告诉别的播放页开始收集以后投来的`() = runTest {
        start()
        cast()
        var arrivals = 0
        backgroundScope.launch { receiver.arrivals.collect { arrivals++ } }
        runCurrent()
        assertEquals(0, arrivals)
        cast("http://a/2.mp4")
        runCurrent()
        assertEquals(1, arrivals)
        renderer.stop()
        runCurrent()
        assertEquals(1, arrivals)
    }

    @Test
    fun `没有视频时再试一次不会出错`() {
        assertFalse(receiver.attach().retry())
    }
}
