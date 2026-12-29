package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.Chapter
import io.github.gladtbam.koi.core.model.ItemImage
import io.github.gladtbam.koi.core.model.SegmentType
import java.time.LocalDateTime
import org.jellyfin.sdk.model.api.ChapterInfo
import org.jellyfin.sdk.model.api.MediaSegmentType
import org.jellyfin.sdk.model.api.TrickplayInfoDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JellyfinChapterMappersTest {

    private fun chapter(seconds: Long, name: String?, imageTag: String? = null) = ChapterInfo(
        startPositionTicks = seconds * 10_000_000,
        name = name,
        imagePath = null,
        imageDateModified = LocalDateTime.MIN,
        imageTag = imageTag,
    )

    private fun trickplay(width: Int) = TrickplayInfoDto(
        width = width,
        height = width * 9 / 16,
        tileWidth = 10,
        tileHeight = 10,
        thumbnailCount = 143,
        interval = 10_000,
        bandwidth = 1000,
    )

    @Test
    fun `章节按时间排好，空名字当作没有名字`() {
        val chapters = listOf(chapter(120, "OP"), chapter(0, " "), chapter(210, "Part A")).toChapters()
        assertEquals(listOf(Chapter(0, null), Chapter(120_000, "OP"), Chapter(210_000, "Part A")), chapters)
    }

    @Test
    fun `章节图片按服务器列表里的序号取`() {
        // 服务器给的顺序和时间顺序不一样时，图片序号仍是服务器列表里的序号；没截图的章节没有图片
        val chapters =
            listOf(chapter(120, "OP", imageTag = "t0"), chapter(0, "Prologue", imageTag = "t1"), chapter(210, "Part A"))
                .toChapters { index, tag -> ItemImage(url = "chapter/$index?tag=$tag", blurHash = null) }
        assertEquals(listOf("chapter/1?tag=t1", "chapter/0?tag=t0", null), chapters.map { it.image?.url })
    }

    @Test
    fun `只有一个章节时等于没有章节`() {
        assertTrue(listOf(chapter(0, "Chapter 01")).toChapters().isEmpty())
    }

    @Test
    fun `缩略图按版本 ID 找，连字符有没有都行`() {
        val versionId = "a032087bb75504776e91eaade3a9671a"
        val map = mapOf(
            "a032087b-b755-0477-6e91-eaade3a9671a" to mapOf("320" to trickplay(320), "640" to trickplay(640)),
            "00000000-0000-0000-0000-000000000001" to mapOf("320" to trickplay(320)),
        )
        val result = trickplayFor(versionId, map)
        assertEquals(listOf(320, 640), result.map { it.width })
        assertEquals(10_000, result.first().intervalMillis)
    }

    @Test
    fun `只有一个版本的缩略图时直接用`() {
        val result = trickplayFor("other", mapOf("x" to mapOf("320" to trickplay(320))))
        assertEquals(listOf(320), result.map { it.width })
    }

    @Test
    fun `没有缩略图或者数据不对时为空`() {
        assertTrue(trickplayFor("v", null).isEmpty())
        assertTrue(trickplayFor("v", mapOf("a" to null)).isEmpty())
        assertTrue(trickplayFor("v", mapOf("v" to mapOf("320" to trickplay(320).copy(thumbnailCount = 0)))).isEmpty())
    }

    @Test
    fun `片段类型`() {
        assertEquals(SegmentType.INTRO, MediaSegmentType.INTRO.toSegmentType())
        assertEquals(SegmentType.OUTRO, MediaSegmentType.OUTRO.toSegmentType())
        assertEquals(SegmentType.PREVIEW, MediaSegmentType.PREVIEW.toSegmentType())
        assertEquals(SegmentType.RECAP, MediaSegmentType.RECAP.toSegmentType())
        assertEquals(SegmentType.COMMERCIAL, MediaSegmentType.COMMERCIAL.toSegmentType())
        assertNull(MediaSegmentType.UNKNOWN.toSegmentType())
    }
}
