package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import io.github.gladtbam.koi.core.model.RepeatedSound
import io.github.gladtbam.koi.core.model.SoundPrint
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 用合成的声音走一遍：每一集是随机的“正片”，中间插着同一段“片头曲”。 */
class SoundRecognitionTest {
    private val heard = mutableListOf<HeardSound>()

    /** 单声道的一段随机音乐：每 0.2 秒换一组音。同一个 [seed] 每次都一样。 */
    private fun music(seed: Long, seconds: Double, rate: Int = RATE): FloatArray {
        val random = Random(seed)
        val samples = FloatArray((seconds * rate).toInt())
        val note = rate / 5
        for (start in samples.indices step note) {
            val pitches = DoubleArray(4) { 300 + random.nextDouble() * 1_600 }
            val volumes = DoubleArray(4) { 500 + random.nextDouble() * 2_500 }
            for (index in start until minOf(start + note, samples.size)) {
                samples[index] = (0 until 4).sumOf { voice ->
                    volumes[voice] * kotlin.math.sin(2 * Math.PI * pitches[voice] * index / rate)
                }.toFloat()
            }
        }
        return samples
    }

    /** 一集：正片、片头曲、正片，一共 [MINUTES] 分钟；[quieter] 是整集轻多少。 */
    private fun episode(seed: Long, openingAt: Double, opening: FloatArray = OPENING, quieter: Float = 1f): FloatArray {
        val samples = music(seed, MINUTES * 60.0)
        opening.copyInto(samples, (openingAt * RATE).toInt())
        return FloatArray(samples.size) { samples[it] * quieter }
    }

    private fun listener() = EpisodeSound(MINUTES * 60_000L, heard::add)

    /** 从 [fromSeconds] 播到 [toSeconds]，一次交给处理器 20 毫秒多一点。 */
    private fun EpisodeSound.play(samples: FloatArray, fromSeconds: Double = 0.0, toSeconds: Double = MINUTES * 60.0) {
        val leveler = VolumeLeveler()
        val processor = SourceSoundAudioProcessor(leveler, { 0f }) { this }
        processor.configure(AudioProcessor.AudioFormat(RATE, 2, C.ENCODING_PCM_16BIT))
        processor.flush(AudioProcessor.StreamMetadata((fromSeconds * 1_000_000).toLong()))
        var index = (fromSeconds * RATE).toInt()
        val end = (toSeconds * RATE).toInt()
        while (index < end) {
            val count = minOf(333, end - index)
            val buffer = ByteBuffer.allocateDirect(count * 4).order(ByteOrder.nativeOrder())
            repeat(count) { offset ->
                // 开头之前是先送的静音
                val sample = samples.getOrElse(index + offset) { 0f }.toInt().toShort()
                buffer.putShort(sample).putShort(sample)
            }
            buffer.flip()
            processor.queueInput(buffer)
            processor.output
            index += count
        }
    }

    private fun learned(one: FloatArray, other: FloatArray): IntArray? {
        val before = listener().apply { play(one) }
        val now = listener().apply { play(other) }
        return SoundComparison.repeated(now.opening, SoundComparison.sparse(before.opening))
    }

    @Test
    fun `两集里位置、音量都不同的片头曲认得出来，长短也对`() {
        val found = learned(episode(1, openingAt = 20.0), episode(2, openingAt = 71.37, quieter = 0.3f))
        assertNotNull(found)
        assertEquals(OPENING_SECONDS, RepeatedSound(found!!).lengthMillis / 1_000.0, 1.0)
    }

    @Test
    fun `没有相同的一段、相同的太短时认不出`() {
        assertNull(learned(music(1, MINUTES * 60.0), music(2, MINUTES * 60.0)))
        val short = OPENING.copyOf(12 * RATE)
        assertNull(learned(episode(1, 20.0, short), episode(2, 40.0, short)))
    }

    @Test
    fun `两集一样长的静音、完全一样的一集都不算片头`() {
        val silence = FloatArray(60 * RATE)
        assertNull(learned(episode(1, 20.0, silence), episode(2, 40.0, silence)))
        val random = Random(9)
        val same = IntArray(5 * 60 * SoundPrint.FRAMES_PER_SECOND) { random.nextInt() }
        assertNull(SoundComparison.repeated(same, SoundComparison.sparse(same)))
    }

    @Test
    fun `下一集播到片头曲三四秒就认出来，起止都对`() {
        val opening = learned(episode(1, 20.0), episode(2, 71.37))!!
        val third = listener()
        third.known = listOf(RepeatedSound(opening))
        val samples = episode(3, openingAt = 45.5)
        third.play(samples, toSeconds = 45.5 + 4.5)
        val found = heard.single()
        assertEquals(45_500.0, found.startMillis.toDouble(), 700.0)
        assertEquals((45.5 + OPENING_SECONDS) * 1_000, found.endMillis.toDouble(), 700.0)
        assertTrue(found.fromStart)
        third.play(samples, fromSeconds = 50.0)
        assertEquals("同一处只说一次", 1, heard.size)
    }

