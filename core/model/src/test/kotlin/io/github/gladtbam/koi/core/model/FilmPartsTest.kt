package io.github.gladtbam.koi.core.model

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FilmPartsTest {

    private val t0 = Instant.parse("2026-12-25T10:00:00Z")
    private val film =
        MediaItem(
            id = "cd1",
            type = MediaType.MOVIE,
            name = "大决战",
            runTimeMillis = 100_000,
            resumePositionMillis = 89_000,
            progress = 0.89f,
        )

    private fun parts(filmPlayed: Instant? = t0, vararg others: FilmPart) =
        FilmParts(detail(film, lastPlayed = filmPlayed), others.toList())

    private fun part(id: String, position: Long? = null, played: Instant? = null) =
        FilmPart(id, 200_000, position, played)

    private val three = parts(t0, part("cd2"), part("cd3"))

    @Test
    fun `一段接一段，都用整部片的片名，从头放`() {
        val second = checkNotNull(three.next("cd1"))
        assertEquals("cd2" to "大决战", second.id to second.name)
        assertEquals(PartNumber("cd1", 2, 3), second.part)
        assertEquals("cd3", three.next("cd2")?.id)
        assertNull(three.next("cd3"))
        assertNull(three.next("别的"))
        val first = checkNotNull(three.previous("cd2"))
        assertEquals("cd1", first.id)
        assertNull(first.resumePositionMillis)
        assertNull(three.previous("cd1"))
        assertNull(three.previous("别的"))
        assertTrue("cd3" in three)
        assertFalse("别的" in three)
    }

    @Test
    fun `放过九成算看完，不知道片长时不算`() {
        assertTrue(isWatchedThrough(90_000, 100_000))
        assertFalse(isWatchedThrough(89_999, 100_000))
        assertFalse(isWatchedThrough(90_000, null))
        assertFalse(isWatchedThrough(0, 0))
    }

    @Test
    fun `从中间的段放起时才要告诉别的设备后面还有哪几段`() {
        assertEquals(emptyList<String>(), three.restAfter("cd1"))
        assertEquals(listOf("cd3"), three.restAfter("cd2"))
        assertEquals(emptyList<String>(), three.restAfter("cd3"))
        assertEquals(emptyList<String>(), three.restAfter("别的"))
    }

    @Test
    fun `详情换上片名和第几段，时长还是这一段自己的`() {
        val shown =
            three.present(
                detail(MediaItem(id = "cd2", type = MediaType.VIDEO, name = "大决战-cd2", runTimeMillis = 201_000)),
            )
        assertEquals("大决战", shown.item.name)
        assertEquals(MediaType.MOVIE, shown.item.type)
        assertEquals(201_000L, shown.item.runTimeMillis)
        assertEquals(PartNumber("cd1", 2, 3), shown.item.part)
    }

    @Test
    fun `继续看时从最近放过的那一段接着放`() {
        val request = PlaybackRequest("cd1", mediaSourceId = "v1", startPositionMillis = 89_000, audioStreamIndex = 3)
        val inSecond = parts(t0, part("cd2", 50_000, t0.plusSeconds(60)), part("cd3", 9_000, t0.minusSeconds(60)))
        assertEquals(PlaybackRequest("cd2", startPositionMillis = 50_000), inSecond.resume(request))
        // 第二段刚开头就退出，服务器不记位置，也从第二段开始
        assertEquals("cd2", parts(t0, part("cd2", null, t0.plusSeconds(60))).resume(request).itemId)
        // 后来又回去看第一段
        assertEquals(request, parts(t0.plusSeconds(90), part("cd2", 50_000, t0.plusSeconds(60))).resume(request))
        assertEquals(request, three.resume(request))
        // 从头放，或者指定了准确的位置
        assertEquals(0L, inSecond.resume(request.copy(startPositionMillis = 0)).startPositionMillis)
        assertEquals("cd1", inSecond.resume(request.copy(startPositionMillis = 0)).itemId)
        assertEquals("cd1", inSecond.resume(request.copy(exactPosition = true)).itemId)
    }

    @Test
    fun `后面还有别的段时不让服务器当成看完了`() {
        assertEquals(50_000L, three.reportedPosition("cd1", 50_000, null))
        assertEquals(89_000L, three.reportedPosition("cd1", 100_000, null))
        assertEquals(178_000L, three.reportedPosition("cd2", 199_000, null))
        assertEquals(200_000L, three.reportedPosition("cd3", 200_000, null))
    }

    @Test
    fun `最后一段看完时整部片才算看完`() {
        fun report(id: String, position: Long) = PlaybackReport(id, "source-$id", "play", position, true, 1, 2)
        assertNull(three.completion(report("cd2", 200_000), null))
        assertNull(three.completion(report("cd3", 170_000), null))
        val done = checkNotNull(three.completion(report("cd3", 185_000), null))
        assertEquals(Triple("cd1", "v1", 100_000L), Triple(done.itemId, done.mediaSourceId, done.positionMillis))
    }

    private fun detail(item: MediaItem, lastPlayed: Instant? = null) = ItemDetail(
        item = item,
        originalTitle = null,
        overview = null,
        genres = emptyList(),
        officialRating = null,
        communityRating = null,
        endYear = null,
        continuing = false,
        backdrop = null,
        versions = listOf(MediaVersion("v1", "", null, null, null, null, emptyList(), emptyList(), null, null)),
        lastPlayed = lastPlayed,
    )
}
