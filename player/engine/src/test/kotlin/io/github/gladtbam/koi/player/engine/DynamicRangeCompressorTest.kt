package io.github.gladtbam.koi.player.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class DynamicRangeCompressorTest {

    /** [seconds] 秒 1 kHz 正弦波，各声道一样，幅度 [amplitude]（满幅为 1）。 */
    private fun sine(amplitude: Float, channels: Int, seconds: Float = 1f): ShortArray {
        val frames = (SAMPLE_RATE * seconds).toInt()
        return ShortArray(frames * channels) { i ->
            val frame = i / channels
            (sin(2 * PI * 1000 * frame / SAMPLE_RATE) * amplitude * 32767).toInt().toShort()
        }
    }

    /** 最后 0.2 秒里 [channel] 声道的峰值（满幅为 1），压缩已经稳定。 */
    private fun tailPeak(samples: ShortArray, channels: Int, channel: Int = 0): Float {
        val frames = samples.size / channels
        val from = frames - SAMPLE_RATE / 5
        return (from until frames).maxOf { abs(samples[it * channels + channel].toInt()) } / 32768f
    }

    private fun compressor(channels: Int, enabled: Boolean = true) = DynamicRangeCompressor().apply {
        this.enabled = enabled
        configure(SAMPLE_RATE, channels)
    }

    @Test
    fun `关着时不改动声音`() {
        val input = sine(0.5f, channels = 2)
        val output = input.copyOf()
        compressor(2, enabled = false).process(output, output.size)
        assertArrayEquals(input, output)
    }

    @Test
    fun `响的压低`() {
        val samples = sine(0.9f, channels = 2)
        compressor(2).process(samples, samples.size)
        assertTrue(tailPeak(samples, 2) < 0.5f)
    }

    @Test
    fun `轻的对白抬高`() {
        val samples = sine(0.02f, channels = 2)
        compressor(2).process(samples, samples.size)
        assertTrue(tailPeak(samples, 2) > 0.04f)
    }

    @Test
    fun `底噪不抬高`() {
        val samples = sine(0.0002f, channels = 2)
        compressor(2).process(samples, samples.size)
        assertTrue(tailPeak(samples, 2) < 0.0004f)
    }

    @Test
    fun `5点1 声道时中置比左右更响，低音更轻`() {
        val samples = sine(0.02f, channels = 6)
        compressor(6).process(samples, samples.size)
        val front = tailPeak(samples, 6, channel = 0)
        assertTrue(tailPeak(samples, 6, channel = 2) > front * 1.3f)
        assertTrue(tailPeak(samples, 6, channel = 3) < front * 0.6f)
    }

    @Test
    fun `关掉后渐变回原样`() {
        val compressor = compressor(2)
        val loud = sine(0.9f, channels = 2)
        compressor.process(loud, loud.size)
        compressor.enabled = false
        val input = sine(0.9f, channels = 2, seconds = 0.5f)
        val output = input.copyOf()
        compressor.process(output, output.size)
        // 渐变完以后和原样一样
        val tail = output.size - SAMPLE_RATE / 5 * 2
        assertArrayEquals(input.copyOfRange(tail, input.size), output.copyOfRange(tail, output.size))
    }

    private companion object {
        const val SAMPLE_RATE = 48_000
    }
}
