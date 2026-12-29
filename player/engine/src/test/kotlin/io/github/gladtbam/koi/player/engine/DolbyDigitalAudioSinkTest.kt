package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.exoplayer.audio.AudioSink
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DolbyDigitalAudioSinkTest {

    private class Written(val buffer: ByteBuffer, val size: Int, val timeUs: Long)

    private var ac3Supported = true
    private var refuse = 0
    private var configured: Format? = null
    private var ended = 0
    private val written = mutableListOf<Written>()
    private val volumes = mutableListOf<Float>()

    /** 音频输出：前 [refuse] 次不收，其余全收。 */
    private val target = Proxy.newProxyInstance(
        AudioSink::class.java.classLoader,
        arrayOf(AudioSink::class.java),
    ) { _, method, args ->
        when (method.name) {
            "supportsFormat" -> (args[0] as Format).sampleMimeType != MimeTypes.AUDIO_AC3 || ac3Supported
            "configure" -> {
                configured = (args[0] as AudioSink.AudioSinkConfig).format
                null
            }
            "handleBuffer" -> if (refuse > 0) {
                refuse--
                false
            } else {
                val buffer = args[0] as ByteBuffer
                written += Written(buffer, buffer.remaining(), args[1] as Long)
                true
            }
            "playToEndOfStream" -> {
                ended++
                null
            }
            "isEnded" -> true
            "setVolume" -> {
                volumes += args[0] as Float
                null
            }
            else -> null
        }
    } as AudioSink

    /** 每 1536 个采样出一帧，不看内容。 */
    private class FakeEncoder(sampleRate: Int, private val channels: Int) : SurroundEncoder {
        private val ratio = 48_000.0 / sampleRate
        var available = 0.0
        var closed = false

        override fun queue(pcm: ByteBuffer) {
            available += pcm.remaining() / (2 * channels) * ratio
            pcm.position(pcm.limit())
        }

        override fun encode(output: ByteBuffer): Int {
            if (available < 1536) return 0
            available -= 1536
            return 2560
        }

        override fun finish() {
            if (available > 0) available = 1536.0
        }

        override fun close() {
            closed = true
        }
    }

    private val encoders = mutableListOf<FakeEncoder>()
    private var allowed = true
    private val output = DolbyDigitalOutput(enabled = true)
    private val volumeBoost = VolumeBoostAudioProcessor(VolumeLeveler())
    private val sink = DolbyDigitalAudioSink(
        target,
        output,
        { allowed },
        listOf(volumeBoost),
        onVolume = { volumeBoost.volume = it },
    ) { rate, channels -> FakeEncoder(rate, channels).also(encoders::add) }

    private fun pcm(channels: Int, sampleRate: Int = 48_000, encoding: Int = C.ENCODING_PCM_16BIT): Format =
        Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_RAW)
            .setChannelCount(channels)
            .setSampleRate(sampleRate)
            .setPcmEncoding(encoding)
            .build()

    private fun configure(format: Format) = sink.configure(AudioSink.AudioSinkConfig.Builder(format).build())

    private fun samples(count: Int, channels: Int = 6): ByteBuffer = ByteBuffer.allocateDirect(count * channels * 2)

    @Test
    fun `只接要编码的格式`() {
        assertTrue(sink.supportsFormat(pcm(6)))
        assertTrue(sink.supportsFormat(pcm(8, 96_000)))
        assertFalse(sink.supportsFormat(pcm(2)))
        assertFalse(sink.supportsFormat(pcm(4)))
        assertFalse(sink.supportsFormat(pcm(6, encoding = C.ENCODING_PCM_FLOAT)))
        assertEquals(AudioSink.SINK_FORMAT_UNSUPPORTED, sink.getFormatSupport(pcm(2)))
        // 变速播放时不能输出压缩音频
        allowed = false
        assertFalse(sink.supportsFormat(pcm(6)))
        allowed = true
        ac3Supported = false
        assertFalse(sink.supportsFormat(pcm(6)))
    }

    @Test
    fun `编成 AC-3 后每帧的时间接得上，减掉编码器的延迟`() {
        configure(pcm(6))
        assertEquals(MimeTypes.AUDIO_AC3, configured?.sampleMimeType)
        assertTrue(output.active)
        // 每段 1024 个采样（AAC 的一帧）
        repeat(6) { assertTrue(sink.handleBuffer(samples(1024), 10_000_000L + it * 1024 * 1_000_000L / 48_000, 1)) }
        assertEquals(4, written.size)
        val priming = 256 * 1_000_000L / 48_000
        written.forEachIndexed { index, frame ->
            assertEquals((10_000_000L + index * 32_000L - priming).toDouble(), frame.timeUs.toDouble(), 100.0)
        }
        assertEquals(2560, written.first().size)
    }

    @Test
    fun `播放器的音量在编之前调，不用编码时由音频输出调`() {
        sink.setVolume(0.25f)
        assertEquals(0.25f, volumeBoost.volume)
        assertEquals(listOf(0.25f), volumes)
    }

    @Test
    fun `采样率不是 48000 时时间也对`() {
        configure(pcm(8, 96_000))
        assertTrue(sink.handleBuffer(samples(9216, channels = 8), 1_000_000, 1))
        assertEquals(3, written.size)
        assertEquals((1_000_000L + 2 * 32_000 - 5_333).toDouble(), written.last().timeUs.toDouble(), 100.0)
    }

    @Test
    fun `音频输出收不下时下次交同一帧，声音只编一次`() {
        configure(pcm(6))
        refuse = 2
        val buffer = samples(4608)
        assertFalse(sink.handleBuffer(buffer, 0, 1))
        assertFalse(buffer.hasRemaining())
        assertFalse(sink.handleBuffer(buffer, 0, 1))
        assertTrue(sink.handleBuffer(buffer, 0, 1))
        assertEquals(3, written.size)
        assertEquals(listOf(-5L, 26L, 58L), written.map { it.timeUs / 1000 })
    }

    @Test
    fun `放完时最后不够一帧的也交出去，再告诉音频输出`() {
        configure(pcm(6))
        assertTrue(sink.handleBuffer(samples(2000), 0, 1))
        assertEquals(1, written.size)
        refuse = 1
        sink.playToEndOfStream()
        assertEquals(0, ended)
        assertFalse(sink.isEnded)
        sink.playToEndOfStream()
        assertEquals(2, written.size)
        assertEquals(1, ended)
        assertTrue(sink.isEnded)
    }

    @Test
    fun `跳转后从新的位置重新编`() {
        configure(pcm(6))
        sink.handleBuffer(samples(1000), 0, 1)
        sink.flush()
        assertTrue(encoders.single().closed)
        sink.handleBuffer(samples(1536), 60_000_000, 1)
        assertEquals(2, encoders.size)
        assertEquals(60_000_000L - 5_333, written.single().timeUs)
    }

    @Test
    fun `解出来不是多声道时原样往下传，停用后不再算正在编码`() {
        configure(pcm(2))
        assertFalse(output.active)
        assertEquals(MimeTypes.AUDIO_RAW, configured?.sampleMimeType)
        val buffer = samples(100, channels = 2)
        assertTrue(sink.handleBuffer(buffer, 5, 1))
        assertEquals(buffer, written.single().buffer)

        configure(pcm(6))
        assertTrue(output.active)
        sink.reset()
        assertFalse(output.active)
        assertTrue(encoders.single().closed)
    }

    @Test
    fun `每次跳转后告诉处理链现在播到片子的哪里`() {
        val positions = mutableListOf<Long>()
        val spy = object : BaseAudioProcessor() {
            override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat) = inputAudioFormat

            override fun queueInput(inputBuffer: ByteBuffer) {
                replaceOutputBuffer(inputBuffer.remaining()).put(inputBuffer).flip()
            }

            override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
                positions += streamMetadata.positionOffsetUs
            }
        }
        val sink = DolbyDigitalAudioSink(target, output, { true }, listOf(spy)) { rate, channels ->
            FakeEncoder(rate, channels)
        }
        sink.configure(AudioSink.AudioSinkConfig.Builder(pcm(6)).build())
        sink.setOutputStreamOffsetUs(1_000_000)
        sink.handleBuffer(samples(1024), 1_201_000_000, 1)
        assertEquals("从第 20 分钟接着看", 1_200_000_000, positions.last())
        val flushes = positions.size
        sink.handleBuffer(samples(1024), 1_201_021_333, 1)
        assertEquals("接着播的不再说", flushes, positions.size)
        sink.flush()
        sink.handleBuffer(samples(1024), 61_000_000, 1)
        assertEquals("跳到第 1 分钟", 60_000_000, positions.last())
    }
}
