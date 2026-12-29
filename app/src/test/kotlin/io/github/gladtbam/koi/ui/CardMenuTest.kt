package io.github.gladtbam.koi.ui

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Test

class CardMenuTest {

    private fun item(type: MediaType) = MediaItem(id = "1", type = type, name = "条目")

    private val started = item(MediaType.EPISODE).copy(seriesId = "series", resumePositionMillis = 90_000)

    @Test
    fun `看了一半的单集`() {
        assertEquals(
            listOf(
                CardAction.RESUME,
                CardAction.PLAY_FROM_START,
                CardAction.PLAY_UNRECORDED,
                CardAction.MARK_PLAYED,
                CardAction.ADD_FAVORITE,
                CardAction.OPEN_SERIES,
                CardAction.REMOVE_FROM_RESUME,
            ),
            CardMenuTarget(started, inResumeRow = true).actions(),
        )
        // 不在“继续观看”里就没有移除
        assertEquals(CardAction.OPEN_SERIES, CardMenuTarget(started).actions().last())
    }

    @Test
    fun `知道是哪一季的单集可以连之前的一起标记`() {
        val actions = CardMenuTarget(started.copy(seasonId = "s1")).actions()
        assertEquals(CardAction.OPEN_SERIES, actions.last())
        assertEquals(actions.size - 2, actions.indexOf(CardAction.MARK_PLAYED_UP_TO))
        assertEquals(-1, CardMenuTarget(started).actions().indexOf(CardAction.MARK_PLAYED_UP_TO))
    }

    @Test
    fun `观看历史里看了一半的也能标记为没看过，看过的不重复列`() {
        val half = CardMenuTarget(started, inHistory = true).actions()
        assertEquals(1, half.count { it == CardAction.MARK_PLAYED })
        assertEquals(1, half.count { it == CardAction.MARK_UNPLAYED })
        assertEquals(
            1,
            CardMenuTarget(started.copy(played = true), inHistory = true).actions()
                .count { it == CardAction.MARK_UNPLAYED },
        )
        assertEquals(0, CardMenuTarget(started).actions().count { it == CardAction.MARK_UNPLAYED })
    }

    @Test
    fun `正在重看的剧接下来的一集可以停止重看`() {
        val next = item(MediaType.EPISODE).copy(seriesId = "series", played = true)
        assertEquals(CardAction.STOP_REWATCHING, CardMenuTarget(next, rewatching = true).actions().last())
        assertEquals(0, CardMenuTarget(next).actions().count { it == CardAction.STOP_REWATCHING })
    }

    @Test
    fun `“接下来”里的可以不再列出这部剧，正在重看的只有停止重看`() {
        val next = item(MediaType.EPISODE).copy(seriesId = "series")
        assertEquals(CardAction.DROP_SERIES, CardMenuTarget(next, inNextUp = true).actions().last())
        assertEquals(
            CardAction.STOP_REWATCHING,
            CardMenuTarget(next, inNextUp = true, rewatching = true).actions().last(),
        )
        assertEquals(CardAction.OPEN_SERIES, CardMenuTarget(next).actions().last())
        assertEquals(
            0,
            CardMenuTarget(next.copy(seriesId = null), inNextUp = true).actions()
                .count { it == CardAction.DROP_SERIES },
        )
    }

    @Test
    fun `没开始看的电影、看过又收藏了的剧`() {
        assertEquals(
            listOf(CardAction.PLAY, CardAction.PLAY_UNRECORDED, CardAction.MARK_PLAYED, CardAction.ADD_FAVORITE),
            CardMenuTarget(item(MediaType.MOVIE)).actions(),
        )
        assertEquals(
            listOf(CardAction.REMOVE_FAVORITE, CardAction.MARK_UNPLAYED),
            CardMenuTarget(item(MediaType.SERIES).copy(played = true, favorite = true)).actions(),
        )
    }

    @Test
    fun `合集只能收藏，别的不打开菜单`() {
        assertEquals(listOf(CardAction.ADD_FAVORITE), CardMenuTarget(item(MediaType.FOLDER)).actions())
        assertEquals(emptyList<CardAction>(), CardMenuTarget(item(MediaType.OTHER)).actions())
    }

    @Test
    fun `从头播放不带进度`() {
        assertEquals(90_000, CardMenuTarget(started).playRequest(fromStart = false).startPositionMillis)
        assertEquals(0, CardMenuTarget(started).playRequest(fromStart = true).startPositionMillis)
    }
}
