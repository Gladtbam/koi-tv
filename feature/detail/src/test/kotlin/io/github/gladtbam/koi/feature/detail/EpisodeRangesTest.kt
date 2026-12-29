package io.github.gladtbam.koi.feature.detail

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.MissingEpisode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeRangesTest {

    private fun episodes(numbers: Iterable<Int?>, season: Int = 1) = numbers.mapIndexed { index, number ->
        EpisodeEntry(
            MediaItem(
                id = "$season-$index",
                name = "第 $number 集",
                type = MediaType.EPISODE,
                seasonNumber = season,
                episodeNumber = number,
            ),
        )
    }

    private fun missing(numbers: Iterable<Int?>) =
        episodes(numbers).map { it.copy(missing = MissingEpisode(it.item, seasonName = null, airDate = null)) }

    private fun labels(ranges: EpisodeRanges) = ranges.ranges.map { "${it.first}-${it.last}@${it.firstIndex}" }

    @Test
    fun `30 集以内不分段，多的按 30 集一段`() {
        assertTrue(EpisodeRanges(episodes(1..30)).ranges.isEmpty())
        assertTrue(EpisodeRanges(emptyList()).ranges.isEmpty())

        val ranges = EpisodeRanges(episodes(1..70))
        assertEquals(listOf("1-30@0", "31-60@30", "61-70@60"), labels(ranges))
        assertEquals(1, ranges.first)
        assertEquals(70, ranges.last)
        assertEquals(2, ranges.maxDigits)
    }

    @Test
    fun `集数特别多时每段加长，段数不会太多`() {
        assertEquals(10, EpisodeRanges(episodes(1..300)).ranges.size)
        assertEquals("1-50@0", labels(EpisodeRanges(episodes(1..301))).first())
        assertEquals(listOf("1-100@0", "101-200@100"), labels(EpisodeRanges(episodes(1..1100))).take(2))
    }

    @Test
    fun `从几百集开始的季用服务器给的集号，每段从整数开始`() {
        val ranges = EpisodeRanges(episodes(892..1085))
        assertEquals(listOf("892-900@0", "901-930@9"), labels(ranges).take(2))
        assertEquals("1081-1085@189", labels(ranges).last())
        assertEquals(4, ranges.maxDigits)
        assertEquals(108, ranges.indexOf(1000))
        assertNull(ranges.indexOf(1))
    }

    @Test
    fun `中间缺集时按集号找，不会错位`() {
        val ranges = EpisodeRanges(episodes((1..40) + (71..90)))
        assertEquals(listOf("1-30@0", "31-40@30", "71-90@40"), labels(ranges))
        assertEquals(40, ranges.indexOf(71))
        assertNull(ranges.indexOf(50))
    }

    @Test
    fun `夹在中间的特别篇不算集数`() {
        val ranges = EpisodeRanges(episodes(1..30) + episodes(listOf(5), season = 0) + episodes(31..40))
        assertEquals(listOf("1-30@0", "31-40@31"), labels(ranges))
        assertEquals(4, ranges.indexOf(5))
        // 特别篇跟着前面那一段
        assertEquals(1, ranges.rangeAt(30)?.first)
        assertEquals(31, ranges.rangeAt(31)?.first)
    }

    @Test
    fun `集号不全或顺序乱时按排第几算`() {
        val ranges = EpisodeRanges(episodes((1..35).toList<Int?>() + null))
        assertEquals(listOf("1-30@0", "31-36@30"), labels(ranges))
        assertEquals(listOf("1-30@0", "31-40@30"), labels(EpisodeRanges(episodes((1..40).reversed()))))
        assertEquals(35, ranges.indexOf(36))
    }

    @Test
    fun `缺失的集不算在段里，按集号跳得到`() {
        val ranges = EpisodeRanges(episodes(1..20) + missing(21..25) + episodes(26..40) + missing(41..120))
        assertEquals(listOf("1-30@0", "31-40@30"), labels(ranges))
        assertEquals(20, ranges.indexOf(21))
        assertEquals(119, ranges.indexOf(120))
        assertNull(ranges.indexOf(121))
        // 要能输入三位的集号
        assertEquals(3, ranges.maxDigits)
    }

    @Test
    fun `只有缺失的集多时不分段`() {
        assertTrue(EpisodeRanges(episodes(1..12) + missing(13..60)).ranges.isEmpty())
    }

    @Test
    fun `按排第几算时跳不到缺失的集`() {
        val ranges = EpisodeRanges(episodes((1..35).toList<Int?>() + null) + missing(listOf(50)))
        assertEquals(listOf("1-30@0", "31-36@30"), labels(ranges))
        assertNull(ranges.indexOf(50))
    }

    @Test
    fun `两集合成一个文件时，后一集也跳得到，段也算到它`() {
        val entries = episodes((1..30) + (32..60)).map { entry ->
            if (entry.item.episodeNumber == 30) entry.copy(item = entry.item.copy(lastEpisodeNumber = 31)) else entry
        }
        val ranges = EpisodeRanges(entries)
        assertEquals(29, ranges.indexOf(30))
        assertEquals(29, ranges.indexOf(31))
        assertEquals(30, ranges.indexOf(32))
        assertEquals(listOf("1-31@0", "32-60@30"), labels(ranges))
    }
}
