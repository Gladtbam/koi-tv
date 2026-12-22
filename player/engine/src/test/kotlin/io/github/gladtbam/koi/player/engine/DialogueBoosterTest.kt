package io.github.gladtbam.koi.player.engine

import io.github.gladtbam.koi.core.model.DialogueBoost
import kotlin.math.abs
import kotlin.math.log10
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DialogueBoosterTest {

    private fun booster(level: DialogueBoost, channels: Int = 6) = DialogueBooster().apply {
        this.level = level
        configure(sampleRate = 48_000, channelCount = channels)
    }

    private fun constant(value: Int, channels: Int = 6, frames: Int = 480) = ShortArray(channels * frames) { value.toShort() }

    private fun decibels(sample: Short, original: Int) = 20 * log10(abs(sample.toFloat()) / original)

    @Test
    fun `只有带中置声道的才处理`() {
        val booster = DialogueBooster()
        assertFalse(booster.configure(48_000, 1))
        assertFalse(booster.configure(48_000, 2))
        assertFalse(booster.configure(48_000, 4))
        assertTrue(booster.configure(48_000, 3))
        assertTrue(booster.configure(48_000, 6))
        assertTrue(booster.configure(48_000, 8))
    }

    @Test
    fun `关闭时原样`() {
        val samples = ShortArray(600) { (it * 50 - 15_000).toShort() }
        val original = samples.copyOf()
        booster(DialogueBoost.OFF).process(samples, samples.size)
        assertArrayEquals(original, samples)
    }

    @Test
    fun `中置比其他声道多抬高 3、6、9 分贝`() {
        for ((level, expected) in listOf(DialogueBoost.LOW to 3f, DialogueBoost.MEDIUM to 6f, DialogueBoost.HIGH to 9f)) {
            val samples = constant(4_000)
            booster(level).process(samples, samples.size)
            assertEquals(expected, decibels(samples[2], 4_000) - decibels(samples[0], 4_000), 0.05f)
            // 除了中置，其他声道一样
            for (c in listOf(1, 3, 4, 5)) assertEquals(samples[0], samples[c])
        }
    }

    @Test
    fun `很响的对白压住，不削波也不反相`() {
        val samples = constant(30_000)
        booster(DialogueBoost.HIGH).process(samples, samples.size)
        assertTrue(samples[2] in 30_000..32_767)
        val negative = constant(-30_000)
        booster(DialogueBoost.HIGH).process(negative, negative.size)
        assertTrue(negative[2] in -32_767..-30_000)
    }

    @Test
    fun `播放中改档位时渐变过去`() {
        val booster = booster(DialogueBoost.OFF)
        booster.level = DialogueBoost.HIGH
        val samples = constant(4_000, frames = 4_800)
        booster.process(samples, samples.size)
        val center = (0 until 4_800).map { samples[it * 6 + 2].toInt() }
        assertTrue(center.first() < 4_010)
        assertTrue(center.zipWithNext().all { (a, b) -> b - a in 0..5 })
        assertEquals(6f, decibels(center.last().toShort(), 4_000), 0.05f)
        // 关掉以后回到原样
        booster.level = DialogueBoost.OFF
        booster.process(constant(4_000, frames = 4_800), 4_800 * 6)
        val after = constant(4_000)
        booster.process(after, after.size)
        assertArrayEquals(constant(4_000), after)
    }
}
