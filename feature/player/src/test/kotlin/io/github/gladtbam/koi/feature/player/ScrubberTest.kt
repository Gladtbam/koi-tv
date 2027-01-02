package io.github.gladtbam.koi.feature.player

import androidx.media3.common.Player
import io.github.gladtbam.koi.core.testing.unused
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScrubberTest {
    private val player = object : Player by unused() {
        override fun getCurrentPosition() = 600_000L
        override fun getDuration() = 1_200_000L
    }
    private val exact = mutableListOf<Long>()
    private val near = mutableListOf<Long>()
    private val scrubber = Scrubber(player, onSeek = { exact += it }, onSeekNear = { near += it })

    @Test
    fun `快进快退和拖动停在附近就行，跳到章节要准`() {
        scrubber.seekBy(forward = true, 30_000)
        scrubber.seekBy(forward = false, 10_000)
        assertNull(scrubber.target)
        scrubber.step(forward = true, repeatCount = 0, 10_000)
        scrubber.commit()
        scrubber.moveTo(900_000)
        scrubber.commit()
        assertEquals(listOf(630_000L, 590_000L, 610_000L, 900_000L), near)
        scrubber.seekTo(300_000)
        assertEquals(listOf(300_000L), exact)
    }
}
