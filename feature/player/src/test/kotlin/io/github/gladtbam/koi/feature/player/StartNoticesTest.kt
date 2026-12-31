package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.model.StreamQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StartNoticesTest {
    private val notices = StartNotices()
    private val lower = StreamQuality.entries.first { it.maxHeight == 720 }
    private val lowest = StreamQuality.entries.last()

    @Test
    fun `因为网速改了画质时提示一次，接着播下一集没变就不再说`() {
        assertEquals(PlayerNotice.BANDWIDTH_LOWERED, notices.next(queueSkipped = false, lowered = lower))
        assertNull(notices.next(queueSkipped = false, lowered = lower))
        assertEquals(PlayerNotice.BANDWIDTH_LOWERED, notices.next(queueSkipped = false, lowered = lowest))
    }

    @Test
    fun `中间有一集是原画，之后又降了画质时再提示`() {
        notices.next(queueSkipped = false, lowered = lower)
        assertNull(notices.next(queueSkipped = false, lowered = null))
        assertEquals(PlayerNotice.BANDWIDTH_LOWERED, notices.next(queueSkipped = false, lowered = lower))
    }

    @Test
    fun `队列里有放不了的，先说这个`() {
        assertEquals(PlayerNotice.QUEUE_ITEM_SKIPPED, notices.next(queueSkipped = true, lowered = lower))
        assertNull(notices.next(queueSkipped = false, lowered = lower))
    }
}
