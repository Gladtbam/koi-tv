package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.data.dlna.CastReceiver
import io.github.gladtbam.koi.core.data.dlna.CastRenderer
import io.github.gladtbam.koi.core.data.remote.RemoteControl
import io.github.gladtbam.koi.core.model.RemoteControlService
import io.github.gladtbam.koi.core.testing.FakeDeviceName
import io.github.gladtbam.koi.core.testing.unused
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AnyPlaybackTest {
    private val cast =
        CastReceiver(flowOf(false), MutableStateFlow(AccountGateState.SignedOut), CastRenderer { 0 }) {}

    @Test
    fun `播服务器上的、手机投来的都算，都停了才算没在播放`() = runTest {
        val service = object : RemoteControlService by unused() {}
        val remote = RemoteControl(readySession(flowOf(null)), service, FakeDeviceName())
        val seen = mutableListOf<Boolean>()
        backgroundScope.launch { anyPlayback(remote, cast).collect { seen += it } }
        runCurrent()
        val screen = cast.attach()
        runCurrent()
        assertEquals("只有手机投来的", listOf(false, true), seen)
        val player = backgroundScope.launch { remote.playerCommands().collect {} }
        runCurrent()
        screen.close(null)
        runCurrent()
        assertEquals("换成播服务器上的，中间没有停", listOf(false, true), seen)
        player.cancel()
        runCurrent()
        assertEquals(listOf(false, true, false), seen)
    }
}
