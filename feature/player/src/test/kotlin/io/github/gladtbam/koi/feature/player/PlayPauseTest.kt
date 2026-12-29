package io.github.gladtbam.koi.feature.player

import androidx.media3.common.Player
import io.github.gladtbam.koi.core.testing.unused
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayPauseTest {
    private class FakePlayer : Player by unused() {
        var wants = true
        var state = Player.STATE_READY
        var position = 600_000L

        override fun play() = setPlayWhenReady(true)
        override fun pause() = setPlayWhenReady(false)
        override fun setPlayWhenReady(playWhenReady: Boolean) {
            wants = playWhenReady
        }
        override fun getPlayWhenReady() = wants
        override fun getPlaybackState() = state
        override fun getCurrentPosition() = position
        override fun seekTo(positionMs: Long) {
            position = positionMs
        }
    }

    private class FakeGroup : GroupControl {
        override var following = false
        override val waiting = MutableStateFlow(false)
        var asked = 0

        override fun play() = ask()
        override fun pause() = ask()
        override fun seekTo(positionMillis: Long) = ask()

        private fun ask(): Boolean {
            if (following) asked++
            return following
        }
    }

    private val stage = stage()
    private var player: FakePlayer? = FakePlayer()
    private val group = FakeGroup()
    private var holding = false
    private var now = 0L
    private val playPause = PlayPause(stage, { player }, group, { holding }, { now })

    /** 播放器暂停、继续时会通知。 */
    private fun report() = playPause.onPlayWhenReadyChanged(player!!.wants)

    @Test
    fun `暂停很久后继续时往回退，自己跳转过就不退`() {
        playPause.resumeRewindSeconds = 10
        playPause.pause()
        report()
        now += ResumeRewind.PAUSE_THRESHOLD_MS
        playPause.play()
        report()
        assertEquals(590_000L, player!!.position)

        playPause.pause()
        report()
        playPause.onSeek()
        now += ResumeRewind.PAUSE_THRESHOLD_MS
        playPause.play()
        assertEquals(590_000L, player!!.position)
    }

    @Test
    fun `先停一会儿时换了集，新的一集不算正在播，也不会自己接着放`() {
        playPause.holdForNow()
        assertFalse(player!!.wants)
        assertEquals(PlayingPhase.PLAYING, playPause.phase)
        player = null
        playPause.onNewPlayer(paused = false, soundLost = false)
        assertEquals(PlayingPhase.SWITCHING, playPause.phase)
        player = FakePlayer().apply { wants = false }
        playPause.resumeHeld()
        assertFalse(player!!.wants)
    }

    @Test
    fun `正在换显示模式时先记下来，换好以后照做`() {
        holding = true
        player!!.wants = false
        playPause.onNewPlayer(paused = false, soundLost = false)
        assertTrue(playPause.wantsToPlay)
        assertFalse(playPause.startsRightAway)
        playPause.pause()
        assertFalse(playPause.wantsToPlay)
        assertTrue(playPause.staysPaused)
        assertEquals(false, stage.ready?.wantsToPlay)
        holding = false
        playPause.onDisplaySettled()
        assertFalse(player!!.wants)

        holding = true
        playPause.play()
        holding = false
        playPause.onDisplaySettled()
        assertTrue(player!!.wants)
    }

    @Test
    fun `跟着一起看的组时交给组，不动自己的播放器`() {
        group.following = true
        var resumed = false
        playPause.pause()
        playPause.play { resumed = true }
        assertEquals(2, group.asked)
        assertTrue(player!!.wants)
        assertFalse(resumed)
        // 缓冲好了等组让大家一起开始
        assertFalse(playPause.startsRightAway)
        player!!.wants = false
        playPause.onDisplaySettled()
        assertFalse(player!!.wants)
        assertFalse(playPause.staysPaused)
    }

    @Test
    fun `换之前暂停着的、刚断开耳机的，新的播放器停着开始`() {
        playPause.onNewPlayer(paused = true, soundLost = false)
        assertFalse(playPause.startsRightAway)
        playPause.onNewPlayer(paused = false, soundLost = true)
        assertFalse(playPause.startsRightAway)
        playPause.onNewPlayer(paused = false, soundLost = false)
        assertTrue(playPause.startsRightAway)
    }

    @Test
    fun `播完了、出错停下的不算在播，还没有播放器时不动`() {
        player!!.state = Player.STATE_ENDED
        assertFalse(playPause.wantsToPlay)
        player!!.state = Player.STATE_BUFFERING
        assertTrue(playPause.wantsToPlay)
        assertEquals(PlayingPhase.PLAYING, playPause.phase)
        player = null
        assertFalse(playPause.wantsToPlay)
        assertEquals(PlayingPhase.SWITCHING, playPause.phase)
        var resumed = false
        playPause.play { resumed = true }
        playPause.pause()
        assertFalse(resumed)
    }

    @Test
    fun `加载不了、停在错误页上时算停着，断开耳机后重试照样播`() {
        player = null
        stage.ui.value = PlayerUiState.Failed(PlayerError.NoMedia)
        assertEquals(PlayingPhase.STOPPED, playPause.phase)
        stage.ui.value = PlayerUiState.Loading
        assertEquals(PlayingPhase.SWITCHING, playPause.phase)
    }

    @Test
    fun `组在等别人缓冲时也算在播`() {
        player!!.wants = false
        assertEquals(PlayingPhase.STOPPED, playPause.phase)
        group.waiting.value = true
        assertEquals(PlayingPhase.PLAYING, playPause.phase)
    }
}
