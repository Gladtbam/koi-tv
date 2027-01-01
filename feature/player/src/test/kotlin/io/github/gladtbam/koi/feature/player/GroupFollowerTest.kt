package io.github.gladtbam.koi.feature.player

import androidx.media3.common.Player
import io.github.gladtbam.koi.core.data.AccountGate
import io.github.gladtbam.koi.core.data.AccountGateState
import io.github.gladtbam.koi.core.data.ReadySession
import io.github.gladtbam.koi.core.data.ServerAddresses
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.data.syncplay.ServerClock
import io.github.gladtbam.koi.core.data.syncplay.SyncPlay
import io.github.gladtbam.koi.core.model.ServerClockReading
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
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
import io.github.gladtbam.koi.core.testing.FakeLocalNetworkAccess
import io.github.gladtbam.koi.core.testing.FakeServerProxies
import io.github.gladtbam.koi.core.testing.testSession
import io.github.gladtbam.koi.core.testing.unused
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 跟着一起看的组时，这台电视放不了、播完了怎么办。执行组的指令要算的见 [GroupSyncTest]。 */
@OptIn(ExperimentalCoroutinesApi::class)
class GroupFollowerTest {
    private class FakePlayer(private val now: () -> Long = { 0L }) : Player by unused() {
        var state = Player.STATE_READY
            set(value) {
                hold()
                field = value
            }
        private var wanted = false
        private var base = 0L
        private var since = 0L
        val seeks = mutableListOf<Long>()

        /** 位置停在现在的地方，从这一刻重新算。 */
        private fun hold() {
            base = currentPosition
            since = now()
        }

        override fun getPlaybackState() = state
        override fun getCurrentPosition() = base + if (isPlaying) now() - since else 0
        override fun getPlayWhenReady() = wanted
        override fun isPlaying() = wanted && state == Player.STATE_READY
        override fun getDuration() = 3_600_000L

        override fun play() {
            hold()
            wanted = true
        }

        override fun pause() {
            hold()
            wanted = false
        }

        override fun seekTo(positionMs: Long) {
            seeks += positionMs
            hold()
            base = positionMs
        }
    }

    private val requests = mutableListOf<String>()

    /** 换成了哪一项，是不是往后换了一项。 */
    private val loaded = mutableListOf<Pair<String, Boolean>>()
    private val events = MutableSharedFlow<SyncPlayEvent>()

    private val service = object : SyncPlayService by unused() {
        override suspend fun leaveGroup(session: Session) = ServerResult.Success(Unit)

        override suspend fun ping(session: Session, pingMillis: Long) = ServerResult.Success(Unit)

        override suspend fun serverClock(session: Session) =
            ServerResult.Success(time().let { ServerClockReading(it, it) })

        override suspend fun buffering(
            session: Session,
            at: Instant,
            positionMillis: Long,
            isPlaying: Boolean,
            playlistItemId: String,
        ) = done("卡住了")

        override suspend fun unpause(session: Session) = done("播放")

        override suspend fun pause(session: Session) = done("暂停")

        override suspend fun seek(session: Session, positionMillis: Long) = done("跳转")

        override suspend fun nextItem(session: Session, playlistItemId: String) = done("下一项")

        override suspend fun setIgnoreWait(session: Session, ignore: Boolean) = done(if (ignore) "不用等" else "要等")

        override suspend fun ready(
            session: Session,
            at: Instant,
            positionMillis: Long,
            isPlaying: Boolean,
            playlistItemId: String,
        ) = done("准备好了")

        override fun events(session: Session) = events

        private suspend fun done(request: String): ServerResult<Unit> {
            requests += request
            if (!unreachable) return ServerResult.Success(Unit)
            delay(REQUEST_TIMEOUT_MS)
            return ServerResult.Failure(ServerError.UNREACHABLE)
        }
    }

    private var player: FakePlayer? = FakePlayer()

    /** 本地和服务器共用的时间。 */
    private var time: () -> Instant = Instant::now

