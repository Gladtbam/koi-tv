package io.github.gladtbam.koi.player.engine

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * 夜间模式的压缩：响的压低、轻的抬高，音量起伏变小，深夜小音量也听得清对白。
 *
 * 所有声道按同一个电平算增益（声道之间的平衡不变），每 [blockFrames] 帧算一次，块内逐帧渐变，不会有咔哒声。
 * 5.1、7.1 声道时先把中置声道（对白）抬高 3 dB、低音声道压低 6 dB。开关时在几十毫秒内渐变过去。
 * 处理 16 位 PCM，就地修改。播放线程上用，[enabled] 可以在别的线程上改。
 */
internal class DynamicRangeCompressor {

    @Volatile
    var enabled: Boolean = false

    private var channels = 0
    private var blockFrames = 1
    private var attack = 1f
    private var release = 1f
    private var envelope = 0f

    /** 0 是原样，1 是完全压缩。 */
    private var mix = 0f
    private var weights = FloatArray(0)

    /** 每个声道上一块结束时乘的倍数。 */
    private var previous = FloatArray(0)
    private var targets = FloatArray(0)

    fun configure(sampleRate: Int, channelCount: Int) {
        channels = channelCount
        blockFrames = max(1, sampleRate / BLOCKS_PER_SECOND)
        val blockSeconds = blockFrames.toFloat() / sampleRate
        attack = 1 - exp(-blockSeconds / ATTACK_SECONDS)
        release = 1 - exp(-blockSeconds / RELEASE_SECONDS)
        weights = FloatArray(channelCount) { channelWeight(channelCount, it) }
        previous = FloatArray(channelCount)
        targets = FloatArray(channelCount)
        reset()
    }

    /** 跳转、换流之后从头算。 */
    fun reset() {
        envelope = 0f
        mix = if (enabled) 1f else 0f
        previous.fill(1f)
    }

    /** 处理 [samples] 的前 [length] 个采样（各声道交错排列）。 */
    fun process(samples: ShortArray, length: Int) {
        if (channels == 0) return
        val on = enabled
        if (!on && mix == 0f && previous.all { it == 1f }) return
        val frames = length / channels
        var frame = 0
        while (frame < frames) {
            val count = min(blockFrames, frames - frame)
            val start = frame * channels
            val end = start + count * channels
            var peak = 0f
            for (i in start until end) {
                val level = abs(samples[i].toFloat()) * weights[i % channels]
                if (level > peak) peak = level
            }
            peak /= FULL_SCALE
            envelope += (peak - envelope) * (if (peak > envelope) attack else release)
            mix = if (on) min(1f, mix + MIX_STEP) else max(0f, mix - MIX_STEP)
            val gain = gainFor(envelope)
            for (c in 0 until channels) targets[c] = 1 + mix * (weights[c] * gain - 1)
            for (f in 0 until count) {
                val t = (f + 1).toFloat() / count
                val base = start + f * channels
                for (c in 0 until channels) {
                    val multiplier = previous[c] + (targets[c] - previous[c]) * t
                    val value = samples[base + c] * multiplier
                    samples[base + c] = value.coerceIn(Short.MIN_VALUE.toFloat(), Short.MAX_VALUE.toFloat()).toInt().toShort()
                }
            }
            targets.copyInto(previous)
            frame += count
        }
    }

    /** 电平 [level]（满幅为 1）时乘的增益。 */
    private fun gainFor(level: Float): Float {
        val safe = max(level, MIN_LEVEL)
        val levelDb = 20 * log10(safe)
        val reductionDb = if (levelDb > THRESHOLD_DB) (levelDb - THRESHOLD_DB) * (1 - 1 / RATIO) else 0f
        // 很轻的（底噪）不抬高，免得把噪声也放大
        val makeupDb = MAKEUP_DB * ((levelDb - NOISE_FLOOR_DB) / NOISE_FADE_DB).coerceIn(0f, 1f)
        val gain = 10f.pow((makeupDb - reductionDb) / 20)
        // 抬高后也不超过上限
        return min(gain, CEILING / safe)
    }

    private fun channelWeight(channelCount: Int, channel: Int): Float {
        // Android 的声道顺序：左前、右前、中置、低音、左后、右后（7.1 再加左右侧）
        if (channelCount != 6 && channelCount != 8) return 1f
        return when (channel) {
            2 -> CENTER_BOOST
            3 -> LFE_CUT
            else -> 1f
        }
    }

    private companion object {
        const val FULL_SCALE = 32768f
        const val BLOCKS_PER_SECOND = 1500
        const val ATTACK_SECONDS = 0.005f
        const val RELEASE_SECONDS = 0.25f
        const val THRESHOLD_DB = -24f
        const val RATIO = 3f
        const val MAKEUP_DB = 8f
        const val NOISE_FLOOR_DB = -70f
        const val NOISE_FADE_DB = 20f
        const val CEILING = 0.9f
        const val MIN_LEVEL = 1e-5f

        /** 每块渐变这么多，约 50 块（三十多毫秒）开关完。 */
        const val MIX_STEP = 0.02f
        const val CENTER_BOOST = 1.41f
        const val LFE_CUT = 0.5f
    }
}

/**
 * 把 [DynamicRangeCompressor] 接进 Media3 的音频输出。只处理解码出来的 16 位 PCM：
 * 直通给功放的杜比、DTS 不经过这里，夜间模式要在功放上开。关着时不改动声音。
 */
@OptIn(UnstableApi::class)
internal class NightModeAudioProcessor : BaseAudioProcessor() {
    private val compressor = DynamicRangeCompressor()
    private var scratch = ShortArray(0)

    var enabled: Boolean
        get() = compressor.enabled
        set(value) {
            compressor.enabled = value
        }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) return AudioProcessor.AudioFormat.NOT_SET
        compressor.configure(inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val count = size / 2
        if (scratch.size < count) scratch = ShortArray(count)
        inputBuffer.slice().order(ByteOrder.nativeOrder()).asShortBuffer().get(scratch, 0, count)
        inputBuffer.position(inputBuffer.limit())
        compressor.process(scratch, count)
        val output = replaceOutputBuffer(size)
        output.asShortBuffer().put(scratch, 0, count)
        output.position(count * 2)
        output.flip()
    }

    override fun onFlush() = compressor.reset()

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) = compressor.reset()

    override fun onReset() = compressor.reset()
}
