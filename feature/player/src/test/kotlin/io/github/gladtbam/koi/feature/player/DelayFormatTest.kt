package io.github.gladtbam.koi.feature.player

import org.junit.Assert.assertEquals
import org.junit.Test

class DelayFormatTest {

    @Test
    fun `音画同步保留两位小数并带正负号`() {
        assertEquals("0.00", formatAudioDelay(0))
        assertEquals("+0.05", formatAudioDelay(50))
        assertEquals("-0.20", formatAudioDelay(-200))
        assertEquals("+1.00", formatAudioDelay(1000))
    }

    @Test
    fun `字幕延迟保留一位小数`() {
        assertEquals("0.0", formatSubtitleDelay(0))
        assertEquals("+0.3", formatSubtitleDelay(300))
        assertEquals("-1.5", formatSubtitleDelay(-1500))
    }
}
