package io.github.gladtbam.koi.feature.player

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import io.github.gladtbam.koi.player.engine.DeviceTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureLayoutTest {

    private val screen = IntSize(1920, 1080)
    private val fullScreen = IntRect(IntOffset.Zero, screen)
    private val uhd = PlayerScreenshots.maxPixels(DeviceTier.HIGH)

    @Test
    fun `按视频的分辨率截`() {
        val layout = CaptureLayout.of(screen, fullScreen, videoWidth = 3840, wholeScreen = false, maxPixels = uhd)!!
        assertEquals(IntSize(3840, 2160), layout.size)
        assertEquals(IntRect(IntOffset.Zero, layout.size), layout.scaled(fullScreen))
    }

    @Test
    fun `低端设备上不超过 1080p`() {
        val maxPixels = PlayerScreenshots.maxPixels(DeviceTier.LOW)
        assertEquals(
            IntSize(1920, 1080),
            CaptureLayout.of(screen, fullScreen, 3840, wholeScreen = false, maxPixels = maxPixels)!!.size,
        )
        // 界面按 4K 画的设备也一样
        val uhdScreen = IntSize(3840, 2160)
        val layout = CaptureLayout.of(
            uhdScreen,
            IntRect(IntOffset.Zero, uhdScreen),
            3840,
            wholeScreen = false,
            maxPixels = maxPixels,
        )!!
        assertEquals(IntSize(1920, 1080), layout.size)
    }

    @Test
    fun `标清的视频按屏幕的大小截，字幕才清楚`() {
        val video = IntRect(IntOffset(240, 0), IntSize(1440, 1080))
        val layout = CaptureLayout.of(screen, video, videoWidth = 720, wholeScreen = false, maxPixels = uhd)!!
        assertEquals(IntSize(1440, 1080), layout.size)
        // 左边的黑边不要，字幕层的位置跟着换算
        assertEquals(IntOffset(-240, 0), layout.scaled(fullScreen).topLeft)
    }

    @Test
    fun `字幕在黑边里时截整个屏幕`() {
        val video = IntRect(IntOffset(0, 138), IntSize(1920, 804))
        val layout = CaptureLayout.of(screen, video, videoWidth = 3840, wholeScreen = true, maxPixels = uhd)!!
        assertEquals(IntSize(3840, 2160), layout.size)
        assertEquals(IntRect(IntOffset(0, 276), IntSize(3840, 1608)), layout.scaled(video))
        val pictureOnly = CaptureLayout.of(screen, video, videoWidth = 3840, wholeScreen = false, maxPixels = uhd)!!
        assertEquals(IntSize(3840, 1608), pictureOnly.size)
    }

    @Test
    fun `放大时只要看得见的部分，整个画面也不超过上限`() {
        val video = IntRect(IntOffset(-320, -180), IntSize(2560, 1440))
        val maxPixels = PlayerScreenshots.maxPixels(DeviceTier.LOW)
        val layout = CaptureLayout.of(screen, video, videoWidth = 1920, wholeScreen = false, maxPixels = maxPixels)!!
        assertEquals(fullScreen, layout.region)
        val picture = layout.scaled(video).size
        assertTrue(picture.width.toLong() * picture.height <= maxPixels * 1.01)
    }

    @Test
    fun `画面不在屏幕上时没有`() {
        assertNull(
            CaptureLayout.of(screen, IntRect(IntOffset.Zero, IntSize.Zero), 1920, wholeScreen = false, maxPixels = uhd),
        )
        assertNull(
            CaptureLayout.of(screen, IntRect(IntOffset(2000, 0), screen), 1920, wholeScreen = false, maxPixels = uhd),
        )
    }
}
