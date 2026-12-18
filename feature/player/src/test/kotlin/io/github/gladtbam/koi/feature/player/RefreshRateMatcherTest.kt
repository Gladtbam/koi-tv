package io.github.gladtbam.koi.feature.player

import org.junit.Assert.assertEquals
import org.junit.Test

class RefreshRateMatcherTest {

    private fun mode(id: Int, refreshRate: Float, width: Int = 1920, height: Int = 1080) =
        DisplayModeSpec(id, width, height, refreshRate)

    private val hz60 = mode(1, 60.000004f)
    private val hz5994 = mode(2, 59.94006f)
    private val hz50 = mode(3, 50f)
    private val hz24 = mode(4, 24f)
    private val hz23976 = mode(5, 23.976025f)
    private val hz30 = mode(6, 30f)

    private fun pick(frameRate: Float, current: DisplayModeSpec, vararg modes: DisplayModeSpec) =
        RefreshRateMatcher.pick(frameRate, current, listOf(current) + modes)

    @Test
    fun `23_976 帧优先换到 23_976 Hz`() {
        assertEquals(RefreshRateChoice.Switch(hz23976), pick(23.976f, hz60, hz5994, hz50, hz24, hz23976))
    }

    @Test
    fun `没有 23_976 Hz 时用 24 Hz`() {
        assertEquals(RefreshRateChoice.Switch(hz24), pick(23.976025f, hz60, hz5994, hz50, hz24))
    }

    @Test
    fun `25 帧换到 50 Hz`() {
        assertEquals(RefreshRateChoice.Switch(hz50), pick(25f, hz60, hz50, hz24))
    }

    @Test
    fun `正好是整数倍时不换`() {
        assertEquals(RefreshRateChoice.AlreadyMatching, pick(30f, hz60, hz30, hz50))
        assertEquals(RefreshRateChoice.AlreadyMatching, pick(24f, mode(7, 120f), hz24))
    }

    @Test
    fun `29_97 帧在 60 Hz 上差一点，有 59_94 Hz 就换`() {
        assertEquals(RefreshRateChoice.Switch(hz5994), pick(29.97003f, hz60, hz5994))
    }

    @Test
    fun `只有差一点的模式可选、现在的也差一点时不换`() {
        assertEquals(RefreshRateChoice.AlreadyMatching, pick(29.97003f, hz60, mode(8, 30f)))
    }

    @Test
    fun `屏幕只有 60 Hz 时 24 帧没法匹配`() {
        assertEquals(RefreshRateChoice.NoMatchingMode, pick(23.976f, hz60))
    }

    @Test
    fun `不换分辨率`() {
        val uhd24 = mode(9, 23.976f, width = 3840, height = 2160)
        assertEquals(RefreshRateChoice.NoMatchingMode, pick(23.976f, hz60, uhd24))
    }

    @Test
    fun `同样对上时倍数小的优先`() {
        val hz48 = mode(10, 47.952f)
        assertEquals(RefreshRateChoice.Switch(hz23976), pick(23.976f, hz60, hz48, hz23976))
    }

    @Test
    fun `帧率明显不对时不换`() {
        assertEquals(RefreshRateChoice.NoMatchingMode, pick(0f, hz60, hz24))
        assertEquals(RefreshRateChoice.NoMatchingMode, pick(1000f, hz60, hz24))
    }
}
