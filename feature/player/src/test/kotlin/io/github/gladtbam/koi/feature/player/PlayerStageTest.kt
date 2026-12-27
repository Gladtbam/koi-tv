package io.github.gladtbam.koi.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerStageTest {
    @Test
    fun `播完以后仍能取到这一集播完前的状态`() {
        val stage = stage()
        stage.update { it.copy(selectedAudio = 2) }
        stage.ui.value = PlayerUiState.Finished
        assertNull(stage.ready)
        assertEquals(2, stage.readyForCurrentItem?.selectedAudio)
    }

    @Test
    fun `已经换成下一集时，不拿上一集的状态顶替`() {
        val stage = stage()
        stage.ui.value = PlayerUiState.Loading
        stage.playing = playing(episode("e2"))
        assertNull(stage.readyForCurrentItem)
        stage.update { it.copy(isPlaying = true) }
        assertEquals(PlayerUiState.Loading, stage.ui.value)
    }
}
