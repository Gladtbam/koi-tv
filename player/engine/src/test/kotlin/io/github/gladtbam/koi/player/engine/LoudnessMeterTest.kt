package io.github.gladtbam.koi.player.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 用 EBU Tech 3341 给测响度的程序准备的几个信号，允许差 0.1 LU。 */
class LoudnessMeterTest {

    @Test
    fun `左右两个声道各 -23 分贝的正弦波是 -23 LUFS`() {
        assertEquals(-23f, measure(tone(20f, listOf(-23f, -23f)))!!, 0.1f)
        assertEquals(-33f, measure(tone(20f, listOf(-33f, -33f)))!!, 0.1f)
    }

    @Test
    fun `采样率不同，结果一样`() {
        for (rate in listOf(32_000, 44_100, 96_000)) {
            assertEquals("$rate", -23f, measure(tone(20f, listOf(-23f, -23f), rate), rate = rate)!!, 0.1f)
        }
    }

    @Test
    fun `安静的部分不算进平均`() {
        val quiet = tone(10f, listOf(-36f, -36f))
        val normal = tone(60f, listOf(-23f, -23f))
        assertEquals(-23f, measure(quiet + normal + quiet)!!, 0.1f)
        // 很轻的环境声怎么长都不影响
        val ambience = tone(60f, listOf(-60f, -60f))
        assertEquals(-23f, measure(ambience + normal + ambience)!!, 0.1f)
    }

    @Test
    fun `响的和轻的按能量平均`() {
        val low = tone(20f, listOf(-26f, -26f))
        val high = tone(20.1f, listOf(-20f, -20f))
        assertEquals(-23f, measure(low + high + low)!!, 0.1f)
    }

    @Test
    fun `环绕声道算得更响，低音声道不算`() {
        // Android 的顺序：左前、右前、中置、低音、左后、右后
        assertEquals(-23f, measure(tone(20f, listOf(-28f, -28f, -24f, 0f, -30f, -30f)), channels = 6)!!, 0.1f)
        assertEquals(-23f, measure(tone(20f, listOf(-28f, -28f, -24f, -30f, -30f)), channels = 5)!!, 0.1f)
    }

    @Test
    fun `单声道和左右声道一样的立体声一样响`() {
        assertEquals(-23f, measure(tone(20f, listOf(-23f)), channels = 1)!!, 0.1f)
    }

    @Test
    fun `没有声音、太轻、太短时量不出来`() {
        assertNull(measure(ShortArray(SAMPLE_RATE * 4)))
        assertNull(measure(tone(20f, listOf(-60f, -60f))))
        assertNull(measure(tone(0.3f, listOf(-20f, -20f))))
    }

    @Test
    fun `量过多久按够响的部分算，清掉后从头量`() {
        val meter = LoudnessMeter().apply { configure(SAMPLE_RATE, 2) }
        meter.feed(tone(30f, listOf(-20f, -20f)) + tone(30f, listOf(-60f, -60f)))
        assertEquals(30f, meter.seconds, 0.5f)
        meter.clear()
        assertEquals(0f, meter.seconds)
        assertNull(meter.loudness)
        meter.feed(tone(10f, listOf(-30f, -30f)))
        assertEquals(-30f, meter.loudness!!, 0.1f)
    }

    private fun measure(samples: ShortArray, channels: Int = 2, rate: Int = SAMPLE_RATE): Float? =
        LoudnessMeter().apply { configure(rate, channels) }.also { it.feed(samples, channels) }.loudness

    private fun LoudnessMeter.feed(samples: ShortArray, channels: Int = 2) =
        samples.inChunks(channels) { measure(it, it.size) }
}
