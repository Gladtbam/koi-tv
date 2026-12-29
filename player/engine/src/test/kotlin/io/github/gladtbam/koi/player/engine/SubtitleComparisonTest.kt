package io.github.gladtbam.koi.player.engine

import io.github.gladtbam.koi.core.model.SubtitleTiming
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SubtitleComparisonTest {
    private val random = Random(7)
    private val lines =
        generateSequence(4_000L) { it + random.nextLong(1_200, 7_000) }
            .takeWhile { it < 1_400_000 }
            .toList()
            .toLongArray()
    private val early = lines.map { it - 1_500 }.toLongArray()
    private val reads = mutableListOf<String>()
    private val tracks = mutableMapOf<String, LongArray?>("1:external" to early, "0:3" to lines)
    private val comparison = SubtitleComparison { id ->
        reads += id
        tracks[id]
    }

    @Test
    fun `按片子里的字幕算出外挂的差多少，外挂的读完后不再取`() {
        repeat(4) { assertEquals(SubtitleTiming(1_500), comparison.fit("1:external", listOf("0:3"), 0L..600_000L)) }
        assertEquals("读两次一样多就是读完了", 2, reads.count { it == "1:external" })
        assertEquals(4, reads.count { it == "0:3" })
    }

    @Test
    fun `外挂的还在读时接着取，换了一条从头来`() {
        tracks["1:external"] = null
        assertNull(comparison.fit("1:external", listOf("0:3"), ALL))
        tracks["1:external"] = early.copyOf(60)
        comparison.fit("1:external", listOf("0:3"), ALL)
        tracks["1:external"] = early
        assertEquals(SubtitleTiming(1_500), comparison.fit("1:external", listOf("0:3"), ALL))
        tracks["2:other"] = lines
        assertEquals(SubtitleTiming(), comparison.fit("2:other", listOf("0:3"), ALL))
    }

    @Test
    fun `只看最近的一段：片子中间剪掉一段后，按后面的算`() {
        val cut = 700_000L
        tracks["0:3"] = lines.map { if (it < cut) it else it - 6_000 }.toLongArray()
        assertEquals(SubtitleTiming(-4_500), comparison.fit("1:external", listOf("0:3"), cut + 10_000..Long.MAX_VALUE))
    }

    @Test
    fun `第一条内封字幕只有几句招牌时看下一条`() {
        tracks["0:3"] = longArrayOf(10_000, 200_000)
        tracks["0:4"] = lines
        assertEquals(SubtitleTiming(1_500), comparison.fit("1:external", listOf("0:3", "0:4"), ALL))
        assertNull(comparison.fit("1:external", listOf("0:3", "0:5"), ALL))
    }

    @Test
    fun `边播边读的字幕，两句隔得远时不当作读完了`() {
        tracks["1:external"] = early.filter { it < 300_000 }.toLongArray()
        repeat(3) { comparison.fit("1:external", listOf("0:3"), 0L..600_000L) }
        tracks["1:external"] = early
        val before = reads.count { it == "1:external" }
        assertEquals(SubtitleTiming(1_500), comparison.fit("1:external", listOf("0:3"), 600_000L..1_200_000L))
        assertEquals(before + 1, reads.count { it == "1:external" })
    }

    @Test
    fun `从中间开始播的，往回跳以后重新读前面的`() {
        tracks["1:external"] = early.filter { it > 600_000 }.toLongArray()
        repeat(3) {
            assertEquals(SubtitleTiming(1_500), comparison.fit("1:external", listOf("0:3"), 700_000L..1_200_000L))
        }
        tracks["1:external"] = early
        assertEquals(SubtitleTiming(1_500), comparison.fit("1:external", listOf("0:3"), 0L..500_000L))
    }

    @Test
    fun `往回跳过时后面读过的句子不算`() {
        val cut = 700_000L
        tracks["0:3"] = lines.map { if (it < cut) it else it - 6_000 }.toLongArray()
        assertEquals(SubtitleTiming(1_500), comparison.fit("1:external", listOf("0:3"), 0..cut - 10_000))
    }

    private companion object {
        val ALL = 0..Long.MAX_VALUE
    }
}
