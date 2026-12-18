package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.model.Chapter
import io.github.gladtbam.koi.core.model.MediaSegment
import io.github.gladtbam.koi.core.model.SegmentType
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
            chapters("Prologue" to 0, "Opening" to 120, "Part A" to 210, "Part B" to 700, "Ending" to 1300, "Next Episode Preview" to 1390),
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
        assertEquals(SegmentType.OUTRO, SkipSegments.typeOf("Credits"))
        assertEquals(SegmentType.PREVIEW, SkipSegments.typeOf("次回予告"))
        assertEquals(SegmentType.PREVIEW, SkipSegments.typeOf("TRAILER"))
        assertEquals(SegmentType.RECAP, SkipSegments.typeOf("Recap"))
    }

    @Test
    fun `正片开头和普通章节不算`() {
        listOf("Intro", "Introduction", "アバン", "Avant", "Prologue", "Part A", "Aパート", "Chapter 01", "Episode", "OPENING SCENE")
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
        val fallback = SkipSegments.resolve(emptyList(), chapters("OP" to 120, "Part A" to 210), durationMillis = 1_400_000)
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
}
