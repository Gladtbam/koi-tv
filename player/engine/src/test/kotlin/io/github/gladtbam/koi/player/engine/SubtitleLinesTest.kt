package io.github.gladtbam.koi.player.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SubtitleLinesTest {

    private val lines = SubtitleLines.ofStarts(listOf(20_000L, 10_000L, 13_000L, 200_000L))

    @Test
    fun `重听：刚开始的回到前一句，说了一会儿的回到这句开头`() {
        assertEquals(10_000L, lines.previous(13_800))
        assertEquals(13_000L, lines.previous(15_000))
        // 跳到开头后马上再按，继续往前
        assertEquals(10_000L, lines.previous(12_850 + 300))
        assertNull(lines.previous(10_500))
    }

    @Test
    fun `太远的不跳：中间可能有没读到的`() {
        assertEquals(20_000L, lines.previous(79_000))
        assertNull(lines.previous(90_000))
        assertNull(SubtitleLines.ofStarts(listOf(500_000L)).next(10_000))
    }

    @Test
    fun `下一句：马上要开始的不算`() {
        assertEquals(13_000L, lines.next(10_000))
        assertEquals(20_000L, lines.next(12_850))
        assertNull(lines.next(200_000))
    }

    @Test
    fun `双语字幕的两行当作一句`() {
        val dual = SubtitleLines.ofStarts(listOf(10_000L, 10_000L, 10_120L, 13_000L))
        assertNull(dual.previous(11_600 - 200))
        assertEquals(13_000L, dual.next(9_900))
    }

    @Test
    fun `拆成好多段的同一句只算一次，隔开以后再说一遍算另一句`() {
        fun piece(start: Long, end: Long, text: Long) = longArrayOf(start, end, text)
        val values =
            piece(5_000, 5_040, 1) + piece(5_040, 5_080, 1) + piece(5_500, 8_000, 2) + piece(5_080, 9_000, 1) + piece(
                12_000,
                13_000,
                1,
            )
        val dialogue = SubtitleLines.ofDialogue(values)
        assertEquals(5_000L, dialogue.next(0))
        assertEquals(5_500L, dialogue.next(5_000))
        assertEquals(12_000L, dialogue.next(5_500))
        assertEquals(12_000L, dialogue.previous(14_000))
        assertNull(SubtitleLines.ofDialogue(LongArray(0)).next(0))
    }

    @Test
    fun `记下的时间按格式 ID 分开，合并来源加的序号不影响`() {
        val timeline = CueTimeline()
        timeline.add("3", 1_000_000)
        timeline.add("koi-external-subtitle-5", 2_000_000)
        timeline.add(null, 9_000_000)
        assertEquals(1_000L, timeline.lines("0:3")!!.next(0))
        assertEquals(2_000L, timeline.lines("1:koi-external-subtitle-5")!!.next(0))
        assertNull(timeline.lines("4"))
        assertNull(timeline.lines(null))
    }
}
