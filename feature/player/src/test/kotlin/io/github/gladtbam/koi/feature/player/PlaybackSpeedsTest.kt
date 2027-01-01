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
    fun `每次调 0 点 1 倍，从 0 点 5 到 3 倍，到头了不变`() {
        val up = generateSequence(0.5f) { speed -> PlaybackSpeeds.stepped(speed, 1).takeIf { it != speed } }.toList()
        assertEquals(List(26) { PlaybackSpeeds.number((5 + it) / 10f) }, up.map(PlaybackSpeeds::number))
        assertEquals("3", PlaybackSpeeds.number(up.last()))
        val down = generateSequence(3f) { speed -> PlaybackSpeeds.stepped(speed, -1).takeIf { it != speed } }.toList()
        assertEquals(up.reversed(), down)
        assertTrue("正常速度正好是 1，才会写成“正常”", 1f in up)
    }
}
