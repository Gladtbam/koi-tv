package io.github.gladtbam.koi.core.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class MediaNumbersTest {

    @Test
    fun `帧率去掉多余的小数`() {
        assertEquals("23.976", MediaNumbers.frameRate(23.976025f))
        assertEquals("24", MediaNumbers.frameRate(24f))
        assertEquals("59.94", MediaNumbers.frameRate(59.94006f))
        assertEquals("60", MediaNumbers.frameRate(60.000004f))
    }

    @Test
    fun `采样率写成 kHz`() {
        assertEquals("48 kHz", MediaNumbers.sampleRate(48_000))
        assertEquals("44.1 kHz", MediaNumbers.sampleRate(44_100))
    }

    @Test
    fun `码率和大小`() {
        assertEquals("12.3 Mbps", MediaNumbers.bitrate(12_345_678))
        assertEquals("640 kbps", MediaNumbers.bitrate(640_000))
        assertEquals("1.50 GB", MediaNumbers.size(1_610_612_736L))
        assertEquals("700.0 MB", MediaNumbers.size(734_003_200L))
    }

    @Test
    fun `下载速度`() {
        assertEquals("3.2 MB/s", MediaNumbers.speed(3_355_443))
        assertEquals("640 KB/s", MediaNumbers.speed(655_360))
        assertEquals("0 KB/s", MediaNumbers.speed(0))
    }
}
