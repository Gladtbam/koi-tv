package io.github.gladtbam.koi.feature.player.soundtest

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.absoluteValue
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeakerTonesTest {
    /** 每个声道的采样，跳过 44 字节的文件头。 */
    private fun samples(wav: ByteArray, channels: Int): List<List<Short>> {
        val pcm = ByteBuffer.wrap(wav, 44, wav.size - 44).slice().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        return List(channels) { channel -> List(pcm.limit() / channels) { pcm.get(it * channels + channel) } }
    }

    @Test
    fun `每个音箱的声音只在自己的声道里`() {
        // Android 的 5.1 是左、右、中置、低音炮、左环绕、右环绕；7.1 的第 5、6 个是后置，第 7、8 个才是环绕
        val expected = mapOf(
            2 to listOf(Speaker.LEFT, Speaker.RIGHT),
            6 to listOf(
                Speaker.LEFT,
                Speaker.RIGHT,
                Speaker.CENTER,
                Speaker.SUBWOOFER,
                Speaker.LEFT_SURROUND,
                Speaker.RIGHT_SURROUND,
            ),
            8 to listOf(
                Speaker.LEFT,
                Speaker.RIGHT,
                Speaker.CENTER,
                Speaker.SUBWOOFER,
                Speaker.LEFT_BACK,
                Speaker.RIGHT_BACK,
                Speaker.LEFT_SURROUND,
                Speaker.RIGHT_SURROUND,
            ),
        )
        expected.forEach { (channels, order) ->
            assertEquals(order.toSet(), speakersOf(channels).toSet())
            order.forEachIndexed { index, speaker ->
                val sounding =
                    samples(SpeakerTones.wav(speaker, channels), channels).map { channel ->
                        channel.any { it != 0.toShort() }
                    }
                assertEquals("$channels 声道的 $speaker", List(channels) { it == index }, sounding)
            }
        }
    }

    @Test
    fun `依次播放从左边绕一圈，低音炮最后`() {
        assertEquals(
            listOf(
                Speaker.LEFT,
                Speaker.CENTER,
                Speaker.RIGHT,
                Speaker.RIGHT_SURROUND,
                Speaker.LEFT_SURROUND,
                Speaker.SUBWOOFER,
            ),
            speakersOf(6),
        )
    }

    @Test
    fun `声音不会突然响起，也不会太响`() {
        val left = samples(SpeakerTones.wav(Speaker.LEFT, 2), 2).first().map { it / 32768.0 }
        assertTrue(left.take(48).all { it.absoluteValue < 0.02 })
        val level = sqrt(left.drop(4800).take(48_000).sumOf { it * it } / 48_000)
        assertTrue("平均音量 $level", level in 0.05..0.15)
        assertTrue(left.maxOf { it.absoluteValue } < 0.9)
        // 最后留一段静音，听得出换了音箱
        assertTrue(left.takeLast(48 * 300).all { it == 0.0 })
    }

    @Test
    fun `第一个声音前面留一段静音，免得开头被功放吞掉`() {
        val plain = samples(SpeakerTones.wav(Speaker.LEFT, 2), 2).first()
        val first = samples(SpeakerTones.wav(Speaker.LEFT, 2, leadIn = true), 2).first()
        assertEquals(48 * 700, first.size - plain.size)
        assertTrue(first.take(48 * 700).all { it == 0.toShort() })
        assertEquals(plain, first.drop(48 * 700))
    }

    @Test
    fun `文件头写的长度和格式与内容一致`() {
        val wav = SpeakerTones.wav(Speaker.CENTER, 6)
        val header = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(wav, 0, 4))
        assertEquals(wav.size - 8, header.getInt(4))
        assertEquals(6, header.getShort(22).toInt())
        assertEquals(48_000, header.getInt(24))
        assertEquals(48_000 * 12, header.getInt(28))
        assertEquals(wav.size - 44, header.getInt(40))
    }
}
