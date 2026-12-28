package io.github.gladtbam.koi.core.model

import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleAlignerTest {
    private val random = Random(29)

    /** 一集 24 分钟的对白，每句隔 1 到 8 秒，中间有几段没人说话。 */
    private val episode = lines(untilMillis = 24 * 60_000)

    @Test
    fun `整体偏早或偏晚时算出差多少`() {
        for (shift in listOf(-42_300L, -2_300L, 700L, 15_000L)) {
            // 字幕文件里的时间比片子早 shift
            val subtitle = translated(episode).map { it - shift }.toLongArray()
            val timing = checkNotNull(SubtitleAligner.fit(subtitle, episode.between(3, 8))) { "差 $shift 毫秒时没算出来" }
            assertEquals(0, timing.driftPpm)
            assertTrue("差 $shift 毫秒，算成了 ${timing.delayMillis}", abs(timing.delayMillis - shift) <= 100)
        }
    }

    @Test
    fun `本来就对得上时差值是零`() {
        assertEquals(SubtitleTiming(), SubtitleAligner.fit(translated(episode), episode.between(0, 5)))
    }

    @Test
    fun `按25帧做的字幕配23点976帧的片子时算出快慢`() {
        // 25 帧的片源放得快，同一句在字幕里更早
        val subtitle = translated(episode).map { it * 24_000 / 1_001 / 25 - 1_200 }.toLongArray()
        val timing = checkNotNull(SubtitleAligner.fit(subtitle, episode.between(4, 12)))
        for (minute in listOf(0, 10, 23)) {
            val video = minute * 60_000L
            val wanted = video - (video * 24_000 / 1_001 / 25 - 1_200)
            assertTrue("第 $minute 分钟差 ${timing.delayUsAt(video * 1_000) / 1_000 - wanted} 毫秒", abs(timing.delayUsAt(video * 1_000) / 1_000 - wanted) <= 300)
        }
    }

    @Test
    fun `不是同一集的字幕算不出来`() {
        repeat(200) {
            assertNull(SubtitleAligner.fit(lines(untilMillis = 24 * 60_000), episode.between(2, 10)))
        }
    }

    @Test
    fun `句子太少时不猜`() {
        assertNull(SubtitleAligner.fit(translated(episode), episode.take(SubtitleAligner.MIN_LINES - 1).toLongArray()))
        assertNull(SubtitleAligner.fit(LongArray(0), episode))
    }

    @Test
    fun `每隔一样的时间出现一句时有好几种对法，不猜`() {
        val regular = LongArray(300) { it * 3_000L }
        assertNull(SubtitleAligner.fit(regular, regular.between(2, 8)))
    }

    @Test
    fun `参照里有一段歌词、外挂的没有时照样算得出来`() {
        val song = LongArray(20) { 90_000L + it * 4_100 }
        val reference = (episode.filter { it !in 85_000..175_000 } + song.toList()).sorted().toLongArray()
        val subtitle = translated(episode.filter { it !in 85_000..175_000 }.toLongArray()).map { it - 3_000 }.toLongArray()
        val timing = checkNotNull(SubtitleAligner.fit(subtitle, reference.between(0, 7)))
        assertTrue(abs(timing.delayMillis - 3_000) <= 100)
    }

    private fun lines(untilMillis: Int): LongArray = buildList {
        var at = random.nextLong(5_000)
        while (at < untilMillis) {
            add(at)
            at += if (random.nextInt(20) == 0) random.nextLong(15_000, 40_000) else random.nextLong(1_000, 8_000)
        }
    }.toLongArray()

    /** 另一组人翻译的：打轴差零点几秒，有的句子合并了，有的拆开了。 */
    private fun translated(lines: LongArray): LongArray = buildList {
        for (start in lines) {
            if (random.nextInt(100) < 20) continue
            add(start + random.nextLong(-120, 121))
            if (random.nextInt(100) < 15) add(start + random.nextLong(900, 2_500))
        }
    }.sorted().toLongArray()

    private fun LongArray.between(fromMinute: Int, toMinute: Int): LongArray =
        filter { it in fromMinute * 60_000L..toMinute * 60_000L }.toLongArray()
}
