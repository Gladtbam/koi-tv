package io.github.gladtbam.koi.feature.player

import androidx.media3.common.Player
import io.github.gladtbam.koi.core.data.AccountGate
import io.github.gladtbam.koi.core.data.AccountGateState
import io.github.gladtbam.koi.core.data.ReadySession
import io.github.gladtbam.koi.core.data.ServerAddresses
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.data.syncplay.SyncPlay
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.ServerClockReading
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.SyncPlayAccess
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
    private class FakePlayer : Player by unused() {
        var state = Player.STATE_READY

        override fun getPlaybackState() = state
        override fun getCurrentPosition() = 0L
        override fun getPlayWhenReady() = false
        override fun isPlaying() = false
    }

    private val requests = mutableListOf<String>()

    /** 换成了哪一项，是不是往后换了一项。 */
    private val loaded = mutableListOf<Pair<String, Boolean>>()
    private val events = MutableSharedFlow<SyncPlayEvent>()

    private val service = object : SyncPlayService by unused() {
        override suspend fun leaveGroup(session: Session) = ServerResult.Success(Unit)

        override suspend fun ping(session: Session, pingMillis: Long) = ServerResult.Success(Unit)

        override suspend fun serverClock(session: Session) =
            ServerResult.Success(Instant.now().let { ServerClockReading(it, it) })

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

        private fun done(request: String): ServerResult<Unit> {
            requests += request
            return ServerResult.Success(Unit)
        }
    }

    private var player: FakePlayer? = FakePlayer()
    private var finished = false

    /** 在组里跟着播 a，后面还有 b。 */
    private suspend fun TestScope.following(): GroupFollower {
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
        val syncPlay = SyncPlay(ready, sessions, service, backgroundScope)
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
            elapsedRealtime = { 0L },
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
}
