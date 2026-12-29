package io.github.gladtbam.koi.feature.settings.connection

import io.github.gladtbam.koi.core.data.ConnectionResult
import io.github.gladtbam.koi.core.data.ConnectionTest
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import io.github.gladtbam.koi.feature.settings.xiaoming
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ConnectionViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class FakeTest : ConnectionTest {
        override val server: Flow<ServerInfo?> = flowOf(xiaoming.server)
        val runs = mutableListOf<Channel<ConnectionResult>>()
        override fun run(): Flow<ConnectionResult> =
            Channel<ConnectionResult>(Channel.UNLIMITED).also { runs += it }.consumeAsFlow()
    }

    private val test = FakeTest()
    private val viewModel by lazy { ConnectionViewModel(test) }
    private val state get() = viewModel.uiState.value

    @Test
    fun `打开就测，先有延迟再有网速`() {
        assertEquals(xiaoming.server, state.server)
        assertTrue(state.testing)
        assertNull(state.result.latencyMillis)

        val run = test.runs.single()
        run.trySend(ConnectionResult(latencyMillis = 12))
        assertEquals(12L, state.result.latencyMillis)
        assertTrue(state.testing)

        run.trySend(ConnectionResult(latencyMillis = 12, bitsPerSecond = 50_000_000))
        run.close()
        assertFalse(state.testing)
        assertFalse(state.failed)
        assertEquals(50_000_000L, state.result.bitsPerSecond)
    }

    @Test
    fun `正在测时不重复开始，测完可以重来，旧的结果先清掉`() {
        viewModel.start()
        assertEquals(1, test.runs.size)
        test.runs[0].trySend(ConnectionResult(latencyMillis = 12, bitsPerSecond = 50_000_000))
        test.runs[0].close()

        viewModel.start()
        assertEquals(2, test.runs.size)
        assertTrue(state.testing)
        assertNull(state.result.bitsPerSecond)
    }

    @Test
    fun `连不上时提示失败`() {
        assertFalse(state.failed)
        test.runs.single().close()
        assertTrue(state.failed)
    }

    @Test
    fun `判断够不够直接播放时留出三成余量`() {
        assertEquals(Playability.SMOOTH, Playability.of(TypicalOriginal.P1080, 15_000_000))
        assertEquals(Playability.MAY_STUTTER, Playability.of(TypicalOriginal.P1080, 12_000_000))
        assertEquals(Playability.TOO_SLOW, Playability.of(TypicalOriginal.P1080, 9_000_000))
        assertEquals(Playability.SMOOTH, Playability.of(TypicalOriginal.P2160_BLURAY, 300_000_000))
    }
}
