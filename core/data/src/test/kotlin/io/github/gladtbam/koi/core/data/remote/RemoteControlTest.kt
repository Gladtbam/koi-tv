package io.github.gladtbam.koi.core.data.remote

import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.PlaybackPermissions
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.PlaystateAction
import io.github.gladtbam.koi.core.model.RemoteCommand
import io.github.gladtbam.koi.core.model.RemoteControlService
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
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
        server = ServerInfo(id = "s1", name = "家里", baseUrl = "https://nas", version = "10.11", type = ServerType.JELLYFIN),
        userId = "u1",
        userName = "koi",
        accessToken = "t",
    )

    private class FakeSessions(initial: Session?) : SessionRepository {
        val active = MutableStateFlow(initial)
        override val activeSession: Flow<Session?> = active
        override val sessions: Flow<List<Session>> = MutableStateFlow(emptyList())
        override suspend fun setActive(session: Session) = Unit
        override suspend fun switchTo(key: String) = Unit
        override suspend fun expire(key: String) = Unit
        override suspend fun setPermissions(key: String, permissions: PlaybackPermissions) = Unit

        override suspend fun remove(key: String, next: String?) = Unit
    }

    private class FakeService : RemoteControlService {
        val commands = MutableSharedFlow<RemoteCommand>(extraBufferCapacity = 8)
        val connected = mutableListOf<String>()
        var open = 0
        override fun commands(session: Session): Flow<RemoteCommand> = commands
            .onStart { connected += session.key; open++ }
            .onCompletion { open-- }
    }

    @Test
    fun `只在前台且登录了时连接，退到后台过一会儿才断开`() = runTest {
        val service = FakeService()
        val remote = RemoteControl(FakeSessions(session), service)
        remote.start(backgroundScope)
        runCurrent()
        assertEquals(0, service.open)

        remote.setForeground(true)
        runCurrent()
        assertEquals(listOf("s1/u1"), service.connected)

        // 换页面时短暂没有页面显示，不断开
        remote.setForeground(false)
        advanceTimeBy(RemoteControl.BACKGROUND_GRACE_MS / 2)
        remote.setForeground(true)
        runCurrent()
        assertEquals(1, service.open)
        assertEquals(1, service.connected.size)

        remote.setForeground(false)
        advanceTimeBy(RemoteControl.BACKGROUND_GRACE_MS + 1)
        runCurrent()
        assertEquals(0, service.open)
    }

    @Test
    fun `退出登录时断开`() = runTest {
        val sessions = FakeSessions(session)
        val service = FakeService()
        val remote = RemoteControl(sessions, service)
        remote.start(backgroundScope)
        remote.setForeground(true)
        runCurrent()
        assertEquals(1, service.open)

        sessions.active.value = null
        runCurrent()
        assertEquals(0, service.open)
    }

    @Test
    fun `没有播放页时播放指令要求打开播放页，其他指令只转发消息`() = runTest {
        val remote = RemoteControl(FakeSessions(session), FakeService())
        val requests = mutableListOf<PlaybackRequest>()
        val messages = mutableListOf<String>()
        backgroundScope.launch { remote.playRequests.collect { requests += it } }
        backgroundScope.launch { remote.idleMessages.collect { messages += it.text } }
        runCurrent()

        remote.dispatch(RemoteCommand.Play(itemIds = listOf("a", "b"), startIndex = 1, startPositionMillis = 5_000, audioStreamIndex = 2))
        remote.dispatch(RemoteCommand.Playstate(PlaystateAction.PAUSE))
        remote.dispatch(RemoteCommand.DisplayMessage(header = null, text = "开饭了", timeoutMillis = null))
        runCurrent()

        assertEquals(listOf(PlaybackRequest(itemId = "b", startPositionMillis = 5_000, audioStreamIndex = 2)), requests)
        assertEquals(listOf("开饭了"), messages)
    }

    @Test
    fun `有播放页时所有指令都交给它，播放页关了以后又由应用处理`() = runTest {
        val remote = RemoteControl(FakeSessions(session), FakeService())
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
