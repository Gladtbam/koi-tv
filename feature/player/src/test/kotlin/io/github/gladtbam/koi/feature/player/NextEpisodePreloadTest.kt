package io.github.gladtbam.koi.feature.player

import androidx.media3.common.C
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NextEpisodePreloadTest {

    private val duration = 1_440_000L

    @Test
    fun `最后两分半钟、缓冲够的时候才读`() {
        assertFalse(NextEpisodePreload.isTime(duration - 150_001, duration, duration))
        assertTrue(NextEpisodePreload.isTime(duration - 150_000, duration - 135_000, duration))
        // 正在播的缓冲不够，先不抢网速
        assertFalse(NextEpisodePreload.isTime(duration - 150_000, duration - 135_001, duration))
        // 快到片尾时缓冲到头就行
        assertTrue(NextEpisodePreload.isTime(duration - 5_000, duration - 900, duration))
        assertFalse(NextEpisodePreload.isTime(duration - 5_000, duration - 4_000, duration))
    }

    @Test
    fun `时长未知时不读`() {
        assertFalse(NextEpisodePreload.isTime(0, 60_000, C.TIME_UNSET))
    }
}
