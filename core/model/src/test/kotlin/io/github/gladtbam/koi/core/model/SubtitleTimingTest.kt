package io.github.gladtbam.koi.core.model

import io.github.gladtbam.koi.core.model.SubtitleTiming.Aligned
import io.github.gladtbam.koi.core.model.SubtitleTiming.Fit
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SubtitleTimingTest {
    private val minute = 60_000L

    /** 25 帧的片子配 23.976 帧的字幕：视频播到 [video] 时字幕该延后多少，手调只能调到 0.1 秒。 */
    private fun wanted(video: Long, subtitleRate: Double, videoRate: Double, start: Long = 0): Long =
        ((video * (1 - videoRate / subtitleRate) + start) / 100).toLong() * 100

    @Test
    fun `没有快慢差别时延迟到哪都一样`() {
        val timing = SubtitleTiming(delayMillis = 300)
        assertEquals(300_000L, timing.delayUsAt(0))
        assertEquals(300_000L, timing.delayUsAt(3_600_000_000))
        assertEquals(700_000L, timing.subtitleUsAt(1_000_000))
        assertEquals(1_300_000L, timing.videoUsAt(1_000_000))
    }

    @Test
    fun `视频和字幕的时间来回换算对得上`() {
        val timing = SubtitleTiming(delayMillis = -1_500, driftPpm = -42_708)
        for (video in listOf(0L, 90_000_000L, 5_400_000_000L)) {
            assertEquals(video.toDouble(), timing.videoUsAt(timing.subtitleUsAt(video)).toDouble(), 2.0)
        }
    }

    @Test
    fun `接近常见的帧率差别时按它算，整部片子都准`() {
        for ((subtitle, video) in listOf(
            25.0 to 24_000 / 1_001.0,
            24_000 / 1_001.0 to 25.0,
            25.0 to 24.0,
            24.0 to 24_000 / 1_001.0,
        )) {
            val points = listOf(2 * minute, 18 * minute).map { Aligned(it, wanted(it, subtitle, video, start = 800)) }
            val fit = SubtitleTiming.fit(points[0], points[1]) as Fit.Drift
            for (at in listOf(0L, 45 * minute, 120 * minute)) {
                val expected = at * (1 - video / subtitle) + 800
                val actual = fit.timing.delayUsAt(at * 1_000) / 1_000
                assertEquals("$subtitle/$video 在 $at", expected, actual.toDouble(), 150.0)
            }
        }
    }

    @Test
    fun `先对准后面、再对准前面也一样`() {
        val a = Aligned(2 * minute, 5_000)
        val b = Aligned(20 * minute, 49_000)
        assertEquals(SubtitleTiming.fit(a, b), SubtitleTiming.fit(b, a))
    }

    @Test
    fun `不像帧率差别的按量出来的算`() {
        val fit = SubtitleTiming.fit(Aligned(0, 0), Aligned(60 * minute, 72_000)) as Fit.Drift
        assertEquals(20_000, fit.timing.driftPpm)
        assertEquals(72_000L, fit.timing.driftMillisPerHour)
    }

    @Test
    fun `离得太近时还不能算`() {
        assertNull(SubtitleTiming.fit(Aligned(minute, 0), Aligned(5 * minute, 9_000)))
    }

    @Test
    fun `两处差不多就不用校正，差得太多是没对准`() {
        assertEquals(Fit.Same, SubtitleTiming.fit(Aligned(minute, 500), Aligned(8 * minute, 600)))
        assertEquals(Fit.TooDifferent, SubtitleTiming.fit(Aligned(minute, 0), Aligned(8 * minute, 50_000)))
        // 隔得远时 0.1% 的差别量得出来
        val far = SubtitleTiming.fit(Aligned(minute, 0), Aligned(21 * minute, 1_200)) as Fit.Drift
        assertEquals(0, abs(abs(far.timing.driftPpm) - 1_000) / 5)
    }
}
