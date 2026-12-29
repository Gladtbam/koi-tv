package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.audio.AudioSink
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LeadingSilenceAudioSinkTest {
    private data class Written(val timeUs: Long, val bytes: Int, val silent: Boolean)

    private val written = mutableListOf<Written>()

    /** 前几次不收；收的那次之前先读走一半，和真的音频输出一样。 */
    private var refuse = 0
    private var position = 0L

    private val target = Proxy.newProxyInstance(
        AudioSink::class.java.classLoader,
        arrayOf(AudioSink::class.java),
    ) { _, method, args ->
        when (method.name) {
            "handleBuffer" -> {
                val buffer = args[0] as ByteBuffer
                // 真的音频输出收到别的会抛出异常，整部片子都放不了
                assertEquals(ByteOrder.LITTLE_ENDIAN, buffer.order())
                if (refuse > 0) {
                    refuse--
                    buffer.position(buffer.position() + buffer.remaining() / 2)
                    false
                } else {
                    val left = ByteArray(buffer.remaining()).also(buffer::get)
                    written += Written(
                        args[1] as Long,
                        left.size,
                        left.all { it == 0.toByte() } || left.all { it == FRAME },
                    )
                    true
                }
            }
            "getCurrentPositionUs" -> position
            else -> null
        }
    } as AudioSink

    private val asked = mutableListOf<SilentFrame>()
    private fun sink(millis: Int = 500) = LeadingSilenceAudioSink(target, millis) {
        asked += it
        ByteArray(768) { FRAME }
    }

    private fun LeadingSilenceAudioSink.start(format: Format) =
        configure(AudioSink.AudioSinkConfig.Builder(format).build())

    private fun format(
        mimeType: String,
        channels: Int,
        sampleRate: Int = 48_000,
        encoding: Int = Format.NO_VALUE,
    ): Format = Format.Builder()
        .setSampleMimeType(mimeType)
        .setChannelCount(channels)
        .setSampleRate(sampleRate)
        .setPcmEncoding(encoding)
        .build()

    private fun pcm(channels: Int = 2, sampleRate: Int = 48_000) =
        format(MimeTypes.AUDIO_RAW, channels, sampleRate, C.ENCODING_PCM_16BIT)

    private fun sound(bytes: Int = 4_096): ByteBuffer =
        ByteBuffer.allocateDirect(bytes).order(ByteOrder.LITTLE_ENDIAN).apply {
            repeat(bytes) { put(1) }
            rewind()
        }

    /** 杜比的一帧：[bsid] 大于 10 是杜比数字+，[blocks] 是 3 时一帧 1536 个采样，2、1、0 是 768、512、256 个。 */
    private fun dolby(bsid: Int, blocks: Int = 3): ByteBuffer = sound().apply {
        put(0, 0x0B).put(1, 0x77).put(4, (blocks shl 4).toByte()).put(5, (bsid shl 3).toByte())
    }

    @Test
    fun `先送够静音再出声，时间接得上`() {
        val sink = sink()
        sink.start(pcm(channels = 6, sampleRate = 44_100))
        assertTrue(sink.handleBuffer(sound(), START, 1))
        val silence = written.dropLast(1)
        assertEquals(25, silence.size)
        assertTrue(silence.all { it.silent })
        assertEquals("一共半秒的 5.1 声道", 44_100 * 6, silence.sumOf { it.bytes })
        assertEquals(START - 500_000, silence.first().timeUs)
        silence.zipWithNext { a, b -> assertEquals(20_000, b.timeUs - a.timeUs) }
        assertEquals(Written(START, 4_096, false), written.last())
        assertTrue(sink.handleBuffer(sound(), START + 10_000, 1))
        assertEquals("只在开头送", 27, written.size)
    }

    @Test
    fun `音频输出收不下时下次接着送，不多不少`() {
        val sink = sink()
        sink.start(pcm())
        val sound = sound()
        refuse = 3
        repeat(3) { assertFalse(sink.handleBuffer(sound, START, 1)) }
        assertEquals("真正的声音还没动", 4_096, sound.remaining())
        assertTrue(sink.handleBuffer(sound, START, 1))
        assertEquals(26, written.size)
        // 第一段分几次收，剩下的都是整段
        assertEquals(listOf(3_840), written.subList(1, 25).map { it.bytes }.distinct())
        refuse = 1
        val next = sound()
        assertFalse(sink.handleBuffer(next, START + 21_333, 1))
        assertTrue(sink.handleBuffer(next, START + 21_333, 1))
        assertEquals("真正的声音收了一半，剩下的照样交", 2_048, written.last().bytes)
    }

    @Test
    fun `送静音时位置停在开头，不往回退`() {
        val sink = sink()
        sink.start(pcm())
        position = AudioSink.CURRENT_POSITION_NOT_SET
        assertEquals(AudioSink.CURRENT_POSITION_NOT_SET, sink.getCurrentPositionUs(false))
        sink.handleBuffer(sound(), START, 1)
        assertEquals(AudioSink.CURRENT_POSITION_NOT_SET, sink.getCurrentPositionUs(false))
        position = START - 400_000
        assertEquals(START, sink.getCurrentPositionUs(false))
        position = START + 1
        assertEquals(START + 1, sink.getCurrentPositionUs(false))
    }

    @Test
    fun `跳转后再送一次，中途换格式不送`() {
        val sink = sink()
        sink.start(pcm())
        sink.handleBuffer(sound(), START, 1)
        sink.start(pcm(channels = 6))
        sink.handleBuffer(sound(), START + 20_000, 1)
        assertEquals(27, written.size)
        sink.flush()
        position = START - 5_000_000
        assertEquals("跳转后开头的位置重新算", position, sink.getCurrentPositionUs(false))
        sink.handleBuffer(sound(), START - 5_000_000, 1)
        assertEquals(27 + 26, written.size)
    }

    @Test
    fun `直通时用同一种格式的静音帧，没有的格式照旧直接播`() {
        fun play(format: Format, first: ByteBuffer = sound()): Int {
            written.clear()
            asked.clear()
            sink().apply { start(format) }.handleBuffer(first, START, 1)
            return written.size - 1
        }
        assertEquals(16, play(format(MimeTypes.AUDIO_AC3, 6), dolby(bsid = 8)))
        assertEquals(listOf(SilentFrame.AC3_SURROUND), asked)
        assertEquals("16 帧，每帧 32 毫秒", START - 512_000, written.first().timeUs)
        play(format(MimeTypes.AUDIO_AC3, 2), dolby(bsid = 8))
        assertEquals(listOf(SilentFrame.AC3_STEREO), asked)
        play(format(MimeTypes.AUDIO_E_AC3_JOC, 12), dolby(bsid = 16))
        assertEquals(listOf(SilentFrame.E_AC3_SURROUND), asked)
        for (blocks in 0..2) {
            assertEquals(
                "一帧比静音的短",
                0,
                play(format(MimeTypes.AUDIO_E_AC3, 6), dolby(bsid = 16, blocks)),
            )
        }
        assertEquals("第一段不完整", 0, play(format(MimeTypes.AUDIO_E_AC3, 6), sound(bytes = 4)))
        assertEquals(0, play(format(MimeTypes.AUDIO_E_AC3, 6, sampleRate = 44_100), dolby(bsid = 16)))
        assertEquals(0, play(format(MimeTypes.AUDIO_DTS, 6)))
        assertEquals(0, play(format(MimeTypes.AUDIO_TRUEHD, 8)))
        position = START - 100
        assertEquals("没送静音时不改位置", position, sink().getCurrentPositionUs(false))
    }

    private companion object {
        const val START = 1_000_060_000_000L
        const val FRAME: Byte = 7
    }
}
