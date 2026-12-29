package io.github.gladtbam.koi.player.engine

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeBoosterTest {

    private fun booster(db: Int, channels: Int = 2) = VolumeBooster().apply {
        boostDb = db
        configure(SAMPLE_RATE, channels)
    }

    /** 1 kHz 正弦波，[amplitude] 是随时间（秒）变的幅度，满幅为 1。 */
    private fun sine(seconds: Float, channels: Int = 2, amplitude: (Float) -> Float) =
        ShortArray((SAMPLE_RATE * seconds).toInt() * channels) { i ->
            val time = (i / channels).toFloat() / SAMPLE_RATE
            (sin(2 * PI * 1000 * time) * amplitude(time) * 32767).toInt().toShort()
        }

    /** 像播放器那样每次给 [chunk] 个采样。 */
    private fun VolumeBooster.run(samples: ShortArray, chunk: Int = 2_048): ShortArray {
        val output = ShortArray(samples.size)
        for (from in samples.indices step chunk) {
            val part = samples.copyOfRange(from, minOf(from + chunk, samples.size))
            process(part, part.size)
            part.copyInto(output, from)
        }
        return output
    }

    private fun peak(samples: ShortArray, from: Float = 0f, to: Float = 1f): Float =
        samples.asList().subList((samples.size * from).toInt(), (samples.size * to).toInt()).maxOf { abs(it.toInt()) } /
            32767f

    @Test
    fun `关着时不改动声音`() {
        val input = sine(0.2f) { 1f }
        assertArrayEquals(input, booster(0).run(input))
    }

    @Test
    fun `轻的声音按分贝数提高`() {
        val output = booster(6).run(sine(0.5f) { 0.1f })
        assertEquals(0.2f, peak(output), 0.002f)
        assertEquals(0.4f, peak(booster(12, channels = 6).run(sine(0.5f, channels = 6) { 0.1f })), 0.004f)
    }

    @Test
    fun `播放器的音量也一起乘上，调回来就是原样`() {
        val booster = booster(6)
        booster.volume = 0.1f
        booster.reset()
        assertEquals(0.5f * 1.995f * 0.1f, peak(booster.run(sine(0.5f) { 0.5f })), 0.002f)
        booster.boostDb = 0
        booster.volume = 1f
        val input = sine(0.5f) { 0.5f }
        assertEquals(0.5f, peak(booster.run(input), from = 0.5f), 0.002f)
    }

    @Test
    fun `突然变响时压住，不超过上限`() {
        // 前 0.5 秒很轻，后面到满幅的 80%：直接提高 12 dB 会削波
        val output = booster(12).run(sine(1f) { if (it < 0.5f) 0.05f else 0.8f })
        assertEquals(0.2f, peak(output, to = 0.49f), 0.003f)
        // 每次给的数据到头时看不到后面，那一瞬间最多顶到满幅
        assertTrue(peak(output) <= 1f)
        assertTrue(peak(output, from = 0.55f) <= 0.951f)
        assertTrue(peak(output, from = 0.55f) >= 0.9f)
    }

    @Test
    fun `原来就接近满幅的声音不会被压得更小`() {
        val output = booster(12).run(sine(0.5f) { 0.99f })
        assertEquals(0.99f, peak(output, from = 0.5f), 0.002f)
    }

    @Test
    fun `响过之后慢慢放回来`() {
        val output = booster(12).run(sine(3f) { if (it < 0.5f) 0.9f else 0.1f })
        assertTrue(peak(output, from = 0.17f, to = 0.18f) < 0.2f)
        assertEquals(0.4f, peak(output, from = 0.9f), 0.01f)
    }

    @Test
    fun `改档位时渐变，没有跳变`() {
        val booster = booster(0)
        val input = sine(0.5f) { 0.2f }
        val before = booster.run(input)
        booster.boostDb = 12
        val after = booster.run(input)
        val joined = before.takeLast(200) + after.asList()
        // 0.8 倍满幅的 1 kHz 正弦波，相邻两帧最多差 0.8 * 2π * 1000 / 48000
        val steepest = joined.indices.drop(2).maxOf { abs(joined[it] - joined[it - 2]) } / 32767f
        assertTrue("$steepest", steepest < 0.11f)
        assertEquals(0.8f, peak(after, from = 0.6f), 0.01f)
    }

    private companion object {
        const val SAMPLE_RATE = 48_000
    }
}
