package io.github.gladtbam.koi.feature.player

import androidx.media3.common.Player
import io.github.gladtbam.koi.core.model.FilmPart
import io.github.gladtbam.koi.core.model.FilmParts
import io.github.gladtbam.koi.core.model.OtherDevice
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.PlayingElsewhere
import io.github.gladtbam.koi.core.model.RemoteCommand
import io.github.gladtbam.koi.core.model.RemoteControlService
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.unused
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HandoverTest {
    private val phone = OtherDevice("phone", "Pixel 9", "Jellyfin Android")

    private class FakePlayer : Player by unused() {
        var wants = true

        override fun play() = setPlayWhenReady(true)
        override fun pause() = setPlayWhenReady(false)
        override fun setPlayWhenReady(playWhenReady: Boolean) {
            wants = playWhenReady
        }
        override fun getPlayWhenReady() = wants
        override fun getPlaybackState() = Player.STATE_READY
    }

    private class NoGroup : GroupControl {
        override val following = false
        override val waiting = MutableStateFlow(false)

        override fun play() = false
        override fun pause() = false
        override fun seekTo(positionMillis: Long) = false
    }

    private inner class Remote : RemoteControlService by unused() {
        var devices: ServerResult<List<OtherDevice>> = ServerResult.Success(listOf(phone))
        var accepts = true

        /** 选的设备正在播什么。 */
        var phonePlays: String? = null
        var phonePaused = false
        val sent = mutableListOf<RemoteCommand.Play>()

        override suspend fun otherDevices(session: Session) = devices

        override suspend fun playOn(
            session: Session,
            device: OtherDevice,
            play: RemoteCommand.Play,
        ): ServerResult<Unit> {
            sent += play
            return if (accepts) ServerResult.Success(Unit) else ServerResult.Failure(ServerError.UNKNOWN)
        }

        override suspend fun playingElsewhere(session: Session) = ServerResult.Success(
            listOfNotNull(
                phonePlays?.let {
                    PlayingElsewhere("phone", "Pixel 9", it, 0, canStop = true, isPaused = phonePaused)
                },
            ),
        )
    }

    private val stage = stage()
    private val item = checkNotNull(stage.playing)
    private val player = FakePlayer()
    private val remote = Remote()
    private var inGroup = false
    private var upcoming = emptyList<String>()
    private val notices = mutableListOf<PlayerNotice>()
    private var stopped = 0
    private var audio: Int? = null
    private val playPause = PlayPause(stage, { player }, NoGroup(), { false }, { 0 })

    private fun TestScope.handover() = Handover(
        remote, stage, this, playPause,
        inGroup = { inGroup }, upcoming = {
            upcoming
        }, positionMillis = { 754_000 }, audio = { audio }, notify = { notices += it }, onMoved = { stopped++ },
    )

    @Test
    fun `那台设备播起来以后才停下`() = runTest {
        upcoming = listOf("next")
        val handover = handover()
        handover.moveTo(phone)
        runCurrent()
        assertFalse(player.wants)
        assertEquals(phone, handover.state.value.target)
        val play = remote.sent.single()
        assertEquals(listOf(item.id, "next") to 754_000L, play.itemIds to play.startPositionMillis)
        assertEquals(item.version.id, play.mediaSourceId)

        advanceTimeBy(3_000)
        assertEquals(0, stopped)
        remote.phonePlays = item.id
        advanceTimeBy(Handover.CHECK_INTERVAL_MS + 1)
        assertEquals(1, stopped)
        assertNull(handover.state.value.target)
        assertEquals(emptyList<PlayerNotice>(), notices)
    }

    @Test
    fun `没播起来就在这里接着放`() = runTest {
        remote.phonePlays = "别的"
        handover().moveTo(phone)
        advanceUntilIdle()
        assertTrue(player.wants)
        assertEquals(0 to listOf(PlayerNotice.HANDOVER_FAILED), stopped to notices)

        // 本来就暂停着、服务器也没转达的，留在暂停
        player.wants = false
        remote.accepts = false
        handover().moveTo(phone)
        advanceUntilIdle()
        assertFalse(player.wants)
        assertEquals(2, notices.size)
    }

    @Test
    fun `那台设备早就停在这一集上的，不算播起来了`() = runTest {
        remote.phonePlays = item.id
        remote.phonePaused = true
        handover().moveTo(phone)
        advanceUntilIdle()
        assertEquals(0 to listOf(PlayerNotice.HANDOVER_FAILED), stopped to notices)
    }

    @Test
    fun `等的时候按了暂停、关了电视，没播起来也不自己接着放`() = runTest {
        handover().moveTo(phone)
        runCurrent()
        // 停着也当作在播，断开耳机、关电视时照样会来暂停
        assertEquals(PlayingPhase.PLAYING, playPause.phase)
        playPause.pause()
        assertEquals(PlayingPhase.STOPPED, playPause.phase)
        advanceUntilIdle()
        assertFalse(player.wants)
        assertEquals(listOf(PlayerNotice.HANDOVER_FAILED), notices)
    }

    @Test
    fun `用新选的音轨；从分段影片中间的段放起时带上后面的段`() = runTest {
        audio = 2
        upcoming = listOf("next")
        stage.filmParts = FilmParts(
            itemDetail(movie("cd1")),
            listOf("e1", "cd3").map { FilmPart(it, null, null, null) },
        )
        handover().moveTo(phone)
        runCurrent()
        assertEquals(2, remote.sent.single().audioStreamIndex)
        assertEquals(listOf("e1", "cd3", "next"), remote.sent.single().itemIds)
        advanceUntilIdle()
    }

    @Test
    fun `等的时候这里换了集，不再管它`() = runTest {
        handover().moveTo(phone)
        runCurrent()
        stage.playing = playing(episode("e2"))
        advanceUntilIdle()
        assertEquals(0 to 0, stopped to notices.size)
    }

    @Test
    fun `正在转时不再转第二次，一起看时不能转`() = runTest {
        val handover = handover()
        handover.moveTo(phone)
        handover.moveTo(phone.copy(sessionId = "web"))
        runCurrent()
        assertEquals(1, remote.sent.size)
        assertTrue(handover.open())
        inGroup = true
        assertFalse(handover.open())
        assertEquals(PlayerNotice.HANDOVER_IN_GROUP, notices.first())
        advanceUntilIdle()
    }

    @Test
    fun `关着的字幕在那边也关着，从手机传来的让那边自己选`() = runTest {
        fun sentSubtitle(selected: Int?): Int? {
            stage.update { it.copy(selectedSubtitle = selected) }
            handover().moveTo(phone)
            runCurrent()
            return remote.sent.last().subtitleStreamIndex
        }
        assertEquals(PlaybackRequest.SUBTITLES_OFF, sentSubtitle(null))
        assertEquals(3, sentSubtitle(3))
        assertNull(sentSubtitle(-1_005))
        advanceUntilIdle()
    }

    @Test
    fun `面板开着时一直找，断网时留着找到过的`() = runTest {
        val handover = handover()
        handover.find()
        runCurrent()
        assertEquals(HandoverState(devices = listOf(phone)), handover.state.value)
        remote.devices = ServerResult.Failure(ServerError.UNREACHABLE)
        advanceTimeBy(Handover.FIND_INTERVAL_MS + 1)
        assertEquals(HandoverState(devices = listOf(phone), failed = true), handover.state.value)
        handover.stopFinding()
        assertEquals(HandoverState(), handover.state.value)
    }
}
