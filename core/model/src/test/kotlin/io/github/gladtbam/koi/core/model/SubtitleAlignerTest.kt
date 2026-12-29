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
            assertTrue(
                "第 $minute 分钟差 ${timing.delayUsAt(video * 1_000) / 1_000 - wanted} 毫秒",
                abs(timing.delayUsAt(video * 1_000) / 1_000 - wanted) <= 300,
            )
        }
    }

    @Test
    fun `对白少、本来就对得上的字幕，不会因为碰巧多对上两三句当成越播越偏`() {
        // 模拟出来的一段：按一样的帧率对得上 17 句，按差千分之一的对得上 20 句
        val reference = longArrayOf(
            2554_375, 2559_598, 2565_244, 2596_448, 2625_615, 2637_417, 2640_137, 2656_904, 2659_753, 2684_833,
            2700_490, 2706_843,
            2718_412, 2721_871, 2727_156, 2731_798, 2742_082, 2743_982, 2748_905, 2756_088, 2762_499, 2765_445,
            2768_670, 2771_627,
            2776_411, 2833_654, 2840_087, 2847_334, 2852_495, 2877_366, 2881_758, 2886_695, 2900_715, 2928_448,
            2932_269, 2964_689,
            3000_737, 3012_565, 3023_209, 3028_846, 3038_430, 3043_148,
        )
        val subtitle = longArrayOf(
            2359_354, 2387_466, 2406_856, 2410_372, 2452_453, 2455_980, 2457_391, 2469_325, 2471_462, 2479_043,
            2483_001, 2519_542,
            2554_322, 2556_463, 2559_887, 2565_117, 2625_787, 2637_309, 2640_135, 2641_623, 2656_770, 2659_527,
            2661_051, 2684_846,
            2707_069, 2718_577, 2732_186, 2742_204, 2749_037, 2762_623, 2776_602, 2778_451, 2833_712, 2847_563,
            2877_756, 2882_138,
            2900_828, 2928_438, 2932_017, 2964_504, 2966_068, 3012_379, 3038_726, 3043_446, 3058_740, 3061_211,
            3063_607, 3066_107,
            3075_860, 3076_457, 3125_086, 3162_157, 3165_911, 3168_161, 3200_512, 3206_815, 3214_333, 3215_094,
            3233_305,
        )
        val timing = SubtitleAligner.fit(subtitle, reference) ?: SubtitleTiming()
        assertEquals(0, timing.driftPpm)
        assertTrue("算成了 ${timing.delayMillis}", abs(timing.delayMillis) <= 100)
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
        val subtitle =
            translated(episode.filter { it !in 85_000..175_000 }.toLongArray()).map { it - 3_000 }.toLongArray()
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
