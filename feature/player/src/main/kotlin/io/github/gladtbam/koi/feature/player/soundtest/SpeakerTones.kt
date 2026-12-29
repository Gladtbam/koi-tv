package io.github.gladtbam.koi.feature.player.soundtest

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/** 一个音箱，按“依次播放”的顺序：从左前绕一圈，低音炮最后。 */
internal enum class Speaker { LEFT, CENTER, RIGHT, RIGHT_SURROUND, RIGHT_BACK, LEFT_BACK, LEFT_SURROUND, SUBWOOFER }

/** [channels] 个声道的声音里，每个音箱是第几个声道。5.1 的后面两个声道就是环绕，7.1 才另外有一对。 */
private fun channelsOf(channels: Int): Map<Speaker, Int> = when (channels) {
    6 -> mapOf(
        Speaker.LEFT to 0,
        Speaker.RIGHT to 1,
        Speaker.CENTER to 2,
        Speaker.SUBWOOFER to 3,
        Speaker.LEFT_SURROUND to 4,
        Speaker.RIGHT_SURROUND to 5,
    )
    8 -> mapOf(
        Speaker.LEFT to 0,
        Speaker.RIGHT to 1,
        Speaker.CENTER to 2,
        Speaker.SUBWOOFER to 3,
        Speaker.LEFT_BACK to 4,
        Speaker.RIGHT_BACK to 5,
        Speaker.LEFT_SURROUND to 6,
        Speaker.RIGHT_SURROUND to 7,
    )
    else -> mapOf(Speaker.LEFT to 0, Speaker.RIGHT to 1)
}

/** 输出 [channels] 个声道时有哪些音箱可以测。 */
internal fun speakersOf(channels: Int): List<Speaker> = channelsOf(channels).keys.sorted()

/**
 * 只有一个音箱出声的一小段声音，WAV 格式，别的声道都是静音。
 * 粉红噪声比单一的音调更容易听出在哪个方向；低音炮放不出它，用低沉的单音。
 */
internal object SpeakerTones {
    private const val SAMPLE_RATE = 48_000
    private const val SOUND_MS = 1_200
    private const val SILENCE_MS = 300
    private const val LEAD_IN_MS = 700
    private const val FADE_MS = 40
    private const val HEADER_BYTES = 44
    private const val BYTES_PER_SAMPLE = 2

    /** 噪声的平均音量约 -20 dB，和对白差不多响。 */
    private const val NOISE_GAIN = 0.055
    private const val BASS_GAIN = 0.5
    private const val BASS_HZ = 50

    /** [leadIn] 是在前面加一段静音：功放刚收到新的格式时要切换一下，会吞掉开头。 */
    fun wav(speaker: Speaker, channels: Int, leadIn: Boolean = false): ByteArray {
        val channel = requireNotNull(channelsOf(channels)[speaker]) { "$channels 个声道里没有 $speaker" }
        val sounding = SAMPLE_RATE * SOUND_MS / 1000
        val lead = if (leadIn) SAMPLE_RATE * LEAD_IN_MS / 1000 else 0
        val frames = lead + sounding + SAMPLE_RATE * SILENCE_MS / 1000
        val frameBytes = channels * BYTES_PER_SAMPLE
        val dataBytes = frames * frameBytes
        val buffer = ByteBuffer.allocate(HEADER_BYTES + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("RIFF".toByteArray()).putInt(HEADER_BYTES - 8 + dataBytes).put("WAVEfmt ".toByteArray())
        buffer.putInt(16).putShort(1).putShort(channels.toShort()).putInt(SAMPLE_RATE).putInt(SAMPLE_RATE * frameBytes)
        buffer.putShort(frameBytes.toShort()).putShort((BYTES_PER_SAMPLE * 8).toShort())
        buffer.put("data".toByteArray()).putInt(dataBytes)

        val noise = PinkNoise()
        for (frame in 0 until sounding) {
            val sample = if (speaker == Speaker.SUBWOOFER) bass(frame) else noise.next()
            val value = (sample * fade(frame, sounding)).coerceIn(-1.0, 1.0)
            buffer.putShort(
                HEADER_BYTES + (lead + frame) * frameBytes + channel * BYTES_PER_SAMPLE,
                (value * Short.MAX_VALUE).toInt().toShort(),
            )
        }
        return buffer.array()
    }

    private fun bass(frame: Int): Double = BASS_GAIN * sin(2 * PI * BASS_HZ * frame / SAMPLE_RATE)

    /** 开头和结尾渐强渐弱，不然会“啪”一声。 */
    private fun fade(frame: Int, frames: Int): Double {
        val length = SAMPLE_RATE * FADE_MS / 1000
        return (minOf(frame, frames - 1 - frame).toDouble() / length).coerceAtMost(1.0)
    }

    /** Paul Kellet 的近似滤波：把白噪声变成每个八度一样响的粉红噪声。 */
    private class PinkNoise {
        private val random = Random(1)
        private var low = 0.0
        private var middle = 0.0
        private var high = 0.0

        fun next(): Double {
            val white = random.nextDouble(-1.0, 1.0)
            low = 0.99765 * low + white * 0.0990460
            middle = 0.96300 * middle + white * 0.2965164
            high = 0.57000 * high + white * 1.0526913
            return NOISE_GAIN * (low + middle + high + white * 0.1848)
        }
    }
}
