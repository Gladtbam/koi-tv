package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.model.Chapter
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaSegment
import io.github.gladtbam.koi.core.model.SegmentType
import io.github.gladtbam.koi.core.model.SkipMode
import io.github.gladtbam.koi.core.model.SkipPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SkipSegmentsTest {

    private fun chapters(vararg pairs: Pair<String, Long>) = pairs.map { Chapter(it.second * 1000, it.first) }

    @Test
    fun `按章节名认出片头片尾和预告`() {
        // 魔王勇者第 1 集这样的章节
        val segments = SkipSegments.fromChapters(
            chapters(
                "Prologue" to 0,
                "Opening" to 120,
                "Part A" to 210,
                "Part B" to 700,
                "Ending" to 1300,
                "Next Episode Preview" to 1390,
            ),
            durationMillis = 1_422_000,
        )
        assertEquals(
            listOf(
                MediaSegment(SegmentType.INTRO, 120_000, 210_000),
                MediaSegment(SegmentType.OUTRO, 1_300_000, 1_390_000),
                MediaSegment(SegmentType.PREVIEW, 1_390_000, 1_422_000),
            ),
            segments,
        )
    }

    @Test
    fun `日文名、缩写和编号都认`() {
        assertEquals(SegmentType.INTRO, SkipSegments.typeOf("オープニング"))
        assertEquals(SegmentType.INTRO, SkipSegments.typeOf("OP"))
        assertEquals(SegmentType.INTRO, SkipSegments.typeOf("OP2"))
        assertEquals(SegmentType.INTRO, SkipSegments.typeOf(" Opening 1 "))
        assertEquals(SegmentType.OUTRO, SkipSegments.typeOf("エンディング"))
        assertEquals(SegmentType.OUTRO, SkipSegments.typeOf("ED"))
        assertEquals(SegmentType.OUTRO, SkipSegments.typeOf("Closing"))
        assertEquals(SegmentType.OUTRO, SkipSegments.typeOf("Credits"))
        assertEquals(SegmentType.PREVIEW, SkipSegments.typeOf("次回予告"))
        assertEquals(SegmentType.PREVIEW, SkipSegments.typeOf("TRAILER"))
        assertEquals(SegmentType.RECAP, SkipSegments.typeOf("Recap"))
    }

    @Test
    fun `正片开头和普通章节不算`() {
        listOf(
            "Intro", "Introduction", "アバン", "Avant", "Prologue", "Part A", "Aパート", "Chapter 01", "Episode",
            "OPENING SCENE",
        )
            .forEach { assertNull(it, SkipSegments.typeOf(it)) }
    }

    @Test
    fun `时长不合常理的不当真`() {
        val segments = SkipSegments.fromChapters(
            // 标成 OP 却有 10 分钟；ED 只有 3 秒
            chapters("OP" to 0, "Part A" to 600, "ED" to 1300, "End" to 1303),
            durationMillis = 1_420_000,
        )
        assertTrue(segments.isEmpty())
    }

    @Test
    fun `不知道片长时最后一章不算`() {
        val segments = SkipSegments.fromChapters(chapters("Part A" to 0, "ED" to 1300), durationMillis = null)
        assertTrue(segments.isEmpty())
    }

    @Test
    fun `服务器有片段时不看章节`() {
        val server = listOf(MediaSegment(SegmentType.INTRO, 5_000, 95_000))
        val resolved = SkipSegments.resolve(server, chapters("OP" to 120, "Part A" to 210), durationMillis = 1_400_000)
        assertEquals(server, resolved)
        val fallback =
            SkipSegments.resolve(emptyList(), chapters("OP" to 120, "Part A" to 210), durationMillis = 1_400_000)
        assertEquals(listOf(MediaSegment(SegmentType.INTRO, 120_000, 210_000)), fallback)
    }

    @Test
    fun `快结束时不再提示跳过`() {
        val segments = listOf(MediaSegment(SegmentType.INTRO, 120_000, 210_000))
        assertNull(SkipSegments.active(segments, 119_999))
        assertEquals(segments[0], SkipSegments.active(segments, 120_000))
        assertEquals(segments[0], SkipSegments.active(segments, 208_999))
        assertNull(SkipSegments.active(segments, 209_000))
    }

    @Test
    fun `章节查找和上一章下一章`() {
        val list = chapters("A" to 0, "B" to 100, "C" to 200)
        assertEquals("B", Chapters.at(list, 150_000)?.name)
        assertEquals("C", Chapters.next(list, 150_000)?.name)
        assertNull(Chapters.next(list, 250_000))
        // 进入本章超过 3 秒回到本章开头，否则去上一章
        assertEquals("B", Chapters.previous(list, 150_000)?.name)
        assertEquals("A", Chapters.previous(list, 102_000)?.name)
        assertEquals("A", Chapters.previous(list, 1_000)?.name)
    }

    @Test
    fun `只有编号的章节名不显示`() {
        assertTrue(Chapters.isGeneric("Chapter 01"))
        assertTrue(Chapters.isGeneric("章节 3"))
        assertTrue(Chapters.isGeneric("Scene 12"))
        assertFalse(Chapters.isGeneric("Opening"))
        assertFalse(Chapters.isGeneric("01. fermata~Akkord:fortissimo~"))
    }

    @Test
    fun `正常播到开头才自动跳过，跳进来的、从中间续播的不算`() {
        val opening = MediaSegment(SegmentType.INTRO, 60_000, 150_000)
        assertTrue(SkipSegments.reachedByPlaying(opening, previousMillis = 59_900, positionMillis = 60_150))
        // 两倍速、界面卡了一下
        assertTrue(SkipSegments.reachedByPlaying(opening, previousMillis = 59_000, positionMillis = 60_500))
        // 按“下一章”跳到了片头，或者撤销后回到片头里
        assertFalse(SkipSegments.reachedByPlaying(opening, previousMillis = 20_000, positionMillis = 60_000))
        assertFalse(SkipSegments.reachedByPlaying(opening, previousMillis = 60_000, positionMillis = 60_250))
        assertFalse(SkipSegments.reachedByPlaying(opening, previousMillis = 150_200, positionMillis = 60_100))
        assertFalse(SkipSegments.reachedByPlaying(opening, previousMillis = 70_000, positionMillis = 70_250))
        assertFalse(SkipSegments.reachedByPlaying(opening, previousMillis = null, positionMillis = 60_100))

        // 一开始就是片头；服务器的片段晚一点才读到
        val first = MediaSegment(SegmentType.INTRO, 0, 90_000)
        assertTrue(SkipSegments.reachedByPlaying(first, previousMillis = null, positionMillis = 0))
        assertTrue(SkipSegments.reachedByPlaying(first, previousMillis = null, positionMillis = 1_800))
        assertFalse(SkipSegments.reachedByPlaying(first, previousMillis = null, positionMillis = 40_000))
    }

    @Test
    fun `片尾后面紧接着也要自动跳过的预告时一起跳`() {
        val ending = MediaSegment(SegmentType.OUTRO, 1_300_000, 1_390_000)
        val preview = MediaSegment(SegmentType.PREVIEW, 1_390_500, 1_420_000)
        val all = listOf(MediaSegment(SegmentType.INTRO, 0, 90_000), ending, preview)
        val both = SkipPreferences(outro = SkipMode.AUTO, preview = SkipMode.AUTO)
        assertEquals(ending.copy(endMillis = 1_420_000), SkipSegments.withFollowing(ending, all, both))
        assertEquals(ending, SkipSegments.withFollowing(ending, all, SkipPreferences(outro = SkipMode.AUTO)))
        // 隔着正片的不算连着
        val apart = listOf(ending, preview.copy(startMillis = 1_400_000))
        assertEquals(ending, SkipSegments.withFollowing(ending, apart, both))
    }

    @Test
    fun `回顾和预告用同一个选择，广告总是问`() {
        val preferences = SkipPreferences(intro = SkipMode.AUTO, outro = SkipMode.NEVER, preview = SkipMode.AUTO)
        assertEquals(SkipMode.AUTO, preferences.modeOf(SegmentType.RECAP))
        assertEquals(SkipMode.NEVER, preferences.modeOf(SegmentType.OUTRO))
        assertEquals(SkipMode.ASK, preferences.modeOf(SegmentType.COMMERCIAL))
    }

    @Test
    fun `标到片尾的片头不提示跳过，片尾照常`() {
        val runTime = 1_400_000L
        val server = listOf(
            MediaSegment(SegmentType.INTRO, 100_000, 1_395_000),
            MediaSegment(SegmentType.RECAP, 0, runTime),
            MediaSegment(SegmentType.OUTRO, 1_300_000, runTime),
        )
        assertEquals(listOf(SegmentType.OUTRO), SkipSegments.resolve(server, emptyList(), runTime).map { it.type })
        assertEquals(3, SkipSegments.resolve(server, emptyList(), durationMillis = null).size)
    }

    @Test
    fun `打开后每季第一集的片头只提示，其余照设置`() {
        val on = SkipPreferences(intro = SkipMode.AUTO, outro = SkipMode.AUTO, askInFirstEpisode = true)
        fun mode(
            preferences: SkipPreferences,
            item: MediaItem,
            season: List<MediaItem> = emptyList(),
            known: Boolean = season.isNotEmpty(),
        ) = PlayerUiState.Ready(
            item = item,
            skipSettings = preferences,
            seasonEpisodes = season,
            seasonKnown = known,
        ).skipPreferences.intro
        fun episode(id: String, season: Int, number: Int) =
            episode(id).copy(seasonNumber = season, episodeNumber = number)

        val first = episode("a", 2, 1)
        assertEquals(SkipMode.ASK, mode(on, first))
        assertEquals(SkipMode.AUTO, mode(on.copy(askInFirstEpisode = false), first))
        assertEquals(SkipMode.NEVER, mode(on.copy(intro = SkipMode.NEVER), first))
        assertEquals(SkipMode.AUTO, on.forEpisode(isFirst = true).outro)
        assertEquals(SkipMode.AUTO, mode(on, episode("b", 2, 2)))
        // 特别篇和电影不算
        assertEquals(SkipMode.AUTO, mode(on, episode("s", 0, 1)))
        assertEquals(SkipMode.AUTO, mode(on, movie("m")))

        // 第二季从第 13 集开始排，前面还插着一个特别篇
        val season = listOf(episode("s", 0, 3), episode("c", 2, 13), episode("d", 2, 14))
        assertEquals(SkipMode.ASK, mode(on, season[1], season))
        assertEquals(SkipMode.AUTO, mode(on, season[2], season))
        // 本季剧集还没读时不知道是不是第一集，先只提示；没读到、服务器没说是哪一季的照设置
        assertEquals(SkipMode.ASK, mode(on, season[2].copy(seasonId = "s2")))
        assertEquals(SkipMode.AUTO, mode(on, season[2].copy(seasonId = "s2"), known = true))
        assertEquals(SkipMode.AUTO, mode(on, season[2]))
    }
}
