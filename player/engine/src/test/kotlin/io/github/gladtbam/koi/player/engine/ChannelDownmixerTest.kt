package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessingPipeline
import androidx.media3.common.audio.AudioProcessor
import com.google.common.collect.ImmutableList
import io.github.gladtbam.koi.core.model.DialogueBoost
import io.github.gladtbam.koi.core.model.PcmChannels
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelDownmixerTest {

    /** 只有第 [channel] 个声道有声音时混出来的一帧。 */
    private fun mix(output: Int, input: Int, channel: Int, value: Int = 10_000): List<Int> {
        val samples = ShortArray(input).also { it[channel] = value.toShort() }
        ChannelDownmixer(output).apply { configure(input) }.process(samples, input)
        return samples.take(output).map { it.toInt() }
    }

    private fun assertFrame(expected: List<Int>, actual: List<Int>) {
        assertEquals(expected.size, actual.size)
        expected.zip(actual).forEach { (e, a) -> assertEquals("$expected / $actual", e.toDouble(), a.toDouble(), 2.0) }
    }

    @Test
    fun `只处理声道多出来的`() {
        val stereo = ChannelDownmixer(2)
        assertFalse(stereo.supports(1))
        assertFalse(stereo.supports(2))
        (3..8).forEach { assertTrue(stereo.supports(it)) }
        assertFalse(stereo.supports(12))
        val surround = ChannelDownmixer(6)
        (1..6).forEach { assertFalse(surround.supports(it)) }
        assertTrue(surround.supports(7))
        assertTrue(surround.supports(8))
    }

    @Test
    fun `5_1 混成立体声，每个声道都听得到`() {
        assertFrame(listOf(5_000, 0), mix(2, 6, channel = 0))
        assertFrame(listOf(0, 5_000), mix(2, 6, channel = 1))
        // 中置和低音两边一样
        assertFrame(listOf(3_535, 3_535), mix(2, 6, channel = 2))
        assertFrame(listOf(3_535, 3_535), mix(2, 6, channel = 3))
        assertFrame(listOf(3_535, 0), mix(2, 6, channel = 4))
        assertFrame(listOf(0, 3_535), mix(2, 6, channel = 5))
    }

    @Test
    fun `没有低音的 5_0 和四声道，环绕不会当成低音`() {
        assertFrame(listOf(3_535, 0), mix(2, 5, channel = 3))
        assertFrame(listOf(0, 3_535), mix(2, 5, channel = 4))
        assertFrame(listOf(3_535, 0), mix(2, 4, channel = 2))
        assertFrame(listOf(0, 3_535), mix(2, 4, channel = 3))
    }

    @Test
    fun `7_1 混成 5_1，前方不变，两对环绕并成一对`() {
        for (channel in 0..3) assertFrame(List(6) { if (it == channel) 10_000 else 0 }, mix(6, 8, channel))
        assertFrame(listOf(0, 0, 0, 0, 7_071, 0), mix(6, 8, channel = 4))
        assertFrame(listOf(0, 0, 0, 0, 0, 7_071), mix(6, 8, channel = 5))
        assertFrame(listOf(0, 0, 0, 0, 7_071, 0), mix(6, 8, channel = 6))
        assertFrame(listOf(0, 0, 0, 0, 0, 7_071), mix(6, 8, channel = 7))
    }

    @Test
    fun `6_1 的后中置分给两边环绕`() {
        assertFrame(listOf(0, 0, 0, 0, 7_071, 7_071), mix(6, 7, channel = 4))
        assertFrame(listOf(0, 0, 0, 0, 10_000, 0), mix(6, 7, channel = 5))
        assertFrame(listOf(0, 0, 0, 0, 0, 10_000), mix(6, 7, channel = 6))
        assertFrame(listOf(2_500, 2_500), mix(2, 7, channel = 4))
    }

    @Test
    fun `各声道都满幅时不会溢出`() {
        for ((output, input) in listOf(2 to 6, 2 to 8, 6 to 8, 6 to 7)) {
            val samples = ShortArray(input) { Short.MAX_VALUE }
            ChannelDownmixer(output).apply { configure(input) }.process(samples, input)
            samples.take(output).forEach { assertTrue(it > 25_000) }
        }
    }

    @Test
    fun `接进输出时声道数变少，采样数对得上`() {
        val output = play(AudioEffects(maxPcmChannels = 2).pcm, channels = 6, frames = 100) { 1_000 }
        assertEquals(2, output.first)
        assertEquals(200, output.second.size)
        // 左前 + 中置 + 低音 + 左环绕
        assertEquals(1_560.0, output.second[0].toDouble(), 3.0)
        assertEquals(1_560.0, output.second[199].toDouble(), 3.0)
    }

    @Test
    fun `没有限制，或者声道本来就不多时不经过`() {
        assertEquals(6, play(AudioEffects().pcm, channels = 6, frames = 10) { 1_000 }.first)
        assertEquals(2, play(AudioEffects(maxPcmChannels = 2).pcm, channels = 2, frames = 10) { 1_000 }.first)
        assertEquals(6, play(AudioEffects(maxPcmChannels = 6).pcm, channels = 6, frames = 10) { 1_000 }.first)
        // 编成 AC-3 的那一路要的是 5.1
        assertEquals(6, play(AudioEffects(maxPcmChannels = 2).dolbyDigital, channels = 6, frames = 10) { 1_000 }.first)
    }

    @Test
    fun `换到立体声音轨再换回来`() {
        val chain = AudioEffects(maxPcmChannels = 2).pcm
        val before = play(chain, channels = 6, frames = 10) { 1_000 }
        val between = play(chain, channels = 2, frames = 10) { 1_000 }
        val after = play(chain, channels = 6, frames = 10) { 1_000 }
        assertEquals(20, between.second.size)
        assertEquals(1_000, between.second[0].toInt())
        assertEquals(2, after.first)
        assertEquals(before.second.toList(), after.second.toList())
    }

    @Test
    fun `混成立体声时对白增强照样起作用`() {
        val center = { channel: Int -> if (channel == 2) 4_000 else 0 }
        val plain = play(AudioEffects(maxPcmChannels = 2).pcm, channels = 6, frames = 10, center).second
        val boosted = AudioEffects(maxPcmChannels = 2).apply { dialogueBoost = DialogueBoost.HIGH }
        assertEquals(plain[0] * 1.995, play(boosted.pcm, channels = 6, frames = 10, center).second[0].toDouble(), 5.0)
    }

    @Test
    fun `能选的不比设备报告的多`() {
        assertEquals(listOf(PcmChannels.AUTO, PcmChannels.STEREO), pcmChannelChoices(reported = 2))
        assertEquals(listOf(PcmChannels.AUTO, PcmChannels.STEREO), pcmChannelChoices(reported = 1))
        assertEquals(PcmChannels.entries, pcmChannelChoices(reported = 6))
        assertEquals(PcmChannels.entries, pcmChannelChoices(reported = 8))
    }

    /** 把每个声道都是定值的声音送过 [chain]，返回输出的声道数和采样。 */
    private fun play(
        chain: AudioEffects.Chain,
        channels: Int,
        frames: Int,
        value: (channel: Int) -> Int,
    ): Pair<Int, ShortArray> {
        val input = ByteBuffer.allocateDirect(channels * frames * 2).order(ByteOrder.nativeOrder())
        repeat(frames) { for (c in 0 until channels) input.putShort(value(c).toShort()) }
        input.flip()
        val pipeline = AudioProcessingPipeline(ImmutableList.copyOf(chain.processors))
        val format = pipeline.configure(AudioProcessor.AudioFormat(48_000, channels, C.ENCODING_PCM_16BIT))
        pipeline.flush()
        val output = ArrayList<Short>()
        while (input.hasRemaining()) {
            pipeline.queueInput(input)
            val processed = pipeline.output
            while (processed.hasRemaining()) output += processed.getShort()
        }
        return format.channelCount to output.toShortArray()
    }
}
