package io.github.gladtbam.koi.player.engine

import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SeekPoint
import org.junit.Assert.assertEquals
import org.junit.Test

class KeyFramesTest {

    /** 关键帧在这些时刻（微秒）的文件。 */
    private fun keyFrames(vararg timesUs: Long, seekable: Boolean = true) = KeyFrames().apply {
        onSeekMap(
            object : SeekMap {
                override fun isSeekable() = seekable
                override fun getDurationUs() = 3_600_000_000
                override fun getSeekPoints(timeUs: Long): SeekMap.SeekPoints {
                    val first = timesUs.last { it <= timeUs }
                    val next = timesUs.firstOrNull { it > timeUs } ?: first
                    return SeekMap.SeekPoints(SeekPoint(first, 0), SeekPoint(next, 0))
                }
            },
        )
    }

    private val everyTen = keyFrames(*LongArray(360) { it * 10_000_000L })

    @Test
    fun `停在近的那个关键帧上`() {
        assertEquals(20_000, everyTen.near(23_000, fromMillis = 13_000))
        assertEquals(30_000, everyTen.near(27_000, fromMillis = 17_000))
        assertEquals(1_200_000, everyTen.near(1_204_900, fromMillis = 13_000))
        assertEquals(10_000, everyTen.near(8_000, fromMillis = 18_000))
    }

    @Test
    fun `连着快进、快退一直朝一个方向走`() {
        var at = 2_500L
        repeat(20) {
            val next = everyTen.near(at + 10_000, fromMillis = at)
            assert(next - at >= 5_000) { "$at 到 $next" }
            at = next
        }
        repeat(15) {
            val next = everyTen.near(at - 10_000, fromMillis = at)
            assert(at - next >= 5_000) { "$at 到 $next" }
            at = next
        }
    }

    @Test
    fun `离得太远的不要`() {
        // 每次 5 秒时最多差 2.5 秒
        assertEquals(15_000, everyTen.near(15_000, fromMillis = 10_000))
        // 关键帧隔得很远：不会往回跳到开头，也不会多跳十几秒
        val rare = keyFrames(0, 60_000_000, 120_000_000)
        assertEquals(12_000, rare.near(12_000, fromMillis = 2_000))
        assertEquals(85_000, rare.near(85_000, fromMillis = 2_000))
        assertEquals(60_000, rare.near(69_000, fromMillis = 2_000))
        // 快到结尾，后面没有关键帧了
        assertEquals(150_000, rare.near(150_000, fromMillis = 140_000))
    }

    @Test
    fun `不停在最后一秒里，免得一跳就播完`() {
        // 片长一小时
        val last = keyFrames(0, 3_590_000_000, 3_599_500_000)
        assertEquals(3_599_000, last.near(3_599_000, fromMillis = 3_590_000))
        assertEquals(3_590_000, last.near(3_592_000, fromMillis = 3_580_000))
    }

    @Test
    fun `不在整毫秒上的关键帧取到它后面，不会落到前一个`() {
        assertEquals(10_011, keyFrames(0, 10_010_011, 20_020_022).near(9_500, fromMillis = 0))
    }

    @Test
    fun `没有索引、不能跳转时照原样`() {
        assertEquals(23_000, KeyFrames().near(23_000, fromMillis = 13_000))
        assertEquals(23_000, keyFrames(0, seekable = false).near(23_000, fromMillis = 13_000))
    }
}
