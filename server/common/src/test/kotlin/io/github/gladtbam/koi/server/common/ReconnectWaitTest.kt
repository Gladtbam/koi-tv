package io.github.gladtbam.koi.server.common

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ReconnectWaitTest {

    private val returns = MutableSharedFlow<Unit>()

    private fun TestScope.waiting(network: NetworkReturns = NetworkReturns { returns }) =
        ReconnectWait(ReconnectPace(2_000) { currentTime }, network, backgroundScope).also { runCurrent() }

    /** 连不上，返回等了多久才再连。 */
    private suspend fun TestScope.fail(wait: ReconnectWait): Long {
        wait.onConnecting()
        val before = currentTime
        wait.await()
        return currentTime - before
    }

    @Test
    fun `网络没有恢复时按原来的间隔，越隔越久`() = runTest {
        val wait = waiting()
        assertEquals(listOf(2_000L, 4_000L, 8_000L, 16_000L, 32_000L, 60_000L), List(6) { fail(wait) })
    }

    @Test
    fun `等的时候网络恢复了就马上再连，再失败也从头算起`() = runTest {
        val wait = waiting()
        repeat(5) { fail(wait) }
        backgroundScope.launch {
            delay(7_000)
            returns.emit(Unit)
        }
        assertEquals(7_000L, fail(wait))
        // 域名可能还要一会儿才解析得了：几分钟里最多隔 5 秒
        assertEquals(listOf(2_000L, 4_000L, 5_000L, 5_000L), List(4) { fail(wait) })
    }

    @Test
    fun `正在连的时候网络恢复了，这次失败后马上再连，只多连一次`() = runTest {
        val wait = waiting()
        repeat(5) { fail(wait) }
        wait.onConnecting()
        returns.emit(Unit)
        val before = currentTime
        wait.await()
        assertEquals(before, currentTime)
        assertEquals(2_000L, fail(wait))
    }

    @Test
    fun `连着的时候换过网络，断开后也马上再连`() = runTest {
        val wait = waiting()
        wait.onConnecting()
        testScheduler.advanceTimeBy(20_000)
        returns.emit(Unit)
        testScheduler.advanceTimeBy(1_000)
        val before = currentTime
        wait.await()
        assertEquals(before, currentTime)
    }

    @Test
    fun `系统不报告网络的，照原来的间隔`() = runTest {
        val wait = waiting { emptyFlow() }
        assertEquals(listOf(2_000L, 4_000L), List(2) { fail(wait) })
    }

    @Test
    fun `停下以后不再看网络`() = runTest {
        val wait = waiting()
        assertEquals(1, returns.subscriptionCount.value)
        wait.stop()
        runCurrent()
        assertTrue(returns.subscriptionCount.value == 0)
    }
}
