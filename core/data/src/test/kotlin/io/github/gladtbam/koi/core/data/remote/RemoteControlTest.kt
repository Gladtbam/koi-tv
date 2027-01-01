package io.github.gladtbam.koi.core.data.remote

import io.github.gladtbam.koi.core.data.ReadySession
import io.github.gladtbam.koi.core.data.readySession
import io.github.gladtbam.koi.core.model.InterfaceCommand
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.PlaystateAction
import io.github.gladtbam.koi.core.model.RemoteButton
import io.github.gladtbam.koi.core.model.RemoteCommand
import io.github.gladtbam.koi.core.model.RemoteControlService
import io.github.gladtbam.koi.core.model.ServerChange
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerMessage
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.FakeDeviceName
import io.github.gladtbam.koi.core.testing.unused
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RemoteControlTest {

    private val session = Session(
        server = ServerInfo(
            id = "s1",
            name = "家里",
            baseUrl = "https://nas",
            version = "10.11",
            type = ServerType.JELLYFIN,
        ),
        userId = "u1",
        userName = "koi",
        accessToken = "t",
    )

    private class FakeService : RemoteControlService by unused() {
        val messages = MutableSharedFlow<ServerMessage>(extraBufferCapacity = 8)
        val connected = mutableListOf<String>()
        var open = 0
        override fun messages(session: Session): Flow<ServerMessage> = messages
            .onStart {
                connected += session.key
                open++
            }
            .onCompletion { open-- }
    }

    @Test
    fun `只在前台且登录了时连接，退到后台过一会儿才断开`() = runTest {
        val service = FakeService()
        val ready = readySession(flowOf(session))
        RemoteControl(ready, service, FakeDeviceName()).start(backgroundScope)
        runCurrent()
        assertEquals(0, service.open)

        ready.setForeground(true)
        runCurrent()
        assertEquals(listOf("s1/u1"), service.connected)

        // 换页面时短暂没有页面显示，不断开
        ready.setForeground(false)
        advanceTimeBy(ReadySession.AWAY_AFTER_MS / 2)
        ready.setForeground(true)
        runCurrent()
        assertEquals(1, service.open)
        assertEquals(1, service.connected.size)

        ready.setForeground(false)
        advanceTimeBy(ReadySession.AWAY_AFTER_MS + 1)
        runCurrent()
        assertEquals(0, service.open)
    }

    @Test
    fun `给电视改名后重新连接，手机上才显示新的名字`() = runTest {
        val service = FakeService()
        val ready = readySession(flowOf(session))
        val name = FakeDeviceName()
        RemoteControl(ready, service, name).start(backgroundScope)
        ready.setForeground(true)
        runCurrent()
        assertEquals(1, service.connected.size)
        name.set("客厅")
        runCurrent()
        assertEquals(2, service.connected.size)
        assertEquals("旧的断开了", 1, service.open)
        name.set("客厅")
        runCurrent()
        assertEquals("没有变就不重连", 2, service.connected.size)
    }

    @Test
    fun `退出登录时断开`() = runTest {
        val active = MutableStateFlow<Session?>(session)
        val service = FakeService()
        val ready = readySession(active)
        RemoteControl(ready, service, FakeDeviceName()).start(backgroundScope)
        ready.setForeground(true)
        runCurrent()
        assertEquals(1, service.open)

        active.value = null
        runCurrent()
        assertEquals(0, service.open)
    }

    @Test
    fun `内容变了的通知另外转发，不当作指令`() = runTest {
        val service = FakeService()
        val ready = readySession(flowOf(session))
        val remote = RemoteControl(ready, service, FakeDeviceName())
        val changes = mutableListOf<ServerChange>()
        val requests = mutableListOf<PlaybackRequest>()
        backgroundScope.launch { remote.serverChanges.collect { changes += it } }
        backgroundScope.launch { remote.playRequests.collect { requests += it } }
        remote.start(backgroundScope)
        ready.setForeground(true)
        runCurrent()

        service.messages.tryEmit(ServerChange.UserDataChanged)
        service.messages.tryEmit(RemoteCommand.Play(itemIds = listOf("a")))
        runCurrent()
        assertEquals(listOf(ServerChange.UserDataChanged), changes)
        assertEquals(listOf(PlaybackRequest(itemId = "a")), requests)
    }

    @Test
    fun `操作界面的指令有没有播放页都交给应用`() = runTest {
        val service = FakeService()
        val ready = readySession(flowOf(session))
        val control = RemoteControl(ready, service, FakeDeviceName()).apply { start(backgroundScope) }
        ready.setForeground(true)
        val pressed = mutableListOf<InterfaceCommand>()
        val toPlayer = mutableListOf<RemoteCommand>()
        backgroundScope.launch { control.interfaceCommands.collect { pressed += it } }
        runCurrent()
        service.messages.emit(InterfaceCommand.Press(RemoteButton.UP))
        runCurrent()
        backgroundScope.launch { control.playerCommands().collect { toPlayer += it } }
        runCurrent()
        service.messages.emit(InterfaceCommand.Press(RemoteButton.BACK))
        runCurrent()
        assertEquals(
            listOf(InterfaceCommand.Press(RemoteButton.UP), InterfaceCommand.Press(RemoteButton.BACK)),
            pressed,
        )
        assertEquals(emptyList<RemoteCommand>(), toPlayer)
    }

    @Test
    fun `没有播放页时播放指令要求打开播放页，其他指令只转发消息`() = runTest {
        val remote = RemoteControl(readySession(flowOf(session)), FakeService(), FakeDeviceName())
        val requests = mutableListOf<PlaybackRequest>()
        val messages = mutableListOf<String>()
        backgroundScope.launch { remote.playRequests.collect { requests += it } }
        backgroundScope.launch { remote.idleMessages.collect { messages += it.text } }
        runCurrent()

        remote.dispatch(
            RemoteCommand.Play(
                itemIds = listOf("a", "b"),
                startIndex = 1,
                startPositionMillis = 5_000,
                audioStreamIndex = 2,
            ),
        )
        remote.dispatch(RemoteCommand.Playstate(PlaystateAction.PAUSE))
        remote.dispatch(RemoteCommand.DisplayMessage(header = null, text = "开饭了", timeoutMillis = null))
        runCurrent()

        val expected = PlaybackRequest(
            itemId = "b",
            startPositionMillis = 5_000,
            audioStreamIndex = 2,
            queue = listOf("a", "b"),
            queueIndex = 1,
        )
        assertEquals(listOf(expected), requests)
        assertEquals(listOf("开饭了"), messages)
    }

    @Test
    fun `有播放页时所有指令都交给它，播放页关了以后又由应用处理`() = runTest {
        val remote = RemoteControl(readySession(flowOf(session)), FakeService(), FakeDeviceName())
        val requests = mutableListOf<PlaybackRequest>()
        val toPlayer = mutableListOf<RemoteCommand>()
        backgroundScope.launch { remote.playRequests.collect { requests += it } }
        val player = backgroundScope.launch { remote.playerCommands().collect { toPlayer += it } }
        runCurrent()

        val play = RemoteCommand.Play(itemIds = listOf("a"))
        remote.dispatch(play)
        remote.dispatch(RemoteCommand.Playstate(PlaystateAction.SEEK, seekPositionMillis = 60_000))
        runCurrent()
        assertEquals(listOf(play, RemoteCommand.Playstate(PlaystateAction.SEEK, 60_000)), toPlayer)
        assertEquals(emptyList<PlaybackRequest>(), requests)

        player.cancel()
        runCurrent()
        remote.dispatch(play)
        runCurrent()
        assertEquals(listOf(PlaybackRequest(itemId = "a")), requests)
    }
}
