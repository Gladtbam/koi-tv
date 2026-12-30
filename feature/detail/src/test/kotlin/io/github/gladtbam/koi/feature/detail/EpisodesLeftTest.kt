package io.github.gladtbam.koi.feature.detail

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpisodesLeftTest {

    private fun season(number: Int, left: Int?) = MediaItem(
        id = "s$number",
        type = MediaType.SEASON,
        name = "季",
        seasonNumber = number,
        unplayedCount = left,
        played = left == 0,
    )

    private fun episode(minutes: Int?, watched: Boolean = false, season: Int = 1, resumeMinutes: Int? = null) =
        MediaItem(
            id = "e",
            type = MediaType.EPISODE,
            name = "集",
            seasonNumber = season,
            runTimeMillis = minutes?.let { it * 60_000L },
            resumePositionMillis = resumeMinutes?.let { it * 60_000L },
            played = watched,
        )

    private fun loaded(vararg episodes: MediaItem) = EpisodeList.Loaded(episodes.toList())

    private fun left(vararg seasons: MediaItem, selected: Int = 1, episodes: EpisodeList = EpisodeList.Loading) =
        episodesLeft(seasons.toList(), "s$selected", episodes)

    @Test
    fun `只有一季时写集数和时长，看了一半的只算剩下的`() {
        assertEquals(
            EpisodesLeft(inSeason = 2, seasonMillis = 38 * 60_000L, inSeries = null),
            left(
                season(1, 2),
                episodes = loaded(episode(24, watched = true), episode(24, resumeMinutes = 10), episode(24)),
            ),
        )
    }

    @Test
    fun `单集还没读到时先用服务器数的集数`() {
        assertEquals(EpisodesLeft(6, null, null), left(season(1, 6)))
        assertNull("服务器没说", left(season(1, null).copy(played = false)))
    }

    @Test
    fun `有一集不知道片长就不写时长`() {
        assertEquals(EpisodesLeft(2, null, null), left(season(1, 2), episodes = loaded(episode(24), episode(null))))
    }

    @Test
    fun `别的季也没看完时写全剧的，选中的这一季按下面列出来的数`() {
        val seasons = arrayOf(season(1, 5), season(2, 12), season(0, 3))
        assertEquals(
            // 刚标记过看过，季的数字还是旧的
            EpisodesLeft(1, 24 * 60_000L, inSeries = 13),
            left(*seasons, episodes = loaded(episode(24, watched = true), episode(24))),
        )
        assertEquals("只剩别的季", EpisodesLeft(0, null, 12), left(season(1, 0), season(2, 12)))
        assertEquals("只剩这一季", EpisodesLeft(5, null, null), left(season(1, 5), season(2, 0)))
        assertEquals("有一季不知道", EpisodesLeft(5, null, null), left(season(1, 5), season(2, null)))
    }

    @Test
    fun `夹在季里的特别篇按显示的算，单独的特别篇那一季不算进全剧`() {
        assertNull(left(season(1, 0), season(0, 3), episodes = loaded(episode(24, watched = true))))
        assertEquals(
            EpisodesLeft(2, 29 * 60_000L, null),
            left(season(1, 1), season(0, 3), episodes = loaded(episode(24), episode(5, season = 0))),
        )
        // 季号和文件名对不上的也照样算
        assertEquals(
            EpisodesLeft(1, 24 * 60_000L, null),
            left(season(2, 1), selected = 2, episodes = loaded(episode(24))),
        )
    }

    @Test
    fun `选中特别篇时只写它的，看完了才写全剧的`() {
        val seasons = arrayOf(season(1, 2), season(0, 10))
        assertEquals(EpisodesLeft(10, null, null), left(*seasons, selected = 0))
        assertEquals(EpisodesLeft(0, null, 2), left(season(1, 2), season(0, 0), selected = 0))
    }

    @Test
    fun `一小时以上按十分钟取整`() {
        assertEquals(47, roughly(47 * 60_000L) / 60_000)
        assertEquals(60, roughly(64 * 60_000L) / 60_000)
        assertEquals(300, roughly(303 * 60_000L) / 60_000)
        assertEquals(310, roughly(305 * 60_000L) / 60_000)
    }

    @Test
    fun `选中的季只有缺失的单集时只写全剧的`() {
        assertEquals(EpisodesLeft(0, null, 4), left(season(1, 4), selected = 2, episodes = loaded()))
        assertNull(episodesLeft(emptyList(), null, loaded()))
    }
}