    /** 连不上服务器，请求过 [REQUEST_TIMEOUT_MS] 才失败。 */
    private var unreachable = false
    private var finished = false

    /** 在组里跟着播 a，后面还有 b。 */
    private suspend fun TestScope.following(elapsedRealtime: () -> Long = { 0L }): GroupFollower {
        val session = testSession.copy(syncPlay = SyncPlayAccess.CREATE_AND_JOIN)
        val sessions = object : SessionRepository by unused() {
            override val activeSession = flowOf(session)
        }
        val gate = object : AccountGate by unused() {
            override val state = MutableStateFlow<AccountGateState>(AccountGateState.Entered(session.key))
        }
        val addresses = object : ServerAddresses by unused() {
            override val checks = MutableStateFlow(0)
            override fun isChecked(server: ServerInfo) = true
            override fun setForeground(visible: Boolean) = Unit
        }
        val ready = ReadySession(sessions, gate, addresses, FakeLocalNetworkAccess(), FakeServerProxies())
        val syncPlay = SyncPlay(ready, sessions, service, backgroundScope, ServerClock(time))
        syncPlay.start()
        ready.setForeground(true)
        runCurrent()
        val group = SyncPlayGroup("g", "一起看", SyncPlayGroupState.PLAYING, listOf("我"))
        events.emit(SyncPlayEvent.Joined(group, Instant.EPOCH))
        val items = listOf(SyncPlayQueueItem("a", "1"), SyncPlayQueueItem("b", "2"))
        events.emit(
            SyncPlayEvent.QueueChanged(SyncPlayQueue(SyncPlayQueueReason.NEW_PLAYLIST, Instant.now(), items, 0, 0)),
        )
        runCurrent()
        val follower = GroupFollower(
            syncPlay,
            backgroundScope,
            player = { player },
            load = { request, toNext -> loaded += request.itemId to toNext },
            finish = { finished = true },
            elapsedRealtime = elapsedRealtime,
        )
        assertTrue(follower.beginLoad("a"))
        expect("要等")
        return follower
    }

    private fun TestScope.expect(vararg sent: String) {
        runCurrent()
        assertEquals(sent.toList(), requests)
        requests.clear()
    }

    @Test
    fun `放不了时告诉组不用等，只说一次，重试时再让组等`() = runTest {
        val follower = following()
        follower.onFailed()
        follower.onFailed()
        expect("不用等")
        follower.onPlayerCreated()
        follower.onReady()
        expect("要等", "准备好了")
        // 换播放方式时本来就在等
        follower.onPlayerCreated()
        expect()

        follower.onFailed()
        expect("不用等")
        assertTrue(follower.beginLoad("a"))
        expect("要等")
    }

    @Test
    fun `没跟着组时放不了，不用告诉谁`() = runTest {
        val follower = following()
        assertFalse(follower.beginLoad("自己选的"))
        expect("不用等")
        follower.onFailed()
        follower.onPlayerCreated()
        expect()
        assertNull(follower.ended())
    }

    @Test
    fun `播完了让组换下一项，一直没换就退出`() = runTest {
        val follower = following()
        player!!.state = Player.STATE_ENDED
        assertEquals(true, follower.ended())
        expect("下一项")
        advanceTimeBy(GroupSync.NEXT_TIMEOUT_MS + 1)
        assertTrue(finished)
    }

    @Test
    fun `组换过去了、有人跳回去接着看时不退出`() = runTest {
        val follower = following()
        player!!.state = Player.STATE_ENDED
        follower.ended()
        follower.beginLoad("b")
        advanceTimeBy(GroupSync.NEXT_TIMEOUT_MS + 1)
        assertFalse(finished)

        assertTrue(follower.beginLoad("a"))
        assertEquals(true, follower.ended())
        player!!.state = Player.STATE_READY
        advanceTimeBy(GroupSync.NEXT_TIMEOUT_MS + 1)
        assertFalse(finished)
    }

