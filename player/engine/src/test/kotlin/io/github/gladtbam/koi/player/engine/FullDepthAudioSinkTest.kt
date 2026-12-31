package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.exoplayer.audio.AudioSink
import io.github.gladtbam.koi.core.model.SoundOutput
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FullDepthAudioSinkTest {
    private val refusals = OutputRefusals { SoundOutput.UNKNOWN }
    private val sent = mutableListOf<ByteBuffer>()

    /** 前几次不收。 */
    private var refuse = 0
    private var failure: Exception? = null

    private val target = Proxy.newProxyInstance(
        AudioSink::class.java.classLoader,
        arrayOf(AudioSink::class.java),
    ) { _, method, args ->
        if (method.name == "handleBuffer") {
            failure?.let { throw it }
            sent += args[0] as ByteBuffer
            refuse-- <= 0
        } else {
            null
        }
    } as AudioSink

    /** 一半是随机的、一半是静音的双声道声音，16 位。 */
    private val sound = Random(3).let { random ->
        ShortArray(SECONDS * SAMPLE_RATE * 2) {
            if (it % 40_000 < 20_000) random.nextInt(-9_000, 9_000).toShort() else 0
        }
    }

    private fun sink(episode: EpisodeSound?) = FullDepthAudioSink(
        target,
        FullDepthAudio(AudioEffects(), null, { true }, { true }, refusals),
    ) { episode }

    private fun format(encoding: Int) = Format.Builder()
        .setSampleMimeType(MimeTypes.AUDIO_RAW)
        .setPcmEncoding(encoding)
        .setChannelCount(2)
        .setSampleRate(SAMPLE_RATE)
        .build()

    private fun FullDepthAudioSink.start(encoding: Int) {
        configure(AudioSink.AudioSinkConfig.Builder(format(encoding)).build())
        setOutputStreamOffsetUs(OFFSET_US)
    }

    private fun buffer(samples: ShortArray, encoding: Int): ByteBuffer {
        val buffer = ByteBuffer.allocateDirect(samples.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (sample in samples) {
            when (encoding) {
                C.ENCODING_PCM_FLOAT -> buffer.putFloat(sample / 32_768f)
                C.ENCODING_PCM_32BIT -> buffer.putInt(sample.toInt() shl 16)
                // 最低的 8 位是 16 位装不下的
                else -> buffer.put(0x55).putShort(sample)
            }
        }
        buffer.flip()
        // Java 里新的 ByteBuffer 默认是大端，看的时候不能靠它
        return buffer.order(ByteOrder.BIG_ENDIAN)
    }

    private fun FullDepthAudioSink.play(encoding: Int, fromSecond: Int = 0) {
        var at = fromSecond * SAMPLE_RATE * 2
        sound.copyOfRange(at, sound.size).inChunks(2) { part ->
            val timeUs = OFFSET_US + at / 2 * 1_000_000L / SAMPLE_RATE
            val buffer = buffer(part, encoding)
            val size = buffer.remaining()
            while (!handleBuffer(buffer, timeUs, 1)) assertEquals("听的时候不能动它的位置", size, buffer.remaining())
            at += part.size
        }
    }

    /** 同样的声音按 16 位播时听到的指纹。 */
    private fun prints16Bit(fromSecond: Int = 0): IntArray {
        val episode = EpisodeSound(SECONDS * 2_000L) {}
        val processor = SourceSoundAudioProcessor(VolumeLeveler(), { 0f }) { episode }
        processor.configure(AudioProcessor.AudioFormat(SAMPLE_RATE, 2, C.ENCODING_PCM_16BIT))
        processor.flush(AudioProcessor.StreamMetadata(fromSecond * 1_000_000L))
        sound.copyOfRange(fromSecond * SAMPLE_RATE * 2, sound.size).inChunks(2) { part ->
            val input = ByteBuffer.allocateDirect(part.size * 2).order(ByteOrder.nativeOrder())
            input.asShortBuffer().put(part)
            processor.queueInput(input)
            processor.output
        }
        return episode.opening
    }

    @Test
    fun `认片头用的声音和按 16 位播时听到的一样，一段没收完也只听一次`() {
        val expected = prints16Bit()
        assertTrue(expected.count { it != 0 } > 10)
        for (encoding in listOf(C.ENCODING_PCM_FLOAT, C.ENCODING_PCM_24BIT, C.ENCODING_PCM_32BIT)) {
            val episode = EpisodeSound(SECONDS * 2_000L) {}
            val sink = sink(episode)
            sink.start(encoding)
            refuse = 3
            sink.play(encoding)
            assertArrayEquals("$encoding", expected, episode.opening)
        }
    }

    @Test
    fun `跳转后从新的位置听`() {
        val episode = EpisodeSound(SECONDS * 2_000L) {}
        val sink = sink(episode)
        sink.start(C.ENCODING_PCM_FLOAT)
        sink.flush()
        sink.play(C.ENCODING_PCM_FLOAT, fromSecond = 4)
        assertArrayEquals(prints16Bit(fromSecond = 4), episode.opening)
    }

    @Test
    fun `系统开不了这种输出时记下来，并让播放器重新选一次`() {
        val sink = sink(null)
        sink.start(C.ENCODING_PCM_FLOAT)
        val cause = AudioSink.InitializationException("", 0, format(C.ENCODING_PCM_FLOAT), false, null)
        failure = cause
        val thrown = assertThrows(AudioSink.InitializationException::class.java) {
            sink.handleBuffer(ByteBuffer.allocateDirect(8), OFFSET_US, 1)
        }
        assertTrue(thrown.isRecoverable)
        assertSame(cause, thrown.cause)
        assertTrue(refusals.isRefused)
    }

    @Test
    fun `写不进去不算开不了`() {
        val sink = sink(null)
        sink.start(C.ENCODING_PCM_FLOAT)
        failure = AudioSink.WriteException(-6, format(C.ENCODING_PCM_FLOAT), true)
        assertThrows(AudioSink.WriteException::class.java) {
            sink.handleBuffer(ByteBuffer.allocateDirect(8), OFFSET_US, 1)
        }
        assertFalse(refusals.isRefused)
    }

    private companion object {
        const val SECONDS = 12

        /** 播放器给每一集的时间另外加了这么多。 */
        const val OFFSET_US = 1_000_000_000_000L
    }
}
