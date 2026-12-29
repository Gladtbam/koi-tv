package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.model.NightSchedule
import io.github.gladtbam.koi.core.testing.FakePlaybackSettingsRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NightTimeTest {
    private var hour = 23
    private val night = NightTime(FakePlaybackSettingsRepository()) { hour }
    private val on = PlaybackSettings(nightSchedule = NightSchedule(enabled = true, brightnessPercent = 60))

    @Test
    fun `没开、不在那段时间里时照平时的，手动改的要记进设置`() {
        assertEquals(PlaybackSettings(), night.applied(PlaybackSettings()))
        hour = 12
        assertEquals(on, night.applied(on))
        assertFalse(night.setBrightness(50))
        assertFalse(night.setNightMode(true))
        assertEquals(on, night.applied(on))
    }

    @Test
    fun `平时就更暗、已经开着夜间模式的保持平时的`() {
        val darker =
            on.copy(
                pictureBrightnessPercent = 40,
                nightMode = true,
                nightSchedule = on.nightSchedule.copy(nightMode = false),
            )
        assertEquals(darker, night.applied(darker))
        assertTrue(night.active)
    }

    @Test
    fun `手动改的到这段时间结束为止，第二天夜里重新来`() {
        night.applied(on)
        assertTrue(night.setBrightness(100))
        assertTrue(night.setNightMode(false))
        assertEquals(on, night.applied(on))
        hour = 12
        night.applied(on)
        hour = 23
        assertEquals(on.copy(pictureBrightnessPercent = 60, nightMode = true), night.applied(on))
    }

    @Test
    fun `刚过了、刚到了那段时间，还没再看一次几点时改的，按现在的时间算`() {
        night.applied(on)
        hour = 12
        // 天亮了：记进设置，不能当成夜里临时改的丢掉
        assertFalse(night.setBrightness(70))
        assertFalse(night.setNightMode(false))
        hour = 23
        assertTrue(night.setBrightness(50))
        assertEquals(50, night.applied(on).pictureBrightnessPercent)
    }
}
