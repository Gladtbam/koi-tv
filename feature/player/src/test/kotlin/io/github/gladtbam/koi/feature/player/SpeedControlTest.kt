package io.github.gladtbam.koi.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedControlTest {
    private val stage = stage()
    private var following = false
    private var locked = 0
    private val speed = SpeedControl(stage, { following }, { locked++ })

    @Test
    fun `选的速度这次观看内一直用，按住键加速不算选的`() {
        speed.set(1.5f)
        assertEquals(1.5f, speed.chosen)
        assertEquals(1.5f, stage.ready?.playbackSpeed)
        speed.holdFast(true)
        assertTrue(stage.ready!!.fastWhileHeld)
        assertEquals(1.5f, speed.chosen)
        speed.holdFast(false)
        assertFalse(stage.ready!!.fastWhileHeld)
        speed.reset()
        assertEquals(1f, speed.chosen)
    }

    @Test
    fun `跟着一起看的组时改不了，按住键也不行，都提示`() {
        following = true
        speed.set(1.5f)
        speed.holdFast(true)
        assertEquals(1f, speed.chosen)
        assertFalse(stage.ready!!.fastWhileHeld)
        assertEquals(2, locked)
        speed.holdFast(false)
        assertEquals("松开时不提示", 2, locked)
    }

    @Test
    fun `速度真的变了才算在加速，只能直通的音轨变不了`() {
        speed.holdFast(true)
        assertFalse(stage.ready!!.playingFast)
        assertTrue(stage.ready!!.copy(playbackSpeed = SpeedControl.HELD_SPEED).playingFast)
    }

    @Test
    fun `按着时进了组，松开还能停下`() {
        speed.holdFast(true)
        following = true
        speed.holdFast(false)
        assertFalse(stage.ready!!.fastWhileHeld)
        assertEquals(0, locked)
    }
}
