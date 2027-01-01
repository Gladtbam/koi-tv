package io.github.gladtbam.koi.core.data.syncplay

import io.github.gladtbam.koi.core.data.ReadySession
import io.github.gladtbam.koi.core.data.readySession
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.ServerClockReading
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.SyncPlayAccess
import io.github.gladtbam.koi.core.model.SyncPlayCommand
import io.github.gladtbam.koi.core.model.SyncPlayCommandType
import io.github.gladtbam.koi.core.model.SyncPlayEvent
import io.github.gladtbam.koi.core.model.SyncPlayGroup
import io.github.gladtbam.koi.core.model.SyncPlayGroupState
import io.github.gladtbam.koi.core.model.SyncPlayQueue
import io.github.gladtbam.koi.core.model.SyncPlayQueueItem
import io.github.gladtbam.koi.core.model.SyncPlayQueueReason
import io.github.gladtbam.koi.core.model.SyncPlayService
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncPlayTest {

    private val server = ServerInfo("server-1", "家里的服务器", "10.11.0", ServerType.JELLYFIN, "http://192.168.1.10:8096")
    private val koi = Session(server, userId = "user-1", userName = "koi", accessToken = "token-1")

    private val group = SyncPlayGroup("g1", "koi 的一起看", SyncPlayGroupState.IDLE, listOf("koi"))
    private val joinedAt: Instant = Instant.parse("2026-12-20T10:00:00Z")
    private val episode1 = SyncPlayQueueItem(itemId = "ep1", playlistItemId = "p1")
    private val episode2 = SyncPlayQueueItem(itemId = "ep2", playlistItemId = "p2")

    private fun queue(reason: SyncPlayQueueReason, index: Int, lastUpdate: Instant, start: Long = 0) =
        SyncPlayQueue(reason, lastUpdate, listOf(episode1, episode2), index, start)

    private fun command(type: SyncPlayCommandType, emittedAt: Instant, position: Long = 0) = SyncPlayCommand(
        type,
        at = emittedAt.plusMillis(500),
        emittedAt = emittedAt,
        positionMillis = position,
        playlistItemId = "p1",
    )

    /** 记下发给服务器的请求；[events] 由测试发出。 */
    private class Service : SyncPlayService {
        val requests = mutableListOf<String>()
        val events = MutableSharedFlow<SyncPlayEvent>()
        var clockGate: CompletableDeferred<Unit>? = null
        var eventsSubscribed = false

        /** 离开组的请求怎么失败；为 null 时成功。 */
        var leaveError: ServerError? = null

        override suspend fun groups(session: Session) = ServerResult.Success(emptyList<SyncPlayGroup>())

        override suspend fun createGroup(session: Session, name: String) = done("create $name")

        override suspend fun joinGroup(session: Session, groupId: String) = playback("join $groupId")

        override suspend fun leaveGroup(session: Session): ServerResult<Unit> =
            done("leave").let { success -> leaveError?.let { ServerResult.Failure(it) } ?: success }

        override suspend fun play(session: Session, itemId: String, startPositionMillis: Long) =
            done("play $itemId $startPositionMillis")

        override suspend fun pause(session: Session) = done("pause")

        override suspend fun unpause(session: Session) = playback("unpause")

        override suspend fun seek(session: Session, positionMillis: Long) = playback("seek $positionMillis")

        private fun playback(request: String): ServerResult<Unit> =
            done(request).let { success -> playbackError?.let { ServerResult.Failure(it) } ?: success }

        override suspend fun nextItem(session: Session, playlistItemId: String) = done("next $playlistItemId")

        override suspend fun previousItem(session: Session, playlistItemId: String) = done("previous $playlistItemId")

        override suspend fun buffering(
            session: Session,
            at: Instant,
            positionMillis: Long,
            isPlaying: Boolean,
            playlistItemId: String,
        ) = done("buffering $playlistItemId")

        override suspend fun ready(
            session: Session,
            at: Instant,
            positionMillis: Long,
            isPlaying: Boolean,
            playlistItemId: String,
        ) = done("ready $playlistItemId")

        /** 报延迟的请求怎么失败；为 null 时成功。 */
        var pingError: ServerError? = null
        var pings = 0

        /** 服务器已经把这台设备算作走了。 */
        var dropped = false

        /** 服务器不认得这台设备在组里的话，收到延迟时会说。 */
        override suspend fun ping(session: Session, pingMillis: Long): ServerResult<Unit> {
            pings++
            if (dropped) events.emit(SyncPlayEvent.NotInGroup)
            return pingError?.let { ServerResult.Failure(it) } ?: ServerResult.Success(Unit)
        }

        /** 播放、跳转的请求怎么失败；为 null 时成功。 */
        var playbackError: ServerError? = null

        override suspend fun setIgnoreWait(session: Session, ignore: Boolean) = done("ignoreWait $ignore")

        override suspend fun serverClock(session: Session): ServerResult<ServerClockReading> {
            clockGate?.await()
            val now = Instant.parse("2026-12-20T10:00:01Z")
            return ServerResult.Success(ServerClockReading(now, now))
        }

        override fun events(session: Session): Flow<SyncPlayEvent> {
            eventsSubscribed = true
            return events
        }

        private fun done(request: String): ServerResult<Unit> {
            requests += request
            return ServerResult.Success(Unit)
        }
    }

    private val service = Service()
    private val logs = mutableListOf<String>()
    private lateinit var ready: ReadySession

    /** 保存着的当前会话，里面有一起看的权限。 */
    private val stored = MutableStateFlow<Session?>(null)

    /** 连上服务器（前台、有账号）的 [SyncPlay]。 */
    private fun TestScope.connected(
        session: Session? = koi,
        access: SyncPlayAccess? = SyncPlayAccess.CREATE_AND_JOIN,
    ): SyncPlay {
        stored.value = session?.copy(syncPlay = access)
        val ready = readySession(flowOf(session)).also { ready = it }
        val syncPlay = SyncPlay(ready, stored, service, backgroundScope, ServerClock(Instant::now), logs::add)
        syncPlay.start()
        ready.setForeground(true)
        runCurrent()
        return syncPlay
    }

    private suspend fun join() {
        service.events.emit(SyncPlayEvent.Joined(group, joinedAt))
    }

    @Test
    fun `连上时先离开上次没来得及离开的组`() = runTest {
        val syncPlay = connected()

        assertEquals(SyncPlayAccess.CREATE_AND_JOIN, syncPlay.access.value)
        assertEquals(listOf("leave"), service.requests)
        assertTrue(service.eventsSubscribed)
    }

    @Test
    fun `离开上次的组没送到时过一会儿再试，送到后不再试`() = runTest {
        service.leaveError = ServerError.UNREACHABLE
        connected()
        assertEquals(listOf("leave"), service.requests)
        assertTrue(service.eventsSubscribed)

        advanceTimeBy(SyncPlay.LEAVE_RETRY_MIN_MS + 1)
        assertEquals(listOf("leave", "leave"), service.requests)

        service.leaveError = null
        advanceTimeBy(SyncPlay.LEAVE_RETRY_MIN_MS * 2 + 1)
        assertEquals(listOf("leave", "leave", "leave"), service.requests)

        advanceTimeBy(SyncPlay.LEAVE_RETRY_MAX_MS * 2)
        assertEquals(3, service.requests.size)
    }

    @Test
    fun `服务器说本来就不在组里时不重试离开`() = runTest {
        // Jellyfin 这时回 403，归成 UNKNOWN
        service.leaveError = ServerError.UNKNOWN
        connected()

        advanceTimeBy(SyncPlay.LEAVE_RETRY_MAX_MS * 2)
        assertEquals(listOf("leave"), service.requests)
    }

    @Test
    fun `自己加入组以后不再重试离开`() = runTest {
        service.leaveError = ServerError.UNREACHABLE
        val syncPlay = connected()
        service.requests.clear()

        syncPlay.join("g1")
        advanceTimeBy(SyncPlay.LEAVE_RETRY_MAX_MS * 2)

        assertEquals(listOf("join g1"), service.requests)
    }

    @Test
    fun `权限读到以后才连，被管理员去掉后离开组并断开`() = runTest {
        val syncPlay = connected(access = null)
        assertEquals(SyncPlayAccess.NONE, syncPlay.access.value)
        assertFalse(service.eventsSubscribed)

        stored.update { it?.copy(syncPlay = SyncPlayAccess.JOIN) }
        runCurrent()
        assertEquals(SyncPlayAccess.JOIN, syncPlay.access.value)
        assertTrue(service.eventsSubscribed)
        join()
        runCurrent()

        // 只是可以做的事多了，不用重新连
        stored.update { it?.copy(syncPlay = SyncPlayAccess.CREATE_AND_JOIN) }
        runCurrent()
        assertEquals(SyncPlayAccess.CREATE_AND_JOIN, syncPlay.access.value)
        assertTrue(syncPlay.state.value is SyncPlayState.InGroup)

        service.requests.clear()
        stored.update { it?.copy(syncPlay = SyncPlayAccess.NONE) }
        runCurrent()
        assertEquals(SyncPlayAccess.NONE, syncPlay.access.value)
        assertEquals(listOf("leave"), service.requests)
        assertEquals(SyncPlayState.Off, syncPlay.state.value)
    }

    @Test
    fun `账号不能用一起看时不离开也不接收消息`() = runTest {
        val syncPlay = connected(access = SyncPlayAccess.NONE)

        assertEquals(SyncPlayAccess.NONE, syncPlay.access.value)
        assertEquals(emptyList<String>(), service.requests)
        assertFalse(service.eventsSubscribed)
    }

    @Test
    fun `加入后收到播放列表，没有播放页时请应用打开播放页`() = runTest {
        val syncPlay = connected()
        val requests = mutableListOf<PlaybackRequest>()
        backgroundScope.launch { syncPlay.playRequests.collect { requests += it } }
        runCurrent()

        join()
        service.events.emit(
            SyncPlayEvent.QueueChanged(queue(SyncPlayQueueReason.NEW_PLAYLIST, 0, joinedAt, start = 129_000)),
        )
        runCurrent()

        val state = syncPlay.state.value as SyncPlayState.InGroup
        assertEquals(group, state.group)
        assertEquals(episode1, state.queue?.current)
        assertEquals(
            listOf(PlaybackRequest(itemId = "ep1", startPositionMillis = 129_000, exactPosition = true)),
            requests,
        )
    }

    @Test
    fun `睡眠定时到了离开组以后，组换下一项不再打开播放页`() = runTest {
        val syncPlay = connected()
        val requests = mutableListOf<PlaybackRequest>()
        backgroundScope.launch { syncPlay.playRequests.collect { requests += it } }
        runCurrent()
        // 连上时离开上次的组，不算
        service.requests.clear()
        syncPlay.leaveNow()
        runCurrent()
        assertEquals(emptyList<String>(), service.requests)

        join()
        service.requests.clear()
        syncPlay.leaveNow()
        // 服务器还没处理完离开，组就换了
        assertEquals(SyncPlayState.Off, syncPlay.state.value)
        service.events.emit(
            SyncPlayEvent.QueueChanged(queue(SyncPlayQueueReason.NEXT_ITEM, 1, joinedAt.plusSeconds(10))),
        )
        runCurrent()
        assertEquals(listOf("leave"), service.requests)
        assertEquals(emptyList<PlaybackRequest>(), requests)
    }

    @Test
    fun `晚到的旧播放列表不用，不换集的变动也不重新加载`() = runTest {
        val syncPlay = connected()
        val requests = mutableListOf<PlaybackRequest>()
        backgroundScope.launch { syncPlay.playRequests.collect { requests += it } }
        runCurrent()
        join()
        service.events.emit(
            SyncPlayEvent.QueueChanged(queue(SyncPlayQueueReason.NEXT_ITEM, 1, joinedAt.plusSeconds(10))),
        )
        runCurrent()

        service.events.emit(
            SyncPlayEvent.QueueChanged(queue(SyncPlayQueueReason.NEW_PLAYLIST, 0, joinedAt.plusSeconds(5))),
        )
        service.events.emit(SyncPlayEvent.QueueChanged(queue(SyncPlayQueueReason.OTHER, 1, joinedAt.plusSeconds(20))))
        runCurrent()

        assertEquals(episode2, (syncPlay.state.value as SyncPlayState.InGroup).queue?.current)
        assertEquals(listOf(PlaybackRequest(itemId = "ep2", startPositionMillis = 0, exactPosition = true)), requests)
    }

    @Test
    fun `有播放页时播放列表和指令交给播放页，加入之前发出的指令丢掉`() = runTest {
        val syncPlay = connected()
        val toPlayer = mutableListOf<GroupPlayerEvent>()
        val requests = mutableListOf<PlaybackRequest>()
        backgroundScope.launch { syncPlay.playerEvents().collect { toPlayer += it } }
        backgroundScope.launch { syncPlay.playRequests.collect { requests += it } }
        runCurrent()
        join()
        runCurrent()

        service.events.emit(SyncPlayEvent.QueueChanged(queue(SyncPlayQueueReason.NEW_PLAYLIST, 0, joinedAt)))
        val stale = command(SyncPlayCommandType.PAUSE, joinedAt.minusSeconds(1))
        val fresh = command(SyncPlayCommandType.UNPAUSE, joinedAt.plusSeconds(1), position = 2_000)
        service.events.emit(SyncPlayEvent.Command(stale))
        service.events.emit(SyncPlayEvent.Command(fresh))
        runCurrent()

        assertEquals(listOf(GroupPlayerEvent.Load(episode1, 0), GroupPlayerEvent.Command(fresh)), toPlayer)
        assertEquals(emptyList<PlaybackRequest>(), requests)
    }

    @Test
    fun `时钟还没量好时先留着最后一条指令，量好后再交给播放页`() = runTest {
        val gate = CompletableDeferred<Unit>()
        service.clockGate = gate
        val syncPlay = connected()
        val toPlayer = mutableListOf<GroupPlayerEvent>()
        backgroundScope.launch { syncPlay.playerEvents().collect { toPlayer += it } }
        runCurrent()
        join()
        runCurrent()

        val pause = command(SyncPlayCommandType.PAUSE, joinedAt.plusSeconds(1))
        val unpause = command(SyncPlayCommandType.UNPAUSE, joinedAt.plusSeconds(2))
        service.events.emit(SyncPlayEvent.Command(pause))
        service.events.emit(SyncPlayEvent.Command(unpause))
        runCurrent()
        assertEquals(emptyList<GroupPlayerEvent>(), toPlayer)

        gate.complete(Unit)
        runCurrent()
        assertEquals(listOf(GroupPlayerEvent.Command(unpause)), toPlayer)
    }

    @Test
    fun `在组里时播放和换集交给组，不在组里由调用方自己播放`() = runTest {
        val syncPlay = connected()
        service.requests.clear()
        assertFalse(syncPlay.playInGroup(PlaybackRequest(itemId = "ep1")))
        assertFalse(syncPlay.next())

        join()
        service.events.emit(SyncPlayEvent.QueueChanged(queue(SyncPlayQueueReason.NEW_PLAYLIST, 0, joinedAt)))
        runCurrent()
        assertTrue(syncPlay.playInGroup(PlaybackRequest(itemId = "ep2", startPositionMillis = 3_000)))
        assertTrue(syncPlay.next())
        assertFalse(syncPlay.previous())
        runCurrent()

        assertEquals(listOf("play ep2 3000", "next p1"), service.requests)
    }

    @Test
    fun `同一个用户再加入不重复，有人离开时去掉一个`() = runTest {
        val syncPlay = connected()
        join()
        service.events.emit(SyncPlayEvent.UserJoined("koi"))
        service.events.emit(SyncPlayEvent.UserJoined("家人"))
        runCurrent()
        assertEquals(listOf("koi", "家人"), (syncPlay.state.value as SyncPlayState.InGroup).group.participants)

        service.events.emit(SyncPlayEvent.UserLeft("家人"))
        runCurrent()
        assertEquals(listOf("koi"), (syncPlay.state.value as SyncPlayState.InGroup).group.participants)
    }

    @Test
    fun `退到后台一会儿后断开，还在组里时离开`() = runTest {
        val syncPlay = connected()
        join()
        runCurrent()
        service.requests.clear()

        ready.setForeground(false)
        advanceTimeBy(ReadySession.AWAY_AFTER_MS - 1_000)
        runCurrent()
        assertTrue(syncPlay.state.value is SyncPlayState.InGroup)

        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(SyncPlayState.Off, syncPlay.state.value)
        assertEquals(listOf("leave"), service.requests)
    }

    @Test
    fun `同一个账号换了地址时还在组里，连上后再问服务器，换了账号才离开`() = runTest {
        stored.value = koi.copy(syncPlay = SyncPlayAccess.CREATE_AND_JOIN)
        val active = MutableStateFlow<Session?>(koi)
        val ready = readySession(active)
        val syncPlay = SyncPlay(ready, stored, service, backgroundScope, ServerClock(Instant::now), logs::add)
        syncPlay.start()
        ready.setForeground(true)
        runCurrent()
        join()
        runCurrent()
        service.requests.clear()

        active.value = koi.copy(server = server.copy(baseUrl = "https://nas.example.com"))
        runCurrent()
        assertTrue(syncPlay.state.value is SyncPlayState.InGroup)
        assertEquals(emptyList<String>(), service.requests)
        // 服务器把这台设备算作走了，就重新加入
        service.dropped = true
        service.events.emit(SyncPlayEvent.Connected)
        runCurrent()
        assertEquals(listOf("join g1"), service.requests)

        active.value = koi.copy(userId = "user-2")
        runCurrent()
        assertEquals(SyncPlayState.Off, syncPlay.state.value)
        assertEquals("leave", service.requests[1])
    }

    @Test
    fun `服务器说已离开时不再跟着组`() = runTest {
        val syncPlay = connected()
        join()
        runCurrent()

        service.events.emit(SyncPlayEvent.Left)
        runCurrent()

        assertEquals(SyncPlayState.Off, syncPlay.state.value)
        assertFalse(syncPlay.playInGroup(PlaybackRequest(itemId = "ep1")))
    }

    @Test
    fun `在组里时断线又连上，马上问服务器自己还在不在`() = runTest {
        val syncPlay = connected()
        val toPlayer = mutableListOf<GroupPlayerEvent>()
        backgroundScope.launch { syncPlay.playerEvents().collect { toPlayer += it } }
        // 第一次连上时不在组里，不用问
        service.events.emit(SyncPlayEvent.Connected)
        runCurrent()
        assertEquals(0, service.pings)
        join()
        advanceTimeBy(ClockSync.GREEDY_INTERVAL_MS * ClockSync.GREEDY_SAMPLES)
        val before = service.pings

        // 服务器重启完还没准备好，先答不上来
        service.pingError = ServerError.SERVER_DOWN
        service.events.emit(SyncPlayEvent.Connected)
        runCurrent()
        assertEquals(before + 1, service.pings)
        assertEquals(emptyList<GroupPlayerEvent>(), toPlayer)
        service.pingError = null
        advanceTimeBy(SyncPlay.MEMBERSHIP_RETRY_MS + 1)
        assertEquals(before + 2, service.pings)
        assertEquals(listOf(GroupPlayerEvent.Reconnected), toPlayer)
    }

    @Test
    fun `断线时被服务器算作走了，组还在就重新加入，没有了才算离开`() = runTest {
        val syncPlay = connected()
        val notices = mutableListOf<SyncPlayNotice>()
        backgroundScope.launch { syncPlay.notices.collect { notices += it } }
        // 本来就不在组里的不管
        service.requests.clear()
        service.events.emit(SyncPlayEvent.NotInGroup)
        runCurrent()
        assertEquals(emptyList<String>(), service.requests)
        join()
        runCurrent()
        notices.clear()

        service.dropped = true
        service.events.emit(SyncPlayEvent.Connected)
        runCurrent()
        assertEquals(listOf("join g1"), service.requests)
        service.dropped = false
        join()
        runCurrent()
        assertTrue(syncPlay.state.value is SyncPlayState.InGroup)
        assertEquals(listOf<SyncPlayNotice>(SyncPlayNotice.Joined(group.name)), notices)

        // 服务器重启过，组没有了
        service.events.emit(SyncPlayEvent.NotInGroup)
        service.events.emit(SyncPlayEvent.GroupGone)
        runCurrent()
        assertEquals(SyncPlayState.Off, syncPlay.state.value)
        assertEquals(SyncPlayNotice.GroupGone, notices.last())

        // 不让加入
        join()
        runCurrent()
        service.playbackError = ServerError.NOT_ALLOWED
        service.events.emit(SyncPlayEvent.NotInGroup)
        runCurrent()
        assertEquals(SyncPlayState.Off, syncPlay.state.value)
        assertEquals(SyncPlayNotice.Left, notices.last())
    }

    @Test
    fun `重新加入时网络还不稳，过一会儿再试，一直连不上才算离开`() = runTest {
        val syncPlay = connected()
        join()
        runCurrent()
        service.requests.clear()
        service.playbackError = ServerError.UNREACHABLE

        service.events.emit(SyncPlayEvent.NotInGroup)
        runCurrent()
        assertTrue(syncPlay.state.value is SyncPlayState.InGroup)
        service.playbackError = null
        advanceTimeBy(SyncPlay.MEMBERSHIP_RETRY_MS + 1)
        assertEquals(listOf("join g1", "join g1"), service.requests)
        join()
        advanceTimeBy(SyncPlay.MEMBERSHIP_RETRY_MS * 3)
        assertEquals("加入了就不再试", 2, service.requests.size)

        service.playbackError = ServerError.UNREACHABLE
        service.events.emit(SyncPlayEvent.NotInGroup)
        advanceTimeBy(SyncPlay.MEMBERSHIP_RETRY_MS * (SyncPlay.MEMBERSHIP_TRIES + 1))
        assertEquals(SyncPlayState.Off, syncPlay.state.value)
    }

    @Test
    fun `没在跟着看时断过线，重新加入后不打开播放页，也让组不用等`() = runTest {
        val syncPlay = connected()
        val playRequests = mutableListOf<PlaybackRequest>()
        backgroundScope.launch { syncPlay.playRequests.collect { playRequests += it } }
        join()
        val playing = queue(SyncPlayQueueReason.NEW_PLAYLIST, index = 0, lastUpdate = joinedAt)
        service.events.emit(SyncPlayEvent.QueueChanged(playing))
        // 退出了播放页，还留在组里
        syncPlay.setIgnoreWait(true).await()
        playRequests.clear()
        service.requests.clear()

        service.events.emit(SyncPlayEvent.NotInGroup)
        join()
        service.events.emit(SyncPlayEvent.QueueChanged(playing))
        runCurrent()
        assertEquals(listOf("join g1", "ignoreWait true"), service.requests)
        assertEquals(emptyList<PlaybackRequest>(), playRequests)

        // 播放列表动过、还是同一项，也一样
        service.events.emit(SyncPlayEvent.NotInGroup)
        join()
        service.events.emit(SyncPlayEvent.QueueChanged(playing.copy(lastUpdate = joinedAt.plusSeconds(5))))
        runCurrent()
        assertEquals(emptyList<PlaybackRequest>(), playRequests)

        // 断线时组换了一项：和没断线时一样，打开播放页
        service.events.emit(SyncPlayEvent.NotInGroup)
        join()
        val next = queue(SyncPlayQueueReason.NEW_PLAYLIST, index = 1, lastUpdate = joinedAt.plusSeconds(10))
        service.events.emit(SyncPlayEvent.QueueChanged(next))
        runCurrent()
        assertEquals(listOf("ep2"), playRequests.map { it.itemId })
    }

    @Test
    fun `正在跟着看时断过线，重新加入后重新加载同一项`() = runTest {
        val syncPlay = connected()
        val toPlayer = mutableListOf<GroupPlayerEvent>()
        backgroundScope.launch { syncPlay.playerEvents().collect { toPlayer += it } }
        join()
        val playing = queue(SyncPlayQueueReason.NEW_PLAYLIST, index = 0, lastUpdate = joinedAt)
        service.events.emit(SyncPlayEvent.QueueChanged(playing))
        syncPlay.setIgnoreWait(false).await()
        toPlayer.clear()

        service.events.emit(SyncPlayEvent.NotInGroup)
        join()
        service.events.emit(SyncPlayEvent.QueueChanged(playing))
        runCurrent()
        assertEquals(listOf<GroupPlayerEvent>(GroupPlayerEvent.Load(episode1, 0)), toPlayer)
    }

    @Test
    fun `断线时组换成了不能看的，算离开了；真的在组里时只提示`() = runTest {
        val syncPlay = connected()
        join()
        service.events.emit(SyncPlayEvent.LibraryAccessDenied)
        runCurrent()
        assertTrue(syncPlay.state.value is SyncPlayState.InGroup)

        service.events.emit(SyncPlayEvent.NotInGroup)
        runCurrent()
        service.events.emit(SyncPlayEvent.LibraryAccessDenied)
        runCurrent()
        assertEquals(SyncPlayState.Off, syncPlay.state.value)
    }

    @Test
    fun `正在重新加入时离开，不会又被加回去`() = runTest {
        val syncPlay = connected()
        for (leave in listOf<suspend () -> Unit>({ syncPlay.leave() }, { syncPlay.leaveNow() })) {
            syncPlay.join("g1")
            join()
            runCurrent()
            assertTrue(syncPlay.state.value is SyncPlayState.InGroup)
            service.playbackError = ServerError.UNREACHABLE
            service.events.emit(SyncPlayEvent.NotInGroup)
            runCurrent()
            leave()
            runCurrent()
            service.requests.clear()
            service.playbackError = null
            advanceTimeBy(SyncPlay.MEMBERSHIP_RETRY_MS * 3)
            assertEquals(emptyList<String>(), service.requests)

            // 离开前发出的那次其实加入了：再离开一次
            join()
            runCurrent()
            assertEquals(SyncPlayState.Off, syncPlay.state.value)
            assertEquals(listOf("leave"), service.requests)
        }
    }

    @Test
    fun `知道播放和跳转有没有送到`() = runTest {
        val syncPlay = connected()
        assertFalse("不在组里", syncPlay.unpause().await())
        join()
        assertTrue(syncPlay.unpause().await())
        service.playbackError = ServerError.UNREACHABLE
        assertFalse(syncPlay.unpause().await())
        assertFalse(syncPlay.seek(5_000).await())
    }
}
