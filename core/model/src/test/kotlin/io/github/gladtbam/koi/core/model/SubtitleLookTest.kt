package io.github.gladtbam.koi.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class SubtitleLookTest {

    @Test
    fun `HDR 和普通画面的亮度各调各的`() {
        val look = SubtitleLook().brightened(hdr = true, steps = -4)
        assertEquals(60, look.brightness(hdr = true))
        assertEquals(100, look.brightness(hdr = false))

        val both = look.brightened(hdr = false, steps = -1)
        assertEquals(60, both.brightness(hdr = true))
        assertEquals(90, both.brightness(hdr = false))
        assertEquals(90, both.withBrightness(hdr = true, percent = 90).brightness(hdr = true))
    }

    @Test
    fun `图形字幕最大放到一倍半`() {
        assertEquals(150, SubtitleLook().bitmapResized(9).bitmapSizePercent)
        assertEquals(50, SubtitleLook().bitmapResized(-9).bitmapSizePercent)
        assertEquals(100, SubtitleLook().bitmapResized(9).assSizePercent)
    }

    @Test
    fun `亮度都在能调的范围里`() {
        val dark = SubtitleLook().brightened(hdr = true, steps = -20).brightened(hdr = false, steps = 5)
        assertEquals(20, dark.hdrBrightnessPercent)
        assertEquals(100, dark.brightnessPercent)
        assertEquals(
            SubtitleLook(assSizePercent = 200, brightnessPercent = 20, hdrBrightnessPercent = 100),
            SubtitleLook(assSizePercent = 900, brightnessPercent = 0, hdrBrightnessPercent = 300).coerced(),
        )
    }
}
