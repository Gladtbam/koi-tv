package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.model.DynamicRange
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.VideoStream
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DisplaySwitchingTest {
    private val settled = mutableListOf<FrameRateSwitch?>()
    private val film = DisplayTarget(23.976f)

    private fun TestScope.display() = DisplaySwitching(backgroundScope) { settled += it }

    @Test
    fun `没换过、也不用换时直接播放`() = runTest {
        val display = display()
        assertFalse(display.prepare(null))
        assertFalse(display.holding)
        assertNull(display.request.value)
    }

    @Test
    fun `播放页换好了才开始播放`() = runTest {
        val display = display()
        assertTrue(display.prepare(film))
        display.begin(film)
        runCurrent()
        assertTrue(display.holding)
        val result = FrameRateSwitch.NotApplied(refreshRate = 24f)
        display.request.value!!.complete(result)
        runCurrent()
        assertFalse(display.holding)
        assertEquals(listOf<FrameRateSwitch?>(result), settled)
    }

    @Test
    fun `播放页一直没回应时也照常开始`() = runTest {
        val display = display()
        display.prepare(film)
        display.begin(film)
        advanceTimeBy(DisplaySwitching.TIMEOUT_MS + 1)
        assertFalse(display.holding)
        assertEquals(listOf<FrameRateSwitch?>(FrameRateSwitch.NotApplied(refreshRate = null)), settled)
    }

    @Test
    fun `上一个换过，这一个不用换也要换回播放前的`() = runTest {
        val display = display()
        display.prepare(film)
        display.begin(film)
        runCurrent()
        assertTrue(display.prepare(null))
        display.begin(null)
        runCurrent()
        assertNull(display.request.value!!.target)
        display.request.value!!.complete(FrameRateSwitch.NotApplied(refreshRate = null))
        runCurrent()
        // 换回去的结果不显示
        assertEquals(listOf<FrameRateSwitch?>(null), settled)
        assertFalse(display.prepare(null))
    }

    @Test
    fun `换画质后要的显示模式没变就不动`() = runTest {
        val display = display()
        display.prepare(film)
        display.begin(film)
        display.request.value?.complete(FrameRateSwitch.Disabled)
        advanceTimeBy(DisplaySwitching.TIMEOUT_MS + 1)
        assertFalse(display.prepareChange(film))
        assertFalse(display.holding)
        assertTrue(display.prepareChange(film.copy(width = 1280, height = 720)))
        assertTrue(display.holding)
    }

    @Test
    fun `按设置和画质算出要的显示模式`() {
        val video =
            VideoStream(
                "hevc",
                profile = null,
                width = 3840,
                height = 2160,
                bitDepth = 10,
                frameRate = 23.976f,
                dynamicRange = DynamicRange.SDR,
            )
        val version = mediaVersion().copy(video = video)
        val both = PlaybackSettings(autoFrameRate = true, matchResolution = true)
        assertEquals(DisplayTarget(23.976f, 3840, 2160), DisplaySwitching.targetFor(version, both, StreamQuality.AUTO))
        val limited = StreamQuality.entries.first { it.maxHeight == 720 }
        assertEquals(720, DisplaySwitching.targetFor(version, both, limited)?.height)
        val none = PlaybackSettings(autoFrameRate = false, matchResolution = false)
        assertNull(DisplaySwitching.targetFor(version, none, StreamQuality.AUTO))
        assertNull(DisplaySwitching.targetFor(mediaVersion(), both, StreamQuality.AUTO))
    }

    @Test
    fun `刚开始播放时，播放信息写明会不会切换`() {
        val on = PlaybackSettings(autoFrameRate = true)
        val off = PlaybackSettings(autoFrameRate = false)
        assertEquals(FrameRateSwitch.Pending, DisplaySwitching.startingSwitch(film, off))
        assertEquals(FrameRateSwitch.UnknownFrameRate, DisplaySwitching.startingSwitch(null, on))
        assertEquals(FrameRateSwitch.Disabled, DisplaySwitching.startingSwitch(null, off))
    }
}