    @Test
    fun `分得清组是往后换了一项，还是往回换、另外选了一集`() = runTest {
        val follower = following()
        follower.attach()
        runCurrent()
        val items = listOf(SyncPlayQueueItem("a", "1"), SyncPlayQueueItem("b", "2"))
        suspend fun move(reason: SyncPlayQueueReason, index: Int, seconds: Long) {
            val at = Instant.now().plusSeconds(seconds)
            events.emit(SyncPlayEvent.QueueChanged(SyncPlayQueue(reason, at, items, index, 0)))
            runCurrent()
        }
        move(SyncPlayQueueReason.NEXT_ITEM, 1, 1)
        move(SyncPlayQueueReason.PREVIOUS_ITEM, 0, 2)
        move(SyncPlayQueueReason.SET_CURRENT_ITEM, 1, 3)
        assertEquals(listOf("b" to true, "a" to false, "b" to false), loaded)
    }

    private val start: Instant = Instant.parse("2026-12-31T20:00:00Z")

    /** 组一起从头播了一会儿，播放器的位置跟着测试的时间走。 */
    private suspend fun TestScope.playing(): Pair<GroupFollower, FakePlayer> {
        val now = { testScheduler.currentTime }
        time = { start.plusMillis(now()) }
        val fake = FakePlayer(now).also { player = it }
        val follower = following(elapsedRealtime = now)
        follower.attach()
        runCurrent()
        val at = time().plusMillis(500)
        events.emit(SyncPlayEvent.Command(SyncPlayCommand(SyncPlayCommandType.UNPAUSE, at, time(), 0, "1")))
        follower.onReady()
        advanceTimeBy(20_500)
        assertEquals(20_000, fake.currentPosition)
        assertEquals(emptyList<Long>(), fake.seeks)
        requests.clear()
        return follower to fake
    }

    private fun TestScope.stall(follower: GroupFollower, fake: FakePlayer, millis: Long) {
        fake.state = Player.STATE_BUFFERING
        follower.onBuffering()
        advanceTimeBy(millis)
        fake.state = Player.STATE_READY
        follower.onReady()
        runCurrent()
    }

    @Test
    fun `卡住很久、组停下来等过，恢复后接着播，不跳到所有人前面`() = runTest {
        val (follower, fake) = playing()
        stall(follower, fake, millis = 15_000)
        expect("卡住了", "准备好了")
        advanceTimeBy(60_000)
        assertEquals(emptyList<Long>(), fake.seeks)
        assertEquals(80_000, fake.currentPosition)
    }

    @Test
    fun `卡住的时间不长，组没有等，恢复后跳过去追上`() = runTest {
        val (follower, fake) = playing()
        stall(follower, fake, millis = 2_500)
        expect()
        advanceTimeBy(10_000)
        assertEquals(1, fake.seeks.size)
        assertEquals(32_500.0, fake.currentPosition.toDouble(), 50.0)
    }

    @Test
    fun `卡住时断了网，组没有等，恢复后跳过去追上`() = runTest {
        val (follower, fake) = playing()
        unreachable = true
        stall(follower, fake, millis = 15_000)
        unreachable = false
        // 过几秒才知道没有送到，这期间先不动
        assertEquals(emptyList<Long>(), fake.seeks)
        advanceTimeBy(REQUEST_TIMEOUT_MS + 10_000)
        assertEquals(1, fake.seeks.size)
        assertEquals(testScheduler.currentTime - 500.0, fake.currentPosition.toDouble(), 50.0)
        assertEquals(listOf("卡住了", "准备好了"), requests)
    }

    @Test
    fun `正在追的时候断了网，恢复后不会跳过头`() = runTest {
        val (follower, fake) = playing()
        stall(follower, fake, millis = 2_500)
        while (fake.seeks.isEmpty()) advanceTimeBy(100)
        unreachable = true
        stall(follower, fake, millis = 30_000)
        advanceTimeBy(GroupSync.DRIFT_CHECK_INTERVAL_MS + 1)
        assertEquals(2, fake.seeks.size)
        assertEquals(testScheduler.currentTime - 500.0, fake.currentPosition.toDouble(), 50.0)
    }

