package io.github.gladtbam.koi.feature.player

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SoundLossPauseTest {
    private var phase = PlayingPhase.PLAYING
    private val done = mutableListOf<String>()

    private fun TestScope.soundLossPause() = SoundLossPause(
        scope = backgroundScope,
        phase = { phase },
        pause = { done += "暂停" },
        leaveGroup = { done += "离开组" },
        notices = NoticeBoard(backgroundScope) { notice -> if (notice != null) done += "提示" },
        now = { currentTime },
    )

    @Test
    fun `耳机断开时暂停并提示，不离开一起看的组`() = runTest {
        soundLossPause().onLost(SoundLoss.HEADPHONES)
        assertEquals(listOf("暂停", "提示"), done)
    }

    @Test
    fun `关电视时先离开组再暂停，别人接着看`() = runTest {
        soundLossPause().onLost(SoundLoss.SCREEN)
        assertEquals(listOf("离开组", "暂停"), done)
    }

    @Test
    fun `本来就停着时什么都不做`() = runTest {
        phase = PlayingPhase.STOPPED
        val soundLossPause = soundLossPause()
        soundLossPause.onLost(SoundLoss.HEADPHONES)
        assertFalse(soundLossPause.startsPaused())
        assertEquals(emptyList<String>(), done)
    }

    @Test
    fun `组里的人正暂停着、停在出错的提示上时关了电视，也离开组`() = runTest {
        phase = PlayingPhase.STOPPED
        soundLossPause().onLost(SoundLoss.SCREEN)
        assertEquals(listOf("离开组"), done)
    }

    @Test
    fun `换集时断开，下一集停着开始，页面换好后才提示`() = runTest {
        phase = PlayingPhase.SWITCHING
        val soundLossPause = soundLossPause()
        soundLossPause.onLost(SoundLoss.HEADPHONES)
        assertTrue(soundLossPause.startsPaused())
        assertEquals(listOf("暂停"), done)
        runCurrent()
        assertEquals(listOf("暂停", "提示"), done)
        // 只管这一次，再换一集照常播
        assertFalse(soundLossPause.startsPaused())
    }

    @Test
    fun `隔了很久才打开的不受影响`() = runTest {
        phase = PlayingPhase.SWITCHING
        val soundLossPause = soundLossPause()
        soundLossPause.onLost(SoundLoss.SCREEN)
        advanceTimeBy(SoundLossPause.PENDING_MS + 1)
        assertFalse(soundLossPause.startsPaused())
    }

    @Test
    fun `没有播放器时算正在换，出错停下的不算`() {
        assertEquals(PlayingPhase.SWITCHING, playingPhase(player = null, wantsToPlay = false, failed = false))
        assertEquals(PlayingPhase.STOPPED, playingPhase(player = null, wantsToPlay = false, failed = true))
        assertEquals(PlayingPhase.PLAYING, playingPhase(player = null, wantsToPlay = true, failed = false))
    }
}
