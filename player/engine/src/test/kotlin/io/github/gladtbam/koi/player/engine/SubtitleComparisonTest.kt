package io.github.gladtbam.koi.player.engine

import io.github.gladtbam.koi.core.model.SubtitleTiming
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SubtitleComparisonTest {
    private val random = Random(7)
    private val lines = generateSequence(4_000L) { it + random.nextLong(1_200, 7_000) }.takeWhile { it < 1_400_000 }.toList().toLongArray()
    private val early = lines.map { it - 1_500 }.toLongArray()
    private val reads = mutableListOf<String>()
    private val tracks = mutableMapOf<String, LongArray?>("1:external" to early, "0:3" to lines)
    private val comparison = SubtitleComparison { id ->
        reads += id
        tracks[id]
    }

    @Test
    fun `按片子里的字幕算出外挂的差多少，外挂的读完后不再取`() {
        repeat(4) { assertEquals(SubtitleTiming(1_500), comparison.fit("1:external", listOf("0:3"), fromMillis = 0)) }
        assertEquals("读两次一样多就是读完了", 2, reads.count { it == "1:external" })
        assertEquals(4, reads.count { it == "0:3" })
    }

    @Test
    fun `外挂的还在读时接着取，换了一条从头来`() {
        tracks["1:external"] = null
        assertNull(comparison.fit("1:external", listOf("0:3"), 0))
        tracks["1:external"] = early.copyOf(60)
        comparison.fit("1:external", listOf("0:3"), 0)
        tracks["1:external"] = early
        assertEquals(SubtitleTiming(1_500), comparison.fit("1:external", listOf("0:3"), 0))
        tracks["2:other"] = lines
        assertEquals(SubtitleTiming(), comparison.fit("2:other", listOf("0:3"), 0))
    }

    @Test
    fun `只看最近的一段：片子中间剪掉一段后，按后面的算`() {
        val cut = 700_000L
        tracks["0:3"] = lines.map { if (it < cut) it else it - 6_000 }.toLongArray()
        assertEquals(SubtitleTiming(-4_500), comparison.fit("1:external", listOf("0:3"), fromMillis = cut + 10_000))
    }

    @Test
    fun `第一条内封字幕只有几句招牌时看下一条`() {
        tracks["0:3"] = longArrayOf(10_000, 200_000)
        tracks["0:4"] = lines
        assertEquals(SubtitleTiming(1_500), comparison.fit("1:external", listOf("0:3", "0:4"), 0))
        assertNull(comparison.fit("1:external", listOf("0:3", "0:5"), 0))
    }
}
