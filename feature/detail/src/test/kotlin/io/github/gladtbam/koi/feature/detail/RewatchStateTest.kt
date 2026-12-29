package io.github.gladtbam.koi.feature.detail

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RewatchStateTest {

    private fun season(number: Int?, left: Int?) = MediaItem(
        id = "s$number",
        type = MediaType.SEASON,
        name = "季",
        seasonNumber = number,
        unplayedCount = left,
        played = left == 0,
    )

    private fun episodes(watched: Int, left: Int) = EpisodeList.Loaded(
        List(watched + left) {
            MediaItem(id = "e$it", type = MediaType.EPISODE, name = "集", seasonNumber = 1, played = it < watched)
        },
    )

    private fun watched(vararg seasons: MediaItem, episodes: EpisodeList = EpisodeList.Loading) =
        isWatchedOnce(seasons.toList(), episodes)

    @Test
    fun `正片都看过了就能重看，特别篇不管`() {
        assertTrue(watched(season(1, 0), season(2, 0), season(0, 12)))
        assertFalse(watched(season(0, 0)))
        assertFalse(watched())
    }

    @Test
    fun `只差几集的，别的季看完了也算`() {
        assertTrue(watched(season(1, 0), season(2, 3)))
        assertFalse(watched(season(1, 0), season(2, 4)))
    }

    @Test
    fun `只有一季时，看过的要比没看的多`() {
        assertTrue(watched(season(1, 1), episodes = episodes(watched = 11, left = 1)))
        assertFalse(watched(season(1, 3), episodes = episodes(watched = 0, left = 3)))
        assertFalse(watched(season(1, 1)))
    }

    @Test
    fun `不知道还剩几集时当作没看完`() {
        assertFalse(watched(season(1, 0), season(2, null).copy(played = false)))
    }
}
