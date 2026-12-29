package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessingPipeline
import androidx.media3.common.audio.AudioProcessor
import com.google.common.collect.ImmutableList
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

internal const val SAMPLE_RATE = 48_000

/** 1 kHz 正弦波，[levels] 是每个声道的峰值（满幅为 0 分贝）。整秒数首尾相接时没有断点。 */
internal fun tone(seconds: Float, levels: List<Float>, rate: Int = SAMPLE_RATE): ShortArray {
    val amplitudes = levels.map { 32767 * 10.0.pow(it / 20.0) }
    return ShortArray((seconds * rate).roundToInt() * levels.size) { i ->
        (sin(2 * PI * 1000 * (i / levels.size) / rate) * amplitudes[i % levels.size]).roundToInt().toShort()
    }
}

/** 像播放器那样每次给 [frames] 帧。 */
internal fun ShortArray.inChunks(channels: Int, frames: Int = 1024, block: (ShortArray) -> Unit) {
    val chunk = frames * channels
    for (from in indices step chunk) block(copyOfRange(from, minOf(from + chunk, size)))
}

/** 从 [from] 到 [to]（全长的几成）的峰值，满幅为 0 分贝。 */
internal fun level(samples: ShortArray, from: Float, to: Float): Float {
    val peak =
        samples.asList().subList((samples.size * from).toInt(), (samples.size * to).toInt()).maxOf { abs(it.toInt()) }
    return 20 * log10(max(peak, 1) / 32767f)
}

/** 让立体声的 [samples] 经过 [effects] 直接输出 PCM 的那一路。 */
internal fun play(effects: AudioEffects, samples: ShortArray): ShortArray {
    val pipeline = AudioProcessingPipeline(ImmutableList.copyOf(effects.pcm.processors))
    pipeline.configure(AudioProcessor.AudioFormat(SAMPLE_RATE, 2, C.ENCODING_PCM_16BIT))
    pipeline.flush()
    val output = ShortArray(samples.size)
    var at = 0
    samples.inChunks(2) { part ->
        val input = ByteBuffer.allocateDirect(part.size * 2).order(ByteOrder.nativeOrder())
        input.asShortBuffer().put(part)
        while (input.hasRemaining()) {
            pipeline.queueInput(input)
            val processed = pipeline.output
            while (processed.hasRemaining()) output[at++] = processed.getShort()
        }
    }
    return output
}