    @Test
    fun `从片头中间听起也认得出，但不算从头播过来的`() {
        val opening = learned(episode(1, 20.0), episode(2, 71.37))!!
        val third = listener()
        third.known = listOf(RepeatedSound(opening))
        third.play(episode(3, openingAt = 45.5), fromSeconds = 65.0, toSeconds = 70.0)
        assertFalse(heard.single().fromStart)
        assertEquals((45.5 + OPENING_SECONDS) * 1_000, heard.single().endMillis.toDouble(), 700.0)
    }

    @Test
    fun `曲子里有重复的小节时只报一次，按最像的那一处算`() {
        val random = Random(3)
        fun noisy(print: Int, bits: Int): Int =
            (0 until bits).fold(print) { value, _ -> value xor (1 shl random.nextInt(32)) }
        // 每个小节 8 秒，几节都差不多，只差几位；相邻两帧几乎一样
        val bar = List(8 * SoundPrint.FRAMES_PER_SECOND / 2) { random.nextInt() or 1 }
        val song = List(5) { bar.map { print -> noisy(print, 4) } }.flatten().flatMap { listOf(it, noisy(it, 1)) }
        val sound = RepeatedSound(SoundComparison.sparse(song.toIntArray()))
        val start = 100 * SoundPrint.FRAMES_PER_SECOND
        // 从头听，再从第三节听起
        for (from in listOf(0, 2 * 8 * SoundPrint.FRAMES_PER_SECOND)) {
            val listener = SoundListener(sound)
            val told = (from until song.size).mapNotNull { listener.hear(start + it, noisy(song[it], 2)) }
            assertEquals(100_000.0, told.single().startMillis.toDouble(), 200.0)
            assertEquals(from == 0, told.single().fromStart)
        }
    }

    @Test
    fun `跳转后同一处的指纹还在同一格`() {
        val samples = episode(1, openingAt = 20.0)
        val whole = listener().apply { play(samples) }
        val parts = listener().apply {
            play(samples, fromSeconds = 60.123, toSeconds = 90.0)
            play(samples, fromSeconds = 10.0, toSeconds = 40.0)
        }
        for (second in listOf(15, 30, 65, 85)) {
            val frame = second * SoundPrint.FRAMES_PER_SECOND
            assertTrue(SoundComparison.difference(whole.opening[frame], parts.opening[frame]) <= 2)
        }
        assertEquals(SoundPrint.UNKNOWN, parts.opening[50 * SoundPrint.FRAMES_PER_SECOND])
    }

    @Test
    fun `开头先送一段静音时，片子里的位置不变`() {
        val samples = episode(1, openingAt = 20.0)
        val whole = listener().apply { play(samples, toSeconds = 40.0) }
        val late = listener().apply { play(samples, fromSeconds = -1.5, toSeconds = 40.0) }
        for (second in listOf(5, 15, 30)) {
            val frame = second * SoundPrint.FRAMES_PER_SECOND
            assertTrue(SoundComparison.difference(whole.opening[frame], late.opening[frame]) <= 2)
        }
    }

    @Test
    fun `只记前半段和结尾，停了就不记`() {
        val long = EpisodeSound(60 * 60_000L, heard::add)
        assertEquals(EpisodeSound.OPENING_MINUTES * 60 * SoundPrint.FRAMES_PER_SECOND, long.opening.size)
        assertEquals(EpisodeSound.ENDING_MINUTES * 60 * SoundPrint.FRAMES_PER_SECOND, long.ending.size)
        assertTrue(long.wants(0))
        assertFalse(long.wants(30 * 60 * SoundPrint.FRAMES_PER_SECOND))
        assertTrue(long.wants(55 * 60 * SoundPrint.FRAMES_PER_SECOND))
        long.stop()
        assertFalse(long.wants(0))
    }

    @Test
    fun `44100 赫兹的也能和 48000 赫兹的比`() {
        fun prints(rate: Int): IntArray {
            val sound = listener()
            val printer = SoundPrinter().apply {
                listener = sound
                configure(rate, 1)
                moveTo(0)
            }
            // 同一段音乐按两种采样率算出来
            val samples = music(5, 60.0, rate)
            printer.add(ShortArray(samples.size) { samples[it].toInt().toShort() }, samples.size)
            return sound.opening
        }
        val one = prints(48_000)
        val other = prints(44_100)
        val seconds = 5 * SoundPrint.FRAMES_PER_SECOND until 55 * SoundPrint.FRAMES_PER_SECOND
        val average = seconds.map { SoundComparison.difference(one[it], other[it]) }.average()
        assertTrue("平均差 $average 位", abs(average) < 6)
    }

    private companion object {

        /** 指纹只看 2000 赫兹以下的，用低的采样率算得快。 */
        const val RATE = 12_000
        const val MINUTES = 4
        const val OPENING_SECONDS = 40.0
        val OPENING = SoundRecognitionTest().music(77, OPENING_SECONDS)
    }
}
