package io.github.gladtbam.koi.core.data.dlna

import org.junit.Assert.assertEquals
import org.junit.Test

class VolumeStepsTest {

    @Test
    fun `和系统的格数互相换算`() {
        val steps = VolumeSteps(15)
        assertEquals(listOf(0, 1, 8, 15), listOf(0, 1, 50, 100).map(steps::toStep))
        assertEquals(listOf(0, 7, 53, 100), listOf(0, 1, 8, 15).map(steps::toVolume))
        (0..15).forEach { assertEquals(it, steps.toStep(steps.toVolume(it))) }
        assertEquals(0, VolumeSteps(0).toVolume(0))
    }
}
