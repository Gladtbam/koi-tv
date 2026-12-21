package io.github.gladtbam.koi.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackSpeedsTest {

    @Test
    fun `速度写成最短的小数`() {
        assertEquals("0.5", PlaybackSpeeds.number(0.5f))
        assertEquals("0.75", PlaybackSpeeds.number(0.75f))
        assertEquals("1.25", PlaybackSpeeds.number(1.25f))
        assertEquals("2", PlaybackSpeeds.number(2f))
    }

    @Test
    fun `选项从慢到快，包括正常速度`() {
        assertTrue(1f in PlaybackSpeeds.OPTIONS)
        assertEquals(PlaybackSpeeds.OPTIONS.sorted(), PlaybackSpeeds.OPTIONS)
    }
}
