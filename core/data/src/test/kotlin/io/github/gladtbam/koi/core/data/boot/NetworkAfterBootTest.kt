package io.github.gladtbam.koi.core.data.boot

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NetworkAfterBootTest {

    private val never = MutableSharedFlow<Unit>()

    @Test
    fun `刚开机时等到有网络`() = runTest {
        val networks = MutableSharedFlow<Unit>()
        val waiting = launch { NetworkAfterBoot(networks) { 40_000L }.await() }
        advanceTimeBy(5_000)
        assertFalse(waiting.isCompleted)
        networks.emit(Unit)
        testScheduler.runCurrent()
        assertTrue(waiting.isCompleted)
    }

    @Test
    fun `已经有网络时不等`() = runTest {
        NetworkAfterBoot(flowOf(Unit)) { 40_000L }.await()
        assertEquals(0, currentTime)
    }

    @Test
    fun `一直没有网络时最多等 20 秒`() = runTest {
        NetworkAfterBoot(never) { 40_000L }.await()
        assertEquals(20_000, currentTime)
    }

    @Test
    fun `开机很久以后不等`() = runTest {
        NetworkAfterBoot(never) { 10 * 60_000L }.await()
        assertEquals(0, currentTime)
    }
}
