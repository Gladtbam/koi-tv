package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.WatchedItem
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class MergeNextUpTest {

    private fun episode(id: String, series: String) =
        MediaItem(id = id, type = MediaType.EPISODE, name = id, seriesId = series)

    private fun movie(id: String) = MediaItem(id = id, type = MediaType.MOVIE, name = id)

    private fun MediaItem.at(hour: Int) =
        WatchedItem(this, Instant.parse("2026-12-25T00:00:00Z").plusSeconds(hour * 3600L))

    private fun merge(
        resume: List<MediaItem>,
        nextUp: List<MediaItem>,
        vararg history: WatchedItem,
        rewatched: Map<String, Instant> = emptyMap(),
    ) = mergeNextUp(resume, nextUp, history.toList(), rewatched).map { it.id }

    @Test
    fun `看了一半的和该看下一集的按最近看的时间排在一起`() {
        val half = episode("a3", "a")
        val film = movie("film")
        val result = merge(
            listOf(half, film),
            listOf(episode("b5", "b"), episode("c2", "c")),
            episode("b4", "b").at(9),
            half.at(8),
            episode("c1", "c").at(5),
            film.at(2),
        )
        assertEquals(listOf("b5", "a3", "c2", "film"), result)
    }

    @Test
    fun `同一部剧看了一半的更新时不列下一集`() {
        val half = episode("a3", "a")
        // Jellyfin 的“接下来”里也有看了一半的那集
        assertEquals(
            listOf("a3"),
            merge(listOf(half), listOf(half, episode("a4", "a")), half.at(8), episode("a2", "a").at(7)),
        )
        // 很久前看了一半，后来接着看别的集了
        assertEquals(
            listOf("a9", "a3"),
            merge(listOf(half), listOf(episode("a9", "a")), episode("a8", "a").at(9), half.at(1)),
        )
    }

    @Test
    fun `找不到时间的跟着前一项`() {
        val half = episode("a3", "a")
        val film = movie("film")
        assertEquals(
            listOf("b5", "old", "a3", "film"),
            merge(
                listOf(half, film),
                listOf(episode("b5", "b"), episode("old", "o")),
                episode("b4", "b").at(9),
                half.at(8),
            ),
        )
        // 历史读不到：看了一半的在前
        assertEquals(listOf("a3", "film", "b5"), merge(listOf(half, film), listOf(episode("b5", "b"))))
        assertEquals(listOf("b5"), merge(emptyList(), listOf(episode("b5", "b"))))
    }

    @Test
    fun `正在重看的剧看得早、历史里已经没有了时，不当成最近看的`() {
        val half = episode("a3", "a")
        val rewatched = mapOf("r" to episode("r1", "r").at(-72).lastPlayed)
        val nextUp = listOf(episode("r2", "r"), episode("b5", "b"))
        assertEquals(
            listOf("b5", "a3", "r2"),
            merge(listOf(half), nextUp, episode("b4", "b").at(9), half.at(8), rewatched = rewatched),
        )
        // 历史里有的以服务器的时间为准
        assertEquals(
            listOf("r2", "b5", "a3"),
            merge(
                listOf(half),
                nextUp,
                episode("r1", "r").at(10),
                episode("b4", "b").at(9),
                half.at(8),
                rewatched = rewatched,
            ),
        )
    }

    @Test
    fun `正在重看的剧不是最近看的时，不把别的往后推`() {
        val half = episode("a3", "a")
        val stale = episode("r2", "r")
        assertEquals(
            listOf("b5", "a3", "r2"),
            merge(
                listOf(half),
                listOf(stale, episode("b5", "b")),
                episode("b4", "b").at(9),
                half.at(8),
                episode("r1", "r").at(1),
            ),
        )
        // 刚重看过的排在前面
        assertEquals(
            listOf("r2", "b5", "a3"),
            merge(
                listOf(half),
                listOf(stale, episode("b5", "b")),
                episode("r1", "r").at(10),
                episode("b4", "b").at(9),
                half.at(8),
            ),
        )
    }

    @Test
    fun `看了一半的那集早得历史里已经没有了时，照样列下一集`() {
        val half = episode("a5", "a")
        val next = listOf(episode("a26", "a"))
        assertEquals(listOf("a26", "a5"), merge(listOf(half), next, episode("a25", "a").at(9)))
        // 重看的剧只有 Koi 自己记着时间，也一样
        assertEquals(listOf("a26", "a5"), merge(listOf(half), next, rewatched = mapOf("a" to half.at(9).lastPlayed)))
        // 重看到一半的那集比记的时间新，下一集还不该列
        assertEquals(
            listOf("a5"),
            merge(listOf(half), next, half.at(10), rewatched = mapOf("a" to half.at(9).lastPlayed)),
        )
        // 两边都不知道什么时候看的：接着看一半的
        assertEquals(listOf("a5"), merge(listOf(half), next, episode("b1", "b").at(9)))
    }
}
