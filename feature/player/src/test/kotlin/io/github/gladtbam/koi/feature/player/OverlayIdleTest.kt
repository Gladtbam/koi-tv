package io.github.gladtbam.koi.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayIdleTest {

    private fun next(last: PlayerOverlays, keepsControls: Boolean = true) =
        PlayerOverlays().apply { continueFrom(last, keepsControls) }

    @Test
    fun `换集时接着算多久没按键，刚按过的还要等，早就没按的不用等`() {
        val first = PlayerOverlays().apply { controls = true }
        first.touch(now = 100_000)
        val second = next(first)
        assertTrue(second.controls)
        assertEquals("刚按了下一集", 4_000, second.idleIn(5_000, now = 101_000))
        assertEquals("自动连播，早就没按键了", 0, second.idleIn(5_000, now = 900_000))
        assertEquals("隔了几集也一样", 4_000, next(second).idleIn(5_000, now = 101_000))
    }

    @Test
    fun `控制栏会自己收起时，换集后不带过去`() {
        assertFalse(next(PlayerOverlays().apply { controls = true }, keepsControls = false).controls)
    }
}
