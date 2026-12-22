package io.github.gladtbam.koi.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ResumeRewindTest {

    @Test
    fun `续播时往回退，不会退到开头以前`() {
        assertEquals(590_000L, ResumeRewind.startPosition(600_000, seconds = 10))
        assertEquals(0L, ResumeRewind.startPosition(4_000, seconds = 10))
        assertEquals(0L, ResumeRewind.startPosition(0, seconds = 10))
        // 没开
        assertEquals(600_000L, ResumeRewind.startPosition(600_000, seconds = 0))
    }

    @Test
    fun `暂停超过五分钟继续时才退`() {
        val minutes = 60_000L
        assertNull(ResumeRewind.afterPause(600_000, pausedMillis = 4 * minutes, seconds = 10))
        assertEquals(590_000L, ResumeRewind.afterPause(600_000, pausedMillis = 5 * minutes, seconds = 10))
        assertNull(ResumeRewind.afterPause(600_000, pausedMillis = 60 * minutes, seconds = 0))
        // 就在开头，没有可退的
        assertNull(ResumeRewind.afterPause(0, pausedMillis = 60 * minutes, seconds = 10))
    }
}