    @Test
    fun `组播过了这台电视上的片尾，跳几次到不了就退出，不一直问下去`() = runTest {
        val (follower, fake) = playing()
        val seek = SyncPlayCommand(SyncPlayCommandType.SEEK, time(), time(), 9_000_000, "1")
        repeat(10) {
            events.emit(SyncPlayEvent.Command(seek))
            runCurrent()
            if (!finished) follower.onReady()
        }
        assertTrue(finished)
        expect("准备好了", "准备好了", "准备好了")
        assertEquals(3, fake.seeks.size)
    }

    @Test
    fun `刚告诉组卡住就好了，先后不会颠倒`() = runTest {
        val (follower, fake) = playing()
        unreachable = true
        stall(follower, fake, millis = GroupSync.BUFFERING_REPORT_DELAY_MS + 1)
        // 等结果时又卡住了，还是同一次
        fake.state = Player.STATE_BUFFERING
        follower.onBuffering()
        advanceTimeBy(REQUEST_TIMEOUT_MS * 2)
        expect("卡住了")
        unreachable = false
        fake.state = Player.STATE_READY
        follower.onReady()
        expect("准备好了")
    }

    @Test
    fun `连不上服务器时跳转和播放只在这台电视上，不会又被拉回去`() = runTest {
        val (follower, fake) = playing()
        unreachable = true
        assertTrue(follower.seekTo(600_000))
        advanceTimeBy(REQUEST_TIMEOUT_MS)
        runCurrent()
        assertEquals(600_000, fake.currentPosition)
        advanceTimeBy(60_000)
        assertEquals(listOf(600_000L), fake.seeks)

        assertTrue(follower.pause())
        advanceTimeBy(30_000)
        val paused = fake.currentPosition
        assertTrue(follower.play())
        advanceTimeBy(REQUEST_TIMEOUT_MS)
        runCurrent()
        assertTrue(fake.playWhenReady)
        advanceTimeBy(60_000)
        assertEquals(listOf(600_000L), fake.seeks)
        assertEquals(paused + 60_000, fake.currentPosition)
    }

    @Test
    fun `连着按了几次，没送到的旧操作不盖掉后来的`() = runTest {
        val (follower, fake) = playing()
        unreachable = true
        follower.play()
        follower.pause()
        advanceTimeBy(REQUEST_TIMEOUT_MS + 1)
        assertFalse(fake.playWhenReady)

        // 换成另一项以后，给上一项的跳转不管了
        follower.seekTo(600_000)
        follower.beginLoad("b")
        advanceTimeBy(REQUEST_TIMEOUT_MS + 1)
        assertEquals(emptyList<Long>(), fake.seeks)
    }

    @Test
    fun `断线又连上时再说一次准备好了，断线时自己动过的也回到组里`() = runTest {
        val (follower, fake) = playing()
        events.emit(SyncPlayEvent.Connected)
        expect("准备好了")

        unreachable = true
        follower.seekTo(600_000)
        advanceTimeBy(REQUEST_TIMEOUT_MS + 1)
        unreachable = false
        requests.clear()
        events.emit(SyncPlayEvent.Connected)
        expect("准备好了")
        // 服务器把组现在的状态发来
        events.emit(SyncPlayEvent.Command(SyncPlayCommand(SyncPlayCommandType.UNPAUSE, time(), time(), 24_500, "1")))
        runCurrent()
        assertEquals(24_500, fake.currentPosition)
    }

    @Test
    fun `又连上时正在缓冲，缓冲好后补一次准备好了`() = runTest {
        val (follower, fake) = playing()
        fake.state = Player.STATE_BUFFERING
        follower.onBuffering()
        events.emit(SyncPlayEvent.Connected)
        expect()
        fake.state = Player.STATE_READY
        follower.onReady()
        expect("准备好了")
        // 只补一次
        fake.state = Player.STATE_BUFFERING
        follower.onBuffering()
        fake.state = Player.STATE_READY
        follower.onReady()
        expect()
    }

    private companion object {
        const val REQUEST_TIMEOUT_MS = 4_000L
    }
}
